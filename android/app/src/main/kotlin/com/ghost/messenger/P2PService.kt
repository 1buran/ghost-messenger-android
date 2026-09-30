package com.ghost.messenger

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.nsd.NsdManager
import android.net.wifi.WifiManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Process
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import ghost.Ghost

/**
 * Keeps the messenger node alive while the UI is not visible.
 *
 * The service owns the node: it starts it, hands the loopback port the WebView
 * connects to out through [P2PService.observePort] and stops the node when it
 * goes away. The activity never touches the core, so a slow node boot cannot
 * delay [startForeground] past the few seconds the system allows it.
 *
 * The node cannot be brought back up inside a live process — `Ghost.startNode`
 * is guarded by `sync.Once` and `Ghost.stopNode` does not close the loopback
 * listener — so this service is also the app's off switch: when it dies, the
 * process dies with it and the next start is cold.
 */
class P2PService : Service() {

    companion object {
        private const val TAG = "GHOST"
        private const val CHANNEL_ID = "p2p_service_channel"
        private const val NOTIFICATION_ID = 1
        private const val OPEN_REQUEST = 10
        private const val EXIT_REQUEST = 11

        /** Tapping the notification action asks the service to shut the app down. */
        const val ACTION_EXIT = "com.ghost.messenger.action.EXIT"
    }

    inner class LocalBinder : Binder() {
        val service: P2PService get() = this@P2PService
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var started = false

    /** `null` while the node is booting; a non-positive value is a failure. */
    @Volatile private var port: Int? = null
    private var portListener: ((Int) -> Unit)? = null

    private var multicastLock: WifiManager.MulticastLock? = null
    private var discovery: GhostDiscovery? = null

    /**
     * Delivers the loopback port as soon as the node knows it; a non-positive
     * port means the node failed to start. A late caller (an activity rebuilt
     * while the node is already up) gets the port right away.
     */
    fun observePort(onPort: (Int) -> Unit) {
        portListener = onPort
        port?.let(onPort)
    }

    override fun onCreate() {
        super.onCreate()
        createChannel()
        acquireMulticastLock()
        // Promote to foreground here and not in onStartCommand: the service may
        // also be created by a plain bind, and the notification has to be up
        // before the node boot starts, not after it.
        showForeground("Starting…")
        bootNode()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_EXIT) {
            Log.d(TAG, "exit requested from the notification")
            stopSelf()
        }

        // Not sticky on purpose: the node is a singleton of the process and
        // resurrecting the service without the UI would leave a half-dead app.
        return START_NOT_STICKY
    }

    /** Brings the node up once, on a thread of its own. */
    private fun bootNode() {
        if (started) return
        started = true

        Thread {
            // gomobile exposes the Go ints as Long, the ports fit in an Int.
            val httpPort = Ghost.startNode(filesDir.absolutePath).toInt()
            val p2pPort = Ghost.getP2PPort().toInt()
            val peerId = Ghost.getPeerID()
            Log.d(TAG, "node started: http=$httpPort p2p=$p2pPort peer=$peerId")

            port = httpPort
            mainHandler.post {
                portListener?.invoke(httpPort)
                showForeground(if (httpPort > 0) "Node is running" else "Node failed to start")
            }

            if (httpPort <= 0) {
                Log.e(TAG, "node did not come up, the WebView has nothing to load")
                return@Thread
            }
            if (p2pPort > 0 && peerId.isNotEmpty()) {
                startDiscovery(p2pPort, peerId)
            }
        }.start()
    }

    /** The user swiped the task away: this is an exit, not a background pause. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.d(TAG, "task removed, stopping the node")
        stopSelf()
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy, stopping the node")
        stopForeground(STOP_FOREGROUND_REMOVE)
        discovery?.stop()
        discovery = null
        Ghost.stopNode()
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null
        super.onDestroy()

        // A live process without the node cannot serve the app: startNode() is a
        // sync.Once and stopNode() leaves the HTTP listener bound, so a relaunch
        // in this process would sit on a blank WebView. End it with the service.
        Process.killProcess(Process.myPid())
    }

    private fun startDiscovery(port: Int, peerId: String) {
        val nsdManager = getSystemService(Context.NSD_SERVICE) as NsdManager
        discovery = GhostDiscovery(nsdManager).also { it.start(port, peerId) }
    }

    /**
     * mDNS is multicast and the Wi-Fi stack drops it while the screen is off and
     * the app is idle; the lock has to be held for as long as the node lives.
     * Not reference counted: the lock belongs to the service, not to a caller.
     */
    private fun acquireMulticastLock() {
        val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wifiManager.createMulticastLock("ghost_mdns").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Messenger node",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the peer-to-peer node reachable in the background"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun showForeground(text: String) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            buildNotification(text),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        )
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this,
            OPEN_REQUEST,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val exit = PendingIntent.getService(
            this,
            EXIT_REQUEST,
            Intent(this, P2PService::class.java).setAction(ACTION_EXIT),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ghost)
            .setContentTitle("Ghost Messenger")
            .setContentText(text)
            .setContentIntent(open)
            .addAction(0, "Exit", exit)
            .setOngoing(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
}
