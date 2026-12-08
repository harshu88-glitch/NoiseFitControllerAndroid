package com.noisefit.halo.controller.ui.tally

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noisefit.halo.controller.domain.tally.ConnectionState
import com.noisefit.halo.controller.domain.tally.InputMode

private val SurfaceCard = Color(0xFF121720)
private val BorderHairline = Color(0xFF242D3D)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF8B95A5)
private val EmeraldHealthy = Color(0xFF22C55E)
private val AmberCaution = Color(0xFFF59E0B)
private val RedAlert = Color(0xFFEF4444)

@Composable
fun TallyScreen(viewModel: TallyViewModel) {
    val state by viewModel.state.collectAsState()
    var targetInput by remember(state.target) { mutableStateOf(state.target.toString()) }
    var labelInput by remember(state.label) { mutableStateOf(state.label) }

    val animatedProgress by animateFloatAsState(
        targetValue = state.progress,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "tallyArc"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (state.connection != ConnectionState.CONNECTED) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(RedAlert.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                    .border(1.dp, RedAlert.copy(alpha = 0.5f), RoundedCornerShape(14.dp))
                    .padding(12.dp)
            ) {
                Text(
                    text = "Watch disconnected. Taps made while BLE is disconnected are not stored on the watch and will be lost.",
                    color = RedAlert,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Hero Ring Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceCard, RoundedCornerShape(20.dp))
                .border(1.dp, BorderHairline, RoundedCornerShape(20.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = state.label.uppercase(),
                color = TextMuted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.2.sp
            )

            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(180.dp)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val stroke = Stroke(width = 14.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(
                        color = BorderHairline,
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke
                    )
                    drawArc(
                        color = if (state.isPaused) AmberCaution else EmeraldHealthy,
                        startAngle = -90f,
                        sweepAngle = 360f * animatedProgress,
                        useCenter = false,
                        style = stroke
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${state.count}",
                        style = TextStyle(
                            color = TextPrimary,
                            fontSize = 48.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        )
                    )
                    Text(
                        text = if (state.target > 0) "of ${state.target}" else "free count",
                        color = TextMuted,
                        fontSize = 13.sp
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                StatChip("ROUNDS", "${state.rounds}")
                StatChip("REMAINING", "${state.remaining}")
                StatChip("TOTAL", "${state.totalTaps}")
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.decrement() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("-1") }

                Button(
                    onClick = { viewModel.increment() },
                    modifier = Modifier.weight(1.4f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldHealthy, contentColor = Color.Black)
                ) { Text("+1 Count", fontWeight = FontWeight.Bold) }

                OutlinedButton(
                    onClick = { viewModel.togglePause() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) { Text(if (state.isPaused) "Resume" else "Pause") }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { viewModel.pushToWatch() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp)
                ) { Text("Sync Watch") }

                OutlinedButton(
                    onClick = { viewModel.reset() },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = RedAlert)
                ) { Text("Reset") }
            }
        }

        // Input Mode & Config Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceCard, RoundedCornerShape(20.dp))
                .border(1.dp, BorderHairline, RoundedCornerShape(20.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("WRIST INPUT MODE", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = state.inputMode == InputMode.MUSIC,
                    onClick = { viewModel.setInputMode(InputMode.MUSIC) },
                    label = { Text("Music Screen (193)") }
                )
                FilterChip(
                    selected = state.inputMode == InputMode.SHUTTER,
                    onClick = { viewModel.setInputMode(InputMode.SHUTTER) },
                    label = { Text("Shutter Tap (163)") }
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = labelInput,
                    onValueChange = {
                        labelInput = it
                        viewModel.setLabel(it)
                    },
                    label = { Text("Label") },
                    modifier = Modifier.weight(1.2f),
                    singleLine = true
                )
                OutlinedTextField(
                    value = targetInput,
                    onValueChange = {
                        targetInput = it
                        it.toIntOrNull()?.let { n -> viewModel.setTarget(n) }
                    },
                    label = { Text("Target") },
                    modifier = Modifier.weight(0.8f),
                    singleLine = true
                )
            }
        }
    }
}

@Composable
private fun StatChip(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
        Text(
            value,
            style = TextStyle(color = TextPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum")
        )
    }
}
