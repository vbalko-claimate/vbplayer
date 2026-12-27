package app.vbplayer.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Ikony Phosphor (MIT), stejné jako v prototypu. */
private fun icon(name: String, path: String) =
    ImageVector.Builder(name, 24.dp, 24.dp, 256f, 256f).addPath(addPathNodes(path), fill = SolidColor(Color.White)).build()

internal val BACK = icon("back", "M224 128a8 8 0 0 1-8 8H59.31l58.35 58.34a8 8 0 0 1-11.32 11.32l-72-72a8 8 0 0 1 0-11.32l72-72a8 8 0 0 1 11.32 11.32L59.31 120H216a8 8 0 0 1 8 8")
private val PLAY = icon("play", "M240 128a15.74 15.74 0 0 1-7.6 13.51L88.32 229.65a16 16 0 0 1-16.2.3A15.86 15.86 0 0 1 64 216.13V39.87a15.86 15.86 0 0 1 8.12-13.82a16 16 0 0 1 16.2.3l144.08 88.14A15.74 15.74 0 0 1 240 128")

internal enum class Section(val label: String, val icon: ImageVector) {
    SEARCH("Hledat", icon("search", "M168 112a56 56 0 1 1-56-56a56 56 0 0 1 56 56m61.66 117.66a8 8 0 0 1-11.32 0l-50.06-50.07a88 88 0 1 1 11.32-11.31l50.06 50.06a8 8 0 0 1 0 11.32M112 184a72 72 0 1 0-72-72a72.08 72.08 0 0 0 72 72")),
    HOME("Domů", icon("home", "M224 120v96a8 8 0 0 1-8 8h-56a8 8 0 0 1-8-8v-52a4 4 0 0 0-4-4h-40a4 4 0 0 0-4 4v52a8 8 0 0 1-8 8H40a8 8 0 0 1-8-8v-96a16 16 0 0 1 4.69-11.31l80-80a16 16 0 0 1 22.62 0l80 80A16 16 0 0 1 224 120")),
    MOVIES("Filmy", icon("movies", "M216 104H102.09L210 75.51a8 8 0 0 0 5.68-9.84l-8.16-30a15.93 15.93 0 0 0-19.42-11.13L35.81 64.74a15.75 15.75 0 0 0-9.7 7.4a15.5 15.5 0 0 0-1.55 12L32 111.56V200a16 16 0 0 0 16 16h160a16 16 0 0 0 16-16v-88a8 8 0 0 0-8-8m-23.84-64l6 22.07L164.57 71l-28.13-16.28ZM77.55 70.27l28.12 16.24l-59.6 15.73l-6-22.08Z")),
    SERIES("Seriály", icon("series", "M216 64h-68.69l34.35-34.34a8 8 0 1 0-11.32-11.32L128 60.69L85.66 18.34a8 8 0 0 0-11.32 11.32L108.69 64H40a16 16 0 0 0-16 16v120a16 16 0 0 0 16 16h176a16 16 0 0 0 16-16V80a16 16 0 0 0-16-16m0 136H40V80h176zm-16-100v80a4 4 0 0 1-4 4H60a4 4 0 0 1-4-4v-80a4 4 0 0 1 4-4h136a4 4 0 0 1 4 4")),
    WATCHLIST("Chci vidět", icon("bookmark", "M184 32H72a16 16 0 0 0-16 16v176a8 8 0 0 0 12.24 6.78L128 193.43l59.77 37.35A8 8 0 0 0 200 224V48a16 16 0 0 0-16-16Z")),
    SETTINGS("Nastavení", icon("settings", "M32 80a8 8 0 0 1 8-8h37.17a28 28 0 0 1 53.66 0H216a8 8 0 0 1 0 16h-85.17a28 28 0 0 1-53.66 0H40a8 8 0 0 1-8-8m184 88h-21.17a28 28 0 0 0-53.66 0H40a8 8 0 0 0 0 16h101.17a28 28 0 0 0 53.66 0H216a8 8 0 0 0 0-16")),
    DIAGNOSTICS("Diagnostika", icon("info", "M128 24a104 104 0 1 0 104 104A104.11 104.11 0 0 0 128 24m-8 56a8 8 0 1 1 16 0a8 8 0 0 1-16 0m24 104h-32a8 8 0 0 1 0-16h8v-48h-8a8 8 0 0 1 0-16h24a8 8 0 0 1 8 8v56h8a8 8 0 0 1 0 16Z")),
    ACCOUNT("Účet", icon("account", "M230.93 220a8 8 0 0 1-6.93 4H32a8 8 0 0 1-6.92-12c15.23-26.33 38.7-45.21 66.09-54.16a72 72 0 1 1 73.66 0c27.39 8.95 50.86 27.83 66.09 54.16a8 8 0 0 1 .01 8")),
}

/**
 * Lišta vlevo. Sbalená ukazuje jen ikony, s fokusem se otevře přes obsah a ten se nepohne.
 * Leží přes obsah, cestu vpravo proto musí znát: podle polohy by ji Compose nenašel.
 * Fokus do ní vstoupí vždy na právě otevřené obrazovce.
 */
@Composable
internal fun Rail(section: Section, current: FocusRequester, content: FocusRequester, onOpenChange: (Boolean) -> Unit, onSelect: (Section) -> Unit) {
    var inside by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    // Při startu drží fokus lišta, než se načte obsah. Aby jen neproblikla, poprvé chvíli počká.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(inside) {
        if (inside && !settled) delay(800)
        open = inside
        if (inside) settled = true
    }
    val shade by animateFloatAsState(if (open) 1f else 0f, tween(200), label = "rail")
    Box(Modifier.fillMaxHeight().width(112.dp).background(Brush.horizontalGradient(0f to Vb.bg, .84f to Vb.bg, 1f to Color.Transparent)))
    Box(Modifier.fillMaxHeight().width(420.dp).graphicsLayer { alpha = shade }.background(Brush.horizontalGradient(0f to Vb.bg, .5f to Vb.bg, 1f to Color.Transparent)))
    Column(
        Modifier.fillMaxHeight().padding(start = Vb.edge, top = Vb.top, bottom = Vb.top)
            .onFocusChanged { if (inside != it.hasFocus) { settled = settled || inside; inside = it.hasFocus; onOpenChange(it.hasFocus) } }
            .focusProperties { onEnter = { current.requestFocus() } }.focusGroup(),
        Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.height(44.dp).padding(start = 9.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
            Image(PLAY, null, Modifier.size(26.dp), colorFilter = ColorFilter.tint(Vb.accent))
            Line("VBPlayer", Vb.t20, Modifier.graphicsLayer { alpha = shade })
        }
        Spacer(Modifier.height(24.dp))
        Section.entries.forEach {
            if (it == Section.SETTINGS) Spacer(Modifier.weight(1f))
            RailItem(it, it == section, open, (if (it == section) Modifier.focusRequester(current) else Modifier).focusProperties { right = content }) { onSelect(it) }
        }
    }
}

@Composable
private fun RailItem(item: Section, selected: Boolean, open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var on by remember { mutableStateOf(false) }
    val width by animateDpAsState(if (open) 188.dp else 44.dp, tween(200), label = "railItem")
    val color = if (on) Vb.onInk else if (selected) Vb.ink else Vb.ink2
    Box(
        modifier.height(44.dp).layout { item, limits ->
            // Šířka se čte až při rozvržení, animace tak nic neskládá znovu.
            val w = width.roundToPx()
            item.measure(limits.copy(minWidth = w, maxWidth = w)).run { layout(w, height) { place(0, 0) } }
        }.clip(RoundedCornerShape(22.dp)).onFocusChanged { on = it.isFocused }
            .background(if (on) Vb.ink else Color.Transparent)
            .press(onClick = onClick),
        Alignment.CenterStart,
    ) {
        if (selected && !on) Box(Modifier.padding(start = 3.dp).width(3.dp).height(14.dp).background(Vb.accent, RoundedCornerShape(2.dp)))
        Row(Modifier.padding(start = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            Image(item.icon, item.label, Modifier.size(20.dp).alpha(if (on || selected || open) 1f else .75f), colorFilter = ColorFilter.tint(color))
            if (open) Line(item.label, Vb.t16.copy(color = color, fontWeight = FontWeight.SemiBold))
        }
    }
}
