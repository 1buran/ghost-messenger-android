package com.ghost.messenger

import android.app.*
import android.content.Context
import android.net.nsd.NsdManager
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import ghost.Ghost

class P2PService : Service() {
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channelId = "p2p_service_channel"

        // 1. Create channel of notifications (Android 8.0+ only)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                channelId,
                "P2P Messenger Active",
                NotificationManager.IMPORTANCE_LOW
            )
            notificationManager.createNotificationChannel(channel)
        }

        // 2. Create a notification:
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("GHOST P2P")
            .setContentText("Link established")
            .setSmallIcon(android.R.drawable.ic_menu_share)
            .build()

        // 3. Start service
        startForeground(1, notification)

        // 4. Run Go-core in separate thread
        Thread {
            val httpPort = Ghost.startNode(filesDir.absolutePath)
            val p2pPort = Ghost.getP2PPort()
            val peerId = Ghost.getPeerID()

            val nsdManager = getSystemService(Context.NSD_SERVICE) as NsdManager
            GhostDiscovery(nsdManager).start(p2pPort.toInt(), peerId)
        }.start()

        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        Log.d("GHOST", "P2PService onDestroy, stopping Go node")
        Ghost.stopNode()
        super.onDestroy()
    }
}
