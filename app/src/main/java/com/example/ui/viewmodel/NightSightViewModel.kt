package com.example.ui.viewmodel

import androidx.camera.core.ImageProxy
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.camera.CameraController
import com.example.camera.ManualCameraSettings
import com.example.data.NightSightPreferencesRepository
import com.example.domain.model.AutoCameraProfile
import com.example.domain.model.DeviceCapabilitiesReport
import com.example.domain.model.DisplayMode
import com.example.domain.model.EnhancementStrategy
import com.example.domain.model.ModelAvailability
import com.example.domain.model.ModelChoice
import com.example.domain.model.QualityTier
import com.example.domain.model.SceneContext
import com.example.domain.model.StageBenchmarkEntry
import com.example.domain.model.UserPreferences
import com.example.domain.model.VideoCodecChoice
import com.example.domain.usecase.AutoCameraControlDecision
import com.example.domain.usecase.AutoDayNightEvaluation
import com.example.domain.usecase.EvaluateAutoDayNightModeUseCase
import com.example.domain.usecase.OptimizeCameraForDetectionUseCase
import com.example.media.MediaCodecVideoRecorder
import com.example.media.MediaSaver
import com.example.sensors.SensorCapabilityScanner
import com.example.sensors.SensorFusionEngine
import com.example.vision.EnhancedFrameResult
import com.example.vision.NightVisionPipeline
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class RecordingUiState(
    val isRecording: Boolean = false,
    val elapsedSeconds: Int = 0,
    val isBurstCapturing: Boolean = false,
    val burstProgressText: String? = null
)

@HiltViewModel
class NightSightViewModel @Inject constructor(
    private val sensorFusionEngine: SensorFusionEngine,
    private val capabilityScanner: SensorCapabilityScanner,
    private val cameraController: CameraController,
    private val pipeline: NightVisionPipeline,
    private val videoRecorder: MediaCodecVideoRecorder,
    private val mediaSaver: MediaSaver,
    private val prefsRepo: NightSightPreferencesRepository,
    private val optimizeCameraForDetection: OptimizeCameraForDetectionUseCase,
    private val evaluateAutoDayNightMode: EvaluateAutoDayNightModeUseCase
) : ViewModel() {

    val sceneContext: StateFlow<SceneContext> = sensorFusionEngine.sceneContext

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = UserPreferences()
    )

    val latestFrame: StateFlow<EnhancedFrameResult> = pipeline.latestFrame
    val modelAvailability: StateFlow<ModelAvailability> = pipeline.modelAvailability
    val cameraReady: StateFlow<Boolean> = cameraController.cameraReady
    val zoomRange: StateFlow<Pair<Float, Float>> = cameraController.zoomRange
    val exposureRange: StateFlow<android.util.Range<Int>> = cameraController.exposureCompRange
    val lowLightBoostActive: StateFlow<Boolean> = cameraController.lowLightBoostActive

    private val _manualSettings = MutableStateFlow(ManualCameraSettings())
    val manualSettings: StateFlow<ManualCameraSettings> = _manualSettings.asStateFlow()

    private val _autoCameraDecision = MutableStateFlow<AutoCameraControlDecision?>(null)
    val autoCameraDecision: StateFlow<AutoCameraControlDecision?> = _autoCameraDecision.asStateFlow()

    private val _autoDayNightEvaluation = MutableStateFlow<AutoDayNightEvaluation?>(null)
    val autoDayNightEvaluation: StateFlow<AutoDayNightEvaluation?> = _autoDayNightEvaluation.asStateFlow()

    private val _recordingState = MutableStateFlow(RecordingUiState())
    val recordingState: StateFlow<RecordingUiState> = _recordingState.asStateFlow()

    private val _capabilitiesReport = MutableStateFlow<DeviceCapabilitiesReport?>(null)
    val capabilitiesReport: StateFlow<DeviceCapabilitiesReport?> = _capabilitiesReport.asStateFlow()

    private val _benchmarkResults = MutableStateFlow<List<StageBenchmarkEntry>>(emptyList())
    val benchmarkResults: StateFlow<List<StageBenchmarkEntry>> = _benchmarkResults.asStateFlow()

    private val _isBenchmarkRunning = MutableStateFlow(false)
    val isBenchmarkRunning: StateFlow<Boolean> = _isBenchmarkRunning.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private var recordingTimerJob: Job? = null
    private var lastAutoCamApplyMs: Long = 0L
    private var lastAutoCamSignature: String = ""
    private var lastDayNightTransitionMs: Long = 0L

    init {
        viewModelScope.launch(Dispatchers.Default) {
            val report = capabilityScanner.scan()
            _capabilitiesReport.value = report
            val bestCam = capabilityScanner.selectBestLowLightCamera(report)
            sensorFusionEngine.start(bestCam)
            pipeline.initializeModels()
        }

        // Sound-triggered automatic recording monitor
        viewModelScope.launch {
            sceneContext.collect { ctx ->
                val prefs = preferences.value
                val db = ctx.ambientNoiseDb
                if (prefs.audioMonitorEnabled && prefs.soundTriggerEnabled && db != null &&
                    db >= prefs.soundTriggerDbThreshold && !_recordingState.value.isRecording && cameraReady.value
                ) {
                    toggleRecording()
                }
            }
        }

        // Closed-loop automatic Camera2 control for night-vision detection optimization
        viewModelScope.launch {
            combine(
                sceneContext,
                preferences,
                latestFrame,
                cameraReady,
                _manualSettings
            ) { scene, prefs, frame, ready, manual ->
                AutoCamLoopInput(scene, prefs, frame, ready, manual)
            }.collect { input ->
                if (!input.prefs.autoCameraControlEnabled || input.manual.manualExposureEnabled) {
                    _autoCameraDecision.value = null
                    lastAutoCamSignature = ""
                    return@collect
                }
                val decision = optimizeCameraForDetection(
                    scene = input.scene,
                    selectedCamera = input.scene.selectedCamera,
                    detections = input.frame.detections,
                    displayMode = input.prefs.displayMode,
                    detectionEnabled = input.prefs.detectionConfig.enabled,
                    profilePreference = input.prefs.autoCameraProfile,
                    rollingFrameMeanLuma = input.frame.telemetry.meanFrameLuma,
                    previousDecision = _autoCameraDecision.value
                )
                _autoCameraDecision.value = decision

                if (input.ready) {
                    val now = System.currentTimeMillis()
                    val sig = "${decision.useClosedLoopIsoShutter}|${decision.targetIso}|${decision.targetExposureNs}|" +
                        "${decision.targetEvCompensation}|${decision.targetMinFps}|${decision.afMode}|" +
                        "${decision.noiseReductionMode}|${decision.edgeMode}|${decision.enableLowLightBoostAe}|${decision.active}"
                    if (sig != lastAutoCamSignature && (now - lastAutoCamApplyMs >= 350L || lastAutoCamSignature.isEmpty())) {
                        lastAutoCamSignature = sig
                        lastAutoCamApplyMs = now
                        cameraController.applyDetectionOptimizedSettings(decision, input.manual)
                    }
                }
            }
        }

        // Automatic Day Vision <-> Night Vision switching with hysteresis & dwell protection
        viewModelScope.launch {
            combine(sceneContext, preferences) { scene, prefs -> scene to prefs }
                .collect { (scene, prefs) ->
                    val now = System.currentTimeMillis()
                    val eval = evaluateAutoDayNightMode(
                        scene = scene,
                        currentDisplayMode = prefs.displayMode,
                        autoSwitchEnabled = prefs.autoDayNightSwitchEnabled,
                        dayThresholdLux = prefs.daySwitchLuxThreshold,
                        nightThresholdLux = prefs.nightSwitchLuxThreshold,
                        preferredNightMode = prefs.autoNightDisplayMode,
                        nowMs = now,
                        lastTransitionMs = lastDayNightTransitionMs
                    )
                    _autoDayNightEvaluation.value = eval
                    if (eval.shouldSwitch && eval.targetDisplayMode != prefs.displayMode) {
                        lastDayNightTransitionMs = now
                        prefsRepo.update {
                            it.copy(
                                displayMode = eval.targetDisplayMode,
                                daylightUiTheme = eval.daylightUiTheme
                            )
                        }
                    }
                }
        }
    }

    private data class AutoCamLoopInput(
        val scene: SceneContext,
        val prefs: UserPreferences,
        val frame: EnhancedFrameResult,
        val ready: Boolean,
        val manual: ManualCameraSettings
    )

    fun startSensors() {
        sensorFusionEngine.start(_capabilitiesReport.value?.let { capabilityScanner.selectBestLowLightCamera(it) })
        sensorFusionEngine.setAudioMonitorEnabled(preferences.value.audioMonitorEnabled)
    }

    fun stopSensors() {
        sensorFusionEngine.stop()
    }

    fun bindCamera(lifecycleOwner: LifecycleOwner) {
        viewModelScope.launch {
            val selectedCam = sceneContext.value.selectedCamera
                ?: capabilityScanner.selectBestLowLightCamera()
            cameraController.bindCamera(
                lifecycleOwner = lifecycleOwner,
                selectedCamera = selectedCam,
                surfaceProvider = null,
                onAnalyzeFrame = { proxy -> onFrameFromCamera(proxy) }
            )
            cameraController.applyManualSettings(_manualSettings.value)
            val prefs = preferences.value
            if (prefs.autoCameraControlEnabled && !_manualSettings.value.manualExposureEnabled) {
                val decision = optimizeCameraForDetection(
                    scene = sceneContext.value,
                    selectedCamera = selectedCam,
                    detections = latestFrame.value.detections,
                    displayMode = prefs.displayMode,
                    detectionEnabled = prefs.detectionConfig.enabled,
                    profilePreference = prefs.autoCameraProfile,
                    rollingFrameMeanLuma = latestFrame.value.telemetry.meanFrameLuma,
                    previousDecision = _autoCameraDecision.value
                )
                _autoCameraDecision.value = decision
                lastAutoCamApplyMs = System.currentTimeMillis()
                cameraController.applyDetectionOptimizedSettings(decision, _manualSettings.value)
            }
        }
    }

    fun unbindCamera() {
        cameraController.unbind()
    }

    private fun onFrameFromCamera(image: ImageProxy) {
        viewModelScope.launch(Dispatchers.Default) {
            val recorderCallback: ((android.graphics.Bitmap, SceneContext, com.example.domain.model.PipelineTelemetry) -> Unit)? =
                if (videoRecorder.isRecording) {
                    { bmp, ctx, tel -> videoRecorder.submitEnhancedFrame(bmp, ctx, tel) }
                } else null

            pipeline.processLiveFrame(
                image = image,
                scene = sceneContext.value,
                prefs = preferences.value,
                zoomRatio = _manualSettings.value.zoomRatio,
                onEnhancedForRecorder = recorderCallback
            )
        }
    }

    fun setDisplayMode(mode: DisplayMode) {
        viewModelScope.launch {
            prefsRepo.update {
                it.copy(
                    displayMode = mode,
                    daylightUiTheme = (mode == DisplayMode.DAY_VISION),
                    autoDayNightSwitchEnabled = false
                )
            }
        }
    }

    fun setAutoDayNightSwitchEnabled(enabled: Boolean) {
        viewModelScope.launch {
            lastDayNightTransitionMs = 0L
            prefsRepo.update { it.copy(autoDayNightSwitchEnabled = enabled) }
        }
    }

    fun setAutoCameraControlEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.update { it.copy(autoCameraControlEnabled = enabled) }
            if (!enabled) {
                _autoCameraDecision.value = null
                cameraController.applyManualSettings(_manualSettings.value)
            }
        }
    }

    fun setAutoCameraProfile(profile: AutoCameraProfile) {
        viewModelScope.launch {
            prefsRepo.update { it.copy(autoCameraProfile = profile, autoCameraControlEnabled = true) }
        }
    }

    fun activateDayVision() {
        viewModelScope.launch {
            prefsRepo.update {
                it.copy(
                    displayMode = DisplayMode.DAY_VISION,
                    daylightUiTheme = true
                )
            }
        }
    }

    fun activateNightVision(mode: DisplayMode = DisplayMode.GREEN_PHOSPHOR) {
        viewModelScope.launch {
            prefsRepo.update {
                it.copy(
                    displayMode = mode,
                    daylightUiTheme = false
                )
            }
        }
    }

    fun setStrategy(strategy: EnhancementStrategy) {
        viewModelScope.launch {
            prefsRepo.update { it.copy(preferredStrategy = strategy) }
        }
    }

    fun setModelChoice(choice: ModelChoice) {
        viewModelScope.launch {
            prefsRepo.update { it.copy(modelChoice = choice) }
        }
    }

    fun setQualityTier(tier: QualityTier) {
        viewModelScope.launch {
            prefsRepo.update { it.copy(qualityTier = tier) }
        }
    }

    fun updatePreferences(transform: (UserPreferences) -> UserPreferences) {
        viewModelScope.launch {
            prefsRepo.update(transform)
            val next = preferences.value
            sensorFusionEngine.setAudioMonitorEnabled(next.audioMonitorEnabled)
        }
    }

    fun setAudioMonitorEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.update { it.copy(audioMonitorEnabled = enabled) }
            sensorFusionEngine.setAudioMonitorEnabled(enabled)
        }
    }

    fun setVideoCodec(codec: VideoCodecChoice) {
        viewModelScope.launch {
            prefsRepo.update { it.copy(videoCodec = codec) }
        }
    }

    fun updateManualSettings(transform: (ManualCameraSettings) -> ManualCameraSettings) {
        _manualSettings.update { prev ->
            transform(prev).also { cameraController.applyManualSettings(it) }
        }
    }

    fun toggleTorch() {
        updateManualSettings { it.copy(torchEnabled = !it.torchEnabled) }
    }

    fun setZoom(zoom: Float) {
        val (minZ, maxZ) = zoomRange.value
        updateManualSettings { it.copy(zoomRatio = zoom.coerceIn(minZ, maxZ)) }
    }

    fun captureNightShot() {
        if (_recordingState.value.isBurstCapturing) return
        viewModelScope.launch {
            _recordingState.update { it.copy(isBurstCapturing = true, burstProgressText = "0/5") }
            val frames = cameraController.captureNightShotBurst(frameCount = 5) { done, total ->
                _recordingState.update { it.copy(burstProgressText = "$done/$total") }
            }
            if (frames.isEmpty()) {
                // Fallback to current enhanced preview frame if hardware still capture wasn't ready
                val fallback = latestFrame.value.bitmap
                if (fallback != null) {
                    val uri = mediaSaver.saveNightShot(
                        bitmap = fallback,
                        scene = sceneContext.value,
                        telemetry = latestFrame.value.telemetry,
                        saveSidecar = preferences.value.saveSidecarMetadata
                    )
                    _statusBanner.value = if (uri != null) "Night Shot saved to Pictures/NightSight" else "Failed to save Night Shot"
                } else {
                    _statusBanner.value = "Camera warming up — try again"
                }
            } else {
                val merged = pipeline.processNightShotBurst(frames, sceneContext.value, preferences.value)
                frames.forEach { it.recycle() }
                val uri = mediaSaver.saveNightShot(
                    bitmap = merged,
                    scene = sceneContext.value,
                    telemetry = latestFrame.value.telemetry,
                    saveSidecar = preferences.value.saveSidecarMetadata
                )
                merged.recycle()
                _statusBanner.value = if (uri != null) "HDR+ Night Shot (5-frame merge) saved" else "Save failed"
            }
            _recordingState.update { it.copy(isBurstCapturing = false, burstProgressText = null) }
        }
    }

    fun toggleRecording() {
        if (_recordingState.value.isRecording) {
            recordingTimerJob?.cancel()
            recordingTimerJob = null
            viewModelScope.launch(Dispatchers.IO) {
                val uri = videoRecorder.stopAndSave(preferences.value.saveSidecarMetadata)
                _recordingState.update { it.copy(isRecording = false, elapsedSeconds = 0) }
                _statusBanner.value = if (uri != null) {
                    "Enhanced video saved to Movies/NightSight"
                } else {
                    "Recording stopped (no frames encoded)"
                }
            }
        } else {
            val prefs = preferences.value
            val started = videoRecorder.start(prefs.videoCodec, prefs.burnInSensorOverlay)
            if (started) {
                _recordingState.update { it.copy(isRecording = true, elapsedSeconds = 0) }
                recordingTimerJob = viewModelScope.launch {
                    while (isActive) {
                        delay(1000L)
                        _recordingState.update { it.copy(elapsedSeconds = it.elapsedSeconds + 1) }
                    }
                }
            } else {
                _statusBanner.value = "MediaCodec encoder unavailable for ${prefs.videoCodec.label}"
            }
        }
    }

    fun rescanCapabilities() {
        viewModelScope.launch(Dispatchers.Default) {
            _capabilitiesReport.value = capabilityScanner.scan()
        }
    }

    fun exportReportJson(): String {
        val report = _capabilitiesReport.value ?: capabilityScanner.scan().also { _capabilitiesReport.value = it }
        return capabilityScanner.exportToJson(report)
    }

    fun exportReportMarkdown(): String {
        val report = _capabilitiesReport.value ?: capabilityScanner.scan().also { _capabilitiesReport.value = it }
        return capabilityScanner.exportToMarkdown(report)
    }

    fun runStageBenchmark() {
        if (_isBenchmarkRunning.value) return
        viewModelScope.launch {
            _isBenchmarkRunning.value = true
            _benchmarkResults.value = pipeline.runStageBenchmark()
            _isBenchmarkRunning.value = false
        }
    }

    fun clearStatusBanner() {
        _statusBanner.value = null
    }

    override fun onCleared() {
        super.onCleared()
        recordingTimerJob?.cancel()
        if (videoRecorder.isRecording) {
            videoRecorder.stopAndSave(saveSidecar = false)
        }
        sensorFusionEngine.stop()
        cameraController.unbind()
        pipeline.release()
    }
}
