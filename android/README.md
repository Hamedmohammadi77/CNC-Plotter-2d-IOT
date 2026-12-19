# Android Application (`android/`)

4-module Kotlin/Compose client for `CNC-Plotter-2d-IOT` (frozen `api/` v1.1, zero in-app simulator).

## Modules
- `:core-protocol` — v1.1 binary codec, CRC-8, HMAC-SHA256, QR `PLT1`, `.plt` (pure JVM).
- `:core-engine` — plugin generators (`PluginCategory`), JTS filters, `VectorPipeline` (pure JVM).
- `:core-transport` — `OkHttpPlotterTransport`, Wi-Fi socket binder, mDNS, `LiveInkTracker`, `PlotterSessionManager`.
- `:app` — M3 Compose UI, Koin `4.2.2`, 5-slot bottom bar (center `Home`) + `ModalNavigationDrawer`.

## Docs
- [`docs/ARCHITECTURE_V2.md`](docs/ARCHITECTURE_V2.md) — module map, navigation, MVP fixes, extension guide.
- [`docs/05_MATH_ALGORITHMS.md`](docs/05_MATH_ALGORITHMS.md) — generative art & kinematics reference.
- [`docs/06_ADVANCED_ENGINES_AND_EXTENSIONS.md`](docs/06_ADVANCED_ENGINES_AND_EXTENSIONS.md) — Phase 4+ art engines.
- [`../api/PROTOCOL_SPEC.md`](../api/PROTOCOL_SPEC.md) — canonical frozen v1.1 wire contract.

## Verify
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```