> **Canonical Contract Notice (v2):** Wire format (`PROTOCOL_VERSION = 2`), pinout switching (`BOARD_PINOUT_V1_PROTOTYPE`), ESP32-owned backlash, plain `ws://<ip>:8080/ws` + TOFU/HMAC-SHA256 auth, and `65.19 steps/mm` defaults are defined in [`api/PROTOCOL_SPEC.md`](../api/PROTOCOL_SPEC.md). Where this draft differs, `api/PROTOCOL_SPEC.md` wins.


# 00_SYSTEM_INVARIANTS.md
# Master System Architecture & Invariants Specification
# Target Audience: AI Coding Agents (Cursor / Windsurf / LLM Engineers)
# Scope: Full System (Android App <-> ESP32-S3 Firmware <-> 3-Axis CNC Plotter)

---

## 1. SYSTEM IDENTITY & CORE DIVISION OF RESPONSIBILITIES

```
┌────────────────────────────────────────────────────────────────────────┐
│                        ANDROID MOBILE (THE BRAIN)                      │
│  • 100% of Image Processing, Vectorization & Generative Art Engines    │
│  • Path Optimization: TSP Reordering, Backlash Offsets, Decimation     │
│  • Network Streamer: Credit-Based Sliding-Window Flow Control          │
│  • UI/UX: Jetpack Compose, Live Digital Twin Canvas, Calibration Wards │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │ Secure WebSocket (WSS) / Binary Frames
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                      ESP32-S3 FIRMWARE (THE MUSCLE)                    │
│  • Core 0: Network Stack, WebSocket Server, Ring Buffer Producer       │
│  • Core 1: Deterministic Real-Time Step Pulse Generator (RMT/Timers)   │
│  • Peripherals: 1.8" ST7735 SPI Display HUD, Analog Resistor Keypad    │
│  • Safety: Soft-Limit Clamping, 500ms Idle Coil De-energization        │
└───────────────────────────────────┬────────────────────────────────────┘
                                    │ 8-Step Half-Stepping Sequence
                                    ▼
┌────────────────────────────────────────────────────────────────────────┐
│                   PHYSICAL HARDWARE (THE EXECUTOR)                     │
│  • Actuators: 3x 28BYJ-48 5V Geared Stepper Motors (64:1 reduction)    │
│  • Drivers: 3x ULN2003 Darlington Transistor Arrays                    │
│  • End-Effector: Single Standard BIC Ballpoint Pen on Paper (No Swap)  │
└────────────────────────────────────────────────────────────────────────┘
```

### Absolute Architectural Rule for AI Agents:
* **NO heavy math on the ESP32.** The ESP32 MUST NOT compute curves, parse SVG/G-code strings, or optimize paths.
* **The ESP32 is a consumer.** It receives pre-calculated, discrete Cartesian coordinate packets, pushes them into a local ring buffer, and executes step timings deterministically.

---

## 2. COORDINATE FRAME & MATHEMATICAL CONVENTIONS

* **Coordinate System:** Standard Cartesian Right-Hand 2D Grid ($X, Y$) with independent vertical axis ($Z$).
* **Origin Point $(0, 0, 0)$:** Work Zero (Home). Located at the mechanical minimum of travel (Bottom-Left).
* **Positive Directions:**
  * $+X$: Carriage moves Right.
  * $+Y$: Rail moves Forward/Upward.
  * $+Z$: Pen moves UP (Away from paper surface).
  * $-Z$: Pen moves DOWN (Contacting paper surface).
* **Wire Protocol Units (Fixed-Point):**
  * Linear Distance: Stored as `int16_t` in **hundredths of a millimeter ($0.01\text{ mm}$)**.
  * Formula: $\text{Value on Wire} = \text{round}(\text{Millimeters} \times 100)$.
  * Example: $12.45\text{ mm} \longrightarrow 1245$. Max addressable range: $\pm 327.67\text{ mm}$.
* **Time & Feedrate Units:**
  * Step Delays: Stored as `uint16_t` in **microseconds ($\mu\text{s}$)** per step interval.

---

## 3. CONFIGURABLE SYSTEM PARAMETERS (DYNAMIC DEFAULTS)

> **Agent Directive:** Treat these values as mutable defaults. Design all modules so these constants can be overwritten at runtime via config packets or header definitions.

```ini
[MECHANICAL_DEFAULTS]
DEFAULT_X_MAX_MM          = 100.0   ; Maximum physical travel along X in mm
DEFAULT_Y_MAX_MM          = 100.0   ; Maximum physical travel along Y in mm
DEFAULT_Z_LIFT_MM         = 5.0     ; Pen travel height above paper
DEFAULT_Z_DRAW_MM         = 0.0     ; Pen contact height on paper
DEFAULT_STEPS_PER_MM_X    = 64.0    ; Microsteps per mm (to be tuned via calibration)
DEFAULT_STEPS_PER_MM_Y    = 64.0    ; Microsteps per mm
DEFAULT_STEPS_PER_MM_Z    = 64.0    ; Microsteps per mm
DEFAULT_BACKLASH_STEPS_X  = 20      ; Deadband steps to inject on X direction reversal
DEFAULT_BACKLASH_STEPS_Y  = 20      ; Deadband steps to inject on Y direction reversal

[ELECTRICAL_PIN_DEFAULTS]
; ESP32-S3 default pinout (Overridable in hardware mapping file)
MOTOR_X_PIN_1             = 4
MOTOR_X_PIN_2             = 5
MOTOR_X_PIN_3             = 6
MOTOR_X_PIN_4             = 7

MOTOR_Y_PIN_1             = 15
MOTOR_Y_PIN_2             = 16
MOTOR_Y_PIN_3             = 17
MOTOR_Y_PIN_4             = 18

MOTOR_Z_PIN_1             = 8
MOTOR_Z_PIN_2             = 9
MOTOR_Z_PIN_3             = 10
MOTOR_Z_PIN_4             = 11

TFT_SPI_SCK               = 12
TFT_SPI_MOSI              = 13
TFT_SPI_CS                = 14
TFT_SPI_DC                = 21
TFT_SPI_RST               = 47

KEYPAD_ANALOG_ADC_PIN     = 1       ; Single ADC pin using resistor ladder

[BUFFER_AND_FLOW_LIMITS]
ESP32_RING_BUFFER_SLOTS   = 32      ; Max motion blocks held in ESP32 RAM
FLOW_WINDOW_RESEND_THRESH = 8       ; Android holds transmission when free slots < 8
TELEMETRY_BROADCAST_HZ    = 20      ; ESP32 sends status packet every 50ms
COIL_IDLE_TIMEOUT_MS      = 500     ; Cut power to ULN2003 after 500ms inactivity
```

---

## 4. SYSTEM STATE MACHINE & LIFECYCLE

```
 ┌─────────────────┐
 │   0. BOOTING    │ ──► Initialize Peripherals (TFT, Keypad, GPIOs, LittleFS)
 └────────┬────────┘
          ▼
 ┌─────────────────┐
 │  1. DISCOVERY   │ ──► Start Wi-Fi/AP + mDNS ("_plotter._tcp.local") + WS Server
 └────────┬────────┘
          ▼
 ┌─────────────────┐
 │ 2. READY / IDLE │ ◄── [Wait for Handshake / Manual D-Pad Jogging / Zeroing]
 └────────┬────────┘
          │ (Stream Started by Android)
          ▼
 ┌─────────────────┐
 │  3. STREAMING   │ ──► Core 0 enqueues binary packets; Core 1 steps motors
 └────────┬────────┘
          ├──► (Buffer Full / Low Credit) ──► Pause sending, wait for ACK
          ├──► (Wi-Fi Dropped / Timeout)  ──► State: PAUSED_HOLD (Pen lifts, holds pos)
          ├──► (Esc / STOP Command)       ──► State: EMERGENCY_STOP (Cut all power)
          ▼
 ┌─────────────────┐
 │  4. COMPLETED   │ ──► Lift Pen, Return to (0,0), Play Coil Melody, State -> IDLE
 └─────────────────┘
```

---

## 5. ABSOLUTE HARDWARE & SAFETY INVARIANTS

1. **Soft Limit Clamping:**
   * Firmware must reject or clamp any target coordinate outside $[0, \text{MAX\_TRAVEL}]$.
   * If a command attempts to drive $X < 0$ or $X > X_{\max}$, clamp execution to boundary and set `ERROR_SOFT_LIMIT` in the telemetry frame.
2. **Thermal Fire & Warp Prevention:**
   * 28BYJ-48 stepper coils must NEVER remain continuously energized when stationary.
   * If no step pulse is executed for $500\text{ ms}$, the motion ISR must write `LOW` to all 4 phase pins of all 3 axes (`0x00` to ULN2003 inputs).
3. **Deterministic Half-Stepping Table:**
   * The stepper sequence must strictly follow the standard 8-step half-step progression:
     * Step 0: `B0001` (A)
     * Step 1: `B0011` (AB)
     * Step 2: `B0010` (B)
     * Step 3: `B0110` (BC)
     * Step 4: `B0100` (C)
     * Step 5: `B1100` (CD)
     * Step 6: `B1000` (D)
     * Step 7: `B1001` (DA)
4. **Pen-Safe Transitions:**
   * Any travel motion between discontinuous vector segments must strictly enforce:
     1. Command Pen Lift ($Z = \text{LIFT\_HEIGHT}$).
     2. Wait for $Z$ motion complete.
     3. Rapid transit to new $(X, Y)$ coordinate.
     4. Lower Pen ($Z = \text{DRAW\_HEIGHT}$).
     5. Resume contour execution.

---

## 6. AGENT IMPLEMENTATION DIRECTIVES

When generating code for any module:
* **For Android:** Write idiomatic Kotlin using Jetpack Compose, Kotlin Coroutines, Flow, and clean StateFlow patterns. Isolate all math into pure domain use cases.
* **For ESP32:** Write clean, modular C++ (PlatformIO / ESP-IDF compatible). Strictly isolate Core 0 tasks (Network/Display) from Core 1 tasks (Hardware Stepping Timer ISR).
* **No External Cloud Dependencies for Core Functionality:** The plotter must function completely over local Wi-Fi or direct Access Point mode without an active internet connection.


