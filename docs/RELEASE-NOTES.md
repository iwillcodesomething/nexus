## Nexus 0.1.0: Faz 1 (bağlantı iskeleti)

Galaxy (Android) ile Mac arasında yalnızca yerel ağda çalışan güvenli bağlantının ilk sürümü.

**Neler var**
- Mac, yerel ağda Bonjour ile kendini duyurur; telefon onu bulur.
- Güvenli eşleşme: Mac'teki QR kodu okutarak ya da iki ekranda aynı 6 haneli kodu onaylayarak.
- Kalıcı, uçtan uca şifreli bağlantı (TLS 1.3, karşılıklı sertifika). Mac menü çubuğunda canlı gecikme.
- Bağlantı koparsa (Mac uyudu, Wi-Fi değişti, telefon yeniden başladı) kendiliğinden yeniden kurulur.
- İnternet, hesap, sunucu yok.

**Henüz yok:** ortak pano, dosya aktarımı, bildirim yansıtma, pil/telefonumu bul (Faz 2–5).

**Kurulum ve deneme:** `docs/DEVICE-TESTING.md`.

**Dosyalar**
- `nexus.apk`: Android 13 ve üstü (Galaxy S25+, Tab S10+).
- `Nexus-macOS.zip`: macOS 14 ve üstü, Apple Silicon. Apple Developer hesabı olmadan imzalandığı için ilk açılışta Sistem Ayarları › Gizlilik ve Güvenlik › **Yine de Aç** gerekir.
- `SHA256SUMS.txt`: dosya özetleri.
