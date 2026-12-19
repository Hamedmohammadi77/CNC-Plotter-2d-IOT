# Atelier v3 Design Spec (`android/`)

Status: Slice 0 + 1 merged to `main` (`dc96946`, PR #6). Slice 2 active on `android/m2-studio-engines`.

## Palette (Static Curated, Zero Material You Override)
- **Light (`C1` + Glassmorphism):** cotton-stone `#ECE8E1` backdrop w/ grain + daylight/brass/verdigris glow, frosted alabaster cards `#FAF8F5`, white bevel + `#C9C2B6` rim, debossed wells, espresso-iron `#1B1613`, emerald-verdigris `#1B5E52`, brass `#AE7E3A`, copper `#B86B2B`, oxblood stop `#932727`.
- **Dark (`C1` Smoked Sapphire Glass):** obsidian-gunmetal `#090B0E` backdrop w/ emerald-verdigris & champagne-brass glow, smoked frosted glass cards, white-to-brass rim, ivory `#F4F1EC`, patina teal `#4FBFA7`, lit brass `#D8A85C`, copper `#E0944D`, ruby stop `#E45850`.
- **Glass Stack:** `dev.chrisbanes.haze:haze:1.7.3` (API 31+ blur, fallback on API 26–30), `noiseFactor = 0f`, full M3 container/surface tokens, opaque `ModalDrawerSheet`.
- **Simulator Parity:** React dashboard matches Dark `C1` / Light `C1` toggle (`localStorage`) + fixed `min-width: 0` grid columns.

## Completed in Slice 2
- Pure-JVM `:core-engine`: `LuminanceImage`, `ImageVectorPlugin`, `AmFmSquigglePlugin`, `AntiSmudgeSortFilter`, `BedTransform` + `PaperPreset`, `FreehandDocumentBuilder`, extended `VectorPipeline` + `DiagnosticPatternRegistry` (non-breaking).
- `:core-transport`: throttled/batched `LiveInkTracker` + `flush()` on non-streaming telemetry in `PlotterSessionManager`.
- `:app`: zero-perm `PickVisualMedia` `AndroidImageLuminanceLoader`, touch-safe `FreehandPad`, shared `StudioCompiler`, category tabs (`Photo | Draw | Text | Test`), `Placement & Paper` controls, `Anti-Smudge` filter, async `Dispatchers.Default` preview compile.
- Unit tests: `Slice2EngineTest`, `LiveInkTrackerTest`.

## Upcoming Slice 3
- **TSP Single-Line (2-Opt)**, **FDoG Contour**, **Text-to-Cursive** (Hershey/Bezier strokes).
- Local phone-side `filesDir/saved_designs/` thumbnail library (`Phone Saved | Plotter Flash` toggle in `Library`).
- Pan/zoom Digital Twin canvas.