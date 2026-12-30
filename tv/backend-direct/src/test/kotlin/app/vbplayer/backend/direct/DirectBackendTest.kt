package app.vbplayer.backend.direct

import app.vbplayer.contract.*
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DirectBackendTest {
    private val dir: File = Files.createTempDirectory("vb").toFile().apply { deleteOnExit() }
    private val file = File(dir, "local.json")
    private var time = 1_000L
    private var online = true

    private class Source(override val capabilities: AdapterCapabilities = AdapterCapabilities(qualitySelection = true, audioLanguages = true)) : ContentAdapter {
        var fail: AdapterErrorCode? = null
        var crash: Exception? = null
        var hang = false
        /** Zdroj neumí jen seznam dílů: selže, nebo neodpoví. */
        var seriesFail = false
        var seriesHang = false
        var repeated = false
        var renewals = 0
        val film = SourceTitle("m", "Film", SourceType.MOVIE, durationSeconds = 6000)
        val series = SourceTitle("s", "Seriál", SourceType.SERIES)
        var episodes = (1..3).map { SourceEpisode("e$it", "Díl $it", "s", 1, it, durationSeconds = 1800) }
        private suspend fun check() { if (hang) CompletableDeferred<Unit>().await(); crash?.let { throw it }; fail?.let { throw AdapterError(it) } }
        override suspend fun search(query: String, type: SourceType?): List<SourceTitle> { check(); return listOf(film) }
        override suspend fun getCatalog(query: CatalogQuery): CatalogPage { check(); val t = if (query.type == SourceType.MOVIE) film else series; return CatalogPage(if (repeated) listOf(t, t) else listOf(t), 1, false) }
        override suspend fun getSimilar(id: String) = listOf(film, film)
        override suspend fun getTitle(id: String): SourceDetail {
            check()
            if (id == "s" && seriesHang) CompletableDeferred<Unit>().await()
            if (id == "s" && seriesFail) throw AdapterError(AdapterErrorCode.UPSTREAM_UNAVAILABLE)
            return if (id == "s") SourceDetail(series, listOf(SourceSeason(1, episodes))) else if (id == "m") SourceDetail(film) else throw AdapterError(AdapterErrorCode.NOT_FOUND)
        }
        override suspend fun resolveStream(itemId: String): StreamInfo {
            check(); renewals++
            return StreamInfo(listOf(StreamVariant("a", "https://example.test/a?$renewals", listOf("en"), height = 1080), StreamVariant("b", "https://example.test/b?$renewals", listOf("cs"), height = 720)))
        }
    }

    private fun TestScope.store() = LocalStore(file, CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)), UnconfinedTestDispatcher(testScheduler))
    private fun TestScope.backend(source: Source = Source(), store: LocalStore = store()) = DirectBackend(source, store, { online }, { time++ })
    private fun <T> Outcome<T>.ok() = (this as Outcome.Ok).value
    private fun Outcome<*>.code() = (this as Outcome.Failed).error.code
    private suspend fun DirectBackend.lib() = library.library().first().ok()
    private suspend fun DirectBackend.watch(id: String, vararg events: PlaybackEvent) {
        if (id != "m") catalog.detail(TitleId("s")).ok() // díl se dá pustit jen z detailu seriálu
        val s = playback.open(TitleId(id), StartAt.RESUME).ok(); events.forEach { playback.report(s.id, it) }
    }

    @Test fun `pozice prezije restart`() = runTest {
        backend().watch("m", PlaybackEvent.Position(600_000, 6_000_000))
        val again = backend()
        assertEquals(600_000, again.playback.open(TitleId("m"), StartAt.RESUME).ok().startPositionMs)
        assertEquals(0, again.playback.open(TitleId("m"), StartAt.BEGINNING).ok().startPositionMs)
        assertEquals(Progress.Partial(600_000, 6_000_000), again.lib().inProgress.single().progress)
    }

    @Test fun `hranice rozkoukani a dokoukani`() = runTest {
        val b = backend()
        b.watch("m", PlaybackEvent.Stopped(9_999, 6_000_000)); assertTrue(b.lib().inProgress.isEmpty())
        b.watch("m", PlaybackEvent.Position(5_940_000, 6_000_000)); assertEquals("m", b.lib().inProgress.single().id.raw)
        b.watch("m", PlaybackEvent.Stopped(5_940_001, 6_000_000)); assertEquals("m", b.lib().finished.single().id.raw)
        assertTrue(b.lib().inProgress.isEmpty())
        assertEquals("dokoukaný film začíná od začátku", 0, b.playback.open(TitleId("m"), StartAt.RESUME).ok().startPositionMs)
    }

    @Test fun `po dilu je na rade dalsi a serial je v pokracovani jednou`() = runTest {
        val b = backend()
        b.watch("e1", PlaybackEvent.Completed(1_800_000))
        assertEquals(listOf("e2"), b.lib().inProgress.map { it.id.raw })
        assertEquals("e2", b.catalog.detail(TitleId("s")).ok().primaryPlay?.id?.raw)
        b.watch("e3", PlaybackEvent.Position(100_000, 1_800_000))
        assertEquals("rozkoukaný díl přebije ten na řadě", listOf("e3"), b.lib().inProgress.map { it.id.raw })
        b.watch("e3", PlaybackEvent.Completed(1_800_000))
        assertTrue("po posledním dílu seriál zmizí", b.lib().inProgress.isEmpty())
        assertEquals("v Dokoukáno je seriál, ne díly", listOf("s" to TitleKind.SERIES), b.lib().finished.map { it.id.raw to it.kind })
        b.library.removeFromHistory(TitleId("s"))
        assertTrue(b.lib().finished.isEmpty()); assertEquals(Progress.None, b.catalog.detail(TitleId("s")).ok().seasons[0].episodes[0].progress)
    }

    @Test fun `vypadek seznamu dilu serial z pokracovani nevyradi`() = runTest {
        val src = Source(); val b = backend(src)
        b.catalog.detail(TitleId("s")).ok()
        src.seriesFail = true
        val s = b.playback.open(TitleId("e1"), StartAt.RESUME).ok()
        assertNull(s.next)
        b.playback.report(s.id, PlaybackEvent.Completed(1_800_000)); testScheduler.advanceUntilIdle()
        assertEquals("seriál zůstal", listOf("s"), b.lib().inProgress.map { it.episode?.seriesId?.raw })
        src.seriesFail = false
        assertEquals("detail díl na řadě doplní", "e2", b.catalog.detail(TitleId("s")).ok().primaryPlay?.id?.raw)
        assertEquals(listOf("e2"), b.lib().inProgress.map { it.id.raw })
    }

    @Test fun `dalsi dil se po dokoukani zkusi zjistit znovu`() = runTest {
        val src = Source(); val b = backend(src)
        b.catalog.detail(TitleId("s")).ok()
        src.seriesFail = true
        val s = b.playback.open(TitleId("e1"), StartAt.RESUME).ok()
        src.seriesFail = false
        b.playback.report(s.id, PlaybackEvent.Completed(1_800_000)); testScheduler.advanceUntilIdle()
        assertEquals(listOf("e2"), b.lib().inProgress.map { it.id.raw })
    }

    @Test fun `pomaly seznam dilu prehrani nezdrzi`() = runTest {
        val src = Source(); val b = backend(src)
        b.catalog.detail(TitleId("s")).ok()
        src.seriesHang = true
        val from = testScheduler.currentTime
        b.playback.open(TitleId("e1"), StartAt.RESUME).ok()
        assertTrue(testScheduler.currentTime - from <= 2_000)
    }

    @Test fun `dil, ktery v seznamu neni, nevede na zacatek serialu`() = runTest {
        val src = Source(); val b = backend(src)
        b.catalog.detail(TitleId("s")).ok()
        src.episodes = src.episodes.map { if (it.id == "e2") it.copy(id = "e2-nove") else it }
        assertEquals("e3", b.playback.open(TitleId("e2"), StartAt.RESUME).ok().next?.id?.raw)
        src.episodes = src.episodes.filter { it.episode < 2 }
        assertNull(b.playback.open(TitleId("e2"), StartAt.RESUME).ok().next)
    }

    @Test fun `opakovany titul ze zdroje je v rade jednou`() = runTest {
        val b = backend(Source(AdapterCapabilities(similar = true)).apply { repeated = true })
        val shelves = b.catalog.home().first { l -> l.none { it.content == ShelfContent.Loading } }
        assertEquals(1, (shelves.first { it.id == "new-movies" }.content as ShelfContent.Ready).items.size)
        assertEquals(1, b.catalog.similar(TitleId("s")).ok().size)
    }

    @Test fun `odebrani z historie zapomene cely serial, vymazani necha seznam`() = runTest {
        val b = backend()
        b.watch("e1", PlaybackEvent.Completed(1_800_000)); b.watch("m", PlaybackEvent.Position(60_000, 6_000_000))
        b.library.setWatchlisted(TitleId("m"), true)
        b.library.removeFromHistory(TitleId("e2"))
        assertEquals(listOf("m"), b.lib().inProgress.map { it.id.raw })
        assertEquals("e1", b.catalog.detail(TitleId("s")).ok().primaryPlay?.id?.raw)
        b.library.clearHistory()
        assertTrue(b.lib().inProgress.isEmpty()); assertEquals("m", b.lib().watchlist.single().id.raw)
    }

    @Test fun `mistni data funguji pri vypadku zdroje`() = runTest {
        backend().apply { library.setWatchlisted(TitleId("m"), true); watch("m", PlaybackEvent.Position(60_000, 6_000_000)) }
        online = false
        val b = backend(Source().apply { fail = AdapterErrorCode.UPSTREAM_UNAVAILABLE })
        assertEquals("Film", b.lib().watchlist.single().title)
        assertTrue(b.library.setWatchlisted(TitleId("m"), false) is Outcome.Ok)
        val shelves = b.catalog.home().first { l -> l.any { it.content is ShelfContent.Failed } }
        assertTrue(shelves.first { it.id == "continue" }.content is ShelfContent.Ready)
        assertEquals(ErrorCode.OFFLINE, (shelves.first { it.id == "new-movies" }.content as ShelfContent.Failed).error.code)
    }

    @Test fun `rady jsou hned vsechny a poradi se nemeni`() = runTest {
        val b = backend(); val first = b.catalog.home().first()
        val later = b.catalog.home().first { l -> l.none { it.content == ShelfContent.Loading } }
        assertEquals(listOf("continue", "new-movies", "watchlist", "new-series"), first.map { it.id })
        assertEquals(first.map { it.id }, later.map { it.id })
    }

    @Test fun `zvuk a kvalita podle nastaveni`() = runTest {
        val b = backend(); val s = b.playback.open(TitleId("m"), StartAt.RESUME).ok()
        assertEquals("čeština má přednost před kvalitou", "b~cs", s.selectedVariantId)
        assertEquals("a~en", b.playback.selectVariant(s.id, "a~en").ok().selectedVariantId)
        val fresh = b.playback.refresh(s.id).ok()
        assertEquals("obnovení drží volbu", "a~en", fresh.selectedVariantId); assertTrue(fresh.source.url.endsWith("?2"))
        assertEquals(ErrorCode.NO_STREAM, b.playback.selectVariant(s.id, "nic").code())
    }

    @Test fun `kvalita nad limitem se nebere, neznama jen z nouze`() {
        fun o(vararg h: Int?) = optionsOf(h.mapIndexed { i, x -> StreamVariant("$i", "u", height = x) }, AdapterCapabilities(qualitySelection = true))
        val prefs = PlaybackPreferences(maxQuality = Quality.HD)
        assertEquals(Quality.HD, choose(o(null, 480, 2160, 720), prefs).variant.quality)
        assertEquals("nejbližší vyšší", Quality.FHD, choose(o(2160, 1080), prefs).variant.quality)
        assertNull(choose(o(null), prefs).variant.quality)
        assertEquals("širokoúhlý film", Quality.FHD, qualityOf(1920, 800))
    }

    @Test fun `chyby jsou hodnoty a neprozradi adresu`() = runTest {
        val src = Source(); val b = backend(src)
        src.fail = AdapterErrorCode.SESSION_EXPIRED; assertEquals(ErrorCode.AUTH_REQUIRED, b.catalog.detail(TitleId("m")).code())
        src.fail = AdapterErrorCode.RESOLVE_FAILED; assertEquals(ErrorCode.NO_STREAM, b.playback.open(TitleId("m"), StartAt.RESUME).code())
        src.fail = AdapterErrorCode.SUBSCRIPTION_EXPIRED; assertEquals(ErrorCode.SUBSCRIPTION_ENDED, b.playback.open(TitleId("m"), StartAt.RESUME).code())
        src.fail = null; src.crash = IllegalStateException("https://example.test/?token=tajne")
        val e = (b.catalog.search("film") as Outcome.Failed).error
        assertEquals(ErrorCode.INTERNAL, e.code); assertFalse(e.diagnostic!!.contains("tajne"))
        src.crash = null; src.hang = true; assertEquals(ErrorCode.TIMEOUT, b.catalog.detail(TitleId("m")).code())
        assertEquals(ErrorCode.UNSUPPORTED, b.catalog.genres(TitleKind.MOVIE).code())
    }

    @Test fun `dil znamy jen z historie jde pustit po restartu`() = runTest {
        backend().watch("e1", PlaybackEvent.Completed(1_800_000))
        assertEquals("Díl 2", backend().playback.open(TitleId("e2"), StartAt.RESUME).ok().title.episode?.name)
    }

    @Test fun `poskozeny soubor nezabrani startu`() = runTest {
        file.writeText("{\"watched\":"); assertTrue(backend().lib().inProgress.isEmpty()); assertTrue(File(file.path + ".bad").exists())
    }

    @Test fun `nastaveni prezije restart`() = runTest {
        backend().preferences.update(PlaybackPreferences(maxQuality = Quality.HD, autoplayNext = false))
        assertEquals(PlaybackPreferences(maxQuality = Quality.HD, autoplayNext = false), backend().preferences.playback.value)
    }

    // ───────────────────────────── mezipaměť a doporučení

    private val cacheDir = File(dir, "catalog")
    private fun TestScope.cached(source: Source, store: LocalStore = store()) = DirectBackend(source, store, { online }, { time }, cache = CatalogCache(cacheDir, { time }))
    private suspend fun DirectBackend.shelf(id: String, wanted: (ShelfContent) -> Boolean = { it != ShelfContent.Loading }) = catalog.home().map { l -> l.first { it.id == id }.content }.first(wanted)

    @Test fun `pri vypadku zdroje slouzi ulozeny katalog i po restartu`() = runTest {
        val q = BrowseQuery(TitleKind.MOVIE)
        cached(Source()).run { catalog.browse(q).ok(); catalog.detail(TitleId("s")).ok(); assertFalse((shelf("new-movies") as ShelfContent.Ready).stale) }
        time += 3_600_000
        for (code in listOf(AdapterErrorCode.UPSTREAM_UNAVAILABLE, null)) {
            val down = cached(Source().apply { fail = code; hang = code == null })
            val page = down.catalog.browse(q) as Outcome.Ok
            assertEquals("m", page.value.items.single().id.raw); assertTrue(page.stale)
            assertEquals(3, (down.catalog.detail(TitleId("s")) as Outcome.Ok).also { assertTrue(it.stale) }.value.seasons.single().episodes.size)
            assertEquals("m", (down.shelf("new-movies") { (it as? ShelfContent.Ready)?.stale == true } as ShelfContent.Ready).items.single().id.raw)
        }
    }

    @Test fun `zmizely titul ulozena odpoved nezakryje`() = runTest {
        cached(Source()).catalog.detail(TitleId("m")).ok()
        time += 3_600_000
        assertEquals(ErrorCode.NOT_FOUND, cached(Source().apply { fail = AdapterErrorCode.NOT_FOUND }).catalog.detail(TitleId("m")).code())
    }

    @Test fun `cerstva odpoved se nepta zdroje, stara ano`() = runTest {
        val source = Source(); val b = cached(source)
        b.catalog.detail(TitleId("s")).ok()
        source.episodes = source.episodes.take(1)
        assertEquals(3, b.catalog.detail(TitleId("s")).ok().seasons.single().episodes.size)
        time += 3_600_000
        assertEquals(1, b.catalog.detail(TitleId("s")).ok().seasons.single().episodes.size)
        b.catalog.clearCache(); source.fail = AdapterErrorCode.UPSTREAM_UNAVAILABLE
        assertEquals(ErrorCode.SERVICE_DOWN, b.catalog.detail(TitleId("s")).code())
    }

    @Test fun `poskozeny soubor mezipameti nevadi`() = runTest {
        cached(Source()).catalog.detail(TitleId("m")).ok()
        cacheDir.listFiles()!!.forEach { it.writeText("{") }
        assertEquals("Film", cached(Source()).catalog.detail(TitleId("m")).ok().card.title)
    }

    @Test fun `mezipamet neroste bez konce`() {
        val c = CatalogCache(cacheDir, { time }, limit = 10)
        repeat(41) { c.put("k$it", kotlinx.serialization.serializer<String>(), "x") }
        assertTrue(cacheDir.listFiles()!!.size <= 30)
    }

    private fun genreCard(id: String, vararg genres: String, series: String? = null) = StoredCard(id, if (series == null) "MOVIE" else "EPISODE", id, genres = genres.toList(), seriesId = series)

    @Test fun `vkus se pozna az ze dvou titulu a serial se pocita jednou`() {
        fun seen(vararg c: StoredCard) = LocalState(watched = c.associate { it.id to Watched(it, 1, 2, false, 1) })
        assertNull(LocalState().taste())
        assertNull(seen(genreCard("e1", "Krimi", series = "s"), genreCard("e2", "Krimi", series = "s")).taste())
        assertEquals(Taste(SourceType.MOVIE, "Krimi"), seen(genreCard("a", "Krimi", "Drama"), genreCard("b", "Krimi"), genreCard("e1", "Drama", series = "s")).taste())
    }

    @Test fun `doporuceni vynecha zname tituly a je posledni`() = runTest {
        val store = store()
        store.update { LocalState(watched = listOf(genreCard("m", "Krimi")).associate { it.id to Watched(it, 1, 2, false, 1) }, watchlist = listOf(genreCard("x", "Krimi"))) }
        val source = object : ContentAdapter by Source() {
            override val capabilities = AdapterCapabilities(genre = true)
            override suspend fun getCatalog(query: CatalogQuery) = CatalogPage(listOf("m", "x", "low", "high").map { SourceTitle(it, it, SourceType.MOVIE, rating = if (it == "high") 9.0 else 1.0) }, 1, false)
        }
        val b = DirectBackend(source, store)
        assertEquals("for-you", b.catalog.home().first().last().id)
        assertEquals(listOf("high", "low"), (b.shelf("for-you") { it is ShelfContent.Ready } as ShelfContent.Ready).items.map { it.id.raw })
    }

    @Test fun `novy dil se ohlasi a dokoukany serial se vrati do pokracovani`() = runTest {
        val src = Source(); val b = backend(src)
        b.watch("e3", PlaybackEvent.Completed(1_800_000)); assertTrue(b.lib().inProgress.isEmpty())
        b.library.setWatchlisted(TitleId("s"), true)
        time += 100_000_000; src.episodes += SourceEpisode("e4", "Díl 4", "s", 1, 4); src.episodes += SourceEpisode("e5", "Díl 5", "s", 1, 5)
        val row = b.catalog.home().map { l -> (l.first { it.id == "continue" }.content as? ShelfContent.Ready)?.items }.first { it != null }!!.single()
        assertEquals("e4", row.id.raw); assertTrue(row.newEpisode); assertTrue(b.lib().watchlist.single().newEpisode)
        assertEquals("e4", b.catalog.detail(TitleId("s")).ok().primaryPlay?.id?.raw)
        assertFalse("po otevření už není nový", b.lib().inProgress.single().newEpisode); assertFalse(b.lib().watchlist.single().newEpisode)
    }

    @Test fun `co televize vidi poprve, neni nove`() {
        val series = SourceTitle("s", "Seriál", SourceType.SERIES); fun ep(n: Int) = SourceEpisode("e$n", "Díl", "s", 1, n)
        val start = LocalState(watchlist = listOf(StoredCard("s", "SERIES", "Seriál")))
        val first = start.noticed(series, listOf(ep(1), ep(2)), 1); assertFalse(first.episodes.getValue("s").fresh)
        assertFalse(first.noticed(series, listOf(ep(2), ep(1)), 2).episodes.getValue("s").fresh)
        val grown = first.noticed(series, listOf(ep(1), ep(2), ep(3)), 3); assertTrue(grown.episodes.getValue("s").fresh); assertTrue("nezačatý seriál do pokračování nepatří", grown.upNext.isEmpty())
        assertTrue("zůstane, dokud ho divák neotevře", grown.noticed(series, listOf(ep(1), ep(2), ep(3)), 4).episodes.getValue("s").fresh)
        assertFalse(grown.looked("s").episodes.getValue("s").fresh)
    }

    @Test fun `zaloha se slouci s tim, co v televizi je`() = runTest {
        val a = backend(); a.watch("m", PlaybackEvent.Position(600_000, 6_000_000)); a.library.setWatchlisted(TitleId("s"), true)
        val text = a.library.backup().ok(); assertFalse("example.test" in text)
        val b = backend(store = LocalStore(File(dir, "druha.json"), backgroundScope, UnconfinedTestDispatcher(testScheduler)))
        b.watch("e1", PlaybackEvent.Position(60_000, 1_800_000)); b.watch("m", PlaybackEvent.Position(900_000, 6_000_000))
        b.library.restore(text).ok()
        assertEquals(listOf("m", "e1"), b.lib().inProgress.map { it.id.raw }); assertEquals("novější zůstane", 900_000, (b.lib().inProgress[0].progress as Progress.Partial).positionMs)
        assertEquals("s", b.lib().watchlist.single().id.raw)
        for (bad in listOf("", "{}", "[1]", text.replace("SERIES", "NESMYSL"), text.replace("\"vbplayer\":1", "\"vbplayer\":9"))) assertEquals(ErrorCode.UNSUPPORTED, b.library.restore(bad).code())
        assertEquals(2, b.lib().inProgress.size)
    }
}
