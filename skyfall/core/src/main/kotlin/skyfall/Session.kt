package skyfall

import kotlinx.coroutines.*

interface Device {
    val keys: Set<String>

    suspend fun observe(): Frame

    suspend fun perform(action: Step, target: String, pace: Pace)

    fun silence()

    fun speak(text: String)
}

data class ViewState(
    val mode: Mode = Mode.CHAT,
    val connected: Boolean = false,
    val busy: Boolean = false,
    val message: String = "",
    val marks: List<Mark> = emptyList(),
    val confirm: Step? = null,
) {
    val active
        get() = busy || confirm != null
}

// UI-thread confined. Cancelling a job invalidates all its observations and outstanding approvals.
class Session(
    private val scope: CoroutineScope,
    private val brain: Brain,
    private val device: Device,
    var options: Options,
    private val render: (ViewState) -> Unit,
) {
    var state = ViewState()
        private set

    private var job: Job? = null
    private var approval: CompletableDeferred<Unit>? = null
    private var vision = false
    private var lastEscape: Long? = null

    private fun show(next: ViewState) {
        state = next
        render(next)
    }

    fun stop(message: String = "Stopped") {
        job?.cancel()
        approval?.cancel()
        approval = null
        device.silence()
        show(ViewState(state.mode, state.connected, message = message))
    }

    fun escape(now: Long) {
        if (lastEscape?.let { now - it in 0..1000 } == true) {
            lastEscape = null
            stop()
        } else lastEscape = now
    }

    fun configure(settings: Options) {
        settings.validate()
        val changed = settings.model != options.model
        options = settings
        stop("Settings saved")
        if (changed) show(state.copy(connected = false))
    }

    fun mode(mode: Mode) {
        stop("")
        val hint =
            when (mode) {
                Mode.CHAT -> "Text only · No screen capture"
                Mode.GUIDE -> "Guide · One screen image per request"
                Mode.ACT -> "Act · Screen checks and approval for each input"
            }
        show(state.copy(mode = mode, message = hint))
    }

    fun connect() {
        val disconnect = state.connected
        stop("")
        if (disconnect) show(ViewState(message = "Disconnected"))
        else
            launch("Checking local model…") {
                vision = brain.connect(options)
                ensureActive()
                show(
                    state.copy(
                        connected = true,
                        busy = false,
                        message = if (vision) "Ready · ${options.model}" else "Ready for text only",
                    )
                )
            }
    }

    fun confirm() {
        val oneTime = approval ?: return
        approval = null
        show(
            state.copy(
                busy = true,
                confirm = null,
                marks = emptyList(),
                message = "Checking target…",
            )
        )
        oneTime.complete(Unit)
    }

    fun submit(raw: String) {
        var task = raw.trim()
        if (task.isEmpty()) return
        stop("")
        val time = "@ff time"
        if (task.equals(time, true) || task.startsWith("$time ", true)) {
            val now = java.time.ZonedDateTime.now().withNano(0).toString()
            val followUp = task.drop(time.length).trim()
            if (followUp.isBlank()) return show(state.copy(message = now))
            task = "Local date and time $now. $followUp"
        } else if (task.startsWith("@")) {
            val answer =
                when (task.lowercase()) {
                    "@ff demo" ->
                        return show(
                            state.copy(marks = demo, message = "Offline ink · Touch passes through")
                        )
                    "@ff clear" -> ""
                    "@ff status" ->
                        if (state.connected) "Connected · ${options.model} · ${state.mode.title}"
                        else "Offline · No capture"
                    "@ff stop" -> "Stopped"
                    else ->
                        "Local actions · @ff demo, @ff clear, @ff status, @ff time, @ff stop, @ff help"
                }
            return show(state.copy(message = answer))
        }
        if (!state.connected) return stop("Connect to Ollama or try @ff demo.")
        if (task.length > 3000) return stop("Keep prompts under 3,000 characters.")
        val mode = state.mode
        if (mode != Mode.CHAT && !vision) return stop("Select a vision model for screen access.")
        launch(if (mode == Mode.CHAT) "Thinking…" else "Looking…") {
            val done = mutableListOf<Step>()
            var frame = if (mode == Mode.CHAT) null else device.observe()
            while (true) {
                ensureActive()
                show(
                    state.copy(
                        message =
                            if (done.isEmpty()) "Thinking…" else "Verifying step ${done.size}…"
                    )
                )
                val plan =
                    brain.plan(Request(options, mode, task, device.keys, frame, done.toList()))
                ensureActive()
                val step = plan.step
                if (step == null) {
                    show(state.copy(busy = false, message = plan.answer, marks = plan.marks))
                    if (options.speak) device.speak(plan.answer)
                    break
                }
                if (mode != Mode.ACT || frame == null) throw Notice("Blocked. Act mode is off.")
                if (done.size >= 5)
                    throw Notice("Five steps reached. Review the screen and ask again.")
                // Every operation, including arbitrary coordinates and single-line typing, needs a
                // human.
                val waiting = CompletableDeferred<Unit>(coroutineContext.job)
                approval = waiting
                show(
                    state.copy(
                        busy = false,
                        message = plan.answer,
                        marks = step.pointer(),
                        confirm = step,
                    )
                )
                try {
                    withTimeout(45_000) { waiting.await() }
                } catch (_: TimeoutCancellationException) {
                    waiting.cancel()
                    throw Notice("Approval expired. Ask again.")
                }
                delay(350)
                val fresh = device.observe()
                ensureActive()
                if (!frame.matches(fresh))
                    throw Notice("Screen changed. Ask again to recheck the target.")
                show(state.copy(message = "Applying step ${done.size + 1}…"))
                device.perform(step, fresh.target, options.pace)
                done += step
                delay(850)
                frame = device.observe()
                ensureActive()
                if (fresh.matches(frame)) throw Notice("No visible change. Stopped for review.")
            }
        }
    }

    private fun launch(message: String, body: suspend CoroutineScope.() -> Unit) {
        show(state.copy(busy = true, message = message))
        job =
            scope.launch {
                try {
                    body()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    ensureActive()
                    approval?.cancel()
                    approval = null
                    show(
                        state.copy(
                            busy = false,
                            confirm = null,
                            marks = emptyList(),
                            message =
                                (e as? Notice)?.message
                                    ?: "Unable to complete that step. Check the app and try again.",
                        )
                    )
                }
            }
    }
}
