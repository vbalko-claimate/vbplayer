package app.vbplayer.backend.direct

import app.vbplayer.contract.*
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * [TvBackend] nad jakýmkoli zdrojem. Zdroj zná jen jako [ContentAdapter]; historie, Chci vidět, nastavení
 * a výběr zvuku i kvality jsou tady, takže je výměna zdroje nezmění.
 *
 * Zatím chybí, přijde v etapě 3: účet ke zdroji, mezipaměť katalogu a převod titulků do UTF-8.
 */
class DirectBackend(
    private val adapter: ContentAdapter,
    private val store: LocalStore,
    private val online: () -> Boolean = { true },
    private val now: () -> Long = System::currentTimeMillis,
    private val account: SessionPort? = null,
    private val settings: SourceSettingsPort? = null,
    /** Kde se zpracují odpovědi zdroje. Aplikace dá vlákno na pozadí, testy zůstanou u svého. */
    private val work: CoroutineContext = EmptyCoroutineContext,
) : TvBackend {
    private val caps = adapter.capabilities

    /** Karty, které už rozhraní vidělo. Z id samotného by se nedalo uložit nic k zobrazení bez sítě. */
    private val seen = ConcurrentHashMap<String, TitleCard>()

    override val contract = ContractInfo(1, 0, buildSet {
        add(Capability.WATCHLIST); add(Capability.WATCH_PROGRESS)
        if (caps.genre) add(Capability.BROWSE_BY_GENRE)
        if (caps.letter) add(Capability.BROWSE_BY_LETTER)
        if (caps.year) add(Capability.BROWSE_BY_YEAR)
        if (caps.sort) add(Capability.BROWSE_SORT)
        if (caps.similar) add(Capability.SIMILAR_TITLES)
        if (caps.subtitles) add(Capability.SUBTITLES)
        if (caps.audioLanguages) add(Capability.AUDIO_TRACKS)
        if (caps.qualitySelection) add(Capability.QUALITY_SELECTION)
    })

    // ───────────────────────────── volání zdroje

    private suspend fun <T> call(timeoutMs: Long = 15_000, block: suspend () -> T): Outcome<T> = try {
        withTimeoutOrNull(timeoutMs) { Outcome.Ok(withContext(work) { block() }) } ?: failed(if (online()) ErrorCode.TIMEOUT else ErrorCode.OFFLINE)
    } catch (e: CancellationException) {
        throw e
    } catch (e: AdapterError) {
        Outcome.Failed(e.toBackendError(online))
    } catch (e: Exception) {
        // Text výjimky může nést adresu, do diagnostiky proto jde jen její typ.
        VbLog.e("Backend", "call crashed: ${e.javaClass.simpleName}", e)
        Outcome.Failed(BackendError(ErrorCode.INTERNAL, e.javaClass.simpleName))
    }

    private fun failed(code: ErrorCode) = Outcome.Failed(BackendError(code))
    private fun <A, B> Outcome<A>.then(f: (A) -> B): Outcome<B> = when (this) { is Outcome.Ok -> Outcome.Ok(f(value), stale); is Outcome.Failed -> this }

    private fun show(card: TitleCard): TitleCard { seen[card.id.raw] = card; return card.with(store.state.value) }
    private suspend fun cardOf(id: String): TitleCard = seen[id] ?: store.state.value.cardOf(id) ?: adapter.getTitle(id).let { it.title.toCard(it.seasonCount()) }
    private fun SourceDetail.seasonCount() = seasons.size.takeIf { it > 0 }
    private fun SourceDetail.episodes() = seasons.sortedBy { it.number }.flatMap { s -> s.episodes.sortedBy { it.episode } }

    // ───────────────────────────── katalog

    private class ShelfDef(val id: String, val title: String, val layout: ShelfLayout, val onSelect: SelectAction, val local: ((LocalState) -> List<TitleCard>)? = null, val remote: CatalogQuery? = null)

    private val shelves = listOf(
        ShelfDef("continue", "Pokračovat ve sledování", ShelfLayout.WIDE, SelectAction.PLAY, local = { it.continuing() }),
        ShelfDef("new-movies", "Nově přidané filmy", ShelfLayout.POSTER, SelectAction.OPEN_DETAIL, remote = CatalogQuery(SourceType.MOVIE, 1, 20, sort = CatalogSort.ADDED)),
        ShelfDef("watchlist", "Chci vidět", ShelfLayout.POSTER, SelectAction.OPEN_DETAIL, local = { s -> s.watchlist.map { it.toCard().with(s) } }),
        ShelfDef("new-series", "Nově přidané seriály", ShelfLayout.POSTER, SelectAction.OPEN_DETAIL, remote = CatalogQuery(SourceType.SERIES, 1, 20, sort = CatalogSort.ADDED)),
    )

    override val catalog = object : CatalogPort {
        private val retries = MutableSharedFlow<String>(extraBufferCapacity = 8)

        override fun home(): Flow<List<Shelf>> = channelFlow {
            // Karty ze zdroje bez místních údajů. Ty se doplní až při výstupu, takže se změna projeví bez nového dotazu.
            val remote = MutableStateFlow<Map<String, Outcome<List<TitleCard>>>>(emptyMap())
            fun load(def: ShelfDef) = launch {
                remote.update { it - def.id }
                val result = call { adapter.getCatalog(def.remote!!).items.distinctBy { it.id }.map { it.toCard() } }
                remote.update { it + (def.id to result) }
            }
            shelves.filter { it.remote != null }.forEach { load(it) }
            launch { retries.collect { id -> shelves.find { it.id == id && it.remote != null }?.let { load(it) } } }
            combine(remote, store.state) { loaded, local ->
                shelves.map { def ->
                    val content = when (val r = if (def.local != null) Outcome.Ok(def.local.invoke(local)) else loaded[def.id]) {
                        null -> ShelfContent.Loading
                        is Outcome.Failed -> ShelfContent.Failed(r.error)
                        is Outcome.Ok -> if (r.value.isEmpty()) ShelfContent.Empty else ShelfContent.Ready(r.value.map { seen[it.id.raw] = it; it.with(local) })
                    }
                    Shelf(def.id, def.title, def.layout, def.onSelect, content)
                }
            }.distinctUntilChanged().collect { send(it) }
        }.flowOn(work)

        override suspend fun retryShelf(id: String) = retries.emit(id)

        override suspend fun genres(kind: TitleKind): Outcome<List<Genre>> =
            if (!caps.genre) failed(ErrorCode.UNSUPPORTED) else call { adapter.getGenres(kind.toSource()).map { Genre(it, it) } }

        override suspend fun browse(query: BrowseQuery, after: Cursor?): Outcome<Page<TitleCard>> {
            val f = query.filter
            val supported = when (f) { BrowseFilter.All -> true; is BrowseFilter.InGenre -> caps.genre; is BrowseFilter.Letter -> caps.letter; is BrowseFilter.Year -> caps.year }
            if (!supported || (query.sort != BrowseSort.RecentlyAdded && !caps.sort)) return failed(ErrorCode.UNSUPPORTED)
            val page = after?.raw?.toIntOrNull() ?: 1
            return call {
                adapter.getCatalog(CatalogQuery(
                    query.kind.toSource(), page, 30, (f as? BrowseFilter.InGenre)?.id, (f as? BrowseFilter.Letter)?.letter, (f as? BrowseFilter.Year)?.year,
                    CatalogSort.valueOf(query.sort.field.name), query.sort.direction == SortDirection.DESC,
                ))
            }.then { p -> Page(p.items.map { show(it.toCard()) }, if (p.hasNext) Cursor("${page + 1}") else null, p.total) }
        }

        override suspend fun search(text: String): Outcome<List<TitleCard>> =
            if (text.isBlank()) Outcome.Ok(emptyList()) else call { adapter.search(text.trim()) }.then { l -> l.map { show(it.toCard()) } }

        override suspend fun detail(id: TitleId): Outcome<TitleDetail> = call { adapter.getTitle(id.raw) }.then { d ->
            // Po dokoukání se další díl nemusel podařit zjistit, teď už je seznam po ruce.
            store.state.value.upNext[id.raw]?.takeIf { it.pending }?.let { done ->
                (following(d, done.card.season, done.card.number) as? Next.Known)?.let { n -> store.update { it.resolved(id.raw, done.card.id, n.card?.toStored()) } }
            }
            val local = store.state.value
            val seasons = d.seasons.sortedBy { it.number }.map { s -> Season(s.number, s.episodes.sortedBy { it.episode }.map { show(it.toCard(d.title)) }) }
            val card = show(d.title.toCard(d.seasonCount()))
            val episodes = seasons.flatMap { it.episodes }
            val current = local.continuing().firstOrNull { it.episode?.seriesId == id }?.id
            TitleDetail(card, seasons, if (card.kind == TitleKind.MOVIE) card else episodes.firstOrNull { it.id == current } ?: episodes.firstOrNull())
        }

        override suspend fun similar(id: TitleId): Outcome<List<TitleCard>> =
            if (!caps.similar) failed(ErrorCode.UNSUPPORTED) else call { adapter.getSimilar(id.raw) }.then { l -> l.distinctBy { it.id }.map { show(it.toCard()) } }

        override suspend fun clearCache() = seen.clear()
    }

    private fun TitleKind.toSource() = if (this == TitleKind.SERIES) SourceType.SERIES else SourceType.MOVIE

    // ───────────────────────────── knihovna: jen místní data

    override val library = object : LibraryPort {
        override fun library(): Flow<Outcome<Library>> = store.state.map { s ->
            Outcome.Ok(Library(
                s.continuing(),
                s.watchlist.map { it.toCard().with(s) },
                s.done(),
            ))
        }.distinctUntilChanged().flowOn(work)

        override suspend fun setWatchlisted(id: TitleId, wanted: Boolean): Outcome<Unit> {
            if (!wanted) { store.update { s -> s.copy(watchlist = s.watchlist.filter { it.id != id.raw }) }; return Outcome.Ok(Unit) }
            if (store.state.value.watchlist.any { it.id == id.raw }) return Outcome.Ok(Unit)
            return call { cardOf(id.raw).toStored() }.then { card -> store.update { s -> if (s.watchlist.any { it.id == card.id }) s else s.copy(watchlist = listOf(card) + s.watchlist) } }
        }

        override suspend fun removeFromHistory(id: TitleId): Outcome<Unit> {
            store.update { s ->
                val series = s.watched[id.raw]?.card?.seriesId ?: s.upNext.values.firstOrNull { it.card.id == id.raw }?.card?.seriesId ?: seen[id.raw]?.episode?.seriesId?.raw ?: id.raw
                s.copy(watched = s.watched.filterValues { it.card.id != id.raw && it.card.seriesId != series }, upNext = s.upNext - series)
            }
            return Outcome.Ok(Unit)
        }

        override suspend fun clearHistory(): Outcome<Unit> { store.update { it.copy(watched = emptyMap(), upNext = emptyMap()) }; return Outcome.Ok(Unit) }
    }

    // ───────────────────────────── přehrávání

    /** Co je po dílu na řadě. Neznámé není totéž co žádné: výpadek nesmí seriál vyřadit z pokračování. */
    private sealed interface Next { class Known(val card: TitleCard?) : Next; data object Unknown : Next }

    /** Další díl podle čísla, ne podle id: přehrávaný díl už zdroj v seznamu mít nemusí. */
    private fun following(d: SourceDetail, season: Int, number: Int): Next {
        val episodes = d.episodes().ifEmpty { return Next.Unknown }
        return Next.Known(episodes.firstOrNull { it.season > season || (it.season == season && it.episode > number) }?.toCard(d.title))
    }

    /** [lookups] přežije otevření titulu, pomalé hledání dalšího dílu tak přehrání nezdrží. */
    private class Playing(val card: TitleCard, val lookups: CoroutineScope, @Volatile var next: Deferred<Next>, @Volatile var stream: StreamInfo, @Volatile var variantId: String?, @Volatile var positionMs: Long, @Volatile var durationMs: Long)

    @OptIn(ExperimentalCoroutinesApi::class)
    override val playback = object : PlaybackPort {
        private val sessions = ConcurrentHashMap<String, Playing>()

        override suspend fun open(id: TitleId, start: StartAt): Outcome<PlaybackSession> = call(20_000 + NEXT_WAIT_MS) {
            val card = cardOf(id.raw)
            if (card.kind == TitleKind.SERIES) throw AdapterError(AdapterErrorCode.RESOLVE_FAILED)
            // Další díl se hledá souběžně. Když je stream dřív, počká se na něj jen chvíli a doplní se později.
            val lookups = CoroutineScope(currentCoroutineContext() + SupervisorJob())
            val next = lookups.async { nextOf(card) }
            val stream = resolve(id.raw)
            withTimeoutOrNull(NEXT_WAIT_MS) { next.await() }
            val saved = store.state.value.watched[id.raw]?.takeIf { start == StartAt.RESUME && !it.finished }
            // Hraje vždy jen jeden titul, starší session už nikdo nepoužije.
            sessions.clear()
            val key = "p${now()}"
            val playing = Playing(card, lookups, next, stream, null, saved?.positionMs ?: 0, card.durationMs ?: saved?.durationMs ?: 0)
            sessions[key] = playing
            session(key, playing)
        }

        override suspend fun selectVariant(session: PlaybackId, variantId: String): Outcome<PlaybackSession> {
            val p = sessions[session.raw] ?: return failed(ErrorCode.NOT_FOUND)
            if (optionsOf(p.stream.variants, caps).none { it.variant.id == variantId }) return failed(ErrorCode.NO_STREAM)
            p.variantId = variantId
            return Outcome.Ok(session(session.raw, p))
        }

        override suspend fun refresh(session: PlaybackId): Outcome<PlaybackSession> {
            val p = sessions[session.raw] ?: return failed(ErrorCode.NOT_FOUND)
            return call(20_000) { resolve(p.card.id.raw) }.then { p.stream = it; session(session.raw, p) }
        }

        override fun report(session: PlaybackId, event: PlaybackEvent) {
            val p = sessions[session.raw] ?: return
            p.positionMs = event.positionMs
            val reported = when (event) { is PlaybackEvent.Position -> event.durationMs; is PlaybackEvent.Stopped -> event.durationMs; else -> 0 }
            if (reported > 0) p.durationMs = reported
            if (event is PlaybackEvent.Started) return
            val duration = p.durationMs
            // Dokoukáno = poslední minuta, u krátkých videí poslední desetina.
            val finished = event is PlaybackEvent.Completed || (duration > 0 && duration - event.positionMs < min(60_000, duration / 10))
            if (!finished && event.positionMs < 10_000) return
            val stored = p.card.toStored(); val at = now()
            store.update { s ->
                val watched = s.watched + (stored.id to Watched(stored, if (finished) duration else event.positionMs, duration, finished, at))
                val series = stored.seriesId
                // Nejdřív jen místo v pokračování, díl na řadě se doplní hned pod tím.
                val upNext = if (series == null || !finished) s.upNext else s.upNext + (series to UpNext(stored, at + 1, pending = true))
                s.copy(watched = watched, upNext = upNext).let { if (series != null && finished) it.settle(p, stored) else it }
            }
            if (stored.seriesId == null || !finished || p.known() != null) return
            // Hledání ještě běží, nebo selhalo a zkusí se znovu.
            if (p.next.isCompleted) p.next = p.lookups.async { nextOf(p.card) }
            val next = p.next
            p.lookups.launch { next.await(); store.update { it.settle(p, stored) } }
        }

        private fun Playing.known() = next.takeIf { it.isCompleted && !it.isCancelled }?.getCompleted() as? Next.Known
        private fun LocalState.settle(p: Playing, done: StoredCard) = p.known()?.let { resolved(done.seriesId!!, done.id, it.card?.toStored()) } ?: this

        private suspend fun resolve(id: String) = adapter.resolveStream(id).also { if (it.variants.isEmpty()) throw AdapterError(AdapterErrorCode.RESOLVE_FAILED) }

        /** Bez dalšího dílu se dá hrát, jeho nedostupnost proto přehrání nezastaví. */
        private suspend fun nextOf(card: TitleCard): Next {
            val ref = card.episode ?: return Next.Known(null)
            return try {
                following(adapter.getTitle(ref.seriesId.raw), ref.season, ref.number).also { n -> (n as? Next.Known)?.card?.let { seen[it.id.raw] = it } }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                VbLog.w("Backend", "next episode lookup failed: ${(e as? AdapterError)?.code ?: e.javaClass.simpleName}")
                if ((e as? AdapterError)?.code == AdapterErrorCode.NOT_FOUND) Next.Known(null) else Next.Unknown
            }
        }

        private fun session(key: String, p: Playing): PlaybackSession {
            val prefs = preferences.playback.value
            val options = optionsOf(p.stream.variants, caps)
            val pick = options.firstOrNull { it.variant.id == p.variantId } ?: choose(options, prefs)
            p.variantId = pick.variant.id
            val subtitles = if (!caps.subtitles) emptyList() else p.stream.subtitles.filter { it.encoding.equals("utf-8", ignoreCase = true) }.map {
                Subtitle(it.id, Language(it.language), it.label ?: languageName(it.language), it.url, it.format.mimeType)
            }
            val audio = pick.variant.audio
            val wanted = subtitles.firstOrNull { it.language.iso == "cs" }?.takeIf { prefs.subtitlesWhenForeign && audio != null && audio.iso != "cs" }
            val local = store.state.value
            return PlaybackSession(
                id = PlaybackId(key),
                title = p.card.with(local),
                source = MediaSource(pick.file.url, pick.file.mimeType, audioLanguage = audio.takeIf { pick.file.audioLanguages.size > 1 }),
                startPositionMs = p.positionMs,
                variants = options.map { it.variant },
                selectedVariantId = pick.variant.id,
                subtitles = subtitles,
                selectedSubtitleId = wanted?.id,
                next = p.known()?.card?.with(local),
            )
        }
    }

    // ───────────────────────────── účet a nastavení

    override val sourceSettings: SourceSettingsPort? = settings

    override val session: SessionPort = account ?: object : SessionPort {
        override val state: StateFlow<SessionState> = MutableStateFlow(SessionState.Guest)
        override suspend fun signIn(user: String, password: CharArray): Outcome<Unit> { password.fill('\u0000'); return failed(ErrorCode.UNSUPPORTED) }
        override suspend fun signOut() = Unit
    }

    override val preferences = object : PreferencesPort {
        private val values = MutableStateFlow(store.state.value.preferences?.toContract() ?: PlaybackPreferences())
        override val playback: StateFlow<PlaybackPreferences> = values.asStateFlow()
        override suspend fun update(value: PlaybackPreferences) {
            values.value = value
            store.update { it.copy(preferences = StoredPreferences(value.maxQuality.name, value.audioOrder.map { l -> l.iso }, value.subtitlesWhenForeign, value.autoplayNext)) }
        }
    }

    private fun StoredPreferences.toContract() = PlaybackPreferences(
        Quality.entries.firstOrNull { it.name == maxQuality } ?: Quality.FHD, audioOrder.map(::Language), subtitlesWhenForeign, autoplayNext,
    )
}

/** Jak dlouho smí připravený stream čekat na zjištění dalšího dílu. */
private const val NEXT_WAIT_MS = 2_000L

internal fun AdapterError.toBackendError(online: () -> Boolean): BackendError {
    val shown = when (code) {
        AdapterErrorCode.NOT_FOUND -> ErrorCode.NOT_FOUND
        AdapterErrorCode.UPSTREAM_UNAVAILABLE -> if (online()) ErrorCode.SERVICE_DOWN else ErrorCode.OFFLINE
        AdapterErrorCode.INVALID_RESPONSE -> ErrorCode.SERVICE_DOWN
        AdapterErrorCode.AUTH_FAILED -> ErrorCode.AUTH_FAILED
        AdapterErrorCode.SESSION_EXPIRED -> ErrorCode.AUTH_REQUIRED
        AdapterErrorCode.SOURCE_ACCESS_DENIED -> ErrorCode.SOURCE_DENIED
        AdapterErrorCode.RESOLVE_FAILED -> ErrorCode.NO_STREAM
        AdapterErrorCode.RATE_LIMITED -> ErrorCode.RATE_LIMITED
        AdapterErrorCode.CONFIGURATION_ERROR -> ErrorCode.INTERNAL
    }
    return BackendError(shown, code.name, retryAfterMs)
}
