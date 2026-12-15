package com.example.ui.viewfinder

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import com.example.camera.ManualCameraSettings
import com.example.domain.model.AutoCameraProfile
import com.example.domain.model.DetectionBox
import com.example.domain.model.DetectionCategory
import com.example.domain.model.PipelineTelemetry
import com.example.domain.model.SceneContext
import com.example.domain.model.ThermalState
import com.example.domain.usecase.AutoCameraControlDecision
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import com.example.ui.theme.StatusYellow
import kotlin.math.roundToInt

@Composable
fun TacticalHudCanvasOverlay(
    detections: List<DetectionBox>,
    scene: SceneContext,
    showReticle: Boolean,
    modifier: Modifier = Modifier
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val warnColor = MaterialTheme.colorScheme.tertiary
    val errorColor = MaterialTheme.colorScheme.error

    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        if (showReticle) {
            val cx = w / 2f
            val cy = h / 2f
            // Horizon roll level indicator
            rotate(degrees = -scene.rollDeg.coerceIn(-45f, 45f), pivot = Offset(cx, cy)) {
                val gap = 26.dp.toPx()
                val wing = 44.dp.toPx()
                drawLine(
                    color = primaryColor.copy(alpha = 0.55f),
                    start = Offset(cx - gap - wing, cy),
                    end = Offset(cx - gap, cy),
                    strokeWidth = 2.dp.toPx()
                )
                drawLine(
                    color = primaryColor.copy(alpha = 0.55f),
                    start = Offset(cx + gap, cy),
                    end = Offset(cx + gap + wing, cy),
                    strokeWidth = 2.dp.toPx()
                )
            }
            // Center precision crosshair
            drawCircle(
                color = primaryColor.copy(alpha = 0.40f),
                radius = 18.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 1.2.dp.toPx())
            )
            drawCircle(
                color = primaryColor.copy(alpha = 0.85f),
                radius = 2.5.dp.toPx(),
                center = Offset(cx, cy)
            )
        }

        // Object detection bounding boxes
        detections.forEach { box ->
            val boxColor = when (box.category) {
                DetectionCategory.PERSON -> primaryColor
                DetectionCategory.ANIMAL -> warnColor
                DetectionCategory.VEHICLE -> secondaryColor
                DetectionCategory.ROAD_OBJECT -> errorColor
            }
            val left = box.leftNorm * w
            val top = box.topNorm * h
            val boxW = (box.rightNorm - box.leftNorm) * w
            val boxH = (box.bottomNorm - box.topNorm) * h

            drawRect(
                color = boxColor.copy(alpha = 0.85f),
                topLeft = Offset(left, top),
                size = Size(boxW, boxH),
                style = Stroke(width = 2.dp.toPx())
            )
            // Corner brackets accent
            val corner = 10.dp.toPx().coerceAtMost(minOf(boxW, boxH) / 3f)
            drawLine(boxColor, Offset(left, top), Offset(left + corner, top), strokeWidth = 3.dp.toPx())
            drawLine(boxColor, Offset(left, top), Offset(left, top + corner), strokeWidth = 3.dp.toPx())
        }
    }
}

@Composable
fun DetectionLabelsLayer(
    detections: List<DetectionBox>,
    modifier: Modifier = Modifier
) {
    if (detections.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        detections.take(4).forEach { box ->
            Box(
                modifier = Modifier
                    .background(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.82f),
                        shape = RoundedCornerShape(6.dp)
                    )
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = box.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun PerformanceHudCard(
    telemetry: PipelineTelemetry,
    scene: SceneContext,
    visible: Boolean,
    autoCameraDecision: AutoCameraControlDecision? = null,
    lowLightBoostActive: Boolean = false,
    modifier: Modifier = Modifier
) {
    AnimatedVisibility(visible = visible, modifier = modifier) {
        val thermalColor = when (scene.thermalState) {
            ThermalState.NOMINAL, ThermalState.LIGHT -> StatusGreen
            ThermalState.MODERATE -> StatusYellow
            ThermalState.SEVERE, ThermalState.CRITICAL -> StatusRed
        }
        Column(
            modifier = Modifier
                .testTag("performance_hud_card")
                .background(
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(10.dp)
                )
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.75f),
                    shape = RoundedCornerShape(10.dp)
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${telemetry.fps.roundToInt()} FPS",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "${"%.1f".format(telemetry.totalFrameMs)} ms",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = telemetry.activeDelegate,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            Text(
                text = "STRAT ${telemetry.activeStrategy.shortCode} · TIER ${telemetry.activeQualityTier.name.take(4)}" +
                    if (telemetry.isAdaptiveDowngraded) " (ADAPT)" else "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "ALN ${"%.1f".format(telemetry.alignmentMs)} · ENH ${"%.1f".format(telemetry.enhancementMs)} · DET ${"%.1f".format(telemetry.detectionMs)} ms",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (autoCameraDecision != null && autoCameraDecision.active) {
                Text(
                    text = "CAM ${autoCameraDecision.summaryBadge}${if (lowLightBoostActive) " · LLB" else ""}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "${autoCameraDecision.phase.label} · NR:${autoCameraDecision.noiseReductionMode.name} · LUMA:${(telemetry.meanFrameLuma * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "THRM ${scene.thermalState.label} (${"%.1f".format(scene.batteryTempC)}°C)",
                    style = MaterialTheme.typography.labelSmall,
                    color = thermalColor
                )
                Text(
                    text = "SENS ${scene.activeSensorCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = "LUX ${"%.2f".format(scene.lux)} · ${scene.motionState.label}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "${scene.solarLunar.moonPhaseName} (${scene.solarLunar.moonIlluminationPercent}%) · ${scene.solarLunar.twilightPhase.label}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            scene.ambientNoiseDb?.let { db ->
                Text(
                    text = "MIC ${db.roundToInt()} dB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
    }
}

@Composable
fun CameraPermissionRationaleCard(
    onRequestPermission: () -> Unit,
    onOpenCapabilities: () -> Unit,
    onOpenDayDashboard: () -> Unit = {},
    onOpenAutoVisionDashboard: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.large)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Camera Access Required",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = "NightSight processes raw YUV frames, multi-frame alignment, and YOLO26 road detection 100% on-device. No photos, videos, or sensor telemetry ever leave your phone.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.PrivacyTip,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Zero analytics · Zero cloud upload",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("grant_camera_button")
                ) {
                    Text("Enable Optical Vision")
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = onOpenAutoVisionDashboard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_auto_vision_from_rationale")
                ) {
                    Text("Auto Day/Night & YOLO26 Hub")
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = onOpenDayDashboard,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_day_dashboard_from_rationale")
                ) {
                    Text("Open Day Vision Dashboard")
                }
                androidx.compose.material3.OutlinedButton(
                    onClick = onOpenCapabilities,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_diagnostics_from_rationale")
                ) {
                    Text("Inspect Device Sensors First")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManualCameraControlsSheet(
    settings: ManualCameraSettings,
    scene: SceneContext,
    exposureRange: android.util.Range<Int>,
    onUpdate: ((ManualCameraSettings) -> ManualCameraSettings) -> Unit,
    onDismiss: () -> Unit,
    autoCameraControlEnabled: Boolean = true,
    autoCameraProfile: AutoCameraProfile = AutoCameraProfile.AUTO_DEVICE,
    autoCameraDecision: AutoCameraControlDecision? = null,
    onToggleAutoCamera: (Boolean) -> Unit = {},
    onSelectProfile: (AutoCameraProfile) -> Unit = {}
) {
    val maxIso = scene.selectedCamera?.maxIso ?: 3200
    val minIso = scene.selectedCamera?.minIso ?: 100

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Camera2 Optical & Detection Controls",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )

            // Automatic Detection-Optimized Camera Control (Vivo X70 Pro IMX766V Gimbal + Generic)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Auto Detection Camera Control", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "Closed-loop ISO, Gimbal OIS, anti-blur shutter & edge tuning",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = autoCameraControlEnabled && !settings.manualExposureEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled && settings.manualExposureEnabled) {
                                onUpdate { it.copy(manualExposureEnabled = false) }
                            }
                            onToggleAutoCamera(enabled)
                        },
                        modifier = Modifier.testTag("auto_camera_control_switch")
                    )
                }

                if (autoCameraControlEnabled) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AutoCameraProfile.entries.forEach { profile ->
                            val selected = autoCameraProfile == profile
                            Box(
                                modifier = Modifier
                                    .background(
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { onSelectProfile(profile) }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                    .testTag("profile_pill_${profile.shortCode.lowercase()}")
                            ) {
                                Text(
                                    text = profile.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    autoCameraDecision?.let { dec ->
                        Text(
                            text = dec.reason,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Manual ISO & Shutter", style = MaterialTheme.typography.bodyLarge)
                    Text("Overrides Auto Control for manual long exposure", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.manualExposureEnabled,
                    onCheckedChange = { enabled -> onUpdate { it.copy(manualExposureEnabled = enabled) } },
                    modifier = Modifier.testTag("manual_exposure_switch")
                )
            }

            if (!settings.manualExposureEnabled) {
                Text(
                    text = "EV Compensation: ${settings.exposureCompensationIndex}",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = settings.exposureCompensationIndex.toFloat(),
                    onValueChange = { v -> onUpdate { it.copy(exposureCompensationIndex = v.roundToInt()) } },
                    valueRange = exposureRange.lower.toFloat()..exposureRange.upper.toFloat().coerceAtLeast(1f),
                    modifier = Modifier.testTag("ev_slider")
                )
            } else {
                Text(
                    text = "ISO Sensitivity: ${settings.iso}",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = settings.iso.toFloat(),
                    onValueChange = { v -> onUpdate { it.copy(iso = v.roundToInt()) } },
                    valueRange = minIso.toFloat()..maxIso.toFloat().coerceAtLeast(minIso + 100f),
                    modifier = Modifier.testTag("iso_slider")
                )

                val shutterMs = settings.exposureTimeNs / 1_000_000f
                Text(
                    text = "Shutter Time: ${"%.1f".format(shutterMs)} ms",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = shutterMs.coerceIn(1f, 250f),
                    onValueChange = { ms -> onUpdate { it.copy(exposureTimeNs = (ms * 1_000_000L).toLong()) } },
                    valueRange = 1f..250f,
                    modifier = Modifier.testTag("shutter_slider")
                )
            }

            val isManualFocus = settings.focusDistanceDiopters != null
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Manual Infinity / Focus Lock", style = MaterialTheme.typography.bodyLarge)
                Switch(
                    checked = isManualFocus,
                    onCheckedChange = { checked ->
                        onUpdate { it.copy(focusDistanceDiopters = if (checked) 0.0f else null) }
                    },
                    modifier = Modifier.testTag("manual_focus_switch")
                )
            }
            if (isManualFocus) {
                val dist = settings.focusDistanceDiopters
                Text(
                    text = if (dist < 0.1f) "Focus: Infinity (0.0 D)" else "Focus: ${"%.2f".format(dist)} Diopters",
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = dist,
                    onValueChange = { d -> onUpdate { it.copy(focusDistanceDiopters = d) } },
                    valueRange = 0f..10f,
                    modifier = Modifier.testTag("focus_slider")
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
