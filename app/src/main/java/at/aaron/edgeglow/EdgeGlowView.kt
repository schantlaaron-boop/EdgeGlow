package at.aaron.edgeglow

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.os.SystemClock
import android.view.RoundedCorner
import android.view.View
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Zeichnet den leuchtenden Rand – auf Akku optimiert:
 *  - Das weiche Leuchten wird nur EINMAL (bei Größen-/Formänderung) in voller Auflösung
 *    als Alpha-Maske weichgezeichnet. Pro Bild wird die Maske nur noch eingefärbt.
 *  - Gezeichnet wird nur im schmalen Randstreifen, nicht über den ganzen Bildschirm.
 *  - Die Animation weckt die CPU nur so oft wie die eingestellte Bildrate, nicht bei jedem Display-Takt.
 *  - Ohne Animation (Einfarbig, Geschwindigkeit 0) wird genau ein Bild gezeichnet und dann nichts mehr.
 */
class EdgeGlowView(context: Context) : View(context) {

    private val density = resources.displayMetrics.density
    private var config = GlowConfig()

    private val path = Path()
    private var pathValid = false
    private var maxCornerPx = 0f

    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var shader: Shader? = null
    private val shaderMatrix = Matrix()

    // Vorberechnete, weichgezeichnete Glow-Maske (viertel Auflösung)
    private var glowMask: Bitmap? = null
    private var maskKey = ""
    // Maske in voller Auflösung; nur bei sehr großem Weichzeichner halbe Auflösung (dort unsichtbar)
    private var maskScaleInv = 1
    private val bands = ArrayList<Pair<Rect, RectF>>(4)

    private val startTime = SystemClock.uptimeMillis()
    private var running = false
    private var paused = false
    private var systemPowerSave = false

    // Modus "Passend": dynamische Farben mit weichem Übergang
    private var dynFrom = norm(Palette.NEUTRAL)
    private var dynTo = norm(Palette.NEUTRAL)
    private var dynStart = 0L
    private var transitioning = false
    private var dynShown: IntArray? = null
    private var dynPos: FloatArray? = null

    private fun norm(cols: List<Int>): IntArray = IntArray(4) { cols[it % cols.size] }

    private fun currentDyn(now: Long = SystemClock.uptimeMillis()): IntArray {
        if (!transitioning) return dynTo
        var t = ((now - dynStart) / config.adaptiveTransitionMs.coerceAtLeast(50).toFloat()).coerceIn(0f, 1f)
        t = t * t * (3 - 2 * t)
        if (t >= 1f) transitioning = false
        return IntArray(4) { lerpColor(dynFrom[it], dynTo[it], t) }
    }

    private fun dynShader(cols: IntArray): Shader {
        val pos = dynPos
        if (pos == null || pos.size != cols.size) {
            return SweepGradient(width / 2f, height / 2f, cols + cols[0], null)
        }
        // Ambilight: Farben an festen Winkeln, sauber über 0°/360° verbunden
        val first = pos.first()
        val last = pos.last()
        val span = (1f - last) + first
        val f = if (span > 0f) (1f - last) / span else 0.5f
        val wrap = lerpColor(cols.last(), cols.first(), f)
        return SweepGradient(width / 2f, height / 2f, intArrayOf(wrap) + cols + intArrayOf(wrap), floatArrayOf(0f) + pos + floatArrayOf(1f))
    }

    /** Neue passende Farben – blendet weich über. positions = Ambilight-Winkel (0..1) oder null. */
    fun setDynamicColors(cols: List<Int>, positions: FloatArray? = null) {
        if (cols.isEmpty()) return
        val target = if (positions != null && positions.size == cols.size) cols.toIntArray() else norm(cols)
        val posChanged = (positions == null) != (dynPos == null) || (positions != null && dynPos != null && positions.size != dynPos!!.size)
        dynPos = if (positions != null && positions.size == cols.size) positions else null
        if (target.contentEquals(dynTo) && !posChanged) return
        if (posChanged || target.size != dynTo.size) {
            // Wechsel zwischen normal/Ambilight: direkt umschalten
            dynFrom = target
            dynTo = target
            dynShown = null
            transitioning = false
            computeFrame(SystemClock.uptimeMillis())
            invalidate()
            return
        }
        dynFrom = currentDyn()
        dynTo = target
        dynStart = SystemClock.uptimeMillis()
        transitioning = true
        updateAnimation()
    }

    private var frameAlpha = 1f
    private var autoBright = 1f
    private var autoBrightTarget = 1f

    /** Helligkeit vom Bildschirm (Live-Modus): weich angleichen. */
    fun setAdaptiveBrightness(f: Float) {
        autoBrightTarget = f.coerceIn(0.3f, 1f)
        if (!running) {
            autoBright = autoBrightTarget
            invalidate()
        }
    }

    /** 0..1 Puls beim Farbwechsel. */
    private fun pulseAmount(): Float {
        if (!config.adaptivePulse || !transitioning || config.mode != GlowMode.ADAPTIVE) return 0f
        val t = ((SystemClock.uptimeMillis() - dynStart) / config.adaptiveTransitionMs.coerceAtLeast(50).toFloat()).coerceIn(0f, 1f)
        return sin(PI * t).toFloat()
    }
    private var cycleColor = Color.WHITE
    private val hsvTmp = FloatArray(3)

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    // ---------------------------------------------------------------- öffentliche API

    fun applyConfig(cfg: GlowConfig) {
        config = cfg
        rebuildGeometry()
        computeFrame(SystemClock.uptimeMillis())
        invalidate()
        updateAnimation()
    }

    fun setPaused(p: Boolean) {
        paused = p
        updateAnimation()
    }

    /** System-Energiesparmodus an/aus – stoppt im Eco-Modus die Animation. */
    fun setSystemPowerSave(on: Boolean) {
        systemPowerSave = on
        computeFrame(SystemClock.uptimeMillis())
        invalidate()
        updateAnimation()
    }

    // ---------------------------------------------------------------- Lebenszyklus

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildGeometry()
        computeFrame(SystemClock.uptimeMillis())
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        rebuildGeometry()
        updateAnimation()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(ticker)
        running = false
        glowMask?.recycle()
        glowMask = null
        maskKey = ""
        super.onDetachedFromWindow()
    }

    // ---------------------------------------------------------------- Geometrie

    private fun cornerRadiusPx(position: Int): Float {
        val bottom = position == RoundedCorner.POSITION_BOTTOM_LEFT || position == RoundedCorner.POSITION_BOTTOM_RIGHT
        val half = if (bottom && config.cornerBottomHalfDp != -2) config.cornerBottomHalfDp else config.cornerHalfDp
        if (half >= 0) return half * density / 2f
        val r = display?.getRoundedCorner(position)?.radius ?: 0
        return if (r > 0) r.toFloat() else 32f * density
    }

    private fun coreWidthPx(): Float =
        if (config.calibrate) max(density, 1f) else max(config.thickness * density, 1f)

    private fun glowStrokePx(): Float = config.thickness * density + config.glowSize * density * 1.4f
    private fun glowBlurPx(): Float = config.glowSize * density * 0.6f

    private fun rebuildGeometry() {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) {
            pathValid = false
            return
        }
        val offset = config.edgeOffsetHalfDp * density / 2f
        val inset = coreWidthPx() / 2f + offset
        val radii = floatArrayOf(
            max(0f, cornerRadiusPx(RoundedCorner.POSITION_TOP_LEFT) - inset),
            max(0f, cornerRadiusPx(RoundedCorner.POSITION_TOP_RIGHT) - inset),
            max(0f, cornerRadiusPx(RoundedCorner.POSITION_BOTTOM_RIGHT) - inset),
            max(0f, cornerRadiusPx(RoundedCorner.POSITION_BOTTOM_LEFT) - inset),
        )
        maxCornerPx = (radii.maxOrNull() ?: 0f) * (1f + config.smoothing / 100f) + inset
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
            GlowMode.ADAPTIVE -> dynShader(currentDyn()).also { dynShown = currentDyn() }
            GlowMode.SOLID, GlowMode.CYCLE -> null
        }
        rebuildGlowMask()
    }

    /** Berechnet das weiche Leuchten einmalig als Alpha-Maske (volle Auflösung). */
    private fun rebuildGlowMask() {
        val w = width
        val h = height
        val wantGlow = !config.calibrate && config.glowSize > 0 && config.glowStrength > 0
        if (!wantGlow || w <= 0 || h <= 0) {
            glowMask?.recycle()
            glowMask = null
            maskKey = ""
            return
        }
        val key = "$w|$h|${config.thickness}|${config.glowSize}|${config.cornerHalfDp}|${config.cornerBottomHalfDp}|" +
            "${config.smoothing}|${config.edgeOffsetHalfDp}"
        if (key == maskKey && glowMask != null) return

        maskScaleInv = if (glowBlurPx() >= 120f) 2 else 1
        val s = 1f / maskScaleInv
        val bw = ceil(w * s).toInt().coerceAtLeast(1)
        val bh = ceil(h * s).toInt().coerceAtLeast(1)
        val bmp = try {
            Bitmap.createBitmap(bw, bh, Bitmap.Config.ALPHA_8)
        } catch (e: Throwable) {
            null
        } ?: return

        val scaled = Path()
        val m = Matrix().apply { setScale(s, s) }
        path.transform(m, scaled)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeJoin = Paint.Join.ROUND
            color = Color.WHITE
            strokeWidth = max(glowStrokePx() * s, 1f)
            val blur = glowBlurPx() * s
            if (blur >= 0.5f) maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
        Canvas(bmp).drawPath(scaled, p)

        glowMask?.recycle()
        glowMask = bmp
        maskKey = key
        rebuildBands()
    }

    /** Nur der Randbereich wird pro Bild gezeichnet: oben, unten, links, rechts. */
    private fun rebuildBands() {
        bands.clear()
        val w = width
        val h = height
        val q = maskScaleInv
        // Reichweite des Leuchtens vom Rand nach innen
        val reach = glowStrokePx() / 2f + glowBlurPx() * 2.2f + max(0f, config.edgeOffsetHalfDp * density / 2f)
        fun snap(v: Float): Int = (ceil(v / q).toInt() * q)
        val side = snap(reach).coerceAtMost(w / 2 / q * q)
        val capH = snap(max(reach, maxCornerPx + reach * 0.5f)).coerceAtMost(h / 2 / q * q)
        if (side <= 0 || capH <= 0) return
        fun add(l: Int, t: Int, r: Int, b: Int) {
            if (r <= l || b <= t) return
            bands.add(Rect(l / q, t / q, r / q, b / q) to RectF(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat()))
        }
        val wq = w / q * q
        val hq = h / q * q
        add(0, 0, wq, capH)                     // oben inkl. Ecken
        add(0, hq - capH, wq, hq)               // unten inkl. Ecken
        add(0, capH, side, hq - capH)           // links
        add(wq - side, capH, wq, hq - capH)     // rechts
    }

    // ---------------------------------------------------------------- Animation

    private fun rotationsPerSecond(): Float = config.speed / 100f * 0.8f

    private fun animationAllowed(): Boolean = !(config.eco && systemPowerSave)

    private fun computeFrame(now: Long) {
        val t = if (animationAllowed()) (now - startTime) / 1000f else 0f
        val rps = rotationsPerSecond()
        val angle = if (config.ambientActive) 0f else ((t * rps * 360f) % 360f)

        if (config.mode == GlowMode.ADAPTIVE && width > 0) {
            val cols = currentDyn(now)
            if (dynShown == null || !cols.contentEquals(dynShown)) {
                shader = dynShader(cols)
                dynShown = cols
            }
        }

        shader?.let {
            shaderMatrix.setRotate(angle, width / 2f, height / 2f)
            it.setLocalMatrix(shaderMatrix)
        }

        if (config.mode == GlowMode.CYCLE) {
            val cols = config.colors
            cycleColor = if (cols.size <= 1) {
                Color.colorToHSV(cols.firstOrNull() ?: Color.RED, hsvTmp)
                hsvTmp[0] = (hsvTmp[0] + angle) % 360f
                Color.HSVToColor(hsvTmp)
            } else {
                val p = t * rps * cols.size
                val idx = floor(p).toInt()
                val f = p - idx
                lerpColor(cols[idx.mod(cols.size)], cols[(idx + 1).mod(cols.size)], f)
            }
        }

        frameAlpha = if (config.breathe && animationAllowed()) {
            val period = 5f - 3.5f * (config.speed / 100f)
            val s = 0.5f + 0.5f * sin(2.0 * PI * t / period).toFloat()
            0.25f + 0.75f * s
        } else 1f
    }

    private fun effectiveFps(): Int {
        val f = max(config.fps, 1)
        return if (config.eco) min(f, 30) else f
    }

    private fun shouldRun(): Boolean =
        isAttachedToWindow && !paused && config.enabled &&
            ((config.isAnimated && animationAllowed()) || (transitioning && config.mode == GlowMode.ADAPTIVE))

    private val ticker = object : Runnable {
        override fun run() {
            if (!shouldRun()) {
                running = false
                return
            }
            computeFrame(SystemClock.uptimeMillis())
            invalidate()
            val interval = 1000L / effectiveFps()
            // Nur so oft aufwachen, wie Bilder gebraucht werden (nicht bei jedem 120-Hz-Takt)
            postOnAnimationDelayed(this, max(0L, interval - 6L))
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

    // ---------------------------------------------------------------- Zeichnen

    override fun onDraw(canvas: Canvas) {
        try {
            drawBorder(canvas)
        } catch (e: Throwable) {
            if (!drawErrorLogged) {
                drawErrorLogged = true
                CrashLog.write(context, "Zeichnen", e)
            }
        }
    }

    private var drawErrorLogged = false

    private fun currentSolidColor(): Int = when (config.mode) {
        GlowMode.CYCLE -> cycleColor
        else -> config.colors.firstOrNull() ?: Color.WHITE
    }

    private fun drawBorder(canvas: Canvas) {
        if (!pathValid || !config.enabled) return

        if (config.calibrate) {
            corePaint.shader = null
            corePaint.color = Color.WHITE
            corePaint.strokeWidth = coreWidthPx()
            canvas.drawPath(path, corePaint)
            return
        }

        autoBright += (autoBrightTarget - autoBright) * 0.15f
        val pulse = pulseAmount()
        val baseAlpha = config.opacity / 100f * frameAlpha * autoBright
        val s = shader

        // 1) Leuchten: vorberechnete Maske, nur im Randstreifen, eingefärbt per Shader/Farbe
        val mask = glowMask
        if (mask != null) {
            glowPaint.shader = s
            glowPaint.color = if (s != null) Color.WHITE else currentSolidColor()
            glowPaint.alpha = ((baseAlpha * config.glowStrength / 100f * (1f + 0.8f * pulse)).coerceIn(0f, 1f) * 255).toInt()
            for ((src, dst) in bands) canvas.drawBitmap(mask, src, dst, glowPaint)
        }

        // 2) Scharfe Linie
        if (config.thickness > 0) {
            corePaint.shader = s
            corePaint.color = if (s != null) Color.WHITE else currentSolidColor()
            corePaint.alpha = (baseAlpha.coerceIn(0f, 1f) * 255).toInt()
            corePaint.strokeWidth = config.thickness * density * (1f + 0.7f * pulse)
            canvas.drawPath(path, corePaint)
        }
    }

    companion object {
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
