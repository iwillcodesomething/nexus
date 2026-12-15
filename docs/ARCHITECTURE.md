# Nexus — Sistem Mimarisi

> Durum: **Taslak v0, onay bekliyor.** Faz 1 kodu bu belge onaylanınca yazılacak.
> İlgili belgeler: [PROTOCOL.md](PROTOCOL.md) (tel protokolü), [DECISIONS.md](DECISIONS.md) (karar kaydı), [PHASE1-PLAN.md](PHASE1-PLAN.md) (ilk iskelet).

Nexus, Galaxy cihazlar (Android) ile Mac (macOS) arasında **bulut olmadan, yalnızca yerel ağ üzerinden** çalışan bir köprüdür. İnternet yokken de çalışır; hiçbir harici API'ye, hesaba ya da ücretli servise bağlı değildir.

Hedef cihazlar: Galaxy S25+, Galaxy Tab S10+ (Android), MacBook Air M4 (macOS). Galaxy Watch4 ilk sürümlerin kapsamı dışında (bkz. §9).

---

## 1. Teknoloji yığını kararı

| Katman | Seçim | Neden |
|---|---|---|
| **macOS istemcisi** | **Swift 6 + SwiftUI** (`MenuBarExtra`), minimum macOS 14 | Bellek ~30–50 MB (Tauri'de WebKit süreçleriyle ~100 MB+). Bonjour, TLS, bildirim, pano, pil, oturum açılışında başlatma gibi tüm ihtiyaçlar doğrudan Apple API'si; köprü kodu yok. Uygulama tek dilde, tek süreçte. |
| macOS ağ | **Network.framework** (`NWListener`, `NWBrowser`, `NWConnection`, `NWProtocolFramer`) | Bonjour yayını/keşfi, TLS 1.3, karşılıklı sertifika doğrulama ve çerçeveleme hepsi yerleşik; ek bağımlılık yok. |
| macOS kriptografi | **CryptoKit** + **swift-certificates** (Apple, Apache-2.0) | P-256 ECDH/ECDSA, HKDF, HMAC, SHA-256 yerleşik. Kendi imzalı cihaz sertifikası üretmek için swift-certificates. |
| macOS proje | **XcodeGen** (`project.yml`, MIT) + yerel Swift paketi `NexusKit` | `.xcodeproj` repoda tutulmaz, CI'da üretilir (birleştirme çakışması yok). Çekirdek mantık uygulamadan ayrı bir pakette durur ve macOS runner'da `swift test` ile test edilir. |
| **Android istemcisi** | **Kotlin 2 + Jetpack Compose**, minSdk 33, targetSdk 36 | Senin cihazların Android 15/16. minSdk 33 bildirim izni, ön plan hizmeti türleri ve TLS 1.3'ü sadeleştirir. |
| Android arka plan | **Foreground Service** (`connectedDevice` türü) + **NotificationListenerService** | `connectedDevice` türü süre sınırsızdır (`dataSync` Android 15'te 6 saatle sınırlı). Bildirim dinleyicisini sistem kendisi bağlar ve yeniden başlatır. |
| Android ağ | `NsdManager` (mDNS keşfi), `SSLSocket` (Conscrypt, TLS 1.3), Kotlin Coroutines | Platform API'leri; OkHttp/Ktor gibi HTTP yığınlarına gerek yok. |
| Android kriptografi | **Android Keystore** (P-256, donanım destekli) + JCA (`ECDH`, `HmacSHA256`) | Kimlik anahtarı cihazdan çıkarılamaz; Keystore sertifikayı kendisi imzalar. |
| **Paylaşılan protokol** | **Protocol Buffers (proto3)**, `packages/protocol` | Tip güvenli, ikili, küçük, iki dilde olgun üretici. Şema tek kaynak. |
| Protobuf kod üretimi | Android: **Wire** (Square, Apache-2.0). macOS: **swift-protobuf** (Apple, Apache-2.0) | Wire sade Kotlin sınıfları üretir, çalışma zamanı küçük. swift-protobuf resmi Swift üreticisi. |
| Şema denetimi | **buf** (lint + kırıcı değişiklik kontrolü) | Uzak hesap gerekmez, CI'da çevrimdışı çalışır. |
| Paylaşılan çekirdek kod | **Yok.** Paylaşılan şey sözleşmedir: `.proto` + test vektörleri | Ortak Rust/KMP çekirdeği iki platformda derleme zinciri ve hata ayıklama yükü getirir; protokol kodu küçük ve iki platformun yerel kripto API'leri yeterli. Uyumluluğu ortak test vektörleri ve CI'daki birlikte çalışma testi korur (bkz. DECISIONS K-03). |
| Taşıma | **TLS 1.3 üzerinde ham TCP + uzunluk önekli Protobuf çerçeveleri** | Senin önerdiğin WebSocket ve gRPC'yi tarttım: ikisi de bu iş için gereksiz bir HTTP katmanı ekler; gRPC Android'de sunucu tarafında ağır, Swift'te SwiftNIO getirir. Ham TLS + çerçeve iki platformda yerleşik API'lerle yazılır, gecikmesi en düşüktür. (DECISIONS K-04) |
| Derleme | **GitHub Actions** (Android: ubuntu, macOS: macos-15 arm64), yedek **Codemagic** | Bilgisayarda derleme yok; APK ve `.app` Actions'ta üretilip Release'e konur. |
| Lisans | Önerim **Apache-2.0** (GPL'siz, patent maddesi var) | Onayınla eklenecek; şimdilik LICENSE dosyası yok. Tüm bağımlılıklar Apache-2.0/MIT/BSD. |

---

## 2. Genel görünüm

```
 Galaxy S25+ / Tab S10+ (Android)                          MacBook Air M4 (macOS)
┌───────────────────────────────────┐                    ┌───────────────────────────────────┐
│ Compose arayüzü (ayarlar, eşleşme)│                    │ Menü çubuğu (SwiftUI MenuBarExtra)│
├───────────────────────────────────┤                    ├───────────────────────────────────┤
│ Modüller (plugin):                │                    │ Modüller (plugin):                │
│  Clipboard · FileDrop ·           │                    │  Clipboard · FileDrop ·           │
│  Notifications · Telemetry/Actions│                    │  Notifications · Telemetry/Actions│
├───────────────────────────────────┤   kontrol kanalı   ├───────────────────────────────────┤
│ Session (Hello, heartbeat, yönlen.)│◄═════════════════►│ Session                           │
│ Transport (TLS 1.3, çerçeve)      │   TLS 1.3 + mTLS   │ Transport (Network.framework)     │
│ Security (Keystore, eşleşme)      │◄─ ─ ─ ─ ─ ─ ─ ─ ─ ►│ Security (Keychain, eşleşme)      │
│ Discovery (NsdManager)            │  bulk kanal(lar)   │ Discovery (Bonjour)               │
├───────────────────────────────────┤                    ├───────────────────────────────────┤
│ NexusService (Foreground Service) │                    │ LaunchAgent / SMAppService        │
│ NexusNotificationListener         │                    │ UNUserNotificationCenter          │
└───────────────────────────────────┘                    └───────────────────────────────────┘
                 ▲                 aynı Wi-Fi ya da telefon hotspot'u                ▲
                 └──────────── mDNS: _nexus._tcp.local (UDP 5353) ───────────────────┘
```

Katmanlar her iki platformda aynı adlarla ve aynı sorumluluklarla kurulur. Böylece bir taraftaki davranış öbür tarafta aynı yerde aranır.

### 2.1 Katmanlar

1. **Discovery (keşif):** Cihazı `_nexus._tcp` hizmeti olarak yayınlar ve diğerlerini bulur. TXT kaydında yalnızca protokol sürümü, kısa cihaz kimliği ve tür bulunur (bkz. PROTOCOL §3). Keşif güvenlik sağlamaz; yalnız adres bulur.
2. **Security (güvenlik):** Cihazın uzun ömürlü kimlik anahtarını (P-256) ve kendi imzalı sertifikasını tutar, eşleşme akışlarını (QR ve 6 haneli kod) yürütür, güvenilir cihaz listesini (parmak izleri) saklar.
3. **Transport (taşıma):** TLS 1.3 bağlantısını kurar, karşı sertifikanın parmak izini güvenilir listeyle karşılaştırır (sabitleme), çerçeveleri okur/yazar, geri basıncı (backpressure) uygular.
4. **Session (oturum):** Hello/HelloAck ile sürüm ve modül pazarlığını yapar, heartbeat'i yürütür, yeniden bağlanmayı yönetir, gelen çerçeveyi ilgili modüle yönlendirir.
5. **Modüller:** Her özellik bağımsız bir modüldür (bkz. §4).
6. **Platform kabuğu:** Android'de ön plan hizmeti ve bildirim dinleyicisi, Mac'te menü çubuğu uygulaması ve oturum açılışında başlatma.

### 2.2 Bağlantı topolojisi

- Her eşleşmiş cihaz çifti arasında **tek bir kalıcı kontrol kanalı** vardır. Küçük ve gecikmeye duyarlı mesajlar (pano, bildirim, heartbeat, telemetri, dosya kontrol mesajları) buradan akar.
- Büyük dosyalar **ayrı bir BULK bağlantısı** üzerinden akar. Böylece 4 GB'lık bir video aktarılırken bir bildirim ya da pano güncellemesi kuyrukta beklemez (tek bağlantıdaki baş-of-line tıkanmasını önler).
- **Faz 1'de** Mac dinler (sunucu), Android bağlanır (istemci). Faz 2'de iki taraf da yayın yapar ve hangisi önce bulursa o bağlanır; çift bağlantı olursa kimliği küçük olan tarafın açtığı bağlantı kalır (PROTOCOL §5.4). Mac kapağı açıldığında telefonun hızlı yeniden bağlanması için bu simetri gerekli.
- Tablet ve telefon aynı anda Mac'e bağlanabilir; Mac her biri için ayrı oturum tutar. Android–Android (telefon ↔ tablet) bağlantısı protokol açısından aynıdır, ilk sürümlerde arayüzü yoktur.

---

## 3. Bağlantı yaşam döngüsü (özet)

```
[Keşif] → [TCP + TLS 1.3, karşılıklı sertifika] → [Hello / HelloAck] → [Aktif: heartbeat + modüller]
    ▲                                                                            │
    └────────── üstel geri çekilmeli yeniden bağlanma (1, 2, 4 … 60 sn + sapma) ◄─┘
```

- Eşleşmemiş cihaz yalnızca `PAIRING` kanalı açabilir; bu kanalda sertifika henüz güvenilir değildir ve sadece eşleşme mesajları kabul edilir.
- Eşleşmiş cihazlar `CONTROL` kanalında **karşılıklı TLS (mTLS)** ile bağlanır: iki taraf da sertifikasını sunar, iki taraf da karşı sertifikanın SHA-256 parmak izini kendi güvenilir listesinde arar. Listede yoksa bağlantı TLS düzeyinde kesilir.
- Ayrıntılar: PROTOCOL §4–§5.

---

## 4. Modül (plugin) mimarisi

Her özellik aynı küçük arayüzü uygular. Çekirdek, modülün iç işini bilmez; yalnızca kayıtlı modüllere çerçeve dağıtır.

Kotlin:
```kotlin
interface NexusModule {
    val id: Module                     // protobuf enum
    val version: Int                   // modül sürümü
    fun handles(body: Envelope.BodyCase): Boolean
    suspend fun onSessionStarted(session: PeerSession)
    suspend fun onEnvelope(session: PeerSession, envelope: Envelope)
    suspend fun onSessionEnded(peer: DeviceId)
}
```

Swift:
```swift
protocol NexusModule: Sendable {
    static var id: NxModule { get }
    static var version: UInt32 { get }
    func handles(_ body: NxEnvelope.OneOf_Body) -> Bool
    func sessionStarted(_ session: PeerSession) async
    func receive(_ envelope: NxEnvelope, from session: PeerSession) async
    func sessionEnded(_ peer: DeviceID) async
}
```

- Hello'da her taraf kendi modüllerini ve sürümlerini bildirir; HelloAck kesişimi döner. Karşı tarafta olmayan bir modüle ait mesaj gönderilmez.
- Envelope'daki `oneof` alan numaraları modüllere aralık olarak ayrılmıştır (10–59 çekirdek, 100'ler pano, 200'ler dosya, 300'ler bildirim, 400'ler telemetri). Yeni modül yeni bir aralık alır, eski numaralara dokunulmaz.
- Modüller birbirini doğrudan çağırmaz. Tek istisna: büyük pano görseli File Drop'un aktarım altyapısını kullanır (`ClipItem.file_ref`).

### 4.1 Universal Clipboard

- **Mac:** `NSPasteboard.general.changeCount` her 500 ms'de bir okunur (macOS'te pano değişim bildirimi yok; bu okuma çok ucuzdur). Değişince içerik okunur, özet çıkarılır, gönderilir.
- **Android → Mac:** Android 10'dan beri arka plandaki uygulamalar panoyu **okuyamaz**. Bu, otomatik Android→Mac pano senkronunun önündeki en büyük engel. Çözüm sırası: (1) uygulama ön plandayken otomatik, (2) "Paylaş → Nexus" ve Hızlı Ayarlar kutucuğu ile tek dokunuş, (3) Faz 3'te ölçülerek değerlendirilecek erişilebilirlik hizmeti seçeneği (pil ve gizlilik bedeli var, varsayılan kapalı). Ayrıntı ve karar: DECISIONS K-09.
- **Mac → Android:** Arka planda panoya **yazmak** serbesttir; Android 13+ küçük bir "panoya kopyalandı" uyarısı gösterir.
- **Döngü önleme:** içerik özeti (SHA-256) + kaynak cihaz kimliği + mantıksal saat. Alınan içerik panoya yazılmadan önce özeti "son uygulanan" olarak işaretlenir; yerel izleyici aynı özeti görünce göndermez (PROTOCOL §6).
- **Gizlilik:** Mac'te `org.nspasteboard.ConcealedType`/`TransientType` işaretli içerik (şifre yöneticileri) ve Android'de `EXTRA_IS_SENSITIVE` işaretli içerik gönderilmez.
- Toplam 768 KiB'a kadar içerik kontrol kanalında satır içi gider (kontrol çerçevesi üst sınırı 1 MiB); daha büyük görseller BULK kanalından.

### 4.2 High-Speed File Drop

- Gönderen teklif eder (`FileOffer`), alıcı kabul edince tek kullanımlık bir jetonla ayrı TLS bağlantısı açılır, dosya 256 KiB'lık parçalar halinde akar.
- **Bellek sabit:** hiçbir taraf dosyayı belleğe almaz. Okuma → gönderme döngüsü geri basınçlıdır (Mac'te `NWConnection.send` tamamlanınca bir sonraki parça okunur; Android'de `OutputStream.write` IO iş parçacığında bloklar). En fazla 4 parça (1 MiB) uçuşta.
- **Doğrulama:** her dosyanın SHA-256'sı akarken hesaplanır; alıcı da yazarken hesaplar; `FileEntryDone`'da karşılaştırılır. Uyuşmazsa geçici dosya silinir, `FileComplete.failed_entries` ile bildirilir.
- **Klasörler:** göreli yollu dosya listesine açılır (zip yok, ek kopya yok). `..`, mutlak yol ve sembolik bağ reddedilir.
- **Devam ettirme:** yarım kalan aktarımda alıcı `resume_offsets` ile kaldığı yeri bildirir.
- Hedef: aynı 5 GHz Wi-Fi'da 40–80 MB/sn civarı (Wi-Fi 6/6E ve router'a bağlı; ölçülecek).
- Android'de alınan dosyalar `Download/Nexus`'a MediaStore ile yazılır; Mac'te `~/Downloads/Nexus`.

### 4.3 Notification Mirroring

- Android `NotificationListenerService` bildirimi yakalar, sadeleştirir (`NotificationPosted`), simgeyi özetle önbelleğe alır (aynı simge bir kez gider).
- Mac `UNUserNotificationCenter` ile gösterir; Android eylemleri Mac'te bildirim kategorisi olarak tanımlanır, `RemoteInput` olan eylemler `UNTextInputNotificationAction` olur.
- Mac'te "Yanıtla" yazılırsa `NotificationAction` gider; Android ilgili `PendingIntent`'i `RemoteInput` verisiyle tetikler.
- Varsayılan filtre: kalıcı (ongoing) bildirimler, grup özetleri ve Nexus'un kendi bildirimi yansıtılmaz; uygulama bazında aç/kapa listesi.
- **Android 15 kısıtı:** sistem, tek kullanımlık kod gibi hassas içeriği bildirim dinleyicilerinden gizler; bu içerik Mac'te "gizli" olarak görünür (`content_redacted`). Bu kısıt aşılamaz (rol iznine bağlı).

### 4.4 Device Telemetry & Quick Actions

- Android pil yayınını (`ACTION_BATTERY_CHANGED`) ve zil modu değişimini dinler; **yalnızca değişince** gönderir (ayrıca her %1 değişimi tek başına gönderilmez, 30 sn'de bir birleştirilir). Mac menü çubuğunda gösterir.
- **Telefonumu Bul:** `USAGE_ALARM` ses kanalında, sessiz moddayken de çalan bir ses + titreşim, ekranda "Durdur" düğmesi. Rahatsız Etmeyin'i aşmak için "Rahatsız Etmeyin erişimi" izni istenir (izin yoksa DND açıkken ses kısık kalabilir; arayüz bunu söyler).
- **Zil modu değiştirme:** sessiz/titreşim/normal; Android'de yine "Rahatsız Etmeyin erişimi" gerekir.

---

## 5. Platform ayrıntıları ve kısıtlar

### 5.1 Android (Galaxy, One UI)

- **Ön plan hizmeti:** `NexusService`, `foregroundServiceType="connectedDevice"`, izinler `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_CONNECTED_DEVICE`, ön koşul olarak `CHANGE_WIFI_MULTICAST_STATE` (mDNS için zaten gerekli). Kalıcı ve sade bir bildirim gösterir ("Mac'e bağlı").
- **Samsung pil yönetimi:** One UI uygulamaları "uyuyan" ve "derin uyuyan" listelerine alıp hizmetleri durdurabilir. Kurulum ekranı kullanıcıyı adım adım şuraya götürür: Pil → *Kısıtlamasız*, Arka plan kullanım sınırları → *Hiç uyumayan uygulamalar*. Ayrıca `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` istenir. Bu adımlar yapılmazsa bağlantı ekran kapandıktan dakikalar sonra kopabilir. **En büyük işletme riski budur** (DECISIONS K-10).
- **Doze:** ön plan hizmeti olan ve pil iyileştirmesinden muaf tutulan uygulamanın ağ erişimi Doze'da kesilmez. Heartbeat aralığı 30 sn (ekran kapalıyken 60 sn); Wi-Fi radyosunu gereksiz uyandırmamak için ekran kapalıyken telemetri birleştirilir.
- **Bildirim dinleyicisi:** sistem tarafından bağlanır, süreç öldürülse bile sistem yeniden bağlar. Bağlantı ön plan hizmetinde yaşar; dinleyici bildirimleri hizmete iletir.
- **mDNS:** `WifiManager.MulticastLock` yalnızca keşif sırasında tutulur (sürekli tutmak pili yer).
- **Yerel ağ koruması:** Android 16 yerel ağ erişimini izne bağlayan korumayı isteğe bağlı olarak getirdi, sonraki sürümlerde zorunlu olması bekleniyor (`NEARBY_WIFI_DEVICES` izin ailesi). Manifest ve izin akışı Faz 1'de S25+ üzerinde doğrulanacak.
- **İmza:** APK Actions'ta sabit bir anahtarla imzalanır (anahtar şifreli repo sırrında). İlk sürümden itibaren aynı anahtar kullanılır ki güncellemeler kaldırmadan kurulsun.

### 5.2 macOS (Apple Developer hesabı olmadan)

Apple Developer hesabı olmadığı için uygulama **notarize edilemez ve Developer ID ile imzalanamaz**. Bunun dürüst sonuçları:

| Konu | Durum | Önlem |
|---|---|---|
| İlk açılış (Gatekeeper) | macOS 15'te sağ tık → Aç kısayolu kaldırıldı. İlk açılışta "doğrulanamadı" uyarısı çıkar. | Bir kez: Sistem Ayarları → Gizlilik ve Güvenlik → **"Yine de Aç"**. Ya da Terminal'de `xattr -dr com.apple.quarantine /Applications/Nexus.app`. README'de adım adım. |
| İmza kimliği | Ad-hoc imza (`codesign -s -`) her derlemede değişir. Bu, Keychain erişimini ve Yerel Ağ / Bildirim izinlerini **her güncellemede sıfırlatabilir**. | CI'da **kendi imzalı, sabit bir kod imzalama sertifikası** üretip şifreli sır olarak saklıyoruz; her sürüm aynı kimlikle imzalanır. Gatekeeper uyarısı yine çıkar ama izinler ve Keychain güncellemeler arasında korunur (DECISIONS K-06). Mac'te doğrulanacak. |
| Yerel Ağ izni (macOS 15+) | Bonjour ve LAN bağlantısı için sistem izin sorar. | `Info.plist`'e `NSLocalNetworkUsageDescription` ve `NSBonjourServices = _nexus._tcp`. |
| Bildirimler | `UNUserNotificationCenter` imzasız/ad-hoc uygulama paketinde de çalışır, ilk seferde izin sorar. Eylem ve metin yanıtı desteklenir. | Kategoriler açılışta kaydedilir. |
| Keychain | Developer hesabı olmadan Secure Enclave anahtarı ve paylaşılan erişim grupları kullanılamaz (yetki dosyası gerektirir). | Kimlik anahtarı **oturum anahtarlığında (login keychain)** yazılımsal P-256 olarak durur; erişimi uygulamanın imza kimliğine bağlı. Secure Enclave kullanılamaması bilinçli bir taviz. |
| Oturum açılışında başlatma | `SMAppService.mainApp` uygulama `/Applications`'dayken çalışır; ad-hoc imzada güvenilirliği cihazda test edilecek. | Çalışmazsa yedek: `~/Library/LaunchAgents` içine LaunchAgent plist. |
| App Sandbox | Kullanılmıyor (App Store dışı dağıtım). | Dosya ve ağ erişimi kısıtsız; bu yüzden yol doğrulaması uygulamada titizlikle yapılır. |
| Uyku | Kapak kapalıyken Mac ağdan düşer. | Mac uykuya girerken `Goodbye(SLEEP)` gönderir; uyanınca Bonjour yeniden yayınlar, telefon hızla bağlanır. |

### 5.3 Ağ ortamı

- **Wi-Fi Direct Mac ile mümkün değil:** macOS, Android'in Wi-Fi Direct'ini desteklemez (Apple'ın AWDL'si yalnız Apple cihazları arasında). Ortak Wi-Fi yoksa çözüm **telefonun hotspot'u**: Mac telefona bağlanır, aynı yerel ağ oluşur ve Nexus normal çalışır. İnternet gerekmez.
- **Okul/kurum ağları (eduroam vb.)** cihazlar arası trafiği ve çoklu yayını (multicast) çoğu zaman engeller; mDNS orada çalışmaz. Çözüm yine hotspot ya da QR'daki IP ile doğrudan bağlanma (keşifsiz).
- Router "istemci yalıtımı" açıksa aynı sonuç; arayüz bunu tespit edip hotspot önerir.

---

## 6. Güvenlik modeli

- **Tehdit modeli:** aynı Wi-Fi'daki herhangi bir cihaz (kafe, okul, misafir ağı) dinleyebilir, sahte mDNS yayını yapabilir, araya girmeye (MITM) çalışabilir.
- **Kimlik:** her cihazda bir kez üretilen P-256 anahtarı ve kendi imzalı sertifikası. Cihaz kimliği = SPKI'nin SHA-256'sı. Android'de anahtar Keystore'dan çıkarılamaz.
- **Eşleşme:** QR (önerilen; Mac'in parmak izi ekran üzerinden doğrulanmış olarak telefona geçer) ya da 6 haneli kod karşılaştırma (iki ekranda aynı kod; taahhüt-açıklama şemasıyla MITM başarı şansı deneme başına milyonda bir). Yazılan PIN + düz ECDH kullanmıyoruz, çünkü araya giren biri 6 haneli PIN'i çevrimdışı deneyerek kırabilir (PROTOCOL §4.3, DECISIONS K-05).
- **Sonraki bağlantılar:** mTLS + parmak izi sabitleme. Sertifika otoritesi yok, internet yok.
- **Gizlilik:** mDNS TXT kaydında cihaz adı yer almaz (yalnız kısa kimlik ve tür); adı ancak TLS içinde, eşleşmiş tarafa söylenir.
- **Kötüye kullanım sınırları:** eşleşme denemesi 3 başarısızlıktan sonra 60 sn kilit; çerçeve üst sınırları (kontrol 1 MiB, bulk 1 MiB + başlık); dosya yolu doğrulaması.

---

## 7. Monorepo dizin yapısı

```
nexus/
├── README.md                          # tanıtım + kurulum (Gatekeeper adımları dahil)
├── LICENSE                            # onayınla: Apache-2.0
├── .editorconfig
├── .gitignore
├── codemagic.yaml                     # yedek CI (Actions dakikası biterse macOS derlemesi)
├── .github/
│   └── workflows/
│       ├── protocol.yml               # buf lint + breaking + kod üretimi tazelik kontrolü
│       ├── android.yml                # derle, birim test, imzalı APK → Release
│       ├── macos.yml                  # swift test, xcodebuild, imza, .app.zip → Release
│       └── interop.yml                # macOS runner'da Swift sunucu ↔ Kotlin JVM istemci uçtan uca
├── docs/
│   ├── ARCHITECTURE.md                # bu belge
│   ├── PROTOCOL.md                    # tel protokolü
│   ├── DECISIONS.md                   # karar kaydı (K-01 …)
│   ├── PHASE1-PLAN.md                 # Faz 1 adım adım
│   └── DEVICE-TESTING.md              # (Faz 1) S25+ ve Mac'te deneme adımları
├── packages/
│   └── protocol/
│       ├── buf.yaml
│       ├── proto/nexus/v1/
│       │   ├── common.proto           # DeviceKind, Module, ErrorCode, ProtocolVersion
│       │   ├── envelope.proto         # kök çerçeve (oneof body)
│       │   ├── handshake.proto        # Hello, HelloAck, Goodbye, ChannelKind
│       │   ├── pairing.proto          # QR ve SAS eşleşme mesajları
│       │   ├── heartbeat.proto        # Ping, Pong
│       │   ├── clipboard.proto
│       │   ├── file_transfer.proto
│       │   ├── notification.proto
│       │   └── telemetry.proto        # telemetri + hızlı eylemler
│       └── testvectors/               # (Faz 1) iki platformun birebir aynı sonucu üretmesi gereken girdiler
│           ├── frames/                # örnek Envelope'lar: .json (okunur) + .bin (tel baytları)
│           └── pairing/               # SAS kodu, HMAC ve parmak izi hesap örnekleri
├── apps/
│   ├── android/
│   │   ├── settings.gradle.kts
│   │   ├── build.gradle.kts
│   │   ├── gradle.properties
│   │   ├── gradle/libs.versions.toml  # tüm sürümler tek yerde
│   │   ├── gradlew, gradle/wrapper/
│   │   ├── app/                       # Compose arayüzü, manifest, NexusService, bildirim dinleyicisi
│   │   │   └── src/main/kotlin/io/github/iwillcodesomething/nexus/
│   │   │       ├── NexusApp.kt
│   │   │       ├── MainActivity.kt
│   │   │       ├── service/NexusService.kt
│   │   │       ├── service/NexusNotificationListener.kt
│   │   │       └── ui/ (home, pairing, settings, theme)
│   │   ├── core/
│   │   │   ├── protocol/              # Wire, derlemede packages/protocol'den üretir
│   │   │   ├── transport/             # saf Kotlin/JVM: çerçeve kodlayıcı, TLS bağlantısı, oturum
│   │   │   ├── security/              # kimlik (Keystore), eşleşme, güvenilir cihaz deposu
│   │   │   └── discovery/             # NsdManager sarmalayıcı
│   │   └── feature/
│   │       ├── clipboard/
│   │       ├── filedrop/
│   │       ├── notifications/
│   │       └── telemetry/
│   └── macos/
│       ├── project.yml                # XcodeGen tanımı (.xcodeproj CI'da üretilir)
│       ├── Nexus/                     # uygulama hedefi
│       │   ├── NexusApp.swift         # MenuBarExtra
│       │   ├── Info.plist             # NSLocalNetworkUsageDescription, NSBonjourServices, LSUIElement
│       │   ├── Nexus.entitlements     # sandbox yok
│       │   ├── UI/ (MenuView, PairingView, SettingsView)
│       │   └── Assets.xcassets
│       └── NexusKit/                  # yerel Swift paketi, swift test ile test edilir
│           ├── Package.swift
│           ├── Sources/
│           │   ├── NexusProtocol/     # swift-protobuf ile üretilen dosyalar
│           │   ├── NexusTransport/    # NWProtocolFramer, TLS seçenekleri, bağlantı
│           │   ├── NexusSecurity/     # kimlik, Keychain, eşleşme
│           │   ├── NexusDiscovery/    # NWListener/NWBrowser Bonjour
│           │   ├── NexusSession/      # Hello, heartbeat, yönlendirme, yeniden bağlanma
│           │   └── NexusModules/      # Clipboard, FileDrop, Notifications, Telemetry
│           └── Tests/
└── tools/
    ├── gen-proto.sh                   # iki platform için kod üretimi (CI ile aynı komut)
    ├── interop/                       # Kotlin JVM test istemcisi (CI uçtan uca testi için)
    ├── testvectors/                   # test vektörlerini üreten küçük Kotlin JVM aracı
    └── signing/                       # Mac sabit imza sertifikası üretme betiği (bir kez)
```

Kod üretimi: Swift tarafındaki üretilen dosyalar repoya **işlenir** (Xcode'un derleme sırasında `protoc` çalıştırması gerekmesin diye); CI `protocol.yml` bunların şemayla aynı olduğunu kontrol eder. Kotlin tarafında Wire Gradle eklentisi kodu her derlemede `packages/protocol`'den üretir, repoya işlenmez.

---

## 8. Derleme ve dağıtım (bilgisayarsız)

- Her şey GitHub Actions'ta derlenir. Android: `ubuntu-latest`, JDK 17, Gradle önbellekli. macOS: `macos-15` (Apple Silicon), Xcode 16+.
- Çıktılar sabit bağlantılı GitHub Release'e konur:
  - `releases/latest/download/nexus.apk`
  - `releases/latest/download/Nexus-macOS.zip`
- **Maliyet uyarısı:** repo gizli. Gizli repolarda macOS runner dakikası 10 kat sayılır ve bu ay başka repolarında Actions bütçesi derlemeleri durdurmuştu. Seçenekler: (a) repoyu açık yapmak (açık kaynak dediğin için mantıklı; Actions sınırsız), (b) macOS derlemesini Codemagic'in ücretsiz dakikalarına taşımak, (c) ay başını beklemek. Repo görünürlüğünü ben değiştirmiyorum; karar senin (DECISIONS K-12).

---

## 9. Kapsam dışı (şimdilik)

- **Galaxy Watch4 (Wear OS):** telefon üzerinden telemetri/bildirim zaten Watch'a gider; ayrı Wear uygulaması Faz 5+ adayı.
- **Ekranı tablet/telefona genişletme, ses yönlendirme, arama/SMS:** eski NSE hedeflerindeydi; bu mimari bunlara yer bırakır (yeni modül aralığı), ama ilk dört modülden sonra planlanacak.
- **Yapay zekâ:** bu belgede yok; ileride yerel model olarak ayrı modül.
- iPhone/Windows: desteklenmiyor.

---

## 10. Fazlar

| Faz | Kapsam | Çıkış ölçütü |
|---|---|---|
| **1** | Keşif + güvenli eşleşme (QR ve 6 haneli kod) + kalıcı bağlantı + ping/pong | S25+ Mac'i bulur, eşleşir, Mac menüsünde canlı gecikme (ms) görünür; Mac uyuyup uyanınca 10 sn içinde yeniden bağlanır. CI'da uçtan uca test yeşil. |
| 2 | Universal Clipboard + simetrik bağlantı | Metin/link Mac→S25+ 300 ms altında; Android→Mac paylaş/kutucuk ile. |
| 3 | File Drop | 2 GB video, sabit bellekle, SHA-256 doğrulamalı; klasör; devam ettirme. |
| 4 | Bildirim yansıtma + yanıt | WhatsApp mesajına Mac'ten yanıt. |
| 5 | Telemetri + hızlı eylemler | Pil Mac menüsünde; Telefonumu Bul sessizde çalar. |
