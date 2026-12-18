package skyfall

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.*
import com.sun.jna.platform.win32.WinUser.*
import java.awt.*
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.swing.JWindow
import kotlin.math.*
import kotlinx.coroutines.*

internal fun previewImage(image: BufferedImage, target: String): Frame {
    val scale = min(1.0, 1440.0 / max(image.width, image.height))
    val small =
        BufferedImage(
            (image.width * scale).roundToInt(),
            (image.height * scale).roundToInt(),
            BufferedImage.TYPE_INT_RGB,
        )
    val g = small.createGraphics()
    g.setRenderingHint(
        RenderingHints.KEY_INTERPOLATION,
        RenderingHints.VALUE_INTERPOLATION_BILINEAR,
    )
    g.drawImage(image, 0, 0, small.width, small.height, null)
    g.dispose()
    val sample =
        IntArray(160 * 90) { i ->
            small.getRGB(i % 160 * small.width / 160, i / 160 * small.height / 90) and 0xf8f8f8
        }
    val out = ByteArrayOutputStream()
    ImageIO.write(small, "jpeg", out)
    return Frame(target, out.toByteArray(), sample)
}

internal class Desktop(
    private val bar: Window,
    private val ink: JWindow,
    private val voice: Voice,
) : Device, Screen {
    private val user = User32.INSTANCE
    private val robot = Robot()
    private val barHandle = HWND(Native.getComponentPointer(bar))
    private var prior: HWND? = null
    private var hiding = false
    private var escapeDown = false
    private var takeoverOrigin: Point? = null
    private val shortcuts =
        mapOf(
            "tab" to listOf(KeyEvent.VK_TAB),
            "enter" to listOf(KeyEvent.VK_ENTER),
            "escape" to listOf(KeyEvent.VK_ESCAPE),
            "back" to listOf(KeyEvent.VK_ALT, KeyEvent.VK_LEFT),
            "ctrl+f" to listOf(KeyEvent.VK_CONTROL, KeyEvent.VK_F),
            "ctrl+a" to listOf(KeyEvent.VK_CONTROL, KeyEvent.VK_A),
            "ctrl+z" to listOf(KeyEvent.VK_CONTROL, KeyEvent.VK_Z),
        )
    override val canMove = true
    override val keys
        get() = shortcuts.keys

    init {
        // WS_EX_TRANSPARENT, WS_EX_LAYERED, WS_EX_NOACTIVATE. Fail closed if hit testing is still
        // active.
        val native = HWND(Native.getComponentPointer(ink))
        val flags = 0x00000020 or 0x00080000 or 0x08000000
        user.SetWindowLong(native, -20, user.GetWindowLong(native, -20) or flags)
        check(user.GetWindowLong(native, -20) and flags == flags) {
            "Unable to enable click-through ink"
        }
        remember()
    }

    private fun remember() {
        val active = user.GetForegroundWindow()
        if (active != null && active != barHandle) prior = active
    }

    private fun pressed(key: Int) = user.GetAsyncKeyState(key) < 0

    fun poll(session: Session) {
        if (!hiding) remember()
        val down = pressed(KeyEvent.VK_ESCAPE)
        if (down && !escapeDown) session.escape(System.nanoTime() / 1_000_000)
        escapeDown = down
        if (!session.state.busy) takeoverOrigin = null
        takeoverOrigin?.let {
            if (cursor().distance(it) > 3) {
                takeoverOrigin = null
                session.stop("Mouse takeover")
            }
        }
    }

    override fun arm() {
        takeoverOrigin = cursor()
    }

    private fun cursor() = MouseInfo.getPointerInfo().location

    private fun target(): String {
        val hwnd = user.GetForegroundWindow()
        if (hwnd == null || hwnd == barHandle)
            throw Notice("Focus an app on the main screen first.")
        val bounds = RECT()
        if (!user.GetWindowRect(hwnd, bounds) || !bounds.toRectangle().intersects(ink.bounds))
            throw Notice("Choose an app on the main display.")
        return "${Pointer.nativeValue(hwnd.pointer)}_${ink.width}_${ink.height}"
    }

    override suspend fun <T> withScreen(action: suspend (Screen) -> T): T {
        if (hiding) throw Notice("Wait for the previous input to stop.")
        hiding = true
        try {
            remember()
            if (user.GetForegroundWindow() == barHandle) {
                val app = prior ?: throw Notice("Focus the target app once, then try again.")
                if (!user.IsWindow(app) || !user.SetForegroundWindow(app))
                    throw Notice("Couldn't restore the target app.")
            }
            ink.isVisible = false
            bar.isVisible = false
            delay(170)
            return action(this)
        } finally {
            hiding = false
            if (bar.isDisplayable) bar.isVisible = true
        }
    }

    override suspend fun observe(): Frame {
        val id = target()
        val bounds = ink.bounds
        val frame =
            withContext(Dispatchers.Default) { previewImage(robot.createScreenCapture(bounds), id) }
        if (target() != id) throw Notice("Window changed. Ask again.")
        return frame
    }

    private fun verify(expected: String) {
        if (target() != expected) throw Notice("Window changed. Stopped.")
        if (listOf(1, 2, 4, 16, 17, 18, 91, 92).any(::pressed))
            throw Notice("Manual input detected. Stopped.")
    }

    override suspend fun perform(action: Step, expectedTarget: String, pace: Pace) {
        verify(expectedTarget)
        val original = cursor()
        if (takeoverOrigin?.distance(original)?.let { it > 3 } == true)
            throw Notice("Mouse takeover")
        takeoverOrigin = null
        when (action.kind) {
            "move",
            "tap",
            "scroll" -> {
                val x = (ink.width - 1) * action.x / 1000
                val y = (ink.height - 1) * action.y / 1000
                var previous = original
                val count = (pace.millis / 16).toInt()
                for (i in 1..count) {
                    delay(16)
                    verify(expectedTarget)
                    if (cursor().distance(previous) > 3) throw Notice("Mouse takeover")
                    val t = i.toDouble() / count
                    val smooth = t * t * (3 - 2 * t)
                    previous =
                        Point(
                            (original.x + (x - original.x) * smooth).roundToInt(),
                            (original.y + (y - original.y) * smooth).roundToInt(),
                        )
                    robot.mouseMove(previous.x, previous.y)
                }
                delay(100)
                verify(expectedTarget)
                if (cursor().distance(previous) > 3) throw Notice("Mouse takeover")
                if (action.kind == "scroll") robot.mouseWheel(if (action.value == "up") -4 else 4)
                else if (action.kind == "tap") {
                    robot.mousePress(InputEvent.BUTTON1_DOWN_MASK)
                    robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
                }
            }
            "type" ->
                for (char in action.value) {
                    delay(18)
                    verify(expectedTarget)
                    if (cursor().distance(original) > 3) throw Notice("Mouse takeover")
                    sendUnicode(char)
                }
            "key" -> {
                val keys = shortcuts.getValue(action.value)
                try {
                    keys.forEach(robot::keyPress)
                } finally {
                    keys.reversed().forEach(robot::keyRelease)
                }
            }
            else -> throw Notice("Input blocked.")
        }
    }

    // KEYEVENTF_UNICODE emits text without placing user data on the system clipboard.
    @Suppress("UNCHECKED_CAST")
    private fun sendUnicode(c: Char) {
        val events = INPUT().toArray(2) as Array<INPUT>
        for ((i, event) in events.withIndex()) {
            event.type = DWORD(INPUT.INPUT_KEYBOARD.toLong())
            event.input.setType(KEYBDINPUT::class.java)
            event.input.ki =
                KEYBDINPUT().apply {
                    wVk = WORD(0)
                    wScan = WORD(c.code.toLong())
                    dwFlags = DWORD(if (i == 0) 4 else 6)
                }
        }
        if (user.SendInput(DWORD(2), events, events.first().size()).toInt() != 2)
            throw Notice("Windows blocked typing.")
    }

    override fun silence() {
        takeoverOrigin = null
        voice.stop()
    }

    override fun speak(text: String) {
        voice.read(text)
    }
}
