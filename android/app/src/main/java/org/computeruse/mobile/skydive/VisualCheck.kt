package org.computeruse.mobile.skydive

import java.nio.ByteBuffer
import kotlin.math.abs

enum class VisualCheck(
    val label: String,
) {
    CHANGED("screen changed"),
    UNCHANGED("no visible change"),
    MISSING("no fresh frame"),
    PENDING("checking screen"),
    NONE(""),
}

/** A transient luminance grid, sampled inside the content area. Never serialized or logged. */
internal class ScreenSample private constructor(
    private val pixels: ByteArray,
) {
    fun differs(other: ScreenSample): Boolean {
        var changes = 0
        for (i in pixels.indices) {
            if (abs((pixels[i].toInt() and 255) - (other.pixels[i].toInt() and 255)) >= 22 &&
                ++changes >= 24
            ) {
                return true
            }
        }
        return false
    }

    companion object {
        private const val COLS = 80
        private const val ROWS = 128

        fun sample(
            luma: ByteBuffer,
            stride: Int,
            width: Int,
            height: Int,
        ): ScreenSample {
            val top = height / 20
            val content = height - 2 * top
            val data = ByteArray(COLS * ROWS)
            for (y in 0 until ROWS) {
                val row = luma.position() + (top + (2 * y + 1) * content / (2 * ROWS)) * stride
                for (x in 0 until COLS) data[y * COLS + x] = luma.get(row + (2 * x + 1) * width / (2 * COLS))
            }
            return ScreenSample(data)
        }
    }
}

internal data class Observation(
    val generation: Long,
    val visibleSince: Long,
    val captureStarted: Long,
    val sample: ScreenSample,
)

/** Match the post-input generation, display visibility interval and capture time, in that order. */
internal class VisualProbe(
    private val before: Observation,
    private val deliveredAt: Long,
) {
    private var changes = 0
    private var lastCapture = -1L
    var result = VisualCheck.MISSING
        private set

    fun accept(frame: Observation): Boolean {
        if (frame.generation != before.generation + 2 || frame.visibleSince != before.visibleSince ||
            frame.captureStarted < deliveredAt + 140L || frame.captureStarted <= lastCapture
        ) {
            return false
        }
        lastCapture = frame.captureStarted
        changes = if (frame.sample.differs(before.sample)) changes + 1 else 0
        result = if (changes >= 2) VisualCheck.CHANGED else VisualCheck.UNCHANGED
        return result == VisualCheck.CHANGED || (frame.captureStarted >= deliveredAt + 750L && changes == 0)
    }
}
