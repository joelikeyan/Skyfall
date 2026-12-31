package skyfall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.view.*
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*
import app.buddy.assistant.R
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h892dp-xhdpi", application = android.app.Application::class, sdk = [35])
class AndroidTest {
    @Test
    fun workspaceIsTheOnlyLauncher() {
        val app = RuntimeEnvironment.getApplication()
        val pm = app.packageManager
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
            .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            .setPackage(app.packageName)
        val entries = pm.queryIntentActivities(intent, 0)
        check(entries.single().activityInfo.name == "app.buddy.assistant.MainActivity")
        check(pm.resolveContentProvider(app.packageName + ".helper", 0)?.packageName == app.packageName)
        check(pm.resolveContentProvider("app.buddy.assistant.helper", 0) == null)
    }
    @Test
    @Config(sdk = [35])
    fun launcherAndNotificationUseTheMeteorMark() {
        val app = RuntimeEnvironment.getApplication()
        val launcher = app.getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        check(launcher.monochrome != null)
        val icon = ImageView(app)
        icon.setImageDrawable(launcher)
        capture(icon, 192, 192, "launcher")
        val status = checkNotNull(app.getDrawable(R.drawable.skyfall_status))
        status.setBounds(0, 0, 128, 128)
        val mask = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        status.draw(Canvas(mask))
        check(mask.getPixel(0, 0) == 0)
        check(mask.getPixel(43, 77) == android.graphics.Color.WHITE) // Falling star
        check(mask.getPixel(76, 36) == android.graphics.Color.WHITE) // Upper trail
        check(mask.getPixel(76, 44) == 0) // Gap between trails
        check(mask.getPixel(76, 54) == android.graphics.Color.WHITE) // Lower trail
        icon.setImageDrawable(status)
        capture(icon, 96, 96, "status")
    }

    @Test
    fun practiceWorksWithoutOverlaysOrAccessibility() {
        val controller = Robolectric.buildActivity(Home::class.java).setup()
        val home = controller.get()
        val root = home.findViewById<ViewGroup>(android.R.id.content)
        check(Hands.live == null && Bar.live == null)
        capture(root, 824, 1784, "home")
        val section = (root.getChildAt(0) as ScrollView).getChildAt(0) as LinearLayout
        val practice = section.getChildAt(1) as Practice
        val target = practice.touchables.filterIsInstance<TextView>().single()
        val cx = practice.width / 2f
        val cy = practice.height / 2f
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(0, 0, action, cx, cy, 0)
            check(practice.dispatchTouchEvent(event))
            event.recycle()
        }
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        check(target.text.startsWith("Tapped"))
        controller.pause().stop().destroy()
    }

    @Test
    fun offlineBarDrawsAndCloses() {
        ShadowSettings.setCanDrawOverlays(true)
        val controller = Robolectric.buildService(Bar::class.java).create().startCommand(0, 1)
        val service = controller.get()
        check(Bar.live === service)
        val wm = service.getSystemService(WindowManager::class.java)
        val views =
            org.robolectric.shadow.api.Shadow.extract<
                    org.robolectric.shadows.ShadowWindowManagerImpl
                >(
                    wm
                )
                .views
        val ink = views.filterIsInstance<Ink>().single()
        val lp = ink.layoutParams as WindowManager.LayoutParams
        check(lp.alpha <= .8f && lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        val bar = views.filterIsInstance<LinearLayout>().single()
        (bar.getChildAt(1) as LinearLayout).getChildAt(3).performClick()
        check(ink.marks == demo && !service.session.state.connected && Hands.live == null)
        bar.measure(
            View.MeasureSpec.makeMeasureSpec(784, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.AT_MOST),
        )
        capture(bar, 784, bar.measuredHeight, "bar")
        service.heard("Please clear the screen annotations", null)
        check(ink.marks.isEmpty())
        service.heard("Draw a box in the center and point to the top right", null)
        check(ink.marks.map { it.kind } == listOf("box", "arrow"))
        service.heard("Skyfall, stop!", null)
        check(ink.marks.isEmpty() && service.session.state.message == "Stopped")
        controller.destroy()
        check(Bar.live == null)
    }

    @Test
    @Config(sdk = [35])
    fun phoneSnapshotUsesControlsAndOmitsFieldContents() {
        val screen = Rect(0, 0, 400, 800)
        val field =
            AccessibilityNodeInfo().apply {
                setBoundsInScreen(Rect(40, 80, 360, 160))
                isVisibleToUser = true
                isEnabled = true
                isEditable = true
                isFocused = true
                isClickable = true
                hintText = "Search"
                text = "private draft"
            }
        val observed = PhoneScreen.read(field, screen, "window").frame
        check(observed.jpeg.isEmpty())
        val node = observed.controls!!.single()
        check(node.label == "Search" && node.box == Mark("box", 100, 100, 900, 200))
        check(node.focused && node.editable && node.tap)
        field.text = "another draft"
        check(!observed.matches(PhoneScreen.read(field, screen, "window").frame))
        field.isPassword = true
        check(runCatching { PhoneScreen.read(field, screen, "window") }.exceptionOrNull() is Notice)
    }

    @Test
    fun settingsKeepOllamaAndOfferEmbeddedAgentsWithoutKeys() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("local", 0)
        prefs.edit().clear().commit()
        check(app.options().engine == Engine.PHONE)
        prefs.edit().putString("model", "gemma3:12b").putString("pairing", "legacy").commit()
        check(app.options().engine == Engine.OLLAMA)
        val controller = Robolectric.buildActivity(Home::class.java).setup()
        val home = controller.get()
        val root = home.findViewById<ViewGroup>(android.R.id.content)
        fun texts(v: View): List<TextView> =
            when (v) {
                is TextView -> listOf(v)
                is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
                else -> emptyList()
            }
        val controls = texts(root)
        fun click(label: String) =
            check(controls.single { it.text.toString() == label }.performClick())
        click("Codex")
        click("Save preferences")
        check(app.options().engine == Engine.OLLAMA)
        check(!prefs.contains("pairing"))
        check(
            controls.none {
                it.text.contains("runner", true) || it.hint?.contains("pairing", true) == true
            }
        )
        for (agent in Engine.entries.filter { it.cli != null }) {
            click(agent.title)
            check(controls.single { it.text == "Install ${agent.title}" }.isShown)
        }
        click("Codex")
        capture(root, 824, 1784, "agent-home")
        val scroll = root.getChildAt(0) as ScrollView
        val section = (scroll.getChildAt(0) as LinearLayout).getChildAt(6)
        scroll.scrollTo(0, section.top - 24)
        capture(root, 824, 1784, "agent-setup")
        click("Install Codex")
        val request = Shadows.shadowOf(app).nextStartedService
        check(request.component?.className == SetupService::class.java.name)
        check(request.action == "INSTALL" && request.getStringExtra("engine") == "CODEX")
        val linux = EmbeddedLinux(app)
        val dir = File(app.noBackupFilesDir, "linux-codex")
        dir.mkdirs()
        check(linux.installed(Engine.CODEX) && !linux.connected(Engine.CODEX))
        click("Codex")
        check(controls.single { it.text == "Sign in to Codex" }.isShown)
        click("Sign in to Codex")
        val authorization = Shadows.shadowOf(app).nextStartedService
        check(authorization.action == "LOGIN" && authorization.getStringExtra("engine") == "CODEX")
        File(app.noBackupFilesDir, "connected-codex").createNewFile()
        click("Save preferences")
        check(app.options().engine == Engine.CODEX)
        click("On phone")
        click("Save preferences")
        check(app.options().engine == Engine.PHONE)
        kotlinx.coroutines.runBlocking { linux.remove(Engine.CODEX) }
        check(!linux.installed(Engine.CODEX))
        controller.pause().stop().destroy()
        prefs.edit().clear().commit()
    }

    @Test
    fun signInPanelProtectsAndClearsTransientCodes() {
        val controller = Robolectric.buildActivity(Home::class.java).setup()
        val home = controller.get()
        val panel = SetupPanel(home)
        val entry =
            (0 until panel.view.childCount)
                .map { panel.view.getChildAt(it) }
                .filterIsInstance<EditText>()
                .single()
        fun secured() = home.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        val state =
            SetupState(
                Engine.ANTIGRAVITY,
                SetupTask.LOGIN,
                "Sign in",
                LoginPage("https://accounts.google.com/o/oauth2/auth?state=test", null),
            )
        panel.show(Engine.ANTIGRAVITY, state)
        check(secured() && entry.visibility == View.VISIBLE && !entry.isSaveEnabled)
        entry.setText("fake-code")
        panel.show(Engine.ANTIGRAVITY, SetupState())
        check(!secured() && entry.visibility == View.GONE && entry.text.isEmpty())
        controller.pause().stop().destroy()
    }

    @Test
    fun bundledImageExtractsOfflineAndRejectsDamage() {
        val app = RuntimeEnvironment.getApplication()
        val bytes = app.assets.open(Alpine.asset).use { it.readBytes() }
        val target = File(app.cacheDir, "test-linux")
        try {
            Alpine.unpack(bytes, target)
            check(File(target, "bin/busybox").canExecute())
            check(File(target, "etc/alpine-release").readText().trim() == "3.24.2")
            check(
                java.nio.file.Files.readSymbolicLink(File(target, "bin/sh").toPath()) ==
                    java.nio.file.Paths.get("/bin/busybox")
            )
            val repos = File(target, "etc/apk/repositories").readLines()
            check(
                repos.size == 2 &&
                    repos.all { it.startsWith("https://dl-cdn.alpinelinux.org/alpine/v3.24/") }
            )
        } finally {
            Alpine.discard(target)
        }
        bytes[1] = 0
        check(runCatching { Alpine.unpack(bytes, target) }.exceptionOrNull() is Notice)
        check(!target.exists())
    }

    private fun capture(view: View, width: Int, height: Int, name: String) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, width, height)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(night)
        view.draw(canvas)
        val file = File("build/previews/$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
