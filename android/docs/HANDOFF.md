# Development Handoff — Post PR #10 (`v1.0.0` + Cleanup Pass)

**Base:** `main` (`216a467`, PR #10) | **Branch:** `chore/cleanup-and-bugfixes` | **API:** `api/` v1.1 frozen (untouched) | **ESP32:** untouched (`5dcb59d`).

## Current Baseline
- **Android (`android/`, 4 modules, zero in-app sim):** `:core-protocol`, `:core-engine`, `:core-transport`, `:app` (Atelier v3 Light/Dark `C1` glass, `Haze 1.7.3`, Koin `4.2.2` Classic DSL, Circuit Doc Studio, `SavedDesignsStore` w/ `image.lum`, pan/zoom `DigitalTwinCanvas`, CameraX + ZXing-C++ offline QR).
- **Windows 3D Simulator (`simulator/`):** dual-port Node/TS v1.1 ESP32-S3 server (`0.0.0.0:8080/ws`, `/api/*`, monitor WS `127.0.0.1:8081`) + React 19/Vite/Three.js 3D twin (`:5173`), disk-backed `data/plt/`, `package-lock.json` (`npm ci` in CI), chunk-split `three` bundle.
- **Verification:** `simulator` (`npm test`, `typecheck`, `build:web`), `android` (`testDebugUnitTest`, `assembleDebug`), `test-artifacts-main/verify-all.ps1` (preserves `*.apk`/`*.zip`).

## Read-Only Notes for `@Hamedmohammadi77` / Both Owners (`api/` & `esp32/`)
1. **`api/PROTOCOL_SPEC.md` drift:** §1.3 still states WPA2 SoftAP (`board_config.h` defaults to `""` open AP) and omits `GET /api/goto?x=&y=`.
2. **`esp32/firmware/src/network_server.cpp`:** upload size check uses `total > gOfflineGallery.freeBytes()` without adding the overwritten file's existing size.
3. **`esp32/firmware/src/auth_session.cpp`:** `verifyHandshake()` relies on 5 ms `tick()` for challenge timeout rather than checking inline; `lastUsedNonce` is kept across disconnects (mirrored in `simulator/` for parity).
4. **`esp32/firmware/src/main.cpp`:** initial `currentStepsZ` reads unsanitized `persistedConfig.z_up_pos` instead of `gMachine.copyConfig().z_up_pos`.
5. **Upload validation delta:** ESP32 checks 16B `PLT1` header upfront and catches mid-file corruption inside `tickFeeder()`.

## Open Items
- Physical hardware bench pass on ESP32-S3 (`esp32-s3-core` & `esp32-s3-full`) + phone camera `FULL` QR scan.
- Optional future pass: `lintDebug` + R8 keep rules when enabling `isMinifyEnabled = true`, and incremental `Path` updates if dense jobs exceed ~10k live strokes.
- Historical doc notice: `android/docs/04_ANDROID_CORE_SPEC.md` is superseded by `android/docs/ARCHITECTURE_V2.md`.