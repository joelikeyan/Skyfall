package org.computeruse.mobile;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class OfflineActivity extends Activity {
    private static final int BG = 0xff101625, CARD = 0xff1b2941, TEXT = 0xffedf4ff;
    private static final int MUTE = 0xffaebed7, ACCENT = 0xff79e1f5, RED = 0xff8d3148;
    private static final int MIC_PERMISSION = 10, EXPORT_REQUEST = 11, IMPORT_REQUEST = 12;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Engine.Gate gate = new Engine.Gate();
    private final Runnable next = this::advance;
    private final Runnable expireNote = this::removeNote;
    private EditText input;
    private TextView status, plan, note, session, floating;
    private Button run, voice;
    private LinearLayout templates;
    private Drafts drafts;
    private File exportFile;
    private SpeechRecognizer recognizer;
    private Runnable voiceTimeout;
    private int voiceToken;
    private boolean foreground;
    private boolean settingVoiceText;
    private final ArrayList<String> events = new ArrayList<>();

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        drafts = new Drafts(getFilesDir());
        if (state != null) {
            String name = state.getString("exportFile");
            for (File file : drafts.list()) if (file.getName().equals(name)) exportFile = file;
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(BG);
        LinearLayout body = column();
        scroll.addView(body);
        body.setPadding(dp(18), dp(14), dp(18), dp(24));
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            var safe = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            var keyboard = insets.getInsets(WindowInsets.Type.ime());
            view.setPadding(safe.left, safe.top, safe.right, Math.max(safe.bottom, keyboard.bottom));
            return WindowInsets.CONSUMED;
        });
        LinearLayout top = row();
        add(body, top, 12);
        action(top, "← Live control", false, v -> finish());
        action(top, "My drafts", false, v -> { stop("Queue cleared."); showDrafts(); });
        action(top, "Import draft", false, v -> importDraft());
        add(body, label("OFFLINE WORKSPACE", 12, ACCENT, true), 8);
        add(body, label("Computer-Use", 32, TEXT, true), 4);
        add(body, label("Type a request. Review it. Then run it.", 15, MUTE, false), 16);

        add(body, label("REQUEST  ·  ONE ACTION PER LINE", 12, ACCENT, true), 6);
        input = field(3, 10000);
        input.setHint("Open Calculator");
        input.setContentDescription("Request, one action per line");
        add(body, input, 8);
        templates = row();
        add(body, templates, 8);
        action(templates, "Draft", false, v -> input.setText(R.string.offline_draft_in_editor_this_is_my_first_android_draft));
        action(templates, "Calculator", false, v -> input.setText(R.string.offline_open_calculator));
        action(templates, "Screen note", false, v -> input.setText(R.string.offline_show_on_screen_your_computer_use_note));
        LinearLayout commands = row();
        add(body, commands, 8);
        action(commands, "Preview", false, v -> preview());
        run = action(commands, "Run plan", false, v -> start());
        action(commands, "Stop", true, v -> stop("Stopped. Pending steps and microphone cleared."));
        LinearLayout speech = row();
        add(body, speech, 12);
        voice = action(speech, "Listen once", false, v -> listen());
        action(speech, "Overlay settings", false, v -> overlaySettings());

        add(body, label("ACTION PLAN", 12, ACCENT, true), 6);
        plan = panel();
        add(body, plan, 8);
        status = label("Ready. Microphone is off.", 15, TEXT, false);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(body, status, 9);
        note = panel();
        note.setVisibility(View.GONE);
        add(body, note, 10);
        add(body, label("SESSION LOG  ·  NOT SAVED", 12, ACCENT, true), 6);
        session = panel();
        session.setText(R.string.offline_no_actions_yet);
        add(body, session, 5);
        setContentView(scroll);
        drawPlan();
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int c, int d) {}
            public void onTextChanged(CharSequence s, int a, int before, int count) {
                if (!settingVoiceText) {
                    boolean queued = !gate.preview().isEmpty();
                    clearQueue();
                    cancelVoice();
                    if (queued) status.setText(R.string.offline_request_changed_preview_again);
                }
            }
            public void afterTextChanged(Editable e) {}
        });
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
    }

    @Override protected void onPause() {
        foreground = false;
        boolean active = gate.active() || recognizer != null;
        clearQueue();
        cancelVoice();
        if (active) status.setText(R.string.offline_stopped_when_you_left_the_app_preview_again);
        super.onPause();
    }

    @Override protected void onDestroy() {
        clearQueue();
        cancelVoice();
        removeNote();
        super.onDestroy();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (exportFile != null) state.putString("exportFile", exportFile.getName());
        super.onSaveInstanceState(state);
    }

    private void preview() {
        cancelVoice();
        clearQueue();
        try {
            gate.stage(input.getText().toString());
            status.setText(R.string.offline_review_the_exact_steps_then_tap_run_plan);
            ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(input.getWindowToken(), 0);
        } catch (IllegalArgumentException problem) {
            status.setText(problem.getMessage());
        }
        drawPlan();
    }

    private void start() {
        if (!foreground || !hasWindowFocus() || !gate.start(input.getText().toString())) {
            clearQueue();
            status.setText(R.string.offline_preview_the_current_request_again_first);
            return;
        }
        status.setText(R.string.offline_running_tap_stop_any_time);
        drawPlan();
        handler.postDelayed(next, 650);
    }

    private void advance() {
        if (!foreground || !hasWindowFocus()) {
            stop("Stopped because Computer-Use lost focus.");
            return;
        }
        Engine.Step step = gate.next(input.getText().toString());
        if (step == null) { stop("No action. Preview again."); return; }
        try {
            switch (step.kind) {
                case EDITOR:
                    pauseForInteraction("Editor opened.");
                    showEditor("");
                    break;
                case DRAFT:
                    File file = drafts.saveNew(step.body);
                    pauseForInteraction("Private draft saved.");
                    showEditor(drafts.read(file));
                    break;
                case DRAFTS:
                    pauseForInteraction("Drafts opened.");
                    showDrafts();
                    break;
                case CALCULATOR:
                    openCalculator();
                    pauseForInteraction("Asked Android to open Calculator.");
                    break;
                case NOTE:
                    boolean aboveApps = showNote(step.body);
                    log(aboveApps ? "Screen note shown above apps." : "Note shown inside Computer-Use.");
                    break;
            }
        } catch (IOException | RuntimeException problem) {
            stop(problem.getMessage() == null ? "Action failed. Remaining actions stopped." : problem.getMessage());
            return;
        }
        drawPlan();
        if (gate.active()) handler.postDelayed(next, 650);
        else if (step.kind == Engine.Kind.NOTE) status.setText(R.string.offline_note_shown_for_up_to_seconds);
    }

    private void drawPlan() {
        if (plan == null) return;
        List<Engine.Step> steps = gate.preview();
        StringBuilder text = new StringBuilder();
        for (Engine.Step step : steps) {
            text.append(text.length() == 0 ? "▶ " : "• ").append(step.label);
            if (!step.body.isEmpty()) text.append("\n    ").append(step.body);
            text.append("\n");
        }
        plan.setText(steps.isEmpty() ? "No steps queued." : text.toString().stripTrailing());
        run.setEnabled(!gate.active() && !steps.isEmpty());
    }

    private void clearQueue() {
        handler.removeCallbacks(next);
        gate.stop();
        drawPlan();
    }

    private void pauseForInteraction(String completed) {
        boolean remaining = !gate.preview().isEmpty();
        clearQueue();
        log(completed);
        status.setText(remaining ? completed + " Remaining steps cleared. Preview them again when ready." : completed);
    }

    private void stop(String message) {
        clearQueue();
        cancelVoice();
        removeNote();
        status.setText(message);
        log("Stopped. No pending steps.");
    }

    private void openCalculator() {
        Intent query = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_CALCULATOR);
        List<ResolveInfo> apps = getPackageManager().queryIntentActivities(query, PackageManager.ResolveInfoFlags.of(0));
        ComponentName target = null;
        for (ResolveInfo info : apps) {
            if (info.activityInfo == null || !info.activityInfo.exported ||
                (info.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) == 0) continue;
            ComponentName candidate = new ComponentName(info.activityInfo.packageName, info.activityInfo.name);
            if (target == null || candidate.getPackageName().equals("com.google.android.calculator")) target = candidate;
        }
        if (target != null) {
            startActivity(new Intent(Intent.ACTION_MAIN).setComponent(target));
            return;
        }
        Intent pixel = getPackageManager().getLaunchIntentForPackage("com.google.android.calculator");
        if (pixel != null) {
            try {
                ApplicationInfo info = getPackageManager().getApplicationInfo(
                    "com.google.android.calculator", PackageManager.ApplicationInfoFlags.of(0));
                if ((info.flags & ApplicationInfo.FLAG_SYSTEM) != 0) {
                    startActivity(pixel);
                    return;
                }
            } catch (PackageManager.NameNotFoundException ignored) {}
        }
        throw new ActivityNotFoundException("No built-in Calculator was found. No other app was opened.");
    }

    private void showEditor(String initial) {
        LinearLayout panel = column();
        panel.setPadding(dp(16), dp(5), dp(16), dp(10));
        EditText editor = field(6, 64000);
        editor.setText(initial);
        editor.setHint("Write a private draft");
        add(panel, editor, 4);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Private editor").setView(panel)
            .setNegativeButton("Close", null).setPositiveButton("Save copy", null).create();
        dialog.setOnShowListener(v -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
            try {
                File file = drafts.saveNew(editor.getText().toString());
                status.setText(getString(R.string.offline_copy_saved, file.getName()));
                log("New draft copy saved.");
                dialog.dismiss();
            } catch (IOException error) {
                editor.setError(error.getMessage());
            }
        }));
        dialog.show();
    }

    private void showDrafts() {
        File[] files = drafts.list();
        if (files.length == 0) {
            new AlertDialog.Builder(this).setTitle("Private drafts").setMessage("No drafts yet.")
                .setPositiveButton("Close", null).show();
            return;
        }
        String[] labels = new String[files.length];
        for (int i = 0; i < files.length; i++) labels[i] = files[i].getName();
        new AlertDialog.Builder(this).setTitle("Private drafts").setItems(labels, (list, which) -> {
            File file = files[which];
            new AlertDialog.Builder(this).setTitle(file.getName())
                .setItems(new String[]{"Open in editor", "Export a copy"}, (choices, selected) -> {
                    if (selected == 1) export(file);
                    else try { showEditor(drafts.read(file)); }
                    catch (IOException failure) { status.setText(R.string.offline_unable_to_read_this_draft); }
                }).setNegativeButton("Close", null).show();
        }).setNegativeButton("Close", null).show();
    }

    private void importDraft() {
        stop("Select an exported text draft.");
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain");
        try { startActivityForResult(picker, IMPORT_REQUEST); }
        catch (ActivityNotFoundException e) { status.setText(R.string.offline_file_picker_unavailable); }
    }

    private void export(File file) {
        exportFile = file;
        Intent picker = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType("text/plain").putExtra(Intent.EXTRA_TITLE, file.getName());
        try { startActivityForResult(picker, EXPORT_REQUEST); }
        catch (ActivityNotFoundException failure) {
            exportFile = null;
            status.setText(R.string.offline_android_s_file_picker_isn_t_available);
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == IMPORT_REQUEST) {
            if (result != RESULT_OK || data == null || data.getData() == null) return;
            Uri selected = data.getData();
            if (!"content".equals(selected.getScheme())) return;
            new Thread(() -> {
                String outcome;
                try (var inputStream = getContentResolver().openInputStream(selected)) {
                    if (inputStream == null) throw new IOException();
                    drafts.importText(inputStream);
                    outcome = "Imported a private copy. Tap My drafts to open it.";
                } catch (Exception e) {
                    outcome = "Import failed. Choose a UTF-8 text file up to 64,000 bytes.";
                }
                final String message = outcome;
                runOnUiThread(() -> { if (!isDestroyed()) status.setText(message); });
            }, "user-selected-import").start();
            return;
        }
        if (request != EXPORT_REQUEST) return;
        File file = exportFile;
        exportFile = null;
        if (result != RESULT_OK || file == null || data == null || data.getData() == null) return;
        Uri output = data.getData();
        new Thread(() -> {
            String outcome;
            try (OutputStream stream = getContentResolver().openOutputStream(output, "w")) {
                if (stream == null) throw new IOException("File picker returned no output stream.");
                Files.copy(file.toPath(), stream);
                outcome = "Draft exported to the location you selected.";
            } catch (Exception failure) {
                outcome = "Export did not complete. Your private draft is unchanged.";
            }
            final String text = outcome;
            runOnUiThread(() -> { if (!isDestroyed()) status.setText(text); });
        }, "user-selected-export").start();
    }

    private void overlaySettings() {
        clearQueue();
        cancelVoice();
        removeNote();
        new AlertDialog.Builder(this).setTitle("Show notes above apps")
            .setMessage("Optional. Allow Computer-Use to display a short, non-interactive note above other apps. "
                + "This does not let it read, touch, or control those apps. Without permission, notes stay here.")
            .setNegativeButton("Keep notes inside app", null)
            .setPositiveButton("Open Android settings", (dialog, choice) -> {
                try {
                    startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName())));
                } catch (ActivityNotFoundException error) { status.setText(R.string.offline_overlay_settings_unavailable_notes_stay_in_the_a); }
            }).show();
    }

    private boolean showNote(String message) {
        removeNote();
        note.setText(message);
        note.setVisibility(View.VISIBLE);
        handler.postDelayed(expireNote, 20000);
        if (!Settings.canDrawOverlays(this)) return false;
        TextView card = panel();
        card.setText(message);
        card.setMaxLines(5);
        int width = Math.min(dp(345), getResources().getDisplayMetrics().widthPixels - dp(24));
        WindowManager.LayoutParams config = new WindowManager.LayoutParams(width,
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT);
        config.gravity = Gravity.TOP | Gravity.END;
        config.x = dp(12);
        config.y = dp(32);
        config.alpha = 0.75f;
        try {
            getSystemService(WindowManager.class).addView(card, config);
            floating = card;
            return true;
        } catch (RuntimeException failure) { return false; }
    }

    private void removeNote() {
        handler.removeCallbacks(expireNote);
        if (note != null) note.setVisibility(View.GONE);
        if (floating != null) {
            try { getSystemService(WindowManager.class).removeView(floating); }
            catch (RuntimeException ignored) {}
            floating = null;
        }
    }

    private void listen() {
        if (recognizer != null) {
            cancelVoice();
            status.setText(R.string.offline_microphone_stopped);
            return;
        }
        clearQueue();
        if (!foreground) return;
        if (!SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            status.setText(R.string.offline_android_s_on_device_speech_service_is_unavailabl);
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION);
            return;
        }
        int token = ++voiceToken;
        try {
            recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(this);
            recognizer.setRecognitionListener(new RecognitionListener() {
                public void onReadyForSpeech(Bundle b) {}
                public void onBeginningOfSpeech() {}
                public void onRmsChanged(float rms) {}
                public void onBufferReceived(byte[] data) {}
                public void onEndOfSpeech() {}
                public void onPartialResults(Bundle b) {}
                public void onEvent(int type, Bundle b) {}
                public void onError(int code) {
                    if (token != voiceToken) return;
                    cancelVoice();
                    status.setText(R.string.offline_no_offline_result_try_again_or_type_your_request);
                }
                public void onResults(Bundle bundle) {
                    if (token != voiceToken || !foreground) return;
                    cancelVoice();
                    ArrayList<String> results = bundle.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String text = results == null || results.isEmpty() || results.get(0) == null
                        ? null : Engine.safeVoice(results.get(0));
                    if (text == null) { status.setText(R.string.offline_phrase_not_recognized_try_open_calculator_or_ope); return; }
                    settingVoiceText = true;
                    try { input.setText(text); } finally { settingVoiceText = false; }
                    preview();
                    status.setText(R.string.offline_voice_command_recognized_review_it_then_tap_run);
                }
            });
            Intent speech = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.US.toLanguageTag())
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
            recognizer.startListening(speech);
            voice.setText(R.string.offline_stop_listening);
            status.setText(R.string.offline_say_open_editor_open_calculator_or_open_my_draft);
            voiceTimeout = () -> { if (token == voiceToken) {
                cancelVoice();
                status.setText(R.string.offline_listening_timed_out_type_a_request_or_try_again);
            }};
            handler.postDelayed(voiceTimeout, 8000);
        } catch (RuntimeException failure) {
            cancelVoice();
            status.setText(R.string.offline_couldn_t_start_on_device_speech_type_your_reques);
        }
    }

    private void cancelVoice() {
        ++voiceToken;
        if (voiceTimeout != null) handler.removeCallbacks(voiceTimeout);
        voiceTimeout = null;
        if (recognizer != null) {
            SpeechRecognizer closing = recognizer;
            recognizer = null;
            try { closing.cancel(); } catch (RuntimeException ignored) {}
            try { closing.destroy(); } catch (RuntimeException ignored) {}
        }
        if (voice != null) voice.setText(R.string.offline_listen_once);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == MIC_PERMISSION) status.setText(grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED
            ? "Microphone allowed. Tap Listen once to begin." : "Microphone not allowed. Typed requests still work.");
    }

    private void log(String event) {
        events.add(event);
        if (events.size() > 12) events.remove(0);
        session.setText(String.join("\n", events));
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private LinearLayout row() {
        LinearLayout box = new LinearLayout(this);
        box.setBaselineAligned(false);
        return box;
    }

    private void add(LinearLayout parent, View child, int bottom) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(bottom);
        parent.addView(child, params);
    }

    private TextView label(String content, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(content);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private TextView panel() {
        TextView view = label("", 15, TEXT, false);
        view.setPadding(dp(12), dp(11), dp(12), dp(11));
        view.setBackground(paint(CARD));
        return view;
    }

    private EditText field(int minLines, int limit) {
        EditText view = new EditText(this);
        view.setMinLines(minLines);
        view.setMaxLines(7);
        view.setGravity(Gravity.TOP | Gravity.START);
        view.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        view.setFilters(new InputFilter[]{new InputFilter.LengthFilter(limit)});
        view.setTextSize(16);
        view.setTextColor(TEXT);
        view.setHintTextColor(MUTE);
        view.setPadding(dp(12), dp(10), dp(12), dp(10));
        view.setBackground(paint(CARD));
        return view;
    }

    private Button action(LinearLayout parent, String title, boolean destructive, View.OnClickListener call) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setTextSize(13);
        button.setTextColor(Color.WHITE);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(4), dp(4), dp(4), dp(4));
        button.setBackgroundTintList(new android.content.res.ColorStateList(
            new int[][]{new int[]{-android.R.attr.state_enabled}, new int[]{}},
            new int[]{0xff263044, destructive ? RED : 0xff29466a}));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMarginEnd(dp(4));
        parent.addView(button, params);
        button.setOnClickListener(call);
        return button;
    }

    private GradientDrawable paint(int color) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(12));
        return shape;
    }
}
