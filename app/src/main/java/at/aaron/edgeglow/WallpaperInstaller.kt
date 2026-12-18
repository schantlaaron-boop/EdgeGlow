package at.aaron.edgeglow

import android.app.Activity
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import java.io.File

/** Ein Live-Hintergrund, dessen APK im Hub mitgeliefert wird (assets/wallpapers/...). */
data class WallpaperApp(
    val asset: String,
    val packageName: String,
    val title: String,
    val art: TileArt.Kind,
)

object WallpaperCatalog {
    val all = listOf(
        WallpaperApp("wallpapers/liminal.apk", "at.aaron.liminal", "Liminal", TileArt.Kind.LIMINAL),
        WallpaperApp("wallpapers/horizon.apk", "at.aaron.horizon", "Horizont", TileArt.Kind.HORIZON),
        WallpaperApp("wallpapers/aura.apk", "at.aaron.aurawall", "Aura", TileArt.Kind.AURA),
    )
}

enum class InstallState { NOT_INSTALLED, INSTALLED, UPDATE }

object WallpaperInstaller {

    private fun cachedApk(ctx: Context, app: WallpaperApp): File =
        File(ctx.cacheDir, "bundled_${app.packageName}.apk")

    /** Kopiert die mitgelieferte APK in den Cache (einmal pro Hub-Version). */
    private fun ensureCached(ctx: Context, app: WallpaperApp): File? {
        val f = cachedApk(ctx, app)
        val stamp = File(ctx.cacheDir, "bundled_${app.packageName}.ver")
        val hubVersion = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode.toString()
        } catch (e: Exception) {
            "0"
        }
        if (f.exists() && stamp.exists() && stamp.readText() == hubVersion) return f
        return try {
            ctx.assets.open(app.asset).use { input -> f.outputStream().use { input.copyTo(it) } }
            stamp.writeText(hubVersion)
            f
        } catch (e: Exception) {
            CrashLog.write(ctx, "Hintergrund-APK lesen", e)
            null
        }
    }

    fun bundledVersion(ctx: Context, app: WallpaperApp): Long? {
        val f = ensureCached(ctx, app) ?: return null
        val pm = ctx.packageManager
        val info = if (Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(f.path, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(f.path, 0)
        }
        return info?.longVersionCode
    }

    fun installedVersion(ctx: Context, pkg: String): Long? = try {
        ctx.packageManager.getPackageInfo(pkg, 0).longVersionCode
    } catch (e: PackageManager.NameNotFoundException) {
        null
    }

    /** Läuft im Hintergrund-Thread. */
    fun state(ctx: Context, app: WallpaperApp): InstallState {
        val installed = installedVersion(ctx, app.packageName) ?: return InstallState.NOT_INSTALLED
        val bundled = bundledVersion(ctx, app) ?: return InstallState.INSTALLED
        return if (bundled > installed) InstallState.UPDATE else InstallState.INSTALLED
    }

    fun open(activity: Activity, app: WallpaperApp) {
        val launch = activity.packageManager.getLaunchIntentForPackage(app.packageName)
        if (launch != null) activity.startActivity(launch)
        else Toast.makeText(activity, "${app.title} konnte nicht geöffnet werden", Toast.LENGTH_SHORT).show()
    }

    fun install(activity: Activity, app: WallpaperApp) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            Toast.makeText(activity, "Erlaube „Scharfers Hub“, Apps zu installieren – dann nochmal tippen", Toast.LENGTH_LONG).show()
            activity.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}"))
            )
            return
        }
        Toast.makeText(activity, "${app.title} wird installiert …", Toast.LENGTH_SHORT).show()
        val appCtx = activity.applicationContext
        Thread {
            try {
                val apk = ensureCached(appCtx, app) ?: throw IllegalStateException("APK fehlt im Hub")
                val installer = appCtx.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(app.packageName)
                }
                val sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        session.fsync(out)
                    }
                    val intent = Intent(appCtx, InstallResultReceiver::class.java)
                        .putExtra(InstallResultReceiver.EXTRA_TITLE, app.title)
                    val pending = PendingIntent.getBroadcast(
                        appCtx, sessionId, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
                    )
                    session.commit(pending.intentSender)
                }
            } catch (e: Exception) {
                CrashLog.write(appCtx, "Installation ${app.title}", e)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(appCtx, "Installation fehlgeschlagen: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }
}

/** Ergebnis der Installation: zeigt bei Bedarf den System-Bestätigungsdialog. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Hintergrund"
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -999)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (confirm != null) context.startActivity(confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Toast.makeText(context, "$title installiert ✓", Toast.LENGTH_SHORT).show()
                context.sendBroadcast(Intent(ACTION_CHANGED).setPackage(context.packageName))
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {}
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Fehler $status"
                CrashLog.note(context, "Installation $title fehlgeschlagen: $msg")
                Toast.makeText(context, "Installation fehlgeschlagen: $msg", Toast.LENGTH_LONG).show()
            }
        }
    }

    companion object {
        const val EXTRA_TITLE = "title"
        const val ACTION_CHANGED = "at.aaron.edgeglow.WALLPAPERS_CHANGED"
    }
}
