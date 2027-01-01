package skyfall

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import app.buddy.assistant.DirectActivity
import java.io.File
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers="w412dp-h892dp-xhdpi",application=Application::class,sdk=[35])
class DirectTest {
    private fun all(root: View): List<View> = listOf(root) +
        if (root is ViewGroup) (0 until root.childCount).flatMap { all(root.getChildAt(it)) } else emptyList()

    @Test fun sharedDraftIsEditableAndIdle() {
        val app = RuntimeEnvironment.getApplication()
        val component = ComponentName(app,DirectActivity::class.java)
        check(!app.packageManager.getActivityInfo(component,0).exported)
        val value = "Can you explain why the stars appear to move?"
        val intent = Intent(app,DirectActivity::class.java).putExtra("draft",value)
        val c = Robolectric.buildActivity(DirectActivity::class.java,intent).setup()
        try {
            val a=c.get()
            check(a.composer.text.toString() == value && a.composer.isEnabled)
            val root = (a.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup).getChildAt(0)
            val labels=all(root).filterIsInstance<Button>().map { it.text.toString() }
            check(labels.containsAll(listOf("Talk","Send","Context","Voice off","Drafts")))
            check(!labels.contains("Stop"))
            for ((width,height) in listOf(824 to 1720,640 to 1120)) {
                root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
                root.layout(0,0,width,height)
                val image = Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
                root.draw(Canvas(image))
                val f=File("build/previews/local-"+width+".png")
                f.parentFile?.mkdirs()
                f.outputStream().use { image.compress(Bitmap.CompressFormat.PNG,100,it) }
                check(a.composer.bottom < height && a.composer.left >= 24)
                for (b in all(root).filterIsInstance<Button>()) {
                    check(b.width > 0 && b.height > 0)
                    check(b.paint.measureText(b.text.toString()) <= b.width - b.compoundPaddingLeft - b.compoundPaddingRight + 2) {
                        "Truncated button at width "+width+" · "+b.text
                    }
                }
            }
        } finally { c.pause().stop().destroy() }
    }

    @Test fun noImplicitActionFromInvalidDraft() {
        val intent = Intent(RuntimeEnvironment.getApplication(),DirectActivity::class.java)
            .putExtra("draft","A\u0000B")
        val c = Robolectric.buildActivity(DirectActivity::class.java,intent).setup()
        try { check(c.get().composer.length()==0 && c.get().composer.isEnabled) }
        finally { c.pause().stop().destroy() }
    }
}
