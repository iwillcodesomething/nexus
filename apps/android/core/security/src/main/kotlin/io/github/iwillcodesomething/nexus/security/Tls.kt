package io.github.iwillcodesomething.nexus.security

import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.KeyManager
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.TrustManager
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/**
 * TLS 1.3 ayarları (PROTOCOL §4.2): CA zinciri yok, karşı yaprak sertifikanın SPKI SHA-256'sı
 * [accept] ile denetlenir. Tarih kontrolü bilerek yapılmaz.
 */
object NexusTls {
    const val PROTOCOL = "TLSv1.3"
    const val ALPN = "nexus/1"

    fun context(identity: DeviceIdentity, accept: (ByteArray) -> Boolean): SSLContext =
        SSLContext.getInstance(PROTOCOL).apply {
            init(arrayOf<KeyManager>(IdentityKeyManager(identity)), arrayOf<TrustManager>(PinningTrustManager(accept)), null)
        }
}

/** Her zaman bu cihazın kimliğini sunar (Android Keystore anahtarlarıyla da çalışır). */
class IdentityKeyManager(private val identity: DeviceIdentity) : X509ExtendedKeyManager() {
    private val alias = "nexus"
    override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(alias)
    override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = alias
    override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = alias
    override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(alias)
    override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = alias
    override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = alias
    override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(identity.certificate)
    override fun getPrivateKey(alias: String?): PrivateKey = identity.privateKey
}

/** Sertifika zinciri yerine parmak izi sabitleme. */
class PinningTrustManager(private val accept: (ByteArray) -> Boolean) : X509ExtendedTrustManager() {
    private fun check(chain: Array<out X509Certificate>?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("sertifika yok")
        if (!accept(Fingerprint.of(leaf))) throw CertificateException("güvenilmeyen cihaz")
    }
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
