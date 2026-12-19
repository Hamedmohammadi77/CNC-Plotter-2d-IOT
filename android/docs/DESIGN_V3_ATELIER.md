# Atelier v3 Design Spec (`android/`)

Status: Shipped on `main` through PR #10 (`v1.0.0`, `216a467`) + post-release cleanup branch (`chore/cleanup-and-bugfixes`).

## Palette & Brand Identity (Static Curated, Zero Material You Override)
- **Light (`C1` + Glassmorphism):** `#ECE8E1` cotton-stone backdrop, frosted alabaster `#FAF8F5`, espresso-iron `#1B1613`, emerald-verdigris `#1B5E52`, brass `#AE7E3A`, copper `#B86B2B`, oxblood `#932727`.
- **Dark (`C1` Smoked Sapphire Glass):** `#090B0E` obsidian backdrop, smoked frosted glass, ivory `#F4F1EC`, patina teal `#4FBFA7`, lit brass `#D8A85C`, copper `#E0944D`, ruby `#E45850`.
- **Brand Mark (`brand/`):** Slotted brass drafting-rail gantry + split-tone toolhead carriage + glowing copper contact dot + 3-turn patina-teal Archimedean spiral (`logo-mark.svg`, `logo-loader.svg`, `logo-silkscreen.svg`, Android adaptive + monochrome icons, web favicon).
- **Window Background:** Matching `#ECE8E1` (day) / `#090B0E` (night) launch background to prevent launch flash.
- **Glass Stack:** `dev.chrisbanes.haze:haze:1.7.3`, `noiseFactor = 0f`, full M3 surface tokens, opaque `ModalDrawerSheet`.

## Shipped Milestones
- **Slice 0 + 1 (PR #6):** Atelier v3 theme, `CradledGlassDock`, human-unit calibration + Advanced Z/timing section, simulator Dark/Light `C1`.
- **Slice 2 (PR #7):** `LuminanceImage`, `AmFmSquigglePlugin`, `AntiSmudgeSortFilter`, `BedTransform` + `PaperPreset`, `FreehandPad`, throttled `LiveInkTracker`.
- **Slice 3 (PR #8):** Nyquist-safe `AmFmSquigglePlugin`, `TspSingleLinePlugin`, `FdogContourPlugin`, Phase 4 Lab (`FmmContour`, `Hedcut`, `StringArt`, `FlowField`, `DarkestTraceErase`, `Anamorphic`, `MicroText`), `HersheyStrokeFont` + `LatexMathEngine` + `SvgVectorParser` + `DocumentVectorEngine` + `CircuitTemplates`, `DocEditorPanel`, `SavedDesignsStore` (`filesDir/saved_designs/`), pan/zoom `DigitalTwinCanvas` w/ cached `Path`, EXIF fix, socket-race fix, off-Main compilation.
- **3D Twin & Release (PR #9–#10):** Interactive Three.js real-world simulator (`plotter3d/` + isolated `display/` ST7735 module, rotary Z pen arm, draggable HW-504 joystick, clickable 4x4 keypad), Atelier brand SVGs/adaptive icons, `simulator` CI, and `test-artifacts-main/verify-all.ps1`.
- **Cleanup Pass:** `SavedDesignsStore` grayscale `image.lum` persistence, shared `StudioDraftHolder` compile cache (eliminating duplicate `LiveViewModel` compiles), post-transform Phase 4 filters with `PluginParamsEditor` controls, CameraX unbind on dialog dispose, same-target reconnect recovery guard, `verify-all.ps1` release artifact preservation.