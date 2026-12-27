package app.vbplayer.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.vbplayer.contract.VbLog

/** Záznamy od nejnovějšího. Řádky výpisu chyby bez vlastního času patří k záznamu nad sebou. */
internal fun logEntries(text: String): List<String> = text.lines().filter { it.isNotBlank() }.fold(mutableListOf<String>()) { all, line ->
    if (all.isEmpty() || ENTRY.containsMatchIn(line)) all += line else all[all.lastIndex] += "\n" + line
    all
}.asReversed()
private val ENTRY = Regex("^\\d{4}-\\d{2}-\\d{2} ")

/** Záznam jde vybrat, aby se dal seznam ovladačem posouvat. Vybraný se ukáže celý. */
@Composable
private fun LogEntry(text: String) {
    var on by remember { mutableStateOf(false) }
    Line(
        text, Vb.t14.copy(fontFamily = FontFamily.Monospace, color = if (on) Vb.ink else Vb.ink2),
        Modifier.fillMaxWidth().onFocusChanged { on = it.isFocused }.background(if (on) Vb.surface2 else Color.Transparent, RoundedCornerShape(4.dp)).focusable().padding(horizontal = 6.dp, vertical = 2.dp),
        maxLines = if (on) 14 else 3,
    )
}

/** Poslední řádky logu ze souboru v zařízení; slouží k diagnostice chyb přímo v televizi. */
@Composable
internal fun DiagnosticsScreen() {
    val context = LocalContext.current
    val server = remember { DiagnosticsServer(context.applicationContext) }
    var serverInfo by remember { mutableStateOf<DiagnosticsServerInfo?>(null) }
    var serverError by remember { mutableStateOf<String?>(null) }
    var content by remember { mutableStateOf(VbLog.recent(300)) }
    var message by remember { mutableStateOf<String?>(null) }
    var canInstall by remember { mutableStateOf(ApkInstaller.canInstall(context)) }
    val first = remember { FocusRequester() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { canInstall = ApkInstaller.canInstall(context) }

    DisposableEffect(server) {
        val started = try { server.start() } catch (_: Exception) { null }
        serverInfo = started
        if (started == null) serverError = "HTTP server se nepodařilo spustit (zkontrolujte Wi-Fi)."
        onDispose {
            server.stop()
            serverInfo = null
        }
    }
    LaunchedEffect(Unit) { first.requestWhenReady() }
    val qr = remember(serverInfo?.mcpUrl) { serverInfo?.mcpUrl?.let { qrBitmap(it) } }

    Column(Modifier.fillMaxSize().padding(start = Vb.left, end = Vb.edge, top = Vb.top)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Line("Diagnostika", Vb.t28)
                Line("Verze aplikace: ${appVersion(context)}", Vb.t14, Modifier.padding(top = 4.dp), maxLines = 1)
                Line("Log: ${VbLog.directoryPath()}", Vb.t14, Modifier.padding(top = 2.dp), maxLines = 1)
                serverInfo?.let { info ->
                    Line("MCP (Claude): ${info.mcpUrl}", Vb.t14.copy(fontFamily = FontFamily.Monospace), Modifier.padding(top = 6.dp), maxLines = 2)
                    Line("Log na síti: ${info.logUrl}", Vb.t14, Modifier.padding(top = 2.dp), maxLines = 1)
                    Line("OTA push: POST ${info.pushUrl}", Vb.t14, Modifier.padding(top = 2.dp), maxLines = 1)
                    Line("Emulátor: adb forward tcp:${info.port} tcp:${info.port} → ${info.localMcpUrl}", Vb.t14, Modifier.padding(top = 2.dp), maxLines = 1)
                } ?: Line(serverError ?: "Spouštím HTTP server…", Vb.t14, Modifier.padding(top = 6.dp))
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Pill("Obnovit", Modifier.focusRequester(first)) { content = VbLog.recent(300); message = null }
                    Pill("Kopírovat log") {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        clipboard?.setPrimaryClip(ClipData.newPlainText("VBPlayer log", content))
                        message = "Log zkopírován do schránky"
                    }
                    Pill("Smazat log") { VbLog.clear(); content = VbLog.recent(300); message = "Log smazán" }
                    if (!canInstall) Pill("Povolit instalaci") { ApkInstaller.openPermissionSettings(context) }
                }
                message?.let { Status(it, bad = false, Modifier.padding(top = 6.dp)) }
            }
            if (qr != null) {
                Box(Modifier.size(116.dp).background(Color.White, RoundedCornerShape(6.dp)).padding(4.dp), Alignment.Center) {
                    Image(qr, contentDescription = "QR kód k MCP", modifier = Modifier.fillMaxSize())
                }
            }
        }
        val lines = remember(content) { logEntries(content) }
        if (lines.isEmpty()) {
            Line("Log je prázdný.", Vb.t16, Modifier.padding(top = 14.dp))
        } else {
            LazyColumn(Modifier.padding(top = 10.dp).fillMaxWidth().weight(1f)) {
                items(lines) { LogEntry(it) }
            }
        }
    }
}
