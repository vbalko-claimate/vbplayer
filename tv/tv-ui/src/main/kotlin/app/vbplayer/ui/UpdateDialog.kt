package app.vbplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/** Modální dotaz na novou verzi. Po potvrzení stáhne APK a otevře systémovou instalaci. */
@Composable
internal fun UpdateDialog(update: OtaUpdate, ota: OtaManager, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var bad by remember { mutableStateOf(false) }
    val confirm = remember { FocusRequester() }

    LaunchedEffect(Unit) { confirm.requestWhenReady() }

    // Při stahování Zpět nic nedělá, ale nesmí propadnout na obrazovku pod oknem.
    Dialog("Nová verze VBPlayer", onBack = { if (!busy) onDismiss() }) {
        Line("Je k dispozici verze ${update.versionName}. Chcete ji stáhnout a nainstalovat?", Vb.t16, Modifier.padding(top = 10.dp, bottom = 4.dp), maxLines = 2)
        Line("Po stažení potvrďte instalaci na obrazovce.", Vb.t14, Modifier.padding(bottom = 6.dp), maxLines = 2)
        message?.let { Status(it, bad, Modifier.padding(bottom = 6.dp)) }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Pill(if (busy) "Stahuji…" else "Aktualizovat", Modifier.focusRequester(confirm)) {
                if (busy) return@Pill
                scope.launch {
                    busy = true; message = null; bad = false
                    when (val result = ota.downloadAndInstall(context, update)) {
                        OtaInstall.Started -> onDismiss()
                        OtaInstall.NeedsPermission -> {
                            bad = true
                            message = "Povolte instalaci aplikací z neznámých zdrojů a zkuste to znovu."
                            ApkInstaller.openPermissionSettings(context)
                        }
                        is OtaInstall.Failed -> { bad = true; message = result.message }
                    }
                    busy = false
                }
            }
            Pill("Později") { if (!busy) onDismiss() }
        }
    }
}

/** Instalace se po potvrzení nepovedla. Systém to sám neukáže. */
@Composable
internal fun InstallFailedDialog(message: String, onDismiss: () -> Unit) {
    val close = remember { FocusRequester() }
    LaunchedEffect(Unit) { close.requestWhenReady() }
    Dialog("Aktualizace se nenainstalovala", onDismiss) {
        Line(message, Vb.t16, Modifier.padding(top = 10.dp, bottom = 16.dp), maxLines = 3)
        Pill("Zavřít", Modifier.focusRequester(close), onClick = onDismiss)
    }
}

@Composable
private fun Dialog(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .78f)).modal(), contentAlignment = Alignment.Center) {
        Column(Modifier.width(600.dp).background(Vb.surface1, RoundedCornerShape(16.dp)).padding(horizontal = 30.dp, vertical = 26.dp)) {
            Line(title, Vb.t28)
            content()
        }
    }
}
