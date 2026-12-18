package at.aaron.aurawall

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

data class Palette(val id: String, val name: String, val bg: Int, val colors: IntArray)

object Palettes {
    private fun c(s: String) = Color.parseColor(s)
    private fun p(id: String, name: String, bg: String, vararg cols: String) =
        Palette(id, name, c(bg), cols.map { c(it) }.toIntArray())

    const val AUTO = "auto"

    val aurora = p("aurora", "Siri", "#07060D", "#FF4FD8", "#8E5CFF", "#3FA9FF", "#FF9F43")
    val ocean = p("ocean", "Ozean", "#020B14", "#00C6FF", "#0072FF", "#00E5A0", "#1DE9B6")
    val sunset = p("sunset", "Sunset", "#120509", "#FF5F6D", "#FFC371", "#FF2E93", "#7A3CFF")
    val lava = p("lava", "Lava", "#0D0302", "#FF3D00", "#FF9100", "#D50000", "#FFD600")
    val mint = p("mint", "Mint", "#031210", "#00FFA3", "#03E1FF", "#B2FF59", "#00BFA5")
    val galaxy = p("galaxy", "Galaxy", "#04020C", "#3D5AFE", "#AA00FF", "#E040FB", "#18FFFF")
    val mono = p("mono", "Mono", "#060608", "#FFFFFF", "#9E9EB8", "#5C5C70", "#D0D0E0")
    private val morning = p("morning", "Morgen", "#0E0610", "#FF8A80", "#FFD180", "#B388FF", "#FF80AB")

    /** Auswahl in der App (AUTO = Tageszeit). */
    val selectable = listOf(aurora, ocean, sunset, lava, mint, galaxy, mono)

    fun byId(id: String): Palette = selectable.firstOrNull { it.id == id } ?: aurora

    // Stützpunkte für den Tageszeit-Modus (Stunde → Palette)
    private val timeline = listOf(
        6f to morning, 11f to ocean, 17.5f to sunset, 21.5f to galaxy, 30f to morning // 30 = 6 Uhr am nächsten Tag
    )

    /** Palette für die aktuelle Uhrzeit, weich zwischen den Stützpunkten überblendet. */
    fun forHour(hour: Float): Palette {
        val h = if (hour < 6f) hour + 24f else hour
        for (i in 0 until timeline.size - 1) {
            val (h0, p0) = timeline[i]
            val (h1, p1) = timeline[i + 1]
            if (h in h0..h1) {
                val raw = (h - h0) / (h1 - h0)
                // nur in der letzten Stunde vor dem nächsten Stützpunkt überblenden
                val span = h1 - h0
                val f = ((raw * span - (span - 1.5f)) / 1.5f).coerceIn(0f, 1f)
                return Palette(
                    AUTO, "Tageszeit",
                    lerp(p0.bg, p1.bg, f),
                    IntArray(4) { lerp(p0.colors[it], p1.colors[it], f) }
                )
            }
        }
        return galaxy
    }

    fun lerp(a: Int, b: Int, f: Float): Int {
        val i = 1f - f
        return Color.argb(
            (Color.alpha(a) * i + Color.alpha(b) * f).toInt(),
            (Color.red(a) * i + Color.red(b) * f).toInt(),
            (Color.green(a) * i + Color.green(b) * f).toInt(),
            (Color.blue(a) * i + Color.blue(b) * f).toInt()
        )
    }
}

data class AuraConfig(
    val palette: String = Palettes.AUTO,
    /** Bewegung 0..100 (0 = Standbild). */
    val speed: Int = 35,
    /** Leuchtkraft der Farben 10..100. */
    val brightness: Int = 85,
    /** Abdunkeln für gut lesbare Icons 0..80. */
    val dim: Int = 25,
    /** Größe der Farbwolken 50..150 %. */
    val blobSize: Int = 100,
    val fps: Int = 30,
    val batteryReactive: Boolean = true,
    val touchRipples: Boolean = true,
    val parallax: Boolean = true,
    /** Im System-Energiesparmodus nur 10 fps bzw. langsamer. */
    val eco: Boolean = true,
) {
    fun save(ctx: Context) {
        prefs(ctx).edit()
            .putString("palette", palette)
            .putInt("speed", speed)
            .putInt("brightness", brightness)
            .putInt("dim", dim)
            .putInt("blob", blobSize)
            .putInt("fps", fps)
            .putBoolean("battery", batteryReactive)
            .putBoolean("touch", touchRipples)
            .putBoolean("parallax", parallax)
            .putBoolean("eco", eco)
            .apply()
    }

    companion object {
        fun prefs(ctx: Context): SharedPreferences =
            ctx.applicationContext.getSharedPreferences("aura", Context.MODE_PRIVATE)

        fun load(ctx: Context): AuraConfig {
            val p = prefs(ctx)
            val d = AuraConfig()
            return AuraConfig(
                palette = p.getString("palette", d.palette) ?: d.palette,
                speed = p.getInt("speed", d.speed),
                brightness = p.getInt("brightness", d.brightness),
                dim = p.getInt("dim", d.dim),
                blobSize = p.getInt("blob", d.blobSize),
                fps = p.getInt("fps", d.fps),
                batteryReactive = p.getBoolean("battery", d.batteryReactive),
                touchRipples = p.getBoolean("touch", d.touchRipples),
                parallax = p.getBoolean("parallax", d.parallax),
                eco = p.getBoolean("eco", d.eco),
            )
        }
    }
}
