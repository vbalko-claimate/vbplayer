# API domácího serveru

[openapi.yaml](openapi.yaml) popisuje volání mezi televizí a serverem. Je to [kontrakt v Kotlinu](../tv/contract/src/main/kotlin/app/vbplayer/contract/TvBackend.kt) převedený na HTTP; `x-port` u každého volání říká, kterou metodu obsluhuje.

| Soubor | K čemu |
|---|---|
| `openapi.yaml`, `examples/` | popis a příklady ze skutečných odpovědí falešného serveru (`npm run examples`) |
| `fake-server.mjs` | falešný server, data a pravidla bere z prototypu |
| `http-backend.mjs` | kontrakt nad HTTP, vzor pro `:backend-http` |
| `test/contract-http.test.mjs` | stejná pravidla kontraktu jako u prototypu, tentokrát přes HTTP, a to, co je vidět jen na síti |
| `test/spec.test.mjs` | platnost popisu, příklady a využití každého volání v rozhraní |

Každou výměnu v testech kontroluje `test/harness.mjs` proti `openapi.yaml`. Test spadne i tehdy, když některé volání nikdo úspěšně nepoužil.

## Falešný server

```bash
cd api && npm run fake -- --port 8765 --scenario partial
```

Situace: `normal`, `slow`, `partial`, `nostream`, `denied`, `limited`, `expired`, `stale`. Poslouchá jen na tomto počítači, z emulátoru je na `http://10.0.2.2:8765`. Párování potvrdí sám po sedmi sekundách, proto nepatří do sítě. Video je jen výplň, přehrát se nedá.

## Co se při převodu na HTTP upřesnilo

- **Schopnosti jsou známé až po spárování.** `GET /capabilities` chce token. Rozhraní je proto čte ve stavu `Paired`, ne při startu.
- **Název serveru není v `health`.** U nalezeného serveru ho dodá mDNS, u ručně zadané adresy se do spárování ukazuje adresa.
- **Seznam řad na Domů si televize pamatuje.** Jen tak má první obrazovka všechny řady hned a i bez sítě. Nové pořadí platí až od příštího otevření.
- **Příznak `personal` u řady** říká, že ji má televize po zápisu načíst znovu (Pokračovat, Chci vidět).
- **`DELETE /pairings/{id}`** přibylo proti zadání: kontrakt slibuje, že zrušené párování zneplatní kód.
- **`X-Stale: true`** nese informaci, že data jsou poslední známá. V zadání chyběl způsob, jak ji předat.
- **Nastavení a pozice změněné bez sítě** televize doručí před dalším voláním. Dokoukání se přitom nezahodí ve prospěch novější pozice.

## Co ověřené není

Hledání serverů v síti tu hraje falešný backend, skutečné mDNS a HTTPS přijdou v etapě 2. Kotlin klient zatím neexistuje, pravidla platí pro klienta v JavaScriptu.
