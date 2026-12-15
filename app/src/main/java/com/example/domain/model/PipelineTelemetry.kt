package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class DetectionCategory(val label: String) {
    PERSON("Person"),
    ANIMAL("Animal"),
    VEHICLE("Vehicle"),
    ROAD_OBJECT("Road Object")
}

@Serializable
data class DetectionBox(
    val id: Int,
    val category: DetectionCategory,
    val label: String,
    val confidence: Float,
    val leftNorm: Float,
    val topNorm: Float,
    val rightNorm: Float,
    val bottomNorm: Float
)

@Serializable
data class PipelineTelemetry(
    val fps: Float = 0f,
    val totalFrameMs: Float = 0f,
    val alignmentMs: Float = 0f,
    val enhancementMs: Float = 0f,
    val detectionMs: Float = 0f,
    val superResMs: Float = 0f,
    val colorMapMs: Float = 0f,
    val activeStrategy: EnhancementStrategy = EnhancementStrategy.CLASSICAL_CLAHE_RETINEX,
    val activeDelegate: String = "OPENCV",
    val activeQualityTier: QualityTier = QualityTier.BALANCED,
    val estimatedNoise: Float = 0f,
    val activeSensorCount: Int = 0,
    val droppedFrames: Long = 0L,
    val isAdaptiveDowngraded: Boolean = false,
    val meanFrameLuma: Float = 0.5f
)

data class ModelAvailability(
    val zeroDceReady: Boolean = false,
    val nafNetReady: Boolean = false,
    val detectorReady: Boolean = false,
    val yolo26Ready: Boolean = false,
    val superResReady: Boolean = false,
    val openCvReady: Boolean = false,
    val agslSupported: Boolean = false
)

@Serializable
data class StageBenchmarkEntry(
    val stageName: String,
    val backend: String,
    val avgMs: Float,
    val minMs: Float,
    val maxMs: Float,
    val resolution: String
)
