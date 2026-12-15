package com.example.ui.autovision

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.NightsStay
import androidx.compose.material.icons.filled.Pets
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.DetectionBox
import com.example.domain.model.DetectionCategory
import com.example.domain.model.DetectionOverlayConfig
import com.example.domain.model.DetectorModelChoice
import com.example.domain.model.DisplayMode
import com.example.domain.model.ModelAvailability
import com.example.domain.model.PipelineTelemetry
import com.example.domain.model.SceneContext
import com.example.domain.usecase.AutoCameraControlDecision
import com.example.domain.usecase.AutoDayNightEvaluation
import com.example.domain.usecase.EvaluateAutoDayNightModeUseCase
import com.example.domain.usecase.LightSwitchZone
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusYellow
import com.example.ui.viewmodel.NightSightViewModel
import kotlin.math.log10
import kotlin.math.roundToInt

@Composable
fun AutoVisionDashboardScreen(
    viewModel: NightSightViewModel,
    onOpenViewfinder: () -> Unit,
    onOpenDayDashboard: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    val scene by viewModel.sceneContext.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val frameResult by viewModel.latestFrame.collectAsStateWithLifecycle()
    val modelAvail by viewModel.modelAvailability.collectAsStateWithLifecycle()
    val autoEval by viewModel.autoDayNightEvaluation.collectAsStateWithLifecycle()
    val autoCamDecision by viewModel.autoCameraDecision.collectAsStateWithLifecycle()

    val effectiveEval = autoEval ?: EvaluateAutoDayNightModeUseCase().invoke(
        scene = scene,
        currentDisplayMode = prefs.displayMode,
        autoSwitchEnabled = prefs.autoDayNightSwitchEnabled,
        dayThresholdLux = prefs.daySwitchLuxThreshold,
        nightThresholdLux = prefs.nightSwitchLuxThreshold,
        preferredNightMode = prefs.autoNightDisplayMode
    )

    AutoVisionDashboardContent(
        scene = scene,
        activeDisplayMode = prefs.displayMode,
        autoSwitchEnabled = prefs.autoDayNightSwitchEnabled,
        dayThresholdLux = prefs.daySwitchLuxThreshold,
        nightThresholdLux = prefs.nightSwitchLuxThreshold,
        autoNightDisplayMode = prefs.autoNightDisplayMode,
        detectorChoice = prefs.detectorChoice,
        detectionConfig = prefs.detectionConfig,
        detections = frameResult.detections,
        telemetry = frameResult.telemetry,
        modelAvailability = modelAvail,
        evaluation = effectiveEval,
        autoCameraDecision = autoCamDecision,
        onToggleAutoSwitch = { viewModel.setAutoDayNightSwitchEnabled(it) },
        onForceDayVision = {
            viewModel.setAutoDayNightSwitchEnabled(false)
            viewModel.activateDayVision()
        },
        onForceNightVision = {
            viewModel.setAutoDayNightSwitchEnabled(false)
            viewModel.activateNightVision(prefs.autoNightDisplayMode)
        },
        onUpdateDayThreshold = { dayLux ->
            viewModel.updatePreferences {
                val safeNight = it.nightSwitchLuxThreshold.coerceAtMost(dayLux - 5f)
                it.copy(daySwitchLuxThreshold = dayLux, nightSwitchLuxThreshold = safeNight)
            }
        },
        onUpdateNightThreshold = { nightLux ->
            viewModel.updatePreferences {
                val safeDay = it.daySwitchLuxThreshold.coerceAtLeast(nightLux + 5f)
                it.copy(nightSwitchLuxThreshold = nightLux, daySwitchLuxThreshold = safeDay)
            }
        },
        onSelectAutoNightMode = { mode ->
            viewModel.updatePreferences { it.copy(autoNightDisplayMode = mode) }
        },
        onSelectDetector = { choice ->
            viewModel.updatePreferences { it.copy(detectorChoice = choice) }
        },
        onUpdateDetectionConfig = { transform ->
            viewModel.updatePreferences { it.copy(detectionConfig = transform(it.detectionConfig)) }
        },
        onOpenViewfinder = onOpenViewfinder,
        onOpenDayDashboard = onOpenDayDashboard,
        onOpenCapabilities = onOpenCapabilities,
        onOpenSettings = onOpenSettings,
        onBack = onBack
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AutoVisionDashboardContent(
    scene: SceneContext,
    activeDisplayMode: DisplayMode,
    autoSwitchEnabled: Boolean,
    dayThresholdLux: Float,
    nightThresholdLux: Float,
    autoNightDisplayMode: DisplayMode,
    detectorChoice: DetectorModelChoice,
    detectionConfig: DetectionOverlayConfig,
    detections: List<DetectionBox>,
    telemetry: PipelineTelemetry,
    modelAvailability: ModelAvailability,
    evaluation: AutoDayNightEvaluation,
    autoCameraDecision: AutoCameraControlDecision?,
    onToggleAutoSwitch: (Boolean) -> Unit,
    onForceDayVision: () -> Unit,
    onForceNightVision: () -> Unit,
    onUpdateDayThreshold: (Float) -> Unit,
    onUpdateNightThreshold: (Float) -> Unit,
    onSelectAutoNightMode: (DisplayMode) -> Unit,
    onSelectDetector: (DetectorModelChoice) -> Unit,
    onUpdateDetectionConfig: ((DetectionOverlayConfig) -> DetectionOverlayConfig) -> Unit,
    onOpenViewfinder: () -> Unit,
    onOpenDayDashboard: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenSettings: () -> Unit,
    onBack: () -> Unit
) {
    val vehicleCount = detections.count { it.category == DetectionCategory.VEHICLE }
    val animalCount = detections.count { it.category == DetectionCategory.ANIMAL }
    val roadObjCount = detections.count { it.category == DetectionCategory.ROAD_OBJECT }
    val personCount = detections.count { it.category == DetectionCategory.PERSON }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            imageVector = Icons.Filled.BrightnessAuto,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text("Auto Day / Night Hub", style = MaterialTheme.typography.titleLarge)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("auto_dashboard_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Viewfinder")
                    }
                },
                actions = {
                    IconButton(onClick = onOpenDayDashboard, modifier = Modifier.testTag("auto_open_day_dashboard_button")) {
                        Icon(Icons.Filled.WbSunny, contentDescription = "Day Vision Dashboard")
                    }
                    IconButton(onClick = onOpenCapabilities, modifier = Modifier.testTag("auto_open_capabilities_button")) {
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
            val isWide = maxWidth > 680.dp
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                item { Spacer(Modifier.height(4.dp)) }

                // 1. Live Automatic Day/Night Vision State & Schmitt-Trigger Spectrum Card
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        shape = MaterialTheme.shapes.large,
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
                            .testTag("auto_vision_hero_card")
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
                                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = evaluation.statusLabel,
                                        style = MaterialTheme.typography.headlineSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Active: ${activeDisplayMode.label} · ${evaluation.detailReason}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                val zoneColor = when (evaluation.zone) {
                                    LightSwitchZone.DAYLIGHT_ZONE -> StatusGreen
                                    LightSwitchZone.TWILIGHT_HYSTERESIS -> StatusYellow
                                    LightSwitchZone.NIGHT_ZONE -> MaterialTheme.colorScheme.primary
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(zoneColor.copy(alpha = 0.16f))
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = evaluation.zone.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = zoneColor,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            HysteresisLuxBar(
                                currentLux = evaluation.effectiveLux,
                                nightThresholdLux = nightThresholdLux,
                                dayThresholdLux = dayThresholdLux
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(
                                        text = "Automatic Day ↔ Night Mode Switching",
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        text = "Uses ambient lux + solar twilight hysteresis to prevent highway headlight flicker",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = autoSwitchEnabled,
                                    onCheckedChange = onToggleAutoSwitch,
                                    modifier = Modifier.testTag("auto_day_night_master_switch")
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = onOpenViewfinder,
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .height(48.dp)
                                        .testTag("open_live_viewfinder_button")
                                ) {
                                    Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Viewfinder")
                                }
                                OutlinedButton(
                                    onClick = onForceDayVision,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("force_day_mode_button")
                                ) {
                                    Icon(Icons.Filled.WbSunny, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Day")
                                }
                                OutlinedButton(
                                    onClick = onForceNightVision,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("force_night_mode_button")
                                ) {
                                    Icon(Icons.Filled.NightsStay, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Night")
                                }
                            }
                        }
                    }
                }

                // 2. YOLO26 Road & Highway Detector Card (Vehicles, Animals, Obstacles, Pedestrians)
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.75f), MaterialTheme.shapes.medium)
                            .testTag("yolo26_road_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(
                                        text = "YOLO26 Road & Highway Detector",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    val backendNote = when {
                                        modelAvailability.yolo26Ready -> "YOLO26n LiteRT Active (${"%.1f".format(telemetry.detectionMs)} ms)"
                                        detectorChoice == DetectorModelChoice.EFFICIENTDET_LITE0 && modelAvailability.detectorReady -> "EfficientDet-Lite0 Active"
                                        else -> "YOLO26-CV Road Corridor Fallback (${"%.1f".format(telemetry.detectionMs)} ms)"
                                    }
                                    Text(
                                        text = backendNote,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = detectionConfig.enabled,
                                    onCheckedChange = { enabled ->
                                        onUpdateDetectionConfig { it.copy(enabled = enabled) }
                                    },
                                    modifier = Modifier.testTag("yolo26_enable_switch")
                                )
                            }

                            // 4 live road-class counters
                            if (isWide) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    RoadStatTile(Icons.Filled.DirectionsCar, "Vehicles", vehicleCount, Modifier.weight(1f))
                                    RoadStatTile(Icons.Filled.Pets, "Animals", animalCount, Modifier.weight(1f))
                                    RoadStatTile(Icons.Filled.Warning, "Road Objects", roadObjCount, Modifier.weight(1f))
                                    RoadStatTile(Icons.Filled.CameraAlt, "Pedestrians", personCount, Modifier.weight(1f))
                                }
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        RoadStatTile(Icons.Filled.DirectionsCar, "Vehicles", vehicleCount, Modifier.weight(1f))
                                        RoadStatTile(Icons.Filled.Pets, "Animals", animalCount, Modifier.weight(1f))
                                    }
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        RoadStatTile(Icons.Filled.Warning, "Road Objects", roadObjCount, Modifier.weight(1f))
                                        RoadStatTile(Icons.Filled.CameraAlt, "Pedestrians", personCount, Modifier.weight(1f))
                                    }
                                }
                            }

                            Text(
                                text = "Detector Engine",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DetectorModelChoice.entries.forEach { choice ->
                                    val selected = detectorChoice == choice
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                            .clickable { onSelectDetector(choice) }
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                            .testTag("detector_pill_${choice.shortCode.lowercase()}")
                                    ) {
                                        Text(
                                            text = choice.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                                        )
                                    }
                                }
                            }

                            // Highway class filters
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterToggleChip(
                                    label = "Vehicles",
                                    active = detectionConfig.showVehicles,
                                    testTag = "yolo26_vehicles_chip",
                                    onToggle = { onUpdateDetectionConfig { it.copy(showVehicles = !it.showVehicles) } }
                                )
                                FilterToggleChip(
                                    label = "Animals",
                                    active = detectionConfig.showAnimals,
                                    testTag = "yolo26_animals_chip",
                                    onToggle = { onUpdateDetectionConfig { it.copy(showAnimals = !it.showAnimals) } }
                                )
                                FilterToggleChip(
                                    label = "Road Objects",
                                    active = detectionConfig.showRoadObjects,
                                    testTag = "yolo26_road_objects_chip",
                                    onToggle = { onUpdateDetectionConfig { it.copy(showRoadObjects = !it.showRoadObjects) } }
                                )
                                FilterToggleChip(
                                    label = "People",
                                    active = detectionConfig.showPeople,
                                    testTag = "yolo26_people_chip",
                                    onToggle = { onUpdateDetectionConfig { it.copy(showPeople = !it.showPeople) } }
                                )
                            }
                        }
                    }
                }

                // 3. Auto-Switch Hysteresis Thresholds & Target Night Vision Mode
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
                                text = "Day / Night Transition Thresholds",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Enter Day Vision above: ${dayThresholdLux.roundToInt()} lx",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = dayThresholdLux,
                                onValueChange = onUpdateDayThreshold,
                                valueRange = 20f..200f,
                                modifier = Modifier.testTag("day_threshold_slider")
                            )
                            Text(
                                text = "Enter Night Vision below: ${nightThresholdLux.roundToInt()} lx",
                                style = MaterialTheme.typography.labelMedium
                            )
                            Slider(
                                value = nightThresholdLux,
                                onValueChange = onUpdateNightThreshold,
                                valueRange = 1f..25f,
                                modifier = Modifier.testTag("night_threshold_slider")
                            )

                            Text(
                                text = "Target Night Vision Palette",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                DisplayMode.entries
                                    .filter { it != DisplayMode.DAY_VISION }
                                    .forEach { mode ->
                                        val selected = autoNightDisplayMode == mode
                                        Box(
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                                .clickable { onSelectAutoNightMode(mode) }
                                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                                .testTag("auto_night_mode_pill_${mode.shortCode.lowercase()}")
                                        ) {
                                            Text(
                                                text = mode.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                            }
                        }
                    }
                }

                // 4. Camera Hardware & Sky Telemetry Quick Footer
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), MaterialTheme.shapes.medium)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Vivo X70 Pro Auto Optics & Sky Context",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = autoCameraDecision?.let { "${it.summaryBadge} (${it.phase.label})" }
                                    ?: "Manual Exposure / Standby",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Twilight: ${scene.solarLunar.twilightPhase.label} · Sunset ${scene.solarLunar.sunsetTimeFormatted} · Moon ${scene.solarLunar.moonIlluminationPercent}%",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onOpenDayDashboard,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("auto_to_day_dashboard_btn")
                                ) {
                                    Icon(Icons.Filled.WbSunny, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Day Hub")
                                }
                                OutlinedButton(
                                    onClick = onOpenSettings,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("auto_to_settings_btn")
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
private fun HysteresisLuxBar(
    currentLux: Float,
    nightThresholdLux: Float,
    dayThresholdLux: Float
) {
    val nightColor = MaterialTheme.colorScheme.primary
    val twilightColor = StatusYellow
    val dayColor = StatusGreen
    val markerColor = MaterialTheme.colorScheme.onSurface

    // Log scale from 0.05 lx (0.0) to 1000 lx (1.0)
    fun luxToNorm(lx: Float): Float {
        val logMin = log10(0.05f)
        val logMax = log10(1000f)
        return ((log10(lx.coerceIn(0.05f, 1000f)) - logMin) / (logMax - logMin)).coerceIn(0f, 1f)
    }

    val nightX = luxToNorm(nightThresholdLux)
    val dayX = luxToNorm(dayThresholdLux)
    val markerX = luxToNorm(currentLux)

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
        ) {
            val w = size.width
            val h = size.height
            drawRect(color = nightColor.copy(alpha = 0.75f), topLeft = Offset.Zero, size = Size(w * nightX, h))
            drawRect(
                color = twilightColor.copy(alpha = 0.75f),
                topLeft = Offset(w * nightX, 0f),
                size = Size(w * (dayX - nightX).coerceAtLeast(0.02f), h)
            )
            drawRect(
                color = dayColor.copy(alpha = 0.75f),
                topLeft = Offset(w * dayX, 0f),
                size = Size(w * (1f - dayX), h)
            )
            val mx = (w * markerX).coerceIn(3.dp.toPx(), w - 3.dp.toPx())
            drawLine(
                color = markerColor,
                start = Offset(mx, 0f),
                end = Offset(mx, h),
                strokeWidth = 3.dp.toPx()
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("Night ≤${nightThresholdLux.roundToInt()} lx", style = MaterialTheme.typography.labelSmall, color = nightColor)
            Text("Now: ${"%.1f".format(currentLux)} lx", style = MaterialTheme.typography.labelSmall, color = markerColor, fontWeight = FontWeight.Bold)
            Text("Day ≥${dayThresholdLux.roundToInt()} lx", style = MaterialTheme.typography.labelSmall, color = dayColor)
        }
    }
}

@Composable
private fun RoadStatTile(
    icon: ImageVector,
    label: String,
    count: Int,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.primary)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text(
            text = "$count",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun FilterToggleChip(
    label: String,
    active: Boolean,
    testTag: String,
    onToggle: () -> Unit
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant)
            .border(
                width = 1.dp,
                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                shape = RoundedCornerShape(8.dp)
            )
            .clickable(onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 7.dp)
            .testTag(testTag)
    ) {
        Text(
            text = if (active) "✓ $label" else label,
            style = MaterialTheme.typography.labelSmall,
            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
        )
    }
}
