package at.aaron.aurawall

import android.app.WallpaperColors
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * Zeichnet die fließenden Farbwolken. Wird vom Live-Hintergrund und von der Vorschau in der App genutzt.
 * Pro Bild werden nur wenige große, weiche Kreise mit Verlaufs-Shadern gezeichnet (GPU, sehr günstig).
 */
class AuraRenderer {

    var config = AuraConfig()
        set(value) {
            field = value
            paletteKey = "" // Neuaufbau erzwingen
        }

    /** Horizontaler Homescreen-Versatz 0..1 (Parallax). */
    var offsetX = 0.5f

    // Akku
    var batteryLevel = 1f
    var charging = false

    /** Wird erhöht, wenn sich die Farben geändert haben (für Material You). */
    var colorsVersion = 0
        private set

    private var palette: Palette = Palettes.aurora
    private var paletteKey = ""
    private var lastPaletteCheck = 0L

    private class Blob(
        val fx: Float, val fy: Float,
        val ax: Float, val ay: Float,
        val sx: Float, val sy: Float,
        val phase: Float,
        val size: Float,
        val depth: Float,
    ) {
        var shader: RadialGradient? = null
    }

    private val blobs = listOf(
        Blob(0.25f, 0.22f, 0.20f, 0.12f, 0.050f, 0.070f, 0.0f, 0.95f, 1.0f),
        Blob(0.80f, 0.30f, 0.16f, 0.18f, 0.060f, 0.045f, 1.7f, 0.85f, 0.6f),
        Blob(0.35f, 0.70f, 0.22f, 0.14f, 0.040f, 0.065f, 3.1f, 1.00f, 0.8f),
        Blob(0.78f, 0.82f, 0.15f, 0.16f, 0.055f, 0.050f, 4.4f, 0.80f, 1.2f),
        Blob(0.55f, 0.48f, 0.25f, 0.20f, 0.035f, 0.040f, 5.6f, 0.70f, 0.4f),
    )

    private val blobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.SCREEN }
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { blendMode = BlendMode.SCREEN }
    private val dimPaint = Paint()
    private val m = Matrix()
    private var dimShader: Shader? = null
    private var dimKey = ""

    private val rippleShader = RadialGradient(
        0f, 0f, 1f,
        intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(150, 255, 255, 255), Color.TRANSPARENT),
        floatArrayOf(0f, 0.55f, 0.82f, 1f),
        Shader.TileMode.CLAMP
    )

    private class Ripple(val x: Float, val y: Float, val start: Long)

    private val ripples = ArrayList<Ripple>()

    // fortlaufende Animationszeit (Geschwindigkeitswechsel springt nicht)
    private var phase = 0.0
    private var lastFrame = 0L

    fun addRipple(x: Float, y: Float, now: Long) {
        if (!config.touchRipples) return
        if (ripples.size >= 6) ripples.removeAt(0)
        ripples.add(Ripple(x, y, now))
    }

    fun hasActiveRipples(now: Long): Boolean = ripples.any { now - it.start < RIPPLE_MS }

    fun isAnimated(): Boolean = config.speed > 0

    private fun speedFactor(): Float {
        var f = config.speed / 100f
        if (config.batteryReactive && charging) f *= 1.8f
        return f
    }

    private fun brightnessFactor(now: Long): Float {
        var b = config.brightness / 100f
        if (config.batteryReactive) {
            if (charging) {
                // sanftes Pulsieren beim Laden
                b *= 1.0f + 0.12f * sin((now / 1000.0) * 2.0 * PI / 2.4).toFloat()
            } else if (batteryLevel < 0.15f) {
                b *= 0.6f
            }
        }
        return b.coerceIn(0.05f, 1.2f)
    }

    private fun refreshPalette(now: Long) {
        if (config.palette == Palettes.AUTO) {
            if (now - lastPaletteCheck < 30_000 && paletteKey.isNotEmpty()) return
            lastPaletteCheck = now
            val cal = Calendar.getInstance()
            val hour = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60f
            setPalette(Palettes.forHour(hour))
        } else if (paletteKey.isEmpty()) {
            setPalette(Palettes.byId(config.palette))
        }
    }

    private fun setPalette(p: Palette) {
        val key = p.bg.toString() + p.colors.joinToString()
        if (key == paletteKey) return
        palette = p
        paletteKey = key
        blobs.forEachIndexed { i, b ->
            val c = p.colors[i % p.colors.size]
            b.shader = RadialGradient(
                0f, 0f, 1f,
                intArrayOf(
                    Color.argb(235, Color.red(c), Color.green(c), Color.blue(c)),
                    Color.argb(110, Color.red(c), Color.green(c), Color.blue(c)),
                    Color.argb(0, Color.red(c), Color.green(c), Color.blue(c))
                ),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        colorsVersion++
    }

    fun wallpaperColors(): WallpaperColors {
        refreshPalette(System.currentTimeMillis())
        val cols = palette.colors
        return WallpaperColors(
            Color.valueOf(cols[0]),
            Color.valueOf(cols[1]),
            Color.valueOf(cols[2])
        )
    }

    /** now = Zeit in ms (uptime); wallClock nur für Tageszeit-Modus. */
    fun draw(canvas: Canvas, w: Int, h: Int, now: Long) {
        if (w <= 0 || h <= 0) return
        refreshPalette(System.currentTimeMillis())

        val dt = if (lastFrame == 0L) 0L else (now - lastFrame).coerceIn(0L, 200L)
        lastFrame = now
        phase += dt / 1000.0 * speedFactor()

        canvas.drawColor(palette.bg)

        val big = max(w, h).toFloat()
        val bright = brightnessFactor(now)
        blobPaint.alpha = (bright.coerceAtMost(1f) * 255).toInt()
        val px = if (config.parallax) (offsetX - 0.5f) else 0f
        val t = phase.toFloat() * 10f

        for (b in blobs) {
            val shader = b.shader ?: continue
            val cx = (b.fx + b.ax * sin(t * b.sx + b.phase) - px * 0.18f * b.depth) * w
            val cy = (b.fy + b.ay * sin(t * b.sy + b.phase * 1.3f)) * h
            val r = big * 0.48f * b.size * (config.blobSize / 100f) *
                (1f + 0.08f * sin(t * 0.05f + b.phase))
            m.setScale(r, r)
            m.postTranslate(cx, cy)
            shader.setLocalMatrix(m)
            blobPaint.shader = shader
            canvas.drawCircle(cx, cy, r, blobPaint)
        }

        // Berührungs-Lichtwellen
        if (ripples.isNotEmpty()) {
            val iter = ripples.iterator()
            while (iter.hasNext()) {
                val rp = iter.next()
                val age = now - rp.start
                if (age >= RIPPLE_MS) {
                    iter.remove()
                    continue
                }
                val f = age / RIPPLE_MS.toFloat()
                val r = big * 0.05f + big * 0.55f * f
                m.setScale(r, r)
                m.postTranslate(rp.x, rp.y)
                rippleShader.setLocalMatrix(m)
                ripplePaint.shader = rippleShader
                ripplePaint.alpha = ((1f - f) * (1f - f) * 255).toInt()
                canvas.drawCircle(rp.x, rp.y, r, ripplePaint)
            }
        }

        // Abdunkeln für lesbare Icons (oben leicht, unten stärker)
        if (config.dim > 0) {
            val key = "$w|$h|${config.dim}"
            if (key != dimKey) {
                val a = config.dim / 100f
                dimShader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(
                        Color.argb((a * 0.7f * 255).toInt(), 0, 0, 0),
                        Color.argb((a * 0.35f * 255).toInt(), 0, 0, 0),
                        Color.argb((a * 255).toInt(), 0, 0, 0)
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
                dimKey = key
            }
            dimPaint.shader = dimShader
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), dimPaint)
        }
    }

    companion object {
        const val RIPPLE_MS = 1400L
    }
}
