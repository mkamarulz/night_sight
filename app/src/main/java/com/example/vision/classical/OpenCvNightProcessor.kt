package com.example.vision.classical

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import androidx.camera.core.ImageProxy
import com.example.domain.model.DetectionBox
import com.example.domain.model.DetectionCategory
import com.example.domain.model.DetectionOverlayConfig
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow
import kotlin.math.roundToInt
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import org.opencv.photo.Photo

@Singleton
class OpenCvNightProcessor @Inject constructor() {

    val isOpenCvAvailable: Boolean by lazy {
        runCatching { OpenCVLoader.initLocal() }.getOrDefault(false)
    }

    private var prevGrayMat: Mat? = null
    private var accumBgrMat: Mat? = null
    private var prevMotionGrayMat: Mat? = null

    fun resetTemporalState() {
        prevGrayMat?.release()
        prevGrayMat = null
        accumBgrMat?.release()
        accumBgrMat = null
        prevMotionGrayMat?.release()
        prevMotionGrayMat = null
    }

    fun imageProxyToBitmap(image: ImageProxy, targetMaxWidth: Int): Bitmap {
        val width = image.width
        val height = image.height
        val scale = if (width > targetMaxWidth) targetMaxWidth.toFloat() / width else 1f
        val outW = (width * scale).roundToInt().coerceAtLeast(16)
        val outH = (height * scale).roundToInt().coerceAtLeast(16)

        if (isOpenCvAvailable && image.planes.size >= 3) {
            val yPlane = image.planes[0]
            val uPlane = image.planes[1]
            val vPlane = image.planes[2]
            val yBuf = yPlane.buffer
            val uBuf = uPlane.buffer
            val vBuf = vPlane.buffer

            val nv21 = ByteArray(width * height * 3 / 2)
            val yRowStride = yPlane.rowStride
            if (yRowStride == width) {
                yBuf.rewind()
                yBuf.get(nv21, 0, width * height)
            } else {
                yBuf.rewind()
                for (row in 0 until height) {
                    yBuf.position(row * yRowStride)
                    yBuf.get(nv21, row * width, minOf(width, yBuf.remaining()))
                }
            }

            val chromaHeight = height / 2
            val chromaWidth = width / 2
            val uStride = uPlane.rowStride
            val vStride = vPlane.rowStride
            val uPixStride = uPlane.pixelStride
            val vPixStride = vPlane.pixelStride
            var outIdx = width * height
            for (row in 0 until chromaHeight) {
                val uRowStart = row * uStride
                val vRowStart = row * vStride
                for (col in 0 until chromaWidth) {
                    val vPos = vRowStart + col * vPixStride
                    val uPos = uRowStart + col * uPixStride
                    nv21[outIdx++] = if (vPos < vBuf.limit()) vBuf.get(vPos) else 128.toByte()
                    nv21[outIdx++] = if (uPos < uBuf.limit()) uBuf.get(uPos) else 128.toByte()
                }
            }

            val yuvMat = Mat(height + height / 2, width, CvType.CV_8UC1)
            yuvMat.put(0, 0, nv21)
            val rgbaMat = Mat()
            Imgproc.cvtColor(yuvMat, rgbaMat, Imgproc.COLOR_YUV2RGBA_NV21, 4)
            yuvMat.release()

            val resized = if (outW != width || outH != height) {
                Mat().also { Imgproc.resize(rgbaMat, it, Size(outW.toDouble(), outH.toDouble()), 0.0, 0.0, Imgproc.INTER_LINEAR) }
            } else rgbaMat

            val bmp = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(resized, bmp)
            if (resized !== rgbaMat) resized.release()
            rgbaMat.release()
            return bmp
        }

        // Pure Kotlin luma fallback if OpenCV unavailable (e.g., JVM tests)
        val yPlane = image.planes[0]
        val yBuf = yPlane.buffer
        yBuf.rewind()
        val pixels = IntArray(outW * outH)
        for (y in 0 until outH) {
            val srcY = (y / scale).toInt().coerceIn(0, height - 1)
            for (x in 0 until outW) {
                val srcX = (x / scale).toInt().coerceIn(0, width - 1)
                val pos = srcY * yPlane.rowStride + srcX * yPlane.pixelStride
                val luma = if (pos < yBuf.limit()) (yBuf.get(pos).toInt() and 0xFF) else 0
                pixels[y * outW + x] = (0xFF shl 24) or (luma shl 16) or (luma shl 8) or luma
            }
        }
        return Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    fun processClassicalClaheRetinex(
        input: Bitmap,
        gain: Float,
        noiseEstimate: Float
    ): Bitmap {
        if (!isOpenCvAvailable) return fallbackGainBitmap(input, gain)

        val rgba = Mat()
        Utils.bitmapToMat(input, rgba)
        val bgr = Mat()
        Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)

        // 1. Lab color space CLAHE on L channel
        val lab = Mat()
        Imgproc.cvtColor(bgr, lab, Imgproc.COLOR_BGR2Lab)
        val channels = ArrayList<Mat>(3)
        Core.split(lab, channels)

        val clipLimit = (2.0 + gain * 0.9).coerceIn(2.0, 5.5)
        val clahe = Imgproc.createCLAHE(clipLimit, Size(8.0, 8.0))
        val enhancedL = Mat()
        clahe.apply(channels[0], enhancedL)

        // 2. Single-scale Retinex blend on luminance to lift deep shadows without blowing highlights
        val lFloat = Mat()
        enhancedL.convertTo(lFloat, CvType.CV_32F, 1.0 / 255.0)
        val blurL = Mat()
        Imgproc.GaussianBlur(lFloat, blurL, Size(0.0, 0.0), 18.0)
        Core.max(lFloat, Scalar(0.01), lFloat)
        Core.max(blurL, Scalar(0.01), blurL)
        val logL = Mat()
        val logBlur = Mat()
        Core.log(lFloat, logL)
        Core.log(blurL, logBlur)
        val retinex = Mat()
        Core.subtract(logL, logBlur, retinex)
        Core.normalize(retinex, retinex, 0.0, 255.0, Core.NORM_MINMAX)
        val retinex8u = Mat()
        retinex.convertTo(retinex8u, CvType.CV_8U)

        val blendedL = Mat()
        Core.addWeighted(enhancedL, 0.72, retinex8u, 0.28, 0.0, blendedL)

        // 3. Adaptive Gamma LUT
        val gamma = (1.0 / (1.0 + (gain - 1.0) * 0.48)).coerceIn(0.38, 1.0)
        val lut = Mat(1, 256, CvType.CV_8U)
        val lutBytes = ByteArray(256)
        for (i in 0..255) {
            val v = ((i / 255.0).pow(gamma) * 255.0).roundToInt().coerceIn(0, 255)
            lutBytes[i] = v.toByte()
        }
        lut.put(0, 0, lutBytes)
        Core.LUT(blendedL, lut, channels[0])

        Core.merge(channels, lab)
        val enhancedBgr = Mat()
        Imgproc.cvtColor(lab, enhancedBgr, Imgproc.COLOR_Lab2BGR)

        // 4. Lightweight bilateral denoise if scene is noisy
        val denoised = if (noiseEstimate > 0.22f) {
            Mat().also {
                Imgproc.bilateralFilter(enhancedBgr, it, 5, 32.0, 32.0)
            }
        } else enhancedBgr

        // 5. Unsharp masking for crisp edge contrast
        val blurred = Mat()
        Imgproc.GaussianBlur(denoised, blurred, Size(0.0, 0.0), 1.5)
        val sharpened = Mat()
        Core.addWeighted(denoised, 1.25, blurred, -0.25, 0.0, sharpened)

        val outRgba = Mat()
        Imgproc.cvtColor(sharpened, outRgba, Imgproc.COLOR_BGR2RGBA)
        val outBmp = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(outRgba, outBmp)

        // Release Mats
        rgba.release(); bgr.release(); lab.release()
        channels.forEach { it.release() }
        enhancedL.release(); lFloat.release(); blurL.release()
        logL.release(); logBlur.release(); retinex.release(); retinex8u.release()
        blendedL.release(); lut.release(); enhancedBgr.release()
        if (denoised !== enhancedBgr) denoised.release()
        blurred.release(); sharpened.release(); outRgba.release()

        return outBmp
    }

    fun alignAndFuseTemporal(
        currentBmp: Bitmap,
        gyroShiftPxX: Double,
        gyroShiftPxY: Double,
        temporalAlpha: Double
    ): Bitmap {
        if (!isOpenCvAvailable) return currentBmp

        val rgba = Mat()
        Utils.bitmapToMat(currentBmp, rgba)
        val bgr = Mat()
        Imgproc.cvtColor(rgba, bgr, Imgproc.COLOR_RGBA2BGR)
        val gray = Mat()
        Imgproc.cvtColor(bgr, gray, Imgproc.COLOR_BGR2GRAY)
        val grayFloat = Mat()
        gray.convertTo(grayFloat, CvType.CV_32F)

        val prevG = prevGrayMat
        val prevAccum = accumBgrMat

        if (prevG == null || prevAccum == null || prevG.size() != grayFloat.size()) {
            prevGrayMat?.release()
            accumBgrMat?.release()
            prevGrayMat = grayFloat.clone()
            accumBgrMat = bgr.clone()
            rgba.release(); bgr.release(); gray.release(); grayFloat.release()
            return currentBmp
        }

        // Phase correlation refined from gyro shift prior
        val shift = Imgproc.phaseCorrelate(prevG, grayFloat)
        val dx = (shift.x * 0.7 + gyroShiftPxX * 0.3).coerceIn(-32.0, 32.0)
        val dy = (shift.y * 0.7 + gyroShiftPxY * 0.3).coerceIn(-32.0, 32.0)

        val warpMat = Mat(2, 3, CvType.CV_64F)
        warpMat.put(0, 0, 1.0, 0.0, dx, 0.0, 1.0, dy)
        val alignedPrev = Mat()
        Imgproc.warpAffine(prevAccum, alignedPrev, warpMat, bgr.size(), Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)

        val fused = Mat()
        val wCurr = temporalAlpha.coerceIn(0.25, 0.85)
        Core.addWeighted(bgr, wCurr, alignedPrev, 1.0 - wCurr, 0.0, fused)

        prevG.release()
        prevAccum.release()
        prevGrayMat = grayFloat.clone()
        accumBgrMat = fused.clone()

        val outRgba = Mat()
        Imgproc.cvtColor(fused, outRgba, Imgproc.COLOR_BGR2RGBA)
        val outBmp = Bitmap.createBitmap(currentBmp.width, currentBmp.height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(outRgba, outBmp)

        rgba.release(); bgr.release(); gray.release(); grayFloat.release()
        warpMat.release(); alignedPrev.release(); fused.release(); outRgba.release()
        return outBmp
    }

    fun mergeNightShotBurst(frames: List<Bitmap>, gain: Float): Bitmap {
        if (frames.isEmpty()) return Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        if (!isOpenCvAvailable || frames.size == 1) {
            return processClassicalClaheRetinex(frames.first(), gain * 1.25f, 0.35f)
        }

        val mats = frames.map { bmp ->
            Mat().also { rgba ->
                Utils.bitmapToMat(bmp, rgba)
                Imgproc.cvtColor(rgba, rgba, Imgproc.COLOR_RGBA2BGR)
            }
        }
        val ref = mats.first()
        val refGray = Mat()
        Imgproc.cvtColor(ref, refGray, Imgproc.COLOR_BGR2GRAY)
        val refFloat = Mat()
        refGray.convertTo(refFloat, CvType.CV_32F)

        val sumFloat = Mat.zeros(ref.size(), CvType.CV_32FC3)
        ref.convertTo(sumFloat, CvType.CV_32FC3)

        var mergedCount = 1
        for (i in 1 until mats.size) {
            val cur = mats[i]
            if (cur.size() != ref.size()) continue
            val g = Mat()
            Imgproc.cvtColor(cur, g, Imgproc.COLOR_BGR2GRAY)
            val gf = Mat()
            g.convertTo(gf, CvType.CV_32F)
            val shift = Imgproc.phaseCorrelate(gf, refFloat)
            val warp = Mat(2, 3, CvType.CV_64F)
            warp.put(0, 0, 1.0, 0.0, shift.x.coerceIn(-48.0, 48.0), 0.0, 1.0, shift.y.coerceIn(-48.0, 48.0))
            val aligned = Mat()
            Imgproc.warpAffine(cur, aligned, warp, ref.size(), Imgproc.INTER_LINEAR, Core.BORDER_REPLICATE)
            val alignedF = Mat()
            aligned.convertTo(alignedF, CvType.CV_32FC3)
            Core.add(sumFloat, alignedF, sumFloat)
            mergedCount++
            g.release(); gf.release(); warp.release(); aligned.release(); alignedF.release()
        }

        val avgBgr = Mat()
        Core.multiply(sumFloat, Scalar(1.0 / mergedCount, 1.0 / mergedCount, 1.0 / mergedCount), sumFloat)
        sumFloat.convertTo(avgBgr, CvType.CV_8UC3)

        // Apply NLM denoising for clean Night Shot still
        val denoised = Mat()
        runCatching {
            Photo.fastNlMeansDenoisingColored(avgBgr, denoised, 4f, 4f, 5, 13)
        }.onFailure {
            avgBgr.copyTo(denoised)
        }

        val outRgba = Mat()
        Imgproc.cvtColor(denoised, outRgba, Imgproc.COLOR_BGR2RGBA)
        val mergedBmp = Bitmap.createBitmap(ref.cols(), ref.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(outRgba, mergedBmp)

        mats.forEach { it.release() }
        refGray.release(); refFloat.release(); sumFloat.release()
        avgBgr.release(); denoised.release(); outRgba.release()

        return processClassicalClaheRetinex(mergedBmp, gain * 1.3f, 0.15f)
    }

    fun classicalSuperResZoom(input: Bitmap, zoomRatio: Float): Bitmap {
        if (zoomRatio <= 1.2f) return input
        val cropFraction = (1.0f / zoomRatio.coerceIn(1.2f, 4.0f)).coerceIn(0.25f, 0.85f)
        val cropW = (input.width * cropFraction).roundToInt().coerceAtLeast(32)
        val cropH = (input.height * cropFraction).roundToInt().coerceAtLeast(32)
        val startX = ((input.width - cropW) / 2).coerceAtLeast(0)
        val startY = ((input.height - cropH) / 2).coerceAtLeast(0)
        val cropped = Bitmap.createBitmap(input, startX, startY, cropW, cropH)

        if (!isOpenCvAvailable) {
            return Bitmap.createScaledBitmap(cropped, input.width, input.height, true)
        }
        val rgba = Mat()
        Utils.bitmapToMat(cropped, rgba)
        val upscaled = Mat()
        Imgproc.resize(rgba, upscaled, Size(input.width.toDouble(), input.height.toDouble()), 0.0, 0.0, Imgproc.INTER_LANCZOS4)
        val blur = Mat()
        Imgproc.GaussianBlur(upscaled, blur, Size(0.0, 0.0), 1.2)
        val sharp = Mat()
        Core.addWeighted(upscaled, 1.35, blur, -0.35, 0.0, sharp)
        val outBmp = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(sharp, outBmp)
        rgba.release(); upscaled.release(); blur.release(); sharp.release()
        if (cropped !== input) cropped.recycle()
        return outBmp
    }

    fun detectClassicalMotionHotspots(
        input: Bitmap,
        config: DetectionOverlayConfig
    ): List<DetectionBox> = detectRoadHighwayObjects(input, config)

    /**
     * Classical OpenCV fallback for YOLO26 Road & Highway detection when .tflite weights are absent.
     * Combines (1) high-intensity vehicle headlight/taillight pairing in the road horizon band and
     * (2) temporal motion + edge contour clustering inside the driving corridor.
     */
    fun detectRoadHighwayObjects(
        input: Bitmap,
        config: DetectionOverlayConfig
    ): List<DetectionBox> {
        if (!config.enabled || !isOpenCvAvailable) return emptyList()

        val w = 160
        val h = 120
        val rgba = Mat()
        Utils.bitmapToMat(input, rgba)
        val gray = Mat()
        Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
        val small = Mat()
        Imgproc.resize(gray, small, Size(w.toDouble(), h.toDouble()))

        val boxes = mutableListOf<DetectionBox>()
        var nextId = 1

        // 1. Night/Dusk Vehicle Headlight & Taillight Pair Detection in road band (y: 25%..85%)
        if (config.showVehicles) {
            val brightMask = Mat()
            Imgproc.threshold(small, brightMask, 225.0, 255.0, Imgproc.THRESH_BINARY)
            val lampContours = ArrayList<MatOfPoint>()
            val lampHier = Mat()
            Imgproc.findContours(brightMask, lampContours, lampHier, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)
            val lampRects = lampContours.mapNotNull { c ->
                val r = Imgproc.boundingRect(c)
                c.release()
                val cy = (r.y + r.height * 0.5f) / h
                val area = r.width * r.height
                if (cy in 0.25f..0.85f && area in 4..420) r else null
            }
            val paired = BooleanArray(lampRects.size)
            for (i in lampRects.indices) {
                if (paired[i] || boxes.size >= 4) continue
                val a = lampRects[i]
                val aCy = a.y + a.height * 0.5f
                val aCx = a.x + a.width * 0.5f
                for (j in i + 1 until lampRects.size) {
                    if (paired[j]) continue
                    val b = lampRects[j]
                    val bCy = b.y + b.height * 0.5f
                    val bCx = b.x + b.width * 0.5f
                    val dy = kotlin.math.abs(aCy - bCy)
                    val dx = kotlin.math.abs(aCx - bCx)
                    val maxH = maxOf(a.height, b.height, 4)
                    if (dy <= maxH * 1.4f && dx in (maxH * 1.5f)..(w * 0.45f)) {
                        paired[i] = true
                        paired[j] = true
                        val minX = minOf(a.x, b.x)
                        val maxX = maxOf(a.x + a.width, b.x + b.width)
                        val padY = (dx * 0.35f).toInt().coerceAtLeast(6)
                        val minY = (minOf(a.y, b.y) - padY).coerceAtLeast(0)
                        val maxY = (maxOf(a.y + a.height, b.y + b.height) + padY / 2).coerceAtMost(h)
                        val lNorm = (minX / w.toFloat()).coerceIn(0f, 1f)
                        val rNorm = (maxX / w.toFloat()).coerceIn(0f, 1f)
                        val bNorm = (maxY / h.toFloat()).coerceIn(0f, 1f)
                        val cxNorm = (lNorm + rNorm) * 0.5f
                        val hazardPrefix = if (bNorm >= 0.48f && cxNorm in 0.24f..0.76f) "⚠ " else ""
                        boxes.add(
                            DetectionBox(
                                id = nextId++,
                                category = DetectionCategory.VEHICLE,
                                label = "${hazardPrefix}Vehicle (Lights)",
                                confidence = 0.72f,
                                leftNorm = lNorm,
                                topNorm = (minY / h.toFloat()).coerceIn(0f, 1f),
                                rightNorm = rNorm,
                                bottomNorm = bNorm
                            )
                        )
                        break
                    }
                }
            }
            brightMask.release()
            lampHier.release()
        }

        // 2. Road-Corridor Motion & Silhouette Contours (vehicles, animals, pedestrians, road objects)
        val prev = prevMotionGrayMat
        if (prev == null || prev.size() != small.size()) {
            prevMotionGrayMat?.release()
            prevMotionGrayMat = small.clone()
            rgba.release(); gray.release(); small.release()
            return boxes
        }

        val diff = Mat()
        Core.absdiff(prev, small, diff)
        Imgproc.threshold(diff, diff, 26.0, 255.0, Imgproc.THRESH_BINARY)
        val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(5.0, 5.0))
        Imgproc.dilate(diff, diff, kernel)

        val contours = ArrayList<MatOfPoint>()
        val hierarchy = Mat()
        Imgproc.findContours(diff, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

        for (c in contours) {
            val rect = Imgproc.boundingRect(c)
            val areaNorm = (rect.width * rect.height) / (w * h.toFloat())
            if (areaNorm < 0.012f || areaNorm > 0.65f) {
                c.release()
                continue
            }
            val aspect = rect.height.toFloat() / rect.width.coerceAtLeast(1)
            val bottomNorm = ((rect.y + rect.height) / h.toFloat()).coerceIn(0f, 1f)
            val category = when {
                aspect > 1.35f -> DetectionCategory.PERSON
                areaNorm > 0.09f || aspect < 0.72f -> DetectionCategory.VEHICLE
                bottomNorm >= 0.55f && areaNorm < 0.035f -> DetectionCategory.ROAD_OBJECT
                else -> DetectionCategory.ANIMAL
            }
            val show = when (category) {
                DetectionCategory.PERSON -> config.showPeople
                DetectionCategory.ANIMAL -> config.showAnimals
                DetectionCategory.VEHICLE -> config.showVehicles
                DetectionCategory.ROAD_OBJECT -> config.showRoadObjects
            }
            if (show) {
                val lNorm = (rect.x / w.toFloat()).coerceIn(0f, 1f)
                val rNorm = ((rect.x + rect.width) / w.toFloat()).coerceIn(0f, 1f)
                val cxNorm = (lNorm + rNorm) * 0.5f
                val hazardPrefix = if (bottomNorm >= 0.48f && cxNorm in 0.24f..0.76f) "⚠ " else ""
                boxes.add(
                    DetectionBox(
                        id = nextId++,
                        category = category,
                        label = "$hazardPrefix${category.label} (YOLO26-CV)",
                        confidence = (0.48f + areaNorm).coerceAtMost(0.90f),
                        leftNorm = lNorm,
                        topNorm = (rect.y / h.toFloat()).coerceIn(0f, 1f),
                        rightNorm = rNorm,
                        bottomNorm = bottomNorm
                    )
                )
            }
            c.release()
            if (boxes.size >= 6) break
        }

        prev.release()
        prevMotionGrayMat = small.clone()
        rgba.release(); gray.release(); small.release(); diff.release(); kernel.release(); hierarchy.release()
        return boxes
    }

    fun estimateNormalizedMeanLuma(input: Bitmap): Float {
        val w = input.width
        val h = input.height
        if (w <= 0 || h <= 0) return 0.5f
        val stepX = (w / 24).coerceAtLeast(1)
        val stepY = (h / 24).coerceAtLeast(1)
        var sum = 0.0
        var count = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val px = input.getPixel(x, y)
                val r = (px shr 16) and 0xFF
                val g = (px shr 8) and 0xFF
                val b = px and 0xFF
                sum += (0.299 * r + 0.587 * g + 0.114 * b) / 255.0
                count++
                x += stepX
            }
            y += stepY
        }
        return if (count > 0) (sum / count).toFloat().coerceIn(0f, 1f) else 0.5f
    }

    private fun fallbackGainBitmap(input: Bitmap, gain: Float): Bitmap {
        val out = Bitmap.createBitmap(input.width, input.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint().apply {
            colorFilter = ColorMatrixColorFilter(
                ColorMatrix().apply {
                    setScale(gain.coerceIn(1f, 3.5f), gain.coerceIn(1f, 3.5f), gain.coerceIn(1f, 3.5f), 1f)
                }
            )
        }
        canvas.drawBitmap(input, 0f, 0f, paint)
        return out
    }
}
