# VBPlayer

Aplikace pro Google TV a malý domácí server. Divák hledá, prochází a přehrává filmy a seriály ze zdroje, ke kterému má vlastní přístup.

| Složka | Obsah |
|---|---|
| [PRD](PRD) | [zadání](PRD/zadani.md), [plán](PRD/plan.md), [návrh rozhraní a prototyp](PRD/design/README.md) |
| [api](api/README.md) | `openapi.yaml`, příklady, falešný server a pravidla kontraktu přes HTTP |
| [tv](tv) | aplikace: `contract`, `tv-ui`, `backend-http`, `backend-fake`, `app` |
| [server](server) | domácí server v TypeScriptu |

Stav: hotové etapy 0 a 1. API je popsané a ověřené falešným serverem, aplikace je zatím prázdná a skutečný server umí jen `GET /api/v1/health`.

## Sestavení

Aplikace potřebuje JDK 21 a Android SDK (`ANDROID_HOME`):

```bash
cd tv && ./gradlew build
```

Server potřebuje Node.js 24 nebo novější:

```bash
cd server && npm ci && npm run check && npm test
```

API potřebuje také jen Node.js:

```bash
cd api && npm ci && npm test
```

Návrh a kontraktní testy potřebují Node.js a Google Chrome:

```bash
bash PRD/design/tools/test.sh
```
