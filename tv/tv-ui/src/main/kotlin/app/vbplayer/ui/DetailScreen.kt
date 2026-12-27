package app.vbplayer.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.vbplayer.contract.Capability
import app.vbplayer.contract.ErrorCode
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.Progress
import app.vbplayer.contract.StartAt
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.TitleDetail
import app.vbplayer.contract.TitleId
import app.vbplayer.contract.TitleKind
import app.vbplayer.contract.TvBackend
import kotlinx.coroutines.launch

/** Jeden otevřený detail. Přežije přehrávač i podobný titul otevřený nad ním, aby Zpět vrátil na stejné místo. */
@Stable
internal class DetailMemory(opened: TitleCard) {
    val id: TitleId = opened.episode?.seriesId ?: opened.id
    /** Než dorazí detail, ukáže se to, co už víme z karty. */
    val preview: TitleCard = if (opened.kind == TitleKind.EPISODE) opened.copy(id = id, kind = TitleKind.SERIES, episode = null, durationMs = null, synopsis = null, progress = Progress.None) else opened
    var detail by mutableStateOf<TitleDetail?>(null)
    var similar by mutableStateOf<List<TitleCard>>(emptyList())
    var season by mutableIntStateOf(0)
    /** Díl nebo podobný titul, na kterém výběr stál. null = hlavní tlačítko. */
    var spot by mutableStateOf<TitleId?>(null)
    val similarRow = LazyListState()
    val list = LazyListState()
    /** Hlavní tlačítko. Bere výběr, když není znám lepší. */
    val main = FocusRequester()
}

/** Co udělá hlavní tlačítko, řečeno předem: „Pokračovat 2. sérii, 4. díl“. */
internal fun playLabel(t: TitleCard?): String {
    if (t == null) return "Teď nejde přehrát"
    val verb = if (t.progress is Progress.Partial) "Pokračovat" else "Přehrát"
    return t.episode?.let { "$verb ${it.season}. sérii, ${it.number}. díl" } ?: verb
}

internal fun episodeTitle(t: TitleCard): String = t.episode.let { e -> listOfNotNull(e?.let { "${it.number}." }, e?.name?.takeIf { it.isNotBlank() } ?: "díl").joinToString(" ") }

private fun watched(t: TitleCard): String? = when (val p = t.progress) {
    Progress.None -> null
    Progress.Finished -> "zhlédnuto"
    is Progress.Partial -> remaining(p)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DetailScreen(m: DetailMemory, backend: TvBackend, onPlay: (TitleCard, StartAt) -> Unit, onOpen: (TitleCard) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<ErrorCode?>(null) }
    val library by remember { backend.library.library() }.collectAsState(null)
    val main = m.main
    val spot = remember { FocusRequester() }
    // Systém může po zmizení předchozí obrazovky vybrat první tlačítko dřív než my a m.spot přepsat.
    val landing = remember { m.spot }

    suspend fun load(newSeason: Boolean = false) {
        error = null
        when (val o = backend.catalog.detail(m.id)) {
            is Outcome.Failed -> if (m.detail == null) error = o.error.code
            is Outcome.Ok -> {
                val first = m.detail == null
                m.detail = o.value
                if (first || newSeason) m.season = o.value.seasons.indexOfFirst { it.number == o.value.primaryPlay?.episode?.season }.coerceAtLeast(0)
            }
        }
    }
    // I po návratu z přehrávače, aby seděl postup a díl na řadě.
    // Kdo pouštěl hlavním tlačítkem, vrátí se i na sérii dílu, který je teď na řadě.
    LaunchedEffect(Unit) { load(newSeason = landing == null) }
    LaunchedEffect(m.detail != null) {
        if (m.detail != null && m.similar.isEmpty() && Capability.SIMILAR_TITLES in backend.contract.capabilities)
            (backend.catalog.similar(m.id) as? Outcome.Ok)?.let { m.similar = StandIns.shared.clean(it.value) }
    }
    LaunchedEffect(error) {
        if (error != null) return@LaunchedEffect
        if (landing == null || !spot.requestWhenReady()) main.requestWhenReady()
    }

    val d = m.detail
    val card = remember(d) { StandIns.shared.clean(listOf(d?.card ?: m.preview)).single() }
    var zone by remember { mutableStateOf(if (landing == null) Zone.HEAD else Zone.ROWS) }
    val art by animateFloatAsState(if (zone == Zone.HEAD) 1f else .25f, tween(200), label = "art")
    Box(Modifier.graphicsLayer { alpha = art }) { Backdrop(card.art.backdrop ?: card.art.still) }
    error?.let { BackButton(onBack); ErrorState(it) { scope.launch { load() } }; return }

    val pinLeft = with(LocalDensity.current) { remember { pinned(Vb.left.toPx()) } }
    val vertical = with(LocalDensity.current) { remember { ZoneScroll(56.dp.toPx(), 114.dp.toPx(), 130.dp.toPx()) { zone } } }
    val headGap = with(LocalDensity.current) { 53.dp.roundToPx() }
    /** Díl nebo podobný titul pod výběrem, popisuje ho pruh dole. */
    var focused by remember { mutableStateOf<TitleCard?>(null) }
    val seasons = d?.seasons.orEmpty()
    val season = seasons.getOrNull(m.season) ?: seasons.firstOrNull()
    val episodes = season?.episodes.orEmpty()
    // Kam vede cesta dolů: díl, ze kterého se divák vrátil, jinak díl na řadě.
    val start = remember(season?.number, d?.primaryPlay?.id) { episodes.indexOfFirst { it.id == landing }.takeIf { it >= 0 } ?: episodes.indexOfFirst { it.id == d?.primaryPlay?.id }.coerceAtLeast(0) }
    fun toEpisodes(e: KeyEvent): Boolean {
        if (e.key != Key.DirectionDown || e.type != KeyEventType.KeyDown || episodes.isEmpty()) return false
        if (e.nativeKeyEvent.repeatCount == 0) scope.launch {
            val row = FIRST_ROW + start / COLUMNS
            // Díl z prvních dvou řádků: nahoře zůstane výběr série a pod ním jsou vidět oba řádky.
            if (row <= FIRST_ROW + 1) m.list.animateScrollToItem(FIRST_ROW - 1, -headGap) else if (m.list.layoutInfo.visibleItemsInfo.none { it.index == row }) m.list.scrollToItem(row, -2 * headGap)
            spot.requestWhenReady()
        }
        return true
    }
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalBringIntoViewSpec provides vertical) {
        LazyColumn(Modifier.fillMaxSize(), m.list, PaddingValues(bottom = 270.dp)) {
            item("head") {
                Column(Modifier.onFocusChanged { if (it.hasFocus) { zone = Zone.HEAD; m.spot = null; focused = null } }.then(if (seasons.size == 1) Modifier.onPreviewKeyEvent(::toEpisodes) else Modifier).padding(start = Vb.left, top = 48.dp).width(800.dp).heightIn(min = 262.dp)) {
                    Line(card.title, if (card.title.length > 30) Vb.t28 else Vb.t40, maxLines = 2)
                    Facts(card, card.genres.take(3).joinToString(", ").ifEmpty { null })
                    card.synopsis?.let { Line(it, Vb.t16, Modifier.width(560.dp), maxLines = 3) }
                    val play = d?.primaryPlay
                    val lib = (library as? Outcome.Ok)?.value
                    val inHistory = lib?.let { l -> (l.inProgress + l.finished).any { it.id == m.id || it.episode?.seriesId == m.id } } == true
                    val wanted = lib?.watchlist?.any { it.id == m.id }
                    var sure by remember { mutableStateOf(false) }
                    Row(Modifier.padding(top = 20.dp).focusRestorer(main), Arrangement.spacedBy(12.dp)) {
                        Pill(if (d == null) "Načítám…" else playLabel(play), Modifier.focusRequester(main)) { play?.let { onPlay(it, StartAt.RESUME) } }
                        if (play?.progress is Progress.Partial) Pill("Od začátku") { onPlay(play, StartAt.BEGINNING) }
                        if (wanted != null && Capability.WATCHLIST in backend.contract.capabilities) Pill(if (wanted) "✓ Chci vidět" else "Chci vidět") { scope.launch { backend.library.setWatchlisted(m.id, !wanted) } }
                        // Smazat jde jen druhým stiskem, vrátit se to nedá.
                        if (inHistory) Pill(if (sure) "Opravdu odebrat?" else "Odebrat z historie", Modifier.onFocusChanged { if (!it.hasFocus) sure = false }) {
                            if (!sure) sure = true else { main.requestFocus(); scope.launch { backend.library.removeFromHistory(m.id); load(newSeason = true) } }
                        }
                    }
                    play?.let(::watched)?.let { Line(it.replaceFirstChar(Char::titlecase), Vb.t14, Modifier.padding(top = 12.dp)) }
                }
            }
            if (seasons.isNotEmpty()) item("seasons") {
                val selected = remember { FocusRequester() }
                if (seasons.size == 1) Line("Díly", Vb.t20, Modifier.padding(start = Vb.left, top = 3.dp, bottom = 14.dp))
                else CompositionLocalProvider(LocalBringIntoViewSpec provides pinLeft) {
                    val row = remember { LazyListState(m.season) }
                    LaunchedEffect(m.season) { if (row.layoutInfo.visibleItemsInfo.let { v -> v.isNotEmpty() && v.none { it.index == m.season } }) row.scrollToItem(m.season) }
                    Sideways(row) { LazyRow(Modifier.fillMaxWidth().onFocusChanged { if (it.hasFocus) { zone = Zone.SEASONS; focused = null } }.onPreviewKeyEvent(::toEpisodes).focusRestorer(selected), row, PaddingValues(start = Vb.left, end = Vb.edge, top = 3.dp, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(seasons.size, key = { seasons[it].number }) { i ->
                            // Ovladačem se série přepne už fokusem, díly jsou v paměti. Myš na ni musí kliknout, jinak by ji přepnula cestou.
                            Pill("${seasons[i].number}. série", (if (i == m.season) Modifier.focusRequester(selected) else Modifier).onFocusChanged { if (it.hasFocus && Pointer.keys) { m.season = i; m.spot = null } }, selected = i == m.season) { m.season = i; m.spot = null }
                        }
                    } }
                }
            }
            // Řádky se skládají, až když jsou vidět: dlouhé seriály mají v sérii i stovky dílů.
            items(rowsOf(episodes.size), key = { "${season?.number}/$it" }) { row ->
                Row(Modifier.padding(start = Vb.left, bottom = 14.dp), Arrangement.spacedBy(16.dp)) {
                    for (i in row * COLUMNS until minOf(episodes.size, (row + 1) * COLUMNS)) {
                        val e = episodes[i]
                        Card(e, wide = true, if (i == start && m.similar.none { it.id == landing }) Modifier.focusRequester(spot) else Modifier, { zone = Zone.ROWS; focused = e; m.spot = e.id }, label = episodeTitle(e), width = 188.dp) { onPlay(e, StartAt.RESUME) }
                    }
                }
            }
            if (m.similar.isNotEmpty()) item("similar") {
                Line(if (card.kind == TitleKind.SERIES) "Podobné seriály" else "Podobné filmy", Vb.t20, Modifier.padding(start = Vb.left, top = 14.dp, bottom = 11.dp))
                CompositionLocalProvider(LocalBringIntoViewSpec provides pinLeft) {
                    Sideways(m.similarRow) { LazyRow(Modifier.fillMaxWidth().focusRestorer(), m.similarRow, PaddingValues(start = Vb.left, end = Vb.edge, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        items(m.similar, key = { it.id.raw }) { t ->
                            Card(t, wide = false, if (t.id == landing) Modifier.focusRequester(spot) else Modifier, { zone = Zone.ROWS; focused = t; m.spot = t.id }) { onOpen(t) }
                        }
                    } }
                }
            }
        }
        }
        BackButton(onBack)
        Selected(card.synopsis) { focused }
    }
}

/** Čte výběr až tady, aby se s každým krokem nepřekreslovala celá obrazovka. */
@Composable
private fun BoxScope.Selected(aboutSeries: String?, title: () -> TitleCard?) {
    val t = title() ?: return
    val strip = Modifier.align(Alignment.BottomStart).padding(start = Vb.left, end = Vb.edge)
    if (t.kind != TitleKind.EPISODE) About(t, strip)
    else Strip(strip, 118.dp) {
        Line(episodeTitle(t), Vb.t20)
        Line(listOfNotNull(t.durationMs?.let(::length), watched(t)).joinToString("  ·  "), Vb.t16.copy(color = Vb.ink), Modifier.padding(top = 2.dp, bottom = 2.dp))
        // Bez vlastního popisu dílu posílá zdroj popis seriálu, ten už je nahoře.
        t.synopsis?.takeIf { it != aboutSeries }?.let { Line(it, Vb.t14, maxLines = 2) }
    }
}

private const val COLUMNS = 4
/** Před díly je hlavička a výběr série. */
private const val FIRST_ROW = 2

internal fun rowsOf(episodes: Int): Int = (episodes + COLUMNS - 1) / COLUMNS

private enum class Zone { HEAD, SEASONS, ROWS }

/** Hlavička je vidět vždy celá, výběr série se drží nahoře a mezi řádky se jede jen o tolik, kolik je potřeba. */
@OptIn(ExperimentalFoundationApi::class)
private class ZoneScroll(private val top: Float, lead: Float, trail: Float, private val zone: () -> Zone) : KeysOnly() {
    private val rows = Within(lead, trail)
    override fun distance(offset: Float, size: Float, container: Float): Float = when (zone()) {
        Zone.HEAD -> -container
        Zone.SEASONS -> offset - top
        Zone.ROWS -> rows.distance(offset, size, container)
    }
}

/** Viditelná cesta ven, na dosah doleva odkudkoli. Dělá totéž co Zpět na ovladači. */
@Composable
internal fun BackButton(onClick: () -> Unit) {
    var on by remember { mutableStateOf(false) }
    val color = if (on) Vb.onInk else Vb.ink
    Column(
        Modifier.padding(start = 44.dp, top = 48.dp).size(50.dp).onFocusChanged { on = it.isFocused }
            .background(if (on) Vb.ink else Vb.surface2, RoundedCornerShape(12.dp))
            .press(onClick = onClick),
        Arrangement.Center, Alignment.CenterHorizontally,
    ) {
        Image(BACK, null, Modifier.size(20.dp), colorFilter = ColorFilter.tint(color))
        Line("Zpět", Vb.t14.copy(color = color, fontWeight = FontWeight.SemiBold))
    }
}

/** Hodnocení a údaje pod názvem. */
@Composable
internal fun Facts(t: TitleCard, extra: String?) = Row(Modifier.padding(top = 8.dp, bottom = 8.dp), Arrangement.spacedBy(14.dp)) { FactsLine(t, extra) }

@Composable
internal fun FactsLine(t: TitleCard, extra: String?) {
    t.rating?.let { Line("%.1f".format(it).replace('.', ','), Vb.t16.copy(color = if (it >= 7) Vb.good else Vb.mid, fontWeight = FontWeight.Bold)) }
    Line(listOfNotNull(facts(t), extra).joinToString("  ·  "), Vb.t16.copy(color = Vb.ink))
}
