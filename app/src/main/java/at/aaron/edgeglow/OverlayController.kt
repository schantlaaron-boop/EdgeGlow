package at.aaron.edgeglow

import android.content.Context
import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager

/** Fügt den Rand als Fenster hinzu / entfernt ihn. Wird von beiden Diensten genutzt. */
class OverlayController(
    private val ctx: Context,
    private val windowType: Int,
    private val windowAlpha: Float,
) {
    private val wm: WindowManager? = ctx.getSystemService(WindowManager::class.java)
    private var view: EdgeGlowView? = null

    val isShowing: Boolean get() = view != null

    fun show(cfg: GlowConfig) {
        val v = view ?: attach() ?: return
        v.applyConfig(cfg)
    }

    fun hide() {
        val v = view ?: return
        try {
            wm?.removeView(v)
        } catch (e: Exception) {
        }
        view = null
    }

    fun setPaused(p: Boolean) {
        view?.setPaused(p)
    }

    fun reapply(cfg: GlowConfig) {
        view?.let { v -> v.post { v.applyConfig(cfg) } }
    }

    private fun attach(): EdgeGlowView? {
        val manager = wm ?: return null
        val v = EdgeGlowView(ctx)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            fitInsetsTypes = 0
            fitInsetsSides = 0
            // Android lässt Touches durch normale Overlays nur durch, wenn sie höchstens 80 % deckend sind.
            alpha = windowAlpha
            title = "EdgeGlow"
        }
        return try {
            manager.addView(v, lp)
            view = v
            v
        } catch (e: Exception) {
            CrashLog.write(ctx, "Overlay hinzufügen", e)
            null
        }
    }
}
