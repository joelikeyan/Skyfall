package skyfall

import android.content.Context
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.*
import io.github.joelikeyan.skyfall.R
import kotlin.math.*

val night = Color.rgb(9, 14, 35)
val panel = Color.rgb(21, 29, 57)
val slot = Color.rgb(41, 52, 90)
val periwinkle = Color.rgb(183, 198, 255)
val snow = Color.rgb(245, 248, 254)
val mute = Color.rgb(188, 199, 227)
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
    label(value, 14, if (color == periwinkle || color == coral) night else snow, true).apply {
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
        setImageResource(R.drawable.skyfall)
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
    private var count = 0
    private val lake = BitmapFactory.decodeResource(resources, R.drawable.meteor_lake)
    private val sky = BitmapShader(lake, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { shader = sky }
    private val radius = context.dp(22).toFloat()

    // Center-crop the sky to the rounded card on both software and hardware canvases.
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        val scale = max(w.toFloat() / lake.width, h.toFloat() / lake.height)
        sky.setLocalMatrix(
            Matrix().apply {
                setScale(scale, scale)
                postTranslate((w - lake.width * scale) / 2f, (h - lake.height * scale) / 2f)
            }
        )
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, paint)
    }

    init {
        setWillNotDraw(false)
        val target =
            context.label("Tap here", 17, snow, true).apply {
                gravity = Gravity.CENTER
                round(slot, 13)
                setOnClickListener { text = context.getString(R.string.tapped, ++count) }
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
            context.label("INK TEST", 11, periwinkle, true).apply {
                letterSpacing = .12f
                pad(18, 16)
            },
            LayoutParams(-2, -2, Gravity.TOP),
        )
        addView(
            context.label("Ink lets taps through", 13, snow).apply {
                round(0xCC090E23.toInt(), 14)
                pad(12, 4)
            },
            LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                bottomMargin = context.dp(11)
            },
        )
    }
}
