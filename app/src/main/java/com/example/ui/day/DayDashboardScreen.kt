package com.example.ui.day

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.DisplayMode
import com.example.domain.model.SceneContext
import com.example.domain.model.ThermalState
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import com.example.ui.theme.StatusYellow
import com.example.ui.viewmodel.NightSightViewModel
import kotlin.math.log10
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayDashboardScreen(
    viewModel: NightSightViewModel,
    onLaunchDayCamera: () -> Unit,
    onLaunchNightCamera: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    val scene by viewModel.sceneContext.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val telemetry by viewModel.latestFrame.collectAsStateWithLifecycle()

    DayDashboardContent(
        scene = scene,
        activeDisplayMode = prefs.displayMode,
        daylightThemeEnabled = prefs.daylightUiTheme,
        detectionEnabled = prefs.detectionConfig.enabled,
        hudEnabled = prefs.showPerformanceHud,
        lastFps = telemetry.telemetry.fps,
        onToggleDaylightTheme = { enabled ->
            viewModel.updatePreferences { it.copy(daylightUiTheme = enabled) }
        },
        onToggleDetection = { enabled ->
            viewModel.updatePreferences { it.copy(detectionConfig = it.detectionConfig.copy(enabled = enabled)) }
        },
        onToggleHud = { enabled ->
            viewModel.updatePreferences { it.copy(showPerformanceHud = enabled) }
        },
        onLaunchDayCamera = {
            viewModel.activateDayVision()
            onLaunchDayCamera()
        },
        onLaunchNightCamera = {
            viewModel.activateNightVision()
            onLaunchNightCamera()
        },
        onOpenCapabilities = onOpenCapabilities,
        onOpenSettings = onOpenSettings,
        onBack = onBack
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayDashboardContent(
    scene: SceneContext,
    activeDisplayMode: DisplayMode,
    daylightThemeEnabled: Boolean,
    detectionEnabled: Boolean,
    hudEnabled: Boolean,
    lastFps: Float,
    onToggleDaylightTheme: (Boolean) -> Unit,
    onToggleDetection: (Boolean) -> Unit,
    onToggleHud: (Boolean) -> Unit,
    onLaunchDayCamera: () -> Unit,
    onLaunchNightCamera: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    val effectiveLux = if (scene.hasLightSensor) scene.lux else scene.solarLunar.expectedAmbientLux
    val lightClassification = classifyAmbientLight(effectiveLux)
    val isDaylightRecommended = effectiveLux >= 20f

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Filled.WbSunny,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                        Text("Day Vision Dashboard", style = MaterialTheme.typography.titleLarge)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("day_dashboard_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Viewfinder")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onToggleDaylightTheme(!daylightThemeEnabled) },
                        modifier = Modifier.testTag("day_theme_toggle_button")
                    ) {
                        Icon(
                            imageVector = if (daylightThemeEnabled) Icons.Filled.DarkMode else Icons.Filled.LightMode,
                            contentDescription = "Toggle Daylight / Dark Theme"
                        )
                    }
                    IconButton(onClick = onOpenCapabilities, modifier = Modifier.testTag("day_open_capabilities_button")) {
                        Icon(Icons.Filled.Sensors, contentDescription = "Device Capabilities")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            val isWide = maxWidth > 640.dp
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item { Spacer(Modifier.height(4.dp)) }

                // 1. Hero Optical Light & Mode Recommendation Card
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                            .testTag("day_environment_hero_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = lightClassification,
                                        style = MaterialTheme.typography.displaySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Active Mode: ${activeDisplayMode.label} · ${"%.1f".format(effectiveLux)} lx (EV ${"%.1f".format(scene.estimatedEv)})",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (isDaylightRecommended) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                            else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.16f)
                                        )
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = if (isDaylightRecommended) "DAY OPTIMAL" else "LOW LIGHT",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isDaylightRecommended) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            // Logarithmic lux meter bar (0.01 lx -> 10,000 lx)
                            val luxProgress = ((log10(effectiveLux.coerceAtLeast(0.01f)) + 2f) / 6f).coerceIn(0.02f, 1f)
                            LinearProgressIndicator(
                                progress = { luxProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onLaunchDayCamera,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("launch_day_camera_button")
                                ) {
                                    Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Day Camera")
                                }
                                OutlinedButton(
                                    onClick = onLaunchNightCamera,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(50.dp)
                                        .testTag("launch_night_camera_button")
                                ) {
                                    Icon(Icons.Filled.NightsStay, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Night Vision")
                                }
                            }
                        }
                    }
                }

                // 2. Solar & Sky Conditions Card
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), MaterialTheme.shapes.medium)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Solar & Sky Telemetry",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TelemetryMetric("Phase", scene.solarLunar.twilightPhase.label)
                                TelemetryMetric("Solar Elev", "${"%.1f".format(scene.solarLunar.solarElevationDeg)}°")
                                TelemetryMetric("Sunrise / Set", "${scene.solarLunar.sunriseTimeFormatted} / ${scene.solarLunar.sunsetTimeFormatted}")
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TelemetryMetric("Lunar Phase", "${scene.solarLunar.moonPhaseName} (${scene.solarLunar.moonIlluminationPercent}%)")
                                TelemetryMetric("Location Fix", if (scene.solarLunar.hasLocationFix) "Coarse GPS" else "Clock Default")
                            }
                        }
                    }
                }

                // 3. Sensor & Hardware Readouts (Adaptive 2-column or stacked)
                item {
                    val cam = scene.selectedCamera
                    val thermalColor = when (scene.thermalState) {
                        ThermalState.NOMINAL, ThermalState.LIGHT -> StatusGreen
                        ThermalState.MODERATE -> StatusYellow
                        ThermalState.SEVERE, ThermalState.CRITICAL -> StatusRed
                    }
                    if (isWide) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SensorTileCard(
                                icon = Icons.Filled.Explore,
                                title = "Orientation & Motion",
                                primary = "HDG ${scene.azimuthDeg.roundToInt().toString().padStart(3, '0')}°",
                                secondary = "Pitch ${scene.pitchDeg.roundToInt()}° · Roll ${scene.rollDeg.roundToInt()}°\n${scene.motionState.label}",
                                modifier = Modifier.weight(1f)
                            )
                            SensorTileCard(
                                icon = Icons.Filled.CameraAlt,
                                title = "Optical Sensor",
                                primary = "Cam ${cam?.cameraId ?: "Auto"} · f/${cam?.apertureFNumber ?: 1.8f}",
                                secondary = "${cam?.focalLengthMm?.roundToInt() ?: 24}mm · ISO ${cam?.minIso ?: 100}–${cam?.maxIso ?: 3200}\nOIS: ${cam?.supportsOis == true} · RAW: ${cam?.supportsRaw == true}",
                                modifier = Modifier.weight(1f)
                            )
                            SensorTileCard(
                                icon = Icons.Filled.Thermostat,
                                title = "System & Thermal",
                                primary = "${scene.thermalState.label} (${"%.1f".format(scene.batteryTempC)}°C)",
                                secondary = "Battery ${scene.batteryPercent}% · ${scene.activeSensorCount} sensors\nLive CV: ${if (lastFps > 0f) "${lastFps.roundToInt()} FPS" else "Standby"}",
                                accentColor = thermalColor,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                SensorTileCard(
                                    icon = Icons.Filled.Explore,
                                    title = "Orientation",
                                    primary = "HDG ${scene.azimuthDeg.roundToInt().toString().padStart(3, '0')}°",
                                    secondary = "P ${scene.pitchDeg.roundToInt()}° R ${scene.rollDeg.roundToInt()}° · ${scene.motionState.label}",
                                    modifier = Modifier.weight(1f)
                                )
                                SensorTileCard(
                                    icon = Icons.Filled.BatteryChargingFull,
                                    title = "Power & Thermal",
                                    primary = "${scene.batteryPercent}% · ${"%.1f".format(scene.batteryTempC)}°C",
                                    secondary = "${scene.thermalState.label} · ${scene.activeSensorCount} sensors",
                                    accentColor = thermalColor,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            SensorTileCard(
                                icon = Icons.Filled.CameraAlt,
                                title = "Selected Optics & Altitude",
                                primary = "Camera ${cam?.cameraId ?: "Auto"} · f/${cam?.apertureFNumber ?: 1.8f} · ${cam?.focalLengthMm?.roundToInt() ?: 24}mm",
                                secondary = "ISO ${cam?.minIso ?: 100}–${cam?.maxIso ?: 3200} · OIS ${cam?.supportsOis == true} · Alt ${scene.barometricAltitudeM?.let { "${it.roundToInt()}m" } ?: "N/A"}",
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                // 4. Quick Vision Overlays & Utilities
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), MaterialTheme.shapes.medium)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Quick Vision Controls",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            DashboardSwitchRow(
                                title = "Daylight UI Palette",
                                subtitle = "Use bright crisp surface colors for outdoor daytime viewing",
                                checked = daylightThemeEnabled,
                                testTag = "day_ui_palette_switch",
                                onCheckedChange = onToggleDaylightTheme
                            )
                            DashboardSwitchRow(
                                title = "Object Detection Overlays",
                                subtitle = "Highlight people, wildlife, and vehicles in Day & Night views",
                                checked = detectionEnabled,
                                testTag = "day_detection_switch",
                                onCheckedChange = onToggleDetection
                            )
                            DashboardSwitchRow(
                                title = "Performance HUD Overlay",
                                subtitle = "Show live FPS, stage latencies, and compass telemetry",
                                checked = hudEnabled,
                                testTag = "day_hud_switch",
                                onCheckedChange = onToggleHud
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onOpenCapabilities,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("day_capabilities_shortcut")
                                ) {
                                    Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Diagnostics")
                                }
                                OutlinedButton(
                                    onClick = onOpenSettings,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("day_settings_shortcut")
                                ) {
                                    Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Settings")
                                }
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}

@Composable
private fun TelemetryMetric(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SensorTileCard(
    icon: ImageVector,
    title: String,
    primary: String,
    secondary: String,
    modifier: Modifier = Modifier,
    accentColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f), MaterialTheme.shapes.medium)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
                Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(primary, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(secondary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DashboardSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

private fun classifyAmbientLight(lux: Float): String = when {
    lux >= 10_000f -> "Direct Sunlight"
    lux >= 500f -> "Bright Daylight"
    lux >= 50f -> "Overcast / Indoor"
    lux >= 5f -> "Dusk / Dim Room"
    else -> "Night / Low Light"
}
