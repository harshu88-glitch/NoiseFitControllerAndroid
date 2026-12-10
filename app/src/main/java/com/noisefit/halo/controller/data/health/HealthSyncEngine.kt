package com.noisefit.halo.controller.data.health

import android.content.Context
import com.noisefit.halo.controller.proto.ProtoNode
import com.noisefit.halo.controller.proto.SEFunctionId
import com.noisefit.halo.controller.proto.SEWearCommands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Owns offline health sync (112 -> 113 -> 115) and live sample persistence (165 / 733).
 *
 * Queue model mirrors the Web BLE panel: cmd 112 lists records the watch still holds,
 * we fetch each with 113, persist it, then confirm with 115 so the watch can drop it.
 * Only the first [MAX_RECORDS_PER_SYNC] are pulled per run (oldest first, as listed).
 */
class HealthSyncEngine(
    context: Context,
    private val scope: CoroutineScope,
    private val send: (ByteArray) -> Unit
) {
    companion object {
        const val FN_DAILY = 0
        const val FN_SLEEP = 1
        const val FN_CONT_HR = 2
        const val FN_OFFLINE_HR = 3
        const val FN_CONT_SPO2 = 4
        const val FN_OFFLINE_SPO2 = 5
        const val FN_CONT_STRESS = 6
        const val FN_OFFLINE_STRESS = 7

        const val MAX_RECORDS_PER_SYNC = 12
        private const val SAMPLE_RETENTION_MS = 30L * 24 * 60 * 60 * 1000
        private const val MIN_SAMPLE_GAP_MS = 20_000L
    }

    private val db = HealthDatabase.getInstance(context)
    private val dao = db.healthDao()

    val recentSamples: Flow<List<HealthSampleEntity>> = dao.observeRecentSamples(200)
    val recentRecords: Flow<List<FitnessRecordEntity>> = dao.observeRecords(100)

    private val _syncState = MutableStateFlow(SyncState.IDLE)
    val syncState = _syncState.asStateFlow()

    private val _pending = ArrayDeque<Pair<Long, Int>>() // (timeSec, fnType)
    private var awaitingResponse = false
    private var lastSampleMs = 0L
    private var syncJob: Job? = null

    enum class SyncState { IDLE, LISTING, FETCHING, DONE, FAILED }

    fun fnName(fnType: Int): String = when (fnType) {
        FN_DAILY -> "Daily"
        FN_SLEEP -> "Sleep"
        FN_CONT_HR -> "Continuous HR"
        FN_OFFLINE_HR -> "Offline HR"
        FN_CONT_SPO2 -> "Continuous SpO2"
        FN_OFFLINE_SPO2 -> "Offline SpO2"
        FN_CONT_STRESS -> "Continuous Stress"
        FN_OFFLINE_STRESS -> "Offline Stress"
        else -> "Type $fnType"
    }

    /** Start (or restart) an offline sync: ask the watch what records it holds. */
    fun syncNow() {
        if (_syncState.value == SyncState.LISTING) return
        _syncState.value = SyncState.LISTING
        send(SEWearCommands.simple(SEFunctionId.GET_FITNESS_TYPE_ID_LIST))
    }

    /** Periodic sync loop: on connect, then every [intervalMs]. Cancelled when caller owns scope ends. */
    fun startPeriodicSync(intervalMs: Long = 6 * 60 * 60 * 1000L) {
        syncJob?.cancel()
        syncJob = scope.launch {
            delay(3_000) // let GATT settle after connect
            syncNow()
            while (true) {
                delay(intervalMs)
                syncNow()
            }
        }
    }

    fun stop() {
        syncJob?.cancel()
        syncJob = null
    }

    /** Feed every decoded SEWear packet here (service forwards id 112/113/165/733). */
    fun onWatchPacket(id: Int, node: ProtoNode) {
        when (id) {
            SEFunctionId.GET_FITNESS_TYPE_ID_LIST -> onRecordList(node)
            SEFunctionId.REQUEST_FITNESS_TYPE_ID -> onRecordPayload(node)
            SEFunctionId.REPORT_BASIC_DATA -> onBasicData(node)
            SEFunctionId.REPORT_REAL_TIME_HEART_RATE_DATA -> onRealtimeHr(node)
        }
    }

    private fun onRecordList(node: ProtoNode) {
        val items = node.getMsg(9)?.getMsg(2)?.getMsgList(1).orEmpty()
        _pending.clear()
        items.mapNotNull { item ->
            val t = item.getInt(1) ?: return@mapNotNull null
            val fn = item.getIntOrNull(2) ?: return@mapNotNull null
            t to fn
        }.take(MAX_RECORDS_PER_SYNC).forEach { _pending.addLast(it) }

        // Newest records last on the watch list: fetch oldest-first so confirm frees space in order.
        if (_pending.isEmpty()) {
            _syncState.value = SyncState.DONE
            return
        }
        _syncState.value = SyncState.FETCHING
        requestNext()
    }

    private fun requestNext() {
        val next = _pending.removeFirstOrNull() ?: run {
            _syncState.value = SyncState.DONE
            return
        }
        awaitingResponse = true
        send(SEWearCommands.requestFitnessRecord(next.first, next.second, isSport = false))
        // Watchdog: if this record never answers, skip it instead of wedging the queue.
        scope.launch {
            delay(6_000)
            if (awaitingResponse) {
                awaitingResponse = false
                requestNext()
            }
        }
    }

    private fun onRecordPayload(node: ProtoNode) {
        awaitingResponse = false
        val fit = node.getMsg(9) ?: run { requestNext(); return }
        val typeId = fit.getMsg(1)
        val timeSec = typeId?.getInt(1) ?: 0L
        val fnType = typeId?.getIntOrNull(2) ?: guessFnType(fit)
        val entity = parseRecord(fit, timeSec, fnType)

        scope.launch(Dispatchers.IO) {
            dao.upsertRecord(entity)
            withContext(Dispatchers.Main) {
                // Confirm (115) frees the record on the watch; same payload shape as 113.
                send(SEWearCommands.confirmFitnessRecord(timeSec, fnType))
                requestNext()
            }
        }
    }

    private fun guessFnType(fit: ProtoNode): Int = when {
        fit.getMsg(4) != null -> FN_DAILY
        fit.getMsg(5) != null -> FN_SLEEP
        fit.getMsg(6) != null -> FN_CONT_HR
        fit.getMsg(7) != null -> FN_OFFLINE_HR
        fit.getMsg(8) != null -> FN_CONT_SPO2
        fit.getMsg(9) != null -> FN_OFFLINE_SPO2
        fit.getMsg(11) != null -> FN_CONT_STRESS
        else -> FN_DAILY
    }

    private fun parseRecord(fit: ProtoNode, timeSec: Long, fnType: Int): FitnessRecordEntity {
        val now = System.currentTimeMillis()
        val daily = fit.getMsg(4)
        val sleep = fit.getMsg(5)
        val contHr = fit.getMsg(6)
        val offHr = fit.getMsg(7)
        val spo2 = fit.getMsg(8) ?: fit.getMsg(9)
        val stress = fit.getMsg(11)

        fun pts(msg: ProtoNode?, listField: Int, valueField: Int): List<Int> =
            msg?.getMsg(listField)?.getMsgList(1).orEmpty()
                .mapNotNull { it.getIntOrNull(valueField) }

        // Offline HR stream: f7.f2.f1[] of {f1=ts?, f2=bpm} (value field guessed 2, fallback avg of any ints)
        val offHrValues = pts(offHr, 2, 2).ifEmpty {
            offHr?.getMsg(2)?.getMsgList(1).orEmpty().mapNotNull { it.getIntOrNull(1) }
        }
        val spo2Values = listOfNotNull(spo2?.getIntOrNull(4), spo2?.getIntOrNull(6))

        val summary = summarize(fit)

        return FitnessRecordEntity(
            recordTimeSec = timeSec,
            fnType = fnType,
            fnName = fnName(fnType),
            summary = summary,
            steps = daily?.getIntOrNull(9),
            calories = daily?.getIntOrNull(10) ?: daily?.getIntOrNull(12),
            distanceM = daily?.getIntOrNull(11),
            sleepMinutes = sleep?.getIntOrNull(4),
            sleepScore = sleep?.getIntOrNull(5),
            sleepLight = sleep?.getIntOrNull(8),
            sleepDeep = sleep?.getIntOrNull(10),
            sleepRem = sleep?.getIntOrNull(12),
            hrMax = contHr?.getIntOrNull(4) ?: offHrValues.maxOrNull(),
            hrMin = contHr?.getIntOrNull(5) ?: offHrValues.minOrNull(),
            hrResting = contHr?.getIntOrNull(6),
            hrAvg = contHr?.getIntOrNull(7) ?: offHrValues.takeIf { it.isNotEmpty() }?.average()?.toInt(),
            spo2Max = spo2?.getIntOrNull(4),
            spo2Min = spo2?.getIntOrNull(5),
            spo2Avg = spo2?.getIntOrNull(6) ?: spo2Values.takeIf { it.isNotEmpty() }?.average()?.toInt(),
            stressAvg = stress?.getIntOrNull(2) ?: stress?.getIntOrNull(1),
            syncedAtMs = now
        )
    }

    private fun summarize(fit: ProtoNode): String {
        val parts = mutableListOf<String>()
        fit.getMsg(4)?.let { d ->
            parts += "Steps=${d.getIntOrNull(9) ?: "-"} Kcal=${d.getIntOrNull(10) ?: d.getIntOrNull(12) ?: "-"}"
        }
        fit.getMsg(5)?.let { s ->
            parts += "Sleep=${s.getIntOrNull(4) ?: "-"}m Score=${s.getIntOrNull(5) ?: "-"}"
        }
        fit.getMsg(6)?.let { h ->
            parts += "HR max=${h.getIntOrNull(4) ?: "-"} min=${h.getIntOrNull(5) ?: "-"} rest=${h.getIntOrNull(6) ?: "-"}"
        }
        fit.getMsg(7)?.let { h ->
            val n = h.getMsg(2)?.getMsgList(1)?.size ?: 0
            parts += "Offline HR points=$n"
        }
        (fit.getMsg(8) ?: fit.getMsg(9))?.let { o ->
            parts += "SpO2 max=${o.getIntOrNull(4) ?: "-"}% min=${o.getIntOrNull(5) ?: "-"}%"
        }
        fit.getMsg(11)?.let { s ->
            parts += "Stress=${s.getIntOrNull(2) ?: s.getIntOrNull(1) ?: "-"}"
        }
        return if (parts.isEmpty()) "Record synced" else parts.joinToString(" | ")
    }

    private fun onBasicData(node: ProtoNode) {
        val bd = node.getMsg(12)?.getMsg(4) ?: return
        val now = System.currentTimeMillis()
        if (now - lastSampleMs < MIN_SAMPLE_GAP_MS) return // stream pushes fast; throttle writes
        lastSampleMs = now
        val sample = HealthSampleEntity(
            timestampMs = now,
            steps = bd.getIntOrNull(1),
            calories = bd.getIntOrNull(2),
            distanceM = bd.getIntOrNull(3),
            heartRate = bd.getIntOrNull(4),
            spo2 = bd.getIntOrNull(5),
            sleepMin = bd.getIntOrNull(9),
            stress = bd.getIntOrNull(13),
            battery = bd.getMsg(7)?.getIntOrNull(1),
            source = "live165"
        )
        scope.launch(Dispatchers.IO) {
            dao.insertSample(sample)
            if (now % 10 == 0L) dao.pruneSamplesOlderThan(now - SAMPLE_RETENTION_MS)
        }
    }

    private fun onRealtimeHr(node: ProtoNode) {
        val hr = node.getMsg(15)?.getMsg(39)?.getIntOrNull(2) ?: return
        val now = System.currentTimeMillis()
        if (now - lastSampleMs < MIN_SAMPLE_GAP_MS) return
        lastSampleMs = now
        scope.launch(Dispatchers.IO) {
            dao.insertSample(HealthSampleEntity(timestampMs = now, heartRate = hr, source = "rt733"))
        }
    }
}
