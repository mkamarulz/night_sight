package com.example

import com.example.domain.model.DetectionCategory
import com.example.domain.model.DetectionOverlayConfig
import com.example.domain.model.DisplayMode
import com.example.domain.model.SceneContext
import com.example.domain.model.SolarLunarCondition
import com.example.domain.usecase.EvaluateAutoDayNightModeUseCase
import com.example.domain.usecase.LightSwitchZone
import com.example.vision.model.Yolo26RoadDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Yolo26RoadAndAutoSwitchTest {

    private val fullRoadConfig = DetectionOverlayConfig(
        enabled = true,
        minConfidence = 0.40f,
        showPeople = true,
        showAnimals = true,
        showVehicles = true,
        showRoadObjects = true
    )

    @Test
    fun `yolo26 end-to-end NMS-free tensor decodes vehicles, animals, pedestrians, and road objects`() {
        // [N, 6]: [x1, y1, x2, y2, score, classId] in normalized 0..1 and 320px coordinates
        val raw = floatArrayOf(
            // Car (class 2) in center highway lane -> expects hazard prefix "⚠"
            0.35f, 0.45f, 0.65f, 0.78f, 0.91f, 2f,
            // Cattle / large animal (class 19) on shoulder
            0.05f, 0.50f, 0.20f, 0.72f, 0.84f, 19f,
            // Stop Sign / road object (class 11) in 320px coordinates
            250f, 90f, 290f, 150f, 0.76f, 11f,
            // Pedestrian (class 0)
            0.82f, 0.48f, 0.90f, 0.82f, 0.68f, 0f,
            // Truck below threshold (should be ignored)
            0.10f, 0.10f, 0.30f, 0.30f, 0.22f, 7f
        )

        val detections = Yolo26RoadDecoder.decode(
            rawOutput = raw,
            inputSize = 320,
            config = fullRoadConfig
        )

        assertEquals(4, detections.size)
        val car = detections[0]
        assertEquals(DetectionCategory.VEHICLE, car.category)
        assertTrue(car.label.startsWith("⚠ Car"))

        val animal = detections[1]
        assertEquals(DetectionCategory.ANIMAL, animal.category)
        assertTrue(animal.label.contains("Cattle"))

        val sign = detections[2]
        assertEquals(DetectionCategory.ROAD_OBJECT, sign.category)
        assertTrue(sign.label.contains("Stop Sign"))
        assertEquals(250f / 320f, sign.leftNorm, 0.001f)

        val person = detections[3]
        assertEquals(DetectionCategory.PERSON, person.category)
        assertTrue(person.label.contains("Pedestrian"))
    }

    @Test
    fun `yolo26 decoder respects category filter flags`() {
        val raw = floatArrayOf(
            0.40f, 0.40f, 0.60f, 0.60f, 0.90f, 7f,   // Truck (VEHICLE)
            0.10f, 0.50f, 0.25f, 0.75f, 0.85f, 17f,  // Horse/Deer (ANIMAL)
            0.70f, 0.20f, 0.80f, 0.40f, 0.80f, 13f   // Road Barrier (ROAD_OBJECT)
        )
        val animalsOnlyConfig = fullRoadConfig.copy(
            showVehicles = false,
            showPeople = false,
            showRoadObjects = false,
            showAnimals = true
        )

        val detections = Yolo26RoadDecoder.decode(raw, inputSize = 320, config = animalsOnlyConfig)
        assertEquals(1, detections.size)
        assertEquals(DetectionCategory.ANIMAL, detections.first().category)
        assertTrue(detections.first().label.contains("Horse/Deer"))
    }

    @Test
    fun `yolo26 channel-first raw tensor runs greedy IoU NMS on overlapping vehicles`() {
        val numClasses = 80
        val numBoxes = 100
        val raw = FloatArray((4 + numClasses) * numBoxes)

        // Box 0: high-confidence Truck (class 7) at center (0.5, 0.6, 0.3, 0.3)
        raw[0 * numBoxes + 0] = 0.50f
        raw[1 * numBoxes + 0] = 0.60f
        raw[2 * numBoxes + 0] = 0.30f
        raw[3 * numBoxes + 0] = 0.30f
        raw[(4 + 7) * numBoxes + 0] = 0.92f

        // Box 1: heavily overlapping lower-confidence Car (class 2, same VEHICLE category)
        raw[0 * numBoxes + 1] = 0.51f
        raw[1 * numBoxes + 1] = 0.61f
        raw[2 * numBoxes + 1] = 0.29f
        raw[3 * numBoxes + 1] = 0.29f
        raw[(4 + 2) * numBoxes + 1] = 0.78f

        // Box 2: separate Dog/Animal (class 16) far left
        raw[0 * numBoxes + 2] = 0.15f
        raw[1 * numBoxes + 2] = 0.65f
        raw[2 * numBoxes + 2] = 0.12f
        raw[3 * numBoxes + 2] = 0.15f
        raw[(4 + 16) * numBoxes + 2] = 0.81f

        val detections = Yolo26RoadDecoder.decode(
            rawOutput = raw,
            inputSize = 320,
            config = fullRoadConfig,
            numClasses = numClasses
        )

        // Overlapping VEHICLE box should be suppressed by NMS; Truck + Dog remain
        assertEquals(2, detections.size)
        assertEquals(DetectionCategory.VEHICLE, detections[0].category)
        assertTrue(detections[0].label.contains("Truck"))
        assertEquals(DetectionCategory.ANIMAL, detections[1].category)
    }

    @Test
    fun `auto day night engine switches night to day above threshold after dwell`() {
        val useCase = EvaluateAutoDayNightModeUseCase()
        val daylightScene = SceneContext(lux = 120f, hasLightSensor = true)

        val eval = useCase(
            scene = daylightScene,
            currentDisplayMode = DisplayMode.GREEN_PHOSPHOR,
            autoSwitchEnabled = true,
            dayThresholdLux = 50f,
            nightThresholdLux = 12f,
            preferredNightMode = DisplayMode.GREEN_PHOSPHOR,
            nowMs = 10_000L,
            lastTransitionMs = 2_000L
        )

        assertEquals(LightSwitchZone.DAYLIGHT_ZONE, eval.zone)
        assertTrue(eval.shouldSwitch)
        assertFalse(eval.pendingDwell)
        assertEquals(DisplayMode.DAY_VISION, eval.targetDisplayMode)
        assertTrue(eval.daylightUiTheme)
    }

    @Test
    fun `auto day night engine switches day to preferred night palette below threshold`() {
        val useCase = EvaluateAutoDayNightModeUseCase()
        val nightScene = SceneContext(lux = 3.5f, hasLightSensor = true)

        val eval = useCase(
            scene = nightScene,
            currentDisplayMode = DisplayMode.DAY_VISION,
            autoSwitchEnabled = true,
            dayThresholdLux = 50f,
            nightThresholdLux = 12f,
            preferredNightMode = DisplayMode.TRUE_COLOR_ENHANCED,
            nowMs = 15_000L,
            lastTransitionMs = 5_000L
        )

        assertEquals(LightSwitchZone.NIGHT_ZONE, eval.zone)
        assertTrue(eval.shouldSwitch)
        assertEquals(DisplayMode.TRUE_COLOR_ENHANCED, eval.targetDisplayMode)
        assertFalse(eval.daylightUiTheme)
    }

    @Test
    fun `hysteresis band and dwell timer block highway streetlight flicker`() {
        val useCase = EvaluateAutoDayNightModeUseCase()

        // 28 lx falls inside 12..50 lx hysteresis band -> must hold current mode
        val twilightEval = useCase(
            scene = SceneContext(lux = 28f, hasLightSensor = true),
            currentDisplayMode = DisplayMode.GREEN_PHOSPHOR,
            autoSwitchEnabled = true,
            dayThresholdLux = 50f,
            nightThresholdLux = 12f,
            preferredNightMode = DisplayMode.GREEN_PHOSPHOR,
            nowMs = 20_000L,
            lastTransitionMs = 1_000L
        )
        assertEquals(LightSwitchZone.TWILIGHT_HYSTERESIS, twilightEval.zone)
        assertFalse(twilightEval.shouldSwitch)
        assertEquals(DisplayMode.GREEN_PHOSPHOR, twilightEval.targetDisplayMode)

        // Bright oncoming headlight spike 900ms after switching -> dwell timer blocks instant flip
        val dwellEval = useCase(
            scene = SceneContext(lux = 85f, hasLightSensor = true),
            currentDisplayMode = DisplayMode.GREEN_PHOSPHOR,
            autoSwitchEnabled = true,
            dayThresholdLux = 50f,
            nightThresholdLux = 12f,
            preferredNightMode = DisplayMode.GREEN_PHOSPHOR,
            nowMs = 10_900L,
            lastTransitionMs = 10_000L,
            minDwellMs = 2500L
        )
        assertEquals(LightSwitchZone.DAYLIGHT_ZONE, dwellEval.zone)
        assertFalse(dwellEval.shouldSwitch)
        assertTrue(dwellEval.pendingDwell)
        assertEquals(DisplayMode.GREEN_PHOSPHOR, dwellEval.targetDisplayMode)
    }

    @Test
    fun `auto switch falls back to solar expected lux when light sensor missing and honors manual lock`() {
        val useCase = EvaluateAutoDayNightModeUseCase()
        val noLightSensorNight = SceneContext(
            lux = 999f, // ignored when hasLightSensor == false
            hasLightSensor = false,
            solarLunar = SolarLunarCondition(expectedAmbientLux = 0.25f)
        )

        val autoEval = useCase(
            scene = noLightSensorNight,
            currentDisplayMode = DisplayMode.DAY_VISION,
            autoSwitchEnabled = true,
            dayThresholdLux = 50f,
            nightThresholdLux = 12f,
            preferredNightMode = DisplayMode.RED_NIGHT_ADAPTATION,
            nowMs = 10_000L,
            lastTransitionMs = 0L
        )
        assertEquals(0.25f, autoEval.effectiveLux, 0.001f)
        assertTrue(autoEval.shouldSwitch)
        assertEquals(DisplayMode.RED_NIGHT_ADAPTATION, autoEval.targetDisplayMode)

        val lockedEval = useCase(
            scene = noLightSensorNight,
            currentDisplayMode = DisplayMode.DAY_VISION,
            autoSwitchEnabled = false,
            dayThresholdLux = 50f,
            nightThresholdLux = 12f,
            preferredNightMode = DisplayMode.RED_NIGHT_ADAPTATION
        )
        assertFalse(lockedEval.shouldSwitch)
        assertEquals(DisplayMode.DAY_VISION, lockedEval.targetDisplayMode)
    }
}
