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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.min

/** Farben aus Bildern holen und im gewünschten Stil aufbereiten. */
object Palette {
    private const val BINS = 18

    val NEUTRAL = listOf(Color.parseColor("#FFFFFF"), Color.parseColor("#AFC0DA"), Color.parseColor("#E6E9F2"))
    private val WHITE = listOf(Color.WHITE, Color.parseColor("#F2F2F7"), Color.parseColor("#DDE3EE"))
    private val ACCENT = listOf(Color.parseColor("#B388FF"), Color.parseColor("#8E5CFF"), Color.parseColor("#D7C2FF"))

    fun fallback(kind: String): List<Int>? = when (kind) {
        "white" -> WHITE
        "accent" -> ACCENT
        "keep" -> null
        else -> NEUTRAL
    }

    /** Farbe im gewählten Stil: vivid | natural | pastel | neon */
    fun stylize(c: Int, style: String): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(c, hsv)
        val gray = hsv[1] < 0.08f
        when (style) {
            "natural" -> hsv[2] = max(hsv[2], 0.6f)
            "pastel" -> {
                if (!gray) hsv[1] = hsv[1].coerceIn(0.22f, 0.45f)
                hsv[2] = 1f
            }
            "neon" -> {
                if (!gray) hsv[1] = 1f
                hsv[2] = 1f
            }
            "contrast" -> {
                hsv[0] = (hsv[0] + 180f) % 360f
                if (!gray) hsv[1] = max(hsv[1], 0.6f)
                hsv[2] = max(hsv[2], 0.92f)
            }
            else -> {
                if (!gray) hsv[1] = max(hsv[1], 0.55f)
                hsv[2] = max(hsv[2], 0.9f)
            }
        }
        return Color.HSVToColor(hsv)
    }

    /** Bereich (0..1-Koordinaten) prüfen. */
    private fun inArea(fx: Float, fy: Float, area: String): Boolean = when (area) {
        "center" -> fx in 0.22f..0.78f && fy in 0.25f..0.75f
        "top" -> fy in 0.06f..0.42f && fx in 0.06f..0.94f
        "bottom" -> fy in 0.58f..0.94f && fx in 0.06f..0.94f
        "edges" -> {
            val e = min(min(fx, 1f - fx), min(fy, 1f - fy) * 2.2f)
            e in 0.07f..0.22f
        }
        else -> fx in 0.08f..0.92f && fy in 0.08f..0.92f
    }

    /**
     * Dominante Farben (nach Farbton gruppiert). Gibt null zurück, wenn der Bereich praktisch farblos ist.
     */
    fun extract(
        pixels: IntArray, w: Int, h: Int,
        count: Int = 3, style: String = "vivid", area: String = "full", darkCut: Int = 12,
    ): List<Int>? {
        val weight = FloatArray(BINS)
        val accR = FloatArray(BINS)
        val accG = FloatArray(BINS)
        val accB = FloatArray(BINS)
        val hsv = FloatArray(3)
        val cut = darkCut / 100f
        var counted = 0
        for (y in 0 until h) {
            val fy = (y + 0.5f) / h
            for (x in 0 until w) {
                if (!inArea((x + 0.5f) / w, fy, area)) continue
                val c = pixels[y * w + x]
                if (Color.alpha(c) < 128) continue
                Color.colorToHSV(c, hsv)
                if (hsv[2] < cut) continue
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

        val n = count.coerceIn(1, 4)
        val order = weight.indices.sortedByDescending { weight[it] }
        val chosen = ArrayList<Int>()
        for (i in order) {
            if (weight[i] < weight[order[0]] * 0.10f) break
            if (chosen.all { j -> min(abs(i - j), BINS - abs(i - j)) >= 2 }) chosen.add(i)
            if (chosen.size == n) break
        }
        val out = chosen.map { i ->
            stylize(
                Color.rgb(
                    (accR[i] / weight[i]).toInt().coerceIn(0, 255),
                    (accG[i] / weight[i]).toInt().coerceIn(0, 255),
                    (accB[i] / weight[i]).toInt().coerceIn(0, 255)
                ), style
            )
        }.toMutableList()
        // Zu wenig verschiedene Farbtöne → Nachbartöne ergänzen
        if (n >= 2 && out.size == 1) {
            Color.colorToHSV(out[0], hsv)
            val base = hsv[0]
            hsv[0] = (base + 335f) % 360f
            val a = Color.HSVToColor(hsv)
            hsv[0] = (base + 25f) % 360f
            val b = Color.HSVToColor(hsv)
            return listOf(a, out[0], b).take(n)
        }
        return out
    }

    /** Ambilight: Farben rund um den Bildschirm (Winkel ab 3 Uhr im Uhrzeigersinn, 0..1). */
    fun ambient(pixels: IntArray, w: Int, h: Int, segments: Int, style: String, darkCut: Int): Pair<IntArray, FloatArray>? {
        val sr = FloatArray(segments)
        val sg = FloatArray(segments)
        val sb = FloatArray(segments)
        val sn = FloatArray(segments)
        val cx = w / 2f
        val cy = h / 2f
        val cut = darkCut / 100f
        val hsv = FloatArray(3)
        val minSide = min(w, h).toFloat()
        for (y in 0 until h) {
            for (x in 0 until w) {
                val edge = min(min(x, w - 1 - x), min(y, h - 1 - y)) / minSide
                if (edge < 0.06f || edge > 0.24f) continue
                val c = pixels[y * w + x]
                Color.colorToHSV(c, hsv)
                if (hsv[2] < cut) continue
                var a = (atan2(y - cy, x - cx) / (2 * PI)).toFloat()
                if (a < 0) a += 1f
                val k = (a * segments).toInt().coerceIn(0, segments - 1)
                val wt = 0.15f + hsv[1] * hsv[2]
                sr[k] += Color.red(c) * wt; sg[k] += Color.green(c) * wt; sb[k] += Color.blue(c) * wt; sn[k] += wt
            }
        }
        if (sn.all { it == 0f }) return null
        val cols = IntArray(segments)
        // leere Segmente mit Nachbarn füllen
        val filled = BooleanArray(segments) { sn[it] > 0f }
        for (k in 0 until segments) {
            if (filled[k]) cols[k] = stylize(Color.rgb((sr[k] / sn[k]).toInt(), (sg[k] / sn[k]).toInt(), (sb[k] / sn[k]).toInt()), style)
        }
        for (k in 0 until segments) {
            if (!filled[k]) {
                var d = 1
                while (d < segments) {
                    val a = (k - d + segments) % segments
                    val b = (k + d) % segments
                    if (filled[a]) { cols[k] = cols[a]; break }
                    if (filled[b]) { cols[k] = cols[b]; break }
                    d++
                }
            }
        }
        val pos = FloatArray(segments) { (it + 0.5f) / segments }
        return cols to pos
    }
}

/**
 * Liefert dem Rand passende Farben:
 *  - "app": Farben der App im Vordergrund (Icon) bzw. vom Hintergrundbild auf dem Homescreen
 *  - "screen": live vom Bildschirm (Bildschirmfreigabe, sehr kleine Auflösung)
 */
class AdaptiveColors(
    private val ctx: Context,
    private val onColors: (colors: List<Int>, positions: FloatArray?) -> Unit,
    private val onBrightness: (Float) -> Unit = {},
) {
    // Musik-Cover
    private var musicActive = false
    private var musicKey = ""
    private val musicPoll = object : Runnable {
        override fun run() {
            if (!active || paused || !cfg.adaptiveMusic) return
            try {
                checkMusic()
            } catch (e: Throwable) {
            }
            main.postDelayed(this, 2000)
        }
    }

    private fun checkMusic() {
        if (!musicAccess(ctx)) { endMusic(); return }
        val msm = ctx.getSystemService(android.media.session.MediaSessionManager::class.java) ?: return
        val sessions = msm.getActiveSessions(android.content.ComponentName(ctx, MediaListener::class.java))
        val playing = sessions.firstOrNull { it.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING }
        val meta = playing?.metadata
        val art = meta?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: meta?.getBitmap(android.media.MediaMetadata.METADATA_KEY_ART)
            ?: meta?.getBitmap(android.media.MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (art == null) { endMusic(); return }
        val key = (meta?.getString(android.media.MediaMetadata.METADATA_KEY_TITLE) ?: "") + "|" + art.width + "x" + art.height + "|" + cacheKey
        musicActive = true
        if (key == musicKey) return
        musicKey = key
        val small = Bitmap.createScaledBitmap(art, 48, 48, true)
        val px = IntArray(48 * 48)
        small.getPixels(px, 0, 48, 0, 0, 48, 48)
        if (small !== art) small.recycle()
        send(Palette.extract(px, 48, 48, cfg.adaptiveCount, cfg.adaptiveStyle, "full", cfg.adaptiveDarkCut), force = true)
    }

    private fun endMusic() {
        if (!musicActive) return
        musicActive = false
        musicKey = ""
        currentPkg = null // App-/Bildschirmfarben wieder übernehmen
        lastSent = null
    }

    private val main = Handler(Looper.getMainLooper())
    private val usm = ctx.getSystemService(UsageStatsManager::class.java)
    private var cfg = GlowConfig()
    private var active = false
    private var paused = false
    private var currentPkg: String? = null
    private var lastQuery = 0L
    private val iconCache = HashMap<String, List<Int>?>()
    private var cacheKey = ""
    private var lastSent: List<Int>? = null
    private var lastPos: FloatArray? = null
    private val homePkg: String? by lazy {
        ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            ?.activityInfo?.packageName
    }

    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var capThread: HandlerThread? = null
    private var lastFrame = 0L

    val isCapturing: Boolean get() = projection != null

    /** Bildanalyse (auch von der Bedienungshilfe genutzt). */
    private val analyzer = FrameAnalyzer({ cfg }, { cols, pos -> send(cols, pos) }, { f -> main.post { onBrightness(f) } })

    // Farben, die die Bedienungshilfe per Screenshot liefert
    private var lastExternal = 0L
    private val externalFresh: Boolean get() = SystemClock.uptimeMillis() - lastExternal < 3000

    /** Lebenszeichen der Bedienungshilfe (auch ohne neue Farben). */
    fun onExternalHeartbeat(bright: Float) {
        if (!active || cfg.adaptiveSource != "a11y") return
        lastExternal = SystemClock.uptimeMillis()
        if (cfg.adaptiveAutoBright) main.post { onBrightness(bright) }
    }

    /** Von der Bedienungshilfe (anderer Prozess) gelieferte Farben. */
    fun onExternal(cols: List<Int>?, pos: FloatArray?, bright: Float) {
        if (!active || cfg.adaptiveSource != "a11y") return
        lastExternal = SystemClock.uptimeMillis()
        if (cfg.adaptiveAutoBright) main.post { onBrightness(bright) }
        send(cols, pos, external = true)
    }
    private val source: String get() = cfg.adaptiveSource

    private val poll = object : Runnable {
        override fun run() {
            if (!active || paused || isCapturing) return
            try {
                checkApp()
            } catch (e: Throwable) {
                CrashLog.write(ctx, "Passende Farben (App)", e)
            }
            main.postDelayed(this, 500)
        }
    }

    /** Launcher erst nach kurzer Zeit übernehmen (Wischgesten ignorieren). */
    private val homeRunnable = Runnable {
        if (active && !isCapturing && (currentPkg == homePkg || currentPkg == "com.android.systemui")) sendWallpaper()
    }

    private fun send(cols: List<Int>?, positions: FloatArray? = null, force: Boolean = false, external: Boolean = false) {
        if (musicActive && !force) return
        if (!external && !force && cfg.adaptiveSource == "a11y" && externalFresh) return
        val c = cols ?: Palette.fallback(cfg.adaptiveFallback) ?: return
        if (c == lastSent && positions.contentEquals(lastPos)) return
        lastSent = c
        lastPos = positions
        main.post { onColors(c, positions) }
    }

    /** on = Rand im Modus "Passend". */
    fun update(on: Boolean, c: GlowConfig) {
        val wasActive = active
        val styleKey = "${c.adaptiveStyle}|${c.adaptiveCount}|${c.adaptiveFallback}|${c.adaptiveArea}|${c.adaptiveAmbient}|${c.adaptiveDarkCut}|${c.adaptiveSteady}"
        if (styleKey != cacheKey) {
            cacheKey = styleKey
            iconCache.clear()
            lastSent = null
            currentPkg = null // neu berechnen
            analyzer.reset()
        }
        cfg = c
        active = on
        main.removeCallbacks(poll)
        main.removeCallbacks(musicPoll)
        if (on && c.adaptiveMusic) main.post(musicPoll) else endMusic()
        if (!c.adaptiveAutoBright || c.adaptiveSource == "app") main.post { onBrightness(1f) }
        if (!on) {
            stopCapture()
            return
        }
        if (source != "screen" && isCapturing) stopCapture()
        if (!isCapturing) {
            if (!wasActive) lastQuery = System.currentTimeMillis() - 60_000
            if (Perms.usageAccess(ctx)) main.post(poll) else sendWallpaper()
        }
    }

    fun setPaused(p: Boolean) {
        paused = p
        main.removeCallbacks(poll)
        main.removeCallbacks(musicPoll)
        if (!p && active && !isCapturing) main.post(poll)
        if (!p && active && cfg.adaptiveMusic) main.post(musicPoll)
    }

    fun stopAll() {
        active = false
        main.removeCallbacks(poll)
        main.removeCallbacks(musicPoll)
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
        if (pkg == null) pkg = currentPkg
        if (pkg == null) {
            sendWallpaper(); return
        }
        if (pkg == currentPkg && lastSent != null) return
        currentPkg = pkg
        if (pkg == homePkg || pkg == "com.android.systemui") {
            main.removeCallbacks(homeRunnable)
            main.postDelayed(homeRunnable, 900)
            return
        }
        main.removeCallbacks(homeRunnable)
        val cols = if (iconCache.containsKey(pkg)) iconCache[pkg] else iconColors(pkg).also { iconCache[pkg] = it }
        send(cols)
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
        Palette.extract(px, size, size, cfg.adaptiveCount, cfg.adaptiveStyle, "full", cfg.adaptiveDarkCut)
    } catch (e: Exception) {
        null
    }

    private fun sendWallpaper() {
        try {
            val wc = WallpaperManager.getInstance(ctx).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
            if (wc != null) {
                val raw = listOfNotNull(wc.primaryColor, wc.secondaryColor, wc.tertiaryColor).map { it.toArgb() }
                if (raw.isNotEmpty()) {
                    val styled = raw.map { Palette.stylize(it, cfg.adaptiveStyle) }
                    val n = cfg.adaptiveCount.coerceIn(1, 4)
                    send(List(n) { styled[it % styled.size] }.distinct().ifEmpty { styled })
                    return
                }
            }
        } catch (e: Exception) {
        }
        send(null)
    }

    // ------------------------------------------------------------ Live vom Bildschirm

    private var capHandler: Handler? = null
    private var capW = 0
    private var capH = 0

    /** Aufnahmegröße passend zur aktuellen Ausrichtung (Hoch-/Querformat). */
    private fun captureSize(): Pair<Int, Int> {
        val b = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val longSide = 128
        return if (b.width() >= b.height()) {
            longSide to max(1, (longSide.toFloat() * b.height() / b.width()).toInt())
        } else {
            max(1, (longSide.toFloat() * b.width() / b.height()).toInt()) to longSide
        }
    }

    private fun newReader(w: Int, h: Int, handler: Handler): ImageReader {
        val rd = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        rd.setOnImageAvailableListener({ r ->
            val img = try { r.acquireLatestImage() } catch (e: Exception) { null } ?: return@setOnImageAvailableListener
            try {
                val now = SystemClock.uptimeMillis()
                if (paused || !active || source != "screen" || now - lastFrame < cfg.adaptiveRateMs) return@setOnImageAvailableListener
                lastFrame = now
                val iw = img.width
                val ih = img.height
                val plane = img.planes[0]
                val buf = plane.buffer
                val ps = plane.pixelStride
                val rs = plane.rowStride
                val px = IntArray(iw * ih)
                for (y in 0 until ih) {
                    for (x in 0 until iw) {
                        val o = y * rs + x * ps
                        px[y * iw + x] = Color.rgb(buf.get(o).toInt() and 0xFF, buf.get(o + 1).toInt() and 0xFF, buf.get(o + 2).toInt() and 0xFF)
                    }
                }
                analyzer.process(px, iw, ih)
            } catch (e: Throwable) {
            } finally {
                img.close()
            }
        }, handler)
        return rd
    }

    /** Bei Drehung: Aufnahme an neue Ausrichtung anpassen. */
    fun onConfigChanged() {
        val vd = display ?: return
        val h = capHandler ?: return
        val (w, hh) = captureSize()
        if (w == capW && hh == capH) return
        try {
            val nr = newReader(w, hh, h)
            vd.resize(w, hh, 40)
            vd.surface = nr.surface
            reader?.close()
            reader = nr
            capW = w; capH = hh
            analyzer.reset()
        } catch (e: Throwable) {
            CrashLog.write(ctx, "Aufnahme drehen", e)
        }
    }

    fun startCapture(resultCode: Int, data: Intent) {
        stopCapture()
        try {
            val mpm = ctx.getSystemService(MediaProjectionManager::class.java)
            val mp = mpm.getMediaProjection(resultCode, data) ?: return
            projection = mp
            val t = HandlerThread("screen-colors").also { it.start() }
            capThread = t
            val h = Handler(t.looper)
            capHandler = h
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    main.post {
                        CrashLog.note(ctx, "Bildschirmfreigabe beendet")
                        releaseCapture()
                        OverlayService.setCaptureFlag(ctx, false)
                        update(active, cfg)
                    }
                }
            }, h)
            val (w, hh) = captureSize()
            capW = w; capH = hh
            val rd = newReader(w, hh, h)
            reader = rd
            analyzer.reset()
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
        display = null; reader = null; capThread = null; projection = null; capHandler = null
    }

    fun stopCapture() {
        val mp = projection ?: return
        releaseCapture()
        try { mp.stop() } catch (e: Exception) {}
    }

    companion object {
        /** Darf die App laufende Musik sehen (Benachrichtigungszugriff)? */
        fun musicAccess(ctx: Context): Boolean {
            val flat = android.provider.Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
            return flat.contains(ctx.packageName + "/")
        }

        fun requestCapture(activity: Activity, requestCode: Int) {
            val mpm = activity.getSystemService(MediaProjectionManager::class.java)
            @Suppress("DEPRECATION")
            activity.startActivityForResult(mpm.createScreenCaptureIntent(), requestCode)
        }
    }
}

/** Nur nötig, damit die App sehen darf, welche Musik gerade läuft (für Cover-Farben). */
class MediaListener : android.service.notification.NotificationListenerService()

/**
 * Wertet ein kleines Bildschirmbild aus: Letterbox abschneiden, Farben/Ambilight bestimmen,
 * Anti-Flackern, Helligkeit. Ergebnis geht an [sink] (null = farblos → Ersatzfarbe).
 */
class FrameAnalyzer(
    private val cfgProvider: () -> GlowConfig,
    private val sink: (List<Int>?, FloatArray?) -> Unit,
    private val onBright: (Float) -> Unit,
) {
    private val cfg: GlowConfig get() = cfgProvider()

    fun reset() {
        accepted = null; pending = null; pendingCount = 0; ambientSmooth = null
    }

    /** Schwarze Balken (z. B. Video im Letterbox) abschneiden. */
    private fun autoCrop(px: IntArray, w: Int, h: Int): Triple<IntArray, Int, Int> {
        fun lum(c: Int) = (Color.red(c) * 3 + Color.green(c) * 6 + Color.blue(c)) / 10
        val rowOn = BooleanArray(h) { y -> var s = 0; for (x in 0 until w) s += lum(px[y * w + x]); s / w > 10 }
        val colOn = BooleanArray(w) { x -> var s = 0; for (y in 0 until h) s += lum(px[y * w + x]); s / h > 10 }
        val top = rowOn.indexOfFirst { it }
        val bottom = rowOn.indexOfLast { it }
        val left = colOn.indexOfFirst { it }
        val right = colOn.indexOfLast { it }
        if (top < 0 || left < 0) return Triple(px, w, h)
        val cw = right - left + 1
        val ch = bottom - top + 1
        // nur zuschneiden, wenn sinnvoll groß und wirklich Balken da sind
        if (cw < 8 || ch < 8 || cw * ch < w * h / 6 || (cw == w && ch == h)) return Triple(px, w, h)
        val out = IntArray(cw * ch)
        for (y in 0 until ch) System.arraycopy(px, (top + y) * w + left, out, y * cw, cw)
        return Triple(out, cw, ch)
    }

    // ---- Stabilisierung (Anti-Flackern)
    private var accepted: List<Int>? = null
    private var pending: List<Int>? = null
    private var pendingCount = 0
    private var ambientSmooth: IntArray? = null

    private fun dist(a: List<Int>, b: List<Int>): Float {
        if (a.isEmpty() || b.isEmpty()) return 999f
        fun one(x: List<Int>, y: List<Int>): Float = x.map { c ->
            y.minOf { d ->
                val dr = (Color.red(c) - Color.red(d)).toFloat()
                val dg = (Color.green(c) - Color.green(d)).toFloat()
                val db = (Color.blue(c) - Color.blue(d)).toFloat()
                kotlin.math.sqrt(dr * dr + dg * dg + db * db)
            }
        }.average().toFloat()
        return max(one(a, b), one(b, a))
    }

    private fun offerPalette(p: List<Int>?) {
        if (!cfg.adaptiveSteady) { sink(p, null); return }
        val cand = p ?: emptyList()
        val acc = accepted
        if (acc != null && (cand.isEmpty() == acc.isEmpty()) && (cand.isEmpty() || dist(cand, acc) < 30f)) return
        val pen = pending
        if (pen != null && (cand.isEmpty() == pen.isEmpty()) && (cand.isEmpty() || dist(cand, pen) < 30f)) pendingCount++
        else { pending = cand; pendingCount = 1 }
        if (pendingCount >= 2) {
            accepted = cand
            pending = null
            sink(p, null)
        }
    }

    private fun offerAmbient(cols: IntArray, pos: FloatArray) {
        val prev = ambientSmooth
        val out = if (cfg.adaptiveSteady && prev != null && prev.size == cols.size) {
            IntArray(cols.size) { EdgeGlowView.lerpColor(prev[it], cols[it], 0.45f) }
        } else cols
        if (cfg.adaptiveSteady && prev != null && prev.size == out.size) {
            var maxD = 0
            for (i in out.indices) {
                val d = abs(Color.red(out[i]) - Color.red(prev[i])) + abs(Color.green(out[i]) - Color.green(prev[i])) + abs(Color.blue(out[i]) - Color.blue(prev[i]))
                if (d > maxD) maxD = d
            }
            if (maxD < 24) return
        }
        ambientSmooth = out
        sink(out.toList(), pos)
    }

    fun process(raw: IntArray, rw: Int, rh: Int) {
        val (px, w, h) = autoCrop(raw, rw, rh)
        if (cfg.adaptiveAutoBright) {
            var sum = 0f
            var n = 0
            var i = 0
            while (i < px.size) {
                val c = px[i]
                sum += (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
                n++; i += 3
            }
            val lum = if (n > 0) sum / n else 0.5f
            val f = (1f - (lum - 0.2f) / 0.6f * 0.5f).coerceIn(0.5f, 1f)
            onBright(f)
        }
        if (cfg.adaptiveAmbient) {
            val amb = Palette.ambient(px, w, h, 16, cfg.adaptiveStyle, cfg.adaptiveDarkCut)
            if (amb != null) offerAmbient(amb.first, amb.second) else offerPalette(null)
        } else {
            offerPalette(Palette.extract(px, w, h, cfg.adaptiveCount, cfg.adaptiveStyle, cfg.adaptiveArea, cfg.adaptiveDarkCut))
        }
    }

}
