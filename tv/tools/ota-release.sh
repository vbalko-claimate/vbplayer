#!/usr/bin/env bash
# Vydá nové APK jako GitHub Release (tag vMAJOR.MINOR.PATCH) a nahraje vbplayer.apk + update.json.
# Aplikace v TV si pak z výchozí adresy .../releases/latest/download/update.json sama najde update.
#
# Použití: tv/tools/ota-release.sh v0.2.1 ["poznámky k vydání"]
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/../.." && pwd)
TAG="${1:-}"
NOTES="${2:-}"
if [ -z "$TAG" ]; then
  echo "Použití: $0 vMAJOR.MINOR.PATCH [\"poznámky\"]" >&2
  exit 2
fi
if ! [[ "$TAG" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
  echo "Tag musí být ve tvaru vMAJOR.MINOR.PATCH (např. v0.2.1)." >&2
  exit 2
fi
MAJOR="${BASH_REMATCH[1]}"
MINOR="${BASH_REMATCH[2]}"
PATCH="${BASH_REMATCH[3]}"
VERSION="${TAG#v}"
VERSION_CODE=$((1000000000 + 10#$MAJOR * 1000000 + 10#$MINOR * 1000 + 10#$PATCH))

command -v gh >/dev/null || { echo "Chybí GitHub CLI (gh)." >&2; exit 1; }
gh auth status >/dev/null 2>&1 || { echo "Nejdřív se přihlas: gh auth login" >&2; exit 1; }
REPO=$(cd "$ROOT" && gh repo view --json nameWithOwner -q .nameWithOwner)

export ANDROID_HOME="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21}"

echo "Sestavuji VBPlayer $VERSION (versionCode $VERSION_CODE)…"
(cd "$ROOT/tv" && VBPLAYER_VERSION_NAME="$VERSION" VBPLAYER_VERSION_CODE="$VERSION_CODE" \
  ./gradlew --console=plain --no-configuration-cache :app:assembleRelease)

APK="$ROOT/tv/app/build/outputs/apk/release/app-release.apk"
[ -f "$APK" ] || { echo "APK se nenalezlo: $APK" >&2; exit 1; }

DIR=$(mktemp -d "${TMPDIR:-/tmp}/vbplayer-release.XXXXXX")
trap 'rm -rf "$DIR"' EXIT

# Android novou verzi nainstaluje jen se stejným podpisem. Bez VBPLAYER_KEYSTORE_PATH podepisuje ladicí klíč
# tohoto počítače, proto se podpis před zveřejněním vždy porovná s posledním vydáním.
APKSIGNER=$(ls "$ANDROID_HOME"/build-tools/*/apksigner 2>/dev/null | tail -1 || true)
[ -n "$APKSIGNER" ] || { echo "Chybí apksigner (Android SDK build-tools), podpis nejde ověřit." >&2; exit 1; }
signer() { "$APKSIGNER" verify --print-certs "$1" | sed -nE 's/^.*certificate SHA-256 digest: ([0-9a-f]+)$/\1/p' | sort -u; }
NEW_SIGNER=$(signer "$APK")
[ -n "$NEW_SIGNER" ] || { echo "Podpis nového APK se nepodařilo přečíst." >&2; exit 1; }
LAST=$(cd "$ROOT" && gh release list --exclude-drafts --exclude-pre-releases --limit 1 --json tagName -q '.[].tagName')
if [ -n "$LAST" ]; then
  mkdir "$DIR/last"
  (cd "$ROOT" && gh release download "$LAST" --pattern vbplayer.apk --dir "$DIR/last")
  OLD_SIGNER=$(signer "$DIR/last/vbplayer.apk")
  if [ "$NEW_SIGNER" != "$OLD_SIGNER" ]; then
    echo "Nové APK je podepsané jiným klíčem než vydání $LAST, televize by ho odmítla. Nic se nezveřejnilo." >&2
    echo "Nastavte VBPLAYER_KEYSTORE_PATH, VBPLAYER_KEYSTORE_PASSWORD, VBPLAYER_KEY_ALIAS a VBPLAYER_KEY_PASSWORD." >&2
    exit 1
  fi
elif [ -z "${VBPLAYER_KEYSTORE_PATH:-}" ]; then
  echo "První vydání potřebuje stálý klíč: nastavte VBPLAYER_KEYSTORE_PATH. Nic se nezveřejnilo." >&2
  exit 1
fi

cp "$APK" "$DIR/vbplayer.apk"
SHA=$(shasum -a 256 "$DIR/vbplayer.apk" | awk '{print $1}')
cat > "$DIR/update.json" <<EOF
{"versionCode": $VERSION_CODE, "versionName": "$VERSION", "apkUrl": "vbplayer.apk", "sha256": "$SHA"}
EOF

cd "$ROOT"
if gh release view "$TAG" >/dev/null 2>&1; then
  echo "Release $TAG už existuje, nahrávám assety znovu…"
  gh release upload "$TAG" "$DIR/vbplayer.apk" "$DIR/update.json" --clobber
else
  if [ -n "$NOTES" ]; then
    gh release create "$TAG" "$DIR/vbplayer.apk" "$DIR/update.json" --title "VBPlayer $VERSION" --notes "$NOTES"
  else
    gh release create "$TAG" "$DIR/vbplayer.apk" "$DIR/update.json" --title "VBPlayer $VERSION" --generate-notes
  fi
fi

echo "Hotovo: https://github.com/$REPO/releases/tag/$TAG"
echo "OTA API (výchozí v aplikaci): https://api.github.com/repos/$REPO/releases/latest"
