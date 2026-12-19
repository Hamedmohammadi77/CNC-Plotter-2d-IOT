# Android Application (`android/`)

4-module Kotlin/Compose client (`v1.0.0`) for `CNC-Plotter-2d-IOT` (frozen `api/` v1.1, zero cloud, zero in-app simulator).

## Modules
- `:core-protocol` — frozen v1.1 LE binary codec, CRC-8, HMAC-SHA256, `PLT1` QR, `.plt` (pure JVM).
- `:core-engine` — pure-JVM plugins: `Calibration`, Nyquist-safe `AM/FM Squiggle`, `TSP Single-Line (2-Opt)`, `FDoG Contour`, Phase 4 Lab (`FMM`, `Hedcut`, `String Art`, `Flow Field`, `Darkest Sketch`, `Anamorphic`, `Micro-Text`), `HersheyStrokeFont`, `LatexMathEngine`, `SvgVectorParser`, `DocumentVectorEngine` (Markdown/HTML/LaTeX/SVG circuit sheets), `BedTransform`, `AntiSmudgeSortFilter`, JTS `BedClip`, `RDP`.
- `:core-transport` — `OkHttpPlotterTransport`, Wi-Fi socket binder (bypasses VPN/cellular), mDNS, throttled `LiveInkTracker`, `PlotterSessionManager`.
- `:app` — Atelier v3 Light/Dark `C1` M3 Compose UI (`Haze 1.7.3`), Koin `4.2.2` Classic DSL, Circuit Doc Studio (`Edit | Rich Preview | Vector Plot`), file-backed `filesDir/saved_designs/` thumbnail library, pan/zoom `DigitalTwinCanvas`, offline CameraX + ZXing-C++ QR scanner.

## Verify
```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```