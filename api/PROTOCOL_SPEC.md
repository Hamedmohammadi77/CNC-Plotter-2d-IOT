# Plotter Binary Wire Protocol Specification (v1)

**Protocol Version:** `1`  
**Byte Order:** Little-Endian (`LE`)  
**Transport:** WebSocket Binary Frames (RFC 6455) & LittleFS `.plt` Offline Streams  
**Supersedes:** Draft conflicts in `docs/01_WIRE_PROTOCOL.proto.md`

---

## 1. Frame Envelope

Every message uses the same self-delimiting binary envelope:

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
| `3` | `uint8_t` | `payload_len` | Byte count `N` of `payload` (`0..240`) |
| `4..4+N-1` | `uint8_t[N]` | `payload` | Packed Little-Endian payload struct |
| `4+N` | `uint8_t` | `crc8` | CRC-8/SMBUS (`poly=0x07`, `init=0x00`) over bytes `0 .. (4+N-1)` |

* **Batching:** A single WebSocket binary message (or `.plt` file) MAY contain 1 or more concatenated frames. Receivers iterate `offset += (5 + payload_len)` until all bytes are consumed.

---

## 2. Units, Coordinate Frame & Ownership Invariants

1. **Coordinate Frame:** Right-hand Cartesian, Work Zero `(0, 0, 0)` at Bottom-Left.
   * `+X`: Right, `+Y`: Up/Forward, `+Z`: Pen UP (away from paper), `-Z`: Pen DOWN (pressure).
2. **Fixed-Point Linear Distance (`int16_t` / `uint16_t`):**
   * Unit = `0.01 mm` (`wire_val = round(mm * 100)`). Range: `-327.68 mm` to `+327.67 mm`.
3. **Fixed-Point Steps-per-mm (`uint16_t`):**
   * Unit = `0.01 steps/mm` (`6519` = `65.19 steps/mm`).
4. **Feedrate (`uint16_t step_delay_us`):**
   * Exact step pulse period in microseconds (`0..65535 us`).
   * `0` = use firmware default delay for that command type.
   * Safety floor: Firmware clamps any non-zero value `< 700 us` to `700 us` (28BYJ-48 5V pull-out limit).
5. **Backlash Ownership (Single Owner = ESP32):**
   * ESP32 firmware tracks physical shaft direction per axis and injects `backlash_steps_x` / `backlash_steps_y` on reversal when `backlash_mode == 1` (default).
   * Android MUST send pure geometric target coordinates and MUST NOT double-compensate unless `backlash_mode == 0`.

---

## 3. Message Type Registry

### Downstream (Client -> ESP32, `magic = 0xAA55`)

| `msg_type` | Name | Payload | Total | Queueing Behavior |
| :--- | :--- | ---: | ---: | :--- |
| `0x01` | `MSG_MOTION` | 14 B | 19 B | Enqueued into Core 1 32-slot ring buffer |
| `0x02` | `MSG_ARC` | 20 B | 25 B | Enqueued (Phase 4 Bi-Arc; returns `ERR_UNSUPPORTED_MSG` if disabled) |
| `0x03` | `MSG_JOG` | 8 B | 13 B | Immediate (accepted ONLY in `STATE_IDLE`) |
| `0x04` | `MSG_SYSTEM` | 2 B | 7 B | Immediate control (`EMERGENCY_STOP` preempts all states) |
| `0x05` | `MSG_CONFIG_GET` | 0 B | 5 B | Immediate -> replies with `MSG_CONFIG_REPORT` |
| `0x06` | `MSG_CONFIG_SET` | 28 B | 33 B | Immediate (accepted in `STATE_IDLE` / `STATE_HOLD_PAUSED`) -> `MSG_CMD_ACK` |
| `0x07` | `MSG_PING` | 12 B | 17 B | Immediate -> replies with `MSG_PONG` |
| `0x08` | `MSG_AUTH_HANDSHAKE` | 44 B | 49 B | Immediate -> replies with `MSG_AUTH_RESULT` |

### Upstream (ESP32 -> Client, `magic = 0xBB55`)

| `msg_type` | Name | Payload | Total | Trigger |
| :--- | :--- | ---: | ---: | :--- |
| `0x81` | `MSG_TELEMETRY` | 16 B | 21 B | Periodic 20 Hz (50 ms), on state change, or on `REQUEST_TELEMETRY` |
| `0x82` | `MSG_CMD_ACK` | 8 B | 13 B | Immediate ACK/NACK for control/config/jog frames, or NACK on any error |
| `0x83` | `MSG_CONFIG_REPORT` | 36 B | 41 B | Sent on connect/auth and in response to `MSG_CONFIG_GET` |
| `0x84` | `MSG_PONG` | 20 B | 25 B | Immediate reply to `MSG_PING` |
| `0x85` | `MSG_AUTH_RESULT` | 8 B | 13 B | Immediate reply to `MSG_AUTH_HANDSHAKE` |

---

## 4. Payload Layouts (All Little-Endian)

### `0x01` `MSG_MOTION` (14 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `seq_id` | Monotonic sequence ID (`1..2^32-1`; `0` reserved) |
| `4` | `uint8_t` | `cmd` | `1=LINEAR_MOVE`, `2=RAPID_MOVE`, `3=PEN_UP`, `4=PEN_DOWN`, `5=DWELL` |
| `5` | `uint8_t` | `flags` | `bit0: Z_FIRST`, `bit1: END_CONTOUR`, `bit2: END_JOB` |
| `6..7` | `int16_t` | `target_x` | Target X in `0.01 mm` (ignored for `PEN_UP`/`PEN_DOWN`/`DWELL`) |
| `8..9` | `int16_t` | `target_y` | Target Y in `0.01 mm` |
| `10..11` | `int16_t` | `target_z` | Target Z in `0.01 mm` (for `PEN_UP`/`PEN_DOWN`, `0x7FFF` = use config default) |
| `12..13` | `uint16_t` | `step_delay_us` | Pulse interval in `us` (`0` = default; for `DWELL`, duration in `ms`) |

### `0x02` `MSG_ARC` (20 Bytes -- Reserved for Phase 4 Bi-Arc)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `seq_id` | Monotonic sequence ID |
| `4` | `uint8_t` | `flags` | `bit0: CLOCKWISE`, `bit1: END_CONTOUR`, `bit2: END_JOB` |
| `5` | `uint8_t` | `reserved` | Must be `0` |
| `6..7` | `int16_t` | `end_x` | Arc endpoint X (`0.01 mm`) |
| `8..9` | `int16_t` | `end_y` | Arc endpoint Y (`0.01 mm`) |
| `10..11` | `int16_t` | `end_z` | Arc endpoint Z (`0.01 mm`) |
| `12..13` | `int16_t` | `center_dx` | Center offset I from start X (`0.01 mm`) |
| `14..15` | `int16_t` | `center_dy` | Center offset J from start Y (`0.01 mm`) |
| `16..17` | `uint16_t` | `step_delay_us` | Pulse interval in `us` (`0` = default draw speed) |
| `18..19` | `uint16_t` | `max_chord_err` | Max chord tolerance in `0.01 mm` (e.g., `5` = `0.05 mm`) |

### `0x03` `MSG_JOG` (8 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `int32_t` | `step_delta` | Signed half-steps (`+` forward, `-` backward) |
| `4..5` | `uint16_t` | `step_delay_us` | Pulse interval in `us` (`0` = default jog speed) |
| `6` | `uint8_t` | `axis` | `0=X`, `1=Y`, `2=Z` |
| `7` | `uint8_t` | `flags` | `bit0: BYPASS_SOFT_LIMITS` (for manual calibration/zeroing) |

### `0x04` `MSG_SYSTEM` (2 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0` | `uint8_t` | `action` | `1=SET_ZERO`, `2=HOME`, `3=PAUSE`, `4=RESUME`, `5=EMERGENCY_STOP`, `6=CLEAR_ERROR`, `7=FLUSH_QUEUE`, `8=DEENERGIZE`, `9=PLAY_JINGLE`, `10=REQUEST_TELEMETRY` |
| `1` | `uint8_t` | `param` | Optional modifier (e.g. jingle ID; `0` otherwise) |

### `0x06` `MSG_CONFIG_SET` (28 Bytes)
| Offset | Type | Field | Default | Notes |
| :--- | :--- | :--- | :--- | :--- |
| `0` | `uint8_t` | `flags` | `0x03` | `bit0: PERSIST_NVS`, `bit1: APPLY_NOW` |
| `1` | `uint8_t` | `backlash_mode` | `1` | `0=DISABLED`, `1=FIRMWARE_COMPENSATE` |
| `2..3` | `uint16_t` | `backlash_steps_x` | `22` | Half-steps injected on X reversal |
| `4..5` | `uint16_t` | `backlash_steps_y` | `22` | Half-steps injected on Y reversal |
| `6..7` | `uint16_t` | `default_draw_delay_us` | `1500` | Default `LINEAR_MOVE` delay (`us`) |
| `8..9` | `uint16_t` | `default_rapid_delay_us` | `1000` | Default `RAPID_MOVE` delay (`us`) |
| `10..11` | `uint16_t` | `default_z_delay_us` | `2000` | Default Z pen lift/drop delay (`us`) |
| `12..13` | `int16_t` | `z_up_pos` | `+500` | Default pen-up height (`+5.00 mm`) |
| `14..15` | `int16_t` | `z_down_pos` | `0` | Default pen-down surface (`0.00 mm`) |
| `16..17` | `uint16_t` | `max_travel_x` | `10000` | Soft limit X max (`100.00 mm`) |
| `18..19` | `uint16_t` | `max_travel_y` | `10000` | Soft limit Y max (`100.00 mm`) |
| `20..21` | `uint16_t` | `steps_per_mm_x_x100` | `6519` | `65.19` half-steps/mm |
| `22..23` | `uint16_t` | `steps_per_mm_y_x100` | `6519` | `65.19` half-steps/mm |
| `24..25` | `uint16_t` | `steps_per_mm_z_x100` | `6519` | `65.19` half-steps/mm |
| `26..27` | `uint16_t` | `coil_idle_timeout_ms` | `500` | Thermal idle coil cutoff (`ms`) |

### `0x07` `MSG_PING` (12 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `ping_id` | Echoed in `MSG_PONG` |
| `4..11` | `uint64_t` | `client_time_ms` | Client monotonic timestamp (`ms`) |

### `0x08` `MSG_AUTH_HANDSHAKE` (44 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..7` | `uint64_t` | `timestamp_s` | Unix epoch seconds |
| `8..11` | `uint32_t` | `nonce` | Random 32-bit nonce |
| `12..43` | `uint8_t[32]` | `hmac_sha256` | `HMAC-SHA256(secret, bytes[0..11])` |

### `0x81` `MSG_TELEMETRY` (16 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `last_ack_seq` | Last **completed** motion `seq_id` on Core 1 |
| `4..5` | `int16_t` | `current_x` | Current logical X (`0.01 mm`) |
| `6..7` | `int16_t` | `current_y` | Current logical Y (`0.01 mm`) |
| `8..9` | `int16_t` | `current_z` | Current logical Z (`0.01 mm`) |
| `10` | `uint8_t` | `free_slots` | Ring buffer free slots (`0..32`) |
| `11` | `uint8_t` | `state` | `SystemState` enum |
| `12` | `uint8_t` | `error_code` | `ErrorCode` enum |
| `13` | `uint8_t` | `status_flags` | `bit0: COIL_X`, `bit1: COIL_Y`, `bit2: COIL_Z`, `bit3: PEN_DOWN`, `bit4: ZEROED`, `bit5: AUTH_OK` |
| `14..15` | `uint16_t` | `active_delay_us` | Active step delay (`0` if stationary) |

### `0x82` `MSG_CMD_ACK` (8 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0..3` | `uint32_t` | `ref_seq_id` | Referenced `seq_id` (or `0` for non-sequenced commands) |
| `4` | `uint8_t` | `acked_msg_type` | Original `msg_type` being acknowledged/rejected |
| `5` | `uint8_t` | `error_code` | `0 = ERR_NONE` on success |
| `6` | `uint8_t` | `free_slots` | Current ring buffer free slots |
| `7` | `uint8_t` | `state` | Current `SystemState` |

### `0x83` `MSG_CONFIG_REPORT` (36 Bytes)
| Offset | Type | Field | Notes |
| :--- | :--- | :--- | :--- |
| `0` | `uint8_t` | `protocol_version` | `1` |
| `1` | `uint8_t` | `ring_buffer_capacity` | `32` |
| `2..3` | `uint16_t` | `feature_flags` | `bit0: AUTH_REQ`, `bit1: TFT_HUD`, `bit2: KEYPAD`, `bit3: LITTLEFS`, `bit4: BI_ARC`, `bit5: CHIPTUNE`, `bit6: FW_BACKLASH` |
| `4..7` | `uint32_t` | `fw_version` | `0x00MMmmPP` (e.g. `0x00020000` = `v2.0.0`) |
| `8..35` | `ConfigPayload` | `config` | Exact 28-byte layout of `MSG_CONFIG_SET` |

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
| `4..7` | `uint32_t` | `session_ttl_s` | Remaining validity (`s`), `0` on failure |

---

## 5. Enums (`SystemState` & `ErrorCode`)

### `SystemState`
* `0`: `STATE_BOOTING`
* `1`: `STATE_IDLE`
* `2`: `STATE_STREAMING`
* `3`: `STATE_HOLD_PAUSED`
* `4`: `STATE_HOMING`
* `5`: `STATE_ERROR`
* `6`: `STATE_ESTOP_LATCH`

### `ErrorCode`
* `0`: `ERR_NONE`
* `1`: `ERR_SOFT_LIMIT_EXCEEDED`
* `2`: `ERR_BUFFER_OVERRUN`
* `3`: `ERR_INVALID_CHECKSUM`
* `4`: `ERR_INVALID_FRAME`
* `5`: `ERR_UNSUPPORTED_MSG`
* `6`: `ERR_INVALID_STATE`
* `7`: `ERR_AUTH_REQUIRED`
* `8`: `ERR_COMM_TIMEOUT`
* `9`: `ERR_THERMAL_SHUTDOWN`
* `10`: `ERR_MOTOR_STALL`

---

## 6. Flow Control & Lossless Recovery Rules

1. **No Per-Packet Motion ACKs:** `MSG_MOTION` packets do not emit `MSG_CMD_ACK` on success (only on error). Flow control is driven by 20 Hz `MSG_TELEMETRY`.
2. **In-Flight Credit Guard (Client MUST enforce):**
   ```text
   in_flight      = last_sent_seq - telemetry.last_ack_seq
   effective_free = min(ring_buffer_capacity - in_flight, telemetry.free_slots)
   ```
   Send a burst of at most `min(effective_free - 2, 8)` packets only while `effective_free > 4`.
3. **Wi-Fi Disconnect Recovery:**
   * On connection loss during `STATE_STREAMING`, ESP32 lifts pen (`z_up_pos`), transitions to `STATE_HOLD_PAUSED`, and preserves `last_ack_seq` + current `(X, Y)` coordinates.
   * On reconnect, Android sends `MSG_SYSTEM(REQUEST_TELEMETRY)`, reads `last_ack_seq`, flushes stale queued packets with `MSG_SYSTEM(FLUSH_QUEUE)`, sends `MSG_SYSTEM(RESUME)`, and restarts streaming from `seq_id = last_ack_seq + 1`.

---

## 7. CRC-8/SMBUS Reference & Test Vectors

* **Algorithm:** Polynomial `0x07`, Initial `0x00`, Reflect In/Out `false`, XOR Out `0x00`.
* **Standard Check Vector:** ASCII `"123456789"` (`[31 32 33 34 35 36 37 38 39]`) -> **`0xF4`**.
* **Protocol Frame Vector (`MSG_CONFIG_GET`):**
  * Header + empty payload: `55 AA 05 00`
  * Computed CRC-8: **`0x3C`**
  * Complete 5-byte frame on wire: `55 AA 05 00 3C`