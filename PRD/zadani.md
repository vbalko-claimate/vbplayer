# VBPlayer: zadání aplikace

Stav: návrh ke schválení, 27. 12. 2026

Vychází z [prd-abs](prd/prd-abs.md), z použitelných částí [prd-conc](prd/prd-conc.md) a z hotového [návrhu UI](design/01-navrh-ui.md), [příručky](design/02-designova-prirucka.md) a [kontraktu UI](design/03-kontrakt.md). Kde se podklady rozcházejí, platí toto zadání. Výjimkou je hranice mezi serverem a zdrojem: tu závazně určuje [kontrakt adaptéru 1.3](prd/kontrakt%20metatada.md). Označení UC, FR, NFR a DC jsou převzatá z PRD.

## 1. Co stavíme

Aplikaci pro Google TV a malý domácí server. Divák v televizi hledá, prochází a přehrává filmy a seriály ze zdroje, ke kterému má vlastní účet a oprávnění. Server drží přístup ke zdroji, historii a oblíbené a mluví se zdrojem. Televize mluví jen se serverem.

**Hotovo je, když** divák od otevření aplikace do 30 s pustí titul, na který se chce dívat, a všechno zvládne ovladačem.

## 2. Rozsah první verze

**Je v ní:** Domů, Filmy, Seriály, Hledání včetně hlasu, Můj seznam, detail, přehrávač s titulky a výběrem zvuku a kvality, pokračování ve sledování, spárování telefonem, nastavení, správa serveru, chybové stavy.

**Není v ní:** profily, překódování videa, HLS a DASH, stahování do televize, živé vysílání, přístup mimo domácí síť, řada na ploše Google TV, vydání v Google Play.

## 3. Zdroj obsahu

Server zná zdroj jen přes rozhraní adaptéru, jak žádá prd-abs (NFR-06). První verze má dva adaptéry:

| Adaptér | K čemu |
|---|---|
| `demo` | volně šířené filmy, pro vývoj, testy a předvádění |
| `jellyfin` | vlastní knihovna na domácím serveru Jellyfin, pro skutečné používání |

**Sosáč a Streamuj.tv v zadání nejsou.** PRD samo připouští jen legitimní obsah a tyto služby zpřístupňují filmy bez souhlasu držitelů práv. Části prd-conc o jejich přihlášení a získávání streamu (UC-04, DC-04) proto nepřebírám. Nepřebírám ani „více strategií“ proti CAPTCHA z prd-abs: když zdroj automatický přístup blokuje, adaptér to ohlásí jako výpadek a ochranu neobchází.

## 4. Rozhodnutí

### Otevřené otázky z PRD

| Otázka | Rozhodnutí | Proč |
|---|---|---|
| Python, nebo Node.js? | **Node.js s TypeScriptem** | falešný backend i 16 kontraktních testů už v JavaScriptu jsou a dají se převzít |
| Jen domácí síť, nebo i VPN? | **domácí síť** | VPN půjde přidat bez změny aplikace, server má stejnou adresu |
| Synchronizovat historii a oblíbené? | **ano, jsou na serveru** | všechny televize je vidí bez další práce |
| Jak často obnovovat katalog? | **katalog a žánry 1 h, detail a podobné 15 min, hledání 5 min, stream nikdy** | podle kontraktu adaptéru, jdou změnit v konfiguraci |
| Co při výpadku zdroje? | **poslední známá data s nenápadným upozorněním** | procházet jde dál, chybu ukáže až přehrání |

### Kde se PRD liší od návrhu nebo samo od sebe

| Téma | PRD | Platí |
|---|---|---|
| Přihlášení (UC-10) | údaje se píší v TV | **jsou v konfiguraci serveru** (kontrakt adaptéru, kap. 2). Televize se jen spáruje: správce na telefonu potvrdí kód. |
| Přístup televize | společný `X-API-Key` a krátkodobý token | **jeden token na zařízení** z párování. Každou televizi jde odpojit zvlášť, střídání klíčů odpadá. |
| Vypršení přihlášení | výzva k novému zadání | **adaptér se přihlásí sám**. Když ho zdroj odmítne, televize řekne, že to má opravit správce. |
| Pokračování (UC-06) | nabídka „Pokračovat od 12:34“ | **hlavní tlačítko rovnou pokračuje**, vedle je Od začátku. Žádný dialog. |
| Stránkování | `page` i `nextCursor` | **jen `nextCursor`**, `total` nepovinně. Dva způsoby najednou si odporují. |
| Verze API | `/api/` i `/api/v1/` | **`/api/v1/`** |
| Pozice | `PUT /progress/{id}` | **události přehrávání**, server z nich počítá rozkoukané, dokoukané i další díl |
| Rozhraní serveru | chybí Domů, žánry, historie, podobné, nastavení | doplněno v kapitole 7 |
| Rychlost | hledání 2 s, detail 1,5 s, start 5 s | **to jsou meze pro převzetí**. Cíle v kontraktu (1 s, 1 s, 2 s) jsou přísnější. |
| Název | MediaHub | **VBPlayer** podle složky projektu |

## 5. Architektura

```
Televize (Kotlin, Compose for TV, Media3)
  :tv-ui ── :contract ── :backend-http
                              │ HTTPS, token zařízení
Domácí server (Node.js, SQLite, Docker)
  API ── logika ── rozhraní adaptéru ── demo | jellyfin
                              │
                        zdroj obsahu
```

- `:tv-ui` zná jen `:contract`. Vývoj obrazovek proto běží na falešných datech bez serveru.
- Kotlin kontrakt a OpenAPI popisují totéž na dvou místech. `:backend-http` je jediný převodník mezi nimi.
- **Video jde přes server**, když adaptér nastaví `requiresProxy`: podepsaná adresa s krátkou platností a podpora Range. Nastavit ho musí vždy, když adresa zdroje obsahuje přístupový klíč. Jinak televize hraje přímo ze zdroje.
- **Server má platný certifikát** na vlastní doméně, která míří na domácí adresu. S certifikátem podepsaným sebou samým by telefon při párování hlásil nebezpečnou stránku. Stránka chce heslo správce, aby televizi nespároval kdokoli v domácí síti.
- Televize najde server v síti sama (mDNS). Adresu jde zadat i ručně.

## 6. Co aplikace umí

| UC | Obrazovka | Převzato, když |
|---|---|---|
| UC-01 Hledání | Hledání | výsledky do 2 s, nezáleží na diakritice, výpadek nevypadá jako „nic nenalezeno“ |
| UC-02 Katalog | Filmy, Seriály | řazení, žánr a písmeno; další stránka se načte bez zastavení pohybu |
| UC-03 Detail | Detail | do 1,5 s; k podobným titulům nejvýš 3 stisky od hlavního tlačítka |
| UC-04 Film | Přehrávač | obraz do 5 s; 6× doprava posune o minutu; po stisku Domů se video pozastaví |
| UC-05 Epizoda | Přehrávač | nabídne další díl; po třech dílech bez zásahu se zeptá, zda se divák dívá |
| UC-06 Pokračování | Domů, Detail | po restartu televize i serveru se pozice liší nejvýš o 30 s |
| UC-07 Titulky | Přehrávač | zapnout, vypnout, přepnout; čeština má přednost |
| UC-08 Historie | Můj seznam | aspoň 20 položek, každou jde odebrat |
| UC-09 Chci vidět | Detail, Můj seznam | změna je hned vidět i na druhé televizi po jejím obnovení |
| UC-10 Přihlášení | Párování | nová televize je spárovaná do minuty; údaje ke zdroji se do ní nikdy nedostanou |
| UC-11 Správa | web serveru | seznam zařízení, odpojení jedné televize, stav zdroje, logy |
| UC-12 Stav | stavová obrazovka | rozliší: televize bez sítě, server neodpovídá, zdroj neodpovídá, zdroj odmítl přístup, televize odpojena |

Chování fokusu, Zpět, velikosti a texty určuje [příručka](design/02-designova-prirucka.md), vzorem je [prototyp](design/prototype/index.html).

## 7. Rozhraní serveru

Všechno je pod `/api/v1`. Kromě `health` a `pairings` je potřeba token zařízení.

| Volání | Port v Kotlinu | UC |
|---|---|---|
| `GET /health` | SessionPort | 12 |
| `POST /pairings`, `GET /pairings/{id}` | SessionPort | 10 |
| `GET /capabilities`, `DELETE /devices/current` | SessionPort | 10 |
| `GET /home`, `GET /home/shelves/{id}` | CatalogPort | 02, 06 |
| `GET /genres`, `GET /catalog` | CatalogPort | 02 |
| `GET /search` | CatalogPort | 01 |
| `GET /titles/{id}`, `GET /titles/{id}/similar` | CatalogPort | 03 |
| `GET /library` | LibraryPort | 08, 09 |
| `PUT`, `DELETE /favorites/{id}` | LibraryPort | 09 |
| `DELETE /history/{id}` | LibraryPort | 08 |
| `POST /playback` | PlaybackPort | 04, 05 |
| `POST /playback/{id}/variant`, `/refresh`, `/events` | PlaybackPort | 04 až 07 |
| `GET`, `PUT /preferences` | PreferencesPort | 04, 07 |
| `GET /media/{token}`, `/subtitles/{token}`, `/images/{id}` | přehrávač, obrázky | 02 až 07 |

Obrázky a video berou podepsanou adresu místo hlavičky. Správa a stránka pro telefon jsou web serveru, ne součást API pro televizi. Veřejný `health` vrací jen stavy, žádné názvy ani adresy.

### Chyby

Tělo je vždy `{ code, message, details }`. Text pro diváka píše aplikace podle `code`. Stavy HTTP odpovídají kapitole 5 kontraktu adaptéru.

| HTTP | `code` pro televizi | Chyba adaptéru | Co divák uvidí |
|---|---|---|---|
| 401 | `DEVICE_REVOKED` | žádná | televize byla odpojena, spárovat znovu |
| 403 | `SOURCE_DENIED` | `AUTH_FAILED`, `SESSION_EXPIRED`, `SOURCE_ACCESS_DENIED` | zdroj odmítl přístup, opraví správce |
| 404 | `NOT_FOUND` | `NOT_FOUND` | titul už není k dispozici |
| 422 | `NO_STREAM` | `RESOLVE_FAILED` | tenhle titul nejde přehrát nebo není dostupný, ostatní ano |
| 429 | `RATE_LIMITED` | `RATE_LIMITED` | moc dotazů, zkusit za chvíli |
| 500 | `INTERNAL` | `CONFIGURATION_ERROR` | chyba serveru |
| 501 | `UNSUPPORTED` | žádná | nemá nastat, prvek měl být skrytý |
| 502 | `SERVICE_DOWN` | `UPSTREAM_UNAVAILABLE`, `INVALID_RESPONSE` | zdroj neodpovídá, zkusit znovu |
| žádná odpověď | `OFFLINE`, `SERVER_UNREACHABLE`, `TIMEOUT` | žádná | rozliší sama televize |

### Co se změní v kontraktu UI

Návrh konkrétních úprav je v [04-zmeny-ui-kontraktu.md](design/04-zmeny-ui-kontraktu.md).

- Nové kódy `SERVER_UNREACHABLE`, `DEVICE_REVOKED`, `SOURCE_DENIED` a `RATE_LIMITED`. Odpadnou `SIGN_IN_REQUIRED`, `BAD_CREDENTIALS` a `SESSION_EXPIRED`.
- `SessionPort` bude popisovat spárování televize, ne účet u zdroje. Odpadne `signIn` s heslem i režim ukázky bez VIP.
- `removeFromContinue` nahradí povinné `removeFromHistory`, které platí i pro dokoukané.
- Místo `csfdPercent` a `imdb` bude jedno hodnocení 0 až 10. Víc adaptér nedodává.
- `Capability` se odvodí z `capabilities()` adaptéru.
- Přehrávač dostane varianty jako jeden seznam voleb (zvuk a kvalita), i když je víc zvukových stop v jednom souboru. Kvalita se počítá z rozměrů obrazu.
- `SessionPort` navíc umí najít server v síti a připojit se na ruční adresu.
- `BrowseQuery` oddělí filtr (`genre`, `letter`, `year`) od řazení (`added`, `rating`, `title`, `year`) včetně směru; „Populární“ odpadá.
- Balíček `io.github.oondraa.opensosactv` dostane vlastní jméno.

Kontrakt zatím nikdo nepoužívá, takže zůstane verzí 1.0.

### Co se změní v návrhu obrazovek

- Výchozí řazení ve Filmech a Seriálech bude Nově přidané (`added`, `desc`); „Populární“ kontrakt adaptéru nezná, v UI ho nahradí `added`, `rating`, `title` a `year` se směrem podle kontraktu adaptéru.
- Panel vybraného titulu ukáže jedno hodnocení. Původní název, režie, herci a jazyk zvuku na kartě odpadnou.
- Místo přihlášení ke zdroji bude párování televize, před ním hledání serveru s možností zadat adresu ručně. K tomu tři nové stavy: server neodpovídá, televize odpojena, zdroj odmítl přístup.

## 8. Rozhraní adaptéru

Závazně ho určuje [kontrakt adaptéru 1.3](prd/kontrakt%20metatada.md) včetně struktury složek a pravidel oddělení v kapitole 8. Zadání k němu přidává jen tohle:

- První verze má **jeden aktivní zdroj**. Kontrakt počítá i s více instancemi, ID jsou na to připravená.
- Pro každý adaptér platí stejná sada testů.
- Test oddělení si názvy zdrojů bere ze složek v `src/adapters/`. Kdyby je měl vypsané, porušoval by pravidlo, které hlídá.
- Stránkování `page` a `hasNext` z adaptéru převádí server na `nextCursor`.

### Na čem v kontraktu adaptéru stojí případy použití

| Místo | Co říká | K čemu to je |
|---|---|---|
| `Episode.seriesId` | epizoda zná svůj seriál | server k rozkoukané epizodě najde název, plakát a další díl (UC-05, UC-06) |
| `StreamInfo.variants` | vždy aspoň jedna varianta, každá s volitelným seznamem jazyků | výběr zvuku a kvality, „zkusit jiný zdroj“ (UC-04) |
| `StreamVariant.width`, `height` | kvalita se počítá z rozměrů, ne z popisku | omezení kvality v nastavení |
| `SubtitleTrack.format`, `encoding` | formát a kódování titulků | server je převede do UTF-8 (UC-07) |
| `CatalogQuery.direction` | výchozí směr řazení | všechny adaptéry řadí stejně (UC-02) |
| `rating`, `genres` | hodnocení 0 až 10, české názvy žánrů | jednotné zobrazení |

## 9. Kvalita

| NFR | Jak se ověří |
|---|---|
| 01 Bezpečnost | prohledání úložiště a logů televize: žádné údaje ke zdroji. Logy serveru: žádné heslo, žádná celá adresa streamu. HTTP jen ve vývojové verzi. |
| 02 Výkon | 95 % ze 100 měření pod mezí, na skutečné televizi |
| 03 Spolehlivost | odpojený zdroj: katalog jde procházet, přehrání ohlásí důvod |
| 04 Ovládání | automatická náhodná chůze ovladačem neztratí fokus, žádný text pod 14 sp |
| 05 Provoz | strukturované logy, podíl neúspěšných spuštění na stránce správy |
| 06 Údržba | výměna adaptéru nezmění ani řádek v aplikaci |
| 07 Zařízení | `allowBackup=false`, token v úložišti chráněném Android Keystore |
| 08 Kontrakt | OpenAPI projde validací, CI odmítne nekompatibilní změnu |

Navíc: 45 minut přehrávání bez zaseknutí a méně než 5 % neúspěšných spuštění.
