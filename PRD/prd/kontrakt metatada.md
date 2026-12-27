
# Kontrakt adaptéru pro externí zdroj metadat a přehrávání

Verze: 1.4
Stav: závazný pro implementaci
Rozsah: aplikace (Kotlin / Android TV), přímý adaptér bez serveru

---

## 1. Účel

Tento dokument definuje rozhraní mezi backendem aplikace a externím zdrojem obsahu.
Zbytek aplikace nesmí znát konkrétní API zdroje – veškerá znalost je uzavřena
v adaptéru, který toto rozhraní implementuje.

Cílem je, aby výměna nebo přidání zdroje znamenala pouze:

1. Implementaci nového adaptéru podle tohoto kontraktu.
2. Doplnění konfigurace (sourceInstanceId, hostnames, credentials, případně
   další klíče v `adapterOptions`).

Zbytek aplikace (obrazovky, kontrakt UI, lokální cache, historie, nastavení)
zůstává beze změny.

---

## 2. Konfigurace

Adaptér dostává konfiguraci při inicializaci. Povinné i volitelné položky:

| Klíč                   | Typ     | Povinné | Popis                                                       |
|------------------------|---------|---------|-------------------------------------------------------------|
| `sourceInstanceId`     | string  | ano     | Neutrální označení instance zdroje (např. `source-a`, `source-b`) |
| `metadataBaseUrl`      | string  | ne      | Kořenová URL pro metadata (adapter může vyžadovat)          |
| `resolverBaseUrl`      | string  | ne      | Kořenová URL pro přihlášení a resolvování streamů           |
| `credentials.username` | string  | ne      | Uživatelské jméno (tajné, pouze v zařízení / Android Keystore) |
| `credentials.password` | string  | ne      | Heslo (tajné, pouze v zařízení / Android Keystore)          |
| `requestTimeoutMs`     | number  | ne      | Timeout pro volání upstreamu (výchozí 10000)                |
| `cacheTtlSeconds`      | object  | ne      | TTL pro metadata dle typu (viz sekce 6)                     |
| `adapterOptions`       | object  | ne      | Volné klíče specifické pro adaptér; schéma definuje adaptér |

Povinné je pouze `sourceInstanceId`. Ostatní klíče závisí na adaptéru – například
demo adaptér nepotřebuje credentials ani URL. Pokud adaptér některý klíč
vyžaduje a chybí, vyhodí `CONFIGURATION_ERROR` při inicializaci.

Všechny tajné hodnoty musí být načteny z šifrovaného lokálního úložiště
zařízení (Android Keystore) nebo z konfigurace aplikace; nikdy nesmí být
součástí repozitáře, metadat ani logů.

### 2.1 Význam `sourceInstanceId`

Instance zdroje je jedna konfigurace adaptéru (jedna registrace v aplikaci).
Pokud aplikace obsluhuje dvě instance stejného adaptéru (např. dva zdroje
stejného typu), každá má vlastní `sourceInstanceId`. Adaptér musí zajistit,
že všechny `id`, které vrací, jsou v rámci aplikace jedinečné – obvykle
tím, že `sourceInstanceId` zahrne do formátu `id` (např. prefix).

Backend aplikace `id` považuje za neprůhledný string a nesmí z něj nic odvozovat.

---

## 3. Rozhraní adaptéru

Adaptér implementuje rozhraní `ContentAdapter`. Všechny metody jsou asynchronní
a vracejí `Promise`. Chyby jsou signalizovány vyhozením `AdapterError`
(viz sekce 5). Session je interní záležitostí adaptéru – backend aplikace ji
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

Pokud adaptér daný filtr nepodporuje (viz `capabilities().filters`), backend aplikace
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

Backend aplikace volá `login()` jednou při inicializaci adaptéru nebo po
`SESSION_EXPIRED` (pokud adaptér sám neobnoví). Běžná volání (`resolveStream`)
session neřeší – adaptér musí mít session platnou nebo vyhodit
`SESSION_EXPIRED`.

### 3.8 resolveStream
Pro daný `itemId` (film nebo epizoda) vrátí `StreamInfo` obsahující
přehratelné varianty s URL zdroje. `requiresProxy` říká, že přehrávač
potřebuje zvláštní obsluhu (hlavičky nebo proxy v aplikaci).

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
(„nehodnoceno“), adaptér pole vynechá. Volitelná pole mohou chybět; backend aplikace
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
(např. `windows-1250`) a backend aplikace je převede. Formát mimo SRT a VTT adaptér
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

Adaptér vyhazuje výhradně `AdapterError` s kódem. Backend aplikace je mapuje
na `ErrorCode` v kontraktu UI (`TvBackend.kt`); text pro diváka píše rozhraní.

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

Mapování na `ErrorCode` aplikace:

| Kód adaptéru | `ErrorCode` | Význam pro diváka |
|---|---|---|
| `NOT_FOUND` | `NOT_FOUND` | Titul/epizoda neexistuje |
| `UPSTREAM_UNAVAILABLE` | `SERVICE_DOWN` | Zdroj je dole, zkus později |
| `AUTH_FAILED` | `AUTH_FAILED` | Údaje ke zdroji nesedí, opravit v nastavení |
| `SESSION_EXPIRED` | `AUTH_REQUIRED` | Zdroj vyžaduje nové přihlášení |
| `SOURCE_ACCESS_DENIED` | `SOURCE_DENIED` | Zdroj odmítl celý účet |
| `RESOLVE_FAILED` | `NO_STREAM` | Tento konkrétní obsah nejde přehrát nebo není dostupný, ostatní ano |
| `RATE_LIMITED` | `RATE_LIMITED` | Zdroj omezil počet požadavků |
| `INVALID_RESPONSE` | `SERVICE_DOWN` | Zdroj vrátil nečekaný formát |
| `CONFIGURATION_ERROR` | `INTERNAL` | Chyba konfigurace aplikace |

Hranice mezi `SOURCE_DENIED` a `NO_STREAM`: pokud se odmítnutí týká jen jednoho
titulu (stažený, nedostupný v regionu, mimo předplatné), adaptér vyhodí
`RESOLVE_FAILED`. `SOURCE_ACCESS_DENIED` je jen pro stav, kdy zdroj odmítá celý
účet. Když adaptér neumí rozlišit, použije `RESOLVE_FAILED`.

## 6. Požadavky na implementaci

### 6.1 Cache

Adaptér neimplementuje cache – cache je odpovědností backend aplikace. Aplikace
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

Adaptér spravuje session sám, interně. Backend aplikace mu session nepředává.
Zdroj nemusí používat cookie session – může jít o token nebo podepsaný
parametr požadavku; rozhodující je, že ho adaptér drží interně (v paměti nebo
šifrovaně v zařízení) a obrazovky ani logy ho nevidí.

Adaptér musí:

- udržovat session mezi voláními (v paměti nebo perzistentně),
- při expiraci session se pokusit o obnovení (re-login), pokud to zdroj
  umožňuje,
- pokud obnovení selže, vyhodit `SESSION_EXPIRED`,
- pokud zdroj session nepoužívá, `login()` vynechat nebo implementovat jako
  no-op a `SESSION_EXPIRED`/`AUTH_FAILED` nepoužívat,
- nikdy neposílat credentials ani session klientovi (televizi).

### 6.3 Síťová vrstva

Adaptér používá vlastní HTTP klienta (OkHttp / Ktor v aplikaci) s:

- timeoutem podle `requestTimeoutMs`,
- retry pro idempotentní operace (max 2 pokusy, exponenciální backoff),
- hlavičkami, které zdroj vyžaduje (User-Agent, Referer, případně cookies).

### 6.4 Stabilita a jedinečnost ID

`id`, které adaptér vrací, musí být:

- stabilní po celou dobu života položky ve zdroji (nikoli jen po dobu
  platnosti cache). Historie a oblíbené ukládají id natrvalo,
- jedinečné v rámci backend aplikace. Adaptér do id zahrne `sourceInstanceId`
  (např. prefix), aby dvě instance stejného adaptéru nekolidovaly,
- pokud zdroj používá složené klíče (např. `seriesId:season:episode`), adaptér
  je sestaví z interního id.

Pokud zdroj položku smaže a znovu vytvoří (nové ID), považuje se to za jinou
položku – historie na staré ID zůstane osiřelá a backend aplikace ji může uklidit.

### 6.5 Historie a oblíbené

Historie a oblíbené jsou pouze lokálně v zařízení (v backend aplikace).
Adaptér je nespravuje a neukládá. `getProgress` a `setProgress` nejsou součástí
rozhraní – backend aplikace si progress udržuje sám.

## 7. Bezpečnostní a právní poznámky

- Adaptér je jediné místo, kde se nacházejí credentials a session; ty zůstávají
  v zařízení (Android Keystore) a nikdy se nedostanou do logů ani na obrazovku.
- Credentials se načítají z lokálního šifrovaného úložiště nebo z konfigurace
  aplikace, nikdy nejsou součástí repozitáře.
- Použití zdroje je výhradně odpovědností uživatele zařízení.
  Aplikace ani adaptér neověřují oprávněnost obsahu – to je na uživateli.

## 8. Pravidla pro Claude Code (guardrails)

Tato sekce je závazná pro veškerou práci na backendu aplikace. Porušení těchto
pravidel znamená, že výměna zdroje přestane být jen otázkou konfigurace.

### 8.1 Zákaz prosakování znalosti zdroje

Claude Code nesmí v žádném souboru mimo modul `tv/backend-sosac/` (a jeho
výběr v `tv/app/`, viz 8.2) použít:

- název konkrétního zdroje (v kódu, komentářích, názvech proměnných, testech),
- specifické URL, endpointy, hlavičky nebo formáty odpovědí konkrétního zdroje,
- specifické identifikátory (např. `jellyfinItemId`, `sosacId`),
- specifické chybové kódy nebo texty konkrétního zdroje.

Veškerá znalost zdroje patří výhradně do `tv/backend-sosac/`, kromě výběru
backend v `tv/app/`.

### 8.2 Povinné oddělení vrstev

Struktura projektu musí dodržet toto oddělení:

```text
tv/
  contract/             // TvBackend.kt: rozhraní a modely pro UI i backendy
  tv-ui/                // obrazovky, fokus, přehrávač, texty
  backend-direct/       // implementace TvBackend pro jakýkoli zdroj: historie,
                        // mezipaměť, účet, nastavení, mapování chyb, ContentAdapter
  backend-sosac/        // jediné místo se znalostí zdroje
    src/main/kotlin/app/vbplayer/backend/sosac/
      SosacAdapter.kt   // implementace ContentAdapter
      SosacClient.kt    // HTTP klient zdroje
      SosacMapper.kt    // mapování odpovědí zdroje na modely
      SosacConfig.kt    // konfigurace adaptéru
  backend-fake/         // ukázkový ContentAdapter pro vývoj a testy
  app/                  // SourceRegistry.kt: jediné místo, kde se vybírá zdroj
```

Soubory v `tv/tv-ui/`, `tv/contract/`, `tv/backend-direct/` a `tv/backend-fake/`
nesmí obsahovat název konkrétního zdroje, jeho URL ani import z jeho modulu.
V `tv/app/` smí být název jen v závislosti v `build.gradle.kts` a v jediném
souboru `SourceRegistry.kt`, který zdroj vybírá; URL nikde. Rozhraní zná jen
`TvBackend`, zdroj jen `ContentAdapter` z `tv/backend-direct/`.

### 8.3 Povinné testy oddělení

Claude Code musí do projektu přidat test, který ověří, že:

- `tv/contract/`, `tv/tv-ui/`, `tv/backend-direct/` a `tv/backend-fake/`
  neobsahují název ani URL konkrétního zdroje a neimportují jeho modul;
  `tv/app/` zdroj jen vybírá,
- interní modely (`TitleCard`, `TitleDetail`, `StreamInfo`, `Episode`,
  `Season`, `Page`) neobsahují pole specifická pro zdroj.

Test může být jednoduchý skript, který projde zdrojové soubory a hledá
zakázané vzory (např. regex na názvy zdrojů nebo specifická pole).

### 8.4 Health bez znalosti zdroje

Stav zdroje se nepublikuje jako HTTP endpoint. Interní `adapter.health()` vrací
pouze obecný stav metadat a resolveru (bez názvů zdrojů a URL):

```json
{
  "metadata": { "ok": true, "latencyMs": 42 },
  "resolver": { "ok": true, "latencyMs": 87 },
  "message": "Zdroj je dostupný"
}
```

`message` nesmí obsahovat název zdroje, URL, credentials ani token.
Pokud adaptér `health()` neimplementuje (nemělo by se stát – je povinné),
backend aplikace použije obecný `SERVICE_DOWN` stav.

### 8.5 Chybové zprávy bez znalosti zdroje

Chybové zprávy vracející se do rozhraní nesmí obsahovat názvy zdrojů, URL
ani specifické chybové texty zdroje. Mapování `AdapterError` na `ErrorCode`
musí být v obecné části backendu aplikace (`tv/backend-direct/`) a nesmí obsahovat
podmínky typu „pokud zdroj je X, tak…". Text pro diváka píše `tv/tv-ui/`.

### 8.6 Konfigurace bez znalosti zdroje

Konfigurace aplikace obsahuje pouze položky z sekce 2 tohoto kontraktu.
Pokud adaptér potřebuje další konfigurační klíče specifické pro zdroj, musí
být zabalené v objektu `adapterOptions` a jejich schéma musí být definováno
uvnitř `tv/backend-sosac/.../SosacConfig.kt`, ne v globální konfiguraci.
Tajné hodnoty se načítají z Android Keystore, nikdy z repozitáře ani logů.

### 8.7 Jak přidat nový zdroj

Postup při přidání nového zdroje (musí být možný bez zásahu do `:tv-ui`, `:contract` a `:backend-direct`):

1. Vytvořit modul `tv/backend-<nazev>/`, který závisí jen na `:backend-direct`.
2. Implementovat `ContentAdapter` podle sekce 3.
3. Namapovat odpovědi zdroje na modely podle sekce 4.
4. Vyhazovat `AdapterError` podle sekce 5.
5. Přidat konfigurační schéma v `tv/backend-<nazev>/.../Config.kt`.
6. Zaregistrovat zdroj v `tv/app/`, soubor `SourceRegistry.kt`.
7. Přidat credentials/hostnames do lokálního nastavení nebo Keystore.
8. Spustit test oddělení vrstev (sekce 8.3).

Pokud některý z těchto kroků vyžaduje zásah do `tv/contract/`, `tv/tv-ui/` nebo `tv/backend-direct/`,
znamená to, že adaptér není správně oddělený a je potřeba to opravit.

### 8.8 Co Claude Code nesmí udělat

- Přidat do interních modelů pole specifická pro zdroj.
- Přidat do `tv/tv-ui/`, `tv/contract/` nebo `tv/backend-direct/` odkaz na konkrétní zdroj či jeho URL.
- Přidat do health výsledku název nebo URL zdroje.
- Přidat do mapování chyb podmínky podle zdroje.
- Přidat do cache klíčů název zdroje (cache klíče jsou odvozené od interních ID a typu operace).
- Přidat do testů mimo `tv/backend-<nazev>/` název nebo URL zdroje.
- Přidat do logů credentials, session ani celé URL streamů.
- Předávat session mezi backend aplikace a adaptérem mimo jeho interní úložiště.
- Registrovat backend v `tv/contract/` (patří do `tv/app/`).
- Mapovat `AdapterError` na HTTP 401 nebo předpokládat HTTP server.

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
  lokálně v backend aplikace).
- Chybové kódy: přidán `SOURCE_ACCESS_DENIED`; `AUTH_FAILED`,
  `SESSION_EXPIRED`, `SOURCE_ACCESS_DENIED` mapují na `AUTH_*`/`SOURCE_DENIED`;
  `RESOLVE_FAILED` mapuje na `NO_STREAM`.
- Doplněna pravidla o stabilitě a jedinečnosti ID.

## 10. Změny oproti verzi 1.1

- `Episode` má nové povinné pole `seriesId` – backend z rozkoukané nebo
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
- Nedostupnost jednoho titulu je `RESOLVE_FAILED`, ne
  `SOURCE_ACCESS_DENIED`.
- Upřesněno, že schopnosti jsou statické a že adaptér nezná proxy endpoint.

## 12. Změny oproti verzi 1.3 (přímý režim bez serveru)

- **Zrušen middleware / domácí server.** Žádné HTTP API, OpenAPI, párování,
  mDNS, webová správa ani proxy endpoint. Adaptér běží přímo v aplikaci
  v modulu `tv/backend-sosac/`, obecná část bez znalosti zdroje
  v `tv/backend-direct/`.
- **Konfigurace a tajné údaje:** credentials se načítají z lokálního
  šifrovaného úložiště zařízení (Android Keystore), ne z prostředí serveru.
- **Chyby:** adaptér vyhazuje `AdapterError`, backend je mapuje na `ErrorCode`
  aplikace (`NOT_FOUND`, `SERVICE_DOWN`, `AUTH_FAILED`, `AUTH_REQUIRED`,
  `SOURCE_DENIED`, `NO_STREAM`, `RATE_LIMITED`, `INTERNAL`); HTTP statusy
  a 401 z kontraktu zmizely.
- **Health:** interní `adapter.health()` bez HTTP endpointu, vrací metadata,
  resolver a volný text bez názvů zdrojů a URL.
- **Guardrails:** znalost zdroje pouze v `tv/backend-sosac/`; obrazovky,
  kontrakt, obecný a fake backend ji nesmí obsahovat ani importovat, `app`
  zdroj jen vybírá.
- **Lokální data:** historie, oblíbené, pozice a cache jsou v zařízení;
  `requiresProxy` zůstává jen jako informace pro přehrávač/adaptér, ne proxy
  server middlewaru.
- **Kotlin místo TypeScriptu:** ukázky rozhraní v kapitolách 3–4 jsou logické
  typy; implementace v aplikaci je v Kotlinu (`tv/contract`, `tv/backend-direct`, `tv/backend-sosac`).
