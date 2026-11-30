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
}
