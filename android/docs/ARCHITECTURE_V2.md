# Android Architecture v2 (`android/`)

Zero in-app simulator. Single transport path (`OkHttpPlotterTransport`) works identically against real ESP32-S3 or `simulator/` (`ws://<host>:8080/ws` + `/api/*`).

## Modules (4)
- `:core-protocol` — frozen v1.1 codecs, CRC-8, HMAC, `.plt`, QR (pure JVM).
- `:core-engine` — plugin contracts (`PluginCategory`), generators, JTS filters, `VectorPipeline` (pure JVM).
- `:core-transport` — `OkHttpPlotterTransport`, Wi-Fi binder, mDNS, `LiveInkTracker`, `PlotterSessionManager`.
- `:app` — M3 Compose UI, Koin `4.2.2` Classic DSL, type-safe Navigation.

## Navigation
- **5-slot Bottom Bar:** `Studio` | `Live` | **`[Home]`** (center elevated) | `Library` | `Device`.
- **Side Drawer (`ModalNavigationDrawer`):** `Calibration & Config`, `Diagnostics & Wire`, `Wi-Fi Provisioning`, `Connection Guide`.
- **Slim TopAppBar:** Drawer menu + title + status dot + conditional `CLEAR` / `STOP`.

## Key Fixes vs MVP
1. Removed `:core-simulator` / `SimulatorLabPanel` / `VirtualStroke`; ink reconstructed client-side via `LiveInkTracker` from 20 Hz telemetry.
2. `WifiSetupViewModel` validates UTF-8 SSID (`<33B`) and password (`<65B`) before `putCString`.
3. `QrScannerDialog` re-checks `CAMERA` permission on `ON_RESUME` and uses `safeDrawingPadding()`.
4. `LibraryViewModel` compiles the active `StudioDraftHolder` (params + filters included).

## Adding Extensions
- **New art engine:** implement `VectorGeneratorPlugin` (`category = GENERATIVE | IMAGE_CV | TEXT`) and register in `DiagnosticPatternRegistry.generators`.
- **New screen/tool:** add folder under `ui/features/<name>/`, `@Serializable` route in `AppRoutes.kt`, register `viewModel {}` in `AppModules.kt`, add entry to `DrawerToolEntries`.