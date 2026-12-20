package at.aaron.edgeglow

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class EdgeGlowActivity : Activity() {

    private lateinit var cfg: GlowConfig
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private var preview: EdgeGlowView? = null
    private var insetTop = 0
    private var insetBottom = 0

    // ------------------------------------------------------------ Farben der Oberfläche
    private val bg = HubUi.BG
    private val cardBg = HubUi.CARD
    private val cardStroke = HubUi.CARD_STROKE
    private val textMain = Color.parseColor("#F2F2F7")
    private val textDim = Color.parseColor("#9A9AAE")
    private val accent = Color.parseColor("#B388FF")
    private val ok = Color.parseColor("#4CE38A")
    private val warn = Color.parseColor("#FFB547")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        cfg = GlowConfig.load(this)

        scroll = ScrollView(this).apply {
            setBackgroundColor(bg)
            isFillViewport = true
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
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        buildUi()
    }

    override fun onPause() {
        super.onPause()
        if (cfg.calibrate) update { copy(calibrate = false) }
    }

    override fun onResume() {
        super.onResume()
        cfg = GlowConfig.load(this)
        OverlayService.sync(this)
        buildUi()
    }

    private fun applyPadding() {
        // Statusleiste freihalten, damit nichts darunter durchscrollt
        scroll.setPadding(0, insetTop, 0, 0)
        scroll.clipToPadding = true
        content.setPadding(dp(16), dp(12), dp(16), insetBottom + dp(28))
    }

    // ------------------------------------------------------------ Aufbau

    private fun buildUi() {
        val y = scroll.scrollY
        content.removeAllViews()
        preview = null
        applyPadding()

        content.addView(header())
        content.addView(statusCard())
        CrashLog.read(this)?.let { content.addView(errorCard(it)) }
        content.addView(previewCard())
        content.addView(presetCard())
        content.addView(styleCard())
        content.addView(cornerCard())
        content.addView(shapeCard())
        content.addView(animationCard())
        content.addView(tipsCard())
        content.addView(text("Scharfers Hub • Bildschirmrand", 12f, textDim).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        })

        scroll.post { scroll.scrollTo(0, y) }
    }

    private fun header(): View = HubUi.header(this, "Bildschirmrand", "Leuchtender Rand wie bei Siri & Gemini") { finish() }

    private fun statusCard(): View {
        val card = card()
        card.addView(sectionTitle("Modus"))

        val engines = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(10))
        }
        for ((e, label) in listOf(Engine.OVERLAY to "Overlay (empfohlen)", Engine.A11Y to "Bedienungshilfe")) {
            val sel = cfg.engine == e
            engines.addView(text(label, 13f, if (sel) Color.BLACK else textMain, bold = sel).apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(10), dp(4), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(if (sel) accent else Color.parseColor("#1F1F2A"))
                }
                setOnClickListener { update(rebuild = true) { copy(engine = e) } }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(3); marginEnd = dp(3)
            })
        }
        card.addView(engines)

        if (cfg.engine == Engine.OVERLAY) {
            if (Settings.canDrawOverlays(this)) {
                card.addView(text("● Bereit", 16f, ok, bold = true))
                card.addView(text(
                    "Der Rand liegt über allen Apps und startet nach einem Neustart automatisch. Eine kleine Benachrichtigung hält ihn am Leben.",
                    13f, textDim
                ).apply { setPadding(0, dp(4), 0, dp(4)) })
                card.addView(switchRow("Rand anzeigen", null, cfg.enabled) { on -> update { copy(enabled = on) } })
            } else {
                card.addView(text("● Eine Berechtigung fehlt", 16f, warn, bold = true))
                card.addView(text(
                    "Erlaube EdgeGlow „Über anderen Apps anzeigen“. Dafür ist keine Bedienungshilfe nötig, Play Protect blockiert das nicht.",
                    13f, textDim
                ).apply { setPadding(0, dp(4), 0, dp(12)) })
                card.addView(button("Über anderen Apps anzeigen erlauben", filled = true) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                })
            }
        } else {
            if (GlowService.isRunning) {
                card.addView(text("● Dienst aktiv", 16f, ok, bold = true))
                card.addView(text("Der Rand liegt auch über Sperrbildschirm und Statusleiste.", 13f, textDim).apply {
                    setPadding(0, dp(4), 0, dp(4))
                })
                card.addView(switchRow("Rand anzeigen", null, cfg.enabled) { on -> update { copy(enabled = on) } })
            } else {
                card.addView(text("● Dienst ist aus", 16f, warn, bold = true))
                card.addView(text(
                    "Liegt auch über Sperrbildschirm & Statusleiste, wird aber auf manchen ColorOS-Geräten automatisch wieder abgeschaltet. Dann nimm den Overlay-Modus.",
                    13f, textDim
                ).apply { setPadding(0, dp(4), 0, dp(12)) })
                card.addView(button("Bedienungshilfen öffnen", filled = true) {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                })
                card.addView(text("Ausgegraut? App-Info → ⋮ → „Eingeschränkte Einstellungen zulassen“.", 13f, textDim).apply {
                    setPadding(0, dp(10), 0, dp(10))
                })
                card.addView(button("App-Info öffnen", filled = false) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                })
            }
        }
        return card
    }

    private fun errorCard(log: String): View {
        val card = card()
        card.addView(text("⚠ Protokoll", 16f, warn, bold = true))
        card.addView(text("Mach einen Screenshot davon oder tippe auf Kopieren und schick es dem Entwickler.", 13f, textDim).apply {
            setPadding(0, dp(4), 0, dp(8))
        })
        card.addView(text(log.take(2500), 11f, textMain).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor("#0E0E14"))
            }
        })
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        row.addView(button("Kopieren", filled = true) {
            val cm = getSystemService(android.content.ClipboardManager::class.java)
            cm?.setPrimaryClip(android.content.ClipData.newPlainText("EdgeGlow Fehler", log))
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6) })
        row.addView(button("Löschen", filled = false) {
            CrashLog.clear(this)
            buildUi()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(6) })
        card.addView(row)
        return card
    }

    private fun previewCard(): View {
        val card = card()
        card.addView(sectionTitle("Vorschau"))
        val frame = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.BLACK)
                cornerRadius = dp(26).toFloat()
            }
            clipToOutline = true
        }
        val pv = EdgeGlowView(this)
        frame.addView(pv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        frame.addView(text("12:45", 28f, Color.parseColor("#55FFFFFF"), bold = true).apply {
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        card.addView(frame, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(170)).apply {
            topMargin = dp(10)
        })
        preview = pv
        refreshPreview()
        return card
    }

    private fun refreshPreview() {
        preview?.applyConfig(cfg.copy(enabled = true, cornerHalfDp = 52, cornerBottomHalfDp = -2, edgeOffsetHalfDp = 0, calibrate = false))
    }

    private fun presetCard(): View {
        val card = card()
        card.addView(sectionTitle("Looks"))
        val hs = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (p in Presets.all) {
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(8), dp(6), dp(4))
                setOnClickListener {
                    update(rebuild = true) { copy(mode = p.mode, colors = p.colors, breathe = p.breathe, enabled = true) }
                }
            }
            val active = cfg.mode == p.mode && cfg.colors == p.colors
            val dot = View(this).apply {
                background = presetDrawable(p).apply {
                    setStroke(dp(if (active) 3 else 1), if (active) Color.WHITE else cardStroke)
                }
            }
            chip.addView(dot, LinearLayout.LayoutParams(dp(54), dp(54)))
            chip.addView(text(p.name, 12f, if (active) Color.WHITE else textDim, bold = active).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(6), 0, 0)
            })
            row.addView(chip)
        }
        hs.addView(row)
        card.addView(hs)
        return card
    }

    private fun presetDrawable(p: Preset): GradientDrawable {
        val cols = if (p.mode == GlowMode.RAINBOW) {
            IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) }
        } else (p.colors + p.colors.first()).toIntArray()
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (cols.size >= 2) {
                gradientType = GradientDrawable.SWEEP_GRADIENT
                colors = cols
            } else setColor(cols[0])
        }
    }

    private fun styleCard(): View {
        val card = card()
        card.addView(sectionTitle("Effekt"))

        for (rowModes in GlowMode.entries.chunked(3)) {
            val modes = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(6), 0, 0)
            }
            for (m in rowModes) {
                val sel = m == cfg.mode
                val b = text(if (m == GlowMode.ADAPTIVE) "✨ " + m.label else m.label, 13f, if (sel) Color.BLACK else textMain, bold = sel).apply {
                    gravity = Gravity.CENTER
                    setPadding(dp(4), dp(10), dp(4), dp(10))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat()
                        setColor(if (sel) accent else Color.parseColor("#1F1F2A"))
                    }
                    setOnClickListener { update(rebuild = true) { copy(mode = m) } }
                }
                modes.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(3); marginEnd = dp(3)
                })
            }
            repeat(3 - rowModes.size) {
                modes.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
            }
            card.addView(modes)
        }

        card.addView(text(
            when (cfg.mode) {
                GlowMode.SOLID -> "Eine Farbe rundherum."
                GlowMode.GRADIENT -> "Deine Farben fließen um den Rand – wie bei Siri."
                GlowMode.RAINBOW -> "Volles RGB-Spektrum, das sich dreht. Farben unten werden ignoriert."
                GlowMode.CYCLE -> "Der ganze Rand wechselt nacheinander durch deine Farben (eine Farbe = Regenbogen-Wechsel)."
                GlowMode.ADAPTIVE -> "Der Rand nimmt automatisch die Farben von dem, was du gerade siehst – mit weichem Übergang."
            }, 12f, textDim
        ).apply { setPadding(dp(4), dp(6), dp(4), dp(10)) })

        if (cfg.mode == GlowMode.ADAPTIVE) {
            adaptiveSection(card)
            return card
        }

        card.addView(sectionTitle("Farben"))
        val swatches = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(4))
        }
        cfg.colors.forEachIndexed { i, c ->
            val sw = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(dp(2), Color.parseColor("#33FFFFFF"))
                }
                setOnClickListener { showColorPicker(i) }
            }
            swatches.addView(sw, LinearLayout.LayoutParams(dp(42), dp(42)).apply { marginEnd = dp(10) })
        }
        if (cfg.colors.size < 6) {
            val add = text("+", 22f, textMain).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#1F1F2A"))
                    setStroke(dp(1), cardStroke)
                }
                setOnClickListener { showColorPicker(-1) }
            }
            swatches.addView(add, LinearLayout.LayoutParams(dp(42), dp(42)))
        }
        card.addView(swatches)
        card.addView(text("Tippen zum Ändern • bis zu 6 Farben", 12f, textDim).apply { setPadding(dp(2), dp(4), 0, 0) })
        return card
    }

    private fun fmtHalf(half: Int): String = String.format(java.util.Locale.GERMANY, "%.1f dp", half / 2f)

    private fun cornerCard(): View {
        val card = card()
        card.addView(sectionTitle("Ecken & Form"))
        val detected = display?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius ?: 0
        val detectedHalf = (detected / resources.displayMetrics.density * 2f).toInt()
        card.addView(text(
            if (detected > 0) "Vom System gemeldet: ${fmtHalf(detectedHalf)} (kann bei Oppo abweichen)" else "Das System meldet keinen Eckenradius.",
            12f, textDim
        ).apply { setPadding(0, dp(6), 0, 0) })

        card.addView(switchRow("Kalibrieren", "Dünne weiße Linie zum exakten Anpassen", cfg.calibrate) { on ->
            update { copy(calibrate = on) }
        })
        card.addView(text(
            "Tipp: Kalibrieren einschalten, Overlay muss aktiv sein. Dann Radius und Glättung ändern, bis die weiße Linie überall genau am Displayrand liegt.",
            12f, textDim
        ).apply { setPadding(0, dp(2), 0, dp(4)) })

        // Fortschritt 0 = Auto, sonst halbe dp + 1
        val topProg = if (cfg.cornerHalfDp < 0) 0 else cfg.cornerHalfDp + 1
        card.addView(sliderRow(if (cfg.cornerBottomHalfDp == -2) "Eckenradius" else "Eckenradius oben", 0, 260, topProg,
            { if (it == 0) "Auto" else fmtHalf(it - 1) }) { v ->
            update { copy(cornerHalfDp = v - 1) }
        })

        val separate = cfg.cornerBottomHalfDp != -2
        card.addView(switchRow("Unten anderer Radius", null, separate) { on ->
            val start = if (cfg.cornerHalfDp >= 0) cfg.cornerHalfDp else detectedHalf.coerceAtLeast(0)
            update(rebuild = true) { copy(cornerBottomHalfDp = if (on) start else -2) }
        })
        if (separate) {
            card.addView(sliderRow("Eckenradius unten", 0, 259, cfg.cornerBottomHalfDp.coerceAtLeast(0),
                { fmtHalf(it) }) { v ->
                update { copy(cornerBottomHalfDp = v) }
            })
        }

        card.addView(sliderRow("Glättung (Squircle)", 0, 100, cfg.smoothing, { if (it == 0) "Kreis" else "$it %" }) { v ->
            update { copy(smoothing = v) }
        })
        card.addView(sliderRow("Abstand zum Rand", -20, 40, cfg.edgeOffsetHalfDp, { fmtHalf(it) }) { v ->
            update { copy(edgeOffsetHalfDp = v) }
        })
        card.addView(button("Form zurücksetzen", filled = false) {
            update(rebuild = true) { copy(cornerHalfDp = -1, cornerBottomHalfDp = -2, smoothing = 60, edgeOffsetHalfDp = 0) }
        }.apply {
            (layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(12)
        })
        return card
    }

    private val reqCapture = 77

    private val liveHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var liveRow: LinearLayout? = null
    private val liveTick = object : Runnable {
        override fun run() {
            val row = liveRow ?: return
            if (!row.isAttachedToWindow) return
            fillSwatches(row, OverlayService.currentColors(this@EdgeGlowActivity))
            liveHandler.postDelayed(this, 1000)
        }
    }

    private fun fillSwatches(row: LinearLayout, cols: List<Int>) {
        row.removeAllViews()
        if (cols.isEmpty()) {
            row.addView(text("Noch keine Farben erkannt – Rand muss an sein", 12f, textDim))
            return
        }
        val show = if (cols.size > 8) cols.filterIndexed { i, _ -> i % (cols.size / 8) == 0 } else cols
        for (c in show) {
            row.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c)
                    setStroke(dp(1), Color.parseColor("#33FFFFFF"))
                }
            }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(8) })
        }
    }

    private fun choiceRow(card: LinearLayout, title: String, options: List<Pair<String, String>>, current: String, onPick: (String) -> Unit) {
        card.addView(text(title, 15f, textMain).apply { setPadding(0, dp(14), 0, dp(6)) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((id, name) in options) {
            val sel = id == current
            row.addView(text(name, 13f, if (sel) Color.BLACK else textMain, bold = sel).apply {
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(9), dp(14), dp(9))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(if (sel) accent else Color.parseColor("#1F1F2A"))
                }
                setOnClickListener { onPick(id) }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        }
        card.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(row)
        })
    }

    private fun adaptiveSection(card: LinearLayout) {
        // --- Live-Anzeige
        card.addView(sectionTitle("Gerade erkannt"))
        val live = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(6))
        }
        card.addView(live)
        liveRow = live
        fillSwatches(live, OverlayService.currentColors(this))
        liveHandler.removeCallbacks(liveTick)
        liveHandler.postDelayed(liveTick, 1000)

        // --- Quelle
        card.addView(sectionTitle("Farbquelle").apply { setPadding(0, dp(14), 0, 0) })
        val chips = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(8), 0, dp(4))
        }
        for ((id, name) in listOf("app" to "Zur App", "a11y" to "Live (Bedienungshilfe)", "screen" to "Live (Freigabe)")) {
            val sel = cfg.adaptiveSource == id
            chips.addView(text(name, 13f, if (sel) Color.BLACK else textMain, bold = sel).apply {
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(10), dp(4), dp(10))
                background = GradientDrawable().apply {
                    cornerRadius = dp(14).toFloat()
                    setColor(if (sel) accent else Color.parseColor("#1F1F2A"))
                }
                setOnClickListener { update(rebuild = true) { copy(adaptiveSource = id) } }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(3); marginEnd = dp(3) })
        }
        card.addView(chips)

        val usage = Perms.usageAccess(this)
        if (cfg.adaptiveSource == "app") {
            card.addView(text(
                "Farben der offenen App (aus ihrem Icon), auf dem Homescreen vom Hintergrundbild. Keine Aufnahme, kaum Akku.",
                12f, textDim
            ).apply { setPadding(dp(4), dp(8), dp(4), dp(8)) })
            if (!usage) {
                card.addView(text("Braucht einmal den Nutzungsdatenzugriff. Bis dahin: Farben vom Hintergrundbild.", 12f, warn).apply {
                    setPadding(dp(4), 0, dp(4), dp(8))
                })
                card.addView(button("Nutzungsdatenzugriff erlauben", filled = true) {
                    startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                })
            }
        } else if (cfg.adaptiveSource == "a11y") {
            card.addView(text(
                "Die Bedienungshilfe macht selbst kleine Screenshots und liest daraus die Farben – ohne Bildschirmfreigabe, ohne Aufnahme-Symbol, ohne neues Bestätigen nach dem Neustart. Nichts wird gespeichert oder gesendet. Der Rand selbst bleibt im Overlay-Modus.",
                12f, textDim
            ).apply { setPadding(dp(4), dp(8), dp(4), dp(8)) })
            if (GlowService.isRunning) {
                card.addView(text("● Bedienungshilfe aktiv – liefert Farben", 13f, ok, bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
            } else {
                card.addView(text("Bedienungshilfe ist aus – bis dahin: Farben „Zur App“.", 12f, warn).apply { setPadding(dp(4), 0, dp(4), dp(6)) })
                card.addView(button("Bedienungshilfe einschalten", filled = true) {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                })
                card.addView(text(
                    "Dort: Heruntergeladene Apps → „Scharfers Hub – Bildschirmrand“ → an. Ausgegraut? App-Info → ⋮ → „Eingeschränkte Einstellungen zulassen“. Falls ColorOS sie wieder abschaltet, steht's im Protokoll.",
                    12f, textDim
                ).apply { setPadding(dp(4), dp(8), dp(4), 0) })
                card.addView(button("App-Info öffnen", filled = false) {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
                })
            }
        } else {
            card.addView(text(
                "Liest in winziger Auflösung mit, was gerade auf dem Bildschirm ist. Nichts wird gespeichert oder gesendet. Android zeigt dabei ein Aufnahme-Symbol; nach einem Neustart Freigabe neu bestätigen (bis dahin: „Zur App“).",
                12f, textDim
            ).apply { setPadding(dp(4), dp(8), dp(4), dp(8)) })
            if (OverlayService.isCapturing(this)) {
                card.addView(text("● Bildschirmfreigabe läuft", 13f, ok, bold = true).apply { setPadding(dp(4), 0, 0, dp(4)) })
                card.addView(button("Freigabe beenden", filled = false) {
                    update(rebuild = true) { copy(adaptiveSource = "app") }
                })
            } else {
                card.addView(button("Bildschirmfreigabe starten", filled = true) {
                    if (cfg.engine != Engine.OVERLAY) {
                        android.widget.Toast.makeText(this, "Geht nur im Overlay-Modus", android.widget.Toast.LENGTH_LONG).show()
                    } else {
                        AdaptiveColors.requestCapture(this, reqCapture)
                    }
                })
            }
        }
        if (cfg.adaptiveSource != "app") {
            card.addView(switchRow("Ambilight-Modus", "Jede Stelle des Rands nimmt die Farbe direkt daneben (keine Drehung)", cfg.adaptiveAmbient) { on ->
                update(rebuild = true) { copy(adaptiveAmbient = on) }
            })
            if (!cfg.adaptiveAmbient) {
                choiceRow(card, "Messbereich", listOf(
                    "full" to "Ganzer Bildschirm", "center" to "Mitte", "top" to "Oben", "bottom" to "Unten", "edges" to "Nahe am Rand"
                ), cfg.adaptiveArea) { v -> update(rebuild = true) { copy(adaptiveArea = v) } }
            }
            card.addView(sliderRow("Aktualisierung", 1, 12, (cfg.adaptiveRateMs / 250).coerceIn(1, 12), {
                val ms = it * 250
                if (ms < 1000) "alle $ms ms" else String.format(java.util.Locale.GERMANY, "alle %.1f s", ms / 1000f)
            }) { v -> update { copy(adaptiveRateMs = v * 250) } })
        }

        // --- Aussehen der Farben
        card.addView(sectionTitle("Farben").apply { setPadding(0, dp(16), 0, 0) })
        choiceRow(card, "Stil", listOf(
            "vivid" to "Kräftig", "natural" to "Natürlich", "pastel" to "Pastell", "neon" to "Neon", "contrast" to "Kontrast"
        ), cfg.adaptiveStyle) { v -> update(rebuild = true) { copy(adaptiveStyle = v) } }
        if (!(cfg.adaptiveSource != "app" && cfg.adaptiveAmbient)) {
            card.addView(sliderRow("Anzahl Farben", 1, 4, cfg.adaptiveCount, { if (it == 1) "1 Farbe" else "$it Farben" }) { v ->
                update { copy(adaptiveCount = v) }
            })
        }
        card.addView(sliderRow("Übergang", 1, 30, (cfg.adaptiveTransitionMs / 100).coerceIn(1, 30), {
            String.format(java.util.Locale.GERMANY, "%.1f s", it / 10f)
        }) { v -> update { copy(adaptiveTransitionMs = v * 100) } })
        card.addView(sliderRow("Dunkle Bereiche ignorieren", 0, 40, cfg.adaptiveDarkCut, { "unter $it %" }) { v ->
            update { copy(adaptiveDarkCut = v) }
        })
        choiceRow(card, "Bei grauem / farblosem Inhalt", listOf(
            "silver" to "Silber", "white" to "Weiß", "accent" to "Lila", "keep" to "Letzte Farbe behalten"
        ), cfg.adaptiveFallback) { v -> update(rebuild = true) { copy(adaptiveFallback = v) } }

        // --- Extras
        card.addView(sectionTitle("Extras").apply { setPadding(0, dp(16), 0, 0) })
        card.addView(switchRow("🎵 Musik-Cover-Farben", "Läuft Musik, nimmt der Rand die Farben vom Album-Cover", cfg.adaptiveMusic) { on ->
            update(rebuild = true) { copy(adaptiveMusic = on) }
        })
        if (cfg.adaptiveMusic && !AdaptiveColors.musicAccess(this)) {
            card.addView(text("Braucht den Benachrichtigungszugriff (nur um zu sehen, welche Musik läuft). Ausgegraut? App-Info → ⋮ → „Eingeschränkte Einstellungen zulassen“.", 12f, warn).apply {
                setPadding(dp(4), dp(4), dp(4), dp(4))
            })
            card.addView(button("Benachrichtigungszugriff erlauben", filled = true) {
                startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
        }
        if (cfg.adaptiveSource != "app") {
            card.addView(switchRow("☀️ Auto-Helligkeit", "Dunkler Bildschirm → kräftiger Rand, heller → dezenter", cfg.adaptiveAutoBright) { on ->
                update { copy(adaptiveAutoBright = on) }
            })
        }
        card.addView(switchRow("🧘 Anti-Flackern", "Wechselt nur bei deutlicher, kurz stabiler Änderung", cfg.adaptiveSteady) { on ->
            update { copy(adaptiveSteady = on) }
        })
        card.addView(switchRow("⚡ Aufblitzen bei Farbwechsel", "Kurzer Puls, wenn neue Farben kommen", cfg.adaptivePulse) { on ->
            update { copy(adaptivePulse = on) }
        })

        if (cfg.engine != Engine.OVERLAY) {
            card.addView(text("Hinweis: „Passend“ funktioniert im Overlay-Modus.", 12f, warn).apply { setPadding(dp(4), dp(8), 0, 0) })
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqCapture) {
            if (resultCode == RESULT_OK && data != null) {
                OverlayService.startCapture(this, resultCode, data)
                scroll.postDelayed({ buildUi() }, 800)
            } else {
                android.widget.Toast.makeText(this, "Freigabe abgelehnt – Rand nutzt „Zur App“", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun shapeCard(): View {
        val card = card()
        card.addView(sectionTitle("Aussehen"))
        card.addView(sliderRow("Liniendicke", 0, 30, cfg.thickness, { "$it dp" }) { v -> update { copy(thickness = v) } })
        card.addView(sliderRow("Leuchten – Größe", 0, 60, cfg.glowSize, { "$it dp" }) { v -> update { copy(glowSize = v) } })
        card.addView(sliderRow("Leuchten – Stärke", 0, 100, cfg.glowStrength, { "$it %" }) { v -> update { copy(glowStrength = v) } })
        card.addView(sliderRow("Deckkraft", 5, 100, cfg.opacity, { "$it %" }) { v -> update { copy(opacity = v) } })
        return card
    }

    private val fpsSteps = intArrayOf(30, 60, 90, 120)

    private fun animationCard(): View {
        val card = card()
        card.addView(sectionTitle("Animation"))
        card.addView(sliderRow("Geschwindigkeit", 0, 100, cfg.speed, { if (it == 0) "Stillstand" else "$it %" }) { v ->
            update { copy(speed = v) }
        })
        val fpsIndex = fpsSteps.indexOfFirst { it >= cfg.fps }.let { if (it < 0) fpsSteps.size - 1 else it }
        card.addView(sliderRow("Bildrate", 0, fpsSteps.size - 1, fpsIndex, { "${fpsSteps[it]} fps" }) { v ->
            update { copy(fps = fpsSteps[v]) }
        })
        card.addView(switchRow("Pulsieren", "Rand atmet langsam ein und aus", cfg.breathe) { on ->
            update { copy(breathe = on) }
        })
        card.addView(switchRow("Im Querformat ausblenden", "Bei Videos & Spielen kein Rand", cfg.hideLandscape) { on ->
            update { copy(hideLandscape = on) }
        })
        card.addView(switchRow("Akku sparen", "Max. 30 fps • Animation stoppt im Energiesparmodus", cfg.eco) { on ->
            update { copy(eco = on) }
        })
        card.addView(text(
            "Am sparsamsten: Modus „Einfarbig“ oder Geschwindigkeit 0 – dann wird der Rand nur einmal gezeichnet und braucht praktisch keinen Akku.",
            12f, textDim
        ).apply { setPadding(0, dp(8), 0, 0) })
        return card
    }

    private fun tipsCard(): View {
        val card = card()
        card.addView(sectionTitle("Dauerhaft auf ColorOS"))
        card.addView(text("ColorOS beendet Hintergrund-Apps sehr aggressiv. Hak alles ab, dann bleibt der Rand:", 13f, textDim).apply {
            setPadding(0, dp(6), 0, dp(6))
        })

        val notifOk = android.os.Build.VERSION.SDK_INT < 33 ||
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        card.addView(checkRow("Benachrichtigungen erlaubt", notifOk, "Erlauben") {
            startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))
        })

        val pm = getSystemService(PowerManager::class.java)
        val battOk = pm?.isIgnoringBatteryOptimizations(packageName) == true
        card.addView(checkRow("Akku-Optimierung aus", battOk, "Ausschalten") {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
            } catch (e: Exception) {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
        })

        card.addView(text(
            "Diese zwei kann Android nicht prüfen, bitte selbst machen:\n" +
                "• App-Info → Akkunutzung → „Automatischen Start erlauben“ und „Hintergrundaktivität erlauben“ einschalten\n" +
                "• In „Zuletzt verwendet“ die EdgeGlow-Karte nach unten ziehen bzw. ⋮ → „Sperren“ (Schloss), damit „Alle schließen“ sie nicht beendet",
            13f, textDim
        ).apply { setPadding(0, dp(12), 0, dp(12)) })
        card.addView(button("App-Info öffnen", filled = false) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        })
        return card
    }

    private fun checkRow(title: String, done: Boolean, action: String, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        row.addView(text(if (done) "✓  $title" else "✗  $title", 14f, if (done) ok else warn, bold = true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (!done) {
            row.addView(text(action, 13f, Color.BLACK, bold = true).apply {
                setPadding(dp(14), dp(8), dp(14), dp(8))
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(accent)
                }
                setOnClickListener { onClick() }
            })
        }
        return row
    }

    // ------------------------------------------------------------ Speichern

    private fun update(rebuild: Boolean = false, block: GlowConfig.() -> GlowConfig) {
        cfg = cfg.block()
        cfg.save(this)
        OverlayService.sync(this)
        if (rebuild) buildUi() else refreshPreview()
    }

    // ------------------------------------------------------------ Farbwähler

    private fun showColorPicker(index: Int) {
        val start = if (index >= 0) cfg.colors[index] else Color.parseColor("#FF4FD8")
        val hsv = FloatArray(3)
        Color.colorToHSV(start, hsv)
        var current = start
        var syncing = false

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(6))
        }
        val swatch = View(this)
        val swatchBg = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(start)
        }
        swatch.background = swatchBg
        root.addView(swatch, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(64)))

        val hex = EditText(this).apply {
            setText(GlowConfig.toHex(start))
            setTextColor(textMain)
            textSize = 18f
            typeface = Typeface.MONOSPACE
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(InputFilter.LengthFilter(7))
            gravity = Gravity.CENTER
            backgroundTintList = ColorStateList.valueOf(accent)
        }
        root.addView(hex, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })

        val hueBar = seekBar(0, 360, hsv[0].toInt())
        hueBar.progressDrawable = GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            IntArray(7) { Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f)) }
        ).apply { cornerRadius = dp(6).toFloat() }
        hueBar.progressTintList = null
        hueBar.progressBackgroundTintList = null
        hueBar.minHeight = dp(10)
        hueBar.maxHeight = dp(10)
        val satBar = seekBar(0, 100, (hsv[1] * 100).toInt())
        val valBar = seekBar(0, 100, (hsv[2] * 100).toInt())

        fun refreshSwatch() {
            swatchBg.setColor(current)
        }

        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser || syncing) return
                current = Color.HSVToColor(
                    floatArrayOf(hueBar.progress.toFloat(), satBar.progress / 100f, valBar.progress / 100f)
                )
                refreshSwatch()
                syncing = true
                hex.setText(GlowConfig.toHex(current))
                hex.setSelection(hex.text.length)
                syncing = false
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        hueBar.setOnSeekBarChangeListener(listener)
        satBar.setOnSeekBarChangeListener(listener)
        valBar.setOnSeekBarChangeListener(listener)

        hex.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (syncing) return
                var t = s?.toString()?.trim() ?: return
                if (!t.startsWith("#")) t = "#$t"
                if (t.length != 7) return
                val c = try {
                    Color.parseColor(t)
                } catch (e: IllegalArgumentException) {
                    return
                }
                current = c
                refreshSwatch()
                val h = FloatArray(3)
                Color.colorToHSV(c, h)
                syncing = true
                hueBar.progress = h[0].toInt()
                satBar.progress = (h[1] * 100).toInt()
                valBar.progress = (h[2] * 100).toInt()
                syncing = false
            }
        })

        root.addView(label("Farbton"))
        root.addView(hueBar)
        root.addView(label("Sättigung"))
        root.addView(satBar)
        root.addView(label("Helligkeit"))
        root.addView(valBar)

        // Schnellauswahl
        val quick = listOf(
            "#FF0000", "#FF6D00", "#FFD600", "#00E676", "#00E5FF", "#2979FF",
            "#651FFF", "#D500F9", "#FF4081", "#FFFFFF"
        )
        val quickRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, dp(6))
        }
        for (q in quick) {
            val qc = Color.parseColor(q)
            val v = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(qc)
                }
                setOnClickListener { hex.setText(q) }
            }
            quickRow.addView(v, LinearLayout.LayoutParams(0, dp(24), 1f).apply {
                marginStart = dp(3); marginEnd = dp(3)
            })
        }
        root.addView(quickRow)

        val builder = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(if (index >= 0) "Farbe ändern" else "Farbe hinzufügen")
            .setView(ScrollView(this).apply { addView(root) })
            .setPositiveButton("OK") { _, _ ->
                val list = cfg.colors.toMutableList()
                if (index >= 0) list[index] = current else list.add(current)
                update(rebuild = true) { copy(colors = list) }
            }
            .setNegativeButton("Abbrechen", null)
        if (index >= 0 && cfg.colors.size > 1) {
            builder.setNeutralButton("Löschen") { _, _ ->
                val list = cfg.colors.toMutableList()
                list.removeAt(index)
                update(rebuild = true) { copy(colors = list) }
            }
        }
        builder.show()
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

    private fun label(s: String): TextView = text(s, 13f, textDim).apply { setPadding(0, dp(12), 0, dp(4)) }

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
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                if (filled) setColor(accent) else {
                    setColor(Color.parseColor("#1F1F2A"))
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
        progressBackgroundTintList = ColorStateList.valueOf(Color.parseColor("#3A3A4A"))
        setPadding(dp(8), dp(10), dp(8), dp(10))
    }

    private fun sliderRow(
        title: String,
        min: Int,
        max: Int,
        value: Int,
        format: (Int) -> String,
        onChange: (Int) -> Unit,
    ): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, 0)
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(text(title, 15f, textMain), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val sb = seekBar(min, max, value)
        val valueText = text(format(value.coerceIn(min, max)), 14f, accent, bold = true).apply {
            gravity = Gravity.CENTER
            minWidth = dp(64)
        }
        fun step(delta: Int) {
            val nv = (sb.progress + delta).coerceIn(min, max)
            if (nv != sb.progress) {
                sb.progress = nv
                onChange(nv)
            }
        }
        top.addView(stepButton("−") { step(-1) })
        top.addView(valueText)
        top.addView(stepButton("+") { step(1) })
        box.addView(top)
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

    private fun stepButton(label: String, onClick: () -> Unit): View =
        text(label, 18f, textMain, bold = true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1F1F2A"))
            }
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            setOnClickListener { onClick() }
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
                intArrayOf(accent, Color.parseColor("#3A3A4A"))
            )
            setOnCheckedChangeListener { _, on -> onChange(on) }
        }
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        return row
    }
}
