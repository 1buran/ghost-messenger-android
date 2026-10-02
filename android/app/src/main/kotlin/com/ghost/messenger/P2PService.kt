package com.ghost.messenger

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
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import ghost.Ghost
import ghost.AndroidMessageListener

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
 *
 * The service is also what turns an incoming message into a notification: the
 * node announces every accepted message through [AndroidMessageListener], and
 * the announcement has to reach the shade whether or not the WebView is alive.
 */
class P2PService : Service() {

    companion object {
        private const val TAG = "GHOST"
    }

    inner class LocalBinder : Binder() {
        val service: P2PService get() = this@P2PService
    }

    /**
     * The app half of the incoming-message hook. The node calls it from the
     * goroutines that handle messages, so it only hands the message to the main
     * thread and returns: a notification must never block the node.
     */
    private inner class NodeListener : AndroidMessageListener {
        override fun onIncomingMessage(alias: String, text: String, peer: String) {
            // Qualified on purpose: an unqualified call here would resolve to
            // this very method and the message would never reach the service.
            mainHandler.post { this@P2PService.showIncomingMessage(alias, text, peer) }
        }
    }

    private val binder = LocalBinder()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val nodeListener = NodeListener()

    /** Set while an activity is on screen; the UI shows the message itself then. */
    private var uiVisible = false

    /** Ids of the message notifications in the shade, one per conversation. */
    private val postedMessages = mutableSetOf<Int>()

    @Volatile private var started = false
    @Volatile private var shuttingDown = false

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

    /**
     * The activity is or is no longer on screen. Called from the UI thread, which
     * is also where [showIncomingMessage] runs, so the flag and the posted ids
     * need no synchronization. A message that lands while the UI is visible is
     * not announced: the app is already showing it.
     */
    fun setUiVisible(visible: Boolean) {
        uiVisible = visible
        if (visible) clearMessageNotifications()
    }

    override fun onCreate() {
        super.onCreate()
        GhostNotifications.ensureChannels(this)
        acquireMulticastLock()
        // Promote to foreground here and not in onStartCommand: the service may
        // also be created by a plain bind, and the notification has to be up
        // before the node boot starts, not after it.
        showForeground("Starting…")
        bootNode()
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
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
            // The node hands every accepted message to the listener, which is
            // independent of the WebView: it may not be alive at all.
            val httpPort = Ghost.startNode(filesDir.absolutePath, nodeListener).toInt()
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
        super.onDestroy()
        shutdown()
    }

    /**
     * Stops the node and ends the process. A live process without the node cannot
     * serve the app — `startNode` is a `sync.Once` and `stopNode` leaves the HTTP
     * listener bound — so a relaunch inside it would sit on a blank WebView.
     */
    private fun shutdown() {
        if (shuttingDown) return
        shuttingDown = true

        Log.d(TAG, "shutting down the node and the process")
        clearMessageNotifications()
        stopForeground(STOP_FOREGROUND_REMOVE)
        discovery?.stop()
        discovery = null
        Ghost.stopNode()
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null

        Process.killProcess(Process.myPid())
    }

    /**
     * An incoming message, briefly, and only when the app is not on screen. One
     * notification per conversation: the next message from the same peer replaces
     * the previous one instead of piling up, while messages from other peers stay
     * side by side.
     */
    private fun showIncomingMessage(alias: String, text: String, peer: String) {
        if (uiVisible) return

        val id = GhostNotifications.messageId(peer)
        postedMessages.add(id)
        NotificationManagerCompat.from(this)
            .notify(id, GhostNotifications.message(this, alias, text))
    }

    private fun clearMessageNotifications() {
        val manager = NotificationManagerCompat.from(this)
        postedMessages.forEach { manager.cancel(it) }
        postedMessages.clear()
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

    private fun showForeground(text: String) {
        ServiceCompat.startForeground(
            this,
            GhostNotifications.NODE_ID,
            GhostNotifications.node(this, text),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        )
    }
}
