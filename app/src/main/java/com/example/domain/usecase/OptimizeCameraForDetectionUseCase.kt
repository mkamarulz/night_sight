package com.example.domain.usecase

import android.os.Build
import com.example.domain.model.AutoCameraProfile
import com.example.domain.model.DetectionBox
import com.example.domain.model.DisplayMode
import com.example.domain.model.MotionState
import com.example.domain.model.SceneContext
import com.example.domain.model.SelectedCameraInfo
import com.example.domain.model.ThermalState
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class DetectionOptimizationPhase(val label: String) {
    DAYLIGHT_YIELD("Daylight AE"),
    ACQUIRING_TARGETS("Target Scan Boost"),
    CONFIDENCE_BOOST("Edge & Luma Boost"),
    TRACKING_STABILIZED("Detection AE Lock"),
    ANTI_BLUR_LOCK("Anti-Blur Shutter"),
    HIGHLIGHT_GUARD("Highlight Guard"),
    THERMAL_CLAMP("Thermal Noise Clamp"),
    POCKET_PAUSED("Pocket Paused")
}

enum class IspNoiseReductionMode {
    OFF,
    FAST,
    MINIMAL,
    HIGH_QUALITY
}

enum class IspEdgeMode {
    OFF,
    FAST,
    HIGH_QUALITY
}

enum class AutoAfMode {
    CONTINUOUS_VIDEO,
    CONTINUOUS_PICTURE,
    INFINITY_LOCK
}

data class AutoCameraControlDecision(
    val active: Boolean,
    val activeProfile: AutoCameraProfile,
    val isVivoX70ProHardware: Boolean,
    val useClosedLoopIsoShutter: Boolean,
    val targetIso: Int,
    val targetExposureNs: Long,
    val targetEvCompensation: Int,
    val targetMinFps: Int,
    val targetMaxFps: Int,
    val enableOisGimbal: Boolean,
    val enableEisFallback: Boolean,
    val enableLowLightBoostAe: Boolean,
    val noiseReductionMode: IspNoiseReductionMode,
    val edgeMode: IspEdgeMode,
    val afMode: AutoAfMode,
    val phase: DetectionOptimizationPhase,
    val summaryBadge: String,
    val reason: String
)

class OptimizeCameraForDetectionUseCase @Inject constructor() {

    operator fun invoke(
        scene: SceneContext,
        selectedCamera: SelectedCameraInfo?,
        detections: List<DetectionBox>,
        displayMode: DisplayMode,
        detectionEnabled: Boolean,
        profilePreference: AutoCameraProfile,
        rollingFrameMeanLuma: Float = 0.5f,
        previousDecision: AutoCameraControlDecision? = null,
        detectedManufacturer: String? = Build.MANUFACTURER,
        detectedModel: String? = Build.MODEL,
        detectedDevice: String? = Build.DEVICE,
        detectedProduct: String? = Build.PRODUCT
    ): AutoCameraControlDecision {
        val isVivoHw = isVivoX70ProDevice(
            manufacturer = detectedManufacturer,
            model = detectedModel,
            device = detectedDevice,
            product = detectedProduct
        )
        val resolvedProfile = when (profilePreference) {
            AutoCameraProfile.AUTO_DEVICE -> if (isVivoHw) AutoCameraProfile.VIVO_X70_PRO else AutoCameraProfile.GENERIC_FLAGSHIP
            else -> profilePreference
        }
        val isX70Curve = resolvedProfile == AutoCameraProfile.VIVO_X70_PRO

        val minIso = selectedCamera?.minIso ?: 100
        val maxIso = selectedCamera?.maxIso ?: 6400
        val minExpNs = selectedCamera?.minExposureNs ?: 100_000L
        val maxExpNs = selectedCamera?.maxExposureNs ?: 500_000_000L
        val hasOis = selectedCamera?.supportsOis == true || isVivoHw
        val hasEis = selectedCamera?.supportsEis == true
        val supportsLlbAe = selectedCamera?.supportsLowLightBoostAe == true

        if (scene.isPocketed) {
            return AutoCameraControlDecision(
                active = false,
                activeProfile = resolvedProfile,
                isVivoX70ProHardware = isVivoHw,
                useClosedLoopIsoShutter = false,
                targetIso = minIso,
                targetExposureNs = 16_600_000L.coerceIn(minExpNs, maxExpNs),
                targetEvCompensation = 0,
                targetMinFps = 15,
                targetMaxFps = 30,
                enableOisGimbal = hasOis,
                enableEisFallback = false,
                enableLowLightBoostAe = false,
                noiseReductionMode = IspNoiseReductionMode.FAST,
                edgeMode = IspEdgeMode.FAST,
                afMode = AutoAfMode.CONTINUOUS_VIDEO,
                phase = DetectionOptimizationPhase.POCKET_PAUSED,
                summaryBadge = "${resolvedProfile.shortCode} PAUSED",
                reason = "Proximity sensor covered — camera optimization paused"
            )
        }

        if (displayMode == DisplayMode.DAY_VISION) {
            return AutoCameraControlDecision(
                active = true,
                activeProfile = resolvedProfile,
                isVivoX70ProHardware = isVivoHw,
                useClosedLoopIsoShutter = false,
                targetIso = minIso.coerceIn(minIso, maxIso),
                targetExposureNs = 8_333_333L.coerceIn(minExpNs, maxExpNs),
                targetEvCompensation = 0,
                targetMinFps = 24,
                targetMaxFps = 30,
                enableOisGimbal = hasOis,
                enableEisFallback = !hasOis && hasEis,
                enableLowLightBoostAe = false,
                noiseReductionMode = IspNoiseReductionMode.FAST,
                edgeMode = IspEdgeMode.FAST,
                afMode = AutoAfMode.CONTINUOUS_PICTURE,
                phase = DetectionOptimizationPhase.DAYLIGHT_YIELD,
                summaryBadge = "${resolvedProfile.shortCode} DAY AE",
                reason = "Day Vision active — natural auto-exposure & 30fps tracking"
            )
        }

        val effectiveLux = if (scene.hasLightSensor) scene.lux else scene.solarLunar.expectedAmbientLux

        // 1. Shutter speed & FPS budget tuned to Gimbal OIS vs motion blur risk for object detection
        var targetShutterNs: Long
        var minFps: Int
        var maxFps = 30
        var nrMode = IspNoiseReductionMode.FAST
        var edgeMode = IspEdgeMode.FAST
        var afMode = AutoAfMode.CONTINUOUS_VIDEO

        when (scene.motionState) {
            MotionState.STATIC_TRIPOD -> {
                targetShutterNs = if (isX70Curve) 66_000_000L else 50_000_000L
                minFps = 15
                nrMode = IspNoiseReductionMode.MINIMAL
                afMode = if (effectiveLux < 0.3f) AutoAfMode.INFINITY_LOCK else AutoAfMode.CONTINUOUS_VIDEO
            }
            MotionState.HANDHELD_STEADY -> {
                // Vivo X70 Pro Ultra-Sensing Gimbal holds 1/28s–1/24s cleanly without smearing detection contours
                targetShutterNs = when {
                    hasOis && isX70Curve && effectiveLux < 5.0f -> 38_000_000L
                    hasOis && effectiveLux < 5.0f -> 33_300_000L
                    hasOis -> 25_000_000L
                    else -> 22_000_000L
                }
                minFps = if (effectiveLux < 2.0f) 20 else 24
            }
            MotionState.WALKING -> {
                // Freeze walking body silhouettes so EfficientDet / motion detector edges remain crisp
                targetShutterNs = if (hasOis && isX70Curve) 16_600_000L else 12_500_000L
                minFps = 24
            }
            MotionState.FAST_PAN -> {
                targetShutterNs = 10_000_000L
                minFps = 24
            }
        }

        // 2. Base ISO & EV bias adjusted for Vivo X70 Pro IMX766V f/1.75 aperture light gathering
        var baseIso: Float
        var evBias: Int
        when {
            effectiveLux < 0.25f -> {
                baseIso = if (isX70Curve) 4200f else 4800f
                evBias = 3
            }
            effectiveLux < 1.5f -> {
                baseIso = if (isX70Curve) 2800f else 3200f
                evBias = 2
            }
            effectiveLux < 8.0f -> {
                baseIso = if (isX70Curve) 1600f else 1800f
                evBias = 2
            }
            effectiveLux < 25.0f -> {
                baseIso = 800f
                evBias = 1
            }
            else -> {
                baseIso = 320f
                evBias = 0
            }
        }

        // 3. Closed-loop detection & frame-luma feedback
        val avgConf = if (detections.isNotEmpty()) detections.map { it.confidence }.average().toFloat() else 0f
        var phase: DetectionOptimizationPhase

        when {
            rollingFrameMeanLuma > 0.78f -> {
                baseIso *= 0.72f
                evBias = (evBias - 1).coerceAtLeast(-1)
                phase = DetectionOptimizationPhase.HIGHLIGHT_GUARD
            }
            scene.motionState == MotionState.WALKING || scene.motionState == MotionState.FAST_PAN -> {
                baseIso *= 1.15f
                phase = DetectionOptimizationPhase.ANTI_BLUR_LOCK
            }
            detectionEnabled && detections.isEmpty() && effectiveLux < 10.0f -> {
                baseIso *= 1.22f
                evBias = (evBias + 1).coerceAtMost(4)
                if (rollingFrameMeanLuma < 0.18f && scene.motionState == MotionState.HANDHELD_STEADY && hasOis) {
                    targetShutterNs = (targetShutterNs * 1.12f).roundToLong()
                }
                phase = DetectionOptimizationPhase.ACQUIRING_TARGETS
            }
            detectionEnabled && detections.isNotEmpty() && avgConf < 0.62f -> {
                baseIso *= 1.12f
                nrMode = IspNoiseReductionMode.MINIMAL
                edgeMode = IspEdgeMode.FAST
                phase = DetectionOptimizationPhase.CONFIDENCE_BOOST
            }
            detectionEnabled && detections.isNotEmpty() -> {
                phase = DetectionOptimizationPhase.TRACKING_STABILIZED
            }
            else -> {
                phase = DetectionOptimizationPhase.TRACKING_STABILIZED
            }
        }

        // 4. Thermal noise clamp (high sensor temps elevate IMX766V dark-current noise & false positives)
        val thermalCapIso = when (scene.thermalState) {
            ThermalState.NOMINAL, ThermalState.LIGHT -> maxIso
            ThermalState.MODERATE -> minOf(maxIso, 3200)
            ThermalState.SEVERE, ThermalState.CRITICAL -> {
                phase = DetectionOptimizationPhase.THERMAL_CLAMP
                minOf(maxIso, 2000)
            }
        }

        var computedIso = baseIso.roundToInt().coerceIn(minIso, thermalCapIso.coerceAtLeast(minIso))
        var computedShutterNs = targetShutterNs.coerceIn(minExpNs, maxExpNs)

        // 5. Hysteresis smoothing when actively tracking targets to stop AE hunting from dropping boxes
        if (phase == DetectionOptimizationPhase.TRACKING_STABILIZED &&
            previousDecision != null &&
            previousDecision.active &&
            previousDecision.activeProfile == resolvedProfile
        ) {
            computedIso = (previousDecision.targetIso * 0.78f + computedIso * 0.22f)
                .roundToInt()
                .coerceIn(minIso, thermalCapIso.coerceAtLeast(minIso))
            computedShutterNs = (previousDecision.targetExposureNs * 0.78 + computedShutterNs * 0.22)
                .roundToLong()
                .coerceIn(minExpNs, maxExpNs)
        }

        // Only use CONTROL_AE_MODE_OFF manual ISO/Shutter if the camera supports FULL/LEVEL_3 manual sensor control
        val hwLevel = selectedCamera?.hardwareLevel ?: "FULL"
        val supportsManualSensor = (hwLevel == "FULL" || hwLevel == "LEVEL_3") &&
            maxIso >= 1600 &&
            maxExpNs >= 50_000_000L
        val useClosedLoopIsoShutter = supportsManualSensor && effectiveLux < 25.0f

        val shutterMs = computedShutterNs / 1_000_000f
        val shutterLabel = if (shutterMs >= 100f) "${shutterMs.roundToInt()}ms" else "1/${(1000f / shutterMs).roundToInt().coerceAtLeast(1)}s"
        val gimbalTag = if (hasOis) "GIMBAL" else if (hasEis) "EIS" else "NO-OIS"
        val modeTag = if (useClosedLoopIsoShutter) "ISO $computedIso·$shutterLabel" else "AE EV+$evBias"

        return AutoCameraControlDecision(
            active = true,
            activeProfile = resolvedProfile,
            isVivoX70ProHardware = isVivoHw,
            useClosedLoopIsoShutter = useClosedLoopIsoShutter,
            targetIso = computedIso,
            targetExposureNs = computedShutterNs,
            targetEvCompensation = evBias,
            targetMinFps = minFps,
            targetMaxFps = maxFps,
            enableOisGimbal = hasOis,
            enableEisFallback = !hasOis && hasEis && (scene.motionState == MotionState.WALKING || scene.motionState == MotionState.FAST_PAN),
            enableLowLightBoostAe = !useClosedLoopIsoShutter && supportsLlbAe && effectiveLux < 15.0f,
            noiseReductionMode = nrMode,
            edgeMode = edgeMode,
            afMode = afMode,
            phase = phase,
            summaryBadge = "${resolvedProfile.shortCode} · $modeTag · $gimbalTag",
            reason = "${resolvedProfile.label} | ${phase.label} | ${"%.2f".format(effectiveLux)} lx | Luma ${(rollingFrameMeanLuma * 100).roundToInt()}%"
        )
    }

    companion object {
        fun isVivoX70ProDevice(
            manufacturer: String? = Build.MANUFACTURER,
            model: String? = Build.MODEL,
            device: String? = Build.DEVICE,
            product: String? = Build.PRODUCT
        ): Boolean {
            val mfg = manufacturer.orEmpty().lowercase()
            val sig = "${model.orEmpty().lowercase()} ${device.orEmpty().lowercase()} ${product.orEmpty().lowercase()}"
            return sig.contains("x70 pro") ||
                sig.contains("v2105") ||
                sig.contains("v2104") ||
                sig.contains("pd2135") ||
                sig.contains("pd2134") ||
                (mfg.contains("vivo") && sig.contains("x70"))
        }
    }
}
