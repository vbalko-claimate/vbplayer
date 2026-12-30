package app.vbplayer.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.SessionState
import app.vbplayer.contract.ShelfContent
import app.vbplayer.contract.StartAt
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.TitleId
import app.vbplayer.contract.TitleKind
import app.vbplayer.contract.TvBackend
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Přímé rozhraní televize: Domů, výběr Filmy / Seriály a hledání přes oba typy.
 * OK na plakátu otevře detail, na rozkoukaném rovnou hraje.
 */
@Composable
fun VbPlayerApp(backend: TvBackend, online: () -> Boolean, homeRow: HomeRow? = null, wanted: MutableStateFlow<TitleId?> = remember { MutableStateFlow(null) }) {
    val context = LocalContext.current
    remember { Look.apply { load(context) } }
    AnyScreen { Screens(backend, online, homeRow, wanted) }
}

@Composable
private fun Screens(backend: TvBackend, online: () -> Boolean, homeRow: HomeRow?, wanted: MutableStateFlow<TitleId?>) {
    // Sbírá se i pod přehrávačem, aby Domů po návratu nic nenačítalo a fokus se měl kam vrátit.
    val shelves by remember(backend) { backend.catalog.home() }.collectAsState(emptyList())
    val memory = remember { HomeMemory() }
    val player = remember { PlayerMemory() }
    val prefs by backend.preferences.playback.collectAsState()
    val scope = rememberCoroutineScope()
    var section by remember { mutableStateOf(Section.HOME) }
    var playing by remember { mutableStateOf<Pair<TitleCard, StartAt>?>(null) }
    /** Otevřené detaily, poslední je vidět. Podobný titul se otevře nad tím předchozím. */
    val details = remember { mutableStateListOf<DetailMemory>() }
    val movies = remember { BrowseMemory(TitleKind.MOVIE) }
    val series = remember { BrowseMemory(TitleKind.SERIES) }
    val search = remember { SearchMemory() }
    val watchlist = remember { WatchlistMemory() }
    val context = LocalContext.current
    val ota = remember { OtaManager(context) }
    /** Najde-li se až při přehrávání, počká na odchod z přehrávače. */
    var updateOffer by remember { mutableStateOf<OtaUpdate?>(null) }
    val installFailure by ApkInstaller.failure.collectAsState()

    // Jednou za 12 hodin se na pozadí zjistí, jestli na GitHub Releases není novější APK.
    LaunchedEffect(Unit) {
        while (true) {
            if (playing == null && online() && ota.isAutoCheckDue()) {
                val result = ota.check(ota.manifestUrl)
                if (result is OtaCheck.Available) updateOffer = result.update
            }
            delay(if (ota.isAutoCheckDue()) 60_000L else 15 * 60_000L)
        }
    }

    val play: (TitleCard, StartAt) -> Unit = { card, start -> player.fresh(SystemClock.elapsedRealtime()); playing = card to start }
    val open: (TitleCard) -> Unit = { details += DetailMemory(it) }

    // Titul vybraný na domovské obrazovce televize se rovnou pustí. Co už rozkoukané není, to se jen otevře.
    LaunchedEffect(wanted) {
        wanted.collect { id ->
            if (id == null) return@collect
            wanted.value = null
            if (playing?.first?.id == id) return@collect
            val card = (backend.library.library().first() as? Outcome.Ok)?.value?.inProgress?.find { it.id == id }
            if (card != null) play(card, StartAt.RESUME) else (backend.catalog.detail(id) as? Outcome.Ok)?.let { playing = null; open(it.value.card) }
        }
    }

    // Televize aplikaci nechává v paměti celé dny. Po návratu se proto Domů obnoví, vidět zůstane to, co tam bylo.
    var refreshed by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LifecycleStartEffect(Unit) {
        val old = SystemClock.elapsedRealtime() - refreshed > 30 * 60_000L || shelves.any { (it.content as? ShelfContent.Ready)?.stale == true }
        if (old) { refreshed = SystemClock.elapsedRealtime(); shelves.forEach { scope.launch { backend.catalog.retryShelf(it.id) } } }
        onStopOrDispose { }
    }

    val account by backend.session.state.collectAsState()

    // Zpět z obsahu otevře lištu, z lišty vede ven z aplikace. Obrazovky nepřepíná.
    val rail = remember { FocusRequester() }
    val content = remember { FocusRequester() }
    var railOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = playing == null && (details.isNotEmpty() || !railOpen)) { if (details.isNotEmpty()) details.removeAt(details.lastIndex) else rail.requestFocus() }

    Box(Modifier.fillMaxSize()) {
        val now = playing
        val detail = details.lastOrNull()
        if (now != null) key(now.first.id) { PlayerScreen(backend.playback, now.first, now.second, online, player, prefs.autoplayNext, account is SessionState.SignedIn, onNext = { card, auto ->
            player.autoRuns = if (auto) player.autoRuns + 1 else 0
            playing = card to StartAt.RESUME
        }, onSeries = now.first.episode?.let { e -> {
            // Stránka seriálu může být otevřená už pod přehrávačem. Výběr na ní začne na dílu, který je teď na řadě.
            val under = details.lastOrNull()
            if (under?.id == e.seriesId) under.spot = null else open(now.first)
            playing = null
        } }) { playing = null } }
        else if (detail != null) key(detail) { DetailScreen(detail, backend, play, open) { details.removeAt(details.lastIndex) } }
        else {
            Box(Modifier.fillMaxSize().focusRequester(content).focusRestorer().focusGroup()) {
                when (section) {
                    Section.HOME -> HomeScreen(shelves, memory, { scope.launch { backend.catalog.retryShelf(it) } }, { play(it, StartAt.RESUME) }, open)
                    Section.MOVIES -> BrowseScreen(movies, backend, open)
                    Section.SERIES -> BrowseScreen(series, backend, open)
                    Section.WATCHLIST -> WatchlistScreen(watchlist, backend, open) { section = Section.MOVIES }
                    Section.SEARCH -> SearchScreen(search, backend, open)
                    Section.SETTINGS -> SettingsScreen(backend, homeRow, ota, onUpdateFound = { updateOffer = it })
                    Section.DIAGNOSTICS -> DiagnosticsScreen()
                    Section.ACCOUNT -> AccountScreen(backend.session)
                }
            }
            Rail(section, rail, content, { railOpen = it }) { if (it == section) content.requestFocus() else section = it }
        }
        // Přes film se žádné okno neotevře, vzalo by přehrávači ovladač.
        // Po návratu z něj nejdřív dostane výběr obrazovka, aby ho okno mělo kam vrátit.
        var settled by remember { mutableStateOf(true) }
        LaunchedEffect(now == null) { settled = false; if (now == null) { delay(600); settled = true } }
        if (now == null && settled) {
            val back: () -> Unit = { scope.launch { (detail?.main ?: content).requestWhenReady() } }
            val offer = updateOffer; val failure = installFailure
            if (failure != null) InstallFailedDialog(failure) { ApkInstaller.failure.value = null; back() }
            else if (offer != null) UpdateDialog(offer, ota) { updateOffer = null; back() }
        }
    }
}
