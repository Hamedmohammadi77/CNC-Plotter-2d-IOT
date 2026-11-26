# CNC-Plotter-2d-IOT

> **3-Axis IoT Pen Plotter powered by ESP32-S3 + Android** â€” combining deterministic dual-core stepper control with mobile-side computer vision, generative vector art engines, and real-time binary WebSocket streaming.

![Hardware](https://img.shields.io/badge/MCU-ESP32--S3-E7352C?logo=espressif&logoColor=white)
![Firmware](https://img.shields.io/badge/Firmware-C%2B%2B%20%2F%20FreeRTOS-00599C?logo=cplusplus&logoColor=white)
![Mobile](https://img.shields.io/badge/App-Android%20%2F%20Kotlin%20%2F%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Actuators](https://img.shields.io/badge/Motors-3x%2028BYJ--48%20%2B%20ULN2003-2E7D32)

---

## System Architecture

The system follows a strict **Brain vs. Muscle** split:

```
â”Œâ”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”
â”‚                  ANDROID APP (THE BRAIN)                       â”‚
â”‚  â€¢ Generative Art & CV (TSP, Squiggle, FDoG, FMM, Hedcut, etc.)â”‚
â”‚  â€¢ Path Optimization (RDP, Bi-Arc, Anti-Smudge, Pressure Z)    â”‚
â”‚  â€¢ mDNS Discovery, QR/HMAC-SHA256 Pairing & Live Digital Twin  â”‚
â”‚  â€¢ Credit-Based Sliding-Window Binary WebSocket Streamer       â”‚
â””â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”¬â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”˜
                                â”‚ Binary Frames + 20 Hz Telemetry
                                â–¼
â”Œâ”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”
â”‚                 ESP32-S3 FIRMWARE (THE MUSCLE)                 â”‚
â”‚  â€¢ Core 0: Async WebSocket, ST7735 1.8" SPI HUD, 4x4 ADC Pad   â”‚
â”‚  â€¢ Core 1: Lock-Free 32-Slot Ring Buffer + 3D Bresenham Engine â”‚
â”‚  â€¢ Safety: Soft Limits, 500ms Idle Coil Sleep, Hard E-STOP     â”‚
â””â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”¬â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”˜
                                â”‚ 8-Step Half-Stepping
                                â–¼
â”Œâ”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”
â”‚                3-AXIS HARDWARE (THE EXECUTOR)                  â”‚
â”‚  â€¢ 3x 28BYJ-48 5V Geared Steppers + 3x ULN2003 Drivers         â”‚
â”‚  â€¢ Standard BIC Ballpoint Pen End-Effector                     â”‚
â””â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”˜
```

---

## Project Status & Repository Layout

```text
CNC-Plotter-2d-IOT/
â”œâ”€â”€ docs/                  # Master v2 architecture, protocol, hardware & math specs
â”‚   â”œâ”€â”€ 00_SYSTEM_INVARIANTS.md
â”‚   â”œâ”€â”€ 01_WIRE_PROTOCOL.proto.md
â”‚   â”œâ”€â”€ 02_HARDWARE_LIMITS_MAP.md
â”‚   â”œâ”€â”€ 03_ESP32_TASK_CONTRACT.md
â”‚   â”œâ”€â”€ 04_ANDROID_CORE_SPEC.md
â”‚   â”œâ”€â”€ 05_MATH_ALGORITHMS.md
â”‚   â””â”€â”€ 06_ADVANCED_ENGINES_AND_EXTENSIONS.md
â””â”€â”€ sketch_oct30a/         # v1 Working ESP32 standalone prototype (SoftAP Web Studio)
    â”œâ”€â”€ sketch_oct30a.ino
    â”œâ”€â”€ cnc_motion.h
    â””â”€â”€ webpage.h
```

### Current Prototype (`esp32/sketch_oct30a/`) â€” Working v1
* Standalone ESP32 SoftAP (`ESP32-CNC-Plotter`) hosting a browser-based control studio (`webpage.h`).
* **3 Built-in Modes:** Native Size-12 Stick Font writer, Image Outline Studio (Zhang-Suen thinning + RDP), and Freehand Drawing Pad.
* **Calibration Tools:** Manual XY jogging, Z-axis pen UP/DOWN nudging, work envelope limits, and NVS flash persistence.

### Next-Gen Roadmap (v2 â€” Specified in `docs/`)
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
