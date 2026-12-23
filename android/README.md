# Android Application (`android/`)

4-module Kotlin/Compose client (`v2.0.0`) speaking `PROTOCOL_VERSION = 2` (TOFU + HMAC-SHA256, offline-first, zero cloud/OpenCV/ML Kit).

## Modules
- `:core-protocol` -- `v2` LE binary codec (18 msg types), CRC-8, HMAC-SHA256, `CAL|` & `PLT1|` QR parsers, `.plt`/`.meta`.
- `:core-engine` -- pure-JVM engines: `AlgorithmRanker` (8-engine IR ranking), `IrSearchEngine`, `CameraCalibrationMath` (handheld `CAL|` homography + stall probe), `CircuitSolverEngine` (`RC/RLC/Op-Amp/Thevenin`), `<=1080px` optimized CV plugins (`FMM`, `FDoG`, `TSP`, `AM/FM`, `Hedcut`, `StringArt`, `FlowField`, `DarkestSketch`), `DocumentVectorEngine` (with 9 new EE SVG symbols + paginated table wrapping).
- `:core-transport` -- `OkHttpPlotterTransport`, Wi-Fi socket binder, mDNS, `Auto-Connect`, TOFU + Keystore error surfacing, `FrameTapLogger` redaction, disk-backed stream queue resume, `MSG_DEBUG_TELEM`.
- `:app` -- Atelier v3 Light/Dark `C1` M3 Compose UI (`Haze 1.7.3`), Koin `4.2.2` Classic DSL, `TakePicture` + pinned preview + layered `Studio`/`Library`, `CameraX` `CAL|` wizard, `Developer Mode` drawer toggle, R8 release shrink.

## Verify
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```