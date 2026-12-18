package skyfall

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Path
import android.view.Display
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.min
import kotlinx.coroutines.*

class Hands : AccessibilityService() {
    companion object {
        var live: Hands? = null
            private set
    }

    override fun onServiceConnected() {
        live = this
    }

    override fun onDestroy() {
        if (live === this) {
            live = null
            Bar.live?.session?.stop("Screen tools off")
        }
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() {
        Bar.live?.session?.stop()
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val session = Bar.live?.session ?: return false
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) session.escape(event.eventTime)
            else if (session.state.active) session.stop("Keyboard takeover")
        }
        return false
    }

    private fun target(): String {
        if (getSystemService(KeyguardManager::class.java).isDeviceLocked)
            throw Notice("Unlock the phone first.")
        val root = rootInActiveWindow ?: throw Notice("Open a visible app and try again.")
        if (root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.isPassword == true)
            throw Notice("Password field blocked.")
        return "${root.packageName}/${root.windowId}/${getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds}"
    }

    suspend fun frame(): Frame {
        val id = target()
        val bitmap =
            suspendCancellableCoroutine<Bitmap> { cont ->
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(result: ScreenshotResult) {
                            result.hardwareBuffer.use { buffer ->
                                if (!cont.isActive) return
                                val copy =
                                    Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
                                        ?.copy(Bitmap.Config.ARGB_8888, false)
                                if (copy == null)
                                    cont.resumeWithException(Notice("Screen unavailable."))
                                else cont.resume(copy)
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            cont.resumeWithException(
                                Notice("Screen capture blocked or busy. Try again.")
                            )
                        }
                    },
                )
            }
        if (id != target()) {
            bitmap.recycle()
            throw Notice("App changed. Try again.")
        }
        return withContext(Dispatchers.Default) {
            val scale = min(1f, 1440f / maxOf(bitmap.width, bitmap.height))
            val scaled =
                Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * scale).toInt(),
                    (bitmap.height * scale).toInt(),
                    true,
                )
            val pixels =
                IntArray(90 * 150) { i ->
                    // Skip the status and navigation strips, whose clock and connection icons can
                    // change.
                    val c =
                        scaled.getPixel(
                            i % 90 * scaled.width / 90,
                            (i / 90 + 8) * scaled.height / 166,
                        )
                    Color.rgb(Color.red(c) / 8, Color.green(c) / 8, Color.blue(c) / 8)
                }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
            if (scaled !== bitmap) scaled.recycle()
            bitmap.recycle()
            Frame(id, out.toByteArray(), pixels)
        }
    }

    suspend fun applyInput(step: Step, expected: String, pace: Pace) {
        if (expected != target()) throw Notice("App changed. Stopped.")
        val ok =
            when (step.kind) {
                "key" -> step.value == "back" && performGlobalAction(GLOBAL_ACTION_BACK)
                "type" -> {
                    val field = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    if (field == null || !field.isEditable || field.isPassword)
                        throw Notice("Focus a non-password field first.")
                    val old =
                        field.text?.takeUnless { field.isShowingHintText }?.toString().orEmpty()
                    val start =
                        field.textSelectionStart.takeIf { it in 0..old.length } ?: old.length
                    val end = field.textSelectionEnd.takeIf { it in start..old.length } ?: start
                    field.performAction(
                        AccessibilityNodeInfo.ACTION_SET_TEXT,
                        android.os.Bundle().apply {
                            putCharSequence(
                                AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,
                                old.replaceRange(start, end, step.value),
                            )
                        },
                    )
                }
                "tap",
                "scroll" -> {
                    val b = getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
                    val x = step.x * (b.width() - 1) / 1000f
                    val y = step.y * (b.height() - 1) / 1000f
                    val path =
                        Path().apply {
                            moveTo(x, y)
                            if (step.kind == "scroll") {
                                val delta = b.height() * if (step.value == "up") .33f else -.33f
                                lineTo(x, (y + delta).coerceIn(1f, b.height() - 2f))
                            }
                        }
                    val stroke =
                        GestureDescription.StrokeDescription(
                            path,
                            0,
                            if (step.kind == "tap") 60 else pace.millis,
                        )
                    suspendCancellableCoroutine { cont ->
                        val started =
                            dispatchGesture(
                                GestureDescription.Builder().addStroke(stroke).build(),
                                object : GestureResultCallback() {
                                    override fun onCompleted(
                                        gestureDescription: GestureDescription
                                    ) {
                                        cont.resume(true)
                                    }

                                    override fun onCancelled(
                                        gestureDescription: GestureDescription
                                    ) {
                                        cont.resume(false)
                                    }
                                },
                                null,
                            )
                        if (!started) cont.resume(false)
                    }
                }
                else -> false
            }
        if (!ok) throw Notice("The app declined that action.")
    }
}
