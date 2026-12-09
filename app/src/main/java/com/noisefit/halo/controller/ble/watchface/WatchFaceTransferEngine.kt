package com.noisefit.halo.controller.ble.watchface

import com.noisefit.halo.controller.ble.HaloGattManager
import com.noisefit.halo.controller.domain.watchface.EncodedWatchFace
import com.noisefit.halo.controller.domain.watchface.Rgb565Encoder
import com.noisefit.halo.controller.proto.SEFunctionId
import com.noisefit.halo.controller.proto.SEWearCommands
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class TransferState {
    IDLE, PREPARING, NEGOTIATING, STREAMING, VERIFYING, INSTALLING, ACTIVATING, SUCCESS, FAILED, CANCELLED
}

data class TransferProgress(
    val state: TransferState = TransferState.IDLE,
    val bytesSent: Int = 0,
    val totalBytes: Int = Rgb565Encoder.EXPECTED_BYTES,
    val percent: Int = 0,
    val kbps: Float = 0f,
    val elapsedMs: Long = 0L,
    val etaSeconds: Int = 0,
    val message: String = "Ready"
)

class WatchFaceTransferEngine(
    private val gattManager: HaloGattManager,
    private val scope: CoroutineScope
) {
    private val _progress = MutableStateFlow(TransferProgress())
    val progress = _progress.asStateFlow()

    private var activeJob: Job? = null

    fun startUpload(
        face: EncodedWatchFace,
        slotId: String,
        activateAfter: Boolean,
        mtu: Int = 247
    ) {
        if (activeJob?.isActive == true) return
        val ui = gattManager.state.value
        if (!ui.connected) {
            _progress.value = TransferProgress(state = TransferState.FAILED, message = "Watch is not connected.")
            return
        }
        val batt = ui.battery
        if (batt != null && batt < 30) {
            _progress.value = TransferProgress(state = TransferState.FAILED, message = "Watch battery is $batt% (minimum 30% required).")
            return
        }
        if (face.rgb565Bytes.size != Rgb565Encoder.EXPECTED_BYTES) {
            _progress.value = TransferProgress(state = TransferState.FAILED, message = "Invalid image size: ${face.rgb565Bytes.size} bytes.")
            return
        }

        activeJob = scope.launch(Dispatchers.IO) {
            try {
                _progress.value = TransferProgress(state = TransferState.PREPARING, message = "Sending prepare upload (83)...")
                gattManager.sendApricotProtobuf(
                    SEWearCommands.prepareWatchFace(slotId, face.rgb565Bytes.size, isReplaceable = true)
                )
                delay(400L)

                _progress.value = TransferProgress(state = TransferState.STREAMING, message = "Streaming 450 KB to 16186f04...")
                val chunkSize = (mtu - 5).coerceIn(18, 242)
                val total = face.rgb565Bytes.size
                val startMs = System.currentTimeMillis()
                var offset = 0
                var lastUiMs = 0L

                while (offset < total) {
                    ensureActive()
                    if (!gattManager.state.value.connected) {
                        _progress.value = TransferProgress(
                            state = TransferState.FAILED,
                            message = "Upload interrupted. The watch face was not installed. Your current face is unchanged."
                        )
                        return@launch
                    }
                    val end = minOf(offset + chunkSize, total)
                    val slice = face.rgb565Bytes.copyOfRange(offset, end)
                    gattManager.sendApricotProtobuf(slice)
                    offset = end

                    val now = System.currentTimeMillis()
                    if (now - lastUiMs >= 100L || offset == total) {
                        lastUiMs = now
                        val elapsed = (now - startMs).coerceAtLeast(1L)
                        val kbps = (offset / 1024f) / (elapsed / 1000f)
                        val remBytes = total - offset
                        val eta = if (kbps > 0.1f) ((remBytes / 1024f) / kbps).toInt() else 0
                        _progress.update {
                            it.copy(
                                state = TransferState.STREAMING,
                                bytesSent = offset,
                                totalBytes = total,
                                percent = (offset * 100) / total,
                                kbps = kbps,
                                elapsedMs = elapsed,
                                etaSeconds = eta,
                                message = "Uploading ${(offset * 100) / total}% (${"%.1f".format(kbps)} KB/s)"
                            )
                        }
                    }
                    delay(12L)
                }

                _progress.update { it.copy(state = TransferState.INSTALLING, message = "Waiting for watch install...") }
                delay(1000L)

                if (activateAfter) {
                    _progress.update { it.copy(state = TransferState.ACTIVATING, message = "Activating watch face (81)...") }
                    gattManager.sendApricotProtobuf(SEWearCommands.setWatchFace(slotId))
                    delay(400L)
                    gattManager.sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.FIND_WEAR))
                }

                _progress.update { it.copy(state = TransferState.SUCCESS, percent = 100, message = "Watch face uploaded!") }
            } catch (_: CancellationException) {
                _progress.value = TransferProgress(state = TransferState.CANCELLED, message = "Upload cancelled. Previous face unchanged.")
            } catch (e: Exception) {
                _progress.value = TransferProgress(state = TransferState.FAILED, message = e.message ?: "Upload failed.")
            }
        }
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
    }

    fun reset() {
        _progress.value = TransferProgress()
    }
}
