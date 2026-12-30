/**
 * Rozhraní mezi obecným backendem a zdrojem obsahu (kontrakt adaptéru 1.4, kap. 3 až 5).
 * Nic tu nesmí odkazovat na konkrétní zdroj.
 */
package app.vbplayer.backend.direct

import kotlinx.serialization.Serializable

/** Metody nevyhazují nic kromě [AdapterError] a CancellationException. */
interface ContentAdapter {
    val capabilities: AdapterCapabilities

    /** Podle shody, bez ohledu na diakritiku. */
    suspend fun search(query: String, type: SourceType? = null): List<SourceTitle>
    suspend fun getCatalog(query: CatalogQuery): CatalogPage
    suspend fun getTitle(id: String): SourceDetail
    suspend fun getSimilar(id: String): List<SourceTitle> = emptyList()
    suspend fun getGenres(type: SourceType? = null): List<String> = emptyList()
    /** Vždy aspoň jedna varianta, jinak RESOLVE_FAILED. */
    suspend fun resolveStream(itemId: String): StreamInfo
}

data class AdapterCapabilities(
    val genre: Boolean = false,
    val letter: Boolean = false,
    val year: Boolean = false,
    val sort: Boolean = false,
    val similar: Boolean = false,
    val subtitles: Boolean = false,
    val audioLanguages: Boolean = false,
    val qualitySelection: Boolean = false,
    val requiresAuthentication: Boolean = false,
)

@Serializable
enum class SourceType { MOVIE, SERIES }
enum class CatalogSort { TITLE, YEAR, RATING, ADDED }

data class CatalogQuery(
    val type: SourceType,
    val page: Int,
    val pageSize: Int,
    val genre: String? = null,
    val letter: Char? = null,
    val year: Int? = null,
    val sort: CatalogSort = CatalogSort.TITLE,
    /** null = výchozí směr řazení: název vzestupně, ostatní sestupně. */
    val descending: Boolean? = null,
)

@Serializable
data class SourceTitle(
    val id: String,
    val title: String,
    val type: SourceType,
    val year: Int? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val description: String? = null,
    val genres: List<String> = emptyList(),
    val durationSeconds: Int? = null,
    val rating: Double? = null,
)

@Serializable
data class CatalogPage(val items: List<SourceTitle>, val page: Int, val hasNext: Boolean, val total: Int? = null)

@Serializable
data class SourceDetail(val title: SourceTitle, val seasons: List<SourceSeason> = emptyList())
@Serializable
data class SourceSeason(val number: Int, val episodes: List<SourceEpisode>)
@Serializable
data class SourceEpisode(
    val id: String,
    val title: String,
    val seriesId: String,
    val season: Int,
    val episode: Int,
    val description: String? = null,
    val durationSeconds: Int? = null,
    val stillUrl: String? = null,
)

data class StreamInfo(val variants: List<StreamVariant>, val subtitles: List<SubtitleTrack> = emptyList())
data class StreamVariant(
    /** Stejná varianta má stejné id i po obnovení adresy. */
    val id: String,
    val url: String,
    val audioLanguages: List<String> = emptyList(),
    val qualityLabel: String? = null,
    val mimeType: String? = null,
    val width: Int? = null,
    val height: Int? = null,
)
data class SubtitleTrack(val id: String, val language: String, val url: String, val format: SubtitleFormat, val encoding: String = "utf-8", val label: String? = null)
enum class SubtitleFormat(val mimeType: String) { SRT("application/x-subrip"), VTT("text/vtt") }

enum class AdapterErrorCode {
    NOT_FOUND, UPSTREAM_UNAVAILABLE, AUTH_FAILED, SESSION_EXPIRED, SOURCE_ACCESS_DENIED,
    /** Přihlášení platí, ale účtu skončilo předplatné, bez kterého zdroj tenhle obsah nepustí. */
    SUBSCRIPTION_EXPIRED,
    RESOLVE_FAILED, RATE_LIMITED, INVALID_RESPONSE, CONFIGURATION_ERROR,
}

/** [message] jde do logu: bez údajů k účtu a bez adres. */
class AdapterError(val code: AdapterErrorCode, message: String? = null, val retryAfterMs: Long? = null) : Exception(message)
