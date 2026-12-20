package at.aaron.edgeglow

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Build
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Bedienungshilfe-Modus: Rand als Accessibility-Overlay (auch über Sperrbildschirm).
 * Liest keine Bildschirminhalte.
 */
class GlowService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private var controller: OverlayController? = null

    // ---------------------------------------------------------- Screenshots für "Passend"
    private val shotHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var shotWorker: android.os.HandlerThread? = null
    private var screenOn = true
    private var shotBusy = false
    private var lastBright = 1f
    @Volatile private var shotCfg = GlowConfig()
    private val analyzer = FrameAnalyzer({ shotCfg }, { cols, pos -> sendColors(cols, pos) }, { f -> lastBright = f })

    private fun shotsWanted(c: GlowConfig) =
        c.enabled && c.mode == GlowMode.ADAPTIVE && c.adaptiveSource == "a11y" && android.os.Build.VERSION.SDK_INT >= 30

    private val shotLoop = object : Runnable {
        override fun run() {
            val c = GlowConfig.load(this@GlowService)
            if (!shotsWanted(c)) return
            if (c != shotCfg) {
                val reset = c.adaptiveStyle != shotCfg.adaptiveStyle || c.adaptiveAmbient != shotCfg.adaptiveAmbient ||
                    c.adaptiveArea != shotCfg.adaptiveArea || c.adaptiveCount != shotCfg.adaptiveCount
                shotCfg = c
                if (reset) analyzer.reset()
            }
            if (screenOn && !shotBusy) takeShot()
            shotHandler.postDelayed(this, c.adaptiveRateMs.coerceAtLeast(400).toLong())
        }
    }

    private fun sendColors(cols: List<Int>?, pos: FloatArray?) {
        val i = Intent(OverlayService.ACTION_A11Y_COLORS).setPackage(packageName)
            .putExtra("bright", lastBright)
        if (cols != null) i.putExtra("cols", cols.toIntArray())
        if (pos != null) i.putExtra("pos", pos)
        sendBroadcast(i)
    }

    private fun heartbeat() {
        sendBroadcast(Intent(OverlayService.ACTION_A11Y_COLORS).setPackage(packageName)
            .putExtra("hb", true).putExtra("bright", lastBright))
    }

    @android.annotation.SuppressLint("NewApi")
    private fun takeShot() {
        val worker = shotWorker ?: android.os.HandlerThread("a11y-shot").also { it.start(); shotWorker = it }
        shotBusy = true
        try {
            takeScreenshot(android.view.Display.DEFAULT_DISPLAY, mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    android.os.Handler(worker.looper).post {
                        try {
                            val hb = result.hardwareBuffer
                            val hw = android.graphics.Bitmap.wrapHardwareBuffer(hb, result.colorSpace)
                            if (hw != null) {
                                val soft = hw.copy(android.graphics.Bitmap.Config.ARGB_8888, false)
                                hw.recycle()
                                if (soft != null) {
                                    val longSide = 128f
                                    val f = longSide / maxOf(soft.width, soft.height)
                                    val w = maxOf(1, (soft.width * f).toInt())
                                    val h = maxOf(1, (soft.height * f).toInt())
                                    val small = android.graphics.Bitmap.createScaledBitmap(soft, w, h, true)
                                    if (small !== soft) soft.recycle()
                                    val px = IntArray(w * h)
                                    small.getPixels(px, 0, w, 0, 0, w, h)
                                    small.recycle()
                                    analyzer.process(px, w, h)
                                    heartbeat()
                                }
                            }
                            hb.close()
                        } catch (e: Throwable) {
                        } finally {
                            shotBusy = false
                        }
                    }
                }

                override fun onFailure(errorCode: Int) {
                    shotBusy = false
                }
            })
        } catch (e: Throwable) {
            shotBusy = false
        }
    }

    private fun updateShots() {
        shotHandler.removeCallbacks(shotLoop)
        if (shotsWanted(GlowConfig.load(this))) shotHandler.post(shotLoop)
    }
    private var prefs: SharedPreferences? = null
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> { controller?.setPaused(true); screenOn = false }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> { controller?.setPaused(false); screenOn = true }
                android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    val pm = getSystemService(android.os.PowerManager::class.java)
                    controller?.setSystemPowerSave(pm?.isPowerSaveMode == true)
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        CrashLog.note(this, "Bedienungshilfe verbunden")
        try {
            // Keine Bedienungshilfe-Ereignisse empfangen – der Dienst soll nie unnötig aufwachen
            serviceInfo = serviceInfo?.apply { eventTypes = 0 }
        } catch (e: Throwable) {
        }
        try {
            controller = OverlayController(this, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, 1f)
            prefs = GlowConfig.prefs(this).also { it.registerOnSharedPreferenceChangeListener(this) }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenReceiver, filter)
            }
            receiverRegistered = true
            refresh()
        } catch (e: Throwable) {
            CrashLog.write(this, "Dienst-Start", e)
        }
        GlowTileService.requestUpdate(this)
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        refresh()
    }

    private fun refresh() {
        try {
            val cfg = GlowConfig.load(this)
            val land = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            if (cfg.enabled && cfg.engine == Engine.A11Y && !(cfg.hideLandscape && land)) controller?.show(cfg) else controller?.hide()
            updateShots()
        } catch (e: Throwable) {
            CrashLog.write(this, "Rand aktualisieren", e)
        }
        GlowTileService.requestUpdate(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller?.reapply(GlowConfig.load(this))
        refresh()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        CrashLog.note(this, "Bedienungshilfe vom System getrennt")
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        shotHandler.removeCallbacks(shotLoop)
        shotWorker?.quitSafely()
        shotWorker = null
        prefs?.unregisterOnSharedPreferenceChangeListener(this)
        prefs = null
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (e: Exception) {
            }
            receiverRegistered = false
        }
        controller?.hide()
        controller = null
        if (instance === this) instance = null
        GlowTileService.requestUpdate(this)
    }

    companion object {
        @Volatile
        var instance: GlowService? = null
            private set

        val isRunning: Boolean get() = instance != null
    }
}
