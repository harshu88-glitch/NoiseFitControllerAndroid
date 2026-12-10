package com.noisefit.halo.controller.ble

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Infinix/XOS survival layer. Mirrors the stock NoiseFit app's proven strategy
 * (from RE of ConnectionService): 20s in-process watchdog + ~5min keepalive alarm
 * + restart hooks on task-removed/destroy + boot receiver. Without battery
 * whitelisting XOS kills background BLE services aggressively; we prompt once
 * from MainActivity and keep restarting via alarms meanwhile.
 */
object HaloKeepAlive {
    const val ACTION_KEEPALIVE = "com.noisefit.halo.KEEPALIVE"
    const val ACTION_WATCHDOG = "com.noisefit.halo.WATCHDOG"

    private const val KEEPALIVE_REQUEST = 8285
    private const val RESTART_REQUEST = 8286
    private const val WATCHDOG_MS = 20_000L
    private const val KEEPALIVE_MS = 5 * 60 * 1000L

    fun isBatteryWhitelisted(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    fun batteryWhitelistIntent(context: Context): Intent =
        Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
            data = android.net.Uri.parse("package:${context.packageName}")
        }

    /** (Re)schedule the ~5min repeating keepalive alarm that pokes the service via [AlarmReceiver]. */
    fun scheduleKeepAlive(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, KEEPALIVE_REQUEST,
            Intent(context, AlarmReceiver::class.java).setAction(ACTION_KEEPALIVE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setInexactRepeating(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + KEEPALIVE_MS, KEEPALIVE_MS, pi)
        } catch (_: SecurityException) {
            // SCHEDULE_EXACT_ALARM denied etc. — inexact path still best-effort.
        }
    }

    /** One-shot restart used by onTaskRemoved/onDestroy: service comes back ~1s (or 3s post-kill). */
    fun scheduleRestart(context: Context, delayMs: Long = 1_000L) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, RESTART_REQUEST,
            Intent(context, AlarmReceiver::class.java).setAction(ACTION_WATCHDOG),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val trigger = System.currentTimeMillis() + delayMs
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
            } else {
                am.set(AlarmManager.RTC_WAKEUP, trigger, pi)
            }
        } catch (_: Exception) {
            try { am.set(AlarmManager.RTC_WAKEUP, trigger, pi) } catch (_: Exception) {}
        }
    }

    fun cancelAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        listOf(KEEPALIVE_REQUEST, RESTART_REQUEST).forEach { req ->
            val pi = PendingIntent.getBroadcast(
                context, req,
                Intent(context, AlarmReceiver::class.java),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            pi?.let { am.cancel(it); it.cancel() }
        }
    }
}

/** Fires from keepalive/restart alarms; (re)starts [HaloBleService] in the foreground. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val svc = Intent(context, HaloBleService::class.java)
        try {
            ContextCompat.startForegroundService(context, svc)
        } catch (_: Exception) {
            // Android 12+ FGS-from-background restrictions: keepalive alarm receivers are
            // exempt-ish (exact alarm broadcast counts as user-visible enough on most OEMs),
            // but if start is denied the next alarm tick / boot receiver retries.
        }
        HaloKeepAlive.scheduleKeepAlive(context)
    }
}

/** Bring the BLE service (and last saved MAC auto-connect) back after reboot / package replace. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON"
        ) return
        try {
            ContextCompat.startForegroundService(context, Intent(context, HaloBleService::class.java))
        } catch (_: Exception) {
        }
        HaloKeepAlive.scheduleKeepAlive(context)
    }
}

/**
 * In-service watchdog: every 20s (same cadence as stock ConnectionService) checks
 * that we are connected and reconnects to the saved MAC if dropped silently.
 * No-op when user explicitly disconnected ([HaloPreferences.autoConnectEnabled] = false).
 */
class HaloWatchdog(
    private val context: Context,
    private val scope: CoroutineScope,
    private val gattManager: HaloGattManager,
    private val isAutoConnectEnabled: () -> Boolean,
    private val savedMac: () -> String,
    private val onPing: () -> Unit = {}
) {
    private var job: Job? = null

    fun start() {
        job?.cancel()
        job = scope.launch(Dispatchers.IO) {
            while (true) {
                delay(WATCHDOG_MS)
                try {
                    onPing()
                    if (isAutoConnectEnabled() && !gattManager.state.value.connected) {
                        gattManager.connect(savedMac(), autoConnect = true)
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    // Local alias so the constant above stays single-sourced without extra imports churn.
    private companion object { const val WATCHDOG_MS = 20_000L }
}
