package com.noisefit.halo.controller.ble

import android.app.*
import android.content.Intent
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.noisefit.halo.controller.data.HaloPreferences
import com.noisefit.halo.controller.proto.ProtoNode
import com.noisefit.halo.controller.proto.SEFunctionId
import com.noisefit.halo.controller.proto.SEWearCommands
import com.noisefit.halo.controller.ui.MainActivity
import com.noisefit.halo.controller.widget.HaloWidgetProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TallyUiState(
    val count: Int = 0,
    val rounds: Int = 0,
    val target: Int = 108,
    val musicMode: Boolean = false,
    val justCompletedRound: Boolean = false
)

class HaloBleService : Service() {

    companion object {
        const val CHANNEL_ID = "halo_ble_channel"
        const val NOTIF_ID = 101
        const val ACTION_STOP_ALARM = "com.noisefit.halo.STOP_ALARM"
        const val ACTION_RING_WATCH = "com.noisefit.halo.RING_WATCH"
        @Volatile var instance: HaloBleService? = null
    }

    inner class LocalBinder : Binder() {
        fun getService(): HaloBleService = this@HaloBleService
    }

    private val binder = LocalBinder()
    lateinit var prefs: HaloPreferences
    lateinit var gattManager: HaloGattManager
    private var ringtone: Ringtone? = null

    private val _tallyState = MutableStateFlow(TallyUiState())
    val tallyState = _tallyState.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        instance = this
        prefs = HaloPreferences(this)
        _tallyState.value = TallyUiState(
            count = prefs.tallyCount,
            rounds = prefs.tallyRounds,
            target = prefs.tallyTarget,
            musicMode = prefs.tallyMusicMode
        )
        gattManager = HaloGattManager(this, ::handleWatchEvent)
        createChannel()
        startForeground(NOTIF_ID, buildNotification("Ready for ${prefs.savedMac}"))
        HaloWidgetProvider.updateAll(this, null, false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALARM -> stopFindPhoneRing()
            ACTION_RING_WATCH -> gattManager.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.FIND_WEAR))
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onDestroy() {
        instance = null
        stopFindPhoneRing()
        gattManager.disconnect()
        super.onDestroy()
    }

    private fun handleWatchEvent(id: Int, node: ProtoNode, raw: ByteArray) {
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
            SEFunctionId.REQUEST_MUSIC_STATE -> {
                if (prefs.tallyMusicMode) pushTallyDisplay()
            }
            SEFunctionId.SEND_MUSIC_CMD -> {
                val cmd = node.getMsg(14)?.getIntOrNull(2) ?: return
                if (prefs.tallyMusicMode) {
                    when (cmd) {
                        1, 2, 4, 5 -> stepTally(1)
                        3 -> stepTally(-1)
                        6 -> resetTally()
                    }
                }
            }
            SEFunctionId.WEAR_SEND_PHOTOGRAGH_MODE -> {
                val mode = node.getMsg(12)?.getIntOrNull(2)
                if (mode == 2) stepTally(1)
            }
        }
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
        val mgr = getSystemService(NotificationManager::class.java)
        val batt = gattManager.state.value.battery?.let { " | Battery $it%" } ?: ""
        mgr.notify(NOTIF_ID, buildNotification("Tally ${prefs.tallyCount}/${prefs.tallyTarget}$batt"))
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
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("NoiseFit Halo Connected")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(openPi)
            .addAction(android.R.drawable.ic_lock_silent_mode_off, "Stop Alarm", stopPi)
            .setOngoing(true)
            .build()
    }
}
