package org.computeruse.mobile

import android.app.Application
import kotlinx.coroutines.flow.MutableStateFlow
import org.computeruse.mobile.auth.ChatGptAccountStore
import org.computeruse.mobile.control.ShizukuControlHost
import org.computeruse.mobile.data.FreefallSettings
import org.computeruse.mobile.service.FreefallService
import org.computeruse.mobile.service.FreefallServiceHost
import org.computeruse.mobile.service.NotificationSnapshot
import org.computeruse.mobile.skydive.ScreenWebRtcFactory

class FreefallApplication :
    Application(),
    FreefallServiceHost {
    /** Null while Freefall's MainActivity is visible; epoch ms once user leaves Freefall. */
    val backgroundSince = MutableStateFlow<Long?>(0L)

    val settings by lazy { FreefallSettings(this) }
    val accountStore by lazy { ChatGptAccountStore(this) }
    val webRtcFactory by lazy { ScreenWebRtcFactory(this) }

    val shizukuHost: ShizukuControlHost? by lazy {
        ShizukuControlHost(this)
    }

    val controller: FreefallController by lazy {
        FreefallController(
            app = this,
            settings = settings,
            accountStore = accountStore,
            shizukuHost = shizukuHost,
            webRtcFactory = webRtcFactory,
            backgroundSince = backgroundSince,
        )
    }

    override fun onCreate() {
        super.onCreate()
        FreefallService.ensureChannel(this)
    }

    override fun isSessionActive(): Boolean = controller.isSessionActive()

    override fun wantsMicrophone(): Boolean = controller.wantsMicrophone()

    override fun wantsWakeLock(): Boolean = controller.wantsWakeLock()

    override fun notificationSnapshot(): NotificationSnapshot = controller.notificationSnapshot()

    override fun onEndFromNotification() = controller.endSession()

    override fun onToggleMuteFromNotification() = controller.toggleMute()

    override fun onInterruptFromNotification() = controller.interruptCurrentOutput()

    override fun onServiceStoppedUnexpectedly(reason: String) = controller.interruptSession(reason)
}
