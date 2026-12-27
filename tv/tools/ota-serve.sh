#!/usr/bin/env bash
# Spustí na Macu malý HTTP server s update.json a APK pro OTA aktualizaci televize.
# Adresu, kterou skript vypíše, zadejte v TV v Nastavení → Manifest aktualizací.
#
# Použití: tv/tools/ota-serve.sh [APK] [PORT]
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
APK="${1:-$ROOT/tv/app/build/outputs/apk/debug/app-debug.apk}"
PORT="${2:-8000}"
SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
AAPT=$(ls "$SDK"/build-tools/*/aapt 2>/dev/null | tail -1 || true)

if [ ! -f "$APK" ]; then
  echo "APK nenalezeno: $APK" >&2
  exit 1
fi

BADGING=$("$AAPT" dump badging "$APK" 2>/dev/null | head -1 || true)
VERSION_CODE=$(printf '%s' "$BADGING" | sed -nE "s/.*versionCode='([0-9]+)'.*/\1/p")
VERSION_NAME=$(printf '%s' "$BADGING" | sed -nE "s/.*versionName='([^']*)'.*/\1/p")
[ -n "$VERSION_CODE" ] || { echo "Nepodařilo se zjistit versionCode z APK: $APK" >&2; exit 1; }
SHA=$(shasum -a 256 "$APK" | awk '{print $1}')

DIR=$(mktemp -d "${TMPDIR:-/tmp}/vbplayer-ota.XXXXXX")
cp "$APK" "$DIR/vbplayer.apk"
cat > "$DIR/update.json" <<EOF
{"versionCode": $VERSION_CODE, "versionName": "$VERSION_NAME", "apkUrl": "vbplayer.apk", "sha256": "$SHA"}
EOF

IP=$(ipconfig getifaddr en0 2>/dev/null || ipconfig getifaddr en1 2>/dev/null || echo "IP_MACU")
echo "APK:        $APK"
echo "Verze:      $VERSION_NAME ($VERSION_CODE)"
echo "Manifest:   http://$IP:$PORT/update.json"
echo "V TV:       Nastavení → Manifest aktualizací (update.json) → vložte výše uvedenou adresu"
echo "Alternativa bez URL: tv/tools/ota-push.sh -s <adb-serial> (TV má otevřenou Diagnostiku)"
echo "Server běží na portu $PORT, ukončíte ho Ctrl+C."
exec python3 -m http.server "$PORT" --directory "$DIR" --bind 0.0.0.0
