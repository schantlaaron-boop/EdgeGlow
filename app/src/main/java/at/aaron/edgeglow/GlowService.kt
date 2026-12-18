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
    private var prefs: SharedPreferences? = null
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> controller?.setPaused(true)
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> controller?.setPaused(false)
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
