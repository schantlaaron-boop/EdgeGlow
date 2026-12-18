package at.aaron.horizon

import android.content.Context
import android.content.SharedPreferences
import java.util.Calendar

/** Szene: AUTO folgt der Uhrzeit, sonst feste Stunde. */
data class HorizonConfig(
    val scene: String = AUTO,
    val stars: Boolean = true,
    val flowers: Boolean = true,
) {
    fun hour(): Float = if (scene == AUTO) nowHour() else (SCENES.firstOrNull { it.first == scene }?.third ?: 20f)

    fun save(ctx: Context) {
        prefs(ctx).edit().putString("scene", scene).putBoolean("stars", stars).putBoolean("flowers", flowers).apply()
    }

    companion object {
        const val AUTO = "auto"

        /** id, Name, Stunde */
        val SCENES = listOf(
            Triple("dawn", "Morgengrauen", 5.9f),
            Triple("sunrise", "Sonnenaufgang", 7.6f),
            Triple("day", "Tag", 13f),
            Triple("sunset", "Sonnenuntergang", 18.7f),
            Triple("dusk", "Abendlila", 20f),
            Triple("night", "Nacht", 23f),
        )

        fun nowHour(): Float {
            val c = Calendar.getInstance()
            return c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60f
        }

        fun prefs(ctx: Context): SharedPreferences =
            ctx.applicationContext.getSharedPreferences("horizon", Context.MODE_PRIVATE)

        fun load(ctx: Context): HorizonConfig {
            val p = prefs(ctx)
            return HorizonConfig(
                scene = p.getString("scene", AUTO) ?: AUTO,
                stars = p.getBoolean("stars", true),
                flowers = p.getBoolean("flowers", true),
            )
        }
    }
}
