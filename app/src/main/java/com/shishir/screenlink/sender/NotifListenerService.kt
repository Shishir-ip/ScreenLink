package com.shishir.screenlink.sender

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.shishir.screenlink.SessionBus

class NotifListenerService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName == packageName) return
        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence("android.title")?.toString() ?: sbn.packageName
        val text = extras.getCharSequence("android.text")?.toString() ?: ""
        SessionBus.sender.onNotification(title, text, sbn.packageName, sbn.id)
    }
}
