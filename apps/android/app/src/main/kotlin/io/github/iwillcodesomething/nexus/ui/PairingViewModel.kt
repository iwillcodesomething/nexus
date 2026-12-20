package io.github.iwillcodesomething.nexus.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.iwillcodesomething.nexus.NexusApp
import io.github.iwillcodesomething.nexus.discovery.DiscoveredMac
import io.github.iwillcodesomething.nexus.discovery.MacDiscovery
import io.github.iwillcodesomething.nexus.security.QrPairingInfo
import io.github.iwillcodesomething.nexus.service.NexusService
import io.github.iwillcodesomething.nexus.transport.PairingClient
import io.github.iwillcodesomething.nexus.transport.PairingFailed
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress

sealed interface PairingUi {
    data object Idle : PairingUi
    data object Scanning : PairingUi
    data class Working(val text: String) : PairingUi
    data class ConfirmCode(val code: String, val macName: String, val answer: CompletableDeferred<Boolean>) : PairingUi
    data class Done(val macName: String) : PairingUi
    data class Failed(val text: String) : PairingUi
}

class PairingViewModel(app: Application) : AndroidViewModel(app) {
    private val nexus = NexusApp.of(app)
    private val discovery = MacDiscovery(app)
    val nearby: StateFlow<List<DiscoveredMac>> = discovery.macs
    private val _ui = MutableStateFlow<PairingUi>(PairingUi.Idle)
    val ui: StateFlow<PairingUi> = _ui
    private val _hasMac = MutableStateFlow(nexus.mac != null)
    val hasMac: StateFlow<Boolean> = _hasMac
    val macName: String? get() = nexus.mac?.name

    fun startDiscovery() = discovery.start()
    fun stopDiscovery() = discovery.stop()

    fun scan() { _ui.value = PairingUi.Scanning }
    fun reset() { _ui.value = PairingUi.Idle }

    fun onQr(text: String) {
        if (_ui.value !is PairingUi.Scanning) return
        val info = runCatching { QrPairingInfo.parse(text) }.getOrElse {
            _ui.value = PairingUi.Failed("Bu bir Nexus QR kodu değil.")
            return
        }
        _ui.value = PairingUi.Working("Mac'e bağlanılıyor…")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                var last: Throwable? = null
                for (host in info.hosts) {
                    val r = runCatching { PairingClient(nexus.identity, nexus.local).pairWithQr(info, InetSocketAddress(host, info.port)) }
                    if (r.isSuccess) { nexus.rememberAddress(host, info.port); return@withContext r }
                    last = r.exceptionOrNull()
                }
                Result.failure(last ?: IllegalStateException("adres yok"))
            }
            finish(result)
        }
    }

    fun pairWithCode(mac: DiscoveredMac) {
        _ui.value = PairingUi.Working("${mac.serviceName} ile bağlantı kuruluyor…")
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    PairingClient(nexus.identity, nexus.local).pairWithSas(InetSocketAddress(mac.host, mac.port)) { code, name ->
                        val answer = CompletableDeferred<Boolean>()
                        _ui.value = PairingUi.ConfirmCode(code, name, answer)
                        val ok = answer.await()
                        _ui.value = PairingUi.Working(if (ok) "Mac'teki onay bekleniyor…" else "İptal ediliyor…")
                        ok
                    }.also { nexus.rememberAddress(mac.host, mac.port) }
                }
            }
            finish(result)
        }
    }

    private fun finish(result: Result<io.github.iwillcodesomething.nexus.security.PeerRecord>) {
        result.onSuccess { record ->
            nexus.peers.all().filter { !it.deviceId.contentEquals(record.deviceId) }.forEach { nexus.peers.remove(it.deviceId) }
            nexus.peers.put(record)
            _hasMac.value = true
            _ui.value = PairingUi.Done(record.name)
            discovery.stop()
            NexusService.start(getApplication())
        }.onFailure { e ->
            _ui.value = PairingUi.Failed(
                when {
                    e is PairingFailed && e.code.name.endsWith("CANCELLED") -> "Eşleşme iptal edildi."
                    e is PairingFailed -> "Eşleşme olmadı. Mac'te \"Yeni cihaz eşle\" açık mı?"
                    e.message?.contains("güvenilmeyen") == true -> "Bu QR kodu bu Mac'e ait değil."
                    else -> "Mac'e ulaşılamadı. İki cihaz aynı Wi-Fi'da mı?"
                },
            )
        }
    }

    fun unpair() {
        nexus.mac?.let { nexus.peers.remove(it.deviceId) }
        NexusService.stop(getApplication())
        _hasMac.value = false
    }

    override fun onCleared() { discovery.stop() }
}
