# Android Architecture v2 (`android/`)

Zero in-app simulator. Single transport path (`OkHttpPlotterTransport`) works identically against real ESP32-S3 or `simulator/` (`ws://<host>:8080/ws` + `/api/*`).

## Modules (4)
- `:core-protocol` — frozen v1.1 codecs, CRC-8, HMAC, `.plt`, QR (pure JVM).
- `:core-engine` — plugin contracts (`PluginCategory`), calibration/art/circuit-doc engines, JTS filters, `VectorPipeline` (pure JVM).
- `:core-transport` — `OkHttpPlotterTransport`, Wi-Fi binder, mDNS, throttled `LiveInkTracker`, `PlotterSessionManager`.
- `:app` — Atelier v3 M3 Compose UI, Koin `4.2.2` Classic DSL, type-safe Navigation.

## Navigation
- **5-slot Bottom Bar:** `Studio` | `Live` | **`[Home]`** (center brass medallion) | `Library` | `Device`.
- **Side Drawer (`ModalNavigationDrawer`):** `Calibration & Config`, `Diagnostics & Wire`, `Wi-Fi Provisioning`, `Connection Guide`, `System | Light | Dark` appearance switch.
- **Slim TopAppBar:** Staggered brass menu + title + status dot + conditional `CLEAR` / `STOP`.

## Adding Extensions
- **New image engine:** implement `ImageVectorPlugin` (`category = IMAGE_CV`) and register in `DiagnosticPatternRegistry.imageGenerators` or `phase4Generators` (and keep `generators` / `filters` untouched for calibration/core parity).
- **New filter:** implement `VectorFilterPlugin` and register in `DiagnosticPatternRegistry.allFilters`.
- **New screen/tool:** add folder under `ui/features/<name>/`, `@Serializable` route in `AppRoutes.kt`, register `viewModel {}` in `AppModules.kt`, add entry to `DrawerToolEntries`.