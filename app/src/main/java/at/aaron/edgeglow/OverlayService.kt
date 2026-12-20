package at.aaron.edgeglow

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.WindowManager

/**
 * Overlay-Modus: Vordergrunddienst + "Über anderen Apps anzeigen".
 * Braucht keine Bedienungshilfe, wird daher von Play Protect / ColorOS nicht gesperrt.
 */
class OverlayService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {

    private var controller: OverlayController? = null
    private var ring: CameraRing? = null
    private var rotation: RotationController? = null
    private var adaptive: AdaptiveColors? = null
    private var lastBatteryLevel = -1
    private var chargeAlarmFired = false
    private var lowAlarmFired = false

    private fun isLandscape() =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private var prefs: SharedPreferences? = null
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    controller?.setPaused(true); ring?.setPaused(true); rotation?.setPaused(true); adaptive?.setPaused(true)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    controller?.setPaused(false); ring?.setPaused(false); rotation?.setPaused(false); adaptive?.setPaused(false)
                }
                Intent.ACTION_BATTERY_CHANGED -> onBattery(intent)
                ACTION_A11Y_COLORS -> {
                    val bright = intent.getFloatExtra("bright", 1f)
                    if (intent.getBooleanExtra("hb", false)) {
                        adaptive?.onExternalHeartbeat(bright)
                    } else {
                        val cols = intent.getIntArrayExtra("cols")?.toList()
                        adaptive?.onExternal(cols, intent.getFloatArrayExtra("pos"), bright)
                    }
                }
                android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    val pm = getSystemService(android.os.PowerManager::class.java)
                    controller?.setSystemPowerSave(pm?.isPowerSaveMode == true)
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
        CrashLog.note(this, "Overlay-Dienst gestartet")
        WatchdogJob.schedulePeriodic(this)
        try {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } catch (e: Throwable) {
            CrashLog.write(this, "Vordergrunddienst starten", e)
        }
        try {
            controller = OverlayController(this, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, 0.8f)
            ring = CameraRing(this)
            rotation = RotationController(this)
            adaptive = AdaptiveColors(this, { cols, pos ->
                controller?.setDynamicColors(cols, pos)
                publishColors(this, cols)
            }, { f -> controller?.setAdaptiveBrightness(f) })
            prefs = GlowConfig.prefs(this).also { it.registerOnSharedPreferenceChangeListener(this) }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_USER_PRESENT)
                addAction(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
                addAction(Intent.ACTION_BATTERY_CHANGED)
                addAction(ACTION_A11Y_COLORS)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenReceiver, filter)
            }
            receiverRegistered = true
        } catch (e: Throwable) {
            CrashLog.write(this, "Overlay-Dienst Start", e)
        }
        GlowTileService.requestUpdate(this)
    }

    private fun fgsType(capture: Boolean): Int =
        if (capture) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val startCapture = intent?.action == ACTION_START_CAPTURE
        // Jeder startForegroundService-Aufruf verlangt erneut startForeground()
        try {
            startForeground(NOTIF_ID, buildNotification(), fgsType(startCapture || adaptive?.isCapturing == true))
        } catch (e: Throwable) {
            CrashLog.write(this, "Vordergrunddienst erneuern", e)
        }
        if (startCapture) {
            val code = intent!!.getIntExtra(EXTRA_CODE, 0)
            val data: Intent? = if (android.os.Build.VERSION.SDK_INT >= 33) {
                intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(EXTRA_DATA)
            }
            if (data != null) adaptive?.startCapture(code, data)
            setCaptureFlag(this, adaptive?.isCapturing == true)
        }
        refresh()
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // App wurde aus "Zuletzt verwendet" weggewischt → gleich wieder starten
        CrashLog.note(this, "App weggewischt → Rand wird neu gestartet")
        WatchdogJob.scheduleSoon(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        refresh()
    }

    private fun onBattery(i: Intent) {
        val level = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(android.os.BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return
        val status = i.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1)
        val charging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
            status == android.os.BatteryManager.BATTERY_STATUS_FULL
        val pct = level * 100 / scale
        ring?.onBattery(pct / 100f, charging)
        checkAlarms(pct, charging)
        if (pct != lastBatteryLevel) {
            lastBatteryLevel = pct
            if (ModuleConfig.load(this).batteryLog) {
                BatteryLog.record(
                    this,
                    BatterySample(System.currentTimeMillis(), pct, charging, i.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE, 0))
                )
            }
        }
    }

    /** Lade-Erinnerung & Warnung bei niedrigem Akku (je einmal pro Über-/Unterschreiten). */
    private fun checkAlarms(pct: Int, charging: Boolean) {
        val m = ModuleConfig.load(this)
        if (m.chargeAlarm && charging && pct >= m.chargeAlarmLevel) {
            if (!chargeAlarmFired) {
                chargeAlarmFired = true
                alarm(101, "Akku bei $pct %", "Du kannst das Ladekabel jetzt abstecken – schont den Akku.")
            }
        } else if (!charging || pct < m.chargeAlarmLevel - 2) chargeAlarmFired = false

        if (m.lowAlarm && !charging && pct <= m.lowAlarmLevel) {
            if (!lowAlarmFired) {
                lowAlarmFired = true
                alarm(102, "Akku nur noch $pct %", "Zeit, das Handy zu laden.")
            }
        } else if (charging || pct > m.lowAlarmLevel + 2) lowAlarmFired = false
    }

    private fun alarm(id: Int, title: String, text: String) {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(ALARM_CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(ALARM_CHANNEL, "Akku-Hinweise", NotificationManager.IMPORTANCE_HIGH))
        }
        val pi = PendingIntent.getActivity(
            this, 2, Intent(this, BatteryActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = Notification.Builder(this, ALARM_CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(id, n)
        } catch (e: SecurityException) {
        }
    }

    private fun refresh() {
        try {
            val cfg = GlowConfig.load(this)
            val mods = ModuleConfig.load(this)
            val land = isLandscape()
            val showBorder = borderWanted(this, cfg) && !(cfg.hideLandscape && land)
            if (showBorder) controller?.show(cfg) else controller?.hide()
            adaptive?.update(showBorder && cfg.mode == GlowMode.ADAPTIVE, cfg)
            if (cfg.mode != GlowMode.ADAPTIVE || cfg.adaptiveSource != "screen" || !showBorder) {
                if (adaptive?.isCapturing == true) adaptive?.stopCapture()
            }
            setCaptureFlag(this, adaptive?.isCapturing == true)
            ring?.update(mods, land)
            rotation?.update(mods)
            if (!wanted(this)) stopSelf()
        } catch (e: Throwable) {
            CrashLog.write(this, "Overlay aktualisieren", e)
        }
        GlowTileService.requestUpdate(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        controller?.reapply(GlowConfig.load(this))
        adaptive?.onConfigChanged()
        ring?.reattach(isLandscape())
        refresh()
    }

    override fun onDestroy() {
        CrashLog.note(this, "Overlay-Dienst beendet")
        val cfg = GlowConfig.load(this)
        if (wanted(this)) WatchdogJob.scheduleSoon(this)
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
        ring?.detach()
        ring = null
        rotation?.stop()
        rotation = null
        adaptive?.stopAll()
        adaptive = null
        setCaptureFlag(this, false)
        running = false
        GlowTileService.requestUpdate(this)
        super.onDestroy()
    }

    private fun activeSummary(): String {
        val parts = ArrayList<String>()
        if (borderWanted(this)) parts.add("Bildschirmrand")
        val m = ModuleConfig.load(this)
        if (m.ringEnabled) parts.add("Kamera-Ring")
        if (m.rotateEnabled) parts.add("Auto-Rotation")
        if (m.batteryAlarms) parts.add("Akku-Hinweise")
        return if (parts.isEmpty()) "Tippen für den Hub" else parts.joinToString(" · ")
    }

    private fun buildNotification(): Notification {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm?.getNotificationChannel(CHANNEL) == null) {
            val ch = NotificationChannel(CHANNEL, "Module laufen", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Hält Bildschirmrand, Kamera-Ring und Auto-Rotation aktiv"
                setShowBadge(false)
            }
            nm?.createNotificationChannel(ch)
        }
        val pi = PendingIntent.getActivity(
            this, 0,
            Intent(this, HubActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_tile)
            .setContentTitle("Scharfers Hub ist aktiv")
            .setContentText(activeSummary())
            .setContentIntent(pi)
            .setOngoing(true)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    companion object {
        private const val CHANNEL = "edgeglow_running"
        private const val ALARM_CHANNEL = "battery_alarms"
        const val ACTION_START_CAPTURE = "at.aaron.edgeglow.START_CAPTURE"
        const val ACTION_A11Y_COLORS = "at.aaron.edgeglow.A11Y_COLORS"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"

        @Suppress("DEPRECATION")
        private fun runtime(ctx: Context) =
            ctx.applicationContext.getSharedPreferences("runtime", Context.MODE_MULTI_PROCESS)

        fun setCaptureFlag(ctx: Context, on: Boolean) {
            if (runtime(ctx).getBoolean("capturing", false) != on) runtime(ctx).edit().putBoolean("capturing", on).commit()
        }

        /** Aktuell erkannte Farben für die Anzeige in den Einstellungen. */
        fun publishColors(ctx: Context, cols: List<Int>) {
            val s = cols.take(16).joinToString(",") { String.format("#%06X", 0xFFFFFF and it) }
            runtime(ctx).edit().putString("colors", s).apply()
        }

        fun currentColors(ctx: Context): List<Int> = (runtime(ctx).getString("colors", "") ?: "")
            .split(",").mapNotNull { try { android.graphics.Color.parseColor(it) } catch (e: Exception) { null } }

        /** Läuft die Bildschirmfreigabe gerade (aus jedem Prozess lesbar)? */
        fun isCapturing(ctx: Context): Boolean = runtime(ctx).getBoolean("capturing", false)

        /** Ergebnis des Freigabe-Dialogs an den Dienst übergeben. */
        fun startCapture(ctx: Context, resultCode: Int, data: Intent) {
            val i = Intent(ctx, OverlayService::class.java)
                .setAction(ACTION_START_CAPTURE)
                .putExtra(EXTRA_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
            ctx.startForegroundService(i)
        }
        private const val NOTIF_ID = 42

        @Volatile
        var running = false
            private set

        fun borderWanted(ctx: Context, cfg: GlowConfig = GlowConfig.load(ctx)): Boolean =
            cfg.enabled && cfg.engine == Engine.OVERLAY && Settings.canDrawOverlays(ctx)

        /** Braucht irgendein Modul den Hintergrund-Dienst? */
        fun wanted(ctx: Context): Boolean {
            val m = ModuleConfig.load(ctx)
            val overlay = Settings.canDrawOverlays(ctx)
            return borderWanted(ctx) ||
                (m.ringEnabled && overlay) ||
                m.batteryAlarms ||
                (m.rotateEnabled && overlay && Perms.usageAccess(ctx) && m.rotateApps.isNotEmpty())
        }

        /** Startet oder stoppt den Overlay-Dienst passend zu den Einstellungen. */
        fun sync(ctx: Context) {
            if (ModuleConfig.load(ctx).batteryLog) WatchdogJob.schedulePeriodic(ctx)
            val want = wanted(ctx)
            try {
                // Der Dienst läuft in einem eigenen Prozess – jeder Aufruf liefert ihm die neuen Einstellungen.
                if (want) {
                    ctx.startForegroundService(Intent(ctx, OverlayService::class.java))
                } else {
                    ctx.stopService(Intent(ctx, OverlayService::class.java))
                }
            } catch (e: Throwable) {
                CrashLog.write(ctx, "Overlay-Dienst starten", e)
            }
        }
    }
}

/** Startet den Rand nach Neustart / App-Update wieder. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        OverlayService.sync(context)
    }
}
