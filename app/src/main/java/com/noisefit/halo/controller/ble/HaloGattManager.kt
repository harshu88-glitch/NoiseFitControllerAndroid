package com.noisefit.halo.controller.ble

import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.os.Build
import com.noisefit.halo.controller.proto.ProtoNode
import com.noisefit.halo.controller.proto.SEFunctionId
import com.noisefit.halo.controller.proto.SEWearCodec
import com.noisefit.halo.controller.proto.SEWearCommands
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class HaloUiState(
    val connected: Boolean = false,
    val deviceName: String = "Disconnected",
    val battery: Int? = null,
    val charging: Int = 0,
    val heartRate: Int? = null,
    val spo2: Int? = null,
    val stress: Int? = null,
    val steps: Int? = null,
    val watchFaces: List<Pair<String, Int>> = emptyList(),
    val fitnessSummaries: List<String> = emptyList(),
    val logs: List<String> = listOf("[System] Halo BLE Manager initialized")
)

@SuppressLint("MissingPermission")
class HaloGattManager(
    private val context: Context,
    private val onWatchEvent: (id: Int, node: ProtoNode, raw: ByteArray) -> Unit
) {
    companion object {
        val SVC_PROTO: UUID = UUID.fromString("16186f00-0000-1000-8000-00807f9b34fb")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        val CTRL_ACK_READY = byteArrayOf(0x00, 0x00, 0x01, 0x01, 0x00, 0x00)
        val CTRL_ACK_DONE = byteArrayOf(0x00, 0x00, 0x01, 0x00, 0x00, 0x00)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val txMutex = Mutex()
    private val gattWriteMutex = Mutex()
    private val _state = MutableStateFlow(HaloUiState())
    val state = _state.asStateFlow()

    private var gatt: BluetoothGatt? = null
    private val charsByShort = ConcurrentHashMap<String, BluetoothGattCharacteristic>()

    @Volatile private var pendingChunks: List<ByteArray> = emptyList()
    @Volatile private var awaitingChunkAck = false
    private var txDoneDeferred: CompletableDeferred<Unit>? = null
    private var gattWriteDeferred: CompletableDeferred<Unit>? = null

    private var rxExpectedChunks = 0
    private val rxChunks = ConcurrentHashMap<Int, ByteArray>()

    fun log(msg: String) {
        _state.update { it.copy(logs = (it.logs + msg).takeLast(120)) }
    }

    fun connect(address: String, autoConnect: Boolean = true) {
        val mgr = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val adapter = mgr.adapter ?: return log("Bluetooth unavailable")
        val device = adapter.getRemoteDevice(address)
        disconnect()
        log("Connecting GATT to $address (autoConnect=$autoConnect)...")
        gatt = device.connectGatt(context, autoConnect, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    fun disconnect() {
        gatt?.close()
        gatt = null
        charsByShort.clear()
        _state.update { it.copy(connected = false, deviceName = "Disconnected") }
    }

    fun sendApricotProtobuf(protoBytes: ByteArray) {
        scope.launch {
            txMutex.withLock {
                val mtuPayload = 18
                val total = maxOf(1, (protoBytes.size + mtuPayload - 1) / mtuPayload)
                val chunks = (0 until total).map { i ->
                    val start = i * mtuPayload
                    val end = minOf(protoBytes.size, start + mtuPayload)
                    val seq = i + 1
                    ByteArray(2 + (end - start)).apply {
                        this[0] = (seq and 0xFF).toByte()
                        this[1] = ((seq ushr 8) and 0xFF).toByte()
                        System.arraycopy(protoBytes, start, this, 2, end - start)
                    }
                }
                pendingChunks = chunks
                val done = CompletableDeferred<Unit>()
                txDoneDeferred = done
                awaitingChunkAck = true

                val hdr = byteArrayOf(0x00, 0x00, 0x00, 0x00, (total and 0xFF).toByte(), ((total ushr 8) and 0xFF).toByte())
                writeRaw("16186f02", hdr)
                withTimeoutOrNull(2500L) { done.await() }
                txDoneDeferred = null
                awaitingChunkAck = false
            }
        }
    }

    private suspend fun writeRaw(charShort: String, bytes: ByteArray) {
        val g = gatt ?: return
        val ch = charsByShort[charShort] ?: return log("Missing char $charShort")
        log("-> TX [$charShort]: ${SEWearCodec.toHex(bytes)}")
        gattWriteMutex.withLock {
            val done = CompletableDeferred<Unit>()
            gattWriteDeferred = done
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                g.writeCharacteristic(ch, bytes, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
            } else {
                @Suppress("DEPRECATION")
                ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                @Suppress("DEPRECATION")
                ch.value = bytes
                @Suppress("DEPRECATION")
                g.writeCharacteristic(ch)
            }
            withTimeoutOrNull(600L) { done.await() }
            gattWriteDeferred = null
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                log("GATT Connected! Discovering services...")
                _state.update { it.copy(deviceName = g.device.name ?: g.device.address) }
                g.discoverServices()
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                log("Watch disconnected (status=$status)")
                charsByShort.clear()
                _state.update { it.copy(connected = false, deviceName = "Disconnected") }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) return log("Service discovery failed: $status")
            val svc = g.getService(SVC_PROTO) ?: return log("Service 16186f00 not found!")
            scope.launch {
                for (ch in svc.characteristics) {
                    val shortId = ch.uuid.toString().substring(0, 8)
                    charsByShort[shortId] = ch
                    if ((ch.properties and (BluetoothGattCharacteristic.PROPERTY_NOTIFY or BluetoothGattCharacteristic.PROPERTY_INDICATE)) != 0) {
                        g.setCharacteristicNotification(ch, true)
                        ch.getDescriptor(CCCD_UUID)?.let { desc ->
                            gattWriteMutex.withLock {
                                val d = CompletableDeferred<Unit>()
                                gattWriteDeferred = d
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    g.writeDescriptor(desc, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                                } else {
                                    @Suppress("DEPRECATION")
                                    desc.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                                    @Suppress("DEPRECATION")
                                    g.writeDescriptor(desc)
                                }
                                withTimeoutOrNull(800L) { d.await() }
                                gattWriteDeferred = null
                            }
                        }
                        log("✓ Listening [$shortId]")
                    }
                }
                _state.update { it.copy(connected = true) }
                log("Ready! Apricot 2-step active. Requesting MTU 247...")
                g.requestMtu(247)
                sendApricotProtobuf(SEWearCommands.setSystemTime())
                sendApricotProtobuf(SEWearCommands.simple(SEFunctionId.GET_DEVICE_BATTERY_STATUS))
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            log("MTU negotiated: $mtu (status=$status, usable=${mtu - 5}B)")
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            gattWriteDeferred?.complete(Unit)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            gattWriteDeferred?.complete(Unit)
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic) {
            val valBytes = ch.value ?: return
            handleNotification(ch.uuid.toString().substring(0, 8), valBytes)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, ch: BluetoothGattCharacteristic, value: ByteArray) {
            handleNotification(ch.uuid.toString().substring(0, 8), value)
        }
    }

    private fun handleNotification(charShort: String, bytes: ByteArray) {
        log("<- RX [$charShort]: ${SEWearCodec.toHex(bytes)}")
        if (charShort == "16186f02" && bytes.size >= 6 && bytes[0].toInt() == 0 && bytes[1].toInt() == 0) {
            if (bytes[2].toInt() == 1 && bytes[3].toInt() == 1 && awaitingChunkAck) {
                awaitingChunkAck = false
                scope.launch {
                    for ((idx, chunk) in pendingChunks.withIndex()) {
                        writeRaw("16186f02", chunk)
                        if (idx + 1 < pendingChunks.size) delay(15)
                    }
                    pendingChunks = emptyList()
                }
            } else if (bytes[2].toInt() == 1 && (bytes[3].toInt() == 0 || bytes[3].toInt() == 2)) {
                txDoneDeferred?.complete(Unit)
            }
        } else if (charShort == "16186f01" && bytes.size >= 2) {
            val seq = (bytes[0].toInt() and 0xFF) or ((bytes[1].toInt() and 0xFF) shl 8)
            if (seq == 0 && bytes.size >= 6 && bytes[2].toInt() == 0 && bytes[3].toInt() == 0) {
                rxExpectedChunks = (bytes[4].toInt() and 0xFF) or ((bytes[5].toInt() and 0xFF) shl 8)
                rxChunks.clear()
                scope.launch { writeRaw("16186f01", CTRL_ACK_READY) }
            } else if (seq >= 1) {
                rxChunks[seq] = bytes.copyOfRange(2, bytes.size)
                if (rxExpectedChunks > 0 && rxChunks.size >= rxExpectedChunks) {
                    val out = (1..rxExpectedChunks).mapNotNull { rxChunks[it] }
                    val totalSize = out.sumOf { it.size }
                    val full = ByteArray(totalSize)
                    var off = 0
                    for (part in out) {
                        System.arraycopy(part, 0, full, off, part.size)
                        off += part.size
                    }
                    rxExpectedChunks = 0
                    scope.launch { writeRaw("16186f01", CTRL_ACK_DONE) }
                    dispatchDecoded(full)
                }
            }
        }
    }

    private fun dispatchDecoded(full: ByteArray) {
        val node = SEWearCodec.decode(full)
        val id = node.getIntOrNull(1) ?: return
        val err = node.getIntOrNull(100)
        if (err != null && err != 0) log("⚠️ CMD $id -> ${SEWearCommands.errorCodeName(err)}")

        when (id) {
            SEFunctionId.GET_DEVICE_BATTERY_STATUS -> {
                val bp = node.getMsg(4)?.getMsg(2)
                bp?.getIntOrNull(1)?.let { pct ->
                    _state.update { it.copy(battery = pct, charging = bp.getIntOrNull(2) ?: 0) }
                }
            }
            SEFunctionId.REPORT_BASIC_DATA -> {
                val bd = node.getMsg(12)?.getMsg(4)
                if (bd != null) {
                    _state.update {
                        it.copy(
                            steps = bd.getIntOrNull(1) ?: it.steps,
                            heartRate = bd.getIntOrNull(4) ?: it.heartRate,
                            spo2 = bd.getIntOrNull(5) ?: it.spo2,
                            stress = bd.getIntOrNull(13) ?: it.stress
                        )
                    }
                }
            }
            SEFunctionId.REPORT_REAL_TIME_HEART_RATE_DATA -> {
                node.getMsg(15)?.getMsg(39)?.getIntOrNull(2)?.let { hr ->
                    _state.update { it.copy(heartRate = hr) }
                }
            }
            SEFunctionId.GET_WATCH_FACE_LIST -> {
                val items = node.getMsg(7)?.getMsg(1)?.getMsgList(1).orEmpty().map {
                    (it.getStr(1) ?: "") to (it.getIntOrNull(2) ?: 0)
                }
                _state.update { it.copy(watchFaces = items) }
            }
            SEFunctionId.GET_FITNESS_TYPE_ID_LIST -> {
                val items = node.getMsg(9)?.getMsg(2)?.getMsgList(1).orEmpty()
                log("📋 Watch holds ${items.size} fitness record(s)")
                items.take(8).forEach { item ->
                    val t = item.getInt(1) ?: 0L
                    val fn = item.getIntOrNull(2) ?: 0
                    sendApricotProtobuf(SEWearCommands.requestFitnessRecord(t, fn, false))
                }
            }
            SEFunctionId.REQUEST_FITNESS_TYPE_ID -> {
                val fit = node.getMsg(9) ?: return
                val line = when {
                    fit.getMsg(4) != null -> "🚶 Daily Steps=${fit.getMsg(4)?.getIntOrNull(9)}"
                    fit.getMsg(5) != null -> {
                        val s = fit.getMsg(5)!!
                        "😴 Sleep ${s.getIntOrNull(4)}m Score=${s.getIntOrNull(5)}"
                    }
                    fit.getMsg(6) != null -> "❤️ HR Max=${fit.getMsg(6)?.getIntOrNull(4)} Min=${fit.getMsg(6)?.getIntOrNull(5)}"
                    else -> "📊 Fitness payload synced"
                }
                _state.update { it.copy(fitnessSummaries = (it.fitnessSummaries + line).takeLast(30)) }
            }
        }
        onWatchEvent(id, node, full)
    }
}
