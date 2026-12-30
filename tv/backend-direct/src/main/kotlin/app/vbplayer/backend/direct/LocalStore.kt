package app.vbplayer.backend.direct

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Karta uložená celá, aby Můj seznam fungoval i bez sítě. */
@Serializable
internal data class StoredCard(
    val id: String,
    val kind: String,
    val title: String,
    val year: Int? = null,
    val synopsis: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val still: String? = null,
    val durationMs: Long? = null,
    val seasonCount: Int? = null,
    val genres: List<String> = emptyList(),
    val rating: Double? = null,
    val seriesId: String? = null,
    val season: Int = 0,
    val number: Int = 0,
    val episodeName: String? = null,
)

@Serializable
internal data class Watched(val card: StoredCard, val positionMs: Long, val durationMs: Long, val finished: Boolean, val at: Long)

/** Díl, který je na řadě po dokoukání předchozího. [pending] = další díl se nepodařilo zjistit, karta je zatím ten dokoukaný. */
@Serializable
internal data class UpNext(val card: StoredCard, val at: Long, val pending: Boolean = false)

/** Poslední známý díl seriálu. [fresh] = přibyl od chvíle, kdy se divák díval naposledy. [at] = kdy se to zjišťovalo. */
@Serializable
internal data class LastEpisode(val season: Int, val number: Int, val at: Long, val fresh: Boolean = false)

/** Soubor zálohy. Podle [vbplayer] se pozná, že jde o ni. */
@Serializable
internal data class Backup(val vbplayer: Int, val data: LocalState)

@Serializable
internal data class StoredPreferences(val maxQuality: String, val audioOrder: List<String>, val subtitlesWhenForeign: Boolean, val autoplayNext: Boolean)

@Serializable
internal data class LocalState(
    val watched: Map<String, Watched> = emptyMap(),
    /** Klíč je id seriálu. */
    val upNext: Map<String, UpNext> = emptyMap(),
    /** Od nejnovějšího. */
    val watchlist: List<StoredCard> = emptyList(),
    val preferences: StoredPreferences? = null,
    /** Klíč je id seriálu. */
    val episodes: Map<String, LastEpisode> = emptyMap(),
)

/**
 * Místní data v jednom souboru. Změna platí hned v paměti, zápis běží na pozadí a stihne vždy poslední stav.
 * Soubor se nahrazuje celý, takže vypnutí televize uprostřed zápisu nechá předchozí verzi.
 */
class LocalStore(private val file: File, scope: CoroutineScope, private val io: CoroutineDispatcher = Dispatchers.IO) {
    private val json = Json { ignoreUnknownKeys = true }
    private val initial = read()
    private val states = MutableStateFlow(initial)
    private val writing = Mutex()
    internal val state: StateFlow<LocalState> = states.asStateFlow()

    init {
        // Porovnání, ne drop(1): změna mohla přijít dřív, než se sběr rozběhl.
        scope.launch { states.collect { if (it !== initial) write() } }
    }

    internal fun update(change: (LocalState) -> LocalState) = states.update(change)

    /** Zapíše poslední stav a počká na to. */
    suspend fun write() = withContext(io) {
        writing.withLock {
            val tmp = File(file.path + ".tmp")
            // Plný disk aplikaci neshodí, další změna to zkusí znovu.
            val result = runCatching {
                file.parentFile?.mkdirs()
                FileOutputStream(tmp).use { it.write(json.encodeToString(LocalState.serializer(), states.value).toByteArray()); it.fd.sync() }
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            }
            if (result.isFailure) tmp.delete()
        }
    }

    private fun read(): LocalState {
        if (!file.exists()) return LocalState()
        return runCatching { json.decodeFromString(LocalState.serializer(), file.readText()) }.getOrElse {
            file.renameTo(File(file.path + ".bad")) // poškozený soubor nesmí bránit startu
            LocalState()
        }
    }
}
