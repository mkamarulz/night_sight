package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class DisplayMode(val label: String, val shortCode: String) {
    GREEN_PHOSPHOR("Green Phosphor", "P43"),
    WHITE_HOT("White-Hot", "WHOT"),
    BLACK_HOT("Black-Hot", "BHOT"),
    TRUE_COLOR_ENHANCED("True Color", "TRUE"),
    RED_NIGHT_ADAPTATION("Red Tactical", "RED"),
    DAY_VISION("Day Vision", "DAY")
}

@Serializable
enum class EnhancementStrategy(val label: String, val shortCode: String) {
    AUTO("Auto Adaptive", "AUTO"),
    PASSTHROUGH_FAST("Fast Boost", "FAST"),
    CLASSICAL_CLAHE_RETINEX("CLAHE + Retinex", "CLSC"),
    TEMPORAL_FUSION("Temporal Fusion", "TFUS"),
    NEURAL_ZERO_DCE("Zero-DCE++ LiteRT", "ZDCE"),
    NEURAL_NAFNET_DENOISE("NAFNet-Lite Denoise", "NAFN"),
    NIGHT_SHOT_BURST("Night Shot HDR+", "BURST"),
    SUPER_RESOLUTION_ZOOM("Super-Res Zoom", "SR2X")
}

@Serializable
enum class QualityTier(val label: String, val maxAnalysisWidth: Int, val temporalWindow: Int) {
    ULTRA("Ultra", 960, 4),
    BALANCED("Balanced", 640, 3),
    PERFORMANCE("30+ FPS Priority", 480, 2),
    THERMAL_THROTTLED("Thermal Safe", 360, 1)
}

@Serializable
enum class ModelChoice(val label: String, val assetPath: String?) {
    AUTO("Auto (Best Available)", null),
    ZERO_DCE_PLUS("Zero-DCE++ (Curve Net)", "models/zero_dce_pp_fp16.tflite"),
    NAFNET_LITE("NAFNet-Lite (Denoiser)", "models/nafnet_lite_int8.tflite"),
    CLASSICAL_ONLY("Classical OpenCV Only", null)
}

@Serializable
enum class VideoCodecChoice(val label: String, val mimeType: String) {
    H264("H.264 (AVC)", "video/avc"),
    H265("H.265 (HEVC)", "video/hevc")
}

@Serializable
enum class AutoCameraProfile(val label: String, val shortCode: String) {
    AUTO_DEVICE("Auto Device Profile", "AUTO"),
    VIVO_X70_PRO("Vivo X70 Pro (IMX766V Gimbal)", "X70P"),
    GENERIC_FLAGSHIP("Standard Low-Light Curve", "STD")
}

@Serializable
enum class DetectorModelChoice(val label: String, val shortCode: String, val assetPath: String?) {
    AUTO_BEST("Auto (YOLO26 Priority)", "AUTO", null),
    YOLO26_ROAD("YOLO26n Road & Highway", "YOLO26", "models/yolo26n_road_int8.tflite"),
    EFFICIENTDET_LITE0("EfficientDet-Lite0", "EDET", "models/efficientdet_lite0_int8.tflite"),
    ROAD_CV_ONLY("Road Contour & Motion CV", "RCV", null)
}

@Serializable
data class DetectionOverlayConfig(
    val enabled: Boolean = true,
    val showPeople: Boolean = true,
    val showAnimals: Boolean = true,
    val showVehicles: Boolean = true,
    val showRoadObjects: Boolean = true,
    val minConfidence: Float = 0.35f
)

@Serializable
data class UserPreferences(
    val displayMode: DisplayMode = DisplayMode.GREEN_PHOSPHOR,
    val preferredStrategy: EnhancementStrategy = EnhancementStrategy.AUTO,
    val modelChoice: ModelChoice = ModelChoice.AUTO,
    val qualityTier: QualityTier = QualityTier.BALANCED,
    val detectionConfig: DetectionOverlayConfig = DetectionOverlayConfig(),
    val showPerformanceHud: Boolean = true,
    val redUiLock: Boolean = false,
    val daylightUiTheme: Boolean = false,
    val burnInSensorOverlay: Boolean = true,
    val saveSidecarMetadata: Boolean = true,
    val saveDngWithNightShot: Boolean = true,
    val videoCodec: VideoCodecChoice = VideoCodecChoice.H264,
    val audioMonitorEnabled: Boolean = false,
    val soundTriggerEnabled: Boolean = false,
    val soundTriggerDbThreshold: Float = 68f,
    val preferGpuDelegate: Boolean = true,
    val superResOnZoom: Boolean = true,
    val autoCameraControlEnabled: Boolean = true,
    val autoCameraProfile: AutoCameraProfile = AutoCameraProfile.AUTO_DEVICE,
    val detectorChoice: DetectorModelChoice = DetectorModelChoice.AUTO_BEST,
    val autoDayNightSwitchEnabled: Boolean = true,
    val daySwitchLuxThreshold: Float = 50f,
    val nightSwitchLuxThreshold: Float = 12f,
    val autoNightDisplayMode: DisplayMode = DisplayMode.GREEN_PHOSPHOR
)
