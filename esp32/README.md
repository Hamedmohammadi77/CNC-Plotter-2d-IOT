# ESP32 Firmware (`esp32/`)

Firmware and hardware documentation for the 3-axis CNC pen plotter.

## Directories

- `firmware/` -- **v2 Dual-Core ESP32-S3 PlatformIO Firmware** implementing frozen `api/` v1.1.
- `sketch_oct30a/` -- **v1 Working Arduino IDE Prototype** (standalone SoftAP + browser Web Studio).
- `docs/` -- [`02_HARDWARE_LIMITS_MAP.md`](docs/02_HARDWARE_LIMITS_MAP.md) and [`03_ESP32_TASK_CONTRACT.md`](docs/03_ESP32_TASK_CONTRACT.md).

## Quick Build & Flash (v2 `firmware/`)

```powershell
cd esp32/firmware
pio run                  # Default env: esp32-s3-core (v1 pinout, auth/TFT/keypad OFF)
pio run -e esp32-s3-full # Full env: docs/02 pinout, auth + TFT + keypad ON
pio run -t upload
pio device monitor       # 115200 baud (prints SSID, WS/HTTP URLs, boot_id, QR)
```

## Notes

- Pinout profile macro: `BOARD_PINOUT_V1_PROTOTYPE` (`1` = `X:15..18, Y:8..11, Z:4..7`; `0` = `X:4..7, Y:15..18, Z:8..11`).
- Runtime axis flip/swap: `axis_invert_mask` via `MSG_CONFIG_SET` (no reflash needed).
- Health check: `http://<esp-ip>:8080/api/info` (default SoftAP IP: `192.168.4.1`).