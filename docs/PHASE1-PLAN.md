# Faz 1 Planı — Keşif + Güvenli Eşleşme + Ping/Pong

> Durum: **uygulandı (PR #2), cihaz denemesi bekliyor.** Bu fazda yalnızca iskelet kurulur; pano, dosya, bildirim, telemetri modülleri yok.
>
> Plandan sapmalar: Swift protobuf kodu repoya işlenmiyor (K-19); Mac uygulaması şimdilik ad-hoc imzalı (K-20); `NEARBY_WIFI_DEVICES` istenmiyor (K-22); Android keşif kodu `app` modülünde (ayrı `core/discovery` yok, tek Android modülü Linux'ta çekirdek testlerini kolaylaştırıyor).

## Hedef

S25+ ve Mac aynı Wi-Fi'da (ya da telefon hotspot'unda):
1. Mac menü çubuğunda "Yeni cihaz eşle" → QR gösterir.
2. S25+ QR'ı okur → eşleşir. (Alternatif: listeden Mac'i seç → iki ekranda aynı 6 haneli kod → iki tarafta "Aynı".)
3. Bağlantı kalıcıdır: Mac menüsünde telefonun adı ve canlı gecikme (ms), telefonda "Mac'e bağlı" bildirimi.
4. Mac uyuyup uyanınca ya da Wi-Fi değişince 10 sn içinde kendiliğinden yeniden bağlanır.
5. Eşleşmeyi kaldırma iki tarafta çalışır.

## Çıkış ölçütleri

| # | Ölçüt | Nerede doğrulanır |
|---|---|---|
| Ç-1 | `buf lint`, `buf format`, `buf breaking` yeşil | CI `protocol.yml` |
| Ç-2 | Kotlin ve Swift aynı test vektörlerinden aynı çerçeve baytlarını, aynı 6 haneli kodu ve aynı HMAC'leri üretir | CI birim testleri |
| Ç-3 | Swift sunucu ↔ Kotlin JVM istemci: QR eşleşmesi, SAS eşleşmesi (otomatik onay test modu), 100 ping/pong, yanlış sertifikanın reddi, sunucu yeniden başlayınca 10 sn içinde yeniden bağlanma | CI `interop.yml` (macOS runner) |
| Ç-4 | İmzalı APK ve `Nexus-macOS.zip` sabit Release bağlantısında | CI `android.yml`, `macos.yml` |
| Ç-5 | Gerçek cihazda: eşleşme, gecikme gösterimi, Mac uyku/uyanma sonrası yeniden bağlanma, ekran kapalı 1 saat sonra hâlâ bağlı | Senin denemen (`docs/DEVICE-TESTING.md`) |

## Dosya oluşturma sırası

Sıra bilinçli: önce iki platformun ortak sözleşmesi ve testleri, sonra platformların saf mantığı (cihazsız test edilebilir), en son arayüz ve işletim sistemi kabuğu.

### Adım 0 — Repo temeli
1. `.gitignore`, `.editorconfig`
2. `README.md` (kısa tanıtım; kurulum bölümü Adım 7'de)
3. `LICENSE` — yalnızca lisans onayından sonra (DECISIONS K-13)

### Adım 1 — Protokol ve test vektörleri
4. `packages/protocol/proto/nexus/v1/*.proto` — **bu PR'da hazır**
5. `.github/workflows/protocol.yml` — **bu PR'da hazır** (lint + format + breaking + derleme)
6. `tools/gen-proto.sh` — `protoc` + `protoc-gen-swift` ile Swift kodu üretir (CI ile aynı komut)
7. `apps/macos/NexusKit/Sources/NexusProtocol/*.pb.swift` — üretilmiş, repoya işlenir
8. `tools/testvectors/` — küçük Kotlin JVM aracı; sabit anahtar ve nonce'larla şunları üretir:
   - `packages/protocol/testvectors/frames/*.json|.bin` (Hello, HelloAck, Ping, Pong, Pair* mesajları)
   - `packages/protocol/testvectors/pairing/qr.json`, `sas.json` (T, OKM, kod, confirm_mac, proof)
9. `protocol.yml`'e ek: üretilen Swift dosyalarının güncel olduğunu denetleyen adım

### Adım 2 — macOS çekirdeği (`apps/macos/NexusKit`, `swift test` ile)
10. `Package.swift` — hedefler: NexusProtocol, NexusTransport, NexusSecurity, NexusDiscovery, NexusSession; bağımlılıklar swift-protobuf, swift-certificates, swift-crypto
11. `NexusTransport/FrameCodec.swift` — 4 bayt uzunluk + Envelope; sınır kontrolleri
12. `NexusTransport/NexusFramer.swift` — `NWProtocolFramer` uygulaması (FrameCodec'i kullanır)
13. `NexusSecurity/Fingerprint.swift` — SPKI SHA-256, base64url, `id16`
14. `NexusSecurity/DeviceIdentity.swift` — P-256 anahtar + kendi imzalı sertifika üretimi, `SecIdentity`
15. `NexusSecurity/KeychainStore.swift` — kimliğin oturum anahtarlığında saklanması
16. `NexusSecurity/PeerStore.swift` — güvenilir cihazlar (`peers.json`)
17. `NexusSecurity/PairingCrypto.swift` — HKDF, HMAC, commitment, 6 haneli kod (test vektörlerine karşı test)
18. `NexusTransport/TLSOptions.swift` — TLS 1.3, ALPN `nexus/1`, istemci sertifikası zorunlu, sabitleme doğrulama bloğu (PAIRING/CONTROL kipleri)
19. `NexusSecurity/QrPairing.swift`, `NexusSecurity/SasPairing.swift` — sunucu tarafı durum makineleri
20. `NexusDiscovery/BonjourAdvertiser.swift` — `NWListener` hizmet yayını, TXT kaydı, `pm` anahtarı
21. `NexusSession/PeerSession.swift` — Hello/HelloAck, seq, yönlendirme
22. `NexusSession/Heartbeat.swift` — §5.2 kuralları, RTT ölçümü
23. `NexusSession/SessionServer.swift` — dinleyici, kanal türüne göre ayırma, çift bağlantı kuralı, uyku öncesi `Goodbye`
24. `NexusKit/Sources/nexus-testserver/main.swift` — CI uçtan uca testi için komut satırı sunucusu
25. `Tests/…` — FrameCodec, PairingCrypto (vektörler), TLS + yerel döngü bağlantı testleri

### Adım 3 — macOS uygulaması
26. `apps/macos/project.yml` — XcodeGen: hedef `Nexus`, `LSUIElement=YES`, macOS 14, NexusKit bağımlılığı
27. `apps/macos/Nexus/Info.plist` — `NSLocalNetworkUsageDescription`, `NSBonjourServices=[_nexus._tcp]`
28. `apps/macos/Nexus/Nexus.entitlements` — sandbox kapalı
29. `apps/macos/Nexus/NexusApp.swift` — `MenuBarExtra`, uygulama yaşam döngüsü, uyku/uyanma gözlemcisi
30. `apps/macos/Nexus/AppModel.swift` — gözlemlenebilir durum (bağlı cihazlar, gecikme, eşleşme modu)
31. `apps/macos/Nexus/UI/MenuView.swift` — cihaz satırı, gecikme, "Yeni cihaz eşle", "Eşleşmeyi kaldır"
32. `apps/macos/Nexus/UI/PairingView.swift` — QR (CoreImage) + SAS kod onay ekranı
33. `apps/macos/Nexus/LoginItem.swift` — `SMAppService` + LaunchAgent yedeği
34. `tools/signing/make-mac-cert.sh` — sabit kendi imzalı kod imzalama sertifikasını üretir (CI'da bir kez)
35. `.github/workflows/macos.yml` — `swift test`, XcodeGen, `xcodebuild` (imzasız), sabit sertifikayla `codesign`, zip, Release

### Adım 4 — Android çekirdeği (cihazsız, JVM testli)
36. `apps/android/settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, Gradle wrapper
37. `core/protocol/build.gradle.kts` — Wire eklentisi, kaynak `../../../packages/protocol/proto`
38. `core/transport/FrameCodec.kt` — Swift'teki ile aynı kurallar
39. `core/security/Fingerprint.kt`, `core/security/PairingCrypto.kt` — test vektörlerine karşı
40. `core/security/IdentityProvider.kt` — arayüz; `KeystoreIdentity.kt` (Android) ve `SoftwareIdentity.kt` (JVM testleri ve interop aracı için)
41. `core/security/PinningTrustManager.kt`, `core/security/IdentityKeyManager.kt`
42. `core/transport/TlsConnector.kt` — TLS 1.3 istemci soketi, ALPN, sabitleme
43. `core/security/QrUri.kt`, `QrPairingClient.kt`, `SasPairingClient.kt`
44. `core/security/PeerStore.kt`
45. `core/transport/PeerSession.kt`, `Heartbeat.kt`, `Reconnector.kt` (coroutines)
46. `core/discovery/NsdBrowser.kt` — `NsdManager` + `MulticastLock` (yalnız tarama süresince)
47. Testler: FrameCodec, PairingCrypto (vektörler), TLS yerel döngü, Reconnector zamanlaması

### Adım 5 — Android uygulaması
48. `app/src/main/AndroidManifest.xml` — izinler: `INTERNET`, `ACCESS_NETWORK_STATE`, `CHANGE_WIFI_MULTICAST_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, `POST_NOTIFICATIONS`, `CAMERA`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`, `NEARBY_WIFI_DEVICES` (Android 16 yerel ağ koruması için, doğrulanacak)
49. `NexusApp.kt`, `MainActivity.kt`
50. `service/NexusService.kt` — `connectedDevice` ön plan hizmeti, oturum ve yeniden bağlanma burada yaşar; açılışta (BOOT_COMPLETED) başlar
51. `ui/theme/` — sade, Apple tarzı tipografi ve renkler
52. `ui/home/HomeScreen.kt` — bağlı Mac, gecikme, durum
53. `ui/pairing/ScanQrScreen.kt` — CameraX + ZXing
54. `ui/pairing/DeviceListScreen.kt`, `ui/pairing/SasScreen.kt`
55. `ui/onboarding/BatteryGuideScreen.kt` — Samsung "Hiç uyumayan uygulamalar" adımları
56. `.github/workflows/android.yml` — birim testler, `assembleRelease`, imzalama (anahtar şifreli repoda, şifre repo sırrında), Release

### Adım 6 — Uçtan uca test
57. `tools/interop/` — `core/transport` + `core/security` + `SoftwareIdentity` kullanan Kotlin JVM istemci
58. `.github/workflows/interop.yml` — macOS runner'da `nexus-testserver`'ı başlatır, JVM istemciyle Ç-3 senaryolarını koşar

### Adım 7 — Cihazda deneme
59. `docs/DEVICE-TESTING.md` — APK kurulumu, Mac'te "Yine de Aç", izinler, Samsung pil ayarları, Ç-5 adımları
60. `README.md` — kurulum bölümü, sabit indirme bağlantıları

## Senden gerekecekler (Faz 1 sırasında)

- **Bir repo sırrı:** imza anahtarlarını şifrelemek için bir şifre (`NEXUS_IMZA_PAROLA`). Ben repo sırlarını ekleyemiyorum; adımları sırası gelince yazacağım.
- **Actions dakikası:** gizli repoda macOS derlemesi pahalı (DECISIONS K-12). Repoyu açık yapmak ya da Codemagic'e geçmek senin kararın.
- **Cihaz denemesi:** S25+ ve Mac'te Ç-5.

## Tahmini süre

Tahmin: Adım 0–6 benim tarafımda kabaca 1–2 tam çalışma günü (CI'ın ilk kurulumundaki deneme-yanılma dahil). Cihaz denemesi ve ondan çıkacak düzeltmeler buna dahil değil; Samsung pil davranışı ve macOS izinleri en çok sürpriz çıkarabilecek yerler.
