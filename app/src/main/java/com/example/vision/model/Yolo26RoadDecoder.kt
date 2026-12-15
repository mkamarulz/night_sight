package com.example.vision.model

import com.example.domain.model.DetectionBox
import com.example.domain.model.DetectionCategory
import com.example.domain.model.DetectionOverlayConfig
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin decoder for Ultralytics YOLO26 TFLite/LiteRT tensors tailored for
 * road & highway vehicles, animals, pedestrians, and road obstacles.
 *
 * Supports both:
 *  1) End-to-end NMS-free YOLO26 [N, 6] tensors: [x1, y1, x2, y2, score, classId]
 *  2) Channel-first [4 + numClasses, numBoxes] tensors: [cx, cy, w, h, cls0..clsN] with greedy IoU NMS
 */
object Yolo26RoadDecoder {

    private data class RoadClassMeta(
        val category: DetectionCategory,
        val displayLabel: String
    )

    fun decode(
        rawOutput: FloatArray,
        inputSize: Int,
        config: DetectionOverlayConfig,
        maxDetections: Int = 12,
        numClasses: Int = 80
    ): List<DetectionBox> {
        if (!config.enabled || rawOutput.isEmpty()) return emptyList()

        // Heuristic layout check: YOLO26 end-to-end outputs N * 6 elements (typically N=100 or 300 -> 600 or 1800 floats).
        // Standard raw YOLO channel-first output has (4 + numClasses) * numBoxes (e.g., 84 * 2100 = 176400 floats).
        val channels = 4 + numClasses
        val isChannelFirstRaw = rawOutput.size >= channels * 100 && rawOutput.size % channels == 0

        val candidates = if (isChannelFirstRaw) {
            decodeChannelFirstWithNms(rawOutput, inputSize, config, numClasses)
        } else {
            decodeEndToEndNmsFree(rawOutput, inputSize, config)
        }

        return candidates
            .sortedByDescending { it.confidence }
            .take(maxDetections)
            .mapIndexed { idx, box -> box.copy(id = idx + 1) }
    }

    private fun decodeEndToEndNmsFree(
        raw: FloatArray,
        inputSize: Int,
        config: DetectionOverlayConfig
    ): List<DetectionBox> {
        val boxes = mutableListOf<DetectionBox>()
        var idx = 0
        val normDiv = inputSize.toFloat().coerceAtLeast(1f)
        while (idx + 5 < raw.size) {
            var x1 = raw[idx]
            var y1 = raw[idx + 1]
            var x2 = raw[idx + 2]
            var y2 = raw[idx + 3]
            val score = raw[idx + 4]
            val classId = raw[idx + 5].toInt()
            idx += 6

            if (score < config.minConfidence) continue
            if (maxOf(x1, y1, x2, y2) > 2.0f) {
                x1 /= normDiv
                y1 /= normDiv
                x2 /= normDiv
                y2 /= normDiv
            }
            val left = x1.coerceIn(0f, 1f)
            val top = y1.coerceIn(0f, 1f)
            val right = x2.coerceIn(0f, 1f)
            val bottom = y2.coerceIn(0f, 1f)
            if (right <= left || bottom <= top) continue

            val meta = mapCocoClassForHighway(classId) ?: continue
            if (!isCategoryAllowed(meta.category, config)) continue

            boxes.add(
                DetectionBox(
                    id = boxes.size + 1,
                    category = meta.category,
                    label = formatRoadLabel(meta.displayLabel, score, left, right, bottom),
                    confidence = score,
                    leftNorm = left,
                    topNorm = top,
                    rightNorm = right,
                    bottomNorm = bottom
                )
            )
        }
        return boxes
    }

    private fun decodeChannelFirstWithNms(
        raw: FloatArray,
        inputSize: Int,
        config: DetectionOverlayConfig,
        numClasses: Int
    ): List<DetectionBox> {
        val channels = 4 + numClasses
        val numBoxes = raw.size / channels
        val normDiv = inputSize.toFloat().coerceAtLeast(1f)
        val rawCandidates = mutableListOf<DetectionBox>()

        for (b in 0 until numBoxes) {
            var bestScore = 0f
            var bestClass = -1
            for (c in 0 until numClasses) {
                val clsScore = raw[(4 + c) * numBoxes + b]
                if (clsScore > bestScore) {
                    bestScore = clsScore
                    bestClass = c
                }
            }
            if (bestScore < config.minConfidence || bestClass < 0) continue

            val meta = mapCocoClassForHighway(bestClass) ?: continue
            if (!isCategoryAllowed(meta.category, config)) continue

            var cx = raw[0 * numBoxes + b]
            var cy = raw[1 * numBoxes + b]
            var w = raw[2 * numBoxes + b]
            var h = raw[3 * numBoxes + b]
            if (maxOf(cx, cy, w, h) > 2.0f) {
                cx /= normDiv
                cy /= normDiv
                w /= normDiv
                h /= normDiv
            }
            val left = (cx - w / 2f).coerceIn(0f, 1f)
            val top = (cy - h / 2f).coerceIn(0f, 1f)
            val right = (cx + w / 2f).coerceIn(0f, 1f)
            val bottom = (cy + h / 2f).coerceIn(0f, 1f)
            if (right <= left || bottom <= top) continue

            rawCandidates.add(
                DetectionBox(
                    id = 0,
                    category = meta.category,
                    label = formatRoadLabel(meta.displayLabel, bestScore, left, right, bottom),
                    confidence = bestScore,
                    leftNorm = left,
                    topNorm = top,
                    rightNorm = right,
                    bottomNorm = bottom
                )
            )
        }

        // Greedy IoU Non-Maximum Suppression
        val sorted = rawCandidates.sortedByDescending { it.confidence }
        val kept = mutableListOf<DetectionBox>()
        for (candidate in sorted) {
            val overlapsExisting = kept.any { existing ->
                existing.category == candidate.category && computeIou(existing, candidate) > 0.45f
            }
            if (!overlapsExisting) {
                kept.add(candidate)
            }
        }
        return kept
    }

    private fun computeIou(a: DetectionBox, b: DetectionBox): Float {
        val xA = max(a.leftNorm, b.leftNorm)
        val yA = max(a.topNorm, b.topNorm)
        val xB = min(a.rightNorm, b.rightNorm)
        val yB = min(a.bottomNorm, b.bottomNorm)
        val inter = max(0f, xB - xA) * max(0f, yB - yA)
        if (inter <= 0f) return 0f
        val areaA = (a.rightNorm - a.leftNorm) * (a.bottomNorm - a.topNorm)
        val areaB = (b.rightNorm - b.leftNorm) * (b.bottomNorm - b.topNorm)
        val union = (areaA + areaB - inter).coerceAtLeast(1e-6f)
        return inter / union
    }

    private fun formatRoadLabel(
        name: String,
        score: Float,
        left: Float,
        right: Float,
        bottom: Float
    ): String {
        val centerX = (left + right) * 0.5f
        val inLaneHazard = bottom >= 0.48f && centerX in 0.24f..0.76f
        val pct = (score * 100f).toInt()
        return if (inLaneHazard) "⚠ $name $pct%" else "$name $pct%"
    }

    private fun isCategoryAllowed(category: DetectionCategory, config: DetectionOverlayConfig): Boolean = when (category) {
        DetectionCategory.PERSON -> config.showPeople
        DetectionCategory.ANIMAL -> config.showAnimals
        DetectionCategory.VEHICLE -> config.showVehicles
        DetectionCategory.ROAD_OBJECT -> config.showRoadObjects
    }

    private fun mapCocoClassForHighway(classId: Int): RoadClassMeta? = when (classId) {
        0 -> RoadClassMeta(DetectionCategory.PERSON, "Pedestrian")
        1 -> RoadClassMeta(DetectionCategory.VEHICLE, "Bicycle")
        2 -> RoadClassMeta(DetectionCategory.VEHICLE, "Car")
        3 -> RoadClassMeta(DetectionCategory.VEHICLE, "Motorcycle")
        5 -> RoadClassMeta(DetectionCategory.VEHICLE, "Bus")
        6 -> RoadClassMeta(DetectionCategory.VEHICLE, "Train")
        7 -> RoadClassMeta(DetectionCategory.VEHICLE, "Truck")
        9 -> RoadClassMeta(DetectionCategory.ROAD_OBJECT, "Traffic Light")
        10 -> RoadClassMeta(DetectionCategory.ROAD_OBJECT, "Hydrant")
        11 -> RoadClassMeta(DetectionCategory.ROAD_OBJECT, "Stop Sign")
        12 -> RoadClassMeta(DetectionCategory.ROAD_OBJECT, "Road Marker")
        13 -> RoadClassMeta(DetectionCategory.ROAD_OBJECT, "Road Barrier")
        14 -> RoadClassMeta(DetectionCategory.ANIMAL, "Bird")
        15 -> RoadClassMeta(DetectionCategory.ANIMAL, "Cat")
        16 -> RoadClassMeta(DetectionCategory.ANIMAL, "Dog")
        17 -> RoadClassMeta(DetectionCategory.ANIMAL, "Horse/Deer")
        18 -> RoadClassMeta(DetectionCategory.ANIMAL, "Sheep")
        19 -> RoadClassMeta(DetectionCategory.ANIMAL, "Cattle")
        20 -> RoadClassMeta(DetectionCategory.ANIMAL, "Wildlife")
        21 -> RoadClassMeta(DetectionCategory.ANIMAL, "Bear")
        22 -> RoadClassMeta(DetectionCategory.ANIMAL, "Wildlife")
        23 -> RoadClassMeta(DetectionCategory.ANIMAL, "Wildlife")
        24, 25, 28, 32, 56, 60 -> RoadClassMeta(DetectionCategory.ROAD_OBJECT, "Road Debris")
        else -> null
    }
}
