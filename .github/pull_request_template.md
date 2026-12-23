## Scope
- [ ] `android/` (Mobile App)
- [ ] `esp32/` (Firmware / Hardware)
- [ ] `simulator/` (3D Twin & Labs)
- [ ] `docs/` or `.github/` (Docs / CI)
- [ ] `api/` (**`PROTOCOL_VERSION = 2`** -- update `api/`, `esp32/`, `android/`, and `simulator/` in lockstep)

## Summary
-

## Verification Checklist
- [ ] `api/` C++17 golden vectors pass (if touched)
- [ ] Relevant CI checks pass (`android`, `esp32`, `simulator`)
- [ ] Tested locally (unit tests / simulator / hardware)