# Redesign Phase Plan (Status)

- [x] **Phase 1 — `api/` (`PROTOCOL v2`):** Clean bump to `PROTOCOL_VERSION = 2`, 18 msg types, TOFU pairing, `MSG_DEBUG_TELEM`, `CAL_*`, `.meta` sidecars, WPA2 SoftAP spec, golden vectors.
- [x] **Phase 2 — `esp32/` (`esp32-s3-core` & `esp32-s3-full`):** `GPIO 38` RGB LED driver, NVS TOFU + 64-nonce replay + 5-fail backoff + Serial `PAIR_RESET`, NVS config v2 CRC, `CAL_*` probe, LittleFS `.tmp` atomic + full-frame CRC + `.meta`.
- [x] **Phase 3 — `android/`:** `v2` protocol + `CalibrationQrParser`, `<=1080px` optimized 8-engine plugins, `AlgorithmRanker`, `IrSearchEngine`, `CameraCalibrationMath` + `CalibrationProbeTracker`, `CircuitSolverEngine`, `TakePicture` + `Developer Mode` drawer toggle, `network_security_config.xml` + R8 release build.
- [x] **Phase 4 — `simulator/` (`v2` + 5 Pages):** TOFU/auth/calibration-faults backend, hardened `:8080`/`:8081`, 3D Twin overlays + `CAL|` QRs + future-HW controls, `Pipeline Story`, `Security Lab`, `IR Lab`, `Circuits Lab`.
- [x] **Phase 5 — `docs/` & Verifier:** `HARDWARE_REALITY_VS_FUTURE.md`, `SECURITY_THREAT_MODEL_AND_FUTURE.md`, `LECTURE_DEMO_PLAYBOOK.md`, and `verify-all.ps1` v2.
- [ ] **Real Hardware Bench Run (Owner):** Flash `esp32-s3-core` on physical `ESP32-S3-N16R8 + 3x 28BYJ-48 + 3x ULN2003` and run end-to-end bench verification.