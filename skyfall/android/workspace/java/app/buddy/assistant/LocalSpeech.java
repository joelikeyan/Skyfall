package app.buddy.assistant;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.util.zip.*;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

/** Local English dictation on Android installations without a recognizer. */
final class LocalSpeech {
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static Model model;
    private static volatile LocalSpeech live;
    private final Voice.Listener listener;
    private MicServer.Capture capture;
    private LocalSpeech(Voice.Listener l) { listener = l; }
    static boolean english(String lang) { return "en".equalsIgnoreCase(lang) || lang.regionMatches(true,0,"en-",0,3); }
    static boolean active() { return live != null; }
    static void finish() { if (live != null) live.capture.stop(); }
    static void cancel() {
        LocalSpeech old = live;
        if (old == null) return;
        live = null;
        old.capture.end();
        old.listener.onEnd(null);
    }

    private static synchronized Model model(Context c) throws Exception {
        if (model != null) return model;
        File dir = new File(c.getNoBackupFilesDir(), "dictation-en-015");
        File ready = new File(dir,"complete");
        if (!ready.exists()) {
            String base = dir.getCanonicalPath() + File.separator;
            try (ZipInputStream in = new ZipInputStream(new BufferedInputStream(c.getAssets().open("skyfall-en.zip")))) {
                ZipEntry e;
                byte[] buf = new byte[65536];
                while ((e=in.getNextEntry()) != null) {
                    if (e.isDirectory()) continue;
                    File f = new File(dir, e.getName());
                    if (!f.getCanonicalPath().startsWith(base)) throw new IOException();
                    f.getParentFile().mkdirs();
                    try (FileOutputStream out = new FileOutputStream(f)) {
                        int n;
                        while ((n=in.read(buf)) != -1) out.write(buf,0,n);
                    }
                }
            }
            ready.createNewFile();
        }
        model = new Model(new File(dir, "vosk-model-small-en-us-0.15").getPath());
        return model;
    }

    static String listen(Context c, Voice.Listener l) {
        LocalSpeech job = new LocalSpeech(l);
        job.capture = MicServer.capture(c, v -> main.post(() -> {
            if (live == job) l.onLevel(v);
        }));
        if (job.capture == null) return c.getString(R.string.dictation_mic_failed);
        live = job;
        l.onStatus(null);
        Context app = c.getApplicationContext();
        new Thread(() -> {
            try {
                String text = transcribe(app, job.capture, s -> main.post(() -> {
                    if (live == job) l.onPartial(s);
                }));
                main.post(() -> job.complete(text,null));
            } catch (Exception | LinkageError e) {
                main.post(() -> job.complete("", "Offline voice could not start. You can still type."));
            }
        }, "skyfall-dictation").start();
        return null;
    }

    private void complete(String text, String error) {
        if (live != this) return;
        live = null;
        capture.end();
        if (text.isEmpty()) listener.onEnd(error);
        else listener.onFinal(text);
    }

    static String transcribe(Context app, MicServer.Capture cap, java.util.function.Consumer<String> update) throws Exception {
        StringBuilder done = new StringBuilder();
        try (Recognizer r = new Recognizer(model(app),16000f)) {
            int i = 0;
            String last = "";
            while (cap.on) {
                byte[] next;
                synchronized (cap.chunks) {
                    if (i >= cap.chunks.size()) {
                        if (!cap.recording) break;
                        cap.chunks.wait(100);
                        continue;
                    }
                    next = cap.chunks.get(i++);
                }
                String cur;
                if (r.acceptWaveForm(next,next.length)) {
                    done.append(new JSONObject(r.getResult()).optString("text")).append(' ');
                    cur = done.toString().trim();
                } else if (i % 4 == 0) {
                    cur = (done.toString() + new JSONObject(r.getPartialResult()).optString("partial")).trim();
                } else continue;
                if (!last.equals(cur)) { update.accept(cur); last = cur; }
            }
            return cap.on ? done.append(new JSONObject(r.getFinalResult()).optString("text")).toString().trim() : "";
        }
    }
}
