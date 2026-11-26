# API & Wire Protocol (`api/`)

Single source of truth for the binary WebSocket & offline-file protocol shared between **Android** (`android/`) and **ESP32-S3** (`esp32/firmware/`).

## Files

- `PROTOCOL_SPEC.md` -- Canonical **v1** wire contract (framing, all 13 message types, enums, CRC-8 vectors, backlash & flow-control invariants). Supersedes draft ambiguities in `docs/01_WIRE_PROTOCOL.proto.md`.
- `include/plotter_protocol.h` -- Zero-dependency C99/C++17 single header containing packed structs, compile-time size assertions, CRC-8/SMBUS, and frame encode/validate helpers.

## Integration

- **ESP32-S3 (PlatformIO):** Add `-I../../api/include` to `build_flags` and `#include <plotter_protocol.h>`.
- **Android (Kotlin):** Implement the Little-Endian codec against `PROTOCOL_SPEC.md` and verify against the CRC-8 test vectors in section 8.