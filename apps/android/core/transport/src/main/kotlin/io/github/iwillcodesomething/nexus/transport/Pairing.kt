package io.github.iwillcodesomething.nexus.transport

import io.github.iwillcodesomething.nexus.protocol.v1.ChannelKind
import io.github.iwillcodesomething.nexus.protocol.v1.Envelope
import io.github.iwillcodesomething.nexus.protocol.v1.Error
import io.github.iwillcodesomething.nexus.protocol.v1.ErrorCode
import io.github.iwillcodesomething.nexus.protocol.v1.PairAbort
import io.github.iwillcodesomething.nexus.protocol.v1.PairQrRequest
import io.github.iwillcodesomething.nexus.protocol.v1.PairQrResponse
import io.github.iwillcodesomething.nexus.protocol.v1.PairResult
import io.github.iwillcodesomething.nexus.protocol.v1.PairSasCommit
import io.github.iwillcodesomething.nexus.protocol.v1.PairSasConfirm
import io.github.iwillcodesomething.nexus.protocol.v1.PairSasKey
import io.github.iwillcodesomething.nexus.protocol.v1.PairSasReveal
import io.github.iwillcodesomething.nexus.security.DeviceIdentity
import io.github.iwillcodesomething.nexus.security.NexusTls
import io.github.iwillcodesomething.nexus.security.PairingCrypto
import io.github.iwillcodesomething.nexus.security.PeerRecord
import io.github.iwillcodesomething.nexus.security.QrPairingInfo
import okio.ByteString.Companion.toByteString
import java.net.InetSocketAddress
import java.security.interfaces.ECPublicKey

class PairingFailed(val code: ErrorCode, message: String) : Exception(message)

/** Eşleşmenin istemci tarafı (Android). PROTOCOL §4.4 ve §4.5. */
class PairingClient(private val identity: DeviceIdentity, private val local: LocalDevice) {

    /** QR akışı. Sunucu sertifikası QR'daki parmak iziyle sabitlenir. */
    fun pairWithQr(info: QrPairingInfo, address: InetSocketAddress): PeerRecord {
        val ctx = NexusTls.context(identity) { it.contentEquals(info.serverFingerprint) }
        Connection(Tls.connect(ctx, address)).use { conn ->
            val ack = Handshake.clientOpen(conn, Handshake.hello(local, identity.deviceId, ChannelKind.CHANNEL_KIND_PAIRING))
            conn.setReadTimeout(Protocol.PAIRING_TIMEOUT_MS)
            val fpServer = conn.peerId
            val fpClient = identity.deviceId
            val nonce = PairingCrypto.randomBytes(32)
            conn.send(Envelope(pair_qr_request = PairQrRequest(nonce.toByteString(),
                PairingCrypto.qrProof(info.secret, false, fpServer, fpClient, nonce).toByteString())))
            val resp = expect(conn) { it.pair_qr_response }
            if (!resp.ok) throw PairingFailed(resp.error?.code ?: ErrorCode.ERROR_CODE_PAIRING_FAILED, "Mac eşleşmeyi reddetti")
            val expected = PairingCrypto.qrProof(info.secret, true, fpServer, fpClient, nonce)
            if (!PairingCrypto.constantTimeEquals(expected, resp.proof.toByteArray())) {
                conn.send(Envelope(pair_abort = PairAbort(ErrorCode.ERROR_CODE_PAIRING_FAILED)))
                throw PairingFailed(ErrorCode.ERROR_CODE_PAIRING_FAILED, "sunucu kanıtı geçersiz")
            }
            val result = expect(conn) { it.pair_result }
            if (!result.paired) throw PairingFailed(result.error?.code ?: ErrorCode.ERROR_CODE_PAIRING_FAILED, "eşleşme tamamlanmadı")
            return PeerRecord(fpServer, ack.device_name, ack.device_kind.value, System.currentTimeMillis())
        }
    }

    /**
     * 6 haneli kod akışı. [confirm] kodu kullanıcıya gösterir ve "Aynı" dediyse true döner.
     * Sunucu sertifikası bu aşamada bilinmiyor; doğruluğu kod karşılaştırması sağlar.
     */
    suspend fun pairWithSas(address: InetSocketAddress, confirm: suspend (code: String, peerName: String) -> Boolean): PeerRecord {
        val ctx = NexusTls.context(identity) { true }
        Connection(Tls.connect(ctx, address)).use { conn ->
            val ack = Handshake.clientOpen(conn, Handshake.hello(local, identity.deviceId, ChannelKind.CHANNEL_KIND_PAIRING))
            conn.setReadTimeout(Protocol.PAIRING_TIMEOUT_MS)
            val fpServer = conn.peerId
            val fpClient = identity.deviceId
            val eph = PairingCrypto.generateEphemeral()
            val a = PairingCrypto.encodePoint(eph.public as ECPublicKey)
            val na = PairingCrypto.randomBytes(32)
            val c = PairingCrypto.commitment(a, na)
            conn.send(Envelope(pair_sas_commit = PairSasCommit(c.toByteString())))
            val key = expect(conn) { it.pair_sas_key }
            val b = key.server_eph_pub.toByteArray()
            val nb = key.server_nonce.toByteArray()
            if (nb.size != 32) throw PairingFailed(ErrorCode.ERROR_CODE_MALFORMED, "nonce uzunluğu")
            conn.send(Envelope(pair_sas_reveal = PairSasReveal(a.toByteString(), na.toByteString())))
            val z = try { PairingCrypto.ecdh(eph, b) } catch (e: IllegalArgumentException) {
                conn.send(Envelope(pair_abort = PairAbort(ErrorCode.ERROR_CODE_MALFORMED)))
                throw PairingFailed(ErrorCode.ERROR_CODE_MALFORMED, e.message ?: "geçersiz anahtar")
            }
            val t = PairingCrypto.transcriptHash(fpServer, fpClient, c, b, nb, a, na)
            val sas = PairingCrypto.deriveSas(z, t)
            val ok = confirm(sas.code, ack.device_name)
            conn.send(Envelope(pair_sas_confirm = PairSasConfirm(ok, PairingCrypto.confirmMac(sas.kConfirm, "client", t).toByteString())))
            if (!ok) throw PairingFailed(ErrorCode.ERROR_CODE_CANCELLED, "kullanıcı kodları farklı buldu")
            val server = expect(conn) { it.pair_sas_confirm }
            val expected = PairingCrypto.confirmMac(sas.kConfirm, "server", t)
            if (!server.user_confirmed) throw PairingFailed(ErrorCode.ERROR_CODE_CANCELLED, "Mac'te reddedildi")
            if (!PairingCrypto.constantTimeEquals(expected, server.confirm_mac.toByteArray())) {
                throw PairingFailed(ErrorCode.ERROR_CODE_PAIRING_FAILED, "doğrulama kodu uyuşmuyor")
            }
            val result = expect(conn) { it.pair_result }
            if (!result.paired) throw PairingFailed(result.error?.code ?: ErrorCode.ERROR_CODE_PAIRING_FAILED, "eşleşme tamamlanmadı")
            return PeerRecord(fpServer, ack.device_name, ack.device_kind.value, System.currentTimeMillis())
        }
    }
}

internal fun <T : Any> expect(conn: Connection, pick: (Envelope) -> T?): T {
    val env = conn.receive() ?: throw PairingFailed(ErrorCode.ERROR_CODE_CANCELLED, "bağlantı kapandı")
    env.pair_abort?.let { throw PairingFailed(it.reason, "karşı taraf iptal etti: ${it.reason}") }
    return pick(env) ?: throw PairingFailed(ErrorCode.ERROR_CODE_MALFORMED, "beklenmeyen mesaj")
}

/** Sunucu tarafı eşleşme penceresi (Mac'te "Yeni cihaz eşle"; JVM'de testler ve Faz 2). */
class PairingWindow(
    val secret: ByteArray = PairingCrypto.randomBytes(16),
    val expiresAtMs: Long = System.currentTimeMillis() + Protocol.PAIRING_TIMEOUT_MS,
) {
    @Volatile var used = false
    val isOpen: Boolean get() = !used && System.currentTimeMillis() < expiresAtMs
}

/** Eşleşmenin sunucu tarafı. Başarılı olursa karşı cihazın kaydını döner. */
class PairingServer(private val identity: DeviceIdentity) {

    suspend fun handle(
        conn: Connection,
        peerName: String,
        peerKind: Int,
        window: PairingWindow,
        confirmSas: suspend (code: String, peerName: String) -> Boolean,
    ): PeerRecord {
        conn.setReadTimeout(Protocol.PAIRING_TIMEOUT_MS)
        val first = conn.receive() ?: throw PairingFailed(ErrorCode.ERROR_CODE_CANCELLED, "kapandı")
        val fpServer = identity.deviceId
        val fpClient = conn.peerId
        val qrRequest = first.pair_qr_request
        val sasCommit = first.pair_sas_commit
        when {
            qrRequest != null -> {
                val req = qrRequest
                val expected = PairingCrypto.qrProof(window.secret, false, fpServer, fpClient, req.client_nonce.toByteArray())
                if (!window.isOpen || !PairingCrypto.constantTimeEquals(expected, req.proof.toByteArray())) {
                    conn.send(Envelope(pair_qr_response = PairQrResponse(false, error = Error(ErrorCode.ERROR_CODE_PAIRING_FAILED, "kanıt geçersiz"))))
                    throw PairingFailed(ErrorCode.ERROR_CODE_PAIRING_FAILED, "QR kanıtı geçersiz")
                }
                window.used = true
                val proof = PairingCrypto.qrProof(window.secret, true, fpServer, fpClient, req.client_nonce.toByteArray())
                conn.send(Envelope(pair_qr_response = PairQrResponse(true, proof.toByteString())))
                conn.send(Envelope(pair_result = PairResult(true)))
                return PeerRecord(fpClient, peerName, peerKind, System.currentTimeMillis())
            }
            sasCommit != null -> {
                if (!window.isOpen) throw PairingFailed(ErrorCode.ERROR_CODE_PAIRING_FAILED, "eşleşme modu kapalı")
                val c = sasCommit.commitment.toByteArray()
                val eph = PairingCrypto.generateEphemeral()
                val b = PairingCrypto.encodePoint(eph.public as ECPublicKey)
                val nb = PairingCrypto.randomBytes(32)
                conn.send(Envelope(pair_sas_key = PairSasKey(b.toByteString(), nb.toByteString())))
                val reveal = expect(conn) { it.pair_sas_reveal }
                val a = reveal.client_eph_pub.toByteArray()
                val na = reveal.client_nonce.toByteArray()
                if (!PairingCrypto.constantTimeEquals(PairingCrypto.commitment(a, na), c)) {
                    conn.send(Envelope(pair_abort = PairAbort(ErrorCode.ERROR_CODE_PAIRING_FAILED)))
                    throw PairingFailed(ErrorCode.ERROR_CODE_PAIRING_FAILED, "taahhüt uyuşmuyor")
                }
                val z = try { PairingCrypto.ecdh(eph, a) } catch (e: IllegalArgumentException) {
                    conn.send(Envelope(pair_abort = PairAbort(ErrorCode.ERROR_CODE_MALFORMED)))
                    throw PairingFailed(ErrorCode.ERROR_CODE_MALFORMED, e.message ?: "geçersiz anahtar")
                }
                val t = PairingCrypto.transcriptHash(fpServer, fpClient, c, b, nb, a, na)
                val sas = PairingCrypto.deriveSas(z, t)
                val ok = confirmSas(sas.code, peerName)
                val client = expect(conn) { it.pair_sas_confirm }
                conn.send(Envelope(pair_sas_confirm = PairSasConfirm(ok, PairingCrypto.confirmMac(sas.kConfirm, "server", t).toByteString())))
                val macOk = PairingCrypto.constantTimeEquals(PairingCrypto.confirmMac(sas.kConfirm, "client", t), client.confirm_mac.toByteArray())
                if (!ok || !client.user_confirmed || !macOk) {
                    runCatching { conn.send(Envelope(pair_result = PairResult(false, Error(ErrorCode.ERROR_CODE_PAIRING_FAILED, "onaylanmadı")))) }
                    throw PairingFailed(if (macOk) ErrorCode.ERROR_CODE_CANCELLED else ErrorCode.ERROR_CODE_PAIRING_FAILED, "SAS onaylanmadı")
                }
                window.used = true
                conn.send(Envelope(pair_result = PairResult(true)))
                return PeerRecord(fpClient, peerName, peerKind, System.currentTimeMillis())
            }
            else -> throw PairingFailed(ErrorCode.ERROR_CODE_MALFORMED, "beklenmeyen ilk eşleşme mesajı")
        }
    }
}
