# CNC-Plotter-2d-IOT

> **3-Axis IoT Pen Plotter powered by ESP32-S3 + Android** -- deterministic dual-core stepper control paired with mobile-side generative vector art engines and a frozen binary WebSocket API.

![Hardware](https://img.shields.io/badge/MCU-ESP32--S3-E7352C?logo=espressif&logoColor=white)
![Firmware](https://img.shields.io/badge/Firmware-C%2B%2B%20%2F%20FreeRTOS-00599C?logo=cplusplus&logoColor=white)
![Mobile](https://img.shields.io/badge/App-Android%20%2F%20Kotlin%20%2F%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Protocol](https://img.shields.io/badge/API-Binary%20v1.1%20Frozen-2E7D32)

---

## System Architecture

```mermaid
flowchart TB
    A["Android App (The Brain)<br/>Generative Art & CV | Path Optimization<br/>Wi-Fi Bound WS Client | Offline QR/HMAC | Live Digital Twin"]
    B["Shared Wire API (api/ -- Frozen v1.1)<br/>15 Binary Frame Types | CRC-8 | 20 Hz Telemetry | HTTP /api/*"]
    C["ESP32-S3 Firmware (The Muscle)<br/>Core 0: Async WS/HTTP, ST7735 HUD, 4x4 ADC Pad, LittleFS<br/>Core 1: Lock-Free 32-Slot Ring Buffer + 3D Bresenham + Backlash"]
    D["3-Axis Hardware (The Executor)<br/>3x 28BYJ-48 5V Steppers + 3x ULN2003 + BIC Ballpoint Pen"]

    A <--> B
    B <--> C
    C -->|"8-Step Half-Stepping"| D
```

---

## Monorepo Layout (Parallel-Dev Ready)

```text
CNC-Plotter-2d-IOT/
|-- api/                   # FROZEN v1.1 wire contract (shared boundary)
|   |-- PROTOCOL_SPEC.md
|   |-- include/plotter_protocol.h
|   \-- docs/01_WIRE_PROTOCOL.proto.md
|-- esp32/                 # Firmware & hardware root
|   |-- firmware/          # v2 Modular dual-core ESP32-S3 firmware (PlatformIO)
|   |-- sketch_oct30a/     # v1 Working standalone prototype (Arduino IDE)
|   \-- docs/              # Hardware pinout & RTOS task contracts
|-- android/               # Mobile app root (structure TBD)
|   \-- docs/              # App core spec, math & generative art engines
\-- docs/                  # Shared system invariants & parallel-dev guide
```

---

## Status

- [x] **Wire Protocol (`api/`):** Frozen v1.1 binary framing, 15 message types, offline challenge-response auth, `boot_id`, `axis_invert_mask`, Wi-Fi provisioning, `.plt` header, CRC-8 golden vectors.
- [x] **Firmware v2 (`esp32/firmware/`):** Modular dual-core PlatformIO firmware (Core 0 WS/HTTP/TFT/Keypad/LittleFS + Core 1 Bresenham/Backlash/Thermal Watchdog/Chiptune).
- [ ] **Android App (`android/`):** Next milestone (structure & implementation).

---

## Documentation Index

| Module | Documents |
| :--- | :--- |
| **Shared** | [`GIT_WORKFLOW.md`](GIT_WORKFLOW.md) &bull; [`docs/00_SYSTEM_INVARIANTS.md`](docs/00_SYSTEM_INVARIANTS.md) &bull; [`docs/PARALLEL_DEV_GUIDE.md`](docs/PARALLEL_DEV_GUIDE.md) |
| **API (Frozen)** | [`api/PROTOCOL_SPEC.md`](api/PROTOCOL_SPEC.md) &bull; [`api/include/plotter_protocol.h`](api/include/plotter_protocol.h) &bull; [`api/docs/01_WIRE_PROTOCOL.proto.md`](api/docs/01_WIRE_PROTOCOL.proto.md) |
| **ESP32** | [`esp32/README.md`](esp32/README.md) &bull; [`esp32/docs/02_HARDWARE_LIMITS_MAP.md`](esp32/docs/02_HARDWARE_LIMITS_MAP.md) &bull; [`esp32/docs/03_ESP32_TASK_CONTRACT.md`](esp32/docs/03_ESP32_TASK_CONTRACT.md) |
| **Android** | [`android/README.md`](android/README.md) &bull; [`android/docs/04_ANDROID_CORE_SPEC.md`](android/docs/04_ANDROID_CORE_SPEC.md) &bull; [`android/docs/05_MATH_ALGORITHMS.md`](android/docs/05_MATH_ALGORITHMS.md) &bull; [`android/docs/06_ADVANCED_ENGINES_AND_EXTENSIONS.md`](android/docs/06_ADVANCED_ENGINES_AND_EXTENSIONS.md) |