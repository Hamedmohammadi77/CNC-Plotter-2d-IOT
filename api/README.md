# API & Wire Protocol (`api/`)

Shared communication contract between the **Android app** (`android/`) and **ESP32-S3 firmware** (`esp32/`).

Planned contents:
- Canonical wire protocol schema (`.proto` / packed binary frame definitions)
- Shared command, state, and error codes
- Transport & framing specification (WebSocket, CRC-8, telemetry, auth)

See [`docs/01_WIRE_PROTOCOL.proto.md`](../docs/01_WIRE_PROTOCOL.proto.md) for the draft specification.
