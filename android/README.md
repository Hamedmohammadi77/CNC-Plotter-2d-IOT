# Android Application (`android/`)

Mobile brain for `CNC-Plotter-2d-IOT` (app module structure TBD).

## Specifications

- [`docs/04_ANDROID_CORE_SPEC.md`](docs/04_ANDROID_CORE_SPEC.md) -- Clean Architecture + MVI, discovery, streaming, Digital Twin UI.
- [`docs/05_MATH_ALGORITHMS.md`](docs/05_MATH_ALGORITHMS.md) -- TSP, Squiggle, FDoG, FMM, RDP, anti-smudge, Z-pressure.
- [`docs/06_ADVANCED_ENGINES_AND_EXTENSIONS.md`](docs/06_ADVANCED_ENGINES_AND_EXTENSIONS.md) -- Hedcut, String Art, LIC, Anamorphic, Micro-Text, Cursive, ONNX, Bi-Arc, AR alignment, QR/HMAC, recovery.

## Wire Contract

Implement networking strictly against frozen [`api/PROTOCOL_SPEC.md`](../api/PROTOCOL_SPEC.md) (v1.1) and [`docs/PARALLEL_DEV_GUIDE.md`](../docs/PARALLEL_DEV_GUIDE.md).