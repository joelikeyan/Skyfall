package skyfall

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.Toast

/** Uses Home's existing palette, typography and controls, inside Phone assistant. */
internal class SetupPanel(private val home: Home) {
    private val linux = EmbeddedLinux(home)
    val view =
        home.stack().apply {
            round(night, 16)
            pad(13)
        }
    private var selected = Engine.PHONE
    private val status = home.label("", 14, periwinkle, true)
    private val code =
        home.label("", 21, gold, true).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            isSaveEnabled = false
        }
    private val entry =
        home.field("", "Google verification code").apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            isSaveEnabled = false
            filters = arrayOf(android.text.InputFilter.LengthFilter(2048))
        }
    private val start =
        home.button("", periwinkle) {
            begin(if (linux.installed(selected)) SetupTask.LOGIN else SetupTask.INSTALL)
        }
    private val open =
        home.button("Open browser", periwinkle) {
            val state = SetupService.state.value
            val page = state.page
            if (state.engine == selected && page != null) {
                try {
                    home.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(page.url))
                            .addCategory(Intent.CATEGORY_BROWSABLE)
                    )
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(home, "Install a browser to continue.", Toast.LENGTH_LONG).show()
                }
            }
        }
    private val submit =
        home.button("Finish sign-in") {
            if (SetupService.submit(entry.text.toString().trim())) entry.text.clear()
            else
                Toast.makeText(home, "Paste the verification code from Google.", Toast.LENGTH_SHORT)
                    .show()
        }
    private val cancel = home.button("Cancel") { SetupService.cancelSetup() }
    private val remove =
        home.button("Remove from phone") {
            val agent = selected
            AlertDialog.Builder(home)
                .setTitle("Remove ${agent.title}?")
                .setMessage(
                    "This deletes its Linux files, saved sign-in and local CLI history from Skyfall. Your provider account and other agents stay intact."
                )
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove") { _, _ ->
                    if (agent == selected) begin(SetupTask.REMOVE)
                }
                .show()
        }

    init {
        view.add(status)
        view.add(code, top = 8)
        for (control in listOf(start, open, entry, submit, cancel, remove)) view.add(
            control,
            h = 48,
            top = 8,
        )
    }

    private fun begin(task: SetupTask) {
        if (SetupService.state.value.task != null || selected.cli == null) return
        home.startForegroundService(
            Intent(home, SetupService::class.java)
                .setAction(task.name)
                .putExtra("engine", selected.name)
        )
    }

    fun show(engine: Engine, state: SetupState) {
        selected = engine
        val busy = state.task != null
        if (state.task == SetupTask.LOGIN)
            home.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else home.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        view.visibility = if (engine.cli != null) View.VISIBLE else View.GONE
        if (engine.cli == null) return
        val installed = linux.installed(engine)
        val connected = linux.connected(engine)
        val current = state.takeIf { it.engine == engine }
        val page = current?.page
        status.setTextColor(if (current?.error == true) coral else periwinkle)
        status.text =
            current?.message
                ?: when {
                    connected -> "Sign-in saved · Save preferences and tap Connect."
                    installed -> "Installed · Sign in to continue."
                    else ->
                        "Linux is included. Setup downloads the CLI and packages. Allow at least 1 GB of free space."
                }
        fun View.showIf(enabled: Boolean) {
            visibility = if (enabled) View.VISIBLE else View.GONE
        }
        start.text =
            when {
                !installed -> "Install ${engine.title}"
                connected -> "Check sign-in"
                else -> "Sign in to ${engine.title}"
            }
        start.showIf(!busy)
        remove.showIf(!busy && installed)
        code.text = page?.deviceCode.orEmpty()
        code.showIf(page?.deviceCode != null)
        open.showIf(page != null)
        val google = page != null && engine == Engine.ANTIGRAVITY
        entry.showIf(google)
        if (!google) entry.text.clear()
        submit.showIf(google)
        cancel.showIf(busy && state.task != SetupTask.REMOVE)
    }
}
