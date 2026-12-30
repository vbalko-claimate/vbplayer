package app.vbplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.vbplayer.contract.Capability
import app.vbplayer.contract.Language
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.PlaybackPreferences
import app.vbplayer.contract.Quality
import app.vbplayer.contract.SourceEndpoints
import app.vbplayer.contract.SourceSettingsPort
import app.vbplayer.contract.TvBackend
import kotlinx.coroutines.launch

private val QUALITIES = listOf(Quality.UHD to "4K, potřebuje rychlé připojení", Quality.FHD to "Full HD, doporučeno", Quality.HD to "HD, pro pomalejší připojení", Quality.SD to "SD, úspora dat")
private val AUDIO = listOf(listOf("cs", "sk", "en") to "Čeština, pak slovenština", listOf("sk", "cs", "en") to "Slovenština, pak čeština", listOf("en", "cs", "sk") to "Angličtina, pak čeština")

private class Choices(val title: String, val back: FocusRequester, val options: List<Option>)

/** Co divák mění častěji, je nahoře. Adresy, kterým rozumí jen ten, kdo aplikaci instaloval, jsou pod Pokročilé. */
@Composable
internal fun SettingsScreen(backend: TvBackend, homeRow: HomeRow?, ota: OtaManager, onUpdateFound: (OtaUpdate) -> Unit) {
    var advanced by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var returned by remember { mutableStateOf(false) }
    var savedBefore by remember { mutableStateOf(false) }
    if (advanced) { BackHandler { advanced = false; returned = true }; return AdvancedSettings(backend.sourceSettings, ota, onUpdateFound) }
    if (saving) { val back = { saving = false; savedBefore = true }; BackHandler(onBack = back); return BackupScreen(backend.library, back) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val caps = backend.contract.capabilities
    val prefs by backend.preferences.playback.collectAsState()
    var panel by remember { mutableStateOf<Choices?>(null) }
    /** Zpráva patří pod řádek, který ji vyvolal. */
    var said by remember { mutableStateOf<Triple<String, String, Boolean>?>(null) }
    var sure by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val more = remember { FocusRequester() }
    val backup = remember { FocusRequester() }
    fun save(value: PlaybackPreferences) { scope.launch { backend.preferences.update(value) } }

    // První řádek závisí na tom, co zdroj umí. Nad ním je nadpis, proto se s ním odjede až nahoru.
    val scroll = rememberScrollState()
    val top = remember(caps) { listOf(Capability.QUALITY_SELECTION, Capability.AUDIO_TRACKS, Capability.SUBTITLES).firstOrNull { it in caps } }
    fun lead(c: Capability?) = if (c == top) Modifier.focusRequester(first).onFocusChanged { if (it.isFocused && Pointer.keys) scope.launch { scroll.animateScrollTo(0) } } else Modifier

    LaunchedEffect(Unit) { (if (savedBefore) backup else if (returned) more else first).requestWhenReady(); savedBefore = false; returned = false }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(start = Vb.left, end = Vb.edge, top = Vb.top, bottom = 40.dp).width(600.dp)) {
            Line("Nastavení", Vb.t28)
            Line("Nastavení, historie i účet zůstávají jen v této televizi.", Vb.t16, Modifier.padding(top = 4.dp))
            Head("Přehrávání")
            if (Capability.QUALITY_SELECTION in caps) {
                val self = remember { FocusRequester() }
                SettingRow("Nejvyšší kvalita", qualityName(prefs.maxQuality), lead(Capability.QUALITY_SELECTION).focusRequester(self)) { panel = Choices("Nejvyšší kvalita", self, QUALITIES.map { (q, label) -> Option(label, prefs.maxQuality == q) { save(prefs.copy(maxQuality = q)) } }) }
            }
            if (Capability.AUDIO_TRACKS in caps) {
                val self = remember { FocusRequester() }
                val now = prefs.audioOrder.map { it.iso }
                SettingRow("Jazyk zvuku", AUDIO.find { it.first == now }?.second ?: "Vlastní", lead(Capability.AUDIO_TRACKS).focusRequester(self)) { panel = Choices("Jazyk zvuku", self, AUDIO.map { (order, label) -> Option(label, order == now) { save(prefs.copy(audioOrder = order.map(::Language))) } }) }
            }
            if (Capability.SUBTITLES in caps) SettingRow("České titulky u cizího zvuku", onOff(prefs.subtitlesWhenForeign), lead(Capability.SUBTITLES)) { save(prefs.copy(subtitlesWhenForeign = !prefs.subtitlesWhenForeign)) }
            SettingRow("Přehrát další díl automaticky", onOff(prefs.autoplayNext), lead(null)) { save(prefs.copy(autoplayNext = !prefs.autoplayNext)) }

            Head("Vzhled")
            val colors = remember { FocusRequester() }
            SettingRow("Barva", Look.accent.label, Modifier.focusRequester(colors), swatch = Vb.accent) { panel = Choices("Barva", colors, Accent.entries.map { a -> Option(a.label, a == Look.accent) { Look.choose(a) } }) }
            homeRow?.let { row ->
                val shown by row.shown.collectAsState()
                SettingRow("Rozkoukané na domovské obrazovce televize", onOff(shown)) { row.show(!shown) }
            }

            Head("Data v této televizi")
            SettingRow("Záloha historie a Chci vidět", "Přes telefon", Modifier.focusRequester(backup)) { saving = true }
            // Smazat jde jen druhým stiskem, vrátit se to nedá.
            SettingRow(if (sure) "Opravdu vymazat historii?" else "Vymazat historii", if (sure) "Potvrďte OK" else "", Modifier.onFocusChanged { if (!it.isFocused) sure = false }) {
                if (!sure) sure = true else { sure = false; scope.launch { said = Triple("history", if (backend.library.clearHistory() is Outcome.Ok) "Historie vymazána. Chci vidět zůstalo." else "Historii se nepodařilo vymazat.", false) } }
            }
            said?.takeIf { it.first == "history" }?.let { Status(it.second, it.third, SAID) }
            SettingRow("Vymazat uložená data katalogu", "") { scope.launch { backend.catalog.clearCache(); said = Triple("cache", "Vymazáno. Seznamy se načtou znovu.", false) } }
            said?.takeIf { it.first == "cache" }?.let { Status(it.second, it.third, SAID) }

            Head("Aplikace")
            SettingRow(if (checking) "Kontroluji…" else "Zkontrolovat aktualizace", "Verze " + remember { appVersion(context) }) {
                if (!checking) scope.launch {
                    checking = true
                    said = when (val r = ota.check(ota.manifestUrl)) {
                        is OtaCheck.Available -> { onUpdateFound(r.update); Triple("update", "K dispozici je nová verze ${r.update.versionName}", false) }
                        OtaCheck.UpToDate -> Triple("update", "Máte nejnovější verzi", false)
                        is OtaCheck.Failed -> Triple("update", r.message, true)
                    }
                    checking = false
                }
            }
            said?.takeIf { it.first == "update" }?.let { Status(it.second, it.third, SAID) }
            SettingRow("Pokročilé", "Adresy zdroje a aktualizací", Modifier.focusRequester(more)) { advanced = true }
        }
        panel?.let { p -> PickPanel(p.title, null, p.options, 1) { p.back.requestFocus(); panel = null } }
    }
}

private val SAID = Modifier.padding(start = 16.dp, top = 2.dp, bottom = 6.dp)
private fun onOff(on: Boolean) = if (on) "Zapnuto" else "Vypnuto"

@Composable
private fun Head(text: String) = Line(text, Vb.t20, Modifier.padding(top = 20.dp, bottom = 8.dp))

@Composable
private fun SettingRow(label: String, value: String, modifier: Modifier = Modifier, swatch: Color? = null, onClick: () -> Unit) {
    var on by remember { mutableStateOf(false) }
    Row(
        modifier.padding(bottom = 6.dp).onFocusChanged { on = it.isFocused }.background(if (on) Vb.ink else Vb.surface1, RoundedCornerShape(10.dp))
            .press(onClick = onClick).fillMaxWidth().height(48.dp).padding(horizontal = 16.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Line(label, Vb.t16.copy(color = if (on) Vb.onInk else Vb.ink, fontWeight = FontWeight.SemiBold), Modifier.weight(1f))
        swatch?.let { Box(Modifier.size(18.dp).background(it, CircleShape)) }
        Line(value, Vb.t16.copy(color = if (on) Vb.onInk else Vb.ink2))
    }
}

@Composable
private fun AdvancedSettings(settings: SourceSettingsPort?, ota: OtaManager, onUpdateFound: (OtaUpdate) -> Unit) {
    if (settings == null) {
        Column(Modifier.fillMaxSize().padding(start = Vb.left, end = Vb.edge, top = Vb.top)) {
            Line("Pokročilé", Vb.t28)
            Line("Tento zdroj nemá nastavitelné adresy API.", Vb.t16, Modifier.padding(top = 12.dp))
            OtaSection(ota, onUpdateFound)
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
        Line("Pokročilé", Vb.t28)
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
