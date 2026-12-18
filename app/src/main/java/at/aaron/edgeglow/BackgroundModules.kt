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

/** Ring um die Frontkamera, zeigt den Akkustand. Zeichnet nur bei Änderungen (Laden: sanfte Animation). */
class CameraRing(private val ctx: Context) {

    private val wm = ctx.getSystemService(WindowManager::class.java)
    private var view: RingView? = null
    private var cfg = ModuleConfig()
    private var level = 1f
    private var charging = false
    private var paused = false

    fun update(c: ModuleConfig) {
        cfg = c
        val visible = c.ringEnabled && Perms.overlay(ctx) && (!c.ringOnlyCharging || charging)
        if (visible) {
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
        if (changed) update(cfg) else view?.invalidate()
    }

    fun setPaused(p: Boolean) {
        paused = p
        view?.updateAnim()
    }

    fun reattach() {
        if (view != null) {
            detach()
            update(cfg)
        }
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
        val top = rects.firstOrNull { it.top < bounds.height() / 3 && it.width() < bounds.width() / 2 }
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
        val height = cut.bottom + (cfg.ringGap + cfg.ringThickness + 12) * d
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
        private val oval = RectF()
        private var animating = false
        private val ticker = object : Runnable {
            override fun run() {
                if (!animating) return
                invalidate()
                postDelayed(this, 33)
            }
        }

        fun updateAnim() {
            val want = charging && !paused && isAttachedToWindow
            if (want && !animating) {
                animating = true
                post(ticker)
            } else if (!want) {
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
            // Fenster liegt bei y=0 → Bildschirm-Koordinaten = Fenster-Koordinaten (x evtl. versetzt)
            val loc = IntArray(2)
            getLocationOnScreen(loc)
            val cx = cut.exactCenterX() - loc[0]
            val cy = cut.exactCenterY() - loc[1]
            val thick = cfg.ringThickness * d
            val r = max(cut.width(), cut.height()) / 2f + cfg.ringGap * d + thick / 2f
            oval.set(cx - r, cy - r, cx + r, cy + r)

            track.strokeWidth = thick
            track.color = Color.argb(60, 255, 255, 255)
            canvas.drawOval(oval, track)

            val col = when {
                charging -> Color.parseColor("#4CE38A")
                level < 0.15f -> Color.parseColor("#FF4D4D")
                level < 0.35f -> Color.parseColor("#FFB547")
                else -> Color.WHITE
            }
            arc.strokeWidth = thick
            arc.color = col
            canvas.drawArc(oval, -90f, 360f * level.coerceIn(0.01f, 1f), false, arc)

            if (charging && animating) {
                // wandernder Lichtpunkt beim Laden
                val a = (SystemClock.uptimeMillis() % 2000L) / 2000f * 360f - 90f
                arc.color = Color.argb(220, 255, 255, 255)
                canvas.drawArc(oval, a, 28f, false, arc)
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
