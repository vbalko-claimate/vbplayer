package app.vbplayer.ui

import app.vbplayer.contract.*
import app.vbplayer.contract.ErrorCode
import app.vbplayer.contract.Language
import app.vbplayer.contract.Quality
import app.vbplayer.contract.Variant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerRulesTest {
    @Test fun `podrzeni sipky zrychluje`() = assertEquals(listOf(10, 10, 30, 30, 60), listOf(0, 3, 4, 11, 12).map { (seekStep(it) / 1000).toInt() })

    @Test fun `posun vpred na konci filmu nevraci zpet`() {
        assertEquals(20_000, seekTarget(10_000, 1, 10_000, 100_000)); assertEquals(95_000, seekTarget(90_000, 1, 10_000, 100_000))
        assertEquals(98_000, seekTarget(98_000, 1, 10_000, 100_000)); assertEquals(88_000, seekTarget(98_000, -1, 10_000, 100_000))
        assertEquals(0, seekTarget(4_000, -1, 10_000, 100_000)); assertEquals("velmi krátké video", 1_000, seekTarget(1_000, 1, 10_000, 3_000))
    }

    @Test fun `hacek z mrtve klavesy se spoji s pismenem`() {
        val caron = 0x2C7
        val join = { a: Int, c: Int -> if (a == caron && c == 't'.code) 'ť'.code else 0 }
        assertEquals('ť', typedChar(caron, 't'.code, join)); assertEquals('t', typedChar(0, 't'.code, join))
        assertEquals("bez spojení zůstane písmeno", 'q', typedChar(caron, 'q'.code, join))
        assertEquals("mezera háček zahodí", ' ', typedChar(caron, ' '.code, join)); assertNull(typedChar(caron, 0, join))
    }

    @Test fun `log zacina nejnovejsim a vypis chyby drzi pohromade`() =
        assertEquals(listOf("2026-12-27 b\n  at x", "2026-12-27 a"), logEntries("2026-12-27 a\n2026-12-27 b\n  at x\n"))

    @Test fun `cas a delka`() {
        assertEquals(listOf("0:00", "4:05", "1:04:05"), listOf(-5L, 245_000L, 3_845_000L).map(::clock))
        assertEquals(listOf("0 min", "12 min", "1 h", "2 h 13 min"), listOf(0L, 734_000L, 3_600_000L, 7_980_000L).map(::length))
    }

    @Test fun `navrat na stejnou kartu, jinak na stejny titul`() {
        fun shelf(id: String, vararg t: String) = Shelf(id, id, ShelfLayout.POSTER, SelectAction.PLAY, if (t.isEmpty()) ShelfContent.Empty else ShelfContent.Ready(t.map { TitleCard(TitleId(it), TitleKind.MOVIE, it) }))
        val both = listOf(shelf("c", "x"), shelf("m", "a", "x"))
        assertEquals(Spot("m", "x"), landing(both, Spot("m", "x")))
        assertEquals("titul z řady zmizel", Spot("m", "x"), landing(listOf(shelf("c"), shelf("m", "a", "x")), Spot("c", "x")))
        assertEquals("titul nikde není", Spot("m", "a"), landing(both, Spot("m", "z")))
        assertEquals(Spot("c", "x"), landing(both, null)); assertNull(landing(listOf(shelf("c")), null))
    }

    private val tracks = named(listOf(TrackChoice("1:x-cs", "cs", ""), TrackChoice("2:x-en", "en", "English"), TrackChoice("3:x-en2", "en", "English")))

    @Test fun `titulky maji ceske a rozlisitelne nazvy`() = assertEquals(listOf("Čeština", "English 1", "English 2"), tracks.map { it.label })

    @Test fun `volba titulku plati i pro dalsi film`() {
        assertEquals("bez volby platí návrh backendu", "1:x-cs", pickSubtitle(tracks, null, "x-cs")?.id)
        assertNull(pickSubtitle(tracks, null, null))
        assertNull("vypnuté zůstanou vypnuté", pickSubtitle(tracks, SubtitleWish.OFF, "x-cs"))
        assertEquals("3:x-en2", pickSubtitle(tracks, SubtitleWish("en", "English 2"), "x-cs")?.id)
        assertEquals("jiný název, stejný jazyk", "1:x-cs", pickSubtitle(tracks, SubtitleWish("cs", "CZ"), null)?.id)
        assertNull("jazyk ve filmu není", pickSubtitle(tracks, SubtitleWish("de", "Němčina"), "x-cs"))
    }

    @Test fun `nahradni plakat zdroje se nepouzije`() {
        fun card(id: String, poster: String?, kind: TitleKind = TitleKind.MOVIE) = TitleCard(TitleId(id), kind, id, art = Artwork(poster))
        assertEquals("dva stejné mohou být film a seriál", "x", StandIns().clean(listOf(card("a", "x"), card("b", "x")))[0].art.poster)
        val found = StandIns()
        val list = listOf(card("a", "x"), card("b", "x"), card("c", "x"), card("d", "vlastni"))
        assertEquals(listOf(null, null, null, "vlastni"), found.clean(list).map { it.art.poster })
        assertNull("poznaný obrázek platí i v jiné řadě", found.clean(listOf(card("z", "x"))).single().art.poster)
        val episodes = List(3) { card("e$it", "serial", TitleKind.EPISODE) }
        assertEquals("díly mají plakát společný", episodes, StandIns().clean(episodes))
    }

    @Test fun `hlavni tlacitko rekne, co se stane`() {
        val film = TitleCard(TitleId("m"), TitleKind.MOVIE, "Film")
        val dil = TitleCard(TitleId("e"), TitleKind.EPISODE, "Seriál", episode = EpisodeRef(TitleId("s"), 2, 4, "Most"), progress = Progress.Partial(1, 2))
        assertEquals(listOf("Přehrát", "Pokračovat 2. sérii, 4. díl", "Teď nejde přehrát"), listOf(film, dil, null).map(::playLabel))
        assertEquals(listOf("4. Most", "4. díl"), listOf(dil, dil.copy(episode = dil.episode!!.copy(name = null))).map(::episodeTitle))
        val opened = DetailMemory(dil)
        assertEquals("z dílu se otevře seriál", TitleId("s"), opened.id); assertEquals(TitleKind.SERIES, opened.preview.kind)
    }

    @Test fun `filtr a razeni se kombinuji`() {
        val m = BrowseMemory(TitleKind.SERIES)
        m.genres = listOf(app.vbplayer.contract.Genre("g", "Pohádky"))
        m.sortBy(BrowseSort.TopRated); m.filterBy(BrowseFilter.InGenre("g"), canSort = true)
        assertEquals(BrowseSort.TopRated, m.query.sort)
        assertEquals(listOf("Pohádky", "A–Z", "Rok"), Facet.entries.map { facetLabel(it, m) })
        m.filterBy(BrowseFilter.Letter('S'), canSort = true)
        assertEquals("pod písmenem je abeceda", BrowseSort.ByTitle, m.query.sort)
        assertEquals(listOf("Žánr", "Písmeno S", "Rok"), Facet.entries.map { facetLabel(it, m) })
        val plain = BrowseMemory(TitleKind.SERIES).apply { filterBy(BrowseFilter.Letter('S'), canSort = false) }
        assertEquals("zdroj bez řazení nesmí dostat jiné než výchozí", BrowseSort.RecentlyAdded, plain.query.sort)
    }

    @Test fun `zmena filtru zahodi nacteny seznam, stejny filtr ne`() {
        val m = BrowseMemory(TitleKind.MOVIE).apply { items = listOf(TitleCard(TitleId("m"), TitleKind.MOVIE, "Film")); loaded = query; last = TitleId("m") }
        m.sortBy(BrowseSort.RecentlyAdded); assertEquals(1, m.items.size)
        m.sortBy(BrowseSort.ByTitle); assertEquals(0, m.items.size); assertEquals(null, m.last); assertEquals(null, m.loaded)
    }

    @Test fun `dily se skladaji do radku po ctyrech`() = assertEquals(listOf(0, 1, 1, 2, 8), listOf(0, 1, 4, 5, 30).map(::rowsOf))

    @Test fun `rozvrzeni se vejde do kazdeho okna`() {
        assertEquals("televize se nemění", 2f, fit(1920f, 1080f))
        assertEquals("telefon na šířku", 2f, fit(2400f, 1080f)); assertEquals("okno na Chromebooku", 1f, fit(960f, 900f))
    }

    @Test fun `dalsi dil se nabidne pred koncem`() {
        assertEquals(listOf(false, true), listOf(1_769_999L, 1_770_000L).map { nextDue(it, 1_800_000, null) })
        assertEquals(true, nextDue(1_700_000, 1_800_000, credits = 1_700_000))
        assertEquals("krátké video", false, nextDue(15_000, 40_000, null))
        assertEquals("délka ještě není známá", false, nextDue(0, 0, null))
    }

    @Test fun `stazene video se vejde do pameti male televize`() = assertEquals(listOf(48, 96, 128, 32), listOf(128, 256, 512, 32).map { bufferBytes(it) / 1024 / 1024 })

    @Test fun `rychlost se pise cesky`() = assertEquals(listOf("0,75×", "1×", "1,5×"), listOf(.75f, 1f, 1.5f).map(::speedName))

    @Test fun `z reci se hleda jen nazev`() {
        assertEquals("pán prstenů 2", spokenQuery(listOf("Pán prstenů, 2.", "jiný návrh")))
        assertEquals(listOf(null, null, null), listOf(null, emptyList(), listOf(" ?")).map(::spokenQuery))
    }

    @Test fun `prihlasenemu se pri selhani videa pripomene predplatne`() {
        assertTrue("předplatné" in playbackMessage(ErrorCode.SERVICE_DOWN, signedIn = true).second)
        assertEquals(messageFor(ErrorCode.SERVICE_DOWN), playbackMessage(ErrorCode.SERVICE_DOWN, signedIn = false))
        assertEquals(messageFor(ErrorCode.OFFLINE), playbackMessage(ErrorCode.OFFLINE, signedIn = true))
    }

    @Test fun `sekani se pozna podle trech zadrhnuti nebo dlouheho cekani`() {
        val w = StallWatch()
        w.stalled(0); w.stalled(60_000); w.tick(60_500, false); assertEquals(false, w.slow)
        w.stalled(120_000); w.tick(120_500, false); assertTrue(w.slow)
        w.tick(141_000, false); assertEquals("po klidu zmizí", false, w.slow)
        w.stalled(200_000); w.stalled(400_000); w.stalled(600_000); w.tick(600_500, false); assertEquals("daleko od sebe", false, w.slow)
        w.restart(); w.tick(0, true); w.tick(11_000, true); assertEquals(false, w.slow)
        w.jumped(); w.tick(12_500, true); assertEquals("posun čekání nuluje", false, w.slow)
        w.tick(24_500, true); assertTrue(w.slow)
    }

    @Test fun `nizsi kvalita zustane ve stejnem jazyce`() {
        val cs = Language("cs"); val en = Language("en")
        val all = listOf(Variant("a", cs, Quality.FHD), Variant("b", en, Quality.HD), Variant("c", cs, Quality.SD), Variant("d", en, Quality.FHD), Variant("e", cs, null, "?"))
        assertEquals("c", lighterVariant(all, "a")?.id); assertEquals("b", lighterVariant(all, "d")?.id)
        assertEquals(null, lighterVariant(all, "c")); assertEquals(null, lighterVariant(all, "e"))
        assertEquals("strop", null, lighterVariant(all, "b", Quality.HD)); assertEquals("b", lighterVariant(all, "d", Quality.HD)?.id)
    }

    @Test fun `casovac prezije dalsi titul, dokud nevyprsi`() {
        val m = PlayerMemory(); assertEquals("Více", moreLabel(m, 0))
        m.speed = 1.25f; assertEquals("Více: 1,25×", moreLabel(m, 0))
        m.sleepAt = 1_800_000; assertEquals("Více: 30 min", moreLabel(m, 0)); assertEquals("Více: 1 min", moreLabel(m, 1_799_000))
        m.fresh(1_000); assertEquals(1_800_000L, m.sleepAt); m.fresh(1_800_000); assertEquals(null, m.sleepAt)
        m.sleepAfter = true; m.fresh(0); assertEquals(false, m.sleepAfter)
    }

    @Test fun `posun titulku se pise cesky`() = assertEquals(listOf("žádný", "0,5 s později", "1,5 s dřív"), listOf(0L, 500L, -1_500L).map(::shiftName))
}
