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

    enum class Kind { BORDER, NOTIFY, ISLAND, CHARGE, AURA, HORIZON, LIMINAL, MORE }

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
            Kind.NOTIFY -> {
                val r = phoneRect()
                drawPhone(c, r, Color.parseColor("#121214"))
                p.reset(); p.isAntiAlias = true
                p.style = Paint.Style.STROKE
                p.color = Color.parseColor("#25D366")
                p.strokeWidth = 5 * d
                p.maskFilter = BlurMaskFilter(5 * d, BlurMaskFilter.Blur.NORMAL)
                val inner = RectF(r).apply { inset(2 * d, 2 * d) }
                c.drawRoundRect(inner, 8 * d, 8 * d, p)
                p.reset(); p.isAntiAlias = true
                p.color = Color.parseColor("#3A3A40")
                c.drawRoundRect(RectF(r.left + 5 * d, r.top + 12 * d, r.right - 5 * d, r.top + 24 * d), 5 * d, 5 * d, p)
                p.color = Color.parseColor("#25D366")
                c.drawCircle(r.left + 10 * d, r.top + 18 * d, 3 * d, p)
            }
            Kind.ISLAND -> {
                val r = phoneRect()
                drawPhone(c, r)
                p.reset(); p.isAntiAlias = true
                p.color = Color.BLACK
                val pill = RectF(r.centerX() - 12 * d, r.top + 5 * d, r.centerX() + 12 * d, r.top + 12 * d)
                c.drawRoundRect(pill, 4 * d, 4 * d, p)
                p.color = Color.parseColor("#FF9F43")
                c.drawCircle(pill.left + 4 * d, pill.centerY(), 1.8f * d, p)
            }
            Kind.CHARGE -> {
                val cx = height / 2f + 2 * d
                val cy = height / 2f
                val rad = height / 2f - 8 * d
                p.reset(); p.isAntiAlias = true
                p.style = Paint.Style.STROKE
                p.strokeWidth = 7 * d
                p.color = Color.parseColor("#2C2C30")
                c.drawCircle(cx, cy, rad, p)
                p.strokeCap = Paint.Cap.ROUND
                p.color = Color.parseColor("#4CE38A")
                p.maskFilter = BlurMaskFilter(3 * d, BlurMaskFilter.Blur.SOLID)
                c.drawArc(RectF(cx - rad, cy - rad, cx + rad, cy + rad), -90f, 260f, false, p)
                p.maskFilter = null
                p.style = Paint.Style.FILL
                p.textSize = 13 * d
                p.textAlign = Paint.Align.CENTER
                p.color = Color.WHITE
                c.drawText("⚡", cx, cy + 5 * d, p)
            }
            Kind.AURA -> {
                val r = phoneRect()
                p.reset(); p.isAntiAlias = true
                p.color = Color.parseColor("#07060D")
                c.drawRoundRect(r, 9 * d, 9 * d, p)
                c.save()
                val clip = android.graphics.Path().apply { addRoundRect(r, 9 * d, 9 * d, android.graphics.Path.Direction.CW) }
                c.clipPath(clip)
                val blobs = listOf(
                    Triple(0.2f, 0.25f, "#FF4FD8"), Triple(0.85f, 0.35f, "#3FA9FF"),
                    Triple(0.4f, 0.75f, "#8E5CFF"), Triple(0.9f, 0.85f, "#FF9F43")
                )
                for ((fx, fy, col) in blobs) {
                    val x = r.left + r.width() * fx
                    val y = r.top + r.height() * fy
                    val rr = r.height() * 0.42f
                    val cc = Color.parseColor(col)
                    p.shader = RadialGradient(
                        x, y, rr,
                        intArrayOf(Color.argb(230, Color.red(cc), Color.green(cc), Color.blue(cc)), Color.TRANSPARENT),
                        null, Shader.TileMode.CLAMP
                    )
                    c.drawCircle(x, y, rr, p)
                }
                p.shader = null
                c.restore()
            }
            Kind.HORIZON -> {
                val r = phoneRect()
                c.save()
                val clip = android.graphics.Path().apply { addRoundRect(r, 9 * d, 9 * d, android.graphics.Path.Direction.CW) }
                c.clipPath(clip)
                p.reset(); p.isAntiAlias = true
                p.shader = android.graphics.LinearGradient(
                    0f, r.top, 0f, r.top + r.height() * 0.6f,
                    Color.parseColor("#4F4FEA"), Color.parseColor("#A35CF5"), Shader.TileMode.CLAMP
                )
                c.drawRect(r, p)
                p.shader = null
                fun hillPath(y0: Float, peakX: Float, peakY: Float, y1: Float) = android.graphics.Path().apply {
                    moveTo(r.left, r.top + r.height() * y0)
                    quadTo(r.left + r.width() * peakX, r.top + r.height() * peakY, r.right, r.top + r.height() * y1)
                    lineTo(r.right, r.bottom); lineTo(r.left, r.bottom); close()
                }
                p.color = Color.parseColor("#4A6648")
                c.drawPath(hillPath(0.62f, 0.45f, 0.42f, 0.6f), p)
                p.color = Color.parseColor("#B3A6FF"); p.alpha = 150
                c.drawRect(r.left, r.top + r.height() * 0.6f, r.right, r.top + r.height() * 0.66f, p)
                p.alpha = 255
                p.color = Color.parseColor("#4B7A3C")
                c.drawPath(hillPath(0.78f, 0.6f, 0.58f, 0.66f), p)
                p.color = Color.parseColor("#5E8A3E")
                c.drawPath(hillPath(0.86f, 0.5f, 0.82f, 0.88f), p)
                p.color = Color.parseColor("#2E4A26")
                c.drawCircle(r.left + r.width() * 0.3f, r.top + r.height() * 0.7f, 3.5f * d, p)
                p.style = Paint.Style.STROKE
                p.strokeWidth = 1.2f * d
                p.color = Color.parseColor("#EDE2FF")
                c.drawPath(android.graphics.Path().apply {
                    moveTo(r.right, r.top + r.height() * 0.95f)
                    cubicTo(r.left + r.width() * 0.5f, r.top + r.height() * 0.85f,
                        r.left + r.width() * 0.3f, r.top + r.height() * 0.72f,
                        r.left + r.width() * 0.65f, r.top + r.height() * 0.62f)
                }, p)
                c.restore()
            }
            Kind.LIMINAL -> {
                val r = phoneRect()
                c.save()
                val clip = android.graphics.Path().apply { addRoundRect(r, 9 * d, 9 * d, android.graphics.Path.Direction.CW) }
                c.clipPath(clip)
                p.reset(); p.isAntiAlias = true
                p.shader = android.graphics.LinearGradient(
                    0f, r.top, 0f, r.bottom,
                    intArrayOf(Color.parseColor("#D9DCE0"), Color.parseColor("#AEB6C2"), Color.parseColor("#4D6B45")),
                    floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
                )
                c.drawRect(r, p)
                p.shader = null
                // Lichtpanele in Perspektive
                p.color = Color.WHITE
                for (row in 0 until 5) {
                    val t = row / 4f
                    val y = r.top + r.height() * (0.06f + row * 0.085f * (1f - t * 0.35f))
                    val hh = r.height() * 0.045f * (1f - t * 0.6f)
                    val n = 2 + row
                    val span = r.width() * (0.9f - t * 0.35f)
                    val x0 = r.centerX() - span / 2
                    p.alpha = (255 * (1f - t * 0.55f)).toInt()
                    for (i in 0 until n) {
                        val x = x0 + i * span / n
                        c.drawRect(x, y, x + span / n * 0.55f, y + hh, p)
                    }
                }
                p.alpha = 255
                // Gehweg
                p.color = Color.parseColor("#C9C9C4")
                c.drawPath(android.graphics.Path().apply {
                    moveTo(r.centerX() - 1.5f * d, r.top + r.height() * 0.6f)
                    lineTo(r.centerX() + 1.5f * d, r.top + r.height() * 0.6f)
                    lineTo(r.centerX() + r.width() * 0.3f, r.bottom)
                    lineTo(r.centerX() - r.width() * 0.3f, r.bottom)
                    close()
                }, p)
                c.restore()
            }
            Kind.MORE -> {
                val cx = height / 2f + 2 * d
                val cy = height / 2f
                val rad = height / 2f - 8 * d
                p.reset(); p.isAntiAlias = true
                p.style = Paint.Style.STROKE
                p.strokeWidth = 2 * d
                p.color = Color.parseColor("#5A5A60")
                p.pathEffect = DashPathEffect(floatArrayOf(5 * d, 4 * d), 0f)
                c.drawCircle(cx, cy, rad, p)
                p.pathEffect = null
                p.strokeWidth = 3 * d
                p.strokeCap = Paint.Cap.ROUND
                c.drawLine(cx - 9 * d, cy, cx + 9 * d, cy, p)
                c.drawLine(cx, cy - 9 * d, cx, cy + 9 * d, p)
            }
        }
    }
}
