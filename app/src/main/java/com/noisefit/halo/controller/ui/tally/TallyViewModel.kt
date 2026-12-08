package com.noisefit.halo.controller.ui.tally

import com.noisefit.halo.controller.ble.HaloBleService
import com.noisefit.halo.controller.domain.tally.InputMode
import com.noisefit.halo.controller.domain.tally.TallyState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class TallyViewModel(private val service: HaloBleService?) {

    val state: StateFlow<TallyState> =
        service?.tallyRepository?.state ?: MutableStateFlow(TallyState())

    fun increment() = service?.tallyRepository?.increment("PHONE")
    fun decrement() = service?.tallyRepository?.decrement("PHONE")
    fun reset() = service?.tallyRepository?.reset("PHONE_RESET")
    fun togglePause() = service?.tallyRepository?.togglePause()
    fun setTarget(target: Int) = service?.tallyRepository?.setTarget(target)
    fun setLabel(label: String) = service?.tallyRepository?.setLabel(label)
    fun setStep(step: Int) = service?.tallyRepository?.setStep(step)

    fun setInputMode(mode: InputMode) {
        service?.tallyRepository?.setInputMode(mode)
        if (mode == InputMode.SHUTTER) {
            service?.tallyPresenter?.armShutterMode()
        } else {
            service?.tallyPresenter?.pushDisplay()
        }
    }

    fun pushToWatch() {
        service?.tallyPresenter?.pushDisplay()
    }
}
