# CNC-Plotter-2d-IOT

> **3-Axis IoT Pen Plotter powered by ESP32-S3 + Android** -- deterministic dual-core stepper control paired with mobile-side generative vector art engines, a frozen binary WebSocket API, and a Windows ESP32-S3 simulator/monitor.

![Hardware](https://img.shields.io/badge/MCU-ESP32--S3-E7352C?logo=espressif&logoColor=white)
![Firmware](https://img.shields.io/badge/Firmware-C%2B%2B%20%2F%20FreeRTOS-00599C?logo=cplusplus&logoColor=white)
![Mobile](https://img.shields.io/badge/App-Android%20%2F%20Kotlin%20%2F%20Compose-7F52FF?logo=kotlin&logoColor=white)
![Simulator](https://img.shields.io/badge/Sim-Node%20%2B%20React%20%2F%20TS-3178C6?logo=typescript&logoColor=white)
![Protocol](https://img.shields.io/badge/API-Binary%20v1.1%20Frozen-2E7D32)

---

## System Architecture

```mermaid
flowchart TB
    A["Android App (The Brain)<br/>Studio & Filters | Live Digital Twin<br/>Wi-Fi Bound WS Client | Offline QR/HMAC"]
    B["Shared Wire API (api/ -- Frozen v1.1)<br/>15 Binary Frame Types | CRC-8 | 20 Hz Telemetry | HTTP /api/*"]
    C["ESP32-S3 Firmware (esp32/firmware/)<br/>Core 0: WS/HTTP, ST7735, Keypad, LittleFS<br/>Core 1: 32-Slot Ring Buffer + Bresenham + Backlash"]
    S["Windows Simulator (simulator/)<br/>Same v1.1 Endpoint (:8080) + React Monitor (:5173)"]
    D["3-Axis Hardware<br/>3x 28BYJ-48 + 3x ULN2003 + BIC Pen"]

    A <--> B
    B <--> C
    B <--> S
    C -->|"8-Step Half-Stepping"| D
```

---

## Monorepo Layout

```text
CNC-Plotter-2d-IOT/
|-- api/          # FROZEN v1.1 wire contract (shared boundary)
|-- esp32/        # v2 Dual-core PlatformIO firmware + v1 Arduino fallback
|-- android/      # 4-module Kotlin/Compose app (:core-protocol, :core-engine, :core-transport, :app)
|-- simulator/    # All-TS Windows ESP32-S3 v1.1 endpoint (:8080) + React monitor (:5173)
\-- docs/         # Shared system invariants & parallel-dev guide
```

---

## Status

- [x] **Wire Protocol (`api/`):** Frozen v1.1 binary framing, 15 message types, HMAC auth, `boot_id`, `.plt`, QR v4, golden vectors.
- [x] **Firmware v2 (`esp32/firmware/`):** Dual-core PlatformIO firmware (`esp32-s3-core` / `esp32-s3-full`).
- [x] **Android UX v2 (`android/`):** 4-module app (zero in-app sim), drawer + 5-slot center-`Home` bar, `LiveInkTracker`, `VectorPipeline`.
- [x] **Windows Simulator (`simulator/`):** Dual-port TS ESP32-S3 v1.1 server + React/Vite live monitor.
- [ ] **Milestone 2:** Image/CV vectorization & generative art plugins (see [`android/docs/HANDOFF.md`](android/docs/HANDOFF.md)).

---

## Documentation Index

| Module | Documents |
| :--- | :--- |
| **Shared** | [`GIT_WORKFLOW.md`](GIT_WORKFLOW.md) &bull; [`docs/00_SYSTEM_INVARIANTS.md`](docs/00_SYSTEM_INVARIANTS.md) &bull; [`docs/PARALLEL_DEV_GUIDE.md`](docs/PARALLEL_DEV_GUIDE.md) |
| **API (Frozen)** | [`api/PROTOCOL_SPEC.md`](api/PROTOCOL_SPEC.md) &bull; [`api/include/plotter_protocol.h`](api/include/plotter_protocol.h) |
| **ESP32** | [`esp32/README.md`](esp32/README.md) &bull; [`esp32/docs/02_HARDWARE_LIMITS_MAP.md`](esp32/docs/02_HARDWARE_LIMITS_MAP.md) &bull; [`esp32/docs/03_ESP32_TASK_CONTRACT.md`](esp32/docs/03_ESP32_TASK_CONTRACT.md) |
| **Android** | [`android/README.md`](android/README.md) &bull; [`android/docs/ARCHITECTURE_V2.md`](android/docs/ARCHITECTURE_V2.md) &bull; [`android/docs/HANDOFF.md`](android/docs/HANDOFF.md) &bull; [`android/docs/05_MATH_ALGORITHMS.md`](android/docs/05_MATH_ALGORITHMS.md) &bull; [`android/docs/06_ADVANCED_ENGINES_AND_EXTENSIONS.md`](android/docs/06_ADVANCED_ENGINES_AND_EXTENSIONS.md) |
| **Simulator** | [`simulator/docs/ARCHITECTURE.md`](simulator/docs/ARCHITECTURE.md) &bull; [`simulator/docs/PHASE_PLAN.md`](simulator/docs/PHASE_PLAN.md) |