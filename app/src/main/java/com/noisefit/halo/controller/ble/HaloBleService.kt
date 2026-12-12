package com.noisefit.halo.controller.ble

import android.app.*
import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.noisefit.halo.controller.ble.tally.TallyWatchPresenter
import com.noisefit.halo.controller.data.HaloPreferences
import com.noisefit.halo.controller.data.health.HealthSyncEngine
import com.noisefit.halo.controller.data.tally.TallyRepository
import com.noisefit.halo.controller.domain.tally.ConnectionState
import com.noisefit.halo.controller.proto.ProtoNode
import com.noisefit.halo.controller.proto.SEFunctionId
import com.noisefit.halo.controller.proto.SEWearCommands
import com.noisefit.halo.controller.ui.MainActivity
import com.noisefit.halo.controller.widget.HaloWidgetProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TallyUiState(
    val count: Int = 0,
    val rounds: Int = 0,
    val target: Int = 108,
    val musicMode: Boolean = false,
    val justCompletedRound: Boolean = false
)

data class ChantUiState(
    val enabled: Boolean = false,
    val buzzCount: Int = 0,
    val lastBuzzMs: Long = 0L,
    val nextBuzzInMs: Long = 0L,
    val skippedOffline: Int = 0
)

class HaloBleService : Service() {

    companion object {
        const val CHANNEL_ID = "halo_ble_channel"
        const val NOTIF_ID = 101
        const val ACTION_STOP_ALARM = "com.noisefit.halo.STOP_ALARM"
        const val ACTION_RING_WATCH = "com.noisefit.halo.RING_WATCH"
        const val ACTION_TOGGLE_CHANT = "com.noisefit.halo.TOGGLE_CHANT"
        const val CHANT_INTERVAL_MS = 5 * 60 * 1000L
        const val CHANT_ACTION = "com.noisefit.halo.CHANT_BUZZ"
        @Volatile var instance: HaloBleService? = null
    }

    inner class LocalBinder : Binder() {
        fun getService(): HaloBleService = this@HaloBleService
    }

    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    lateinit var prefs: HaloPreferences
    lateinit var gattManager: HaloGattManager
    lateinit var tallyRepository: TallyRepository
    lateinit var tallyPresenter: TallyWatchPresenter
    lateinit var healthSync: HealthSyncEngine
    private var watchdog: HaloWatchdog? = null
    private var chantJob: Job? = null
    private var ringtone: Ringtone? = null

    private val _chantState = MutableStateFlow(ChantUiState())
    val chantState = _chantState.asStateFlow()

    private val _tallyState = MutableStateFlow(TallyUiState())
    val tallyState = _tallyState.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = HaloPreferences(this)
        tallyRepository = TallyRepository(this)
        gattManager = HaloGattManager(this, ::handleWatchEvent)
        healthSync = HealthSyncEngine(this, serviceScope) { bytes ->
            gattManager.sendApricotProtobuf(bytes)
        }
        tallyPresenter = TallyWatchPresenter(tallyRepository, gattManager, serviceScope).apply { start() }
        serviceScope.launch {
            var wasConnected = false
            gattManager.state.collect { ui ->
                tallyRepository.updateConnection(if (ui.connected) ConnectionState.CONNECTED else ConnectionState.DISCONNECTED)
                if (ui.connected && !wasConnected) {
                    // Just (re)connected: ask for a fresh time/battery snapshot and pull offline health.
                    gattManager.sendApricotProtobuf(SEWearCommands.setSystemTime())
                    gattManager.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.GET_DEVICE_BATTERY_STATUS))
                    healthSync.syncNow()
                    prefs.lastHealthSyncMs = System.currentTimeMillis()
                }
                wasConnected = ui.connected
            }
        }
        watchdog = HaloWatchdog(
            context = this,
            scope = serviceScope,
            gattManager = gattManager,
            isAutoConnectEnabled = { prefs.autoConnectEnabled },
            savedMac = { prefs.savedMac },
            onPing = { /* keepalive alarm is scheduled in onStartCommand/AlarmReceiver; re-arming every 20s would reset its 5-min timer and starve it */ }
        ).also { it.start() }
        healthSync.startPeriodicSync()
        _chantState.value = ChantUiState(
            enabled = prefs.chantReminderEnabled,
            buzzCount = prefs.chantBuzzCount,
            lastBuzzMs = prefs.lastChantBuzzMs
        )
        if (prefs.chantReminderEnabled) startChantLoop()
        _tallyState.value = TallyUiState(
            count = prefs.tallyCount,
            rounds = prefs.tallyRounds,
            target = prefs.tallyTarget,
            musicMode = prefs.tallyMusicMode
        )
        createChannel()
        // Android 14 requires the declared FGS type at startForeground time;
        // the 2-arg overload throws SecurityException there. Guarded for older APIs.
        val notif = buildNotification("Ready for ${TallyRepository.maskMac(prefs.savedMac)}")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
        HaloWidgetProvider.updateAll(this, null, false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALARM -> stopFindPhoneRing()
            ACTION_RING_WATCH -> gattManager.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.FIND_WEAR))
            ACTION_TOGGLE_CHANT -> {
                prefs.chantReminderEnabled = !prefs.chantReminderEnabled
                if (prefs.chantReminderEnabled) startChantLoop() else stopChantLoop()
            }
            CHANT_ACTION -> buzzChantNow()
        }
        HaloKeepAlive.scheduleKeepAlive(this)
        if (prefs.autoConnectEnabled && !gattManager.state.value.connected) {
            gattManager.connect(prefs.savedMac, autoConnect = true)
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onTaskRemoved(rootIntent: Intent?) {
        // XOS swipes kill the process; schedule a fast restart like stock ConnectionService (1s).
        HaloKeepAlive.scheduleRestart(this, 1_000L)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        instance = null
        watchdog?.stop()
        chantJob?.cancel()
        healthSync.stop()
        stopFindPhoneRing()
        gattManager.disconnect()
        // NOTE: no restart alarm from onDestroy. XOS/AMS also fires BootReceiver/alerts,
        // and a self-restart here creates a crash-restart loop if onCreate ever throws.
        super.onDestroy()
    }

    private fun handleWatchEvent(id: Int, node: ProtoNode, raw: ByteArray) {
        // Health engine owns 112/113 offline sync + 165/733 live samples.
        when (id) {
            SEFunctionId.GET_FITNESS_TYPE_ID_LIST,
            SEFunctionId.REQUEST_FITNESS_TYPE_ID,
            SEFunctionId.REPORT_BASIC_DATA,
            SEFunctionId.REPORT_REAL_TIME_HEART_RATE_DATA -> healthSync.onWatchPacket(id, node)
        }
        when (id) {
            SEFunctionId.GET_DEVICE_BATTERY_STATUS -> {
                val batt = gattManager.state.value.battery
                updateStatusNotification()
                HaloWidgetProvider.updateAll(this, batt, gattManager.state.value.connected)
            }
            SEFunctionId.WEAR_SEND_FIND_PHONE -> {
                val mode = node.getMsg(12)?.getIntOrNull(1) ?: 0
                if (mode == 0) startFindPhoneRing() else stopFindPhoneRing()
            }
            SEFunctionId.REQUEST_WEATHER -> {
                gattManager.sendApricotProtobuf(SEWearCommands.pushWeather(prefs.weatherCity, 27, 21, 33, 0, "Sunny"))
            }
            SEFunctionId.REQUEST_MUSIC_STATE,
            SEFunctionId.SEND_MUSIC_CMD,
            SEFunctionId.WEAR_SEND_PHOTOGRAGH_MODE -> {
                tallyRepository.onWatchEvent(id, node)
            }
        }
    }

    // ── Chant reminder: one FIND_WEAR buzz every 5 min while enabled ──

    fun setChantEnabled(enabled: Boolean) {
        prefs.chantReminderEnabled = enabled
        if (enabled) {
            if (prefs.lastChantBuzzMs == 0L) prefs.lastChantBuzzMs = System.currentTimeMillis()
            startChantLoop()
        } else {
            stopChantLoop()
        }
        _chantState.value = _chantState.value.copy(enabled = enabled, lastBuzzMs = prefs.lastChantBuzzMs)
        updateStatusNotification()
    }

    private fun startChantLoop() {
        chantJob?.cancel()
        chantJob = serviceScope.launch {
            while (isActive) {
                val last = prefs.lastChantBuzzMs
                val elapsed = if (last == 0L) CHANT_INTERVAL_MS else System.currentTimeMillis() - last
                val wait = (CHANT_INTERVAL_MS - elapsed).coerceIn(1_000L, CHANT_INTERVAL_MS)
                _chantState.value = _chantState.value.copy(enabled = true, nextBuzzInMs = wait)
                // Tick every 5s so the UI countdown stays live.
                var waited = 0L
                while (waited < wait && isActive) {
                    delay(5_000L)
                    waited += 5_000L
                    val remaining = (wait - waited).coerceAtLeast(0L)
                    _chantState.value = _chantState.value.copy(nextBuzzInMs = remaining)
                }
                if (!isActive) break
                buzzChantNow()
            }
        }
    }

    private fun stopChantLoop() {
        chantJob?.cancel()
        chantJob = null
        _chantState.value = _chantState.value.copy(enabled = false, nextBuzzInMs = 0L)
    }

    /** Single chant buzz. Skips (and counts) when the watch is offline instead of queueing a burst. */
    fun buzzChantNow(): Boolean {
        if (!gattManager.state.value.connected) {
            _chantState.value = _chantState.value.copy(skippedOffline = _chantState.value.skippedOffline + 1)
            prefs.lastChantBuzzMs = System.currentTimeMillis()
            _chantState.value = _chantState.value.copy(lastBuzzMs = prefs.lastChantBuzzMs)
            return false
        }
        gattManager.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.FIND_WEAR))
        prefs.lastChantBuzzMs = System.currentTimeMillis()
        prefs.chantBuzzCount += 1
        _chantState.value = _chantState.value.copy(
            buzzCount = prefs.chantBuzzCount,
            lastBuzzMs = prefs.lastChantBuzzMs,
            nextBuzzInMs = CHANT_INTERVAL_MS
        )
        return true
    }

    fun stepTally(delta: Int) {
        var next = (prefs.tallyCount + delta).coerceAtLeast(0)
        val target = prefs.tallyTarget
        var hit = false
        if (target > 0 && next >= target) {
            hit = true
            prefs.tallyRounds += 1
            next = 0
        }
        prefs.tallyCount = next
        _tallyState.value = TallyUiState(next, prefs.tallyRounds, target, prefs.tallyMusicMode, hit)
        if (prefs.tallyMusicMode) pushTallyDisplay()
        if (hit) gattManager.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.FIND_WEAR))
        updateStatusNotification()
        HaloWidgetProvider.updateAll(this, gattManager.state.value.battery, gattManager.state.value.connected)
    }

    fun resetTally() {
        prefs.tallyCount = 0
        prefs.tallyRounds = 0
        _tallyState.value = TallyUiState(0, 0, prefs.tallyTarget, prefs.tallyMusicMode, false)
        if (prefs.tallyMusicMode) pushTallyDisplay()
        updateStatusNotification()
        HaloWidgetProvider.updateAll(this, gattManager.state.value.battery, gattManager.state.value.connected)
    }

    fun setTallyTarget(newTarget: Int) {
        prefs.tallyTarget = newTarget.coerceAtLeast(0)
        _tallyState.value = _tallyState.value.copy(target = prefs.tallyTarget, justCompletedRound = false)
        HaloWidgetProvider.updateAll(this, gattManager.state.value.battery, gattManager.state.value.connected)
    }

    fun setTallyMusicMode(enabled: Boolean) {
        prefs.tallyMusicMode = enabled
        _tallyState.value = _tallyState.value.copy(musicMode = enabled)
        if (enabled) pushTallyDisplay()
        else gattManager.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.QUIT_MUSIC))
    }

    fun pushTallyDisplay() {
        val count = prefs.tallyCount
        val target = prefs.tallyTarget
        val artist = if (target > 0) "Target $target - R${prefs.tallyRounds}" else "Rounds ${prefs.tallyRounds}"
        gattManager.sendApricotProtobuf(
            SEWearCommands.syncMusicInfo("Count: $count", prefs.tallyLabel, artist, count, maxOf(target, 100))
        )
    }

    fun startFindPhoneRing() {
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ringtone = RingtoneManager.getRingtone(this, uri)?.apply { play() }
        } catch (_: Exception) {}
    }

    fun stopFindPhoneRing() {
        ringtone?.stop()
        ringtone = null
        gattManager.sendApricotProtobuf(SEWearCommands.stopFindPhone())
    }

    private fun updateStatusNotification() {
        val mgr = getSystemService(NotificationManager::class.java) ?: return
        val batt = gattManager.state.value.battery?.let { " | Battery $it%" } ?: ""
        val chant = if (prefs.chantReminderEnabled) " | Chant 5m ON" else ""
        mgr.notify(NOTIF_ID, buildNotification("Tally ${prefs.tallyCount}/${prefs.tallyTarget}$batt$chant"))
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Halo BLE Service", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openPi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stopPi = PendingIntent.getService(this, 1, Intent(this, HaloBleService::class.java).setAction(ACTION_STOP_ALARM), PendingIntent.FLAG_IMMUTABLE)
        val chantPi = PendingIntent.getService(this, 2, Intent(this, HaloBleService::class.java).setAction(ACTION_TOGGLE_CHANT), PendingIntent.FLAG_IMMUTABLE)
        val chantLabel = if (prefs.chantReminderEnabled) "Chant: ON (5m)" else "Chant: OFF"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("NoiseFit Halo Connected")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_lock_silent_mode_off, "Stop Alarm", stopPi)
            .addAction(android.R.drawable.ic_menu_edit, chantLabel, chantPi)
            .setOngoing(true)
            .build()
    }
}
