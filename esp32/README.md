# ESP32 Firmware (`esp32/`)

Firmware and hardware documentation for the 3-axis CNC pen plotter (`PROTOCOL_VERSION = 2`).

## Directories
- `firmware/` -- Dual-core ESP32-S3 PlatformIO firmware (`TOFU + HMAC-SHA256`, 64-nonce replay window, 5-fail backoff, `GPIO 38` RGB LED, NVS v2 CRC, LittleFS atomic `.tmp` + full-file CRC + `.meta`, `MSG_DEBUG_TELEM`, `CAL_*`, Serial `PAIR_RESET`).
- `sketch_oct30a/` -- Legacy v1 Arduino IDE fallback (unauthenticated HTTP :80, 2048 full-step vs 4096 half-step, no soft-limit validation on raw pen nudge; WPA2 default SoftAP passphrase).
- `docs/` -- `02_HARDWARE_LIMITS_MAP.md` and `03_ESP32_TASK_CONTRACT.md`.

## Quick Build & Flash (`firmware/`)
```powershell
cd esp32/firmware
pio run                  # Default: esp32-s3-core (headless real HW, auth + GPIO 38 LED ON, TFT/keypad OFF)
pio run -e esp32-s3-full # Reference: docs/02 pinout, auth + TFT + keypad + LED ON
pio run -t upload
pio device monitor       # 115200 baud (send PAIR_RESET to clear TOFU owner)
# Override default SoftAP password via -DPLOTTER_SOFTAP_PASSWORD and use -DPLOTTER_STATUS_RGB_PIN=48 on DevKitC-1 v1.0.
```