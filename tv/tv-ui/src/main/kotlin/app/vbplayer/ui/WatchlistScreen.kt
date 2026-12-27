package app.vbplayer.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.TitleId
import app.vbplayer.contract.TvBackend

/** Tituly označené k pozdějšímu zhlédnutí. Přežije otevřený detail i přehrávač. */
@Stable
internal class WatchlistMemory {
    val grid = LazyGridState()
    var last: TitleId? = null
}

/** Samostatná obrazovka pro „Chci vidět“, aby to nemusel divák hledat v řadách na Domů. */
@Composable
internal fun WatchlistScreen(m: WatchlistMemory, backend: TvBackend, onOpen: (TitleCard) -> Unit, onBrowse: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    val library by remember(attempt) { backend.library.library() }.collectAsState(null)
    val outcome = library
    val raw = (outcome as? Outcome.Ok)?.value?.watchlist.orEmpty()
    val shown = remember(raw) { StandIns.shared.clean(raw) }
    var focused by remember { mutableStateOf<TitleCard?>(null) }
    val landing = remember { FocusRequester() }
    val start = remember(shown) { shown.indexOfFirst { it.id == m.last }.coerceAtLeast(0) }

    // I prázdný seznam má kam dát výběr, jinak by zůstal v liště a ta by text zakryla.
    LaunchedEffect(outcome == null, shown.isEmpty()) {
        if (focused == null && outcome != null) landing.requestWhenReady()
    }

    Box(Modifier.fillMaxSize()) {
        PosterGrid(m.grid, onLeave = { focused = null }) {
            item("head", { GridItemSpan(maxLineSpan) }) {
                Column {
                    Line("Chci vidět", Vb.t28)
                    if (outcome is Outcome.Ok) {
                        val count = raw.size
                        val subtitle = when {
                            count == 0 -> "Tituly označené k pozdějšímu zhlédnutí se objeví tady."
                            count == 1 -> "1 titul označený k pozdějšímu zhlédnutí"
                            count in 2..4 -> "$count tituly označené k pozdějšímu zhlédnutí"
                            else -> "$count titulů označených k pozdějšímu zhlédnutí"
                        }
                        Line(subtitle, Vb.t14, Modifier.padding(top = 4.dp))
                    }
                }
            }
            when {
                outcome == null -> item("loading", { GridItemSpan(maxLineSpan) }) {
                    Skeletons(Modifier.padding(top = 8.dp))
                }
                outcome is Outcome.Failed -> item("error", { GridItemSpan(maxLineSpan) }) {
                    val (title, hint) = messageFor(outcome.error.code)
                    Column(Modifier.padding(top = 24.dp)) {
                        Line(title, Vb.t20)
                        Line(hint, Vb.t16, Modifier.padding(top = 6.dp, bottom = 18.dp), maxLines = 2)
                        Pill("Zkusit znovu", Modifier.focusRequester(landing)) { attempt++ }
                    }
                }
                shown.isEmpty() -> item("empty", { GridItemSpan(maxLineSpan) }) {
                    Column(Modifier.padding(top = 24.dp)) {
                        Line("Zatím tu nic není", Vb.t20)
                        Line("V detailu titulu zvolte „Chci vidět“ a objeví se tady.", Vb.t16, Modifier.padding(top = 8.dp, bottom = 18.dp), maxLines = 2)
                        Pill("Procházet filmy", Modifier.focusRequester(landing), onClick = onBrowse)
                    }
                }
            }
            itemsIndexed(shown, key = { _, t -> t.id.raw }) { i, t ->
                Card(t, wide = false, if (i == start) Modifier.focusRequester(landing) else Modifier, { focused = t; m.last = t.id }) { onOpen(t) }
            }
        }
        About(Modifier.align(Alignment.BottomStart).padding(start = Vb.left, end = Vb.edge)) { focused }
    }
}
