package com.noisefit.halo.controller.ui.health

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noisefit.halo.controller.ble.HaloBleService
import com.noisefit.halo.controller.ble.HaloUiState
import com.noisefit.halo.controller.data.health.FitnessRecordEntity
import com.noisefit.halo.controller.data.health.HealthSampleEntity
import com.noisefit.halo.controller.data.health.HealthSyncEngine
import com.noisefit.halo.controller.proto.SEFunctionId
import com.noisefit.halo.controller.proto.SEWearCommands
import kotlinx.coroutines.flow.MutableStateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SurfaceCard = Color(0xFFFFFBF2)
private val SurfaceSubtle = Color(0xFFFBF6E9)
private val BorderHairline = Color(0xFFE7DFCE)
private val TextPrimary = Color(0xFF1C1917)
private val TextMuted = Color(0xFF57534E)
private val EmeraldHealthy = Color(0xFF15803D)
private val AmberCaution = Color(0xFFB45309)
private val RedAlert = Color(0xFFB91C1C)
private val Accent = Color(0xFFB45309)

private fun fmtDate(sec: Long): String =
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(sec * 1000L))

private fun fmtMs(ms: Long): String =
    SimpleDateFormat("MMM d HH:mm", Locale.getDefault()).format(Date(ms))

@Composable
fun HealthScreen(service: HaloBleService?, state: HaloUiState) {
    val samplesFlow = remember(service) { service?.healthSync?.recentSamples ?: MutableStateFlow(emptyList()) }
    val recordsFlow = remember(service) { service?.healthSync?.recentRecords ?: MutableStateFlow(emptyList()) }
    val syncFlow = remember(service) { service?.healthSync?.syncState ?: MutableStateFlow(HealthSyncEngine.SyncState.IDLE) }
    val samples by samplesFlow.collectAsState(initial = emptyList())
    val records by recordsFlow.collectAsState(initial = emptyList())
    val syncState by syncFlow.collectAsState()

    var streaming by remember { mutableStateOf(false) }
    var rtHr by remember { mutableStateOf(false) }

    val latestSample = samples.firstOrNull()
    val latestDaily = records.firstOrNull { it.fnType == HealthSyncEngine.FN_DAILY }
    val latestSleep = records.firstOrNull { it.fnType == HealthSyncEngine.FN_SLEEP }
    val latestHr = records.firstOrNull { it.fnType == HealthSyncEngine.FN_CONT_HR || it.fnType == HealthSyncEngine.FN_OFFLINE_HR }
    val latestSpo2 = records.firstOrNull { it.fnType == HealthSyncEngine.FN_CONT_SPO2 || it.fnType == HealthSyncEngine.FN_OFFLINE_SPO2 }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            // ── Hero live card ──
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (state.connected) "Connected" else "Disconnected",
                            color = if (state.connected) EmeraldHealthy else RedAlert,
                            fontWeight = FontWeight.SemiBold, fontSize = 13.sp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            state.deviceName,
                            color = TextMuted, fontSize = 12.sp
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "Battery ${state.battery?.let { "$it%" } ?: "--"}",
                            color = if ((state.battery ?: 100) <= 20) RedAlert else TextPrimary,
                            fontSize = 13.sp, fontWeight = FontWeight.Medium
                        )
                    }
                    // Hero HR
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            "${state.heartRate ?: latestSample?.heartRate ?: "--"}",
                            color = TextPrimary, fontSize = 44.sp, fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.width(6.dp))
                        Column {
                            Text("BPM", color = TextMuted, fontSize = 11.sp)
                            Text(
                                coachLine(state, latestSample),
                                color = TextMuted, fontSize = 12.sp
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatPill("Steps", "${state.steps ?: latestDaily?.steps ?: "--"}")
                        StatPill("SpO2", "${state.spo2 ?: latestSpo2?.spo2Avg ?: "--"}%")
                        StatPill("Stress", "${state.stress ?: "--"}")
                        StatPill("Sleep", latestSleep?.sleepMinutes?.let { "${it}m" } ?: "--")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                service?.gattManager?.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.FIND_WEAR))
                            }
                        ) { Text("Find watch") }
                        OutlinedButton(
                            onClick = {
                                service?.gattManager?.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.GET_DEVICE_BATTERY_STATUS))
                            }
                        ) { Text("Battery") }
                        FilterChip(
                            selected = streaming,
                            onClick = {
                                streaming = !streaming
                                service?.gattManager?.sendApricotProtobuf(SEWearCommands.setBasicDataReport(streaming))
                            },
                            label = { Text("Live stream") }
                        )
                        FilterChip(
                            selected = rtHr,
                            onClick = {
                                rtHr = !rtHr
                                service?.gattManager?.sendApricotProtobuf(SEWearCommands.setRealtimeHr(rtHr))
                            },
                            label = { Text("RT-HR") }
                        )
                    }
                }
            }
        }

        item {
            Card(
                Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Offline sync", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Spacer(Modifier.weight(1f))
                        Text(
                            when (syncState) {
                                HealthSyncEngine.SyncState.LISTING -> "Listing…"
                                HealthSyncEngine.SyncState.FETCHING -> "Fetching…"
                                HealthSyncEngine.SyncState.DONE -> "Done"
                                HealthSyncEngine.SyncState.FAILED -> "Failed"
                                else -> "Idle"
                            },
                            color = TextMuted, fontSize = 12.sp
                        )
                    }
                    Text(
                        "Records are pulled from watch storage (112 → 113), saved locally, then confirmed (115) so the watch frees space. Runs automatically on connect and every 6 hours.",
                        color = TextMuted, fontSize = 12.sp, lineHeight = 17.sp
                    )
                    Button(
                        onClick = { service?.healthSync?.syncNow() },
                        enabled = state.connected,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Sync health now") }
                    if (!state.connected) {
                        Text("Connect the watch to sync.", color = AmberCaution, fontSize = 12.sp)
                    }
                }
            }
        }

        if (latestSample != null || samples.isNotEmpty()) {
            item {
                Card(
                    Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = SurfaceCard),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Heart rate — live samples", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        val hrPoints = samples.mapNotNull { s -> s.heartRate?.let { s.timestampMs to it } }.reversed()
                        if (hrPoints.size >= 2) {
                            Sparkline(hrPoints.map { it.second }, Accent, Modifier.fillMaxWidth().height(72.dp))
                            Text(
                                "Resting estimate ${hrPoints.map { it.second }.minOrNull()} – ${hrPoints.map { it.second }.maxOrNull()} bpm · ${hrPoints.size} samples (30-day retention)",
                                color = TextMuted, fontSize = 12.sp
                            )
                        } else {
                            Text("Turn on Live stream or RT-HR and wear the watch to collect samples.", color = TextMuted, fontSize = 12.sp)
                        }
                        if (latestDaily != null) {
                            Spacer(Modifier.height(4.dp))
                            Text("Today: ${latestDaily.steps ?: "--"} steps · ${latestDaily.calories ?: "--"} kcal", color = TextPrimary, fontSize = 13.sp)
                        }
                        if (latestSleep != null) {
                            Text(
                                "Last sleep: ${latestSleep.sleepMinutes ?: "--"} min (score ${latestSleep.sleepScore ?: "--"})",
                                color = TextPrimary, fontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }

        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("History", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
                Spacer(Modifier.weight(1f))
                Text("${records.size} stored", color = TextMuted, fontSize = 12.sp)
            }
        }

        if (records.isEmpty()) {
            item {
                Text(
                    "No synced records yet. Connect the watch and tap Sync health now — history appears here and survives restarts.",
                    color = TextMuted, fontSize = 13.sp, lineHeight = 19.sp
                )
            }
        } else {
            items(records) { rec ->
                RecordRow(rec)
            }
        }

        if (samples.isNotEmpty()) {
            item {
                Text("Recent live samples", color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
            }
            items(samples.take(20)) { s ->
                Text(
                    "${fmtMs(s.timestampMs)} · HR ${s.heartRate ?: "--"} · SpO2 ${s.spo2 ?: "--"}% · Steps ${s.steps ?: "--"} · Stress ${s.stress ?: "--"}",
                    color = TextMuted, fontSize = 12.sp
                )
            }
        }
    }
}

@Composable
private fun StatPill(label: String, value: String) {
    Box(
        Modifier.clip(RoundedCornerShape(10.dp)).background(SurfaceSubtle).padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Column {
            Text(label.uppercase(), color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
            Text(value, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun RecordRow(rec: FitnessRecordEntity) {
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = SurfaceCard),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row {
                Text(rec.fnName, color = TextPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                Text(fmtDate(rec.recordTimeSec), color = TextMuted, fontSize = 11.sp)
            }
            Text(rec.summary, color = TextMuted, fontSize = 12.sp, lineHeight = 17.sp)
        }
    }
}

@Composable
private fun Sparkline(values: List<Int>, color: Color, modifier: Modifier = Modifier) {
    val minV = values.minOrNull() ?: 0
    val maxV = values.maxOrNull() ?: 1
    val range = (maxV - minV).coerceAtLeast(1)
    Canvas(modifier = modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFFFBF6E9))) {
        if (values.size < 2) return@Canvas
        val w = size.width
        val h = size.height
        val stepX = w / (values.size - 1)
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = i * stepX
            val y = h - ((v - minV).toFloat() / range) * (h - 12f) - 6f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, color, style = Stroke(width = 3f))
        values.forEachIndexed { i, v ->
            val x = i * stepX
            val y = h - ((v - minV).toFloat() / range) * (h - 12f) - 6f
            drawCircle(color, radius = 4f, center = Offset(x, y))
        }
    }
}

private fun coachLine(state: HaloUiState, latest: HealthSampleEntity?): String {
    val hr = state.heartRate ?: latest?.heartRate ?: return "No live reading yet."
    return when {
        hr < 50 -> "Low — check sensor fit."
        hr in 50..100 -> "Resting range looks healthy."
        hr in 101..140 -> "Elevated — light activity."
        hr > 140 -> "High — intense effort or stress."
        else -> "—"
    }
}
