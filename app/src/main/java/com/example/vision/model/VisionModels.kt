package com.example.vision.model

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.domain.model.DetectionBox
import com.example.domain.model.DetectionCategory
import com.example.domain.model.DetectionOverlayConfig
import com.example.domain.model.ModelAvailability
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.LiteRtException
import com.google.ai.edge.litert.TensorBuffer
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.Closeable
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext

interface LowLightEnhancerModel : Closeable {
    val modelName: String
    val isReady: Boolean
    val activeDelegate: String
    suspend fun enhance(input: Bitmap): Bitmap?
}

interface DenoiserModel : Closeable {
    val modelName: String
    val isReady: Boolean
    val activeDelegate: String
    suspend fun denoise(input: Bitmap): Bitmap?
}

interface SuperResolutionModel : Closeable {
    val modelName: String
    val isReady: Boolean
    val activeDelegate: String
    suspend fun upscale(crop: Bitmap): Bitmap?
}

interface NightObjectDetectorModel : Closeable {
    val modelName: String
    val isReady: Boolean
    val activeDelegate: String
    suspend fun detect(input: Bitmap, config: DetectionOverlayConfig): List<DetectionBox>
}

internal class LiteRtImageModelRunner(
    private val context: Context,
    private val assetPath: String,
    private val inputWidth: Int,
    private val inputHeight: Int,
    private val preferGpu: Boolean,
    private val dispatcher: CoroutineDispatcher
) : Closeable {

    private var model: CompiledModel? = null
    private val inputs = mutableListOf<TensorBuffer>()
    private val outputs = mutableListOf<TensorBuffer>()
    private val reusablePixels = IntArray(inputWidth * inputHeight)
    private val reusableInputFloat = FloatArray(inputWidth * inputHeight * 3)

    var activeDelegate: String = "UNLOADED"
        private set

    val isLoaded: Boolean
        get() = model != null

    suspend fun ensureLoaded(): Boolean = withContext(dispatcher) {
        if (model != null) return@withContext true
        if (!assetExists(assetPath)) {
            activeDelegate = "NO_WEIGHTS"
            return@withContext false
        }

        val accelerators = if (preferGpu) {
            listOf(Accelerator.GPU, Accelerator.CPU)
        } else {
            listOf(Accelerator.CPU)
        }

        for (acc in accelerators) {
            try {
                val created = CompiledModel.create(
                    context.assets,
                    assetPath,
                    CompiledModel.Options(acc),
                    sharedEnvironment
                )
                val inBufs = created.createInputBuffers()
                val outBufs = created.createOutputBuffers()
                if (inBufs.isNotEmpty() && outBufs.isNotEmpty()) {
                    inBufs[0].writeFloat(FloatArray(inputWidth * inputHeight * 3))
                    created.run(inBufs, outBufs)
                    outBufs[0].readFloat()
                }
                model = created
                inputs.addAll(inBufs)
                outputs.addAll(outBufs)
                activeDelegate = if (acc == Accelerator.GPU) "LITERT_GPU" else "LITERT_CPU"
                return@withContext true
            } catch (e: LiteRtException) {
                Log.w(TAG, "LiteRT load failed on $acc for $assetPath: ${e.message}")
                releaseInternal()
            } catch (e: Exception) {
                Log.w(TAG, "Unexpected error loading $assetPath on $acc: ${e.message}")
                releaseInternal()
            }
        }
        activeDelegate = "FAILED"
        false
    }

    suspend fun runImageToImage(source: Bitmap, outWidth: Int = inputWidth, outHeight: Int = inputHeight): Bitmap? =
        withContext(dispatcher) {
            val activeModel = model ?: return@withContext null
            if (inputs.isEmpty() || outputs.isEmpty()) return@withContext null
            val scaled = Bitmap.createScaledBitmap(source, inputWidth, inputHeight, true)
            val argb = if (scaled.config == Bitmap.Config.ARGB_8888) scaled else scaled.copy(Bitmap.Config.ARGB_8888, false)
            argb.getPixels(reusablePixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)
            for (i in reusablePixels.indices) {
                val p = reusablePixels[i]
                reusableInputFloat[i * 3] = ((p shr 16) and 0xFF) / 255.0f
                reusableInputFloat[i * 3 + 1] = ((p shr 8) and 0xFF) / 255.0f
                reusableInputFloat[i * 3 + 2] = (p and 0xFF) / 255.0f
            }
            inputs[0].writeFloat(reusableInputFloat)
            activeModel.run(inputs, outputs)
            val outFloats = outputs[0].readFloat()
            val outPixels = IntArray(outWidth * outHeight)
            val count = minOf(outPixels.size, outFloats.size / 3)
            for (i in 0 until count) {
                val r = (outFloats[i * 3].coerceIn(0f, 1f) * 255f).toInt()
                val g = (outFloats[i * 3 + 1].coerceIn(0f, 1f) * 255f).toInt()
                val b = (outFloats[i * 3 + 2].coerceIn(0f, 1f) * 255f).toInt()
                outPixels[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            val outBmp = Bitmap.createBitmap(outPixels, outWidth, outHeight, Bitmap.Config.ARGB_8888)
            if (scaled !== source) scaled.recycle()
            if (argb !== scaled && argb !== source) argb.recycle()
            outBmp
        }

    suspend fun runRawFloatOutput(source: Bitmap): FloatArray? = withContext(dispatcher) {
        val activeModel = model ?: return@withContext null
        if (inputs.isEmpty() || outputs.isEmpty()) return@withContext null
        val scaled = Bitmap.createScaledBitmap(source, inputWidth, inputHeight, true)
        val argb = if (scaled.config == Bitmap.Config.ARGB_8888) scaled else scaled.copy(Bitmap.Config.ARGB_8888, false)
        argb.getPixels(reusablePixels, 0, inputWidth, 0, 0, inputWidth, inputHeight)
        for (i in reusablePixels.indices) {
            val p = reusablePixels[i]
            reusableInputFloat[i * 3] = ((p shr 16) and 0xFF) / 255.0f
            reusableInputFloat[i * 3 + 1] = ((p shr 8) and 0xFF) / 255.0f
            reusableInputFloat[i * 3 + 2] = (p and 0xFF) / 255.0f
        }
        inputs[0].writeFloat(reusableInputFloat)
        activeModel.run(inputs, outputs)
        val result = outputs[0].readFloat()
        if (scaled !== source) scaled.recycle()
        if (argb !== scaled && argb !== source) argb.recycle()
        result
    }

    private fun assetExists(path: String): Boolean {
        val dir = path.substringBeforeLast('/', "")
        val file = path.substringAfterLast('/')
        return runCatching {
            context.assets.list(dir)?.contains(file) == true
        }.getOrDefault(false)
    }

    private fun releaseInternal() {
        (inputs + outputs).forEach { runCatching { it.close() } }
        inputs.clear()
        outputs.clear()
        runCatching { model?.close() }
        model = null
    }

    override fun close() {
        releaseInternal()
    }

    companion object {
        private const val TAG = "LiteRtRunner"
        private val sharedEnvironment by lazy { Environment.create() }
    }
}

class ZeroDceLiteRtModel(
    context: Context,
    preferGpu: Boolean,
    dispatcher: CoroutineDispatcher
) : LowLightEnhancerModel {
    private val runner = LiteRtImageModelRunner(
        context = context,
        assetPath = ASSET_PATH,
        inputWidth = 256,
        inputHeight = 256,
        preferGpu = preferGpu,
        dispatcher = dispatcher
    )
    override val modelName: String = "Zero-DCE++ (FP16)"
    override val isReady: Boolean get() = runner.isLoaded
    override val activeDelegate: String get() = runner.activeDelegate

    suspend fun warmUp(): Boolean = runner.ensureLoaded()
    override suspend fun enhance(input: Bitmap): Bitmap? = runner.runImageToImage(input)
    override fun close() = runner.close()

    companion object {
        const val ASSET_PATH = "models/zero_dce_pp_fp16.tflite"
    }
}

class NafNetLiteRtModel(
    context: Context,
    preferGpu: Boolean,
    dispatcher: CoroutineDispatcher
) : DenoiserModel {
    private val runner = LiteRtImageModelRunner(
        context = context,
        assetPath = ASSET_PATH,
        inputWidth = 256,
        inputHeight = 256,
        preferGpu = preferGpu,
        dispatcher = dispatcher
    )
    override val modelName: String = "NAFNet-Lite (INT8)"
    override val isReady: Boolean get() = runner.isLoaded
    override val activeDelegate: String get() = runner.activeDelegate

    suspend fun warmUp(): Boolean = runner.ensureLoaded()
    override suspend fun denoise(input: Bitmap): Bitmap? = runner.runImageToImage(input)
    override fun close() = runner.close()

    companion object {
        const val ASSET_PATH = "models/nafnet_lite_int8.tflite"
    }
}

class EsrganLiteRtModel(
    context: Context,
    preferGpu: Boolean,
    dispatcher: CoroutineDispatcher
) : SuperResolutionModel {
    private val runner = LiteRtImageModelRunner(
        context = context,
        assetPath = ASSET_PATH,
        inputWidth = 128,
        inputHeight = 128,
        preferGpu = preferGpu,
        dispatcher = dispatcher
    )
    override val modelName: String = "Real-ESRGAN-Lite (2x)"
    override val isReady: Boolean get() = runner.isLoaded
    override val activeDelegate: String get() = runner.activeDelegate

    suspend fun warmUp(): Boolean = runner.ensureLoaded()
    override suspend fun upscale(crop: Bitmap): Bitmap? = runner.runImageToImage(crop, 256, 256)
    override fun close() = runner.close()

    companion object {
        const val ASSET_PATH = "models/esrgan_lite_fp16.tflite"
    }
}

class EfficientDetLiteRtModel(
    context: Context,
    preferGpu: Boolean,
    dispatcher: CoroutineDispatcher
) : NightObjectDetectorModel {
    private val runner = LiteRtImageModelRunner(
        context = context,
        assetPath = ASSET_PATH,
        inputWidth = 320,
        inputHeight = 320,
        preferGpu = preferGpu,
        dispatcher = dispatcher
    )
    override val modelName: String = "EfficientDet-Lite0"
    override val isReady: Boolean get() = runner.isLoaded
    override val activeDelegate: String get() = runner.activeDelegate

    suspend fun warmUp(): Boolean = runner.ensureLoaded()

    override suspend fun detect(input: Bitmap, config: DetectionOverlayConfig): List<DetectionBox> {
        if (!config.enabled || !runner.isLoaded) return emptyList()
        val raw = runner.runRawFloatOutput(input) ?: return emptyList()
        // Parse standard [N, 6] or [N, 4+scores] detection head: [ymin, xmin, ymax, xmax, score, classId]
        val boxes = mutableListOf<DetectionBox>()
        var idx = 0
        var idCounter = 1
        while (idx + 5 < raw.size && boxes.size < 12) {
            val ymin = raw[idx].coerceIn(0f, 1f)
            val xmin = raw[idx + 1].coerceIn(0f, 1f)
            val ymax = raw[idx + 2].coerceIn(0f, 1f)
            val xmax = raw[idx + 3].coerceIn(0f, 1f)
            val score = raw[idx + 4]
            val classId = raw[idx + 5].toInt()
            idx += 6
            if (score < config.minConfidence || xmax <= xmin || ymax <= ymin) continue

            val category = mapCocoClassToNightCategory(classId) ?: continue
            val allowed = when (category) {
                DetectionCategory.PERSON -> config.showPeople
                DetectionCategory.ANIMAL -> config.showAnimals
                DetectionCategory.VEHICLE -> config.showVehicles
                DetectionCategory.ROAD_OBJECT -> config.showRoadObjects
            }
            if (!allowed) continue
            boxes.add(
                DetectionBox(
                    id = idCounter++,
                    category = category,
                    label = "${category.label} ${(score * 100).toInt()}%",
                    confidence = score,
                    leftNorm = xmin,
                    topNorm = ymin,
                    rightNorm = xmax,
                    bottomNorm = ymax
                )
            )
        }
        return boxes
    }

    override fun close() = runner.close()

    private fun mapCocoClassToNightCategory(classId: Int): DetectionCategory? = when (classId) {
        0 -> DetectionCategory.PERSON
        in 1..8 -> DetectionCategory.VEHICLE // bicycle, car, motorcycle, bus, train, truck, boat
        in 9..13 -> DetectionCategory.ROAD_OBJECT // traffic light, hydrant, stop sign, meter, barrier
        in 14..23 -> DetectionCategory.ANIMAL // bird, cat, dog, horse, sheep, cow, bear, deer
        else -> null
    }

    companion object {
        const val ASSET_PATH = "models/efficientdet_lite0_int8.tflite"
    }
}

class Yolo26LiteRtModel(
    context: Context,
    preferGpu: Boolean,
    dispatcher: CoroutineDispatcher
) : NightObjectDetectorModel {
    private val runner = LiteRtImageModelRunner(
        context = context,
        assetPath = ASSET_PATH,
        inputWidth = INPUT_SIZE,
        inputHeight = INPUT_SIZE,
        preferGpu = preferGpu,
        dispatcher = dispatcher
    )
    override val modelName: String = "YOLO26n Road & Highway"
    override val isReady: Boolean get() = runner.isLoaded
    override val activeDelegate: String get() = runner.activeDelegate

    suspend fun warmUp(): Boolean = runner.ensureLoaded()

    override suspend fun detect(input: Bitmap, config: DetectionOverlayConfig): List<DetectionBox> {
        if (!config.enabled || !runner.isLoaded) return emptyList()
        val raw = runner.runRawFloatOutput(input) ?: return emptyList()
        return Yolo26RoadDecoder.decode(rawOutput = raw, inputSize = INPUT_SIZE, config = config)
    }

    override fun close() = runner.close()

    companion object {
        const val INPUT_SIZE = 320
        const val ASSET_PATH = "models/yolo26n_road_int8.tflite"
    }
}

@Singleton
class LiteRtModelManager @Inject constructor(
    @ApplicationContext private val context: Context
) : Closeable {

    private val inferenceDispatcher: CoroutineDispatcher =
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "NightSight-LiteRT").apply { priority = Thread.NORM_PRIORITY + 1 }
        }.asCoroutineDispatcher()

    val zeroDce = ZeroDceLiteRtModel(context, preferGpu = true, dispatcher = inferenceDispatcher)
    val nafNet = NafNetLiteRtModel(context, preferGpu = true, dispatcher = inferenceDispatcher)
    val esrgan = EsrganLiteRtModel(context, preferGpu = true, dispatcher = inferenceDispatcher)
    val detector = EfficientDetLiteRtModel(context, preferGpu = true, dispatcher = inferenceDispatcher)
    val yolo26Detector = Yolo26LiteRtModel(context, preferGpu = true, dispatcher = inferenceDispatcher)

    suspend fun warmUpAll(): ModelAvailability {
        val z = zeroDce.warmUp()
        val n = nafNet.warmUp()
        val s = esrgan.warmUp()
        val d = detector.warmUp()
        val y = yolo26Detector.warmUp()
        return ModelAvailability(
            zeroDceReady = z,
            nafNetReady = n,
            superResReady = s,
            detectorReady = d,
            yolo26Ready = y,
            openCvReady = true,
            agslSupported = android.os.Build.VERSION.SDK_INT >= 33
        )
    }

    fun snapshotAvailability(openCvReady: Boolean): ModelAvailability = ModelAvailability(
        zeroDceReady = zeroDce.isReady,
        nafNetReady = nafNet.isReady,
        detectorReady = detector.isReady,
        yolo26Ready = yolo26Detector.isReady,
        superResReady = esrgan.isReady,
        openCvReady = openCvReady,
        agslSupported = android.os.Build.VERSION.SDK_INT >= 33
    )

    override fun close() {
        zeroDce.close()
        nafNet.close()
        esrgan.close()
        detector.close()
        yolo26Detector.close()
    }
}
