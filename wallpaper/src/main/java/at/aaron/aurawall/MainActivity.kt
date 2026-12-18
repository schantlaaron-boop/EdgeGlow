package at.aaron.aurawall

import android.annotation.SuppressLint
import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Live-Vorschau des Hintergrunds in der App. */
class AuraPreviewView(ctx: Context) : View(ctx) {
    val renderer = AuraRenderer()

    override fun onDraw(canvas: Canvas) {
        val now = SystemClock.uptimeMillis()
        renderer.draw(canvas, width, height, now)
        if (isAttachedToWindow && (renderer.isAnimated() || renderer.hasActiveRipples(now))) {
            postInvalidateDelayed(33)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            renderer.addRipple(event.x, event.y, SystemClock.uptimeMillis())
            invalidate()
        }
        return true
    }
}

class MainActivity : Activity() {

    private lateinit var cfg: AuraConfig
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private var preview: AuraPreviewView? = null
    private var insetTop = 0
    private var insetBottom = 0

    private val bg = Color.parseColor("#07060D")
    private val cardBg = Color.parseColor("#14121C")
    private val cardStroke = Color.parseColor("#221F2E")
    private val textMain = Color.parseColor("#F2F2F7")
    private val textDim = Color.parseColor("#9A97AE")
    private val accent = Color.parseColor("#A98BFF")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = AuraConfig.load(this)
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
        setContentView(scroll)
        buildUi()
    }

    private fun applyPadding() {
        scroll.setPadding(0, insetTop, 0, 0)
        scroll.clipToPadding = true
        content.setPadding(dp(16), dp(12), dp(16), insetBottom + dp(28))
    }

    private fun buildUi() {
        val y = scroll.scrollY
        content.removeAllViews()
        applyPadding()
        content.addView(header())
        content.addView(previewBlock())
        content.addView(paletteCard())
        content.addView(lookCard())
        content.addView(behaviourCard())
        content.addView(text(
            "Tipp: Falls „Als Hintergrund festlegen“ nicht klappt: Einstellungen → Hintergrundbilder → Live-Hintergründe → Aura.",
            12f, textDim
        ).apply { setPadding(dp(6), dp(4), dp(6), 0) })
        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun update(rebuild: Boolean = false, block: AuraConfig.() -> AuraConfig) {
        cfg = cfg.block()
        cfg.save(this)
        preview?.renderer?.config = cfg
        preview?.invalidate()
        if (rebuild) buildUi()
    }

    // ------------------------------------------------------------ Bereiche

    private fun header(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6), dp(8), dp(6), dp(14))
        }
        val title = text("Aura", 34f, Color.WHITE, bold = true)
        val w = title.paint.measureText("Aura")
        title.paint.shader = LinearGradient(
            0f, 0f, w, 0f,
            intArrayOf(Color.parseColor("#FF4FD8"), Color.parseColor("#8E5CFF"), Color.parseColor("#3FA9FF")),
            null, Shader.TileMode.CLAMP
        )
        box.addView(title)
        box.addView(text("Live-Hintergrund mit fließenden Farben – reagiert auf Tageszeit, Akku und Berührung.", 14f, textDim))
        return box
    }

    private fun previewBlock(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, 0, dp(12))
        }
        val frame = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(30).toFloat()
                setStroke(dp(2), cardStroke)
            }
            clipToOutline = true
        }
        val pv = AuraPreviewView(this).apply { renderer.config = cfg }
        frame.addView(pv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        frame.addView(text("12:45", 34f, Color.parseColor("#E6FFFFFF"), bold = true).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, dp(48), 0, 0)
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        preview = pv
        box.addView(frame, LinearLayout.LayoutParams(dp(210), dp(456)))
        box.addView(text("Tippe in die Vorschau", 12f, textDim).apply { setPadding(0, dp(8), 0, dp(12)) })
        box.addView(button("Als Hintergrund festlegen", filled = true) { setAsWallpaper() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return box
    }

    private fun setAsWallpaper() {
        val component = ComponentName(this, AuraWallpaperService::class.java)
        try {
            startActivity(
                Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                    .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER))
                Toast.makeText(this, "Wähle „Aura“ aus der Liste", Toast.LENGTH_LONG).show()
            } catch (e2: Exception) {
                Toast.makeText(this, "Einstellungen → Hintergrundbilder → Live-Hintergründe → Aura", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun paletteCard(): View {
        val card = card()
        card.addView(sectionTitle("Farben"))
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val entries = listOf(Triple(Palettes.AUTO, "Tageszeit", Palettes.forHour(currentHour()))) +
            Palettes.selectable.map { Triple(it.id, it.name, it) }
        for ((id, name, pal) in entries) {
            val active = cfg.palette == id
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(8), dp(6), dp(4))
                setOnClickListener { update(rebuild = true) { copy(palette = id) } }
            }
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    gradientType = GradientDrawable.SWEEP_GRADIENT
                    colors = pal.colors + pal.colors[0]
                    setStroke(dp(if (active) 3 else 1), if (active) Color.WHITE else cardStroke)
                }
            }
            chip.addView(dot, LinearLayout.LayoutParams(dp(54), dp(54)))
            chip.addView(text(name, 12f, if (active) Color.WHITE else textDim, bold = active).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
            row.addView(chip)
        }
        hs.addView(row)
        card.addView(hs)
        if (cfg.palette == Palettes.AUTO) {
            card.addView(text("Morgens warm, tagsüber blau, abends Sonnenuntergang, nachts Galaxie.", 12f, textDim).apply {
                setPadding(dp(4), dp(8), 0, 0)
            })
        }
        return card
    }

    private fun currentHour(): Float {
        val c = java.util.Calendar.getInstance()
        return c.get(java.util.Calendar.HOUR_OF_DAY) + c.get(java.util.Calendar.MINUTE) / 60f
    }

    private val fpsSteps = intArrayOf(15, 24, 30, 60)

    private fun lookCard(): View {
        val card = card()
        card.addView(sectionTitle("Aussehen"))
        card.addView(sliderRow("Bewegung", 0, 100, cfg.speed, { if (it == 0) "Standbild" else "$it %" }) { v -> update { copy(speed = v) } })
        card.addView(sliderRow("Leuchtkraft", 10, 100, cfg.brightness, { "$it %" }) { v -> update { copy(brightness = v) } })
        card.addView(sliderRow("Abdunkeln (Icons)", 0, 80, cfg.dim, { "$it %" }) { v -> update { copy(dim = v) } })
        card.addView(sliderRow("Größe der Farbwolken", 50, 150, cfg.blobSize, { "$it %" }) { v -> update { copy(blobSize = v) } })
        val idx = fpsSteps.indexOfFirst { it >= cfg.fps }.let { if (it < 0) fpsSteps.size - 1 else it }
        card.addView(sliderRow("Bildrate", 0, fpsSteps.size - 1, idx, { "${fpsSteps[it]} fps" }) { v -> update { copy(fps = fpsSteps[v]) } })
        return card
    }

    private fun behaviourCard(): View {
        val card = card()
        card.addView(sectionTitle("Verhalten"))
        card.addView(switchRow("Reagiert auf Akku", "Beim Laden schneller & pulsierend, unter 15 % gedimmt", cfg.batteryReactive) { on ->
            update { copy(batteryReactive = on) }
        })
        card.addView(switchRow("Lichtwelle beim Tippen", "Auf dem Homescreen in eine freie Stelle tippen", cfg.touchRipples) { on ->
            update { copy(touchRipples = on) }
        })
        card.addView(switchRow("Parallax", "Farben bewegen sich beim Wischen zwischen Seiten", cfg.parallax) { on ->
            update { copy(parallax = on) }
        })
        card.addView(switchRow("Akku sparen", "Im Energiesparmodus nur 10 fps", cfg.eco) { on ->
            update { copy(eco = on) }
        })
        card.addView(text(
            "Akku: Gezeichnet wird nur, wenn der Hintergrund sichtbar ist. Mit „Bewegung“ auf Standbild braucht er praktisch nichts.",
            12f, textDim
        ).apply { setPadding(0, dp(10), 0, 0) })
        return card
    }

    // ------------------------------------------------------------ UI-Bausteine

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun text(s: String, sizeSp: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = s
            textSize = sizeSp
            setTextColor(color)
            if (bold) typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setLineSpacing(0f, 1.15f)
        }

    private fun sectionTitle(s: String): TextView = text(s.uppercase(), 12f, accent, bold = true).apply {
        letterSpacing = 0.12f
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(16))
        background = GradientDrawable().apply {
            cornerRadius = dp(24).toFloat()
            setColor(cardBg)
            setStroke(dp(1), cardStroke)
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun button(s: String, filled: Boolean, onClick: () -> Unit): TextView =
        text(s, 15f, if (filled) Color.BLACK else textMain, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                if (filled) setColor(accent) else {
                    setColor(Color.parseColor("#1F1C2A"))
                    setStroke(dp(1), accent)
                }
            }
            setOnClickListener { onClick() }
        }

    private fun seekBar(min: Int, max: Int, value: Int): SeekBar = SeekBar(this).apply {
        this.min = min
        this.max = max
        progress = value.coerceIn(min, max)
        progressTintList = ColorStateList.valueOf(accent)
        thumbTintList = ColorStateList.valueOf(Color.WHITE)
        progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#3A3748"))
        setPadding(dp(8), dp(10), dp(8), dp(10))
    }

    private fun sliderRow(title: String, min: Int, max: Int, value: Int, format: (Int) -> String, onChange: (Int) -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(text(title, 15f, textMain), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val valueText = text(format(value.coerceIn(min, max)), 14f, accent, bold = true)
        top.addView(valueText)
        box.addView(top)
        val sb = seekBar(min, max, value)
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
    private fun switchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(12), 0, dp(4))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(title, 15f, textMain))
        if (sub != null) texts.addView(text(sub, 12f, textDim))
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this).apply {
            isChecked = checked
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.WHITE, Color.parseColor("#B0B0C0"))
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(accent, Color.parseColor("#3A3748"))
            )
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        return row
    }
}
