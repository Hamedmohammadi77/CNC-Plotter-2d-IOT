# ESP32 Firmware (`esp32/`)

Firmware for the 3-axis CNC pen plotter.

## Directories

- `sketch_oct30a/` -- **v1 Working Arduino IDE Prototype** (standalone SoftAP + browser Web Studio).
- `firmware/` -- **v2 Dual-Core ESP32-S3 PlatformIO Firmware** implementing the frozen `api/` v1.1 binary WebSocket protocol.

## Quick Build & Flash (v2 `firmware/`)

```powershell
cd esp32/firmware
pio run                 # Build default env (esp32-s3-core)
pio run -e esp32-s3-full# Build full env (TFT + Keypad + HMAC Auth)
pio run -t upload       # Flash ESP32-S3
pio device monitor      # Serial logs @ 115200 (prints IP, boot_id, QR)
```

## Build Flags (`firmware/platformio.ini` & `firmware/include/board_config.h`)

- `BOARD_PINOUT_V1_PROTOTYPE=1` matches `sketch_oct30a` wiring (`X=15..18, Y=8..11, Z=4..7`); `0` switches to `docs/02` pinout (`X=4..7, Y=15..18, Z=8..11`).
- `PLOTTER_ENABLE_AUTH`, `PLOTTER_ENABLE_TFT_HUD`, `PLOTTER_ENABLE_KEYPAD`, `PLOTTER_ENABLE_CHIPTUNE`.
- Health check over Wi-Fi / SoftAP (`192.168.4.1`): `http://<esp-ip>:8080/api/info`.