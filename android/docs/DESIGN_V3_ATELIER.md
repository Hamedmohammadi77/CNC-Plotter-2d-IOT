# Atelier v3 Design Spec (`android/`)

Status: Approved — Slice 0 & Slice 1 implemented on branch `android/m2-atelier`.

## Palette (Static Curated, Zero Material You Override)
- **Light (`C1` + Glassmorphism):** cotton-stone `#ECE8E1` backdrop w/ subtle grain + daylight/brass/verdigris glow, frosted alabaster glass cards `#FAF8F5`, white top-left bevel + `#C9C2B6` rim, recessed debossed wells, espresso-iron ink `#1B1613`, emerald-verdigris `#1B5E52`, brushed brass `#AE7E3A`, copper `#B86B2B`, oxblood stop `#932727`.
- **Dark (`C1` Smoked Sapphire Glass):** obsidian-gunmetal `#090B0E` backdrop w/ sweeping emerald-verdigris & champagne-brass volumetric glow, smoked frosted glass cards, white-to-brass specular rim, ivory ink `#F4F1EC`, patina teal `#4FBFA7`, lit brass `#D8A85C`, copper `#E0944D`, ruby stop `#E45850`.
- **Glass Stack:** `dev.chrisbanes.haze:haze:1.7.3` (API 31+ RenderEffect blur, translucent fallback on API 26–30), compatible w/ Compose BOM `2025.10.01` & Kotlin `2.3.20`. `AtelierBackdrop` is the single sibling `hazeSource` layer so scrolling cards never self-blur or lag.
- **Appearance Switch:** `System` / `Light` / `Dark` persisted in DataStore Preferences (`plotter_appearance_prefs`).

## Signature Chrome
- **TopBar:** Custom `StaggeredMenuIcon` (3 rounded brass bars, stepped lengths), status dot, conditional `CLEAR` / `STOP` pill.
- **Floating Dock (`CradledGlassDock`):** Cubic-Bezier convex arch cradling the circular brushed-brass `Home` medallion, continuous specular rim, patina-teal live dot on `Live`. Auto-hides when IME is visible.
- **Typography:** Clean sans hierarchy + `AtelierTheme.monoTabular` (`tnum`) for coordinate dials, queue meters, and diagnostics.

## Completed in Slice 0 + 1
- `.gitignore` (`test-artifacts-main/`, `simulator/.vite/`, `CNC-Plotter-2d-IOT_context.txt`), `android/core-protocol/bin/` untracked, clean `scripts/verify-all.ps1`, `simulator/src/web/styles.css` `.card { min-width: 0; }`.
- `Theme.kt`, `ThemePreferences.kt`, `AtelierPrimitives.kt`, `PlotterAtoms.kt`, `DigitalTwinCanvas.kt` (vellum/carbon bed + brass corner ticks), `PlotterAppShell.kt`, and all 9 screens restyled.
- `CalibrationScreen` converted to human `mm` / `steps/mm` / `us` / `ms` with expandable Advanced section exposing `zMinPos`, `zMaxPos`, `defaultZDelayUs`, `penSettleMs`, and `coilIdleTimeoutMs`.
- `DeviceScreen` adds `ESP32 SoftAP`, `Sim Hotspot` (`192.168.137.1`), and `Emulator` quick presets.

## Upcoming Slices
- **Slice 2:** `PickVisualMedia` grayscale `LuminanceImage`, `BedTransform`, `AntiSmudgeSortFilter`, `LiveInkTracker` throttling/batching, `StudioScreen` category tabs, **AM/FM Squiggle**, **Freehand Pad**.
- **Slice 3:** **TSP Single-Line**, **FDoG Contour**, **Text-to-Cursive**, local phone-side `filesDir/saved_designs/` thumbnail library, pan/zoom Digital Twin.