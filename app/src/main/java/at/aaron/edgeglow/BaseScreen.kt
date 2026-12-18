package at.aaron.edgeglow

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/** Grundgerüst für alle Modul-Seiten: schwarzer Hintergrund, Kopfzeile mit Zurück, Bausteine. */
abstract class BaseScreen : Activity() {

    protected lateinit var scroll: ScrollView
    protected lateinit var content: LinearLayout
    private var insetTop = 0
    private var insetBottom = 0

    abstract val screenTitle: String
    open val screenSubtitle: String? = null

    /** Baut den Inhalt (nach dem Header). */
    abstract fun buildContent()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scroll = ScrollView(this).apply {
            setBackgroundColor(HubUi.BG)
            overScrollMode = View.OVER_SCROLL_NEVER
            isFillViewport = true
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
        rebuild()
    }

    private fun applyPadding() {
        scroll.setPadding(0, insetTop, 0, 0)
        scroll.clipToPadding = true
        content.setPadding(dp(16), dp(10), dp(16), insetBottom + dp(28))
    }

    fun rebuild() {
        val y = scroll.scrollY
        content.removeAllViews()
        applyPadding()
        content.addView(HubUi.header(this, screenTitle, screenSubtitle) { finish() })
        buildContent()
        scroll.post { scroll.scrollTo(0, y) }
    }

    // ------------------------------------------------------------ Bausteine

    fun dp(v: Int): Int = HubUi.dp(this, v)

    fun text(s: String, sizeSp: Float, color: Int = HubUi.TEXT, bold: Boolean = false): TextView =
        HubUi.text(this, s, sizeSp, color, bold)

    fun label(s: String): TextView = text(s, 13f, HubUi.DIM).apply { setPadding(0, dp(4), 0, dp(4)) }

    fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(16), dp(18), dp(16))
        background = GradientDrawable().apply {
            cornerRadius = dp(26).toFloat()
            setColor(HubUi.CARD)
        }
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    fun addCard(build: LinearLayout.() -> Unit): LinearLayout {
        val c = card()
        c.build()
        content.addView(c)
        return c
    }

    fun section(s: String): TextView = text(s, 14f, HubUi.DIM).apply { setPadding(0, 0, 0, dp(6)) }

    fun button(s: String, filled: Boolean = true, onClick: () -> Unit): TextView =
        text(s, 15f, if (filled) Color.BLACK else HubUi.TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                if (filled) setColor(HubUi.ACCENT) else {
                    setColor(Color.parseColor("#2C2C30"))
                }
            }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

    fun chip(s: String, selected: Boolean, onClick: () -> Unit): TextView =
        text(s, 14f, if (selected) Color.BLACK else HubUi.TEXT, bold = selected).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(if (selected) HubUi.ACCENT else Color.parseColor("#2C2C30"))
            }
            setOnClickListener { onClick() }
        }

    fun row(vararg views: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEachIndexed { i, v ->
            addView(v, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                if (i > 0) marginStart = dp(8)
            })
        }
    }

    fun seekBar(min: Int, max: Int, value: Int): SeekBar = SeekBar(this).apply {
        this.min = min
        this.max = max
        progress = value.coerceIn(min, max)
        progressTintList = ColorStateList.valueOf(HubUi.ACCENT)
        thumbTintList = ColorStateList.valueOf(Color.WHITE)
        progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#3A3A40"))
        setPadding(dp(8), dp(10), dp(8), dp(10))
    }

    fun sliderRow(title: String, min: Int, max: Int, value: Int, format: (Int) -> String, onChange: (Int) -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(text(title, 15f), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val valueText = text(format(value.coerceIn(min, max)), 14f, HubUi.ACCENT, bold = true)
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
    fun switchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(4))
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(title, 15f))
        if (sub != null) texts.addView(text(sub, 12f, HubUi.DIM))
        r.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sw = Switch(this).apply {
            isChecked = checked
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(Color.WHITE, Color.parseColor("#B0B0C0"))
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(HubUi.OK, Color.parseColor("#3A3A40"))
            )
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }
        r.addView(sw)
        r.setOnClickListener { sw.toggle() }
        return r
    }

    /** Zeile "Titel ........ Wert" für Infos. */
    fun infoRow(title: String, value: String, valueColor: Int = HubUi.TEXT): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(7), 0, dp(7))
        }
        r.addView(text(title, 14f, HubUi.DIM), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        r.addView(text(value, 14f, valueColor, bold = true))
        return r
    }
}
