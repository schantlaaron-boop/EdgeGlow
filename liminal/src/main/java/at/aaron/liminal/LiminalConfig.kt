package at.aaron.liminal

import android.content.Context
import android.content.SharedPreferences
import java.util.Calendar

data class LiminalConfig(
    /** auto | hall | ceiling | night */
    val scene: String = AUTO,
    val highQuality: Boolean = true,
) {
    /** Welche Szene und welche Licht-Uhrzeit jetzt gerendert wird. */
    fun resolve(hourNow: Float = nowHour()): Pair<Float, Float> {
        val autoScene = when {
            hourNow >= 6f && hourNow < 17f -> "hall"
            hourNow >= 17f && hourNow < 21.5f -> "ceiling"
            else -> "night"
        }
        return when (if (scene == AUTO) autoScene else scene) {
            "hall" -> LiminalRenderer.HALL to hourNow.coerceIn(7f, 16.5f)
            "ceiling" -> LiminalRenderer.CEILING to hourNow.coerceIn(17f, 21.5f)
            else -> LiminalRenderer.NIGHT to 23f
        }
    }

    fun save(ctx: Context) {
        prefs(ctx).edit().putString("scene", scene).putBoolean("hq", highQuality).apply()
    }

    companion object {
        const val AUTO = "auto"
        val SCENES = listOf(
            "auto" to "Nach Uhrzeit",
            "hall" to "Grashalle",
            "ceiling" to "Lichterdecke",
            "night" to "Nachtrasen",
        )

        fun nowHour(): Float {
            val c = Calendar.getInstance()
            return c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60f
        }

        fun prefs(ctx: Context): SharedPreferences =
            ctx.applicationContext.getSharedPreferences("liminal", Context.MODE_PRIVATE)

        fun load(ctx: Context): LiminalConfig {
            val p = prefs(ctx)
            return LiminalConfig(p.getString("scene", AUTO) ?: AUTO, p.getBoolean("hq", true))
        }
    }
}
