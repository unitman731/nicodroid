package org.nicotine_plus.nicodroid.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import org.nicotine_plus.nicodroid.R
import org.nicotine_plus.nicodroid.protocol.ConnectionState
import org.nicotine_plus.nicodroid.protocol.SlskClient
import org.nicotine_plus.nicodroid.protocol.TransferStatus
import org.nicotine_plus.nicodroid.ui.components.formatSpeed

class SlskForegroundService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        createChannel()
        startForeground(1001, buildNotification("Connecting to Soulseek..."))
        SlskClient.init(applicationContext)
        serviceScope.launch {
            SlskClient.state.collectLatest { st ->
                val activeDl = st.downloads.count { it.status == TransferStatus.TRANSFERRING }
                val text = when (st.connectionState) {
                    ConnectionState.DISCONNECTED -> "Offline"
                    ConnectionState.CONNECTING -> "Connecting to Soulseek..."
                    ConnectionState.CONNECTED -> {
                        if (activeDl > 0) {
                            "${st.userStatus.label} • ↓ ${formatSpeed(st.stats.downloadSpeed)} ($activeDl)"
                        } else {
                            "${st.userStatus.label} • ${st.config.username}"
                        }
                    }
                }
                val mgr = getSystemService(NotificationManager::class.java)
                mgr.notify(1001, buildNotification(text))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(
            "nicodroid_sync",
            "Nicotine+ Soulseek Service",
            NotificationManager.IMPORTANCE_LOW
        )
        mgr.createNotificationChannel(ch)
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, "nicodroid_sync")
            .setContentTitle("Nicotine+")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_nicotine_logo)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }
}
