package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val TacticalPhosphorScheme = darkColorScheme(
    primary = PhosphorEmerald,
    onPrimary = ObsidianBg,
    primaryContainer = ObsidianSurfaceHigh,
    onPrimaryContainer = PhosphorMint,
    secondary = TacticalTeal,
    onSecondary = ObsidianBg,
    secondaryContainer = ObsidianSurface,
    onSecondaryContainer = TextPrimaryDark,
    tertiary = StatusYellow,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondaryDark,
    outline = OutlineTactical,
    error = StatusRed,
    onError = ObsidianBg
)

private val RedAdaptationScheme = darkColorScheme(
    primary = CrimsonPrimary,
    onPrimary = RedObsidianBg,
    primaryContainer = RedObsidianSurfaceHigh,
    onPrimaryContainer = TextPrimaryRed,
    secondary = CrimsonSecondary,
    onSecondary = RedObsidianBg,
    secondaryContainer = RedObsidianSurface,
    onSecondaryContainer = TextPrimaryRed,
    tertiary = CrimsonPrimary,
    background = RedObsidianBg,
    onBackground = TextPrimaryRed,
    surface = RedObsidianSurface,
    onSurface = TextPrimaryRed,
    surfaceVariant = RedObsidianSurfaceHigh,
    onSurfaceVariant = TextSecondaryRed,
    outline = OutlineRed,
    error = CrimsonPrimary,
    onError = RedObsidianBg
)

private val DaylightScheme = lightColorScheme(
    primary = DayPrimary,
    onPrimary = Color.White,
    primaryContainer = DaySurfaceHigh,
    onPrimaryContainer = DayPrimary,
    secondary = DaySecondary,
    onSecondary = Color.White,
    secondaryContainer = DaySurfaceHigh,
    onSecondaryContainer = DayTextPrimary,
    tertiary = DayTertiary,
    background = DayBg,
    onBackground = DayTextPrimary,
    surface = DaySurface,
    onSurface = DayTextPrimary,
    surfaceVariant = DaySurfaceHigh,
    onSurfaceVariant = DayTextSecondary,
    outline = DayOutline,
    error = StatusRed,
    onError = Color.White
)

private val NightSightShapes = Shapes(
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp)
)

@Composable
fun NightSightTheme(
    redAdaptationMode: Boolean = false,
    daylightMode: Boolean = false,
    content: @Composable () -> Unit
) {
    val scheme = when {
        redAdaptationMode -> RedAdaptationScheme
        daylightMode -> DaylightScheme
        else -> TacticalPhosphorScheme
    }
    MaterialTheme(
        colorScheme = scheme,
        typography = NightSightTypography,
        shapes = NightSightShapes,
        content = content
    )
}
