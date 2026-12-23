# Hardware Reality vs. Future Peripherals (`PROTOCOL v2`)

## 1. Real Physical Hardware (`esp32-s3-core`)
The active bench hardware consists **only** of:
- `ESP32-S3-N16R8` DevKitC-1
- `3x 28BYJ-48` 5V unipolar stepper motors (X, Y, rotary Z pen arm)
- `3x ULN2003` Darlington transistor array driver boards
- `1x` 830-tie-point solderless breadboard + jumper wiring
- Onboard `GPIO 38` WS2812 RGB status LED (`ESP32-S3-DevKitC-1 v1.1`; `v1.0` boards use `GPIO 48` - override via `-DPLOTTER_STATUS_RGB_PIN=48`) (blinking blue: unpaired/AP, solid green: connected, teal: streaming, amber: paused/calibrating/homing, red: fault/E-STOP)

| Axis / Function | Prototype (`BOARD_PINOUT_V1_PROTOTYPE=1`) | Alt Reference (`0`) | Notes |
|---|---|---|---|
| X Stepper `IN1..IN4` | `GPIO 15, 16, 17, 18` | `GPIO 4, 5, 6, 7` | Runtime flip via `axis_invert_mask` |
| Y Stepper `IN1..IN4` | `GPIO 8, 9, 10, 11` | `GPIO 15, 16, 17, 18` | Half-step `65.19` steps/mm |
| Z Stepper `IN1..IN4` | `GPIO 4, 5, 6, 7` | `GPIO 8, 9, 10, 11` | Rotary pivot pen arm |
| Status RGB LED | `GPIO 38` | `GPIO 38` | Active in `esp32-s3-core` |

## 2. Excluded / Future Hardware (`esp32-s3-full` & Simulator Showcase)
All additional peripherals are **disabled in `esp32-s3-core`** because the current build lacks a dedicated external 5V high-current PSU (`1000 uF` bulk rail + isolated motor supply). USB/single-rail supply cannot safely sustain 3 motors plus extra peripheral loads simultaneously.

| Peripheral | Reserved GPIOs | Status | Simulator Showcase |
|---|---|---|---|
| `1.8" ST7735` SPI TFT | `12 (SCK), 13 (MOSI), 14 (CS), 21 (DC), 47 (RST)` | Future HW (`PLOTTER_ENABLE_TFT_HUD=0`) | 6-page menu + `PLT1` fallback QR |
| `4x4` Analog Keypad | `1 (ADC1_CH0)` | Future HW (`PLOTTER_ENABLE_KEYPAD=0`) | Interactive 3D keypad + ADC tolerance lab |
| `HW-504` Analog Joystick | Free ADC / digital switch | Future HW | Dual-mode `JOG` <-> `MENU` + `MODE` pod + long-press `SW` |
| `4x` Tactile Push-Buttons | Free GPIOs (`1, 2, 12, 13, 14, 21, 47`) | Future HW | `E-STOP` (red), `Pause/Resume` (amber), `Home` (brass), `Pen` (teal) |
| `INA219` I2C Power Monitor | Future I2C | Dropped / Out of Scope | Replaced by parametric circuit simulations |

## 3. Physical 4-Corner Calibration QR Placement Spec
To run CameraX auto-calibration (`AND-E4` / `AND-U4`), place **4 distinct corner markers strictly outside `[0..max_travel_x, 0..max_travel_y]`** so the pen never collides with them:
- `CAL|TL|120x120` at bed `(-10 mm, +110 mm)` (Top-Left outside paper)
- `CAL|TR|120x120` at bed `(+110 mm, +110 mm)` (Top-Right outside paper)
- `CAL|BL|120x120` at bed `(-10 mm, -10 mm)` (Bottom-Left outside paper)
- `CAL|BR|120x120` at bed `(+110 mm, -10 mm)` (Bottom-Right outside paper)

These `CAL|...` payloads are strictly isolated from `PLT1|<HOST>|<PORT>|<32_HEX_SECRET>` pairing QRs so QR scanners never confuse them.