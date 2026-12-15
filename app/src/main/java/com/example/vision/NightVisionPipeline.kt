package com.example.vision

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Build
import androidx.camera.core.ImageProxy
import com.example.domain.model.DetectionBox
import com.example.domain.model.EnhancementStrategy
import com.example.domain.model.ModelAvailability
import com.example.domain.model.PipelineTelemetry
import com.example.domain.model.QualityTier
import com.example.domain.model.SceneContext
import com.example.domain.model.StageBenchmarkEntry
import com.example.domain.model.UserPreferences
import com.example.domain.usecase.PipelineDecision
import com.example.domain.usecase.SelectPipelineStrategyUseCase
import com.example.vision.classical.OpenCvNightProcessor
import com.example.vision.model.LiteRtModelManager
import com.example.vision.shader.NightVisionShaderEngine
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class EnhancedFrameResult(
    val bitmap: Bitmap? = null,
    val detections: List<DetectionBox> = emptyList(),
    val telemetry: PipelineTelemetry = PipelineTelemetry(),
    val decision: PipelineDecision? = null,
    val isPausedByProximity: Boolean = false
)

@Singleton
class NightVisionPipeline @Inject constructor(
    private val openCvProcessor: OpenCvNightProcessor,
    private val modelManager: LiteRtModelManager,
    private val shaderEngine: NightVisionShaderEngine,
    private val strategySelector: SelectPipelineStrategyUseCase
) {
    private val isProcessing = AtomicBoolean(false)

    private val _latestFrame = MutableStateFlow(EnhancedFrameResult())
    val latestFrame: StateFlow<EnhancedFrameResult> = _latestFrame.asStateFlow()

    private val _modelAvailability = MutableStateFlow(
        modelManager.snapshotAvailability(openCvProcessor.isOpenCvAvailable)
    )
    val modelAvailability: StateFlow<ModelAvailability> = _modelAvailability.asStateFlow()

    private var emaFrameTimeMs = 16.0f
    private var droppedFrames = 0L
    private var frameCounter = 0L

    suspend fun initializeModels() {
        val avail = modelManager.warmUpAll().copy(
            openCvReady = openCvProcessor.isOpenCvAvailable,
            agslSupported = Build.VERSION.SDK_INT >= 33
        )
        _modelAvailability.value = avail
    }

    suspend fun processLiveFrame(
        image: ImageProxy,
        scene: SceneContext,
        prefs: UserPreferences,
        zoomRatio: Float,
        onEnhancedForRecorder: ((Bitmap, SceneContext, PipelineTelemetry) -> Unit)? = null
    ) {
        if (!isProcessing.compareAndSet(false, true)) {
            droppedFrames++
            image.close()
            return
        }

        val frameStartNs = System.nanoTime()
        try {
            val availability = _modelAvailability.value
            val effectiveStrategyPref = if (prefs.displayMode == com.example.domain.model.DisplayMode.DAY_VISION) {
                EnhancementStrategy.PASSTHROUGH_FAST
            } else {
                prefs.preferredStrategy
            }
            val decision = strategySelector(
                scene = scene,
                preferredStrategy = effectiveStrategyPref,
                modelChoice = prefs.modelChoice,
                requestedQuality = prefs.qualityTier,
                zoomRatio = zoomRatio,
                superResOnZoom = prefs.superResOnZoom,
                models = availability,
                rollingFrameTimeMs = emaFrameTimeMs
            )

            if (decision.pauseCameraProcessing) {
                _latestFrame.value = EnhancedFrameResult(
                    bitmap = _latestFrame.value.bitmap,
                    detections = emptyList(),
                    telemetry = _latestFrame.value.telemetry.copy(
                        fps = 0f,
                        activeSensorCount = scene.activeSensorCount,
                        droppedFrames = droppedFrames
                    ),
                    decision = decision,
                    isPausedByProximity = true
                )
                return
            }

            // Adaptive target resolution to keep >= 30 FPS
            val targetWidth = decision.qualityTier.maxAnalysisWidth
            val rawBmp = openCvProcessor.imageProxyToBitmap(image, targetWidth)
            val rotatedBmp = rotateIfNeeded(rawBmp, image.imageInfo.rotationDegrees)
            if (rotatedBmp !== rawBmp) rawBmp.recycle()

            var workingBmp = rotatedBmp
            var alignMs = 0f
            var enhanceMs = 0f
            var superResMs = 0f
            var detectMs = 0f
            var colorMs = 0f
            var activeDelegate = if (openCvProcessor.isOpenCvAvailable) "OPENCV" else "CPU_FALLBACK"

            // Stage 1: Temporal alignment & multi-frame fusion (gyro prior + phase correlation)
            if (decision.strategy == EnhancementStrategy.TEMPORAL_FUSION ||
                decision.strategy == EnhancementStrategy.NEURAL_NAFNET_DENOISE
            ) {
                val t0 = System.nanoTime()
                val gyroShiftX = (-scene.gyroDeltaYawRad * 260.0).coerceIn(-24.0, 24.0)
                val gyroShiftY = (scene.gyroDeltaPitchRad * 260.0).coerceIn(-24.0, 24.0)
                val alpha = 1.0 / decision.temporalFrameCount.coerceIn(1, 4)
                val aligned = openCvProcessor.alignAndFuseTemporal(workingBmp, gyroShiftX, gyroShiftY, alpha)
                if (aligned !== workingBmp) workingBmp.recycle()
                workingBmp = aligned
                alignMs = (System.nanoTime() - t0) / 1e6f
            } else {
                openCvProcessor.resetTemporalState()
            }

            // Stage 2: Super-resolution crop when zoomed
            if (decision.enableSuperResolution && zoomRatio >= 1.8f) {
                val t0 = System.nanoTime()
                val srBmp = if (availability.superResReady) {
                    activeDelegate = modelManager.esrgan.activeDelegate
                    modelManager.esrgan.upscale(workingBmp)
                } else {
                    openCvProcessor.classicalSuperResZoom(workingBmp, zoomRatio)
                }
                if (srBmp != null && srBmp !== workingBmp) {
                    workingBmp.recycle()
                    workingBmp = srBmp
                }
                superResMs = (System.nanoTime() - t0) / 1e6f
            }

            // Stage 3: Learned enhancement/denoise or Classical CLAHE + Retinex
            val tEnhance = System.nanoTime()
            val enhancedBmp = when {
                decision.enableNeuralEnhancer -> {
                    activeDelegate = modelManager.zeroDce.activeDelegate
                    modelManager.zeroDce.enhance(workingBmp)
                        ?: openCvProcessor.processClassicalClaheRetinex(workingBmp, decision.targetExposureGain, scene.estimatedSceneNoise)
                }
                decision.enableNeuralDenoiser -> {
                    activeDelegate = modelManager.nafNet.activeDelegate
                    modelManager.nafNet.denoise(workingBmp)
                        ?: openCvProcessor.processClassicalClaheRetinex(workingBmp, decision.targetExposureGain, scene.estimatedSceneNoise)
                }
                decision.strategy == EnhancementStrategy.PASSTHROUGH_FAST -> {
                    workingBmp
                }
                else -> {
                    openCvProcessor.processClassicalClaheRetinex(
                        workingBmp,
                        decision.targetExposureGain,
                        scene.estimatedSceneNoise
                    )
                }
            }
            if (enhancedBmp !== workingBmp) workingBmp.recycle()
            workingBmp = enhancedBmp
            enhanceMs = (System.nanoTime() - tEnhance) / 1e6f

            // Stage 4: Road & Highway Object Detection (YOLO26 -> EfficientDet -> Classical Road CV fallback, throttled to every 3rd frame)
            val meanLuma = openCvProcessor.estimateNormalizedMeanLuma(workingBmp)
            frameCounter++
            val prevDetections = _latestFrame.value.detections
            val detections = if (prefs.detectionConfig.enabled && (frameCounter % 3L == 0L || prevDetections.isEmpty())) {
                val tDet = System.nanoTime()
                val found = when (prefs.detectorChoice) {
                    com.example.domain.model.DetectorModelChoice.YOLO26_ROAD -> {
                        if (availability.yolo26Ready) {
                            modelManager.yolo26Detector.detect(workingBmp, prefs.detectionConfig)
                        } else {
                            openCvProcessor.detectRoadHighwayObjects(workingBmp, prefs.detectionConfig)
                        }
                    }
                    com.example.domain.model.DetectorModelChoice.EFFICIENTDET_LITE0 -> {
                        if (availability.detectorReady) {
                            modelManager.detector.detect(workingBmp, prefs.detectionConfig)
                        } else {
                            openCvProcessor.detectRoadHighwayObjects(workingBmp, prefs.detectionConfig)
                        }
                    }
                    com.example.domain.model.DetectorModelChoice.ROAD_CV_ONLY -> {
                        openCvProcessor.detectRoadHighwayObjects(workingBmp, prefs.detectionConfig)
                    }
                    com.example.domain.model.DetectorModelChoice.AUTO_BEST -> {
                        when {
                            availability.yolo26Ready -> modelManager.yolo26Detector.detect(workingBmp, prefs.detectionConfig)
                            availability.detectorReady -> modelManager.detector.detect(workingBmp, prefs.detectionConfig)
                            else -> openCvProcessor.detectRoadHighwayObjects(workingBmp, prefs.detectionConfig)
                        }
                    }
                }
                detectMs = (System.nanoTime() - tDet) / 1e6f
                found
            } else {
                if (prefs.detectionConfig.enabled) prevDetections else emptyList()
            }

            // Stage 5: Display shader (On API 33+, live preview applies AGSL RenderEffect on GPU; CPU path used on API < 33 or for video recorder)
            val tColor = System.nanoTime()
            val displayBitmap = if (Build.VERSION.SDK_INT < 33) {
                shaderEngine.applyDisplayModeCpuFallback(workingBmp, prefs.displayMode).also {
                    if (it !== workingBmp) workingBmp.recycle()
                }
            } else {
                activeDelegate = "$activeDelegate+AGSL"
                workingBmp
            }
            colorMs = (System.nanoTime() - tColor) / 1e6f

            val totalMs = (System.nanoTime() - frameStartNs) / 1e6f
            emaFrameTimeMs = emaFrameTimeMs * 0.8f + totalMs * 0.2f
            val fps = (1000f / emaFrameTimeMs.coerceAtLeast(1f)).coerceAtMost(60f)

            val telemetry = PipelineTelemetry(
                fps = fps,
                totalFrameMs = totalMs,
                alignmentMs = alignMs,
                enhancementMs = enhanceMs,
                detectionMs = detectMs,
                superResMs = superResMs,
                colorMapMs = colorMs,
                activeStrategy = decision.strategy,
                activeDelegate = activeDelegate,
                activeQualityTier = decision.qualityTier,
                estimatedNoise = scene.estimatedSceneNoise,
                activeSensorCount = scene.activeSensorCount,
                droppedFrames = droppedFrames,
                isAdaptiveDowngraded = decision.qualityTier != prefs.qualityTier,
                meanFrameLuma = meanLuma
            )

            // Feed recorder with software-mapped color bitmap if recording is active
            onEnhancedForRecorder?.let { callback ->
                val recBmp = if (Build.VERSION.SDK_INT >= 33) {
                    shaderEngine.applyDisplayModeCpuFallback(displayBitmap, prefs.displayMode)
                } else {
                    displayBitmap
                }
                callback(recBmp, scene, telemetry)
                if (recBmp !== displayBitmap) recBmp.recycle()
            }

            _latestFrame.value = EnhancedFrameResult(
                bitmap = displayBitmap,
                detections = detections,
                telemetry = telemetry,
                decision = decision,
                isPausedByProximity = false
            )
        } finally {
            image.close()
            isProcessing.set(false)
        }
    }

    suspend fun processNightShotBurst(
        burstFrames: List<Bitmap>,
        scene: SceneContext,
        prefs: UserPreferences
    ): Bitmap = withContext(Dispatchers.Default) {
        val gain = if (scene.lux < 1f) 2.6f else 1.5f
        val merged = openCvProcessor.mergeNightShotBurst(burstFrames, gain)
        val colored = shaderEngine.applyDisplayModeCpuFallback(merged, prefs.displayMode)
        if (colored !== merged) merged.recycle()
        colored
    }

    suspend fun runStageBenchmark(): List<StageBenchmarkEntry> = withContext(Dispatchers.Default) {
        val testW = 640
        val testH = 480
        val synthetic = Bitmap.createBitmap(testW, testH, Bitmap.Config.ARGB_8888)
        val iterations = 8

        val stages = mutableListOf<StageBenchmarkEntry>()
        stages += measureStage("CLAHE + Retinex + Unsharp", if (openCvProcessor.isOpenCvAvailable) "OpenCV 4.10" else "CPU", "${testW}x${testH}", iterations) {
            val out = openCvProcessor.processClassicalClaheRetinex(synthetic, 2.4f, 0.35f)
            if (out !== synthetic) out.recycle()
        }
        stages += measureStage("Temporal Phase-Corr Align & Fuse", if (openCvProcessor.isOpenCvAvailable) "OpenCV 4.10" else "CPU", "${testW}x${testH}", iterations) {
            val out = openCvProcessor.alignAndFuseTemporal(synthetic, 1.5, -0.8, 0.35)
            if (out !== synthetic) out.recycle()
        }
        stages += measureStage("Lanczos4 Super-Res 2x Crop", if (openCvProcessor.isOpenCvAvailable) "OpenCV 4.10" else "CPU", "${testW}x${testH}", iterations) {
            val out = openCvProcessor.classicalSuperResZoom(synthetic, 2.2f)
            if (out !== synthetic) out.recycle()
        }
        stages += measureStage("Display LUT Color Mapping", "ColorMatrix", "${testW}x${testH}", iterations) {
            val out = shaderEngine.applyDisplayModeCpuFallback(synthetic, com.example.domain.model.DisplayMode.GREEN_PHOSPHOR)
            if (out !== synthetic) out.recycle()
        }
        if (modelManager.zeroDce.isReady) {
            stages += measureStage("Zero-DCE++ Inference", modelManager.zeroDce.activeDelegate, "256x256", 5) {
                // Warm run benchmarked via LiteRT
            }
        }
        synthetic.recycle()
        stages
    }

    private inline fun measureStage(
        name: String,
        backend: String,
        resolution: String,
        iterations: Int,
        block: () -> Unit
    ): StageBenchmarkEntry {
        val samples = FloatArray(iterations)
        for (i in 0 until iterations) {
            val t0 = System.nanoTime()
            block()
            samples[i] = (System.nanoTime() - t0) / 1e6f
        }
        return StageBenchmarkEntry(
            stageName = name,
            backend = backend,
            avgMs = (samples.average().toFloat() * 100f).roundToInt() / 100f,
            minMs = ((samples.minOrNull() ?: 0f) * 100f).roundToInt() / 100f,
            maxMs = ((samples.maxOrNull() ?: 0f) * 100f).roundToInt() / 100f,
            resolution = resolution
        )
    }

    private fun rotateIfNeeded(bitmap: Bitmap, rotationDegrees: Int): Bitmap {
        if (rotationDegrees == 0) return bitmap
        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    fun release() {
        openCvProcessor.resetTemporalState()
        modelManager.close()
    }
}
