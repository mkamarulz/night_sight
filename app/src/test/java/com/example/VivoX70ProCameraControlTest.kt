package com.example

import com.example.domain.model.AutoCameraProfile
import com.example.domain.model.DetectionBox
import com.example.domain.model.DetectionCategory
import com.example.domain.model.DisplayMode
import com.example.domain.model.MotionState
import com.example.domain.model.SceneContext
import com.example.domain.model.SelectedCameraInfo
import com.example.domain.model.ThermalState
import com.example.domain.usecase.DetectionOptimizationPhase
import com.example.domain.usecase.IspNoiseReductionMode
import com.example.domain.usecase.OptimizeCameraForDetectionUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VivoX70ProCameraControlTest {

    private val optimizer = OptimizeCameraForDetectionUseCase()

    private val x70ProMainCamera = SelectedCameraInfo(
        cameraId = "0",
        apertureFNumber = 1.75f,
        focalLengthMm = 5.43f,
        minIso = 100,
        maxIso = 12800,
        minExposureNs = 100_000L,
        maxExposureNs = 500_000_000L,
        supportsRaw = true,
        supportsOis = true,
        hasFlash = true,
        hardwareLevel = "FULL",
        supportsEis = true,
        sensorWidthMm = 8.1f
    )

    @Test
    fun `vivo x70 pro hardware signature detection identifies V2105 and PD2135 variants`() {
        assertTrue(OptimizeCameraForDetectionUseCase.isVivoX70ProDevice("vivo", "vivo X70 Pro", "V2105", "PD2135F_EX"))
        assertTrue(OptimizeCameraForDetectionUseCase.isVivoX70ProDevice("vivo", "V2104", "PD2134", "PD2134"))
        assertFalse(OptimizeCameraForDetectionUseCase.isVivoX70ProDevice("Google", "Pixel 8", "shiba", "shiba"))
    }

    @Test
    fun `handheld steady low light on Vivo X70 Pro uses gimbal shutter and target acquisition boost`() {
        val scene = SceneContext(
            lux = 0.8f,
            hasLightSensor = true,
            motionState = MotionState.HANDHELD_STEADY,
            thermalState = ThermalState.NOMINAL,
            selectedCamera = x70ProMainCamera
        )
        val decision = optimizer(
            scene = scene,
            selectedCamera = x70ProMainCamera,
            detections = emptyList(),
            displayMode = DisplayMode.GREEN_PHOSPHOR,
            detectionEnabled = true,
            profilePreference = AutoCameraProfile.AUTO_DEVICE,
            rollingFrameMeanLuma = 0.14f,
            detectedManufacturer = "vivo",
            detectedModel = "vivo X70 Pro",
            detectedDevice = "V2105",
            detectedProduct = "PD2135F_EX"
        )
        assertTrue(decision.active)
        assertTrue(decision.isVivoX70ProHardware)
        assertEquals(AutoCameraProfile.VIVO_X70_PRO, decision.activeProfile)
        assertTrue(decision.useClosedLoopIsoShutter)
        assertTrue(decision.enableOisGimbal)
        assertFalse(decision.enableEisFallback)
        assertTrue(decision.targetExposureNs >= 35_000_000L)
        assertEquals(DetectionOptimizationPhase.ACQUIRING_TARGETS, decision.phase)
    }

    @Test
    fun `walking motion triggers anti-blur shutter lock and faster fps for sharp detection`() {
        val scene = SceneContext(
            lux = 1.2f,
            hasLightSensor = true,
            motionState = MotionState.WALKING,
            thermalState = ThermalState.NOMINAL,
            selectedCamera = x70ProMainCamera
        )
        val decision = optimizer(
            scene = scene,
            selectedCamera = x70ProMainCamera,
            detections = emptyList(),
            displayMode = DisplayMode.GREEN_PHOSPHOR,
            detectionEnabled = true,
            profilePreference = AutoCameraProfile.VIVO_X70_PRO,
            rollingFrameMeanLuma = 0.30f
        )
        assertTrue(decision.targetExposureNs <= 16_600_000L)
        assertTrue(decision.targetMinFps >= 24)
        assertEquals(DetectionOptimizationPhase.ANTI_BLUR_LOCK, decision.phase)
    }

    @Test
    fun `active high confidence detections apply hysteresis smoothing and stabilize exposure`() {
        val scene = SceneContext(
            lux = 1.2f,
            hasLightSensor = true,
            motionState = MotionState.HANDHELD_STEADY,
            thermalState = ThermalState.NOMINAL,
            selectedCamera = x70ProMainCamera
        )
        val prev = optimizer(
            scene = scene.copy(lux = 0.2f),
            selectedCamera = x70ProMainCamera,
            detections = emptyList(),
            displayMode = DisplayMode.GREEN_PHOSPHOR,
            detectionEnabled = true,
            profilePreference = AutoCameraProfile.VIVO_X70_PRO
        )
        val activeBoxes = listOf(
            DetectionBox(
                id = 1,
                category = DetectionCategory.PERSON,
                label = "Person 84%",
                confidence = 0.84f,
                leftNorm = 0.2f,
                topNorm = 0.2f,
                rightNorm = 0.4f,
                bottomNorm = 0.7f
            )
        )
        val tracked = optimizer(
            scene = scene,
            selectedCamera = x70ProMainCamera,
            detections = activeBoxes,
            displayMode = DisplayMode.GREEN_PHOSPHOR,
            detectionEnabled = true,
            profilePreference = AutoCameraProfile.VIVO_X70_PRO,
            rollingFrameMeanLuma = 0.42f,
            previousDecision = prev
        )
        assertEquals(DetectionOptimizationPhase.TRACKING_STABILIZED, tracked.phase)
        assertTrue(tracked.targetIso in 2800..prev.targetIso)
    }

    @Test
    fun `severe thermal throttling clamps ISO to curb dark current noise false detections`() {
        val scene = SceneContext(
            lux = 0.1f,
            hasLightSensor = true,
            motionState = MotionState.STATIC_TRIPOD,
            thermalState = ThermalState.SEVERE,
            selectedCamera = x70ProMainCamera
        )
        val decision = optimizer(
            scene = scene,
            selectedCamera = x70ProMainCamera,
            detections = emptyList(),
            displayMode = DisplayMode.WHITE_HOT,
            detectionEnabled = true,
            profilePreference = AutoCameraProfile.VIVO_X70_PRO
        )
        assertEquals(DetectionOptimizationPhase.THERMAL_CLAMP, decision.phase)
        assertTrue(decision.targetIso <= 2000)
        assertEquals(IspNoiseReductionMode.MINIMAL, decision.noiseReductionMode)
    }

    @Test
    fun `day vision mode yields cleanly to daylight auto exposure`() {
        val scene = SceneContext(
            lux = 1500f,
            hasLightSensor = true,
            motionState = MotionState.HANDHELD_STEADY,
            selectedCamera = x70ProMainCamera
        )
        val decision = optimizer(
            scene = scene,
            selectedCamera = x70ProMainCamera,
            detections = emptyList(),
            displayMode = DisplayMode.DAY_VISION,
            detectionEnabled = true,
            profilePreference = AutoCameraProfile.VIVO_X70_PRO
        )
        assertEquals(DetectionOptimizationPhase.DAYLIGHT_YIELD, decision.phase)
        assertFalse(decision.useClosedLoopIsoShutter)
        assertEquals(0, decision.targetEvCompensation)
    }
}
