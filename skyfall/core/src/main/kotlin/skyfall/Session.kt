package skyfall

import java.time.ZonedDateTime
import kotlinx.coroutines.*

interface Device {
    val keys: Set<String>
    val canMove: Boolean
        get() = false

    fun arm() {}

    // Capture and input share one interval with the controls out of the way.
    suspend fun <T> withScreen(action: suspend (Screen) -> T): T

    fun silence()

    fun speak(text: String)
}

interface Screen {
    suspend fun observe(): Frame

    suspend fun perform(action: Step, expectedTarget: String, pace: Pace)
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
        val changed =
            settings.windowsOllama != options.windowsOllama ||
            settings.model != options.model ||
                settings.engine != options.engine ||
                settings.engine.cli != null
        options = settings
        stop("Settings saved")
        if (changed) show(state.copy(connected = false))
    }

    fun mode(mode: Mode) {
        stop("")
        val hint =
            when (mode) {
                Mode.CHAT -> "Text only · No screen capture"
                Mode.GUIDE ->
                    if (options.engine == Engine.OLLAMA) "Guide · One screen image per request"
                    else "Guide · Read visible controls"
                Mode.ACT -> "Act · Automatic input · Confirm irreversible actions"
            }
        show(state.copy(mode = mode, message = hint))
    }

    private val available
        get() = state.connected || options.engine == Engine.PHONE

    private val connectHint
        get() =
            if (options.engine.cli != null)
                "Connect ${options.displayName} in the floating bar first."
            else "Connect a local vision model so Skyfall can identify the target and its effect."

    fun connect() {
        if (options.engine == Engine.PHONE)
            return stop("On phone · Try “Read the screen” in Guide or “Tap Search” in Act.")
        val disconnect = state.connected
        stop("")
        if (disconnect) show(ViewState(message = "Disconnected"))
        else
            launch("Checking ${options.displayName}…") {
                vision = brain.connect(options)
                ensureActive()
                show(
                    state.copy(
                        connected = true,
                        busy = false,
                        message =
                            if (vision) "Ready · ${options.displayName}" else "Ready for text only",
                    )
                )
            }
    }

    fun confirm() {
        val oneTime = approval ?: return
        approval = null
        device.arm()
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

    private fun reply(plan: Plan, readAloud: Boolean = true) {
        show(state.copy(busy = false, message = plan.answer, marks = plan.marks))
        if (readAloud && options.speak && plan.answer.isNotBlank()) device.speak(plan.answer)
    }

    private fun local(plan: LocalPlan) {
        reply(plan.result(state, options, ZonedDateTime.now()), LocalAction.STOP !in plan.actions)
    }

    fun submit(raw: String) {
        val task = raw.trim()
        if (task.isEmpty()) return
        stop("")
        if (task.length > 3000) return stop("Keep prompts under 3,000 characters.")
        when (val command = LocalActions.parse(task, device.keys)) {
            is Command.Local -> local(command.plan)
            is Command.Clarify -> reply(Plan(command.message))
            is Command.Select -> mode(command.mode)
            is Command.Link -> {
                if (state.connected == command.connect) local(LocalPlan(listOf(LocalAction.STATUS)))
                else connect()
            }
            Command.Activate -> {
                if (state.mode != Mode.ACT)
                    return reply(Plan("Select Act and ask again to operate an app."))
                if (!available) return reply(Plan(connectHint))
                startTask("Checking target…") { runTask(task) }
            }
            is Command.Input -> {
                val step = command.step
                if (state.mode != Mode.ACT)
                    return reply(Plan("Select Act and ask again to operate an app."))
                if (step.kind == "move" && !device.canMove)
                    return reply(Plan("Pointer movement is available on Windows."))
                startTask("Checking target…") {
                    applyStep(step, null, "", 1)
                    reply(
                        Plan(
                            if (step.kind == "move") "Pointer moved."
                            else "Input applied. The screen changed."
                        )
                    )
                }
            }
            is Command.ClockFollowUp -> {
                val now = ZonedDateTime.now().withNano(0)
                if (!available) return reply(Plan("$now · $connectHint"))
                startTask("Thinking…") { runTask("Local date and time $now. ${command.task}") }
            }
            null -> {
                if (!available)
                    return reply(
                        Plan("Try “What can you do offline?” or connect ${options.displayName}.")
                    )
                startTask("Understanding request…") {
                    // Interpret once before capture, never on model replies or screen contents.
                    val route = brain.interpret(options, task)
                    ensureActive()
                    if (!route.forward) return@startTask local(route)
                    val prompt =
                        if (route.actions.isEmpty()) task
                        else {
                            val facts = route.result(state, options, ZonedDateTime.now()).answer
                            "Local facts from Skyfall\n$facts\nUser request\n$task"
                        }
                    runTask(prompt)
                }
            }
        }
    }

    private fun startTask(message: String, body: suspend CoroutineScope.() -> Unit) {
        if (state.mode == Mode.ACT) device.arm()
        launch(message, body)
    }

    private suspend fun CoroutineScope.runTask(task: String) {
        val mode = state.mode
        if (mode != Mode.CHAT && !vision && options.engine != Engine.PHONE)
            throw Notice("Select a vision model for screen access.")
        val done = mutableListOf<Step>()
        var frame = if (mode == Mode.CHAT) null else device.withScreen { it.observe() }
        while (true) {
            ensureActive()
            show(
                state.copy(
                    message = if (done.isEmpty()) "Thinking…" else "Verifying step ${done.size}…"
                )
            )
            val plan =
                brain.plan(
                    Request(options, mode, task, device.keys, frame, done.toList(), device.canMove)
                )
            ensureActive()
            val step = plan.step ?: return reply(plan)
            if (mode != Mode.ACT || frame == null) throw Notice("Blocked. Act mode is off.")
            if (done.size >= 5) throw Notice("Five steps reached. Review the screen and ask again.")
            frame = applyStep(step, frame, plan.answer, done.size + 1)
            done += step
        }
    }

    private suspend fun CoroutineScope.confirmEffect(step: Step, explanation: String) {
        val waiting = CompletableDeferred<Unit>(coroutineContext.job)
        approval = waiting
        show(
            state.copy(
                busy = false,
                message = "This may be irreversible. $explanation",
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
    }

    private suspend fun CoroutineScope.applyStep(
        step: Step,
        planned: Frame?,
        explanation: String,
        number: Int,
    ): Frame {
        if (step.needsConfirmation(explanation)) confirmEffect(step, explanation)
        // A direct local request has no older frame. A model step must still match its image.
        show(state.copy(message = "Applying step $number…"))
        val fresh =
            device.withScreen { screen ->
                val current = screen.observe()
                ensureActive()
                if (planned != null && !planned.matches(current))
                    throw Notice("Screen changed. Ask again to recheck the target.")
                screen.perform(step, current.target, options.pace)
                current
            }
        ensureActive()
        device.arm()
        // The cursor is absent from desktop screenshots. Desktop.perform verifies its position.
        if (step.kind == "move" && planned == null) return fresh
        delay(450)
        val after = device.withScreen { it.observe() }
        ensureActive()
        if (step.kind != "move" && fresh.matches(after))
            throw Notice("No visible change. Stopped for review.")
        return after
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
