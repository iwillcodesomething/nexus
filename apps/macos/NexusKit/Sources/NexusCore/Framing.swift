import Foundation
import Network
import NexusProtocol

/// 4 bayt büyük-endian uzunluk + Envelope (PROTOCOL §2).
public enum FrameCodec {
    public static let maxControl = 1_048_576
    public static let maxBulk = 1_048_576 + 65_536

    public static func encode(_ envelope: NxEnvelope) throws -> Data {
        let body = try envelope.serializedData()
        var n = UInt32(body.count).bigEndian
        return Data(bytes: &n, count: 4) + body
    }

    /// Tek bir tam çerçeveyi çözer (test vektörleri için).
    public static func decode(_ frame: Data) throws -> NxEnvelope {
        guard frame.count >= 4 else { throw NexusError.protocolError("kısa çerçeve") }
        let bytes = [UInt8](frame.prefix(4))
        let n = Int(bytes[0]) << 24 | Int(bytes[1]) << 16 | Int(bytes[2]) << 8 | Int(bytes[3])
        guard n > 0, n <= maxControl, frame.count == 4 + n else { throw NexusError.protocolError("geçersiz uzunluk \(n)") }
        return try NxEnvelope(serializedBytes: frame.subdata(in: 4..<(4 + n)))
    }
}

/// Network.framework çerçeveleyicisi: her mesaj bir Envelope.
final class NexusFramer: NWProtocolFramerImplementation {
    static let definition = NWProtocolFramer.Definition(implementation: NexusFramer.self)
    static var label: String { "Nexus" }

    init(framer: NWProtocolFramer.Instance) {}
    func start(framer: NWProtocolFramer.Instance) -> NWProtocolFramer.StartResult { .ready }
    func wakeup(framer: NWProtocolFramer.Instance) {}
    func stop(framer: NWProtocolFramer.Instance) -> Bool { true }
    func cleanup(framer: NWProtocolFramer.Instance) {}

    func handleOutput(framer: NWProtocolFramer.Instance, message: NWProtocolFramer.Message, messageLength: Int, isComplete: Bool) {
        var n = UInt32(messageLength).bigEndian
        framer.writeOutput(data: Data(bytes: &n, count: 4))
        do { try framer.writeOutputNoCopy(length: messageLength) } catch { framer.markFailed(error: .posix(.EIO)) }
    }

    func handleInput(framer: NWProtocolFramer.Instance) -> Int {
        while true {
            var length: UInt32 = 0
            let parsed = framer.parseInput(minimumIncompleteLength: 4, maximumLength: 4) { buffer, _ in
                guard let buffer, buffer.count >= 4 else { return 0 }
                length = UInt32(buffer[0]) << 24 | UInt32(buffer[1]) << 16 | UInt32(buffer[2]) << 8 | UInt32(buffer[3])
                return 4
            }
            guard parsed else { return 4 }
            if length == 0 || length > UInt32(FrameCodec.maxControl) {
                framer.markFailed(error: .posix(.EMSGSIZE))
                return 0
            }
            let message = NWProtocolFramer.Message(definition: NexusFramer.definition)
            if !framer.deliverInputNoCopy(length: Int(length), message: message, isComplete: true) { return 0 }
        }
    }
}
