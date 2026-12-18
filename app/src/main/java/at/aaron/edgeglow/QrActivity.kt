package at.aaron.edgeglow

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.provider.MediaStore
import android.text.InputType
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.math.abs
import kotlin.math.max

class QrActivity : BaseScreen() {
    companion object {
        private const val PICK = 41
    }

    override val screenTitle = "QR-Code"
    override val screenSubtitle = "Scannen & erstellen"

    private var tab = 0 // 0 Scannen, 1 Erstellen
    private var scanner: QrScanner? = null
    private var result: String? = null
    private var genMode = 0 // 0 Text/Link, 1 WLAN
    private var genText = ""
    private var wifiSsid = ""
    private var wifiPass = ""
    private var wifiType = "WPA"
    private var genBitmap: Bitmap? = null
    private var torch = false

    // ------------------------------------------------------------ Verlauf
    private fun history(): List<String> =
        getSharedPreferences("qr", MODE_PRIVATE).getString("history", "")!!
            .split("\u0001").filter { it.isNotEmpty() }

    private fun addHistory(t: String) {
        val list = (listOf(t) + history().filter { it != t }).take(20)
        getSharedPreferences("qr", MODE_PRIVATE).edit().putString("history", list.joinToString("\u0001")).apply()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            Thread {
                val text = try { decodeImage(uri) } catch (e: Exception) { null }
                runOnUiThread {
                    if (text != null) {
                        result = text; addHistory(text); tab = 0; rebuild()
                    } else {
                        Toast.makeText(this, "Kein QR-Code im Bild gefunden", Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
    }

    /** QR-Code aus einem Bild der Galerie lesen. */
    private fun decodeImage(uri: Uri): String? {
        val src = android.graphics.ImageDecoder.createSource(contentResolver, uri)
        val bmp = android.graphics.ImageDecoder.decodeBitmap(src) { dec, info, _ ->
            val big = max(info.size.width, info.size.height)
            if (big > 1600) {
                val f = 1600f / big
                dec.setTargetSize((info.size.width * f).toInt(), (info.size.height * f).toInt())
            }
            dec.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val lum = com.google.zxing.RGBLuminanceSource(w, h, px)
        val reader = MultiFormatReader().apply {
            setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
        }
        return try {
            reader.decodeWithState(BinaryBitmap(HybridBinarizer(lum))).text
        } catch (e: Exception) {
            reader.reset()
            try {
                reader.decodeWithState(BinaryBitmap(com.google.zxing.common.GlobalHistogramBinarizer(lum))).text
            } catch (e2: Exception) {
                null
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        super.onCreate(savedInstanceState)
    }

    override fun onPause() {
        scanner?.stop()
        scanner = null
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (tab == 0) rebuild()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        rebuild()
    }

    override fun buildContent() {
        scanner?.stop()
        scanner = null
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, dp(10)) }
        chips.addView(chip("📷 Scannen", tab == 0) { tab = 0; result = null; rebuild() },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
        chips.addView(chip("✏️ Erstellen", tab == 1) { tab = 1; rebuild() })
        content.addView(chips)
        if (tab == 0) buildScan() else buildCreate()
    }

    // ------------------------------------------------------------ Scannen

    private fun buildScan() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            addCard {
                addView(text("Kamera-Zugriff nötig", 16f, bold = true))
                addView(label("Zum Scannen braucht die App die Kamera. Bilder werden nirgends gespeichert."))
                addView(button("Kamera erlauben") { requestPermissions(arrayOf(Manifest.permission.CAMERA), 7) })
                addView(button("🖼 Stattdessen aus Galerie", filled = false) { pickImage() })
            }
            return
        }
        val r = result
        if (r != null) {
            showResult(r)
            return
        }
        val frame = FrameLayout(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(Color.BLACK) }
            clipToOutline = true
        }
        val tv = TextureView(this)
        frame.addView(tv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        // Zielrahmen
        val target = android.view.View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setStroke(dp(3), Color.WHITE); setColor(Color.TRANSPARENT) }
        }
        frame.addView(target, FrameLayout.LayoutParams(dp(220), dp(220), android.view.Gravity.CENTER))
        content.addView(frame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(460)))
        content.addView(label("Halte den QR-Code in den Rahmen.").apply { setPadding(dp(4), dp(10), 0, 0) })
        val s = QrScanner(this, tv) { text ->
            result = text
            addHistory(text)
            performHapticFeedbackSafe()
            rebuild()
        }
        scanner = s
        s.start()
        content.addView(row(
            button(if (torch) "🔦 Licht aus" else "🔦 Licht an", filled = false) {
                torch = !torch
                s.setTorch(torch)
                rebuild()
            },
            button("🖼 Aus Galerie", filled = false) { pickImage() }
        ))
        if (torch) s.setTorch(true)
        val h = history()
        if (h.isNotEmpty()) {
            addCard {
                addView(section("Verlauf"))
                for (item in h.take(8)) {
                    addView(text(item, 14f).apply {
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        setPadding(0, dp(9), 0, dp(9))
                        setOnClickListener { result = item; rebuild() }
                    })
                }
                addView(button("Verlauf löschen", filled = false) {
                    getSharedPreferences("qr", MODE_PRIVATE).edit().remove("history").apply(); rebuild()
                })
            }
        }
    }

    private fun performHapticFeedbackSafe() {
        try {
            scroll.performHapticFeedback(android.view.HapticFeedbackConstants.CONFIRM)
        } catch (e: Exception) {
        }
    }

    @Suppress("DEPRECATION")
    private fun pickImage() {
        val i = if (android.os.Build.VERSION.SDK_INT >= 33) Intent(MediaStore.ACTION_PICK_IMAGES)
        else Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
        try {
            startActivityForResult(i, PICK)
        } catch (e: Exception) {
            startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*"), PICK)
        }
    }

    private fun showResult(r: String) {
        val isUrl = r.startsWith("http://", true) || r.startsWith("https://", true)
        val wifi = if (r.startsWith("WIFI:", true)) parseWifi(r) else null
        addCard {
            addView(text("Gefunden ✓", 16f, HubUi.OK, bold = true))
            if (wifi != null) {
                addView(infoRow("WLAN", wifi.first))
                addView(infoRow("Passwort", wifi.second.ifEmpty { "–" }))
                addView(button("Passwort kopieren") { copy(wifi.second) })
                addView(button("WLAN-Einstellungen öffnen", filled = false) {
                    startActivity(Intent(android.provider.Settings.ACTION_WIFI_SETTINGS))
                })
            } else {
                addView(text(r, 15f).apply { setTextIsSelectable(true); setPadding(0, dp(8), 0, dp(8)) })
                if (isUrl) addView(button("Link öffnen") {
                    try {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r)))
                    } catch (e: Exception) {
                        Toast.makeText(this@QrActivity, "Kein Browser gefunden", Toast.LENGTH_SHORT).show()
                    }
                })
                addView(button("Kopieren", filled = !isUrl) { copy(r) })
                addView(button("Teilen", filled = false) {
                    startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r), "Teilen"))
                })
            }
            addView(button("Weiter scannen", filled = false) { result = null; rebuild() })
        }
    }

    private fun parseWifi(s: String): Pair<String, String> {
        fun field(k: String): String {
            val m = Regex("(?:^|;|:)$k:((?:\\\\.|[^;])*)").find(s.removePrefix("WIFI:"))
            return m?.groupValues?.get(1)?.replace(Regex("\\\\(.)"), "$1") ?: ""
        }
        return field("S") to field("P")
    }

    private fun copy(t: String) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("QR", t))
        Toast.makeText(this, "Kopiert", Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------ Erstellen

    private fun field(hint: String, value: String, password: Boolean = false, onChange: (String) -> Unit): EditText =
        EditText(this).apply {
            setText(value)
            this.hint = hint
            setHintTextColor(HubUi.DIM)
            setTextColor(HubUi.TEXT)
            inputType = if (password) InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            else InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            backgroundTintList = android.content.res.ColorStateList.valueOf(HubUi.ACCENT)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) { onChange(s?.toString() ?: "") }
            })
        }

    private fun buildCreate() {
        addCard {
            val chips = LinearLayout(this@QrActivity).apply { orientation = LinearLayout.HORIZONTAL }
            chips.addView(chip("Text / Link", genMode == 0) { genMode = 0; genBitmap = null; rebuild() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) })
            chips.addView(chip("WLAN", genMode == 1) { genMode = 1; genBitmap = null; rebuild() })
            addView(chips)
            if (genMode == 0) {
                addView(field("Text oder Link eingeben", genText) { genText = it })
            } else {
                addView(field("WLAN-Name (SSID)", wifiSsid) { wifiSsid = it })
                addView(field("Passwort", wifiPass, password = true) { wifiPass = it })
                val types = LinearLayout(this@QrActivity).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
                for (t in listOf("WPA", "WEP", "nopass")) {
                    types.addView(chip(if (t == "nopass") "Offen" else t, wifiType == t) { wifiType = t; rebuild() },
                        LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
                }
                addView(types)
            }
            addView(button("QR-Code erstellen") { generate() })
        }
        val bmp = genBitmap
        if (bmp != null) {
            addCard {
                val iv = ImageView(this@QrActivity).apply {
                    setImageBitmap(bmp)
                    background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(Color.WHITE) }
                    setPadding(dp(14), dp(14), dp(14), dp(14))
                }
                addView(iv, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(320)))
                addView(button("In Galerie speichern") { save(bmp) })
            }
        }
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:").replace("\"", "\\\"")

    private fun generate() {
        val data = if (genMode == 0) genText.trim() else {
            "WIFI:T:$wifiType;S:${esc(wifiSsid)};" + (if (wifiType != "nopass") "P:${esc(wifiPass)};" else "") + ";"
        }
        if (data.isEmpty() || (genMode == 1 && wifiSsid.isBlank())) {
            Toast.makeText(this, "Bitte zuerst etwas eingeben", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val size = 900
            val hints = mapOf(EncodeHintType.MARGIN to 1, EncodeHintType.CHARACTER_SET to "UTF-8")
            val m = QRCodeWriter().encode(data, BarcodeFormat.QR_CODE, size, size, hints)
            val px = IntArray(size * size)
            for (y in 0 until size) for (x in 0 until size) px[y * size + x] = if (m.get(x, y)) Color.BLACK else Color.WHITE
            genBitmap = Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888)
            rebuild()
        } catch (e: Exception) {
            Toast.makeText(this, "Fehler: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun save(bmp: Bitmap) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "QR_${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Scharfers Hub")
            }
            val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: throw IllegalStateException("Kein Speicherort")
            contentResolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            Toast.makeText(this, "In Galerie gespeichert ✓", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Speichern fehlgeschlagen: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}

/** Kamera-Vorschau (Camera2) + QR-Erkennung (ZXing) auf einem Hintergrund-Thread. */
class QrScanner(
    private val ctx: Context,
    private val texture: TextureView,
    private val onResult: (String) -> Unit,
) {
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var request: CaptureRequest.Builder? = null
    private var torchOn = false

    fun setTorch(on: Boolean) {
        torchOn = on
        val req = request ?: return
        val s = session ?: return
        try {
            req.set(CaptureRequest.FLASH_MODE, if (on) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
            s.setRepeatingRequest(req.build(), null, handler)
        } catch (e: Exception) {
        }
    }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var done = false
    @Volatile private var busy = false
    private val decoder = MultiFormatReader().apply {
        setHints(mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true))
    }

    fun start() {
        thread = HandlerThread("qr").also { it.start() }
        handler = Handler(thread!!.looper)
        if (texture.isAvailable) open() else {
            texture.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) = open()
                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) {}
                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = true
                override fun onSurfaceTextureUpdated(st: SurfaceTexture) {}
            }
        }
    }

    fun stop() {
        done = true
        try { session?.close() } catch (e: Exception) {}
        try { device?.close() } catch (e: Exception) {}
        try { reader?.close() } catch (e: Exception) {}
        session = null; device = null; reader = null
        thread?.quitSafely()
        thread = null
    }

    private fun pick(sizes: Array<Size>, maxW: Int, maxH: Int): Size {
        val ok = sizes.filter { it.width <= maxW && it.height <= maxH && abs(it.width.toFloat() / it.height - 16f / 9f) < 0.15f }
        return ok.maxByOrNull { it.width * it.height } ?: sizes.minByOrNull { abs(it.width - maxW) } ?: Size(1280, 720)
    }

    @SuppressLint("MissingPermission")
    private fun open() {
        if (done) return
        try {
            val cm = ctx.getSystemService(CameraManager::class.java)
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: cm.cameraIdList.first()
            val map = cm.getCameraCharacteristics(id).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)!!
            val preview = pick(map.getOutputSizes(SurfaceTexture::class.java), 1920, 1080)
            val analysis = pick(map.getOutputSizes(ImageFormat.YUV_420_888), 1280, 720)
            val rd = ImageReader.newInstance(analysis.width, analysis.height, ImageFormat.YUV_420_888, 2)
            reader = rd
            rd.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    if (!busy && !done) {
                        busy = true
                        val plane = img.planes[0]
                        val w = img.width
                        val h = img.height
                        val stride = plane.rowStride
                        val buf = plane.buffer
                        val data = ByteArray(w * h)
                        for (row in 0 until h) {
                            buf.position(row * stride)
                            buf.get(data, row * w, w)
                        }
                        val src = PlanarYUVLuminanceSource(data, w, h, 0, 0, w, h, false)
                        try {
                            val res = decoder.decodeWithState(BinaryBitmap(HybridBinarizer(src)))
                            if (!done) {
                                done = true
                                main.post { onResult(res.text) }
                            }
                        } catch (e: Exception) {
                        } finally {
                            decoder.reset()
                        }
                        busy = false
                    }
                } finally {
                    img.close()
                }
            }, handler)

            cm.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(cam: CameraDevice) {
                    if (done) { cam.close(); return }
                    device = cam
                    startSession(cam, preview, rd)
                }

                override fun onDisconnected(cam: CameraDevice) { cam.close() }
                override fun onError(cam: CameraDevice, error: Int) { cam.close() }
            }, handler)
        } catch (e: Exception) {
            main.post { Toast.makeText(ctx, "Kamera-Fehler: ${e.message}", Toast.LENGTH_LONG).show() }
        }
    }

    @Suppress("DEPRECATION")
    private fun startSession(cam: CameraDevice, preview: Size, rd: ImageReader) {
        val st = texture.surfaceTexture ?: return
        st.setDefaultBufferSize(preview.width, preview.height)
        main.post { fitPreview(preview) }
        val surface = Surface(st)
        val req = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
            addTarget(surface)
            addTarget(rd.surface)
            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE)
            if (torchOn) set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
        }
        request = req
        cam.createCaptureSession(listOf(surface, rd.surface), object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) {
                if (done) { s.close(); return }
                session = s
                try {
                    s.setRepeatingRequest(req.build(), null, handler)
                } catch (e: Exception) {
                }
            }

            override fun onConfigureFailed(s: CameraCaptureSession) {
                main.post { Toast.makeText(ctx, "Kamera konnte nicht starten", Toast.LENGTH_LONG).show() }
            }
        }, handler)
    }

    /** Vorschau im Hochformat ohne Verzerrung (Center-Crop). */
    private fun fitPreview(preview: Size) {
        val vw = texture.width.toFloat()
        val vh = texture.height.toFloat()
        if (vw <= 0 || vh <= 0) return
        // Im Hochformat ist das Kamerabild um 90° gedreht → Breite/Höhe tauschen
        val bw = preview.height.toFloat()
        val bh = preview.width.toFloat()
        val scale = max(vw / bw, vh / bh)
        val m = Matrix()
        m.setScale(bw * scale / vw, bh * scale / vh, vw / 2, vh / 2)
        texture.setTransform(m)
    }
}
