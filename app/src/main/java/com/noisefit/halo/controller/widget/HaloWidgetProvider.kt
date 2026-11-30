package com.noisefit.halo.controller.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.noisefit.halo.controller.R
import com.noisefit.halo.controller.ble.HaloBleService
import com.noisefit.halo.controller.data.HaloPreferences
import com.noisefit.halo.controller.ui.MainActivity

class HaloWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_TALLY_PLUS = "com.noisefit.halo.WIDGET_TALLY_PLUS"
        const val ACTION_RING_WATCH = "com.noisefit.halo.WIDGET_RING_WATCH"

        fun updateAll(context: Context, battery: Int? = null, connected: Boolean = false) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, HaloWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val prefs = HaloPreferences(context)
            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_halo)
                val battStr = battery?.let { "$it%" } ?: if (connected) "Live" else "Idle"
                views.setTextViewText(R.id.widget_batt, battStr)
                views.setTextViewText(R.id.widget_count, "${prefs.tallyCount} / ${prefs.tallyTarget}")
                views.setTextViewText(R.id.widget_sub, "Rounds: ${prefs.tallyRounds} - ${prefs.tallyLabel}")

                val openPi = PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_root, openPi)

                val plusIntent = Intent(context, HaloWidgetProvider::class.java).apply { action = ACTION_TALLY_PLUS }
                val plusPi = PendingIntent.getBroadcast(
                    context, 1, plusIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_btn_plus, plusPi)

                val ringIntent = Intent(context, HaloWidgetProvider::class.java).apply { action = ACTION_RING_WATCH }
                val ringPi = PendingIntent.getBroadcast(
                    context, 2, ringIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_btn_ring, ringPi)

                mgr.updateAppWidget(id, views)
            }
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val svc = HaloBleService.instance
        updateAll(context, svc?.gattManager?.state?.value?.battery, svc?.gattManager?.state?.value?.connected == true)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TALLY_PLUS -> {
                val svc = HaloBleService.instance
                if (svc != null) {
                    svc.stepTally(1)
                } else {
                    val prefs = HaloPreferences(context)
                    var next = prefs.tallyCount + 1
                    if (prefs.tallyTarget > 0 && next >= prefs.tallyTarget) {
                        prefs.tallyRounds += 1
                        next = 0
                    }
                    prefs.tallyCount = next
                }
                updateAll(context, svc?.gattManager?.state?.value?.battery, svc?.gattManager?.state?.value?.connected == true)
            }
            ACTION_RING_WATCH -> {
                val svcIntent = Intent(context, HaloBleService::class.java).apply {
                    action = HaloBleService.ACTION_RING_WATCH
                }
                ContextCompat.startForegroundService(context, svcIntent)
            }
        }
    }
}
