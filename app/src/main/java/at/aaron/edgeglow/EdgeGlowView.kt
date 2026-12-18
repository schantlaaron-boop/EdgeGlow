package at.aaron.edgeglow

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import android.view.RoundedCorner
import android.view.View
import android.widget.FrameLayout
import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/**
 * Zeichnet den leuchtenden Rand. Besteht aus zwei Ebenen:
 *  - Glow-Ebene: breite Linie, per GPU (RenderEffect) weichgezeichnet
 *  - Kern-Ebene: scharfe, dünne Linie direkt am Bildschirmrand
 * Beide Ebenen teilen sich Pfad, Shader und Animationszustand.
 */
class EdgeGlowView(context: Context) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private var config = GlowConfig()

    private val path = Path()
    private var pathValid = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private var shader: Shader? = null
    private val shaderMatrix = Matrix()

    private val startTime = SystemClock.uptimeMillis()
    private var lastFrame = 0L
    private var running = false
    private var paused = false

    private var drawErrorLogged = false
    private var frameAlpha = 1f
    private var cycleColor = Color.WHITE

    private val glowLayer = Layer(context, true)
    private val coreLayer = Layer(context, false)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        addView(glowLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(coreLayer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private inner class Layer(ctx: Context, private val glow: Boolean) : View(ctx) {
        init {
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onDraw(canvas: Canvas) {
            try {
                drawLayer(canvas, glow)
            } catch (e: Throwable) {
                if (!drawErrorLogged) {
                    drawErrorLogged = true
                    CrashLog.write(context, "Zeichnen", e)
                }
            }
        }
    }

    // ---------------------------------------------------------------- öffentliche API

    fun applyConfig(cfg: GlowConfig) {
        config = cfg
        rebuildGeometry()
        updateBlur()
        computeFrame(SystemClock.uptimeMillis())
        invalidateLayers()
        updateAnimation()
    }

    fun setPaused(p: Boolean) {
        paused = p
        updateAnimation()
    }

    // ---------------------------------------------------------------- Lebenszyklus

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildGeometry()
        computeFrame(SystemClock.uptimeMillis())
        invalidateLayers()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rebuildGeometry()
        updateAnimation()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        running = false
        super.onDetachedFromWindow()
    }

    // ---------------------------------------------------------------- Geometrie & Shader

    private fun cornerRadiusPx(position: Int): Float {
        val bottom = position == RoundedCorner.POSITION_BOTTOM_LEFT || position == RoundedCorner.POSITION_BOTTOM_RIGHT
        val half = if (bottom && config.cornerBottomHalfDp != -2) config.cornerBottomHalfDp else config.cornerHalfDp
        if (half >= 0) return half * density / 2f
        val r = display?.getRoundedCorner(position)?.radius ?: 0
        return if (r > 0) r.toFloat() else 32f * density
    }

    private fun rebuildGeometry() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) {
            pathValid = false
            return
        }
        val lineW = if (config.calibrate) max(1f * density, 1f) else max(config.thickness * density, 1f)
        val offset = config.edgeOffsetHalfDp * density / 2f
        val inset = lineW / 2f + offset
        val radii = floatArrayOf(
            max(0f, cornerRadiusPx(RoundedCorner.POSITION_TOP_LEFT) - inset),
            max(0f, cornerRadiusPx(RoundedCorner.POSITION_TOP_RIGHT) - inset),
            max(0f, cornerRadiusPx(RoundedCorner.POSITION_BOTTOM_RIGHT) - inset),
            max(0f, cornerRadiusPx(RoundedCorner.POSITION_BOTTOM_LEFT) - inset),
        )
        SmoothCorners.build(path, inset, inset, w - inset, h - inset, radii, config.smoothing / 100f)
        pathValid = true

        val cx = w / 2f
        val cy = h / 2f
        shader = when (config.mode) {
            GlowMode.GRADIENT ->
                if (config.colors.size >= 2) {
                    SweepGradient(cx, cy, (config.colors + config.colors[0]).toIntArray(), null)
                } else null
            GlowMode.RAINBOW -> {
                val hues = IntArray(7) { i -> Color.HSVToColor(floatArrayOf(i * 60f, 1f, 1f)) }
                SweepGradient(cx, cy, hues, null)
            }
            GlowMode.SOLID, GlowMode.CYCLE -> null
        }
    }

    private fun updateBlur() {
        val radius = if (config.calibrate) 0f else config.glowSize * density * 0.6f
        glowLayer.setRenderEffect(
            if (radius >= 1f) RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.DECAL) else null
        )
    }

    // ---------------------------------------------------------------- Animation

    private fun rotationsPerSecond(): Float = config.speed / 100f * 0.8f

    private fun computeFrame(now: Long) {
        val t = (now - startTime) / 1000f
        val rps = rotationsPerSecond()
        val angle = ((t * rps * 360f) % 360f)

        shader?.let {
            shaderMatrix.setRotate(angle, width / 2f, height / 2f)
            it.setLocalMatrix(shaderMatrix)
        }

        if (config.mode == GlowMode.CYCLE) {
            val cols = config.colors
            cycleColor = if (cols.size <= 1) {
                val hsv = FloatArray(3)
                Color.colorToHSV(cols.firstOrNull() ?: Color.RED, hsv)
                hsv[0] = (hsv[0] + angle) % 360f
                Color.HSVToColor(hsv)
            } else {
                val p = t * rps * cols.size
                val idx = floor(p).toInt()
                val f = p - idx
                lerpColor(cols[idx.mod(cols.size)], cols[(idx + 1).mod(cols.size)], f)
            }
        }

        frameAlpha = if (config.breathe) {
            val period = 5f - 3.5f * (config.speed / 100f)
            val s = 0.5f + 0.5f * sin(2.0 * PI * t / period).toFloat()
            0.25f + 0.75f * s
        } else 1f
    }

    private fun shouldRun(): Boolean =
        isAttachedToWindow && !paused && config.enabled && config.isAnimated

    private val ticker = object : Runnable {
        override fun run() {
            if (!shouldRun()) {
                running = false
                return
            }
            val now = SystemClock.uptimeMillis()
            val interval = 1000L / max(config.fps, 1)
            if (now - lastFrame >= interval - 3) {
                lastFrame = now
                computeFrame(now)
                invalidateLayers()
            }
            postOnAnimation(this)
        }
    }

    private fun updateAnimation() {
        if (shouldRun()) {
            if (!running) {
                running = true
                postOnAnimation(ticker)
            }
        } else {
            removeCallbacks(ticker)
            running = false
        }
    }

    private fun invalidateLayers() {
        glowLayer.invalidate()
        coreLayer.invalidate()
    }

    // ---------------------------------------------------------------- Zeichnen

    private fun drawLayer(canvas: Canvas, glow: Boolean) {
        if (!pathValid || !config.enabled) return
        if (config.calibrate) {
            if (glow) return
            paint.shader = null
            paint.color = Color.WHITE
            paint.strokeWidth = max(1f * density, 1f)
            canvas.drawPath(path, paint)
            return
        }
        val thicknessPx = config.thickness * density
        var alpha = config.opacity / 100f * frameAlpha

        if (glow) {
            if (config.glowSize <= 0 || config.glowStrength <= 0) return
            paint.strokeWidth = thicknessPx + config.glowSize * density * 1.4f
            alpha *= config.glowStrength / 100f
        } else {
            if (config.thickness <= 0) return
            paint.strokeWidth = thicknessPx
        }

        val s = shader
        paint.shader = s
        paint.color = when {
            s != null -> Color.WHITE
            config.mode == GlowMode.CYCLE -> cycleColor
            else -> config.colors.firstOrNull() ?: Color.WHITE
        }
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        canvas.drawPath(path, paint)
    }

    companion object {
        /** Vom System gemeldeter Eckenradius oben-links in dp (0 = unbekannt). */
        fun detectedRadiusDp(view: View): Float {
            val d = view.display ?: return 0f
            val r = d.getRoundedCorner(RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
            return r / view.resources.displayMetrics.density
        }

        fun lerpColor(a: Int, b: Int, f: Float): Int {
            val inv = 1f - f
            return Color.argb(
                (Color.alpha(a) * inv + Color.alpha(b) * f).toInt(),
                (Color.red(a) * inv + Color.red(b) * f).toInt(),
                (Color.green(a) * inv + Color.green(b) * f).toInt(),
                (Color.blue(a) * inv + Color.blue(b) * f).toInt()
            )
        }
    }
}
