# Windows ESP32-S3 Simulator v2 & 5-Page Showcase (`simulator/`)

All-TS virtual ESP32-S3 implementing `api/PROTOCOL_SPEC.md` `PROTOCOL_VERSION = 2`.

## Dual-Port Hardened Design
- **ESP32 Endpoint (`0.0.0.0:8080`)**: `/ws` (single-client binary WS), `/api/info` (minimized pre-auth), `/api/goto?x=&y=`, `/api/files[?meta=1]`, `/api/files/meta`, `/api/files/run`. CORS restricted to localhost origins.
- **Monitor Channel (`127.0.0.1:8081`)**: Enforces localhost `Origin` check (with `CSWSH` demo toggle in `Security Lab`).

## 5 Showcase Pages
1. **`3D Twin` (Live paired to Android):** Physical vs commanded gantry, 4 corner `CAL|120x120` QRs, `Electrical Flow` & `Data Flow` 3D overlays (lightweight under software GL), `Debug Telemetry (0x87)`, fake calibration fault injection, plus badged *"Simulated / Future HW Plan"* showcase (`ST7735` 6-page menu, dual-mode `HW-504` + `MODE` pod + long-press `SW`, `4x4` keypad, `4` tactile buttons, `GPIO 38` RGB LED).
2. **`Pipeline Story` (Standalone + Live):** 11-stage animated trace with built-in 8-packet house job (`Play/Pause/Step/Speed`) and live Android mode.
3. **`Security Lab` (Standalone):** Passive `ws://` vs AEAD view, `HMAC-SHA256` Byte X-Ray + constant-time compare, `TOFU` vs hijacker vs hardcoded-key, 64-nonce `Replay`, `5x Brute-Force`, `Bit-Flip` vs `Tamper+CRC-8`, unauth `E-STOP`, and `CSWSH` toggle.
4. **`IR Lab` (Standalone):** Preprocessing/stemmer, gap-encoded inverted index + Boolean merge, `TF-IDF + Cosine` 2D vector angle view, `Levenshtein` DP matrix, and 8-algorithm image ranker.
5. **`Circuits Lab` (Standalone):** Parametric `RC/RLC/Op-Amp/Thevenin` (`Bode/Step/Phasor`) + `.plt` export/upload, `ULN2003` `V_CE(sat)` & flyback, `500 ms` coil cutoff, `1000 uF` brownout droop, and `ADC1` keypad tolerance demo.