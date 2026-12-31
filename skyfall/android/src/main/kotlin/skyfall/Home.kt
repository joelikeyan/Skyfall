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
import kotlinx.coroutines.*

fun Context.options(): Options =
    getSharedPreferences("local", Context.MODE_PRIVATE).let {
        Options(
            it.getString("model", null) ?: Options().model,
            it.getString("rules", "").orEmpty(),
            Pace.valueOf(it.getString("pace", "NORMAL")!!),
            it.getBoolean("speak", false),
            Engine.entries.firstOrNull { engine -> engine.name == it.getString("engine", null) }
                ?: if (it.contains("model")) Engine.OLLAMA else Engine.PHONE,
            it.getBoolean("windowsOllama", false),
        )
    }

class Home : Activity() {
    private val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var selected = Engine.PHONE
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
        content.add(Practice(this), h = 182, top = 18)
        val workspace = stack().apply {
            round(panel, 24, slot)
            pad(16)
            add(label("Agent workspace", 19, snow, true))
            add(label("Start a chat or bring a team together. For phone control, choose Skyfall assistant in Accessibility.", 14, mute), top = 4)
            add(button("Open chats", periwinkle) {
                startActivity(Intent(this@Home, app.buddy.assistant.MainActivity::class.java))
            }, h = 48, top = 14)
            val links = stack(true)
            fun link(name: String, screen: Class<*>) {
                links.add(button(name) {
                    startActivity(Intent(this@Home, screen))
                }, w = 0, h = 48, weight = 1f, left = if (links.childCount == 0) 0 else 6)
            }
            link("Files", app.buddy.assistant.FilesActivity::class.java)
            link("Routines", app.buddy.assistant.RoutinesActivity::class.java)
            link("Schedule", app.buddy.assistant.SchedulesActivity::class.java)
            add(links, top = 8)
        }
        content.add(workspace, top = 16)
        content.add(label("Quick tools", 19, snow, true), top = 22)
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
                    "Try “Read the screen” in Guide or “Tap Search” in Act. Both use Screen tools below.",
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
        val saved = options()
        getSharedPreferences("local", MODE_PRIVATE).edit().remove("pairing").apply()
        selected =
            SetupService.state.value.takeIf { it.task != null }?.engine
                ?: Engine.entries.firstOrNull { it.name == state?.getString("selection") }
                ?: saved.engine
        section.add(label("Phone assistant", 19, snow, true))
        val description = label("", 14, mute)
        val model = field(saved.model, "Ollama model tag")
        val windows = CheckBox(this).apply {
            text = "Use Windows Ollama · 172.18.112.1:11434"
            setTextColor(snow)
            isChecked = saved.windowsOllama
            setOnCheckedChangeListener { _, enabled ->
                if (enabled && model.text.toString() == Options().model)
                    model.setText("skyfall-qwen3vl-iq4:latest")
            }
        }
        val setup = SetupPanel(this)
        val choices = mutableMapOf<Engine, TextView>()
        fun select(engine: Engine) {
            selected = engine
            for ((option, view) in choices) {
                view.isSelected = option == engine
                view.round(if (view.isSelected) periwinkle else slot)
                view.setTextColor(if (view.isSelected) night else snow)
            }
            model.visibility = if (engine == Engine.OLLAMA) View.VISIBLE else View.GONE
            windows.visibility = model.visibility
            setup.show(engine, SetupService.state.value)
            description.text =
                when (engine) {
                    Engine.PHONE ->
                        "Offline · Read, point, tap, hold, scroll and type using visible controls. No account or computer needed."
                    Engine.OLLAMA ->
                        "Guide and Act send screenshots over HTTP. Leave Windows off for localhost. Only select Windows on a trusted network after checking the address."
                    else -> {
                        val name =
                            if (engine == Engine.ANTIGRAVITY) "Gemini via Antigravity"
                            else engine.title
                        "$name · Your provider receives prompts and instructions. Guide and Act also share visible screen text and step history. Plan limits or charges may apply."
                    }
                }
        }
        for (agents in
            listOf(
                listOf(Engine.PHONE, Engine.OLLAMA),
                listOf(Engine.CODEX, Engine.OPENCODE),
                listOf(Engine.ANTIGRAVITY, Engine.GROK),
            )) {
            val row = stack(true)
            agents.forEachIndexed { i, agent ->
                val item = button(agent.title) { select(agent) }
                choices[agent] = item
                row.add(item, 0, 44, 1f, left = if (i > 0) 6 else 0)
            }
            section.add(row, top = 8)
        }
        section.add(description, top = 12)
        section.add(model, top = 12)
        section.add(windows, top = 6)
        section.add(setup.view, top = 12)
        ui.launch {
            SetupService.state.collect { progress ->
                choices.values.forEach { it.isEnabled = progress.task == null }
                if (progress.task != null && progress.engine != null && progress.engine != selected)
                    select(progress.engine)
                else setup.show(selected, progress)
            }
        }
        select(selected)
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
                setText(app.buddy.assistant.R.string.offline_voice)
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
                        selected,
                        windows.isChecked,
                    )
                try {
                    require(SetupService.state.value.task == null) { "Finish agent setup first." }
                    require(selected.cli == null || EmbeddedLinux(this).connected(selected)) {
                        "Install and sign in to ${selected.title} first."
                    }
                    opts.validate()
                    getSharedPreferences("local", MODE_PRIVATE)
                        .edit()
                        .putString("engine", selected.name)
                        .putString("model", opts.model)
                        .putBoolean("windowsOllama", opts.windowsOllama)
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
                    "Text and Ink do not capture the screen. Guide and Act use visible controls, or a screenshot for Ollama. Act runs routine inputs automatically and confirms actions identified as irreversible. Close sensitive windows first.",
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
        if (intent.getBooleanExtra("settings", false) || SetupService.state.value.task != null)
            openSettings()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("selection", selected.name)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        ui.cancel()
        super.onDestroy()
    }

    private fun openSettings() {
        scroll.post { scroll.smoothScrollTo(0, settings.top) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra("settings", false) || SetupService.state.value.task != null)
            openSettings()
    }

    private fun refresh() {
        val running = Bar.live != null
        status.text = if (running) "●  Bar active" else "●  ${options().engine.title}"
        start.text =
            if (running) "Close floating bar"
            else if (Settings.canDrawOverlays(this)) "Start floating bar" else "Enable floating bar"
        tools.text =
            if (Hands.live != null) "Skyfall screen tools connected · Manage" else "Enable Skyfall screen tools for the bar"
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
