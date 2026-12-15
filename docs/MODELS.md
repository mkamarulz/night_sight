# NightSight ML Models, Conversion & Quantization

NightSight runs **100% out of the box** using its OpenCV + AGSL classical pipeline. To enable the optional **LiteRT (`.tflite`)** neural enhancement, denoising, super-resolution, and object detection models, place the converted `.tflite` weights into:

```text
app/src/main/assets/models/
├── zero_dce_pp_fp16.tflite
├── nafnet_lite_int8.tflite
├── esrgan_lite_fp16.tflite
└── efficientdet_lite0_int8.tflite
```

---

## Model Catalog & Licenses

| Role | Recommended Model | Input Shape | Quantization | Upstream Source & License |
|---|---|---|---|---|
| Low-Light Enhancer | **Zero-DCE++** | `1 x 256 x 256 x 3` (FP32/FP16 RGB `[0,1]`) | **FP16** | [Li-Chongyi/Zero-DCE_extension](https://github.com/Li-Chongyi/Zero-DCE_extension) (MIT / Research) |
| Learned Denoiser | **NAFNet-Lite (width=16)** | `1 x 256 x 256 x 3` | **INT8** (or FP16) | [megvii-research/NAFNet](https://github.com/megvii-research/NAFNet) (MIT License) |
| Super-Resolution | **Real-ESRGAN-Lite (2x)** | `1 x 128 x 128 x 3` -> `256 x 256 x 3` | **FP16** | [xinntao/Real-ESRGAN](https://github.com/xinntao/Real-ESRGAN) (BSD-3-Clause) |
| Object Detector | **EfficientDet-Lite0** | `1 x 320 x 320 x 3` | **INT8** | [TensorFlow Hub / MediaPipe Models](https://www.kaggle.com/models/tensorflow/efficientdet) (Apache 2.0) |

---

## Conversion to TFLite / LiteRT & Quantization Notes

### FP16 Quantization (Recommended for Image-to-Image GPU Inference)
Image enhancement and super-resolution networks (`Zero-DCE++`, `Real-ESRGAN-Lite`) are sensitive to quantization banding in dark shadow gradients (`pixel < 15/255`). **FP16** preserves smooth 10-bit-equivalent tonal transitions while halving weight size and accelerating `Accelerator.GPU`:

```python
import tensorflow as tf

converter = tf.lite.TFLiteConverter.from_saved_model("zero_dce_pp_saved_model")
converter.optimizations = [tf.lite.Optimize.DEFAULT]
converter.target_spec.supported_types = [tf.float16]
tflite_model = converter.convert()
open("zero_dce_pp_fp16.tflite", "wb").write(tflite_model)
```

### Full INT8 Quantization (Recommended for Object Detection & Mobile NPU/CPU)
For `EfficientDet-Lite0` and `NAFNet-Lite`, use representative low-light calibration frames (100–200 dark images from LOL / ExDark datasets):

```python
converter = tf.lite.TFLiteConverter.from_saved_model("nafnet_lite_saved_model")
converter.optimizations = [tf.lite.Optimize.DEFAULT]
converter.representative_dataset = low_light_calibration_gen
converter.target_spec.supported_ops = [tf.lite.OpsSet.TFLITE_BUILTINS_INT8]
tflite_quant = converter.convert()
open("nafnet_lite_int8.tflite", "wb").write(tflite_quant)
```

---

## How to Swap Models in Code

1. Implement one of the clean interfaces in `com.example.vision.model.VisionModels.kt`:
   - `LowLightEnhancerModel`
   - `DenoiserModel`
   - `SuperResolutionModel`
   - `NightObjectDetectorModel`
2. Reuse `LiteRtImageModelRunner` with your new `assetPath` and tensor dimensions (`inputWidth`, `inputHeight`).
3. LiteRT `CompiledModel` automatically attempts `Accelerator.GPU` and falls back to `Accelerator.CPU` on `LiteRtException`, reusing pre-allocated `TensorBuffer`s on the single-thread `NightSight-LiteRT` dispatcher.

---

## Expected Per-Stage Latency Targets (Mid-Range Snapdragon 7-Series)

| Stage | Resolution | Delegate | Target Latency |
|---|---|---|---|
| CLAHE + Retinex + Unsharp | 640x480 | OpenCV 4.10 | ~8–14 ms |
| Phase-Corr Temporal Align + Fusion | 640x480 | OpenCV 4.10 | ~3–6 ms |
| Zero-DCE++ | 256x256 | LiteRT GPU | ~6–11 ms |
| EfficientDet-Lite0 (every 3rd frame) | 320x320 | LiteRT GPU / CPU | ~14–22 ms |
| AGSL Phosphor / Red Shader | Full Screen | Hardware GPU | < 1.5 ms |
