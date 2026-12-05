# Plotter Binary Wire Protocol Specification (v1.1 -- Frozen)

**Protocol Version:** `1` (`PLOTTER_PROTOCOL_VERSION = 1`)  
**Byte Order:** Little-Endian (`LE`)  
**Primary Transport:** Plain WebSocket Binary Frames at `ws://<host>:8080/ws`  
**Offline Storage:** LittleFS `.plt` Files (`PLT1` header + standard binary frames)  
**Supersedes:** Draft conflicts in `docs/01_WIRE_PROTOCOL.proto.md`

---

## 1. Transport, Offline Resilience & Iran Network Rules

1. **Zero-Internet Guarantee:** Core operation, auth, calibration, plotting, and recovery MUST require zero internet access, zero NTP servers, and zero external CA/TLS certificates.
2. **WebSocket Endpoint:** `ws://<host>:8080/ws` (plain WS over LAN/SoftAP; application-layer HMAC-SHA256 challenge-response protects commands when enabled).
3. **Wi-Fi Boot Strategy (`AUTO` Default):**
   * On boot, if STA router credentials are stored in NVS, ESP32 tries STA for `8 seconds`.
   * On timeout (or if unconfigured), ESP32 automatically starts SoftAP (`ESP32-Plotter-XXXX`, WPA2) at fixed IP **`192.168.4.1:8080`**.
   * Users can switch `AUTO` / `AP_ONLY` / `STA_ONLY` / `AP_STA` at runtime via `MSG_WIFI_CONFIG`.
4. **Discovery Order (Android Client):**
   * Try mDNS `_plotter._tcp.` (LAN) + QR scan + manual/saved IP + direct SoftAP probe (`192.168.4.1:8080`). Never depend solely on mDNS.
5. **Android Wi-Fi Socket Binding (VPN / SoftAP Rule):**
   * Android MUST bind its HTTP/WebSocket `SocketFactory` directly to the active Wi-Fi `Network` via `ConnectivityManager` so:
     * Android does not silently redirect SoftAP ("No Internet") traffic to cellular 4G/5G.
     * Active TUN VPNs (V2Ray / Hiddify / Nekobox / Clash) do not blackhole local `192.168.x.x` sockets.
6. **Single Active Controller & Keepalive:**
   * Only 1 control client may drive the plotter at a time.
   * Client sends `MSG_PING` every **`1000 ms`** (any valid incoming frame also refreshes liveness).
   * If ESP32 receives no frame for **`3000 ms`** during `STATE_STREAMING`, ESP32 lifts pen (`z_up_pos`), enters `STATE_HOLD_PAUSED`, and latches `ERR_COMM_TIMEOUT`.
   * If a new client connects while an old socket has been silent `> 3000 ms`, ESP32 evicts the stale socket cleanly (preserving paused state for recovery). Otherwise, ESP32 rejects the newcomer with `MSG_CMD_ACK(ERR_CLIENT_BUSY)` and closes with WebSocket code `4001`.

---

## 2. Binary Frame Envelope

Every WebSocket message and `.plt` record uses one uniform, self-delimiting envelope:

```text
+---------------+----------+-------------+--------------------+--------+
| magic (2B LE) | type (1B)| length (1B) | payload (0..240 B) | crc8(1)|
+---------------+----------+-------------+--------------------+--------+
  0..1            2          3             4 .. (4+N-1)         4+N
```

| Offset | Type | Field | Description |
| :--- | :--- | :--- | :--- |
| `0..1` | `uint16_t` | `magic` | `0xAA55` (`[0x55, 0xAA]`) Client -> ESP32; `0xBB55` (`[0x55, 0xBB]`) ESP32 -> Client |
| `2` | `uint8_t` | `msg_type` | `0x01..0x7F` downstream, `0x81..0xFF` upstream |
| `3` | `uint8_t` | `payload_len` | Payload byte length `N` (`0..240`) |
| `4..4+N-1` | `uint8_t[N]` | `payload` | Packed Little-Endian payload struct |
| `4+N` | `uint8_t` | `crc8` | CRC-8/SMBUS (`poly=0x07`, `init=0x00`) over bytes `0 .. (4+N-1)` |

* **Batching:** Multiple frames MAY be concatenated inside one WebSocket binary message or `.plt` file. Parsers advance `offset += (5 + payload_len)`.
* **Forward Compatibility:** Reserved bytes MUST be sent as `0` and ignored by receivers. Unknown `msg_type` frames are skipped cleanly via `payload_len` and answered with `MSG_CMD_ACK(ERR_UNSUPPORTED_MSG)`.

---

## 3. Coordinate Frame, Units & Ownership Invariants

1. **Coordinate Frame:** Right-hand Cartesian, Work Zero `(0, 0, 0)` at Bottom-Left of drawable bed.
   * `+X`: Right, `+Y`: Up/Forward, `+Z`: Pen UP (away from paper), `-Z`: Pen DOWN (contact/pressure).
   * Physical motor inversions or swapped XY cables are absorbed inside firmware via `axis_invert_mask`; logical wire coordinates NEVER flip.
2. **Absolute Coordinates Only:** `MSG_MOTION` coordinates are ALWAYS absolute (never relative deltas), guaranteeing drift-free pause/resume and disconnect recovery.
3. **Fixed-Point Units:**
   * Linear coordinates / travel limits (`int16_t` / `uint16_t`): `0.01 mm` (`wire = round(mm * 100)`).
   * Special coordinate sentinels:
     * `PLOTTER_COORD_UNCHANGED = -32768` (`0x8000`): Keep axis at current position.
     * `PLOTTER_Z_USE_DEFAULT   = +32767` (`0x7FFF`): Use configured `z_up_pos` or `z_down_pos`.
   * `steps_per_mm_*_x100` (`uint16_t`): `0.01 half-steps/mm` (default `6519` = `65.19`).
4. **Feedrate (`uint16_t step_delay_us`):**
   * Exact step pulse period in microseconds (`0..65535 us`).
   * `0` = use firmware configured default for that command (`draw`, `rapid`, or `z`).
   * Firmware safety floor: any non-zero delay `< 700 us` is clamped to `700 us` (28BYJ-48 5V pull-out limit).
5. **Backlash Ownership (Single Owner = ESP32):**
   * ESP32 tracks physical shaft direction per axis and injects `backlash_steps_x`/`y` on direction reversal when `backlash_mode == 1` (default) without altering logical `(current_x, current_y)`.
   * Android MUST stream pure geometric coordinates and MUST NOT double-compensate unless `backlash_mode == 0`.

---

## 4. Complete Message Registry (15 Types)

### Downstream (Client -> ESP32, `magic = 0xAA55`)

| `msg_type` | Name | Payload | Frame | Execution |
| :--- | :--- | ---: | ---: | :--- |
| `0x01` | `MSG_MOTION` | 14 B | 19 B | Enqueued into Core 1 32-slot ring buffer |
| `0x02` | `MSG_ARC` | 20 B | 25 B | Enqueued (Phase 4 Bi-Arc; `ERR_UNSUPPORTED_MSG` if disabled) |
| `0x03` | `MSG_JOG` | 8 B | 13 B | Immediate half-step jog (`STATE_IDLE` only) -> `MSG_CMD_ACK` |
| `0x04` | `MSG_SYSTEM` | 2 B | 7 B | Immediate control (`EMERGENCY_STOP` preempts all states) -> `MSG_CMD_ACK` |
| `0x05` | `MSG_CONFIG_GET` | 0 B | 5 B | Immediate -> replies with `MSG_CONFIG_REPORT` |
| `0x06` | `MSG_CONFIG_SET` | 36 B | 41 B | Immediate (`STATE_IDLE` / `STATE_HOLD_PAUSED`) -> `MSG_CMD_ACK` |
| `0x07` | `MSG_PING` | 12 B | 17 B | Immediate -> replies with `MSG_PONG` |
| `0x08` | `MSG_AUTH_HANDSHAKE` | 36 B | 41 B | Immediate -> replies with `MSG_AUTH_RESULT` |
| `0x09` | `MSG_WIFI_CONFIG` | 100 B | 105 B | Immediate (`STATE_IDLE` only) -> `MSG_CMD_ACK` |

### Upstream (ESP32 -> Client, `magic = 0xBB55`)

| `msg_type` | Name | Payload | Frame | Trigger |
| :--- | :--- | ---: | ---: | :--- |
| `0x81` | `MSG_TELEMETRY` | 16 B | 21 B | 20 Hz (50 ms), on state change, or on `REQUEST_TELEMETRY` |
| `0x82` | `MSG_CMD_ACK` | 8 B | 13 B | Immediate ACK/NACK for control/config/jog/wifi or any frame error |
| `0x83` | `MSG_CONFIG_REPORT` | 48 B | 53 B | Sent automatically on connect/auth and on `MSG_CONFIG_GET` |
| `0x84` | `MSG_PONG` | 20 B | 25 B | Immediate reply to `MSG_PING` |
| `0x85` | `MSG_AUTH_RESULT` | 8 B | 13 B | Immediate reply to `MSG_AUTH_HANDSHAKE` |
| `0x86` | `MSG_AUTH_CHALLENGE` | 16 B | 21 B | Sent immediately on WS connect when `AUTH_REQUIRED` is enabled |

---

## 5. Payload Definitions (All Little-Endian)

### `0x01` `MSG_MOTION` (14 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `seq_id` | Monotonic ID (`1..2^32-1`; `0` reserved) |
| `4` | `uint8_t` | `cmd` | `1=LINEAR_MOVE`, `2=RAPID_MOVE`, `3=PEN_UP`, `4=PEN_DOWN`, `5=DWELL` |
| `5` | `uint8_t` | `flags` | `bit0: Z_FIRST`, `bit1: END_CONTOUR`, `bit2: END_JOB` |
| `6..7` | `int16_t` | `target_x` | Absolute X (`0.01 mm`) or `PLOTTER_COORD_UNCHANGED (-32768)` |
| `8..9` | `int16_t` | `target_y` | Absolute Y (`0.01 mm`) or `PLOTTER_COORD_UNCHANGED (-32768)` |
| `10..11` | `int16_t` | `target_z` | Absolute Z (`0.01 mm`), `UNCHANGED (-32768)`, or `Z_USE_DEFAULT (+32767)` |
| `12..13` | `uint16_t` | `step_delay_us` | Pulse interval in `us` (`0`=default; for `DWELL`, wait duration in `ms`) |

### `0x02` `MSG_ARC` (20 Bytes -- Phase 4 Bi-Arc)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `seq_id` | Monotonic ID |
| `4` | `uint8_t` | `flags` | `bit0: CLOCKWISE`, `bit1: END_CONTOUR`, `bit2: END_JOB` |
| `5` | `uint8_t` | `reserved` | `0` |
| `6..7` | `int16_t` | `end_x` | Endpoint X (`0.01 mm`) |
| `8..9` | `int16_t` | `end_y` | Endpoint Y (`0.01 mm`) |
| `10..11` | `int16_t` | `end_z` | Endpoint Z (`0.01 mm`) or `UNCHANGED` |
| `12..13` | `int16_t` | `center_dx` | Arc center offset I from current X (`0.01 mm`) |
| `14..15` | `int16_t` | `center_dy` | Arc center offset J from current Y (`0.01 mm`) |
| `16..17` | `uint16_t` | `step_delay_us` | Pulse interval in `us` (`0`=default draw) |
| `18..19` | `uint16_t` | `max_chord_err` | Chord approximation error in `0.01 mm` (e.g., `5` = `0.05 mm`) |

### `0x03` `MSG_JOG` (8 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `int32_t` | `step_delta` | Signed half-steps (`+` positive logical direction, `-` negative) |
| `4..5` | `uint16_t` | `step_delay_us` | Pulse interval in `us` (`0`=default) |
| `6` | `uint8_t` | `axis` | `0=X`, `1=Y`, `2=Z` |
| `7` | `uint8_t` | `flags` | `bit0: BYPASS_SOFT_LIMITS` (used during initial mechanical zeroing) |

### `0x04` `MSG_SYSTEM` (2 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0` | `uint8_t` | `action` | See `PlotterSystemAction` below |
| `1` | `uint8_t` | `param` | Action modifier (`0` if unused) |

**`PlotterSystemAction` Table:**
* `0x01` `SET_ZERO`: `param` = axis mask (`bit0=X, bit1=Y, bit2=Z`; `0x00` means `0x07` = all XYZ).
* `0x02` `HOME`: Lift pen safely, move to `(0, 0)`. (`param=0`: XY only, pen stays up; `param=1`: XYZ).
* `0x03` `PAUSE`: Lift pen, save `pause_z`, hold position, preserve queue (`STATE_HOLD_PAUSED`).
* `0x04` `RESUME`: Restore `pause_z` if needed, resume (`STATE_STREAMING`).
* `0x05` `EMERGENCY_STOP`: Flush queue immediately, de-energize all coils, enter `STATE_ESTOP_LATCH`.
* `0x06` `CLEAR_ERROR`: Clear `STATE_ERROR` / `STATE_ESTOP_LATCH` -> `STATE_IDLE`.
* `0x07` `FLUSH_QUEUE`: Discard queued motion blocks without moving (`STATE_IDLE` / `STATE_HOLD_PAUSED`).
* `0x08` `DEENERGIZE`: Cut power to all stepper coils immediately (`STATE_IDLE` / `STATE_HOLD_PAUSED`).
* `0x09` `PLAY_JINGLE`: Play stepper chiptune (`param` = melody ID; `STATE_IDLE` only).
* `0x0A` `REQUEST_TELEMETRY`: Trigger immediate `MSG_TELEMETRY` reply.
* `0x0B` `BEGIN_JOB`: Verify `STATE_IDLE`, flush queue, reset `last_ack_seq = 0`, enter `STATE_STREAMING` (`param=0`: normal; `param=1`: **dry-run mode** keeping pen lifted).
* `0x0C` `PEN_UP`: Immediate calibration pen-up to `z_up_pos` (`STATE_IDLE` only).
* `0x0D` `PEN_DOWN`: Immediate calibration pen-down to `z_down_pos` (`STATE_IDLE` only).

### `0x06` `MSG_CONFIG_SET` (36 Bytes)
| Offset | Type | Field | Default | Notes |
| :--- | :--- | :--- | ---: | :--- |
| `0` | `uint8_t` | `flags` | `0x03` | `bit0: PERSIST_NVS`, `bit1: APPLY_NOW` |
| `1` | `uint8_t` | `backlash_mode` | `1` | `0=DISABLED`, `1=FIRMWARE_COMPENSATE` |
| `2` | `uint8_t` | `axis_invert_mask` | `0x00` | `bit0: INVERT_X`, `bit1: INVERT_Y`, `bit2: INVERT_Z`, `bit3: SWAP_XY` |
| `3` | `uint8_t` | `reserved` | `0` | Must be `0` |
| `4..5` | `uint16_t` | `backlash_steps_x` | `22` | Half-steps injected on X reversal |
| `6..7` | `uint16_t` | `backlash_steps_y` | `22` | Half-steps injected on Y reversal |
| `8..9` | `uint16_t` | `default_draw_delay_us` | `1500` | Default `LINEAR_MOVE` delay (`us`) |
| `10..11` | `uint16_t` | `default_rapid_delay_us` | `1000` | Default `RAPID_MOVE` delay (`us`) |
| `12..13` | `uint16_t` | `default_z_delay_us` | `2000` | Default Z lift/drop delay (`us`) |
| `14..15` | `uint16_t` | `pen_settle_ms` | `85` | Mechanical settling dwell after `PEN_UP`/`PEN_DOWN` (`ms`) |
| `16..17` | `int16_t` | `z_up_pos` | `+500` | Pen-up transit height (`+5.00 mm`) |
| `18..19` | `int16_t` | `z_down_pos` | `0` | Pen-down contact surface (`0.00 mm`) |
| `20..21` | `int16_t` | `z_min_pos` | `-200` | Hard lower Z limit (`-2.00 mm`, prevents desk crash) |
| `22..23` | `int16_t` | `z_max_pos` | `+1000` | Hard upper Z limit (`+10.00 mm`) |
| `24..25` | `uint16_t` | `max_travel_x` | `10000` | Soft limit X max (`100.00 mm`) |
| `26..27` | `uint16_t` | `max_travel_y` | `10000` | Soft limit Y max (`100.00 mm`) |
| `28..29` | `uint16_t` | `steps_per_mm_x_x100` | `6519` | `65.19` half-steps/mm |
| `30..31` | `uint16_t` | `steps_per_mm_y_x100` | `6519` | `65.19` half-steps/mm |
| `32..33` | `uint16_t` | `steps_per_mm_z_x100` | `6519` | `65.19` half-steps/mm |
| `34..35` | `uint16_t` | `coil_idle_timeout_ms` | `500` | Thermal idle coil cutoff (`ms`) |

### `0x07` `MSG_PING` (12 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `ping_id` | Echoed in `MSG_PONG` |
| `4..11` | `uint64_t` | `client_time_ms` | Client monotonic timestamp (`ms`) |

### `0x08` `MSG_AUTH_HANDSHAKE` (36 Bytes -- Offline Challenge-Response)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `client_nonce` | Random 32-bit nonce generated by client |
| `4..35` | `uint8_t[32]` | `hmac_sha256` | `HMAC-SHA256(secret_bytes, server_challenge_le[8] \|\| client_nonce_le[4])` |

### `0x09` `MSG_WIFI_CONFIG` (100 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0` | `uint8_t` | `wifi_mode` | `0=AUTO_FALLBACK`, `1=AP_ONLY`, `2=STA_ONLY`, `3=AP_STA` |
| `1` | `uint8_t` | `flags` | `bit0: PERSIST_NVS`, `bit1: RECONNECT_NOW` |
| `2..34` | `char[33]` | `ssid` | Null-terminated UTF-8 SSID (unused bytes zero-padded) |
| `35..99` | `char[65]` | `password` | Null-terminated UTF-8 password (unused bytes zero-padded) |

### `0x81` `MSG_TELEMETRY` (16 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `last_ack_seq` | Last **100% completed** motion `seq_id` on Core 1 |
| `4..5` | `int16_t` | `current_x` | Current logical X (`0.01 mm`) |
| `6..7` | `int16_t` | `current_y` | Current logical Y (`0.01 mm`) |
| `8..9` | `int16_t` | `current_z` | Current logical Z (`0.01 mm`) |
| `10` | `uint8_t` | `free_slots` | Ring buffer free slots (`0..32`) |
| `11` | `uint8_t` | `state` | `PlotterSystemState` enum |
| `12` | `uint8_t` | `error_code` | `PlotterErrorCode` enum |
| `13` | `uint8_t` | `status_flags` | `bit0: COIL_X`, `bit1: COIL_Y`, `bit2: COIL_Z`, `bit3: PEN_DOWN`, `bit4: ZEROED`, `bit5: AUTH_OK`, `bit6: OFFLINE_JOB`, `bit7: DRY_RUN` |
| `14..15` | `uint16_t` | `active_delay_us` | Active step delay (`0` if stationary) |

### `0x82` `MSG_CMD_ACK` (8 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `ref_seq_id` | Referenced `seq_id` (or `0` for non-sequenced commands) |
| `4` | `uint8_t` | `acked_msg_type` | Original `msg_type` being acknowledged/rejected |
| `5` | `uint8_t` | `error_code` | `0 = ERR_NONE` on success |
| `6` | `uint8_t` | `free_slots` | Current ring buffer free slots |
| `7` | `uint8_t` | `state` | Current `PlotterSystemState` |

### `0x83` `MSG_CONFIG_REPORT` (48 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0` | `uint8_t` | `protocol_version` | `1` |
| `1` | `uint8_t` | `ring_buffer_capacity` | `32` |
| `2..3` | `uint16_t` | `feature_flags` | `bit0: AUTH_REQ`, `bit1: TFT_HUD`, `bit2: KEYPAD`, `bit3: LITTLEFS`, `bit4: BI_ARC`, `bit5: CHIPTUNE`, `bit6: FW_BACKLASH`, `bit7: WIFI_PROV` |
| `4..7` | `uint32_t` | `fw_version` | `0x00MMmmPP` (e.g., `0x00020000` = `v2.0.0`) |
| `8..11` | `uint32_t` | `boot_id` | Random 32-bit ID generated once at boot (detects silent brownouts!) |
| `12..47` | `ConfigPayload` | `config` | Exact 36-byte layout of `MSG_CONFIG_SET` |

### `0x84` `MSG_PONG` (20 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `ping_id` | Echoed from `MSG_PING` |
| `4..11` | `uint64_t` | `client_time_ms` | Echoed from `MSG_PING` |
| `12..19` | `uint64_t` | `server_uptime_ms` | ESP32 monotonic uptime (`ms`) |

### `0x85` `MSG_AUTH_RESULT` (8 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0` | `uint8_t` | `status` | `0=OK`, `1=INVALID_SIG`, `2=EXPIRED`, `3=REPLAYED_NONCE` |
| `1` | `uint8_t` | `protocol_version` | `1` |
| `2..3` | `uint16_t` | `reserved` | `0` |
| `4..7` | `uint32_t` | `session_ttl_s` | Session validity in seconds (`0` on failure) |

### `0x86` `MSG_AUTH_CHALLENGE` (16 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..7` | `uint64_t` | `server_challenge` | Hardware RNG 64-bit one-time challenge |
| `8..11` | `uint32_t` | `session_ttl_s` | Offered session validity (`s`, e.g., `3600`) |
| `12` | `uint8_t` | `protocol_version` | `1` |
| `13` | `uint8_t` | `auth_mode` | `0=NONE`, `1=HMAC_SHA256` |
| `14..15` | `uint16_t` | `reserved` | `0` |

---

## 6. Enums (`SystemState` & `ErrorCode`)

* **`SystemState`:** `0=BOOTING`, `1=IDLE`, `2=STREAMING`, `3=HOLD_PAUSED`, `4=HOMING`, `5=ERROR`, `6=ESTOP_LATCH`
* **`ErrorCode`:** `0=NONE`, `1=SOFT_LIMIT_EXCEEDED`, `2=BUFFER_OVERRUN`, `3=INVALID_CHECKSUM`, `4=INVALID_FRAME`, `5=UNSUPPORTED_MSG`, `6=INVALID_STATE`, `7=AUTH_REQUIRED`, `8=COMM_TIMEOUT`, `9=THERMAL_SHUTDOWN`, `10=MOTOR_STALL`, `11=CLIENT_BUSY`

---

## 7. Job Streaming, Flow Control & Lossless Recovery

1. **Starting a Job:**
   * Android sends `MSG_SYSTEM(BEGIN_JOB, param)` and waits for `MSG_CMD_ACK(ERR_NONE)`.
   * ESP32 resets `last_ack_seq = 0`, flushes queue, and enters `STATE_STREAMING`.
   * Android streams `MSG_MOTION` with `seq_id = 1, 2, ..., N` (final packet sets `PLOTTER_MFLAG_END_JOB`).
2. **In-Flight Credit Guard (Client MUST enforce):**
   ```text
   in_flight      = last_sent_seq - telemetry.last_ack_seq
   effective_free = min(ring_buffer_capacity - in_flight, telemetry.free_slots)
   ```
   Send at most `min(effective_free - 2, 8)` packets only while `effective_free > 4`.
3. **Wi-Fi Disconnect & Brownout Recovery:**
   * On reconnect, ESP32 sends `MSG_CONFIG_REPORT` (with `boot_id`).
   * **If `boot_id` changed:** ESP32 rebooted (brownout/power cut) and lost physical step coordinates -> Android MUST abort automatic resume and prompt user to re-zero.
   * **If `boot_id` matches and `state == STATE_HOLD_PAUSED`:**
     1. Read `last_ack_seq` from `MSG_TELEMETRY`.
     2. Send `MSG_SYSTEM(FLUSH_QUEUE)` -> wait for `MSG_CMD_ACK`.
     3. Send `MSG_SYSTEM(RESUME)` -> wait for `MSG_CMD_ACK`.
     4. Restart streaming from `seq_id = last_ack_seq + 1` (ESP32 finishes any partially-completed interrupted segment cleanly because coordinates are absolute).
4. **Aborting a Paused Job (`STATE_HOLD_PAUSED` -> `STATE_IDLE`):**
   * Send `MSG_SYSTEM(EMERGENCY_STOP)` followed by `MSG_SYSTEM(CLEAR_ERROR)` (the pen is already lifted in `STATE_HOLD_PAUSED`, and `EMERGENCY_STOP` flushes the queue and clears saved pause height).

---

## 8. Companion HTTP Endpoints (Same Port `8080`) & Offline `.plt` Format

| Method & Path | Response / Behavior |
| :--- | :--- |
| `GET /api/info` | `200 OK` JSON: `{ "name", "fw_version", "protocol_version", "boot_id", "auth_required", "wifi_mode", "ip", "free_heap", "fs_free_bytes" }` |
| `GET /api/files` | `200 OK` JSON array of `.plt` files on LittleFS (`name`, `size`, `packets`, `bounds_x`, `bounds_y`). Protected by `X-Plotter-Auth` if `AUTH_REQUIRED=1`. |
| `POST /api/files?name=<file>.plt` | Raw binary upload (`PlotterFileHeader` + frames). Protected by `X-Plotter-Auth` if `AUTH_REQUIRED=1`. |
| `DELETE /api/files?name=<file>.plt` | Delete `.plt` file (`STATE_IDLE` only). Protected by `X-Plotter-Auth` if `AUTH_REQUIRED=1`. |
| `POST /api/files/run?name=<file>.plt` | Start offline LittleFS playback (`STATE_IDLE` only). Protected by `X-Plotter-Auth` if `AUTH_REQUIRED=1`. |

> **HTTP Auth Header (`X-Plotter-Auth`):** When `auth_required == true`, send `X-Plotter-Auth: <32_HEX_CHAR_128BIT_SECRET>` (the 32-hex-char pairing QR secret, compared in constant time). `GET /api/info` stays public for LAN/SoftAP discovery.

### `.plt` Offline File Header (`PlotterFileHeader`, 16 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `char[4]` | `magic` | ASCII `"PLT1"` (`50 4C 54 31`) |
| `4` | `uint8_t` | `protocol_version` | `1` |
| `5` | `uint8_t` | `flags` | `0` |
| `6..7` | `uint16_t` | `reserved` | `0` |
| `8..11` | `uint32_t` | `packet_count` | Total number of motion/arc frames following header |
| `12..13` | `uint16_t` | `bounds_x` | Maximum X coordinate in file (`0.01 mm`) |
| `14..15` | `uint16_t` | `bounds_y` | Maximum Y coordinate in file (`0.01 mm`) |

---

## 9. Compact Pairing QR Code Format (Fits QR Version 4 on 128x160 ST7735)

```text
PLT1|<IP_OR_HOST>|<PORT>|<32_HEX_CHAR_128BIT_SECRET>
```
Example (54 bytes, fits QR Version 4 ECC-L at `3px/module` = `99x99 px`):
```text
PLT1|192.168.4.1|8080|A8F4B92C11E03D7A9C44B20F6E81A5C3
```

---

## 10. CRC-8/SMBUS Reference & Golden Test Vectors

* **Parameters:** `poly = 0x07`, `init = 0x00`, `refin = false`, `refout = false`, `xorout = 0x00`.
* **Vector 1 (Standard Check):** ASCII `"123456789"` (`31 32 33 34 35 36 37 38 39`) -> **`0xF4`**
* **Vector 2 (`MSG_CONFIG_GET`, 5 B):**
  * Data: `55 AA 05 00` -> CRC: **`0x3C`**
  * Wire: `55 AA 05 00 3C`
* **Vector 3 (`MSG_SYSTEM: EMERGENCY_STOP`, 7 B):**
  * Data: `55 AA 04 02 05 00` -> CRC: **`0x84`**
  * Wire: `55 AA 04 02 05 00 84`
* **Vector 4 (`MSG_AUTH_HANDSHAKE` HMAC-SHA256):**
  * Secret (16 B raw): `00112233445566778899AABBCCDDEEFF`
  * `server_challenge` = `0x0102030405060708` (LE: `08 07 06 05 04 03 02 01`), `client_nonce` = `0x11223344` (LE: `44 33 22 11`)
  * Message (12 B): `08 07 06 05 04 03 02 01 44 33 22 11`
  * Expected `hmac_sha256` (32 B): **`DE3B885893D079634E207477F04529CCD798275FEFB327D7D21BF219CE56A88D`**