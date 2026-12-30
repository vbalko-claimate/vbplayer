package app.vbplayer.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.tv.material3.Text
import app.vbplayer.contract.PlaybackPort
import app.vbplayer.contract.StartAt
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.languageName
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

private enum class Panel(val title: String) { SUBTITLES("Titulky"), SOUND("Zvuk a kvalita"), MORE("Rychlost a časovač") }

private val SLEEP_MINUTES = listOf(30, 60, 90)

private val SPEEDS = listOf(.75f, 1f, 1.25f, 1.5f, 2f)
internal fun speedName(v: Float) = (if (v % 1f == 0f) "${v.toInt()}" else "$v".replace('.', ',')) + "×"
private class PlayerButton(val label: String, val run: () -> Unit)
private class Choice(val label: String, val selected: Boolean, val section: String? = null, /** Panel zůstane otevřený, volba se dá opakovat. */ val stay: Boolean = false, val run: () -> Unit)

@OptIn(UnstableApi::class)
@Composable
internal fun PlayerScreen(port: PlaybackPort, title: TitleCard, start: StartAt, online: () -> Boolean, memory: PlayerMemory, autoplay: Boolean, signedIn: Boolean, onNext: (card: TitleCard, auto: Boolean) -> Unit, onSeries: (() -> Unit)?, onExit: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val follow by rememberUpdatedState(onNext)
    val c = remember { lateinit var made: PlayerController; PlayerController(context.applicationContext, port, scope, online, memory) { made.next?.let { follow(it, false) } }.also { made = it } }
    DisposableEffect(c) { c.open(title.id, start); onDispose { c.close() } }
    LifecycleStartEffect(c) { c.foreground(); onStopOrDispose { c.background() } }

    val view = LocalView.current
    val awake = c.playing && c.error == null && !c.ended
    DisposableEffect(awake) { view.keepScreenOn = awake; onDispose { view.keepScreenOn = false } }

    var controls by remember { mutableStateOf(true) }
    /** Každý stisk ukáže ovládání znovu na 4,5 s. */
    var touched by remember { mutableIntStateOf(0) }
    var controlsFocused by remember { mutableStateOf(false) }
    var actionIndex by remember { mutableIntStateOf(0) }
    var zoomed by remember { mutableStateOf(false) }

    var panel by remember { mutableStateOf<Panel?>(null) }
    var choiceIndex by remember { mutableIntStateOf(0) }

    // Divák chce vidět titulky. Posun zpátky před ně odmítnutí zruší.
    var declined by remember { mutableStateOf(false) }
    LaunchedEffect(c.nextDue) { if (!c.nextDue) declined = false }
    val offer = c.next?.takeIf { c.nextDue && !declined && panel == null }
    /** Po třech dílech bez zásahu se čeká na odpověď, televize by jinak hrála do rána. */
    val ask = remember(offer != null) { memory.autoRuns >= 3 }
    var offerIndex by remember(offer != null) { mutableIntStateOf(0) }
    val offerButtons = if (offer == null) emptyList() else listOf(
        PlayerButton(if (autoplay && !ask && !memory.sleepAfter && !c.ended) "Pustit (${((c.duration - c.position).coerceAtLeast(0) / memory.speed / 1000).toInt()})" else "Pustit") { onNext(offer, false) },
        if (c.ended) PlayerButton("Zavřít", onExit) else PlayerButton("Nechat doběhnout") { declined = true },
    )
    /** Časovač právě zastavil film. */
    var slept by remember { mutableStateOf(false) }
    LaunchedEffect(memory.sleepAt) {
        val at = memory.sleepAt ?: return@LaunchedEffect
        delay(at - SystemClock.elapsedRealtime())
        snapshotFlow { c.session != null }.first { it }
        c.pause(); slept = true; memory.sleepAt = null
    }
    LaunchedEffect(c.playing) { if (c.playing) slept = false }
    var clock by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(memory.sleepAt) { while (memory.sleepAt != null) { clock = SystemClock.elapsedRealtime(); delay(5_000) } }

    // Sekání: nabídne se lehčí kvalita. Odmítnutí platí pro celý titul.
    var keepQuality by remember { mutableStateOf(false) }
    val lighter = c.lighter?.takeIf { c.slow && !keepQuality && offer == null && panel == null && !controlsFocused && c.target == null }
    var lighterIndex by remember(lighter != null) { mutableIntStateOf(0) }
    val lighterButtons = if (lighter == null) emptyList() else listOf(
        PlayerButton("Přepnout na " + lighter.quality?.let(::qualityName)) { c.chooseLighter(lighter) },
        PlayerButton("Nechat tak") { keepQuality = true },
    )
    val card = offer != null || lighter != null
    LaunchedEffect(c.ended) {
        if (!c.ended) return@LaunchedEffect
        panel = null
        val n = c.next
        if (memory.sleepAfter) { memory.sleepAfter = false; onExit() }
        else if (n == null || declined) onExit() else if (autoplay && !ask) onNext(n, true)
    }

    BackHandler {
        when {
            offer != null -> if (c.ended) onExit() else declined = true
            lighter != null -> keepQuality = true
            panel != null -> panel = null
            controlsFocused -> { controlsFocused = false; controls = true }
            c.target != null -> c.cancelSeek()
            controls && c.playing -> controls = false
            else -> onExit()
        }
    }
    c.error?.let { Box(Modifier.fillMaxSize().background(Vb.bg)) { BackButton(onExit); ErrorState(it, playbackMessage(it, signedIn), c::retry) }; return }

    // Stisky a posun se sledují mimo skládání, držená šipka by jinak překreslovala celý přehrávač.
    LaunchedEffect(c) {
        snapshotFlow { listOf(touched, c.playing, c.waiting, c.seeking, c.session == null, controlsFocused) }.collectLatest {
            if (!c.playing) controls = true
            if (controls && c.playing && !c.waiting && !c.seeking && c.session != null && !controlsFocused) { delay(4_500); controls = false }
        }
    }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }

    val choices = when (panel) {
        Panel.SUBTITLES -> listOf(Choice("Vypnuté", c.subtitle == null) { c.chooseSubtitle(null) }) +
            c.subtitles.map { t -> Choice(t.label, t.id == c.subtitle?.id && t.label == c.subtitle?.label) { c.chooseSubtitle(t) } } +
            if (c.subtitles.isEmpty()) emptyList() else {
                val shift = "Posun: " + shiftName(c.subtitleShift)
                SubtitleSize.entries.map { s -> Choice(s.label, s == Look.subtitles, "Velikost", stay = true) { Look.choose(s) } } + listOf(
                    Choice("O 0,5 s dřív", false, shift, stay = true) { c.shiftSubtitles(c.subtitleShift - 500) },
                    Choice("O 0,5 s později", false, shift, stay = true) { c.shiftSubtitles(c.subtitleShift + 500) },
                    Choice("Bez posunu", c.subtitleShift == 0L, shift, stay = true) { c.shiftSubtitles(0) },
                )
            }
        Panel.SOUND -> soundChoices(c) + listOf(
            Choice("Celý obraz", !zoomed, "Obraz") { zoomed = false },
            Choice("Vyplnit obrazovku, okraje se oříznou", zoomed, "Obraz") { zoomed = true },
        )
        Panel.MORE -> SPEEDS.map { v -> Choice(if (v == 1f) "Normální" else speedName(v), v == memory.speed, "Rychlost") { c.chooseSpeed(v) } } +
            Choice("Vypnutý", memory.sleepAt == null && !memory.sleepAfter, SLEEP) { memory.sleepAt = null; memory.sleepAfter = false } +
            Choice(if (title.episode != null) "Po tomto dílu" else "Po tomto filmu", memory.sleepAfter, SLEEP) { memory.sleepAt = null; memory.sleepAfter = true } +
            SLEEP_MINUTES.map { m -> Choice("Za $m minut", false, SLEEP) { memory.sleepAfter = false; memory.sleepAt = SystemClock.elapsedRealtime() + m * 60_000L } }
        null -> emptyList()
    }
    fun show(p: Panel) { panel = p }
    LaunchedEffect(panel) { choiceIndex = choices.indexOfFirst { it.selected }.coerceAtLeast(0) }

    val buttons = listOfNotNull(
        PlayerButton("Zpět", onExit),
        PlayerButton("Titulky: " + (c.subtitle?.label?.let { if (c.subtitleFailed) "nejdou načíst" else it } ?: if (c.subtitles.isEmpty()) "nejsou" else "vypnuté")) { show(Panel.SUBTITLES) },
        PlayerButton("Zvuk a kvalita") { show(Panel.SOUND) },
        PlayerButton(moreLabel(memory, clock)) { show(Panel.MORE) },
        c.next?.let { next -> PlayerButton("Další díl") { onNext(next, false) } },
        onSeries?.let { PlayerButton("Seriál", it) },
        PlayerButton("Od začátku") { c.restart(); controlsFocused = false },
    )

    fun onKey(e: KeyEvent): Boolean {
        // Zpět řeší BackHandler. Nesmí předtím ukázat ovládání, jinak by ho jen schoval.
        if (e.key == Key.Back) return false
        val held = e.nativeKeyEvent.repeatCount > 0
        if (card) {
            if (e.type == KeyEventType.KeyDown) when (e.key) {
                Key.DirectionLeft -> if (offer != null) offerIndex = 0 else lighterIndex = 0
                Key.DirectionRight -> if (offer != null) offerIndex = 1 else lighterIndex = 1
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (!held) { memory.autoRuns = 0; (if (offer != null) offerButtons[offerIndex] else lighterButtons[lighterIndex]).run() }
                Key.MediaPlayPause, Key.Spacebar -> if (!held) c.togglePlay()
                Key.MediaPlay -> c.play()
                Key.MediaPause, Key.MediaStop -> c.pause()
                else -> if (!isNavigation(e.key)) return false
            }
            return true
        }
        if (c.session == null) return false
        if (e.type != KeyEventType.KeyDown) return true
        memory.autoRuns = 0
        controls = true; touched++
        if (panel != null) {
            when (e.key) {
                Key.DirectionUp -> choiceIndex = (choiceIndex - 1).coerceAtLeast(0)
                Key.DirectionDown -> choiceIndex = (choiceIndex + 1).coerceAtMost(choices.lastIndex)
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (!held) choices.getOrNull(choiceIndex)?.let { it.run(); if (!it.stay) panel = null }
                Key.DirectionLeft, Key.DirectionRight -> Unit
                else -> return false
            }
            return true
        }
        if (controlsFocused) {
            when (e.key) {
                Key.DirectionLeft -> if (!held) actionIndex = (actionIndex - 1).coerceAtLeast(0)
                Key.DirectionRight -> if (!held) actionIndex = (actionIndex + 1).coerceAtMost(buttons.lastIndex)
                Key.DirectionUp -> if (!held) controlsFocused = false
                Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (!held) buttons.getOrNull(actionIndex)?.run?.invoke()
                else -> return false
            }
            return true
        }
        when (e.key) {
            Key.DirectionLeft, Key.MediaRewind -> c.seek(-1, held)
            Key.DirectionRight, Key.MediaFastForward -> c.seek(1, held)
            Key.DirectionDown -> if (!held) { controlsFocused = true; actionIndex = 1 } // první jsou Titulky, Zpět je od nich vlevo
            Key.DirectionUp -> controls = true
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> if (!held) {
                if (c.target != null) c.commitSeek() else c.togglePlay()
            }
            Key.MediaPlayPause, Key.Spacebar -> if (!held) c.togglePlay()
            Key.MediaPlay -> c.play()
            Key.MediaPause, Key.MediaStop -> c.pause()
            else -> return false
        }
        return true
    }

    Box(Modifier.fillMaxSize().background(Color.Black).clipToBounds().onPreviewKeyEvent(::onKey).focusRequester(focus).focusable()
        .onHover { controls = true; touched++ }
        // Klik myší pozastaví film jako na počítači, dotyk jen ukáže nebo schová ovládání jako na telefonu.
        .pointerInput(Unit) {
            detectTapGestures {
                touched++; memory.autoRuns = 0
                when {
                    card -> Unit
                    panel != null -> panel = null
                    Pointer.hand == Hand.MOUSE -> { controls = true; if (c.session != null) c.togglePlay() }
                    else -> { controlsFocused = false; controls = !controls || !c.playing }
                }
            }
        }) {
        ContentFrame(
            c.player,
            Modifier.fillMaxSize().graphicsLayer {
                val scale = if (zoomed) 1.15f else 1f
                scaleX = scale; scaleY = scale
            },
        )
        AnimatedVisibility(controls && panel == null && !card, enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
            Controls(c, title, if (controlsFocused) actionIndex else -1, buttons)
        }
        Subtitles(c, raised = controls && panel == null && !card)
        if (c.waiting && !c.seeking) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Spinner()
            if (c.slow && !card && panel == null) SlowNote(signedIn)
        }
        else if (!c.playing && panel == null && !card && !c.seeking && c.session != null && Pointer.keys) Paused(Modifier.align(Alignment.Center))
        if (slept && panel == null) Line("Časovač zastavil přehrávání", Vb.t20, Modifier.align(Alignment.Center).padding(top = 150.dp).background(Vb.bg.copy(alpha = .8f), RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 8.dp))
        if (!Pointer.keys && controls && panel == null && !card && c.session != null) Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(28.dp), Alignment.CenterVertically) {
            RoundButton("−10 s") { touched++; c.seek(-1, false) }
            Box(Modifier.size(88.dp).tap { touched++; c.togglePlay() }) { if (!c.waiting) { if (c.playing) Playing(Modifier) else Paused(Modifier) } }
            RoundButton("+10 s") { touched++; c.seek(1, false) }
        }
        panel?.let { ChoicePanel(it.title, if (it == Panel.SUBTITLES && c.subtitles.isEmpty()) "Tenhle titul titulky nemá." else null, choices, choiceIndex, { choiceIndex = it }) { i -> choices.getOrNull(i)?.let { it.run(); if (!it.stay) panel = null } } }
        offer?.let { NextOffer(it, if (ask) "Ještě se díváte?" else "Následuje", offerButtons, offerIndex, Modifier.align(Alignment.BottomEnd)) }
        if (lighter != null) SlowOffer(lighterButtons, lighterIndex, Modifier.align(Alignment.BottomEnd))
    }
}

private fun isNavigation(k: Key) = k == Key.DirectionUp || k == Key.DirectionDown

/** Další díl vpravo dole, titulky filmu běží dál vedle něj. */
@Composable
private fun NextOffer(next: TitleCard, head: String, buttons: List<PlayerButton>, focused: Int, modifier: Modifier) =
    Column(modifier.padding(end = Vb.edge, bottom = Vb.top).width(340.dp).background(Vb.surface1.copy(alpha = .96f), RoundedCornerShape(14.dp)).padding(18.dp)) {
        Line(head, Vb.t20)
        Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(171.dp)) { Cover(next.art.still ?: next.art.backdrop, next.title) }
        Line(listOfNotNull(episodeName(next), next.episode?.name).joinToString("  ·  "), Vb.t16.copy(color = Vb.ink), Modifier.padding(top = 10.dp, bottom = 12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons.forEachIndexed { i, b -> PlayerAction(b.label, i == focused, b.run) } }
    }

private const val SLEEP = "Časovač vypnutí"

/** Zapnutý časovač je důležitější než rychlost, obojí by se vedle ostatních tlačítek nevešlo. */
internal fun moreLabel(memory: PlayerMemory, now: Long): String = when {
    memory.sleepAfter -> "Více: do konce"
    memory.sleepAt != null -> "Více: ${((memory.sleepAt!! - now).coerceAtLeast(0) + 59_999) / 60_000} min"
    memory.speed != 1f -> "Více: ${speedName(memory.speed)}"
    else -> "Více"
}

private const val SLOW = "Video se nestíhá načítat"

@Composable
private fun SlowOffer(buttons: List<PlayerButton>, focused: Int, modifier: Modifier) =
    Column(modifier.padding(end = Vb.edge, bottom = Vb.top).width(340.dp).background(Vb.surface1.copy(alpha = .96f), RoundedCornerShape(14.dp)).padding(18.dp)) {
        Line(SLOW, Vb.t20)
        Line("Připojení nebo zdroj je teď pomalý. V nižší kvalitě by se video mělo sekat méně.", Vb.t16, Modifier.padding(top = 8.dp, bottom = 14.dp), maxLines = 3)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { buttons.forEachIndexed { i, b -> PlayerAction(b.label, i == focused, b.run) } }
    }

/** Když není na co přepnout, aspoň říct proč se čeká. */
@Composable
private fun SlowNote(signedIn: Boolean) =
    Column(Modifier.padding(top = 18.dp).width(460.dp).background(Vb.bg.copy(alpha = .8f), RoundedCornerShape(14.dp)).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Line(SLOW, Vb.t20)
        Line("Zkontrolujte Wi-Fi u televize" + if (signedIn) " a na webu zdroje i své předplatné." else ".", Vb.t16, Modifier.padding(top = 8.dp), maxLines = 2)
    }

@Composable
private fun Playing(modifier: Modifier) = Canvas(modifier.size(88.dp)) {
    drawCircle(Vb.bg.copy(alpha = .7f))
    val r = size.width / 88f
    for (x in listOf(33f, 48f)) drawRect(Vb.ink, Offset(x * r, 29 * r), Size(7 * r, 30 * r))
}

/** Posun pro myš a dotyk, ovladač na něj má šipky. */
@Composable
private fun RoundButton(label: String, onClick: () -> Unit) =
    Box(Modifier.size(64.dp).background(Vb.bg.copy(alpha = .7f), CircleShape).tap(onClick), Alignment.Center) { Line(label, Vb.t14.copy(color = Vb.ink, fontWeight = FontWeight.SemiBold)) }

@Composable
private fun Paused(modifier: Modifier) = Canvas(modifier.size(88.dp)) {
    drawCircle(Vb.bg.copy(alpha = .7f))
    val r = size.width / 88f
    drawPath(Path().apply { moveTo(35 * r, 28 * r); lineTo(35 * r, 60 * r); lineTo(62 * r, 44 * r); close() }, Vb.ink)
}

private fun soundChoices(c: PlayerController): List<Choice> {
    val s = c.session ?: return emptyList()
    val variants = s.variants.map { v ->
        val name = listOfNotNull(v.audio?.let { languageName(it.iso) }, v.quality?.let(::qualityName) ?: v.qualityLabel).joinToString("  ·  ").ifBlank { "Výchozí" }
        Choice(name, v.id == s.selectedVariantId, "Verze od zdroje") { c.chooseVariant(v.id) }
    }
    // Jediná stopa není volba.
    val tracks = c.audioTracks.takeIf { it.size > 1 }.orEmpty().map { t -> Choice(t.label, t == c.audioTrack, "Zvuk v souboru") { c.chooseAudio(t) } }
    return variants + tracks
}

/** Panel vpravo: film je vedle něj dál vidět. */
@Composable
private fun BoxScope.ChoicePanel(title: String, note: String?, choices: List<Choice>, focused: Int, onHover: (Int) -> Unit, onPick: (Int) -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(focused) { if (Pointer.keys) list.animateScrollToItem((focused - 3).coerceAtLeast(0)) }
    Column(Modifier.align(Alignment.CenterEnd).width(400.dp).fillMaxHeight().pointerInput(Unit) { detectTapGestures { } }.background(Vb.bg.copy(alpha = .94f)).padding(start = 24.dp, end = Vb.edge, top = Vb.top)) {
        Line(title, Vb.t28, Modifier.padding(bottom = 14.dp))
        note?.let { Line(it, Vb.t16, Modifier.padding(bottom = 10.dp), maxLines = 2) }
        LazyColumn(state = list) {
            itemsIndexed(choices) { i, choice ->
                Column {
                    if (choice.section != null && choice.section != choices.getOrNull(i - 1)?.section) Line(choice.section, Vb.t14, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp))
                    val on = i == focused
                    val color = if (on) Vb.onInk else Vb.ink
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).onHover { onHover(i) }.tap { onPick(i) }.background(if (on) Vb.ink else Color.Transparent, RoundedCornerShape(10.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Canvas(Modifier.size(18.dp)) {
                            if (choice.selected) drawPath(Path().apply { moveTo(size.width * .1f, size.height * .55f); lineTo(size.width * .4f, size.height * .85f); lineTo(size.width * .95f, size.height * .2f) }, color, style = Stroke(2.5.dp.toPx()))
                        }
                        Line(choice.label, Vb.t16.copy(color = color, fontWeight = FontWeight.SemiBold), maxLines = 2)
                    }
                }
            }
        }
    }
}

/** Titulky kreslíme sami, aby při ukázaném ovládání uhnuly nahoru. */
@Composable
private fun BoxScope.Subtitles(c: PlayerController, raised: Boolean) {
    val style = Vb.t28.copy(fontSize = Look.subtitles.sp.sp, lineHeight = (Look.subtitles.sp * 1.3f).sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp, textAlign = TextAlign.Center, shadow = Shadow(Color.Black, Offset(0f, 2f), 6f))
    Column(Modifier.align(Alignment.BottomCenter).padding(start = Vb.edge, end = Vb.edge, bottom = if (raised) 140.dp else 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        c.cues.forEach { cue ->
            val text = cue.text?.toString()?.trim()
            val picture = cue.bitmap
            if (!text.isNullOrEmpty()) Text(text, Modifier.background(Color.Black.copy(alpha = .55f), RoundedCornerShape(6.dp)).padding(horizontal = 10.dp, vertical = 2.dp), style = style)
            else if (picture != null) Image(picture.asImageBitmap(), null, Modifier.fillMaxWidth(cue.size.takeIf { it > 0f && it <= 1f } ?: .6f), contentScale = ContentScale.FillWidth)
        }
    }
}

@Composable
private fun Controls(c: PlayerController, title: TitleCard, focused: Int, buttons: List<PlayerButton>) {
    val shade = Brush.verticalGradient(0f to Color.Black.copy(alpha = .72f), .32f to Color.Transparent, .5f to Color.Transparent, 1f to Color.Black.copy(alpha = .88f))
    val time = remember { SimpleDateFormat("H:mm", Locale.ROOT) }
    Box(Modifier.fillMaxSize().background(shade).padding(horizontal = Vb.edge, vertical = Vb.top)) {
        Column(Modifier.align(Alignment.TopStart).fillMaxWidth(.75f)) {
            Line(title.title, Vb.t28)
            title.episode?.let { Line(listOfNotNull(episodeName(title), it.name).joinToString("  ·  "), Vb.t16) }
        }
        val ready = c.session != null && c.duration > 0
        if (ready) Line("Konec: " + time.format(Date(System.currentTimeMillis() + ((c.duration - (c.target ?: c.position)) / c.speed).toLong())), Vb.t16.copy(color = Vb.ink), Modifier.align(Alignment.TopEnd))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (ready) Timeline(c.target ?: c.position, c.duration, c.target != null, c::scrub, c::commitSeek, c::cancelSeek)
            // Při posunu zůstane jen osa. Místo tlačítek zůstane prázdné, aby osa neposkočila.
            Row(Modifier.height(40.dp).alpha(if (c.target == null) 1f else 0f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (c.session != null) buttons.forEachIndexed { i, b -> PlayerAction(b.label, i == focused, b.run) }
            }
        }
    }
}

@Composable
private fun PlayerAction(label: String, selected: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    val focused = selected || over && Pointer.hand == Hand.MOUSE
    Box(
        Modifier.height(40.dp)
            .background(if (focused) Vb.ink else Vb.surface2.copy(alpha = .9f), RoundedCornerShape(20.dp))
            .hoverable(source).tap(onClick)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Line(label, Vb.t16.copy(color = if (focused) Vb.onInk else Vb.ink, fontWeight = FontWeight.SemiBold), maxLines = 1)
    }
}

@Composable
private fun Timeline(at: Long, total: Long, seeking: Boolean, onScrub: (Long) -> Unit, onDone: () -> Unit, onCancel: () -> Unit) {
    val digits = Vb.t16.copy(color = Vb.ink, fontFeatureSettings = "tnum")
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
        Line(clock(at), digits)
        BoxWithConstraints(Modifier.weight(1f).height(40.dp).pointerHoverIcon(PointerIcon.Hand).pointerInput(total) {
            awaitEachGesture {
                fun time(x: Float) = (x / size.width * total).toLong()
                val down = awaitFirstDown()
                down.consume(); onScrub(time(down.position.x))
                val ended = drag(down.id) { it.consume(); onScrub(time(it.position.x)) }
                if (ended) onDone() else onCancel()
            }
        }, Alignment.CenterStart) {
            val part = (at.toFloat() / total).coerceIn(0f, 1f)
            Box(Modifier.fillMaxWidth().height(6.dp).background(Color.White.copy(alpha = .3f), RoundedCornerShape(3.dp)))
            Box(Modifier.fillMaxWidth(part).height(6.dp).background(Vb.accent, RoundedCornerShape(3.dp)))
            Box(Modifier.offset(x = maxWidth * part - 9.dp).size(18.dp).background(Vb.ink, CircleShape))
            if (seeking) Box(Modifier.offset(x = maxWidth * part - 50.dp, y = (-34).dp).width(100.dp), Alignment.Center) {
                Line(clock(at), Vb.t20.copy(color = Vb.onInk, fontWeight = FontWeight.Bold), Modifier.background(Vb.ink, RoundedCornerShape(9.dp)).padding(horizontal = 12.dp, vertical = 4.dp))
            }
        }
        Line("−" + clock(total - at), digits)
    }
}
