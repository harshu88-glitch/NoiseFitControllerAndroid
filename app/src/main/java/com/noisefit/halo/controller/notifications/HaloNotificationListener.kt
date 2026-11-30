package com.noisefit.halo.controller.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.noisefit.halo.controller.ble.HaloBleService
import com.noisefit.halo.controller.proto.SEWearCommands

class HaloNotificationListener : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val svc = HaloBleService.instance ?: return
        if (!svc.prefs.notificationRelayEnabled) return
        val pkg = sbn?.packageName ?: return
        if (pkg == packageName) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() } ?: return
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

        val appName = when (pkg) {
            "com.whatsapp" -> "WhatsApp"
            "org.telegram.messenger" -> "Telegram"
            "com.google.android.gm" -> "Gmail"
            "com.instagram.android" -> "Instagram"
            else -> pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
        svc.gattManager.sendApricotProtobuf(SEWearCommands.sendAppNotification(appName, pkg, title, text))
    }
}
