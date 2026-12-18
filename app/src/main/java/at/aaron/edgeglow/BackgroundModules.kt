package at.aaron.edgeglow

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.max

// ====================================================================== Kamera-Ring

/** Ring um die Frontkamera, zeigt den Akkustand. Zeichnet nur bei Änderungen (Animation nur beim Laden / bei Warnung). */
class CameraRing(private val ctx: Context) {

    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: RingView? = null
    private var cfg = ModuleConfig()
    private var level = 1f
    private var charging = false
    private var paused = false
    private var landscape = false

    fun update(c: ModuleConfig, isLandscape: Boolean = landscape) {
        val geometryChanged = c.ringThickHalf != cfg.ringThickHalf || c.ringGapHalf != cfg.ringGapHalf ||
            c.ringOffY != cfg.ringOffY || isLandscape != landscape
        cfg = c
        landscape = isLandscape
        val visible = c.ringEnabled && Perms.overlay(ctx) && (!c.ringOnlyCharging || charging) &&
            !(c.ringHideLandscape && landscape)
        if (visible) {
            if (view != null && geometryChanged) detach()
            if (view == null) attach()
            view?.invalidate()
            view?.updateAnim()
        } else {
            detach()
        }
    }

    fun onBattery(lvl: Float, chg: Boolean) {
        val changed = chg != charging
        level = lvl
        charging = chg
        if (changed) update(cfg) else {
            view?.invalidate()
            view?.updateAnim()
        }
    }

    fun setPaused(p: Boolean) {
        paused = p
        view?.updateAnim()
    }

    fun reattach(isLandscape: Boolean) {
        detach()
        update(cfg, isLandscape)
    }

    fun detach() {
        val v = view ?: return
        try {
            wm?.removeView(v)
        } catch (e: Exception) {
        }
        view = null
    }

    /** Kamera-Ausschnitt in Bildschirm-Koordinaten (oder geschätzt). */
    private fun cutoutRect(): Rect {
        val metrics = wm?.maximumWindowMetrics
        val bounds = metrics?.bounds ?: Rect(0, 0, 1080, 2400)
        val rects = metrics?.windowInsets?.displayCutout?.boundingRects ?: emptyList()
        val small = rects.filter { it.width() < bounds.width() / 2 && it.height() < bounds.height() / 2 }
        val top = small.minByOrNull { it.top }
        if (top != null) return top
        val d = ctx.resources.displayMetrics.density
        val cx = bounds.width() / 2
        return Rect((cx - 12 * d).toInt(), (24 * d).toInt(), (cx + 12 * d).toInt(), (48 * d).toInt())
    }

    private fun attach() {
        val manager = wm ?: return
        val cut = cutoutRect()
        val d = ctx.resources.displayMetrics.density
        val v = RingView(ctx, cut)
        val height = cut.bottom + (cfg.ringGapHalf / 2f + cfg.ringThickHalf / 2f + max(0, cfg.ringOffY) / 2f + 40) * d
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            height.toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            fitInsetsSides = 0
            alpha = 0.8f
            title = "Kamera-Ring"
        }
        try {
            manager.addView(v, lp)
            view = v
        } catch (e: Exception) {
            CrashLog.write(ctx, "Kamera-Ring anzeigen", e)
        }
    }

    private inner class RingView(c: Context, private val cut: Rect) : View(c) {
        private val d = resources.displayMetrics.density
        private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
        }
        private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 11 * resources.displayMetrics.scaledDensity
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        }
        private val oval = RectF()
        private var animating = false
        private var rainbow: android.graphics.SweepGradient? = null
        private var rainbowCx = -1f
        private val ticker = object : Runnable {
            override fun run() {
                if (!animating) return
                invalidate()
                postDelayed(this, 40)
            }
        }

        private fun lowWarning() = cfg.ringLowPulse && !charging && level < 0.15f

        fun updateAnim() {
            val want = !paused && isAttachedToWindow && ((charging && cfg.ringChargeAnim) || lowWarning())
            if (want && !animating) {
                animating = true
                post(ticker)
            } else if (!want && animating) {
                animating = false
                removeCallbacks(ticker)
                invalidate()
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            updateAnim()
        }

        override fun onDetachedFromWindow() {
            animating = false
            removeCallbacks(ticker)
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            val cx = cut.exactCenterX() - loc[0] + cfg.ringOffX * d / 2f
            val cy = cut.exactCenterY() - loc[1] + cfg.ringOffY * d / 2f
            val thick = max(0.5f, cfg.ringThickHalf / 2f) * d
            val r = max(cut.width(), cut.height()) / 2f + cfg.ringGapHalf * d / 2f + thick / 2f
            oval.set(cx - r, cy - r, cx + r, cy + r)
            val now = SystemClock.uptimeMillis()

            var alphaMul = 1f
            if (lowWarning() && animating) {
                alphaMul = 0.45f + 0.55f * (0.5f + 0.5f * kotlin.math.sin(now / 1000.0 * Math.PI * 1.4).toFloat())
            }

            track.strokeWidth = thick
            track.color = Color.argb((50 * alphaMul).toInt(), 255, 255, 255)
            canvas.drawOval(oval, track)

            arc.strokeWidth = thick
            arc.shader = null
            arc.color = when (cfg.ringColor) {
                "white" -> Color.WHITE
                "accent" -> HubUi.ACCENT
                "rainbow" -> Color.WHITE
                else -> when {
                    charging -> Color.parseColor("#4CE38A")
                    level < 0.15f -> Color.parseColor("#FF4D4D")
                    level < 0.35f -> Color.parseColor("#FFB547")
                    else -> Color.WHITE
                }
            }
            if (cfg.ringColor == "rainbow") {
                if (rainbow == null || rainbowCx != cx) {
                    rainbow = android.graphics.SweepGradient(
                        cx, cy,
                        intArrayOf(
                            Color.parseColor("#FF4FD8"), Color.parseColor("#8E5CFF"), Color.parseColor("#3FA9FF"),
                            Color.parseColor("#4CE38A"), Color.parseColor("#FF9F43"), Color.parseColor("#FF4FD8")
                        ), null
                    )
                    rainbowCx = cx
                }
                arc.shader = rainbow
            }
            arc.alpha = (255 * alphaMul).toInt()
            canvas.drawArc(oval, -90f, 360f * level.coerceIn(0.01f, 1f), false, arc)
            arc.shader = null

            if (charging && cfg.ringChargeAnim && animating) {
                val a = (now % 1800L) / 1800f * 360f - 90f
                arc.color = Color.argb(230, 255, 255, 255)
                canvas.drawArc(oval, a, 26f, false, arc)
            }

            if (cfg.ringPercent) {
                val label = "${(level * 100).toInt()}%"
                txt.alpha = (255 * alphaMul).toInt()
                canvas.drawText(label, cx + r + thick + 5 * d, cy + txt.textSize * 0.36f, txt)
            }
        }
    }
}

// ====================================================================== Auto-Rotation pro App

/**
 * Erlaubt das Drehen nur in ausgewählten Apps: Während eine solche App vorne ist,
 * fordert ein unsichtbares 1×1-Fenster "Sensor-Ausrichtung" an.
 */
class RotationController(private val ctx: Context) {

    private val wm = ctx.getSystemService(WindowManager::class.java)
    private val usm = ctx.getSystemService(UsageStatsManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var apps: Set<String> = emptySet()
    private var active = false
    private var paused = false
    private var forcer: View? = null
    private var currentPkg: String? = null
    private var lastQuery = 0L

    private val poll = object : Runnable {
        override fun run() {
            if (!active || paused) return
            try {
                check()
            } catch (e: Throwable) {
                CrashLog.write(ctx, "Auto-Rotation", e)
            }
            handler.postDelayed(this, 1200)
        }
    }

    fun update(c: ModuleConfig) {
        apps = c.rotateApps
        val want = c.rotateEnabled && Perms.overlay(ctx) && Perms.usageAccess(ctx) && apps.isNotEmpty()
        if (want && !active) {
            active = true
            lastQuery = System.currentTimeMillis() - 60_000
            handler.post(poll)
        } else if (!want && active) {
            stop()
        } else if (want) {
            applyFor(currentPkg)
        }
    }

    fun setPaused(p: Boolean) {
        paused = p
        handler.removeCallbacks(poll)
        if (!p && active) handler.post(poll)
    }

    fun stop() {
        active = false
        handler.removeCallbacks(poll)
        setForce(false)
    }

    private fun check() {
        val now = System.currentTimeMillis()
        val events = usm?.queryEvents(lastQuery - 2000, now) ?: return
        lastQuery = now
        val e = UsageEvents.Event()
        var pkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) pkg = e.packageName
        }
        if (pkg != null && pkg != currentPkg) {
            currentPkg = pkg
            applyFor(pkg)
        }
    }

    private fun applyFor(pkg: String?) {
        setForce(pkg != null && pkg in apps)
    }

    private fun setForce(on: Boolean) {
        if (on && forcer == null) {
            val v = View(ctx)
            val lp = WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                screenOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                alpha = 0f
                title = "Auto-Rotation"
            }
            try {
                wm?.addView(v, lp)
                forcer = v
            } catch (e: Exception) {
                CrashLog.write(ctx, "Auto-Rotation Fenster", e)
            }
        } else if (!on && forcer != null) {
            try {
                wm?.removeView(forcer)
            } catch (e: Exception) {
            }
            forcer = null
        }
    }
}
