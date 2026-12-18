package at.aaron.edgeglow

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Startseite: Kachel-Übersicht aller Funktionen und Live-Hintergründe. */
class HubActivity : Activity() {

    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private var insetTop = 0
    private var insetBottom = 0
    private fun dp(v: Int) = HubUi.dp(this, v)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        scroll = ScrollView(this).apply {
            setBackgroundColor(HubUi.BG)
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
        // Rand-Dienst beim Öffnen des Hubs sicherstellen
        OverlayService.sync(this)
        buildUi()
    }

    override fun onResume() {
        super.onResume()
        buildUi()
    }

    private fun applyPadding() {
        scroll.setPadding(0, insetTop, 0, 0)
        scroll.clipToPadding = true
        content.setPadding(dp(16), dp(10), dp(16), insetBottom + dp(28))
    }

    // ------------------------------------------------------------ Aufbau

    private fun buildUi() {
        val y = scroll.scrollY
        content.removeAllViews()
        applyPadding()

        content.addView(HubUi.header(this, "Scharfers Hub", "Deine Tools", null))

        content.addView(HubUi.sectionLabel(this, "Funktionen"))
        val cfg = GlowConfig.load(this)
        val ready = GlowTileService.isReady(this)
        val borderStatus = when {
            !ready -> "Einrichten" to HubUi.WARN
            cfg.enabled -> "● An" to HubUi.OK
            else -> "Aus" to HubUi.DIM
        }
        addGrid(listOf(
            tile("Bildschirmrand", borderStatus.first, borderStatus.second, TileArt.Kind.BORDER) {
                startActivity(Intent(this, EdgeGlowActivity::class.java))
            }
        ))

        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun addGrid(tiles: List<View>) {
        tiles.chunked(2).forEach { pair ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, v ->
                row.addView(v, LinearLayout.LayoutParams(0, dp(150), 1f).apply {
                    if (i == 0) marginEnd = dp(7) else marginStart = dp(7)
                })
            }
            if (pair.size == 1) {
                row.addView(View(this), LinearLayout.LayoutParams(0, dp(150), 1f).apply { marginStart = dp(7) })
            }
            content.addView(row, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) })
        }
    }

    private fun tile(
        title: String,
        status: String,
        statusColor: Int,
        art: TileArt.Kind,
        dimmed: Boolean = false,
        onClick: () -> Unit,
    ): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(16), dp(16))
            background = GradientDrawable().apply {
                cornerRadius = dp(26).toFloat()
                setColor(HubUi.CARD)
            }
            setOnClickListener { onClick() }
            if (dimmed) alpha = 0.55f
        }
        card.addView(TileArt(this, art), LinearLayout.LayoutParams(dp(110), dp(66)))
        card.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
        card.addView(HubUi.text(this, title, 18f, HubUi.TEXT).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        card.addView(HubUi.text(this, status, 12f, statusColor).apply {
            setPadding(0, dp(2), 0, 0)
        })
        return card
    }

    @Suppress("unused")
    private fun spacer(): TextView = TextView(this).apply { gravity = Gravity.CENTER }
}
