package com.example.sensors

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.LocationManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import com.example.domain.model.MotionState
import com.example.domain.model.SceneContext
import com.example.domain.model.SelectedCameraInfo
import com.example.domain.model.ThermalState
import com.example.domain.usecase.ComputeSolarLunarUseCase
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Singleton
class SensorFusionEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sensorManager: SensorManager,
    private val powerManager: PowerManager,
    private val locationManager: LocationManager,
    private val computeSolarLunar: ComputeSolarLunarUseCase,
    private val scanner: SensorCapabilityScanner
) : SensorEventListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val isStarted = AtomicBoolean(false)

    private val plugins = mutableListOf<SensorFusionPlugin>(
        EnvironmentalExtraSensorPlugin(),
        StepCounterPlugin()
    )

    private val _sceneContext = MutableStateFlow(
        SceneContext(
            timestampMs = System.currentTimeMillis(),
            solarLunar = computeSolarLunar()
        )
    )
    val sceneContext: StateFlow<SceneContext> = _sceneContext.asStateFlow()

    private var registeredCount = 0
    private var gyroRmsWindow = FloatArray(16)
    private var gyroIdx = 0
    private var lastGyroTimestampNs = 0L
    private var lastAccelMag = 9.81f
    private var lastStepTimeMs = 0L

    private val accelValues = FloatArray(3)
    private val magValues = FloatArray(3)
    private val rotMatrix = FloatArray(9)
    private val orientAngles = FloatArray(3)
    private var hasAccel = false
    private var hasMag = false

    private var batteryReceiver: BroadcastReceiver? = null
    private var periodicJob: Job? = null
    private var audioJob: Job? = null

    fun registerPlugin(plugin: SensorFusionPlugin) {
        if (plugins.none { it.pluginId == plugin.pluginId }) {
            plugins.add(plugin)
        }
    }

    fun start(selectedCamera: SelectedCameraInfo? = null) {
        if (!isStarted.compareAndSet(false, true)) {
            selectedCamera?.let { updateSelectedCamera(it) }
            return
        }

        val camInfo = selectedCamera ?: scanner.selectBestLowLightCamera()
        val hasLight = sensorManager.getDefaultSensor(Sensor.TYPE_LIGHT) != null

        _sceneContext.update {
            it.copy(
                hasLightSensor = hasLight,
                selectedCamera = camInfo,
                solarLunar = computeSolarLunar()
            )
        }

        val sensorTypes = listOf(
            Sensor.TYPE_LIGHT to SensorManager.SENSOR_DELAY_UI,
            Sensor.TYPE_ACCELEROMETER to SensorManager.SENSOR_DELAY_GAME,
            Sensor.TYPE_GYROSCOPE to SensorManager.SENSOR_DELAY_GAME,
            Sensor.TYPE_ROTATION_VECTOR to SensorManager.SENSOR_DELAY_GAME,
            Sensor.TYPE_MAGNETIC_FIELD to SensorManager.SENSOR_DELAY_UI,
            Sensor.TYPE_PRESSURE to SensorManager.SENSOR_DELAY_NORMAL,
            Sensor.TYPE_PROXIMITY to SensorManager.SENSOR_DELAY_UI,
            Sensor.TYPE_AMBIENT_TEMPERATURE to SensorManager.SENSOR_DELAY_NORMAL,
            Sensor.TYPE_STEP_DETECTOR to SensorManager.SENSOR_DELAY_NORMAL
        )

        var count = 0
        sensorTypes.forEach { (type, rate) ->
            sensorManager.getDefaultSensor(type)?.let { sensor ->
                if (sensorManager.registerListener(this, sensor, rate)) {
                    count++
                }
            }
        }

        // Register extra sensors matching SensorFusionPlugin implementations
        sensorManager.getSensorList(Sensor.TYPE_ALL).forEach { sensor ->
            if (plugins.any { it.supportsSensor(sensor) }) {
                if (sensorManager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_NORMAL)) {
                    count++
                }
            }
        }
        registeredCount = count
        _sceneContext.update { it.copy(activeSensorCount = registeredCount) }

        registerBatteryMonitor()
        startPeriodicEnvironmentLoop()
    }

    fun stop() {
        if (!isStarted.compareAndSet(true, false)) return
        sensorManager.unregisterListener(this)
        batteryReceiver?.let { runCatching { context.unregisterReceiver(it) } }
        batteryReceiver = null
        periodicJob?.cancel()
        periodicJob = null
        stopAudioMonitor()
    }

    fun updateSelectedCamera(cameraInfo: SelectedCameraInfo) {
        _sceneContext.update { it.copy(selectedCamera = cameraInfo) }
    }

    fun setAudioMonitorEnabled(enabled: Boolean) {
        if (enabled) startAudioMonitor() else stopAudioMonitor()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val nowMs = System.currentTimeMillis()
        when (event.sensor.type) {
            Sensor.TYPE_LIGHT -> {
                val lux = event.values[0].coerceAtLeast(0.0001f)
                val ev = ln(lux / 2.5f) / ln(2.0f)
                _sceneContext.update {
                    it.copy(timestampMs = nowMs, lux = lux, hasLightSensor = true, estimatedEv = ev)
                }
            }

            Sensor.TYPE_ACCELEROMETER -> {
                System.arraycopy(event.values, 0, accelValues, 0, 3)
                hasAccel = true
                val mag = sqrt(
                    accelValues[0] * accelValues[0] +
                        accelValues[1] * accelValues[1] +
                        accelValues[2] * accelValues[2]
                )
                val delta = abs(mag - lastAccelMag)
                lastAccelMag = mag
                val walkingFallback = delta > 2.1f
                if (walkingFallback) {
                    lastStepTimeMs = nowMs
                }
                if (!hasMag) {
                    val pitch = Math.toDegrees(kotlin.math.atan2(-accelValues[0].toDouble(), sqrt((accelValues[1] * accelValues[1] + accelValues[2] * accelValues[2]).toDouble()))).toFloat()
                    val roll = Math.toDegrees(kotlin.math.atan2(accelValues[1].toDouble(), accelValues[2].toDouble())).toFloat()
                    _sceneContext.update { it.copy(pitchDeg = pitch, rollDeg = roll) }
                }
            }

            Sensor.TYPE_GYROSCOPE -> {
                val gx = event.values[0]
                val gy = event.values[1]
                val gz = event.values[2]
                val omega = sqrt(gx * gx + gy * gy + gz * gz)
                gyroRmsWindow[gyroIdx % gyroRmsWindow.size] = omega * omega
                gyroIdx++
                val rms = sqrt(gyroRmsWindow.average().toFloat())

                val dtSec = if (lastGyroTimestampNs > 0L) {
                    ((event.timestamp - lastGyroTimestampNs) / 1e9f).coerceIn(0f, 0.1f)
                } else 0f
                lastGyroTimestampNs = event.timestamp

                val walkingActive = (nowMs - lastStepTimeMs) < 1800L
                val motionState = when {
                    rms < 0.015f && !walkingActive -> MotionState.STATIC_TRIPOD
                    rms > 0.85f -> MotionState.FAST_PAN
                    walkingActive || rms > 0.25f -> MotionState.WALKING
                    else -> MotionState.HANDHELD_STEADY
                }

                _sceneContext.update {
                    it.copy(
                        timestampMs = nowMs,
                        shakeRmsRadPerSec = rms,
                        motionState = motionState,
                        isWalkingDetected = walkingActive,
                        gyroDeltaPitchRad = gx * dtSec,
                        gyroDeltaYawRad = gy * dtSec,
                        gyroDeltaRollRad = gz * dtSec
                    )
                }
            }

            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orientAngles)
                val azimuth = ((Math.toDegrees(orientAngles[0].toDouble()) + 360.0) % 360.0).toFloat()
                val pitch = Math.toDegrees(orientAngles[1].toDouble()).toFloat()
                val roll = Math.toDegrees(orientAngles[2].toDouble()).toFloat()
                _sceneContext.update {
                    it.copy(azimuthDeg = azimuth, pitchDeg = pitch, rollDeg = roll)
                }
            }

            Sensor.TYPE_MAGNETIC_FIELD -> {
                System.arraycopy(event.values, 0, magValues, 0, 3)
                hasMag = true
                if (hasAccel && SensorManager.getRotationMatrix(rotMatrix, null, accelValues, magValues)) {
                    SensorManager.getOrientation(rotMatrix, orientAngles)
                    val azimuth = ((Math.toDegrees(orientAngles[0].toDouble()) + 360.0) % 360.0).toFloat()
                    _sceneContext.update { it.copy(azimuthDeg = azimuth) }
                }
            }

            Sensor.TYPE_PRESSURE -> {
                val hPa = event.values[0].coerceAtLeast(100f)
                val altitudeM = SensorManager.getAltitude(SensorManager.PRESSURE_STANDARD_ATMOSPHERE, hPa)
                _sceneContext.update { it.copy(barometricAltitudeM = altitudeM) }
            }

            Sensor.TYPE_PROXIMITY -> {
                val maxRange = event.sensor.maximumRange
                val isPocketed = event.values[0] < minOf(maxRange, 3.0f)
                _sceneContext.update { it.copy(isPocketed = isPocketed) }
            }

            Sensor.TYPE_AMBIENT_TEMPERATURE -> {
                _sceneContext.update { it.copy(ambientTempC = event.values[0]) }
            }

            Sensor.TYPE_STEP_DETECTOR -> {
                lastStepTimeMs = nowMs
                _sceneContext.update { it.copy(isWalkingDetected = true) }
            }
        }

        // Dispatch to extensible SensorFusionPlugin list
        plugins.forEach { plugin ->
            if (plugin.supportsSensor(event.sensor)) {
                plugin.onSensorEvent(event)?.let { (k, v) ->
                    _sceneContext.update { ctx ->
                        ctx.copy(pluginOutputs = ctx.pluginOutputs + (k to v))
                    }
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun registerBatteryMonitor() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                intent ?: return
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
                val pct = if (level >= 0) (level * 100 / scale) else 100
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                    status == BatteryManager.BATTERY_STATUS_FULL
                val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 280)
                val tempC = tempTenths / 10f
                _sceneContext.update {
                    it.copy(batteryPercent = pct, isCharging = charging, batteryTempC = tempC)
                }
            }
        }
        batteryReceiver = receiver
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }

    private fun startPeriodicEnvironmentLoop() {
        periodicJob = scope.launch {
            while (isActive) {
                val thermal = readThermalState()
                val (lat, lon) = readCoarseLocationOrNull()
                val solarLunar = computeSolarLunar(
                    epochMillis = System.currentTimeMillis(),
                    latitude = lat,
                    longitude = lon
                )
                val current = _sceneContext.value
                val noiseModel = estimateSensorNoise(
                    lux = if (current.hasLightSensor) current.lux else solarLunar.expectedAmbientLux,
                    thermalState = thermal,
                    batteryTempC = current.batteryTempC
                )
                _sceneContext.update {
                    it.copy(
                        thermalState = thermal,
                        solarLunar = solarLunar,
                        estimatedSceneNoise = noiseModel,
                        isWalkingDetected = (System.currentTimeMillis() - lastStepTimeMs) < 1800L
                    )
                }
                delay(2000L)
            }
        }
    }

    private fun readThermalState(): ThermalState {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            return when (powerManager.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> ThermalState.NOMINAL
                PowerManager.THERMAL_STATUS_LIGHT -> ThermalState.LIGHT
                PowerManager.THERMAL_STATUS_MODERATE -> ThermalState.MODERATE
                PowerManager.THERMAL_STATUS_SEVERE -> ThermalState.SEVERE
                PowerManager.THERMAL_STATUS_CRITICAL,
                PowerManager.THERMAL_STATUS_EMERGENCY,
                PowerManager.THERMAL_STATUS_SHUTDOWN -> ThermalState.CRITICAL
                else -> ThermalState.NOMINAL
            }
        }
        val temp = _sceneContext.value.batteryTempC
        return when {
            temp >= 46f -> ThermalState.CRITICAL
            temp >= 42f -> ThermalState.SEVERE
            temp >= 38f -> ThermalState.MODERATE
            temp >= 34f -> ThermalState.LIGHT
            else -> ThermalState.NOMINAL
        }
    }

    @SuppressLint("MissingPermission")
    private fun readCoarseLocationOrNull(): Pair<Double?, Double?> {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null to null

        val providers = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
        for (p in providers) {
            val loc = runCatching { locationManager.getLastKnownLocation(p) }.getOrNull()
            if (loc != null) return loc.latitude to loc.longitude
        }
        return null to null
    }

    @SuppressLint("MissingPermission")
    private fun startAudioMonitor() {
        if (audioJob?.isActive == true) return
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return

        audioJob = scope.launch(Dispatchers.IO) {
            val sampleRate = 16000
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val recorder = runCatching {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
            }.getOrNull() ?: return@launch

            val buffer = ShortArray(minBuf / 2)
            try {
                recorder.startRecording()
                while (isActive) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        var sumSq = 0.0
                        for (i in 0 until read) {
                            val s = buffer[i].toDouble()
                            sumSq += s * s
                        }
                        val rms = sqrt(sumSq / read).coerceAtLeast(1.0)
                        val db = (20.0 * log10(rms)).toFloat().coerceIn(0f, 100f)
                        _sceneContext.update { it.copy(ambientNoiseDb = db) }
                    }
                    delay(150L)
                }
            } catch (_: Exception) {
                // Graceful audio stop
            } finally {
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
                _sceneContext.update { it.copy(ambientNoiseDb = null) }
            }
        }
    }

    private fun stopAudioMonitor() {
        audioJob?.cancel()
        audioJob = null
        _sceneContext.update { it.copy(ambientNoiseDb = null) }
    }

    private fun estimateSensorNoise(
        lux: Float,
        thermalState: ThermalState,
        batteryTempC: Float
    ): Float {
        val darkTerm = (1.0f / (lux + 0.1f).pow(0.35f)).coerceIn(0.05f, 1.0f)
        val tempFactor = thermalState.thermalNoiseMultiplier *
            (1.0f + ((batteryTempC - 25f).coerceAtLeast(0f) * 0.025f))
        return (darkTerm * 0.35f * tempFactor).coerceIn(0.02f, 1.0f)
    }
}
