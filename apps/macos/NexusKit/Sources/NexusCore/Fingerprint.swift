import Foundation
import Security

/// Cihaz kimliği = SubjectPublicKeyInfo DER'inin SHA-256'sı (PROTOCOL §4.1).
public enum Fingerprint {
    /// P-256 SPKI öneki; ardından 65 baytlık sıkıştırılmamış nokta gelir.
    static let p256SPKIPrefix = Data(hex: "3059301306072a8648ce3d020106082a8648ce3d030107034200")!

    public static func spki(fromX963 point: Data) -> Data { p256SPKIPrefix + point }

    public static func deviceID(x963PublicKey point: Data) -> Data { sha256(spki(fromX963: point)) }

    public static func deviceID(certificate: SecCertificate) -> Data? {
        guard let key = SecCertificateCopyKey(certificate),
              let ext = SecKeyCopyExternalRepresentation(key, nil) as Data? else { return nil }
        return deviceID(x963PublicKey: ext)
    }

    public static func id16(_ id: Data) -> String { id.prefix(8).hex }
}
