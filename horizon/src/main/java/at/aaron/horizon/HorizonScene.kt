package at.aaron.horizon

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import java.util.Random
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * Malt die Hügellandschaft für eine Uhrzeit (0..24) in ein Bitmap.
 * Alles wird berechnet (keine Bilddateien) – gestochen scharf in jeder Auflösung.
 */
object HorizonScene {

    // ------------------------------------------------------------ Farben
    private class C(val r: Float, val g: Float, val b: Float) {
        fun mix(o: C, f: Float) = C(r + (o.r - r) * f, g + (o.g - g) * f, b + (o.b - b) * f)
        fun mul(o: C) = C(r * o.r, g * o.g, b * o.b)
        fun scale(s: Float) = C(min(1f, r * s), min(1f, g * s), min(1f, b * s))
        fun argb(a: Float = 1f): Int = Color.argb(
            (a.coerceIn(0f, 1f) * 255).toInt(),
            (r.coerceIn(0f, 1f) * 255).toInt(), (g.coerceIn(0f, 1f) * 255).toInt(), (b.coerceIn(0f, 1f) * 255).toInt()
        )
    }

    private fun hx(s: String): C {
        val c = Color.parseColor(s)
        return C(Color.red(c) / 255f, Color.green(c) / 255f, Color.blue(c) / 255f)
    }

    private class P(
        val top: C, val hor: C, val sun: C, val sunA: Float, val star: Float, val moon: Float,
        val fog: C, val fogA: Float, val light: C, val fence: C,
    ) {
        fun lerp(o: P, f: Float) = P(
            top.mix(o.top, f), hor.mix(o.hor, f), sun.mix(o.sun, f), sunA + (o.sunA - sunA) * f,
            star + (o.star - star) * f, moon + (o.moon - moon) * f, fog.mix(o.fog, f), fogA + (o.fogA - fogA) * f,
            light.mix(o.light, f), fence.mix(o.fence, f)
        )
    }

    private fun p(top: String, hor: String, sun: String, sunA: Float, star: Float, moon: Float, fog: String, fogA: Float, light: String, fence: String) =
        P(hx(top), hx(hor), hx(sun), sunA, star, moon, hx(fog), fogA, hx(light), hx(fence))

    // Stützpunkte über den Tag
    private val night = p("#070A22", "#1E2258", "#FFFFFF", 0f, 1f, 1f, "#3A3F7A", .55f, "#3A4A78", "#9AA3D8")
    private val keys = listOf(
        0f to night,
        5.3f to p("#14164A", "#3D2F86", "#FFFFFF", 0f, .6f, .5f, "#5E5AB8", .65f, "#5560A8", "#B9B6F0"),
        6.6f to p("#4B5BD8", "#B98CF0", "#FFD2A8", .6f, 0f, 0f, "#CDBDF5", .7f, "#C4C2E6", "#EEE6FF"),
        8.0f to p("#5C8FE8", "#FFC9A3", "#FFE7B8", .9f, 0f, 0f, "#F3E2E8", .55f, "#E6D8C8", "#FFF7F0"),
        11f to p("#3E8BEA", "#BFE2FF", "#FFFBEA", .7f, 0f, 0f, "#E8F3FF", .30f, "#FFFFFF", "#FFFFFF"),
        16.5f to p("#4A86E0", "#CFE4FA", "#FFF4D6", .75f, 0f, 0f, "#EEF2FA", .30f, "#FFF6E8", "#FFFFFF"),
        18.6f to p("#5A55C8", "#FF9A7A", "#FFB070", 1f, 0f, 0f, "#F2B9C4", .55f, "#E8B09C", "#FFE6DC"),
        19.8f to p("#4F4FEA", "#A35CF5", "#FF9AD0", .25f, .05f, 0f, "#B3A6FF", .7f, "#C9CCEB", "#EDE2FF"),
        21.3f to p("#1A1D5C", "#4A3698", "#FFFFFF", 0f, .7f, .8f, "#6660B8", .55f, "#6670A8", "#B8B7EC"),
        24f to night,
    )

    private fun params(hour: Float): P {
        val h = ((hour % 24f) + 24f) % 24f
        for (i in 0 until keys.size - 1) {
            val (h0, p0) = keys[i]
            val (h1, p1) = keys[i + 1]
            if (h in h0..h1) {
                var f = (h - h0) / (h1 - h0)
                f = f * f * (3 - 2 * f)
                return p0.lerp(p1, f)
            }
        }
        return night
    }

    /** Farben für Material You (Himmel unten, Himmel oben, Wiese). */
    fun themeColors(hour: Float): IntArray {
        val pr = params(hour)
        return intArrayOf(pr.hor.argb(), pr.top.argb(), hx("#4B7A3C").mul(pr.light).argb())
    }

    // ------------------------------------------------------------ Zeichnen

    fun render(hour: Float, w: Int, h: Int, stars: Boolean = true, flowers: Boolean = true): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val pr = params(hour)
        val W = w.toFloat()
        val H = h.toFloat()
        val k = W / 540f
        fun u(x: Float) = x * W
        fun v(y: Float) = y * H
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Himmel
        paint.shader = LinearGradient(0f, 0f, 0f, H * 0.56f, pr.top.argb(), pr.hor.argb(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, W, H, paint)
        paint.shader = null

        // Sterne
        if (stars && pr.star > 0.01f) {
            val rnd = Random(7)
            repeat(160) {
                val x = rnd.nextFloat() * W
                val y = rnd.nextFloat() * H * 0.5f
                val r = rnd.nextFloat() * 1.1f + 0.3f
                val a = (rnd.nextFloat() * 0.7f + 0.3f) * pr.star * (1f - y / (H * 0.55f))
                paint.color = Color.argb((a.coerceIn(0f, 1f) * 255).toInt(), 255, 255, 255)
                c.drawCircle(x, y, r * k, paint)
            }
        }

        // Mond
        if (pr.moon > 0.01f) {
            val mx = W * 0.74f
            val my = H * 0.16f
            val mr = W * 0.045f
            paint.shader = RadialGradient(
                mx, my, mr * 5,
                Color.argb((0.25f * pr.moon * 255).toInt(), 255, 255, 255), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
            c.drawCircle(mx, my, mr * 5, paint)
            paint.shader = null
            paint.color = C(0.96f, 0.96f, 1f).argb(pr.moon)
            c.drawCircle(mx, my, mr, paint)
        }

        // Sonne – wandert über den Tag von links nach rechts
        if (pr.sunA > 0.01f) {
            val t = ((hour - 6f) / 14f).coerceIn(0f, 1f)
            val sx = W * (0.12f + 0.76f * t)
            val sy = H * (0.53f - 0.38f * sin(PI * t).toFloat())
            paint.shader = RadialGradient(
                sx, sy, W * 0.55f,
                intArrayOf(pr.sun.argb(0.75f * pr.sunA), pr.sun.argb(0.35f * pr.sunA), pr.sun.argb(0f)),
                floatArrayOf(0f, 0.15f, 1f), Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, W, H, paint)
            paint.shader = null
            paint.color = pr.sun.argb(min(1f, pr.sunA * 1.1f))
            c.drawCircle(sx, sy, W * 0.035f, paint)
        }

        fun land(base: String, haze: Float): C = hx(base).mul(pr.light).mix(pr.fog, haze * pr.fogA)

        fun hill(pts: List<Pair<Float, Float>>, top: C, bottom: C, y0: Float, y1: Float) {
            val path = Path()
            path.moveTo(pts[0].first, pts[0].second)
            var i = 1
            while (i + 2 < pts.size + 0 && i + 2 <= pts.size - 1) {
                path.cubicTo(pts[i].first, pts[i].second, pts[i + 1].first, pts[i + 1].second, pts[i + 2].first, pts[i + 2].second)
                i += 3
            }
            path.lineTo(W, H)
            path.lineTo(0f, H)
            path.close()
            paint.shader = LinearGradient(0f, y0, 0f, y1, top.argb(), bottom.argb(), Shader.TileMode.CLAMP)
            c.drawPath(path, paint)
            paint.shader = null
        }

        fun fogBand(y: Float, height: Float, alpha: Float, blur: Float) {
            // In viertel Auflösung weichzeichnen (Nebel ist ohnehin weich) und hochskalieren
            val q = 4
            val fw = max(1, w / q)
            val fh = max(1, h / q)
            val fb = Bitmap.createBitmap(fw, fh, Bitmap.Config.ARGB_8888)
            val fc = Canvas(fb)
            val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = pr.fog.argb()
                val sigma = blur / q
                if (sigma > 0.5f) maskFilter = BlurMaskFilter(sigma / 0.57735f, BlurMaskFilter.Blur.NORMAL)
            }
            fc.drawRect(-W / q, (y - height / 2) / q, W / q * 2, (y + height / 2) / q, fp)
            val dp = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
            dp.alpha = ((alpha * pr.fogA).coerceIn(0f, 1f) * 255).toInt()
            c.drawBitmap(fb, Rect(0, 0, fw, fh), RectF(0f, 0f, W, H), dp)
            fb.recycle()
        }

        // ferne flache Hügel
        hill(
            listOf(0f to v(.548f), u(.05f) to v(.54f), u(.08f) to v(.535f), u(.15f) to v(.545f), u(.5f) to v(.56f), u(.8f) to v(.55f), W to v(.552f)),
            land("#33503A", .9f), land("#33503A", .9f), v(.53f), v(.6f)
        )
        // Haupt-Hügel
        hill(
            listOf(0f to v(.585f), u(.2f) to v(.56f), u(.3f) to v(.497f), u(.47f) to v(.496f), u(.6f) to v(.495f), u(.72f) to v(.545f), W to v(.575f)),
            land("#3F6238", .55f), land("#355533", .75f), v(.495f), v(.6f)
        )
        // Baum-Silhouetten am Horizont
        paint.color = land("#26402A", .5f).argb()
        for ((tx, ty, tr) in listOf(
            Triple(.21f, .535f, .022f), Triple(.24f, .53f, .02f), Triple(.78f, .536f, .018f),
            Triple(.81f, .532f, .024f), Triple(.47f, .495f, .008f)
        )) c.drawCircle(u(tx), v(ty), u(tr), paint)

        fogBand(v(.58f), v(.09f), 1f, W * 0.07f)

        // mittlerer Hügel rechts (über den der Zaun läuft)
        hill(
            listOf(0f to v(.70f), u(.25f) to v(.655f), u(.45f) to v(.59f), u(.62f) to v(.588f), u(.8f) to v(.59f), u(.95f) to v(.62f), W to v(.64f)),
            land("#4B7A3C", .25f), land("#3E6A34", .35f), v(.59f), v(.8f)
        )
        // mittlerer Hügel links (mit Baum)
        hill(
            listOf(0f to v(.665f), u(.15f) to v(.66f), u(.3f) to v(.64f), u(.45f) to v(.70f), u(.55f) to v(.74f), u(.7f) to v(.76f), W to v(.80f)),
            land("#567F3E", .2f), land("#456F35", .25f), v(.64f), v(.8f)
        )
        fogBand(v(.66f), v(.05f), .55f, W * 0.05f)

        // Wiese vorne
        hill(
            listOf(0f to v(.79f), u(.3f) to v(.78f), u(.6f) to v(.80f), u(.8f) to v(.81f), u(.9f) to v(.815f), u(1f) to v(.82f), W to v(.82f)),
            land("#5E8A3E", .05f), land("#3E6A2C", 0f), v(.78f), H
        )

        // Grashalme + Blumen
        run {
            val rnd = Random(3)
            val grass = listOf("#6E9A45", "#4F7D35", "#7FA852", "#3F6A2B").map { land(it, 0f) }
            val blossoms = listOf("#E8A8E8", "#FFFFFF", "#C9A0FF", "#FFC6DD").map { hx(it).mul(pr.light.mix(C(1f, 1f, 1f), .4f)) }
            val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
            val fp = Paint(Paint.ANTI_ALIAS_FLAG)
            val count = (5000 * (W * H) / (540f * 1170f)).toInt().coerceIn(3000, 22000)
            repeat(count) {
                val x = rnd.nextFloat() * W
                val yy = rnd.nextFloat()
                val y = v(.8f) + yy.toDouble().pow(0.7).toFloat() * v(.2f)
                val d = (y - v(.8f)) / v(.2f)
                val len = (2 + 6 * d) * k
                sp.color = grass[rnd.nextInt(4)].argb(0.5f)
                sp.strokeWidth = 0.6f * k + d * 0.8f * k / 1.5f
                val dx = (rnd.nextFloat() * 3f - 1.5f) * k / 1.5f
                c.drawLine(x, y, x + dx, y - len, sp)
                if (flowers && rnd.nextFloat() < 0.06f) {
                    fp.color = blossoms[rnd.nextInt(4)].argb(0.8f)
                    c.drawCircle(x + dx, y - len, (0.6f + 1.6f * d) * k, fp)
                }
            }
        }

        // Baum
        run {
            val tx = u(.33f)
            val ty = v(.685f)
            paint.color = land("#3A2A1E", .1f).argb()
            c.drawRect(tx - u(.006f), ty - v(.01f), tx + u(.006f), ty + v(.01f), paint)
            val rnd = Random(11)
            repeat(26) {
                val a = rnd.nextFloat() * 6.28f
                val rr = rnd.nextFloat() * u(.06f)
                val cx = tx + cos(a) * rr * 1.2f
                val cy = ty - v(.035f) + sin(a) * rr * 0.8f
                val r = u(.03f) + rnd.nextFloat() * u(.02f)
                var shade = 0.75f + 0.45f * (1f - (cy - (ty - v(.07f))) / v(.07f)) * 0.5f
                if (cx < tx) shade += 0.15f
                paint.color = C(0x34 / 255f, 0x55 / 255f, 0x2C / 255f).scale(shade).mul(pr.light).mix(pr.fog, 0.1f * pr.fogA).argb()
                c.drawCircle(cx, cy, r, paint)
            }
        }

        // Zaun
        run {
            val ctrl = listOf(
                u(1.05f) to v(.93f), u(.78f) to v(.86f), u(.52f) to v(.80f), u(.42f) to v(.735f), u(.37f) to v(.70f),
                u(.45f) to v(.665f), u(.52f) to v(.63f), u(.6f) to v(.60f), u(.64f) to v(.585f)
            )
            fun cr(a: Float, b: Float, cc: Float, d: Float, t: Float) =
                0.5f * ((2 * b) + (-a + cc) * t + (2 * a - 5 * b + 4 * cc - d) * t * t + (-a + 3 * b - 3 * cc + d) * t * t * t)
            val pts = ArrayList<Pair<Float, Float>>()
            for (i in 0 until ctrl.size - 1) {
                val p0 = ctrl[max(i - 1, 0)]
                val p1 = ctrl[i]
                val p2 = ctrl[i + 1]
                val p3 = ctrl[min(i + 2, ctrl.size - 1)]
                for (s in 0 until 30) {
                    val t = s / 30f
                    pts.add(cr(p0.first, p1.first, p2.first, p3.first, t) to cr(p0.second, p1.second, p2.second, p3.second, t))
                }
            }
            pts.add(ctrl.last())
            fun scaleAt(y: Float) = max(0.08f, (y - v(.58f)) / (v(.93f) - v(.58f)))
            val fp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = pr.fence.argb(0.95f)
            }
            for (rail in floatArrayOf(0.35f, 0.65f, 0.95f)) {
                for (i in 0 until pts.size - 1) {
                    val (x, y) = pts[i]
                    val (x2, y2) = pts[i + 1]
                    val s0 = scaleAt(y)
                    fp.strokeWidth = max(0.6f, 3.2f * s0 * k)
                    c.drawLine(x, y - v(.06f) * s0 * rail, x2, y2 - v(.06f) * scaleAt(y2) * rail, fp)
                }
            }
            fp.color = pr.fence.argb(1f)
            var acc = 0f
            var last = pts[0]
            for (pt in pts) {
                val (x, y) = pt
                acc += hypot(x - last.first, y - last.second)
                last = pt
                if (acc >= u(.075f) * scaleAt(y)) {
                    acc = 0f
                    val hgt = v(.06f) * scaleAt(y)
                    fp.strokeWidth = max(0.7f, 4.5f * scaleAt(y) * k)
                    c.drawLine(x, y + 1, x, y - hgt * 1.05f, fp)
                }
            }
        }

        fogBand(v(.595f), v(.03f), .35f, W * 0.03f)
        return bmp
    }
}
