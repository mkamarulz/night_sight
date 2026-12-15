# NightSight

[![Android CI](https://img.shields.io/badge/CI-GitHub%20Actions-2088FF?logo=githubactions&logoColor=white)](.github/workflows/android-ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-39FF7A.svg)](LICENSE)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Min SDK](https://img.shields.io/badge/Min%20SDK-26%20(Android%208.0)-3DDC84?logo=android&logoColor=white)](https://developer.android.com)

**NightSight** is an on-device computational night-vision and low-light photography Android application built with Jetpack Compose, CameraX/Camera2 Interop, LiteRT, OpenCV, AGSL GPU shaders, and full multi-sensor fusion.

---

## Screenshots

| Live Phosphor Viewfinder | Red Adaptation Tactical HUD | Device Capabilities & Benchmarks |
|---|---|---|
| `![Live Viewfinder](docs/assets/screenshot_viewfinder.png)` *(Placeholder)* | `![Red Tactical Mode](docs/assets/screenshot_red_mode.png)` *(Placeholder)* | `![Device Capabilities](docs/assets/screenshot_capabilities.png)` *(Placeholder)* |

---

## Key Features

- **Adaptive 30+ FPS Live Pipeline**: Automatically scales analysis resolution and neural passes before dropping frame rate.
- **Multi-Frame Temporal Denoising**: Gyro-prior + OpenCV phase-correlation alignment and adaptive temporal EMA fusion.
- **Swappable Neural & Classical CV**: Supports LiteRT `Zero-DCE++`, `NAFNet-Lite`, `Real-ESRGAN-Lite`, and `EfficientDet-Lite0` with GPU/CPU fallback, plus full OpenCV `CLAHE + Retinex + Bilateral/NLM + Unsharp Mask` fallback when model weights are absent.
- **Night Shot HDR+ Burst**: Captures multi-frame bursts, aligns via phase correlation, denoises with NLM, and saves JPEG + JSON sidecar metadata via MediaStore.
- **5 Night-Vision Display Modes**: Classic Green Phosphor (`P43`), `White-Hot`, `Black-Hot`, `True-Color Enhanced`, and `660nm Red Tactical` (preserves human scotopic dark adaptation).
- **Hardware-Accelerated AGSL Shaders**: Real-time Compose `RuntimeShader` rendering on Android 13+ (API 33+) with `ColorMatrix` fallback for API 26–32.
- **MediaCodec Video Recording**: H.264/H.265 enhanced video recording with optional burned-in tactical sensor HUD and JSON sidecar files.
- **Full Sensor Capability Scanner & Fusion Engine**: Discovers all `SensorManager`, `Camera2`, and `PackageManager` hardware features with Green/Yellow/Red diagnostics and JSON/Markdown export.

---

## Architecture Overview

```mermaid
flowchart LR
    CAM[CameraX + Camera2Interop\nYUV_420_888 + Manual ISO/Shutter] --> PIPE[NightVisionPipeline]
    SENS[SensorManager + PowerManager\nBattery + Location + Audio] --> FUSE[SensorFusionEngine]
    FUSE --> CTX[Unified SceneContext]
    CTX --> STRAT[SelectPipelineStrategyUseCase]
    STRAT --> PIPE
    PIPE --> ALIGN[Phase-Corr + Gyro Prior Align]
    ALIGN --> ENH[LiteRT Zero-DCE++ / NAFNet\nor OpenCV CLAHE + Retinex]
    ENH --> DET[EfficientDet-Lite0 / Motion Hotspots]
    ENH --> SHADER[AGSL RuntimeShader / ColorMatrix]
    SHADER --> UI[Jetpack Compose Tactical HUD]
    SHADER --> REC[MediaCodec H.264/H.265 + Sidecar]
```

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for full details.

---

## Supported Devices

- **Minimum OS**: Android 8.0 (API 26)
- **Target OS**: Android 16 (API 36)
- **Recommended**: Devices with Camera2 `FULL` or `LEVEL_3` support, OIS, Gyroscope, and Android 13+ for AGSL `RuntimeShader`. Every missing sensor degrades gracefully (see [docs/SENSORS.md](docs/SENSORS.md)).

---

## Install & Build

1. **Clone the repository**:
   ```bash
   git clone https://github.com/your-org/nightsight-android.git
   cd nightsight-android
   ```
2. **Optional — Add TFLite / LiteRT weights** (the app builds and runs immediately with OpenCV classical enhancement; see [docs/MODELS.md](docs/MODELS.md) for model downloads):
   ```text
   app/src/main/assets/models/
     ├── zero_dce_pp_fp16.tflite
     ├── nafnet_lite_int8.tflite
     ├── esrgan_lite_fp16.tflite
     └── efficientdet_lite0_int8.tflite
   ```
3. **Build Debug APK & Run Unit Tests**:
   ```bash
   ./gradlew :app:assembleDebug
   ./gradlew :app:testDebugUnitTest :benchmark:testDebugUnitTest
   ```

---

## Usage Guide

1. Grant **Camera** permission on first launch (100% on-device; zero cloud uploads).
2. Use the bottom/side mode pills (`P43`, `WHOT`, `BHOT`, `TRUE`, `RED`) to switch night-vision rendering palettes.
3. Tap the **Tune** button for manual Camera2 ISO, shutter speed, EV compensation, and infinity focus lock.
4. Tap the **Capabilities** icon (`Sensors`) to inspect every sensor/camera on your phone, run the on-device CV stage benchmark, or export JSON/Markdown reports.
5. Tap **Settings** to configure LiteRT models, detection overlays (People/Animals/Vehicles), 660nm Red UI Lock, and optional Location/Audio triggers.

---

## Roadmap

- [ ] Camera2 `RAW_SENSOR` DNG multi-frame alignment via `DngCreator`
- [ ] Vulkan compute shader backend for multi-scale Retinex on mid-range SoCs
- [ ] Custom quantized Zero-DCE++ weights bundled via Play for On-Device AI asset packs
- [ ] Dual-camera depth fusion overlay for rangefinder estimation
