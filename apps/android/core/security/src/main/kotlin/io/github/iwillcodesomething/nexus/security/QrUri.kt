package io.github.iwillcodesomething.nexus.security

import java.net.URLDecoder
import java.net.URLEncoder

/** `nexus://pair?v=1&h=…&p=…&fp=…&s=…` (PROTOCOL §4.4). */
data class QrPairingInfo(
    val hosts: List<String>,
    val port: Int,
    val serverFingerprint: ByteArray,
    val secret: ByteArray,
) {
    fun toUri(): String = buildString {
        append("nexus://pair?v=1")
        hosts.forEach { append("&h=").append(URLEncoder.encode(it, Charsets.UTF_8)) }
        append("&p=").append(port)
        append("&fp=").append(Fingerprint.toBase64Url(serverFingerprint))
        append("&s=").append(Fingerprint.toBase64Url(secret))
    }

    companion object {
        fun parse(uri: String): QrPairingInfo {
            val prefix = "nexus://pair?"
            require(uri.startsWith(prefix)) { "Nexus QR kodu değil" }
            val params = uri.removePrefix(prefix).split('&').filter { it.isNotEmpty() }.map {
                val i = it.indexOf('=')
                require(i > 0) { "bozuk parametre" }
                it.substring(0, i) to URLDecoder.decode(it.substring(i + 1), Charsets.UTF_8)
            }
            fun one(k: String) = params.singleOrNull { it.first == k }?.second ?: throw IllegalArgumentException("eksik: $k")
            require(one("v") == "1") { "desteklenmeyen QR sürümü" }
            val hosts = params.filter { it.first == "h" }.map { it.second }
            require(hosts.isNotEmpty()) { "eksik: h" }
            val port = one("p").toInt()
            require(port in 1..65535) { "geçersiz port" }
            val fp = Fingerprint.fromBase64Url(one("fp"))
            require(fp.size == 32) { "geçersiz parmak izi" }
            val secret = Fingerprint.fromBase64Url(one("s"))
            require(secret.size == 16) { "geçersiz sır" }
            return QrPairingInfo(hosts, port, fp, secret)
        }
    }

    override fun equals(other: Any?) = other is QrPairingInfo && hosts == other.hosts && port == other.port &&
        serverFingerprint.contentEquals(other.serverFingerprint) && secret.contentEquals(other.secret)

    override fun hashCode() = toUri().hashCode()
}
