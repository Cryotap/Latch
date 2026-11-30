package com.latch.app

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import java.util.LinkedList

data class Found(val name: String, val addr: String)

/** Finds phones on the same Wi-Fi that have Remote control on (they announce themselves with mDNS). */
class Discovery(ctx: Context, private val onUpdate: (List<Found>) -> Unit) {
    private val nsd = ctx.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val main = Handler(Looper.getMainLooper())
    private val found = LinkedHashMap<String, Found>()
    private val queue = LinkedList<NsdServiceInfo>()
    private var resolving = false
    private var stopped = false
    private var listener: NsdManager.DiscoveryListener? = null
    private val own = RemoteServer.address()?.removePrefix("http://")?.substringBefore(':')

    fun start() {
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onServiceFound(service: NsdServiceInfo) {
                main.post {
                    queue.add(service)
                    next()
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                main.post {
                    found.remove(service.serviceName)
                    push()
                }
            }

            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        listener = l
        try {
            nsd.discoverServices(RemoteServer.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
        } catch (e: Exception) { }
    }

    fun stop() {
        stopped = true
        try {
            listener?.let { nsd.stopServiceDiscovery(it) }
        } catch (e: Exception) { }
        listener = null
    }

    private fun push() {
        if (!stopped) onUpdate(found.values.toList())
    }

    // Android resolves one service at a time.
    private fun next() {
        if (resolving || stopped) return
        val info = queue.poll() ?: return
        resolving = true
        try {
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    main.post {
                        resolving = false
                        next()
                    }
                }

                override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                    main.post {
                        val host = serviceInfo.host?.hostAddress
                        if (host != null && host != own && !host.contains(':')) {
                            found[serviceInfo.serviceName] = Found(serviceInfo.serviceName, "$host:${serviceInfo.port}")
                            push()
                        }
                        resolving = false
                        next()
                    }
                }
            })
        } catch (e: Exception) {
            resolving = false
        }
    }
}
