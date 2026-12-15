package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.domain.model.PipelineTelemetry
import com.example.domain.model.SceneContext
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
}
