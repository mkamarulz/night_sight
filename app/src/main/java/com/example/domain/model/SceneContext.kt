package com.example.domain.model

import kotlinx.serialization.Serializable

@Serializable
enum class MotionState(val label: String) {
    STATIC_TRIPOD("Tripod / Locked"),
    HANDHELD_STEADY("Handheld Steady"),
    WALKING("Walking / Moving"),
    FAST_PAN("Fast Pan")
}

@Serializable
enum class ThermalState(val label: String, val thermalNoiseMultiplier: Float) {
    NOMINAL("Nominal", 1.0f),
    LIGHT("Warm", 1.15f),
    MODERATE("Elevated", 1.4f),
    SEVERE("Throttled", 1.8f),
    CRITICAL("Critical", 2.4f)
}

@Serializable
enum class TwilightPhase(val label: String) {
    DAYLIGHT("Daylight"),
    CIVIL_TWILIGHT("Civil Twilight"),
    NAUTICAL_TWILIGHT("Nautical Twilight"),
    ASTRONOMICAL_TWILIGHT("Astronomical Twilight"),
    NIGHT("True Night")
}

@Serializable
data class SolarLunarCondition(
    val twilightPhase: TwilightPhase = TwilightPhase.NIGHT,
    val solarElevationDeg: Double = -18.0,
    val sunriseTimeFormatted: String = "--:--",
    val sunsetTimeFormatted: String = "--:--",
    val moonPhaseName: String = "Unknown",
    val moonIlluminationPercent: Int = 0,
    val expectedAmbientLux: Float = 0.05f,
    val hasLocationFix: Boolean = false,
    val latitude: Double? = null,
    val longitude: Double? = null
)

@Serializable
data class SelectedCameraInfo(
    val cameraId: String,
    val physicalCameraId: String? = null,
    val apertureFNumber: Float = 1.8f,
    val focalLengthMm: Float = 24f,
    val minIso: Int = 100,
    val maxIso: Int = 3200,
    val minExposureNs: Long = 100_000L,
    val maxExposureNs: Long = 500_000_000L,
    val supportsRaw: Boolean = false,
    val supportsOis: Boolean = false,
    val hasFlash: Boolean = false,
    val hasDepth: Boolean = false,
    val hasIr: Boolean = false,
    val hardwareLevel: String = "FULL",
    val supportsEis: Boolean = false,
    val supportsLowLightBoostAe: Boolean = false,
    val sensorWidthMm: Float = 0f
)

@Serializable
data class SceneContext(
    val timestampMs: Long = 0L,
    val lux: Float = 5.0f,
    val hasLightSensor: Boolean = false,
    val estimatedEv: Float = 1.0f,
    val motionState: MotionState = MotionState.HANDHELD_STEADY,
    val shakeRmsRadPerSec: Float = 0.05f,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val azimuthDeg: Float = 0f,
    val gyroDeltaPitchRad: Float = 0f,
    val gyroDeltaYawRad: Float = 0f,
    val gyroDeltaRollRad: Float = 0f,
    val isPocketed: Boolean = false,
    val isWalkingDetected: Boolean = false,
    val thermalState: ThermalState = ThermalState.NOMINAL,
    val batteryPercent: Int = 100,
    val isCharging: Boolean = false,
    val batteryTempC: Float = 28.0f,
    val ambientTempC: Float? = null,
    val barometricAltitudeM: Float? = null,
    val ambientNoiseDb: Float? = null,
    val estimatedSceneNoise: Float = 0.1f,
    val solarLunar: SolarLunarCondition = SolarLunarCondition(),
    val selectedCamera: SelectedCameraInfo? = null,
    val activeSensorCount: Int = 0,
    val pluginOutputs: Map<String, String> = emptyMap()
)
