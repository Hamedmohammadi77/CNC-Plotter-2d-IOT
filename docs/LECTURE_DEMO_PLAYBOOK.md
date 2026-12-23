# 4-Lecture Live Demo Playbook (`PROTOCOL v2`)

## Lecture 1 — Internet of Things (IoT)
1. **Simulator (`Page 1: 3D Twin`):** Launch `simulator/start.bat`, open `http://localhost:5173`. Show ESP32-S3 `GPIO 38` RGB LED blinking blue (`TOFU READY`).
2. **Android (`Device`):** Tap **`Auto Connect`** (saved IP -> mDNS -> `192.168.4.1`). TOFU auto-pairs silently, Keystore locks secret, LED turns solid green.
3. **Simulator (`Page 2: Pipeline Story`):** Step through the 8-packet House Shape (`Photo -> Vector -> 0.01mm -> CRC-8 -> 32-slot Credit -> Core 0 -> Ring Buf -> Core 1 Bresenham/Backlash -> ULN2003 -> Ink`), then switch to **Live Mode**.
4. **3D Overlays & Recovery:** Enable **`Data Flow`** + **`Elec Flow`** overlays on `3D Twin`. Stream a job from Android **`Studio`**, inject **`Drop Wi-Fi`** / **`Brownout`** in Simulator to show `boot_id`-checked resume vs re-zero.
5. **Camera Calibration:** Switch 3D Twin camera preset to **`CAL QRs`**, inject a fake rail wall (`65 mm`) in Fault Panel, and run Android **`Calibration`** CameraX probe against the monitor to detect the stall automatically.

## Lecture 2 — Fundamentals of Security (`Page 3: Security Lab`)
1. **Passive Sniffer:** Toggle `Plaintext ws://` vs `Ideal AEAD` to show why WPA2-PSK protects the air link and where AEAD fits later.
2. **HMAC Byte X-Ray:** Load Golden Vector (`001122...`), slide mismatch byte `0..31` on the **Constant-Time Compare Bar** (`0 ns` timing leak vs early exit).
3. **TOFU vs Hijacker vs Hardcoded Key:** Compare secure TOFU first-connect against rogue `PAIR_REQUEST` (`ALREADY_PAIRED`) and APK secret extraction.
4. **Attacks:** Trigger `Replay` (64-nonce window), `5x Brute-Force` (`RATE_LIMITED` backoff), `Bit-Flip` vs `Tamper+Recompute CRC-8`, `Unauth E-STOP` vs `CLEAR_ERROR`, and toggle `CSWSH :8081` Origin protection.

## Lecture 3 — Information Retrieval (`Page 4: IR Lab` + Android)
1. **Manning IR Pipeline (`IR Lab`):** Enter text to inspect `Tokenize -> Case-Fold -> Stop-Word -> Porter Stemmer`. Inspect gap-encoded postings (`[0, 1]`).
2. **Boolean + TF-IDF Cosine + Levenshtein:** Run `resistor AND capacitor`, view the **2D Vector Angle** plot, test typo `"resister"` -> DP matrix distance `1` -> `"Did you mean: resistor?"`.
3. **8-Algorithm Image Ranker:** Switch presets (`Balanced`, `Fastest`, `Highest Detail`, `Zero-Lift`, `Minimal Ink`) and custom weights in `IR Lab`, then match it live in Android **`Studio`**.

## Lecture 4 — Electrical Circuits Lab (`Page 5: Circuits Lab` + Android `EE Lab`)
1. **Parametric Plots & Plotting:** Select `RC Low-Pass` / `Series RLC` / `Op-Amp` / `Thevenin`, inspect `Bode`, `Step`, and `Phasor`, click **`Send .plt to Simulator`**, and run it on `Page 1: 3D Twin`.
2. **ULN2003 & Thermal Cutoff:** Vary load current `100..500 mA` to observe `V_CE(sat)` (~1 V Darlington drop), flyback clamp protection, and `500 ms` coil thermal shutoff.
3. **Decoupling & Future ADC1:** Drop `1000 uF` cap to `0 uF` under `1.4 A` motor surge to trigger `ESP32 BROWNOUT (< 2.85 V)`. Adjust resistor tolerance `1% -> 10%` on the `ADC1` keypad ladder (`Future HW`) to see key window collisions.