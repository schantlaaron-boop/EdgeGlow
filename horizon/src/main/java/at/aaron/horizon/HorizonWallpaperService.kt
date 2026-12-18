package at.aaron.horizon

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
class HorizonWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = HorizonEngine()

    inner class HorizonEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {

        private val main = Handler(Looper.getMainLooper())
        private val worker = HandlerThread("horizon-render").apply { start() }
        private val workerHandler = Handler(worker.looper)

        private var visible = false
        private var surfaceW = 0
        private var surfaceH = 0
        private var cfg = HorizonConfig()

        @Volatile private var bitmap: Bitmap? = null
        private var renderedHour = -100f
        private var renderedKey = ""
        private var rendering = false
        private var themeHour = 20f

        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val tick = Runnable { maybeRender(); scheduleTick() }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            cfg = HorizonConfig.load(this@HorizonWallpaperService)
            HorizonConfig.prefs(this@HorizonWallpaperService).registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            main.removeCallbacks(tick)
            HorizonConfig.prefs(this@HorizonWallpaperService).unregisterOnSharedPreferenceChangeListener(this)
            worker.quitSafely()
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
            cfg = HorizonConfig.load(this@HorizonWallpaperService)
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
            val c = HorizonScene.themeColors(themeHour)
            return WallpaperColors(Color.valueOf(c[0]), Color.valueOf(c[1]), Color.valueOf(c[2]))
        }

        private fun scheduleTick() {
            main.removeCallbacks(tick)
            if (visible && cfg.scene == HorizonConfig.AUTO) main.postDelayed(tick, 3 * 60_000L)
        }

        /** Neu malen, wenn sich Uhrzeit (≥ 4 min), Größe oder Einstellungen geändert haben. */
        private fun maybeRender() {
            if (surfaceW <= 0 || surfaceH <= 0 || rendering) return
            val hour = cfg.hour()
            val key = "$surfaceW|$surfaceH|${cfg.scene}|${cfg.stars}|${cfg.flowers}"
            var diff = abs(hour - renderedHour)
            if (diff > 12f) diff = 24f - diff
            if (key == renderedKey && diff < 4f / 60f && bitmap != null) return
            rendering = true
            val w = surfaceW
            val h = surfaceH
            val c = cfg
            workerHandler.post {
                val bmp = try {
                    HorizonScene.render(hour, w, h, c.stars, c.flowers)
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
                        themeHour = hour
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
