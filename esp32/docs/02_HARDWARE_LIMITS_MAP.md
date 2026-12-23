> **Canonical Contract Notice (v2):** Pinout profile is selectable via `BOARD_PINOUT_V1_PROTOTYPE` in `esp32/firmware/include/board_config.h` (`1` = v1 prototype wiring, `0` = table below). Axis inversion/swap is runtime-configurable via `axis_invert_mask`.

# 02_HARDWARE_LIMITS_MAP.md
# Hardware Topology, Pinout Allocations & Electrical Constraints
# Target Audience: AI Firmware Engineers (ESP32-S3 / C++ / PlatformIO)
# Scope: Electrical Boundaries, Mechanical Constants & Pin Mappings

---

## 1. ESP32-S3 MASTER GPIO CONFLICT-FREE PINOUT MAP

> **Critical Safety Constraint:** Avoid Octal Flash/PSRAM lines (GPIO 33–37) and Strapping Pins (GPIO 0, 3, 45, 46) during boot. The allocation below is tested conflict-free for standard ESP32-S3-DevKitC-1 boards.

| Subsystem | Signal Name | ESP32-S3 GPIO | Electrical Type | Hardware Function / Target Pin |
| :--- | :--- | :--- | :--- | :--- |
| **Motor X (Horizontal)** | `X_IN1` | **GPIO 4** | Output (Push-Pull)| ULN2003 Driver X - Input 1 |
| | `X_IN2` | **GPIO 5** | Output (Push-Pull)| ULN2003 Driver X - Input 2 |
| | `X_IN3` | **GPIO 6** | Output (Push-Pull)| ULN2003 Driver X - Input 3 |
| | `X_IN4` | **GPIO 7** | Output (Push-Pull)| ULN2003 Driver X - Input 4 |
| **Motor Y (Vertical)** | `Y_IN1` | **GPIO 15** | Output (Push-Pull)| ULN2003 Driver Y - Input 1 |
| | `Y_IN2` | **GPIO 16** | Output (Push-Pull)| ULN2003 Driver Y - Input 2 |
| | `Y_IN3` | **GPIO 17** | Output (Push-Pull)| ULN2003 Driver Y - Input 3 |
| | `Y_IN4` | **GPIO 18** | Output (Push-Pull)| ULN2003 Driver Y - Input 4 |
| **Motor Z (Pen Lift)** | `Z_IN1` | **GPIO 8** | Output (Push-Pull)| ULN2003 Driver Z - Input 1 |
| | `Z_IN2` | **GPIO 9** | Output (Push-Pull)| ULN2003 Driver Z - Input 2 |
| | `Z_IN3` | **GPIO 10** | Output (Push-Pull)| ULN2003 Driver Z - Input 3 |
| | `Z_IN4` | **GPIO 11** | Output (Push-Pull)| ULN2003 Driver Z - Input 4 |
| **1.8" SPI TFT (ST7735)** | `TFT_SCLK` | **GPIO 12** | SPI2 (FSPI) CLK | ST7735 SCL / SCK Pin |
| | `TFT_MOSI` | **GPIO 13** | SPI2 (FSPI) MOSI| ST7735 SDA / MOSI Pin |
| | `TFT_CS` | **GPIO 14** | Output / SPI CS | ST7735 Chip Select |
| | `TFT_DC` | **GPIO 21** | Output (Data/Cmd)| ST7735 A0 / DC Select |
| | `TFT_RST` | **GPIO 47** | Output (Reset) | ST7735 Hardware Reset |
| | `TFT_LED` | **3.3V / VCC** | Power | Backlight Anode (Hardwired) |
| **4x4 Keypad** | `KEYPAD_ADC` | **GPIO 1** | ADC1_CH0 (Analog)| Resistor Ladder Node (Saves 7 GPIOs)|
| **Status Indicator** | `RGB_STATUS` | **GPIO 38** | WS2812 Data | Onboard DevKit RGB LED |

---

## 2. POWER TOPOLOGY & BROWNOUT MITIGATION

```
                     5V / 5A DC Power Supply (Barrel Jack)
                                      │
         ┌────────────────────────────┴────────────────────────────┐
         │                                                         │
         ▼                                                         ▼
┌──────────────────┐                                      ┌──────────────────┐
│ ESP32-S3 Board   │                                      │ ULN2003 Drivers  │
│ 5V / VIN Pin     │                                      │ Power Rails (3x) │
│ (Internal 3.3V   │                                      │ (+ and GND)      │
│  LDO Regulator)  │                                      └────────┬─────────┘
└────────┬─────────┘                                               │
         │                                                         │
   [Clean Logic]                                          [Inductive Motor Loads]
   Current: ~350mA                                        Peak Surge: ~1.2A - 1.5A
         │                                                         │
         └─────────────────── COMMON GROUND ───────────────────────┘
                                     │
                    [ 1000 µF / 16V Electrolytic Cap ]
                    (Directly across motor 5V & GND rails)
```

### Safety Rules:
1. **NEVER** route 5V motor power through the ESP32 board headers.
2. The $1000\,\mu\text{F}$ capacitor is mandatory to clamp back-EMF spikes caused by inductive coil switching on the 28BYJ-48.
3. Common ground between ESP32 and ULN2003 boards must be low-impedance.

---

## 3. MOTOR KINEMATICS & STEP-TO-MILLIMETER MATH

* **Motor Model:** 28BYJ-48 (5V Unipolar, Geared).
* **Gear Reduction Ratio:** ~63.68395:1 (Nominally 64:1).
* **Stride Angle:** $5.625^\circ / 64$ (Half-step mode = 4,096 half-steps per $360^\circ$ output shaft rotation).
* **Pinion Gear Parameters (Default):** Module $M = 1.0$, Number of Teeth $Z = 20$.
  * Pitch Diameter: $D = M \times Z = 20.0\text{ mm}$.
  * Pitch Circumference: $C = \pi \times D \approx 62.83185\text{ mm}$.
* **Steps-per-Millimeter Formula:**
  $$\text{STEPS\_PER\_MM} = \frac{\text{Half-steps per Revolution}}{\text{Pitch Circumference}} = \frac{4096}{62.83185} \approx \mathbf{65.1898} \text{ steps/mm}$$
* **Default Runtime Constants (Editable in firmware/config):**
  * `DEFAULT_STEPS_PER_MM_X` = `65.19f`
  * `DEFAULT_STEPS_PER_MM_Y` = `65.19f`
  * `DEFAULT_STEPS_PER_MM_Z` = `65.19f`

---

## 4. 4x4 KEYPAD: SINGLE-PIN ANALOG RESISTOR LADDER

To preserve GPIO lines for the SPI display and 3 motors, the 16-key matrix uses a resistor divider circuit feeding **GPIO 1 (ADC1_CH0)**:

```
3.3V ───[ 10k Pull-Up ]───┬───► To ESP32 GPIO 1 (ADC1_CH0)
                          │
             [ 4x4 Keypad Matrix with Resistor Ladder ]
                          │
                         GND
```

### 12-Bit ADC Voltage Thresholds (Lookup Table: 0 to 4095 counts):

```c
// ADC reading boundaries (Noise tolerance window: ±80 counts)
typedef struct {
    uint16_t adc_min;
    uint16_t adc_max;
    char key_char;
} KeypadThreshold_t;

static const KeypadThreshold_t KEYPAD_MAP[16] = {
    { 3700, 4095, ' ' }, // Idle / No Key Pressed (Pulled High to 3.3V)
    {  100,  250, '1' }, {  251,  450, '2' }, {  451,  650, '3' }, {  651,  850, 'A' }, // Row 1
    {  851, 1050, '4' }, { 1051, 1250, '5' }, { 1251, 1450, '6' }, { 1451, 1650, 'B' }, // Row 2
    { 1651, 1850, '7' }, { 1851, 2050, '8' }, { 2051, 2250, '9' }, { 2251, 2450, 'C' }, // Row 3
    { 2451, 2650, '*' }, { 2651, 2850, '0' }, { 2851, 3050, '#' }, { 3051, 3350, 'D' }  // Row 4
};
```

* **Functional Key Remapping:**
  * `'A'` $\to$ **Jog Up ($+Y$)** | `'B'` $\to$ **Jog Down ($-Y$)**
  * `'C'` $\to$ **Jog Left ($-X$)** | `'D'` $\to$ **Jog Right ($+X$)**
  * `'*'` $\to$ **Set Zero ($X_0, Y_0$)** | `'#'` $\to$ **Emergency Stop (E-STOP)**

---

## 5. MECHANICAL BOUNDARIES & TRAVEL LIMITS

```
                       Y_MAX (Default: 100.0 mm)
                       ┌────────────────────────┐
                       │                        │
                       │                        │
                       │     DRAWABLE AREA      │
                       │                        │
                       │                        │
(0.0, 0.0) ────────────┴────────────────────────┘ X_MAX (Default: 100.0 mm)
[Work Zero]
```

* **Soft Limit Clamping Invariant:**
  Firmware step generator rejects coordinates where:
  $$X_{\text{target}} < 0.0 \quad \text{or} \quad X_{\text{target}} > X_{\text{MAX\_MM}}$$
  $$Y_{\text{target}} < 0.0 \quad \text{or} \quad Y_{\text{target}} > Y_{\text{MAX\_MM}}$$
* **Z-Axis Travel Invariant:**
  * Pen UP (Transit): $Z = +5.0\text{ mm}$ ($+326\text{ steps}$).
  * Pen DOWN (Surface Draw): $Z = 0.0\text{ mm}$ ($0\text{ steps}$).
  * Pen DOWN (Heavy Pressure / BIC ball compression): $Z = -0.8\text{ mm}$ ($-52\text{ steps}$).
* **Backlash Defaults:**
  * `X_BACKLASH_STEPS` = $22$ half-steps ($\approx 0.34\text{ mm}$).
  * `Y_BACKLASH_STEPS` = $22$ half-steps ($\approx 0.34\text{ mm}$).
