package at.aaron.edgeglow

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

/** Wie der Rand auf den Bildschirm kommt. */
enum class Engine {
    /** "Über anderen Apps anzeigen" + Vordergrunddienst – braucht keine Bedienungshilfe. */
    OVERLAY,
    /** Bedienungshilfe-Overlay – liegt auch über Sperrbildschirm & Statusleiste. */
    A11Y;

    companion object {
        fun from(name: String?): Engine = entries.firstOrNull { it.name == name } ?: OVERLAY
    }
}

enum class GlowMode(val label: String) {
    SOLID("Einfarbig"),
    GRADIENT("Verlauf"),
    RAINBOW("RGB"),
    CYCLE("Farbwechsel"),
    ADAPTIVE("Passend");

    companion object {
        fun from(name: String?): GlowMode = entries.firstOrNull { it.name == name } ?: GRADIENT
    }
}

/** Alle Einstellungen des Randes. Wird in SharedPreferences gespeichert und vom Dienst live gelesen. */
data class GlowConfig(
    val enabled: Boolean = true,
    val mode: GlowMode = GlowMode.GRADIENT,
    val colors: List<Int> = DEFAULT_COLORS,
    /** Dicke der scharfen Linie in dp (0..30). */
    val thickness: Int = 4,
    /** Größe des weichen Leuchtens in dp (0..60). */
    val glowSize: Int = 22,
    /** Stärke des Leuchtens 0..100. */
    val glowStrength: Int = 85,
    /** Gesamte Deckkraft 0..100. */
    val opacity: Int = 100,
    /** Animationsgeschwindigkeit 0..100 (0 = steht still). */
    val speed: Int = 30,
    /** Eckenradius in halben dp (0,5-dp-Schritte), -1 = automatisch vom Display. */
    val cornerHalfDp: Int = -1,
    /** Eckenradius unten (halbe dp), -2 = wie oben. */
    val cornerBottomHalfDp: Int = -2,
    /** Eckenglättung 0..100 (0 = Kreisbogen, 100 = sehr weicher Squircle). */
    val smoothing: Int = 60,
    /** Abstand zum Bildschirmrand in halben dp (negativ = weiter nach außen). */
    val edgeOffsetHalfDp: Int = 0,
    /** Kalibrier-Ansicht: dünne weiße Linie ohne Leuchten. */
    val calibrate: Boolean = false,
    /** Pulsieren / Atmen. */
    val breathe: Boolean = false,
    /** Max. Bilder pro Sekunde der Animation. */
    val fps: Int = 60,
    val engine: Engine = Engine.OVERLAY,
    /** Akkusparen: max. 30 fps und Animation stoppen, wenn der System-Energiesparmodus an ist. */
    val eco: Boolean = true,
    /** Im Querformat (Videos, Spiele) ausblenden. */
    val hideLandscape: Boolean = false,
    /** Modus "Passend": "app" (Farben der App/Hintergrund) oder "screen" (live vom Bildschirm). */
    val adaptiveSource: String = "app",
    /** vivid | natural | pastel | neon */
    val adaptiveStyle: String = "vivid",
    val adaptiveCount: Int = 3,
    val adaptiveTransitionMs: Int = 700,
    val adaptiveRateMs: Int = 500,
    /** full | center | top | bottom | edges */
    val adaptiveArea: String = "full",
    /** Ambilight: jede Randstelle nimmt die Farbe daneben (nur "screen"). */
    val adaptiveAmbient: Boolean = false,
    /** silver | white | accent | keep */
    val adaptiveFallback: String = "silver",
    /** Helligkeit in %, unter der Pixel ignoriert werden. */
    val adaptiveDarkCut: Int = 12,
    /** Läuft Musik → Farben vom Album-Cover. */
    val adaptiveMusic: Boolean = false,
    /** Live-Modus: Randhelligkeit an Bildschirm anpassen. */
    val adaptiveAutoBright: Boolean = true,
    /** Kurzes Aufblitzen bei Farbwechsel. */
    val adaptivePulse: Boolean = false,
    /** Anti-Flackern: nur bei deutlicher, stabiler Änderung wechseln. */
    val adaptiveSteady: Boolean = true,
) {
    val isAnimated: Boolean
        get() = !calibrate && (breathe || (speed > 0 && mode != GlowMode.SOLID && !ambientActive))

    /** Ambilight aktiv → Farben sind ortsfest, keine Drehung. */
    val ambientActive: Boolean
        get() = mode == GlowMode.ADAPTIVE && adaptiveSource == "screen" && adaptiveAmbient

    fun save(ctx: Context) {
        // commit() statt apply(): der Rand läuft in einem eigenen Prozess und liest direkt von der Platte
        prefs(ctx).edit()
            .putBoolean(K_ENABLED, enabled)
            .putString(K_MODE, mode.name)
            .putString(K_COLORS, colors.joinToString(",") { toHex(it) })
            .putInt(K_THICKNESS, thickness)
            .putInt(K_GLOW_SIZE, glowSize)
            .putInt(K_GLOW_STRENGTH, glowStrength)
            .putInt(K_OPACITY, opacity)
            .putInt(K_SPEED, speed)
            .putInt(K_CORNER, cornerHalfDp)
            .putInt(K_CORNER_BOTTOM, cornerBottomHalfDp)
            .putInt(K_SMOOTHING, smoothing)
            .putInt(K_OFFSET, edgeOffsetHalfDp)
            .putBoolean(K_CALIBRATE, calibrate)
            .putBoolean(K_BREATHE, breathe)
            .putInt(K_FPS, fps)
            .putString(K_ENGINE, engine.name)
            .putBoolean(K_ECO, eco)
            .putBoolean(K_HIDE_LAND, hideLandscape)
            .putString(K_ADAPTIVE_SRC, adaptiveSource)
            .putString("ad_style", adaptiveStyle)
            .putInt("ad_count", adaptiveCount)
            .putInt("ad_trans", adaptiveTransitionMs)
            .putInt("ad_rate", adaptiveRateMs)
            .putString("ad_area", adaptiveArea)
            .putBoolean("ad_ambient", adaptiveAmbient)
            .putString("ad_fallback", adaptiveFallback)
            .putInt("ad_dark", adaptiveDarkCut)
            .putBoolean("ad_music", adaptiveMusic)
            .putBoolean("ad_autobright", adaptiveAutoBright)
            .putBoolean("ad_pulse", adaptivePulse)
            .putBoolean("ad_steady", adaptiveSteady)
            .commit()
    }

    companion object {
        const val FILE = "edgeglow"
        const val K_ENABLED = "enabled"
        const val K_MODE = "mode"
        const val K_COLORS = "colors"
        const val K_THICKNESS = "thickness"
        const val K_GLOW_SIZE = "glow_size"
        const val K_GLOW_STRENGTH = "glow_strength"
        const val K_OPACITY = "opacity"
        const val K_SPEED = "speed"
        const val K_CORNER = "corner_half_dp"
        const val K_CORNER_BOTTOM = "corner_bottom_half_dp"
        const val K_SMOOTHING = "smoothing"
        const val K_OFFSET = "edge_offset"
        const val K_CALIBRATE = "calibrate"
        const val K_BREATHE = "breathe"
        const val K_FPS = "fps"
        const val K_ENGINE = "engine"
        const val K_ECO = "eco"
        const val K_HIDE_LAND = "hide_landscape"
        const val K_ADAPTIVE_SRC = "adaptive_source"

        val DEFAULT_COLORS = listOf(
            0xFFFF4FD8.toInt(), 0xFF8E5CFF.toInt(), 0xFF3FA9FF.toInt(), 0xFFFF9F43.toInt()
        )

        @Suppress("DEPRECATION")
        fun prefs(ctx: Context): SharedPreferences =
            ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_MULTI_PROCESS)

        fun load(ctx: Context): GlowConfig = load(prefs(ctx))

        fun load(p: SharedPreferences): GlowConfig {
            val d = GlowConfig()
            return GlowConfig(
                enabled = p.getBoolean(K_ENABLED, d.enabled),
                mode = GlowMode.from(p.getString(K_MODE, d.mode.name)),
                colors = parseColors(p.getString(K_COLORS, null)) ?: d.colors,
                thickness = p.getInt(K_THICKNESS, d.thickness),
                glowSize = p.getInt(K_GLOW_SIZE, d.glowSize),
                glowStrength = p.getInt(K_GLOW_STRENGTH, d.glowStrength),
                opacity = p.getInt(K_OPACITY, d.opacity),
                speed = p.getInt(K_SPEED, d.speed),
                cornerHalfDp = p.getInt(K_CORNER, d.cornerHalfDp),
                cornerBottomHalfDp = p.getInt(K_CORNER_BOTTOM, d.cornerBottomHalfDp),
                smoothing = p.getInt(K_SMOOTHING, d.smoothing),
                edgeOffsetHalfDp = p.getInt(K_OFFSET, d.edgeOffsetHalfDp),
                calibrate = p.getBoolean(K_CALIBRATE, d.calibrate),
                breathe = p.getBoolean(K_BREATHE, d.breathe),
                fps = p.getInt(K_FPS, d.fps),
                engine = Engine.from(p.getString(K_ENGINE, null)),
                eco = p.getBoolean(K_ECO, d.eco),
                hideLandscape = p.getBoolean(K_HIDE_LAND, d.hideLandscape),
                adaptiveSource = p.getString(K_ADAPTIVE_SRC, d.adaptiveSource) ?: d.adaptiveSource,
                adaptiveStyle = p.getString("ad_style", d.adaptiveStyle) ?: d.adaptiveStyle,
                adaptiveCount = p.getInt("ad_count", d.adaptiveCount),
                adaptiveTransitionMs = p.getInt("ad_trans", d.adaptiveTransitionMs),
                adaptiveRateMs = p.getInt("ad_rate", d.adaptiveRateMs),
                adaptiveArea = p.getString("ad_area", d.adaptiveArea) ?: d.adaptiveArea,
                adaptiveAmbient = p.getBoolean("ad_ambient", d.adaptiveAmbient),
                adaptiveFallback = p.getString("ad_fallback", d.adaptiveFallback) ?: d.adaptiveFallback,
                adaptiveDarkCut = p.getInt("ad_dark", d.adaptiveDarkCut),
                adaptiveMusic = p.getBoolean("ad_music", d.adaptiveMusic),
                adaptiveAutoBright = p.getBoolean("ad_autobright", d.adaptiveAutoBright),
                adaptivePulse = p.getBoolean("ad_pulse", d.adaptivePulse),
                adaptiveSteady = p.getBoolean("ad_steady", d.adaptiveSteady),
            )
        }

        private fun parseColors(s: String?): List<Int>? {
            if (s.isNullOrBlank()) return null
            val list = s.split(",").mapNotNull {
                try {
                    Color.parseColor(it.trim())
                } catch (e: IllegalArgumentException) {
                    null
                }
            }
            return list.ifEmpty { null }
        }

        fun toHex(c: Int): String = String.format("#%06X", 0xFFFFFF and c)
    }
}

/** Fertige Looks zum Antippen. */
data class Preset(
    val name: String,
    val mode: GlowMode,
    val colors: List<Int>,
    val breathe: Boolean = false,
)

object Presets {
    private fun c(vararg hex: String) = hex.map { Color.parseColor(it) }

    val all = listOf(
        Preset("Siri", GlowMode.GRADIENT, c("#FF4FD8", "#8E5CFF", "#3FA9FF", "#FF9F43")),
        Preset("Gemini", GlowMode.GRADIENT, c("#4285F4", "#9B72CB", "#D96570", "#F4B400")),
        Preset("RGB", GlowMode.RAINBOW, c("#FF0000", "#00FF00", "#0000FF")),
        Preset("Cyber", GlowMode.GRADIENT, c("#00F5FF", "#FF00E5")),
        Preset("Feuer", GlowMode.GRADIENT, c("#FF3D00", "#FFC400", "#FF1744")),
        Preset("Ozean", GlowMode.GRADIENT, c("#00C6FF", "#0072FF", "#00E5A0")),
        Preset("Aurora", GlowMode.CYCLE, c("#00FFA3", "#03E1FF", "#DC1FFF")),
        Preset("Matrix", GlowMode.SOLID, c("#00FF66"), breathe = true),
        Preset("Weiß", GlowMode.SOLID, c("#FFFFFF")),
    )
}
