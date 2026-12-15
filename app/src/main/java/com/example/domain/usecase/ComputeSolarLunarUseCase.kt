package com.example.domain.usecase

import com.example.domain.model.SolarLunarCondition
import com.example.domain.model.TwilightPhase
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

class ComputeSolarLunarUseCase @Inject constructor() {

    operator fun invoke(
        epochMillis: Long = System.currentTimeMillis(),
        latitude: Double? = null,
        longitude: Double? = null,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): SolarLunarCondition {
        val hasFix = latitude != null && longitude != null
        val lat = latitude ?: 37.7749
        val lon = longitude ?: -122.4194

        val zdt = ZonedDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zoneId)
        val julianDay = epochMillis / 86_400_000.0 + 2440587.5
        val daysSinceJ2000 = julianDay - 2451545.0

        val solarElev = computeSolarElevationDeg(daysSinceJ2000, lat, lon)
        val (sunriseStr, sunsetStr) = computeSunriseSunset(zdt, lat, lon)
        val (moonPhaseName, moonIllumPct) = computeMoonPhase(julianDay)

        val twilight = when {
            solarElev >= 0.0 -> TwilightPhase.DAYLIGHT
            solarElev >= -6.0 -> TwilightPhase.CIVIL_TWILIGHT
            solarElev >= -12.0 -> TwilightPhase.NAUTICAL_TWILIGHT
            solarElev >= -18.0 -> TwilightPhase.ASTRONOMICAL_TWILIGHT
            else -> TwilightPhase.NIGHT
        }

        val expectedLux = when (twilight) {
            TwilightPhase.DAYLIGHT -> (1000f * sin(Math.toRadians(solarElev.coerceAtLeast(1.0))).toFloat()).coerceAtLeast(80f)
            TwilightPhase.CIVIL_TWILIGHT -> 15f
            TwilightPhase.NAUTICAL_TWILIGHT -> 0.8f
            TwilightPhase.ASTRONOMICAL_TWILIGHT -> 0.08f
            TwilightPhase.NIGHT -> 0.002f + (moonIllumPct / 100f) * 0.25f
        }

        return SolarLunarCondition(
            twilightPhase = twilight,
            solarElevationDeg = solarElev,
            sunriseTimeFormatted = sunriseStr,
            sunsetTimeFormatted = sunsetStr,
            moonPhaseName = moonPhaseName,
            moonIlluminationPercent = moonIllumPct,
            expectedAmbientLux = expectedLux,
            hasLocationFix = hasFix,
            latitude = latitude,
            longitude = longitude
        )
    }

    private fun computeSolarElevationDeg(n: Double, latDeg: Double, lonDeg: Double): Double {
        val meanLon = (280.460 + 0.9856474 * n).mod(360.0)
        val meanAnomRad = Math.toRadians((357.528 + 0.9856003 * n).mod(360.0))
        val eclipticLonRad = Math.toRadians(
            (meanLon + 1.915 * sin(meanAnomRad) + 0.020 * sin(2.0 * meanAnomRad)).mod(360.0)
        )
        val obliquityRad = Math.toRadians(23.439 - 0.0000004 * n)

        val sinDecl = sin(obliquityRad) * sin(eclipticLonRad)
        val decl = asin(sinDecl.coerceIn(-1.0, 1.0))

        val ra = atan2(cos(obliquityRad) * sin(eclipticLonRad), cos(eclipticLonRad))
        val gmstHours = (18.697374558 + 24.06570982441908 * n).mod(24.0)
        val lstRad = Math.toRadians(gmstHours * 15.0 + lonDeg)
        val hourAngle = lstRad - ra

        val latRad = Math.toRadians(latDeg)
        val sinElev = sin(latRad) * sin(decl) + cos(latRad) * cos(decl) * cos(hourAngle)
        return Math.toDegrees(asin(sinElev.coerceIn(-1.0, 1.0)))
    }

    private fun computeSunriseSunset(
        zdt: ZonedDateTime,
        latDeg: Double,
        lonDeg: Double
    ): Pair<String, String> {
        val dayOfYear = zdt.dayOfYear.toDouble()
        val gamma = 2.0 * PI / 365.0 * (dayOfYear - 1.0)
        val eqTimeMin = 229.18 * (
            0.000075 +
                0.001868 * cos(gamma) -
                0.032077 * sin(gamma) -
                0.014615 * cos(2 * gamma) -
                0.040849 * sin(2 * gamma)
            )
        val declRad = 0.006918 -
            0.399912 * cos(gamma) +
            0.070257 * sin(gamma) -
            0.006758 * cos(2 * gamma) +
            0.000907 * sin(2 * gamma) -
            0.002697 * cos(3 * gamma) +
            0.00148 * sin(3 * gamma)

        val latRad = Math.toRadians(latDeg)
        val zenithRad = Math.toRadians(90.833)
        val cosHa = (cos(zenithRad) / (cos(latRad) * cos(declRad))) - tan(latRad) * tan(declRad)
        if (cosHa > 1.0 || cosHa < -1.0) {
            return "Polar" to "Polar"
        }
        val haDeg = Math.toDegrees(acos(cosHa.coerceIn(-1.0, 1.0)))
        val tzOffsetMin = zdt.offset.totalSeconds / 60.0
        val solarNoonMin = 720.0 - 4.0 * lonDeg - eqTimeMin + tzOffsetMin
        val sunriseMin = (solarNoonMin - 4.0 * haDeg).roundToInt().mod(1440)
        val sunsetMin = (solarNoonMin + 4.0 * haDeg).roundToInt().mod(1440)

        val fmt = DateTimeFormatter.ofPattern("HH:mm")
        val midnight = zdt.toLocalDate().atStartOfDay(zdt.zone)
        return midnight.plusMinutes(sunriseMin.toLong()).format(fmt) to
            midnight.plusMinutes(sunsetMin.toLong()).format(fmt)
    }

    private fun computeMoonPhase(julianDay: Double): Pair<String, Int> {
        val synodicMonth = 29.53058867
        val knownNewMoonJd = 2451550.1
        val ageDays = (julianDay - knownNewMoonJd) % synodicMonth
        val normalizedAge = if (ageDays < 0) ageDays + synodicMonth else ageDays
        val phaseFraction = normalizedAge / synodicMonth
        val illumination = ((1.0 - cos(2.0 * PI * phaseFraction)) * 50.0).roundToInt().coerceIn(0, 100)

        val index = floor((phaseFraction * 8.0) + 0.5).toInt() % 8
        val name = when (index) {
            0 -> "New Moon"
            1 -> "Waxing Crescent"
            2 -> "First Quarter"
            3 -> "Waxing Gibbous"
            4 -> "Full Moon"
            5 -> "Waning Gibbous"
            6 -> "Last Quarter"
            else -> "Waning Crescent"
        }
        return name to illumination
    }
}
