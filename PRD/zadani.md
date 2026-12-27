# VBPlayer: zadání aplikace

Stav: návrh ke schválení, 27. 12. 2026

Vychází z [prd-abs](prd/prd-abs.md), z použitelných částí [prd-conc](prd/prd-conc.md) a z hotového [návrhu UI](design/01-navrh-ui.md), [příručky](design/02-designova-prirucka.md) a [kontraktu UI](design/03-kontrakt.md). Kde se podklady rozcházejí, platí toto zadání. Hranici mezi aplikací a zdrojem závazně určuje [kontrakt adaptéru 1.4](prd/kontrakt%20metatada.md). Označení UC, FR, NFR a DC jsou převzatá z PRD.

## 1. Co stavíme

Aplikaci pro Google TV / Chromecast s Google TV, která se připojuje **přímo ke zdroji obsahu** – bez domácího serveru a bez párování. Divák v televizi hledá, prochází a přehrává filmy a seriály ze zdroje, ke kterému má vlastní účet a oprávnění. Aplikace sama čte JSON API zdroje, řeší přihlášení i přehrávání a data si pamatuje lokálně v zařízení.

**Hotovo je, když** divák od otevření aplikace do 30 s pustí titul, na který se chce dívat, a všechno zvládne ovladačem.

## 2. Rozsah první verze

**Je v ní:** Domů, Filmy, Seriály, Hledání včetně hlasu, Můj seznam, detail, přehrávač s titulky a výběrem zvuku a kvality, pokračování ve sledování, nastavení včetně volitelného účtu ke zdroji, chybové stavy.

**Není v ní:** domácí server, párování telefonem, webová správa, synchronizace mezi televizemi, profily, překódování videa, HLS a DASH, stahování do televize, živé vysílání, řada na ploše Google TV, vydání v Google Play.

## 3. Zdroj obsahu

Aplikace zná zdroj jen přes rozhraní adaptéru, jak žádá prd-abs (NFR-06). Adaptér běží uvnitř aplikace ve vlastním modulu a obsahuje jen znalost zdroje. Všechno ostatní (historie, mezipaměť, nastavení, účet) je v obecném `:backend-direct`. První verze má jeden zdroj a ukázková data:

| Co | Modul | K čemu |
|---|---|---|
| zdroj | `:backend-sosac` | cílový zdroj: veřejné JSON soubory a resolve přehrávání; volitelný účet pro obsah, který ho vyžaduje |
| ukázková data | `:backend-fake` | adaptér s ukázkovým katalogem pro vývoj, testy a předvádění; katalog je v kódu, zkušební video se bere z internetu |

Zdroj se používá jen s vlastním účtem a na odpovědnost provozovatele. Když zdroj automatický přístup blokuje, adaptér to ohlásí jako výpadek (`SERVICE_DOWN`) a ochranu neobchází. Konkrétní URL, hlavičky a názvy polí zdroje patří výhradně do modulu `:backend-sosac`.

## 4. Rozhodnutí

### Otevřené otázky z PRD

| Otázka | Rozhodnutí | Proč |
|---|---|---|
| Python, nebo Node.js pro middleware? | **žádný middleware** | aplikace v televizi mluví přímo se zdrojem; odpadá server, párování i API vrstva |
| Jen domácí síť, nebo i VPN? | **přímo z internetu** | televize volá zdroj přes HTTPS; VPN není potřeba |
| Synchronizovat historii a oblíbené? | **ne, jen lokálně v televizi** | bez serveru není co synchronizovat; každá televize má vlastní data |
| Jak často obnovovat katalog? | **katalog a žánry 1 h, detail a podobné 15 min, hledání 5 min, stream nikdy** | cache je lokální v aplikaci, TTL jdou změnit v konfiguraci |
| Co při výpadku zdroje? | **poslední známá data s nenápadným upozorněním** | procházet jde dál, chybu ukáže až přehrání |
| Kde jsou přihlašovací údaje ke zdroji? | **volitelně jen v televizi, šifrovaně přes Android Keystore** | bez serveru není kde je držet jinde; do logů ani repozitáře nepatří |

### Kde se PRD liší od návrhu nebo samo od sebe

| Téma | PRD | Platí |
|---|---|---|
| Přihlášení (UC-10) | údaje se píší v TV | **ano, volitelně přímo v TV**, šifrovaně v Android Keystore; televize se jen spustí, nic se nepáruje |
| Přístup televize | společný `X-API-Key` a token | **žádný** – aplikace mluví přímo se zdrojem |
| Vypršení přihlášení | výzva k novému zadání | **aplikace vyzve k přihlášení**, ostatní obsah funguje dál |
| Pokračování (UC-06) | nabídka „Pokračovat od 12:34“ | **hlavní tlačítko rovnou pokračuje**, vedle je Od začátku. Žádný dialog. |
| Stránkování | `page` i `nextCursor` | **jen `nextCursor`**, `total` nepovinně. Dva způsoby najednou si odporují. |
| Pozice | `PUT /progress/{id}` | **události přehrávání**, backend aplikace z nich počítá rozkoukané, dokoukané i další díl |
| Rozhraní serveru | chybí Domů, žánry, historie, podobné, nastavení | **žádné HTTP rozhraní není**, vše řeší interní `TvBackend` |
| Rychlost | hledání 2 s, detail 1,5 s, start 5 s | **to jsou meze pro převzetí**. Cíle v kontraktu (1 s, 1 s, 2 s) jsou přísnější. |
| Název | MediaHub | **VBPlayer** podle složky projektu |

## 5. Architektura

```
Televize / Chromecast s Google TV (Kotlin, Compose for TV, Media3)
  :tv-ui ── :contract ── :backend-direct ── :backend-sosac ── HTTPS ── zdroj
                 │              │            (jen adaptér)
                 │        historie, Chci vidět, mezipaměť, nastavení
                 │        Android Keystore (volitelný účet ke zdroji)
                                └────────── :backend-fake (ukázkový adaptér)
```

- `:tv-ui` zná jen `:contract`. Vývoj obrazovek proto běží na falešných datech bez sítě i bez zdroje.
- `:backend-direct` plní `TvBackend` pro jakýkoli zdroj: ukládá místní data, drží mezipaměť a účet, vybírá zvuk a kvalitu, převádí titulky a překládá chyby. Zdroj volá jen přes `ContentAdapter`.
- `:backend-sosac` je `ContentAdapter`: čte JSON zdroje a řeší resolve přehrávání. Nic neukládá.
- Historie, Chci vidět i účet fungují bez sítě. Seznamy si proto ukládají i karty titulů, ne jen jejich ID.
- **Žádný domácí server, mDNS, párování, web správa ani proxy.** Video přehrává televize přímo z CDN zdroje; pokud adresa vyprší, aplikace si sama vyžádá novou (`refresh`).
- Účet ke zdroji je volitelný. Bez něj funguje veřejný katalog a volně dostupné streamy; údaje jsou jen v Android Keystore a nikdy se nelogují.

## 6. Co aplikace umí

| UC | Obrazovka | Převzato, když |
|---|---|---|
| UC-01 Hledání | Hledání | výsledky do 2 s, nezáleží na diakritice, výpadek nevypadá jako „nic nenalezeno“ |
| UC-02 Katalog | Filmy, Seriály | řazení, žánr, písmeno a rok; další stránka se načte bez zastavení pohybu |
| UC-03 Detail | Detail | do 1,5 s; k podobným titulům nejvýš 3 stisky od hlavního tlačítka |
| UC-04 Film | Přehrávač | obraz do 5 s; 6× doprava posune o minutu; po stisku Domů se video pozastaví |
| UC-05 Epizoda | Přehrávač | nabídne další díl; po třech dílech bez zásahu se zeptá, zda se divák dívá |
| UC-06 Pokračování | Domů, Detail | po restartu televize se pozice liší nejvýš o 30 s |
| UC-07 Titulky | Přehrávač | zapnout, vypnout, přepnout; čeština má přednost |
| UC-08 Historie | Můj seznam | aspoň 20 položek, každou jde odebrat |
| UC-09 Chci vidět | Detail, Můj seznam | změna je hned vidět v této televizi |
| UC-10 Přihlášení | Nastavení, Účet ke zdroji | výzva u titulu vede rovnou na přihlášení a po něm se titul sám pustí; volitelné přihlášení ke zdroji; údaje se uloží jen v televizi (Keystore), bez sítě to jde obejít jako host |
| UC-11 Správa | Nastavení | kvalita, jazyk, titulky, autoplay, účet ke zdroji, vymazání cache a historie; žádná web správa |
| UC-12 Stav | stavová obrazovka | rozliší: televize bez sítě, zdroj neodpovídá, titul nejde přehrát, zdroj odmítl účet, chybí přihlášení |

Chování fokusu, Zpět, velikosti a texty určuje [příručka](design/02-designova-prirucka.md), vzorem je [prototyp](design/prototype/index.html).

## 7. Kontrakty, data a chyby

Aplikace nemá HTTP API ani OpenAPI. Její vnitřní hranici tvoří Kotlin kontrakt `TvBackend` (`tv/contract`), který plní `:backend-direct`. Zdroj pod ním je adaptér: skutečný, nebo ukázkový `:backend-fake`.

| Port v Kotlinu | Co řeší | UC |
|---|---|---|
| `SessionPort` | volitelný lokální účet ke zdroji (`Guest` / `SignedIn`, `signIn`, `signOut`) | 10 |
| `CatalogPort` | Domů, žánry, katalog, hledání, detail, podobné, `clearCache` | 01–03, 11 |
| `LibraryPort` | lokální historie, rozkoukané, Chci vidět, `removeFromHistory`, `clearHistory`; funguje i bez sítě | 08, 09 |
| `PlaybackPort` | otevření, výběr varianty, obnovení adresy, hlášení pozice | 04–07 |
| `PreferencesPort` | kvalita, jazyk, titulky, autoplay | 04, 07 |

Lokální data: historie, oblíbené, pozice a nastavení v lokální databázi/DataStore; cache metadat v paměti/na disku; přihlašovací údaje šifrovaně v Android Keystore. Vše zůstává jen v dané televizi.

### Chyby

Text pro diváka píše aplikace podle `ErrorCode`. Adaptér mapuje chyby zdroje takto:

| Chyba adaptéru | `ErrorCode` pro UI | Co divák uvidí |
|---|---|---|
| `AUTH_FAILED` | `AUTH_FAILED` | údaje ke zdroji nesedí, opravit v nastavení |
| `SESSION_EXPIRED` | `AUTH_REQUIRED` | zdroj vyžaduje nové přihlášení |
| `SOURCE_ACCESS_DENIED` | `SOURCE_DENIED` | zdroj odmítl účet |
| `NOT_FOUND` | `NOT_FOUND` | titul už není k dispozici |
| `RESOLVE_FAILED` | `NO_STREAM` | tenhle titul nejde přehrát nebo není dostupný, ostatní ano |
| `RATE_LIMITED` | `RATE_LIMITED` | moc dotazů, zkusit za chvíli |
| `CONFIGURATION_ERROR` | `INTERNAL` | chyba aplikace/konfigurace |
| `UPSTREAM_UNAVAILABLE`, `INVALID_RESPONSE` | `SERVICE_DOWN` | zdroj neodpovídá, zkusit znovu |
| bez odpovědi / bez sítě | `OFFLINE`, `TIMEOUT` | rozliší aplikace sama |

### Co je v kontraktu UI

Návrh a záznam úprav je v [04-zmeny-ui-kontraktu.md](design/04-zmeny-ui-kontraktu.md).

- **Žádný server ani párování.** `SessionPort` je volitelný lokální účet (`Guest`/`SignedIn`), ne párování televize.
- `removeFromHistory` platí i pro dokoukané; historie a oblíbené jsou lokální.
- Jedno hodnocení `rating: Double?` (0–10) místo `csfdPercent` a `imdb`.
- `Capability` kombinuje lokální schopnosti a `capabilities()` adaptéru; bez `SERVER_LOCATION`, bez `REMOVE_FROM_CONTINUE`.
- Přehrávač dostane varianty jako jeden seznam voleb (zvuk a kvalita), i když je víc zvukových stop v jednom souboru. Kvalita se počítá z rozměrů obrazu.
- `BrowseQuery` oddělí filtr (`genre`, `letter`, `year`) od řazení (`added`, `rating`, `title`, `year`) včetně směru; „Populární“ odpadá.
- Balíček je `app.vbplayer.contract`.

Kontrakt zatím nikdo nepoužívá, takže zůstane verzí 1.0.

## 8. Rozhraní adaptéru

Závazně ho určuje [kontrakt adaptéru 1.4](prd/kontrakt%20metatada.md) včetně struktury a pravidel oddělení v kapitole 8. Zadání k němu přidává jen tohle:

- První verze má **jeden aktivní zdroj**. Kontrakt počítá i s více instancemi, ID jsou na to připravená.
- Pro každý adaptér platí stejná sada testů.
- Test oddělení (`design/contract/separation-tests.mjs`) si názvy zdrojů bere ze složek `tv/backend-*`. Kdyby je měl vypsané, porušoval by pravidlo, které hlídá.
- Stránkování `page` a `hasNext` z adaptéru převádí backend aplikace na `Cursor` v `Page`.

### Na čem v kontraktu adaptéru stojí případy použití

| Místo | Co říká | K čemu to je |
|---|---|---|
| `Episode.seriesId` | epizoda zná svůj seriál | backend k rozkoukané epizodě najde název, plakát a další díl (UC-05, UC-06) |
| `StreamInfo.variants` | vždy aspoň jedna varianta, každá s volitelným seznamem jazyků | výběr zvuku a kvality, „zkusit jiný zdroj“ (UC-04) |
| `StreamVariant.width`, `height` | kvalita se počítá z rozměrů, ne z popisku | omezení kvality v nastavení |
| `SubtitleTrack.format`, `encoding` | formát a kódování titulků | backend je převede do UTF-8 (UC-07) |
| `CatalogQuery.direction` | výchozí směr řazení | všechny adaptéry řadí stejně (UC-02) |
| `rating`, `genres` | hodnocení 0 až 10, české názvy žánrů | jednotné zobrazení |

## 9. Kvalita

| NFR | Jak se ověří |
|---|---|
| 01 Bezpečnost | prohledání úložiště a logů televize: žádné údaje ke zdroji mimo šifrované úložiště, žádné heslo ani celá adresa streamu v logu |
| 02 Výkon | 95 % ze 100 měření pod mezí, na skutečné televizi |
| 03 Spolehlivost | odpojený zdroj: katalog jde procházet z cache, přehrání ohlásí důvod |
| 04 Ovládání | automatická náhodná chůze ovladačem neztratí fokus, žádný text pod 14 sp |
| 05 Provoz | strukturované logy v zařízení, podíl neúspěšných spuštění v diagnostice |
| 06 Údržba | výměna adaptéru nezmění ani řádek v obrazovkách |
| 07 Zařízení | `allowBackup=false`, účet v úložišti chráněném Android Keystore |
| 08 Kontrakt | kontraktní testy v CI odmítnou nekompatibilní změnu `TvBackend` nebo modelů |

Navíc: 45 minut přehrávání bez zaseknutí a méně než 5 % neúspěšných spuštění.
