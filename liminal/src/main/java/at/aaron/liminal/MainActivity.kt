package at.aaron.liminal

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var cfg: LiminalConfig
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var previewImage: ImageView
    private var insetTop = 0
    private var insetBottom = 0
    private var previewHour: Float? = null
    private var previewBitmap: Bitmap? = null

    private val worker = HandlerThread("preview").apply { start() }
    private val workerHandler = Handler(worker.looper)
    private val main = Handler(Looper.getMainLooper())
    private var renderToken = 0

    private val bg = Color.BLACK
    private val cardBg = Color.parseColor("#1C1C1E")
    private val textMain = Color.parseColor("#F2F2F7")
    private val textDim = Color.parseColor("#8E8E93")
    private val accent = Color.parseColor("#A98BFF")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = LiminalConfig.load(this)
        scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        scroll.setOnApplyWindowInsetsListener { _, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            insetTop = b.top
            insetBottom = b.bottom
            applyPadding()
            insets
        }
        previewImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
            background = GradientDrawable().apply {
                cornerRadius = dp(30).toFloat()
                setColor(Color.parseColor("#14141A"))
            }
        }
        setContentView(scroll)
        buildUi()
        renderPreview()
    }

    override fun onDestroy() {
        worker.quitSafely()
        super.onDestroy()
    }

    private fun applyPadding() {
        scroll.setPadding(0, insetTop, 0, 0)
        scroll.clipToPadding = true
        content.setPadding(dp(16), dp(10), dp(16), insetBottom + dp(28))
    }

    private fun update(block: LiminalConfig.() -> LiminalConfig) {
        cfg = cfg.block()
        cfg.save(this)
        buildUi()
        renderPreview()
    }

    private fun renderPreview() {
        val (scene, hour) = cfg.resolve(previewHour ?: LiminalConfig.nowHour())
        val token = ++renderToken
        val dm = resources.displayMetrics
        // Vorschau im Seitenverhältnis des Displays, halbe Auflösung reicht
        val w = dp(230)
        val h = (w * dm.heightPixels.toFloat() / dm.widthPixels).toInt()
        val c = cfg
        workerHandler.removeCallbacksAndMessages(null)
        workerHandler.post {
            val bmp = try {
                LiminalRenderer.render(applicationContext, scene, hour, w, h, 1)
            } catch (e: Throwable) {
                null
            }
            main.post {
                if (bmp == null && token == renderToken) {
                    Toast.makeText(this, "Render-Fehler: ${LiminalRenderer.lastError}", Toast.LENGTH_LONG).show()
                }
                if (token != renderToken || bmp == null || isDestroyed) {
                    bmp?.recycle()
                    return@post
                }
                previewImage.setImageBitmap(bmp)
                previewBitmap?.recycle()
                previewBitmap = bmp
            }
        }
    }

    private fun buildUi() {
        val y = scroll.scrollY
        content.removeAllViews()
        applyPadding()

        content.addView(text("Liminal", 30f, textMain, bold = true).apply { setPadding(dp(2), dp(6), 0, 0) })
        content.addView(text("Leere, unwirkliche Orte in 3D. Tagsüber Grashalle, abends Lichterdecke, nachts Nachtrasen.", 14f, textDim).apply {
            setPadding(dp(2), dp(2), 0, dp(16))
        })

        // Vorschau
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        (previewImage.parent as? ViewGroup)?.removeView(previewImage)
        val dm = resources.displayMetrics
        val pw = dp(230)
        box.addView(previewImage, LinearLayout.LayoutParams(pw, (pw * dm.heightPixels.toFloat() / dm.widthPixels).toInt()))
        content.addView(box)

        if (cfg.scene == LiminalConfig.AUTO) {
            val shown = previewHour ?: LiminalConfig.nowHour()
            content.addView(sliderRow("Tag durchspielen (nur Vorschau)", 0, 95, (shown * 4).toInt(), {
                val hh = it / 4
                val mm = (it % 4) * 15
                String.format("%02d:%02d", hh, mm)
            }) { v ->
                previewHour = v / 4f
                renderPreview()
            })
        }

        content.addView(button("Als Hintergrund festlegen") { setAsWallpaper() }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(16); bottomMargin = dp(18) })

        // Szenen
        val card = card()
        card.addView(text("Szene", 15f, textDim))
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(4))
        }
        val options = LiminalConfig.SCENES
        for ((id, name) in options) {
            val sel = cfg.scene == id
            row.addView(text(name, 14f, if (sel) Color.BLACK else textMain, bold = sel).apply {
                setPadding(dp(16), dp(10), dp(16), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(18).toFloat()
                    setColor(if (sel) accent else Color.parseColor("#2C2C30"))
                }
                setOnClickListener {
                    previewHour = null
                    update { copy(scene = id) }
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = dp(8)
            })
        }
        hs.addView(row)
        card.addView(hs)
        content.addView(card)

        val card2 = card()
        card2.addView(switchRow("Höchste Schärfe (4× Kantenglättung)", cfg.highQuality) { on -> update { copy(highQuality = on) } })
        card2.addView(text(
            "Die Szene wird von der Grafikkarte einmal in voller Auflösung berechnet und dann als Standbild gezeigt. Neu berechnet wird nur alle 10 Minuten, praktisch kein Akkuverbrauch.",
            12f, textDim
        ).apply { setPadding(0, dp(10), 0, 0) })
        content.addView(card2)

        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun setAsWallpaper() {
        try {
            startActivity(
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, LiminalWallpaperService::class.java))
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
                Toast.makeText(this, "Wähle „Liminal“ aus der Liste", Toast.LENGTH_LONG).show()
            } catch (e2: Exception) {
                Toast.makeText(this, "Einstellungen → Hintergrundbilder → Live-Hintergründe → Liminal", Toast.LENGTH_LONG).show()
            }
        }
    }

    // ------------------------------------------------------------ UI-Bausteine

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun text(s: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = s
            textSize = sizeSp
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(0f, 1.1f)
        }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(16))
        background = GradientDrawable().apply {
            cornerRadius = dp(26).toFloat()
            setColor(cardBg)
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun button(s: String, onClick: () -> Unit): TextView =
        text(s, 16f, Color.BLACK, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(22).toFloat()
                setColor(accent)
            }
            setOnClickListener { onClick() }
        }

    private fun sliderRow(title: String, min: Int, max: Int, value: Int, format: (Int) -> String, onChange: (Int) -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(14), dp(4), 0)
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(text(title, 14f, textDim), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val valueText = text(format(value.coerceIn(min, max)), 14f, accent, bold = true)
        top.addView(valueText)
        box.addView(top)
        val sb = SeekBar(this).apply {
            this.min = min
            this.max = max
            progress = value.coerceIn(min, max)
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#3A3A40"))
        }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                valueText.text = format(progress)
                if (fromUser) onChange(progress)
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })
        box.addView(sb)
        return box
    }

    @Suppress("UseSwitchCompatOrMaterialCode")
    private fun switchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        row.addView(text(title, 15f, textMain), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this).apply {
            isChecked = checked
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.WHITE, Color.parseColor("#B0B0C0"))
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(accent, Color.parseColor("#3A3A40"))
            )
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        return row
    }
}
