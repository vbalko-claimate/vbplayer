# Změny kontraktu UI (TvBackend.kt)

Stav: implementováno (schváleno a provedeno 27. 12. 2026)
Navazuje na: [zadání](../zadani.md) kap. 7–8, [kontrakt adaptéru 1.3](../prd/kontrakt%20metatada.md) a [03-kontrakt](03-kontrakt.md).

Cíl byl sladit Kotlin kontrakt `contract/TvBackend.kt`, mock backend a prototyp s rozhodnutími zadání a s kontraktem adaptéru 1.3. Dokument zůstává jako záznam rozhodnutí, platný stav popisuje [03-kontrakt](03-kontrakt.md) a soubor `TvBackend.kt`.

## 1. Přehled změn

| Oblast | Změna | Odkaz |
|---|---|---|
| Chyby | nové kódy `SERVER_UNREACHABLE`, `DEVICE_REVOKED`, `SOURCE_DENIED`, `RATE_LIMITED`; pryč `SIGN_IN_REQUIRED`, `BAD_CREDENTIALS`, `SESSION_EXPIRED` | zadání kap. 7, kontrakt adaptéru kap. 5 |
| Session | `SessionPort` řeší párování televize, ne účet zdroje; pryč `signIn`, `signOut`, `Access`, `previewOnly`; nově `findServers()`, `connect()`, `pairWithPhone()` a `unpair()` | zadání kap. 7 |
| Knihovna | `removeFromContinue` → povinné `removeFromHistory` (platí i pro dokoukané) | zadání kap. 7 |
| Hodnocení | `csfdPercent` + `imdb` → jedno `rating: Double?` (0–10) | zadání kap. 7, kontrakt adaptéru 1.3 |
| Katalog | `BrowseBy` se rozdělí na filtr (`All`/`InGenre`/`Letter`/`Year`) a řazení (`RecentlyAdded`/`TopRated`/`ByTitle`/`ByYear` se směrem); `Popular` odpadá | zadání kap. 7–8, kontrakt adaptéru 3.2 |
| Varianty přehrávání | `StreamInfo.variants` → `PlaybackSession.variants`; volba je dvojice zvuk a kvalita, i když je víc stop v jednom souboru; kvalita se počítá z rozměrů obrazu | kontrakt adaptéru 1.3, sekce 4 |
| Capability | odvodit z `capabilities()` adaptéru; přidat `BROWSE_BY_GENRE`, `BROWSE_BY_YEAR`, `BROWSE_SORT`, `SUBTITLES`, `AUDIO_TRACKS`, `QUALITY_SELECTION`; zrušit `REMOVE_FROM_CONTINUE` | zadání kap. 7, kontrakt adaptéru 3.10 |
| Karta/detail | pryč pole, která adaptér nedodává: `originalTitle`, `audio`, `topQuality`, `ageRating`, `directors`, `cast`, `countries` | zadání kap. 7, kontrakt adaptéru kap. 4 |
| Balíček | `io.github.oondraa.opensosactv` → `app.vbplayer.contract` | zadání kap. 7 |

## 2. Chybové kódy

```kotlin
enum class ErrorCode(val retryable: Boolean) {
    OFFLINE(true),                // zařízení nemá síť
    TIMEOUT(true),                // služba neodpověděla včas
    SERVER_UNREACHABLE(true),     // domácí server neodpovídá / není v síti
    SERVICE_DOWN(true),           // 5xx, zdroj je dole, neplatná odpověď
    SOURCE_DENIED(false),         // 403: zdroj odmítl přístup (opraví správce)
    DEVICE_REVOKED(false),        // 401: televize byla odpojena, spárovat znovu
    NOT_FOUND(false),             // 404: titul zmizel
    NO_STREAM(false),             // 422: titul existuje, nejde přehrát
    RATE_LIMITED(true),           // 429: moc dotazů, použít retryAfterMs
    UNSUPPORTED(false),           // 501: chybí Capability
    INTERNAL(true),               // 500: chyba serveru/adaptéru
}
```

Mapování HTTP → `ErrorCode` je v zadání kap. 7. `BackendError.retryAfterMs` se plní z hlavičky `Retry-After` u `RATE_LIMITED`.

Texty pro diváka:
- `SERVER_UNREACHABLE`: „Server není dostupný. Zkontrolujte, že běží domácí server a jste ve stejné síti.“
- `DEVICE_REVOKED`: „Televize byla odpojena. Spárujte ji prosím znovu.“
- `SOURCE_DENIED`: „Zdroj odmítl přístup. Opravte ho v nastavení serveru.“
- `RATE_LIMITED`: „Příliš mnoho dotazů. Zkuste to za chvíli.“

## 3. SessionPort: nalezení serveru a párování

```kotlin
interface SessionPort {
    val state: StateFlow<SessionState>
    /** Servery v domácí síti (mDNS). Emituje průběžně celý seznam, prázdný = zatím nic. Zrušení sběru hledání ukončí. */
    fun findServers(): Flow<List<ServerInfo>>
    /** Ověří adresu přes GET /health a uloží ji. Slouží nalezenému serveru i ruční adrese. */
    suspend fun connect(address: String): Outcome<ServerInfo>
    /** Jen ve stavu Unpaired. Zrušení sběru párování ukončí a kód přestane platit. */
    fun pairWithPhone(): Flow<PairingState>
    /** DELETE /devices/current. Token v televizi smaže i tehdy, když server neodpovídá. */
    suspend fun unpair(): Outcome<Unit>
}

data class ServerInfo(val address: String, val name: String)

sealed interface SessionState {
    /** Televize nezná server. UI začne hledáním. */
    data object NoServer : SessionState
    /** Server známe, televize na něm není spárovaná. */
    data class Unpaired(val server: ServerInfo) : SessionState
    data class Paired(val server: ServerInfo, val deviceName: String) : SessionState
}
```

Průběh: `NoServer` → `connect` → `Unpaired` → `pairWithPhone` → `Paired`.

- Jeden nalezený server: UI se připojí samo. Víc serverů: seznam. Nic do 10 s: nabídne ruční adresu a hledá dál.
- `connect` vrací `SERVER_UNREACHABLE`, když na adrese nic neodpovídá nebo to není VBPlayer.
- Když server odpoví 401, backend sám přejde do `Unpaired` a volání vrátí `DEVICE_REVOKED`.
- „Změnit server“ v nastavení je `unpair` a nové `connect`. Nedostupný server sám o sobě stav `Paired` neruší.

`PairingState` zůstává. `Waiting.url` je stránka na domácím serveru, ne v televizi. Vypršený kód není chyba: backend vydá nové `Waiting` s novým kódem. Údaje ke zdroji se televizi nikdy nepředávají.

Odstraněno: `signIn(user, password)`, `signOut()`, `SessionState.SignedOut/SignedIn/Expired`, `Access`, `displayName`, `watchHistory`, `PlaybackSession.previewOnly` a `Capability.PHONE_PAIRING` (párování je jediná cesta, tedy povinné).

## 4. Knihovna a Capability

```kotlin
interface LibraryPort {
    fun library(): Flow<Outcome<Library>>
    /** Idempotentní: nastavuje cílový stav, nepřepíná. */
    suspend fun setWatchlisted(id: TitleId, wanted: Boolean): Outcome<Unit>
    /** Odebere položku z historie i z pokračování; platí i pro dokoukané. */
    suspend fun removeFromHistory(id: TitleId): Outcome<Unit>
}
```

`Capability` se skládá ze dvou částí:
- serverové: `WATCHLIST`, `WATCH_PROGRESS`, `PROFILES`, `SERVER_LOCATION`;
- odvozené z `adapter.capabilities()`:

| AdapterCapabilities | UI Capability |
|---|---|
| `filters.genre` | `BROWSE_BY_GENRE` |
| `filters.letter` | `BROWSE_BY_LETTER` |
| `filters.year` | `BROWSE_BY_YEAR` |
| `filters.sort` | `BROWSE_SORT` |
| `similar` | `SIMILAR_TITLES` |
| `subtitles` | `SUBTITLES` |
| `audioLanguages` | `AUDIO_TRACKS` |
| `qualitySelection` | `QUALITY_SELECTION` |

Schopnost říká, jestli má smysl nabízet předvolbu v nastavení. Tlačítka v přehrávači se řídí skutečnou `PlaybackSession`: výběr se ukáže, jen když je z čeho vybírat.

`REMOVE_FROM_CONTINUE` se ruší (funkce je povinná). `CREDITS_MARKER` zůstává jen pokud ho backend umí; pro adaptéry bez dat se nepřidá.

## 5. Karta, detail a hodnocení

```kotlin
data class TitleCard(
    val id: TitleId,
    val kind: TitleKind,
    val title: String,
    val year: Int? = null,
    val synopsis: String? = null,
    val art: Artwork = Artwork(),
    val durationMs: Long? = null,
    val seasonCount: Int? = null,
    val genres: List<String> = emptyList(),   // zobrazitelné české názvy
    val rating: Double? = null,               // 0.0–10.0, jednotné hodnocení
    val episode: EpisodeRef? = null,          // povinné právě tehdy, když kind == EPISODE
    val progress: Progress = Progress.None,
    val watchlisted: Boolean? = null,
    val reason: String? = null,
)
```

Z `TitleCard` se odstraní `originalTitle`, `audio`, `topQuality`, `ageRating`, `csfdPercent`, `imdb`.
Z `TitleDetail` se odstraní `directors`, `cast`, `countries`; `seasons` a `primaryPlay` zůstávají.

`EpisodeRef.seriesId` už odpovídá novému `Episode.seriesId` v kontraktu adaptéru; bez změny.

Barevné hodnocení v UI (designová příručka): zelená od 7,0 (dříve 70 %), žlutá pod 7,0.

## 6. Katalog, filtry a řazení

Místo `BrowseBy`:

```kotlin
data class BrowseQuery(
    val kind: TitleKind,                      // MOVIE nebo SERIES (ne EPISODE)
    val filter: BrowseFilter = BrowseFilter.All,
    val sort: BrowseSort = BrowseSort.RecentlyAdded,
)

sealed interface BrowseFilter {
    data object All : BrowseFilter
    data class InGenre(val id: String) : BrowseFilter
    data class Letter(val letter: Char) : BrowseFilter   // '#' = číslice a ostatní
    data class Year(val year: Int) : BrowseFilter
}

enum class BrowseSort(val field: SortField, val direction: SortDirection) {
    RecentlyAdded(SortField.ADDED, SortDirection.DESC),  // výchozí
    TopRated(SortField.RATING, SortDirection.DESC),
    ByTitle(SortField.TITLE, SortDirection.ASC),
    ByYear(SortField.YEAR, SortDirection.DESC),
}
enum class SortField { TITLE, YEAR, RATING, ADDED }
enum class SortDirection { ASC, DESC }
```

Backend mapuje `BrowseQuery` přímo na `CatalogQuery` adaptéru: `filter` → `genre`/`letter`/`year`, `sort` → `sort` + `direction`. Neznámý/nepodporovaný filtr se nemá použít (UI ho skryje podle `Capability`); `Popular` se z UI odstraní. `Page<T>` dostane nepovinné `total: Int? = null` (zadání kap. 4: `total` nepovinně).

## 7. Přehrávání a varianty

```kotlin
/** Jedna volba pro diváka: zvuk a kvalita. */
data class Variant(
    val id: String,
    val audio: Language? = null,       // null = zdroj jazyk neuvádí
    val quality: Quality? = null,      // null = zdroj neuvádí rozměry obrazu (width/height)
    val qualityLabel: String? = null,  // jen k zobrazení, když quality chybí
)

data class MediaSource(
    val url: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val audioLanguage: Language? = null,  // stopa v souboru, pokud ji přehrávač přepíná
)
```

Backend převádí `StreamInfo.variants` takto:

- Varianta s více jazyky dá **jednu volbu za každý jazyk**. Všechny mají stejnou adresu a liší se zvukovou stopou. Varianta bez jazyků dá jednu volbu s `audio = null`.
- `Variant.id` je proto dvojice id varianty zdroje a jazyka, pro UI neprůhledná.
- `MediaSource` dostane `audioLanguage: Language?`. Přehrávač podle něj vybere stopu v souboru. Když se po `selectVariant` nezměnila `url`, jen přepne stopu a nenačítá znovu.
- Kvalita se počítá z `height`: do 719 `SD`, do 1079 `HD`, do 2159 `FHD`, od 2160 `UHD`. Širokoúhlý film má výšku nižší, proto rozhoduje i `width`: od 1280 `HD`, od 1920 `FHD`, od 3840 `UHD`. Platí vyšší výsledek.
- Omezení kvality v nastavení vybere nejlepší variantu do limitu. Varianta s neznámou kvalitou se použije, jen když žádná jiná není. Když jsou všechny nad limitem, vybere se nejnižší.
- `SubtitleTrack` → `Subtitle`: `id` a jazyk 1:1, `mimeType` podle `format` (`srt` → `application/x-subrip`, `vtt` → `text/vtt`). Když adaptér nepošle `label`, backend ho doplní z jazyka (např. „Čeština“). Převod kódování (`encoding`) dělá server, `url` proto vede na něj a míří na UTF-8 SRT/VTT.
- Aspoň jedna varianta je vždy. Když ji adaptér nemá, vrátí `RESOLVE_FAILED` a UI dostane `NO_STREAM`.

## 8. Dopad na soubory a testy

Provedeno:
1. `contract/TvBackend.kt` – upravit podle sekcí 2–7, změnit balíček.
2. `prototype/mock-backend.js` – nové chybové kódy, `SessionPort` bez `signIn`, `removeFromHistory`, `rating`, nové `BrowseQuery`, nové `Capability`, nullable `Variant`. Přidat hledání serveru a scénáře variant: jedno video bez údajů, jeden soubor s více jazyky, soubor pro každý jazyk, neznámá kvalita.
3. `contract/contract-tests.mjs` – aktualizovat seznam kódů, testy session (nalezení serveru, ruční adresa, párování, odpojení), katalog (filtr + sort + direction), kartu (`rating` 0–10, `episode.seriesId`), varianty. Zachovat pravidlo, že Kotlin a mock mají stejné porty/metody.
4. `prototype/proto.js` a `tools/build.mjs` – jedno hodnocení (barva od 7,0), hledání serveru a párování místo přihlášení, nové chybové hlášky, katalog bez `Popular`; potom `node tools/build.mjs`.

Kontrakt zatím nikdo nepoužívá, takže zůstává verzí 1.0; změny jsou jednorázové před prvním použitím.
