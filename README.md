# CNC-Plotter-2d-IOT

> **3-Axis IoT Pen Plotter powered by ESP32-S3 + Android** — combining deterministic dual-core stepper control with mobile-side computer vision, generative vector art engines, and real-time binary WebSocket streaming.

![Hardware](https://img.shields.io/badge/MCU-ESP32--S3-E7352C?logo=espressif&logoColor=white)
![Firmware](https://img.shields.io/badge/Firmware-C%2B%2B%20%2F%20FreeRTOS-00599C?logo=cplusplus&logoColor=white)
![Mobile](https://img.shields.io/badge/App-Android%20%2F%20Kotlin%20%2F%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Actuators](https://img.shields.io/badge/Motors-3x%2028BYJ--48%20%2B%20ULN2003-2E7D32)

---

## System Architecture

The system follows a strict **Brain vs. Muscle** split:

```
┌────────────────────────────────────────────────────────────────┐
│                  ANDROID APP (THE BRAIN)                       │
│  • Generative Art & CV (TSP, Squiggle, FDoG, FMM, Hedcut, etc.)│
│  • Path Optimization (RDP, Bi-Arc, Anti-Smudge, Pressure Z)    │
│  • mDNS Discovery, QR/HMAC-SHA256 Pairing & Live Digital Twin  │
│  • Credit-Based Sliding-Window Binary WebSocket Streamer       │
└───────────────────────────────┬────────────────────────────────┘
                                │ Binary Frames + 20 Hz Telemetry
                                ▼
┌────────────────────────────────────────────────────────────────┐
│                 ESP32-S3 FIRMWARE (THE MUSCLE)                 │
│  • Core 0: Async WebSocket, ST7735 1.8" SPI HUD, 4x4 ADC Pad   │
│  • Core 1: Lock-Free 32-Slot Ring Buffer + 3D Bresenham Engine │
│  • Safety: Soft Limits, 500ms Idle Coil Sleep, Hard E-STOP     │
└───────────────────────────────┬────────────────────────────────┘
                                │ 8-Step Half-Stepping
                                ▼
┌────────────────────────────────────────────────────────────────┐
│                3-AXIS HARDWARE (THE EXECUTOR)                  │
│  • 3x 28BYJ-48 5V Geared Steppers + 3x ULN2003 Drivers         │
│  • Standard BIC Ballpoint Pen End-Effector                     │
└────────────────────────────────────────────────────────────────┘
```

---

## Project Status & Repository Layout

```text
CNC-Plotter-2d-IOT/
├── docs/                  # Master v2 architecture, protocol, hardware & math specs
│   ├── 00_SYSTEM_INVARIANTS.md
│   ├── 01_WIRE_PROTOCOL.proto.md
│   ├── 02_HARDWARE_LIMITS_MAP.md
│   ├── 03_ESP32_TASK_CONTRACT.md
│   ├── 04_ANDROID_CORE_SPEC.md
│   ├── 05_MATH_ALGORITHMS.md
│   └── 06_ADVANCED_ENGINES_AND_EXTENSIONS.md
└── sketch_oct30a/         # v1 Working ESP32 standalone prototype (SoftAP Web Studio)
    ├── sketch_oct30a.ino
    ├── cnc_motion.h
    └── webpage.h
```

### Current Prototype (`sketch_oct30a/`) — Working v1
* Standalone ESP32 SoftAP (`ESP32-CNC-Plotter`) hosting a browser-based control studio (`webpage.h`).
* **3 Built-in Modes:** Native Size-12 Stick Font writer, Image Outline Studio (Zhang-Suen thinning + RDP), and Freehand Drawing Pad.
* **Calibration Tools:** Manual XY jogging, Z-axis pen UP/DOWN nudging, work envelope limits, and NVS flash persistence.

### Next-Gen Roadmap (v2 — Specified in `docs/`)
- [ ] **Firmware v2 (PlatformIO / ESP32-S3):** Dual-core FreeRTOS architecture, 8-step half-stepping, lock-free 32-slot ring buffer, binary WebSocket server, 500 ms thermal coil watchdog, ST7735 HUD + QR pairing, analog keypad, LittleFS gallery, and stepper chiptunes.
- [ ] **Wire Protocol:** Fixed-point 16-byte packed binary framing with CRC-8 and 20 Hz real-time telemetry.
- [ ] **Android App (Kotlin / Jetpack Compose):** MVI architecture, mDNS auto-discovery, Digital Twin Canvas, credit-based flow control, lossless Wi-Fi disconnect recovery, and generative art pipeline.
- [ ] **Advanced Extensions:** ONNX on-device neural line extraction, CameraX/OpenCV AR paper alignment, and HMAC-SHA256 ephemeral pairing.

---

## Documentation Index

| Document | Scope |
| :--- | :--- |
| [`00_SYSTEM_INVARIANTS.md`](docs/00_SYSTEM_INVARIANTS.md) | System division of responsibilities, coordinate frame, state machine, safety invariants |
| [`01_WIRE_PROTOCOL.proto.md`](docs/01_WIRE_PROTOCOL.proto.md) | Protobuf schema & 16-byte packed binary WebSocket packet specification |
| [`02_HARDWARE_LIMITS_MAP.md`](docs/02_HARDWARE_LIMITS_MAP.md) | ESP32-S3 GPIO pinout, power topology, kinematics, analog keypad ADC map |
| [`03_ESP32_TASK_CONTRACT.md`](docs/03_ESP32_TASK_CONTRACT.md) | Dual-core FreeRTOS task split, SPSC ring buffer, 3D Bresenham & thermal watchdog |
| [`04_ANDROID_CORE_SPEC.md`](docs/04_ANDROID_CORE_SPEC.md) | Clean Architecture + MVI, mDNS discovery, sliding-window streamer & Digital Twin UI |
| [`05_MATH_ALGORITHMS.md`](docs/05_MATH_ALGORITHMS.md) | TSP single-line, AM/FM squiggle, FDoG, FMM contours, backlash, anti-smudge & RDP |
| [`06_ADVANCED_ENGINES_AND_EXTENSIONS.md`](docs/06_ADVANCED_ENGINES_AND_EXTENSIONS.md) | Hedcut, String Art, LIC, Anamorphic, ONNX, Bi-Arc, AR alignment, QR/HMAC & chiptunes |