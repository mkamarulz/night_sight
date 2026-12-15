package com.example

import com.example.domain.model.DisplayMode
import com.example.domain.model.EnhancementStrategy
import com.example.domain.model.ModelAvailability
import com.example.domain.model.ModelChoice
import com.example.domain.model.MotionState
import com.example.domain.model.QualityTier
import com.example.domain.model.SceneContext
import com.example.domain.model.SelectedCameraInfo
import com.example.domain.model.ThermalState
import com.example.domain.usecase.SelectPipelineStrategyUseCase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PipelineStrategySelectionTest {

    private val useCase = SelectPipelineStrategyUseCase()

    private val fullModels = ModelAvailability(
        zeroDceReady = true,
        nafNetReady = true,
        detectorReady = true,
        superResReady = true,
        openCvReady = true,
        agslSupported = true
    )

    @Test
    fun `proximity pocketed pauses camera processing immediately`() {
        val scene = SceneContext(isPocketed = true, lux = 0.2f)
        val decision = useCase(
            scene = scene,
            preferredStrategy = EnhancementStrategy.AUTO,
            modelChoice = ModelChoice.AUTO,
            requestedQuality = QualityTier.ULTRA,
            zoomRatio = 3.0f,
            superResOnZoom = true,
            models = fullModels
        )
        assertTrue(decision.pauseCameraProcessing)
        assertFalse(decision.enableNeuralEnhancer)
        assertFalse(decision.enableSuperResolution)
    }

    @Test
    fun `static tripod in extreme dark selects NAFNet denoiser and multi-frame window`() {
        val scene = SceneContext(
            lux = 0.05f,
            hasLightSensor = true,
            motionState = MotionState.STATIC_TRIPOD,
            thermalState = ThermalState.NOMINAL,
            batteryPercent = 80,
            selectedCamera = SelectedCameraInfo(cameraId = "0", minIso = 100, maxIso = 6400)
        )
        val decision = useCase(
            scene = scene,
            preferredStrategy = EnhancementStrategy.AUTO,
            modelChoice = ModelChoice.AUTO,
            requestedQuality = QualityTier.ULTRA,
            zoomRatio = 1.0f,
            superResOnZoom = true,
            models = fullModels,
            rollingFrameTimeMs = 15f
        )
        assertEquals(EnhancementStrategy.NEURAL_NAFNET_DENOISE, decision.strategy)
        assertTrue(decision.enableNeuralDenoiser)
        assertTrue(decision.temporalFrameCount >= 3)
        assertTrue(decision.suggestRedShift)
    }

    @Test
    fun `severe thermal throttling downgrades quality and disables neural models`() {
        val scene = SceneContext(
            lux = 0.3f,
            hasLightSensor = true,
            motionState = MotionState.HANDHELD_STEADY,
            thermalState = ThermalState.SEVERE,
            batteryPercent = 70
        )
        val decision = useCase(
            scene = scene,
            preferredStrategy = EnhancementStrategy.NEURAL_ZERO_DCE,
            modelChoice = ModelChoice.AUTO,
            requestedQuality = QualityTier.ULTRA,
            zoomRatio = 2.5f,
            superResOnZoom = true,
            models = fullModels
        )
        assertEquals(QualityTier.THERMAL_THROTTLED, decision.qualityTier)
        assertFalse(decision.enableNeuralEnhancer)
        assertFalse(decision.enableSuperResolution)
        assertEquals(EnhancementStrategy.CLASSICAL_CLAHE_RETINEX, decision.strategy)
    }

    @Test
    fun `zoom above 1_8x enables super resolution when device is nominal`() {
        val scene = SceneContext(
            lux = 3.0f,
            hasLightSensor = true,
            motionState = MotionState.HANDHELD_STEADY,
            thermalState = ThermalState.NOMINAL,
            batteryPercent = 90
        )
        val decision = useCase(
            scene = scene,
            preferredStrategy = EnhancementStrategy.AUTO,
            modelChoice = ModelChoice.CLASSICAL_ONLY,
            requestedQuality = QualityTier.BALANCED,
            zoomRatio = 2.4f,
            superResOnZoom = true,
            models = fullModels
        )
        assertTrue(decision.enableSuperResolution)
    }

    @Test
    fun `exceeding 30ms frame budget triggers adaptive quality downgrade`() {
        val scene = SceneContext(
            lux = 2.0f,
            hasLightSensor = true,
            motionState = MotionState.HANDHELD_STEADY,
            thermalState = ThermalState.NOMINAL,
            batteryPercent = 90
        )
        val decision = useCase(
            scene = scene,
            preferredStrategy = EnhancementStrategy.AUTO,
            modelChoice = ModelChoice.AUTO,
            requestedQuality = QualityTier.BALANCED,
            zoomRatio = 1.0f,
            superResOnZoom = true,
            models = fullModels,
            rollingFrameTimeMs = 36f
        )
        assertEquals(QualityTier.PERFORMANCE, decision.qualityTier)
    }

    @Test
    fun `day vision display mode ordinal matches shader mode 5 and daylight passthrough keeps single frame`() {
        assertEquals(5, DisplayMode.DAY_VISION.ordinal)
        assertEquals("DAY", DisplayMode.DAY_VISION.shortCode)
        val scene = SceneContext(
            lux = 1200f,
            hasLightSensor = true,
            motionState = MotionState.HANDHELD_STEADY,
            thermalState = ThermalState.NOMINAL,
            batteryPercent = 85
        )
        val decision = useCase(
            scene = scene,
            preferredStrategy = EnhancementStrategy.PASSTHROUGH_FAST,
            modelChoice = ModelChoice.AUTO,
            requestedQuality = QualityTier.BALANCED,
            zoomRatio = 1.0f,
            superResOnZoom = true,
            models = fullModels
        )
        assertEquals(EnhancementStrategy.PASSTHROUGH_FAST, decision.strategy)
        assertEquals(1, decision.temporalFrameCount)
        assertFalse(decision.enableNeuralEnhancer)
        assertFalse(decision.enableNeuralDenoiser)
        assertFalse(decision.suggestRedShift)
    }
}
