package com.noisefit.halo.controller.data

import android.content.Context

class HaloPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("halo_prefs", Context.MODE_PRIVATE)

    var savedMac: String
        get() = prefs.getString("mac", "F5:FF:FF:21:80:D9") ?: "F5:FF:FF:21:80:D9"
        set(v) = prefs.edit().putString("mac", v).apply()

    var tallyCount: Int
        get() = prefs.getInt("tally_count", 0)
        set(v) = prefs.edit().putInt("tally_count", v).apply()

    var tallyRounds: Int
        get() = prefs.getInt("tally_rounds", 0)
        set(v) = prefs.edit().putInt("tally_rounds", v).apply()

    var tallyTarget: Int
        get() = prefs.getInt("tally_target", 108)
        set(v) = prefs.edit().putInt("tally_target", v).apply()

    var tallyLabel: String
        get() = prefs.getString("tally_label", "Tally Counter") ?: "Tally Counter"
        set(v) = prefs.edit().putString("tally_label", v).apply()

    var tallyMusicMode: Boolean
        get() = prefs.getBoolean("tally_music", false)
        set(v) = prefs.edit().putBoolean("tally_music", v).apply()

    var notificationRelayEnabled: Boolean
        get() = prefs.getBoolean("notif_relay", true)
        set(v) = prefs.edit().putBoolean("notif_relay", v).apply()

    var weatherCity: String
        get() = prefs.getString("wx_city", "Jaipur") ?: "Jaipur"
        set(v) = prefs.edit().putString("wx_city", v).apply()

    /** User explicitly disconnected; honor it across restarts (safety valve vs auto-reconnect loops). */
    var autoConnectEnabled: Boolean
        get() = prefs.getBoolean("auto_connect", true)
        set(v) = prefs.edit().putBoolean("auto_connect", v).apply()

    /** Timestamp ms of the last health sync (112 listing) kickoff. */
    var lastHealthSyncMs: Long
        get() = prefs.getLong("last_health_sync_ms", 0L)
        set(v) = prefs.edit().putLong("last_health_sync_ms", v).apply()

    /** Set once the user has been asked to whitelist us for battery (avoid nagging every launch). */
    var batteryWhitelistRequested: Boolean
        get() = prefs.getBoolean("batt_whitelist_req", false)
        set(v) = prefs.edit().putBoolean("batt_whitelist_req", v).apply()

    /** Chant reminder: vibrate the watch every 5 minutes while enabled. */
    var chantReminderEnabled: Boolean
        get() = prefs.getBoolean("chant_reminder_enabled", false)
        set(v) = prefs.edit().putBoolean("chant_reminder_enabled", v).apply()

    /** Wall-clock ms of the last chant buzz (for "next buzz in m:ss" UI). */
    var lastChantBuzzMs: Long
        get() = prefs.getLong("last_chant_buzz_ms", 0L)
        set(v) = prefs.edit().putLong("last_chant_buzz_ms", v).apply()

    /** Total chant buzzes sent this install. */
    var chantBuzzCount: Int
        get() = prefs.getInt("chant_buzz_count", 0)
        set(v) = prefs.edit().putInt("chant_buzz_count", v).apply()
}
