package com.noisefit.halo.controller.data.tally

import android.content.Context
import com.noisefit.halo.controller.domain.tally.*
import com.noisefit.halo.controller.proto.ProtoNode
import com.noisefit.halo.controller.proto.SEFunctionId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

data class HaloLocalConfig(
    val watchMac: String = "",
    val namePrefix: String = "NoiseFit"
)

class TallyRepository(context: Context) {

    private val appContext = context.applicationContext
    private val dao = TallyDatabase.getInstance(appContext).tallyDao()
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(TallyState())
    val state: StateFlow<TallyState> = _state.asStateFlow()

    private val _milestoneEvents = MutableSharedFlow<TallyState>(extraBufferCapacity = 8)
    val milestoneEvents: SharedFlow<TallyState> = _milestoneEvents.asSharedFlow()

    private val _displaySyncRequests = MutableSharedFlow<TallyState>(extraBufferCapacity = 8)
    val displaySyncRequests: SharedFlow<TallyState> = _displaySyncRequests.asSharedFlow()

    val recentSessions: Flow<List<TallySessionEntity>> = dao.observeRecentSessions()

    init {
        ioScope.launch {
            dao.getLatestSession()?.let { saved ->
                _state.update { cur ->
                    cur.copy(
                        sessionId = saved.id,
                        label = saved.label,
                        target = saved.target,
                        count = saved.count,
                        totalTaps = saved.totalTaps,
                        startedAtMs = saved.startedAtMs,
                        lastTapAtMs = saved.lastTapAtMs,
                        elapsedMs = if (saved.startedAtMs > 0L && saved.lastTapAtMs >= saved.startedAtMs) {
                            saved.lastTapAtMs - saved.startedAtMs
                        } else 0L,
                        inputMode = runCatching { InputMode.valueOf(saved.inputMode) }.getOrDefault(InputMode.MUSIC)
                    )
                }
            }
        }
    }

    /**
     * Called synchronously from HaloBleService when SEWear id 193, 163, or 192 arrives.
     * Zero IO on this path.
     */
    fun onWatchEvent(id: Int, node: ProtoNode) {
        val now = System.currentTimeMillis()
        when (id) {
            SEFunctionId.REQUEST_MUSIC_STATE -> {
                _displaySyncRequests.tryEmit(_state.value)
            }
            SEFunctionId.SEND_MUSIC_CMD -> {
                val cmd = node.getMsg(14)?.getIntOrNull(2) ?: return
                when (cmd) {
                    1, 2, 4, 5 -> applyTransition(TallyEngine.increment(_state.value, now), "WATCH_MUSIC")
                    3 -> applyTransition(TallyEngine.decrement(_state.value, now), "WATCH_MUSIC")
                    6 -> applyTransition(TallyEngine.reset(_state.value, now), "WATCH_MUSIC_RESET")
                }
            }
            SEFunctionId.WEAR_SEND_PHOTOGRAGH_MODE -> {
                val mode = node.getMsg(12)?.getIntOrNull(2)
                if (mode == 2) {
                    applyTransition(TallyEngine.increment(_state.value, now), "WATCH_SHUTTER")
                }
            }
        }
    }

    fun increment(source: String = "PHONE") {
        applyTransition(TallyEngine.increment(_state.value, System.currentTimeMillis()), source)
    }

    fun decrement(source: String = "PHONE") {
        applyTransition(TallyEngine.decrement(_state.value, System.currentTimeMillis()), source)
    }

    fun reset(source: String = "PHONE_RESET") {
        applyTransition(TallyEngine.reset(_state.value, System.currentTimeMillis()), source)
    }

    fun setTarget(target: Int) {
        _state.update { TallyEngine.setTarget(it, target) }
        persistSessionAsync(_state.value)
    }

    fun setLabel(label: String) {
        _state.update { TallyEngine.setLabel(it, label) }
        persistSessionAsync(_state.value)
    }

    fun setStep(step: Int) {
        _state.update { TallyEngine.setStep(it, step) }
    }

    fun togglePause() {
        _state.update { TallyEngine.setPaused(it, !it.isPaused) }
    }

    fun setInputMode(mode: InputMode) {
        _state.update { TallyEngine.setInputMode(it, mode) }
        persistSessionAsync(_state.value)
    }

    fun updateConnection(connection: ConnectionState) {
        _state.update { TallyEngine.setConnection(it, connection) }
    }

    private fun applyTransition(transition: TallyTransition, source: String) {
        val next = transition.newState
        _state.value = next
        if (transition.milestoneHit) {
            _milestoneEvents.tryEmit(next)
        }
        persistSessionAndEventAsync(next, transition.delta, source)
    }

    private fun persistSessionAsync(s: TallyState) {
        ioScope.launch {
            dao.upsertSession(
                TallySessionEntity(
                    id = s.sessionId,
                    label = s.label,
                    target = s.target,
                    count = s.count,
                    totalTaps = s.totalTaps,
                    startedAtMs = s.startedAtMs,
                    lastTapAtMs = s.lastTapAtMs,
                    inputMode = s.inputMode.name
                )
            )
        }
    }

    private fun persistSessionAndEventAsync(s: TallyState, delta: Int, source: String) {
        ioScope.launch {
            dao.upsertSession(
                TallySessionEntity(
                    id = s.sessionId,
                    label = s.label,
                    target = s.target,
                    count = s.count,
                    totalTaps = s.totalTaps,
                    startedAtMs = s.startedAtMs,
                    lastTapAtMs = s.lastTapAtMs,
                    inputMode = s.inputMode.name
                )
            )
            if (delta != 0) {
                dao.insertEvent(
                    TallyEventEntity(
                        sessionId = s.sessionId,
                        delta = delta,
                        countAfter = s.count,
                        source = source,
                        timestampMs = s.lastTapAtMs
                    )
                )
            }
        }
    }

    suspend fun exportSessionCsv(sessionId: Long): String {
        val events = dao.getEventsForSession(sessionId)
        val sb = StringBuilder("id,sessionId,delta,countAfter,source,timestampMs\n")
        for (e in events) {
            sb.append("${e.id},${e.sessionId},${e.delta},${e.countAfter},${e.source},${e.timestampMs}\n")
        }
        return sb.toString()
    }

    // ===== Local Config (filesDir/halo/config.json) & MAC Masking =====
    fun loadConfig(): HaloLocalConfig {
        val file = File(appContext.filesDir, "halo/config.json")
        if (!file.exists()) return HaloLocalConfig()
        return runCatching {
            val json = JSONObject(file.readText())
            HaloLocalConfig(
                watchMac = json.optString("watchMac", ""),
                namePrefix = json.optString("namePrefix", "NoiseFit")
            )
        }.getOrDefault(HaloLocalConfig())
    }

    fun saveConfig(config: HaloLocalConfig) {
        val dir = File(appContext.filesDir, "halo")
        if (!dir.exists()) dir.mkdirs()
        val json = JSONObject().apply {
            put("watchMac", config.watchMac.trim())
            put("namePrefix", config.namePrefix.trim().ifEmpty { "NoiseFit" })
        }
        File(dir, "config.json").writeText(json.toString(2))
    }

    companion object {
        fun maskMac(mac: String): String {
            val parts = mac.split(":")
            return if (parts.size == 6) "${parts[0]}:${parts[1]}:${parts[2]}:XX:XX:XX" else "XX:XX:XX:XX:XX:XX"
        }
    }
}
