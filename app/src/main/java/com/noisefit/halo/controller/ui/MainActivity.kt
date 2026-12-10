package com.noisefit.halo.controller.ui

import android.Manifest
import android.content.*
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.noisefit.halo.controller.ble.HaloBleService
import com.noisefit.halo.controller.ble.HaloKeepAlive
import com.noisefit.halo.controller.ble.HaloUiState
import com.noisefit.halo.controller.proto.SEFunctionId
import com.noisefit.halo.controller.proto.SEWearCodec
import com.noisefit.halo.controller.proto.SEWearCommands
import com.noisefit.halo.controller.ui.health.HealthScreen
import com.noisefit.halo.controller.ui.tally.TallyScreen
import com.noisefit.halo.controller.ui.tally.TallyViewModel
import com.noisefit.halo.controller.ui.watchface.WatchFaceScreen

class MainActivity : ComponentActivity() {

    private var serviceState by mutableStateOf<HaloBleService?>(null)
    private var bound = false

    private val conn = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            serviceState = (binder as HaloBleService.LocalBinder).getService()
            bound = true
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            serviceState = null
            bound = false
        }
    }

    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestBlePermissions()
        maybeRequestBatteryWhitelist()

        val svcIntent = Intent(this, HaloBleService::class.java)
        ContextCompat.startForegroundService(this, svcIntent)
        bindService(svcIntent, conn, Context.BIND_AUTO_CREATE)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF38BDF8), background = Color(0xFF0F172A), surface = Color(0xFF1E293B))) {
                HaloAppScreen(
                    service = serviceState,
                    onOpenNotifSettings = { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                )
            }
        }
    }

    private fun requestBlePermissions() {
        val perms = buildList {
            if (Build.VERSION.SDK_INT >= 31) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permLauncher.launch(perms.toTypedArray())
    }

    /** XOS kills non-whitelisted background services; ask once, then rely on keepalive alarms. */
    private fun maybeRequestBatteryWhitelist() {
        if (HaloKeepAlive.isBatteryWhitelisted(this)) return
        val prefs = com.noisefit.halo.controller.data.HaloPreferences(this)
        if (prefs.batteryWhitelistRequested) return
        prefs.batteryWhitelistRequested = true
        try {
            startActivity(HaloKeepAlive.batteryWhitelistIntent(this))
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        if (bound) unbindService(conn)
        super.onDestroy()
    }
}

@Composable
fun HaloAppScreen(service: HaloBleService?, onOpenNotifSettings: () -> Unit) {
    val state by (service?.gattManager?.state?.collectAsState() ?: remember { mutableStateOf(HaloUiState()) })
    var selectedTab by remember { mutableIntStateOf(0) }
    var macInput by remember(service) { mutableStateOf(service?.prefs?.savedMac ?: "F5:FF:FF:21:80:D9") }

    Scaffold(
        topBar = {
            Column(Modifier.fillMaxWidth().background(Color(0xFF1E293B)).padding(12.dp)) {
                Text("NoiseFit Halo Controller", color = Color(0xFF38BDF8), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = macInput, onValueChange = { macInput = it },
                        label = { Text("Watch MAC") }, modifier = Modifier.weight(1f), singleLine = true
                    )
                    Button(onClick = {
                        if (state.connected) {
                            service?.prefs?.autoConnectEnabled = false
                            service?.gattManager?.disconnect()
                        } else {
                            service?.prefs?.savedMac = macInput
                            service?.prefs?.autoConnectEnabled = true
                            service?.gattManager?.connect(macInput.trim(), autoConnect = true)
                        }
                    }) { Text(if (state.connected) "Disconnect" else "Connect") }
                }
            }
        },
        bottomBar = {
            NavigationBar {
                listOf("Health", "Tally", "Settings", "Faces/Wx", "Console").forEachIndexed { idx, title ->
                    NavigationBarItem(selected = selectedTab == idx, onClick = { selectedTab = idx }, label = { Text(title, fontSize = 11.sp) }, icon = {})
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().padding(12.dp)) {
            when (selectedTab) {
                0 -> HealthScreen(service, state)
                1 -> TallyScreen(remember(service) { TallyViewModel(service) })
                2 -> SettingsTab(service, onOpenNotifSettings)
                3 -> WatchFaceScreen(service, state)
                4 -> ConsoleTab(service, state)
            }
        }
    }
}

@Composable
fun HealthTab(service: HaloBleService?, state: HaloUiState) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Battery: ${state.battery ?: "--"}% | HR: ${state.heartRate ?: "--"} | SpO2: ${state.spo2 ?: "--"}% | Steps: ${state.steps ?: "--"}", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.FIND_WEAR)) }) { Text("🔔 Find") }
                        Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.GET_DEVICE_BATTERY_STATUS)) }) { Text("🔋 Battery") }
                        Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setBasicDataReport(true)) }) { Text("📡 Stream") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.GET_FITNESS_TYPE_ID_LIST)) }) { Text("🔄 Sync Health") }
                        Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setRealtimeHr(true)) }) { Text("❤️ RT-HR") }
                    }
                }
            }
        }
        items(state.fitnessSummaries) { line ->
            Text(line, color = Color(0xFF4ADE80), fontSize = 13.sp)
        }
    }
}

@Composable
fun TallyTab(service: HaloBleService?) {
    var count by remember { mutableIntStateOf(service?.prefs?.tallyCount ?: 0) }
    var target by remember { mutableStateOf((service?.prefs?.tallyTarget ?: 108).toString()) }
    var musicMode by remember { mutableStateOf(service?.prefs?.tallyMusicMode ?: false) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Count: $count (Rounds: ${service?.prefs?.tallyRounds ?: 0})", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Color(0xFF38BDF8))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { service?.stepTally(-1); count = service?.prefs?.tallyCount ?: 0 }) { Text("-1") }
            Button(onClick = { service?.stepTally(1); count = service?.prefs?.tallyCount ?: 0 }) { Text("+1") }
            Button(onClick = { service?.resetTally(); count = 0 }) { Text("Reset") }
        }
        OutlinedTextField(value = target, onValueChange = {
            target = it
            it.toIntOrNull()?.let { n -> service?.prefs?.tallyTarget = n }
        }, label = { Text("Target (e.g. 108)") })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                musicMode = !musicMode
                service?.prefs?.tallyMusicMode = musicMode
                if (musicMode) service?.pushTallyDisplay()
            }) { Text(if (musicMode) "⏹ Stop Music Tally" else "🎵 Start Music-Screen Tally") }
            Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.sendCameraMode(0)) }) { Text("📸 Shutter Mode") }
        }
    }
}

@Composable
fun SettingsTab(service: HaloBleService?, onOpenNotifSettings: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) { HaloKeepAlive.scheduleKeepAlive(context.applicationContext) }
    var batteryOk by remember { mutableStateOf(HaloKeepAlive.isBatteryWhitelisted(context)) }
    @Composable
    fun RefreshBatteryCard() {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Background survival (Infinix/XOS)", fontWeight = FontWeight.SemiBold)
                Text(
                    if (batteryOk) "Whitelisted — the service can stay alive with the screen off."
                    else "Not whitelisted. XOS may kill the BLE service in the pocket. Tap below, then allow Halo in the system dialog. Keepalive alarms + boot restore are already armed.",
                    color = Color(0xFF94A3B8), fontSize = 13.sp
                )
                if (!batteryOk) {
                    Button(onClick = {
                        try { context.startActivity(HaloKeepAlive.batteryWhitelistIntent(context)) } catch (_: Exception) {}
                        batteryOk = HaloKeepAlive.isBatteryWhitelisted(context)
                    }, modifier = Modifier.fillMaxWidth()) { Text("Allow background / battery exemption") }
                }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RefreshBatteryCard()
        Button(onClick = onOpenNotifSettings, modifier = Modifier.fillMaxWidth()) { Text("🔔 Grant Notification Relay Access") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setSystemTime()) }) { Text("🕐 Sync Mobile Time") }
            Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setSystemTime(is12HourFormat = true)) }) { Text("12h") }
            Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setSystemTime(is12HourFormat = false)) }) { Text("24h") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setVibration(2)) }) { Text("📳 Vib High") }
            Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setDnd(true)) }) { Text("🌙 DND On") }
            Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setWristWake(true)) }) { Text("✋ Wrist On") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setAlarm(7, 0, 0x7F, "Wake Up")) }) { Text("⏰ 7:00 Alarm") }
            Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setScreenSetting(4, 10, true)) }) { Text("🖥️ Screen Bri 4") }
        }
    }
}

@Composable
fun FacesWeatherTab(service: HaloBleService?, state: HaloUiState) {
    var city by remember { mutableStateOf(service?.prefs?.weatherCity ?: "Jaipur") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = city, onValueChange = { city = it; service?.prefs?.weatherCity = it }, label = { Text("City") }, modifier = Modifier.weight(1f))
            Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.pushWeather(city, 28, 22, 34, 0, "Sunny")) }) { Text("🌤️ Push") }
        }
        Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.GET_WATCH_FACE_LIST)) }) { Text("⌚ List Watch Faces") }
        state.watchFaces.forEach { (id, active) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("$id ${if (active == 1) "(Active)" else ""}", fontSize = 12.sp)
                Button(onClick = { service?.gattManager?.sendApricotProtobuf(SEWearCommands.setWatchFace(id)) }) { Text("Use") }
            }
        }
    }
}

@Composable
fun ConsoleTab(service: HaloBleService?, state: HaloUiState) {
    var hex by remember { mutableStateOf("08 a1 01") }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = hex, onValueChange = { hex = it }, label = { Text("Raw SEWear Hex") }, modifier = Modifier.weight(1f))
            Button(onClick = {
                try { service?.gattManager?.sendApricotProtobuf(SEWearCodec.parseHex(hex)) } catch (_: Exception) {}
            }) { Text("Send") }
        }
        LazyColumn(Modifier.fillMaxSize().background(Color(0xFF090D16)).padding(8.dp)) {
            items(state.logs) { line ->
                Text(line, color = Color(0xFF94A3B8), fontFamily = FontFamily.Monospace, fontSize = 11.sp)
            }
        }
    }
}
