package io.github.iwillcodesomething.nexus.identity

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.github.iwillcodesomething.nexus.security.DeviceIdentity
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.security.auth.x500.X500Principal

/**
 * Android Keystore'daki P-256 kimlik (PROTOCOL §4.1). Anahtar cihazdan çıkarılamaz;
 * Keystore sertifikayı anahtarın kendisiyle imzalar.
 */
class KeystoreIdentity private constructor(
    override val certificate: X509Certificate,
    override val privateKey: PrivateKey,
) : DeviceIdentity {
    companion object {
        private const val ALIAS = "nexus-identity"

        fun loadOrCreate(): KeystoreIdentity {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (!ks.containsAlias(ALIAS)) {
                val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_NONE)
                    .setCertificateSubject(X500Principal("CN=Nexus Android"))
                    .setCertificateSerialNumber(BigInteger(64, SecureRandom()))
                    .setCertificateNotBefore(Date(1767225600000L))
                    .setCertificateNotAfter(Date(4923331200000L))
                    .build()
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
            }
            val entry = ks.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry
            return KeystoreIdentity(entry.certificate as X509Certificate, entry.privateKey)
        }
    }
}
