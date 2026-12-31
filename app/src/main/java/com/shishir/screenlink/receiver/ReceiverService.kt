package com.shishir.screenlink.receiver

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import com.shishir.screenlink.MainActivity
import com.shishir.screenlink.R
import com.shishir.screenlink.SessionBus
import com.shishir.screenlink.data.Prefs
import kotlinx.coroutines.launch

class ReceiverService : Service() {

    companion object {
        const val CHANNEL = "screenlink_receive"

        fun start(context: Context) {
            context.startForegroundService(Intent(context, ReceiverService::class.java))
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        createChannel()
        startForeground(2, buildNotification("Ready to receive"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "screenlink:receive").apply {
            setReferenceCounted(false)
            acquire(4 * 60 * 60 * 1000L)
        }

        SessionBus.receiver.startServer()
        if (Prefs.discoverable.value) {
            SessionBus.discovery.register(Prefs.deviceName.value, com.shishir.screenlink.core.Proto.PORT)
        }

        SessionBus.scope.launch {
            SessionBus.receiver.state.collect { st ->
                val text = when (st) {
                    is ReceiverState.Streaming -> "Receiving from ${st.name}"
                    ReceiverState.Waiting -> "Ready to receive · PIN ${Prefs.receiverPin.value}"
                    is ReceiverState.Error -> st.message
                    ReceiverState.Off -> null
                }
                if (text == null) stopSelf()
                else getSystemService(NotificationManager::class.java).notify(2, buildNotification(text))
            }
        }
        SessionBus.scope.launch {
            Prefs.discoverable.collect { on ->
                if (on && SessionBus.receiver.state.value !is ReceiverState.Off) {
                    SessionBus.discovery.register(Prefs.deviceName.value, com.shishir.screenlink.core.Proto.PORT)
                } else {
                    SessionBus.discovery.unregister()
                }
            }
        }
        return START_STICKY
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Screen receiving", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun buildNotification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_logo)
            .setContentTitle("ScreenLink")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        SessionBus.receiver.stopServer()
        SessionBus.discovery.unregister()
        SessionBus.hotspot.stop()
        SessionBus.wifiDirect.stop()
        try { wakeLock?.release() } catch (_: Exception) {}
        wakeLock = null
        super.onDestroy()
    }
}
