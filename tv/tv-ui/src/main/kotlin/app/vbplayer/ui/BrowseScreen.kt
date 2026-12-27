package app.vbplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.vbplayer.contract.BrowseFilter
import app.vbplayer.contract.BrowseQuery
import app.vbplayer.contract.BrowseSort
import app.vbplayer.contract.Capability
import app.vbplayer.contract.Cursor
import app.vbplayer.contract.ErrorCode
import app.vbplayer.contract.Genre
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.TitleId
import app.vbplayer.contract.TitleKind
import app.vbplayer.contract.TvBackend
import java.util.Calendar
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Načtený seznam, jeho filtr a místo v něm. Přežije detail i přehrávač. */
@Stable
internal class BrowseMemory(val kind: TitleKind) {
    var query by mutableStateOf(BrowseQuery(kind))
        private set
    /** Pro který dotaz jsou [items]. null = ještě se nenačetlo. */
    var loaded by mutableStateOf<BrowseQuery?>(null)
    var items by mutableStateOf<List<TitleCard>>(emptyList())
    var next by mutableStateOf<Cursor?>(null)
    var error by mutableStateOf<ErrorCode?>(null)
    /** Zdroj neodpověděl, tohle je uložený seznam. */
    var stale by mutableStateOf(false)
    var genres by mutableStateOf<List<Genre>>(emptyList())
    var last: TitleId? = null
    val grid = LazyGridState()

    /** Filtr a řazení se kombinují: změna jednoho nechá druhé být. */
    fun sortBy(sort: BrowseSort) = ask(query.copy(sort = sort))

    fun filterBy(filter: BrowseFilter, canSort: Boolean) = ask(query.copy(filter = filter, sort = when {
        // Pod jedním písmenem čeká divák abecedu, v jednom roce nemá řazení podle roku smysl.
        filter is BrowseFilter.Letter && canSort -> BrowseSort.ByTitle
        query.sort == BrowseSort.ByYear -> BrowseSort.RecentlyAdded
        else -> query.sort
    }))

    private fun ask(q: BrowseQuery) {
        if (q == query) return
        query = q; loaded = null; items = emptyList(); next = null; error = null; last = null
    }
}

/** Co zdroj neumí, to se nenabízí. */
internal enum class Facet(val needs: Capability, val title: String, val idle: String, val columns: Int) {
    GENRE(Capability.BROWSE_BY_GENRE, "Žánr", "Žánr", 3),
    LETTER(Capability.BROWSE_BY_LETTER, "Podle abecedy", "A–Z", 6),
    YEAR(Capability.BROWSE_BY_YEAR, "Rok", "Rok", 4),
}

private val SORTS = listOf(BrowseSort.RecentlyAdded to "Nově přidané", BrowseSort.TopRated to "Nejlépe hodnocené", BrowseSort.ByTitle to "Podle názvu")

/** Popisek filtru řekne, co je zrovna vybrané. */
internal fun facetLabel(facet: Facet, m: BrowseMemory): String = when (val f = m.query.filter) {
    is BrowseFilter.InGenre -> m.genres.find { it.id == f.id }?.label.takeIf { facet == Facet.GENRE }
    is BrowseFilter.Letter -> "Písmeno ${f.letter}".takeIf { facet == Facet.LETTER }
    is BrowseFilter.Year -> "Rok ${f.year}".takeIf { facet == Facet.YEAR }
    BrowseFilter.All -> "Podle roku".takeIf { facet == Facet.YEAR && m.query.sort == BrowseSort.ByYear }
} ?: facet.idle

internal class Option(val label: String, val selected: Boolean, val pick: () -> Unit)

private fun optionsOf(facet: Facet, m: BrowseMemory, canSort: Boolean): List<Option> {
    val now = m.query.filter
    fun filter(label: String, f: BrowseFilter) = Option(label, now == f) { m.filterBy(f, canSort) }
    return when (facet) {
        Facet.GENRE -> m.genres.map { filter(it.label, BrowseFilter.InGenre(it.id)) }
        Facet.LETTER -> (('A'..'Z') + '#').map { filter("$it", BrowseFilter.Letter(it)) }
        Facet.YEAR -> Calendar.getInstance().get(Calendar.YEAR).let { y -> (y downTo y - 23).map { filter("$it", BrowseFilter.Year(it)) } }
    } + listOfNotNull(
        Option("Od nejnovějších", now == BrowseFilter.All && m.query.sort == BrowseSort.ByYear) { m.filterBy(BrowseFilter.All, canSort); m.sortBy(BrowseSort.ByYear) }.takeIf { facet == Facet.YEAR && canSort },
        // Zvýrazněné není: bez filtru má výběr stát na začátku nabídky, ne na jejím konci.
        Option("Všechny", false) { m.filterBy(BrowseFilter.All, canSort) },
    )
}

/** Vybraný prvek zůstane mezi okraji. Posouvá se jen o tolik, kolik je potřeba. */
@OptIn(ExperimentalFoundationApi::class)
internal class Within(private val lead: Float, private val trail: Float) : KeysOnly() {
    override fun distance(offset: Float, size: Float, container: Float): Float = when {
        offset < lead -> offset - lead
        offset + size > container - trail -> minOf(offset + size - container + trail, offset - lead)
        else -> 0f
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BrowseScreen(m: BrowseMemory, backend: TvBackend, onOpen: (TitleCard) -> Unit) {
    val scope = rememberCoroutineScope()
    val caps = backend.contract.capabilities
    val canSort = Capability.BROWSE_SORT in caps
    val facets = remember(caps) { Facet.entries.filter { it.needs in caps } }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(m.loaded != m.query) }
    var loadingMore by remember { mutableStateOf(false) }
    var genresFailed by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf<Facet?>(null) }
    /** Výběr se bere jen po otevření obrazovky a po novém pokusu. Filtr ani další stránka ho nesmí vzít z místa, kde divák je. */
    var grab by remember { mutableStateOf(true) }
    val landing = remember { FocusRequester() }
    val chips = remember { FocusRequester() }
    val facetFocus = remember { Facet.entries.associateWith { FocusRequester() } }
    /** Pořadí vybraného plakátu, -1 = výběr je jinde. */
    var at by remember { mutableIntStateOf(-1) }
    val deep by remember { derivedStateOf { at >= 12 } }

    suspend fun fetch(after: Cursor?) {
        val q = m.query
        when (val o = backend.catalog.browse(q, after)) {
            is Outcome.Ok -> {
                m.items = (if (after == null) o.value.items else m.items + o.value.items).distinctBy { it.id.raw }
                m.next = o.value.next; m.error = null; m.stale = o.stale; m.loaded = q
            }
            is Outcome.Failed -> m.error = o.error.code
        }
    }
    suspend fun loadGenres() {
        genresFailed = false
        when (val o = backend.catalog.genres(m.kind)) { is Outcome.Ok -> m.genres = o.value; is Outcome.Failed -> genresFailed = true }
    }

    LaunchedEffect(Unit) { if (Facet.GENRE in facets && m.genres.isEmpty()) loadGenres() }
    LaunchedEffect(m.query, attempt) {
        if (m.loaded != m.query) { loading = true; fetch(null) }
        loading = false
    }
    LaunchedEffect(m.query, m.next, attempt) {
        val after = m.next ?: return@LaunchedEffect
        snapshotFlow { m.grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.first { it >= m.items.size - 12 }
        try { loadingMore = true; fetch(after) } finally { loadingMore = false }
    }
    LaunchedEffect(grab, loading) {
        if (!grab || loading) return@LaunchedEffect
        if (m.items.isNotEmpty() || m.error != null) landing.requestWhenReady() else if (canSort || facets.isNotEmpty()) chips.requestWhenReady()
        grab = false
    }
    // Z hloubky seznamu vede první Zpět na filtry, druhé na lištu.
    BackHandler(enabled = deep && (canSort || facets.isNotEmpty())) { scope.launch { m.grid.scrollToItem(0); chips.requestWhenReady() } }

    val start = remember(m.loaded) { m.items.indexOfFirst { it.id == m.last }.coerceAtLeast(0) }
    val shown = remember(m.items) { StandIns.shared.clean(m.items) }

    Box(Modifier.fillMaxSize()) {
        PosterGrid(m.grid, onLeave = { at = -1 }) {
            item("head", { GridItemSpan(maxLineSpan) }) {
                Column {
                    Row(Modifier, Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
                        Line(if (m.kind == TitleKind.MOVIE) "Filmy" else "Seriály", Vb.t28)
                        if (m.stale) Line(STALE, Vb.t14)
                    }
                    if (canSort || facets.isNotEmpty()) Row(Modifier.padding(top = 16.dp).onFocusChanged { if (it.hasFocus) at = -1 }.focusRequester(chips).focusRestorer().focusGroup(), Arrangement.spacedBy(8.dp)) {
                        if (canSort) SORTS.forEach { (sort, label) -> Pill(label, selected = m.query.sort == sort) { m.sortBy(sort) } }
                        facets.forEach { f ->
                            val label = facetLabel(f, m)
                            Pill(label, Modifier.focusRequester(facetFocus.getValue(f)), selected = label != f.idle) {
                                panel = f
                                if (f == Facet.GENRE && m.genres.isEmpty()) scope.launch { loadGenres() }
                            }
                        }
                    }
                }
            }
            val error = m.error
            if (shown.isEmpty()) item("state", { GridItemSpan(maxLineSpan) }) {
                if (error != null) Column(Modifier.padding(top = 24.dp)) {
                    val (title, hint) = messageFor(error)
                    Line(title, Vb.t20)
                    Line(hint, Vb.t16, Modifier.padding(top = 6.dp, bottom = 18.dp), maxLines = 2)
                    Pill(if (loading) "Načítám…" else "Zkusit znovu", Modifier.focusRequester(landing)) { if (!loading) { loading = true; grab = true; attempt++ } }
                } else if (loading || m.loaded != m.query) Skeletons() else Line(if (m.query.filter == BrowseFilter.All) "Tady zatím nic není." else "Tady zatím nic není. Zkuste jiný filtr.", Vb.t16, Modifier.padding(top = 24.dp))
            }
            itemsIndexed(shown, key = { _, t -> t.id.raw }) { i, t ->
                Card(t, wide = false, if (i == start) Modifier.focusRequester(landing) else Modifier, { at = i; m.last = t.id }) { onOpen(t) }
            }
            if (shown.isNotEmpty() && (loadingMore || error != null)) item("more", { GridItemSpan(maxLineSpan) }) {
                Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    if (loadingMore) Spinner(Modifier.size(28.dp)) else Pill("Další se nenačetly. Zkusit znovu") { attempt++ }
                }
            }
        }
        About(Modifier.align(Alignment.BottomStart).padding(start = Vb.left, end = Vb.edge)) { shown.getOrNull(at) }
        panel?.let { f ->
            PickPanel(f.title, if (f == Facet.GENRE && genresFailed) "Žánry se nenačetly." else null, optionsOf(f, m, canSort), f.columns) {
                facetFocus.getValue(f).requestFocus(); panel = null
            }
        }
    }
}

/** Mřížka plakátů pod nadpisem. Vybraný plakát zůstane mezi nadpisem a pruhem s popisem. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PosterGrid(state: LazyGridState, onLeave: () -> Unit, content: LazyGridScope.() -> Unit) {
    val margins = with(LocalDensity.current) { remember { Within(76.dp.toPx(), 112.dp.toPx()) } }
    CompositionLocalProvider(LocalBringIntoViewSpec provides margins) {
        LazyVerticalGrid(
            GridCells.Fixed(6), Modifier.fillMaxSize().onFocusChanged { if (!it.hasFocus) onLeave() }, state,
            PaddingValues(start = Vb.left, end = Vb.edge, top = Vb.top, bottom = 120.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
        )
    }
}

/** Místo plakátů, než se načtou. */
@Composable
internal fun Skeletons(modifier: Modifier = Modifier, width: Dp = 120.dp, height: Dp = 180.dp) = Row(modifier, Arrangement.spacedBy(16.dp)) {
    repeat(6) { Box(Modifier.size(width, height).background(Vb.surface1, RoundedCornerShape(8.dp))) }
}

/** Čte výběr až tady, aby se s každým krokem nepřekreslovala celá obrazovka. */
@Composable
internal fun BoxScope.About(modifier: Modifier, selected: () -> TitleCard?) { selected()?.let { About(it, modifier) } }

/** Pruh dole: co je vybraný plakát zač. Díky němu nemusí být pod každým plakátem popisek. */
@Composable
internal fun BoxScope.About(t: TitleCard, modifier: Modifier) = Strip(modifier) {
    Line(t.title, Vb.t20)
    Row(Modifier.padding(top = 2.dp, bottom = 2.dp), Arrangement.spacedBy(14.dp)) { FactsLine(t, t.genres.take(2).joinToString(", ").ifEmpty { null }) }
    t.synopsis?.let { Line(it, Vb.t14, maxLines = 1) }
}

@Composable
internal fun BoxScope.Strip(modifier: Modifier, height: Dp = 96.dp, content: @Composable ColumnScope.() -> Unit) {
    // Průhledný je jen úzký okraj, zbytek je plný: co je pod ním, televize vůbec nekreslí.
    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height + 10.dp)) {
        Box(Modifier.fillMaxWidth().height(14.dp).background(Brush.verticalGradient(listOf(Vb.bg.copy(alpha = 0f), Vb.bg))))
        Box(Modifier.fillMaxSize().background(Vb.bg))
    }
    Column(modifier.height(height), content = content)
}

/** Nabídka vpravo. Film nebo seznam je vedle ní dál vidět, Zpět ji zavře beze změny. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BoxScope.PickPanel(title: String, note: String?, options: List<Option>, columns: Int, onDone: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    val onClose = { leaving = true; onDone() }
    val start = options.indexOfFirst { it.selected }.coerceAtLeast(0)
    val focus = remember { FocusRequester() }
    val grid = rememberLazyGridState(start)
    BackHandler(onBack = onClose)
    Box(Modifier.matchParentSize().tap(onClose))
    val margins = with(LocalDensity.current) { remember { Within(8.dp.toPx(), 27.dp.toPx()) } }
    // Žánry mohou dorazit až po otevření.
    LaunchedEffect(options.size) { focus.requestWhenReady() }
    Column(
        Modifier.align(Alignment.CenterEnd).width(480.dp).fillMaxHeight().background(Vb.bg.copy(alpha = .96f))
            .modal { leaving }.padding(start = 24.dp, end = Vb.edge, top = Vb.top),
    ) {
        Line(title, Vb.t28, Modifier.padding(bottom = 14.dp))
        note?.let { Line(it, Vb.t16, Modifier.padding(bottom = 10.dp)) }
        CompositionLocalProvider(LocalBringIntoViewSpec provides margins) { LazyVerticalGrid(GridCells.Fixed(columns), Modifier.fillMaxSize(), grid, PaddingValues(top = 4.dp, bottom = Vb.top), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(options, span = { i, _ -> GridItemSpan(if (i >= options.size - 2 && options[i].label.length > 6 && columns > 3 || i == options.lastIndex) maxLineSpan else 1) }) { i, o ->
                Cell(o.label, o.selected, Modifier.fillMaxWidth().then(if (i == start) Modifier.focusRequester(focus) else Modifier)) { onClose(); o.pick() }
            }
        } }
    }
}

/** Políčko nabídky i klávesa hledání. */
@Composable
internal fun Cell(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var on by remember { mutableStateOf(false) }
    Box(
        modifier.height(44.dp).onFocusChanged { on = it.isFocused }
            .background(if (on) Vb.ink else Vb.surface2, RoundedCornerShape(8.dp))
            .border(2.dp, if (selected && !on) Vb.ink2 else Color.Transparent, RoundedCornerShape(8.dp))
            .press(onClick = onClick).padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) { Line(label, Vb.t16.copy(color = if (on) Vb.onInk else Vb.ink, fontWeight = FontWeight.SemiBold)) }
}
