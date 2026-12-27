package app.vbplayer.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.vbplayer.contract.Progress
import app.vbplayer.contract.SelectAction
import app.vbplayer.contract.Shelf
import app.vbplayer.contract.ShelfContent
import app.vbplayer.contract.ShelfLayout
import app.vbplayer.contract.TitleCard
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Kde divák byl. Přežije odchod do přehrávače, aby se vrátil na stejnou kartu. */
@Stable
internal class HomeMemory {
    val column = LazyListState()
    private val rows = HashMap<String, LazyListState>()
    fun row(shelf: String) = rows.getOrPut(shelf) { LazyListState() }
    var last: Spot? by mutableStateOf(null)
}

internal data class Spot(val shelf: String, val title: String)

/** Kam po návratu: stejná karta, stejný titul v jiné řadě, jinak první karta. */
internal fun landing(shelves: List<Shelf>, last: Spot?): Spot? {
    val ready = shelves.mapNotNull { s -> (s.content as? ShelfContent.Ready)?.let { s.id to it.items } }
    if (last != null) {
        ready.find { it.first == last.shelf }?.takeIf { (_, l) -> l.any { it.id.raw == last.title } }?.let { return last }
        ready.find { (_, l) -> l.any { it.id.raw == last.title } }?.let { return Spot(it.first, last.title) }
    }
    return (ready.find { it.first == last?.shelf } ?: ready.firstOrNull())?.let { Spot(it.first, it.second.first().id.raw) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeScreen(all: List<Shelf>, memory: HomeMemory, onRetry: (String) -> Unit, onPlay: (TitleCard) -> Unit, onDetail: (TitleCard) -> Unit) {
    val shown = remember(all) {
        StandIns.shared.clean(all.flatMap { (it.content as? ShelfContent.Ready)?.items.orEmpty() }) // nejdřív poznat, pak čistit
        all.filter { it.content != ShelfContent.Empty }.map { s -> (s.content as? ShelfContent.Ready)?.let { s.copy(content = it.copy(items = StandIns.shared.clean(it.items))) } ?: s }
    }
    val failed = shown.mapNotNull { it.content as? ShelfContent.Failed }
    if (shown.isNotEmpty() && failed.size == shown.size) return ErrorState(failed.first().error.code) { shown.forEach { onRetry(it.id) } }

    var focused by remember { mutableStateOf<TitleCard?>(null) }
    var target by remember { mutableStateOf<Spot?>(null) }
    var hint by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    val anyReady = shown.any { it.content is ShelfContent.Ready }

    val latest by rememberUpdatedState(shown)
    LaunchedEffect(anyReady) {
        if (!anyReady || focused != null) return@LaunchedEffect
        // Místní řady jsou připravené dřív než katalog. Chvíli se počká, ať výběr nezačne až pod první řadou.
        if (memory.last == null) withTimeoutOrNull(400) { snapshotFlow { latest.first().content }.first { it != ShelfContent.Loading } }
        val rows = latest
        val spot = landing(rows, memory.last) ?: return@LaunchedEffect
        target = spot
        val row = rows.indexOfFirst { it.id == spot.shelf }
        val card = (rows[row].content as ShelfContent.Ready).items.indexOfFirst { it.id.raw == spot.title }
        // Co je po návratu pořád vidět, to se nesmí pohnout.
        suspend fun LazyListState.show(i: Int) { if (layoutInfo.visibleItemsInfo.none { it.index == i }) scrollToItem(i) }
        memory.column.show(row)
        memory.row(spot.shelf).show(card)
        // Karta existuje až po rozvržení řady.
        repeat(10) {
            withFrameNanos { }
            try { if (focused == null) requester.requestFocus() } catch (_: IllegalStateException) { /* karta ještě není, další snímek */ }
        }
    }

    // Popis i obrázek se mění až po zastavení, aby při rychlém projíždění neblikaly.
    var hero by remember { mutableStateOf<TitleCard?>(null) }
    LaunchedEffect(focused) { if (hero != null) delay(140); hero = focused }
    Backdrop(hero?.art?.let { it.backdrop ?: it.still })
    hero?.let { Hero(it, hint, Modifier.padding(start = Vb.left, top = 36.dp).width(500.dp)) }
    val density = LocalDensity.current
    val pinTop = remember(density) { pinned(with(density) { 42.dp.toPx() }) }
    val pinLeft = remember(density) { pinned(with(density) { Vb.left.toPx() }) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides pinTop) {
        LazyColumn(
            Modifier.padding(top = 214.dp).fillMaxSize().clipToBounds(), memory.column,
            contentPadding = PaddingValues(bottom = 100.dp), verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            items(shown, key = { it.id }) { shelf ->
                Column {
                    Row(Modifier.padding(start = Vb.left, bottom = 11.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                        Line(shelf.title, Vb.t20)
                        if ((shelf.content as? ShelfContent.Ready)?.stale == true) Line(STALE, Vb.t14)
                    }
                    when (val c = shelf.content) {
                        ShelfContent.Loading -> Skeletons(Modifier.padding(start = Vb.left), shelf.layout.width, shelf.layout.height)
                        is ShelfContent.Failed -> Row(Modifier.padding(start = Vb.left), Arrangement.spacedBy(20.dp), Alignment.CenterVertically) {
                            Line(messageFor(c.error.code).first, Vb.t16)
                            Pill("Zkusit znovu") { onRetry(shelf.id) }
                        }
                        is ShelfContent.Ready -> CompositionLocalProvider(LocalBringIntoViewSpec provides pinLeft) {
                            Sideways(memory.row(shelf.id)) { LazyRow(
                                Modifier.fillMaxWidth().focusRestorer(), memory.row(shelf.id),
                                contentPadding = PaddingValues(start = Vb.left, end = Vb.edge, top = 6.dp, bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                items(c.items, key = { it.id.raw }) { t ->
                                    val spot = Spot(shelf.id, t.id.raw)
                                    val plays = shelf.onSelect == SelectAction.PLAY
                                    Card(
                                        t, shelf.layout == ShelfLayout.WIDE, if (spot == target) Modifier.focusRequester(requester) else Modifier,
                                        { focused = t; memory.last = spot; hint = plays }, onHold = { onDetail(t) },
                                    ) { if (plays) onPlay(t) else onDetail(t) }
                                }
                            } }
                        }
                        ShelfContent.Empty -> Unit
                    }
                }
            }
        }
    }
}

/** Vybraná karta stojí vždy na stejném místě obrazovky. */
@OptIn(ExperimentalFoundationApi::class)
internal fun pinned(at: Float) = object : KeysOnly() {
    override fun distance(offset: Float, size: Float, container: Float) = offset - at
}

private val ShelfLayout.width: Dp get() = if (this == ShelfLayout.POSTER) 120.dp else 224.dp
private val ShelfLayout.height: Dp get() = if (this == ShelfLayout.POSTER) 180.dp else 126.dp

/** Obrázek vybraného titulu vpravo nahoře. Doleva a dolů přechází do pozadí, aby text i řady zůstaly čitelné. */
@Composable
internal fun Backdrop(url: String?) = Box(Modifier.fillMaxSize()) {
    Crossfade(url, Modifier.align(Alignment.TopEnd).size(720.dp, 405.dp), tween(200), label = "backdrop") {
        if (it != null) AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
    Box(
        Modifier.align(Alignment.TopEnd).size(720.dp, 405.dp)
            .background(Brush.horizontalGradient(0f to Vb.bg, .35f to Vb.bg.copy(alpha = .85f), .55f to Vb.bg.copy(alpha = .55f), .9f to Color.Transparent))
            .background(Brush.verticalGradient(.35f to Color.Transparent, 1f to Vb.bg)),
    )
}

@Composable
private fun Hero(t: TitleCard, hint: Boolean, modifier: Modifier) = Column(modifier) {
    Line(t.title, if (t.title.length > 20) Vb.t28 else Vb.t40)
    val left = (t.progress as? Progress.Partial)?.let(::remaining)
    Facts(t, left ?: t.genres.take(2).joinToString(", ").ifEmpty { null })
    t.synopsis?.let { Line(it, Vb.t16, maxLines = if (hint || t.reason != null) 2 else 3) }
    t.reason?.let { Line(it, Vb.t14, Modifier.padding(top = 6.dp)) }
    if (hint) Line(if (Pointer.keys) "OK přehraje, podržením OK otevřete podrobnosti" else "Klepnutím přehrajete, podržením otevřete podrobnosti", Vb.t14, Modifier.padding(top = 6.dp))
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Card(t: TitleCard, wide: Boolean, modifier: Modifier, onFocus: () -> Unit, label: String = t.title, width: Dp = if (wide) 224.dp else 120.dp, onHold: (() -> Unit)? = null, onClick: () -> Unit) {
    val height = if (wide) width * 9 / 16 else width * 3 / 2
    // Klik otevře další obrazovku dřív, než se změna fokusu ohlásí. Místo pro návrat se proto zapíše rovnou.
    var on by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (on) 1.06f else 1f, tween(140), label = "card")
    Column(
        modifier.zIndex(if (on) 1f else 0f).graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { on = it.isFocused; if (it.isFocused) onFocus() }
            .press(onHold?.let { { onFocus(); it() } }) { onFocus(); onClick() }.width(width),
    ) {
        Box(Modifier.size(width, height), Alignment.Center) {
            if (on) Box(Modifier.requiredSize(width + 12.dp, height + 12.dp).border(3.dp, Vb.ink, RoundedCornerShape(13.dp)))
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(Vb.surface1)) {
                val art = if (wide) t.art.still ?: t.art.backdrop ?: t.art.poster else t.art.poster
                Cover(art, label)
                val part = fraction(t)
                if (part != null) Box(Modifier.align(Alignment.BottomStart).padding(8.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = .35f))) {
                    Box(Modifier.fillMaxWidth(part).height(4.dp).background(Vb.accent))
                }
            }
        }
        // Záběr z filmu název neobsahuje, plakát ano.
        if (wide) Line(label, Vb.t14.copy(color = Vb.ink, fontWeight = FontWeight.SemiBold), Modifier.padding(top = 10.dp))
    }
}
