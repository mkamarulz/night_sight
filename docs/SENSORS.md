# NightSight Sensor Discovery & Fusion

## Sensor Capability Scanner

On first launch (and on-demand via the Diagnostics screen), `SensorCapabilityScanner`:
1. Calls `SensorManager.getSensorList(Sensor.TYPE_ALL)` and records each sensor's `name`, `vendor`, `type`, `version`, `maxRange`, `resolution`, `powerMa`, `minDelayUs`, `maxDelayUs`, `fifoReservedEventCount`, `fifoMaxEventCount`, `isWakeUpSensor`, and `isDynamicSensor`.
2. Enumerates every logical and physical camera via `CameraManager.cameraIdList` and `CameraCharacteristics` (lens facing, focal lengths, apertures, sensor physical size, ISO range, exposure range, hardware level, RAW capability, OIS/EIS, flash, depth, and monochrome/NIR CFA).
3. Checks `PackageManager.hasSystemFeature(...)` for hardware capabilities (`FEATURE_SENSOR_LIGHT`, `FEATURE_CAMERA_FLASH`, `FEATURE_CAMERA_CAPABILITY_RAW`, `FEATURE_CAMERA_AR`, UWB, NFC, barometer, step detector, microphone).
4. Assigns `GREEN` (optimal), `YELLOW` (degraded/fallback active), or `RED` (unavailable) status and exports full JSON and Markdown reports.

---

## Sensor Fusion Matrix

| Sensor / Source | Feeds Into `SceneContext` | Pipeline Behavior | Graceful Fallback if Missing |
|---|---|---|---|
| Ambient Light (`TYPE_LIGHT`) | `lux`, `estimatedEv` | Drives auto-exposure gain, strategy choice, and red-shift suggestion | Uses `ComputeSolarLunarUseCase` astronomical expected lux |
| Accelerometer (`TYPE_ACCELEROMETER`) | `pitchDeg`, `rollDeg`, `isWalkingDetected` | Shake & walking classification | Assumes handheld steady unless gyro reports motion |
| Gyroscope (`TYPE_GYROSCOPE`) | `shakeRmsRadPerSec`, `motionState`, `gyroDelta*Rad` | Tripod detection (`< 0.015 rad/s`), temporal alignment priors | Pure OpenCV `phaseCorrelate` image alignment |
| Rotation Vector (`TYPE_ROTATION_VECTOR`) | `azimuthDeg`, `pitchDeg`, `rollDeg` | Center horizon level reticle | Accelerometer + magnetometer tilt fallback |
| Magnetometer (`TYPE_MAGNETIC_FIELD`) | `azimuthDeg` | Top HUD compass tape & sidecar metadata | Heading stays at `000°` |
| Barometer (`TYPE_PRESSURE`) | `barometricAltitudeM` | Logged in capture sidecar metadata | Omitted (`null`) from sidecar JSON |
| Proximity (`TYPE_PROXIMITY`) | `isPocketed` | Pauses camera & CV pipeline when covered | Manual screen lock / pause |
| Thermal (`PowerManager` / `TYPE_AMBIENT_TEMPERATURE`) | `thermalState`, `batteryTempC` | Scales sensor noise estimate; throttles neural passes at `SEVERE` | Uses battery temperature curve fallback |
| Battery (`ACTION_BATTERY_CHANGED`) | `batteryPercent`, `isCharging` | Forces `THERMAL_THROTTLED` power-saving pipeline at `<= 15%` | Assumes nominal power |
| Step Detector (`TYPE_STEP_DETECTOR`) | `isWalkingDetected` | Relaxes multi-frame fusion while walking | Accelerometer jerk peak detector |
| Coarse Location + Clock | `solarLunar` | Computes sunrise/sunset, twilight phase, moon phase & illumination | Mid-latitude default + device clock |
| Microphone (`AudioRecord`) | `ambientNoiseDb` | Optional live dB readout & sound-triggered recording | Disabled unless user enables & grants `RECORD_AUDIO` |
| Camera2 Characteristics | `selectedCamera` | Selects back lens with lowest aperture f-number + OIS/RAW | Falls back to `CameraSelector.DEFAULT_BACK_CAMERA` |

---

## Extending with `SensorFusionPlugin`

Any extra sensor (e.g., relative humidity, hinge angle, step counter, significant motion) is automatically routed to registered `SensorFusionPlugin` implementations without modifying the core CV pipeline:

```kotlin
interface SensorFusionPlugin {
    val pluginId: String
    val displayName: String
    fun supportsSensor(sensor: Sensor): Boolean
    fun onSensorEvent(event: SensorEvent): Pair<String, String>?
}
```
