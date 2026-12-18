package org.computeruse.mobile

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import org.computeruse.mobile.assistant.AssistantCuePlayer
import org.computeruse.mobile.assistant.AssistantCueTracker
import org.computeruse.mobile.assistant.HeadsetRequest
import org.computeruse.mobile.auth.ChatGptAccount
import org.computeruse.mobile.auth.ChatGptAccountStore
import org.computeruse.mobile.auth.ChatGptSignIn
import org.computeruse.mobile.auth.SignInState
import org.computeruse.mobile.auth.SubscriptionAccess
import org.computeruse.mobile.control.PortalClient
import org.computeruse.mobile.control.PortalHealth
import org.computeruse.mobile.control.ScreenControlStatus
import org.computeruse.mobile.control.ScreenPoint
import org.computeruse.mobile.control.ScreenPrimitives
import org.computeruse.mobile.control.ScreenRouteStatus
import org.computeruse.mobile.control.ShizukuControlHost
import org.computeruse.mobile.data.FreefallSettings
import org.computeruse.mobile.data.TtsMode
import org.computeruse.mobile.notifications.FreefallNotificationListener
import org.computeruse.mobile.service.FreefallService
import org.computeruse.mobile.service.NotificationSnapshot
import org.computeruse.mobile.service.ServiceCoverage
import org.computeruse.mobile.skydive.AndroidSkydiveSession
import org.computeruse.mobile.skydive.PhoneActionStep
import org.computeruse.mobile.skydive.ScreenRoute
import org.computeruse.mobile.skydive.ScreenWebRtcFactory
import org.computeruse.mobile.skydive.SessionOutcome
import org.computeruse.mobile.skydive.SessionPhase
import org.computeruse.mobile.skydive.SessionResult
import org.computeruse.mobile.skydive.SkydiveAgent
import org.computeruse.mobile.skydive.SkydiveFailure
import org.computeruse.mobile.skydive.SkydiveSignaling
import org.computeruse.mobile.skydive.StartupBudget
import org.computeruse.mobile.skydive.VirtualPreviewFrame
import org.computeruse.mobile.skydive.overlay.overlayPermissionGranted

enum class SessionMode {
    SCREEN_SHARE,
    VOICE_ASSISTANT,
}

internal data class SessionProfile(
    val mode: SessionMode,
    val virtualDisplay: Boolean,
    val forceLiveMic: Boolean,
    val forceTts: Boolean,
    val headset: HeadsetRequest? = null,
)

sealed interface AssistantLaunchResult {
    data class Started(
        val virtualDisplay: Boolean,
        val assistantMode: Boolean = false,
    ) : AssistantLaunchResult

    data object AlreadyActive : AssistantLaunchResult

    data class NeedsSetup(
        val reason: String,
    ) : AssistantLaunchResult
}

enum class SessionLifecycle { IDLE, STARTING, RUNNING, STOPPING }

data class SessionUiState(
    val lifecycle: SessionLifecycle = SessionLifecycle.IDLE,
    val virtualDisplay: Boolean = false,
    val assistantMode: Boolean = false,
    val phase: SessionPhase = SessionPhase.CONNECTING,
    val statusLine: String = "",
    val latestReply: String? = null,
    val steps: List<PhoneActionStep> = emptyList(),
    val effects: Int = 0,
    val micMuted: Boolean = false,
    val speaking: Boolean = false,
    val lastResult: SessionResult? = null,
    val errorBanner: String? = null,
    val micIssue: String? = null,
    val diagnostics: String = "",
) {
    val active get() = lifecycle == SessionLifecycle.STARTING || lifecycle == SessionLifecycle.RUNNING
    val canInterrupt get() =
        lifecycle == SessionLifecycle.RUNNING &&
            (speaking || phase == SessionPhase.ACTING || phase == SessionPhase.THINKING)
}

private class SessionAttempt(
    val profile: SessionProfile,
    host: ShizukuControlHost?,
    allowSharedWake: Boolean,
) {
    val id = SystemClock.elapsedRealtimeNanos()
    val display = if (profile.virtualDisplay) host?.VirtualControl(id, allowSharedWake) else null
    var agent: SkydiveAgent? = null
    var session: AndroidSkydiveSession? = null
    var muted = false
    var releaseHeadset: (() -> Unit)? = null
    var pendingGoal: String? = null
    lateinit var job: Job

    fun clearHeadsetRoute() {
        val release = releaseHeadset ?: return
        releaseHeadset = null
        release()
    }
}

class FreefallController(
    private val app: Context,
    val settings: FreefallSettings,
    val accountStore: ChatGptAccountStore,
    val shizukuHost: ShizukuControlHost?,
    private val webRtcFactory: ScreenWebRtcFactory,
    val backgroundSince: StateFlow<Long?>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val portalHttp by lazy { OkHttpClient() }
    private val signInHelper = ChatGptSignIn(save = accountStore::save)
    private var signInJob: Job? = null

    private val history = app.getSharedPreferences("session_health", Context.MODE_PRIVATE)
    private val mutableSession =
        MutableStateFlow(
            SessionUiState(
                diagnostics = history.getString("events", null).orEmpty(),
                effects = history.getInt("accepted", 0),
                errorBanner =
                    if (history.getBoolean("active", false)) {
                        "A session was interrupted. Check the last actions before giving a new request. Nothing resumed automatically."
                    } else {
                        null
                    },
            ),
        )

    private fun checkpoint(
        events: String,
        accepted: Int,
        active: Boolean,
    ) {
        history.edit {
            putString("events", events)
            putInt("accepted", accepted)
            putBoolean("active", active)
        }
    }

    fun clearHistory() {
        if (current != null) return
        history.edit { clear() }
        mutableSession.value = SessionUiState()
    }

    val sessionState: StateFlow<SessionUiState> = mutableSession.asStateFlow()

    private val mutableScreenControl = MutableStateFlow(ScreenControlStatus())
    val screenControl: StateFlow<ScreenControlStatus> = mutableScreenControl.asStateFlow()

    private val mutableVirtualPreview = MutableStateFlow<VirtualPreviewFrame?>(null)
    val virtualPreview: StateFlow<VirtualPreviewFrame?> = mutableVirtualPreview.asStateFlow()

    val account: StateFlow<ChatGptAccount?> = accountStore.account
    val signInState: StateFlow<SignInState> = signInHelper.state
    val virtualDisplaySupported: Boolean get() = shizukuHost != null

    @Volatile private var current: SessionAttempt? = null
    private val activeProfile get() = current?.profile
    private val keyguard = checkNotNull(app.getSystemService(KeyguardManager::class.java))
    private val power = checkNotNull(app.getSystemService(PowerManager::class.java))
    private val routeErrors = mutableMapOf<String, String>()
    private var virtualDisplayStatus: String? = null
    private var refreshJob: Job? = null

    init {
        shizukuHost?.setOnAccessChanged(::refreshScreenControl)
        val cues = AssistantCueTracker()
        val player = AssistantCuePlayer()
        scope.launch { mutableSession.collect { state -> cues.next(state)?.let(player::play) } }
    }

    fun refreshScreenControl() {
        refreshJob?.cancel()
        refreshJob =
            scope.launch {
                val access = shizukuHost?.accessStatus()
                val routes =
                    settings.current.backends.map { id ->
                        if (id == "portal") {
                            probePortalRoute()
                        } else {
                            probeShizukuRoute(access)
                        }
                    }
                mutableScreenControl.value = ScreenControlStatus(routes, access, virtualDisplayStatus)
            }
    }

    fun startSignIn() {
        if (signInJob?.isActive == true) return
        signInJob = scope.launch { signInHelper.run() }
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        signInJob = null
        signInHelper.reset()
    }

    fun signOut() {
        cancelSignIn()
        endSession()
        accountStore.clear()
        history.edit { clear() }
        mutableSession.value = SessionUiState()
    }

    fun requestShizukuAccess() {
        val host = shizukuHost ?: return
        scope.launch {
            val result = host.requestAccess()
            if (result == ShizukuControlHost.ALLOWED) {
                routeErrors.remove("shizuku")
                routeErrors.remove("shizuku-virtual")
                mutableSession.value = mutableSession.value.copy(errorBanner = null)
            } else {
                if (host.accessStatus() == ShizukuControlHost.ALLOWED) {
                    routeErrors["shizuku"] = result
                }
                mutableSession.value = mutableSession.value.copy(errorBanner = result)
                Toast.makeText(app, result, Toast.LENGTH_LONG).show()
                if (result == ShizukuControlHost.SERVER_STOPPED) {
                    host.openShizukuApp()
                }
            }
            refreshScreenControl()
        }
    }

    fun openShizukuApp() {
        val host = shizukuHost ?: return
        if (!host.openShizukuApp()) {
            mutableSession.value = mutableSession.value.copy(errorBanner = ShizukuControlHost.NOT_INSTALLED)
            Toast.makeText(app, ShizukuControlHost.NOT_INSTALLED, Toast.LENGTH_LONG).show()
        }
    }

    fun restartShizukuHelper() {
        val host = shizukuHost ?: return
        scope.launch {
            val outcome = runCatching { host.restartHelper() }
            if (outcome.isSuccess) {
                routeErrors.remove("shizuku")
                routeErrors.remove("shizuku-virtual")
                mutableSession.value = mutableSession.value.copy(errorBanner = null)
                Toast.makeText(app, "Shizuku helper restarted.", Toast.LENGTH_SHORT).show()
            } else {
                val message = outcome.exceptionOrNull()?.message ?: ShizukuControlHost.SERVER_STOPPED
                routeErrors["shizuku"] = message
                mutableSession.value = mutableSession.value.copy(errorBanner = message)
                Toast.makeText(app, message, Toast.LENGTH_LONG).show()
            }
            refreshScreenControl()
        }
    }

    fun clearErrorBanner() {
        mutableSession.value = mutableSession.value.copy(errorBanner = null)
    }

    fun startOrFollowUp(
        prompt: String?,
        returnToSharedApp: () -> Unit,
    ) {
        val clean = prompt?.trim().orEmpty()
        if (followUp(clean, returnToSharedApp)) return
        val profile =
            SessionProfile(
                mode = SessionMode.SCREEN_SHARE,
                virtualDisplay = settings.current.virtualDisplay && virtualDisplaySupported,
                forceLiveMic = false,
                forceTts = false,
            )
        startSession(clean, profile, returnToSharedApp)
    }

    fun startVoiceAssistant(
        prompt: String? = null,
        returnToSharedApp: () -> Unit = {},
    ) {
        val clean = prompt?.trim().orEmpty()
        if (followUp(clean, returnToSharedApp)) return
        if (!virtualDisplaySupported) {
            mutableSession.value = SessionUiState(errorBanner = "Voice assistant requires Android 13 or later with Shizuku.")
            return
        }
        val profile =
            SessionProfile(
                mode = SessionMode.VOICE_ASSISTANT,
                virtualDisplay = virtualDisplaySupported,
                forceLiveMic = true,
                forceTts = true,
            )
        startSession(clean, profile, returnToSharedApp)
    }

    private fun followUp(
        text: String,
        returnToSharedApp: () -> Unit,
    ): Boolean {
        val attempt = current ?: return false
        if (!mutableSession.value.active) return false
        if (text.isNotBlank()) {
            val agent = attempt.agent
            if (agent == null) attempt.pendingGoal = text else agent.sendFollowUp(text)
        }
        if (!attempt.profile.virtualDisplay) returnToSharedApp()
        return true
    }

    private fun owns(attempt: SessionAttempt) = current === attempt && mutableSession.value.active

    private fun startSession(
        cleanPrompt: String,
        profile: SessionProfile,
        returnToSharedApp: () -> Unit,
    ) {
        if (!accountStore.signedIn) {
            mutableSession.value = mutableSession.value.copy(errorBanner = "Sign in to ChatGPT before starting Computer-Use.")
            return
        }
        val assistantMode = profile.mode == SessionMode.VOICE_ASSISTANT
        val micWanted = profile.forceLiveMic || settings.current.liveMic
        if (profile.virtualDisplay && !lockedOperationAllowed()) {
            mutableSession.value = SessionUiState(errorBanner = LOCKED_SETUP)
            return
        }
        if (current != null) return
        val attempt = SessionAttempt(profile, shizukuHost, settings.current.allowLockedAssistant)
        checkpoint("Starting", 0, true)
        current = attempt
        mutableSession.value =
            SessionUiState(
                lifecycle = SessionLifecycle.STARTING,
                virtualDisplay = profile.virtualDisplay,
                assistantMode = assistantMode,
                statusLine = "Starting Computer-Use…",
                micMuted = !micWanted || !hasMicPermission(),
            )
        attempt.job =
            scope.launch(start = CoroutineStart.LAZY) {
                val budget =
                    StartupBudget(SystemClock::elapsedRealtime, { stage, elapsed ->
                        Log.i(TAG, "Session ${attempt.id} +${elapsed}ms $stage")
                        scope.launch {
                            if (owns(attempt) && mutableSession.value.lifecycle == SessionLifecycle.STARTING) {
                                mutableSession.value = mutableSession.value.copy(statusLine = "$stage…")
                            }
                        }
                    })

                fun startupWatchdog() =
                    scope.launch {
                        delay(budget.remainingMillis)
                        if (owns(attempt) && mutableSession.value.lifecycle == SessionLifecycle.STARTING) {
                            stopAttempt(attempt, budget.failure().message)
                        }
                    }
                var watchdog = startupWatchdog()
                try {
                    val binding = budget.run("Starting the background service", 5_000L) { FreefallService.ensureStarted(app, attempt.id) }
                    if (binding.coverage == ServiceCoverage.NONE) {
                        throw SkydiveFailure("Android did not allow Computer-Use to run in the background.")
                    }
                    if (!binding.microphone && (cleanPrompt.isBlank() || profile.forceLiveMic)) {
                        throw SkydiveFailure(
                            "Android did not allow microphone access. Open Computer-Use and check the microphone permission.",
                        )
                    }
                    if (!owns(attempt)) return@launch
                    attempt.releaseHeadset = profile.headset?.select(app)
                    val session = createSession(attempt, budget)
                    val agent = SkydiveAgent(session)
                    attempt.session = session
                    attempt.agent = agent
                    if (attempt.muted) session.toggleMute()
                    val goal = attempt.pendingGoal ?: cleanPrompt
                    attempt.pendingGoal = null
                    if (!profile.virtualDisplay) returnToSharedApp()
                    val result =
                        agent.run(goal) { progress ->
                            if (owns(attempt)) {
                                val starting = progress.phase == SessionPhase.CONNECTING
                                if (starting) {
                                    watchdog.cancel()
                                    budget.restart()
                                    watchdog = startupWatchdog()
                                } else {
                                    watchdog.cancel()
                                }
                                if (progress.diagnostics != mutableSession.value.diagnostics ||
                                    progress.effects != mutableSession.value.effects
                                ) {
                                    checkpoint(progress.diagnostics, progress.effects, true)
                                }
                                mutableSession.value =
                                    mutableSession.value.copy(
                                        diagnostics = progress.diagnostics,
                                        lifecycle = if (starting) SessionLifecycle.STARTING else SessionLifecycle.RUNNING,
                                        phase = progress.phase,
                                        statusLine = progress.statusLine,
                                        latestReply = progress.latestReply,
                                        steps = progress.steps,
                                        effects = progress.effects,
                                    )
                            }
                        }
                    Log.i(TAG, "Session ${attempt.id} finished outcome=${result.outcome} effects=${result.effects}")
                    if (current === attempt && accountStore.signedIn) {
                        val events = agent.diagnostics + "\n" + result.outcome.name
                        checkpoint(events, result.effects, false)
                        mutableSession.value =
                            SessionUiState(
                                diagnostics = events,
                                latestReply = result.latestReply,
                                steps = result.steps,
                                effects = result.effects,
                                lastResult = result,
                                errorBanner =
                                    mutableSession.value.errorBanner ?: result.summary.takeIf {
                                        result.outcome == SessionOutcome.FAILED || result.outcome == SessionOutcome.UNKNOWN
                                    },
                            )
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w(TAG, "Startup failed during ${budget.stage}: ${error.javaClass.simpleName}")
                    if (owns(attempt)) {
                        mutableSession.value =
                            SessionUiState(errorBanner = (error as? SkydiveFailure)?.message ?: "Computer-Use could not start. Try again.")
                    }
                } finally {
                    watchdog.cancel()
                    attempt.clearHeadsetRoute()
                    if (current === attempt) {
                        current = null
                        if (accountStore.signedIn && history.getBoolean("active", false)) {
                            val events = mutableSession.value.diagnostics + "\nSession ended before completion"
                            checkpoint(events, mutableSession.value.effects, false)
                            mutableSession.value = mutableSession.value.copy(diagnostics = events)
                        }
                        mutableSession.value = mutableSession.value.copy(lifecycle = SessionLifecycle.IDLE, speaking = false)
                        mutableVirtualPreview.value = null
                        FreefallService.stop(app, attempt.id)
                        refreshScreenControl()
                    }
                }
            }
        attempt.job.start()
    }

    private fun stopAttempt(
        attempt: SessionAttempt,
        reason: String? = null,
    ) {
        if (!owns(attempt)) return
        mutableSession.value = mutableSession.value.copy(lifecycle = SessionLifecycle.STOPPING, errorBanner = reason, speaking = false)
        mutableVirtualPreview.value = null
        attempt.agent?.cancel() ?: attempt.job.cancel()
        attempt.session?.deactivate()
        attempt.clearHeadsetRoute()
        FreefallService.stop(app, attempt.id)
    }

    fun endSession() {
        current?.let { stopAttempt(it) }
    }

    fun toggleMute() {
        val attempt = current ?: return
        if (!owns(attempt)) return
        val session = attempt.session
        if (session == null) {
            attempt.muted = !attempt.muted
            mutableSession.value = mutableSession.value.copy(micMuted = attempt.muted)
        } else {
            session.toggleMute()
        }
    }

    fun interruptCurrentOutput() {
        val attempt = current ?: return
        if (!owns(attempt) || mutableSession.value.lifecycle == SessionLifecycle.STARTING) return
        attempt.agent?.interruptCurrentWork()
    }

    private fun lockedOperationAllowed(): Boolean =
        settings.current.allowLockedAssistant || (!keyguard.isKeyguardLocked && !keyguard.isDeviceLocked && power.isInteractive)

    fun isSessionDisplay(displayId: Int): Boolean = current?.display?.displayId == displayId

    internal fun allowsVirtualPanel(displayId: Int): Boolean =
        displayId > 0 && mutableSession.value.active && isSessionDisplay(displayId) && lockedOperationAllowed()

    internal fun onVirtualAppsReady(displayId: Int) {
        if (allowsVirtualPanel(displayId)) current?.display?.onAppsReady(displayId)
    }

    internal fun startFromAssistant(
        fromKeyguard: Boolean,
        headset: HeadsetRequest?,
    ): AssistantLaunchResult {
        val locked = fromKeyguard || keyguard.isKeyguardLocked || keyguard.isDeviceLocked || !power.isInteractive
        if (locked && !settings.current.allowLockedAssistant) return AssistantLaunchResult.NeedsSetup(LOCKED_SETUP)
        if (mutableSession.value.active) return AssistantLaunchResult.AlreadyActive
        if (!accountStore.signedIn) {
            return AssistantLaunchResult.NeedsSetup("Open Computer-Use to sign in to ChatGPT.")
        }
        val handsFree = settings.current.assistantHandsFree
        if (handsFree && !virtualDisplaySupported) {
            return AssistantLaunchResult.NeedsSetup("Voice assistant requires Android 13 or later with Shizuku.")
        }
        if (!handsFree && !settings.current.liveMic) {
            return AssistantLaunchResult.NeedsSetup("Turn on Live microphone in Computer-Use to use voice assistant.")
        }
        if (!hasMicPermission()) {
            return AssistantLaunchResult.NeedsSetup("Open Computer-Use to allow microphone access.")
        }
        val useVirtual =
            if (handsFree) {
                virtualDisplaySupported
            } else {
                settings.current.virtualDisplay && virtualDisplaySupported
            }
        if (locked && !useVirtual) {
            val detail =
                if (!virtualDisplaySupported) {
                    "Locked assistant mode requires Android 13 or later with Shizuku."
                } else {
                    "Enable Voice assistant mode or Virtual display in Computer-Use settings to use Computer-Use while locked."
                }
            return AssistantLaunchResult.NeedsSetup(detail)
        }
        val profile =
            SessionProfile(
                mode = if (handsFree) SessionMode.VOICE_ASSISTANT else SessionMode.SCREEN_SHARE,
                virtualDisplay = useVirtual,
                forceLiveMic = handsFree,
                forceTts = handsFree,
                headset = headset,
            )
        startSession(cleanPrompt = "", profile = profile, returnToSharedApp = {})
        return AssistantLaunchResult.Started(virtualDisplay = useVirtual, assistantMode = handsFree)
    }

    fun sendVirtualTap(
        normX: Float,
        normY: Float,
    ) {
        val frame = mutableVirtualPreview.value ?: return
        val x = (normX.coerceIn(0f, 1f) * (frame.screenWidth - 1)).toInt()
        val y = (normY.coerceIn(0f, 1f) * (frame.screenHeight - 1)).toInt()
        sendPreviewInput(ScreenPrimitives.tap(ScreenPoint(x, y)))
    }

    fun sendVirtualSwipe(
        normStartX: Float,
        normStartY: Float,
        normEndX: Float,
        normEndY: Float,
    ) {
        val frame = mutableVirtualPreview.value ?: return
        val start =
            ScreenPoint(
                (normStartX.coerceIn(0f, 1f) * (frame.screenWidth - 1)).toInt(),
                (normStartY.coerceIn(0f, 1f) * (frame.screenHeight - 1)).toInt(),
            )
        val end =
            ScreenPoint(
                (normEndX.coerceIn(0f, 1f) * (frame.screenWidth - 1)).toInt(),
                (normEndY.coerceIn(0f, 1f) * (frame.screenHeight - 1)).toInt(),
            )
        sendPreviewInput(ScreenPrimitives.swipe(start, end, 300))
    }

    fun sendVirtualGlobal(action: Int) = sendPreviewInput(ScreenPrimitives.global(action))

    private fun sendPreviewInput(command: org.computeruse.mobile.control.PortalCommand) {
        val attempt = current ?: return
        val session = attempt.session ?: return
        if (!owns(attempt) || !attempt.profile.virtualDisplay || mutableVirtualPreview.value == null) return
        scope.launch {
            try {
                session.perform(command) { owns(attempt) && mutableVirtualPreview.value != null }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (owns(attempt)) {
                    Log.w(TAG, "Preview input failed: ${error.javaClass.simpleName}")
                    Toast.makeText(app, "Could not control the virtual display.", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun interruptSession(reason: String) {
        current?.let { stopAttempt(it, reason) }
    }

    fun isSessionActive(): Boolean = mutableSession.value.active

    fun wantsMicrophone(): Boolean {
        val micWanted = activeProfile?.forceLiveMic == true || settings.current.liveMic
        return micWanted && hasMicPermission() && mutableSession.value.active
    }

    fun wantsWakeLock(): Boolean = mutableSession.value.active && mutableSession.value.virtualDisplay

    fun notificationSnapshot(): NotificationSnapshot {
        val state = mutableSession.value
        val virtual = state.virtualDisplay
        val paused = !virtual && backgroundSince.value == null
        val suffix =
            when {
                state.assistantMode -> "Voice assistant"
                virtual -> "Virtual display"
                else -> "Computer-Use"
            }
        val title =
            when {
                paused -> "Paused · open in Computer-Use"
                state.phase == SessionPhase.CONNECTING -> "Connecting · $suffix"
                state.speaking -> "Speaking · $suffix"
                state.phase == SessionPhase.ACTING -> "Acting · $suffix"
                state.micIssue != null -> "Microphone unavailable · $suffix"
                state.phase == SessionPhase.THINKING -> "Thinking · $suffix"
                state.micMuted -> "Mic off · $suffix"
                else -> "Listening · $suffix"
            }
        val details =
            when {
                state.micIssue != null -> {
                    state.micIssue
                }

                state.phase == SessionPhase.CONNECTING -> {
                    state.statusLine
                }

                paused -> {
                    state.latestReply ?: "Sharing paused while Computer-Use is open."
                }

                state.assistantMode -> {
                    state.latestReply
                        ?: state.statusLine.ifBlank { "Listening with virtual display and spoken replies." }
                }

                virtual -> {
                    state.latestReply ?: state.statusLine.ifBlank { "Operating apps on a virtual display." }
                }

                else -> {
                    state.latestReply ?: state.statusLine.ifBlank { "Sharing your screen with Skydive." }
                }
            }
        val micWanted = activeProfile?.forceLiveMic == true || settings.current.liveMic
        val canInterrupt = !paused && state.canInterrupt
        return NotificationSnapshot(
            title = title,
            details = details,
            pausedInApp = paused,
            micMuted = state.micMuted,
            canToggleMic = micWanted && hasMicPermission(),
            canInterrupt = canInterrupt,
        )
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun microphoneProblem(attempt: SessionAttempt): String? =
        when {
            !attempt.profile.forceLiveMic && !settings.current.liveMic -> "The microphone is off in Computer-Use."
            !hasMicPermission() -> "Allow Computer-Use to use the microphone."
            !FreefallService.coversMicrophone(attempt.id) -> "Android did not allow background microphone access."
            else -> null
        }

    private fun createSession(
        attempt: SessionAttempt,
        budget: StartupBudget,
    ): AndroidSkydiveSession {
        val profile = attempt.profile

        fun report(
            name: String,
            error: String?,
        ) {
            scope.launch {
                if (owns(attempt)) {
                    if (error == null) routeErrors.remove(name) else routeErrors[name] = error
                    if (name == "shizuku-virtual") {
                        virtualDisplayStatus = error ?: "Last connection succeeded."
                        mutableScreenControl.value = mutableScreenControl.value.copy(virtualDisplayStatus = virtualDisplayStatus)
                    }
                }
            }
        }
        val current = settings.current
        val virtual = profile.virtualDisplay
        val routes =
            if (virtual) {
                val host = checkNotNull(shizukuHost)
                val display = checkNotNull(attempt.display)
                listOf(
                    ScreenRoute(
                        name = "shizuku-virtual",
                        transport = display,
                        problem = host::unavailableReason,
                        report = { report("shizuku-virtual", it) },
                        capture = display::frame,
                        supportsPinch = true,
                        virtualDisplay = true,
                        prepare = display::open,
                        release = display::close,
                    ),
                )
            } else {
                current.backends.mapNotNull { name ->
                    val report: (String?) -> Unit = { report(name, it) }
                    if (name == "portal") {
                        ScreenRoute(name, portalClient(), ::portalProblem, report)
                    } else {
                        val host = shizukuHost ?: return@mapNotNull null
                        ScreenRoute(name, host.asTransport(), host::unavailableReason, report, host::videoFrame, supportsPinch = true)
                    }
                }
            }
        val signaling =
            SkydiveSignaling(
                access = SubscriptionAccess(accountStore),
                effort = current.effort,
                replies =
                    if (!virtual && overlayPermissionGranted(app)) {
                        SkydiveSignaling.Replies.OVERLAY
                    } else {
                        SkydiveSignaling.Replies.IN_APP
                    },
                virtualDisplay = virtual,
                ttsReplies = profile.forceTts || current.ttsMode != TtsMode.OFF,
                notificationsSummary = {
                    if (virtual && owns(attempt) && lockedOperationAllowed() && settings.current.shareNotificationSummary &&
                        FreefallNotificationListener.isPermissionGranted(app)
                    ) {
                        FreefallNotificationListener.formatPromptSummary()
                    } else {
                        null
                    }
                },
            )
        return AndroidSkydiveSession(
            context = app,
            factory = webRtcFactory,
            signaler = signaling,
            routes = routes,
            settings = settings,
            backgroundSince = backgroundSince,
            forceTts = profile.forceTts,
            headset = profile.headset,
            budget = budget,
            microphone = { microphoneProblem(attempt) },
            unavailable = {
                when {
                    !owns(attempt) -> "This session has ended."
                    virtual && !lockedOperationAllowed() -> LOCKED_SETUP
                    !accountStore.signedIn -> "Computer-Use stopped because you signed out of ChatGPT."
                    else -> null
                }
            },
            onOpenApp = open@{ openSettings ->
                if (!owns(attempt) || keyguard.isKeyguardLocked) return@open
                val intent =
                    Intent(app, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        if (openSettings) putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                    }
                app.startActivity(intent)
            },
            onEndRequested = { if (owns(attempt)) endSession() },
            onMuteChanged = { muted ->
                if (owns(attempt)) mutableSession.value = mutableSession.value.copy(micMuted = muted)
            },
            onMicrophoneIssue = { issue ->
                if (owns(attempt)) mutableSession.value = mutableSession.value.copy(micIssue = issue)
            },
            onSpeakingChanged = { speaking ->
                if (owns(attempt)) mutableSession.value = mutableSession.value.copy(speaking = speaking)
            },
            onPreviewFrame = { frame ->
                scope.launch {
                    if (owns(attempt)) mutableVirtualPreview.value = frame
                }
            },
        )
    }

    private fun portalClient() =
        PortalClient(
            port = settings.current.portalPort,
            token = { settings.portalToken() ?: error("Save Portal's token in Computer-Use settings.") },
            client = portalHttp,
        )

    private suspend fun portalHealth(): PortalHealth? {
        val token = settings.portalToken() ?: return null
        return PortalClient(settings.current.portalPort, { token }, portalHttp).health()
    }

    private suspend fun portalProblem(): String? =
        when (portalHealth()) {
            null -> "Save Portal's token in settings to use Portal."
            PortalHealth.READY -> null
            PortalHealth.UNAUTHORIZED -> "Portal rejected the saved token."
            PortalHealth.UNREACHABLE -> "Portal is not responding on 127.0.0.1:${settings.current.portalPort}."
        }

    private fun probeShizukuRoute(status: String?): ScreenRouteStatus {
        if (status == null) {
            return ScreenRouteStatus("shizuku", "Shizuku", ScreenRouteStatus.Health.SETUP_NEEDED, "Requires Android 11 or later.")
        }
        val errorKey = if (settings.current.virtualDisplay && virtualDisplaySupported) "shizuku-virtual" else "shizuku"
        val lastErr = routeErrors[errorKey]
        return when {
            status != ShizukuControlHost.ALLOWED -> {
                ScreenRouteStatus("shizuku", "Shizuku", ScreenRouteStatus.Health.SETUP_NEEDED, status)
            }

            lastErr != null -> {
                ScreenRouteStatus("shizuku", "Shizuku", ScreenRouteStatus.Health.ERROR, lastErr)
            }

            else -> {
                ScreenRouteStatus("shizuku", "Shizuku", ScreenRouteStatus.Health.READY, status)
            }
        }
    }

    private suspend fun probePortalRoute(): ScreenRouteStatus {
        val problem = portalProblem()
        return when {
            problem == null -> {
                ScreenRouteStatus(
                    "portal",
                    "Portal",
                    ScreenRouteStatus.Health.READY,
                    "Connected on port ${settings.current.portalPort}.",
                )
            }

            !settings.current.hasPortalToken -> {
                ScreenRouteStatus("portal", "Portal", ScreenRouteStatus.Health.SETUP_NEEDED, problem)
            }

            else -> {
                ScreenRouteStatus("portal", "Portal", ScreenRouteStatus.Health.ERROR, problem)
            }
        }
    }

    private companion object {
        const val TAG = "FreefallController"
        const val LOCKED_SETUP = "Unlock your phone and enable Allow use while locked in Computer-Use’s Voice assistant settings."
    }
}
