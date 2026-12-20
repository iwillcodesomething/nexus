package io.github.iwillcodesomething.nexus.discovery

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.Inet4Address
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** mDNS'te bulunan bir Mac (PROTOCOL §3). */
data class DiscoveredMac(
    val serviceName: String,
    val id16: String,
    val host: String,
    val port: Int,
    val pairingMode: Boolean,
)

/**
 * `_nexus._tcp` hizmetlerini tarar. MulticastLock yalnızca tarama sürerken tutulur (pil).
 */
class MacDiscovery(context: Context, private val onFound: (DiscoveredMac) -> Unit = {}) {
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
    private val lock = wifi.createMulticastLock("nexus-mdns").apply { setReferenceCounted(false) }
    private val executor = Executors.newSingleThreadExecutor()
    private val found = ConcurrentHashMap<String, DiscoveredMac>()
    private val _macs = MutableStateFlow<List<DiscoveredMac>>(emptyList())
    val macs: StateFlow<List<DiscoveredMac>> = _macs
    private var listener: NsdManager.DiscoveryListener? = null

    fun start() {
        if (listener != null) return
        lock.acquire()
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) { stop() }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(info: NsdServiceInfo) { resolve(info) }
            override fun onServiceLost(info: NsdServiceInfo) {
                found.remove(info.serviceName)
                publish()
            }
        }
        listener = l
        nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
    }

    fun stop() {
        listener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        listener = null
        if (lock.isHeld) lock.release()
    }

    private fun resolve(info: NsdServiceInfo) {
        if (Build.VERSION.SDK_INT >= 34) {
            nsd.registerServiceInfoCallback(info, executor, object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {}
                override fun onServiceUpdated(updated: NsdServiceInfo) {
                    accept(updated, updated.hostAddresses.firstOrNull { it is Inet4Address }?.hostAddress ?: updated.hostAddresses.firstOrNull()?.hostAddress)
                    runCatching { nsd.unregisterServiceInfoCallback(this) }
                }
                override fun onServiceLost() {}
                override fun onServiceInfoCallbackUnregistered() {}
            })
        } else {
            @Suppress("DEPRECATION")
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
                override fun onServiceResolved(resolved: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    accept(resolved, resolved.host?.hostAddress)
                }
            })
        }
    }

    private fun accept(info: NsdServiceInfo, host: String?) {
        host ?: return
        val txt = info.attributes.mapValues { (_, v) -> v?.toString(Charsets.UTF_8) ?: "" }
        if (txt["v"] != "1" || txt["k"] != "mac") return
        val mac = DiscoveredMac(info.serviceName, txt["id"] ?: "", host, info.port, txt.containsKey("pm"))
        found[info.serviceName] = mac
        publish()
        onFound(mac)
    }

    private fun publish() { _macs.value = found.values.sortedBy { it.serviceName } }

    companion object { const val SERVICE_TYPE = "_nexus._tcp" }
}
