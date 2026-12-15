package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class SensorStatus(val label: String) {
    GREEN("Active / Optimal"),
    YELLOW("Degraded / Fallback"),
    RED("Unavailable")
}

@Serializable
data class SensorDescriptor(
    val name: String,
    val vendor: String,
    val type: Int,
    val stringType: String,
    val version: Int,
    val maxRange: Float,
    val resolution: Float,
    val powerMa: Float,
    val minDelayUs: Int,
    val maxDelayUs: Int,
    val fifoReservedEventCount: Int,
    val fifoMaxEventCount: Int,
    val isWakeUpSensor: Boolean,
    val isDynamicSensor: Boolean,
    val status: SensorStatus,
    val roleInNightSight: String
)

@Serializable
data class CameraDescriptor(
    val cameraId: String,
    val isLogicalMultiCamera: Boolean,
    val physicalCameraIds: List<String>,
    val lensFacing: String,
    val focalLengthsMm: List<Float>,
    val apertures: List<Float>,
    val sensorSizeMm: String,
    val isoRange: String,
    val exposureRangeMs: String,
    val hardwareLevel: String,
    val supportsRaw: Boolean,
    val supportsOis: Boolean,
    val supportsEis: Boolean,
    val hasFlash: Boolean,
    val supportsDepth: Boolean,
    val supportsIrOrMonochrome: Boolean,
    val lowLightScore: Int,
    val status: SensorStatus
)

@Serializable
data class HardwareFeatureDescriptor(
    val featureName: String,
    val displayName: String,
    val available: Boolean,
    val status: SensorStatus,
    val fallbackBehavior: String
)

@Serializable
data class DeviceCapabilitiesReport(
    val scannedAtIso: String,
    val deviceManufacturer: String,
    val deviceModel: String,
    val androidSdkInt: Int,
    val sensors: List<SensorDescriptor>,
    val cameras: List<CameraDescriptor>,
    val hardwareFeatures: List<HardwareFeatureDescriptor>,
    val recommendedCameraId: String?,
    val greenCount: Int,
    val yellowCount: Int,
    val redCount: Int
)
