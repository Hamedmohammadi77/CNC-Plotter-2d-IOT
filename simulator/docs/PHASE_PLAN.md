# Redesign Phase Plan

## Phase 1 — `simulator/` (this phase)
- All-TS Node + React/Vite ESP32-S3 v1.1 endpoint (`:8080`) + monitor dashboard (`:8081` / `:5173`).
- Disk-backed `.plt`, live scannable QR, backlash markers, workflow tracker, faults, keypad, `GET /api/goto`.
- Verify: `npm install && npm test && npm run typecheck && npm run build:web`.

## Phase 2 — `android/` UX & Extensible Architecture
- Remove `:core-simulator` deps from `:app` and `:core-transport` (one transport: `OkHttpPlotterTransport`).
- Add client-side `LiveInkTracker` reconstructing strokes from 20 Hz telemetry + `PEN_DOWN` flag.
- Navigation: `ModalNavigationDrawer` side panel (Flash Library, Diagnostics/Wire, Settings, Calibration) + **5-item bottom bar** (`Studio | Live | [Home] | Library | Device`).
- Fix MVP bugs: `putCString` SSID/password byte validation, `QrScannerDialog` resume permission re-check, `GalleryViewModel` param passthrough.
- Plugin-first `:core-engine` registry ready for Milestone 2 (TSP, Squiggle, FDoG, FMM, Text-to-Cursive, filters).

## Phase 3 — Cleanup
- Delete unused in-app sim UI/wiring, update root & `android/README.md`, run `.\gradlew.bat testDebugUnitTest`, open PRs.