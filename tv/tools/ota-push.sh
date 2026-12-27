#!/usr/bin/env bash
# Push nového APK do televize přes diagnostický server (OTA push z Macu na lokální Wi-Fi).
# Na televizi musí být otevřená obrazovka Diagnostika: appka tam spustí HTTP server.
#
# Použití:
#   tv/tools/ota-push.sh [APK] -s <adb-serial>
#   tv/tools/ota-push.sh [APK] --url http://<ip-tv>:8765/d/<token>
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
APK="$ROOT/tv/app/build/outputs/apk/debug/app-debug.apk"
SERIAL="${ANDROID_SERIAL:-}"
BASE_URL="${OTA_URL:-}"
ADB="${ANDROID_HOME:-$HOME/Library/Android/sdk}/platform-tools/adb"
[ -x "$ADB" ] || ADB=adb

usage() {
  cat <<EOF
Použití: $0 [APK] [-s SERIAL | --url http://<ip-tv>:8765/d/<token>]
  APK        cesta k APK (výchozí: tv/app/build/outputs/apk/debug/app-debug.apk)
  -s SERIAL  adb zařízení; URL se najde z otevřené obrazovky Diagnostika
  --url URL  přímá adresa diagnostického serveru bez /update
EOF
  exit "${1:-0}"
}

while [ $# -gt 0 ]; do
  case "$1" in
    -s|--serial) SERIAL="$2"; shift 2 ;;
    --url) BASE_URL="$2"; shift 2 ;;
    -h|--help) usage 0 ;;
    *) APK="$1"; shift ;;
  esac
done

if [ ! -f "$APK" ]; then
  echo "APK nenalezeno: $APK" >&2
  exit 1
fi

if [ -z "$BASE_URL" ]; then
  if [ -z "$SERIAL" ]; then
    echo "Zadejte -s SERIAL (viz 'adb devices') nebo --url http://<ip-tv>:8765/d/<token>." >&2
    echo "Na televizi mějte otevřenou obrazovku Diagnostika." >&2
    exit 2
  fi
  "$ADB" -s "$SERIAL" shell uiautomator dump /sdcard/vb_ota.xml >/dev/null 2>&1 || true
  XML=$("$ADB" -s "$SERIAL" shell cat /sdcard/vb_ota.xml 2>/dev/null || true)
  LAN=$(printf '%s' "$XML" | grep -oE 'http://[0-9.]+:[0-9]+/d/[a-f0-9]+/mcp' | head -1 || true)
  LOCAL=$(printf '%s' "$XML" | grep -oE 'http://127\.0\.0\.1:[0-9]+/d/[a-f0-9]+/mcp' | head -1 || true)
  if [ -z "$LAN" ] && [ -z "$LOCAL" ]; then
    echo "URL diagnostického serveru se nenašla. Otevřete na televizi Diagnostiku a zkuste to znovu." >&2
    exit 3
  fi
  if printf '%s' "$SERIAL" | grep -qi '^emulator-'; then
    TOKEN=$(printf '%s' "${LOCAL:-$LAN}" | sed -E 's#.*/d/([a-f0-9]+)/.*#\1#')
    PORT=$(printf '%s' "${LOCAL:-$LAN}" | sed -E 's#.*:([0-9]+)/.*#\1#')
    "$ADB" -s "$SERIAL" forward "tcp:$PORT" "tcp:$PORT" >/dev/null
    BASE_URL="http://127.0.0.1:$PORT/d/$TOKEN"
  else
    BASE_URL=$(printf '%s' "$LAN" | sed -E 's#/mcp$##')
  fi
fi

echo "Nahrávám $(basename "$APK") ($(du -h "$APK" | awk '{print $1}')) na $BASE_URL/update ..."
RESP=$(curl -sS --fail-with-body -m 240 -X POST \
  -H 'Content-Type: application/vnd.android.package-archive' \
  --data-binary "@$APK" "$BASE_URL/update") || {
  echo "Server odmítl aktualizaci: ${RESP:-bez odpovědi}" >&2
  exit 4
}
echo "$RESP"
echo "Hotovo – na televizi potvrďte instalaci ovladačem (OK / Instalovat)."
