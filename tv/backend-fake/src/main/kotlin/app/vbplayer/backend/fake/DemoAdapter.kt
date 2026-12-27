package app.vbplayer.backend.fake

import app.vbplayer.backend.direct.*
import java.text.Normalizer
import kotlinx.coroutines.delay

/**
 * Ukázkový zdroj pro vývoj, testy a předvádění. Katalog je v kódu a síť nepotřebuje, video ano.
 * Filmy jsou otevřené filmy Blender Foundation (CC BY 3.0), seriál je z nich jen poskládaný.
 */
class DemoAdapter(private val delayMs: Long = 0) : ContentAdapter {
    override val capabilities = AdapterCapabilities(genre = true, letter = true, year = true, sort = true, similar = true, qualitySelection = true, subtitles = true)

    override suspend fun search(query: String, type: SourceType?): List<SourceTitle> {
        delay(delayMs)
        val q = plain(query)
        return TITLES.filter { (type == null || it.type == type) && q in plain(it.title) }.sortedBy { !plain(it.title).startsWith(q) }
    }

    override suspend fun getCatalog(query: CatalogQuery): CatalogPage {
        delay(delayMs)
        val all = TITLES.withIndex().filter { (_, t) ->
            t.type == query.type && (query.genre == null || query.genre in t.genres) && (query.year == null || t.year == query.year) &&
                (query.letter == null || plain(t.title).first().let { if (query.letter == '#') !it.isLetter() else it == query.letter!!.lowercaseChar() })
        }
        val sorted = when (query.sort) {
            CatalogSort.TITLE -> all.sortedBy { plain(it.value.title) }
            CatalogSort.YEAR -> all.sortedBy { it.value.year ?: 0 }
            CatalogSort.RATING -> all.sortedBy { it.value.rating ?: 0.0 }
            CatalogSort.ADDED -> all.sortedByDescending { it.index } // první v seznamu je nejnovější
        }.let { if (query.descending ?: (query.sort != CatalogSort.TITLE)) it.reversed() else it }.map { it.value }
        val from = (query.page - 1) * query.pageSize
        return CatalogPage(sorted.drop(from).take(query.pageSize), query.page, from + query.pageSize < sorted.size, sorted.size)
    }

    override suspend fun getTitle(id: String): SourceDetail {
        delay(delayMs)
        val title = TITLES.find { it.id == id } ?: throw AdapterError(AdapterErrorCode.NOT_FOUND)
        return SourceDetail(title, if (title.type == SourceType.SERIES) EPISODES.groupBy { it.season }.map { (n, l) -> SourceSeason(n, l) } else emptyList())
    }

    override suspend fun getSimilar(id: String) = TITLES.filter { it.id != id && it.type == TITLES.find { t -> t.id == id }?.type }

    override suspend fun getGenres(type: SourceType?) = TITLES.filter { type == null || it.type == type }.flatMap { it.genres }.distinct().sortedBy(::plain)

    override suspend fun resolveStream(itemId: String): StreamInfo {
        delay(delayMs)
        if (TITLES.none { it.id == itemId } && EPISODES.none { it.id == itemId }) throw AdapterError(AdapterErrorCode.NOT_FOUND)
        return StreamInfo(STREAMS[itemId] ?: throw AdapterError(AdapterErrorCode.RESOLVE_FAILED), SUBTITLES[itemId].orEmpty())
    }

    private companion object {
        fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

        const val ARCHIVE = "https://archive.org/download"
        val BUNNY = listOf(
            StreamVariant("fhd", "https://distribution.bbb3d.renderfarming.net/video/mp4/bbb_sunflower_1080p_30fps_normal.mp4", qualityLabel = "1080p", mimeType = "video/mp4", width = 1920, height = 1080),
            StreamVariant("sd", "$ARCHIVE/BigBuckBunny_124/Content/big_buck_bunny_720p_surround.mp4", qualityLabel = "360p", mimeType = "video/mp4", width = 640, height = 360),
        )
        val SINTEL = listOf(
            StreamVariant("fhd", "$ARCHIVE/Sintel/sintel-2048-stereo.mp4", qualityLabel = "2K", mimeType = "video/mp4", width = 2048, height = 872),
            StreamVariant("sd", "$ARCHIVE/Sintel/sintel-2048-stereo_512kb.mp4", qualityLabel = "240p", mimeType = "video/mp4", width = 564, height = 240),
        )
        val TEARS = listOf(StreamVariant("sd", "$ARCHIVE/Tears-of-Steel/tears_of_steel_1080p.mp4", mimeType = "video/mp4", width = 864, height = 360))

        private fun srt(id: String, language: String, path: String) = SubtitleTrack(id, language, "https://download.blender.org/$path", SubtitleFormat.SRT)
        val SINTEL_SUBS = listOf(srt("cs", "cs", "durian/subs/sintel_cz.srt"), srt("en", "en", "durian/subs/sintel_en.srt"))
        val TEARS_SUBS = listOf("cs" to "CZ", "en" to "en", "de" to "de").map { (iso, file) -> srt(iso, iso, "demo/movies/ToS/subtitles/TOS-$file.srt") }

        val TITLES = listOf(
            SourceTitle("m1", "Velký králík Buck", SourceType.MOVIE, 2008, description = "Dobrácký králík má rád motýly a klid. Když mu ho tři hlodavci pokazí, připraví jim důkladnou odplatu.", genres = listOf("Animovaný", "Komedie"), durationSeconds = 634, rating = 7.4),
            SourceTitle("m2", "Sintel", SourceType.MOVIE, 2010, "$ARCHIVE/Sintel/Poster.jpg", description = "Osamělá dívka se vydá přes hory a pouště hledat dráče, které kdysi zachránila.", genres = listOf("Animovaný", "Fantasy"), durationSeconds = 888, rating = 7.5),
            SourceTitle("m3", "Slzy z oceli", SourceType.MOVIE, 2012, "$ARCHIVE/Tears-of-Steel/tos-poster.jpg", description = "Skupina vědců a vojáků se v Amsterdamu pokusí napravit starou křivdu, než svět ovládnou roboti.", genres = listOf("Sci-fi"), durationSeconds = 734, rating = 6.0),
            SourceTitle("m4", "Titul bez videa", SourceType.MOVIE, 2026, description = "Ukázka toho, co se stane, když zdroj video nemá.", genres = listOf("Zkouška"), durationSeconds = 3600),
            SourceTitle("s1", "Otevřené filmy", SourceType.SERIES, 2008, "$ARCHIVE/Sintel/Poster.jpg", description = "Krátké filmy, které vznikly ve svobodném programu Blender.", genres = listOf("Animovaný"), rating = 7.0),
        )
        val EPISODES = listOf(
            SourceEpisode("s1e1", "Králík", "s1", 1, 1, durationSeconds = 634),
            SourceEpisode("s1e2", "Dráče", "s1", 1, 2, durationSeconds = 888),
            SourceEpisode("s1e3", "Roboti", "s1", 1, 3, durationSeconds = 734),
            SourceEpisode("s2e1", "Zase králík", "s1", 2, 1, description = "Klid na louce netrvá dlouho.", durationSeconds = 634),
            SourceEpisode("s2e2", "Zase dráče", "s1", 2, 2, durationSeconds = 888),
        )
        val STREAMS = mapOf("m1" to BUNNY, "m2" to SINTEL, "m3" to TEARS, "s1e1" to BUNNY, "s1e2" to SINTEL, "s1e3" to TEARS, "s2e1" to BUNNY, "s2e2" to SINTEL)
        val SUBTITLES = mapOf("m2" to SINTEL_SUBS, "m3" to TEARS_SUBS, "s1e2" to SINTEL_SUBS, "s1e3" to TEARS_SUBS)
    }
}
