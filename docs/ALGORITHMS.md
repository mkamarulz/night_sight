# NightSight Computer Vision & Computational Photography Algorithms

## 1. Adaptive Real-Time Pipeline (>= 30 FPS)

NightSight tracks an exponential moving average of per-frame processing latency (`emaFrameTimeMs`). When frame latency approaches the 33.3 ms budget (`> 30 ms`) or device thermal state reaches `MODERATE`/`SEVERE`, `SelectPipelineStrategyUseCase` reduces `QualityTier` (e.g. `960px -> 640px -> 480px -> 360px`) and narrows the temporal window before dropping preview frame rate.

---

## 2. Multi-Frame Temporal Alignment & Denoising

- **Gyroscope Prior**: Angular velocity deltas (`wx * dt`, `wy * dt`) approximate sub-frame camera panning in pixels.
- **Phase Correlation**: OpenCV `Imgproc.phaseCorrelate` computes FFT-based cross-power spectrum translational shift `(dx, dy)` between consecutive luminance frames, blended 70/30 with the gyro prior to avoid drift on low-texture dark regions.
- **Temporal EMA Fusion**: The warped accumulation buffer is blended with weight `alpha = 1 / N` (`N = 2..4` depending on `MotionState`).
- **Trade-off**: Faster than dense optical flow (Farneback) or homography RANSAC (~2–4 ms at 640x480), ideal for handheld 30 fps live preview, while assuming predominantly translational motion between adjacent 33 ms frames.

---

## 3. Learned Low-Light Enhancement & Denoising (LiteRT)

- **Zero-DCE++ (Zero-Reference Deep Curve Estimation)** ([Li et al., IEEE TPAMI 2021](https://arxiv.org/abs/2103.00860)): Estimates pixel-wise higher-order light-enhancement curves without paired training data. Lightweight (~10K–79K params) and mobile-GPU friendly.
- **NAFNet-Lite (Nonlinear Activation Free Network)** ([Chen et al., ECCV 2022](https://arxiv.org/abs/2204.04676)): Replaces GELU/softmax attention with SimpleGate element-wise multiplication, offering strong PSNR/latency efficiency for tripod / extreme-dark denoising.
- **Swappable Interface**: Both implement `LowLightEnhancerModel` and `DenoiserModel` via `LiteRtImageModelRunner`, targeting `Accelerator.GPU` with automatic `Accelerator.CPU` fallback.

---

## 4. Classical Low-Light Enhancement Fallback (OpenCV)

When `.tflite` weights are absent or thermal throttling disables neural inference:
1. **CLAHE in CIELAB (`L` channel)**: `Imgproc.createCLAHE` increases local contrast on luminance without amplifying chroma noise.
2. **Single-Scale Retinex Blend**: Computes `log(L) - log(GaussianBlur(L))` to compress dynamic range and lift deep shadows while preserving highlights (Land & McCann Retinex theory).
3. **Adaptive Gamma LUT**: Applies `L^(gamma)` with `gamma in [0.38, 1.0]` driven by scene lux.
4. **Bilateral / NLM Denoising**: Uses fast bilateral filtering during live preview and `Photo.fastNlMeansDenoisingColored` during Night Shot multi-frame bursts.
5. **Unsharp Masking**: Enhances local edge acutance (`1.25 * src - 0.25 * blur`).

---

## 5. Night Shot HDR+ Burst Merge

Captures a 5-frame burst via CameraX `ImageCapture`, aligns frames against the reference frame using FFT `phaseCorrelate`, averages aligned frames in `CV_32FC3` to reduce shot/read noise by `sqrt(N)`, denoises with Non-Local Means, and applies CLAHE + Retinex tone mapping.

---

## 6. Real-Time AGSL Display Shaders

On Android 13+ (API 33+), `NightVisionShaderEngine` runs an AGSL `RuntimeShader` via Compose `RenderEffect`:
- **P43 Green Phosphor**: Maps contrast-boosted luminance with subtle optical vignette and deterministic micro-grain.
- **White-Hot / Black-Hot**: Monochromatic luminance LUTs for thermal-style target contrast.
- **True-Color Enhanced**: Reinhard highlight roll-off (`rgb / (rgb + 0.32) * 1.32`).
- **660nm Red Tactical**: Isolates deep red wavelengths to preserve human scotopic rod dark adaptation.
