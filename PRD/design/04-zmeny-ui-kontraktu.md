# Změny kontraktu UI (TvBackend.kt)

Stav: implementováno (27. 12. 2026); přímý režim bez domácího serveru. Kotlin se překládá s každým sestavením.
Navazuje na: [zadání](../zadani.md) kap. 7–8, [kontrakt adaptéru 1.4](../prd/kontrakt%20metatada.md) a [03-kontrakt](03-kontrakt.md).

Cíl byl sladit Kotlin kontrakt `contract/TvBackend.kt`, mock backend a prototyp s rozhodnutím jít přímo na zdrojová data bez middleware serveru. Dokument zůstává jako záznam rozhodnutí, platný stav popisuje [03-kontrakt](03-kontrakt.md) a soubor `TvBackend.kt`.

## 1. Přehled změn

| Oblast | Změna | Odkaz |
|---|---|---|
| Architektura | žádný domácí server, párování, mDNS ani proxy; aplikace v televizi mluví přímo se zdrojem | zadání kap. 5 |
| Chyby | `OFFLINE`, `TIMEOUT`, `SERVICE_DOWN`, `RATE_LIMITED`, `AUTH_REQUIRED`, `AUTH_FAILED`, `SOURCE_DENIED`, `NOT_FOUND`, `NO_STREAM`, `UNSUPPORTED`, `INTERNAL`; pryč `SERVER_UNREACHABLE`, `DEVICE_REVOKED` | zadání kap. 7, kontrakt adaptéru kap. 5 |
| Session | místo párování serveru volitelný lokální účet ke zdroji: `Guest` / `SignedIn(displayName)`, `signIn`, `signOut`; údaje jen v Android Keystore | zadání kap. 7 |
| Knihovna | `removeFromHistory` (platí i pro dokoukané), `clearHistory`; historie a oblíbené jen lokálně v zařízení, fungují i bez sítě | zadání kap. 7 |
| Hodnocení | jedno `rating: Double?` (0–10) místo `csfdPercent` + `imdb` | zadání kap. 7 |
| Katalog | `BrowseQuery` odděluje filtr (`All`/`InGenre`/`Letter`/`Year`) a řazení (`RecentlyAdded`/`TopRated`/`ByTitle`/`ByYear` + směr); `Popular` odpadá | zadání kap. 7–8 |
| Varianty přehrávání | `StreamInfo.variants` → `PlaybackSession.variants`; kvalita z rozměrů obrazu; `MediaSource.audioLanguage` | kontrakt adaptéru 1.4 |
| Capability | odvozené z lokálního backendu a `capabilities()` adaptéru; bez `SERVER_LOCATION`, bez `REMOVE_FROM_CONTINUE` | zadání kap. 7 |
| Karta/detail | odebrána pole, která adaptér nedodává (`originalTitle`, `audio`, `topQuality`, `ageRating`, `directors`, `cast`, `countries`) | zadání kap. 7 |
| Balíček | `app.vbplayer.contract` | zadání kap. 7 |

## 2. Chybové kódy

```kotlin
enum class ErrorCode(val retryable: Boolean) {
    OFFLINE(true),                // televize nemá síť
    TIMEOUT(true),                // zdroj neodpověděl včas
    SERVICE_DOWN(true),           // zdroj je dole nebo vrátil neplatnou odpověď
    AUTH_REQUIRED(false),         // akce vyžaduje přihlášení ke zdroji
    AUTH_FAILED(false),           // špatné jméno nebo heslo ke zdroji
    SOURCE_DENIED(false),         // zdroj odmítl celý účet
    NOT_FOUND(false),             // titul zmizel
    NO_STREAM(false),             // titul existuje, nejde přehrát
    RATE_LIMITED(true),           // moc dotazů, zkusit za retryAfterMs
    UNSUPPORTED(false),           // chybí Capability
    INTERNAL(true),               // chyba backendu, hlásit
}
```

`BackendError.retryAfterMs` se plní u `RATE_LIMITED`.

## 3. SessionPort: volitelný lokální účet

```kotlin
interface SessionPort {
    val state: StateFlow<SessionState>
    /** Volitelné přihlášení ke zdroji. Údaje zůstávají jen v tomto zařízení a nikdy se nelogují. */
    suspend fun signIn(user: String, password: CharArray): Outcome<Unit>
    /** Smaže uložené údaje. Funguje i bez sítě, historie a Chci vidět zůstanou. */
    suspend fun signOut()
}

sealed interface SessionState {
    data object Guest : SessionState
    data class SignedIn(val displayName: String) : SessionState
}
```

Bez účtu funguje veřejný katalog a volně dostupné streamy. Účet je potřeba jen pro obsah, který ho vyžaduje (`AUTH_REQUIRED`). Údaje se ukládají šifrovaně přes Android Keystore a nikdy se nelogují. Historie a oblíbené jsou lokální a fungují i bez účtu.

## 4. Knihovna a Capability

```kotlin
interface LibraryPort {
    fun library(): Flow<Outcome<Library>>
    suspend fun setWatchlisted(id: TitleId, wanted: Boolean): Outcome<Unit>
    suspend fun removeFromHistory(id: TitleId): Outcome<Unit>
}
```

`Capability` se skládá z lokálních schopností aplikace (`WATCHLIST`, `WATCH_PROGRESS`, `PROFILES`, `CREDITS_MARKER`) a z `adapter.capabilities()`:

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

Z `TitleCard` zmizela `originalTitle`, `audio`, `topQuality`, `ageRating`, `csfdPercent`, `imdb`.
Z `TitleDetail` zmizela `directors`, `cast`, `countries`; `seasons` a `primaryPlay` zůstávají.
`EpisodeRef.seriesId` odpovídá `Episode.seriesId` v kontraktu adaptéru.

Barevné hodnocení v UI: zelená od 7,0, žlutá pod 7,0.

## 6. Katalog, filtry a řazení

```kotlin
data class BrowseQuery(
    val kind: TitleKind,                      // MOVIE nebo SERIES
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

`filter` a `sort` se mapují přímo na `CatalogQuery` adaptéru. `Page<T>` má nepovinné `total: Int? = null`.

## 7. Přehrávání a varianty

```kotlin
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
- `Variant.id` je dvojice id varianty zdroje a jazyka, pro UI neprůhledná.
- `MediaSource.audioLanguage` říká, kterou stopu má přehrávač v souboru vybrat. Když se po `selectVariant` nezměnila `url`, jen přepne stopu a nenačítá znovu.
- Kvalita se počítá z `height`: do 719 `SD`, do 1079 `HD`, do 2159 `FHD`, od 2160 `UHD`; z `width`: od 1280 `HD`, od 1920 `FHD`, od 3840 `UHD`. Platí vyšší výsledek.
- Omezení kvality v nastavení vybere nejlepší variantu do limitu. Neznámá kvalita se použije, jen když žádná jiná není; když jsou všechny nad limitem, vybere se nejnižší.
- `SubtitleTrack` → `Subtitle`: `id` a jazyk 1:1, `mimeType` podle `format` (`srt` → `application/x-subrip`, `vtt` → `text/vtt`). Chybějící `label` backend doplní z jazyka. Převod kódování (`encoding`) dělá backend, `url` vede na UTF-8 SRT/VTT.
- Aspoň jedna varianta je vždy. Když ji adaptér nemá, vrátí `RESOLVE_FAILED` a UI dostane `NO_STREAM`.

## 8. Dopad na soubory a testy

Provedeno:
1. `contract/TvBackend.kt` – upraven podle sekcí 2–7, balíček `app.vbplayer.contract`.
2. `prototype/mock-backend.js` – lokální účet, nové chybové kódy, `removeFromHistory`, `rating`, nové `BrowseQuery`, nové `Capability`, nullable `Variant`; bez serveru a párování.
3. `contract/contract-tests.mjs` – aktualizované testy (33 pravidel), včetně parity Kotlin↔mock; `separation-tests.mjs` hlídá, že zdroj zná jen jeho modul.
4. `prototype/proto.js`, `shell.js` a `tools/build.mjs` – jedno hodnocení, přímý start bez hledání serveru, nové chybové hlášky, katalog bez `Popular`; `index.html` přegenerovaný.

Kontrakt zatím nikdo nepoužívá, takže zůstává verzí 1.0; změny jsou jednorázové před prvním použitím.
