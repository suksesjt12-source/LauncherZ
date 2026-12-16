#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail

ALIAS="launcherz-release"
KEYSTORE="launcherz-release.jks"
BASE64_FILE="launcherz-keystore.base64.txt"

if ! command -v keytool >/dev/null 2>&1; then
  echo "keytool belum tersedia. Di Termux jalankan: pkg install openjdk-17"
  exit 1
fi
if ! command -v base64 >/dev/null 2>&1; then
  echo "Perintah base64 tidak tersedia."
  exit 1
fi
if [ -e "$KEYSTORE" ] || [ -e "$BASE64_FILE" ]; then
  echo "File output sudah ada. Hentikan agar keystore lama tidak tertimpa."
  echo "Pindahkan/cadangkan file lama terlebih dahulu jika memang ingin membuat kunci baru."
  exit 1
fi

echo "Membuat keystore permanen LauncherZ."
echo "Alias: $ALIAS"
echo "Simpan password yang kamu masukkan di tempat pribadi yang aman."
echo "Jangan kirim password atau file keystore ke siapa pun."
echo

keytool -genkeypair -v \
  -keystore "$KEYSTORE" \
  -storetype JKS \
  -keyalg RSA \
  -keysize 3072 \
  -validity 10000 \
  -alias "$ALIAS"

chmod 600 "$KEYSTORE"
base64 "$KEYSTORE" | tr -d '\n' > "$BASE64_FILE"
chmod 600 "$BASE64_FILE"

echo
echo "Keystore berhasil dibuat:"
echo "  $KEYSTORE"
echo "Base64 untuk GitHub Secret dibuat:"
echo "  $BASE64_FILE"
echo
echo "Jangan unggah kedua file ini ke repository atau kirim lewat chat."
echo "Tambahkan isi file Base64 dan password secara langsung ke GitHub Actions Secrets."
