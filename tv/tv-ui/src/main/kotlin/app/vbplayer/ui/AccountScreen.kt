package app.vbplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.vbplayer.contract.ErrorCode
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.SessionPort
import app.vbplayer.contract.SessionState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun AccountScreen(session: SessionPort) {
    val state by session.state.collectAsState()
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    /** Výsledek poslední akce: text a jestli je to chyba. */
    var message by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var showPassword by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }

    fun send(action: suspend (String, CharArray) -> Outcome<Unit>, onOk: () -> Unit) {
        if (busy) return
        val chars = pass.toCharArray()
        scope.launch {
            busy = true; message = null
            when (val o = action(user, chars)) {
                is Outcome.Ok -> onOk()
                is Outcome.Failed -> message = (if (o.error.code == ErrorCode.AUTH_FAILED) "Jméno nebo heslo nesedí" else messageFor(o.error.code).first) to true
            }
            busy = false
        }
    }
    val submit = { send(session::signIn) { pass = "" } }

    // Po přihlášení i odhlášení zmizí prvek, na kterém výběr stál.
    LaunchedEffect(state) { first.requestWhenReady() }

    Column(Modifier.fillMaxSize().padding(start = Vb.left, end = Vb.edge, top = Vb.top)) {
        Line("Účet ke zdroji", Vb.t28)
        when (val s = state) {
            is SessionState.SignedIn -> {
                Line("Přihlášen jako ${s.displayName}", Vb.t20, Modifier.padding(top = 16.dp))
                Line("Přihlašovací údaje zůstávají jen v této televizi a jsou uložené šifrovaně.", Vb.t16, Modifier.padding(top = 6.dp, bottom = 18.dp), maxLines = 2)
                Pill(if (busy) "Odhlašuji…" else "Odhlásit se", Modifier.focusRequester(first)) {
                    if (!busy) scope.launch { busy = true; session.signOut(); busy = false; message = null }
                }
            }
            SessionState.Guest -> {
                Line("Bez účtu fungují volně dostupné streamy. Přihlaste se pro obsah, který účet vyžaduje.", Vb.t16, Modifier.padding(top = 6.dp, bottom = 14.dp), maxLines = 2)
                TextInput("Uživatelské jméno", user, { user = it }, modifier = Modifier.focusRequester(first))
                TextInput("Heslo", pass, { pass = it }, password = true, visible = showPassword, onDone = submit, onToggleVisibility = { showPassword = !showPassword }, modifier = Modifier.padding(top = 10.dp))
                message?.let { (text, bad) -> Status(text, bad, Modifier.padding(top = 6.dp)) }
                Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill(if (busy) "Ověřuji…" else "Přihlásit se", onClick = submit)
                    Pill("Ověřit údaje") { send(session::verify) { message = "Údaje jsou platné." to false } }
                }
            }
        }
    }
}

/** Textové pole, ze kterého se dá odejít šipkami. U hesla může mít vpravo oko. */
@Composable
internal fun TextInput(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    width: Dp = 460.dp,
    password: Boolean = false,
    visible: Boolean = false,
    onDone: (() -> Unit)? = null,
    onToggleVisibility: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var on by remember { mutableStateOf(false) }
    var eyeOn by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val eyeFocus = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    Column(modifier) {
        Line(label, Vb.t14, Modifier.padding(bottom = 5.dp))
        Box(
            Modifier.width(width).height(46.dp)
                .background(Vb.surface1, RoundedCornerShape(8.dp))
                .border(if (on || eyeOn) 2.dp else 0.dp, if (on || eyeOn) Vb.ink else Color.Transparent, RoundedCornerShape(8.dp))
                .padding(start = 14.dp, end = if (onToggleVisibility != null) 6.dp else 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = Vb.t20,
                cursorBrush = SolidColor(Vb.ink),
                visualTransformation = if (password && !visible) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else KeyboardType.Text, autoCorrectEnabled = false, imeAction = if (onDone != null) ImeAction.Done else ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { focus.moveFocus(FocusDirection.Down) }, onDone = { defaultKeyboardAction(ImeAction.Done); onDone?.invoke() }),
                // Pole si šipky nahoru a dolů nechává pro kurzor, z ovladače by z něj nešlo odejít.
                modifier = Modifier.fillMaxWidth().padding(end = if (onToggleVisibility != null) 36.dp else 0.dp)
                    .focusRequester(fieldFocus)
                    .onFocusChanged { on = it.isFocused }
                    .onPreviewKeyEvent {
                        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (it.key) {
                            Key.DirectionUp -> { focus.moveFocus(FocusDirection.Up); true }
                            Key.DirectionDown -> {
                                if (onToggleVisibility != null) eyeFocus.requestFocus() else focus.moveFocus(FocusDirection.Down)
                                true
                            }
                            else -> false
                        }
                    },
            )
            if (onToggleVisibility != null) {
                Box(
                    Modifier.align(Alignment.CenterEnd).size(36.dp)
                        .focusRequester(eyeFocus)
                        .onFocusChanged { eyeOn = it.isFocused }
                        .background(if (eyeOn) Vb.surface2 else Color.Transparent, RoundedCornerShape(18.dp))
                        .press(onClick = onToggleVisibility)
                        .onPreviewKeyEvent {
                            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (it.key) {
                                Key.DirectionUp -> { fieldFocus.requestFocus(); true }
                                Key.DirectionDown -> { focus.moveFocus(FocusDirection.Down); true }
                                else -> false
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { EyeGlyph(visible) }
            }
        }
    }
}

@Composable
private fun EyeGlyph(visible: Boolean) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width; val h = size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val eye = Path().apply {
            moveTo(w * 0.08f, h * 0.5f)
            cubicTo(w * 0.32f, h * 0.08f, w * 0.68f, h * 0.08f, w * 0.92f, h * 0.5f)
            cubicTo(w * 0.68f, h * 0.92f, w * 0.32f, h * 0.92f, w * 0.08f, h * 0.5f)
            close()
        }
        drawPath(eye, Vb.ink, style = stroke)
        if (visible) {
            drawCircle(Vb.ink, radius = w * 0.11f, center = Offset(w * 0.5f, h * 0.5f))
        } else {
            drawLine(Vb.ink, Offset(w * 0.16f, h * 0.15f), Offset(w * 0.84f, h * 0.85f), strokeWidth = 1.8.dp.toPx(), cap = StrokeCap.Round)
        }
    }
}
