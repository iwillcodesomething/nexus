import Foundation
import NexusCore

// Uçtan uca CI testi için komut satırı sunucusu (Faz 1 Ç-3).
// Kullanım: nexus-testserver [--port N] [--label etiket] [--peers dosya] [--auto-confirm]
var port: UInt16 = 0
var label = "io.github.iwillcodesomething.nexus.testserver"
var peersPath = NSTemporaryDirectory() + "nexus-test-peers.json"
var autoConfirm = false
var args = CommandLine.arguments.dropFirst().makeIterator()
while let a = args.next() {
    switch a {
    case "--port": port = UInt16(args.next() ?? "0") ?? 0
    case "--label": label = args.next() ?? label
    case "--peers": peersPath = args.next() ?? peersPath
    case "--auto-confirm": autoConfirm = true
    default: break
    }
}
setvbuf(stdout, nil, _IOLBF, 0)

do {
    DeviceIdentity.delete(label: label)
    try? FileManager.default.removeItem(atPath: peersPath)
    let identity = try DeviceIdentity.loadOrCreate(label: label)
    let peers = PeerStore(url: URL(fileURLWithPath: peersPath))
    var server: NexusServer!
    var events = NexusServerEvents()
    func reopen() {
        let info = server.openPairing(hosts: ["127.0.0.1"])
        print("QR=\(info.uri)")
    }
    events.listening = { p in print("PORT=\(p)"); print("ID=\(identity.deviceID.hex)"); reopen() }
    events.paired = { r in print("PAIRED=\(r.name)"); reopen() }
    events.pairingFailed = { why in print("PAIR_FAILED=\(why)"); reopen() }
    events.confirmSas = { code, name, reply in print("SAS=\(code) \(name)"); reply(autoConfirm) }
    events.sessionsChanged = { list in print("SESSIONS=\(list.count) RTT=\(list.compactMap { $0.rttMs }.map(String.init).joined(separator: ","))") }
    events.log = { print("LOG=\($0)") }
    server = NexusServer(identity: identity, peers: peers, local: LocalDevice(name: "CI Mac", appVersion: "test"), events: events)
    try server.start(port: port)
    signal(SIGTERM) { _ in exit(0) }
    RunLoop.main.run()
} catch {
    print("ERROR=\(error)")
    exit(1)
}
