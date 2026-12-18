package at.aaron.liminal

import android.app.WallpaperColors
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import kotlin.math.abs

/**
 * Statischer Live-Hintergrund: Szene wird im Hintergrund-Thread gemalt und nur alle
 * paar Minuten (Tageszeit) neu berechnet – dazwischen wird nichts gezeichnet.
 */
class LiminalWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = LiminalEngine()

    inner class LiminalEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {

        private val main = Handler(Looper.getMainLooper())
        private val worker = HandlerThread("liminal-render").apply { start() }
        private val workerHandler = Handler(worker.looper)

        private var visible = false
        private var surfaceW = 0
        private var surfaceH = 0
        private var cfg = LiminalConfig()
        private var lastScene = -1f

        @Volatile private var bitmap: Bitmap? = null
        private var renderedHour = -100f
        private var renderedKey = ""
        private var rendering = false
        private var themeColors = intArrayOf(Color.parseColor("#AEB6C2"), Color.parseColor("#D9DCE0"), Color.parseColor("#4D6B45"))

        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val tick = Runnable { maybeRender(); scheduleTick() }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            cfg = LiminalConfig.load(this@LiminalWallpaperService)
            LiminalConfig.prefs(this@LiminalWallpaperService).registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            main.removeCallbacks(tick)
            LiminalConfig.prefs(this@LiminalWallpaperService).unregisterOnSharedPreferenceChangeListener(this)
            worker.quitSafely()
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
            cfg = LiminalConfig.load(this@LiminalWallpaperService)
            renderedKey = ""
            maybeRender()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                maybeRender()
                drawFrame()
                scheduleTick()
            } else {
                main.removeCallbacks(tick)
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceW = width
            surfaceH = height
            renderedKey = ""
            maybeRender()
            drawFrame()
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) {
            super.onSurfaceRedrawNeeded(holder)
            drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            main.removeCallbacks(tick)
            super.onSurfaceDestroyed(holder)
        }

        override fun onComputeColors(): WallpaperColors {
            val c = themeColors
            return WallpaperColors(Color.valueOf(c[0]), Color.valueOf(c[1]), Color.valueOf(c[2]))
        }

        private fun scheduleTick() {
            main.removeCallbacks(tick)
            // Licht/Szene ändern sich langsam – alle 10 Minuten prüfen
            if (visible) main.postDelayed(tick, 10 * 60_000L)
        }

        /** Neu malen, wenn sich Uhrzeit (≥ 4 min), Größe oder Einstellungen geändert haben. */
        private fun maybeRender() {
            if (surfaceW <= 0 || surfaceH <= 0 || rendering) return
            val (scene, hour) = cfg.resolve()
            val key = "$surfaceW|$surfaceH|${cfg.scene}|${cfg.highQuality}|$scene"
            var diff = abs(hour - renderedHour)
            if (diff > 12f) diff = 24f - diff
            // Nachtrasen ändert sich nicht mit der Zeit
            if (key == renderedKey && bitmap != null && (scene == LiminalRenderer.NIGHT || diff < 10f / 60f)) return
            rendering = true
            val w = surfaceW
            val h = surfaceH
            val c = cfg
            workerHandler.post {
                val bmp = try {
                    LiminalRenderer.render(this@LiminalWallpaperService, scene, hour, w, h, if (c.highQuality) 2 else 1)
                } catch (e: Throwable) {
                    null
                }
                main.post {
                    rendering = false
                    if (bmp != null) {
                        val old = bitmap
                        bitmap = bmp
                        renderedHour = hour
                        renderedKey = key
                        themeColors = sampleColors(bmp)
                        drawFrame()
                        old?.recycle()
                        maybeRender() // falls sich währenddessen etwas geändert hat
                        try {
                            notifyColorsChanged()
                        } catch (e: Throwable) {
                        }
                    }
                }
            }
        }

        /** Farben für Material You direkt aus dem Bild ablesen. */
        private fun sampleColors(b: Bitmap): IntArray = intArrayOf(
            b.getPixel(b.width / 2, b.height / 6),
            b.getPixel(b.width / 2, b.height / 2),
            b.getPixel(b.width / 4, b.height * 7 / 8)
        )

        private fun drawFrame() {
            val bmp = bitmap ?: return
            if (bmp.isRecycled) return
            val holder = surfaceHolder ?: return
            val canvas = try {
                holder.lockHardwareCanvas()
            } catch (e: Throwable) {
                try {
                    holder.lockCanvas()
                } catch (e2: Throwable) {
                    null
                }
            } ?: return
            try {
                canvas.drawBitmap(bmp, null, Rect(0, 0, surfaceW, surfaceH), paint)
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (e: Throwable) {
                }
            }
        }
    }
}
