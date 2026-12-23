# Development Handoff (`PROTOCOL v2`)

**API:** `PROTOCOL_VERSION = 2` (18 msg types, breaking clean bump from `v1.1`).
**Hardware Reality:** Headless `esp32-s3-core` (`ESP32-S3-N16R8 + 3x 28BYJ-48 + 3x ULN2003 + GPIO 38 RGB LED`). Display/keypad/joystick remain simulator-only future HW (`docs/HARDWARE_REALITY_VS_FUTURE.md`).

## Completed Fixes & Baseline
- Fixed `CAL|120x120` homography outer-border offset (`markerBedCorners(-10..110)`), delta-first pen-tip tracking, and stall noise threshold (`>= 0.20 mm`).
- Wired cooperative cancellation (`isCancelled`) through `AlgorithmRanker` and slow plugins (`FMM`, `FDoG`, `TSP`, `StringArt`, `DarkestTrace`, `FlowField`); responsive defaults set to `200`/`240` (max `1080`).
- Fixed `simulator` 3D `Data Flow` `pulseSeq` monotonic ID, `authSession` reconnect escalation parity, live polyline feature scoring in `irLabEngine.ts`, and phasor magnitude scaling.
- Updated `IrSearchEngine` readable suggestions, gated `display_keypad` `'0'` E-STOP reset behind auth, set WPA2 default on legacy `sketch_oct30a`, and refreshed `v2` docs.

## Open Bench Items
- Real physical `ESP32-S3` flash + bench test (`esp32-s3-core` & `esp32-s3-full`).
- Verify `CameraX` + ZXing-C++ `res.position` rotation orientation on physical phone during portrait/landscape calibration.
- Verify R8 `assembleRelease` launch & camera/QR flow on device.