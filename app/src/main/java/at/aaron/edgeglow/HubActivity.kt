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
    private val wallpaperStates = HashMap<String, InstallState>()
    private var receiverRegistered = false

    private val changedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refreshWallpaperStates()
    }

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
        if (!receiverRegistered) {
            val f = IntentFilter(InstallResultReceiver.ACTION_CHANGED)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(changedReceiver, f, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(changedReceiver, f)
            receiverRegistered = true
        }
        buildUi()
        refreshWallpaperStates()
    }

    override fun onPause() {
        super.onPause()
        if (receiverRegistered) {
            try {
                unregisterReceiver(changedReceiver)
            } catch (e: Exception) {
            }
            receiverRegistered = false
        }
    }

    private fun applyPadding() {
        scroll.setPadding(0, insetTop, 0, 0)
        scroll.clipToPadding = true
        content.setPadding(dp(16), dp(10), dp(16), insetBottom + dp(28))
    }

    private fun refreshWallpaperStates() {
        val ctx = applicationContext
        Thread {
            val result = WallpaperCatalog.all.associate { it.packageName to WallpaperInstaller.state(ctx, it) }
            runOnUiThread {
                wallpaperStates.clear()
                wallpaperStates.putAll(result)
                if (!isFinishing) buildUi()
            }
        }.start()
    }

    // ------------------------------------------------------------ Aufbau

    private fun buildUi() {
        val y = scroll.scrollY
        content.removeAllViews()
        applyPadding()

        content.addView(HubUi.header(this, "Scharfers Hub", "Deine Tools & Hintergründe", null))

        content.addView(HubUi.sectionLabel(this, "Funktionen"))
        val cfg = GlowConfig.load(this)
        val ready = GlowTileService.isReady(this)
        val borderStatus = when {
            !ready -> "Einrichten" to HubUi.WARN
            cfg.enabled -> "● An" to HubUi.OK
            else -> "Aus" to HubUi.DIM
        }
        val features = listOf(
            tile("Bildschirmrand", borderStatus.first, borderStatus.second, TileArt.Kind.BORDER) {
                startActivity(Intent(this, EdgeGlowActivity::class.java))
            },
            tile("Benachrichtigungs-Glow", "Bald", HubUi.DIM, TileArt.Kind.NOTIFY, dimmed = true) { soon() },
            tile("Dynamic Island", "Bald", HubUi.DIM, TileArt.Kind.ISLAND, dimmed = true) { soon() },
            tile("Lade-Animation", "Bald", HubUi.DIM, TileArt.Kind.CHARGE, dimmed = true) { soon() },
        )
        addGrid(features)

        content.addView(HubUi.sectionLabel(this, "Live-Hintergründe"))
        val walls = WallpaperCatalog.all.map { app ->
            val st = wallpaperStates[app.packageName]
            val (label, color) = when (st) {
                InstallState.INSTALLED -> "Installiert · Öffnen" to HubUi.OK
                InstallState.UPDATE -> "Update verfügbar" to HubUi.ACCENT
                InstallState.NOT_INSTALLED -> "Tippen zum Installieren" to HubUi.WARN
                null -> "…" to HubUi.DIM
            }
            tile(app.title, label, color, app.art) {
                when (wallpaperStates[app.packageName]) {
                    InstallState.INSTALLED -> WallpaperInstaller.open(this, app)
                    InstallState.UPDATE, InstallState.NOT_INSTALLED -> WallpaperInstaller.install(this, app)
                    null -> {}
                }
            }
        } + tile("Mehr kommen", "Bald", HubUi.DIM, TileArt.Kind.MORE, dimmed = true) { soon() }
        addGrid(walls)

        content.addView(HubUi.text(
            this,
            "Hintergründe werden direkt aus dem Hub installiert. Danach in der jeweiligen App „Als Hintergrund festlegen“ tippen.",
            12f, HubUi.DIM
        ).apply { setPadding(dp(4), dp(14), dp(4), 0) })

        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun soon() {
        Toast.makeText(this, "Kommt bald 👀", Toast.LENGTH_SHORT).show()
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
