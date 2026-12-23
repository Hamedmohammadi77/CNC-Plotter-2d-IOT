<p align="center">
  <img src="brand/logo-mark.svg" alt="CNC-Plotter-2d-IOT logo" width="112" height="112" />
</p>

<h1 align="center">CNC-Plotter-2d-IOT</h1>

<p align="center">
  Offline-first 3-axis IoT CNC pen plotter (ESP32-S3, 4-module Kotlin/Compose Android app, and 5-page interactive 3D simulator) speaking binary <code>PROTOCOL_VERSION = 2</code> with automatic TOFU + HMAC-SHA256 pairing.
</p>

## Architecture

| Directory | Owner | Summary |
|---|---|---|
| `api/` | Shared (`v2`) | `PROTOCOL_SPEC.md` & `plotter_protocol.h` (18 LE msg types, CRC-8/SMBUS, TOFU + HMAC-SHA256, `MSG_DEBUG_TELEM`, `CAL_*`, `.meta` sidecar) |
| `esp32/` | Firmware | Headless `esp32-s3-core` (`ESP32-S3-N16R8` + 3x `28BYJ-48` + 3x `ULN2003` + `GPIO 38` RGB LED) & `esp32-s3-full` reference |
| `android/` | Mobile | `:core-protocol`, `:core-engine` (`AlgorithmRanker`, `IrSearchEngine`, `CameraCalibrationMath`, `CircuitSolverEngine`, `<=1080px`), `:core-transport` (TOFU, Keystore, disk-queue resume), `:app` (`Developer Mode` drawer toggle, `CameraX` `CAL|` wizard, `TakePicture`) |
| `simulator/` | Sim + Labs | Dual-port Node/TS `v2` server (`:8080`/`:8081` hardened) + 5-page showcase (`3D Twin`, `Pipeline Story`, `Security Lab`, `IR Lab`, `Circuits Lab`) |
| `docs/` | Shared | `HARDWARE_REALITY_VS_FUTURE.md`, `SECURITY_THREAT_MODEL_AND_FUTURE.md`, `LECTURE_DEMO_PLAYBOOK.md`, `PARALLEL_DEV_GUIDE.md` |
| `test-artifacts-main/` | Verification | Tracked `verify-all.ps1` end-to-end verifier (v2 TOFU + API + Sim + Android Release) |

## Quick Start

### Android App
```powershell
cd android
.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease
```

### Windows 3D Simulator & 5-Page Showcase
```powershell
simulator\start.bat
```
Open `http://localhost:5173`.

## Verify All
```powershell
.\test-artifacts-main\verify-all.ps1
```