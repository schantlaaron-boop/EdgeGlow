package at.aaron.edgeglow

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.Process
import android.provider.Settings
import java.io.File

/** Einstellungen der Zusatz-Module (prozessübergreifend lesbar, wie GlowConfig). */
data class ModuleConfig(
    val ringEnabled: Boolean = false,
    val ringThickHalf: Int = 3,     // halbe dp (3 = 1,5 dp)
    val ringGapHalf: Int = 3,       // halbe dp Abstand zur Kamera
    val ringOffX: Int = 0,          // halbe dp Feinjustierung
    val ringOffY: Int = 0,
    val ringColor: String = "battery", // battery | white | accent | rainbow
    val ringPercent: Boolean = false,
    val ringHideLandscape: Boolean = true,
    val ringChargeAnim: Boolean = true,
    val ringLowPulse: Boolean = true,
    val ringOnlyCharging: Boolean = false,
    val rotateEnabled: Boolean = false,
    val rotateApps: Set<String> = emptySet(),
    val batteryLog: Boolean = true,
    val chargeAlarm: Boolean = false,
    val chargeAlarmLevel: Int = 80,
    val lowAlarm: Boolean = false,
    val lowAlarmLevel: Int = 20,
) {
    val batteryAlarms: Boolean get() = chargeAlarm || lowAlarm

    fun save(ctx: Context) {
        prefs(ctx).edit()
            .putBoolean("ring", ringEnabled)
            .putInt("ring_thick_h", ringThickHalf)
            .putInt("ring_gap_h", ringGapHalf)
            .putInt("ring_off_x", ringOffX)
            .putInt("ring_off_y", ringOffY)
            .putString("ring_color", ringColor)
            .putBoolean("ring_percent", ringPercent)
            .putBoolean("ring_hide_land", ringHideLandscape)
            .putBoolean("ring_charge_anim", ringChargeAnim)
            .putBoolean("ring_low_pulse", ringLowPulse)
            .putBoolean("ring_charging", ringOnlyCharging)
            .putBoolean("rotate", rotateEnabled)
            .putStringSet("rotate_apps", rotateApps)
            .putBoolean("battery_log", batteryLog)
            .putBoolean("charge_alarm", chargeAlarm)
            .putInt("charge_alarm_lvl", chargeAlarmLevel)
            .putBoolean("low_alarm", lowAlarm)
            .putInt("low_alarm_lvl", lowAlarmLevel)
            .commit()
    }

    companion object {
        @Suppress("DEPRECATION")
        fun prefs(ctx: Context): SharedPreferences =
            ctx.applicationContext.getSharedPreferences("modules", Context.MODE_MULTI_PROCESS)

        fun load(ctx: Context): ModuleConfig {
            val p = prefs(ctx)
            val d = ModuleConfig()
            return ModuleConfig(
                ringEnabled = p.getBoolean("ring", d.ringEnabled),
                ringThickHalf = p.getInt("ring_thick_h", d.ringThickHalf),
                ringGapHalf = p.getInt("ring_gap_h", d.ringGapHalf),
                ringOffX = p.getInt("ring_off_x", d.ringOffX),
                ringOffY = p.getInt("ring_off_y", d.ringOffY),
                ringColor = p.getString("ring_color", d.ringColor) ?: d.ringColor,
                ringPercent = p.getBoolean("ring_percent", d.ringPercent),
                ringHideLandscape = p.getBoolean("ring_hide_land", d.ringHideLandscape),
                ringChargeAnim = p.getBoolean("ring_charge_anim", d.ringChargeAnim),
                ringLowPulse = p.getBoolean("ring_low_pulse", d.ringLowPulse),
                ringOnlyCharging = p.getBoolean("ring_charging", d.ringOnlyCharging),
                rotateEnabled = p.getBoolean("rotate", d.rotateEnabled),
                rotateApps = HashSet(p.getStringSet("rotate_apps", emptySet()) ?: emptySet()),
                batteryLog = p.getBoolean("battery_log", d.batteryLog),
                chargeAlarm = p.getBoolean("charge_alarm", d.chargeAlarm),
                chargeAlarmLevel = p.getInt("charge_alarm_lvl", d.chargeAlarmLevel),
                lowAlarm = p.getBoolean("low_alarm", d.lowAlarm),
                lowAlarmLevel = p.getInt("low_alarm_lvl", d.lowAlarmLevel),
            )
        }
    }
}

object Perms {
    fun overlay(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)

    fun usageAccess(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }
}

/** Ein Messpunkt des Akkus. */
data class BatterySample(val time: Long, val level: Int, val charging: Boolean, val tempTenths: Int)

/** Speichert Akkustand-Verlauf (14 Tage) als kleine CSV-Datei. */
object BatteryLog {
    private const val KEEP_MS = 14L * 24 * 3600 * 1000

    private fun file(ctx: Context) = File(ctx.filesDir, "battery_log.csv")

    fun current(ctx: Context): BatterySample? {
        val f = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val i = (if (android.os.Build.VERSION.SDK_INT >= 33) {
            ctx.applicationContext.registerReceiver(null, f, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ctx.applicationContext.registerReceiver(null, f)
        }) ?: return null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (level < 0 || scale <= 0) return null
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return BatterySample(System.currentTimeMillis(), level * 100 / scale, charging, i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0))
    }

    @Synchronized
    fun record(ctx: Context, s: BatterySample, force: Boolean = false) {
        try {
            val f = file(ctx)
            val last = if (f.exists()) readLast(f) else null
            if (!force && last != null && last.level == s.level && last.charging == s.charging && s.time - last.time < 10 * 60_000) return
            f.appendText("${s.time},${s.level},${if (s.charging) 1 else 0},${s.tempTenths}\n")
            if (f.length() > 300_000) prune(f)
        } catch (e: Exception) {
        }
    }

    fun sample(ctx: Context) {
        if (!ModuleConfig.load(ctx).batteryLog) return
        current(ctx)?.let { record(ctx, it) }
    }

    private fun readLast(f: File): BatterySample? = try {
        f.readLines().lastOrNull()?.let { parse(it) }
    } catch (e: Exception) {
        null
    }

    private fun parse(line: String): BatterySample? {
        val p = line.split(",")
        if (p.size < 4) return null
        return try {
            BatterySample(p[0].toLong(), p[1].toInt(), p[2] == "1", p[3].toInt())
        } catch (e: Exception) {
            null
        }
    }

    private fun prune(f: File) {
        val cutoff = System.currentTimeMillis() - KEEP_MS
        val kept = f.readLines().filter { (parse(it)?.time ?: 0) >= cutoff }
        f.writeText(kept.joinToString("\n", postfix = "\n"))
    }

    fun all(ctx: Context): List<BatterySample> = try {
        val f = file(ctx)
        if (!f.exists()) emptyList() else f.readLines().mapNotNull { parse(it) }.sortedBy { it.time }
    } catch (e: Exception) {
        emptyList()
    }

    fun clear(ctx: Context) {
        file(ctx).delete()
    }
}
