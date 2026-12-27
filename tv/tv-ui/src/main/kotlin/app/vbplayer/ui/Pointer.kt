package app.vbplayer.ui

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Čím divák naposledy ovládal. Myš a dotyk umí totéž co šipky, jen se při nich obsah sám neposouvá. */
internal enum class Hand { KEYS, TOUCH, MOUSE }

internal object Pointer {
    var hand by mutableStateOf(Hand.KEYS)
    val keys get() = hand == Hand.KEYS
    /** Podržené OK už něco otevřelo. Než ho divák pustí, nesmí na nové obrazovce nic spustit. */
    var spent = false
}

/** Rozvržení je nakreslené pro televizi 960 × 540. Menší i větší okno ho zvětší nebo zmenší celé. */
internal fun fit(width: Float, height: Float): Float = minOf(width / 960f, height / 540f)

/** Výběr je vidět i při dotyku. Systém by v něm jinak nedovolil fokus a chyběl by popis vybraného titulu. */
private object AlwaysFocusable : InputModeManager {
    override val inputMode = InputMode.Keyboard
    override fun requestInputMode(inputMode: InputMode) = inputMode == InputMode.Keyboard
}

/** Kořen aplikace: měřítko podle okna a rozpoznání, čím se ovládá. */
@Composable
internal fun AnyScreen(content: @Composable () -> Unit) {
    val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    BoxWithConstraints(
        // Pozadí kreslí okno, další vrstva přes celou obrazovku by jen brzdila.
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown) Pointer.hand = Hand.KEYS
            if (Pointer.spent && (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter)) {
                val again = e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0
                if (again || e.type == KeyEventType.KeyUp) Pointer.spent = false
                return@onPreviewKeyEvent !again
            }
            if (e.key != Key.Escape) return@onPreviewKeyEvent false
            if (e.type == KeyEventType.KeyUp) back?.onBackPressed()
            true
        }.pointerInput(Unit) {
            awaitPointerEventScope {
                var at = Offset.Unspecified
                while (true) {
                    val e = awaitPointerEvent(PointerEventPass.Initial)
                    val p = e.changes.first()
                    // Když se obsah pohne pod stojící myší, přijde událost také. To ještě není ovládání myší.
                    val moved = at != Offset.Unspecified && p.position != at
                    at = p.position
                    if (p.type != PointerType.Mouse) Pointer.hand = Hand.TOUCH
                    else if (moved || p.pressed || e.type == PointerEventType.Scroll) Pointer.hand = Hand.MOUSE
                }
            }
        },
    ) {
        val scale = fit(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
        val density = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides if (scale > 0) Density(scale, density.fontScale) else density,
            LocalInputModeManager provides AlwaysFocusable, content = content,
        )
    }
}

/** Najetí myší, ne dotyk. */
@Composable
internal fun Modifier.onHover(action: () -> Unit): Modifier {
    val now by rememberUpdatedState(action)
    return pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val e = awaitPointerEvent()
                val over = e.type == PointerEventType.Enter || e.type == PointerEventType.Move
                if (over && Pointer.hand == Hand.MOUSE && e.changes.none { it.pressed || it.type != PointerType.Mouse }) now()
            }
        }
    }
}

/** Prvek na ovladač, myš i dotyk: najetí ho vybere, OK nebo klik spustí, podržení otevře další možnosti. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun Modifier.press(onHold: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val self = remember { FocusRequester() }
    // Klik prvek nejdřív vybere, aby se na něj návrat z další obrazovky trefil.
    fun chosen(then: () -> Unit): () -> Unit = { if (!Pointer.keys) self.requestFocus(); then() }
    return focusRequester(self).onHover { self.requestFocus() }.pointerHoverIcon(PointerIcon.Hand)
        .combinedClickable(interactionSource = null, indication = null, onLongClick = onHold?.let { hold -> chosen { Pointer.spent = Pointer.keys; hold() } }, onClick = chosen(onClick))
}

/** Jen pro myš a dotyk. Šipky o prvku nevědí a fokus nikdy nedostane. */
@Composable
internal fun Modifier.tap(onClick: () -> Unit): Modifier =
    focusProperties { canFocus = false }.pointerHoverIcon(PointerIcon.Hand).clickable(interactionSource = null, indication = null, onClick = onClick)

/** Okno přes obsah: klik do něj nepropadne a šipky z něj nevyjedou. Ven pustí výběr, až když se [leaving] zavírá. */
internal fun Modifier.modal(leaving: () -> Boolean = { false }): Modifier =
    pointerInput(Unit) { detectTapGestures { } }.focusProperties { onExit = { if (!leaving()) cancelFocusChange() } }.focusGroup()

/** Prvek existuje až po rozvržení, proto se to zkouší několik snímků. false = nepovedlo se. */
internal suspend fun FocusRequester.requestWhenReady(): Boolean {
    repeat(10) {
        withFrameNanos { }
        try { if (requestFocus()) return true } catch (_: IllegalStateException) { /* další snímek */ }
    }
    return false
}

/** Posouvání za výběrem patří jen k ovladači. Pod myší a prstem by obsah ujížděl. */
@OptIn(ExperimentalFoundationApi::class)
internal abstract class KeysOnly : BringIntoViewSpec {
    abstract fun distance(offset: Float, size: Float, container: Float): Float
    final override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = if (Pointer.keys) distance(offset, size, containerSize) else 0f
}

/** Obyčejná myš neumí posouvat do stran, proto má řada po najetí šipky. */
@Composable
internal fun Sideways(row: LazyListState, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val over by source.collectIsHoveredAsState()
    val scope = rememberCoroutineScope()
    Box(Modifier.hoverable(source)) {
        content()
        if (over && Pointer.hand == Hand.MOUSE) {
            fun go(direction: Int) { scope.launch { row.animateScrollBy(direction * row.layoutInfo.viewportSize.width * .7f) } }
            if (row.canScrollBackward) SideArrow(false, Modifier.align(Alignment.CenterStart).padding(start = 92.dp)) { go(-1) }
            if (row.canScrollForward) SideArrow(true, Modifier.align(Alignment.CenterEnd)) { go(1) }
        }
    }
}

@Composable
private fun SideArrow(forward: Boolean, modifier: Modifier, onClick: () -> Unit) =
    // Plocha na kliknutí je větší než kolečko, jinak se klik vedle trefí do plakátu.
    Box(modifier.size(64.dp, 110.dp).tap(onClick), Alignment.Center) {
        Box(Modifier.size(40.dp).background(Vb.ink, CircleShape))
        Image(BACK, if (forward) "Další" else "Předchozí", Modifier.size(20.dp).graphicsLayer { rotationZ = if (forward) 180f else 0f }, colorFilter = ColorFilter.tint(Vb.onInk))
    }
