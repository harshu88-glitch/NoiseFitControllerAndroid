package com.noisefit.halo.controller.ui.chant

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noisefit.halo.controller.ble.ChantUiState
import com.noisefit.halo.controller.ble.HaloBleService
import com.noisefit.halo.controller.ui.theme.Paper
import com.noisefit.halo.controller.ui.theme.PaperSectionTitle
import com.noisefit.halo.controller.ui.theme.PaperSheet
import kotlinx.coroutines.flow.MutableStateFlow
import com.noisefit.halo.controller.ui.theme.PaperSwitchRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun fmtCountdown(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}

private fun fmtTime(ms: Long): String =
    if (ms == 0L) "—" else SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(ms))

@Composable
fun ChantCard(service: HaloBleService?, connected: Boolean) {
    val chantFlow = remember(service) { service?.chantState ?: MutableStateFlow(ChantUiState()) }
    val chant by chantFlow.collectAsState()
    var enabled by remember(service) { mutableStateOf(service?.prefs?.chantReminderEnabled ?: false) }
    // Keep local toggle in sync when the service state changes (notification toggle etc.).
    LaunchedEffect(chant.enabled) { enabled = chant.enabled }

    PaperSheet(Modifier.fillMaxWidth()) {
        PaperSectionTitle("Chant reminder", "Every 5 minutes")
        PaperSwitchRow(
            title = "Buzz my watch every 5 min",
            subtitle = if (connected) "A gentle vibration to pause and chant (1 time)."
                       else "Connect the watch first — buzzes need BLE.",
            checked = enabled,
            onCheckedChange = { on ->
                enabled = on
                service?.setChantEnabled(on)
            }
        )

        Spacer(Modifier.height(12.dp))
        if (chant.enabled) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Next buzz in", style = MaterialTheme.typography.labelSmall)
                    Text(
                        fmtCountdown(chant.nextBuzzInMs),
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                        fontSize = 30.sp, color = Paper.Ink
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Buzzes sent", style = MaterialTheme.typography.labelSmall)
                    Text(
                        "${chant.buzzCount}",
                        fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                        fontSize = 30.sp, color = Paper.Ink
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Last buzz ${fmtTime(chant.lastBuzzMs)}" +
                    if (chant.skippedOffline > 0) " · ${chant.skippedOffline} skipped (watch away)" else "",
                style = MaterialTheme.typography.bodySmall
            )
            LinearProgressIndicator(
                progress = {
                    val remain = chant.nextBuzzInMs.toFloat() / HaloBleService.CHANT_INTERVAL_MS.toFloat()
                    (1f - remain).coerceIn(0f, 1f)
                },
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                color = Paper.Accent,
                trackColor = Paper.RuledLine
            )
        } else {
            Text(
                "Off. Turn it on and the watch will buzz once every five minutes as a quiet nudge to chant. " +
                    "It keeps running in the background while the service is alive.",
                style = MaterialTheme.typography.bodyMedium
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { service?.buzzChantNow() },
                enabled = connected,
                shape = RoundedCornerShape(8.dp)
            ) { Text("Buzz now") }
            if (!connected && chant.enabled) {
                Text(
                    "Watch offline — next buzz will be skipped.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }
        }
    }
}
