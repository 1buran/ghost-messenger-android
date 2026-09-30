package com.ghost.messenger

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import ghost.Ghost

/**
 * Advertises this node over mDNS and looks for the neighbours of the same room.
 *
 * One instance belongs to one node and lives as long as it does: `start` is
 * idempotent, and `stop` unregisters everything, because registering the same
 * service name twice fails with `FAILURE_ALREADY_ACTIVE` and leaves discovery
 * silently dead.
 */
class GhostDiscovery(private val nsdManager: NsdManager) {
    private val TAG = "GHOST_NSD"
    private val SERVICE_TYPE = "_ghost._tcp."

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    fun start(port: Int, peerId: String) {
        if (registrationListener != null || discoveryListener != null) {
            Log.d(TAG, "already started, ignoring")
            return
        }

        // 1. Register self
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = peerId // Use PeerID as serive name
            serviceType = SERVICE_TYPE
            setPort(port)
        }

        val registration = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) { Log.d(TAG, "Registered as ${info.serviceName}") }
            override fun onRegistrationFailed(info: NsdServiceInfo, err: Int) { Log.e(TAG, "Reg failed: $err") }
            override fun onServiceUnregistered(p0: NsdServiceInfo?) {}
            override fun onUnregistrationFailed(p0: NsdServiceInfo?, p1: Int) {}
        }
        registrationListener = registration
        nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, registration)

        // 2. Lookup neighbours:
        val discovery = object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) {
                if (info.serviceName == peerId) return // Ignore self

                nsdManager.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onServiceResolved(res: NsdServiceInfo) {
                        // val addr = "/ip4/${res.host.hostAddress}/tcp/${res.port}/p2p/${res.serviceName}"

                         val host = res.host
                         val address = host.hostAddress

                         val ipProto = if (host is java.net.Inet6Address) {
                             val cleanAddr = address.split("%")[0]
                             "/ip6/$cleanAddr"
                         } else {
                             "/ip4/$address"
                         }

                         val addr = "$ipProto/tcp/${res.port}/p2p/${res.serviceName}"
                         Log.d(TAG, "Found peer: $addr")
                         Ghost.connectToPeer(addr)
                    }
                    override fun onResolveFailed(p0: NsdServiceInfo?, p1: Int) { Log.e(TAG, "Resolve failed: $p1") }
                })
            }
            override fun onDiscoveryStarted(p0: String?) {}
            override fun onServiceLost(p0: NsdServiceInfo?) {}
            override fun onDiscoveryStopped(p0: String?) {}
            override fun onStartDiscoveryFailed(p0: String?, p1: Int) { Log.e(TAG, "Start discovery failed: $p1") }
            override fun onStopDiscoveryFailed(p0: String?, p1: Int) { Log.e(TAG, "Stop discovery failed: $p1") }
        }
        discoveryListener = discovery
        nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, discovery)
    }

    /**
     * Unregisters the node and stops looking for neighbours. Safe to call when
     * `start` never ran and safe to call twice: the framework throws when it is
     * asked to unregister something that is not registered.
     */
    fun stop() {
        registrationListener?.let { listener ->
            runCatching { nsdManager.unregisterService(listener) }
                .onFailure { Log.e(TAG, "Unregister failed", it) }
        }
        registrationListener = null

        discoveryListener?.let { listener ->
            runCatching { nsdManager.stopServiceDiscovery(listener) }
                .onFailure { Log.e(TAG, "Stop discovery failed", it) }
        }
        discoveryListener = null
    }
}
