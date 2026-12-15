package com.example.domain.usecase

import com.example.domain.model.DisplayMode
import com.example.domain.model.SceneContext
import javax.inject.Inject

enum class LightSwitchZone(val label: String) {
    NIGHT_ZONE("Night Zone"),
    TWILIGHT_HYSTERESIS("Twilight Hysteresis Band"),
    DAYLIGHT_ZONE("Daylight Zone")
}

data class AutoDayNightEvaluation(
    val effectiveLux: Float,
    val zone: LightSwitchZone,
    val shouldSwitch: Boolean,
    val pendingDwell: Boolean,
    val targetDisplayMode: DisplayMode,
    val daylightUiTheme: Boolean,
    val statusLabel: String,
    val detailReason: String
)

class EvaluateAutoDayNightModeUseCase @Inject constructor() {

    operator fun invoke(
        scene: SceneContext,
        currentDisplayMode: DisplayMode,
        autoSwitchEnabled: Boolean,
        dayThresholdLux: Float,
        nightThresholdLux: Float,
        preferredNightMode: DisplayMode,
        nowMs: Long = System.currentTimeMillis(),
        lastTransitionMs: Long = 0L,
        minDwellMs: Long = 2500L
    ): AutoDayNightEvaluation {
        val safeNightThreshold = nightThresholdLux.coerceAtLeast(0.5f)
        val safeDayThreshold = dayThresholdLux.coerceAtLeast(safeNightThreshold + 5f)
        val effectiveLux = if (scene.hasLightSensor) scene.lux else scene.solarLunar.expectedAmbientLux
        val safeNightMode = if (preferredNightMode == DisplayMode.DAY_VISION) {
            DisplayMode.GREEN_PHOSPHOR
        } else {
            preferredNightMode
        }

        val zone = when {
            effectiveLux >= safeDayThreshold -> LightSwitchZone.DAYLIGHT_ZONE
            effectiveLux <= safeNightThreshold -> LightSwitchZone.NIGHT_ZONE
            else -> LightSwitchZone.TWILIGHT_HYSTERESIS
        }

        if (!autoSwitchEnabled) {
            return AutoDayNightEvaluation(
                effectiveLux = effectiveLux,
                zone = zone,
                shouldSwitch = false,
                pendingDwell = false,
                targetDisplayMode = currentDisplayMode,
                daylightUiTheme = currentDisplayMode == DisplayMode.DAY_VISION,
                statusLabel = "Manual Lock (${currentDisplayMode.shortCode})",
                detailReason = "Automatic switching paused — locked on ${currentDisplayMode.label}"
            )
        }

        val dwellElapsed = lastTransitionMs == 0L || (nowMs - lastTransitionMs) >= minDwellMs

        return when {
            currentDisplayMode != DisplayMode.DAY_VISION && zone == LightSwitchZone.DAYLIGHT_ZONE -> {
                if (dwellElapsed) {
                    AutoDayNightEvaluation(
                        effectiveLux = effectiveLux,
                        zone = zone,
                        shouldSwitch = true,
                        pendingDwell = false,
                        targetDisplayMode = DisplayMode.DAY_VISION,
                        daylightUiTheme = true,
                        statusLabel = "Auto → Day Vision",
                        detailReason = "${"%.1f".format(effectiveLux)} lx ≥ ${"%.0f".format(safeDayThreshold)} lx day threshold"
                    )
                } else {
                    AutoDayNightEvaluation(
                        effectiveLux = effectiveLux,
                        zone = zone,
                        shouldSwitch = false,
                        pendingDwell = true,
                        targetDisplayMode = currentDisplayMode,
                        daylightUiTheme = false,
                        statusLabel = "Daylight Stabilizing…",
                        detailReason = "Confirming daylight (${"%.1f".format(effectiveLux)} lx) before switching"
                    )
                }
            }

            currentDisplayMode == DisplayMode.DAY_VISION && zone == LightSwitchZone.NIGHT_ZONE -> {
                if (dwellElapsed) {
                    AutoDayNightEvaluation(
                        effectiveLux = effectiveLux,
                        zone = zone,
                        shouldSwitch = true,
                        pendingDwell = false,
                        targetDisplayMode = safeNightMode,
                        daylightUiTheme = false,
                        statusLabel = "Auto → ${safeNightMode.label}",
                        detailReason = "${"%.1f".format(effectiveLux)} lx ≤ ${"%.0f".format(safeNightThreshold)} lx night threshold"
                    )
                } else {
                    AutoDayNightEvaluation(
                        effectiveLux = effectiveLux,
                        zone = zone,
                        shouldSwitch = false,
                        pendingDwell = true,
                        targetDisplayMode = currentDisplayMode,
                        daylightUiTheme = true,
                        statusLabel = "Low-Light Stabilizing…",
                        detailReason = "Confirming low light (${"%.1f".format(effectiveLux)} lx) before activating ${safeNightMode.shortCode}"
                    )
                }
            }

            zone == LightSwitchZone.TWILIGHT_HYSTERESIS -> {
                AutoDayNightEvaluation(
                    effectiveLux = effectiveLux,
                    zone = zone,
                    shouldSwitch = false,
                    pendingDwell = false,
                    targetDisplayMode = currentDisplayMode,
                    daylightUiTheme = currentDisplayMode == DisplayMode.DAY_VISION,
                    statusLabel = "Hysteresis Hold (${currentDisplayMode.shortCode})",
                    detailReason = "${"%.1f".format(effectiveLux)} lx inside ${"%.0f".format(safeNightThreshold)}–${"%.0f".format(safeDayThreshold)} lx anti-flicker band"
                )
            }

            else -> {
                val isDay = currentDisplayMode == DisplayMode.DAY_VISION
                AutoDayNightEvaluation(
                    effectiveLux = effectiveLux,
                    zone = zone,
                    shouldSwitch = false,
                    pendingDwell = false,
                    targetDisplayMode = currentDisplayMode,
                    daylightUiTheme = isDay,
                    statusLabel = if (isDay) "Auto Day Vision Active" else "Auto Night (${currentDisplayMode.shortCode}) Active",
                    detailReason = if (isDay) {
                        "Holding Day Vision (${"%.1f".format(effectiveLux)} lx)"
                    } else {
                        "Holding ${currentDisplayMode.label} (${"%.1f".format(effectiveLux)} lx)"
                    }
                )
            }
        }
    }
}
