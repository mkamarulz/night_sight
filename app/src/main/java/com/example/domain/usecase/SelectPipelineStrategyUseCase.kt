package com.example.domain.usecase

import com.example.domain.model.EnhancementStrategy
import com.example.domain.model.ModelAvailability
import com.example.domain.model.ModelChoice
import com.example.domain.model.MotionState
import com.example.domain.model.QualityTier
import com.example.domain.model.SceneContext
import com.example.domain.model.ThermalState
import javax.inject.Inject
import kotlin.math.roundToInt

data class PipelineDecision(
    val strategy: EnhancementStrategy,
    val qualityTier: QualityTier,
    val temporalFrameCount: Int,
    val enableNeuralEnhancer: Boolean,
    val enableNeuralDenoiser: Boolean,
    val enableSuperResolution: Boolean,
    val pauseCameraProcessing: Boolean,
    val suggestRedShift: Boolean,
    val targetExposureGain: Float,
    val suggestedIsoHint: Int,
    val suggestedShutterMsHint: Float,
    val reason: String
)

class SelectPipelineStrategyUseCase @Inject constructor() {

    operator fun invoke(
        scene: SceneContext,
        preferredStrategy: EnhancementStrategy,
        modelChoice: ModelChoice,
        requestedQuality: QualityTier,
        zoomRatio: Float,
        superResOnZoom: Boolean,
        models: ModelAvailability,
        rollingFrameTimeMs: Float = 16f
    ): PipelineDecision {
        if (scene.isPocketed) {
            return PipelineDecision(
                strategy = EnhancementStrategy.PASSTHROUGH_FAST,
                qualityTier = QualityTier.THERMAL_THROTTLED,
                temporalFrameCount = 1,
                enableNeuralEnhancer = false,
                enableNeuralDenoiser = false,
                enableSuperResolution = false,
                pauseCameraProcessing = true,
                suggestRedShift = false,
                targetExposureGain = 1.0f,
                suggestedIsoHint = 100,
                suggestedShutterMsHint = 10f,
                reason = "Proximity sensor covered (pocket pause)"
            )
        }

        val lowBattery = scene.batteryPercent <= 15 && !scene.isCharging
        val hotDevice = scene.thermalState >= ThermalState.SEVERE
        val warmDevice = scene.thermalState == ThermalState.MODERATE
        val frameBudgetExceeded = rollingFrameTimeMs > 30.0f

        val effectiveQuality = when {
            hotDevice || lowBattery -> QualityTier.THERMAL_THROTTLED
            warmDevice || frameBudgetExceeded -> when (requestedQuality) {
                QualityTier.ULTRA -> QualityTier.BALANCED
                QualityTier.BALANCED -> QualityTier.PERFORMANCE
                else -> requestedQuality
            }
            else -> requestedQuality
        }

        val effectiveLux = if (scene.hasLightSensor) scene.lux else scene.solarLunar.expectedAmbientLux
        val isExtremeDark = effectiveLux < 0.8f
        val isLowLight = effectiveLux < 15.0f
        val suggestRedShift = effectiveLux < 2.0f

        val allowNeural = !hotDevice && !lowBattery &&
            modelChoice != ModelChoice.CLASSICAL_ONLY &&
            (models.zeroDceReady || models.nafNetReady)

        val chosenStrategy = if (preferredStrategy != EnhancementStrategy.AUTO) {
            resolveExplicitStrategy(preferredStrategy, allowNeural, models)
        } else {
            when {
                scene.isWalkingDetected || scene.motionState == MotionState.FAST_PAN -> {
                    EnhancementStrategy.PASSTHROUGH_FAST
                }
                scene.motionState == MotionState.STATIC_TRIPOD && isExtremeDark -> {
                    if (allowNeural && models.nafNetReady && !frameBudgetExceeded) {
                        EnhancementStrategy.NEURAL_NAFNET_DENOISE
                    } else {
                        EnhancementStrategy.TEMPORAL_FUSION
                    }
                }
                isExtremeDark && allowNeural && models.zeroDceReady -> {
                    EnhancementStrategy.NEURAL_ZERO_DCE
                }
                isLowLight && scene.motionState != MotionState.WALKING && !hotDevice -> {
                    EnhancementStrategy.TEMPORAL_FUSION
                }
                isLowLight -> {
                    EnhancementStrategy.CLASSICAL_CLAHE_RETINEX
                }
                else -> EnhancementStrategy.PASSTHROUGH_FAST
            }
        }

        val temporalFrames = when {
            chosenStrategy == EnhancementStrategy.PASSTHROUGH_FAST -> 1
            scene.motionState == MotionState.WALKING || scene.motionState == MotionState.FAST_PAN -> 1
            scene.motionState == MotionState.STATIC_TRIPOD -> effectiveQuality.temporalWindow.coerceAtLeast(3)
            else -> effectiveQuality.temporalWindow.coerceAtMost(3)
        }

        val enableSuperRes = superResOnZoom && zoomRatio >= 1.8f && !hotDevice && !lowBattery &&
            effectiveQuality != QualityTier.THERMAL_THROTTLED

        val camMaxIso = scene.selectedCamera?.maxIso ?: 3200
        val camMinIso = scene.selectedCamera?.minIso ?: 100
        val targetIso = when {
            isExtremeDark -> (camMaxIso * 0.75f).roundToInt().coerceIn(camMinIso, camMaxIso)
            isLowLight -> (camMaxIso * 0.35f).roundToInt().coerceIn(camMinIso, camMaxIso)
            else -> (camMinIso * 2).coerceIn(camMinIso, camMaxIso)
        }

        val shutterMs = when {
            scene.motionState == MotionState.STATIC_TRIPOD && isExtremeDark -> 120f
            scene.motionState == MotionState.HANDHELD_STEADY && isLowLight -> 33f
            else -> 16.5f
        }

        val gain = when {
            effectiveLux < 0.2f -> 3.4f
            effectiveLux < 2.0f -> 2.4f
            effectiveLux < 15f -> 1.6f
            else -> 1.05f
        }

        val reason = buildString {
            append(chosenStrategy.label)
            append(" | ${"%.2f".format(effectiveLux)} lx")
            append(" | ${scene.motionState.label}")
            if (hotDevice) append(" | Thermal safe")
            if (lowBattery) append(" | Power saver")
        }

        return PipelineDecision(
            strategy = chosenStrategy,
            qualityTier = effectiveQuality,
            temporalFrameCount = temporalFrames,
            enableNeuralEnhancer = allowNeural && chosenStrategy == EnhancementStrategy.NEURAL_ZERO_DCE && models.zeroDceReady,
            enableNeuralDenoiser = allowNeural && chosenStrategy == EnhancementStrategy.NEURAL_NAFNET_DENOISE && models.nafNetReady,
            enableSuperResolution = enableSuperRes,
            pauseCameraProcessing = false,
            suggestRedShift = suggestRedShift,
            targetExposureGain = gain,
            suggestedIsoHint = targetIso,
            suggestedShutterMsHint = shutterMs,
            reason = reason
        )
    }

    private fun resolveExplicitStrategy(
        requested: EnhancementStrategy,
        allowNeural: Boolean,
        models: ModelAvailability
    ): EnhancementStrategy = when (requested) {
        EnhancementStrategy.NEURAL_ZERO_DCE ->
            if (allowNeural && models.zeroDceReady) requested else EnhancementStrategy.CLASSICAL_CLAHE_RETINEX
        EnhancementStrategy.NEURAL_NAFNET_DENOISE ->
            if (allowNeural && models.nafNetReady) requested else EnhancementStrategy.TEMPORAL_FUSION
        else -> requested
    }
}
