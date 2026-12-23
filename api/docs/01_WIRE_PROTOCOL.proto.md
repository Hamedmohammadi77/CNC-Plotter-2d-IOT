> **Canonical Contract Notice (SUPERSEDED):** Historical draft only. Use [`api/PROTOCOL_SPEC.md`](../PROTOCOL_SPEC.md) and [`api/include/plotter_protocol.h`](../include/plotter_protocol.h) (PROTOCOL_VERSION = 2).

// ============================================================================
// 01_WIRE_PROTOCOL.proto
// Master Wire Protocol & Data Serialization Specification
// Single Source of Truth for Android <-> ESP32-S3 WebSocket Communication
// ============================================================================

syntax = "proto3";

package plotter.protocol;

option java_package = "com.plotter.protocol";
option java_multiple_files = true;

// ============================================================================
// 1. ENUMS & CONSTANTS
// ============================================================================

enum CommandType {
  CMD_UNKNOWN        = 0;
  CMD_LINEAR_MOVE    = 1;  // Interpolated coordinated XYZ move
  CMD_RAPID_MOVE     = 2;  // High-speed non-drawing travel move
  CMD_PEN_UP         = 3;  // Retract pen to SAFE_Z height
  CMD_PEN_DOWN       = 4;  // Lower pen to WORK_Z / contact depth
  CMD_SET_ZERO       = 5;  // Force current physical location as (0, 0, 0)
  CMD_HOMING_CYCLE   = 6;  // Run automated limit-seek sequence
  CMD_EMERGENCY_STOP = 7;  // Cut motor power immediately; abort current queue
  CMD_PAUSE          = 8;  // Hold current position; do not flush buffer
  CMD_RESUME         = 9;  // Resume motion from current hold coordinate
  CMD_CLEAR_ERROR    = 10; // Reset error state and re-arm motion engine
}

enum SystemState {
  STATE_BOOTING      = 0;  // Peripherals initializing
  STATE_IDLE         = 1;  // Ready to accept commands / jog
  STATE_STREAMING    = 2;  // Actively executing motion queue
  STATE_HOLD_PAUSED  = 3;  // Paused mid-print; pen elevated; buffer preserved
  STATE_HOMING       = 4;  // Executing boundary calibration
  STATE_ERROR        = 5;  // Motion halted due to invariant fault
  STATE_ESTOP_LATCH  = 6;  // Hardware E-stop triggered; requires manual reset
}

enum ErrorCode {
  ERR_NONE               = 0;
  ERR_SOFT_LIMIT_EXCEEDED= 1;  // Coordinate outside [0, MAX_TRAVEL]
  ERR_BUFFER_OVERRUN     = 2;  // Packet sent while free buffer slots == 0
  ERR_INVALID_CHECKSUM   = 3;  // Corrupted frame
  ERR_MOTOR_STALL        = 4;  // Stall detected (if sensor equipped)
  ERR_COMM_TIMEOUT       = 5;  // Keepalive heartbeat lost during motion
  ERR_THERMAL_SHUTDOWN   = 6;  // Coils shut off due to excessive continuous draw
}

// ============================================================================
// 2. DOWNSTREAM: ANDROID -> ESP32 MESSAGES
// ============================================================================

// Top-level envelope sent from Android to ESP32
message ClientMessage {
  uint32 magic_header = 1;     // Fixed sync word: 0x5AA5 (23205 decimal)
  
  oneof payload {
    MotionCommand motion = 2;
    JogCommand jog       = 3;
    ConfigCommand config = 4;
    SystemCommand system = 5;
    Ping ping            = 6;
  }
}

// Fixed-point linear motion instruction
message MotionCommand {
  uint32 seq_id     = 1;  // Monotonically increasing ID (0, 1, 2, ... 2^32-1)
  CommandType type  = 2;  // Move type (LINEAR_MOVE, RAPID_MOVE, PEN_UP, etc.)
  
  // Coordinates encoded in fixed-point hundredths of a millimeter:
  // Wire_Value = round(Actual_MM * 100). Range: [-32768, +32767] (±327.67 mm)
  sint32 target_x   = 3;
  sint32 target_y   = 4;
  sint32 target_z   = 5;  // 0 = touch surface; positive = lifted; negative = pressure
  
  uint32 feedrate   = 6;  // Delay interval in microseconds between step pulses
  uint32 flags      = 7;  // Bitfield: [bit 0: force Z first, bit 1: end of contour]
}

// Real-time manual jog (bypasses ring buffer, executes only when STATE_IDLE)
message JogCommand {
  uint32 axis       = 1;  // 0 = X, 1 = Y, 2 = Z
  sint32 step_count = 2;  // Signed microsteps (+ forward, - backward)
  uint32 feedrate   = 3;  // Pulse interval in microseconds
}

// Runtime mechanical & calibration overrides
message ConfigCommand {
  float steps_per_mm_x = 1; // Pulses per millimeter (default: 64.0)
  float steps_per_mm_y = 2;
  float steps_per_mm_z = 3;
  float max_travel_x_mm= 4; // Soft limit maximums (default: 100.0)
  float max_travel_y_mm= 5;
  uint32 backlash_x    = 6; // Deadband compensation step count
  uint32 backlash_y    = 7;
}

message SystemCommand {
  CommandType action = 1; // CMD_PAUSE, CMD_RESUME, CMD_EMERGENCY_STOP, etc.
}

message Ping {
  uint32 ping_id     = 1;
  uint64 send_time_ms= 2;
}

// ============================================================================
// 3. UPSTREAM: ESP32 -> ANDROID TELEMETRY
// ============================================================================

// Top-level envelope streamed from ESP32 to Android (Broadcast at 20 Hz)
message ServerMessage {
  uint32 magic_header = 1; // Fixed sync word: 0x5BB5 (23477 decimal)
  
  oneof payload {
    TelemetryPacket telemetry = 2;
    Pong pong                 = 3;
    ConfigReport config_dump  = 4;
  }
}

message TelemetryPacket {
  uint32 last_ack_seq      = 1; // Sequence ID of last successfully completed move
  
  // Real-time toolhead coordinates in 0.01 mm units
  sint32 current_x         = 2;
  sint32 current_y         = 3;
  sint32 current_z         = 4;
  
  uint32 free_buffer_slots = 5; // Available queue capacity (0 to 32)
  SystemState state        = 6; // Current state machine mode
  ErrorCode error          = 7; // Active fault code (ERR_NONE if operational)
  uint32 active_feedrate   = 8; // Current motor stepping speed
  uint32 coil_active_mask  = 9; // Bitmask of currently energized motor phases
}

message Pong {
  uint32 pong_id           = 1;
  uint64 client_time_ms    = 2;
  uint64 server_time_ms    = 3;
}

message ConfigReport {
  ConfigCommand current_config = 1;
}

// ============================================================================
// 4. ZERO-DEPENDENCY PACKED BINARY EQUIVALENT (C / KOTLIN FAST PATH)
// ============================================================================
// For direct binary frame transfer without compiling NanoPB on the ESP32:
//
// [DOWNSTREAM MOTION PACKET: EXACTLY 16 BYTES]
// Byte Offset | Type     | Field Name       | Notes
// ----------------------------------------------------------------------------
//  0..1       | uint16_t | magic_header     | 0xAA55 (Sync signature)
//  2          | uint8_t  | cmd_type         | CommandType enum
//  3          | uint8_t  | flags            | Reserved bitfield
//  4..7       | uint32_t | seq_id           | Monotonic Sequence ID
//  8..9       | int16_t  | target_x         | Fixed-point 0.01 mm (-327.68 to +327.67)
//  10..11     | int16_t  | target_y         | Fixed-point 0.01 mm
//  12..13     | int16_t  | target_z         | Fixed-point 0.01 mm
//  14         | uint8_t  | feedrate_div     | Step delay: (feedrate_div * 10) microseconds
//  15         | uint8_t  | crc8             | CRC-8 (Polynomial: 0x07, Init: 0x00)
//
// [UPSTREAM TELEMETRY PACKET: EXACTLY 16 BYTES]
// Byte Offset | Type     | Field Name       | Notes
// ----------------------------------------------------------------------------
//  0..1       | uint16_t | magic_header     | 0xBB55 (Sync signature)
//  2..5       | uint32_t | last_ack_seq     | Last completed Sequence ID
//  6..7       | int16_t  | current_x        | Fixed-point 0.01 mm
//  8..9       | int16_t  | current_y        | Fixed-point 0.01 mm
//  10..11     | int16_t  | current_z        | Fixed-point 0.01 mm
//  12         | uint8_t  | free_slots       | Ring buffer available depth (0 to 32)
//  13         | uint8_t  | state            | SystemState enum
//  14         | uint8_t  | error_code       | ErrorCode enum
//  15         | uint8_t  | crc8             | CRC-8 (Polynomial: 0x07, Init: 0x00)
// ============================================================================
