# API & Wire Protocol (`api/`)

**Status: FROZEN (v1.1)** -- Single source of truth shared between **Android** (`android/`) and **ESP32-S3** (`esp32/firmware/`).
Parallel-dev rule: if one side fails, fix that side; do not churn this contract.

## Files

- `PROTOCOL_SPEC.md` -- Canonical **v1.1** wire contract (15 message types, offline challenge-response auth, Iran/VPN transport rules, HTTP `/api/*`, `.plt` header, QR v4 format, CRC-8 golden vectors in Section 10).
- `include/plotter_protocol.h` -- Zero-dependency C99/C++17 header (packed structs, compile-time size assertions, CRC-8/SMBUS, frame encoder/validator, safe `memcpy` reader, defaults).
- `docs/01_WIRE_PROTOCOL.proto.md` -- Historical draft (superseded by `PROTOCOL_SPEC.md`).

## Integration

- **ESP32-S3 (PlatformIO):** `-I../../api/include` + `#include <plotter_protocol.h>`.
- **Android (Kotlin):** Implement Little-Endian `ByteBuffer` codec against `PROTOCOL_SPEC.md` and pass Section 10 golden vectors.