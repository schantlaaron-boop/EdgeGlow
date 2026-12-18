package at.aaron.edgeglow

import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.service.quicksettings.TileService
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

// ====================================================================== Lautstärke

class VolumeActivity : BaseScreen() {
    override val screenTitle = "Lautstärke"
    override val screenSubtitle = "Alle Lautstärken an einem Ort"

    private lateinit var audio: AudioManager

    override fun onCreate(savedInstanceState: Bundle?) {
        audio = getSystemService(AudioManager::class.java)
        super.onCreate(savedInstanceState)
    }

    override fun onResume() {
        super.onResume()
        rebuild()
    }

    private fun setVol(stream: Int, v: Int) {
        try {
            audio.setStreamVolume(stream, v, 0)
        } catch (e: SecurityException) {
            Toast.makeText(this, "Bitte „Nicht stören“-Zugriff erlauben", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
    }

    private fun streamCard(name: String, stream: Int) {
        val vMax = audio.getStreamMaxVolume(stream)
        val vMin = audio.getStreamMinVolume(stream)
        val cur = audio.getStreamVolume(stream)
        addCard {
            val pct = { v: Int -> if (vMax == 0) "0" else "${v * 100 / vMax} %  ·  Stufe $v/$vMax" }
            addView(sliderRow(name, vMin, vMax, cur, pct) { v -> setVol(stream, v) })
            val buttons = row(
                button("−", filled = false) { setVol(stream, max(vMin, audio.getStreamVolume(stream) - 1)); rebuild() },
                button("Stumm", filled = false) { setVol(stream, vMin); rebuild() },
                button("+", filled = false) { setVol(stream, min(vMax, audio.getStreamVolume(stream) + 1)); rebuild() },
            )
            addView(buttons)
        }
    }

    private val streams = intArrayOf(
        AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION,
        AudioManager.STREAM_ALARM, AudioManager.STREAM_VOICE_CALL, AudioManager.STREAM_SYSTEM
    )

    private fun saveProfile(slot: Int) {
        val vals = streams.joinToString(",") { audio.getStreamVolume(it).toString() }
        getSharedPreferences("volume_profiles", MODE_PRIVATE).edit()
            .putString("p$slot", vals).putInt("r$slot", audio.ringerMode).apply()
        Toast.makeText(this, "Profil gespeichert ✓", Toast.LENGTH_SHORT).show()
        rebuild()
    }

    private fun loadProfile(slot: Int) {
        val p = getSharedPreferences("volume_profiles", MODE_PRIVATE)
        val vals = p.getString("p$slot", null) ?: return
        vals.split(",").mapNotNull { it.toIntOrNull() }.forEachIndexed { i, v -> if (i < streams.size) setVol(streams[i], v) }
        try {
            audio.ringerMode = p.getInt("r$slot", AudioManager.RINGER_MODE_NORMAL)
        } catch (e: SecurityException) {
        }
        Toast.makeText(this, "Profil geladen ✓", Toast.LENGTH_SHORT).show()
        rebuild()
    }

    override fun buildContent() {
        addCard {
            addView(section("Profile"))
            val p = getSharedPreferences("volume_profiles", MODE_PRIVATE)
            val names = listOf("🤫 Leise", "🏠 Normal", "🔊 Laut")
            names.forEachIndexed { i, n ->
                val has = p.getString("p$i", null) != null
                addView(text(n + if (has) "" else "  (leer)", 15f).apply { setPadding(0, dp(10), 0, 0) })
                addView(row(
                    button("Laden", filled = has) { if (has) loadProfile(i) },
                    button("Aktuelles speichern", filled = false) { saveProfile(i) }
                ))
            }
            addView(button("🔇 Alles stumm (außer Wecker)", filled = false) {
                for (st in streams) if (st != AudioManager.STREAM_ALARM) setVol(st, audio.getStreamMinVolume(st))
                rebuild()
            })
        }
        streamCard("🎵  Medien", AudioManager.STREAM_MUSIC)
        streamCard("🔔  Klingelton", AudioManager.STREAM_RING)
        streamCard("💬  Benachrichtigungen", AudioManager.STREAM_NOTIFICATION)
        streamCard("⏰  Wecker", AudioManager.STREAM_ALARM)
        streamCard("📞  Anrufe", AudioManager.STREAM_VOICE_CALL)
        streamCard("⚙️  System", AudioManager.STREAM_SYSTEM)

        addCard {
            addView(section("Klingelmodus"))
            val mode = audio.ringerMode
            val chips = LinearLayout(this@VolumeActivity).apply { orientation = LinearLayout.HORIZONTAL }
            for ((m, n) in listOf(AudioManager.RINGER_MODE_NORMAL to "Ton", AudioManager.RINGER_MODE_VIBRATE to "Vibration", AudioManager.RINGER_MODE_SILENT to "Lautlos")) {
                chips.addView(chip(n, mode == m) {
                    try {
                        audio.ringerMode = m
                    } catch (e: SecurityException) {
                        Toast.makeText(this@VolumeActivity, "Bitte „Nicht stören“-Zugriff erlauben", Toast.LENGTH_LONG).show()
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    }
                    rebuild()
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
            }
            addView(chips)
            addView(label("Tipp: Zieh die Kachel „Lautstärke“ in deine Schnelleinstellungen – dann bist du mit einem Tipp hier."))
        }
    }
}

/** Schnelleinstellungs-Kachel, öffnet die Lautstärke-Seite. */
class VolumeTileService : TileService() {
    override fun onClick() {
        super.onClick()
        val intent = Intent(this, VolumeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(
                PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            )
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }
}

// ====================================================================== Bildschirmzeit

class ScreenTimeActivity : BaseScreen() {
    override val screenTitle = "Bildschirmzeit"
    override val screenSubtitle = "Wie lange, welche Apps, wie oft entsperrt"

    private data class DayStats(val total: Long, val perApp: Map<String, Long>, val unlocks: Int)

    private var today: DayStats? = null
    private var selected = 6 // 0..6, 6 = heute
    private var dayStarts: List<Long> = emptyList()
    private var week: List<Long>? = null
    private var weekLabels: List<String> = emptyList()

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        if (!Perms.usageAccess(this)) {
            rebuild(); return
        }
        Thread {
            val cal = Calendar.getInstance()
            cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0); cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
            val startToday = cal.timeInMillis
            val days = ArrayList<Long>()
            val labels = ArrayList<String>()
            val starts = ArrayList<Long>()
            var sel: DayStats? = null
            val dayNames = arrayOf("So", "Mo", "Di", "Mi", "Do", "Fr", "Sa")
            for (i in 6 downTo 0) {
                val c = Calendar.getInstance().apply { timeInMillis = startToday; add(Calendar.DAY_OF_YEAR, -i) }
                val s = c.timeInMillis
                val e = if (i == 0) System.currentTimeMillis() else s + 24 * 3600_000L
                val st = stats(s, e)
                days.add(st.total)
                starts.add(s)
                if (6 - i == selected) sel = st
                labels.add(if (i == 0) "Heute" else dayNames[c.get(Calendar.DAY_OF_WEEK) - 1])
            }
            runOnUiThread {
                today = sel; week = days; weekLabels = labels; dayStarts = starts
                if (!isDestroyed) rebuild()
            }
        }.start()
    }

    /** Vordergrundzeit pro App aus den Nutzungsereignissen. */
    private fun stats(start: Long, end: Long): DayStats {
        val usm = getSystemService(UsageStatsManager::class.java) ?: return DayStats(0, emptyMap(), 0)
        val ev = usm.queryEvents(start, end)
        val e = UsageEvents.Event()
        val resumedAt = HashMap<String, Long>()
        val per = HashMap<String, Long>()
        var unlocks = 0
        var current: String? = null
        while (ev.hasNextEvent()) {
            ev.getNextEvent(e)
            when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> {
                    current?.let { c -> resumedAt.remove(c)?.let { per[c] = (per[c] ?: 0) + (e.timeStamp - it) } }
                    current = e.packageName
                    resumedAt[e.packageName] = e.timeStamp
                }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    resumedAt.remove(e.packageName)?.let { per[e.packageName] = (per[e.packageName] ?: 0) + (e.timeStamp - it) }
                    if (current == e.packageName) current = null
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                    current?.let { c -> resumedAt.remove(c)?.let { per[c] = (per[c] ?: 0) + (e.timeStamp - it) } }
                    current = null
                }
                UsageEvents.Event.KEYGUARD_HIDDEN -> unlocks++
            }
        }
        current?.let { c -> resumedAt.remove(c)?.let { per[c] = (per[c] ?: 0) + (end - it) } }
        // Launcher & diese App nicht mitzählen
        val home = packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
        per.remove(home ?: "")
        per.remove(packageName)
        return DayStats(per.values.sum(), per, unlocks)
    }

    private fun fmt(ms: Long): String {
        val m = ms / 60_000
        return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
    }

    override fun buildContent() {
        if (!Perms.usageAccess(this)) {
            addCard {
                addView(text("● Zugriff nötig", 16f, HubUi.WARN, bold = true))
                addView(label("Erlaube „Nutzungsdatenzugriff“ für Scharfers Hub. Die Daten bleiben auf deinem Handy."))
                addView(button("Erlauben") { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) })
            }
            return
        }
        val t = today
        if (t == null) {
            addCard { addView(label("Wird berechnet …")) }
            return
        }
        addCard {
            val chips = LinearLayout(this@ScreenTimeActivity).apply { orientation = LinearLayout.HORIZONTAL }
            weekLabels.forEachIndexed { i, l ->
                chips.addView(chip(l, i == selected) { selected = i; today = null; rebuild(); load() },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
            }
            addView(android.widget.HorizontalScrollView(this@ScreenTimeActivity).apply {
                isHorizontalScrollBarEnabled = false
                addView(chips)
            })
            addView(label(if (selected == 6) "Heute" else weekLabels.getOrNull(selected) ?: "").apply { setPadding(0, dp(12), 0, 0) })
            addView(text(fmt(t.total), 40f, bold = true))
            addView(infoRow("Entsperrt", "${t.unlocks}×"))
            val w = week
            if (w != null && w.size == 7) {
                val avg = w.dropLast(1).average().toLong()
                addView(infoRow("Ø letzte 6 Tage", fmt(avg)))
                val chart = BarChartView(this@ScreenTimeActivity).apply {
                    values = w.map { it / 3600_000f }
                    labels = weekLabels
                    highlightIndex = selected
                }
                addView(chart, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(150)).apply { topMargin = dp(12) })
            }
        }
        addCard {
            addView(section(if (selected == 6) "Meistgenutzt heute" else "Meistgenutzt an diesem Tag"))
            val top = t.perApp.entries.filter { it.value > 30_000 }.sortedByDescending { it.value }.take(12)
            if (top.isEmpty()) addView(label("Noch nichts los heute."))
            val maxV = top.firstOrNull()?.value ?: 1L
            for ((pkg, ms) in top) {
                var name = pkg
                var icon: Drawable? = null
                try {
                    val ai = packageManager.getApplicationInfo(pkg, 0)
                    name = packageManager.getApplicationLabel(ai).toString()
                    icon = packageManager.getApplicationIcon(ai)
                } catch (e: Exception) {
                }
                val r = LinearLayout(this@ScreenTimeActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(7), 0, dp(7))
                }
                r.addView(ImageView(this@ScreenTimeActivity).apply { setImageDrawable(icon) },
                    LinearLayout.LayoutParams(dp(34), dp(34)).apply { marginEnd = dp(12) })
                val col = LinearLayout(this@ScreenTimeActivity).apply { orientation = LinearLayout.VERTICAL }
                val head = LinearLayout(this@ScreenTimeActivity).apply { orientation = LinearLayout.HORIZONTAL }
                head.addView(text(name, 14f).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                head.addView(text(fmt(ms), 13f, HubUi.DIM))
                col.addView(head)
                val barBg = FrameLayout(this@ScreenTimeActivity)
                val bar = View(this@ScreenTimeActivity).apply {
                    background = GradientDrawable().apply { cornerRadius = dp(3).toFloat(); setColor(HubUi.ACCENT) }
                }
                barBg.addView(bar, FrameLayout.LayoutParams(0, dp(5)))
                col.addView(barBg, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(5)).apply { topMargin = dp(5) })
                barBg.post {
                    bar.layoutParams = FrameLayout.LayoutParams(max(dp(4), (barBg.width * ms / maxV).toInt()), dp(5))
                }
                r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(r)
            }
        }
    }
}

// ====================================================================== Lineal & Wasserwaage

class MeasureActivity : BaseScreen(), SensorEventListener {
    override val screenTitle = "Messen"
    override val screenSubtitle: String? = null

    private var mode = 0 // 0 Lineal, 1 Wasserwaage
    private var sensors: SensorManager? = null
    private var level: LevelView? = null
    private var offX = 0f
    private var offY = 0f
    private var lastX = 0f
    private var lastY = 0f

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val p = getSharedPreferences("measure", MODE_PRIVATE)
        offX = p.getFloat("offX", 0f); offY = p.getFloat("offY", 0f)
        super.onCreate(savedInstanceState)
        sensors = getSystemService(SensorManager::class.java)
    }

    override fun onResume() {
        super.onResume()
        sensors?.let { sm ->
            val s = sm.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (s != null) sm.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
        }
    }

    override fun onPause() {
        sensors?.unregisterListener(this)
        super.onPause()
    }

    override fun onSensorChanged(e: SensorEvent) {
        lastX = e.values[0]; lastY = e.values[1]
        level?.update(e.values[0] - offX, e.values[1] - offY, e.values[2])
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun buildContent() {
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(10)) }
        chips.addView(chip("📏 Lineal", mode == 0) { mode = 0; rebuild() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        chips.addView(chip("🫧 Wasserwaage", mode == 1) { mode = 1; rebuild() })
        content.addView(chips)

        if (mode == 0) {
            level = null
            val p = getSharedPreferences("measure", MODE_PRIVATE)
            val ruler = RulerView(this).apply { scale = p.getFloat("scale", 1f) }
            content.addView(ruler, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, resources.displayMetrics.heightPixels))
            addCard {
                addView(label("Kalibrieren: Leg eine Bankkarte (8,56 cm) an und schieb den Regler, bis sie genau passt."))
                addView(sliderRow("Feinabstimmung", 900, 1100, (ruler.scale * 1000).toInt(), { String.format(Locale.GERMANY, "%.1f %%", (it - 1000) / 10f) }) { v ->
                    ruler.scale = v / 1000f
                    ruler.invalidate()
                    p.edit().putFloat("scale", ruler.scale).apply()
                })
            }
        } else {
            val lv = LevelView(this)
            level = lv
            content.addView(lv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(420)))
            addCard {
                addView(label("Flach hinlegen: Blase in der Mitte = waagrecht. Hochkant an eine Kante halten: Winkel wird groß angezeigt."))
                addView(row(
                    button("Nullpunkt setzen") {
                        offX = lastX; offY = lastY
                        getSharedPreferences("measure", MODE_PRIVATE).edit().putFloat("offX", offX).putFloat("offY", offY).apply()
                    },
                    button("Zurücksetzen", filled = false) {
                        offX = 0f; offY = 0f
                        getSharedPreferences("measure", MODE_PRIVATE).edit().putFloat("offX", 0f).putFloat("offY", 0f).apply()
                    }
                ))
            }
        }
    }
}

/** Lineal am linken (cm/mm) und rechten Rand (Zoll). */
class RulerView(ctx: Context) : View(ctx) {
    var scale = 1f
    private var markA = -1f
    private var markB = -1f
    private val markPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HubUi.ACCENT; strokeWidth = 2f * ctx.resources.displayMetrics.density }
    private val markText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textSize = 22 * ctx.resources.displayMetrics.density; textAlign = Paint.Align.CENTER
    }

    init {
        setOnTouchListener { _, e ->
            if (e.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                when {
                    markA < 0 -> markA = e.y
                    markB < 0 -> markB = e.y
                    else -> { markA = e.y; markB = -1f }
                }
                performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                invalidate()
            }
            true
        }
    }
    private val d = ctx.resources.displayMetrics.density
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; strokeWidth = 1.2f * d }
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 13 * d }
    private val numR = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HubUi.ACCENT; textSize = 13 * d; textAlign = Paint.Align.RIGHT }

    override fun onDraw(c: Canvas) {
        val ydpi = resources.displayMetrics.ydpi * scale
        val pxPerMm = ydpi / 25.4f
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        // Linke Seite: Millimeter (Start bei Oberkante der Ansicht)
        var mm = 0
        while (mm * pxPerMm < height) {
            val y = mm * pxPerMm
            val len = when {
                mm % 10 == 0 -> 34 * d
                mm % 5 == 0 -> 22 * d
                else -> 12 * d
            }
            c.drawLine(0f, y, len, y, tick)
            if (mm % 10 == 0 && mm > 0) c.drawText("${mm / 10}", len + 6 * d, y + 5 * d, num)
            mm++
        }
        // Rechte Seite: Zoll in 1/8
        val pxPerEighth = ydpi / 8f
        var e = 0
        while (e * pxPerEighth < height) {
            val y = e * pxPerEighth
            val len = when {
                e % 8 == 0 -> 34 * d
                e % 4 == 0 -> 24 * d
                e % 2 == 0 -> 16 * d
                else -> 10 * d
            }
            c.drawLine(width - len, y, width.toFloat(), y, tick)
            if (e % 8 == 0 && e > 0) c.drawText("${e / 8}\"", width - len - 6 * d, y + 5 * d, numR)
            e++
        }
        num.color = HubUi.DIM
        c.drawText("cm", 46 * d, height / 2f, num)
        num.color = Color.WHITE
        // Messpunkte
        if (markA >= 0) c.drawLine(0f, markA, width.toFloat(), markA, markPaint)
        if (markB >= 0) c.drawLine(0f, markB, width.toFloat(), markB, markPaint)
        val mid = width / 2f
        if (markA >= 0 && markB >= 0) {
            val mmDist = abs(markB - markA) / pxPerMm
            val y = (markA + markB) / 2f
            c.drawText(String.format(Locale.GERMANY, "%.1f cm", mmDist / 10f), mid, y - 4 * d, markText)
            markText.textSize = 14 * d; markText.color = HubUi.DIM
            c.drawText(String.format(Locale.GERMANY, "%.2f Zoll", mmDist / 25.4f), mid, y + 18 * d, markText)
            markText.textSize = 22 * d; markText.color = Color.WHITE
        } else {
            markText.textSize = 14 * d; markText.color = HubUi.DIM
            c.drawText(if (markA < 0) "Tippe den Anfang an" else "Tippe das Ende an", mid, 40 * d, markText)
            markText.textSize = 22 * d; markText.color = Color.WHITE
        }
    }
}

/** Wasserwaage: Blase (flach) bzw. großer Winkel (hochkant). */
class LevelView(ctx: Context) : View(ctx) {
    private val d = ctx.resources.displayMetrics.density
    private var gx = 0f
    private var gy = 0f
    private var gz = 9.81f
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2 * d; color = Color.parseColor("#3A3A40") }
    private val bubble = Paint(Paint.ANTI_ALIAS_FLAG)
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 64 * d; textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = HubUi.DIM; textSize = 14 * d; textAlign = Paint.Align.CENTER }
    private var wasOk = false

    private fun buzz(ok: Boolean) {
        if (ok && !wasOk) performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
        wasOk = ok
    }

    fun update(x: Float, y: Float, z: Float) {
        // leicht glätten
        gx += (x - gx) * 0.25f; gy += (y - gy) * 0.25f; gz += (z - gz) * 0.25f
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val g = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(0.1f)
        val flat = abs(gz) / g > 0.6f
        if (flat) {
            val r = min(width, height) / 2f - 24 * d
            val cy = height / 2f + 20 * d
            c.drawCircle(cx, cy, r, ring)
            c.drawCircle(cx, cy, r / 3, ring)
            c.drawLine(cx - r, cy, cx + r, cy, ring)
            c.drawLine(cx, cy - r, cx, cy + r, ring)
            val bx = (-gx / g).coerceIn(-1f, 1f)
            val by = (gy / g).coerceIn(-1f, 1f)
            val tilt = Math.toDegrees(Math.acos((abs(gz) / g).toDouble())).toFloat()
            val ok = tilt < 0.6f
            buzz(ok)
            bubble.color = if (ok) HubUi.OK else HubUi.ACCENT
            c.drawCircle(cx + bx * r, cy + by * r, 26 * d, bubble)
            c.drawText(String.format(Locale.GERMANY, "%.1f°", tilt), cx, 70 * d, big)
            c.drawText(if (ok) "waagrecht ✓" else "Neigung", cx, 94 * d, small)
        } else {
            val angle = Math.toDegrees(atan2(gx.toDouble(), gy.toDouble())).toFloat()
            val shown = if (abs(angle) > 90) 180 - abs(angle) else abs(angle)
            val ok = shown < 0.6f || abs(shown - 90) < 0.6f
            buzz(ok)
            big.color = if (ok) HubUi.OK else Color.WHITE
            c.drawText(String.format(Locale.GERMANY, "%.1f°", shown), cx, height / 2f, big)
            c.drawText(if (ok) "gerade ✓" else "Kante an etwas anlegen", cx, height / 2f + 30 * d, small)
            // Horizontlinie
            c.save()
            c.rotate(-angle, cx, height / 2f + 110 * d)
            bubble.color = if (ok) HubUi.OK else HubUi.ACCENT
            c.drawRoundRect(RectF(cx - width * 0.35f, height / 2f + 106 * d, cx + width * 0.35f, height / 2f + 114 * d), 4 * d, 4 * d, bubble)
            c.restore()
            big.color = Color.WHITE
        }
    }
}
