package com.noisefit.halo.controller.proto

import com.noisefit.halo.controller.proto.SEWearCodec.bytesField
import com.noisefit.halo.controller.proto.SEWearCodec.concat
import com.noisefit.halo.controller.proto.SEWearCodec.stringField
import com.noisefit.halo.controller.proto.SEWearCodec.varintField
import java.util.Calendar
import java.util.TimeZone

object SEFunctionId {
    const val BINDING_CHECK = 17
    const val DEVICE_RESTART = 24
    const val DEVICE_SHUTDOWN = 26
    const val GET_DEVICE_INFO = 32
    const val GET_DEVICE_BATTERY_STATUS = 33
    const val SET_SYSTEM_TIME = 48
    const val SET_12_24_TIME_TYPE = 49
    const val GET_WORLD_CLOCK_INFO = 50
    const val SET_WORLD_CLOCK_INFO = 51
    const val SET_LANGUAGE_ID = 64
    const val GET_LANGUAGE_DETAILED = 65
    const val SET_UNIT_TYPE = 66
    const val SET_TEMPERATURE_TYPE = 67
    const val SET_USER_PROFILE = 68
    const val GET_USER_PROFILE = 70

    const val GET_WATCH_FACE_LIST = 80
    const val SET_WATCH_FACE = 81
    const val REMOVE_WATCH_FACE = 82
    const val PREPARE_INSTALL_WATCH_FACE = 83
    const val REPORT_INSTALL_WATCH_FACE_RESULT = 84
    const val REQUEST_DEVICE_WATCH_FACE_CONFIG = 85

    const val GET_SPORT_STATUS = 96
    const val SPORT_REQUEST = 97
    const val PHONE_SPORT_DATA = 98
    const val WEAR_SPORT_DATA = 99

    const val GET_FITNESS_TYPE_ID_LIST = 112
    const val REQUEST_FITNESS_TYPE_ID = 113
    const val CONFIRM_FITNESS_TYPE_ID = 115
    const val GET_FITNESS_SPORT_ID_LIST = 117
    const val REQUEST_FITNESS_SPORT_ID = 118

    const val HOURLY_WEATHER = 128
    const val FORECAST_WEATHER = 129
    const val REQUEST_WEATHER = 130
    const val REQUEST_PRESSURE = 132

    const val WEAR_SEND_FIND_PHONE = 160
    const val FIND_WEAR = 161
    const val PHONE_SEND_PHOTOGRAGH_MODE = 162
    const val WEAR_SEND_PHOTOGRAGH_MODE = 163
    const val PHONE_SEND_BASIC_DATA_REPORT = 164
    const val REPORT_BASIC_DATA = 165
    const val GET_WIDGET_LIST = 167
    const val GET_APPLICATION_LIST = 169
    const val PHONE_SEND_FIND_PHONE = 170

    const val SEND_SYSTEM_NOTIFICATION = 178
    const val SEND_APP_NOTIFICATION = 179
    const val SEND_CALL_STATE = 180
    const val GET_QUICK_REPLY_LIST = 181
    const val SET_QUICK_REPLY_LIST = 182
    const val SEND_QUICK_REPLY_MESSAGE = 183
    const val GET_CONTACTS_LIST = 184
    const val SET_CONTACTS_LIST = 185
    const val SET_SOS_CONTACTS = 187

    const val REQUEST_MUSIC_STATE = 192
    const val SEND_MUSIC_CMD = 193
    const val QUIT_MUSIC = 194
    const val SYNC_MUSIC_INFO = 195

    const val GET_WRIST_SCREEN = 208
    const val SET_WRIST_SCREEN = 209
    const val GET_HEART_RATE_MONITOR = 214
    const val SET_HEART_RATE_MONITOR = 215
    const val GET_SEDENTARY_REMINDER = 217
    const val SET_SEDENTARY_REMINDER = 218
    const val GET_CLOCK_LIST = 220
    const val SET_CLOCK_LIST = 221
    const val GET_DRINK_WATER_REMINDER = 226
    const val SET_DRINK_WATER_REMINDER = 227
    const val GET_DO_NOT_DISTURB_MODE = 229
    const val SET_DO_NOT_DISTURB_MODE = 230
    const val GET_VIBRATION_INTENSITY = 232
    const val SET_VIBRATION_INTENSITY = 233
    const val GET_POWER_SAVING = 235
    const val SET_POWER_SAVING = 236
    const val GET_INFORMATION_SCREEN_DISPLAY = 241
    const val SET_INFORMATION_SCREEN_DISPLAY = 242
    const val GET_SCREEN_SETTING = 247
    const val SET_SCREEN_SETTING = 248
    const val SET_CONTINUOUS_BLOOD_OXYGEN_SETTINGS = 499
    const val SET_REAL_TIME_HEART_RATE_SETTINGS = 731
    const val REPORT_REAL_TIME_HEART_RATE_DATA = 733
}

object SEWearCommands {

    fun simple(id: Int): ByteArray = varintField(1, id)

    fun setSystemTime(is12HourFormat: Boolean = false): ByteArray {
        val nowMs = System.currentTimeMillis()
        val nowSec = (nowMs / 1000L).toInt()
        val offsetMs = TimeZone.getDefault().getOffset(nowMs)
        // Firmware 1.3.0 stores timezone offset in 15-minute units (quarter-hours): (offsetMinutes * 4) / 60
        val offsetQuarters = Math.round(offsetMs / 900000.0).toInt()
        // Protobuf sint32 zigzag encoding: (n shl 1) xor (n shr 31)
        val zigzagOffset = (offsetQuarters shl 1) xor (offsetQuarters shr 31)
        val timeFormat = if (is12HourFormat) 1 else 0
        val timeSet = concat(
            varintField(1, nowSec),
            varintField(2, zigzagOffset),
            varintField(3, timeFormat)
        )
        return concat(varintField(1, SEFunctionId.SET_SYSTEM_TIME), bytesField(5, bytesField(1, timeSet)))
    }

    fun sendAppNotification(appName: String, pkgName: String, title: String, text: String): ByteArray {
        val appNotif = concat(
            stringField(1, appName),
            stringField(2, pkgName),
            stringField(3, title),
            stringField(4, text),
            stringField(5, "$title: $text")
        )
        return concat(varintField(1, SEFunctionId.SEND_APP_NOTIFICATION), bytesField(13, bytesField(2, appNotif)))
    }

    fun sendCallNotification(name: String, phone: String): ByteArray {
        val sysNotif = concat(varintField(1, 0), stringField(2, phone), stringField(3, name))
        return concat(varintField(1, SEFunctionId.SEND_SYSTEM_NOTIFICATION), bytesField(13, bytesField(1, sysNotif)))
    }

    fun sendCallState(state: Int): ByteArray =
        concat(varintField(1, SEFunctionId.SEND_CALL_STATE), bytesField(13, varintField(4, state)))

    fun syncMusicInfo(
        title: String,
        playerName: String,
        artist: String,
        curProgress: Int = 0,
        totalProgress: Int = 100,
        state: Int = 2
    ): ByteArray {
        val info = concat(
            varintField(1, state),
            stringField(2, title),
            stringField(3, playerName),
            stringField(4, artist),
            varintField(5, 10),
            varintField(6, 15),
            varintField(7, totalProgress),
            varintField(8, curProgress)
        )
        return concat(varintField(1, SEFunctionId.SYNC_MUSIC_INFO), bytesField(14, bytesField(1, info)))
    }

    fun sendCameraMode(mode: Int): ByteArray =
        concat(varintField(1, SEFunctionId.PHONE_SEND_PHOTOGRAGH_MODE), bytesField(12, varintField(2, mode)))

    fun setBasicDataReport(enable: Boolean): ByteArray =
        concat(varintField(1, SEFunctionId.PHONE_SEND_BASIC_DATA_REPORT), bytesField(12, varintField(3, if (enable) 0 else 1)))

    fun stopFindPhone(): ByteArray =
        concat(varintField(1, SEFunctionId.PHONE_SEND_FIND_PHONE), bytesField(12, varintField(1, 1)))

    fun setRealtimeHr(enable: Boolean, freq: Int = 1): ByteArray {
        val rt = concat(varintField(1, if (enable) 1 else 0), varintField(2, freq))
        return concat(varintField(1, SEFunctionId.SET_REAL_TIME_HEART_RATE_SETTINGS), bytesField(15, bytesField(38, rt)))
    }

    fun setWatchFace(id: String): ByteArray =
        concat(varintField(1, SEFunctionId.SET_WATCH_FACE), bytesField(7, stringField(2, id)))

    fun deleteWatchFace(id: String): ByteArray =
        concat(varintField(1, SEFunctionId.REMOVE_WATCH_FACE), bytesField(7, stringField(2, id)))

    fun prepareInstallWatchFace(id: String, sizeBytes: Int): ByteArray {
        val prep = concat(
            stringField(1, id),
            varintField(2, sizeBytes),
            varintField(3, sizeBytes),
            varintField(4, 1)
        )
        return concat(varintField(1, SEFunctionId.PREPARE_INSTALL_WATCH_FACE), bytesField(7, bytesField(4, prep)))
    }

    fun pushWeather(city: String, nowTemp: Int, lowTemp: Int, highTemp: Int, condId: Int, condName: String): ByteArray {
        val c = Calendar.getInstance()
        val seTime = concat(
            varintField(1, c.get(Calendar.YEAR)),
            varintField(2, c.get(Calendar.MONTH) + 1),
            varintField(3, c.get(Calendar.DAY_OF_MONTH)),
            varintField(4, c.get(Calendar.HOUR_OF_DAY)),
            varintField(5, c.get(Calendar.MINUTE)),
            varintField(6, c.get(Calendar.SECOND))
        )
        val wxId = concat(bytesField(1, seTime), stringField(2, city), stringField(3, city))
        val wxData = concat(
            varintField(1, nowTemp),
            varintField(2, lowTemp),
            varintField(3, highTemp),
            varintField(4, 50),
            varintField(5, condId),
            stringField(6, condName)
        )
        val hourly = concat(bytesField(1, wxId), bytesField(2, bytesField(1, wxData)))
        return concat(varintField(1, SEFunctionId.HOURLY_WEATHER), bytesField(10, bytesField(1, hourly)))
    }

    fun requestFitnessRecord(timeSec: Long, fnType: Int, isSport: Boolean = false): ByteArray {
        val cmd = if (isSport) SEFunctionId.REQUEST_FITNESS_SPORT_ID else SEFunctionId.REQUEST_FITNESS_TYPE_ID
        val ft = concat(varintField(1, timeSec), varintField(2, fnType))
        return concat(varintField(1, cmd), bytesField(9, bytesField(1, ft)))
    }

    /** Confirm (115) a fetched fitness record so the watch drops it from offline storage. */
    fun confirmFitnessRecord(timeSec: Long, fnType: Int): ByteArray {
        val ft = concat(varintField(1, timeSec), varintField(2, fnType))
        return concat(varintField(1, SEFunctionId.CONFIRM_FITNESS_TYPE_ID), bytesField(9, bytesField(1, ft)))
    }

    fun sportRequest(sportType: Int, state: Int): ByteArray {
        val ts = (System.currentTimeMillis() / 1000L).toInt()
        val req = concat(varintField(1, ts), varintField(2, sportType), varintField(3, state))
        return concat(varintField(1, SEFunctionId.SPORT_REQUEST), bytesField(8, bytesField(2, req)))
    }

    fun setVibration(level: Int): ByteArray =
        concat(varintField(1, SEFunctionId.SET_VIBRATION_INTENSITY), bytesField(15, varintField(9, level)))

    fun setScreenSetting(brightness: Int, durationSec: Int, doubleTap: Boolean): ByteArray {
        val scr = concat(
            varintField(1, brightness.coerceIn(1, 5)),
            varintField(2, 0),
            varintField(3, durationSec.coerceIn(5, 30)),
            varintField(4, if (doubleTap) 1 else 0)
        )
        return concat(varintField(1, SEFunctionId.SET_SCREEN_SETTING), bytesField(15, bytesField(14, scr)))
    }

    fun setAlarm(hour: Int, minute: Int, repeatMask: Int, label: String): ByteArray {
        val c = Calendar.getInstance()
        val t = concat(
            varintField(1, c.get(Calendar.YEAR)), varintField(2, c.get(Calendar.MONTH) + 1),
            varintField(3, c.get(Calendar.DAY_OF_MONTH)), varintField(4, hour),
            varintField(5, minute), varintField(6, 0)
        )
        val data = concat(bytesField(1, t), varintField(2, repeatMask), varintField(3, 1), stringField(5, label))
        val info = concat(varintField(1, 0), bytesField(2, data))
        return concat(varintField(1, SEFunctionId.SET_CLOCK_LIST), bytesField(15, bytesField(5, bytesField(1, info))))
    }

    fun setDnd(enable: Boolean, startH: Int = 22, startM: Int = 0, endH: Int = 7, endM: Int = 0): ByteArray {
        val st = concat(varintField(1, startH), varintField(2, startM))
        val et = concat(varintField(1, endH), varintField(2, endM))
        val dnd = concat(varintField(1, if (enable) 1 else 0), bytesField(2, st), bytesField(3, et), varintField(4, 1))
        return concat(varintField(1, SEFunctionId.SET_DO_NOT_DISTURB_MODE), bytesField(15, bytesField(8, dnd)))
    }

    fun setWristWake(enable: Boolean): ByteArray =
        concat(varintField(1, SEFunctionId.SET_WRIST_SCREEN), bytesField(15, bytesField(1, concat(varintField(1, if (enable) 1 else 0), varintField(4, 1)))))

    fun setSosContact(name: String, phone: String): ByteArray {
        val c = concat(stringField(1, name), stringField(2, phone), varintField(3, 1))
        val sos = concat(varintField(1, 1), bytesField(2, bytesField(1, c)), varintField(3, 1))
        return concat(varintField(1, SEFunctionId.SET_SOS_CONTACTS), bytesField(13, bytesField(9, sos)))
    }

    fun setQuickReplies(replies: List<String>): ByteArray {
        val items = replies.map { bytesField(1, stringField(1, it)) }.toTypedArray()
        return concat(varintField(1, SEFunctionId.SET_QUICK_REPLY_LIST), bytesField(13, bytesField(5, concat(*items))))
    }

    fun errorCodeName(code: Int): String = when (code) {
        0 -> "NO_ERROR"
        1 -> "NOT_SUPPORT"
        2 -> "DEPENDENCY_NOT_READY"
        3 -> "SET_FAILED"
        4 -> "PARAM_ERROR"
        else -> "UNKNOWN($code)"
    }
}
