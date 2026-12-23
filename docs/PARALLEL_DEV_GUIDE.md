# Parallel Development Guide (`android/` & `esp32/`)

This project is organized across locked `PROTOCOL v2` contracts (`api/PROTOCOL_SPEC.md` + `api/include/plotter_protocol.h`).

## 1. Directory Ownership & Contract Boundary

| Directory | Scope | Rule |
|---|---|---|
| `api/` | `PROTOCOL_VERSION = 2` | Single source of truth (18 msg types, `static_assert`s, golden vectors). Update all layers in lockstep. |
| `esp32/` | `esp32-s3-core` (headless real HW) & `esp32-s3-full` (reference) | Both profiles must compile via PlatformIO (`pio run`). |
| `android/` | `:core-protocol`, `:core-engine`, `:core-transport`, `:app` | Pure JVM core libraries, Koin Classic DSL, offline-first, zero cloud/OpenCV/ML Kit. |
| `simulator/` | Virtual ESP32-S3 (`:8080`/`:8081`) + 5-page React/Three.js UI (`:5173`) | Primary Android debugger + showcase. |
| `docs/` | Specs, threat model, hardware reality, lecture demo playbook | Kept aligned with code. |

## 2. Shared Integration Invariants (`PROTOCOL v2`)
- **Breaking v2:** No `v1.1` backward compatibility; fail fast on version mismatch (`ERR_VERSION_MISMATCH`).
- **TOFU Pairing:** Unpaired ESP32 generates random 128-bit secret on first `MSG_PAIR_REQUEST`; reconnects use `HMAC-SHA256` + 64-nonce replay window + 5-attempt exponential backoff; `EMERGENCY_STOP` remains unauthenticated for safety.
- **QR Separation:** `CAL|<TL|TR|BL|BR>|<W>x<H>` (outside bed) vs `PLT1|<HOST>|<PORT>|<HEX>` (pairing fallback).
- **Golden Vectors (`CRC-8 0x07/0x00`):** `"123456789"`->`0xF4`, `CONFIG_GET`->`0x3C`, `EMERGENCY_STOP`->`0x84`, `PAIR_REQUEST(v2)`->`0x72`, `RESET_PAIRING`->`0x13`.

## 3. Verification Gates
1. `api/`: `g++ -std=c++17 -Wall -Wextra -Werror` golden vectors & `static_assert`s.
2. `esp32/`: `pio run -e esp32-s3-core` & `pio run -e esp32-s3-full`.
3. `android/`: `.\gradlew.bat testDebugUnitTest assembleDebug assembleRelease`.
4. `simulator/`: `npm test && npm run typecheck && npm run build:web`.