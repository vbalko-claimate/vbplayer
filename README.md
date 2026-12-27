# VBPlayer

Aplikace pro Google TV / Chromecast s Google TV, která se připojuje **přímo ke zdroji obsahu** – bez domácího serveru a bez párování. Divák hledá, prochází a přehrává filmy a seriály ze zdroje, ke kterému má vlastní přístup.

| Složka | Obsah |
|---|---|
| [PRD](PRD) | [zadání](PRD/zadani.md), [plán](PRD/plan.md), [návrh rozhraní a prototyp](PRD/design/README.md) |
| [tv](tv) | aplikace: `contract`, `tv-ui`, `backend-direct`, `backend-sosac`, `backend-fake`, `app` |

Stav: hotové etapy 0 a 1. Kontrakt UI a prototyp jsou v přímém režimu bez serveru, aplikace je zatím prázdná a moduly `:backend-direct` a `:backend-sosac` čekají na implementaci v etapách 2 a 3. Historie, oblíbené, nastavení a volitelný účet ke zdroji zůstávají jen v zařízení.

## Sestavení

Aplikace potřebuje JDK 21 a Android SDK (`ANDROID_HOME`):

```bash
cd tv && ./gradlew build
```

Návrh a kontraktní testy potřebují Node.js a Google Chrome:

```bash
bash PRD/design/tools/test.sh
```
