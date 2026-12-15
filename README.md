# Nexus

Galaxy (Android) ile Mac (macOS) arasında **bulutsuz, yalnızca yerel ağda** çalışan ekosistem köprüsü: ortak pano, hızlı dosya aktarımı, bildirim yansıtma ve telefon durumu/hızlı eylemler.

- İnternet, hesap ya da harici API gerekmez.
- Bağlantılar uçtan uca TLS 1.3 ile şifrelidir; cihazlar QR ya da 6 haneli kodla bir kez eşleşir.

> Durum: **Mimari aşaması.** Henüz çalışan uygulama yok. Önce aşağıdaki belgeler onaylanacak, sonra Faz 1 kodlanacak.

## Belgeler

- [Sistem mimarisi](docs/ARCHITECTURE.md) — teknoloji yığını, katmanlar, modüller, platform kısıtları, dizin yapısı
- [Protokol](docs/PROTOCOL.md) — çerçeveleme, keşif, eşleşme kriptografisi, oturum, modül mesajları
- [Karar kaydı](docs/DECISIONS.md)
- [Faz 1 planı](docs/PHASE1-PLAN.md) — keşif + eşleşme + ping/pong için dosya sırası
- [Protokol şeması](packages/protocol/proto/nexus/v1/) — Protocol Buffers

## Dizinler

```
apps/android     Kotlin + Jetpack Compose (Galaxy telefon ve tablet)
apps/macos       Swift + SwiftUI menü çubuğu uygulaması
packages/protocol  .proto şeması ve test vektörleri
docs/            belgeler
tools/           kod üretimi, test ve imza betikleri
```
