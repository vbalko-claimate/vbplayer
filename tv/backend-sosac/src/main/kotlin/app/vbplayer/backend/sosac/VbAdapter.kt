package app.vbplayer.backend.sosac

import app.vbplayer.backend.direct.AdapterCapabilities
import app.vbplayer.backend.direct.AdapterError
import app.vbplayer.backend.direct.AdapterErrorCode
import app.vbplayer.backend.direct.CatalogPage
import app.vbplayer.backend.direct.CatalogQuery
import app.vbplayer.backend.direct.CatalogSort
import app.vbplayer.backend.direct.ContentAdapter
import app.vbplayer.backend.direct.SourceDetail
import app.vbplayer.backend.direct.SourceEpisode
import app.vbplayer.backend.direct.SourceSeason
import app.vbplayer.backend.direct.SourceTitle
import app.vbplayer.backend.direct.SourceType
import app.vbplayer.backend.direct.StreamInfo
import app.vbplayer.backend.direct.StreamVariant
import app.vbplayer.backend.direct.SubtitleFormat
import app.vbplayer.backend.direct.SubtitleTrack
import app.vbplayer.contract.VbLog
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.Normalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Přímý adaptér na Sosáč JSON API a Streamuj.tv.
 *
 * Metadata bere z kodi-api.sosac.to, přehrávání řeší přes streamuj.tv/video/<id>.
 * Veškerá znalost tohoto zdroje patří sem; ostatní moduly ji nesmí znát.
 */
class VbAdapter(
    @Volatile var metadataBase: String = DEFAULT_METADATA,
    @Volatile var resolverBase: String = DEFAULT_RESOLVER,
) : ContentAdapter {
    override val capabilities = AdapterCapabilities(
        genre = true,
        letter = true,
        year = true,
        sort = false,
        similar = false,
        subtitles = true,
        audioLanguages = true,
        qualitySelection = true,
        requiresAuthentication = false,
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** Volitelný účet ke Streamuj.tv; drží se jen v paměti zařízení (ukládá ho VbAccount šifrovaně). */
    @Volatile private var credentials: Pair<String, String>? = null

    fun useCredentials(user: String, password: String) { credentials = user.trim() to password }

    fun clearCredentials() { credentials = null }

    fun updateEndpoints(metadataUrl: String, resolverUrl: String) {
        metadataBase = metadataUrl.trim().trimEnd('/')
        resolverBase = resolverUrl.trim().trimEnd('/')
    }

    /** Ověří přihlašovací údaje přímo na Streamuj.tv (POST /login) bez jejich uložení. */
    suspend fun verifyCredentials(user: String, password: String): Boolean {
        val body = "username=" + URLEncoder.encode(user.trim(), "UTF-8") +
            "&password=" + URLEncoder.encode(password, "UTF-8") +
            "&login_remember=on&action_login=" + URLEncoder.encode("Log In", "UTF-8")
        val response = httpPostForm("$resolverBase/login", body)
        if (response.status == 429) throw AdapterError(AdapterErrorCode.RATE_LIMITED)
        if (response.status >= 500) throw AdapterError(AdapterErrorCode.UPSTREAM_UNAVAILABLE)
        if (response.status in 300..399) {
            val target = response.location.orEmpty()
            return target.isNotBlank() && !target.contains("login", ignoreCase = true)
        }
        if (response.status !in 200..299) return false
        val html = response.body.lowercase()
        val valid = !(html.contains("špatné uživatelské") || html.contains("errorbox") ||
            html.contains("loginform") || html.contains("action_login"))
        VbLog.i("Source", "credential check: ${if (valid) "ok" else "rejected"}")
        return valid
    }

    private fun withPass(rawUrl: String): String {
        val (user, password) = credentials ?: return rawUrl
        val hash = md5(md5(password.toByteArray(Charsets.UTF_8)).toByteArray(Charsets.UTF_8))
        val sep = if ('?' in rawUrl) '&' else '?'
        return "$rawUrl${sep}pass=$user:::$hash"
    }

    private fun md5(bytes: ByteArray): String = MessageDigest.getInstance("MD5").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    // ───────────────────────────── katalog a hledání

    override suspend fun search(query: String, type: SourceType?): List<SourceTitle> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val movies = if (type == null || type == SourceType.MOVIE) searchType("movies", q) else emptyList()
        val series = if (type == null || type == SourceType.SERIES) searchType("serials", q) else emptyList()
        val nq = fold(q)
        return (movies + series).distinctBy { it.id }.sortedBy { t ->
            val nt = fold(t.title)
            when {
                nt == nq -> 0
                nt.startsWith(nq) -> 1
                nq in nt -> 2
                else -> 3
            }
        }
    }

    private suspend fun searchType(kind: String, q: String): List<SourceTitle> {
        val url = "$metadataBase/$kind/simple-search?q=${URLEncoder.encode(q, "UTF-8")}&pocet=50&stranka=1"
        return parseArray(getJson(url)).mapNotNull { el ->
            el.asObj()?.let { if (kind == "movies") mapMovie(it) else mapSeries(it) }
        }
    }

    override suspend fun getCatalog(query: CatalogQuery): CatalogPage {
        val kind = if (query.type == SourceType.MOVIE) "movies" else "serials"
        val genre = query.genre
        val wantedLetter = query.letter
        val year = query.year
        val path = when {
            genre != null -> "$kind/lists/by-genre?g=${URLEncoder.encode(genreSlug(genre), "UTF-8")}"
            wantedLetter != null -> {
                val letter = if (wantedLetter == '#') "0" else wantedLetter.lowercaseChar().toString()
                "$kind/lists/a-z?l=${URLEncoder.encode(letter, "UTF-8")}"
            }
            year != null -> "$kind/lists/by-year?y=$year"
            else -> {
                val list = when (query.sort) {
                    CatalogSort.ADDED -> "last-added"
                    CatalogSort.RATING -> "top-rated"
                    else -> "last-added"
                }
                "$kind/lists/$list"
            }
        }
        val page = query.page.coerceAtLeast(1)
        val size = query.pageSize.coerceIn(1, 100)
        val sep = if ('?' in path) '&' else '?'
        val url = "$metadataBase/$path${sep}pocet=$size&stranka=$page"
        val all = parseArray(getJson(url)).mapNotNull { el ->
            el.asObj()?.let { if (query.type == SourceType.MOVIE) mapMovie(it) else mapSeries(it) }
        }.distinctBy { it.id }
        return CatalogPage(all, page, hasNext = all.size >= size, total = null)
    }

    override suspend fun getGenres(type: SourceType?): List<String> = GENRES.map { it.second }

    /** Český název (nebo slug) žánru → slug, kterému rozumí zdroj. */
    private fun genreSlug(value: String): String {
        val key = value.trim().lowercase()
        return GENRE_BY_LABEL[key]
            ?: GENRE_ALIASES[key]
            ?: GENRES.firstOrNull { it.first.equals(value.trim(), ignoreCase = true) }?.first
            ?: value.trim()
    }

    override suspend fun getSimilar(id: String): List<SourceTitle> = emptyList()

    // ───────────────────────────── detail

    override suspend fun getTitle(id: String): SourceDetail {
        val seriesId = id.removePrefix("s:").takeIf { id.startsWith("s:") }
        if (seriesId != null) {
            val root = getJson("$metadataBase/serials/${seriesId.trim('/')}").asObj()
                ?: throw AdapterError(AdapterErrorCode.INVALID_RESPONSE)
            return seriesDetail(seriesId, root)
        }
        val movie = movieId(id) ?: throw AdapterError(AdapterErrorCode.NOT_FOUND)
        val root = getJson("$metadataBase/movies/${movie.first}").asObj()
            ?: throw AdapterError(AdapterErrorCode.INVALID_RESPONSE)
        val title = mapMovie(root) ?: throw AdapterError(AdapterErrorCode.INVALID_RESPONSE)
        return SourceDetail(title)
    }

    private fun seriesDetail(seriesId: String, root: JsonObject): SourceDetail {
        val info = root["info"].asObj() ?: root
        val title = mapSeries(info, forcedId = seriesId) ?: throw AdapterError(AdapterErrorCode.INVALID_RESPONSE)
        val seasons = root.entries.mapNotNull { (seasonKey, seasonValue) ->
            val seasonNumber = seasonKey.toIntOrNull() ?: return@mapNotNull null
            val seasonObj = seasonValue.asObj() ?: return@mapNotNull null
            val episodes = seasonObj.entries.mapNotNull { (episodeKey, episodeValue) ->
                val episodeNumber = episodeKey.toIntOrNull() ?: return@mapNotNull null
                val ep = episodeValue.asObj() ?: return@mapNotNull null
                val streamId = ep.str("l").orEmpty()
                SourceEpisode(
                    id = "e:$seriesId:$seasonNumber:$episodeNumber:$streamId",
                    title = localized(ep["n"].asObj()).ifBlank { "Díl $episodeNumber" },
                    seriesId = "s:$seriesId",
                    season = seasonNumber,
                    episode = episodeNumber,
                    description = ep.str("p"),
                    durationSeconds = ep.int("dl")?.takeIf { it > 0 },
                    stillUrl = fixUrl(ep.str("i")),
                )
            }.sortedBy { it.episode }
            if (episodes.isEmpty()) null else SourceSeason(seasonNumber, episodes)
        }.sortedBy { it.number }
        return SourceDetail(title, seasons)
    }

    private fun mapMovie(o: JsonObject): SourceTitle? {
        val sourceId = o.int("_id") ?: return null
        val streamId = o.str("l").orEmpty()
        return SourceTitle(
            id = "m:$sourceId:$streamId",
            title = localized(o["n"].asObj()).ifBlank { "Bez názvu" },
            type = SourceType.MOVIE,
            year = o.int("y"),
            posterUrl = fixUrl(o.str("i")),
            backdropUrl = fixUrl(o.str("b")),
            description = o.str("p"),
            genres = o.strings("g"),
            durationSeconds = o.int("dl")?.takeIf { it > 0 },
            rating = ratingOf(o),
        )
    }

    private fun mapSeries(o: JsonObject, forcedId: String? = null): SourceTitle? {
        val sourceId = forcedId ?: o.int("_id")?.toString() ?: return null
        return SourceTitle(
            id = "s:$sourceId",
            title = localized(o["n"].asObj()).ifBlank { "Bez názvu" },
            type = SourceType.SERIES,
            year = o.int("y"),
            posterUrl = fixUrl(o.str("i")),
            backdropUrl = fixUrl(o.str("b")),
            description = o.str("p"),
            genres = o.strings("g"),
            rating = ratingOf(o),
        )
    }

    private fun ratingOf(o: JsonObject): Double? {
        val raw = listOfNotNull(o.int("m"), o.int("c")).firstOrNull { it > 0 } ?: return null
        return (raw / 10.0).takeIf { it in 0.0..10.0 }
    }

    // ───────────────────────────── přehrávání

    override suspend fun resolveStream(itemId: String): StreamInfo {
        val streamId = when {
            itemId.startsWith("m:") -> {
                val parts = itemId.split(":")
                val movieId = parts.getOrNull(1)
                parts.getOrNull(2)?.takeIf { it.isNotBlank() }
                    ?: movieId?.let { fetchMovieStreamId(it) }
            }
            itemId.startsWith("e:") -> itemId.split(":").getOrNull(4)?.takeIf { it.isNotBlank() }
            else -> null
        } ?: throw AdapterError(AdapterErrorCode.RESOLVE_FAILED)
        return resolveStreamId(streamId)
    }

    private suspend fun fetchMovieStreamId(movieId: String): String? {
        val o = getJson("$metadataBase/movies/$movieId").asObj() ?: return null
        return o.str("l")?.takeIf { it.isNotBlank() }
    }

    private suspend fun resolveStreamId(streamId: String): StreamInfo {
        val page = httpGet("$resolverBase/video/$streamId", headers = mapOf("User-Agent" to UA))
        if (page.status !in 200..299 || page.body.contains("Toto video neexistuje")) {
            VbLog.w("Source", "resolve HTTP ${page.status}")
            throw AdapterError(AdapterErrorCode.RESOLVE_FAILED)
        }
        val vars = VARS.findAll(page.body).associate { it.groupValues[1] to decodeEntities(it.groupValues[2]) }
        val languages = (vars["langs"] ?: "").split(",").map { it.trim().substringBefore(">").trim() }
            .filter { it.isNotEmpty() }.ifEmpty { listOf("") }
        val qualities = (vars["rn"] ?: "HD").split(",").map { it.trim() }.filter { it.isNotEmpty() }
            .ifEmpty { listOf("HD") }

        val rawTracks = mutableListOf<Triple<String, String, String>>()
        for ((index, language) in languages.withIndex()) {
            val urls = (vars["res$index"] ?: "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
            for ((qualityIndex, url) in urls.withIndex()) {
                val quality = qualities.getOrNull(qualityIndex) ?: "Kvalita ${qualityIndex + 1}"
                rawTracks += Triple(language.takeIf { it.matches(Regex("[a-z]{2}")) }.orEmpty(), quality, url)
            }
        }
        val variants = coroutineScope {
            rawTracks.map { (language, quality, rawUrl) ->
                async {
                    val finalUrl = resolveFinalUrl(withPass(rawUrl)) ?: return@async null
                    val dims = qualityDimensions(quality)
                    StreamVariant(
                        id = "$streamId-${language.ifEmpty { "orig" }}-$quality",
                        url = finalUrl,
                        audioLanguages = if (language.isNotEmpty()) listOf(language) else emptyList(),
                        qualityLabel = quality,
                        mimeType = mimeType(finalUrl),
                        width = dims.first,
                        height = dims.second,
                    )
                }
            }.awaitAll().filterNotNull()
        }
        if (variants.isEmpty()) {
            VbLog.w("Source", "resolve found no playable variant")
            throw AdapterError(AdapterErrorCode.RESOLVE_FAILED)
        }

        val subtitles = vars.filterKeys { it.matches(Regex("sub\\d+")) }.mapNotNull { (key, value) ->
            val sep = value.indexOf('>')
            if (sep <= 0) return@mapNotNull null
            val label = value.substring(0, sep).trim()
            val url = value.substring(sep + 1).trim()
            if (!url.startsWith("http")) return@mapNotNull null
            val index = key.removePrefix("sub").toIntOrNull() ?: return@mapNotNull null
            SubtitleTrack(
                id = "$streamId-sub-$index",
                language = subtitleLanguage(label),
                url = url,
                format = if (url.substringBefore('?').endsWith(".vtt", ignoreCase = true)) SubtitleFormat.VTT else SubtitleFormat.SRT,
                encoding = "utf-8",
                label = label.ifBlank { null },
            )
        }.sortedBy { it.id }

        VbLog.i("Source", "resolved ${variants.size} variants, ${subtitles.size} subtitles")
        return StreamInfo(variants, subtitles)
    }

    private suspend fun resolveFinalUrl(rawUrl: String): String? {
        val response = try {
            httpGet(rawUrl, headers = mapOf("User-Agent" to UA, "Referer" to "$resolverBase/mediaplayer/player.swf"), follow = false)
        } catch (_: AdapterError) {
            return null
        }
        val value = when {
            response.status in 300..399 -> response.location
            response.status in 200..299 -> response.body.trim().substringBefore('\n').trim()
            else -> null
        } ?: return null
        return value.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun qualityDimensions(label: String): Pair<Int?, Int?> = when (label.uppercase()) {
        "UHD", "4K", "2160P" -> 3840 to 2160
        "FHD", "1080P", "FULLHD" -> 1920 to 1080
        "HD", "720P" -> 1280 to 720
        "SD", "480P", "360P" -> 640 to 360
        else -> null to null
    }

    private fun subtitleLanguage(label: String): String {
        val l = label.lowercase()
        return when {
            "češt" in l || "czech" in l || l == "cs" -> "cs"
            "sloven" in l || "slovak" in l || l == "sk" -> "sk"
            "anglič" in l || "english" in l || l == "en" -> "en"
            else -> "und"
        }
    }

    private fun mimeType(url: String): String {
        val clean = url.substringBefore('?').substringBefore('#').lowercase()
        return when {
            clean.endsWith(".mp4") -> "video/mp4"
            clean.endsWith(".webm") -> "video/webm"
            clean.endsWith(".mkv") -> "video/x-matroska"
            else -> "video/mp4"
        }
    }

    // ───────────────────────────── HTTP a JSON

    private data class HttpResponse(val status: Int, val body: String, val location: String?)

    private suspend fun httpGet(url: String, headers: Map<String, String> = emptyMap(), follow: Boolean = true): HttpResponse =
        withContext(Dispatchers.IO) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15_000
                readTimeout = 15_000
                instanceFollowRedirects = follow
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Accept", "*/*")
                for ((k, v) in headers) setRequestProperty(k, v)
            }
            try {
                val status = conn.responseCode
                val stream = if (status in 200..399) conn.inputStream else conn.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                HttpResponse(status, body, conn.getHeaderField("Location"))
            } catch (e: IOException) {
                VbLog.w("Source", "HTTP request failed: ${e.javaClass.simpleName}")
                throw AdapterError(AdapterErrorCode.UPSTREAM_UNAVAILABLE, e.javaClass.simpleName)
            } finally {
                conn.disconnect()
            }
        }

    private suspend fun httpPostForm(url: String, body: String): HttpResponse =
        withContext(Dispatchers.IO) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 15_000
                readTimeout = 15_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", UA)
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val status = conn.responseCode
                val stream = if (status in 200..399) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                HttpResponse(status, text, conn.getHeaderField("Location"))
            } catch (e: IOException) {
                VbLog.w("Source", "HTTP POST failed: ${e.javaClass.simpleName}")
                throw AdapterError(AdapterErrorCode.UPSTREAM_UNAVAILABLE, e.javaClass.simpleName)
            } finally {
                conn.disconnect()
            }
        }

    private suspend fun getJson(url: String): JsonElement {
        val response = httpGet(url)
        return when {
            response.status in 200..299 -> try {
                json.parseToJsonElement(response.body)
            } catch (_: Exception) {
                VbLog.w("Source", "metadata parse error")
                throw AdapterError(AdapterErrorCode.INVALID_RESPONSE)
            }
            response.status == 404 -> { VbLog.w("Source", "metadata HTTP 404"); throw AdapterError(AdapterErrorCode.NOT_FOUND) }
            response.status == 429 -> { VbLog.w("Source", "metadata HTTP 429"); throw AdapterError(AdapterErrorCode.RATE_LIMITED) }
            response.status == 401 || response.status == 403 -> { VbLog.w("Source", "metadata HTTP ${response.status}"); throw AdapterError(AdapterErrorCode.SOURCE_ACCESS_DENIED) }
            else -> { VbLog.w("Source", "metadata HTTP ${response.status}"); throw AdapterError(AdapterErrorCode.UPSTREAM_UNAVAILABLE) }
        }
    }

    private fun parseArray(el: JsonElement): List<JsonElement> =
        (el as? JsonArray)?.toList() ?: throw AdapterError(AdapterErrorCode.INVALID_RESPONSE)

    private fun JsonElement?.asObj(): JsonObject? = this as? JsonObject

    private fun JsonElement?.primitiveStr(): String? = when (this) {
        is JsonNull -> null
        is JsonPrimitive -> content
        else -> null
    }

    private fun JsonObject.str(key: String): String? = when (val el = this[key]) {
        is JsonPrimitive -> el.primitiveStr()
        is JsonArray -> el.firstOrNull().primitiveStr()
        else -> null
    }

    private fun JsonObject.int(key: String): Int? = when (val el = this[key]) {
        is JsonPrimitive -> el.primitiveStr()?.toIntOrNull() ?: el.primitiveStr()?.toDoubleOrNull()?.toInt()
        else -> null
    }

    private fun JsonObject.strings(key: String): List<String> = when (val el = this[key]) {
        is JsonArray -> el.mapNotNull { it.primitiveStr()?.takeIf { s -> s.isNotBlank() } }
        is JsonPrimitive -> listOfNotNull(el.primitiveStr()?.takeIf { it.isNotBlank() })
        else -> emptyList()
    }

    private fun localized(n: JsonObject?): String {
        if (n == null) return ""
        for (key in listOf("cs", "sk", "en", "us")) {
            val value = n.str(key)
            if (!value.isNullOrBlank()) return value
        }
        return n.values.firstNotNullOfOrNull { el ->
            when (el) {
                is JsonPrimitive -> el.primitiveStr()?.takeIf { it.isNotBlank() }
                is JsonArray -> el.firstOrNull().primitiveStr()?.takeIf { it.isNotBlank() }
                else -> null
            }
        }.orEmpty()
    }

    private fun fixUrl(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val base = metadataBase.trimEnd('/')
        val host = base.substringAfter("://").substringBefore('/')
        return when {
            value.startsWith("//") -> "https:$value"
            host.isNotBlank() && value.startsWith("http://$host/") -> "https://$host/" + value.removePrefix("http://$host/")
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("/") -> "$base$value"
            else -> "$base/$value"
        }
    }

    private fun fold(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "").lowercase()

    private fun decodeEntities(s: String): String = s
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")

    private fun movieId(id: String): Pair<String, String?>? {
        if (!id.startsWith("m:")) return null
        val parts = id.split(":")
        val sourceId = parts.getOrNull(1)?.takeIf { it.isNotBlank() } ?: return null
        return sourceId to parts.getOrNull(2)?.takeIf { it.isNotBlank() }
    }

    companion object {
        const val DEFAULT_METADATA = "https://kodi-api.sosac.to"
        const val DEFAULT_RESOLVER = "https://www.streamuj.tv"

        /** Žánry zdroje: slug → český název, v pořadí, v jakém je má divák vidět. */
        private val GENRES = listOf(
            "action" to "Akční",
            "comedy" to "Komedie",
            "drama" to "Drama",
            "thriller" to "Thrillery",
            "sci-fi" to "Sci-fi",
            "crime" to "Krimi",
            "horror" to "Horory",
            "animation" to "Animované",
            "family" to "Rodinné",
            "fantasy" to "Fantasy",
            "romance" to "Romantické",
            "documentary" to "Dokumenty",
            "adventure" to "Dobrodružné",
            "war" to "Válečné",
            "history" to "Historické",
            "biography" to "Životopisné",
            "cartoons" to "Kreslené",
            "disaster" to "Katastrofické",
            "experimental" to "Experimentální",
            "fairytales" to "Pohádky",
            "imax" to "IMAX",
            "krimi" to "Kriminálky",
            "music" to "Hudební",
            "mystery" to "Mysteriózní",
            "psychological" to "Psychologické",
            "publicistic" to "Publicistika",
            "realitytv" to "Reality TV",
            "sport" to "Sportovní",
            "talkshow" to "Talk show",
            "western" to "Westerny",
        )
        private val GENRE_BY_LABEL = GENRES.associate { it.second.lowercase() to it.first }
        private val GENRE_ALIASES = mapOf(
            "akční" to "action", "dobrodružný" to "adventure", "animovaný" to "animation",
            "životopisný" to "biography", "dokumentární" to "documentary", "horor" to "horror",
            "rodinný" to "family", "historický" to "history", "hudební" to "music",
            "romantický" to "romance", "thriller" to "thriller", "válečný" to "war",
            "pohádka" to "fairytales",
        )
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
        val VARS = Regex("""(?m)^\s*(rn|langs|res\d+|sub\d+)\s*:\s*"([^"]*)"""")
    }
}
