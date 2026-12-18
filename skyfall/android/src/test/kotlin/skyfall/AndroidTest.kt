package skyfall

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.*
import android.widget.*
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.*
import org.robolectric.shadows.ShadowSettings

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w412dp-h892dp-xhdpi")
class AndroidTest {
    @Test
    fun practiceWorksWithoutOverlaysOrAccessibility() {
        val controller = Robolectric.buildActivity(Home::class.java).setup()
        val home = controller.get()
        val root = home.findViewById<ViewGroup>(android.R.id.content)
        check(Hands.live == null && Bar.live == null)
        capture(root, 824, 1784, "home")
        val section = (root.getChildAt(0) as ScrollView).getChildAt(0) as LinearLayout
        val practice = section.getChildAt(1) as Practice
        val target = practice.getChildAt(0) as TextView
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
        capture(bar, 784, bar.measuredHeight.coerceAtLeast(320), "bar")
        service.session.stop()
        check(ink.marks.isEmpty())
        controller.destroy()
        check(Bar.live == null)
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
