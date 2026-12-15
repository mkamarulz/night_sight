package com.example

import com.example.domain.model.TwilightPhase
import com.example.domain.usecase.ComputeSolarLunarUseCase
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneContextFusionTest {

    private val computeSolarLunar = ComputeSolarLunarUseCase()

    @Test
    fun `midnight at equator yields night twilight and valid moon metrics`() {
        val midnightUtc = ZonedDateTime.of(2026, 6, 15, 0, 0, 0, 0, ZoneOffset.UTC)
            .toInstant().toEpochMilli()
        val result = computeSolarLunar(
            epochMillis = midnightUtc,
            latitude = 0.0,
            longitude = 0.0,
            zoneId = ZoneOffset.UTC
        )
        assertEquals(TwilightPhase.NIGHT, result.twilightPhase)
        assertTrue(result.solarElevationDeg < -18.0)
        assertTrue(result.moonIlluminationPercent in 0..100)
        assertTrue(result.expectedAmbientLux < 0.3f)
        assertTrue(result.hasLocationFix)
    }

    @Test
    fun `solar noon at equator yields daylight and higher expected lux`() {
        val noonUtc = ZonedDateTime.of(2026, 6, 15, 12, 0, 0, 0, ZoneOffset.UTC)
            .toInstant().toEpochMilli()
        val result = computeSolarLunar(
            epochMillis = noonUtc,
            latitude = 0.0,
            longitude = 0.0,
            zoneId = ZoneOffset.UTC
        )
        assertEquals(TwilightPhase.DAYLIGHT, result.twilightPhase)
        assertTrue(result.solarElevationDeg > 40.0)
        assertTrue(result.expectedAmbientLux >= 80f)
    }

    @Test
    fun `null location falls back gracefully without location fix`() {
        val result = computeSolarLunar(latitude = null, longitude = null)
        assertFalse(result.hasLocationFix)
        assertTrue(result.sunriseTimeFormatted.contains(":") || result.sunriseTimeFormatted == "Polar")
        assertTrue(result.sunsetTimeFormatted.contains(":") || result.sunsetTimeFormatted == "Polar")
    }
}
