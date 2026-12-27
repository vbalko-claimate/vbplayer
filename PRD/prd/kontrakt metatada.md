
# Kontrakt adaptéru pro externí zdroj metadat a přehrávání

Verze: 1.3
Stav: závazný pro implementaci
Rozsah: middleware (Node.js / TypeScript)

---

## 1. Účel

Tento dokument definuje rozhraní mezi middlewarem a externím zdrojem obsahu.
Middleware nesmí znát konkrétní API zdroje – veškerá znalost je uzavřena
v adaptéru, který toto rozhraní implementuje.

Cílem je, aby výměna nebo přidání zdroje znamenala pouze:

1. Implementaci nového adaptéru podle tohoto kontraktu.
2. Doplnění konfigurace (sourceInstanceId, hostnames, credentials, případně
   další klíče v `adapterOptions`).

Zbytek middlewaru (REST API pro televizi, cache, historie, health) zůstává
beze změny.

---

## 2. Konfigurace

Adaptér dostává konfiguraci při inicializaci. Povinné i volitelné položky:

| Klíč                   | Typ     | Povinné | Popis                                                       |
|------------------------|---------|---------|-------------------------------------------------------------|
| `sourceInstanceId`     | string  | ano     | Neutrální označení instance zdroje (např. `source-a`, `source-b`) |
| `metadataBaseUrl`      | string  | ne      | Kořenová URL pro metadata (adapter může vyžadovat)          |
| `resolverBaseUrl`      | string  | ne      | Kořenová URL pro přihlášení a resolvování streamů           |
| `credentials.username` | string  | ne      | Uživatelské jméno (tajné, pouze na serveru)                 |
| `credentials.password` | string  | ne      | Heslo (tajné, pouze na serveru)                             |
| `requestTimeoutMs`     | number  | ne      | Timeout pro volání upstreamu (výchozí 10000)                |
| `cacheTtlSeconds`      | object  | ne      | TTL pro metadata dle typu (viz sekce 6)                     |
| `adapterOptions`       | object  | ne      | Volné klíče specifické pro adaptér; schéma definuje adaptér |

Povinné je pouze `sourceInstanceId`. Ostatní klíče závisí na adaptéru – například
demo adaptér nepotřebuje credentials ani URL. Pokud adaptér některý klíč
vyžaduje a chybí, vyhodí `CONFIGURATION_ERROR` při inicializaci.

Všechny tajné hodnoty musí být načteny z prostředí nebo secrets manageru,
nikdy nesmí být součástí repozitáře ani logů.

### 2.1 Význam `sourceInstanceId`

Instance zdroje je jedna konfigurace adaptéru (jedna registrace v middleware).
Pokud middleware obsluhuje dvě instance stejného adaptéru (např. dva servery
stejného typu), každá má vlastní `sourceInstanceId`. Adaptér musí zajistit,
že všechny `id`, které vrací, jsou v rámci middlewaru jedinečné – obvykle
tím, že `sourceInstanceId` zahrne do formátu `id` (např. prefix).

Middleware `id` považuje za neprůhledný string a nesmí z něj nic odvozovat.

---

## 3. Rozhraní adaptéru

Adaptér implementuje rozhraní `ContentAdapter`. Všechny metody jsou asynchronní
a vracejí `Promise`. Chyby jsou signalizovány vyhozením `AdapterError`
(viz sekce 5). Session je interní záležitostí adaptéru – middleware ji
nedostává ani nepředává.

```ts
interface ContentAdapter {
  // Metadata
  search(query: string, options?: SearchOptions): Promise<SearchResult[]>;
  getCatalog(query: CatalogQuery): Promise<CatalogPage>;
  getTitle(id: string): Promise<TitleDetail>;
  getEpisodes(seriesId: string, season?: number): Promise<Episode[]>;
  getSimilar?(id: string): Promise<SearchResult[]>;
  getGenres?(type?: 'movie' | 'series'): Promise<string[]>;

  // Autentizace a přehrávání
  login?(): Promise<void>;
  resolveStream(itemId: string): Promise<StreamInfo>;

  // Diagnostika a schopnosti
  health(): Promise<HealthStatus>;
  capabilities(): AdapterCapabilities;
}
```

Volitelné metody (`getSimilar`, `getGenres`, `login`) mohou být vynechány.
Middleware se podle `capabilities()` rozhoduje, které prvky UI a endpointy
nabídne.

### 3.1 search
Prohledá zdroj podle textového dotazu. Vrací seznam výsledků seřazených podle
relevance. Musí podporovat alespoň českou diakritiku.

`options` je volitelné a může obsahovat `type` (`'movie' | 'series'`) pro filtr.

### 3.2 getCatalog
Vrátí stránkovaný katalog titulů podle zadaného filtru a řazení. `page` je
1-based. `pageSize` respektuje maximální hodnotu, kterou zdroj dovoluje.

```ts
interface CatalogQuery {
  type: 'movie' | 'series';
  page: number;
  pageSize: number;
  genre?: string;              // filtr podle žánru
  letter?: string;             // "A".."Z" nebo "#" pro číslice
  year?: number;               // filtr podle roku
  sort?: 'title' | 'year' | 'rating' | 'added'; // výchozí 'title'
  direction?: 'asc' | 'desc';  // výchozí: 'asc' pro 'title', 'desc' pro 'year', 'rating' a 'added'
}
```

Pokud adaptér daný filtr nepodporuje (viz `capabilities().filters`), middleware
ho nepoužije. Pole `sort` v `capabilities().filters` platí pro řazení i směr. Pokud ho použije omylem, adaptér ho může ignorovat
a vrátit výsledky bez filtru (nesmí vyhodit chybu). Bez `direction` platí
výchozí směr podle `sort`: `title` vzestupně, `year`, `rating` a `added`
sestupně.

### 3.3 getTitle
Vrátí detail titulu včetně popisu, roku, žánrů, hodnocení a případně seznamu
sérií (pro seriály).

### 3.4 getEpisodes
Vrátí seznam epizod pro daný seriál, volitelně filtrovaný podle série.
Každá epizoda má stabilní `id`, které lze použít v `resolveStream`.

### 3.5 getSimilar (volitelné)
Vrátí seznam titulů podobných zadanému titulu. Používá se pro řadu „Podobné"
v detailu.

### 3.6 getGenres (volitelné)
Vrátí seznam žánrů dostupných ve zdroji, volitelně filtrovaný podle typu.
Používá se pro výběr žánru ve filtrech.

### 3.7 login (volitelné)
Provede přihlášení pomocí credentials z konfigurace. Adaptér si session
udržuje sám. Pokud adaptér login nepotřebuje (např. demo), metodu vynechá
nebo implementuje jako no-op.

Middleware volá `login()` jednou při inicializaci adaptéru, případně po
`SESSION_EXPIRED` (pokud adaptér sám neobnoví). Běžná volání (`resolveStream`)
session neřeší – adaptér musí mít session platnou nebo vyhodit
`SESSION_EXPIRED`.

### 3.8 resolveStream
Pro daný `itemId` (film nebo epizoda) vrátí `StreamInfo` obsahující
přehratelné varianty s URL zdroje. O proxy endpointu middlewaru adaptér neví,
jen přes `requiresProxy` řekne, že je potřeba.

Adaptér musí:

- zajistit platnou session (interně),
- ošetřit expiraci session (zkusit obnovit, případně vyhodit `SESSION_EXPIRED`),
- vrátit `StreamInfo` s co nejdelší platností URL, nebo s informací o nutnosti
  proxy (viz `requiresProxy`),
- vrátit aspoň jednu položku ve `variants`; když titul existuje, ale žádná
  varianta není k dispozici, vyhodit `RESOLVE_FAILED`,
- `requiresProxy` nastavit na `true`, kdykoli URL obsahuje přístupový klíč
  nebo vyžaduje hlavičky, které klient nemá k dispozici.

### 3.9 health
Vrátí stav klíčových závislostí adaptéru. Middleware ho používá pro
`GET /api/v1/health` a pro rozhodování, zda má zobrazit chybu nebo servírovat
z cache.

### 3.10 capabilities
Vrátí statický popis schopností adaptéru. Middleware podle něj skrývá nebo
zobrazuje prvky UI a rozhoduje, které endpointy jsou dostupné.

## 4. Datové modely

Všechny modely jsou provider-agnostické. Žádné pole nesmí odkazovat na konkrétní
zdroj. Identifikátory jsou neprůhledné stringy, jedinečné v rámci instance
zdroje (viz sekce 2.1) a stabilní po celou dobu života položky ve zdroji.

`genres` obsahují zobrazitelné názvy žánrů (čeština), ne zdrojové slugy.
`rating` je vždy 0–10; pokud zdroj hodnocení neposkytuje nebo je 0/nevyplněné
(„nehodnoceno“), adaptér pole vynechá. Volitelná pole mohou chybět; middleware
je nesmí vyžadovat.

### SearchOptions

```ts
interface SearchOptions {
  type?: 'movie' | 'series';
}
```

### SearchResult

```ts
interface SearchResult {
  id: string;
  title: string;
  year?: number;
  type: 'movie' | 'series';
  posterUrl?: string;
  backdropUrl?: string;      // široký obrázek pro horní panel na Domů
  description?: string;      // krátký popis, aby horní panel nepotřeboval getTitle
  genres?: string[];
  durationSeconds?: number;  // pouze filmy
  rating?: number;           // 0–10, desetinné číslo; normalizuje adaptér
}
```

### CatalogPage

```ts
interface CatalogPage {
  items: SearchResult[];
  page: number;
  pageSize: number;
  total: number;
  hasNext: boolean;
}
```

### TitleDetail

```ts
interface TitleDetail {
  id: string;
  title: string;
  year?: number;
  type: 'movie' | 'series';
  description?: string;
  genres?: string[];
  rating?: number;           // 0–10
  posterUrl?: string;
  backdropUrl?: string;
  durationSeconds?: number;  // pouze filmy
  seasons?: Season[];
}
```

### Season

```ts
interface Season {
  number: number;
  episodes: Episode[];
}
```

### Episode

```ts
interface Episode {
  id: string;
  title: string;
  seriesId: string;          // id seriálu, ke kterému epizoda patří (stejný formát jako TitleDetail.id)
  season: number;
  episode: number;
  description?: string;
  durationSeconds?: number;
  stillUrl?: string;         // náhledový obrázek epizody
}
```

### StreamInfo

```ts
interface StreamInfo {
  variants: StreamVariant[];   // vždy aspoň jedna; první je výchozí volba adaptéru
  requiresProxy: boolean;      // platí pro všechny URL ve variants i subtitles
  subtitles?: SubtitleTrack[];
  expiresAt?: string;          // ISO 8601, platí pro všechny URL
}

interface StreamVariant {
  id: string;                  // stejná varianta má stejné id i při dalším resolveStream
  url: string;                 // přehratelná URL této varianty
  audioLanguages?: string[];   // ISO 639-1, všechny stopy uvnitř souboru; vynecháno = neznámé
  qualityLabel?: string;       // jen k zobrazení: "1080p", "720p", "auto"
  mimeType?: string;
  width?: number;
  height?: number;             // s width určuje kvalitu, viz pravidla níže
  bitrateKbps?: number;
}
```

Pravidla pro varianty:

- Zdroj s jediným videem vrátí jednu variantu, stačí `id` a `url`.
- Jeden soubor s více zvukovými stopami je jedna varianta s více jazyky
  v `audioLanguages`. Stopu přepíná přehrávač bez nové URL.
- Samostatný soubor pro každý jazyk je samostatná varianta s jedním jazykem.
- `width` a `height` adaptér vyplní, kdykoli je zná nebo je jde určit z označení
  zdroje. Middleware z nich počítá kvalitu; `qualityLabel` nikdy nevyhodnocuje.
  Kvalita se počítá z `height`: do 719 SD, do 1079 HD, do 2159 FHD, od 2160 UHD;
  z `width`: od 1280 HD, od 1920 FHD, od 3840 UHD. Platí vyšší výsledek.
  Když chybí oba rozměry, kvalita je neznámá.
- `id` musí zůstat stejné i po obnovení vypršené URL, aby přehrávání
  pokračovalo ve stejné variantě.

### SubtitleTrack

```ts
interface SubtitleTrack {
  id: string;                // stejná stopa má stejné id i při dalším resolveStream
  language: string;          // ISO 639-1
  url: string;
  format: 'srt' | 'vtt';     // formát souboru na url
  encoding?: string;         // výchozí 'utf-8'
  label?: string;
}
```

Když zdroj dodává titulky v jiném kódování než UTF-8, uvede adaptér `encoding`
(např. `windows-1250`) a middleware je převede. Formát mimo SRT a VTT adaptér
do seznamu nezařadí.

### HealthStatus

```ts
interface HealthStatus {
  metadata: { ok: boolean; latencyMs?: number };
  resolver: { ok: boolean; latencyMs?: number };
  message?: string;          // volný text, bez názvů zdrojů a URL
}
```

### AdapterCapabilities

```ts
interface AdapterCapabilities {
  filters: {
    genre: boolean;
    letter: boolean;
    year: boolean;
    sort: boolean;
  };
  similar: boolean;
  subtitles: boolean;
  audioLanguages: boolean;    // zdroj umí uvést jazyk zvuku
  qualitySelection: boolean;  // zdroj může vrátit víc kvalit
  requiresAuthentication: boolean;
}
```

Schopnosti jsou statické a známé před přehráním. Říkají, co zdroj obecně umí,
ne co má konkrétní titul; to je vidět až ve `variants` a `subtitles`.

## 5. Chybové stavy

Adaptér vyhazuje výhradně `AdapterError` s kódem. Middleware je mapuje na HTTP
statusy a jednotný formát chyby. Mapování je navržené tak, aby televize
rozlišila „chyba na mé straně" (401) od „zdroj odmítl" (403) od „konkrétní
obsah nejde přehrát" (422) od „zdroj je dole" (502).

```ts
class AdapterError extends Error {
  constructor(
    public code: AdapterErrorCode,
    message: string,
    public details?: unknown
  ) { super(message); }
}

type AdapterErrorCode =
  | 'NOT_FOUND'              // titul/epizoda neexistuje
  | 'UPSTREAM_UNAVAILABLE'   // zdroj je nedostupný (timeout, 5xx)
  | 'AUTH_FAILED'            // přihlášení selhalo (špatné credentials)
  | 'SESSION_EXPIRED'        // session vypršela a nejde obnovit
  | 'SOURCE_ACCESS_DENIED'   // zdroj odmítl celý účet (omezen, zablokován)
  | 'RESOLVE_FAILED'         // konkrétní titul nejde přehrát, i když je jen nedostupný
  | 'RATE_LIMITED'           // zdroj omezil počet požadavků
  | 'INVALID_RESPONSE'       // zdroj vrátil nečekaný formát
  | 'CONFIGURATION_ERROR';   // chybí nebo je neplatná konfigurace
```

Mapování na HTTP (middleware):

| Kód adaptéru | HTTP status | Význam pro televizi |
|---|---|---|
| `NOT_FOUND` | 404 | Titul/epizoda neexistuje |
| `UPSTREAM_UNAVAILABLE` | 502 | Zdroj je dole, zkus později |
| `AUTH_FAILED` | 403 | Zdroj odmítl credentials middlewaru (ne TV) |
| `SESSION_EXPIRED` | 403 | Zdroj vyžaduje nové přihlášení (ne TV) |
| `SOURCE_ACCESS_DENIED` | 403 | Zdroj odmítl celý účet, opraví správce |
| `RESOLVE_FAILED` | 422 | Tento konkrétní obsah nejde přehrát nebo není dostupný, ostatní ano |
| `RATE_LIMITED` | 429 | Zdroj omezil počet požadavků |
| `INVALID_RESPONSE` | 502 | Zdroj vrátil nečekaný formát |
| `CONFIGURATION_ERROR` | 500 | Chyba konfigurace middlewaru |

Hranice mezi 403 a 422: pokud se odmítnutí týká jen jednoho titulu (stažený,
nedostupný v regionu, mimo předplatné), adaptér vyhodí `RESOLVE_FAILED`.
`SOURCE_ACCESS_DENIED` je jen pro stav, kdy zdroj odmítá celý účet. Když adaptér
neumí rozlišit, použije `RESOLVE_FAILED`.

Poznámka k 401: HTTP 401 je v middleware vyhrazeno výhradně pro chybu
autentizace televize (neplatný párovací token). Žádný `AdapterError` nemapuje
na 401. Tím je zajištěno, že televize nikdy nezamění „jsem odhlášená" za
„zdroj mě odmítl".

## 6. Požadavky na implementaci

### 6.1 Cache

Adaptér neimplementuje cache – cache je odpovědností middlewaru. Middleware
používá TTL podle konfigurace:

- search: 300 s (5 min)
- catalog: 3600 s (1 h)
- titleDetail: 900 s (15 min)
- similar: 900 s (15 min)
- genres: 3600 s (1 h)
- stream: 0 s (bez cache)

Cache klíče jsou odvozené od interních id a typu operace, nikdy neobsahují
název ani URL zdroje.

Adaptér musí být idempotentní a bezpečný pro opakovaná volání.

### 6.2 Session management

Adaptér spravuje session sám, interně. Middleware mu session nepředává.
Zdroj nemusí používat cookie session – může jít o token nebo podepsaný
parametr požadavku; rozhodující je, že ho adaptér drží interně a middleware
ani klient ho nevidí.

Adaptér musí:

- udržovat session mezi voláními (v paměti nebo perzistentně),
- při expiraci session se pokusit o obnovení (re-login), pokud to zdroj
  umožňuje,
- pokud obnovení selže, vyhodit `SESSION_EXPIRED`,
- pokud zdroj session nepoužívá, `login()` vynechat nebo implementovat jako
  no-op a `SESSION_EXPIRED`/`AUTH_FAILED` nepoužívat,
- nikdy neposílat credentials ani session klientovi (televizi).

### 6.3 Síťová vrstva

Adaptér používá vlastní HTTP klienta (např. undici nebo axios) s:

- timeoutem podle `requestTimeoutMs`,
- retry pro idempotentní operace (max 2 pokusy, exponenciální backoff),
- hlavičkami, které zdroj vyžaduje (User-Agent, Referer, případně cookies).

### 6.4 Stabilita a jedinečnost ID

`id`, které adaptér vrací, musí být:

- stabilní po celou dobu života položky ve zdroji (nikoli jen po dobu
  platnosti cache). Historie a oblíbené ukládají id natrvalo,
- jedinečné v rámci middlewaru. Adaptér do id zahrne `sourceInstanceId`
  (např. prefix), aby dvě instance stejného adaptéru nekolidovaly,
- pokud zdroj používá složené klíče (např. `seriesId:season:episode`), adaptér
  je sestaví z interního id.

Pokud zdroj položku smaže a znovu vytvoří (nové ID), považuje se to za jinou
položku – historie na staré ID zůstane osiřelá a middleware ji může uklidit.

### 6.5 Historie a oblíbené

Historie a oblíbené jsou pouze na serveru (v middlewaru). Adaptér je
nespravuje a neukládá. `getProgress` a `setProgress` nejsou součástí
rozhraní – middleware si progress udržuje sám.

## 7. Bezpečnostní a právní poznámky

- Adaptér je jediné místo, kde se nacházejí credentials a session.
- Credentials se načítají z prostředí, nikdy se nelogují.
- Adaptér nesmí být součástí klientské aplikace (televize).
- Použití zdroje je výhradně odpovědností provozovatele middlewaru.
  Middleware ani adaptér neověřují oprávněnost obsahu – to je na uživateli.

## 8. Pravidla pro Claude Code (guardrails)

Tato sekce je závazná pro veškerou práci na middlewaru. Porušení těchto
pravidel znamená, že výměna zdroje přestane být jen otázkou konfigurace.

### 8.1 Zákaz prosakování znalosti zdroje

Claude Code nesmí v žádném souboru mimo adresář `src/adapters/` použít:

- název konkrétního zdroje (v kódu, komentářích, názvech proměnných, testech),
- specifické URL, endpointy, hlavičky nebo formáty odpovědí konkrétního zdroje,
- specifické identifikátory (např. `jellyfinItemId`, `sosacId`),
- specifické chybové kódy nebo texty konkrétního zdroje.

Veškerá znalost zdroje patří výhradně do `src/adapters/<nazev-adaptéru>/`.

### 8.2 Povinné oddělení vrstev

Struktura projektu musí dodržet toto oddělení:

```text
src/
  adapters/
    registry.ts         // registrace adaptérů, getActiveAdapter()
    <nazev-adaptéru>/
      index.ts          // implementace ContentAdapter
      client.ts         // HTTP klient specifický pro zdroj
      mapper.ts         // mapování odpovědí zdroje na interní modely
      config.ts         // konfigurační schéma adaptéru
  core/
    models.ts           // SearchResult, TitleDetail, StreamInfo, ...
    errors.ts           // AdapterError, AdapterErrorCode
    adapter.ts          // rozhraní ContentAdapter
  services/
    catalog.service.ts  // používá ContentAdapter, ne konkrétní zdroj
    stream.service.ts
    history.service.ts  // historie a oblíbené, pouze na serveru
  api/
    routes/             // REST endpointy pro televizi
    middleware/         // auth, rate limiting, error handling
  cache/
    cache.ts            // TTL cache, klíče bez znalosti zdroje
  config/
    index.ts            // načtení konfigurace z prostředí (bez importu adaptérů)
```

Soubory v `src/core/`, `src/services/`, `src/api/`, `src/cache/` a `src/config/`
nesmí importovat nic z `src/adapters/<konkrétní-adaptér>/` přímo – komunikují
výhradně přes rozhraní `ContentAdapter` z `src/core/adapter.ts`.

Registrace adaptérů patří do `src/adapters/registry.ts`, nikoli do
`src/config/`. `src/config/index.ts` načítá pouze konfiguraci z prostředí
a neimportuje žádný adaptér.

### 8.3 Povinné testy oddělení

Claude Code musí do projektu přidat test, který ověří, že:

- `src/core/`, `src/services/`, `src/api/`, `src/cache/`, `src/config/`
  neobsahují import z konkrétního adaptéru,
- interní modely (`SearchResult`, `TitleDetail`, `StreamInfo`, `Episode`,
  `Season`, `CatalogPage`) neobsahují pole specifická pro zdroj.

Test může být jednoduchý skript, který projde zdrojové soubory a hledá
zakázané vzory (např. regex na názvy zdrojů nebo specifická pole).

### 8.4 Health endpoint bez znalosti zdroje

Health endpoint middlewaru nesmí obsahovat názvy zdrojů. Vrací pouze obecný
stav:

```json
{
  "status": "ok",
  "checks": [
    { "name": "metadata", "status": "ok", "latencyMs": 42 },
    { "name": "resolver", "status": "ok", "latencyMs": 87 }
  ]
}
```

`status` je `"ok" | "degraded" | "down"` a `status` v `checks` je
`"ok" | "down"`.

Middleware stav získá voláním `adapter.health()` a přepošle ho v obecné podobě.
Pokud adaptér `health()` neimplementuje (nemělo by se stát – je povinné),
middleware použije obecný `UPSTREAM_UNAVAILABLE` stav.

### 8.5 Chybové zprávy bez znalosti zdroje

Chybové zprávy vracející se do televize nesmí obsahovat názvy zdrojů, URL
ani specifické chybové texty zdroje. Mapování `AdapterError` na HTTP odpověď
musí být v `src/api/middleware/error-handler.ts` a nesmí obsahovat
podmínky typu „pokud zdroj je X, tak…".

### 8.6 Konfigurace bez znalosti zdroje

Konfigurace middlewaru obsahuje pouze položky z sekce 2 tohoto kontraktu.
Pokud adaptér potřebuje další konfigurační klíče specifické pro zdroj, musí
být zabalené v objektu `adapterOptions` a jejich schéma musí být definováno
uvnitř `src/adapters/<nazev-adaptéru>/config.ts`, ne v globální konfiguraci.

### 8.7 Jak přidat nový zdroj

Postup při přidání nového zdroje (musí být možný bez zásahu do core):

1. Vytvořit adresář `src/adapters/<nazev-adaptéru>/`.
2. Implementovat `ContentAdapter` podle sekce 3.
3. Namapovat odpovědi zdroje na interní modely podle sekce 4.
4. Vyhazovat `AdapterError` podle sekce 5.
5. Přidat konfigurační schéma v `src/adapters/<nazev-adaptéru>/config.ts`.
6. Zaregistrovat adaptér v `src/adapters/registry.ts`.
7. Doplnit `sourceInstanceId`, credentials, hostnames (a případné
   `adapterOptions`) do prostředí.
8. Spustit test oddělení vrstev (sekce 8.3).

Pokud některý z těchto kroků vyžaduje zásah do `src/core/`, `src/services/`
nebo `src/api/`, znamená to, že adaptér není správně oddělený a je potřeba
to opravit.

### 8.8 Co Claude Code nesmí udělat

- Přidat do interních modelů pole specifická pro zdroj.
- Přidat do REST API pro televizi endpoint specifický pro zdroj.
- Přidat do health endpointu název nebo URL zdroje.
- Přidat do error handleru podmínky podle zdroje.
- Přidat do cache klíčů název zdroje (cache klíče jsou odvozené od interních
  ID a typu operace).
- Přidat do testů mimo `src/adapters/<nazev-adaptéru>/` název nebo URL zdroje.
- Přidat do logů credentials, session ani celé URL streamů.
- Předávat session mezi middlewarem a adaptérem (session je interní).
- Registrovat adaptér v `src/config/` (patří do `src/adapters/registry.ts`).
- Mapovat `AdapterError` na HTTP 401 (401 je vyhrazeno pro auth televize).

## 9. Změny oproti verzi 1.0

- Přidáno `sourceInstanceId` do konfigurace (povinné).
- `metadataBaseUrl`, `resolverBaseUrl` a credentials jsou volitelné; závisí
  na adaptéru.
- Přidáno `adapterOptions` pro klíče specifické pro adaptér.
- `getCatalog` přijímá `CatalogQuery` s filtry (`genre`, `letter`, `year`,
  `sort`).
- Přidáno `getSimilar` a `getGenres` (volitelné).
- `SearchResult` obohacen o `backdropUrl`, `description`, `genres`,
  `durationSeconds`, `rating`.
- `StreamInfo` obohacen o `audioLanguages`, `qualityOptions`.
- `TitleDetail` obohacen o `backdropUrl`, `durationSeconds`.
- `Episode` obohacen o `stillUrl`.
- Přidáno `capabilities()`.
- Přidáno `health()` do rozhraní.
- `SessionHandle` odstraněn; session je interní záležitostí adaptéru.
- `login()` je volitelné (demo adaptér ho nepotřebuje).
- `getProgress`/`setProgress` odstraněny z rozhraní (historie a progress jsou
  pouze na serveru).
- Chybové kódy: přidán `SOURCE_ACCESS_DENIED`; `AUTH_FAILED`,
  `SESSION_EXPIRED`, `SOURCE_ACCESS_DENIED` mapují na 403;
  `RESOLVE_FAILED` mapuje na 422; HTTP 401 je vyhrazeno výhradně pro auth
  televize.
- Registrace adaptérů přesunuta z `src/config/` do `src/adapters/registry.ts`.
- Doplněna pravidla o stabilitě a jedinečnosti ID.

## 10. Změny oproti verzi 1.1

- `Episode` má nové povinné pole `seriesId` – server z rozkoukané nebo
  dokoukané epizody najde seriál, název, plakát i další díl.
- `StreamInfo` má flexibilní varianty: nově `variants?: StreamVariant[]`
  (vhodné pro kombinace jazyková stopa × kvalita), nebo dosavadní
  `audioLanguages`/`qualityOptions`. Platí právě jedno: nikdy obojí prázdné,
  nikdy obojí naplněné.
- `CatalogQuery` má nové pole `direction?: 'asc' | 'desc'` s výchozím
  směrem `asc` pro `title` a `desc` pro `year`, `rating`, `added`.
- V sekci 4 doplněny významy: `genres` jsou zobrazitelné české názvy (ne
  slugy), `rating` je 0–10 a nehodnocené tituly pole vynechají.
- V sekci 6.2 doplněno, že zdroj nemusí používat cookie session (může jít
  o token nebo podepsaný parametr požadavku); rozhodující je, že ho adaptér
  drží interně.
- V sekci 3.8 doplněno pravidlo pro `requiresProxy` (přístupový klíč nebo
  vyžadované hlavičky) a vztah `requiresProxy` na URL variant a titulků.
- Opraveno markdown formátování bloků kódu a tabulek v kapitolách 3–8.

## 11. Změny oproti verzi 1.2

- `StreamInfo` má jedinou podobu: povinné `variants` s aspoň jednou položkou.
  Odstraněno `url`, `mimeType`, `audioLanguages` a `qualityOptions` na úrovni
  `StreamInfo` a celý typ `QualityOption`. Původní pravidlo „nikdy obojí
  prázdné“ nešlo splnit pro zdroj s jediným videem.
- `StreamVariant.audioLanguage` nahrazeno seznamem `audioLanguages`, aby šlo
  popsat i jeden soubor s více stopami.
- Kvalita se určuje z `width` a `height`, `qualityLabel` je jen k zobrazení.
- `SubtitleTrack` má nově povinné `id` a `format` a nepovinné `encoding`.
- Nedostupnost jednoho titulu je `RESOLVE_FAILED` (422), ne
  `SOURCE_ACCESS_DENIED` (403).
- Upřesněno, že schopnosti jsou statické a že adaptér nezná proxy endpoint.
