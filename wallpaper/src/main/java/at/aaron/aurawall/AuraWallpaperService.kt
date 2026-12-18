package at.aaron.aurawall

import android.app.WallpaperColors
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder

class AuraWallpaperService : WallpaperService() {

    override fun onCreateEngine(): Engine = AuraEngine()

    inner class AuraEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {

        private val handler = Handler(Looper.getMainLooper())
        private val renderer = AuraRenderer()
        private var visible = false
        private var surfaceW = 0
        private var surfaceH = 0
        private var notifiedColors = -1
        private var batteryRegistered = false
        private val drawRunnable = Runnable { drawFrame() }

        private val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                applyBattery(intent)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            setOffsetNotificationsEnabled(true)
            renderer.config = AuraConfig.load(this@AuraWallpaperService)
            AuraConfig.prefs(this@AuraWallpaperService).registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            handler.removeCallbacks(drawRunnable)
            AuraConfig.prefs(this@AuraWallpaperService).unregisterOnSharedPreferenceChangeListener(this)
            unregisterBattery()
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
            renderer.config = AuraConfig.load(this@AuraWallpaperService)
            drawFrame()
        }

        override fun onVisibilityChanged(visible: Boolean) {
            this.visible = visible
            if (visible) {
                registerBattery()
                drawFrame()
            } else {
                // Unsichtbar → nichts zeichnen, kein Akkuverbrauch
                handler.removeCallbacks(drawRunnable)
                unregisterBattery()
            }
        }

        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
            super.onSurfaceChanged(holder, format, width, height)
            surfaceW = width
            surfaceH = height
            drawFrame()
        }

        override fun onSurfaceDestroyed(holder: SurfaceHolder) {
            visible = false
            handler.removeCallbacks(drawRunnable)
            super.onSurfaceDestroyed(holder)
        }

        override fun onOffsetsChanged(
            xOffset: Float, yOffset: Float, xOffsetStep: Float, yOffsetStep: Float,
            xPixelOffset: Int, yPixelOffset: Int
        ) {
            renderer.offsetX = xOffset
            if (!renderer.isAnimated()) drawFrame()
        }

        override fun onTouchEvent(event: MotionEvent) {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                renderer.addRipple(event.x, event.y, SystemClock.uptimeMillis())
                drawFrame()
            }
            super.onTouchEvent(event)
        }

        override fun onComputeColors(): WallpaperColors = renderer.wallpaperColors()

        private fun registerBattery() {
            if (batteryRegistered) return
            val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            val sticky = if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(batteryReceiver, filter)
            }
            batteryRegistered = true
            applyBattery(sticky)
        }

        private fun unregisterBattery() {
            if (!batteryRegistered) return
            try {
                unregisterReceiver(batteryReceiver)
            } catch (e: Exception) {
            }
            batteryRegistered = false
        }

        private fun applyBattery(intent: Intent?) {
            intent ?: return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0 && scale > 0) renderer.batteryLevel = level / scale.toFloat()
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            renderer.charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        }

        private fun frameDelayMs(): Long {
            val cfg = renderer.config
            val pm = getSystemService(PowerManager::class.java)
            val saver = cfg.eco && pm?.isPowerSaveMode == true
            val fps = if (saver) 10 else cfg.fps.coerceIn(5, 60)
            return 1000L / fps
        }

        private fun drawFrame() {
            handler.removeCallbacks(drawRunnable)
            val holder = surfaceHolder ?: return
            if (surfaceW <= 0 || surfaceH <= 0) return
            val now = SystemClock.uptimeMillis()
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
                renderer.draw(canvas, surfaceW, surfaceH, now)
            } finally {
                try {
                    holder.unlockCanvasAndPost(canvas)
                } catch (e: Throwable) {
                }
            }

            if (renderer.colorsVersion != notifiedColors) {
                notifiedColors = renderer.colorsVersion
                try {
                    notifyColorsChanged()
                } catch (e: Throwable) {
                }
            }

            if (visible) {
                when {
                    renderer.isAnimated() || renderer.hasActiveRipples(now) ->
                        handler.postDelayed(drawRunnable, frameDelayMs())
                    renderer.config.palette == Palettes.AUTO ->
                        handler.postDelayed(drawRunnable, 60_000L) // Standbild: nur 1× pro Minute für Tageszeit
                }
            }
        }
    }
}
