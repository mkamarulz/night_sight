package com.example.ui.viewfinder

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.DisplayMode
import com.example.ui.viewmodel.NightSightViewModel
import com.example.vision.shader.NightVisionShaderEngine
import kotlin.math.roundToInt

@Composable
fun ViewfinderScreen(
    viewModel: NightSightViewModel,
    shaderEngine: NightVisionShaderEngine,
    onOpenDayDashboard: () -> Unit,
    onOpenAutoVisionDashboard: () -> Unit = {},
    onOpenCapabilities: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            viewModel.bindCamera(lifecycleOwner)
        }
    }

    val scene by viewModel.sceneContext.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val frameResult by viewModel.latestFrame.collectAsStateWithLifecycle()
    val manualSettings by viewModel.manualSettings.collectAsStateWithLifecycle()
    val recordingState by viewModel.recordingState.collectAsStateWithLifecycle()
    val zoomRange by viewModel.zoomRange.collectAsStateWithLifecycle()
    val exposureRange by viewModel.exposureRange.collectAsStateWithLifecycle()
    val statusBanner by viewModel.statusBanner.collectAsStateWithLifecycle()
    val autoCameraDecision by viewModel.autoCameraDecision.collectAsStateWithLifecycle()
    val lowLightBoostActive by viewModel.lowLightBoostActive.collectAsStateWithLifecycle()

    var showManualSheet by remember { mutableStateOf(false) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.startSensors()
                Lifecycle.Event.ON_PAUSE -> viewModel.stopSensors()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(hasCameraPermission) {
        if (hasCameraPermission) {
            viewModel.bindCamera(lifecycleOwner)
        }
    }

    if (!hasCameraPermission) {
        CameraPermissionRationaleCard(
            onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onOpenCapabilities = onOpenCapabilities,
            onOpenDayDashboard = onOpenDayDashboard,
            onOpenAutoVisionDashboard = onOpenAutoVisionDashboard,
            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
        )
        return
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val isWideLayout = maxWidth > 680.dp

        // 1. Live Enhanced Viewfinder Surface (AGSL GPU Shader on API 33+ or CPU bitmap fallback)
        val bmp = frameResult.bitmap
        if (bmp != null && !bmp.isRecycled) {
            val imageBitmap = remember(bmp) { bmp.asImageBitmap() }
            Image(
                bitmap = imageBitmap,
                contentDescription = "Live NightSight Enhanced Viewfinder",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (Build.VERSION.SDK_INT >= 33) {
                            val isDay = prefs.displayMode == DisplayMode.DAY_VISION
                            renderEffect = shaderEngine.createComposeRenderEffect(
                                mode = prefs.displayMode,
                                widthPx = size.width,
                                heightPx = size.height,
                                gain = if (isDay) 1.0f else (frameResult.decision?.targetExposureGain ?: 1.4f).coerceIn(0.9f, 2.5f),
                                noiseGrain = if (isDay) 0f else scene.estimatedSceneNoise * 0.08f
                            ).asComposeRenderEffect()
                        }
                    }
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Calibrating Optical Sensor & CV Pipeline…",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 2. Tactical Reticle + Detection Boxes Overlay
        TacticalHudCanvasOverlay(
            detections = frameResult.detections,
            scene = scene,
            showReticle = true
        )

        // 3. Top Tactical Bar: Compass Azimuth + Nav Actions + Recording Pill
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Compass + Lux Pill
                Row(
                    modifier = Modifier
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                            RoundedCornerShape(10.dp)
                        )
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "HDG ${scene.azimuthDeg.roundToInt().toString().padStart(3, '0')}°",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${"%.1f".format(scene.lux)} lx",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (recordingState.isRecording) {
                        val mins = recordingState.elapsedSeconds / 60
                        val secs = recordingState.elapsedSeconds % 60
                        Text(
                            text = "● REC %02d:%02d".format(mins, secs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                // Quick Top Actions
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onOpenAutoVisionDashboard,
                        modifier = Modifier
                            .size(48.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), CircleShape)
                            .testTag("open_auto_vision_dashboard_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.BrightnessAuto,
                            contentDescription = "Auto Day/Night & YOLO26 Hub",
                            tint = if (prefs.autoDayNightSwitchEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(
                        onClick = onOpenDayDashboard,
                        modifier = Modifier
                            .size(48.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), CircleShape)
                            .testTag("open_day_dashboard_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WbSunny,
                            contentDescription = "Day Vision Dashboard",
                            tint = if (prefs.displayMode == DisplayMode.DAY_VISION) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(
                        onClick = { viewModel.updatePreferences { it.copy(showPerformanceHud = !it.showPerformanceHud) } },
                        modifier = Modifier
                            .size(48.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), CircleShape)
                            .testTag("toggle_hud_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Speed,
                            contentDescription = "Toggle Performance HUD",
                            tint = if (prefs.showPerformanceHud) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onOpenCapabilities,
                        modifier = Modifier
                            .size(48.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), CircleShape)
                            .testTag("open_capabilities_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Sensors,
                            contentDescription = "Device Capabilities & Sensors",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .size(48.dp)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.75f), CircleShape)
                            .testTag("open_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = "NightSight Settings",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            autoCameraDecision?.takeIf { it.active }?.let { dec ->
                Row(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.78f))
                        .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f), RoundedCornerShape(8.dp))
                        .clickable { showManualSheet = true }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("auto_cam_status_chip"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = dec.summaryBadge + if (lowLightBoostActive) " · LLB" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = dec.phase.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(6.dp))
            }

            PerformanceHudCard(
                telemetry = frameResult.telemetry,
                scene = scene,
                visible = prefs.showPerformanceHud,
                autoCameraDecision = autoCameraDecision,
                lowLightBoostActive = lowLightBoostActive
            )

            Spacer(Modifier.height(6.dp))
            DetectionLabelsLayer(detections = frameResult.detections)
        }

        // 4. Quick Controls Dock (Bottom on Portrait/Compact, Right Rail on Expanded/Wide)
        val controlsModifier = if (isWideLayout) {
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(240.dp)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(12.dp)
        } else {
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        }

        Column(
            modifier = controlsModifier
                .background(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.80f),
                    shape = RoundedCornerShape(18.dp)
                )
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.8f), RoundedCornerShape(18.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Mode selector strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DisplayMode.entries.forEach { mode ->
                    val selected = prefs.displayMode == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .clickable { viewModel.setDisplayMode(mode) }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .testTag("mode_pill_${mode.shortCode.lowercase()}")
                    ) {
                        Text(
                            text = mode.shortCode,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }

            // Zoom slider + Super-Res indicator
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "${"%.1f".format(manualSettings.zoomRatio)}x" +
                        if (manualSettings.zoomRatio >= 1.8f && prefs.superResOnZoom) " SR" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.width(56.dp)
                )
                Slider(
                    value = manualSettings.zoomRatio,
                    onValueChange = { viewModel.setZoom(it) },
                    valueRange = zoomRange.first..zoomRange.second.coerceAtLeast(zoomRange.first + 1f),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("zoom_slider")
                )
            }

            // Primary Action Row: Torch | Manual Cam | Night Shot Burst | Record Video
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { viewModel.toggleTorch() },
                    modifier = Modifier
                        .size(48.dp)
                        .background(
                            if (manualSettings.torchEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            CircleShape
                        )
                        .testTag("torch_button")
                ) {
                    Icon(
                        imageVector = if (manualSettings.torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = "Toggle Torch",
                        tint = if (manualSettings.torchEnabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    )
                }

                IconButton(
                    onClick = { showManualSheet = true },
                    modifier = Modifier
                        .size(48.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape)
                        .testTag("manual_controls_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "Manual Exposure & Focus",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                // Night Shot Burst Shutter
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable { viewModel.captureNightShot() }
                        .testTag("night_shot_shutter_button"),
                    contentAlignment = Alignment.Center
                ) {
                    if (recordingState.isBurstCapturing) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp
                            )
                            Text(
                                text = recordingState.burstProgressText ?: "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Camera,
                            contentDescription = "Capture Night Shot HDR+ Burst",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }

                // MediaCodec Enhanced Video Record
                IconButton(
                    onClick = { viewModel.toggleRecording() },
                    modifier = Modifier
                        .size(52.dp)
                        .background(
                            if (recordingState.isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.surfaceVariant,
                            CircleShape
                        )
                        .testTag("record_video_button")
                ) {
                    Icon(
                        imageVector = if (recordingState.isRecording) Icons.Filled.Stop else Icons.Filled.Videocam,
                        contentDescription = if (recordingState.isRecording) "Stop Video Recording" else "Start Enhanced Video Recording",
                        tint = if (recordingState.isRecording) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // 5. Proximity Pocket/Cover Blackout Guard
        if (frameResult.isPausedByProximity) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.96f))
                    .testTag("proximity_pause_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "PROXIMITY COVER DETECTED",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Camera & CV pipeline paused to save battery",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 6. Status Snackbar
        statusBanner?.let { msg ->
            Snackbar(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp),
                action = {
                    TextButton(onClick = { viewModel.clearStatusBanner() }) {
                        Text("OK")
                    }
                }
            ) {
                Text(msg)
            }
        }
    }

    if (showManualSheet) {
        ManualCameraControlsSheet(
            settings = manualSettings,
            scene = scene,
            exposureRange = exposureRange,
            onUpdate = { viewModel.updateManualSettings(it) },
            onDismiss = { showManualSheet = false },
            autoCameraControlEnabled = prefs.autoCameraControlEnabled,
            autoCameraProfile = prefs.autoCameraProfile,
            autoCameraDecision = autoCameraDecision,
            onToggleAutoCamera = { viewModel.setAutoCameraControlEnabled(it) },
            onSelectProfile = { viewModel.setAutoCameraProfile(it) }
        )
    }
}
