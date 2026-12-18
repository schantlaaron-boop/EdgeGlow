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

    enum class Kind { BORDER }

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
        }
    }
}
