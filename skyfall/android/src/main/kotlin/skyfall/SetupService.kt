package skyfall

import android.app.*
import android.content.Intent
import io.github.joelikeyan.skyfall.R
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class SetupTask {
    INSTALL,
    LOGIN,
    REMOVE,
}

internal data class SetupState(
    val engine: Engine? = null,
    val task: SetupTask? = null,
    val message: String = "",
    val page: LoginPage? = null,
    val error: Boolean = false,
)

/** Keep the user-initiated download or device authorization alive during browser handoff. */
class SetupService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private val codes = Channel<String>(1)

    internal companion object {
        private val current = MutableStateFlow(SetupState())
        val state = current.asStateFlow()
        private var active: SetupService? = null

        fun cancelSetup() {
            if (current.value.task != SetupTask.REMOVE) active?.job?.cancel()
        }

        fun submit(code: String): Boolean {
            val status = current.value
            if (
                status.engine != Engine.ANTIGRAVITY ||
                    status.page == null ||
                    !Regex("""[!-~]{4,2048}""").matches(code) ||
                    active?.codes?.trySend(code)?.isSuccess != true
            )
                return false
            current.value = status.copy(message = "Completing sign-in…", page = null)
            return true
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (job?.isCompleted == false) return START_NOT_STICKY
        val engine =
            Engine.entries.firstOrNull {
                it.cli != null && it.name == intent?.getStringExtra("engine")
            }
        val task = SetupTask.entries.firstOrNull { it.name == intent?.action }
        if (engine == null || task == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("setup", "Agent setup", NotificationManager.IMPORTANCE_LOW)
        )
        val open =
            PendingIntent.getActivity(
                this,
                41,
                Intent(this, Home::class.java).putExtra("settings", true),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        startForeground(
            41,
            Notification.Builder(this, "setup")
                .setSmallIcon(R.drawable.skyfall_status)
                .setContentTitle("Skyfall · ${engine.title}")
                .setContentText("Tap to return to setup")
                .setContentIntent(open)
                .setOngoing(true)
                .build(),
        )
        active = this
        Bar.live?.session?.stop("Agent setup")
        fun show(message: String, page: LoginPage? = null) {
            current.value = SetupState(engine, task, message, page)
        }
        show("Starting…")
        job =
            scope.launch {
                val linux = EmbeddedLinux(applicationContext)
                val result =
                    try {
                        val message =
                            when (task) {
                                SetupTask.INSTALL -> {
                                    linux.install(engine) { show(it) }
                                    "Installed · Sign in to continue."
                                }
                                SetupTask.LOGIN -> {
                                    show("Starting sign-in…")
                                    linux.login(engine, codes) {
                                        show(
                                            if (it.deviceCode == null)
                                                "Sign in with Google, then paste the code here."
                                            else
                                                "Confirm this code in your browser, then return to Skyfall.",
                                            it,
                                        )
                                    }
                                    "Signed in · Save preferences and tap Connect."
                                }
                                SetupTask.REMOVE -> {
                                    show("Removing this agent…")
                                    linux.remove(engine)
                                    "Removed from this phone."
                                }
                            }
                        SetupState(engine, message = message)
                    } catch (_: CancellationException) {
                        SetupState(engine, message = "Setup cancelled.")
                    } catch (failure: Notice) {
                        SetupState(engine, message = failure.message, error = true)
                    } catch (_: Exception) {
                        SetupState(
                            engine,
                            message =
                                "Setup failed. Check storage and your connection, then retry.",
                            error = true,
                        )
                    }
                current.value = result
                active = null
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        job?.cancel()
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        codes.cancel()
        if (active === this) active = null
        super.onDestroy()
    }
}
