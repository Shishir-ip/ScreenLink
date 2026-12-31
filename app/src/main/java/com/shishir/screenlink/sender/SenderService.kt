package com.shishir.screenlink.sender

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjectionManager
import android.os.IBinder
import android.os.PowerManager
import com.shishir.screenlink.MainActivity
import com.shishir.screenlink.R
import com.shishir.screenlink.SessionBus
import kotlinx.coroutines.launch

class SenderService : Service() {

    companion object {
        const val CHANNEL = "screenlink_stream"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"
        const val EXTRA_HOST = "host"
        const val EXTRA_PORT = "port"
        const val EXTRA_PIN = "pin"

        fun start(context: Context, resultCode: Int, data: Intent, host: String, port: Int, pin: String) {
            val i = Intent(context, SenderService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_RESULT_DATA, data)
                .putExtra(EXTRA_HOST, host)
                .putExtra(EXTRA_PORT, port)
                .putExtra(EXTRA_PIN, pin)
            context.startForegroundService(i)
        }
    }

    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) { stopSelf(); return START_NOT_STICKY }
        createChannel()
        startForeground(1, buildNotification("Connecting…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val data: Intent? = intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        val host = intent.getStringExtra(EXTRA_HOST) ?: ""
        val port = intent.getIntExtra(EXTRA_PORT, 47821)
        val pin = intent.getStringExtra(EXTRA_PIN) ?: ""
        if (data == null || host.isEmpty()) { stopSelf(); return START_NOT_STICKY }

        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mpm.getMediaProjection(resultCode, data)
        if (projection == null) { stopSelf(); return START_NOT_STICKY }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "screenlink:send").apply {
            setReferenceCounted(false)
            acquire(4 * 60 * 60 * 1000L)
        }

        SessionBus.sender.start(host, port, pin, projection)

        SessionBus.scope.launch {
            SessionBus.sender.state.collect { st ->
                val text = when (st) {
                    is SenderState.Streaming -> "Casting to ${st.name} · ${st.width}×${st.height}"
                    is SenderState.Connecting -> "Connecting to ${st.name}…"
                    is SenderState.Reconnecting -> "Reconnecting to ${st.name}…"
                    is SenderState.Error -> "Error: ${st.message}"
                    SenderState.Idle -> null
                }
                if (text == null) {
                    stopSelf()
                } else {
                    val nm = getSystemService(NotificationManager::class.java)
                    nm.notify(1, buildNotification(text))
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Screen casting", NotificationManager.IMPORTANCE_LOW)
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
        SessionBus.sender.stop()
        try { wakeLock?.release() } catch (_: Exception) {}
        wakeLock = null
        super.onDestroy()
    }
}
