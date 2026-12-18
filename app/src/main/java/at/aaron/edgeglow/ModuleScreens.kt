package at.aaron.edgeglow

import android.content.Intent
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.abs

// ====================================================================== Kamera-Ring

class RingActivity : BaseScreen() {
    override val screenTitle = "Kamera-Ring"
    override val screenSubtitle = "Akkustand als Ring um die Frontkamera"

    private fun save(m: ModuleConfig) {
        m.save(this)
        OverlayService.sync(this)
    }

    override fun onResume() {
        super.onResume()
        rebuild()
    }

    override fun buildContent() {
        val m = ModuleConfig.load(this)
        if (!Perms.overlay(this)) {
            addCard {
                addView(text("● Berechtigung fehlt", 16f, HubUi.WARN, bold = true))
                addView(label("Der Ring braucht „Über anderen Apps anzeigen“."))
                addView(button("Erlauben") {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                })
            }
        }
        fun upd(block: ModuleConfig.() -> ModuleConfig) = save(ModuleConfig.load(this).block())
        fun half(v: Int) = String.format(java.util.Locale.GERMANY, "%.1f dp", v / 2f)
        addCard {
            addView(switchRow("Kamera-Ring", "Zeigt den Akkustand rund um die Frontkamera", m.ringEnabled) { on -> upd { copy(ringEnabled = on) } })
            addView(switchRow("Prozent anzeigen", "Kleine Zahl neben der Kamera", m.ringPercent) { on -> upd { copy(ringPercent = on) } })
            addView(switchRow("Nur beim Laden anzeigen", null, m.ringOnlyCharging) { on -> upd { copy(ringOnlyCharging = on) } })
            addView(switchRow("Im Querformat ausblenden", "Bei Videos & Spielen", m.ringHideLandscape) { on -> upd { copy(ringHideLandscape = on) } })
        }
        addCard {
            addView(section("Farbe"))
            val chips = LinearLayout(this@RingActivity).apply { orientation = LinearLayout.HORIZONTAL }
            for ((id, name) in listOf("battery" to "Akku", "white" to "Weiß", "accent" to "Lila", "rainbow" to "Regenbogen")) {
                chips.addView(chip(name, m.ringColor == id) { upd { copy(ringColor = id) }; rebuild() },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
            }
            addView(android.widget.HorizontalScrollView(this@RingActivity).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            })
            addView(label(if (m.ringColor == "battery") "Weiß · gelb unter 35 % · rot unter 15 % · grün beim Laden" else "Feste Farbe, unabhängig vom Akkustand"))
        }
        addCard {
            addView(section("Form"))
            addView(sliderRow("Dicke", 1, 12, m.ringThickHalf, { half(it) }) { v -> upd { copy(ringThickHalf = v) } })
            addView(sliderRow("Abstand zur Kamera", 0, 24, m.ringGapHalf, { half(it) }) { v -> upd { copy(ringGapHalf = v) } })
            addView(sliderRow("Verschieben ↔", -30, 30, m.ringOffX, { half(it) }) { v -> upd { copy(ringOffX = v) } })
            addView(sliderRow("Verschieben ↕", -30, 30, m.ringOffY, { half(it) }) { v -> upd { copy(ringOffY = v) } })
            addView(button("Form zurücksetzen", filled = false) {
                upd { copy(ringThickHalf = 3, ringGapHalf = 3, ringOffX = 0, ringOffY = 0) }; rebuild()
            })
        }
        addCard {
            addView(section("Animation"))
            addView(switchRow("Lade-Animation", "Wandernder Lichtpunkt beim Laden", m.ringChargeAnim) { on -> upd { copy(ringChargeAnim = on) } })
            addView(switchRow("Pulsieren unter 15 %", "Warnt dich sanft bei fast leerem Akku", m.ringLowPulse) { on -> upd { copy(ringLowPulse = on) } })
            addView(label("Sonst wird der Ring nur bei Akku-Änderungen neu gezeichnet – praktisch kein Verbrauch."))
        }
    }
}

// ====================================================================== Auto-Rotation

class RotationActivity : BaseScreen() {
    override val screenTitle = "Auto-Rotation"
    override val screenSubtitle = "Drehen nur in ausgewählten Apps"

    private data class AppItem(val pkg: String, val label: String, val icon: Drawable?)

    private var apps: List<AppItem>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Thread {
            val pm = packageManager
            val list = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { AppItem(it.activityInfo.packageName, it.loadLabel(pm).toString(), it.loadIcon(pm)) }
                .filter { it.pkg != packageName }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
            runOnUiThread {
                apps = list
                if (!isDestroyed) rebuild()
            }
        }.start()
    }

    override fun onResume() {
        super.onResume()
        rebuild()
    }

    private fun save(m: ModuleConfig) {
        m.save(this)
        OverlayService.sync(this)
    }

    override fun buildContent() {
        val m = ModuleConfig.load(this)
        val overlay = Perms.overlay(this)
        val usage = Perms.usageAccess(this)
        addCard {
            addView(text("So funktioniert's", 16f, bold = true))
            addView(label("Stell die automatische Drehung des Systems auf AUS (Hochformat). Sobald eine ausgewählte App vorne ist, dreht sich der Bildschirm trotzdem mit."))
            if (!overlay) addView(button("1. „Über anderen Apps anzeigen“ erlauben") {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            })
            if (!usage) addView(button("2. Nutzungsdatenzugriff erlauben") {
                startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            })
            if (overlay && usage) addView(text("✓ Alle Berechtigungen da", 14f, HubUi.OK, bold = true).apply { setPadding(0, dp(8), 0, 0) })
        }
        addCard {
            addView(switchRow("Auto-Rotation pro App", "${m.rotateApps.size} Apps ausgewählt", m.rotateEnabled) { on ->
                save(ModuleConfig.load(this@RotationActivity).copy(rotateEnabled = on))
            })
        }
        val list = apps
        addCard {
            addView(section("Apps, die sich drehen dürfen"))
            if (list == null) {
                addView(label("Apps werden geladen …"))
                return@addCard
            }
            val search = android.widget.EditText(this@RotationActivity).apply {
                hint = "🔍  App suchen"
                setHintTextColor(HubUi.DIM)
                setTextColor(HubUi.TEXT)
                setSingleLine()
                setText(query)
                backgroundTintList = android.content.res.ColorStateList.valueOf(HubUi.ACCENT)
            }
            addView(search)
            val holder = LinearLayout(this@RotationActivity).apply { orientation = LinearLayout.VERTICAL }
            addView(holder)
            fillList(holder, list)
            search.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(e: android.text.Editable?) {
                    query = e?.toString() ?: ""
                    fillList(holder, list)
                }
            })
        }
    }

    private var query = ""

    private fun fillList(holder: LinearLayout, list: List<AppItem>) {
        holder.removeAllViews()
        val m = ModuleConfig.load(this)
        val q = query.trim().lowercase()
        val sorted = list.filter { q.isEmpty() || it.label.lowercase().contains(q) }
            .sortedByDescending { it.pkg in m.rotateApps }
        for (a in sorted) {
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            r.addView(ImageView(this).apply { setImageDrawable(a.icon) }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(12) })
            val sw = switchRow(a.label, null, a.pkg in m.rotateApps) { on ->
                val cur = ModuleConfig.load(this)
                val set = HashSet(cur.rotateApps)
                if (on) set.add(a.pkg) else set.remove(a.pkg)
                save(cur.copy(rotateApps = set))
            }
            r.addView(sw, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            holder.addView(r)
        }
        if (sorted.isEmpty()) holder.addView(label("Keine App gefunden."))
    }
}

// ====================================================================== Akku-Statistik

class BatteryActivity : BaseScreen() {
    override val screenTitle = "Akku-Statistik"
    override val screenSubtitle = "Verlauf, Tempo & Zustand"

    private var spanHours = 24

    override fun onResume() {
        super.onResume()
        BatteryLog.current(this)?.let { if (ModuleConfig.load(this).batteryLog) BatteryLog.record(this, it) }
        rebuild()
    }

    override fun buildContent() {
        val m = ModuleConfig.load(this)
        val bm = getSystemService(BatteryManager::class.java)
        val now = BatteryLog.current(this)
        val all = BatteryLog.all(this)

        // --- Jetzt
        addCard {
            val lvl = now?.level ?: 0
            addView(text("$lvl %", 44f, if (now?.charging == true) HubUi.OK else HubUi.TEXT, bold = true))
            addView(label(if (now?.charging == true) "Lädt" else "Entlädt"))
            val rate = rate(all)
            if (rate != null) {
                val perH = abs(rate)
                addView(infoRow(if (rate >= 0) "Ladetempo" else "Verbrauch", String.format("%.1f %% pro Stunde", perH)))
                if (rate < -0.2f) {
                    val hLeft = lvl / perH
                    addView(infoRow("Hält noch ca.", "${hLeft.toInt()} h ${((hLeft % 1) * 60).toInt()} min"))
                } else if (rate > 0.2f && lvl < 100) {
                    val hFull = (100 - lvl) / perH
                    addView(infoRow("Voll in ca.", "${hFull.toInt()} h ${((hFull % 1) * 60).toInt()} min"))
                }
            }
        }

        // --- Verlauf
        addCard {
            addView(section("Verlauf"))
            val chips = LinearLayout(this@BatteryActivity).apply { orientation = LinearLayout.HORIZONTAL }
            for ((h, name) in listOf(6 to "6 h", 24 to "24 h", 72 to "3 Tage", 168 to "7 Tage")) {
                chips.addView(chip(name, spanHours == h) { spanHours = h; rebuild() },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
            }
            addView(chips)
            val chart = BatteryChartView(this@BatteryActivity).apply {
                spanMs = spanHours * 3600_000L
                samples = all
            }
            addView(chart, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(190)).apply { topMargin = dp(12) })
            addView(label("Grün hinterlegt = Ladephasen"))
        }

        // --- Zustand
        addCard {
            addView(section("Zustand"))
            val temp = (now?.tempTenths ?: 0) / 10f
            addView(infoRow("Temperatur", String.format("%.1f °C", temp), if (temp > 40) HubUi.WARN else HubUi.TEXT))
            val bf = android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val sticky = if (android.os.Build.VERSION.SDK_INT >= 33) {
                registerReceiver(null, bf, android.content.Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(null, bf)
            }
            val volt = sticky?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
            if (volt > 0) addView(infoRow("Spannung", String.format("%.2f V", volt / 1000f)))
            val health = when (sticky?.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "Gut"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Überhitzt"
                BatteryManager.BATTERY_HEALTH_DEAD -> "Defekt"
                BatteryManager.BATTERY_HEALTH_COLD -> "Zu kalt"
                else -> "Unbekannt"
            }
            addView(infoRow("Zustand", health))
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                val cycles = sticky?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1) ?: -1
                if (cycles >= 0) addView(infoRow("Ladezyklen", "$cycles"))
            }
            val currentUa = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
            if (currentUa != Int.MIN_VALUE && currentUa != 0) {
                // Hersteller liefern µA oder mA – grob normalisieren
                val ma = if (abs(currentUa) > 20_000) currentUa / 1000 else currentUa
                addView(infoRow("Strom gerade", "${abs(ma)} mA " + if (ma > 0) "rein" else "raus"))
            }
            val chargeUah = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0
            if (chargeUah > 0) addView(infoRow("Restladung", "${chargeUah / 1000} mAh"))
            addView(infoRow("Ladevorgänge (14 Tage)", "${chargeSessions(all)}"))
        }

        addCard {
            addView(section("Hinweise"))
            addView(switchRow("Lade-Erinnerung", "Benachrichtigung, wenn der Akku beim Laden ${m.chargeAlarmLevel} % erreicht", m.chargeAlarm) { on ->
                ModuleConfig.load(this@BatteryActivity).copy(chargeAlarm = on).save(this@BatteryActivity)
                OverlayService.sync(this@BatteryActivity); rebuild()
            })
            addView(sliderRow("Erinnern bei", 50, 100, m.chargeAlarmLevel, { "$it %" }) { v ->
                ModuleConfig.load(this@BatteryActivity).copy(chargeAlarmLevel = v).save(this@BatteryActivity)
                OverlayService.sync(this@BatteryActivity)
            })
            addView(switchRow("Warnung bei niedrigem Akku", "Eigene Schwelle, früher als das System", m.lowAlarm) { on ->
                ModuleConfig.load(this@BatteryActivity).copy(lowAlarm = on).save(this@BatteryActivity)
                OverlayService.sync(this@BatteryActivity); rebuild()
            })
            addView(sliderRow("Warnen bei", 5, 50, m.lowAlarmLevel, { "$it %" }) { v ->
                ModuleConfig.load(this@BatteryActivity).copy(lowAlarmLevel = v).save(this@BatteryActivity)
                OverlayService.sync(this@BatteryActivity)
            })
        }

        addCard {
            addView(switchRow("Im Hintergrund aufzeichnen", "Alle 15 Minuten + bei jeder Prozent-Änderung", m.batteryLog) { on ->
                ModuleConfig.load(this@BatteryActivity).copy(batteryLog = on).save(this@BatteryActivity)
                OverlayService.sync(this@BatteryActivity)
            })
            addView(button("Verlauf löschen", filled = false) {
                BatteryLog.clear(this@BatteryActivity)
                rebuild()
            })
        }
    }

    /** %/h über die letzte Stunde (gleicher Lade-Zustand). */
    private fun rate(all: List<BatterySample>): Float? {
        if (all.size < 2) return null
        val last = all.last()
        val window = all.filter { it.time >= last.time - 90 * 60_000 && it.charging == last.charging }
        if (window.size < 2) return null
        val first = window.first()
        val hours = (last.time - first.time) / 3600_000f
        if (hours < 0.25f) return null
        return (last.level - first.level) / hours
    }

    private fun chargeSessions(all: List<BatterySample>): Int {
        var n = 0
        var prev = false
        for (s in all) {
            if (s.charging && !prev) n++
            prev = s.charging
        }
        return n
    }
}
