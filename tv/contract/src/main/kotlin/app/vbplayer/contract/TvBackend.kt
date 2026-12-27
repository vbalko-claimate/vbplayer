/**
 * Kontrakt mezi TV rozhraním a čímkoli, co dodává data (VBPlayer, verze 1.0).
 *
 * Čistý Kotlin: žádný Android, Compose, OkHttp ani JSON. Patří do modulu :contract,
 * na kterém závisí :tv-ui i :backend-*. UI a backend na sobě navzájem nezávisí.
 *
 * Pravidla, která platí pro všechny metody:
 *  1. suspend funkce jsou bezpečné z hlavního vlákna a jdou zrušit.
 *  2. Nic nevyhazují kromě CancellationException. Chyba je hodnota: Outcome.Failed.
 *  3. Prázdný výsledek není chyba a chyba není prázdný výsledek.
 *  4. Identifikátory, kurzory a id session jsou pro UI neprůhledné řetězce.
 *  5. Časy a pozice jsou v milisekundách. URL jsou hotové k použití.
 */
package app.vbplayer.contract

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

// ───────────────────────────── vstupní bod ─────────────────────────────

interface TvBackend {
    /** Platí ve stavu Paired. Dřív server neznáme a schopnosti jsou prázdné, proto je UI čte až po spárování. */
    val contract: ContractInfo
    val session: SessionPort
    val catalog: CatalogPort
    val library: LibraryPort
    val playback: PlaybackPort
    val preferences: PreferencesPort
}

/** major = nekompatibilní změna, minor = jen přidané nepovinné věci. */
data class ContractInfo(val major: Int, val minor: Int, val capabilities: Set<Capability>)

/** Co backend umí navíc. UI podle toho prvek ukáže, nebo vynechá; nikdy ho nenechá nefunkční. */
enum class Capability {
    // umí server sám
    WATCHLIST, WATCH_PROGRESS, PROFILES, SERVER_LOCATION, CREDITS_MARKER,
    // odvozené ze schopností adaptéru, známé předem a neměnné
    BROWSE_BY_GENRE, BROWSE_BY_LETTER, BROWSE_BY_YEAR, BROWSE_SORT, SIMILAR_TITLES,
    SUBTITLES, AUDIO_TRACKS, QUALITY_SELECTION,
}

// ───────────────────────────── výsledek a chyby ─────────────────────────────

sealed interface Outcome<out T> {
    /** stale = data z mezipaměti po neúspěšném obnovení. UI je ukáže a nenápadně to řekne. */
    data class Ok<T>(val value: T, val stale: Boolean = false) : Outcome<T>
    data class Failed(val error: BackendError) : Outcome<Nothing>
}

/**
 * Uzavřený seznam chyb. Text pro diváka píše UI podle [code], ne backend.
 * [diagnostic] je jen do logu a nesmí obsahovat token, údaje ke zdroji ani celou URL.
 * [retryAfterMs] se plní u RATE_LIMITED.
 */
data class BackendError(val code: ErrorCode, val diagnostic: String? = null, val retryAfterMs: Long? = null)

enum class ErrorCode(val retryable: Boolean) {
    OFFLINE(true),                // televize nemá síť
    TIMEOUT(true),                // server neodpověděl včas
    SERVER_UNREACHABLE(true),     // domácí server neodpovídá nebo není v síti
    SERVICE_DOWN(true),           // 502: zdroj je dole nebo vrátil neplatnou odpověď
    SOURCE_DENIED(false),         // 403: zdroj odmítl celý účet, opraví správce
    DEVICE_REVOKED(false),        // 401: televize není spárovaná, spárovat znovu
    NOT_FOUND(false),             // 404: titul zmizel
    NO_STREAM(false),             // 422: titul existuje, nejde přehrát
    RATE_LIMITED(true),           // 429: moc dotazů, zkusit za retryAfterMs
    UNSUPPORTED(false),           // 501: chybí Capability
    INTERNAL(true),               // 500: chyba serveru, hlásit
}

// ───────────────────────────── modely ─────────────────────────────

@JvmInline value class TitleId(val raw: String)
@JvmInline value class Cursor(val raw: String)
@JvmInline value class PlaybackId(val raw: String)

enum class TitleKind { MOVIE, SERIES, EPISODE }

/** Vše, co potřebuje karta a horní panel. UI kvůli fokusu na kartě nic nedotahuje. */
data class TitleCard(
    val id: TitleId,
    val kind: TitleKind,
    val title: String,                    // u epizody název seriálu
    val year: Int? = null,
    val synopsis: String? = null,
    val art: Artwork = Artwork(),
    val durationMs: Long? = null,
    val seasonCount: Int? = null,
    val genres: List<String> = emptyList(), // české názvy k zobrazení
    val rating: Double? = null,           // 0.0..10.0, null = nehodnoceno
    val episode: EpisodeRef? = null,      // povinné právě tehdy, když kind == EPISODE
    val progress: Progress = Progress.None,
    val watchlisted: Boolean? = null,     // null = backend nemá WATCHLIST
    val reason: String? = null,           // „Protože sledujete krimi“
)

data class Artwork(val poster: String? = null, val backdrop: String? = null, val still: String? = null)
data class EpisodeRef(val seriesId: TitleId, val season: Int, val number: Int, val name: String?)

/** ISO 639-1 malými písmeny: cs, sk, en. Zápisy zdroje převádí adaptér. */
@JvmInline value class Language(val iso: String)
enum class Quality { SD, HD, FHD, UHD }

sealed interface Progress {
    data object None : Progress
    /** Rozkoukáno. O hranicích (pod 10 s, poslední minuta, 80 %) rozhoduje backend, ne UI. */
    data class Partial(val positionMs: Long, val durationMs: Long) : Progress
    data object Finished : Progress
}

data class TitleDetail(
    val card: TitleCard,
    /** Prázdné u filmu. Série i díly vzestupně. */
    val seasons: List<Season> = emptyList(),
    /** Co pustí hlavní tlačítko: film sám, nebo díl na řadě. null = není co přehrát. */
    val primaryPlay: TitleCard? = null,
)

data class Season(val number: Int, val episodes: List<TitleCard>)
/** [total] jen když ho zdroj zná. */
data class Page<T>(val items: List<T>, val next: Cursor?, val total: Int? = null)

// ───────────────────────────── katalog ─────────────────────────────

interface CatalogPort {
    /**
     * Domů. První emise do 100 ms (mezipaměť nebo samé Loading) a už obsahuje
     * VŠECHNY řady v konečném pořadí. Další emise mění jen stav řad: řada se nikdy
     * nepřesune ani nepřidá nad jinou, jinak by divákovi ujel obsah pod fokusem.
     */
    fun home(): Flow<List<Shelf>>
    suspend fun retryShelf(id: String)

    suspend fun genres(kind: TitleKind): Outcome<List<Genre>>
    suspend fun browse(query: BrowseQuery, after: Cursor? = null): Outcome<Page<TitleCard>>

    /** Filmy i seriály v jednom seznamu seřazeném podle shody. Nezáleží na diakritice ani velikosti. */
    suspend fun search(text: String): Outcome<List<TitleCard>>

    suspend fun detail(id: TitleId): Outcome<TitleDetail>
    suspend fun similar(id: TitleId): Outcome<List<TitleCard>>
}

data class Shelf(
    val id: String,
    val title: String,
    val layout: ShelfLayout,
    val onSelect: SelectAction,
    val content: ShelfContent,
)
enum class ShelfLayout { POSTER, WIDE }
enum class SelectAction { OPEN_DETAIL, PLAY }

sealed interface ShelfContent {
    data object Loading : ShelfContent
    data class Ready(val items: List<TitleCard>) : ShelfContent   // nikdy prázdné
    data object Empty : ShelfContent                              // UI řadu vynechá
    data class Failed(val error: BackendError) : ShelfContent     // UI nabídne Zkusit znovu
}

data class Genre(val id: String, val label: String)

/** Filtr a řazení jsou nezávislé: jde mít Pohádky seřazené podle hodnocení. */
data class BrowseQuery(
    val kind: TitleKind,                                          // MOVIE nebo SERIES
    val filter: BrowseFilter = BrowseFilter.All,
    val sort: BrowseSort = BrowseSort.RecentlyAdded,
)

sealed interface BrowseFilter {
    data object All : BrowseFilter
    data class InGenre(val id: String) : BrowseFilter             // jen s BROWSE_BY_GENRE
    data class Letter(val letter: Char) : BrowseFilter            // jen s BROWSE_BY_LETTER, '#' = číslice a ostatní
    data class Year(val year: Int) : BrowseFilter                 // jen s BROWSE_BY_YEAR
}

/** Jiné než výchozí řazení jen s BROWSE_SORT. Nehodnocené tituly jsou v TopRated poslední. */
enum class BrowseSort(val field: SortField, val direction: SortDirection) {
    RecentlyAdded(SortField.ADDED, SortDirection.DESC),
    TopRated(SortField.RATING, SortDirection.DESC),
    ByTitle(SortField.TITLE, SortDirection.ASC),
    ByYear(SortField.YEAR, SortDirection.DESC),
}
enum class SortField { TITLE, YEAR, RATING, ADDED }
enum class SortDirection { ASC, DESC }

// ───────────────────────────── knihovna diváka ─────────────────────────────

interface LibraryPort {
    fun library(): Flow<Outcome<Library>>
    /** Idempotentní: nastavuje cílový stav, nepřepíná. */
    suspend fun setWatchlisted(id: TitleId, wanted: Boolean): Outcome<Unit>
    /**
     * Odebere titul z historie i z pokračování, platí i pro dokoukané. Idempotentní.
     * U epizody i seriálu zapomene celý seriál, tedy i zhlédnuté díly.
     */
    suspend fun removeFromHistory(id: TitleId): Outcome<Unit>
}

data class Library(val inProgress: List<TitleCard>, val watchlist: List<TitleCard>, val finished: List<TitleCard>)

// ───────────────────────────── přehrávání ─────────────────────────────

interface PlaybackPort {
    /** Připraví vše, co přehrávač potřebuje. Volbu zvuku, kvality a titulků podle nastavení dělá backend. */
    suspend fun open(id: TitleId, start: StartAt): Outcome<PlaybackSession>
    /**
     * Jiný zvuk nebo kvalita. Vrací celou session se stejným id a pozicí.
     * Když je zvolený jazyk ve stejném souboru, url zůstane a změní se jen audioLanguage:
     * přehrávač přepne stopu a nic nenačítá znovu.
     */
    suspend fun selectVariant(session: PlaybackId, variantId: String): Outcome<PlaybackSession>
    /** Nový zdroj, když adresa vyprší nebo přehrávač selže. UI zkusí jednou samo. */
    suspend fun refresh(session: PlaybackId): Outcome<PlaybackSession>
    /** Nečeká na síť a neselže. Backend slučuje, řadí a po obnovení sítě doručí poslední stav. */
    fun report(session: PlaybackId, event: PlaybackEvent)
}

enum class StartAt { RESUME, BEGINNING }

data class PlaybackSession(
    val id: PlaybackId,
    val title: TitleCard,
    val source: MediaSource,
    val startPositionMs: Long,
    /** Vždy aspoň jedna. UI výběr ukáže, až když jsou aspoň dvě. */
    val variants: List<Variant>,
    val selectedVariantId: String,
    val subtitles: List<Subtitle>,
    val selectedSubtitleId: String?,
    val creditsStartMs: Long? = null,
    val next: TitleCard? = null,
)

data class MediaSource(
    val url: String,
    val mimeType: String? = null,
    val headers: Map<String, String> = emptyMap(),
    /** Stopa, kterou má přehrávač v souboru vybrat. null = v souboru není z čeho vybírat. */
    val audioLanguage: Language? = null,
)

/** Jedna volba pro diváka: zvuk a kvalita. Soubor s více jazyky dá jednu volbu za každý jazyk. */
data class Variant(
    val id: String,
    val audio: Language? = null,          // null = zdroj jazyk neuvádí
    val quality: Quality? = null,         // z rozměrů obrazu; null = zdroj je neuvádí
    val qualityLabel: String? = null,     // jen k zobrazení, když quality chybí
)

/** url vede na UTF-8 SRT nebo VTT, kódování převádí server. label je vždy vyplněný. */
data class Subtitle(val id: String, val language: Language, val label: String, val url: String, val mimeType: String)

sealed interface PlaybackEvent {
    val positionMs: Long
    data class Started(override val positionMs: Long) : PlaybackEvent
    /** Každých 30 s a při každém pozastavení. */
    data class Position(override val positionMs: Long, val durationMs: Long) : PlaybackEvent
    data class Stopped(override val positionMs: Long, val durationMs: Long) : PlaybackEvent
    data class Completed(override val positionMs: Long) : PlaybackEvent
}

// ───────────────────────────── server, párování a nastavení ─────────────────────────────

interface SessionPort {
    val state: StateFlow<SessionState>
    /** Servery v domácí síti (mDNS). Emituje vždy celý seznam, prázdný = zatím nic. Zrušení sběru hledání ukončí. */
    fun findServers(): Flow<List<ServerInfo>>
    /**
     * Ověří adresu přes GET /health a uloží ji. Pro nalezený server i ruční adresu. Neúspěch stav nemění.
     * Veřejný health název neprozradí: u ruční adresy je v name adresa a skutečný název přijde se spárováním.
     */
    suspend fun connect(address: String): Outcome<ServerInfo>
    /** Jen ve stavu Unpaired. Zrušení sběru párování ukončí a kód přestane platit. */
    fun pairWithPhone(): Flow<PairingState>
    /** Odpojí tuto televizi. Token smaže i tehdy, když server neodpovídá. Server zůstane uložený. */
    suspend fun unpair(): Outcome<Unit>
}

data class ServerInfo(val address: String, val name: String)

/** Na odpověď 401 backend sám přejde do Unpaired a volání vrátí DEVICE_REVOKED. */
sealed interface SessionState {
    /** Televize nezná server. UI začne hledáním. */
    data object NoServer : SessionState
    /** Server známe, televize na něm není spárovaná. */
    data class Unpaired(val server: ServerInfo) : SessionState
    /** Nedostupný server tenhle stav neruší. */
    data class Paired(val server: ServerInfo, val deviceName: String) : SessionState
}

sealed interface PairingState {
    data object Preparing : PairingState
    /** url je stránka na domácím serveru. Po vypršení kódu přijde nové Waiting, není to chyba. */
    data class Waiting(val url: String, val code: String, val expiresAtEpochMs: Long) : PairingState
    data object Verifying : PairingState
    data object Done : PairingState
    data class Failed(val error: BackendError) : PairingState
}

interface PreferencesPort {
    val playback: StateFlow<PlaybackPreferences>
    suspend fun update(value: PlaybackPreferences)
}

data class PlaybackPreferences(
    val maxQuality: Quality = Quality.FHD,
    val audioOrder: List<Language> = listOf(Language("cs"), Language("sk"), Language("en")),
    val subtitlesWhenForeign: Boolean = true,
    val autoplayNext: Boolean = true,
    /** Jen se SERVER_LOCATION. */
    val serverLocation: Int? = null,
)
