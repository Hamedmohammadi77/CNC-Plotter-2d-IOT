> **Canonical Contract Notice (v2):** Wire framing, 16-byte telemetry payload (21-byte framed), and dual-core v2 firmware contracts are defined in [`api/PROTOCOL_SPEC.md`](../../api/PROTOCOL_SPEC.md) and implemented under `esp32/firmware/`.

# 03_ESP32_TASK_CONTRACT.md
# ESP32-S3 Firmware Architecture, Task Contract & Motion Engine
# Target Audience: AI Firmware Engineers (ESP32-S3 / C++ / FreeRTOS / PlatformIO)
# Scope: Multitasking Boundaries, Lock-Free Queues, ISRs & Stepper Control

---

## 1. DUAL-CORE FREERTOS EXECUTION TOPOLOGY

To ensure that network traffic, WebSocket handshakes, and SPI display refreshes **never cause stepping jitter or missed pulses**, tasks are strictly pinned to dedicated CPU cores:

```
┌────────────────────────────────────────────────────────────────────────┐
│                   ESP32-S3 DUAL-CORE CPU ARCHITECTURE                  │
├───────────────────────────────────┬────────────────────────────────────┤
│ CORE 0: Network & UI Daemon       │ CORE 1: Hard Real-Time Motion Core │
│ (Non-deterministic, Async)        │ (Deterministic, High-Priority)     │
├───────────────────────────────────┼────────────────────────────────────┤
│ • Task_Network (Priority: 3)      │ • Task_MotionWorker (Priority: 24) │
│   - Async WebSocket Server        │   - Reads from Ring Buffer         │
│   - Binary Frame Deserializer     │   - 3D Bresenham Step Interpolator │
│   - mDNS Service ("_plotter")     │   - Directional Backlash Injector  │
│   - Enqueues into Ring Buffer     │   - Soft Limit Enforcement         │
│ • Task_DisplayKeypad (Priority: 1)│ • Hardware Timer / RMT ISR         │
│   - 1.8" ST7735 SPI Refresh (10Hz)│   - Microsecond step pulse timing  │
│   - ADC Resistor Ladder Sampling  │   - Drives ULN2003 GPIO lines      │
│   - Telemetry Streamer (20Hz)     │   - 500ms Coil Idle Sleep Watchdog │
└───────────────────────────────────┴────────────────────────────────────┘
                                    │
                                    ▼
       Thread-Safe Ring Buffer (32 Slots) + Atomic State Flags
```

---

## 2. THREAD-SAFE RING BUFFER CONTRACT

Core 0 acts as the **Producer** (parsing network frames). Core 1 acts as the **Consumer** (stepping motors). Communication occurs via a lock-free circular queue.

### Memory Layout & In-Memory Motion Block Struct:

```c
#pragma once
#include <stdint.h>
#include <stdbool.h>

#define RING_BUFFER_CAPACITY 32 // Must be power of 2 for fast masking

typedef struct {
    uint32_t seq_id;        // Packet Sequence ID
    int32_t  dx_steps;      // Relative step count for X (+ or -)
    int32_t  dy_steps;      // Relative step count for Y
    int32_t  dz_steps;      // Relative step count for Z
    uint16_t step_delay_us; // Pulse interval delay (feedrate)
    uint8_t  cmd_type;      // 0x01: Move, 0x02: Rapid, 0x03: PenUp, 0x04: PenDown
    bool     apply_backlash;// True if direction changed from previous block
} MotionBlock_t;

typedef struct {
    MotionBlock_t blocks[RING_BUFFER_CAPACITY];
    volatile uint32_t head; // Producer index (Core 0 writes)
    volatile uint32_t tail; // Consumer index (Core 1 reads)
} MotionRingBuffer_t;

// Inline circular buffer operations (Lock-free single-producer single-consumer)
static inline bool ring_buffer_is_full(const MotionRingBuffer_t* rb) {
    return ((rb->head - rb->tail) >= RING_BUFFER_CAPACITY);
}

static inline bool ring_buffer_is_empty(const MotionRingBuffer_t* rb) {
    return (rb->head == rb->tail);
}

static inline uint32_t ring_buffer_available(const MotionRingBuffer_t* rb) {
    return (RING_BUFFER_CAPACITY - (rb->head - rb->tail));
}
```

---

## 3. CORE 1: MOTION EXECUTION & 3D BRESENHAM ENGINE

The motion engine converts relative target coordinates ($dX, dY, dZ$) into coordinated step pulses so that all axes start and stop simultaneously.

### Bresenham Multi-Axis Algorithm:

```cpp
void execute_bresenham_block(const MotionBlock_t* block) {
    int32_t x_count = abs(block->dx_steps);
    int32_t y_count = abs(block->dy_steps);
    int32_t z_count = abs(block->dz_steps);

    int8_t x_dir = (block->dx_steps >= 0) ? 1 : -1;
    int8_t y_dir = (block->dy_steps >= 0) ? 1 : -1;
    int8_t z_dir = (block->dz_steps >= 0) ? 1 : -1;

    // Find dominant driving axis
    int32_t max_steps = max(x_count, max(y_count, z_count));
    if (max_steps == 0) return;

    int32_t x_err = max_steps / 2;
    int32_t y_err = max_steps / 2;
    int32_t z_err = max_steps / 2;

    for (int32_t i = 0; i < max_steps; i++) {
        // Check for Emergency Stop or Pause Latch
        if (g_system_state == STATE_ESTOP_LATCH || g_system_state == STATE_HOLD_PAUSED) {
            return;
        }

        bool step_x = false, step_y = false, step_z = false;

        x_err -= x_count;
        if (x_err < 0) { x_err += max_steps; step_x = true; }

        y_err -= y_count;
        if (y_err < 0) { y_err += max_steps; step_y = true; }

        z_err -= z_count;
        if (z_err < 0) { z_err += max_steps; step_z = true; }

        // Execute half-step state advances
        if (step_x) advance_motor_phase(AXIS_X, x_dir);
        if (step_y) advance_motor_phase(AXIS_Y, y_dir);
        if (step_z) advance_motor_phase(AXIS_Z, z_dir);

        // Hardware delay (microseconds)
        esp_rom_delay_us(block->step_delay_us);
    }
}
```

---

## 4. 8-STEP HALF-STEPPING SEQUENCE & THERMAL SAFETY

### Phase Advance State Table:
The 28BYJ-48 unipolar stepper requires an 8-state sequence driving ULN2003 inputs `IN1..IN4`:

```c
static const uint8_t HALF_STEP_TABLE[8] = {
    0b0001, // Phase A
    0b0011, // Phase A + B
    0b0010, // Phase B
    0b0110, // Phase B + C
    0b0100, // Phase C
    0b1100, // Phase C + D
    0b1000, // Phase D
    0b1001  // Phase D + A
};

void advance_motor_phase(uint8_t axis, int8_t direction) {
    g_motor_phase_index[axis] = (g_motor_phase_index[axis] + direction + 8) % 8;
    uint8_t bits = HALF_STEP_TABLE[g_motor_phase_index[axis]];
    
    // Write bits to GPIOs for specified axis
    write_motor_pins(axis, bits);
    
    // Update global position tracker (steps)
    g_current_position_steps[axis] += direction;
    
    // Reset thermal sleep timer
    g_last_step_timestamp_ms = esp_timer_get_time() / 1000;
}
```

### 500ms Idle Coil De-energization (Thermal Watchdog):
Must run continuously in the timer check loop:

```c
void check_thermal_sleep_watchdog() {
    uint32_t now_ms = esp_timer_get_time() / 1000;
    if ((now_ms - g_last_step_timestamp_ms) > 500) {
        // De-energize all coils: write 0x00 to all ULN2003 inputs
        deenergize_all_motors();
    }
}
```

---

## 5. CORE 0: TELEMETRY STREAMER & UI REFRESH

### Upstream Telemetry Loop (20 Hz / 50ms Period):
Executed on Core 0 inside `Task_Network`:
1. Read atomic position: `current_x`, `current_y`, `current_z`.
2. Read atomic `last_ack_seq` from Core 1.
3. Compute `free_slots = ring_buffer_available(&g_motion_ring_buffer)`.
4. Construct 16-byte packed binary `TelemetryPacket` (from `01_WIRE_PROTOCOL.proto`).
5. Transmit packet over active WebSocket connection.

### Emergency Stop (E-STOP) Interrupt Rule:
When keypad key `'#'` is pressed or an `E-STOP` packet arrives:
1. Immediately clear `g_motion_ring_buffer.head = g_motion_ring_buffer.tail = 0`.
2. Force `deenergize_all_motors()`.
3. Set `g_system_state = STATE_ESTOP_LATCH`.
4. Update ST7735 screen to solid RED banner: `"EMERGENCY STOPPED"`.
