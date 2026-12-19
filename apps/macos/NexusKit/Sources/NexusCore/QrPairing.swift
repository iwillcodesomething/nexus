import Foundation

/// `nexus://pair?v=1&h=…&p=…&fp=…&s=…` (PROTOCOL §4.4).
public struct QrPairingInfo: Equatable {
    public var hosts: [String]
    public var port: UInt16
    public var serverFingerprint: Data
    public var secret: Data

    public var uri: String {
        var s = "nexus://pair?v=1"
        for h in hosts { s += "&h=" + (h.addingPercentEncoding(withAllowedCharacters: .alphanumerics.union(CharacterSet(charactersIn: ".-_~"))) ?? h) }
        s += "&p=\(port)&fp=\(serverFingerprint.base64URL)&s=\(secret.base64URL)"
        return s
    }
}
