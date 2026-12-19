# Development Handoff — Post PR #5 (`android/ux-redesign`)

**PR:** #5 (`android/ux-redesign` -> `main`) | **API:** `api/` v1.1 frozen (untouched) | **ESP32:** untouched (`5dcb59d`).

## What Shipped
- **Android (`android/`, 4 modules, zero in-app sim):** `:core-protocol`, `:core-engine` (`VectorPipeline`, `PluginCategory`), `:core-transport` (single `OkHttpPlotterTransport`, `LiveInkTracker`), `:app` (`ModalNavigationDrawer` + slim `TopAppBar` + 5-slot bottom bar w/ center `Home`).
- **Fixes verified:** pen-safe first `RAPID_MOVE` (`Z_FIRST` + `Z_USE_DEFAULT`), OkHttp `Connection: close`, `ToggleRow` a11y switches, fault strip naming active error, `Library` custom filename + empty-job guard + `IDLE` hint, `Calibration` full travel/Z/rapid fields, `WifiSetup` UTF-8 byte checks, `QrScannerDialog` `ON_RESUME` refresh, `Emulator` 1-line button.
- **Windows Simulator (`simulator/`):** all-TS Node + React/Vite dual-port ESP32-S3 v1.1 server (`0.0.0.0:8080/ws`, `/api/info`, `/api/goto`, `/api/files`, `/api/files/run`) + monitor WS (`127.0.0.1:8081`) + React UI (`:5173`), disk-backed `data/plt/`, live `PLT1` QR, `4x4` keypad, fault injection, `Content-Length`/`Connection: close`, `bounds_x`/`bounds_y` snake_case parity, dynamic Hotspot IP ranking (`192.168.137.*` first, `169.254.*` skipped, `192.168.56.*` last).
- **Cleanup:** deleted `ai_studio_code.bat`, updated `project_to_text.py`, removed `E:\plotter-sim` worktree & `feat/windows-simulator`, gitignored `**/bin/`.

## Verified Baseline
- **Simulator:** `npm test` (6/6 Vitest incl. `bounds_x`/`bounds_y`), `tsc --noEmit` exit `0`, `vite build` ok.
- **Android (SM-G990E, Android 16, 1080x2340):** `testDebugUnitTest` + `installDebug` ok; **7/7** Protocol Self-Test PASS (`44ms` RTT, `9ms` idle ping); **0** app PID logcat errors; `gfxinfo` p50 `6ms` / p90 `14ms` / p95 `25ms`; `PSS ~202 MB` (debug).
- **Still to spot-check manually:** `Library` upload list rendering on-phone after `bounds_x`/`bounds_y` fix, `FULL` QR camera scan, and physical ESP32-S3 (`core` & `full`) hardware run.

## Run Cheatsheet
- **Simulator:** `simulator\start.bat` -> `http://localhost:5173` (allow inbound TCP `8080` once if Firewall prompts).
- **Android:** `cd android; .\gradlew.bat testDebugUnitTest installDebug`
- **Endpoints:** Real ESP32 SoftAP `192.168.4.1:8080` | Emulator `10.0.2.2:8080` | Phone via Windows Hotspot `192.168.137.1:8080`.

## Open Gaps & Tech Debt
1. **Frozen `api/` doc drift (needs both devs):** `PROTOCOL_SPEC.md` still says WPA2 SoftAP (actual `5dcb59d` uses `""` open AP) and omits `GET /api/goto?x=&y=`.
2. **`LiveInkTracker` scaling:** currently snapshots `ring.toList()` on every 20 Hz tick; batch/throttle before dense 1k–3k point art jobs.
3. **`StudioState.selectedCategory`:** ready for category tabs (`Calibration`, `Generative`, `Image/CV`, `Text`) once Milestone 2 plugins land.
4. **Extra config fields:** `zMinPos`, `zMaxPos`, `defaultZDelayUs`, `penSettleMs`, `coilIdleTimeoutMs` pass through unchanged (add UI only if tuning needed).
5. **Upload validation delta:** ESP32 checks 16B `PLT1` header only (mid-file errors pause during `tickFeeder()`); simulator defaults to strict validation (toggleable).
6. **Superseded doc:** `android/docs/04_ANDROID_CORE_SPEC.md` is historical; use `android/docs/ARCHITECTURE_V2.md`.
7. **CI expansion (optional):** add `assembleDebug` to `ci-android.yml` and a `ci-simulator.yml` (`npm test && npm run typecheck && npm run build:web`).

## Next Milestone (M2 — Generative Art & CV)
1. Zero-permission `PickVisualMedia` image loader -> downscale + grayscale luminance matrix (keep core math pure JVM in `:core-engine`).
2. First art plugin: **AM/FM Squiggle** (single-stroke boustrophedon, fastest win) or **TSP Single-Line** (2-Opt).
3. Wire category tabs in `StudioScreen` + add **anti-smudge top-to-bottom sorter** (`VectorFilterPlugin`).
4. Add **FDoG**, **FMM** topographic contours, **Text-to-Cursive** (Hershey/Bezier); later: `Hedcut`, `StringArt`, `Darkest-Trace-Erase`, `ONNX`, `BiArc` (once firmware enables `BI_ARC`).
5. **Physical hardware test pass:** verify SoftAP/STA, backlash, 500ms coil sleep, keypad, ST7735 QR, same-boot recovery, and brownout abort on real ESP32-S3.

## Future Chat Context Tip
Run `py project_to_text.py` selecting `android, api` (skip `esp32`, `docs`, `skils.md` to save tokens) and reference `android/docs/HANDOFF.md`.