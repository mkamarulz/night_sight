# Changelog

All notable changes to **NightSight** will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-12-15

### Added
- **CameraX + Camera2 Interop**: Live low-light viewfinder with manual ISO, shutter speed, EV compensation, infinity focus lock, OIS, torch, and zoom control.
- **Adaptive CV Pipeline**: Real-time frame orchestrator scaling resolution and temporal window to sustain >= 30 FPS.
- **Swappable LiteRT & OpenCV Engines**: `Zero-DCE++`, `NAFNet-Lite`, `Real-ESRGAN-Lite`, and `EfficientDet-Lite0` interfaces with GPU/CPU fallback plus OpenCV `CLAHE + Retinex + Phase-Correlation Temporal Fusion + Bilateral/NLM + Unsharp Mask` classical pipeline.
- **Night Shot HDR+ Burst**: 5-frame aligned burst merge and MediaStore JPEG + JSON sidecar export.
- **AGSL RuntimeShaders**: Hardware GPU shaders for `Green Phosphor (P43)`, `White-Hot`, `Black-Hot`, `True Color`, and `660nm Red Tactical` modes (with ColorMatrix fallback on API 26–32).
- **Sensor Capability Scanner & Fusion Engine**: Full hardware discovery (`SensorManager`, `Camera2`, `PackageManager`), extensible `SensorFusionPlugin` interface, astronomical solar/lunar context, thermal/battery throttling, proximity pocket pause, and JSON/Markdown report sharing.
- **MediaCodec Video Recording**: H.264/H.265 enhanced MP4 recording with optional burned-in sensor HUD and JSON sidecar metadata.
- **Testing & Benchmarks**: Unit/Robolectric test suite and standalone `:benchmark` module.
