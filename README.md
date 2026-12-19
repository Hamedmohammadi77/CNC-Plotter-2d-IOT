<p align="center">
  <img src="brand/logo-mark.svg" alt="CNC-Plotter-2d-IOT logo" width="112" height="112" />
</p>

<h1 align="center">CNC-Plotter-2d-IOT</h1>

<p align="center">
  Offline-first 3-axis IoT CNC pen plotter (ESP32-S3, 4-module Kotlin/Compose Android app, and interactive 3D Windows simulator) speaking frozen binary protocol <code>v1.1</code>.
</p>

## Architecture

| Directory | Owner | Summary |
|---|---|---|
| `api/` | Shared (**Frozen v1.1**) | `PROTOCOL_SPEC.md` & `plotter_protocol.h` (15 LE msg types, CRC-8/SMBUS, HMAC-SHA256, `.plt`, `PLT1` QR) |
| `android/` | Mobile (`@amir-hossein-khodaei`) | `:core-protocol`, `:core-engine`, `:core-transport`, `:app` (Atelier v3 Light/Dark `C1`, Haze glass, zero Hilt/KSP/cloud) |
| `simulator/` | Sim (`@amir-hossein-khodaei`) | Dual-port Node/TS v1.1 ESP32-S3 server (`:8080`/`:8081`) + React/Three.js 3D plotter twin (`:5173`) |
| `esp32/` | Firmware (`@Hamedmohammadi77`) | ESP32-S3 firmware (`28BYJ-48` + `ULN2003`, rotary Z pivot arm, `1.8"` ST7735 TFT) |
| `brand/` | Shared | Master SVG logo, animated plotter loader, and single-stroke PCB/paper silkscreen mark |
| `test-artifacts-main/` | Verification | Tracked `verify-all.ps1` end-to-end verifier (generated logs/screenshots stay gitignored) |

## Quick Start

### Android App (`v1.0.0`)
Download `cnc-plotter-android-v1.0.0-debug.apk` from **Releases**, or build from source:
```powershell
cd android
.\gradlew.bat testDebugUnitTest assembleDebug
```

### Windows 3D Simulator
```powershell
simulator\start.bat
```
Open `http://localhost:5173` (interactive 3D twin w/ draggable HW-504 joystick, clickable 4x4 keypad, isolated ST7735 display module, Dark/Light `C1`).

### Endpoints
| Target | Host | Port |
|---|---|---|
| Real ESP32-S3 SoftAP | `192.168.4.1` | `8080` |
| Phone via Windows Hotspot | `192.168.137.1` | `8080` |
| Android Emulator | `10.0.2.2` | `8080` |

## Verify All
```powershell
.\test-artifacts-main\verify-all.ps1
```