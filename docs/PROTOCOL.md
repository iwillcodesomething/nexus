# Nexus Protokolü — Spesifikasyon v1.0 (taslak)

> Şemanın tek kaynağı: [`packages/protocol/proto/nexus/v1/`](../packages/protocol/proto/nexus/v1/). Bu belge şemanın **nasıl kullanılacağını** anlatır: sıralar, zaman aşımları, kriptografi, sınırlar.
> Belgede "ZORUNLU", "YAPMAMALI", "ÖNERİLİR" kelimeleri RFC 2119 anlamındadır.

## 1. Genel ilkeler

- Yalnızca yerel ağ. İnternet, sunucu, hesap yok.
- Her bayt TLS 1.3 içinde gider. Şifresiz yalnızca mDNS yayını vardır ve içinde gizli bilgi yoktur.
- Tüm mesajlar `nexus.v1.Envelope` içinde, Protocol Buffers ikili biçimindedir.
- Bilinmeyen alanlar ve bilinmeyen `oneof` türleri **görmezden gelinir** (ileriye uyumluluk); bağlantı kesilmez.

## 2. Çerçeveleme

```
┌──────────────────────────┬───────────────────────────────┐
│ uzunluk: uint32, büyük-  │ Envelope (protobuf, uzunluk   │
│ endian, 4 bayt           │ kadar bayt)                   │
└──────────────────────────┴───────────────────────────────┘
```

| Kural | Değer |
|---|---|
| Uzunluk 0 | geçersiz → `Error(MALFORMED)` ve bağlantıyı kapat |
| CONTROL ve PAIRING kanalı üst sınırı | 1 048 576 bayt (1 MiB) |
| BULK kanalı üst sınırı | 1 114 112 bayt (1 MiB + 64 KiB başlık payı) |
| Sınırı aşan uzunluk | okumadan kapat (bellek ayırma yapılmaz) |
| `seq` | gönderen başına, bağlantı başına 1'den başlar ve 1'er artar |
| `reply_to` | yanıt çerçevesinde isteğin `seq`'i, değilse 0 |
| `sent_at_ms` | Unix epoch milisaniye; yalnızca gecikme ölçümü ve günlük için, karar için kullanılmaz |

Neden sabit 4 bayt: Network.framework `NWProtocolFramer` ve Java `DataInputStream.readInt()` ile en basit, hatasız uygulanan biçim.

## 3. Keşif (mDNS / DNS-SD)

- Hizmet türü: **`_nexus._tcp`**, alan `local.`
- Örnek adı: `Nexus-<id16>` (`id16` = cihaz kimliğinin ilk 8 baytının küçük harf hex'i).
- Port: dinleyicinin işletim sisteminden aldığı rastgele port (SRV kaydında).
- TXT kaydı:

| Anahtar | Örnek | Anlam |
|---|---|---|
| `v` | `1` | protokol major sürümü |
| `id` | `3f9a1c07e2b45d10` | `id16` |
| `k` | `mac` / `phone` / `tablet` | cihaz türü |
| `pm` | `1` | yalnızca eşleşme modu açıkken bulunur |

- Cihaz adı TXT'de **yer almaz** (aynı ağdakilere ad sızdırmamak için). Ad, TLS içinde `Hello` ile gelir.
- Keşif hiçbir güven sağlamaz. Sahte yayın yalnızca bağlantı denemesine yol açar; TLS aşamasında elenir.
- Faz 1: yalnızca Mac yayın yapar, Android tarar. Faz 2: iki taraf da yayın yapar.
- Android, `MulticastLock`'u yalnızca tarama sürerken tutar.
- Keşifsiz yol: QR içindeki `h`/`p` ile doğrudan bağlanma (mDNS'in engellendiği ağlar için).

## 4. Kimlik, TLS ve eşleşme

### 4.1 Cihaz kimliği

- Her cihaz ilk açılışta bir **P-256 (secp256r1)** anahtar çifti üretir.
  - Android: Android Keystore, `PURPOSE_SIGN`, `DIGEST_SHA256`; Keystore kendi imzalı X.509 sertifikasını kendisi üretir.
  - macOS: CryptoKit `P256.Signing.PrivateKey`; swift-certificates ile kendi imzalı X.509 v3; ikisi oturum anahtarlığında bir `SecIdentity` olarak saklanır.
- Sertifika: konu `CN=Nexus <id16>`, seri numarası 16 rastgele bayt, geçerlilik 2026-01-01 — 2126-01-01, `keyUsage=digitalSignature`.
- **Cihaz kimliği (`device_id`)** = `SHA-256(DER(SubjectPublicKeyInfo))`, 32 bayt.
- Metin gösterimi: base64url, dolgusuz (43 karakter). Kısa gösterim: `id16`.

### 4.2 TLS ayarları (iki taraf için ZORUNLU)

| Ayar | Değer |
|---|---|
| Sürüm | yalnızca TLS 1.3 |
| ALPN | `nexus/1` |
| İstemci sertifikası | sunucu her zaman ister; istemci her zaman sunar (PAIRING dahil) |
| Zincir doğrulama | **yapılmaz** (CA yok). Yerine yaprak sertifikanın SPKI SHA-256'sı kontrol edilir |
| Geçerlilik tarihleri | **yok sayılır** (çevrimdışı cihazların saati yanlış olabilir) |
| CONTROL / BULK | karşı tarafın SPKI hash'i güvenilir listede olmalı; değilse el sıkışma reddedilir |
| PAIRING | her sertifika kabul edilir, hash kaydedilir; QR akışında sunucu hash'i QR'daki `fp` ile eşleşmeli |
| SNI | gönderilmez |

Platform karşılıkları: macOS `sec_protocol_options_set_verify_block` + `sec_protocol_options_set_peer_authentication_required(true)`; Android özel `X509TrustManager` (sabitleme) + Keystore anahtarını döndüren `X509KeyManager`.

### 4.3 Neden "yazılan PIN + düz ECDH" değil

Kullanıcının bir cihazda gördüğü 6 haneli PIN'i öbürüne yazdığı ve PIN'in yalnızca bir HMAC anahtarı olarak kullanıldığı basit şemada, araya giren saldırgan tek bir eşleşme trafiğini kaydedip 1 000 000 olasılığı **çevrimdışı** dakikalar içinde deneyebilir. Bunu önlemenin iki doğru yolu var: PAKE (SPAKE2/CPace) ya da kısa doğrulama dizisi (SAS) karşılaştırması. PAKE'nin iki platformda da hazır, denetlenmiş bir uygulaması yok; kendimiz yazmak risk. Bu yüzden:

- **Birincil yöntem: QR.** Mac'in parmak izini ekrandan telefona taşır; MITM imkânsız.
- **İkincil yöntem: 6 haneli kod karşılaştırma (SAS).** İki ekranda aynı kod görünür, kullanıcı iki tarafta "Aynı" der. Taahhüt-açıklama sırası sayesinde saldırganın şansı deneme başına milyonda birdir ve deneme her seferinde fark edilir.

### 4.4 QR ile eşleşme

1. Mac'te kullanıcı "Yeni cihaz eşle"ye basar. Mac eşleşme moduna girer (`pm=1`), 16 baytlık `qr_secret` üretir ve şu QR'ı gösterir:

   ```
   nexus://pair?v=1&h=192.168.1.24&p=53817&fp=<device_id base64url>&s=<qr_secret base64url>
   ```
   Birden fazla arayüz varsa `h` tekrarlanabilir (`h=…&h=…`). `qr_secret` tek kullanımlıktır ve **120 sn** sonra geçersizdir.
2. Android QR'ı okur, `h:p`'ye bağlanır (olmazsa mDNS'te `id`'si `fp`'nin ilk 8 baytı olan hizmeti arar).
3. TLS el sıkışmasında Android, sunucu sertifikasının SPKI hash'inin `fp` ile **birebir** aynı olduğunu doğrular. Değilse keser ve "Bu QR bu Mac'e ait değil" der.
4. Android → `Hello(channel=PAIRING)`, Mac → `HelloAck`.
5. Android → `PairQrRequest`:
   ```
   client_nonce = 32 rastgele bayt
   proof = HMAC-SHA256(qr_secret, "nexus-pair-qr-v1/client" ‖ fp_server ‖ fp_client ‖ client_nonce)
   ```
   `fp_*` 32 baytlık ham `device_id`; `fp_client`, Android'in TLS'te sunduğu sertifikanınki.
6. Mac kendi gözlemlediği `fp_client` ile `proof`'u **sabit zamanlı** karşılaştırır. Doğruysa:
   ```
   proof = HMAC-SHA256(qr_secret, "nexus-pair-qr-v1/server" ‖ fp_server ‖ fp_client ‖ client_nonce)
   ```
   ile `PairQrResponse(ok=true)` döner, `qr_secret`'i siler, Android'i güvenilir listeye ekler.
7. Android sunucu kanıtını doğrular, Mac'i güvenilir listeye ekler.
8. Mac → `PairResult(paired=true)`. PAIRING bağlantısı kapanır; Android hemen `CONTROL` bağlantısı açar.

### 4.5 6 haneli kod (SAS) ile eşleşme

Ön koşul: Mac eşleşme modunda (`pm=1`). Android listede Mac'i seçer ve bağlanır. İstemci = Android, sunucu = Mac.

```
Android (istemci)                                   Mac (sunucu)
  a, A = P-256 geçici anahtar; Na = 32 bayt
  C = SHA-256(A ‖ Na)
  ── PairSasCommit{C} ──────────────────────────────►
                                                    b, B = P-256 geçici anahtar; Nb = 32 bayt
  ◄────────────────────────────── PairSasKey{B, Nb} ─
  ── PairSasReveal{A, Na} ─────────────────────────►
                                                    SHA-256(A ‖ Na) == C ? değilse PairAbort
  Z = ECDH(a, B)                                    Z = ECDH(b, A)        (32 bayt x-koordinatı)
  T = SHA-256("nexus-pair-sas-v1" ‖ fp_server ‖ fp_client ‖ C ‖ B ‖ Nb ‖ A ‖ Na)
  OKM = HKDF-SHA256(ikm=Z, salt=T, info="nexus-pair-sas-v1", L=36)
  kod = (big-endian uint32(OKM[0..4]) mod 1 000 000), 6 hane, sıfır dolgulu, "123 456" biçiminde
  k_confirm = OKM[4..36]
  [ekranda kod + "Aynı" / "Farklı"]                  [ekranda kod + "Aynı" / "Farklı"]
  ── PairSasConfirm{user_confirmed, mac_c} ────────►
  ◄──────────────── PairSasConfirm{user_confirmed, mac_s} ─
  mac_c = HMAC-SHA256(k_confirm, "nexus-pair-sas-v1/confirm" ‖ "client" ‖ T)
  mac_s = HMAC-SHA256(k_confirm, "nexus-pair-sas-v1/confirm" ‖ "server" ‖ T)
  ◄──────────────────────────── PairResult{paired} ─
```

- Anahtar kodlaması: X9.63 sıkıştırılmamış nokta (65 bayt, `0x04‖X‖Y`). Alıcı noktanın eğri üzerinde olduğunu ZORUNLU olarak doğrular.
- `fp_server` ve `fp_client` her tarafın **TLS'te gerçekten gördüğü** sertifikalardan hesaplanır. Araya giren biri iki tarafa farklı sertifika sunacağı için `T` iki tarafta farklı çıkar ve kodlar uyuşmaz.
- Taahhüt (C) neden: Android anahtarını, Mac'in anahtarını görmeden önce sabitler; Mac anahtarını, Android'inkini görmeden önce gönderir. Saldırgan kodu kendisi seçemez.
- Her iki taraf da karşı tarafın `confirm_mac`'ini doğrular ve iki taraf da "Aynı" demeden güvenilir listeye ekleme yapmaz.
- Zaman aşımı: kod ekranda en fazla **120 sn**.
- Hız sınırı: aynı Mac'te arka arkaya **3** başarısız eşleşmeden sonra **60 sn** kilit.

### 4.6 Güvenilir cihaz kaydı

Her taraf her eşleşmiş cihaz için saklar: `device_id`, sertifika DER, ad, tür, eşleşme zamanı, son görülme.
- Android: uygulamanın özel deposu (Keystore anahtarı ayrıca).
- macOS: `~/Library/Application Support/Nexus/peers.json` + kimlik Keychain'de.

### 4.7 Eşleşmeyi kaldırma

Kontrol kanalında `Unpair` gönderilir, ardından `Goodbye(UNPAIRED)`. İki taraf da kaydı siler. Karşı taraf çevrimdışıysa yerel kayıt silinir; karşı taraf bir sonraki bağlanışta TLS'te reddedilir ve kendi kaydını "eşleşme kaldırılmış" olarak gösterir.

## 5. Oturum

### 5.1 Açılış

1. TCP + TLS 1.3 (§4.2).
2. İstemci 5 sn içinde `Hello` gönderir; gelmezse sunucu kapatır.
3. Sunucu kontrolleri:
   - `Hello.device_id` == TLS'te görülen sertifikanın SPKI hash'i. Değilse `Error(MALFORMED)` + kapat.
   - `version.major` == kendi major'ü. Değilse `HelloAck(accepted=false, error=UNSUPPORTED_VERSION)`.
   - `channel` CONTROL veya BULK ise cihaz güvenilir listede olmalı (TLS zaten eler; bu ikinci kontrol).
4. Sunucu `HelloAck` döner:
   - `version = {major, min(minor_c, minor_s)}`
   - `capabilities` = iki listenin modül kesişimi, her modül için `min(version)`.
   - `heartbeat_interval_ms = clamp(max(öneri_c, öneri_s), 10 000, 120 000)`.
5. `HelloAck` gelmeden ya da `accepted=false` iken başka çerçeve gönderilmez. İstemci 5 sn içinde `HelloAck` almazsa kapatır.

### 5.2 Heartbeat

- Taraflar, son **gönderdikleri** çerçeveden bu yana `I` (anlaşılan aralık) geçmişse `Ping{nonce}` gönderir. Trafik varken ping gerekmez.
- `Ping` alan taraf hemen `Pong{nonce}` döner (`reply_to` = ping'in `seq`'i).
- Ölü bağlantı: son **alınan** çerçeveden bu yana `2·I + 5 sn` geçtiyse bağlantı kapatılır ve yeniden bağlanma başlar.
- Gidiş-dönüş süresi (RTT) pong'lardan ölçülür; menüde gösterilir.
- Faz 1'de Android önerisi `I = 30 000 ms`. Ekran kapalıyken aralığın büyütülmesi Faz 2'de pil ölçümüne göre eklenecek (yeni bir mesajla, bağlantı kesmeden).
- TCP keepalive ayrıca açıktır (60 sn), ama canlılığın kaynağı uygulama heartbeat'idir.

### 5.3 Yeniden bağlanma

- Bekleme: 1, 2, 4, 8, 16, 32, 60, 60 … sn, her birine ±%20 rastgele sapma. Başarılı `HelloAck` sonrası sıfırlanır.
- Beklemeyi kısaltan olaylar (hemen dene): ağ değişimi (Android `ConnectivityManager.NetworkCallback`, macOS `NWPathMonitor`), mDNS'te cihazın yeniden görünmesi, Mac'in uykudan uyanması, kullanıcının arayüzde "Bağlan"a basması.
- Son bilinen IP/port önce denenir; başarısızsa mDNS çözümlemesi beklenir.

### 5.4 Çift bağlantı

Aynı cihaz çifti arasında en fazla bir CONTROL bağlantısı olur.
- Var olan bağlantıdan son `I` içinde çerçeve alınmamışsa: **yeni bağlantı kazanır**, eskiye `Goodbye(REPLACED)` gönderilip kapatılır.
- Var olan bağlantı canlıysa (Faz 2'deki eşzamanlı bağlanma durumu): `device_id`'si bayt bayt küçük olan tarafın **açtığı** bağlantı kalır, öteki `Goodbye(REPLACED)` ile kapanır.

### 5.5 Kapanış

- Düzgün kapanış: `Goodbye{reason}` + TLS `close_notify`.
- Mac uykuya girerken (`NSWorkspace.willSleepNotification`) `Goodbye(SLEEP)` gönderir; Android bu durumda yeniden bağlanmayı mDNS'te Mac görünene kadar bekletir (boşa deneme yapmaz, pil tasarrufu).

### 5.6 Hatalar

- Bağlantı düzeyi ölümcül hata: `Error{code}` gönder, kapat.
- İstek düzeyi hata: ilgili sonuç mesajındaki `Error` alanı (`FileReject`, `QuickActionResult` …). Bağlantı açık kalır.
- Müzakere edilmemiş bir modülün mesajı gelirse: görmezden gel ve günlüğe yaz (kapatma).

## 6. Universal Clipboard (MODULE_CLIPBOARD v1)

### 6.1 İçerik özeti

```
content_hash = SHA-256( for each item: u8(kind) ‖ u16be(len(mime)) ‖ mime ‖ u64be(len(data)) ‖ data )
```
Büyük görselde (`file_ref`) `data` yerine dosyanın SHA-256'sı kullanılır.

Metin normalizasyonu (özetten önce, iki tarafta aynı): UTF-8, satır sonları `\n`, sondaki tek `\n` korunur. Böylece Mac'in `\r` alışkanlığı ya da Android'in eklediği karakterler döngü yaratmaz.

### 6.2 Döngü önleme ve çakışma

Her tarafın tuttuğu durum: `clock` (Lamport sayacı), `last` (son uygulanan ya da gönderilen içeriğin özeti), `pending` (gönderilmiş ama henüz `ClipboardAck` gelmemiş yerel güncelleme).

```
Yerel pano değişti:
    h = content_hash(yerel içerik)
    if h == last.hash: return                  # az önce uzaktan uyguladığımız ya da gönderdiğimiz içerik
    clock += 1
    last = h
    pending = (h, clock, şimdi)
    gönder ClipboardUpdate{origin=self, hash=h, origin_clock=clock, items}

ClipboardUpdate u alındı:
    if u.origin == self: drop                  # bize geri dönmüş
    if u.hash == last.hash: ack(applied=false); return
    clock = max(clock, u.origin_clock)
    if pending != yok and şimdi - pending.at < 2 sn
       and (u.origin_clock, u.origin) < (pending.clock, self):
        ack(applied=false); return             # eşzamanlı kopyalama, bizimki kazandı
    last = u.hash                              # ÖNCE işaretle, SONRA panoya yaz
    pending = yok
    panoya yaz(u.items); ack(applied=true)

ClipboardAck{hash == pending.hash} alındı: pending = yok
```

- Normal durumda **son gelen kazanır**. Çakışma kuralı yalnızca iki taraf 2 sn içinde birbirinden habersiz kopyaladığında devreye girer: `(clock, device_id)` sözlük sırasında büyük olan kazanır; iki taraf aynı kazananda buluşur.
- `last` panoya yazmadan önce güncellenir; yazma yerel izleyiciyi tetiklediğinde özet aynı olduğu için tekrar gönderim olmaz. Döngünün ana kilidi budur.
- Telefon + tablet + Mac üçlüsünde Mac bir güncellemeyi diğer Android'e **iletebilir** (`origin` değişmeden); `origin` kontrolü yansımayı keser.

### 6.3 Sınırlar ve gizlilik

- Satır içi toplam en fazla **768 KiB**; büyük görsel `file_ref` ile BULK kanalından.
- Desteklenen: `text/plain`, `text/uri-list`, `image/png`, `image/jpeg`. Diğerleri gönderilmez.
- Gizli işaretli içerik (Mac `org.nspasteboard.ConcealedType`, `org.nspasteboard.TransientType`; Android `ClipDescription.EXTRA_IS_SENSITIVE`) **gönderilmez**.
- Mac pano yoklama aralığı 500 ms.

## 7. High-Speed File Drop (MODULE_FILE_DROP v1)

```
Gönderen                         Kontrol kanalı                         Alıcı
  ── FileOffer{transfer_id, entries[], total, chunk_size} ───────────────►
                                                     kullanıcı onayı (Mac: bildirim; Android: ayar "eşleşmiş cihazdan otomatik kabul")
  ◄──────────────────── FileAccept{transfer_id, bulk_token, resume_offsets} ─
  ═══ yeni TLS bağlantısı (mTLS) ═══  Hello{channel=BULK, transfer_id, bulk_token}
  ◄═══ HelloAck ═══
  ═══ FileChunk × n (entry 0) ═══►  ═══ FileEntryDone{0, sha256} ═══►
  ═══ FileChunk × n (entry 1) ═══►  …
  ◄──────────────────── FileProgress (≤ 4/sn) ───────────────────────────────
  ◄──────────────────── FileComplete{ok, failed_entries} ────────────────────
  BULK bağlantısını kapat
```

- `transfer_id`: 16 rastgele bayt. `bulk_token`: 32 rastgele bayt, tek kullanımlık, 60 sn geçerli; yalnızca güvenilir cihazdan ve doğru `transfer_id` ile kabul edilir.
- `chunk_size`: varsayılan 262 144 (256 KiB), en fazla 1 048 576.
- Sıra: girişler `index` sırasıyla, her girişin parçaları `offset` sırasıyla. Boşluklu ya da sırası bozuk parça → `FileComplete(ok=false, error=MALFORMED)`.
- **Geri basınç:** TCP akış denetimi yeterli; gönderen bir sonraki parçayı ancak önceki yazma tamamlanınca okur. İki tarafta da bellekteki parça sayısı en fazla 4.
- **Bütünlük:** alıcı her girişi `<ad>.nexus-part` geçici dosyasına yazar, yazarken SHA-256 hesaplar; `FileEntryDone.sha256` ve (varsa) `FileEntry.sha256` ile karşılaştırır; eşitse atomik olarak yeniden adlandırır, değilse siler.
- **Yol güvenliği:** `relative_path` NFC'ye normalleştirilir; `..`, `.`, boş parça, `\`, NUL, mutlak yol, 255 baytı aşan ad reddedilir. Hedef klasörün dışına çıkan her yol reddedilir. Aynı ad varsa `ad (1).uzantı`.
- **Yer kontrolü:** alıcı `total_bytes` + %5 boş yer yoksa `FileReject(TOO_LARGE)`.
- **Devam:** kesilen aktarımda `.nexus-part` dosyaları 24 saat tutulur. Gönderen aynı `transfer_id` ile yeniden `FileOffer` gönderir; alıcı `resume_offsets` ile kaldığı baytları bildirir (bu baytların özeti yeniden hesaplanır).
- İptal: her iki taraf `FileCancel`; geçici dosyalar silinir.

## 8. Notification Mirroring (MODULE_NOTIFICATIONS v1)

- Yön: Android → Mac (`NotificationPosted`, `NotificationRemoved`); eylemler Mac → Android.
- `key` = Android `StatusBarNotification.key`; aynı `key` ile yeni `NotificationPosted` güncelleme demektir.
- Simge: PNG, en fazla 128×128; `icon_hash = SHA-256(png)`. Mac önbellekte yoksa `NotificationIconRequest` ile ister; Android `NotificationIcon` ile yanıtlar.
- Eylemler: `action_id` Android'deki eylem dizisindeki sıra (`"0"`, `"1"`…), bildirim güncellenirse yeniden hesaplanır. Mac her farklı eylem setini bir bildirim kategorisi olarak kaydeder (`nx.<paket>.<eylem setinin özeti>`).
- Yanıt: Mac → `NotificationAction{key, action_id, reply_text, request_id}`; Android `RemoteInput.addResultsToIntent` ile `PendingIntent.send()` yapar ve `NotificationActionResult` döner. Bildirim artık yoksa `NOT_FOUND`.
- Filtre (Android tarafında, göndermeden önce): `is_ongoing`, grup özeti, Nexus'un kendi bildirimi, kullanıcının kapattığı uygulamalar gönderilmez.
- Hız sınırı: saniyede en fazla 10 `NotificationPosted`; aşanlar 250 ms içinde birleştirilir (aynı `key` için son hâli).
- Android 15'in gizlediği hassas içerik `content_redacted=true` ile gelir; Mac "İçerik telefonda gizli" gösterir.

## 9. Telemetri ve hızlı eylemler (MODULE_TELEMETRY v1, MODULE_QUICK_ACTIONS v1)

- `TelemetrySnapshot` yalnızca değişince gönderilir; pil yüzdesi değişimleri 30 sn'de bir birleştirilir. Bağlantı açılınca bir kez gönderilir. Mac `TelemetryRequest` ile isteyebilir.
- `QuickActionRequest`:
  - `RING`: `ring_seconds` (varsayılan 30, en fazla 120) boyunca `USAGE_ALARM` ses kanalında en yüksek seste çalar, titrer, tam ekran "Durdur" gösterir.
  - `STOP_RING`: çalmayı keser.
  - `SET_RINGER_MODE`: Android'de "Rahatsız Etmeyin erişimi" izni yoksa `PERMISSION_DENIED`.
  - `LOCK_SCREEN`: v1'de `UNSUPPORTED_MODULE` döner (ileride).
- Her isteğe `QuickActionResult{request_id}` ile yanıt verilir.

## 10. Sürümleme ve uyumluluk

- Paket `nexus.v1`. Alan numarası **asla** yeniden kullanılmaz; kaldırılan alan `reserved` yapılır.
- Yeni alan/mesaj/enum değeri eklemek → **minor** artar. Anlamı değiştiren her şey → **major** artar (ve yeni paket `nexus.v2`).
- CI, `main`'e karşı `buf breaking` (WIRE_JSON) çalıştırır.
- Modüller kendi sürümlerini taşır; bir modülün davranışı değişince yalnız o modülün sürümü artar.

## 11. Sınırlar ve zaman aşımları (özet)

| Ne | Değer |
|---|---|
| Kontrol/eşleşme çerçevesi | ≤ 1 MiB |
| Bulk çerçevesi | ≤ 1 MiB + 64 KiB |
| Hello / HelloAck bekleme | 5 sn |
| Heartbeat aralığı (`I`) | 10–120 sn, Faz 1'de 30 sn |
| Ölü bağlantı | `2·I + 5 sn` sessizlik |
| Yeniden bağlanma | 1 → 60 sn üstel, ±%20 |
| QR sırrı / SAS kodu | 120 sn, tek kullanım |
| Eşleşme kilidi | 3 başarısız → 60 sn |
| `bulk_token` | 60 sn, tek kullanım |
| Pano satır içi | ≤ 768 KiB |
| Dosya parçası | 256 KiB (≤ 1 MiB) |
| Yarım dosya saklama | 24 saat |
| Bildirim | ≤ 10/sn |

## 12. Test vektörleri (Faz 1'de eklenecek)

`packages/protocol/testvectors/` altında, iki platformun bayt bayt aynı sonucu üretmesi gereken sabit girdiler:
- `frames/`: her mesaj türünden örnek Envelope; `.json` (okunur) ve `.bin` (çerçeve dahil tel baytları). Kotlin ve Swift testleri `.bin`'i çözüp `.json` ile karşılaştırır. `map` alanı olmayan mesajlarda yeniden kodlama da aynı baytları üretmelidir (protobuf, `map` sırasını garanti etmez).
- `pairing/`: sabit anahtarlar ve nonce'larla `T`, `OKM`, 6 haneli kod, `confirm_mac`, QR `proof` değerleri.
