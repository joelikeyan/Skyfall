package skyfall

import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.*
import android.provider.Settings
import android.view.*
import android.widget.*

fun Context.options(): Options =
    getSharedPreferences("local", Context.MODE_PRIVATE).let {
        Options(
            it.getString("model", null) ?: Options().model,
            it.getString("rules", "").orEmpty(),
            Pace.valueOf(it.getString("pace", "NORMAL")!!),
            it.getBoolean("speak", false),
        )
    }

class Home : Activity() {
    private var awaitingOverlay = false
    private lateinit var start: TextView
    private lateinit var tools: TextView
    private lateinit var status: TextView
    private lateinit var scroll: ScrollView
    private lateinit var settings: View

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val content = stack().apply { pad(21, 20) }
        scroll =
            ScrollView(this).apply {
                addView(content)
                setOnApplyWindowInsetsListener { view, insets ->
                    val bars =
                        insets.getInsets(
                            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                        )
                    view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                    insets
                }
            }
        setContentView(scroll)
        val header = stack(true)
        header.add(logo(), 38, 38)
        header.add(label("Skyfall", 25, snow, true), 0, weight = 1f, left = 11)
        status =
            label("", 12, periwinkle, true).apply {
                round(panel)
                pad(12, 7)
            }
        header.add(status, -2)
        content.add(header)
        content.add(Practice(this), h = 202, top = 24)
        start =
            button("", periwinkle) {
                if (Bar.live != null) {
                    Bar.live?.stopSelf()
                    start.postDelayed({ refresh() }, 250)
                } else if (Settings.canDrawOverlays(this)) startBar()
                else {
                    awaitingOverlay = true
                    startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.parse("package:$packageName"),
                        )
                    )
                }
            }
        content.add(start, h = 52, top = 16)
        content.add(
            label(
                    "Try “Draw a box in the center” in the floating bar. Connect to Ollama for more requests.",
                    14,
                    mute,
                )
                .apply { setLineSpacing(dp(2).toFloat(), 1f) },
            top = 12,
        )
        val section =
            stack().apply {
                round(panel)
                pad(17)
            }
        settings = section
        section.add(label("Local model", 19, snow, true))
        section.add(
            label("Use USB debugging and run this on your laptop with Ollama running.", 14, mute),
            top = 6,
        )
        section.add(
            label("adb reverse tcp:11434 tcp:11434", 13, periwinkle).apply {
                typeface = android.graphics.Typeface.MONOSPACE
                setTextIsSelectable(true)
            },
            top = 10,
        )
        val saved = options()
        val model = field(saved.model, "Model tag")
        section.add(model, top = 14)
        section.add(label("Custom instructions", 14, mute, true), top = 16)
        val rules = field(saved.rules, "How should Skyfall help?", false)
        section.add(rules, top = 8)
        section.add(label("Gesture speed", 14, mute, true), top = 16)
        var pace = saved.pace
        val speeds = stack(true)
        fun colors() {
            Pace.entries.forEachIndexed { i, p ->
                val item = speeds.getChildAt(i) as TextView
                item.round(if (pace == p) periwinkle else slot)
                item.setTextColor(if (pace == p) night else snow)
            }
        }
        Pace.entries.forEach { p ->
            speeds.add(
                button(p.name.lowercase().replaceFirstChar { it.uppercase() }) {
                    pace = p
                    colors()
                },
                0,
                44,
                1f,
                left = if (p == Pace.SLOW) 0 else 5,
            )
        }
        colors()
        section.add(speeds, top = 8)
        val speak =
            CheckBox(this).apply {
                setText(io.github.joelikeyan.skyfall.R.string.offline_voice)
                isChecked = saved.speak
                textSize = 14f
            }
        section.add(speak, h = 52, top = 5)
        section.add(
            button("Save preferences") {
                val opts =
                    Options(
                        model.text.toString().trim(),
                        rules.text.toString(),
                        pace,
                        speak.isChecked,
                    )
                try {
                    opts.validate()
                    getSharedPreferences("local", MODE_PRIVATE)
                        .edit()
                        .putString("model", opts.model)
                        .putString("rules", opts.rules)
                        .putString("pace", pace.name)
                        .putBoolean("speak", opts.speak)
                        .apply()
                    Bar.live?.session?.configure(opts)
                    Toast.makeText(this, "Preferences saved", Toast.LENGTH_SHORT).show()
                    if (intent.getBooleanExtra("settings", false)) moveTaskToBack(true)
                } catch (e: IllegalArgumentException) {
                    Toast.makeText(this, e.message, Toast.LENGTH_LONG).show()
                }
            },
            h = 46,
        )
        content.add(section, top = 22)
        content.add(label("Screen tools", 19, snow, true), top = 25)
        content.add(
            label(
                    "Optional. Text and Ink never read your screen. Guide sends a still image to your local model. Act runs routine inputs automatically and asks before actions it identifies as irreversible. Close sensitive windows first.",
                    15,
                    mute,
                )
                .apply { setLineSpacing(dp(3).toFloat(), 1f) },
            top = 9,
        )
        tools = button("") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        content.add(tools, h = 48, top = 15)
        content.add(
            label(
                "Hold and drag the logo to move the bar. Tap it to fold. Stop cancels the next step. Use × to close.",
                14,
                mute,
            ),
            top = 22,
        )
        if (intent.getBooleanExtra("settings", false)) openSettings()
    }

    private fun openSettings() {
        scroll.post { scroll.smoothScrollTo(0, settings.top) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("settings", false)) openSettings()
    }

    private fun refresh() {
        val running = Bar.live != null
        status.text = if (running) "●  Bar active" else "●  Local only"
        start.text =
            if (running) "Close floating bar"
            else if (Settings.canDrawOverlays(this)) "Start floating bar" else "Enable floating bar"
        tools.text =
            if (Hands.live != null) "Manage screen access" else "Open accessibility settings"
    }

    private fun startBar() {
        startForegroundService(Intent(this, Bar::class.java))
        start.postDelayed({ refresh() }, 250)
        if (
            Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
        )
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
    }

    override fun onResume() {
        super.onResume()
        if (awaitingOverlay && Settings.canDrawOverlays(this)) startBar()
        awaitingOverlay = false
        refresh()
    }
}
