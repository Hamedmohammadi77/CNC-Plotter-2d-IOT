# Windows ESP32-S3 Simulator & Monitor (`simulator/`)

All-TS virtual ESP32-S3 exposing frozen `api/PROTOCOL_SPEC.md` v1.1 + `GET /api/goto` (`5dcb59d`).

## Dual-Port Design
- **ESP32 Endpoint (`0.0.0.0:8080`)**: `/ws` (single-client binary WS), `/api/info`, `/api/goto?x=&y=`, `/api/files`, `/api/files/run`. Zero simulator code needed in Android.
- **Monitor Channel (`127.0.0.1:8081`)**: Separate WS feeding React dashboard (`http://localhost:5173`) so monitoring never trips `WS 4001`.

## Android Connection Targets
| Client | Host | Port |
|---|---|---|
| Android Emulator | `10.0.2.2` | `8080` |
| Phone on same Wi-Fi | PC LAN IP shown in UI | `8080` |
| Auth `FULL` profile | Scan live `PLT1|...` QR on Virtual TFT | `8080` |

## Parity Rules
- LE structs, CRC-8/SMBUS (`0x07`/`0x00`), HMAC-SHA256 (`challenge_le[8] || nonce_le[4]`).
- `MSG_MOTION` sends **no ACK on success** (progress via 20 Hz `MSG_TELEMETRY.last_ack_seq`).
- Evicts stale socket if unauthenticated or silent `>3000ms`; else `CMD_ACK(CLIENT_BUSY)` + close `4001`.
- Comm timeout `3000ms` pauses + lifts pen + latches `ERR_COMM_TIMEOUT`.
- `HOME`/`END_JOB`: Z up -> settle -> X=0 -> Y=0 -> optional Z=0 -> de-energize.
- `.plt` files persist on disk in `simulator/data/plt/`.
- Auth parity: `lastUsedNonce` is kept across disconnects (matching `esp32/firmware/src/auth_session.cpp`), so re-using the exact prior client nonce on reconnect returns `REPLAYED_NONCE`.

## Layout & Extension
- `src/protocol/`: pure v1.1 codecs + golden vector tests (`protocol.test.ts`).
- `src/machine/`: pure `VirtualEsp32Machine` (`mechanics`, `authSession`, `storage`, `motionEngine`) + `machine.test.ts`.
- `src/server/`: `esp32Server` (`:8080`), `monitorHub` (`:8081`), `networkInfo`.
- `src/web/`: modular React panels (`WorkflowBar`, `BedCanvas`, `VirtualTft`, `FaultPanel`, `WireInspector`, `StoragePanel`).
- Extend: add fault in `monitorHub.ts` + button in `FaultPanel.tsx`; add endpoint in `esp32Server.ts`.