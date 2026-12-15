package com.example.sensors

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.os.Build
import com.example.domain.model.CameraDescriptor
import com.example.domain.model.DeviceCapabilitiesReport
import com.example.domain.model.HardwareFeatureDescriptor
import com.example.domain.model.SelectedCameraInfo
import com.example.domain.model.SensorDescriptor
import com.example.domain.model.SensorStatus
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Singleton
class SensorCapabilityScanner @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sensorManager: SensorManager,
    private val cameraManager: CameraManager
) {
    private val json = Json { prettyPrint = true }

    fun scan(): DeviceCapabilitiesReport {
        val sensors = scanSensors()
        val cameras = scanCameras()
        val features = scanFeatures()

        val recommendedCam = cameras
            .filter { it.lensFacing == "BACK" }
            .maxByOrNull { it.lowLightScore }
            ?.cameraId ?: cameras.firstOrNull()?.cameraId

        val allStatuses = sensors.map { it.status } + cameras.map { it.status } + features.map { it.status }
        return DeviceCapabilitiesReport(
            scannedAtIso = Instant.now().toString(),
            deviceManufacturer = Build.MANUFACTURER,
            deviceModel = Build.MODEL,
            androidSdkInt = Build.VERSION.SDK_INT,
            sensors = sensors,
            cameras = cameras,
            hardwareFeatures = features,
            recommendedCameraId = recommendedCam,
            greenCount = allStatuses.count { it == SensorStatus.GREEN },
            yellowCount = allStatuses.count { it == SensorStatus.YELLOW },
            redCount = allStatuses.count { it == SensorStatus.RED }
        )
    }

    fun selectBestLowLightCamera(report: DeviceCapabilitiesReport = scan()): SelectedCameraInfo? {
        val targetId = report.recommendedCameraId ?: return null
        return runCatching {
            val chars = cameraManager.getCameraCharacteristics(targetId)
            val apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList().orEmpty()
            val focals = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList().orEmpty()
            val isoRange = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
            val expRange = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
            val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet().orEmpty()
            val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.toSet().orEmpty()
            val eisModes = chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)?.toSet().orEmpty()
            val aeModes = chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES)?.toSet().orEmpty()
            val flashAvailable = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val cfa = chars.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)
            val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
            val hwLevelInt = chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
            val hwLevel = when (hwLevelInt) {
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                else -> "LEGACY"
            }
            val supportsLlbAe = Build.VERSION.SDK_INT >= 35 &&
                CameraMetadata.CONTROL_AE_MODE_ON_LOW_LIGHT_BOOST_BRIGHTNESS_PRIORITY in aeModes

            SelectedCameraInfo(
                cameraId = targetId,
                physicalCameraId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    chars.physicalCameraIds.firstOrNull()
                } else null,
                apertureFNumber = apertures.minOrNull() ?: 1.8f,
                focalLengthMm = focals.firstOrNull() ?: 24f,
                minIso = isoRange?.lower ?: 100,
                maxIso = isoRange?.upper ?: 3200,
                minExposureNs = expRange?.lower ?: 100_000L,
                maxExposureNs = expRange?.upper ?: 500_000_000L,
                supportsRaw = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps,
                supportsOis = CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON in oisModes,
                hasFlash = flashAvailable,
                hasDepth = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT in caps,
                hasIr = cfa == CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_MONO ||
                    cfa == CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_NIR,
                hardwareLevel = hwLevel,
                supportsEis = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON in eisModes,
                supportsLowLightBoostAe = supportsLlbAe,
                sensorWidthMm = sensorSize?.width ?: 0f
            )
        }.getOrNull()
    }

    private fun scanSensors(): List<SensorDescriptor> {
        val rawList = sensorManager.getSensorList(Sensor.TYPE_ALL)
        val discovered = rawList.map { s ->
            val role = sensorRoleDescription(s.type)
            val status = if (s.minDelay >= 0 && s.maximumRange > 0f) SensorStatus.GREEN else SensorStatus.YELLOW
            SensorDescriptor(
                name = s.name,
                vendor = s.vendor,
                type = s.type,
                stringType = s.stringType ?: "type.${s.type}",
                version = s.version,
                maxRange = s.maximumRange,
                resolution = s.resolution,
                powerMa = s.power,
                minDelayUs = s.minDelay,
                maxDelayUs = s.maxDelay,
                fifoReservedEventCount = s.fifoReservedEventCount,
                fifoMaxEventCount = s.fifoMaxEventCount,
                isWakeUpSensor = s.isWakeUpSensor,
                isDynamicSensor = s.isDynamicSensor,
                status = status,
                roleInNightSight = role
            )
        }

        val coreTypes = listOf(
            Sensor.TYPE_LIGHT to "Missing Light Sensor (Fallback: astronomical + EV estimation)",
            Sensor.TYPE_ACCELEROMETER to "Missing Accelerometer (Fallback: frame-based motion)",
            Sensor.TYPE_GYROSCOPE to "Missing Gyroscope (Fallback: phase correlation alignment)",
            Sensor.TYPE_MAGNETIC_FIELD to "Missing Magnetometer (Compass overlay disabled)",
            Sensor.TYPE_PRESSURE to "Missing Barometer (Altitude omitted from metadata)",
            Sensor.TYPE_PROXIMITY to "Missing Proximity (Pocket auto-pause disabled)",
            Sensor.TYPE_AMBIENT_TEMPERATURE to "Missing Ambient Thermometer (Using battery/PowerManager thermal)"
        )
        val presentTypes = rawList.map { it.type }.toSet()
        val missingCore = coreTypes
            .filter { (type, _) -> type !in presentTypes }
            .map { (type, fallbackNote) ->
                val isCritical = type == Sensor.TYPE_LIGHT || type == Sensor.TYPE_GYROSCOPE
                SensorDescriptor(
                    name = "Missing Core Sensor (#$type)",
                    vendor = "N/A",
                    type = type,
                    stringType = sensorTypeName(type),
                    version = 0,
                    maxRange = 0f,
                    resolution = 0f,
                    powerMa = 0f,
                    minDelayUs = 0,
                    maxDelayUs = 0,
                    fifoReservedEventCount = 0,
                    fifoMaxEventCount = 0,
                    isWakeUpSensor = false,
                    isDynamicSensor = false,
                    status = if (isCritical) SensorStatus.YELLOW else SensorStatus.RED,
                    roleInNightSight = fallbackNote
                )
            }
        return discovered + missingCore
    }

    private fun scanCameras(): List<CameraDescriptor> {
        val ids = runCatching { cameraManager.cameraIdList }.getOrDefault(emptyArray())
        return ids.mapNotNull { id ->
            runCatching {
                val c = cameraManager.getCameraCharacteristics(id)
                val facing = when (c.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_BACK -> "BACK"
                    CameraCharacteristics.LENS_FACING_FRONT -> "FRONT"
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "EXTERNAL"
                    else -> "UNKNOWN"
                }
                val caps = c.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet().orEmpty()
                val isLogical = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA in caps
                val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    c.physicalCameraIds.toList()
                } else emptyList()
                val focals = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.toList().orEmpty()
                val apertures = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.toList().orEmpty()
                val sensorSize = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
                val isoRange = c.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
                val expRange = c.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
                val hwLevelInt = c.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)
                val hwLevel = when (hwLevelInt) {
                    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                    CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                    else -> "LEGACY"
                }
                val supportsRaw = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps
                val oisModes = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION)?.toSet().orEmpty()
                val eisModes = c.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)?.toSet().orEmpty()
                val supportsOis = CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON in oisModes
                val supportsEis = CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON in eisModes
                val hasFlash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                val supportsDepth = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT in caps
                val cfa = c.get(CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT)
                val isMonoOrIr = cfa == CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_MONO ||
                    cfa == CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_NIR

                var score = 0
                if (facing == "BACK") score += 40
                if (hwLevel == "LEVEL_3" || hwLevel == "FULL") score += 25
                if (supportsRaw) score += 15
                if (supportsOis) score += 18
                val minAperture = apertures.minOrNull() ?: 2.4f
                score += ((3.0f - minAperture).coerceAtLeast(0f) * 18f).toInt()
                if ((sensorSize?.width ?: 0f) >= 7.0f) score += 12 // Large main sensor (e.g., IMX766V)
                if ((isoRange?.upper ?: 0) >= 6400) score += 10
                if (id == "0") score += 5 // Prefer primary logical/main back lens over aux telephoto/ultrawide

                val status = when {
                    hwLevel == "LEVEL_3" || hwLevel == "FULL" -> SensorStatus.GREEN
                    hwLevel == "LIMITED" -> SensorStatus.YELLOW
                    else -> SensorStatus.RED
                }

                CameraDescriptor(
                    cameraId = id,
                    isLogicalMultiCamera = isLogical,
                    physicalCameraIds = physicalIds,
                    lensFacing = facing,
                    focalLengthsMm = focals,
                    apertures = apertures,
                    sensorSizeMm = sensorSize?.let { "${"%.2f".format(it.width)}x${"%.2f".format(it.height)}mm" } ?: "N/A",
                    isoRange = isoRange?.let { "${it.lower}-${it.upper}" } ?: "Auto",
                    exposureRangeMs = expRange?.let { "${"%.2f".format(it.lower / 1e6)}-${"%.0f".format(it.upper / 1e6)}ms" } ?: "Auto",
                    hardwareLevel = hwLevel,
                    supportsRaw = supportsRaw,
                    supportsOis = supportsOis,
                    supportsEis = supportsEis,
                    hasFlash = hasFlash,
                    supportsDepth = supportsDepth,
                    supportsIrOrMonochrome = isMonoOrIr,
                    lowLightScore = score,
                    status = status
                )
            }.getOrNull()
        }
    }

    private fun scanFeatures(): List<HardwareFeatureDescriptor> {
        val pm = context.packageManager
        val checks = listOf(
            Triple(PackageManager.FEATURE_CAMERA_ANY, "Camera Hardware", "Required for optical night vision"),
            Triple(PackageManager.FEATURE_CAMERA_FLASH, "Torch / Flash", "Torch illumination unavailable"),
            Triple(PackageManager.FEATURE_CAMERA_CAPABILITY_RAW, "RAW DNG Capture", "Falls back to YUV multi-frame HDR+"),
            Triple(PackageManager.FEATURE_CAMERA_LEVEL_FULL, "Camera2 FULL / Manual", "Uses CameraX auto-exposure compensation"),
            Triple(PackageManager.FEATURE_CAMERA_AR, "ARCore / Depth Tracking", "Uses IMU + optical flow alignment"),
            Triple(PackageManager.FEATURE_SENSOR_LIGHT, "Ambient Light (Lux)", "Estimates EV from camera histogram + solar context"),
            Triple(PackageManager.FEATURE_SENSOR_GYROSCOPE, "Gyroscope", "Uses optical flow / phase correlation alignment"),
            Triple(PackageManager.FEATURE_SENSOR_ACCELEROMETER, "Accelerometer", "Disables shake classification"),
            Triple(PackageManager.FEATURE_SENSOR_COMPASS, "Magnetometer / Compass", "Compass azimuth tape hidden"),
            Triple(PackageManager.FEATURE_SENSOR_BAROMETER, "Barometer", "Altitude omitted from metadata"),
            Triple(PackageManager.FEATURE_SENSOR_PROXIMITY, "Proximity Sensor", "Manual sleep instead of pocket auto-pause"),
            Triple(PackageManager.FEATURE_SENSOR_STEP_DETECTOR, "Step Detector", "Uses accelerometer variance for walking detect"),
            Triple(PackageManager.FEATURE_MICROPHONE, "Microphone", "Audio dB & sound trigger disabled"),
            Triple(PackageManager.FEATURE_NFC, "NFC", "Diagnostic record only"),
            Triple("android.hardware.uwb", "Ultra-Wideband (UWB)", "Diagnostic record only")
        )
        return checks.map { (feature, display, fallback) ->
            val available = pm.hasSystemFeature(feature)
            HardwareFeatureDescriptor(
                featureName = feature,
                displayName = display,
                available = available,
                status = if (available) SensorStatus.GREEN else SensorStatus.YELLOW,
                fallbackBehavior = if (available) "Hardware supported" else fallback
            )
        }
    }

    fun exportToJson(report: DeviceCapabilitiesReport): String = json.encodeToString(report)

    fun exportToMarkdown(report: DeviceCapabilitiesReport): String = buildString {
        appendLine("# NightSight Device Capabilities Report")
        appendLine()
        appendLine("- **Device**: ${report.deviceManufacturer} ${report.deviceModel} (SDK ${report.androidSdkInt})")
        appendLine("- **Scanned At**: ${report.scannedAtIso}")
        appendLine("- **Recommended Low-Light Camera**: ID `${report.recommendedCameraId ?: "None"}`")
        appendLine("- **Status Summary**: ${report.greenCount} Green | ${report.yellowCount} Yellow | ${report.redCount} Red")
        appendLine()
        appendLine("## Cameras")
        appendLine("| ID | Facing | HW Level | Apertures | ISO Range | RAW | OIS | Depth | Score | Status |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|")
        report.cameras.forEach { c ->
            appendLine("| ${c.cameraId} | ${c.lensFacing} | ${c.hardwareLevel} | ${c.apertures.joinToString("/")} | ${c.isoRange} | ${c.supportsRaw} | ${c.supportsOis} | ${c.supportsDepth} | ${c.lowLightScore} | ${c.status.name} |")
        }
        appendLine()
        appendLine("## Hardware Features")
        appendLine("| Feature | Available | Status | Fallback |")
        appendLine("|---|---|---|---|")
        report.hardwareFeatures.forEach { f ->
            appendLine("| ${f.displayName} (`${f.featureName}`) | ${f.available} | ${f.status.name} | ${f.fallbackBehavior} |")
        }
        appendLine()
        appendLine("## Sensors (${report.sensors.size})")
        appendLine("| Name | Vendor | Type | Range | Resolution | Power (mA) | MinDelay (us) | WakeUp | Dynamic | Status | Role |")
        appendLine("|---|---|---|---|---|---|---|---|---|---|---|")
        report.sensors.forEach { s ->
            appendLine("| ${s.name} | ${s.vendor} | ${s.stringType} | ${s.maxRange} | ${s.resolution} | ${s.powerMa} | ${s.minDelayUs} | ${s.isWakeUpSensor} | ${s.isDynamicSensor} | ${s.status.name} | ${s.roleInNightSight} |")
        }
    }

    private fun sensorRoleDescription(type: Int): String = when (type) {
        Sensor.TYPE_LIGHT -> "Drives EV estimation, auto strategy & red-shift"
        Sensor.TYPE_ACCELEROMETER -> "Shake RMS & handheld vs tripod detection"
        Sensor.TYPE_GYROSCOPE -> "Gyro frame-alignment priors for temporal fusion"
        Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR -> "Pitch/roll level indicator & horizon lock"
        Sensor.TYPE_MAGNETIC_FIELD -> "Compass heading overlay & sidecar azimuth"
        Sensor.TYPE_PRESSURE -> "Barometric altitude in capture metadata"
        Sensor.TYPE_PROXIMITY -> "Pocket/cover detection pauses camera"
        Sensor.TYPE_AMBIENT_TEMPERATURE -> "Ambient thermal noise compensation"
        Sensor.TYPE_STEP_DETECTOR, Sensor.TYPE_STEP_COUNTER -> "Walking detection relaxes heavy neural fusion"
        else -> "Exposed via SensorFusionPlugin interface"
    }

    private fun sensorTypeName(type: Int): String = when (type) {
        Sensor.TYPE_LIGHT -> Sensor.STRING_TYPE_LIGHT
        Sensor.TYPE_ACCELEROMETER -> Sensor.STRING_TYPE_ACCELEROMETER
        Sensor.TYPE_GYROSCOPE -> Sensor.STRING_TYPE_GYROSCOPE
        Sensor.TYPE_MAGNETIC_FIELD -> Sensor.STRING_TYPE_MAGNETIC_FIELD
        Sensor.TYPE_PRESSURE -> Sensor.STRING_TYPE_PRESSURE
        Sensor.TYPE_PROXIMITY -> Sensor.STRING_TYPE_PROXIMITY
        Sensor.TYPE_AMBIENT_TEMPERATURE -> Sensor.STRING_TYPE_AMBIENT_TEMPERATURE
        else -> "android.sensor.type_$type"
    }
}
