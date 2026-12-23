# API & Wire Protocol (`api/`)

**Status: v2 (Breaking Bump)** -- Single source of truth for **ESP32-S3** (`esp32/firmware/`), **Android** (`android/`), and **Windows 3D Simulator** (`simulator/`). Fail fast (`PLOTTER_ERR_VERSION_MISMATCH`) on version mismatch.

- `PROTOCOL_SPEC.md` -- Canonical `v2` contract (18 message types, TOFU pairing, `MSG_DEBUG_TELEM`, `CAL_*`, WPA2, unauth `EMERGENCY_STOP`, `/api/goto`, `.meta` sidecar, `CAL|` vs `PLT1|` QR, Section 11 vectors).
- `include/plotter_protocol.h` -- Zero-dependency C99/C++17 header (`static_assert`s, CRC-8, codecs, `.plt` validator, coil helper).
- `docs/01_WIRE_PROTOCOL.proto.md` -- Historical draft (superseded).