package at.aaron.edgeglow

import android.app.Activity
import android.app.WallpaperManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Findet 2–3 kräftige, passende Farben in einem Bild (für den Rand). */
object Palette {
    private const val BINS = 18

    /** pixels: ARGB. Gibt null zurück, wenn das Bild praktisch farblos ist. */
    fun extract(pixels: IntArray, w: Int, h: Int, margin: Float = 0.08f): List<Int>? {
        val mx = (w * margin).toInt()
        val my = (h * margin).toInt()
        val weight = FloatArray(BINS)
        val accR = FloatArray(BINS)
        val accG = FloatArray(BINS)
        val accB = FloatArray(BINS)
        val hsv = FloatArray(3)
        var counted = 0
        for (y in my until h - my) {
            for (x in mx until w - mx) {
                val c = pixels[y * w + x]
                if (Color.alpha(c) < 128) continue
                Color.colorToHSV(c, hsv)
                if (hsv[2] < 0.12f) continue
                counted++
                val wt = hsv[1] * hsv[1] * hsv[2] + 0.002f
                val i = ((hsv[0] / 360f) * BINS).toInt().coerceIn(0, BINS - 1)
                weight[i] += wt
                accR[i] += Color.red(c) * wt
                accG[i] += Color.green(c) * wt
                accB[i] += Color.blue(c) * wt
            }
        }
        val total = weight.sum()
        if (counted == 0 || total / counted < 0.02f) return null

        val order = weight.indices.sortedByDescending { weight[it] }
        val chosen = ArrayList<Int>()
        for (i in order) {
            if (weight[i] < weight[order[0]] * 0.12f) break
            if (chosen.all { j -> min(abs(i - j), BINS - abs(i - j)) >= 2 }) chosen.add(i)
            if (chosen.size == 3) break
        }
        val out = chosen.map { i ->
            val c = Color.rgb(
                (accR[i] / weight[i]).toInt().coerceIn(0, 255),
                (accG[i] / weight[i]).toInt().coerceIn(0, 255),
                (accB[i] / weight[i]).toInt().coerceIn(0, 255)
            )
            Color.colorToHSV(c, hsv)
            hsv[1] = max(hsv[1], 0.55f)
            hsv[2] = max(hsv[2], 0.9f)
            Color.HSVToColor(hsv)
        }.toMutableList()
        if (out.size == 1) {
            Color.colorToHSV(out[0], hsv)
            val base = hsv[0]
            hsv[0] = (base + 335f) % 360f
            val a = Color.HSVToColor(hsv)
            hsv[0] = (base + 25f) % 360f
            val b = Color.HSVToColor(hsv)
            return listOf(a, out[0], b)
        }
        return out
    }

    /** Neutrales Silber für farblose Bildschirme. */
    val NEUTRAL = listOf(Color.parseColor("#FFFFFF"), Color.parseColor("#AFC0DA"), Color.parseColor("#E6E9F2"))
}

/**
 * Liefert dem Rand passende Farben:
 *  - "app": Farben der App im Vordergrund (Icon) bzw. vom Hintergrundbild auf dem Homescreen
 *  - "screen": live vom Bildschirm (Bildschirmfreigabe, sehr kleine Auflösung, ~2× pro Sekunde)
 */
class AdaptiveColors(private val ctx: Context, private val onColors: (List<Int>) -> Unit) {

    private val main = Handler(Looper.getMainLooper())
    private val usm = ctx.getSystemService(UsageStatsManager::class.java)
    private var source = "app"
    private var active = false
    private var paused = false
    private var currentPkg: String? = null
    private var lastQuery = 0L
    private val iconCache = HashMap<String, List<Int>>()
    private var lastSent: List<Int>? = null
    private val homePkg: String? by lazy {
        ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            ?.activityInfo?.packageName
    }

    // Bildschirmaufnahme
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var capThread: HandlerThread? = null
    private var lastFrame = 0L

    val isCapturing: Boolean get() = projection != null

    private val poll = object : Runnable {
        override fun run() {
            if (!active || paused || source != "app") return
            try {
                checkApp()
            } catch (e: Throwable) {
                CrashLog.write(ctx, "Passende Farben (App)", e)
            }
            main.postDelayed(this, 1000)
        }
    }

    private fun send(cols: List<Int>?) {
        val c = cols ?: Palette.NEUTRAL
        if (c == lastSent) return
        lastSent = c
        main.post { onColors(c) }
    }

    /** source: "app" | "screen"; on = Rand im Modus "Passend". */
    fun update(on: Boolean, src: String) {
        val wasActive = active
        val oldSource = source
        active = on
        source = src
        main.removeCallbacks(poll)
        if (!on) {
            stopCapture()
            return
        }
        if (src == "app") {
            stopCapture()
            if (!wasActive || oldSource != "app") {
                currentPkg = null
                lastQuery = System.currentTimeMillis() - 60_000
            }
            if (!Perms.usageAccess(ctx)) {
                sendWallpaper()
            } else {
                main.post(poll)
            }
        } else {
            if (projection == null) {
                // Ohne Freigabe: vorerst wie "App"
                if (Perms.usageAccess(ctx)) main.post(poll) else sendWallpaper()
            }
        }
    }

    fun setPaused(p: Boolean) {
        paused = p
        main.removeCallbacks(poll)
        if (!p && active && source == "app") main.post(poll)
    }

    fun stopAll() {
        active = false
        main.removeCallbacks(poll)
        stopCapture()
    }

    // ------------------------------------------------------------ App-Farben

    private fun checkApp() {
        val now = System.currentTimeMillis()
        val events = usm?.queryEvents(lastQuery - 2000, now) ?: return
        lastQuery = now
        val e = UsageEvents.Event()
        var pkg: String? = null
        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            if (e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) pkg = e.packageName
        }
        if (pkg == null || pkg == currentPkg) return
        currentPkg = pkg
        if (pkg == homePkg || pkg == "com.android.systemui") {
            sendWallpaper()
            return
        }
        send(iconCache.getOrPut(pkg) { iconColors(pkg) ?: Palette.NEUTRAL })
    }

    private fun iconColors(pkg: String): List<Int>? = try {
        val d = ctx.packageManager.getApplicationIcon(pkg)
        val size = 64
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        d.setBounds(0, 0, size, size)
        d.draw(c)
        val px = IntArray(size * size)
        bmp.getPixels(px, 0, size, 0, 0, size, size)
        bmp.recycle()
        Palette.extract(px, size, size, margin = 0.1f)
    } catch (e: Exception) {
        null
    }

    private fun sendWallpaper() {
        try {
            val wc = WallpaperManager.getInstance(ctx).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            if (wc != null) {
                val raw = listOfNotNull(wc.primaryColor, wc.secondaryColor, wc.tertiaryColor).map { it.toArgb() }
                val hsv = FloatArray(3)
                val boosted = raw.map {
                    Color.colorToHSV(it, hsv)
                    if (hsv[1] > 0.12f) {
                        hsv[1] = max(hsv[1], 0.5f); hsv[2] = max(hsv[2], 0.9f)
                    } else hsv[2] = max(hsv[2], 0.85f)
                    Color.HSVToColor(hsv)
                }
                if (boosted.size >= 2) {
                    send(boosted); return
                } else if (boosted.size == 1) {
                    val px = IntArray(1) { raw[0] }
                    send(Palette.extract(px, 1, 1, 0f) ?: boosted + boosted); return
                }
            }
        } catch (e: Exception) {
        }
        send(Palette.NEUTRAL)
    }

    // ------------------------------------------------------------ Live vom Bildschirm

    /** Startet die Bildschirmaufnahme mit dem Ergebnis des Freigabe-Dialogs. */
    fun startCapture(resultCode: Int, data: Intent) {
        stopCapture()
        try {
            val mpm = ctx.getSystemService(MediaProjectionManager::class.java)
            val mp = mpm.getMediaProjection(resultCode, data) ?: return
            projection = mp
            val t = HandlerThread("screen-colors").also { it.start() }
            capThread = t
            val h = Handler(t.looper)
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    main.post {
                        CrashLog.note(ctx, "Bildschirmfreigabe beendet")
                        releaseCapture()
                        update(active, source)
                    }
                }
            }, h)

            val metrics = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
            val w = 72
            val hh = max(1, (72f * metrics.height() / metrics.width()).toInt())
            val rd = ImageReader.newInstance(w, hh, PixelFormat.RGBA_8888, 2)
            reader = rd
            rd.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    val now = SystemClock.uptimeMillis()
                    if (paused || !active || source != "screen" || now - lastFrame < 500) return@setOnImageAvailableListener
                    lastFrame = now
                    val plane = img.planes[0]
                    val buf = plane.buffer
                    val ps = plane.pixelStride
                    val rs = plane.rowStride
                    val px = IntArray(w * hh)
                    for (y in 0 until hh) {
                        for (x in 0 until w) {
                            val o = y * rs + x * ps
                            val rr = buf.get(o).toInt() and 0xFF
                            val gg = buf.get(o + 1).toInt() and 0xFF
                            val bb = buf.get(o + 2).toInt() and 0xFF
                            px[y * w + x] = Color.rgb(rr, gg, bb)
                        }
                    }
                    // Ränder großzügig ignorieren (dort liegt der Rand selbst)
                    send(Palette.extract(px, w, hh, margin = 0.12f))
                } finally {
                    img.close()
                }
            }, h)
            display = mp.createVirtualDisplay(
                "ScharfersHub-Farben", w, hh, 40,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, rd.surface, null, h
            )
            main.removeCallbacks(poll)
            CrashLog.note(ctx, "Bildschirmfreigabe gestartet")
        } catch (e: Throwable) {
            CrashLog.write(ctx, "Bildschirmfreigabe starten", e)
            releaseCapture()
        }
    }

    private fun releaseCapture() {
        try { display?.release() } catch (e: Exception) {}
        try { reader?.close() } catch (e: Exception) {}
        capThread?.quitSafely()
        display = null; reader = null; capThread = null; projection = null
    }

    fun stopCapture() {
        val mp = projection
        releaseCapture()
        try { mp?.stop() } catch (e: Exception) {}
    }

    companion object {
        /** Öffnet den System-Dialog zur Bildschirmfreigabe. */
        fun requestCapture(activity: Activity, requestCode: Int) {
            val mpm = activity.getSystemService(MediaProjectionManager::class.java)
            @Suppress("DEPRECATION")
            activity.startActivityForResult(mpm.createScreenCaptureIntent(), requestCode)
        }
    }
}
