package app.vbplayer.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognizerIntent
import android.view.KeyCharacterMap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.vbplayer.contract.BrowseQuery
import app.vbplayer.contract.ErrorCode
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.TitleId
import app.vbplayer.contract.TitleKind
import app.vbplayer.contract.TvBackend
import kotlinx.coroutines.delay

@Stable
internal class SearchMemory {
    var query by mutableStateOf("")
    var results by mutableStateOf<List<TitleCard>>(emptyList())
    /** Na co výsledky odpovídají, prázdné = nově přidané. Po návratu se nehledá znovu. */
    var answered by mutableStateOf<String?>(null)
    var last: TitleId? = null
    val grid = LazyGridState()
}

private val KEYS = (('a'..'z') + ('0'..'9')).chunked(6)
private const val LONGEST = 30
private const val TV_SEARCH = "com.google.android.katniss"

/** Znak ze skutečné klávesnice, [accent] je háček nebo čárka stisknutá před ním. null = nic k psaní. */
internal fun typedChar(accent: Int, code: Int, join: (Int, Int) -> Int = KeyCharacterMap::getDeadChar): Char? {
    val joined = if (accent != 0 && Character.isLetter(code)) join(accent, code) else 0
    return (if (joined != 0) joined else code).toChar().takeIf { it.isLetterOrDigit() || it == ' ' }
}

/** null = televize řeč nerozpozná. Rozpoznávačů bývá víc, ten z hledání televize umí poslouchat ovladač. */
private fun voiceIntent(packages: PackageManager): Intent? {
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    val found = packages.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo }.ifEmpty { return null }
    val chosen = found.firstOrNull { it.packageName == TV_SEARCH } ?: found.first()
    return intent.setClassName(chosen.packageName, chosen.name)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "cs-CZ")
        .putExtra(RecognizerIntent.EXTRA_PROMPT, "Řekněte název filmu nebo seriálu")
}

/** První návrh rozpoznání tak, jak by ho divák napsal. null = nic nezaznělo. */
internal fun spokenQuery(heard: List<String>?): String? =
    heard?.firstOrNull()?.lowercase()?.replace(Regex("[^\\p{L}\\p{N}]+"), " ")?.trim()?.take(LONGEST)?.trim()?.takeIf { it.isNotEmpty() }

/** Klávesnice vlevo, výsledky celou dobu vidět vpravo. Systémová klávesnice by je překryla. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SearchScreen(m: SearchMemory, backend: TvBackend, onOpen: (TitleCard) -> Unit) {
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<ErrorCode?>(null) }
    var typing by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf<TitleCard?>(null) }
    val firstKey = remember { FocusRequester() }
    val lastResult = remember { FocusRequester() }
    val landing = remember { m.last }

    LaunchedEffect(Unit) { (if (landing != null && m.results.any { it.id == landing }) lastResult else firstKey).requestWhenReady() }
    LaunchedEffect(m.query) {
        val q = m.query.trim()
        error = null
        if (q == m.answered) { loading = false; return@LaunchedEffect }
        loading = true
        if (q.isNotEmpty()) delay(250)
        val o = if (q.isEmpty()) backend.catalog.browse(BrowseQuery(TitleKind.SERIES)).let { if (it is Outcome.Ok) Outcome.Ok(it.value.items) else it as Outcome.Failed } else backend.catalog.search(q)
        when (o) {
            is Outcome.Ok -> { m.results = StandIns.shared.clean(o.value.distinctBy { it.id.raw }); m.answered = q; m.last = null; m.grid.scrollToItem(0) }
            is Outcome.Failed -> { m.results = emptyList(); m.answered = null; error = o.error.code }
        }
        loading = false
    }
    // Mluví se do ovladače, rozpoznání dělá televize sama.
    val context = LocalContext.current
    val voice = remember { voiceIntent(context.packageManager) }
    val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        spokenQuery(r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS))?.let { m.query = it }
    }
    // Při psaní maže Zpět poslední písmeno, na prázdném poli vede na lištu.
    BackHandler(enabled = typing && m.query.isNotEmpty()) { m.query = m.query.dropLast(1) }

    // Skutečná klávesnice píše rovnou, ať je výběr kdekoli.
    var accent by remember { mutableIntStateOf(0) }
    fun typed(e: KeyEvent): Boolean {
        val code = e.nativeKeyEvent.unicodeChar
        // Mrtvá klávesa sama nic nepíše, počká na písmeno.
        if (code and KeyCharacterMap.COMBINING_ACCENT != 0) { if (e.type == KeyEventType.KeyDown) accent = code and KeyCharacterMap.COMBINING_ACCENT_MASK; return true }
        val erase = e.key == Key.Backspace
        val c = typedChar(accent, code)
        if (!erase && (e.isCtrlPressed || e.isMetaPressed || c == null)) return false
        if (e.type != KeyEventType.KeyDown) return true
        accent = 0
        if (erase || c == null) m.query = m.query.dropLast(1)
        else if (m.query.length < LONGEST && (c != ' ' || m.query.isNotEmpty() && !m.query.endsWith(" "))) m.query += c.lowercaseChar()
        return true
    }

    Box(Modifier.fillMaxSize().onPreviewKeyEvent(::typed)) {
        Column(Modifier.padding(start = Vb.left, top = Vb.top).width(294.dp).onFocusChanged { typing = it.hasFocus }.focusRestorer(firstKey).focusGroup()) {
            Row(Modifier.height(38.dp), verticalAlignment = Alignment.CenterVertically) {
                Line(if (m.query.length > 16) "…" + m.query.takeLast(15) else m.query, Vb.t28)
                Box(Modifier.padding(start = 3.dp).size(2.dp, 28.dp).background(Vb.accent))
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(Vb.ink2))
            Row(Modifier.padding(top = 14.dp, bottom = 12.dp), Arrangement.spacedBy(6.dp)) {
                if (voice != null) Cell("Hlasem", false, Modifier.weight(1f)) { try { listen.launch(voice) } catch (_: ActivityNotFoundException) { /* rozpoznávání mezitím zmizelo */ } }
                Cell("Mezera", false, Modifier.weight(1f)) { if (m.query.isNotEmpty() && !m.query.endsWith(" ") && m.query.length < LONGEST) m.query += " " }
                Cell("Smazat", false, Modifier.weight(1f)) { m.query = m.query.dropLast(1) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                KEYS.forEachIndexed { r, row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEachIndexed { c, k ->
                            val spot = if (r == 0 && c == 0) Modifier.focusRequester(firstKey) else if (r == KEYS.lastIndex) Modifier.focusProperties { down = FocusRequester.Cancel } else Modifier
                            Cell(k.uppercase(), false, spot.width(44.dp)) { if (m.query.length < LONGEST) m.query += k }
                        }
                    }
                }
            }
        }
        Box(Modifier.padding(start = 440.dp).fillMaxSize()) {
            Column(Modifier.padding(top = 36.dp)) {
                Row(Modifier.padding(start = 20.dp, bottom = 2.dp).height(26.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Line(if (m.answered.isNullOrEmpty() && m.query.isBlank()) "Nově přidané seriály" else "Výsledky", Vb.t20)
                    if (loading) Spinner(Modifier.size(20.dp))
                }
                val failed = error
                if (failed != null) Column(Modifier.padding(start = 20.dp, top = 8.dp, end = Vb.edge)) {
                    Line(messageFor(failed).first, Vb.t20)
                    Line(messageFor(failed).second + if (m.query.isBlank()) "" else " Další písmeno hledání zopakuje.", Vb.t16, Modifier.padding(top = 8.dp), maxLines = 3)
                } else if (m.results.isEmpty() && !loading && !m.answered.isNullOrEmpty()) Column(Modifier.padding(start = 20.dp, top = 8.dp)) {
                    // Některé zdroje na jedno nebo dvě písmena nevrátí nic.
                    val short = m.query.trim().length < 3
                    Line(if (short) "Pište dál" else "Nic nenalezeno", Vb.t20)
                    Line(if (short) "Na tak krátký název se nic nenašlo." else "Zkuste kratší část názvu.", Vb.t16, Modifier.padding(top = 8.dp))
                } else {
                    val margins = with(LocalDensity.current) { remember { Within(14.dp.toPx(), 112.dp.toPx()) } }
                    CompositionLocalProvider(LocalBringIntoViewSpec provides margins) {
                        LazyVerticalGrid(
                            GridCells.Fixed(3), Modifier.width(432.dp).onFocusChanged { if (!it.hasFocus) focused = null }.focusRestorer().focusGroup(), m.grid,
                            PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 120.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            items(m.results, key = { it.id.raw }) { t ->
                                Card(t, wide = false, if (t.id == landing) Modifier.focusRequester(lastResult) else Modifier, { focused = t; m.last = t.id }) { onOpen(t) }
                            }
                        }
                    }
                }
            }
            About(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, end = Vb.edge)) { focused }
        }
    }
}
