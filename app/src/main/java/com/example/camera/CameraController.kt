package com.example.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Log
import android.util.Range
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.LowLightBoostState
import androidx.camera.core.Preview
import androidx.camera.core.UseCaseGroup
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.domain.model.SelectedCameraInfo
import com.example.domain.usecase.AutoAfMode
import com.example.domain.usecase.AutoCameraControlDecision
import com.example.domain.usecase.IspEdgeMode
import com.example.domain.usecase.IspNoiseReductionMode
import com.example.vision.classical.OpenCvNightProcessor
import dagger.hilt.android.qualifiers.ApplicationContext
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ManualCameraSettings(
    val manualExposureEnabled: Boolean = false,
    val iso: Int = 1600,
    val exposureTimeNs: Long = 33_000_000L,
    val exposureCompensationIndex: Int = 0,
    val focusDistanceDiopters: Float? = null,
    val torchEnabled: Boolean = false,
    val zoomRatio: Float = 1.0f
)

@Singleton
class CameraController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val openCvProcessor: OpenCvNightProcessor
) {
    private val analysisExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "NightSight-CamAnalysis")
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var boundCamera: Camera? = null
    private var imageCapture: ImageCapture? = null
    private var imageAnalysis: ImageAnalysis? = null

    private val _cameraReady = MutableStateFlow(false)
    val cameraReady: StateFlow<Boolean> = _cameraReady.asStateFlow()

    private val _exposureCompRange = MutableStateFlow(Range(-4, 4))
    val exposureCompRange: StateFlow<Range<Int>> = _exposureCompRange.asStateFlow()

    private val _zoomRange = MutableStateFlow(1.0f to 8.0f)
    val zoomRange: StateFlow<Pair<Float, Float>> = _zoomRange.asStateFlow()

    private val _lowLightBoostActive = MutableStateFlow(false)
    val lowLightBoostActive: StateFlow<Boolean> = _lowLightBoostActive.asStateFlow()

    @OptIn(ExperimentalCamera2Interop::class)
    suspend fun bindCamera(
        lifecycleOwner: LifecycleOwner,
        selectedCamera: SelectedCameraInfo?,
        surfaceProvider: Preview.SurfaceProvider?,
        onAnalyzeFrame: (ImageProxy) -> Unit
    ) {
        val provider = getCameraProvider()
        provider.unbindAll()

        val selector = buildCameraSelector(selectedCamera)

        val previewBuilder = Preview.Builder()
        val analysisBuilder = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)

        // Enable OIS & low-light AE target FPS range via Camera2Interop
        Camera2Interop.Extender(analysisBuilder).apply {
            setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                Range(15, 30)
            )
            if (selectedCamera?.supportsOis == true) {
                setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
            }
        }

        val captureBuilder = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)

        val preview = previewBuilder.build().apply {
            if (surfaceProvider != null) {
                setSurfaceProvider(surfaceProvider)
            }
        }

        val analysis = analysisBuilder.build().apply {
            setAnalyzer(analysisExecutor) { proxy ->
                onAnalyzeFrame(proxy)
            }
        }
        val capture = captureBuilder.build()

        val groupBuilder = UseCaseGroup.Builder()
            .addUseCase(analysis)
            .addUseCase(capture)
        if (surfaceProvider != null) {
            groupBuilder.addUseCase(preview)
        }

        runCatching {
            val cam = provider.bindToLifecycle(lifecycleOwner, selector, groupBuilder.build())
            boundCamera = cam
            imageCapture = capture
            imageAnalysis = analysis
            _exposureCompRange.value = cam.cameraInfo.exposureState.exposureCompensationRange
            val zoomState = cam.cameraInfo.zoomState.value
            if (zoomState != null) {
                _zoomRange.value = zoomState.minZoomRatio to zoomState.maxZoomRatio.coerceAtMost(8f)
            }
            if (Build.VERSION.SDK_INT >= 35 && cam.cameraInfo.isLowLightBoostSupported) {
                cam.cameraInfo.lowLightBoostState.observe(lifecycleOwner) { state ->
                    _lowLightBoostActive.value = (state == LowLightBoostState.ACTIVE)
                }
            } else {
                _lowLightBoostActive.value = false
            }
            _cameraReady.value = true
        }.onFailure { err ->
            Log.e(TAG, "Failed to bind CameraX use cases", err)
            _cameraReady.value = false
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun applyManualSettings(settings: ManualCameraSettings) {
        val cam = boundCamera ?: return
        runCatching {
            if (cam.cameraInfo.hasFlashUnit()) {
                cam.cameraControl.enableTorch(settings.torchEnabled)
            }
            cam.cameraControl.setZoomRatio(
                settings.zoomRatio.coerceIn(_zoomRange.value.first, _zoomRange.value.second)
            )

            val c2Control = Camera2CameraControl.from(cam.cameraControl)
            val optionsBuilder = CaptureRequestOptions.Builder()

            if (settings.manualExposureEnabled) {
                optionsBuilder
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                    .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, settings.iso)
                    .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, settings.exposureTimeNs)
            } else {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AE_MODE,
                    CaptureRequest.CONTROL_AE_MODE_ON
                )
                val range = cam.cameraInfo.exposureState.exposureCompensationRange
                val clampedEv = settings.exposureCompensationIndex.coerceIn(range.lower, range.upper)
                cam.cameraControl.setExposureCompensationIndex(clampedEv)
            }

            val focusDist = settings.focusDistanceDiopters
            if (focusDist != null) {
                optionsBuilder
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                    .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, focusDist.coerceAtLeast(0f))
            } else {
                optionsBuilder.setCaptureRequestOption(
                    CaptureRequest.CONTROL_AF_MODE,
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                )
            }

            c2Control.setCaptureRequestOptions(optionsBuilder.build())
        }.onFailure { e ->
            Log.w(TAG, "Camera2Interop applySettings warning: ${e.message}")
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun applyDetectionOptimizedSettings(
        decision: AutoCameraControlDecision,
        manualSettings: ManualCameraSettings
    ) {
        val cam = boundCamera ?: return
        if (manualSettings.manualExposureEnabled || !decision.active) return

        runCatching {
            val c2Control = Camera2CameraControl.from(cam.cameraControl)
            val optionsBuilder = CaptureRequestOptions.Builder()

            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                Range(decision.targetMinFps, decision.targetMaxFps)
            )

            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (decision.enableOisGimbal) CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                else CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF
            )

            optionsBuilder.setCaptureRequestOption(
                CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
                if (decision.enableEisFallback) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
                else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
            )

            val nrCode = when (decision.noiseReductionMode) {
                IspNoiseReductionMode.OFF -> CameraMetadata.NOISE_REDUCTION_MODE_OFF
                IspNoiseReductionMode.FAST -> CameraMetadata.NOISE_REDUCTION_MODE_FAST
                IspNoiseReductionMode.MINIMAL -> CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL
                IspNoiseReductionMode.HIGH_QUALITY -> CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY
            }
            optionsBuilder.setCaptureRequestOption(CaptureRequest.NOISE_REDUCTION_MODE, nrCode)

            val edgeCode = when (decision.edgeMode) {
                IspEdgeMode.OFF -> CameraMetadata.EDGE_MODE_OFF
                IspEdgeMode.FAST -> CameraMetadata.EDGE_MODE_FAST
                IspEdgeMode.HIGH_QUALITY -> CameraMetadata.EDGE_MODE_HIGH_QUALITY
            }
            optionsBuilder.setCaptureRequestOption(CaptureRequest.EDGE_MODE, edgeCode)

            if (decision.useClosedLoopIsoShutter) {
                if (Build.VERSION.SDK_INT >= 35 && cam.cameraInfo.isLowLightBoostSupported) {
                    cam.cameraControl.enableLowLightBoostAsync(false)
                }
                optionsBuilder
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_OFF)
                    .setCaptureRequestOption(CaptureRequest.SENSOR_SENSITIVITY, decision.targetIso)
                    .setCaptureRequestOption(CaptureRequest.SENSOR_EXPOSURE_TIME, decision.targetExposureNs)
            } else {
                val useLlb = Build.VERSION.SDK_INT >= 35 &&
                    cam.cameraInfo.isLowLightBoostSupported &&
                    decision.enableLowLightBoostAe
                if (Build.VERSION.SDK_INT >= 35 && cam.cameraInfo.isLowLightBoostSupported) {
                    cam.cameraControl.enableLowLightBoostAsync(useLlb)
                }
                if (!useLlb) {
                    optionsBuilder.setCaptureRequestOption(
                        CaptureRequest.CONTROL_AE_MODE,
                        CaptureRequest.CONTROL_AE_MODE_ON
                    )
                    val range = cam.cameraInfo.exposureState.exposureCompensationRange
                    val clampedEv = decision.targetEvCompensation.coerceIn(range.lower, range.upper)
                    cam.cameraControl.setExposureCompensationIndex(clampedEv)
                }
            }

            // Respect user's manual focus lock if explicitly toggled, otherwise apply anti-hunt AF mode
            val userFocus = manualSettings.focusDistanceDiopters
            if (userFocus != null) {
                optionsBuilder
                    .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                    .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, userFocus.coerceAtLeast(0f))
            } else {
                when (decision.afMode) {
                    AutoAfMode.CONTINUOUS_VIDEO -> optionsBuilder.setCaptureRequestOption(
                        CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    )
                    AutoAfMode.CONTINUOUS_PICTURE -> optionsBuilder.setCaptureRequestOption(
                        CaptureRequest.CONTROL_AF_MODE,
                        CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                    )
                    AutoAfMode.INFINITY_LOCK -> optionsBuilder
                        .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                        .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, 0.0f)
                }
            }

            c2Control.setCaptureRequestOptions(optionsBuilder.build())
        }.onFailure { e ->
            Log.w(TAG, "Camera2Interop auto-detection optimization warning: ${e.message}")
        }
    }

    suspend fun captureNightShotBurst(
        frameCount: Int = 5,
        onProgress: (Int, Int) -> Unit
    ): List<Bitmap> {
        val capture = imageCapture ?: return emptyList()
        val frames = mutableListOf<Bitmap>()
        for (i in 0 until frameCount) {
            onProgress(i + 1, frameCount)
            val bmp = takeSingleInMemoryBitmap(capture)
            if (bmp != null) frames.add(bmp)
        }
        return frames
    }

    private suspend fun takeSingleInMemoryBitmap(capture: ImageCapture): Bitmap? =
        suspendCoroutine { cont ->
            capture.takePicture(
                analysisExecutor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val bmp = runCatching {
                            when (image.format) {
                                ImageFormat.JPEG -> {
                                    val buffer: ByteBuffer = image.planes[0].buffer
                                    val bytes = ByteArray(buffer.remaining())
                                    buffer.get(bytes)
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                }
                                else -> openCvProcessor.imageProxyToBitmap(image, 1280)
                            }
                        }.getOrNull()
                        image.close()
                        cont.resume(bmp)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        Log.w(TAG, "Burst frame capture error: ${exception.message}")
                        cont.resume(null)
                    }
                }
            )
        }

    fun unbind() {
        runCatching { cameraProvider?.unbindAll() }
        boundCamera = null
        _cameraReady.value = false
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun buildCameraSelector(selected: SelectedCameraInfo?): CameraSelector {
        if (selected == null) return CameraSelector.DEFAULT_BACK_CAMERA
        return CameraSelector.Builder()
            .addCameraFilter { cameraInfos ->
                val matched = cameraInfos.filter { info ->
                    val c2Id = runCatching { Camera2CameraInfo.from(info).cameraId }.getOrNull()
                    c2Id == selected.cameraId
                }
                if (matched.isNotEmpty()) matched else cameraInfos.filter { info ->
                    runCatching {
                        Camera2CameraInfo.from(info)
                            .getCameraCharacteristic(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
                    }.getOrDefault(false)
                }.ifEmpty { cameraInfos }
            }
            .build()
    }

    private suspend fun getCameraProvider(): ProcessCameraProvider =
        cameraProvider ?: suspendCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                val provider = future.get()
                cameraProvider = provider
                cont.resume(provider)
            }, ContextCompat.getMainExecutor(context))
        }

    companion object {
        private const val TAG = "CameraController"
    }
}
