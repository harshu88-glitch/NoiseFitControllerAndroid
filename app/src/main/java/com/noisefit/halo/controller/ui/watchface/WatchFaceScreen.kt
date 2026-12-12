package com.noisefit.halo.controller.ui.watchface

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.noisefit.halo.controller.ble.HaloBleService
import com.noisefit.halo.controller.ble.HaloUiState
import com.noisefit.halo.controller.ble.watchface.TransferProgress
import com.noisefit.halo.controller.ble.watchface.TransferState
import com.noisefit.halo.controller.ble.watchface.WatchFaceTransferEngine
import com.noisefit.halo.controller.domain.watchface.*
import com.noisefit.halo.controller.proto.SEFunctionId
import com.noisefit.halo.controller.proto.SEWearCommands
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private val SurfaceCard = Color(0xFF121720)
private val BorderHairline = Color(0xFF242D3D)
private val TextPrimary = Color(0xFFF8FAFC)
private val TextMuted = Color(0xFF8B95A5)
private val EmeraldHealthy = Color(0xFF22C55E)
private val RedAlert = Color(0xFFEF4444)

private enum class WfSubScreen { MANAGER, EDITOR, UPLOAD }

@Composable
fun WatchFaceScreen(service: HaloBleService?, state: HaloUiState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var subScreen by remember { mutableStateOf(WfSubScreen.MANAGER) }
    var selectedUri by remember { mutableStateOf<Uri?>(null) }
    var settings by remember { mutableStateOf(WatchFaceEditorSettings()) }
    var encodedFace by remember { mutableStateOf<EncodedWatchFace?>(null) }
    var isRoundPreview by remember { mutableStateOf(true) }
    var targetSlot by remember { mutableStateOf("custom_photo_1") }
    var activateAfter by remember { mutableStateOf(true) }

    val engine = remember(service) {
        service?.gattManager?.let { WatchFaceTransferEngine(it, scope) }
    }
    val progressFlow = remember(engine) { engine?.progress ?: MutableStateFlow(TransferProgress()) }
    val progress by progressFlow.collectAsState()

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            selectedUri = uri
            subScreen = WfSubScreen.EDITOR
            scope.launch {
                encodedFace = WatchFaceImagePipeline.processUri(context, uri, settings)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        when (subScreen) {
            WfSubScreen.MANAGER -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceCard, RoundedCornerShape(20.dp))
                        .border(1.dp, BorderHairline, RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("WATCH FACE MANAGER", color = TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldHealthy, contentColor = Color.Black)
                        ) { Text("Create from Photo", fontWeight = FontWeight.Bold) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.GET_WATCH_FACE_LIST)) },
                            modifier = Modifier.weight(1f)
                        ) { Text("List Faces (80)") }
                        OutlinedButton(
                            onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.REQUEST_DEVICE_WATCH_FACE_CONFIG)) },
                            modifier = Modifier.weight(1f)
                        ) { Text("Get Config (85)") }
                    }

                    Text("CALIBRATION PATTERNS (T1-T5)", color = TextMuted, fontSize = 11.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("T1", "T2", "T3", "T4", "T5").forEach { cal ->
                            OutlinedButton(
                                onClick = {
                                    encodedFace = WatchFaceImagePipeline.generateCalibration(cal)
                                    subScreen = WfSubScreen.UPLOAD
                                },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text(cal, fontSize = 12.sp) }
                        }
                    }

                    state.watchFaces.forEach { (id, active) ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("$id ${if (active == 1) "(Active)" else ""}", color = TextPrimary, fontSize = 13.sp)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedButton(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setWatchFace(id)) }) { Text("Set") }
                                OutlinedButton(
                                    onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.deleteWatchFace(id)) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = RedAlert)
                                ) { Text("Del") }
                            }
                        }
                    }
                }
            }

            WfSubScreen.EDITOR -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceCard, RoundedCornerShape(20.dp))
                        .border(1.dp, BorderHairline, RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("PHOTO WATCH FACE EDITOR", color = TextMuted, fontSize = 11.sp)
                    encodedFace?.let { face ->
                        val bmp = remember(face) {
                            Bitmap.createBitmap(face.previewArgb, 480, 480, Bitmap.Config.ARGB_8888)
                        }
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "RGB565 Watch Preview",
                            modifier = Modifier
                                .size(200.dp)
                                .clip(if (isRoundPreview) CircleShape else RoundedCornerShape(16.dp))
                                .border(2.dp, BorderHairline, if (isRoundPreview) CircleShape else RoundedCornerShape(16.dp))
                        )
                    }
                    Text("480 x 480, RGB565, 450 KB", color = TextMuted, fontSize = 12.sp)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = isRoundPreview, onClick = { isRoundPreview = !isRoundPreview }, label = { Text("Round Mask") })
                        FilterChip(
                            selected = settings.grayscale,
                            onClick = {
                                settings = settings.copy(grayscale = !settings.grayscale)
                                selectedUri?.let { uri -> scope.launch { encodedFace = WatchFaceImagePipeline.processUri(context, uri, settings) } }
                            },
                            label = { Text("Grayscale") }
                        )
                        OutlinedButton(onClick = {
                            settings = settings.copy(rotationDegrees = (settings.rotationDegrees + 90f) % 360f)
                            selectedUri?.let { uri -> scope.launch { encodedFace = WatchFaceImagePipeline.processUri(context, uri, settings) } }
                        }) { Text("Rotate 90°") }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { subScreen = WfSubScreen.MANAGER }, modifier = Modifier.weight(1f)) { Text("Back") }
                        Button(
                            onClick = { subScreen = WfSubScreen.UPLOAD },
                            modifier = Modifier.weight(1f),
                            enabled = encodedFace != null,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldHealthy, contentColor = Color.Black)
                        ) { Text("Continue", fontWeight = FontWeight.Bold) }
                    }
                }
            }

            WfSubScreen.UPLOAD -> {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceCard, RoundedCornerShape(20.dp))
                        .border(1.dp, BorderHairline, RoundedCornerShape(20.dp))
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("UPLOAD TO WATCH (16186f04)", color = TextMuted, fontSize = 11.sp)
                    Text(
                        "Keep the watch within 1 metre and the screen on. Do not open the NoiseFit app during upload.",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                    OutlinedTextField(
                        value = targetSlot,
                        onValueChange = { targetSlot = it },
                        label = { Text("Target Slot ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Text("Activate after upload", color = TextPrimary, fontSize = 13.sp)
                        Switch(checked = activateAfter, onCheckedChange = { activateAfter = it })
                    }

                    LinearProgressIndicator(
                        progress = { progress.percent / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(progress.message, color = TextPrimary, fontSize = 13.sp)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = {
                                engine?.cancel()
                                subScreen = WfSubScreen.MANAGER
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (progress.state == TransferState.STREAMING) "Cancel" else "Back") }

                        Button(
                            onClick = {
                                encodedFace?.let { engine?.startUpload(it, targetSlot, activateAfter) }
                            },
                            modifier = Modifier.weight(1f),
                            enabled = encodedFace != null && progress.state != TransferState.STREAMING,
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldHealthy, contentColor = Color.Black)
                        ) { Text("Start Upload", fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}
