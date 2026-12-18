package at.aaron.edgeglow

import android.graphics.Path
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Abgerundetes Rechteck mit "fließenden" Ecken (kontinuierliche Krümmung, wie bei
 * modernen Handy-Displays / iOS-Squircle). smoothing = 0 → normaler Kreisbogen,
 * smoothing = 1 → maximal weicher Übergang.
 * Geometrie nach dem bekannten Figma-"Corner smoothing"-Verfahren.
 */
object SmoothCorners {

    private class Corner(
        val start: FloatArray,          // Punkt auf der eingehenden Kante
        val segments: List<FloatArray>, // kubische Kurven: c1x,c1y,c2x,c2y,x,y
    )

    /** Ecke im lokalen Koordinatensystem: Ecke bei (0,0), kommt von links (y=0), geht nach unten (x=0). */
    private fun localCorner(r0: Float, smoothing0: Float, maxLen: Float): Corner {
        if (r0 <= 0.01f) return Corner(floatArrayOf(0f, 0f), emptyList())
        var r = r0
        var s = smoothing0.coerceIn(0f, 1f)
        var p = (1f + s) * r
        if (p > maxLen) {
            s = (maxLen / r - 1f).coerceIn(0f, s)
            p = min(p, maxLen)
            if (r > maxLen) {
                r = maxLen
                s = 0f
                p = r
            }
        }
        val arcMeasure = 90f * (1f - s)
        val arcSectionLength = sin(rad(arcMeasure / 2f)) * r * sqrt(2f)
        val angleAlpha = (90f - arcMeasure) / 2f
        val p3ToP4 = r * tan(rad(angleAlpha / 2f))
        val angleBeta = 45f * s
        val c = p3ToP4 * cos(rad(angleBeta))
        val d = c * tan(rad(angleBeta))
        val b = ((p - arcSectionLength - c - d) / 3f).coerceAtLeast(0f)
        val a = 2f * b

        val segs = ArrayList<FloatArray>(3)
        val p1x = -p + a + b + c
        val p1y = d
        // 1) Übergangskurve von der Kante in den Bogen
        segs.add(floatArrayOf(-p + a, 0f, -p + a + b, 0f, p1x, p1y))

        // 2) Kreisbogen (als kubische Bézierkurve)
        val p2x = -d
        val p2y = p - a - b - c
        if (arcMeasure > 0.01f) {
            val cx = -r
            val cy = r
            val k = 4f / 3f * tan(rad(arcMeasure / 4f)) * r
            // Tangenten (im Uhrzeigersinn, Bildschirmkoordinaten)
            var t1x = -(p1y - cy)
            var t1y = p1x - cx
            var l = hypot(t1x, t1y)
            t1x /= l; t1y /= l
            var t2x = -(p2y - cy)
            var t2y = p2x - cx
            l = hypot(t2x, t2y)
            t2x /= l; t2y /= l
            segs.add(floatArrayOf(p1x + t1x * k, p1y + t1y * k, p2x - t2x * k, p2y - t2y * k, p2x, p2y))
        }

        // 3) Übergangskurve aus dem Bogen in die nächste Kante
        segs.add(floatArrayOf(0f, p - a - b, 0f, p - a, 0f, p))
        return Corner(floatArrayOf(-p, 0f), segs)
    }

    private fun rad(deg: Float): Float = (deg * Math.PI / 180.0).toFloat()

    /**
     * radii: oben-links, oben-rechts, unten-rechts, unten-links (px).
     */
    fun build(path: Path, left: Float, top: Float, right: Float, bottom: Float, radii: FloatArray, smoothing: Float) {
        path.reset()
        val w = right - left
        val h = bottom - top
        if (w <= 0f || h <= 0f) return
        val maxLen = min(w, h) / 2f

        // Reihenfolge: oben-rechts, unten-rechts, unten-links, oben-links
        val order = intArrayOf(1, 2, 3, 0)
        var first = true
        for ((i, idx) in order.withIndex()) {
            val corner = localCorner(radii[idx], smoothing, maxLen)
            val mapX: (Float, Float) -> Float
            val mapY: (Float, Float) -> Float
            when (i) {
                0 -> { mapX = { x, _ -> right + x }; mapY = { _, y -> top + y } }            // oben-rechts
                1 -> { mapX = { _, y -> right - y }; mapY = { x, _ -> bottom + x } }         // unten-rechts (90°)
                2 -> { mapX = { x, _ -> left - x }; mapY = { _, y -> bottom - y } }          // unten-links (180°)
                else -> { mapX = { _, y -> left + y }; mapY = { x, _ -> top - x } }          // oben-links (270°)
            }
            val sx = mapX(corner.start[0], corner.start[1])
            val sy = mapY(corner.start[0], corner.start[1])
            if (first) {
                path.moveTo(sx, sy)
                first = false
            } else {
                path.lineTo(sx, sy)
            }
            for (s in corner.segments) {
                path.cubicTo(
                    mapX(s[0], s[1]), mapY(s[0], s[1]),
                    mapX(s[2], s[3]), mapY(s[2], s[3]),
                    mapX(s[4], s[5]), mapY(s[4], s[5])
                )
            }
        }
        path.close()
    }
}
