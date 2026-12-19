# Cihazda Deneme (Faz 1)

Faz 1'in son çıkış ölçütü (Ç-5) gerçek cihazda denenir: Galaxy S25+ (ya da Tab S10+) ve MacBook Air M4, aynı Wi-Fi'da veya Mac telefonun hotspot'una bağlıyken.

## 1. Kurulum

**Mac**
1. Release sayfasından `Nexus-macOS.zip`'i indir, çift tıkla, çıkan `Nexus.app`'i **Uygulamalar** klasörüne sürükle.
2. Nexus'u aç. "Doğrulanamadı" uyarısı çıkarsa: **Sistem Ayarları › Gizlilik ve Güvenlik**'te en altta Nexus için **Yine de Aç**'a bas, sonra tekrar aç. (Apple Developer hesabı olmadığı için bu adım bir kez gerekir.) Bu seçenek görünmezse Terminal'de: `xattr -dr com.apple.quarantine /Applications/Nexus.app`
3. "Yerel ağdaki cihazları bulmak istiyor" sorusuna **İzin Ver**.
   Anahtar zinciri (keychain) erişimi sorulursa Mac parolanı yazıp **Her Zaman İzin Ver**'e bas; Nexus kimlik anahtarını orada tutar.
4. Menü çubuğunda telefon simgesi görünür. Durum satırında "Hazır · port …" yazmalı.

**Galaxy**
1. Release sayfasından `nexus.apk`'yı indir ve kur (bilinmeyen kaynak izni isteyebilir).
2. Nexus'u aç, bildirim iznini ver.

## 2. Eşleşme (QR)
1. Mac'te menüden **Yeni cihaz eşle**.
2. Telefonda **QR kodu okut**, kamera iznini ver, Mac ekranındaki kodu okut.
3. Beklenen: telefonda "… ile eşleşildi", Mac menüsünde telefonun adı ve birkaç saniye içinde **Bağlı · N ms**.

## 3. Eşleşme (6 haneli kod) — QR yerine
1. Önce telefonda eşleşmeyi kaldır, Mac'te de **Eşleşmeyi kaldır**.
2. Mac'te **Yeni cihaz eşle**. Telefonda QR okutmak yerine "Yakındaki Mac'ler" listesinden Mac'e dokun.
3. Beklenen: iki ekranda **aynı** 6 haneli kod. İki tarafta da **Aynı**'ya bas → eşleşme tamamlanır.
4. Bir tarafta **Farklı**'ya basınca eşleşme olmamalı.

## 4. Kalıcılık
| Deneme | Beklenen |
|---|---|
| Telefon ekranını kapat, 10 dk bekle, Mac menüsüne bak | Hâlâ **Bağlı** |
| Mac kapağını kapat, 1 dk sonra aç | 10 sn içinde yeniden **Bağlı** |
| Telefonda Wi-Fi'ı kapatıp aç | Kendiliğinden yeniden bağlanır |
| Telefonu yeniden başlat | Açılışta kendiliğinden bağlanır |
| Ekran kapalı 1 saat | Hâlâ bağlı (kopuyorsa 5. adım) |

## 5. Kopuyorsa (Samsung pil yönetimi)
- Telefonda Nexus'taki **Kısıtlamayı kaldır** düğmesi.
- **Ayarlar › Pil › Arka plan kullanım sınırları › Hiç uyumayan uygulamalar › +** › Nexus.
- **Ayarlar › Uygulamalar › Nexus › Pil › Kısıtlamasız.**

## 6. Bilinen sınırlar
- Okul/kurum Wi-Fi'ları (eduroam vb.) cihazlar arası trafiği engelleyebilir; orada telefonun hotspot'unu kullan.
- Mac uygulaması ad-hoc imzalı: güncellemelerde Yerel Ağ izni ve anahtar erişimi yeniden sorulabilir (DECISIONS K-06).
- Bu sürümde pano, dosya, bildirim ve telemetri yok; yalnızca bağlantı iskeleti (Faz 1).

Bir adım beklenenden farklı giderse hangi adım olduğunu ve ekranda ne yazdığını iletmen yeterli.
