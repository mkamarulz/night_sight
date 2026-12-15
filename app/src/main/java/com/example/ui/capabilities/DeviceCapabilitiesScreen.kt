package com.example.ui.capabilities

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.CameraDescriptor
import com.example.domain.model.HardwareFeatureDescriptor
import com.example.domain.model.SensorDescriptor
import com.example.domain.model.SensorStatus
import com.example.domain.model.StageBenchmarkEntry
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusRed
import com.example.ui.theme.StatusYellow
import com.example.ui.viewmodel.NightSightViewModel

private enum class CapabilitiesTab(val label: String) {
    SENSORS("Sensors"),
    CAMERAS("Cameras"),
    FEATURES("Hardware"),
    BENCHMARK("Benchmarks")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeviceCapabilitiesScreen(
    viewModel: NightSightViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val report by viewModel.capabilitiesReport.collectAsStateWithLifecycle()
    val scene by viewModel.sceneContext.collectAsStateWithLifecycle()
    val benchmarks by viewModel.benchmarkResults.collectAsStateWithLifecycle()
    val isBenchmarking by viewModel.isBenchmarkRunning.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableStateOf(CapabilitiesTab.SENSORS) }

    fun shareText(title: String, mime: String, content: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, content)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text("Device Capabilities", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("capabilities_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { viewModel.rescanCapabilities() }, modifier = Modifier.testTag("rescan_sensors_button")) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Rescan Hardware")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        }
    ) { innerPadding ->
        val currentReport = report
        if (currentReport == null) {
            Box(Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Spacer(Modifier.height(4.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "${currentReport.deviceManufacturer} ${currentReport.deviceModel} · API ${currentReport.androidSdkInt}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Best Low-Light Camera: ID ${currentReport.recommendedCameraId ?: "None"} · Active Plugins: ${scene.pluginOutputs.size}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            StatusCountPill("GREEN ${currentReport.greenCount}", StatusGreen)
                            StatusCountPill("FALLBACK ${currentReport.yellowCount}", StatusYellow)
                            StatusCountPill("MISSING ${currentReport.redCount}", StatusRed)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    shareText("NightSight Report (JSON)", "application/json", viewModel.exportReportJson())
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("export_json_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Export JSON")
                            }
                            OutlinedButton(
                                onClick = {
                                    shareText("NightSight Report (Markdown)", "text/markdown", viewModel.exportReportMarkdown())
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("export_markdown_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Export MD")
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CapabilitiesTab.entries.forEach { tab ->
                        FilterChip(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
                            label = { Text(tab.label) },
                            modifier = Modifier.testTag("cap_tab_${tab.name.lowercase()}")
                        )
                    }
                }
            }

            if (scene.pluginOutputs.isNotEmpty() && selectedTab == CapabilitiesTab.SENSORS) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Active SensorFusion Plugins", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            scene.pluginOutputs.forEach { (k, v) ->
                                Text("$k: $v", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }

            when (selectedTab) {
                CapabilitiesTab.SENSORS -> {
                    items(currentReport.sensors) { sensor ->
                        SensorDiagnosticCard(sensor)
                    }
                }
                CapabilitiesTab.CAMERAS -> {
                    items(currentReport.cameras) { cam ->
                        CameraDiagnosticCard(cam, isRecommended = cam.cameraId == currentReport.recommendedCameraId)
                    }
                }
                CapabilitiesTab.FEATURES -> {
                    items(currentReport.hardwareFeatures) { feat ->
                        FeatureDiagnosticCard(feat)
                    }
                }
                CapabilitiesTab.BENCHMARK -> {
                    item {
                        Button(
                            onClick = { viewModel.runStageBenchmark() },
                            enabled = !isBenchmarking,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("run_benchmark_button")
                        ) {
                            Icon(Icons.Filled.Speed, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (isBenchmarking) "Running On-Device Benchmark…" else "Run CV Stage Latency Benchmark")
                        }
                    }
                    items(benchmarks) { entry ->
                        BenchmarkEntryCard(entry)
                    }
                }
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun StatusCountPill(label: String, color: androidx.compose.ui.graphics.Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .background(color.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun StatusBadge(status: SensorStatus) {
    val color = when (status) {
        SensorStatus.GREEN -> StatusGreen
        SensorStatus.YELLOW -> StatusYellow
        SensorStatus.RED -> StatusRed
    }
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(color)
    )
}

@Composable
private fun SensorDiagnosticCard(sensor: SensorDescriptor) {
    var expanded by remember { mutableStateOf(false) }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded }
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusBadge(sensor.status)
                Text(sensor.name, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(sensor.vendor, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(sensor.roleInNightSight, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            if (expanded) {
                Text(
                    text = "Type: ${sensor.stringType} (#${sensor.type}) · v${sensor.version}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Range: ${sensor.maxRange} · Res: ${sensor.resolution} · Power: ${sensor.powerMa} mA",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Delay: ${sensor.minDelayUs}–${sensor.maxDelayUs} µs · FIFO: ${sensor.fifoReservedEventCount}/${sensor.fifoMaxEventCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "WakeUp: ${sensor.isWakeUpSensor} · Dynamic: ${sensor.isDynamicSensor}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CameraDiagnosticCard(cam: CameraDescriptor, isRecommended: Boolean) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (isRecommended) 1.5.dp else 1.dp,
                color = if (isRecommended) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                shape = MaterialTheme.shapes.medium
            )
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusBadge(cam.status)
                Text(
                    text = "Camera ${cam.cameraId} (${cam.lensFacing})" + if (isRecommended) " · PRIMARY" else "",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text("Score ${cam.lowLightScore}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                text = "HW: ${cam.hardwareLevel} · Sensor: ${cam.sensorSizeMm} · f/${cam.apertures.joinToString("/")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "ISO: ${cam.isoRange} · Exp: ${cam.exposureRangeMs} · Focal: ${cam.focalLengthsMm.joinToString("/")} mm",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "RAW: ${cam.supportsRaw} · OIS: ${cam.supportsOis} · EIS: ${cam.supportsEis} · Depth: ${cam.supportsDepth} · IR/Mono: ${cam.supportsIrOrMonochrome}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            if (cam.isLogicalMultiCamera) {
                Text(
                    text = "Logical Multi-Cam Physical IDs: ${cam.physicalCameraIds.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FeatureDiagnosticCard(feat: HardwareFeatureDescriptor) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatusBadge(feat.status)
            Column(Modifier.weight(1f)) {
                Text(feat.displayName, style = MaterialTheme.typography.titleMedium)
                Text(feat.fallbackBehavior, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                text = if (feat.available) "YES" else "FALLBACK",
                style = MaterialTheme.typography.labelSmall,
                color = if (feat.available) StatusGreen else StatusYellow
            )
        }
    }
}

@Composable
private fun BenchmarkEntryCard(entry: StageBenchmarkEntry) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(entry.stageName, style = MaterialTheme.typography.titleMedium)
                Text("${entry.avgMs} ms", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            }
            Text(
                text = "Backend: ${entry.backend} · ${entry.resolution} · min ${entry.minMs} ms / max ${entry.maxMs} ms",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
