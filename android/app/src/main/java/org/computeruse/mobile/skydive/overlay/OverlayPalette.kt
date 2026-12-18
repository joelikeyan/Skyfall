package org.computeruse.mobile.skydive.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.provider.Settings
import android.view.View
import androidx.core.graphics.PathParser
import androidx.core.graphics.withTranslation

internal fun overlayPermissionGranted(context: Context): Boolean = Settings.canDrawOverlays(context)

/** Fixed night palette for overlays floating over arbitrary apps (from Freefall Android design spec). */
internal object OverlayPalette {
    const val SURFACE = 0xFF0B1626.toInt()
    const val LIGHT_CARD = 0xFFF8FAFD.toInt()
    const val BORDER = 0xFF2E3F5C.toInt()
    const val LIGHT_BORDER = 0xFF415163.toInt()
    const val RAISED = 0xFF1A2740.toInt()

    const val TEXT = 0xFFF4F8FF.toInt()
    const val DARK_TEXT = 0xFF141F32.toInt()
    const val MUTED = 0xFF9FB0C8.toInt()
    const val REPLY = 0xFFDCE8F8.toInt()

    const val BLUE = 0xFF73B4FF.toInt()
    const val BRAND_COBALT = 0xFF096BFA.toInt()
    const val ORANGE = 0xFFFF873E.toInt()
    const val BRAND_ORANGE = 0xFFFF702D.toInt()
    const val AMBER = 0xFFF2A33A.toInt()
    const val STOP = 0xFFD63A3A.toInt()
    const val ERROR_BORDER = 0xFFFF8C8C.toInt()

    const val TOGGLE_ON_FILL = 0xFF14325C.toInt()
    const val TOGGLE_ON_BORDER = 0xFF2B5FA6.toInt()
    const val TOGGLE_ON_TEXT = 0xFF9CCBFF.toInt()

    const val FEEDBACK_RING = 0xFF4D9BFF.toInt()
    const val FEEDBACK_HALO = 0xB3FFFFFF.toInt()
    const val FEEDBACK_DOT = 0xFFFF702D.toInt()

    val INK_PALETTE =
        mapOf(
            "primary" to BLUE,
            "cyan" to Color.CYAN,
            "blue" to 0xFF4094FF.toInt(),
            "green" to 0xFF33D973.toInt(),
            "red" to 0xFFFF4040.toInt(),
            "yellow" to 0xFFFFD926.toInt(),
            "orange" to ORANGE,
            "purple" to 0xFFB859FF.toInt(),
            "pink" to 0xFFFF6BB8.toInt(),
            "magenta" to Color.MAGENTA,
            "white" to Color.WHITE,
            "black" to Color.BLACK,
            "gray" to Color.GRAY,
        )
}

/** Lightweight Android View drawing the Computer-Use terminal mark. */
internal class FreefallMarkView(
    context: Context,
) : View(context) {
    private val fPath: Path =
        PathParser.createPathFromPathData(MARK_PATH_DATA).apply {
            fillType = Path.FillType.EVEN_ODD
        }
    private val bluePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = OverlayPalette.BLUE
        }
    private val dotPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = OverlayPalette.BRAND_ORANGE
        }

    var markColor: Int = OverlayPalette.BLUE
        set(value) {
            field = value
            bluePaint.color = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width - paddingLeft - paddingRight, height - paddingTop - paddingBottom).toFloat()
        if (size <= 0f) return
        val scale = size / 128f
        canvas.withTranslation(
            paddingLeft + (width - paddingLeft - paddingRight - size) / 2f,
            paddingTop + (height - paddingTop - paddingBottom - size) / 2f,
        ) {
            scale(scale, scale)
            drawPath(fPath, bluePaint)
            drawCircle(96.5f, 98.5f, 13.5f, dotPaint)
        }
    }

    companion object {
        const val MARK_PATH_DATA =
            "M8,16 H120 V96 H8 Z M16,24 H112 V88 H16 Z M46,104 H82 V112 H46 Z " +
                "M37,37 L58,56 L37,75 L30,68 L44,56 L30,44 Z M64,66 H89 V74 H64 Z"
    }
}
