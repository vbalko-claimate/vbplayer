package app.vbplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.SourceEndpoints
import app.vbplayer.contract.SourceSettingsPort
import kotlinx.coroutines.launch

@Composable
internal fun SettingsScreen(settings: SourceSettingsPort?, ota: OtaManager, onUpdateFound: (OtaUpdate) -> Unit) {
    val context = LocalContext.current
    val version = remember { appVersion(context) }
    if (settings == null) {
        Column(Modifier.fillMaxSize().padding(start = Vb.left, end = Vb.edge, top = Vb.top)) {
            Line("Nastavení zdroje", Vb.t28)
            Line("Verze aplikace: $version", Vb.t14, Modifier.padding(top = 4.dp))
            Line("Tento zdroj nemá nastavitelné adresy API.", Vb.t16, Modifier.padding(top = 12.dp))
        }
        return
    }
    val scope = rememberCoroutineScope()
    val initial = remember(settings) { settings.endpoints.value }
    var metadata by remember(settings) { mutableStateOf(initial.metadataUrl) }
    var resolver by remember(settings) { mutableStateOf(initial.resolverUrl) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var bad by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }

    LaunchedEffect(Unit) { first.requestWhenReady() }

    fun validUrl(value: String) = Regex("^https?://[^\\s/]+(/.*)?$").matches(value.trim())

    fun submit(done: String, action: suspend () -> Outcome<Unit>) {
        if (busy) return
        scope.launch {
            busy = true
            when (val o = action()) {
                is Outcome.Ok -> {
                    settings.endpoints.value.let { metadata = it.metadataUrl; resolver = it.resolverUrl }
                    bad = false; message = done
                }
                is Outcome.Failed -> { bad = true; message = messageFor(o.error.code).first }
            }
            busy = false
        }
    }

    fun save() {
        if (busy) return
        val m = metadata.trim().trimEnd('/')
        val r = resolver.trim().trimEnd('/')
        if (validUrl(m) && validUrl(r)) submit("Uloženo") { settings.update(SourceEndpoints(m, r)) }
        else { bad = true; message = "Adresa musí začínat http:// nebo https://" }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Vb.left, end = Vb.edge, top = Vb.top, bottom = 40.dp)) {
        Line("Nastavení API zdroje", Vb.t28)
        Line("Verze aplikace: $version", Vb.t14, Modifier.padding(top = 4.dp))
        Line("Adresy, na kterých aplikace bere metadata a řeší přehrávání. Výchozí hodnoty jsou předvyplněné.", Vb.t16, Modifier.padding(top = 6.dp, bottom = 14.dp), maxLines = 2)
        TextInput("Adresa API metadat", metadata, { metadata = it }, 560.dp, modifier = Modifier.focusRequester(first))
        TextInput("Adresa API přehrávání (resolver)", resolver, { resolver = it }, 560.dp, modifier = Modifier.padding(top = 10.dp))
        message?.let { Status(it, bad) }
        Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(if (busy) "Ukládám…" else "Uložit", onClick = ::save)
            Pill("Obnovit výchozí") { submit("Obnoveny výchozí adresy", settings::reset) }
        }
        OtaSection(ota, onUpdateFound)
    }
}

/** OTA aktualizace: TV si z manifestu na síti stáhne nové APK a nabídne instalaci. */
@Composable
private fun OtaSection(ota: OtaManager, onUpdateFound: (OtaUpdate) -> Unit) {
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(ota.manifestUrl) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var bad by remember { mutableStateOf(false) }

    Column(Modifier.padding(top = 24.dp)) {
        Line("Aktualizace aplikace (OTA)", Vb.t20)
        Line("Výchozí je GitHub Releases tohoto projektu (API posledního vydání). Jde zadat i vlastní manifest update.json na síti. Instalaci potvrdíte ovladačem.", Vb.t14, Modifier.padding(top = 4.dp, bottom = 8.dp), maxLines = 2)
        TextInput("Adresa aktualizací (GitHub Releases API / update.json)", url, { url = it }, 560.dp)
        message?.let { Status(it, bad) }
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Pill(if (busy) "Kontroluji…" else "Zkontrolovat aktualizace") {
                if (busy) return@Pill
                ota.manifestUrl = url
                scope.launch {
                    busy = true; message = null; bad = false
                    when (val r = ota.check(url)) {
                        is OtaCheck.Available -> {
                            message = "K dispozici je nová verze ${r.update.versionName}"
                            bad = false
                            onUpdateFound(r.update)
                        }
                        OtaCheck.UpToDate -> { message = "Máte nejnovější verzi"; bad = false }
                        is OtaCheck.Failed -> { message = r.message; bad = true }
                    }
                    busy = false
                }
            }
        }
    }
}
