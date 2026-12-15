package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.domain.model.DisplayMode
import com.example.domain.model.PipelineTelemetry
import com.example.domain.model.SceneContext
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
    fun `performance hud card renders fps and telemetry in red adaptation mode`() {
        composeRule.setContent {
            NightSightTheme(redAdaptationMode = true) {
                PerformanceHudCard(
                    telemetry = PipelineTelemetry(fps = 31.4f, totalFrameMs = 24.2f, activeDelegate = "OPENCV+AGSL"),
                    scene = SceneContext(lux = 0.4f, activeSensorCount = 8),
                    visible = true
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
}
