package skyfall

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*
import kotlin.math.*

val night = Color.rgb(12, 16, 24)
val panel = Color.rgb(24, 30, 42)
val slot = Color.rgb(36, 45, 61)
val mint = Color.rgb(129, 241, 209)
val snow = Color.rgb(245, 248, 254)
val mute = Color.rgb(171, 184, 205)
val gold = Color.rgb(255, 215, 103)
val coral = Color.rgb(255, 154, 151)

fun Context.dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()

fun View.pad(x: Int, y: Int = x) =
    setPadding(context.dp(x), context.dp(y), context.dp(x), context.dp(y))

fun View.round(color: Int, radius: Int = 22, border: Int = 0) {
    background =
        GradientDrawable().also {
            it.setColor(color)
            it.cornerRadius = context.dp(radius).toFloat()
            if (border != 0) it.setStroke(context.dp(1), border)
        }
}

fun Context.stack(horizontal: Boolean = false) =
    LinearLayout(this).apply {
        orientation = if (horizontal) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (horizontal) gravity = Gravity.CENTER_VERTICAL
    }

fun LinearLayout.add(
    child: View,
    w: Int = -1,
    h: Int = -2,
    weight: Float = 0f,
    top: Int = 0,
    left: Int = 0,
) {
    addView(
        child,
        LinearLayout.LayoutParams(
                if (w > 0) context.dp(w) else w,
                if (h > 0) context.dp(h) else h,
                weight,
            )
            .apply {
                topMargin = context.dp(top)
                leftMargin = context.dp(left)
            },
    )
}

fun Context.label(value: String, size: Int = 15, color: Int = snow, strong: Boolean = false) =
    TextView(this).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size.toFloat())
        setTextColor(color)
        if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

fun Context.button(value: String, color: Int = slot, action: () -> Unit) =
    label(value, 14, if (color == mint || color == coral) night else snow, true).apply {
        gravity = Gravity.CENTER
        round(color)
        pad(6, 8)
        isFocusable = true
        setOnClickListener { action() }
    }

fun Context.iconButton(icon: Int, description: String, fill: Int = slot, action: () -> Unit) =
    ImageButton(this).apply {
        setImageResource(icon)
        contentDescription = description
        tooltipText = description
        scaleType = ImageView.ScaleType.CENTER
        round(fill)
        pad(0)
        setOnClickListener { action() }
    }

fun Context.field(value: String, hintText: String, single: Boolean = true) =
    EditText(this).apply {
        setText(value)
        hint = hintText
        textSize = 15f
        setSingleLine(single)
        if (!single) {
            minLines = 2
            maxLines = 5
        }
        setHintTextColor(mute)
        setTextColor(snow)
        round(night, 14)
        pad(12, 10)
    }

fun Context.logo() =
    ImageView(this).apply {
        setImageResource(io.github.joelikeyan.skyfall.R.drawable.skyfall)
        contentDescription = "Skyfall"
    }

class Ink(context: Context) : View(context) {
    var marks = emptyList<Mark>()
        set(value) {
            field = value
            invalidate()
        }

    private val path = Path()
    private val paint =
        android.text.TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }

    override fun onDraw(canvas: Canvas) {
        val d = resources.displayMetrics.density
        fun x(i: Int) = i * width / 1000f
        fun y(i: Int) = i * height / 1000f
        for (m in marks) {
            val a = x(m.x)
            val b = y(m.y)
            val c = x(m.x2)
            val e = y(m.y2)
            if (m.kind == "label") {
                paint.style = Paint.Style.FILL
                paint.textSize = d * 15
                val text =
                    android.text.TextUtils.ellipsize(
                            m.text,
                            paint,
                            width - 32 * d,
                            android.text.TextUtils.TruncateAt.END,
                        )
                        .toString()
                val w = paint.measureText(text) + 24 * d
                val l = a.coerceIn(0f, max(0f, width - w))
                val t = b.coerceIn(0f, max(0f, height - 32 * d))
                paint.color = gold
                canvas.drawRoundRect(l, t, l + w, t + 32 * d, 10 * d, 10 * d, paint)
                paint.color = night
                canvas.drawText(text, l + 12 * d, t + 21 * d, paint)
                continue
            }
            path.reset()
            when (m.kind) {
                "box" -> path.addRoundRect(a, b, c, e, 12 * d, 12 * d, Path.Direction.CW)
                "arrow" -> {
                    path.moveTo(a, b)
                    path.lineTo(c, e)
                    val angle = atan2(e - b, c - a)
                    val len = min(17 * d, hypot(e - b, c - a) * .45f)
                    for (s in listOf(-.55f, .55f)) {
                        path.moveTo(c, e)
                        path.lineTo(c - len * cos(angle + s), e - len * sin(angle + s))
                    }
                }
                "underline" -> {
                    path.moveTo(a, b)
                    path.quadTo((a + c) / 2, (b + e) / 2 + 5 * d, c, e)
                }
            }
            paint.style = Paint.Style.STROKE
            paint.color = 0x85081121.toInt()
            paint.strokeWidth = d * 6
            canvas.drawPath(path, paint)
            paint.color = gold
            paint.strokeWidth = d * 3
            canvas.drawPath(path, paint)
        }
    }
}

// A small practice target under the real ink renderer. Tap it without granting any permissions.
class Practice(context: Context) : FrameLayout(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var count = 0
    private var tint: Shader? = null

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w > 0)
            tint =
                RadialGradient(
                    .32f * w,
                    1.35f * h,
                    .98f * w,
                    0xff285d6a.toInt(),
                    panel,
                    Shader.TileMode.CLAMP,
                )
    }

    init {
        setWillNotDraw(false)
        round(panel)
        clipToOutline = true
        val target =
            context.label("Tap here", 17, snow, true).apply {
                gravity = Gravity.CENTER
                round(slot, 13)
                setOnClickListener {
                    text = context.getString(io.github.joelikeyan.skyfall.R.string.tapped, ++count)
                }
            }
        addView(target, LayoutParams(context.dp(130), context.dp(48), Gravity.CENTER))
        addView(
            Ink(context).apply {
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    if (width == 0 || height == 0) return@addOnLayoutChangeListener
                    val dx = context.dp(72) * 1000 / width
                    val dy = context.dp(31) * 1000 / height
                    marks =
                        listOf(
                            Mark("box", 500 - dx, 500 - dy, 500 + dx, 500 + dy),
                            Mark("arrow", 890, 135, 500 + dx - 25, 500 - dy - 28),
                            Mark("underline", 385, 755, 615, 735),
                        )
                }
            },
            LayoutParams(-1, -1),
        )
        addView(
            context.label("INK TEST", 11, mint, true).apply {
                letterSpacing = .12f
                pad(18, 16)
            },
            LayoutParams(-2, -2, Gravity.TOP),
        )
        addView(
            context.label("Ink lets taps through", 13, mute).apply { pad(10, 14) },
            LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL),
        )
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        paint.shader = tint
        canvas.drawRoundRect(
            0f,
            0f,
            w,
            h,
            context.dp(22).toFloat(),
            context.dp(22).toFloat(),
            paint,
        )
        paint.shader = null
        paint.color = 0x407de3d6
        paint.strokeWidth = resources.displayMetrics.density
        paint.style = Paint.Style.STROKE
        canvas.save()
        canvas.rotate(-16f, w / 2, h / 2)
        for (i in 0..3) {
            canvas.drawOval(-.6f * w, h * (.45f + i * .11f), 1.6f * w, h * 2f, paint)
        }
        canvas.restore()
        paint.style = Paint.Style.FILL
        for (i in 1..54) {
            paint.color = if (i % 4 == 0) 0x99d3f7fc.toInt() else 0x5093b0c7
            canvas.drawCircle(
                w * (i * 47 % 103) / 103f,
                h * (i * i * 37 % 101) / 101f,
                resources.displayMetrics.density * (.5f + i % 3 * .27f),
                paint,
            )
        }
    }
}
