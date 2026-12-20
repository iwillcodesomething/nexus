package io.github.iwillcodesomething.nexus.security

import java.io.File
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/** Eşleşmiş (güvenilir) bir cihaz. */
data class PeerRecord(
    val deviceId: ByteArray,
    val name: String,
    val kind: Int,
    val pairedAtMs: Long,
) {
    val key: String get() = Fingerprint.toBase64Url(deviceId)

    override fun equals(other: Any?) = other is PeerRecord && deviceId.contentEquals(other.deviceId) &&
        name == other.name && kind == other.kind && pairedAtMs == other.pairedAtMs

    override fun hashCode() = deviceId.contentHashCode()
}

/** Güvenilir cihaz listesi (PROTOCOL §4.6). */
interface PeerStore {
    fun all(): List<PeerRecord>
    fun isTrusted(deviceId: ByteArray): Boolean = find(deviceId) != null
    fun find(deviceId: ByteArray): PeerRecord?
    fun put(record: PeerRecord)
    fun remove(deviceId: ByteArray)
}

open class InMemoryPeerStore : PeerStore {
    protected val map = ConcurrentHashMap<String, PeerRecord>()
    override fun all() = map.values.sortedBy { it.pairedAtMs }
    override fun find(deviceId: ByteArray) = map[Fingerprint.toBase64Url(deviceId)]
    override fun put(record: PeerRecord) { map[record.key] = record }
    override fun remove(deviceId: ByteArray) { map.remove(Fingerprint.toBase64Url(deviceId)) }
}

/**
 * Basit dosya deposu: her satır `id<TAB>tür<TAB>zaman<TAB>base64(ad)`.
 * Atomik yazım: geçici dosya + yeniden adlandırma.
 */
class FilePeerStore(private val file: File) : InMemoryPeerStore() {
    init {
        if (file.exists()) {
            file.readLines().filter { it.isNotBlank() }.forEach { line ->
                val p = line.split('\t')
                if (p.size == 4) runCatching {
                    put0(PeerRecord(Fingerprint.fromBase64Url(p[0]), String(Base64.getDecoder().decode(p[3])), p[1].toInt(), p[2].toLong()))
                }
            }
        }
    }

    private fun put0(r: PeerRecord) { map[r.key] = r }

    @Synchronized
    override fun put(record: PeerRecord) { super.put(record); save() }

    @Synchronized
    override fun remove(deviceId: ByteArray) { super.remove(deviceId); save() }

    private fun save() {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(all().joinToString("\n") {
            "${it.key}\t${it.kind}\t${it.pairedAtMs}\t${Base64.getEncoder().encodeToString(it.name.toByteArray())}"
        })
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }
}
