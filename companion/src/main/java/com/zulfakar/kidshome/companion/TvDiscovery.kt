package com.zulfakar.kidshome.companion

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.Inet4Address

/** A Kids Home TV found on the Wi-Fi. */
data class FoundTv(val name: String, val id: String?, val host: String, val port: Int)

/**
 * Finds Kids Home TVs on the home network (DNS-SD "_kidshome._tcp"). Android resolves one service at a time,
 * so found services are resolved through a small queue.
 */
class TvDiscovery(context: Context) {
    private val ctx = context.applicationContext
    private val nsd = ctx.getSystemService(NsdManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val _tvs = MutableStateFlow<List<FoundTv>>(emptyList())
    val tvs: StateFlow<List<FoundTv>> = _tvs

    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var listener: NsdManager.DiscoveryListener? = null
    private var lock: WifiManager.MulticastLock? = null

    fun start() {
        if (listener != null) return
        lock = ctx.getSystemService(WifiManager::class.java)?.createMulticastLock("kidshome-discovery")?.apply {
            setReferenceCounted(false); acquire()
        }
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, error: Int) { listener = null }
            override fun onStopDiscoveryFailed(type: String, error: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) = main.post { queue.addLast(info); next() }.let { }
            override fun onServiceLost(info: NsdServiceInfo) {
                main.post { _tvs.value = _tvs.value.filterNot { it.name == info.serviceName } }
            }
        }
        listener = l
        runCatching { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { listener = null }
    }

    fun stop() {
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
        runCatching { lock?.release() }
        lock = null
    }

    private fun next() {
        if (resolving) return
        val info = queue.removeFirstOrNull() ?: return
        resolving = true
        @Suppress("DEPRECATION")
        nsd.resolveService(info, object : NsdManager.ResolveListener {
            override fun onResolveFailed(info: NsdServiceInfo, error: Int) = main.post { resolving = false; next() }.let { }
            override fun onServiceResolved(info: NsdServiceInfo) = main.post {
                resolving = false
                val addr = info.host
                val host = (addr as? Inet4Address)?.hostAddress ?: addr?.hostAddress
                if (host != null) {
                    val id = info.attributes["id"]?.toString(Charsets.UTF_8)
                    val tv = FoundTv(info.serviceName.removePrefix("Kids Home · "), id, host, info.port)
                    _tvs.value = _tvs.value.filterNot { it.name == tv.name || (id != null && it.id == id) } + tv
                }
                next()
            }.let { }
        })
    }

    companion object {
        const val SERVICE_TYPE = "_kidshome._tcp."
    }
}
