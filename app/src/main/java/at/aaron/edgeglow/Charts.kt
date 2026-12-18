package at.aaron.edgeglow

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Akkustand-Verlauf: Linie mit Füllung, Ladephasen grün hinterlegt. */
class BatteryChartView(ctx: Context) : View(ctx) {
    var samples: List<BatterySample> = emptyList()
        set(v) {
            field = v; invalidate()
        }
    var spanMs: Long = 24L * 3600 * 1000
        set(v) {
            field = v; invalidate()
        }

    private val d = ctx.resources.displayMetrics.density
    private val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2C2C30"); strokeWidth = d }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HubUi.DIM; textSize = 10 * d }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2.5f * d; color = HubUi.ACCENT
        strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val chargeBand = Paint().apply { color = Color.argb(40, 76, 227, 138) }

    override fun onDraw(c: Canvas) {
        val left = 26 * d
        val top = 8 * d
        val right = width - 6 * d
        val bottom = height - 18 * d
        val now = System.currentTimeMillis()
        val start = now - spanMs
        fun x(t: Long) = left + (right - left) * ((t - start).toFloat() / spanMs)
        fun y(l: Int) = bottom - (bottom - top) * (l / 100f)

        for (l in intArrayOf(0, 50, 100)) {
            c.drawLine(left, y(l), right, y(l), grid)
            c.drawText("$l", 2 * d, y(l) + 4 * d, label)
        }
        val fmt = SimpleDateFormat(if (spanMs > 2 * 24 * 3600 * 1000L) "EE" else "HH:mm", Locale.GERMANY)
        for (i in 0..3) {
            val t = start + spanMs * i / 3
            val tx = x(t)
            val s = fmt.format(Date(t))
            c.drawText(s, (tx - label.measureText(s) / 2).coerceIn(left, right - label.measureText(s)), height - 4 * d, label)
        }

        val pts = samples.filter { it.time >= start - 3600_000 }
        if (pts.size < 2) {
            val msg = "Noch zu wenig Daten – sammelt im Hintergrund"
            c.drawText(msg, (width - label.measureText(msg)) / 2, (top + bottom) / 2, label)
            return
        }
        // Ladephasen
        for (i in 0 until pts.size - 1) {
            if (pts[i].charging) c.drawRect(RectF(x(pts[i].time).coerceAtLeast(left), top, x(pts[i + 1].time), bottom), chargeBand)
        }
        val path = Path()
        val area = Path()
        pts.forEachIndexed { i, s ->
            val px = x(s.time).coerceAtLeast(left)
            val py = y(s.level)
            if (i == 0) {
                path.moveTo(px, py); area.moveTo(px, bottom); area.lineTo(px, py)
            } else {
                path.lineTo(px, py); area.lineTo(px, py)
            }
        }
        area.lineTo(x(pts.last().time), bottom)
        area.close()
        fill.shader = LinearGradient(0f, top, 0f, bottom, Color.argb(90, 179, 136, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        c.drawPath(area, fill)
        c.drawPath(path, line)
    }
}

/** Einfaches Balkendiagramm (z. B. Bildschirmzeit pro Tag). */
class BarChartView(ctx: Context) : View(ctx) {
    var values: List<Float> = emptyList()
        set(v) {
            field = v; invalidate()
        }
    var labels: List<String> = emptyList()
    var highlightLast = true
    /** Index des hervorgehobenen Balkens (-1 = letzter). */
    var highlightIndex = -1

    private val d = ctx.resources.displayMetrics.density
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HubUi.DIM; textSize = 11 * d; textAlign = Paint.Align.CENTER }

    override fun onDraw(c: Canvas) {
        if (values.isEmpty()) return
        val max = (values.maxOrNull() ?: 1f).coerceAtLeast(0.0001f)
        val n = values.size
        val bottom = height - 18 * d
        val slot = width.toFloat() / n
        val bw = slot * 0.56f
        values.forEachIndexed { i, v ->
            val h = (bottom - 6 * d) * (v / max)
            val cx = slot * i + slot / 2
            val hi = if (highlightIndex >= 0) i == highlightIndex else (highlightLast && i == n - 1)
            bar.color = if (hi) HubUi.ACCENT else Color.parseColor("#4A4A55")
            c.drawRoundRect(RectF(cx - bw / 2, bottom - h.coerceAtLeast(2 * d), cx + bw / 2, bottom), 6 * d, 6 * d, bar)
            labels.getOrNull(i)?.let { c.drawText(it, cx, height - 4 * d, label) }
        }
    }
}
