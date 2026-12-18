# EdgeGlow ✨

Dauerhafter, leuchtender Bildschirmrand für Android – im Stil von Siri (iOS 18) und Gemini.
Gebaut für das **Oppo Find X9 Pro** (ColorOS 16 / Android 16), läuft auf jedem Android 12+.

## Features
- Leuchtender Rand über **allen Apps**, Statusleiste, Navigationsleiste und Sperrbildschirm
- Passt sich automatisch an die **abgerundeten Display-Ecken** an
- Modi: **Einfarbig**, **Verlauf** (rotierend wie Siri), **RGB** (Regenbogen), **Farbwechsel**
- Looks: Siri, Gemini, RGB, Cyber, Feuer, Ozean, Aurora, Matrix, Weiß
- Eigene Farben (bis zu 6) mit Farbwähler (Farbton/Sättigung/Helligkeit + HEX)
- Liniendicke, Leuchtgröße, Leuchtstärke, Deckkraft, Eckenradius, Geschwindigkeit, Bildrate, Pulsieren
- Schnelleinstellungs-Kachel zum An/Aus
- Touches gehen komplett durch, Animation pausiert bei ausgeschaltetem Display (Akku)

## Installieren
1. Unter **Releases** die neueste `EdgeGlow.apk` am Handy herunterladen und installieren.
2. App öffnen → **Bedienungshilfen öffnen** → *Heruntergeladene Apps* → **EdgeGlow** einschalten.
3. Falls der Schalter ausgegraut ist: App-Info → ⋮ → **Eingeschränkte Einstellungen zulassen**, dann Schritt 2 wiederholen.
4. Für Dauerbetrieb auf ColorOS: Akku-Optimierung ausschalten und Hintergrundaktivität erlauben.

## Technik
- Kotlin, keine Fremdbibliotheken
- Overlay über einen `AccessibilityService` (`TYPE_ACCESSIBILITY_OVERLAY`) – liest **keine** Bildschirminhalte
- Leuchten per GPU-Weichzeichner (`RenderEffect`), Verläufe als rotierender `SweepGradient`
- Jeder Push auf `main` baut per GitHub Actions automatisch eine signierte APK und veröffentlicht sie als Release

---

# Aura 🌌 (Live-Hintergrund)

Zweite App im Repo (`wallpaper/`): fließende, leuchtende Farbwolken als Live-Hintergrund.
- Paletten: Tageszeit (automatisch), Siri, Ozean, Sunset, Lava, Mint, Galaxy, Mono
- Reagiert auf Akku (Laden = schneller & pulsierend), Lichtwelle bei Berührung, Parallax beim Wischen
- Liefert seine Farben an Material You
- Zeichnet nur, wenn sichtbar; Standbild-Modus, Bildrate einstellbar, Energiesparmodus

Installieren: `Aura.apk` aus den Releases → App öffnen → **Als Hintergrund festlegen**.
