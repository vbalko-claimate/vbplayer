package app.vbplayer.ui

import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import app.vbplayer.contract.Quality
import app.vbplayer.contract.languageName

/** Co přechází z titulu na titul, dokud se aplikace neukončí. */
internal class PlayerMemory {
    /** Titulky, které si divák vybral naposledy. Platí pro další díl i další film. */
    var wish by mutableStateOf<SubtitleWish?>(null)
    /** Rychlost platí pro další díl, u jiného titulu se vrátí na 1. */
    var speed by mutableFloatStateOf(1f)
    /** Kdy přehrávání zastavit, podle [android.os.SystemClock.elapsedRealtime]. Platí i pro další tituly. */
    var sleepAt by mutableStateOf<Long?>(null)
    /** Zastavit, až tenhle díl nebo film skončí. */
    var sleepAfter by mutableStateOf(false)
    /** Kvalita, na kterou divák přešel kvůli sekání. Platí i pro další díl, jinak by se sekal znovu. */
    var ceiling: Quality? = null
    /** Kolik dílů za sebou se pustilo samo, aniž divák na cokoli sáhl. */
    var autoRuns by mutableIntStateOf(0)

    /** Divák si pustil jiný titul. */
    fun fresh(now: Long) { speed = 1f; ceiling = null; autoRuns = 0; sleepAfter = false; if (sleepAt?.let { it <= now } == true) sleepAt = null }
}

/** language i label null = titulky vypnuté. */
internal data class SubtitleWish(val language: String?, val label: String?) { companion object { val OFF = SubtitleWish(null, null) } }

/** Jedna stopa titulků nebo zvuku, ať je v souboru, nebo přiložená zvlášť. */
internal data class TrackChoice(val id: String?, val language: String?, val label: String, val override: TrackSelectionOverride? = null)

@OptIn(UnstableApi::class)
internal fun choicesOf(tracks: Tracks, type: Int): List<TrackChoice> = named(
    tracks.groups.filter { it.type == type }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { i ->
            val f = group.getTrackFormat(i)
            TrackChoice(f.id, f.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }, f.label.orEmpty(), TrackSelectionOverride(group.mediaTrackGroup, i))
        }
    },
)

/** Název od zdroje, jinak jazyk česky. Stejné názvy dostanou číslo, aby se daly rozeznat. */
internal fun named(tracks: List<TrackChoice>): List<TrackChoice> {
    val names = tracks.map { it.label.ifBlank { it.language?.let(::languageName) ?: "Neznámý jazyk" } }
    val seen = mutableMapOf<String, Int>()
    return tracks.mapIndexed { i, t ->
        val n = seen.merge(names[i], 1, Int::plus)
        t.copy(label = if (names.count { it == names[i] } > 1) "${names[i]} $n" else names[i])
    }
}

/** Volba diváka má přednost před návrhem backendu. Když film jeho jazyk nemá, titulky se samy nezapnou v jiném. */
internal fun pickSubtitle(choices: List<TrackChoice>, wish: SubtitleWish?, suggestedId: String?): TrackChoice? = when {
    wish == SubtitleWish.OFF -> null
    wish != null -> choices.firstOrNull { it.language == wish.language && it.label == wish.label }
        ?: choices.firstOrNull { wish.language != null && it.language == wish.language }
    // Přehrávač před id přiložených titulků přidává pořadí souboru, třeba „1:cs“.
    else -> suggestedId?.let { id -> choices.firstOrNull { it.id == id || it.id?.substringAfter(':') == id } }
}
