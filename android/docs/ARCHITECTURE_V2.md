# Android Architecture (`android/` — `PROTOCOL v2`)

Zero in-app simulator. Single transport path (`OkHttpPlotterTransport`) works identically against real headless `ESP32-S3` or `simulator/` (`ws://<host>:8080/ws` + `/api/*`).

## Modules (4)
- `:core-protocol` -- `PROTOCOL_VERSION = 2` codecs (18 msg types), CRC-8, HMAC-SHA256, `.plt`/`.meta`, `CAL|` & `PLT1|` QR (pure JVM).
- `:core-engine` -- `AlgorithmRanker`, `IrSearchEngine`, `CameraCalibrationMath`, `CircuitSolverEngine`, 8 `<=1080px` CV plugins (cooperative cancellation), `DocumentVectorEngine`, `VectorPipeline` (pure JVM).
- `:core-transport` -- `OkHttpPlotterTransport`, Wi-Fi binder, mDNS `Auto-Connect`, TOFU pairing, `FrameTapLogger` redaction, disk-backed stream resume, `LiveInkTracker`, `PlotterSessionManager`.
- `:app` -- Atelier v3 M3 Compose UI, Koin `4.2.2` Classic DSL, type-safe Navigation, `Developer Mode` drawer toggle, `TakePicture` + `CameraX` calibration wizard, R8 release builds.

## Navigation
- **5-slot Bottom Bar:** `Studio` | `Live` | **`[Home]`** (center brass medallion) | `Library` | `Device`.
- **Side Drawer (`ModalNavigationDrawer`):** `Calibration & Config`, `Diagnostics & Wire` (shown when `Developer Mode` is ON), `Wi-Fi Provisioning`, `Connection Guide`, `System | Light | Dark` appearance switch, `Developer Mode` toggle.