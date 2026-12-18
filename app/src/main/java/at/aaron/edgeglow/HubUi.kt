package at.aaron.edgeglow

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** Gemeinsames Design des Hubs (dunkel, große Kacheln, runde Zurück-Taste). */
object HubUi {
    val BG = Color.BLACK
    val CARD = Color.parseColor("#1C1C1E")
    val CARD_STROKE = Color.parseColor("#232327")
    val TEXT = Color.parseColor("#F2F2F7")
    val DIM = Color.parseColor("#8E8E93")
    val ACCENT = Color.parseColor("#B388FF")
    val OK = Color.parseColor("#4CE38A")
    val WARN = Color.parseColor("#FFB547")

    fun dp(ctx: Context, v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun text(ctx: Context, s: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(ctx).apply {
            text = s
            textSize = sizeSp
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(0f, 1.1f)
        }

    /** Kopfzeile wie in ColorOS: runde Zurück-Taste + großer Titel. */
    fun header(ctx: Context, title: String, subtitle: String?, onBack: (() -> Unit)?): View {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(ctx, 6), 0, dp(ctx, 18))
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (onBack != null) {
            val back = text(ctx, "←", 26f, TEXT).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(CARD)
                }
                setOnClickListener { onBack() }
            }
            row.addView(back, LinearLayout.LayoutParams(dp(ctx, 56), dp(ctx, 56)).apply { marginEnd = dp(ctx, 16) })
        }
        row.addView(text(ctx, title, 30f, TEXT, bold = true))
        box.addView(row)
        if (subtitle != null) {
            box.addView(text(ctx, subtitle, 14f, DIM).apply {
                setPadding(if (onBack != null) dp(ctx, 72) else dp(ctx, 2), dp(ctx, 2), 0, 0)
            })
        }
        return box
    }

    fun sectionLabel(ctx: Context, s: String): TextView = text(ctx, s, 15f, DIM).apply {
        setPadding(dp(ctx, 4), dp(ctx, 14), 0, dp(ctx, 10))
    }
}

/** Kleine gezeichnete Bilder für die Kacheln (keine Bilddateien nötig, gestochen scharf). */
class TileArt(ctx: Context, private val kind: Kind) : View(ctx) {

    enum class Kind { BORDER, RING, ROTATE, BATTERY, VOLUME, SCREENTIME, QR, MEASURE }

    private val d = ctx.resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val siri = intArrayOf(
        Color.parseColor("#FF4FD8"), Color.parseColor("#8E5CFF"), Color.parseColor("#3FA9FF"),
        Color.parseColor("#FF9F43"), Color.parseColor("#FF4FD8")
    )

    private fun phoneRect(): RectF {
        val h = height - 6 * d
        val w = h * 0.5f
        return RectF(3 * d, 3 * d, 3 * d + w, 3 * d + h)
    }

    private fun drawPhone(c: Canvas, r: RectF, fill: Int = Color.parseColor("#2C2C30")) {
        p.reset(); p.isAntiAlias = true
        p.color = fill
        c.drawRoundRect(r, 9 * d, 9 * d, p)
    }

    override fun onDraw(c: Canvas) {
        when (kind) {
            Kind.BORDER -> {
                val r = phoneRect()
                drawPhone(c, r, Color.parseColor("#121214"))
                val sweep = SweepGradient(r.centerX(), r.centerY(), siri, null)
                p.reset(); p.isAntiAlias = true
                p.style = Paint.Style.STROKE
                p.shader = sweep
                p.strokeWidth = 6 * d
                p.maskFilter = BlurMaskFilter(5 * d, BlurMaskFilter.Blur.NORMAL)
                val inner = RectF(r).apply { inset(2 * d, 2 * d) }
                c.drawRoundRect(inner, 8 * d, 8 * d, p)
                p.maskFilter = null
                p.strokeWidth = 2.2f * d
                c.drawRoundRect(inner, 8 * d, 8 * d, p)
            }
            Kind.RING -> {
                val r = phoneRect()
                drawPhone(c, r, Color.parseColor("#121214"))
                val cx = r.centerX(); val cy = r.top + 10 * d
                p.reset(); p.isAntiAlias = true
                p.color = Color.BLACK
                c.drawCircle(cx, cy, 3.5f * d, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 2.2f * d; p.strokeCap = Paint.Cap.ROUND
                p.color = Color.argb(70, 255, 255, 255)
                c.drawCircle(cx, cy, 6.5f * d, p)
                p.color = Color.parseColor("#4CE38A")
                p.maskFilter = BlurMaskFilter(2 * d, BlurMaskFilter.Blur.SOLID)
                c.drawArc(RectF(cx - 6.5f * d, cy - 6.5f * d, cx + 6.5f * d, cy + 6.5f * d), -90f, 250f, false, p)
            }
            Kind.ROTATE -> {
                p.reset(); p.isAntiAlias = true
                val h = height - 10 * d
                val w = h * 0.5f
                c.save()
                c.rotate(-30f, 5 * d + h / 2, height / 2f)
                p.color = Color.parseColor("#2C2C30")
                c.drawRoundRect(RectF(5 * d + h / 2 - w / 2, 5 * d, 5 * d + h / 2 + w / 2, 5 * d + h), 8 * d, 8 * d, p)
                c.restore()
                p.style = Paint.Style.STROKE; p.strokeWidth = 3 * d; p.strokeCap = Paint.Cap.ROUND
                p.color = HubUi.ACCENT
                val o = RectF(5 * d, 5 * d, 5 * d + h, 5 * d + h)
                c.drawArc(o, 200f, 110f, false, p)
                c.drawArc(o, 20f, 110f, false, p)
            }
            Kind.BATTERY -> {
                p.reset(); p.isAntiAlias = true
                p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.strokeJoin = Paint.Join.ROUND
                p.color = Color.parseColor("#5A5A60")
                val l = 4 * d; val t = 12 * d; val r = width * 0.85f; val b = height - 8 * d
                c.drawLine(l, b, r, b, p)
                p.color = HubUi.ACCENT; p.strokeWidth = 3 * d
                val path = android.graphics.Path().apply {
                    moveTo(l, t + 6 * d); lineTo(l + (r - l) * 0.3f, t + 18 * d); lineTo(l + (r - l) * 0.45f, t + 26 * d)
                    lineTo(l + (r - l) * 0.55f, t + 4 * d); lineTo(l + (r - l) * 0.75f, t + 12 * d); lineTo(r, t + 22 * d)
                }
                c.drawPath(path, p)
                p.style = Paint.Style.FILL
                p.color = Color.argb(45, 76, 227, 138)
                c.drawRect(l + (r - l) * 0.45f, t, l + (r - l) * 0.55f, b, p)
            }
            Kind.VOLUME -> {
                p.reset(); p.isAntiAlias = true
                p.strokeCap = Paint.Cap.ROUND
                val cols = intArrayOf(HubUi.ACCENT, Color.parseColor("#6CC4FF"), Color.parseColor("#4CE38A"))
                val lv = floatArrayOf(0.75f, 0.45f, 0.9f)
                for (i in 0..2) {
                    val x = 10 * d + i * 22 * d
                    val top = 6 * d; val bot = height - 6 * d
                    p.strokeWidth = 7 * d
                    p.color = Color.parseColor("#2C2C30")
                    c.drawLine(x, top, x, bot, p)
                    p.color = cols[i]
                    c.drawLine(x, bot - (bot - top) * lv[i], x, bot, p)
                }
            }
            Kind.SCREENTIME -> {
                p.reset(); p.isAntiAlias = true
                val vals = floatArrayOf(0.4f, 0.65f, 0.3f, 0.85f, 0.55f, 0.7f, 1f)
                val bw = 8 * d; val gap = 4 * d; val bot = height - 6 * d; val top = 6 * d
                vals.forEachIndexed { i, v ->
                    p.color = if (i == vals.size - 1) HubUi.ACCENT else Color.parseColor("#4A4A55")
                    val x = 4 * d + i * (bw + gap)
                    c.drawRoundRect(RectF(x, bot - (bot - top) * v, x + bw, bot), 3 * d, 3 * d, p)
                }
            }
            Kind.QR -> {
                p.reset(); p.isAntiAlias = false
                val size = height - 8 * d
                val cell = size / 9f
                val x0 = 4 * d; val y0 = 4 * d
                p.color = Color.WHITE
                c.drawRoundRect(RectF(x0 - 2 * d, y0 - 2 * d, x0 + size + 2 * d, y0 + size + 2 * d), 5 * d, 5 * d, p)
                p.color = Color.BLACK
                val pattern = arrayOf(
                    "111101111", "101001101", "111011111", "000110000", "110101011",
                    "001011100", "111000101", "101011010", "111110111"
                )
                for (yy in 0 until 9) for (xx in 0 until 9) if (pattern[yy][xx] == '1')
                    c.drawRect(x0 + xx * cell, y0 + yy * cell, x0 + (xx + 1) * cell, y0 + (yy + 1) * cell, p)
            }
            Kind.MEASURE -> {
                p.reset(); p.isAntiAlias = true
                p.color = Color.parseColor("#FFD54F")
                val r = RectF(4 * d, height / 2f - 12 * d, width * 0.9f, height / 2f + 12 * d)
                c.drawRoundRect(r, 4 * d, 4 * d, p)
                p.color = Color.parseColor("#5D4A00"); p.strokeWidth = 1.2f * d
                var x = r.left + 4 * d
                var i = 0
                while (x < r.right - 2 * d) {
                    c.drawLine(x, r.top, x, r.top + (if (i % 5 == 0) 10 else 5) * d, p)
                    x += 4 * d; i++
                }
            }
        }
    }
}
