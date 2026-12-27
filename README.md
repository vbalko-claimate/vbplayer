# VBPlayer

Aplikace pro Google TV / Chromecast s Google TV, která se připojuje **přímo ke zdroji obsahu** – bez domácího serveru a bez párování. Divák hledá, prochází a přehrává filmy a seriály ze zdroje, ke kterému má vlastní přístup.

| Složka | Obsah |
|---|---|
| [PRD](PRD) | [zadání](PRD/zadani.md), [plán](PRD/plan.md), [návrh rozhraní a prototyp](PRD/design/README.md) |
| [tv](tv) | aplikace: `contract`, `tv-ui`, `backend-direct`, `backend-sosac`, `backend-fake`, `app` |

Stav: hotové etapy 0 a 1, etapa 2 běží v emulátoru a čeká na zkoušku na Chromecastu. Aplikace umí Domů a přehrávač nad ukázkovým katalogem s volně šiřitelnými filmy Blender Foundation (CC BY 3.0). Modul skutečného zdroje je zatím prázdný. Historie, oblíbené, nastavení a volitelný účet ke zdroji zůstávají jen v zařízení.

## Vydání a OTA aktualizace

Aplikace si sama kontroluje novou verzi na GitHub Releases (výchozí adresa je API posledního vydání `https://api.github.com/repos/vbalko-claimate/vbplayer/releases/latest`, kontrola nejvýš jednou za 12 h a ručně v Nastavení). Když je k dispozici novější APK, ukáže dialog **Nová verze VBPlayer**; po potvrzení stáhne `vbplayer.apk` z assetů vydání, ověří SHA-256 a otevře systémovou instalaci.

Vydání vytvoříš tagem `vMAJOR.MINOR.PATCH` (např. `v0.2.3`):
- push tagu spustí workflow `.github/workflows/release.yml`, který APK podepíše klíčem ze secretů (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`) a nahraje assety `vbplayer.apk` + `update.json`;
- nebo lokálně `tv/tools/ota-release.sh v0.2.3 "poznámky"`.

`versionCode` se počítá z tagu jako `1000000000 + major*1000000 + minor*1000 + patch`. Lokální server pro vývoj zůstává v `tv/tools/ota-serve.sh` a push do otevřené Diagnostiky v `tv/tools/ota-push.sh`.

## Sestavení

Aplikace potřebuje JDK 21 a Android SDK (`ANDROID_HOME`):

```bash
cd tv && ./gradlew build
```

Návrh a kontraktní testy potřebují Node.js a Google Chrome:

```bash
bash PRD/design/tools/test.sh
```
