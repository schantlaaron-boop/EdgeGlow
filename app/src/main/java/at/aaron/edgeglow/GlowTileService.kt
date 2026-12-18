package at.aaron.edgeglow

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Schnelleinstellungs-Kachel zum An-/Ausschalten des Randes. */
class GlowTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (!isReady(this)) {
            openApp()
            return
        }
        val cfg = GlowConfig.load(this)
        cfg.copy(enabled = !cfg.enabled).save(this)
        OverlayService.sync(this)
        updateTile()
    }

    private fun openApp() {
        val intent = Intent(this, EdgeGlowActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(
                this, 0, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val ready = isReady(this)
        val on = ready && GlowConfig.load(this).enabled
        tile.state = if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = when {
            !ready -> "Einrichten"
            on -> "An"
            else -> "Aus"
        }
        tile.updateTile()
    }

    companion object {
        fun isReady(ctx: Context): Boolean = when (GlowConfig.load(ctx).engine) {
            Engine.OVERLAY -> android.provider.Settings.canDrawOverlays(ctx)
            Engine.A11Y -> GlowService.isRunning
        }

        fun requestUpdate(ctx: Context) {
            try {
                TileService.requestListeningState(ctx, ComponentName(ctx, GlowTileService::class.java))
            } catch (e: Exception) {
            }
        }
    }
}
