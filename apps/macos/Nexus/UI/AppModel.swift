import AppKit
import Foundation
import NexusCore
import ServiceManagement

/// Menü çubuğu uygulamasının durumu. Tüm erişim ana iş parçacığında.
@MainActor
final class AppModel: ObservableObject {
    struct ConnectedDevice: Identifiable {
        let id: String
        let name: String
        let kind: Int
        let rttMs: Int?
    }

    struct SasPrompt {
        let code: String
        let peerName: String
        let reply: (Bool) -> Void
    }

    @Published var status = "Başlatılıyor…"
    @Published var connected: [ConnectedDevice] = []
    @Published var paired: [PeerRecord] = []
    @Published var qr: QrPairingInfo?
    @Published var sas: SasPrompt?
    @Published var lastMessage: String?
    @Published var launchAtLogin = SMAppService.mainApp.status == .enabled

    private var server: NexusServer?
    private var sessions: [ControlSession] = []
    private var refresh: Timer?
    private var observers: [NSObjectProtocol] = []

    init() {
        start()
        let center = NSWorkspace.shared.notificationCenter
        observers.append(center.addObserver(forName: NSWorkspace.willSleepNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.server?.willSleep() }
        })
        refresh = Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated { self?.updateConnected() }
        }
    }

    private func start() {
        do {
            let identity = try DeviceIdentity.loadOrCreate()
            let peers = PeerStore()
            paired = peers.all
            var events = NexusServerEvents()
            events.listening = { [weak self] port in self?.status = "Hazır · port \(port)" }
            events.paired = { [weak self] record in
                guard let self else { return }
                self.qr = nil
                self.sas = nil
                self.paired = peers.all
                self.lastMessage = "\(record.name) eşleşti."
            }
            events.pairingFailed = { [weak self] why in
                self?.sas = nil
                self?.lastMessage = "Eşleşme olmadı: \(why)"
            }
            events.confirmSas = { [weak self] code, name, reply in
                self?.sas = SasPrompt(code: code, peerName: name, reply: reply)
                NSApp.activate(ignoringOtherApps: true)
            }
            events.sessionsChanged = { [weak self] list in
                self?.sessions = list
                self?.updateConnected()
                self?.paired = peers.all
            }
            events.log = { [weak self] line in self?.lastMessage = line }
            let host = Host.current().localizedName ?? "Mac"
            let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.1.0"
            let server = NexusServer(identity: identity, peers: peers, local: LocalDevice(name: host, appVersion: version), events: events)
            try server.start()
            self.server = server
        } catch {
            status = "Başlatılamadı: \(error)"
        }
    }

    private func updateConnected() {
        connected = sessions.map { ConnectedDevice(id: $0.peer.id, name: $0.peer.name, kind: $0.peer.kind, rttMs: $0.rttMs) }
    }

    func startPairing() {
        guard let server else { return }
        qr = server.openPairing(hosts: LocalAddresses.ipv4())
        lastMessage = nil
        // QR 120 sn geçerli; süre dolunca ekrandan kaldır.
        let shown = qr
        DispatchQueue.main.asyncAfter(deadline: .now() + 120) { [weak self] in
            if self?.qr == shown { self?.qr = nil }
        }
    }

    func cancelPairing() {
        server?.closePairing()
        qr = nil
    }

    func answerSas(_ same: Bool) {
        sas?.reply(same)
        sas = nil
    }

    func unpair(_ record: PeerRecord) {
        server?.unpair(record.deviceID)
        paired.removeAll { $0.id == record.id }
    }

    func setLaunchAtLogin(_ on: Bool) {
        do {
            if on { try SMAppService.mainApp.register() } else { try SMAppService.mainApp.unregister() }
        } catch {
            lastMessage = "Oturum açılışı ayarlanamadı: \(error.localizedDescription)"
        }
        launchAtLogin = SMAppService.mainApp.status == .enabled
    }

    func quit() {
        server?.stop()
        NSApp.terminate(nil)
    }
}
