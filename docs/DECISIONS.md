# Karar Kaydı

Her karar bir kez yazılır; değişirse eski satır silinmez, yeni karar "yerine geçer" notuyla eklenir.
Durum: **Karar** (uygulanacak) · **Öneri** (senin onayını bekliyor) · **Açık** (ölçüm/deneme gerekli).

| No | Konu | Karar | Durum |
|---|---|---|---|
| K-01 | macOS istemcisi | Swift 6 + SwiftUI `MenuBarExtra`, macOS 14+. Tauri reddedildi: WebKit süreçleriyle bellek 2–3 kat, menü çubuğu/bildirim/pano/Bonjour için yine native köprü yazmak gerekir, iki dil. | Karar |
| K-02 | Android istemcisi | Kotlin 2 + Compose, minSdk 33, targetSdk 36. Cihazların Android 15/16; eski sürüm desteği maliyetine değmez. | Karar |
| K-03 | Paylaşılan çekirdek | Ortak çalışma zamanı kodu (Rust/KMP) **yok**. Paylaşılan: `.proto` şeması + test vektörleri + CI'da uçtan uca birlikte çalışma testi. İki platformun yerel kripto ve ağ API'leri yeterli; ortak çekirdek derleme zinciri ve hata ayıklama yükü getirir. | Karar |
| K-04 | Taşıma | TLS 1.3 üzerinde ham TCP + 4 bayt uzunluk önekli Protobuf çerçeve. WebSocket: tarayıcı istemcisi olmadığı için HTTP yükseltme katmanı fayda getirmiyor, Android'de sunucu tarafı ek kütüphane ister. gRPC: HTTP/2 yığını, Swift'te SwiftNIO, Android'de sunucu ağır. Çerçeveleme Transport katmanında yalıtılmış; ileride değiştirmek modülleri etkilemez. | Karar |
| K-05 | Eşleşme | Birincil QR (Mac parmak izi + tek kullanımlık sır). İkincil 6 haneli kod **karşılaştırma** (taahhüt-açıklamalı ECDH + HKDF, PROTOCOL §4.5). "Yazılan PIN + ECDH" reddedildi: araya giren saldırgan PIN'i çevrimdışı kırabilir. Sonraki bağlantılar mTLS + parmak izi sabitleme. | Karar |
| K-06 | macOS imzası | Developer hesabı yok. CI'da bir kez **kendi imzalı kod imzalama sertifikası** üretilir, senin şifrenle şifrelenip repoda durur, her sürüm aynı kimlikle imzalanır. Amaç: Keychain erişimi, Yerel Ağ ve Bildirim izinlerinin güncellemelerde sıfırlanmaması. Gatekeeper uyarısı ilk açılışta yine çıkar ("Yine de Aç"). | Açık (Mac'te doğrulanacak) |
| K-07 | Kimlik anahtarı | Her cihazda P-256. Android: Keystore (donanım destekli, çıkarılamaz). macOS: login keychain'de yazılımsal anahtar; Secure Enclave Developer hesabı olmadan gereken yetkiyi alamadığı için kullanılmıyor. | Karar |
| K-08 | Kanal ayrımı | Kalıcı tek CONTROL kanalı + dosya başına ayrı BULK bağlantısı. Büyük dosya, bildirim ve panoyu bekletmesin. | Karar |
| K-09 | Android → Mac pano | Android 10+ arka planda pano okumayı engelliyor. Faz 2: ön plandayken otomatik, arka planda "Paylaş → Nexus" ve Hızlı Ayarlar kutucuğu. Erişilebilirlik hizmetiyle otomatik okuma Faz 3'te pil/gizlilik ölçülerek ayrıca değerlendirilecek, varsayılan kapalı. | Karar (yöntem), Açık (erişilebilirlik) |
| K-10 | Samsung pil yönetimi | `connectedDevice` türünde ön plan hizmeti + pil iyileştirme muafiyeti + kurulumda "Hiç uyumayan uygulamalar" rehberi. Bağlantı kopma oranı S25+'ta gece boyu ölçülecek. | Açık (cihazda ölçülecek) |
| K-11 | Protobuf araçları | Android: Wire (derlemede üretim). macOS: swift-protobuf (üretilen dosyalar repoda, CI tazeliğini denetler). Şema denetimi: buf lint + breaking. | Karar |
| K-12 | Derleme ve maliyet | GitHub Actions; yedek Codemagic (macOS). Repo gizli olduğu sürece macOS dakikası 10 kat sayılır ve bu ay başka repolarında bütçe derlemeleri durdurmuştu. Repoyu açık yapmak senin kararın; ben görünürlüğü değiştirmiyorum. | Öneri (senin kararın) |
| K-13 | Lisans | Apache-2.0 öneriyorum: GPL'siz, ticari kullanıma açık, patent maddesi seni ve katkıda bulunanları korur. Alternatif MIT (daha kısa, patent maddesi yok). Bağımlılıkların hepsi Apache-2.0/MIT/BSD. LICENSE dosyası onayınla eklenecek. | Öneri |
| K-14 | Faz 1 topolojisi | Mac dinler (sunucu), Android bağlanır. Faz 2'de iki taraf da yayın yapar ve bağlanabilir; çift bağlantı kuralı PROTOCOL §5.4. | Karar |
| K-15 | Wi-Fi Direct | macOS Android Wi-Fi Direct'i desteklemiyor. Ortak Wi-Fi yoksa telefon hotspot'u; mDNS'in engellendiği ağlarda QR'daki IP ile doğrudan bağlanma. | Karar |
| K-16 | Galaxy Watch4 | İlk beş fazın kapsamı dışında. | Karar |
| K-17 | QR okuma | CameraX + ZXing (Apache-2.0), tamamen çevrimdışı. Google'ın kod tarayıcısı ilk kullanımda modül indirdiği ve Play hizmetlerine bağlı olduğu için seçilmedi. | Karar |
| K-18 | Uygulama kimliği | Android paket adı ve Java paketi `io.github.iwillcodesomething.nexus` (sana ait bir alan adı olmadığı için GitHub hesabına bağlı). macOS bundle id `io.github.iwillcodesomething.nexus.mac`. | Karar |
| K-19 | Swift protobuf kodu | K-11'in yerine geçer (yalnız Swift kısmı): `.pb.swift` dosyaları repoya işlenmez, CI'da ve Mac'te `tools/gen-proto.sh` ile üretilir. Neden: Linux geliştirme ortamında Swift üreticisi yok; üretilen kodun şemadan kopması böylece imkânsız. | Karar |
| K-20 | Faz 1 macOS imzası | Sabit kendi imzalı sertifika (K-06) doğrulanana kadar Mac uygulaması ad-hoc imzalanır. Etkisi: güncellemelerde Yerel Ağ izni ve anahtar erişimi yeniden sorulabilir. | Karar (geçici) |
| K-21 | APK imzası | `NEXUS_IMZA_PAROLA` repo sırrı varsa kalıcı anahtar (şifreli olarak repoda), yoksa her derlemede geçici anahtar. Geçici anahtarla imzalı sürüm güncellenirken uygulamanın kaldırılıp kurulması gerekir. | Karar |
| K-22 | Android 16 yerel ağ izni | Faz 1'de `NEARBY_WIFI_DEVICES` istenmiyor; Android 16'da koruma isteğe bağlı. Zorunlu hale geldiğinde eklenecek. | Karar |
