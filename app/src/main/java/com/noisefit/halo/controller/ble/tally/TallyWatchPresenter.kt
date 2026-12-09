package com.noisefit.halo.controller.ble.tally

import com.noisefit.halo.controller.ble.HaloGattManager
import com.noisefit.halo.controller.data.tally.TallyRepository
import com.noisefit.halo.controller.domain.tally.ConnectionState
import com.noisefit.halo.controller.domain.tally.InputMode
import com.noisefit.halo.controller.domain.tally.TallyState
import com.noisefit.halo.controller.proto.SEFunctionId
import com.noisefit.halo.controller.proto.SEWearCommands
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
class TallyWatchPresenter(
    private val repository: TallyRepository,
    private val gattManager: HaloGattManager,
    private val scope: CoroutineScope
) {
    private var lastPushedSignature: String = ""

    fun start() {
        // Throttled watch display repaint on state changes
        scope.launch {
            repository.state
                .sample(220L)
                .collect { state ->
                    if (state.connection == ConnectionState.CONNECTED && state.inputMode == InputMode.MUSIC) {
                        val sig = "${state.count}|${state.target}|${state.rounds}|${state.label}"
                        if (sig != lastPushedSignature) {
                            lastPushedSignature = sig
                            pushDisplay(state)
                        }
                    }
                }
        }

        // Immediate repaint when watch explicitly asks (id=192)
        scope.launch {
            repository.displaySyncRequests.collect { state ->
                if (state.connection == ConnectionState.CONNECTED) {
                    pushDisplay(state)
                }
            }
        }

        // Vibrate watch on milestone/round completion (id=161)
        scope.launch {
            repository.milestoneEvents.collect { state ->
                if (state.connection == ConnectionState.CONNECTED) {
                    gattManager.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.FIND_WEAR))
                }
            }
        }
    }

    fun pushDisplay(state: TallyState = repository.state.value) {
        val line1 = "Count: ${state.count}"
        val line2 = if (state.target > 0) "Target ${state.target} - R${state.rounds}" else "Rounds ${state.rounds}"
        gattManager.sendApricotProtobuf(
            SEWearCommands.syncMusicInfo(
                title = line1,
                playerName = state.label,
                artist = line2,
                curProgress = state.count,
                totalProgress = state.target.coerceAtLeast(1)
            )
        )
    }

    fun armShutterMode() {
        gattManager.sendApricotProtobuf(SEWearCommands.sendCameraMode(0))
    }
}
