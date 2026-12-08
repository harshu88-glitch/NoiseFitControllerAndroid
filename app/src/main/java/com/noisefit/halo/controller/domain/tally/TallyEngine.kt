package com.noisefit.halo.controller.domain.tally

enum class ConnectionState {
    CONNECTED, CONNECTING, DISCONNECTED
}

enum class InputMode {
    MUSIC, SHUTTER
}

data class TallyState(
    val sessionId: Long = 1L,
    val label: String = "Mantra",
    val target: Int = 108,
    val step: Int = 1,
    val count: Int = 0,
    val totalTaps: Int = 0,
    val startedAtMs: Long = 0L,
    val lastTapAtMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val connection: ConnectionState = ConnectionState.DISCONNECTED,
    val inputMode: InputMode = InputMode.MUSIC,
    val isPaused: Boolean = false
) {
    val rounds: Int
        get() = if (target > 0) totalTaps / target else 0

    val remaining: Int
        get() = if (target > 0) (target - (count % target)).let { if (it == 0 && count > 0) 0 else it } else 0

    val progress: Float
        get() = if (target > 0) (count.toFloat() / target.toFloat()).coerceIn(0f, 1f) else 0f

    val tapsPerMin: Float
        get() {
            val mins = elapsedMs / 60000f
            return if (mins > 0.05f) totalTaps / mins else 0f
        }
}

data class TallyTransition(
    val newState: TallyState,
    val delta: Int,
    val milestoneHit: Boolean
)

/**
 * Pure Kotlin tally state machine. Lock-free, allocation-light, zero Android imports.
 */
object TallyEngine {

    fun increment(state: TallyState, nowMs: Long): TallyTransition {
        if (state.isPaused) return TallyTransition(state, 0, false)
        val started = if (state.startedAtMs == 0L) nowMs else state.startedAtMs
        val rawNext = state.count + state.step
        val newTotal = state.totalTaps + state.step
        val hit = state.target > 0 && rawNext >= state.target
        val nextCount = if (hit) rawNext % state.target else rawNext
        val newState = state.copy(
            count = nextCount,
            totalTaps = newTotal,
            startedAtMs = started,
            lastTapAtMs = nowMs,
            elapsedMs = (nowMs - started).coerceAtLeast(0L)
        )
        return TallyTransition(newState, state.step, hit)
    }

    fun decrement(state: TallyState, nowMs: Long): TallyTransition {
        if (state.isPaused || state.count <= 0) return TallyTransition(state, 0, false)
        val nextCount = (state.count - state.step).coerceAtLeast(0)
        val newTotal = (state.totalTaps - state.step).coerceAtLeast(0)
        val newState = state.copy(
            count = nextCount,
            totalTaps = newTotal,
            lastTapAtMs = nowMs,
            elapsedMs = if (state.startedAtMs > 0L) (nowMs - state.startedAtMs).coerceAtLeast(0L) else 0L
        )
        return TallyTransition(newState, -state.step, false)
    }

    fun reset(state: TallyState, nowMs: Long, newSessionId: Long = state.sessionId + 1L): TallyTransition {
        val newState = state.copy(
            sessionId = newSessionId,
            count = 0,
            totalTaps = 0,
            startedAtMs = 0L,
            lastTapAtMs = 0L,
            elapsedMs = 0L,
            isPaused = false
        )
        return TallyTransition(newState, 0, false)
    }

    fun setTarget(state: TallyState, target: Int): TallyState =
        state.copy(target = target.coerceAtLeast(0))

    fun setLabel(state: TallyState, label: String): TallyState =
        state.copy(label = label.ifBlank { "Tally" })

    fun setStep(state: TallyState, step: Int): TallyState =
        state.copy(step = step.coerceIn(1, 100))

    fun setPaused(state: TallyState, paused: Boolean): TallyState =
        state.copy(isPaused = paused)

    fun setInputMode(state: TallyState, mode: InputMode): TallyState =
        state.copy(inputMode = mode)

    fun setConnection(state: TallyState, connection: ConnectionState): TallyState =
        state.copy(connection = connection)
}
