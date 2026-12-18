package at.aaron.edgeglow

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent

/**
 * Bedienungshilfe-Dienst, der den Rand als System-Overlay über ALLEN Apps,
 * der Statusleiste und der Navigationsleiste zeichnet.
 * Vorteile gegenüber einem normalen Overlay: wird von ColorOS kaum beendet,
 * startet nach dem Neustart automatisch und Touches gehen sauber durch.
 */
class GlowService : AccessibilityService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private var windowManager: WindowManager? = null
    private var glowView: EdgeGlowView? = null
    private var prefs: SharedPreferences? = null
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> glowView?.setPaused(true)
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> glowView?.setPaused(false)
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        try {
            setup()
        } catch (e: Throwable) {
            CrashLog.write(this, "Dienst-Start", e)
        }
    }

    private fun setup() {
        windowManager = getSystemService(WindowManager::class.java)
        prefs = GlowConfig.prefs(this).also { it.registerOnSharedPreferenceChangeListener(this) }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, filter)
        }
        receiverRegistered = true

        refresh()
        GlowTileService.requestUpdate(this)
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        refresh()
    }

    private fun refresh() {
        try {
            refreshInner()
        } catch (e: Throwable) {
            CrashLog.write(this, "Rand aktualisieren", e)
        }
    }

    private fun refreshInner() {
        val cfg = GlowConfig.load(this)
        if (cfg.enabled) {
            val v = glowView ?: attachOverlay() ?: return
            v.applyConfig(cfg)
        } else {
            detachOverlay()
        }
        GlowTileService.requestUpdate(this)
    }

    private fun attachOverlay(): EdgeGlowView? {
        val wm = windowManager ?: return null
        val view = EdgeGlowView(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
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
            title = "EdgeGlow"
        }
        return try {
            wm.addView(view, lp)
            glowView = view
            view
        } catch (e: Exception) {
            CrashLog.write(this, "Overlay hinzufügen", e)
            null
        }
    }

    private fun detachOverlay() {
        val v = glowView ?: return
        try {
            windowManager?.removeView(v)
        } catch (e: Exception) {
        }
        glowView = null
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Bei Drehung neue Ecken/Größe übernehmen
        glowView?.let { v ->
            v.post { v.applyConfig(GlowConfig.load(this)) }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Keine Inhalte werden gelesen – der Dienst dient nur dem Overlay.
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    private fun cleanup() {
        prefs?.unregisterOnSharedPreferenceChangeListener(this)
        prefs = null
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (e: Exception) {
            }
            receiverRegistered = false
        }
        detachOverlay()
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
