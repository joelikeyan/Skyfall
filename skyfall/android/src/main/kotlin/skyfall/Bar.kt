package skyfall

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.*
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.*
import android.view.WindowManager.LayoutParams as LP
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import io.github.joelikeyan.skyfall.R
import java.util.Locale
import kotlin.math.*
import kotlinx.coroutines.*

class Bar : Service(), Device {
    companion object {
        private var instance = java.lang.ref.WeakReference<Bar>(null)
        val live: Bar?
            get() = instance.get()
    }

    private val scope = MainScope()
    private val wm by lazy { getSystemService(WindowManager::class.java) }
    private lateinit var ink: Ink
    private lateinit var hud: LinearLayout
    private lateinit var strip: LinearLayout
    private lateinit var controls: LinearLayout
    private lateinit var input: EditText
    private lateinit var prompt: TextView
    private lateinit var approval: TextView
    private lateinit var details: TextView
    private lateinit var connect: TextView
    private lateinit var mode: TextView
    private lateinit var stop: TextView
    private lateinit var params: LP
    private var folded = false
    private var voice: TextToSpeech? = null
    private var canSpeak = false
    private var captureId = 0
    private var closeReceiver: BroadcastReceiver? = null
    lateinit var session: Session
        private set

    override val keys = setOf("back")

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "close" || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (live == null) {
            foreground()
            try {
                setup()
                instance = java.lang.ref.WeakReference(this)
            } catch (_: RuntimeException) {
                Toast.makeText(
                        this,
                        "Unable to show the bar. Check overlay access.",
                        Toast.LENGTH_LONG,
                    )
                    .show()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun foreground() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("bar", "Skyfall bar", NotificationManager.IMPORTANCE_LOW)
        )
        val close =
            PendingIntent.getService(
                this,
                0,
                Intent(this, Bar::class.java).setAction("close"),
                PendingIntent.FLAG_IMMUTABLE,
            )
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, Home::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
        startForeground(
            14,
            Notification.Builder(this, "bar")
                .setSmallIcon(R.drawable.skyfall)
                .setContentTitle("Skyfall is open")
                .setContentText("Tap to manage the floating bar")
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(Notification.Action.Builder(null, "Close", close).build())
                .build(),
        )
    }

    // The outside-touch and keyboard listeners defer clicks to the original views.
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun setup() {
        // Freefall's two-window design. Only the ink window is full screen.
        ink = Ink(this)
        val p =
            LP(
                    -1,
                    -1,
                    LP.TYPE_APPLICATION_OVERLAY,
                    LP.FLAG_NOT_TOUCHABLE or LP.FLAG_NOT_FOCUSABLE or LP.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.START
                    alpha =
                        min(
                            .78f,
                            getSystemService(android.hardware.input.InputManager::class.java)
                                .maximumObscuringOpacityForTouch,
                        )
                    fitInsetsTypes = 0
                    layoutInDisplayCutoutMode = LP.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                }
        wm.addView(ink, p)
        params =
            LP(
                    fullWidth(),
                    -2,
                    LP.TYPE_APPLICATION_OVERLAY,
                    LP.FLAG_NOT_FOCUSABLE or LP.FLAG_NOT_TOUCH_MODAL or LP.FLAG_WATCH_OUTSIDE_TOUCH,
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = dp(10)
                    y = dp(54)
                    softInputMode = LP.SOFT_INPUT_ADJUST_PAN
                }
        session = Session(scope, Ollama(), this, options(), ::render)
        hud =
            stack().apply {
                round(panel, 26, slot)
                pad(8)
                elevation = dp(6).toFloat()
                setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_OUTSIDE) {
                        releaseInput()
                        if (session.state.active) session.stop("Touch takeover")
                    }
                    false
                }
            }
        strip = stack(true)
        val handle =
            logo().apply {
                contentDescription = "Fold or move Skyfall"
                setOnClickListener { fold(!folded) }
                setOnTouchListener(Drag())
            }
        strip.add(handle, 42, 42)
        input =
            field("", "Ask Skyfall").apply {
                imeOptions = EditorInfo.IME_ACTION_SEND
                setOnTouchListener { _, event ->
                    if (
                        event.action == MotionEvent.ACTION_DOWN &&
                            params.flags and LP.FLAG_NOT_FOCUSABLE != 0
                    ) {
                        if (session.state.active) session.stop("")
                        params.flags = params.flags and LP.FLAG_NOT_FOCUSABLE.inv()
                        wm.updateViewLayout(hud, params)
                        requestFocus()
                        postDelayed(
                            {
                                getSystemService(InputMethodManager::class.java)
                                    .showSoftInput(this, 0)
                            },
                            100,
                        )
                    }
                    false
                }
                setOnEditorActionListener { _, action, e ->
                    if (
                        action == EditorInfo.IME_ACTION_SEND ||
                            (e?.keyCode == KeyEvent.KEYCODE_ENTER &&
                                e.action == KeyEvent.ACTION_DOWN)
                    ) {
                        send()
                        true
                    } else false
                }
            }
        strip.add(input, 0, 44, 1f, left = 8)
        strip.add(
            ImageButton(this).apply {
                setImageResource(R.drawable.mic)
                contentDescription = "Speak on device"
                round(slot)
                setOnClickListener {
                    releaseInput()
                    session.stop("")
                    // Launch while the overlay is visible, as required by recent Android versions.
                    startActivity(
                        Intent(this@Bar, Listen::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            },
            42,
            42,
            left = 5,
        )
        strip.add(
            button("↑", mint) { send() }
                .apply {
                    contentDescription = "Submit"
                    textSize = 19f
                    pad(0)
                },
            42,
            42,
            left = 5,
        )
        hud.add(strip)
        controls = stack(true)
        connect =
            button("Connect", mint) {
                releaseInput()
                session.connect()
            }
        mode =
            button("Text") {
                releaseInput()
                session.mode(Mode.entries[(session.state.mode.ordinal + 1) % Mode.entries.size])
            }
        stop =
            button("Stop", coral) {
                releaseInput()
                session.stop()
            }
        controls.add(connect, 0, 42, 1.5f)
        controls.add(mode, 0, 42, 1.08f, left = 4)
        controls.add(stop, 0, 42, 1f, left = 4)
        controls.add(
            button("Ink") {
                releaseInput()
                session.submit(if (session.state.marks.isEmpty()) "@ff demo" else "@ff clear")
            },
            0,
            42,
            .86f,
            left = 4,
        )
        controls.add(
            button("⚙") {
                    releaseInput()
                    session.stop("")
                    fold(true)
                    startActivity(
                        Intent(this, Home::class.java)
                            .putExtra("settings", true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
                .apply {
                    contentDescription = "Settings"
                    textSize = 17f
                    pad(0)
                },
            40,
            42,
            left = 4,
        )
        controls.add(
            button("×") { stopSelf() }
                .apply {
                    contentDescription = "Close"
                    textSize = 22f
                    pad(0)
                },
            36,
            42,
            left = 4,
        )
        for (i in 0 until 4) (controls.getChildAt(i) as TextView).apply {
            textSize = 12f
            pad(1, 0)
        }
        hud.add(controls, top = 7)
        prompt =
            label("", 14).apply {
                pad(9, 7)
                maxLines = 5
                movementMethod = android.text.method.ScrollingMovementMethod.getInstance()
            }
        hud.add(prompt)
        details =
            label("", 14, gold, true).apply {
                pad(8, 6)
                maxLines = 5
                movementMethod = android.text.method.ScrollingMovementMethod.getInstance()
            }
        hud.add(details)
        approval =
            button("Approve one step", gold) { session.confirm() }.apply { setTextColor(night) }
        hud.add(approval, h = 44)
        wm.addView(hud, params)
        render(session.state)
        closeReceiver =
            object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    stopSelf()
                }
            }
        registerReceiver(closeReceiver, IntentFilter(Intent.ACTION_SCREEN_OFF))
        voice =
            TextToSpeech(this) { result ->
                val tts = voice ?: return@TextToSpeech
                if (result == TextToSpeech.SUCCESS) {
                    val local =
                        tts.voices?.firstOrNull {
                            !it.isNetworkConnectionRequired &&
                                it.locale.language == Locale.getDefault().language &&
                                "notInstalled" !in it.features.orEmpty()
                        }
                    canSpeak = local != null && tts.setVoice(local) == TextToSpeech.SUCCESS
                }
            }
    }

    private fun fullWidth() = min(wm.currentWindowMetrics.bounds.width() - dp(20), dp(450))

    private fun fold(value: Boolean) {
        releaseInput()
        folded = value
        params.width = if (value) dp(58) else fullWidth()
        reposition()
        render(session.state)
    }

    private fun reposition() {
        val b = wm.currentWindowMetrics.bounds
        params.x = params.x.coerceIn(0, max(0, b.width() - params.width))
        params.y = params.y.coerceIn(0, max(0, b.height() - dp(if (folded) 128 else 340)))
        wm.updateViewLayout(hud, params)
    }

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        if (live === this) {
            session.stop("")
            fold(folded)
        }
    }

    private fun releaseInput() {
        if (params.flags and LP.FLAG_NOT_FOCUSABLE == 0) {
            getSystemService(InputMethodManager::class.java)
                .hideSoftInputFromWindow(input.windowToken, 0)
            input.clearFocus()
            params.flags = params.flags or LP.FLAG_NOT_FOCUSABLE
            wm.updateViewLayout(hud, params)
        }
    }

    private fun send() {
        val task = input.text.toString()
        input.text.clear()
        releaseInput()
        session.submit(task)
    }

    private fun render(s: ViewState) {
        if (folded && s.confirm != null) {
            fold(false)
            return
        }
        ink.marks = s.marks
        ink.visibility = if (s.marks.isEmpty()) View.GONE else View.VISIBLE
        connect.text = if (s.connected) "Disconnect" else "Connect"
        mode.text = s.mode.title
        mode.setTextColor(
            when (s.mode) {
                Mode.CHAT -> snow
                Mode.GUIDE -> mint
                Mode.ACT -> gold
            }
        )
        input.hint =
            when (s.mode) {
                Mode.CHAT -> "Ask Skyfall"
                Mode.GUIDE -> "Ask about screen"
                Mode.ACT -> "Request an action"
            }
        for (i in 1 until strip.childCount) strip.getChildAt(i).visibility =
            if (folded) View.GONE else View.VISIBLE
        controls.visibility = if (folded) View.GONE else View.VISIBLE
        prompt.text = s.message
        prompt.scrollTo(0, 0)
        prompt.visibility = if (s.message.isBlank() || folded) View.GONE else View.VISIBLE
        details.text = s.confirm?.preview().orEmpty()
        details.scrollTo(0, 0)
        details.visibility = if (s.confirm == null) View.GONE else View.VISIBLE
        approval.visibility = details.visibility
    }

    private inner class Drag : View.OnTouchListener {
        var x = 0f
        var y = 0f
        var ox = 0
        var oy = 0
        var moved = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x = e.rawX
                    y = e.rawY
                    ox = params.x
                    oy = params.y
                    moved = false
                }
                MotionEvent.ACTION_MOVE ->
                    if (moved || hypot(x - e.rawX, y - e.rawY) > dp(6)) {
                        moved = true
                        params.x = ox + (e.rawX - x).toInt()
                        params.y = oy + (e.rawY - y).toInt()
                        reposition()
                    }
                MotionEvent.ACTION_UP -> if (!moved) v.performClick()
            }
            return true
        }
    }

    private suspend fun <T> unobstructed(action: suspend (Hands) -> T): T {
        val device =
            Hands.live ?: throw Notice("Enable Skyfall screen tools under Accessibility first.")
        val id = ++captureId
        hud.visibility = View.INVISIBLE
        ink.visibility = View.INVISIBLE
        try {
            delay(230)
            return action(device)
        } finally {
            if (id == captureId && live === this) {
                hud.visibility = View.VISIBLE
                render(session.state)
            }
        }
    }

    override suspend fun observe() = unobstructed { it.frame() }

    override suspend fun perform(action: Step, target: String, pace: Pace) = unobstructed {
        it.applyInput(action, target, pace)
    }

    override fun silence() {
        voice?.stop()
    }

    override fun speak(text: String) {
        if (canSpeak) voice?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "reply")
        else Toast.makeText(this, "Install an offline voice first.", Toast.LENGTH_SHORT).show()
    }

    fun listening(active: Boolean) {
        hud.visibility = if (active) View.INVISIBLE else View.VISIBLE
    }

    fun heard(text: String?, error: String?) {
        listening(false)
        if (text.isNullOrBlank()) session.stop(error ?: "Listening stopped")
        else if (text.trim().trimEnd('.', '!').equals("stop", true)) session.stop()
        else session.submit(text)
    }

    override fun onDestroy() {
        if (live === this) instance.clear()
        closeReceiver?.let { unregisterReceiver(it) }
        scope.cancel()
        voice?.shutdown()
        if (::hud.isInitialized && hud.isAttachedToWindow) wm.removeViewImmediate(hud)
        if (::ink.isInitialized && ink.isAttachedToWindow) wm.removeViewImmediate(ink)
        super.onDestroy()
    }
}
