package app.vbplayer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.vbplayer.contract.LibraryPort

/** Televize nemá kam soubor uložit, proto jde záloha přes telefon. */
@Composable
internal fun BackupScreen(library: LibraryPort, onBack: () -> Unit) {
    var address by remember { mutableStateOf<String?>("") }
    var said by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    val focus = remember { FocusRequester() }
    DisposableEffect(library) {
        val server = BackupServer(library) { text, bad -> said = text to bad }
        address = server.start()
        onDispose { server.stop() }
    }
    LaunchedEffect(Unit) { focus.requestWhenReady() }
    Row(Modifier.fillMaxSize().padding(start = Vb.left, end = Vb.edge, top = Vb.top), Arrangement.spacedBy(48.dp)) {
        Column(Modifier.width(430.dp)) {
            Line("Záloha historie a Chci vidět", Vb.t28)
            if (address == null) Line("Televize není připojená k domácí síti. Připojte ji k Wi-Fi a otevřete zálohu znovu.", Vb.t16, Modifier.padding(top = 14.dp), maxLines = 3)
            else for (step in listOf(
                "1.  Připojte telefon ke stejné Wi-Fi jako televizi.",
                "2.  Namiřte fotoaparát na kód a otevřete odkaz.",
                "3.  V telefonu zálohu stáhněte, nebo ji nahrajte zpátky.",
            )) Line(step, Vb.t16.copy(color = Vb.ink), Modifier.padding(top = 14.dp), maxLines = 2)
            Line("Přihlašovací údaje v záloze nejsou. Obnovení nic nesmaže, jen přidá, co chybí. Nechte tuhle obrazovku otevřenou, dokud není hotovo.", Vb.t14, Modifier.padding(top = 18.dp, bottom = 18.dp), maxLines = 4)
            Pill("Zpět", Modifier.focusRequester(focus), onClick = onBack)
            said?.let { (text, bad) -> Status(text, bad, Modifier.padding(top = 14.dp)) }
        }
        address?.takeIf { it.isNotEmpty() }?.let { url ->
            val qr = remember(url) { qrBitmap(url, 480) }
            Column(Modifier.padding(top = 6.dp).width(240.dp)) {
                if (qr != null) Box(Modifier.size(240.dp).background(Color.White, RoundedCornerShape(12.dp)).padding(8.dp)) { Image(qr, "QR kód s odkazem na zálohu", Modifier.fillMaxSize()) }
                Line(url.removePrefix("http://"), Vb.t14, Modifier.padding(top = 10.dp), maxLines = 2)
            }
        }
    }
}
