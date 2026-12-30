package app.vbplayer.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import app.vbplayer.contract.ErrorCode

/** Barvy, písmo a rozměry z designové příručky. */
internal object Vb {
    val bg = Color(0xFF050505)
    val surface1 = Color(0xFF141416)
    val surface2 = Color(0xFF242428)
    val ink = Color(0xFFF5F5F7)
    val ink2 = Color(0xFFBDBDC5)
    val accent get() = Look.accent.color
    val good = Color(0xFF30D158)
    val mid = Color(0xFFFFD60A)
    val onInk = Color(0xFF0A0A0A)

    /** Levý okraj obsahu a okraje bezpečné plochy. */
    val left = 112.dp
    val edge = 48.dp
    val top = 27.dp

    val t40 = TextStyle(ink, 40.sp, FontWeight.ExtraBold, letterSpacing = (-1).sp, lineHeight = 42.sp)
    val t28 = TextStyle(ink, 28.sp, FontWeight.ExtraBold, letterSpacing = (-0.5).sp, lineHeight = 31.sp)
    val t20 = TextStyle(ink, 20.sp, FontWeight.SemiBold, lineHeight = 25.sp)
    val t16 = TextStyle(ink2, 16.sp, FontWeight.Medium, lineHeight = 23.sp)
    val t14 = TextStyle(ink2, 14.sp, FontWeight.Medium, lineHeight = 18.sp)
}

@Composable
internal fun Line(text: String, style: TextStyle, modifier: Modifier = Modifier, maxLines: Int = 1) =
    Text(text, modifier, style = style, maxLines = maxLines, overflow = TextOverflow.Ellipsis)

/** Výsledek akce pod formulářem. */
@Composable
internal fun Status(text: String, bad: Boolean, modifier: Modifier = Modifier.padding(top = 8.dp)) =
    Line(text, Vb.t14.copy(color = if (bad) Vb.mid else Vb.good), modifier, maxLines = 2)

@Composable
internal fun Pill(label: String, modifier: Modifier = Modifier, selected: Boolean = false, onClick: () -> Unit) {
    var on by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (on) 1.05f else 1f, tween(140), label = "pill")
    Box(
        modifier.graphicsLayer { scaleX = scale; scaleY = scale }.onFocusChanged { on = it.isFocused }
            .background(if (on) Vb.ink else Vb.surface2, RoundedCornerShape(22.dp))
            .border(2.dp, if (selected && !on) Vb.ink2 else Color.Transparent, RoundedCornerShape(22.dp))
            .press(onClick = onClick).height(44.dp).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { Line(label, Vb.t16.copy(color = if (on) Vb.onInk else Vb.ink, fontWeight = FontWeight.SemiBold)) }
}

/** Chyba přes celou obrazovku. Fokus má rovnou tlačítko. */
@Composable
internal fun ErrorState(code: ErrorCode, message: Pair<String, String> = messageFor(code), onRetry: () -> Unit) {
    val focus = remember { FocusRequester() }
    val (title, hint) = message
    Column(Modifier.padding(start = Vb.left, top = 150.dp, end = Vb.edge)) {
        Line(title, Vb.t28)
        Line(hint, Vb.t16, Modifier.padding(top = 10.dp, bottom = 22.dp), maxLines = 2)
        Pill("Zkusit znovu", Modifier.focusRequester(focus), onClick = onRetry)
    }
    LaunchedEffect(code) { focus.requestFocus() }
}

@Composable
internal fun Spinner(modifier: Modifier = Modifier) {
    val angle by rememberInfiniteTransition(label = "spin").animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "spin")
    Canvas(modifier.size(48.dp)) {
        val stroke = Stroke(4.dp.toPx(), cap = StrokeCap.Round)
        drawArc(Vb.ink.copy(alpha = .25f), 0f, 360f, false, style = stroke)
        drawArc(Vb.ink, angle, 90f, false, style = stroke)
    }
}
