package app.buddy.assistant

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.media.AudioAttributes
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import app.buddy.assistant.Ui.*
import kotlinx.coroutines.*
import skyfall.Draft
import skyfall.Exchange
import skyfall.Notice
import skyfall.Ollama
import skyfall.Options
import java.io.ByteArrayOutputStream
import java.util.Locale

/** Direct local chat is independent of the Linux install, agent accounts and phone control. */
class DirectActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val brain = Ollama()
    private val turns = mutableListOf<Exchange>()
    private var active: Job? = null
    private var generation = 0
    private var listening = false
    private var narrate = false
    private var speech: TextToSpeech? = null
    private var speechReady = false
    private var note = ""
    private var model = Draft.MODEL
    private var windows = true
    private lateinit var messages: LinearLayout
    private lateinit var feed: ScrollView
    private lateinit var options: Button
    private lateinit var send: Button
    private lateinit var mic: Button
    private lateinit var audio: Button
    private lateinit var other: Button
    private lateinit var status: TextView
    internal lateinit var composer: EditText
    private lateinit var welcome: LinearLayout
    private val settings by lazy { getSharedPreferences("direct-local", MODE_PRIVATE) }

    private fun pad(n: Int) = dp(this, n)
    private fun fill(top: Int = 0) = full().apply { topMargin = pad(top) }
    private fun btn(label: String, primary: Boolean = false, action: () -> Unit) =
        button(this, label, primary).apply {
            setPaddingRelative(pad(5), pad(8), pad(5), pad(8))
            setHorizontallyScrolling(false)
            setAutoSizeTextTypeUniformWithConfiguration(11,14,1,android.util.TypedValue.COMPLEX_UNIT_SP)
            minWidth = 0
            minimumWidth = 0
            setOnClickListener { action() }
        }
    private fun edit(label: String, limit: Int) = EditText(this).apply {
        hint = label
        setHintTextColor(MUTED)
        setTextColor(TEXT)
        textSize = 16f
        minLines = 1
        maxLines = 4
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        filters = arrayOf(InputFilter.LengthFilter(limit))
        setPaddingRelative(pad(12), pad(12), pad(12), pad(12))
        background = rounded(this@DirectActivity, CARD2, 16)
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Theme.apply(this)
        windows = settings.getBoolean("windows", true)
        model = settings.getString("model", Draft.MODEL) ?: Draft.MODEL
        val root = column(this).apply {
            setBackgroundColor(BG)
            setPaddingRelative(pad(16), pad(8), pad(16), pad(12))
        }
        val bar = row(this)
        bar.addView(iconButton(this, R.drawable.ms_arrow_back, "Back to chats").apply {
            setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(pad(44),pad(44)))
        bar.addView(title(this, "Local chat", 21).apply {
            isAccessibilityHeading = true
        }, weight1())
        options = btn("Context") { configure() }
        bar.addView(options)
        root.addView(bar, full())
        feed = ScrollView(this).apply { isFillViewport = true }
        messages = column(this).apply { gravity = Gravity.CENTER_VERTICAL }
        feed.addView(messages)
        root.addView(feed, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f))
        welcome = column(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val banner = ImageView(this).apply {
            setImageResource(R.drawable.skyfall_banner)
            contentDescription = "Skyfall"
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(this@DirectActivity, CARD, 20)
            clipToOutline = true
        }
        welcome.addView(banner, fill(12).apply { height = pad(127) })
        welcome.addView(title(this, "Ask in your own words", 22), fill(20))
        welcome.addView(text(this,
            "Ask a question, work through an idea or bring a draft from Windows. This chat uses local Ollama. For coding tools and phone control, return to Chats.",
            15, TEXT2), fill(8))
        welcome.addView(btn("Open a Windows draft…") { pickDraft() },fill(19))
        messages.addView(welcome, full())
        status = text(this, "", 13, MUTED)
        root.addView(status, fill(8))
        composer = edit("Message Skyfall…", Draft.LIMIT)
        composer.contentDescription = "Message Skyfall"
        root.addView(composer, fill(9))
        val tools = row(this)
        mic = btn("Talk") { dictate() }
        audio = btn("Voice off") { toggleAudio() }
        other = btn("Drafts") { drafts() }
        send = btn("Send", true) { if (active == null) submit() else stop() }
        tools.addView(mic, weight1())
        tools.addView(audio, weight1().apply { marginStart = pad(5); weight = 1.24f })
        tools.addView(other, weight1().apply { marginStart = pad(5) })
        tools.addView(send, weight1().apply { marginStart = pad(5) })
        root.addView(tools, fill(9))
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            setBackgroundColor(BG)
            addView(root)
        })
        val initial = state?.getString("draft") ?: intent.getStringExtra("draft")
        if (Draft.valid(initial)) composer.setText(initial)
        status.text = if (Draft.valid(initial)) "Review your draft before sending." else endpoint()
        update()
    }

    private fun endpoint() = (if (windows) "Windows  ·  172.18.112.1" else "Android  ·  127.0.0.1") +
        "  ·  " + if (model == Draft.MODEL) "Qwen3 VL" else model
    private fun update() {
        val busy = active != null
        composer.isEnabled = !busy && !listening
        send.text = if (busy) "Stop" else "Send"
        send.isEnabled = !listening
        options.isEnabled = !busy && !listening
        other.isEnabled = options.isEnabled
        mic.isEnabled = !busy
        mic.text = if (listening) "Done" else "Talk"
        audio.isEnabled = !listening
        audio.text = if (narrate) "Voice on" else "Voice off"
    }
    private fun configure() {
        val panel = column(this).apply { setPadding(pad(19),pad(14),pad(19),pad(18)) }
        var server = windows
        val address = btn("") {}
        fun name() {
            address.text = if (server) "Windows (WSA)  ·  172.18.112.1" else "This Android  ·  127.0.0.1"
        }
        address.setOnClickListener { server = !server; name() }
        name()
        val input = edit("Installed Ollama model",145).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            setText(model)
        }
        val notes = edit("Notes for this session",1200).apply { setText(note) }
        panel.addView(title(this,"Local model",19), full())
        panel.addView(text(this,"Tap to switch servers. Changes start with an empty conversation.",14,TEXT2),fill(6))
        panel.addView(address,fill(10))
        panel.addView(input,fill(10))
        panel.addView(title(this,"Context",16),fill(14))
        panel.addView(notes,fill(7))
        panel.addView(text(this,"Notes stay in memory. Model and server choices are saved on this device.",13,MUTED),fill(9))
        val d = bottomSheet(this,ScrollView(this).apply { addView(panel) })
        panel.addView(btn("Apply",true) {
            val id = input.text.toString().trim()
            if (runCatching { Options(model=id).validate() }.isFailure) {
                input.error = "Enter an installed local Ollama name."
            } else {
                if (server != windows || id != model) clearChat()
                windows = server
                model = id
                note = notes.text.toString().trim()
                settings.edit().putString("model",model).putBoolean("windows",windows).apply()
                status.text = endpoint()
                d.dismiss()
            }
        },fill(14))
        d.show()
    }
    private fun clearChat() {
        turns.clear()
        messages.removeAllViews()
        messages.addView(welcome,full())
        messages.gravity = Gravity.CENTER_VERTICAL
        welcome.visibility = View.VISIBLE
        speech?.stop()
    }
    private fun bubble(user: Boolean, value: String): TextView {
        welcome.visibility = View.GONE
        messages.gravity = Gravity.TOP
        val block = column(this)
        block.background = rounded(this, if (user) USER else CARD, 18)
        block.setPaddingRelative(pad(14),pad(12),pad(14),pad(14))
        block.addView(title(this,if (user) "You" else "Skyfall",13).apply { setTextColor(ACCENT_TEXT) })
        val body = text(this, value, 16, TEXT)
        body.setTextIsSelectable(true)
        block.addView(body,fill(6))
        messages.addView(block,fill(10))
        if (messages.childCount > 33) repeat(2) { messages.removeViewAt(1) }
        tail()
        return body
    }
    private fun tail() { feed.post { feed.fullScroll(View.FOCUS_DOWN) } }
    private fun submit() {
        val prompt = composer.text.toString().trim()
        if (!Draft.valid(prompt)) { status.text = "Enter a question or import a draft."; return }
        speech?.stop()
        val id = ++generation
        bubble(true,prompt)
        val response = bubble(false,"…")
        composer.setText("")
        status.text = "Checking " + endpoint()
        val config = Options(model=model,rules=note,windowsOllama=windows)
        val context = turns.toList()
        active = scope.launch(start=CoroutineStart.LAZY) {
            try {
                withTimeout(180000) {
                    val answer = brain.reply(config,context,prompt) { text ->
                        runOnUiThread {
                            if (generation == id && active != null) {
                                response.text = text
                                status.text = "Writing locally…"
                                tail()
                            }
                        }
                    }
                    if (id != generation) return@withTimeout
                    response.text = answer
                    turns.add(Exchange(prompt,answer))
                    if (turns.size > 8) turns.removeAt(0)
                    status.text = endpoint()
                    tail()
                    if (narrate && speechReady) speech?.speak(answer.take(3500),TextToSpeech.QUEUE_FLUSH,null,"reply")
                }
            } catch (error: Exception) {
                if (id == generation) {
                    status.text = when (error) {
                        is TimeoutCancellationException -> "Ollama timed out. Try again."
                        is Notice -> error.message
                        else -> "Could not read the reply. Check Context and your local server."
                    }
                    response.text = "Incomplete reply"
                    composer.setText(prompt)
                }
            } finally {
                if (id == generation) { active = null; interrupted=null; update() }
            }
        }
        interrupted = { response.text = "Stopped."; composer.setText(prompt) }
        update()
        active?.start()
    }
    private var interrupted: (() -> Unit)? = null
    private fun stop() {
        ++generation
        active?.cancel()
        if (active != null) interrupted?.invoke()
        active = null
        interrupted = null
        speech?.stop()
        status.text = "Stopped. Your request is back in the draft."
        update()
    }
    private fun pickDraft() {
        if (listening || active != null) return
        val open = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("text/plain").addCategory(Intent.CATEGORY_OPENABLE)
        try { startActivityForResult(open,11) } catch (_: Exception) { status.text = "Paste your draft in the composer." }
    }
    private fun drafts() {
        val menu = column(this).apply { setPadding(pad(18),pad(14),pad(18),pad(18)) }
        val sheet = bottomSheet(this,menu)
        menu.addView(title(this,"Move a draft",18))
        menu.addView(text(this,"Only the text in the composer is shared. Check it before choosing another app.",14,MUTED),fill(7))
        menu.addView(btn("Open a text file…") {
            sheet.dismiss()
            pickDraft()
        },fill(12))
        menu.addView(btn("Share draft…") {
            val content = composer.text.toString()
            if (Draft.valid(content)) {
                sheet.dismiss()
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,content)
                startActivity(Intent.createChooser(send,"Share a Skyfall draft"))
            } else composer.error = "Type or paste a draft first."
        }.apply { isEnabled = Draft.valid(composer.text.toString()) },fill(7))
        menu.addView(btn("New conversation") {
            sheet.dismiss()
            AlertDialog.Builder(this).setMessage("Clear the local conversation? Your unsent draft will stay.")
                .setNegativeButton("Cancel",null).setPositiveButton("Clear") { _,_ ->
                    clearChat(); status.text=endpoint()
                }.show()
        },fill(7))
        sheet.show()
    }
    private fun importDraft(value: String) {
        fun applyDraft() {
            composer.setText(value)
            composer.setSelection(composer.length())
            status.text = "Check this draft before sending."
        }
        if (composer.text.isBlank()) applyDraft()
        else AlertDialog.Builder(this).setMessage("Replace your unsent draft?").setNegativeButton("Cancel",null)
            .setPositiveButton("Replace") { _,_ -> applyDraft() }.show()
    }
    @Deprecated("Uses Android's built-in document picker")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode,resultCode,data)
        val uri = data?.data ?: return
        if (requestCode != 11 || resultCode != RESULT_OK || uri.scheme != "content") return
        val current = generation
        scope.launch {
            try {
                val value = withContext(Dispatchers.IO) {
                    requireNotNull(contentResolver.openInputStream(uri)).use { input ->
                        val bytes = ByteArrayOutputStream()
                        val buffer = ByteArray(2048)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            require(bytes.size()+n <= Draft.BYTE_LIMIT)
                            bytes.write(buffer,0,n)
                        }
                        Draft.decode(bytes.toByteArray())
                    }
                }
                if (generation == current && !listening && active == null) importDraft(value)
            } catch (_: Exception) {
                if (generation == current) status.text = "Choose a UTF-8 text draft with up to 6,000 characters."
            }
        }
    }
    private fun dictate() {
        if (listening) { LocalSpeech.finish(); return }
        if (!Voice.micAllowed(this)) { Voice.askMic(this,13); return }
        if (LocalSpeech.active()) { status.text = "Finish the current voice recording first."; return }
        speech?.stop()
        val previous = composer.text.toString()
        listening = true
        status.text = "Listening locally. Tap Done to review."
        update()
        val problem = LocalSpeech.listen(this,object : Voice.Listener {
            override fun onPartial(value: String) {
                if (listening) status.text = value.takeLast(120).ifBlank { "Listening…" }
            }
            override fun onFinal(value: String) {
                if (!listening) return
                listening = false
                val draft = (previous.trimEnd()+" "+value).trim()
                if (Draft.valid(draft)) {
                    composer.setText(draft)
                    composer.setSelection(composer.length())
                    status.text = "Check your words and tap Send."
                } else status.text = "The transcript is too long for this draft."
                update()
            }
            override fun onEnd(message: String?) {
                listening = false
                status.text = message ?: "Dictation stopped."
                update()
            }
        })
        if (problem != null) { listening=false; status.text=problem; update() }
    }
    private fun toggleAudio() {
        narrate = !narrate
        if (!narrate) speech?.stop()
        else if (speech == null) {
            status.text = "Checking installed voices…"
            speech = TextToSpeech(applicationContext) { code ->
                runOnUiThread {
                    val speaker = speech ?: return@runOnUiThread
                    val voice = if (code == TextToSpeech.SUCCESS) speaker.voices?.filter {
                        !it.isNetworkConnectionRequired && it.locale.language == Locale.ENGLISH.language
                    }?.sortedByDescending { it.locale == Locale.getDefault() }?.firstOrNull() else null
                    speechReady = voice != null && speaker.setVoice(voice) == TextToSpeech.SUCCESS
                    if (speechReady) {
                        speaker.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                        status.text = "Using an installed English voice."
                    } else {
                        narrate=false; speaker.shutdown(); speech=null
                        status.text="No installed offline English voice was available."
                    }
                    update()
                }
            }
        }
        update()
    }
    override fun onSaveInstanceState(state: Bundle) {
        state.putString("draft",composer.text.toString())
        super.onSaveInstanceState(state)
    }
    override fun onStop() {
        if (listening) LocalSpeech.cancel()
        if (active != null) stop()
        speech?.stop()
        super.onStop()
    }
    override fun onDestroy() {
        ++generation
        scope.cancel()
        speech?.shutdown(); speech=null
        super.onDestroy()
    }
}
