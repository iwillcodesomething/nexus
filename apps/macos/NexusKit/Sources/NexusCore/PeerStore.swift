import Foundation

/// Eşleşmiş (güvenilir) cihaz (PROTOCOL §4.6).
public struct PeerRecord: Codable, Equatable, Identifiable {
    public var deviceID: Data
    public var name: String
    public var kind: Int
    public var pairedAt: Date
    public var lastSeen: Date?
    public var id: String { deviceID.base64URL }
}

/// `~/Library/Application Support/Nexus/peers.json` içinde güvenilir cihaz listesi.
public final class PeerStore {
    private let url: URL
    private let lock = NSLock()
    private var peers: [String: PeerRecord] = [:]

    public init(url: URL = PeerStore.defaultURL) {
        self.url = url
        if let data = try? Data(contentsOf: url), let list = try? JSONDecoder().decode([PeerRecord].self, from: data) {
            for p in list { peers[p.id] = p }
        }
    }

    public static var defaultURL: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return base.appendingPathComponent("Nexus/peers.json")
    }

    public var all: [PeerRecord] { lock.withLock { peers.values.sorted { $0.pairedAt < $1.pairedAt } } }

    public func isTrusted(_ id: Data) -> Bool { lock.withLock { peers[id.base64URL] != nil } }

    public func find(_ id: Data) -> PeerRecord? { lock.withLock { peers[id.base64URL] } }

    public func put(_ record: PeerRecord) { lock.withLock { peers[record.id] = record }; save() }

    public func remove(_ id: Data) { lock.withLock { _ = peers.removeValue(forKey: id.base64URL) }; save() }

    public func touch(_ id: Data) {
        lock.withLock { peers[id.base64URL]?.lastSeen = Date() }
        save()
    }

    private func save() {
        let list = all
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        if let data = try? JSONEncoder().encode(list) { try? data.write(to: url, options: .atomic) }
    }
}
