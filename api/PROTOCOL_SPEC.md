# Plotter Binary Wire Protocol Specification (v2)

**Protocol Version:** `2` (`PLOTTER_PROTOCOL_VERSION = 2`)  
**Compatibility:** Breaking clean bump from `v1.1` (no backward compatibility; fail fast with `ERR_VERSION_MISMATCH`)  
**Byte Order:** Little-Endian (`LE`)  
**Primary Transport:** Plain WebSocket Binary Frames at `ws://<host>:8080/ws`  
**Offline Storage:** LittleFS `.plt` (`PLT1` header, `protocol_version = 2`) + optional `<stem>.meta` JSON sidecar  
**Supersedes:** `v1.1` and `docs/01_WIRE_PROTOCOL.proto.md`

## 1. Transport, Offline & Wi-Fi Rules
- Zero internet, zero NTP, zero external CA/TLS required.
- Boot `AUTO`: try NVS STA for `8 s`, else start **WPA2-PSK SoftAP** (`ESP32-Plotter-XXXX`, mandatory passphrase `>= 8` chars via `PLOTTER_SOFTAP_PASSWORD`) at `192.168.4.1:8080`. Open AP prohibited.
- Android discovery: saved IP -> mDNS `_plotter._tcp.` -> `192.168.4.1:8080`. Bind sockets to Wi-Fi `Network`.
- Single controller; `MSG_PING` every `1000 ms`. On `3000 ms` silence: `STREAMING` -> lift pen, `HOLD_PAUSED`, `ERR_COMM_TIMEOUT`; `CALIBRATING` -> abort to `IDLE`, `ERR_COMM_TIMEOUT`. Active busy newcomer gets `ERR_CLIENT_BUSY` and WS close `4001`.

## 2. Frame Envelope
`magic(2B LE) | msg_type(1B) | payload_len(1B) | payload(0..240B) | crc8(1B)`
- `0xAA55` downstream, `0xBB55` upstream. CRC-8/SMBUS (`poly=0x07`, `init=0x00`) over header+payload.
- Batching allowed; advance `5 + payload_len`. Reserved bytes `0`; unknown `msg_type` -> `ERR_UNSUPPORTED_MSG`.

## 3. Units & Ownership
- Right-hand Cartesian, `(0,0,0)` bottom-left; `+X` right, `+Y` up, `+Z` pen up, `-Z` pen down.
- Absolute coords only (`0.01 mm`, `int16_t`). Sentinels: `UNCHANGED=-32768`, `Z_USE_DEFAULT=+32767`.
- `step_delay_us`: `0`=default, non-zero clamped `>= 700 us`.
- Backlash owned by ESP32 when `backlash_mode == 1`.

## 4. Message Registry (18 Types)
Downstream (`0xAA55`):
| Type | Name | Payload | Auth | Notes |
| :--- | :--- | ---: | :--- | :--- |
| `0x01` | `MSG_MOTION` | 14 B | Req | Ring buffer |
| `0x02` | `MSG_ARC` | 20 B | Req | `ERR_UNSUPPORTED_MSG` if disabled |
| `0x03` | `MSG_JOG` | 8 B | Req | `IDLE` only |
| `0x04` | `MSG_SYSTEM` | 2 B | `EMERGENCY_STOP` open; others Req | `0x01..0x12` |
| `0x05` | `MSG_CONFIG_GET` | 0 B | Req | Replies `MSG_CONFIG_REPORT` |
| `0x06` | `MSG_CONFIG_SET` | 36 B | Req | `IDLE`/`HOLD_PAUSED`; replies ACK + authoritative `MSG_CONFIG_REPORT` |
| `0x07` | `MSG_PING` | 12 B | Open | Replies `MSG_PONG` |
| `0x08` | `MSG_AUTH_HANDSHAKE` | 36 B | Open (when paired) | Replies `MSG_AUTH_RESULT` |
| `0x09` | `MSG_WIFI_CONFIG` | 100 B | Req | `IDLE` only |
| `0x0A` | `MSG_PAIR_REQUEST` | 4 B | Open (when unpaired) | Replies `MSG_PAIR_RESULT` |

Upstream (`0xBB55`):
| Type | Name | Payload | Trigger |
| :--- | :--- | ---: | :--- |
| `0x81` | `MSG_TELEMETRY` | 16 B | 20 Hz / state change / `REQUEST_TELEMETRY` (lean) |
| `0x82` | `MSG_CMD_ACK` | 8 B | Command/error ACK |
| `0x83` | `MSG_CONFIG_REPORT` | 52 B | Post-auth, post-`CONFIG_SET`, or `CONFIG_GET` |
| `0x84` | `MSG_PONG` | 20 B | Reply to `MSG_PING` |
| `0x85` | `MSG_AUTH_RESULT` | 8 B | Reply to `MSG_AUTH_HANDSHAKE` |
| `0x86` | `MSG_AUTH_CHALLENGE` | 16 B | On WS connect when auth enabled |
| `0x87` | `MSG_DEBUG_TELEM` | 16 B | Opt-in (`200 ms` or one-shot) |
| `0x88` | `MSG_PAIR_RESULT` | 24 B | Reply to `MSG_PAIR_REQUEST` |

## 5. Payloads (LE)
- `MSG_MOTION` (14 B): `u32 seq_id, u8 cmd(1..5), u8 flags(Z_FIRST|END_CONTOUR|END_JOB), i16 target_x, i16 target_y, i16 target_z, u16 step_delay_us`.
- `MSG_ARC` (20 B): `u32 seq_id, u8 flags(CW|END_CONTOUR|END_JOB), u8 reserved, i16 end_x, i16 end_y, i16 end_z, i16 center_dx, i16 center_dy, u16 step_delay_us, u16 max_chord_err`.
- `MSG_JOG` (8 B): `i32 step_delta, u16 step_delay_us, u8 axis(0..2), u8 flags(BYPASS_LIMITS)`.
- `MSG_SYSTEM` (2 B): `u8 action, u8 param`.
  - `0x01 SET_ZERO`, `0x02 HOME`, `0x03 PAUSE`, `0x04 RESUME`, `0x05 EMERGENCY_STOP` (unauth allowed), `0x06 CLEAR_ERROR`, `0x07 FLUSH_QUEUE`, `0x08 DEENERGIZE`, `0x09 PLAY_JINGLE`, `0x0A REQUEST_TELEMETRY`, `0x0B BEGIN_JOB` (`param=1` dry-run), `0x0C PEN_UP`, `0x0D PEN_DOWN`, `0x0E RESET_PAIRING`, `0x0F SET_DEBUG_TELEM` (`0=OFF,1=ON,2=ONCE`), `0x10 CAL_BEGIN` (`0=+X,1=-X,2=+Y,3=-Y,4=BL_X,5=BL_Y,6=MANUAL`), `0x11 CAL_ABORT`, `0x12 CAL_STEP_DONE` (`0=next,1=hold`).
- `MSG_CONFIG_SET` (36 B): `u8 flags, u8 backlash_mode, u8 axis_invert_mask, u8 reserved, u16 backlash_x, u16 backlash_y, u16 draw_us, u16 rapid_us, u16 z_us, u16 settle_ms, i16 z_up, i16 z_down, i16 z_min, i16 z_max, u16 max_x, u16 max_y, u16 spm_x100[3], u16 coil_timeout_ms`.
- `MSG_PING` (12 B): `u32 ping_id, u64 client_time_ms`.
- `MSG_AUTH_HANDSHAKE` (36 B): `u32 client_nonce, u8 hmac_sha256[32]` (`HMAC-SHA256(owner_secret[16], challenge_le[8] || nonce_le[4])`).
- `MSG_WIFI_CONFIG` (100 B): `u8 wifi_mode(0..3), u8 flags, char ssid[33], char password[65]`.
- `MSG_PAIR_REQUEST` (4 B): `u8 protocol_version(2), u8 flags, u16 reserved`.
- `MSG_TELEMETRY` (16 B): `u32 last_ack_seq, i16 x, i16 y, i16 z, u8 free_slots, u8 state, u8 error_code, u8 status_flags(COIL_XYZ|PEN_DOWN|ZEROED|AUTH_OK|OFFLINE|DRY_RUN), u16 active_delay_us`.
- `MSG_CMD_ACK` (8 B): `u32 ref_seq_id, u8 acked_msg_type, u8 error_code, u8 free_slots, u8 state`.
- `MSG_CONFIG_REPORT` (52 B): `u8 protocol_version(2), u8 ring_cap(32), u16 feature_flags, u32 fw_version, u32 boot_id, ConfigPayload config(36), u8 report_flags(bit0=PAIRED,bit1=CALIBRATING), u8 reserved[3]`.
  - `feature_flags`: `bit0=AUTH_REQ, bit1=TFT_HUD, bit2=KEYPAD, bit3=LITTLEFS, bit4=BI_ARC, bit5=CHIPTUNE, bit6=FW_BACKLASH, bit7=WIFI_PROV, bit8=TOFU_PAIRING, bit9=DEBUG_TELEM, bit10=CAL_PROBE, bit11=STATUS_LED`.
- `MSG_PONG` (20 B): `u32 ping_id, u64 client_time_ms, u64 server_uptime_ms`.
- `MSG_AUTH_RESULT` (8 B): `u8 status(0=OK,1=SIG,2=EXP,3=REPLAY,4=RATE,5=VER,6=UNPAIRED), u8 protocol_version(2), u16 reserved, u32 session_ttl_s`.
- `MSG_AUTH_CHALLENGE` (16 B): `u64 server_challenge, u32 session_ttl_s, u8 protocol_version(2), u8 auth_mode(0=NONE,1=HMAC,2=TOFU_UNPAIRED), u16 reserved`.
- `MSG_DEBUG_TELEM` (16 B): `u32 free_heap, u16 max_step_jitter_us, i16 chip_temp_x10_c, u8 coil_phase_xy(X[3:0],Y[7:4]), u8 coil_phase_z(Z[3:0]), u8 queue_high_water, i8 rssi_dbm, u8 button_mask(ESTOP|PAUSE|HOME|PEN|JOY_SW), u8 debug_flags(PAIRED|CAL_ACTIVE|CAL_STEP_READY), u16 cal_step_seq`.
- `MSG_PAIR_RESULT` (24 B): `u8 status(0=OK,1=ALREADY_PAIRED,2=VER,3=DISABLED,4=RATE), u8 protocol_version(2), u16 reserved, u32 session_ttl_s, u8 owner_secret[16]` (non-zero only on `OK`).

## 6. Enums
- `SystemState`: `0=BOOTING, 1=IDLE, 2=STREAMING, 3=HOLD_PAUSED, 4=HOMING, 5=ERROR, 6=ESTOP_LATCH, 7=CALIBRATING`.
- `ErrorCode`: `0=NONE, 1=SOFT_LIMIT_EXCEEDED, 2=BUFFER_OVERRUN, 3=INVALID_CHECKSUM, 4=INVALID_FRAME, 5=UNSUPPORTED_MSG, 6=INVALID_STATE, 7=AUTH_REQUIRED, 8=COMM_TIMEOUT, 9=THERMAL_SHUTDOWN, 10=MOTOR_STALL, 11=CLIENT_BUSY, 12=VERSION_MISMATCH, 13=RATE_LIMITED, 14=UNPAIRED`.

## 7. TOFU Pairing & Security
- Unpaired connect -> `MSG_AUTH_CHALLENGE(v2, TOFU_UNPAIRED, 0)` -> client checks `v==2`, sends `MSG_PAIR_REQUEST(2)` -> ESP32 generates 128-bit `owner_secret[16]`, stores `(secret, isPaired=1)` in NVS, authenticates session, returns `MSG_PAIR_RESULT(OK, secret)` once, then `MSG_CONFIG_REPORT`.
- Paired connect -> `MSG_AUTH_CHALLENGE(v2, HMAC_SHA256, rand64)` -> `MSG_AUTH_HANDSHAKE` checked with inline timeout, **64-nonce sliding replay window**, constant-time HMAC, backoff after **5** consecutive failures (`RATE_LIMITED`).
- Non-owner `MSG_PAIR_REQUEST` -> `ALREADY_PAIRED`, zeroed secret.
- Reset: owner `MSG_SYSTEM(RESET_PAIRING)` or Serial `PAIR_RESET`.
- `EMERGENCY_STOP` always allowed unauthenticated. Pre-auth `GET /api/info` minimized to `{name, protocol_version, auth_required, paired}`. Loggers redact passwords, HMAC digests, and `X-Plotter-Auth` as `[REDACTED]`.

## 8. Streaming, Recovery & Calibration
- Credit guard: `in_flight = last_sent_seq - last_ack_seq`, `effective_free = min(32 - in_flight, free_slots)`, batch `min(effective_free - 2, 8)` while `effective_free > 4`.
- Reconnect: `boot_id` changed -> abort resume & re-zero; matched + `HOLD_PAUSED` -> `FLUSH_QUEUE` -> `RESUME` -> continue from `last_ack_seq + 1`.
- Calibration: `CAL_BEGIN(mode)` -> `STATE_CALIBRATING`; `CAL_STEP_DONE(0)` executes one gentle step + increments `cal_step_seq` + sets `CAL_STEP_READY`; `CAL_STEP_DONE(1)` holds; `CAL_ABORT` or 3 s timeout stops safely to `IDLE`.

## 9. HTTP API (`:8080`) & `.plt` / `.meta`
- `GET /api/info`: pre-auth `{name, protocol_version, auth_required, paired}`; auth'd adds `fw_version, boot_id, wifi_mode, ip, free_heap, fs_free_bytes`.
- `GET /api/goto?x=<mm>&y=<mm>`: auth req, `IDLE` only, rejects NaN/invalid/OOB with `400`.
- `GET /api/files[?meta=1]`: auth req, optional `"meta"` object from `/<stem>.meta` (max `1024 B`).
- `POST /api/files?name=<file>.plt`: auth req, atomic `.tmp`->rename, checks `PLT1` header (`v==2`) + CRC-8 of **every** frame; free-space accounts for overwritten file size.
- `POST /api/files/meta?name=<file>.plt`: auth req, writes `/<stem>.meta` JSON (`title, tags, engine_id, score`, `<= 1024 B`).
- `DELETE /api/files?name=<file>.plt`: auth req, deletes `.plt` and `<stem>.meta` (`IDLE` only).
- `POST /api/files/run?name=<file>.plt`: auth req, starts offline job (`IDLE` only).
- Header: `X-Plotter-Auth: <32_HEX_SECRET>` (constant-time compare).
- `PlotterFileHeader` (16 B): `"PLT1"(4) | protocol_version=2(1) | flags(1) | reserved(2) | packet_count(4) | bounds_x(2) | bounds_y(2)`.

## 10. QR Formats (Strictly Separated)
- Calibration corner marker (placed **strictly outside** `[0..max_travel_x, 0..max_travel_y]`): `CAL|<TL|TR|BL|BR>|<W_MM>x<H_MM>`.
- Pairing QR (legacy/Developer Mode fallback): `PLT1|<HOST>|<PORT>|<32_HEX_SECRET>`.

## 11. Golden Test Vectors (CRC-8 `0x07/0x00`)
- `"123456789"` -> `0xF4`
- `MSG_CONFIG_GET`: `55 AA 05 00 3C`
- `MSG_SYSTEM(EMERGENCY_STOP, 0)`: `55 AA 04 02 05 00 84`
- `MSG_PAIR_REQUEST(2, 0, 0)`: `55 AA 0A 04 02 00 00 00 72`
- `MSG_SYSTEM(RESET_PAIRING, 0)`: `55 AA 04 02 0E 00 13`
- HMAC-SHA256: secret `00112233445566778899AABBCCDDEEFF`, challenge `0x0102030405060708` LE, nonce `0x11223344` LE -> `DE3B885893D079634E207477F04529CCD798275FEFB327D7D21BF219CE56A88D`