package org.computeruse.mobile.skydive

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import org.computeruse.mobile.auth.obj
import org.computeruse.mobile.auth.str
import java.util.UUID

enum class SessionPhase {
    CONNECTING,
    LISTENING,
    ACTING,
    THINKING,
}

enum class SessionOutcome {
    COMPLETED,
    CANCELLED,
    FAILED,
    UNKNOWN,
}

data class PhoneActionStep(
    val number: Int,
    val kind: String,
    val detail: String,
    val status: String,
    val durationMs: Long = 0L,
    val backend: String = "",
    val visual: VisualCheck = VisualCheck.NONE,
)

data class SessionProgress(
    val phase: SessionPhase,
    val statusLine: String,
    val latestReply: String? = null,
    val steps: List<PhoneActionStep> = emptyList(),
    val effects: Int = 0,
    val diagnostics: String = "",
)

data class SessionResult(
    val outcome: SessionOutcome,
    val summary: String,
    val effects: Int,
    val steps: List<PhoneActionStep>,
    val latestReply: String? = null,
)

/**
 * Runs one live Skydive session: stays open for spoken and typed follow-ups until the user,
 * the model (`hangup`), or the service ends it. Screen capture runs concurrently with command delivery.
 */
class SkydiveAgent(
    private val session: SkydiveSession,
    private val nanoTime: () -> Long = System::nanoTime,
    private val currentTimeMillis: () -> Long = System::currentTimeMillis,
) {
    private val control = Any()
    private val journal = SessionJournal(nanoTime)
    val diagnostics get() = journal.snapshot()
    private var guard = ReplayGuard()
    private var finished = false
    private var attempts = 0
    private var repeatsBlocked = 0
    private var voiceSession = false
    private var stopForReview = false

    private var nextGoal: String? = null
    private var exchange: Job? = null

    @Volatile private var interrupted = false
    private var execution: Job? = null

    @Volatile var isStopped = false
        private set

    @Volatile var revision = 0L
        private set

    private val steps = mutableListOf<PhoneActionStep>()
    var effects = 0
        private set

    private val inputSummary get() = if (effects == 1) "1 phone input" else "$effects phone inputs"
    private val idle get() = session.microphoneProblem?.let { "Watching the screen. $it" } ?: "Listening and watching"
    private var uncertain = false
    private val acknowledged = mutableMapOf<String, JsonObject>()
    private var sentRevision = 0L
    private var checking = false
    private var unsupported = 0
    private var serviceLabels = 0
    private var answers = 0
    private var drawings = 0
    private var skippedDrawings = 0
    private var latestReply: String? = null
    private var startNanos = 0L
    private var lastInputNtpMillis = 0L
    private var lastVisibleSince: Long? = null

    @Volatile private var connected = false
    private lateinit var commands: SkydiveCommands
    private lateinit var report: (SessionProgress) -> Unit

    fun sendFollowUp(text: String) {
        require(text.isNotBlank())
        replaceExchange(text)
    }

    fun interruptCurrentWork() = replaceExchange("")

    // Commands have no task ID. A different peer is the boundary between requests.
    private fun replaceExchange(goal: String) {
        val old =
            synchronized(control) {
                if (isStopped) return
                nextGoal = goal
                revision++
                val job = exchange ?: return
                if (interrupted) return
                interrupted = true
                job
            }
        session.interrupt()
        old.cancel()
    }

    fun cancel() {
        synchronized(control) {
            isStopped = true
            execution?.cancel()
        }
    }

    suspend fun run(
        goal: String,
        onProgress: (SessionProgress) -> Unit,
    ): SessionResult =
        supervisorScope {
            val work =
                async(start = CoroutineStart.LAZY) {
                    report = onProgress
                    startNanos = nanoTime()
                    journal.event("connecting")
                    progress(SessionPhase.CONNECTING, "Connecting to the phone screen…")
                    runExchanges(goal)
                }
            synchronized(control) {
                check(execution == null)
                execution = work
                if (isStopped) work.cancel()
            }
            try {
                work.await()
            } catch (_: CancellationException) {
                currentCoroutineContext().ensureActive()
                when {
                    !isStopped -> failure("The Skydive connection timed out.")
                    connected -> result(SessionOutcome.COMPLETED, "Session ended after $inputSummary.")
                    else -> result(SessionOutcome.CANCELLED, "Stopped Computer-Use.")
                }
            } catch (_: SkydiveDisconnected) {
                disconnected()
            } catch (_: ClosedReceiveChannelException) {
                disconnected()
            } catch (error: SkydiveFailure) {
                journal.event(if (connected) "session_error" else "startup_failed")
                failure(checkNotNull(error.message))
            } catch (_: Exception) {
                journal.event(if (connected) "session_error" else "startup_failed")
                failure("The Skydive screen connection failed. Check the network and screen control setup.")
            } finally {
                journal.event(if (isStopped) "stopped" else "closed", effects)
                withContext(NonCancellable) {
                    withTimeoutOrNull(SHUTDOWN_TIMEOUT_MILLIS) { work.cancelAndJoin() }
                    withTimeoutOrNull(SHUTDOWN_TIMEOUT_MILLIS) { session.close() }
                }
            }
        }

    private suspend fun runExchanges(goal: String): SessionResult {
        var initial = true
        var original = goal
        var request = goal
        while (true) {
            currentCoroutineContext().ensureActive()
            val replacement =
                synchronized(control) {
                    sentRevision = revision
                    interrupted = false
                    nextGoal.also { nextGoal = null }
                }
            if (replacement != null) {
                if (uncertain) return failure("Check the previous input before continuing.")
                resetTask()
                original = replacement
                request = replacement
                progress(SessionPhase.CONNECTING, "Connecting a fresh session…")
            }
            val first = initial
            initial = false
            try {
                val display = if (first) session.connect(request) else session.reconnect(request)
                commands = SkydiveCommands(display, supportsPinch = session.supportsPinch)
                connected = true
                journal.event("connected", attempts)
                try {
                    return receiveCommands()
                } finally {
                    synchronized(control) { exchange = null }
                    commands.releaseModifiers()
                    commands.discardDrag()
                }
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                if (sentRevision == revision) throw cancelled
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                if (uncertain || stopForReview) return failure("Check the last phone input before continuing.")
                if (sentRevision != revision) continue
                val cause =
                    when (error) {
                        is RecoverableSessionError -> error.category
                        is ClosedReceiveChannelException -> "disconnected"
                        else -> throw error
                    }
                journal.event(cause, effects)
                if (checking || finished) {
                    journal.event(if (checking) "safety_pending" else "finished")
                    return if (finished && !checking) {
                        result(SessionOutcome.COMPLETED, "Task ended. No actions were replayed.")
                    } else {
                        failure("The connection ended during a safety check. Review the screen before continuing.")
                    }
                }
                if (attempts >= RETRY_DELAYS.size) {
                    journal.event("retry_exhausted", attempts)
                    return failure("Connection lost ($cause) after $attempts retries. Review the saved steps.")
                }
                voiceSession = voiceSession || session.voiceUsed
                session.interrupt()
                guard.onRecovery()
                if (voiceSession) journal.event("voice_reset")
                request = if (voiceSession) "" else recoveryRequest(original, steps, effects)
                val wait = RETRY_DELAYS[attempts++]
                journal.event("retry", attempts)
                progress(SessionPhase.CONNECTING, "Reconnecting $attempts of ${RETRY_DELAYS.size} · $effects inputs retained")
                delay(wait)
                currentCoroutineContext().ensureActive()
            }
        }
    }

    private fun resetTask() {
        steps.clear()
        effects = 0
        drawings = 0
        skippedDrawings = 0
        serviceLabels = 0
        acknowledged.clear()
        checking = false
        latestReply = null
        answers = 0
        unsupported = 0
        lastVisibleSince = null
        lastInputNtpMillis = 0
        guard = ReplayGuard()
        attempts = 0
        repeatsBlocked = 0
        finished = false
        stopForReview = false
        voiceSession = false
        journal.reset()
        journal.event("superseded")
    }

    private suspend fun receiveCommands(): SessionResult =
        coroutineScope {
            val job = checkNotNull(coroutineContext[Job])
            synchronized(control) {
                // A newer request arrived while negotiation was suspended.
                if (sentRevision != revision) {
                    interrupted = true
                    session.interrupt()
                    throw CancellationException("Superseded request")
                }
                interrupted = false
                exchange = job
            }
            progress(SessionPhase.LISTENING, if (voiceSession) "Reconnected. Speak the remaining request." else idle)
            val video =
                launch {
                    session.stream()
                    throw SkydiveFailure("Computer-Use stopped receiving screen frames.")
                }
            try {
                var terminal: SessionResult? = null
                while (terminal == null) {
                    currentCoroutineContext().ensureActive()
                    terminal = receive(Json.parseToJsonElement(session.events.receive()).jsonObject)
                }
                terminal
            } finally {
                video.cancel()
            }
        }

    private fun result(
        outcome: SessionOutcome,
        summary: String,
    ) = if (uncertain) {
        SessionResult(
            SessionOutcome.UNKNOWN,
            "Computer-Use lost the result of a phone input. Check the screen before retrying.",
            effects,
            steps.toList(),
            latestReply,
        )
    } else if (outcome == SessionOutcome.COMPLETED && effects == 0 && answers == 0 && serviceLabels == 0 && drawings == 0) {
        val detail =
            session.streamProblem?.let { "$it." } ?: if (skippedDrawings > 0) "No drawings could be shown." else "No reply received."
        SessionResult(outcome, "$summary $detail", effects, steps.toList(), latestReply)
    } else {
        SessionResult(outcome, summary, effects, steps.toList(), latestReply)
    }

    private fun failure(reason: String) =
        result(
            SessionOutcome.FAILED,
            if (effects > 0) "$reason Earlier inputs ($effects) may have changed the phone." else reason,
        )

    private fun disconnected(event: JsonObject? = null): SessionResult {
        val reason = event?.code("reason")
        return when {
            event == null -> failure("Skydive disconnected.")
            reason?.endsWith("_error") == true -> failure("Skydive closed the session ($reason).")
            else -> result(SessionOutcome.COMPLETED, "Skydive closed the session${reason?.let { " ($it)" }.orEmpty()} after $inputSummary.")
        }
    }

    private fun JsonObject.code(vararg keys: String): String? {
        val source = obj("error") ?: this
        return keys.firstNotNullOfOrNull { key -> source.str(key)?.takeIf { it != "error" && CODE.matches(it) } }
    }

    private fun progress(
        phase: SessionPhase,
        message: String,
    ) = report(SessionProgress(phase, message, latestReply, steps.toList(), effects, diagnostics))

    private fun send(
        type: String,
        fields: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
    ): String {
        val eventId = "evt_" + UUID.randomUUID().toString().replace("-", "")
        val event =
            buildJsonObject {
                put("event_id", eventId)
                put("type", type)
                fields()
            }.toString()
        if (event.toByteArray().size > 65536) throw SkydiveFailure("The Skydive message exceeded its 64 KiB protocol limit.")
        if (!session.send(event)) throw SkydiveDisconnected()
        return eventId
    }

    private suspend fun receive(event: JsonObject): SessionResult? {
        currentCoroutineContext().ensureActive()
        if (interrupted || isStopped) return null
        if (event.isInternalError()) throw RecoverableSessionError("internal_error")
        when (event.str("type")) {
            "computer.safety.started" -> {
                journal.event("safety_check")
                checking = true
                progress(SessionPhase.THINKING, "Checking the action…")
            }

            "computer.safety.finished" -> {
                if (event.str("outcome") == "blocked") {
                    val reason = "Computer-Use stopped. OpenAI blocked an action."
                    journal.event("safety_block")
                    session.showStopReason(reason)
                    return failure(reason)
                }
                checking = false
            }

            "computer.commands" -> {
                return batch(event["updates"] as? JsonArray ?: return failure("Skydive sent an invalid command batch."))
            }

            "annotations.clear" -> {
                session.draw(commands.clearInk().ink)
            }

            "computer.label.updated" -> {
                val text = event.displayText() ?: event.obj("label")?.displayText()
                if (text != null) serviceLabels++
                if (session.overlayProblem == null) session.showLabel(text)
                if (answers == 0 && text != null) {
                    latestReply = text
                    session.showReply(text)
                }
                spoken(text)
            }

            "error" -> {
                journal.event("session_error")
                val code = event.code("code", "type", "reason")
                return failure("Skydive reported a session error${code?.let { " ($it)" }.orEmpty()}.")
            }

            "session.closed" -> {
                return disconnected(event)
            }
        }
        return null
    }

    private suspend fun batch(updates: JsonArray): SessionResult? {
        val results = mutableListOf<JsonObject>()
        var terminal: SessionResult? = null
        val precedingBatch = lastInputNtpMillis
        val previousEffects = effects
        val fresh = session.frameAfterInput
        var broken = false
        for (update in updates) {
            currentCoroutineContext().ensureActive()
            val item = update.jsonObject
            if (item.str("op") != "ready") continue
            val id = item.str("command_id")?.takeIf(String::isNotBlank) ?: return failure("Skydive sent a command without an ID.")
            val previous = acknowledged[id]
            if (previous != null) {
                journal.event("duplicate_id", effects)
                results += previous
                if (previous.str("status") != "succeeded") broken = true
                continue
            }
            val command = item.obj("command") ?: return failure("Skydive sent a command without a body.")
            val capture = (item["input_video_capture_ntp_ms"] as? JsonPrimitive)?.longOrNull ?: 0
            val visibleSince = session.visibleSinceMillis
            if (lastVisibleSince != visibleSince) {
                commands.discardDrag()
                lastVisibleSince = visibleSince
            }
            val stale = visibleSince == null || (capture > 0 && capture < maxOf(precedingBatch, visibleSince + NTP_EPOCH_MILLIS))
            var output: String? = null
            var succeeded = false
            val type = command.str("type").orEmpty()
            val needsFrame = type in POINTER_COMMANDS || commands.isLocalGesture(command)
            val ready = !needsFrame || (fresh && previousEffects == effects)
            val drawing = type.isSkydiveDrawing()
            val current =
                if (drawing) {
                    visibleSince != null || command.displayText() != null || session.overlayProblem == null
                } else {
                    !broken && ready && !stale
                }
            if (current && !checking && sentRevision == revision && !interrupted) {
                try {
                    val action = commands.parse(command)
                    succeeded = true
                    when (action) {
                        is ScreenCommand.Draw -> {
                            deliver(action.ink)
                        }

                        is ScreenCommand.Input -> {
                            if (guard.duplicate(action.command) || (finished && !session.voiceUsed)) {
                                journal.event("duplicate_action", effects)
                                steps += PhoneActionStep(steps.size + 1, type.removePrefix("computer."), "Repeat prevented", "duplicate")
                                succeeded = false
                                progress(SessionPhase.LISTENING, "Skipped a repeated action. Checking the screen…")
                                if (++repeatsBlocked >= 3) {
                                    terminal = failure("Repeated actions stopped. Check the screen and give the remaining instruction.")
                                }
                            } else {
                                repeatsBlocked = 0
                                session.moveCursor(commands.x, commands.y)
                                // A requested double/triple tap is a single gesture. Check the resulting screen once.
                                succeeded = perform(action, type)
                                if (stopForReview) {
                                    terminal = failure("No fresh frame after the input. Review the phone before continuing.")
                                }
                            }
                        }

                        is ScreenCommand.Wait -> {
                            progress(SessionPhase.ACTING, "Waiting…")
                            delay(action.millis)
                            progress(SessionPhase.LISTENING, idle)
                        }

                        ScreenCommand.Move -> {
                            session.moveCursor(commands.x, commands.y)
                        }

                        ScreenCommand.Inspect -> {
                            output = "Android (${commands.x}, ${commands.y})"
                        }

                        ScreenCommand.Finished -> {
                            finished = true
                            journal.event("finished", effects)
                            commands.releaseModifiers()
                            commands.discardDrag()
                        }

                        ScreenCommand.Hangup -> {
                            finished = true
                            terminal = result(SessionOutcome.COMPLETED, "Skydive ended the session after $inputSummary.")
                        }
                    }
                } catch (error: RecoverableSessionError) {
                    throw error
                } catch (error: SkydiveFailure) {
                    succeeded = false
                    terminal = failure(checkNotNull(error.message))
                } catch (error: IllegalArgumentException) {
                    if (uncertain) throw error
                    succeeded = false
                    commands.discardDrag()
                    val kind = type.removePrefix("computer.").takeIf(CODE::matches) ?: "unrecognized"
                    val skipped = "Skipped $kind" + (error as? SkydiveRejected)?.let { ": ${it.reason}" }.orEmpty()
                    if (drawing) skippedDrawings++
                    journal.event("unsupported")
                    steps += PhoneActionStep(steps.size + 1, kind, skipped, "unsupported")
                    if (++unsupported >= UNSUPPORTED_LIMIT) {
                        terminal = failure("Skydive sent $UNSUPPORTED_LIMIT inputs in a row that this phone cannot perform.")
                    } else if (!drawing || command.displayText() == null) {
                        progress(SessionPhase.LISTENING, skipped)
                    }
                }
                if (succeeded) unsupported = 0
            } else {
                if (stale || !ready) journal.event("stale_frame", effects)
                commands.discardDrag()
                if (drawing) skippedDrawings++
            }
            if (!succeeded) broken = true
            val receipt =
                buildJsonObject {
                    put("command_id", id)
                    put("status", if (succeeded) "succeeded" else "failed")
                    put("timestamp", (nanoTime() - startNanos) / 1000)
                    if (succeeded) {
                        output?.let { put("output", it) }
                    } else {
                        put("code", "execution_failed")
                    }
                }
            acknowledged[id] = receipt
            results += receipt
            if (terminal != null) break
        }
        currentCoroutineContext().ensureActive()
        if (results.isNotEmpty()) {
            try {
                send("computer.command.results") {
                    put("results", JsonArray(results))
                    put("held_modifiers", JsonArray(commands.heldModifiers.map(::JsonPrimitive)))
                }
            } catch (error: SkydiveDisconnected) {
                if (terminal == null) throw error
            }
        }
        return terminal
    }

    private suspend fun deliver(ink: SkydiveInk) {
        val mark = ink as? SkydiveInk.Mark
        mark?.label?.let {
            answers++
            latestReply = it
            session.showReply(it)
            spoken(it)
        }
        if (mark != null) {
            session.overlayProblem?.let {
                if (mark.label != null) return
                throw SkydiveRejected(it)
            }
        }
        session.draw(ink)?.let { throw SkydiveRejected(it) }
        if (mark != null) drawings++
    }

    private suspend fun perform(
        action: ScreenCommand.Input,
        type: String,
    ): Boolean {
        currentCoroutineContext().ensureActive()
        val rev = sentRevision
        val visibility = session.visibleSinceMillis ?: return false

        fun current() = !isStopped && !interrupted && rev == revision && session.visibleSinceMillis == visibility
        if (!current() || !session.frameAfterInput) return false
        val before = nanoTime()
        var status = "not_dispatched"
        var visual = VisualCheck.NONE
        var accepted = 0
        try {
            action.visual?.let { session.showInput(it) }
            currentCoroutineContext().ensureActive()
            if (!current()) return false
            journal.event("input_pending", effects + 1)
            progress(SessionPhase.ACTING, action.detail)
            val sent =
                withContext(NonCancellable) {
                    if (!current()) return@withContext false
                    uncertain = true
                    status = "outcome_unknown"
                    val delivered = session.perform(action.command, action.count, ::current)
                    uncertain = false
                    if (delivered) {
                        effects += action.count
                        accepted = action.count
                        lastInputNtpMillis = currentTimeMillis() + NTP_EPOCH_MILLIS
                        status = "ok"
                        visual = VisualCheck.PENDING
                    } else {
                        status = "not_dispatched"
                    }
                    delivered
                }
            if (!sent) return false
            currentCoroutineContext().ensureActive()
            progress(SessionPhase.THINKING, "Checking the screen…")
            visual = session.checkInput()
            guard.record(action.command, visual)
            if (visual == VisualCheck.MISSING) {
                journal.event("review_required", effects)
                stopForReview = true
                return false
            }
            return true
        } catch (error: SkydiveDisconnected) {
            // The Android adapter checks the peer before entering the transport.
            if (accepted == 0) {
                uncertain = false
                status = "not_dispatched"
            }
            throw error
        } finally {
            if (accepted > 0 && visual == VisualCheck.PENDING) stopForReview = true
            val step =
                PhoneActionStep(
                    number = steps.size + 1,
                    kind = action.kind ?: type.removePrefix("computer."),
                    detail = if (action.count > 1) "${action.detail} ×${action.count}" else action.detail,
                    status = status,
                    durationMs = (nanoTime() - before) / 1_000_000,
                    backend = session.backend,
                    visual = visual,
                )
            steps += step
            journal.step(step)
            if (!interrupted && !isStopped) progress(SessionPhase.LISTENING, idle)
        }
    }

    private fun spoken(text: String?) {
        val line = text?.replace(Regex("\\s+"), " ")?.trim()?.takeIf { it.isNotEmpty() } ?: return
        progress(SessionPhase.LISTENING, if (line.length > SPOKEN_LIMIT) line.take(SPOKEN_LIMIT - 1) + "…" else line)
    }

    private companion object {
        val RETRY_DELAYS = longArrayOf(750L, 2_000L)
        const val NTP_EPOCH_MILLIS = 2_208_988_800_000L
        const val UNSUPPORTED_LIMIT = 20
        const val SPOKEN_LIMIT = 160
        const val SHUTDOWN_TIMEOUT_MILLIS = 3_000L
        val POINTER_COMMANDS = setOf("computer.click", "computer.scroll", "computer.drag", "computer.release")
        val CODE = Regex("[A-Za-z0-9_.:-]{1,64}")
    }
}
