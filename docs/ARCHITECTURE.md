# NightSight Architecture

## Module & Package Layout

- **`:app`** — Primary Android application (Jetpack Compose UI, Hilt DI, CameraX/Camera2, MediaCodec, Sensor Fusion, OpenCV & LiteRT pipelines).
  - `com.example.domain` — Pure Kotlin models (`SceneContext`, `DeviceCapabilitiesReport`, `PipelineTelemetry`, `VisionMode`) and use cases (`SelectPipelineStrategyUseCase`, `ComputeSolarLunarUseCase`).
  - `com.example.sensors` — `SensorCapabilityScanner`, `SensorFusionEngine`, and extensible `SensorFusionPlugin` registry.
  - `com.example.camera` — `CameraController` (CameraX + `Camera2Interop` manual ISO, exposure time, focus distance, OIS, torch, burst capture).
  - `com.example.vision` — `NightVisionPipeline`, `LiteRtModelManager`, `OpenCvNightProcessor`, and `NightVisionShaderEngine` (AGSL + ColorMatrix).
  - `com.example.media` — `MediaCodecVideoRecorder` (H.264/H.265 `MediaMuxer`) and `MediaSaver` (MediaStore JPEG + JSON sidecar metadata).
  - `com.example.data` — `NightSightPreferencesRepository` backed by Jetpack `DataStore`.
  - `com.example.ui` — Material 3 dark-only Compose UI (`ViewfinderScreen`, `DeviceCapabilitiesScreen`, `SettingsScreen`, `NightSightNavHost`).
- **`:benchmark`** — Standalone stage latency microbenchmark module (`PipelineStageBenchmarkTest`) for regression testing LUT and temporal fusion throughput.

---

## Data Flow: Sensors & Camera to Enhanced Frame

1. **Sensor Ingestion**: `SensorFusionEngine` listens to hardware sensors (`TYPE_LIGHT`, `TYPE_ACCELEROMETER`, `TYPE_GYROSCOPE`, `TYPE_ROTATION_VECTOR`, `TYPE_MAGNETIC_FIELD`, `TYPE_PRESSURE`, `TYPE_PROXIMITY`, `TYPE_AMBIENT_TEMPERATURE`, `TYPE_STEP_DETECTOR`), `PowerManager` thermal status, `BatteryManager`, optional coarse `LocationManager`, optional `AudioRecord`, and registered `SensorFusionPlugin` instances. It emits an immutable `StateFlow<SceneContext>`.
2. **Strategy Decision**: On each incoming `ImageProxy`, `SelectPipelineStrategyUseCase` evaluates `SceneContext`, user preferences, model readiness, and rolling EMA frame time (`emaFrameTimeMs`). If frame time exceeds `30 ms` or thermal state reaches `SEVERE`, it steps down `QualityTier` (e.g., `640px -> 480px -> 360px`) to protect >= 30 fps.
3. **CV & Neural Stages**:
   - YUV_420_888 planes convert to RGBA/BGR `Mat` scaled to `QualityTier.maxAnalysisWidth`.
   - Temporal alignment uses gyroscope angular deltas (`gyroDeltaYawRad`, `gyroDeltaPitchRad`) as translational priors for OpenCV `phaseCorrelate` + `warpAffine` EMA fusion.
   - Enhancement executes LiteRT `Zero-DCE++` / `NAFNet-Lite` (GPU delegate with CPU fallback) or OpenCV `CLAHE + Single-Scale Retinex + Bilateral + Unsharp Mask`.
   - Object detection (`EfficientDet-Lite0` or classical motion hotspot fallback) runs every 3rd frame to keep latency low.
4. **Display & Recording**:
   - On Android 13+ (API 33+), `NightVisionShaderEngine` attaches an AGSL `RuntimeShader` `RenderEffect` to the Compose `Image` layer for zero-copy GPU phosphor/thermal/red-mode mapping.
   - When `MediaCodecVideoRecorder` is active, frames are drawn to the `MediaCodec` input `Surface` with optional burned-in sensor telemetry and saved alongside a JSON sidecar file.

---

## Threading Model

- **Main Thread**: Compose UI rendering & lifecycle callbacks only.
- **`NightSight-CamAnalysis` (Single-Thread Executor)**: Receives CameraX `ImageAnalysis` frames with `STRATEGY_KEEP_ONLY_LATEST`.
- **`Dispatchers.Default`**: Executes `NightVisionPipeline` OpenCV operations and `SensorFusionEngine` solar/lunar math.
- **`NightSight-LiteRT` (Single-Thread Dispatcher)**: Dedicated to `CompiledModel.create`, `model.run`, and `close` so native LiteRT buffers are never accessed concurrently or on the main thread.
- **`Dispatchers.IO`**: `AudioRecord` dB sampling, `MediaStore` writes, and `MediaCodecVideoRecorder` muxing.
