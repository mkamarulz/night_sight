package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.domain.model.DisplayMode
import com.example.domain.model.MotionState
import com.example.domain.model.PipelineTelemetry
import com.example.domain.model.SceneContext
import com.example.domain.usecase.OptimizeCameraForDetectionUseCase
import com.example.ui.day.DayDashboardContent
import com.example.ui.theme.NightSightTheme
import com.example.ui.viewfinder.CameraPermissionRationaleCard
import com.example.ui.viewfinder.PerformanceHudCard
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NightVisionUiRobolectricTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `camera permission rationale card displays and triggers callbacks`() {
        var requested = false
        var openedDiag = false
        composeRule.setContent {
            NightSightTheme {
                CameraPermissionRationaleCard(
                    onRequestPermission = { requested = true },
                    onOpenCapabilities = { openedDiag = true }
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("grant_camera_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("open_diagnostics_from_rationale").assertIsDisplayed().performClick()
        assertTrue(requested)
        assertTrue(openedDiag)
    }

    @Test
    fun `performance hud card renders fps and auto camera telemetry in red adaptation mode`() {
        val scene = SceneContext(lux = 0.4f, activeSensorCount = 8, motionState = MotionState.HANDHELD_STEADY)
        val camDecision = OptimizeCameraForDetectionUseCase().invoke(
            scene = scene,
            selectedCamera = null,
            detections = emptyList(),
            displayMode = DisplayMode.RED_NIGHT_ADAPTATION,
            detectionEnabled = true,
            profilePreference = com.example.domain.model.AutoCameraProfile.VIVO_X70_PRO
        )
        composeRule.setContent {
            NightSightTheme(redAdaptationMode = true) {
                PerformanceHudCard(
                    telemetry = PipelineTelemetry(fps = 31.4f, totalFrameMs = 24.2f, activeDelegate = "OPENCV+AGSL"),
                    scene = scene,
                    visible = true,
                    autoCameraDecision = camDecision
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("performance_hud_card").assertIsDisplayed()
    }

    @Test
    fun `day dashboard content displays metrics and triggers launch and theme callbacks`() {
        var launchedDay = false
        var launchedNight = false
        var toggledTheme = false
        composeRule.setContent {
            NightSightTheme(daylightMode = true) {
                DayDashboardContent(
                    scene = SceneContext(lux = 1400f, hasLightSensor = true, batteryPercent = 88, activeSensorCount = 9),
                    activeDisplayMode = DisplayMode.DAY_VISION,
                    daylightThemeEnabled = true,
                    detectionEnabled = true,
                    hudEnabled = true,
                    lastFps = 30.0f,
                    onToggleDaylightTheme = { toggledTheme = true },
                    onToggleDetection = {},
                    onToggleHud = {},
                    onLaunchDayCamera = { launchedDay = true },
                    onLaunchNightCamera = { launchedNight = true },
                    onOpenCapabilities = {},
                    onOpenSettings = {},
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("day_environment_hero_card").assertIsDisplayed()
        composeRule.onNodeWithTag("launch_day_camera_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("launch_night_camera_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("day_theme_toggle_button").assertIsDisplayed().performClick()
        assertTrue(launchedDay)
        assertTrue(launchedNight)
        assertTrue(toggledTheme)
    }

    @Test
    fun `auto vision dashboard displays hysteresis hero, yolo26 road card, and triggers callbacks`() {
        var toggledAuto: Boolean? = null
        var forcedDay = false
        var forcedNight = false
        var yoloEnabledChanged: Boolean? = null
        val scene = SceneContext(lux = 26f, hasLightSensor = true, activeSensorCount = 9)
        val eval = com.example.domain.usecase.EvaluateAutoDayNightModeUseCase().invoke(
            scene = scene,
            currentDisplayMode = DisplayMode.GREEN_PHOSPHOR,
            autoSwitchEnabled = true,
            dayThresholdLux = 50f,
            nightThresholdLux = 12f,
            preferredNightMode = DisplayMode.GREEN_PHOSPHOR
        )
        composeRule.setContent {
            NightSightTheme {
                com.example.ui.autovision.AutoVisionDashboardContent(
                    scene = scene,
                    activeDisplayMode = DisplayMode.GREEN_PHOSPHOR,
                    autoSwitchEnabled = true,
                    dayThresholdLux = 50f,
                    nightThresholdLux = 12f,
                    autoNightDisplayMode = DisplayMode.GREEN_PHOSPHOR,
                    detectorChoice = com.example.domain.model.DetectorModelChoice.AUTO_BEST,
                    detectionConfig = com.example.domain.model.DetectionOverlayConfig(enabled = true),
                    detections = listOf(
                        com.example.domain.model.DetectionBox(
                            id = 1,
                            category = com.example.domain.model.DetectionCategory.VEHICLE,
                            label = "⚠ Car 92%",
                            confidence = 0.92f,
                            leftNorm = 0.35f,
                            topNorm = 0.45f,
                            rightNorm = 0.65f,
                            bottomNorm = 0.78f
                        )
                    ),
                    telemetry = PipelineTelemetry(fps = 30.2f, detectionMs = 8.4f),
                    modelAvailability = com.example.domain.model.ModelAvailability(yolo26Ready = false),
                    evaluation = eval,
                    autoCameraDecision = null,
                    onToggleAutoSwitch = { toggledAuto = it },
                    onForceDayVision = { forcedDay = true },
                    onForceNightVision = { forcedNight = true },
                    onUpdateDayThreshold = {},
                    onUpdateNightThreshold = {},
                    onSelectAutoNightMode = {},
                    onSelectDetector = {},
                    onUpdateDetectionConfig = { transform ->
                        yoloEnabledChanged = transform(com.example.domain.model.DetectionOverlayConfig(enabled = true)).enabled
                    },
                    onOpenViewfinder = {},
                    onOpenDayDashboard = {},
                    onOpenCapabilities = {},
                    onOpenSettings = {},
                    onBack = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("auto_vision_hero_card").assertIsDisplayed()
        composeRule.onNodeWithTag("yolo26_road_card").assertIsDisplayed()
        composeRule.onNodeWithTag("auto_day_night_master_switch").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("force_day_mode_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("force_night_mode_button").assertIsDisplayed().performClick()
        composeRule.onNodeWithTag("yolo26_enable_switch").assertIsDisplayed().performClick()
        assertTrue(toggledAuto == false)
        assertTrue(forcedDay)
        assertTrue(forcedNight)
        assertTrue(yoloEnabledChanged == false)
    }
}
