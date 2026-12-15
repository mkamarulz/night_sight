package com.example.ui.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import android.os.Build
import com.example.domain.model.AutoCameraProfile
import com.example.domain.model.DetectorModelChoice
import com.example.domain.model.EnhancementStrategy
import com.example.domain.model.ModelChoice
import com.example.domain.model.QualityTier
import com.example.domain.model.VideoCodecChoice
import com.example.domain.usecase.OptimizeCameraForDetectionUseCase
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusYellow
import com.example.ui.viewmodel.NightSightViewModel
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: NightSightViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val modelAvail by viewModel.modelAvailability.collectAsStateWithLifecycle()
    val scene by viewModel.sceneContext.collectAsStateWithLifecycle()
    val isVivoX70Pro = OptimizeCameraForDetectionUseCase.isVivoX70ProDevice()

    val audioLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.setAudioMonitorEnabled(granted)
    }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.startSensors()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Pipeline & Tactical Settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("settings_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { Spacer(Modifier.height(4.dp)) }

            // 1. Model Selection & LiteRT Weight Status
            item {
                SettingsCard(title = "Neural Model & Delegate Selection") {
                    Text(
                        text = "LiteRT 2.3 weights status (drop .tflite files in assets/models/ to activate):",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ModelStatusRow("Zero-DCE++ (Curve Net)", modelAvail.zeroDceReady)
                    ModelStatusRow("NAFNet-Lite (Denoiser)", modelAvail.nafNetReady)
                    ModelStatusRow("Real-ESRGAN-Lite (2x SR)", modelAvail.superResReady)
                    ModelStatusRow("YOLO26n Road & Highway", modelAvail.yolo26Ready)
                    ModelStatusRow("EfficientDet-Lite0", modelAvail.detectorReady)
                    ModelStatusRow("OpenCV 4.10 Classical CV", modelAvail.openCvReady)
                    Spacer(Modifier.height(6.dp))

                    ModelChoice.entries.forEach { choice ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setModelChoice(choice) }
                                .padding(vertical = 4.dp)
                                .testTag("model_choice_${choice.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = prefs.modelChoice == choice,
                                onClick = { viewModel.setModelChoice(choice) }
                            )
                            Text(choice.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }

                    SwitchSettingRow(
                        title = "Prefer LiteRT GPU Delegate",
                        subtitle = "Falls back to XNNPACK CPU if unsupported",
                        checked = prefs.preferGpuDelegate,
                        testTag = "gpu_delegate_switch",
                        onCheckedChange = { v -> viewModel.updatePreferences { it.copy(preferGpuDelegate = v) } }
                    )
                }
            }

            // 2. Enhancement Strategy & Quality Tier
            item {
                SettingsCard(title = "Enhancement Strategy & Adaptive Quality") {
                    EnhancementStrategy.entries
                        .filter { it != EnhancementStrategy.NIGHT_SHOT_BURST && it != EnhancementStrategy.SUPER_RESOLUTION_ZOOM }
                        .forEach { strat ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.setStrategy(strat) }
                                    .padding(vertical = 3.dp)
                                    .testTag("strategy_${strat.shortCode.lowercase()}"),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = prefs.preferredStrategy == strat,
                                    onClick = { viewModel.setStrategy(strat) }
                                )
                                Text(strat.label, style = MaterialTheme.typography.bodyLarge)
                            }
                        }

                    Spacer(Modifier.height(6.dp))
                    Text("Target Quality Tier", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    QualityTier.entries.filter { it != QualityTier.THERMAL_THROTTLED }.forEach { tier ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setQualityTier(tier) }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = prefs.qualityTier == tier,
                                onClick = { viewModel.setQualityTier(tier) }
                            )
                            Text("${tier.label} (${tier.maxAnalysisWidth}px, ${tier.temporalWindow}-frame)", style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    SwitchSettingRow(
                        title = "Super-Resolution Digital Zoom",
                        subtitle = "Activates ESRGAN-Lite / Lanczos4 above 1.8x",
                        checked = prefs.superResOnZoom,
                        testTag = "super_res_switch",
                        onCheckedChange = { v -> viewModel.updatePreferences { it.copy(superResOnZoom = v) } }
                    )
                }
            }

            // 3. Object Detection Overlays (YOLO26 Road & Highway)
            item {
                SettingsCard(title = "YOLO26 Road & Low-Light Detection") {
                    Text("Detector Model", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    DetectorModelChoice.entries.forEach { choice ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.updatePreferences { it.copy(detectorChoice = choice) } }
                                .padding(vertical = 3.dp)
                                .testTag("settings_detector_${choice.shortCode.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = prefs.detectorChoice == choice,
                                onClick = { viewModel.updatePreferences { it.copy(detectorChoice = choice) } }
                            )
                            Text(choice.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    SwitchSettingRow(
                        title = "Enable Detection Overlay",
                        subtitle = "Runs YOLO26n Road, EfficientDet, or road-corridor CV fallback",
                        checked = prefs.detectionConfig.enabled,
                        testTag = "detect_master_switch",
                        onCheckedChange = { v ->
                            viewModel.updatePreferences { it.copy(detectionConfig = it.detectionConfig.copy(enabled = v)) }
                        }
                    )
                    SwitchSettingRow(
                        title = "Vehicles (Cars, Trucks, Bikes)",
                        subtitle = "Highlight highway vehicles and headlight/taillight pairs",
                        checked = prefs.detectionConfig.showVehicles,
                        testTag = "detect_vehicles_switch",
                        onCheckedChange = { v ->
                            viewModel.updatePreferences { it.copy(detectionConfig = it.detectionConfig.copy(showVehicles = v)) }
                        }
                    )
                    SwitchSettingRow(
                        title = "Animals / Wildlife",
                        subtitle = "Highlight road-crossing animals & wildlife",
                        checked = prefs.detectionConfig.showAnimals,
                        testTag = "detect_animals_switch",
                        onCheckedChange = { v ->
                            viewModel.updatePreferences { it.copy(detectionConfig = it.detectionConfig.copy(showAnimals = v)) }
                        }
                    )
                    SwitchSettingRow(
                        title = "Road Objects & Obstacles",
                        subtitle = "Highlight barriers, traffic signs, and road debris",
                        checked = prefs.detectionConfig.showRoadObjects,
                        testTag = "detect_road_objects_switch",
                        onCheckedChange = { v ->
                            viewModel.updatePreferences { it.copy(detectionConfig = it.detectionConfig.copy(showRoadObjects = v)) }
                        }
                    )
                    SwitchSettingRow(
                        title = "People / Pedestrians",
                        subtitle = "Highlight roadside human silhouettes",
                        checked = prefs.detectionConfig.showPeople,
                        testTag = "detect_people_switch",
                        onCheckedChange = { v ->
                            viewModel.updatePreferences { it.copy(detectionConfig = it.detectionConfig.copy(showPeople = v)) }
                        }
                    )
                }
            }

            // 3b. Camera Hardware & Night Detection Optimization (Vivo X70 Pro IMX766V Gimbal)
            item {
                SettingsCard(title = "Camera Hardware & Detection Optimization") {
                    Text(
                        text = "Detected Device: ${Build.MANUFACTURER} ${Build.MODEL}" +
                            if (isVivoX70Pro) " (Vivo X70 Pro IMX766V Gimbal Verified)" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isVivoX70Pro) StatusGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    SwitchSettingRow(
                        title = "Auto Camera Control for Detection",
                        subtitle = "Dynamically tunes Camera2 ISO, anti-blur shutter, Gimbal OIS, NR & Edge mode to boost target confidence",
                        checked = prefs.autoCameraControlEnabled,
                        testTag = "settings_auto_cam_switch",
                        onCheckedChange = { v -> viewModel.setAutoCameraControlEnabled(v) }
                    )
                    Text(
                        text = "Hardware Calibration Profile",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    AutoCameraProfile.entries.forEach { profile ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setAutoCameraProfile(profile) }
                                .padding(vertical = 3.dp)
                                .testTag("settings_cam_profile_${profile.shortCode.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = prefs.autoCameraProfile == profile,
                                onClick = { viewModel.setAutoCameraProfile(profile) }
                            )
                            Text(profile.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }

            // 4. UI Dark Adaptation & Recording / Storage
            item {
                SettingsCard(title = "Display, Recording & Storage") {
                    SwitchSettingRow(
                        title = "Red-Light UI Lock (660nm)",
                        subtitle = "Renders all menus in deep crimson to protect night vision",
                        checked = prefs.redUiLock,
                        testTag = "red_ui_lock_switch",
                        onCheckedChange = { v -> viewModel.updatePreferences { it.copy(redUiLock = v) } }
                    )
                    SwitchSettingRow(
                        title = "Performance Telemetry HUD",
                        subtitle = "Show live FPS, inference ms, thermal & sensor status",
                        checked = prefs.showPerformanceHud,
                        testTag = "hud_visibility_switch",
                        onCheckedChange = { v -> viewModel.updatePreferences { it.copy(showPerformanceHud = v) } }
                    )
                    SwitchSettingRow(
                        title = "Burn Sensor HUD into Video",
                        subtitle = "Embeds lux, compass heading, and moon phase in MP4",
                        checked = prefs.burnInSensorOverlay,
                        testTag = "burn_in_hud_switch",
                        onCheckedChange = { v -> viewModel.updatePreferences { it.copy(burnInSensorOverlay = v) } }
                    )
                    SwitchSettingRow(
                        title = "Save JSON Sidecar Metadata",
                        subtitle = "Writes full sensor & astronomical JSON alongside media",
                        checked = prefs.saveSidecarMetadata,
                        testTag = "sidecar_switch",
                        onCheckedChange = { v -> viewModel.updatePreferences { it.copy(saveSidecarMetadata = v) } }
                    )

                    Text("Video Encoder (MediaCodec)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    VideoCodecChoice.entries.forEach { codec ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { viewModel.setVideoCodec(codec) }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = prefs.videoCodec == codec,
                                onClick = { viewModel.setVideoCodec(codec) }
                            )
                            Text(codec.label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    Text(
                        text = "Storage: MediaStore Pictures/NightSight & Movies/NightSight (zero storage permission required)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 5. Optional Privacy-First Sensors (Audio & Location)
            item {
                SettingsCard(title = "Optional Context Sensors (On-Device Only)") {
                    val hasLoc = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ) == PackageManager.PERMISSION_GRANTED
                    SwitchSettingRow(
                        title = "Astronomical Location Context",
                        subtitle = if (hasLoc || scene.solarLunar.hasLocationFix) {
                            "Active · ${scene.solarLunar.moonPhaseName} (${scene.solarLunar.moonIlluminationPercent}%)"
                        } else {
                            "Optional coarse location for accurate sunrise/sunset & moon lux"
                        },
                        checked = hasLoc,
                        testTag = "location_permission_switch",
                        onCheckedChange = { want ->
                            if (want && !hasLoc) {
                                locationLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            }
                        }
                    )

                    SwitchSettingRow(
                        title = "Ambient Sound Level (dB) Monitor",
                        subtitle = "Uses microphone locally; never records or uploads audio",
                        checked = prefs.audioMonitorEnabled,
                        testTag = "audio_monitor_switch",
                        onCheckedChange = { want ->
                            if (want) {
                                val granted = ContextCompat.checkSelfPermission(
                                    context,
                                    Manifest.permission.RECORD_AUDIO
                                ) == PackageManager.PERMISSION_GRANTED
                                if (granted) {
                                    viewModel.setAudioMonitorEnabled(true)
                                } else {
                                    audioLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            } else {
                                viewModel.setAudioMonitorEnabled(false)
                            }
                        }
                    )

                    if (prefs.audioMonitorEnabled) {
                        SwitchSettingRow(
                            title = "Sound-Triggered Auto Recording",
                            subtitle = "Starts video capture when ambient dB crosses threshold",
                            checked = prefs.soundTriggerEnabled,
                            testTag = "sound_trigger_switch",
                            onCheckedChange = { v -> viewModel.updatePreferences { it.copy(soundTriggerEnabled = v) } }
                        )
                        Text(
                            text = "Trigger Threshold: ${prefs.soundTriggerDbThreshold.roundToInt()} dB",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Slider(
                            value = prefs.soundTriggerDbThreshold,
                            onValueChange = { db -> viewModel.updatePreferences { it.copy(soundTriggerDbThreshold = db) } },
                            valueRange = 45f..90f
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit
) {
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
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            content()
        }
    }
}

@Composable
private fun ModelStatusRow(name: String, loaded: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(name, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(
            text = if (loaded) "LOADED" else "FALLBACK",
            style = MaterialTheme.typography.labelSmall,
            color = if (loaded) StatusGreen else StatusYellow
        )
    }
}

@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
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
