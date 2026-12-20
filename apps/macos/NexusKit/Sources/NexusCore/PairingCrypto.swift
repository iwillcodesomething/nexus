import CryptoKit
import Foundation

/// Eşleşme kriptografisi. Kotlin'deki PairingCrypto ile birebir aynı (PROTOCOL §4.4, §4.5).
public enum PairingCrypto {
    static let qrClientLabel = Data("nexus-pair-qr-v1/client".utf8)
    static let qrServerLabel = Data("nexus-pair-qr-v1/server".utf8)
    static let sasLabel = Data("nexus-pair-sas-v1".utf8)
    static let sasConfirmLabel = Data("nexus-pair-sas-v1/confirm".utf8)

    public static func qrProof(secret: Data, server: Bool, fpServer: Data, fpClient: Data, clientNonce: Data) -> Data {
        hmacSHA256(key: secret, server ? qrServerLabel : qrClientLabel, fpServer, fpClient, clientNonce)
    }

    public static func commitment(ephPub: Data, nonce: Data) -> Data { sha256(ephPub, nonce) }

    public static func transcriptHash(fpServer: Data, fpClient: Data, commitment: Data,
                                      serverEphPub: Data, serverNonce: Data, clientEphPub: Data, clientNonce: Data) -> Data {
        sha256(sasLabel, fpServer, fpClient, commitment, serverEphPub, serverNonce, clientEphPub, clientNonce)
    }

    public struct SasKeys { public let code: String; public let kConfirm: Data }

    public static func deriveSas(sharedSecret: Data, transcript: Data) -> SasKeys {
        let okm = HKDF<SHA256>.deriveKey(inputKeyMaterial: SymmetricKey(data: sharedSecret), salt: transcript,
                                         info: sasLabel, outputByteCount: 36)
        let bytes = okm.withUnsafeBytes { Data($0) }
        let n = (UInt32(bytes[0]) << 24) | (UInt32(bytes[1]) << 16) | (UInt32(bytes[2]) << 8) | UInt32(bytes[3])
        let code = String(format: "%06u", n % 1_000_000)
        return SasKeys(code: code, kConfirm: bytes.subdata(in: 4..<36))
    }

    public static func confirmMac(kConfirm: Data, role: String, transcript: Data) -> Data {
        hmacSHA256(key: kConfirm, sasConfirmLabel, Data(role.utf8), transcript)
    }

    /// ECDH: paylaşılan sır, ortak noktanın 32 baytlık x-koordinatı (Java "ECDH" ile aynı).
    public static func ecdh(_ own: P256.KeyAgreement.PrivateKey, peerX963: Data) throws -> Data {
        let peer = try P256.KeyAgreement.PublicKey(x963Representation: peerX963) // eğri üzerinde olmayan noktayı reddeder
        let shared = try own.sharedSecretFromKeyAgreement(with: peer)
        return shared.withUnsafeBytes { Data($0) }
    }

    /// 6 haneli kodu "123 456" biçiminde gösterir.
    public static func display(_ code: String) -> String {
        guard code.count == 6 else { return code }
        return String(code.prefix(3)) + " " + String(code.suffix(3))
    }
}
