package com.example.media

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import com.example.domain.model.PipelineTelemetry
import com.example.domain.model.SceneContext
import com.example.domain.model.VideoCodecChoice
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class CaptureSidecarMetadata(
    val capturedAtIso: String,
    val mediaType: String,
    val strategy: String,
    val lux: Float,
    val estimatedEv: Float,
    val motionState: String,
    val azimuthDeg: Float,
    val barometricAltitudeM: Float?,
    val thermalState: String,
    val moonPhase: String,
    val moonIlluminationPct: Int,
    val twilightPhase: String,
    val latitude: Double?,
    val longitude: Double?,
    val cameraId: String?
)

@Singleton
class MediaSaver @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val json = Json { prettyPrint = true }

    fun saveNightShot(
        bitmap: Bitmap,
        scene: SceneContext,
        telemetry: PipelineTelemetry,
        saveSidecar: Boolean
    ): Uri? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val name = "NightSight_$stamp.jpg"
        val resolver = context.contentResolver

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/NightSight")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, out)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            if (saveSidecar) {
                writeSidecarJson("NightSight_${stamp}_meta.json", "IMAGE", scene, telemetry)
            }
            uri
        }.getOrElse {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    fun writeSidecarJson(
        fileName: String,
        mediaType: String,
        scene: SceneContext,
        telemetry: PipelineTelemetry
    ): File? = runCatching {
        val meta = CaptureSidecarMetadata(
            capturedAtIso = java.time.Instant.now().toString(),
            mediaType = mediaType,
            strategy = telemetry.activeStrategy.name,
            lux = scene.lux,
            estimatedEv = scene.estimatedEv,
            motionState = scene.motionState.name,
            azimuthDeg = scene.azimuthDeg,
            barometricAltitudeM = scene.barometricAltitudeM,
            thermalState = scene.thermalState.name,
            moonPhase = scene.solarLunar.moonPhaseName,
            moonIlluminationPct = scene.solarLunar.moonIlluminationPercent,
            twilightPhase = scene.solarLunar.twilightPhase.name,
            latitude = scene.solarLunar.latitude,
            longitude = scene.solarLunar.longitude,
            cameraId = scene.selectedCamera?.cameraId
        )
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "NightSightMetadata").apply {
            mkdirs()
        }
        File(dir, fileName).apply { writeText(json.encodeToString(meta)) }
    }.getOrNull()
}

@Singleton
class MediaCodecVideoRecorder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mediaSaver: MediaSaver
) {
    private var codec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var trackIndex = -1
    private var muxerStarted = false
    private var tempFile: File? = null
    private var recordingStartNs = 0L
    private var lastScene: SceneContext? = null
    private var lastTelemetry: PipelineTelemetry? = null
    private var burnInOverlay = true

    private val width = 640
    private val height = 480
    private val bufferInfo = MediaCodec.BufferInfo()
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(230, 57, 255, 122)
        textSize = 18f
        typeface = android.graphics.Typeface.MONOSPACE
    }
    private val hudBgPaint = Paint().apply {
        color = Color.argb(140, 0, 0, 0)
    }

    @Volatile
    var isRecording: Boolean = false
        private set

    fun start(codecChoice: VideoCodecChoice, burnInSensorHud: Boolean): Boolean {
        if (isRecording) return true
        burnInOverlay = burnInSensorHud
        return runCatching {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val outFile = File(context.cacheDir, "NightSight_$stamp.mp4")
            tempFile = outFile

            val format = MediaFormat.createVideoFormat(codecChoice.mimeType, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 3_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }

            val encoder = MediaCodec.createEncoderByType(codecChoice.mimeType)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()

            codec = encoder
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            trackIndex = -1
            muxerStarted = false
            recordingStartNs = System.nanoTime()
            isRecording = true
            true
        }.getOrElse { err ->
            Log.e(TAG, "Failed to start MediaCodecVideoRecorder: ${err.message}")
            cleanup()
            false
        }
    }

    @Synchronized
    fun submitEnhancedFrame(bitmap: Bitmap, scene: SceneContext, telemetry: PipelineTelemetry) {
        if (!isRecording) return
        val surface = inputSurface ?: return
        lastScene = scene
        lastTelemetry = telemetry

        runCatching {
            val canvas: Canvas = surface.lockCanvas(null)
            try {
                canvas.drawBitmap(bitmap, null, Rect(0, 0, width, height), null)
                if (burnInOverlay) {
                    canvas.drawRect(8f, 8f, width - 8f, 40f, hudBgPaint)
                    val hud = "NS ${telemetry.activeStrategy.shortCode} | ${"%.1f".format(scene.lux)}lx | HDG ${scene.azimuthDeg.toInt()}° | ${scene.solarLunar.moonPhaseName}"
                    canvas.drawText(hud, 16f, 30f, hudPaint)
                }
            } finally {
                surface.unlockCanvasAndPost(canvas)
            }
            drainEncoder(endOfStream = false)
        }.onFailure { err ->
            Log.w(TAG, "Video frame encode warning: ${err.message}")
        }
    }

    @Synchronized
    fun stopAndSave(saveSidecar: Boolean): Uri? {
        if (!isRecording) return null
        isRecording = false
        runCatching {
            drainEncoder(endOfStream = true)
        }
        val file = tempFile
        cleanup()
        if (file == null || !file.exists() || file.length() == 0L) return null

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "NightSight_$stamp.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/NightSight")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return runCatching {
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { inp -> inp.copyTo(out) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            if (saveSidecar) {
                val scene = lastScene ?: SceneContext()
                val telemetry = lastTelemetry ?: PipelineTelemetry()
                mediaSaver.writeSidecarJson("NightSight_${stamp}_video_meta.json", "VIDEO", scene, telemetry)
            }
            file.delete()
            uri
        }.getOrElse {
            runCatching { resolver.delete(uri, null, null) }
            file.delete()
            null
        }
    }

    private fun drainEncoder(endOfStream: Boolean) {
        val encoder = codec ?: return
        val mediaMuxer = muxer ?: return
        if (endOfStream) {
            encoder.signalEndOfInputStream()
        }
        while (true) {
            val status = encoder.dequeueOutputBuffer(bufferInfo, 0L)
            if (status == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
            } else if (status == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (!muxerStarted) {
                    trackIndex = mediaMuxer.addTrack(encoder.outputFormat)
                    mediaMuxer.start()
                    muxerStarted = true
                }
            } else if (status >= 0) {
                val encodedData = encoder.getOutputBuffer(status)
                if (encodedData != null && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && bufferInfo.size > 0 && muxerStarted) {
                    encodedData.position(bufferInfo.offset)
                    encodedData.limit(bufferInfo.offset + bufferInfo.size)
                    mediaMuxer.writeSampleData(trackIndex, encodedData, bufferInfo)
                }
                encoder.releaseOutputBuffer(status, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    break
                }
            }
        }
    }

    private fun cleanup() {
        runCatching { codec?.stop() }
        runCatching { codec?.release() }
        runCatching { inputSurface?.release() }
        runCatching { if (muxerStarted) muxer?.stop() }
        runCatching { muxer?.release() }
        codec = null
        inputSurface = null
        muxer = null
        trackIndex = -1
        muxerStarted = false
    }

    companion object {
        private const val TAG = "NightSightRecorder"
    }
}
