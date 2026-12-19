package io.github.iwillcodesomething.nexus.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import io.github.iwillcodesomething.nexus.NexusApp
import io.github.iwillcodesomething.nexus.R
import io.github.iwillcodesomething.nexus.discovery.MacDiscovery
import io.github.iwillcodesomething.nexus.security.Fingerprint
import io.github.iwillcodesomething.nexus.transport.LinkState
import io.github.iwillcodesomething.nexus.transport.NexusClient
import io.github.iwillcodesomething.nexus.ui.MainActivity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.net.InetSocketAddress

/** Arayüzün okuduğu bağlantı durumu. */
data class LinkUi(val text: String, val connected: Boolean = false, val rttMs: Long? = null)

/**
 * Mac bağlantısını arka planda açık tutan ön plan hizmeti (DECISIONS K-10).
 * Tür: connectedDevice (Android 15'te süre sınırı yok).
 */
class NexusService : LifecycleService() {
    private var client: NexusClient? = null
    private var discovery: MacDiscovery? = null
    private var stateJob: Job? = null
    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) { client?.nudge() }
    }

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.channel_link), NotificationManager.IMPORTANCE_MIN))
        startForeground(NOTIFICATION_ID, notification("Bağlanıyor…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(netCallback)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) { stopEverything(); return START_NOT_STICKY }
        val app = NexusApp.of(this)
        val mac = app.mac ?: run { stopEverything(); return START_NOT_STICKY }
        if (client == null) {
            val macId16 = Fingerprint.id16(mac.deviceId)
            val disc = MacDiscovery(this) { found -> if (found.id16 == macId16) client?.nudge() }
            discovery = disc
            val c = NexusClient(app.identity, app.local, mac, lifecycleScope, resolve = {
                buildList {
                    disc.macs.value.filter { it.id16 == macId16 }.forEach { add(InetSocketAddress(it.host, it.port)) }
                    app.lastAddress()?.let { (h, p) -> if (p > 0) add(InetSocketAddress(h, p)) }
                }.distinct()
            })
            client = c
            stateJob = lifecycleScope.launch { c.state.collectLatest { onState(it, disc) } }
            c.start()
        } else {
            client?.nudge()
        }
        return START_STICKY
    }

    private suspend fun onState(state: LinkState, disc: MacDiscovery) {
        val app = NexusApp.of(this)
        val name = app.mac?.name ?: "Mac"
        when (state) {
            is LinkState.Connected -> {
                disc.stop() // bağlıyken taramaya gerek yok
                app.rememberAddress(state.session.connection.remoteAddress, state.session.connection.remotePort)
                state.session.rttMs.collect { rtt ->
                    val ui = LinkUi("$name ile bağlı" + (rtt?.let { " · $it ms" } ?: ""), true, rtt)
                    publish(ui)
                }
            }
            is LinkState.Connecting, is LinkState.Waiting -> { disc.start(); publish(LinkUi("$name aranıyor…")) }
            LinkState.PeerAsleep -> { disc.start(); publish(LinkUi("$name uykuda")) }
            LinkState.Unpaired -> {
                app.mac?.let { app.peers.remove(it.deviceId) }
                publish(LinkUi("$name eşleşmeyi kaldırdı"))
                stopEverything()
            }
            LinkState.Idle -> {}
        }
    }

    private fun publish(ui: LinkUi) {
        _link.value = ui
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(ui.text))
    }

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_nexus)
            .setContentTitle("Nexus")
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .build()
    }

    private fun stopEverything() {
        stateJob?.cancel()
        client?.stop(); client = null
        discovery?.stop(); discovery = null
        _link.value = LinkUi("Bağlı değil")
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        runCatching { getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(netCallback) }
        client?.stop()
        discovery?.stop()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "link"
        private const val NOTIFICATION_ID = 1
        const val ACTION_STOP = "io.github.iwillcodesomething.nexus.STOP"
        private val _link = MutableStateFlow(LinkUi("Bağlı değil"))
        val link: StateFlow<LinkUi> = _link

        fun start(context: Context) { context.startForegroundService(Intent(context, NexusService::class.java)) }
        fun stop(context: Context) { context.startService(Intent(context, NexusService::class.java).setAction(ACTION_STOP)) }
    }
}

/** Açılışta ve güncellemeden sonra, eşleşmiş Mac varsa bağlantıyı başlatır. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            if (NexusApp.of(context).mac != null) NexusService.start(context)
        }
    }
}
