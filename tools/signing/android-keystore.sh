#!/usr/bin/env bash
# APK imza anahtarını hazırlar ve Gradle'a ortam değişkenleriyle verir.
# - NEXUS_IMZA_PAROLA varsa ve tools/signing/nexus-android.keystore.enc repoda varsa: onu çözer (kalıcı anahtar).
# - NEXUS_IMZA_PAROLA var ama şifreli dosya yoksa: yeni anahtar üretir, şifreler ve iş çıktısı olarak yükler;
#   bu dosya bir kez repoya işlenir, sonraki tüm sürümler aynı anahtarla imzalanır.
# - Parola yoksa: geçici anahtar (her derlemede farklı; güncelleme için uygulamayı kaldırıp kurmak gerekir).
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
ks="$RUNNER_TEMP/nexus.keystore"
enc="$here/nexus-android.keystore.enc"
alias=nexus
if [ -n "${NEXUS_IMZA_PAROLA:-}" ] && [ -f "$enc" ]; then
  openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -in "$enc" -out "$ks" -pass env:NEXUS_IMZA_PAROLA
  pass="$NEXUS_IMZA_PAROLA"
  echo "Kalıcı imza anahtarı kullanılıyor."
elif [ -n "${NEXUS_IMZA_PAROLA:-}" ]; then
  pass="$NEXUS_IMZA_PAROLA"
  keytool -genkeypair -keystore "$ks" -storetype PKCS12 -alias "$alias" -keyalg EC -groupname secp256r1 \
    -sigalg SHA256withECDSA -validity 36500 -storepass "$pass" -keypass "$pass" -dname "CN=Nexus, O=iwillcodesomething"
  mkdir -p "$RUNNER_TEMP/imza"
  openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -in "$ks" -out "$RUNNER_TEMP/imza/nexus-android.keystore.enc" -pass env:NEXUS_IMZA_PAROLA
  echo "::notice::Yeni kalıcı anahtar üretildi; 'imza-anahtari' çıktısındaki .enc dosyası tools/signing/ altına işlenmeli."
  echo "NEXUS_NEW_KEY=1" >> "$GITHUB_ENV"
else
  pass="$(openssl rand -hex 16)"
  keytool -genkeypair -keystore "$ks" -storetype PKCS12 -alias "$alias" -keyalg EC -groupname secp256r1 \
    -sigalg SHA256withECDSA -validity 36500 -storepass "$pass" -keypass "$pass" -dname "CN=Nexus (geçici)"
  echo "::warning::NEXUS_IMZA_PAROLA yok; APK geçici bir anahtarla imzalandı."
fi
{
  echo "NEXUS_KEYSTORE=$ks"
  echo "NEXUS_KEYSTORE_PASS=$pass"
  echo "NEXUS_KEY_ALIAS=$alias"
} >> "$GITHUB_ENV"
echo "::add-mask::$pass"
