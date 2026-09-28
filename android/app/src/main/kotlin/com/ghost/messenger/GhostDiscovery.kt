package com.ghost.messenger

import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import ghost.Ghost

class GhostDiscovery(private val nsdManager: NsdManager) {
    private val TAG = "GHOST_NSD"
    private val SERVICE_TYPE = "_ghost._tcp."

    fun start(port: Int, peerId: String) {
        // 1. Register self
        val serviceInfo = NsdServiceInfo().apply {
            serviceName = peerId // Use PeerID as serive name
            serviceType = SERVICE_TYPE
            setPort(port)
        }

        nsdManager.registerService(serviceInfo, NsdManager.PROTOCOL_DNS_SD, object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) { Log.d(TAG, "Registered as ${info.serviceName}") }
            override fun onRegistrationFailed(info: NsdServiceInfo, err: Int) { Log.e(TAG, "Reg failed: $err") }
            override fun onServiceUnregistered(p0: NsdServiceInfo?) {}
            override fun onUnregistrationFailed(p0: NsdServiceInfo?, p1: Int) {}
        })

        // 2. Lookup neighbours:
        nsdManager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, object : NsdManager.DiscoveryListener {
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
                    override fun onResolveFailed(p0: NsdServiceInfo?, p1: Int) {}
                })
            }
            override fun onDiscoveryStarted(p0: String?) {}
            override fun onServiceLost(p0: NsdServiceInfo?) {}
            override fun onDiscoveryStopped(p0: String?) {}
            override fun onStartDiscoveryFailed(p0: String?, p1: Int) {}
            override fun onStopDiscoveryFailed(p0: String?, p1: Int) {}
        })
    }
}
