package com.example

import android.content.Context
import android.hardware.SensorManager
import android.hardware.camera2.CameraManager
import androidx.test.core.app.ApplicationProvider
import com.example.sensors.SensorCapabilityScanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SensorCapabilityParserTest {

    @Test
    fun `scanner produces valid report with JSON and Markdown exports`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val scanner = SensorCapabilityScanner(context, sensorManager, cameraManager)

        val report = scanner.scan()
        assertTrue(report.sensors.isNotEmpty())
        assertTrue(report.hardwareFeatures.isNotEmpty())
        assertEquals(
            report.sensors.size + report.cameras.size + report.hardwareFeatures.size,
            report.greenCount + report.yellowCount + report.redCount
        )

        val json = scanner.exportToJson(report)
        assertTrue(json.contains("\"deviceModel\""))
        assertTrue(json.contains("\"sensors\""))

        val md = scanner.exportToMarkdown(report)
        assertTrue(md.contains("# NightSight Device Capabilities Report"))
        assertTrue(md.contains("## Hardware Features"))
    }
}
