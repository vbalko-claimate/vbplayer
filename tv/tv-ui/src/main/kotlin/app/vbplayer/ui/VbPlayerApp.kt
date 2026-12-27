package app.vbplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/** Prázdná aplikace z etapy 0. Obrazovky přijdou v etapě 4, rozměry určuje příručka. */
@Composable
fun VbPlayerApp() {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF050505))
            .padding(horizontal = 48.dp, vertical = 27.dp),
    ) {
        Text("VBPlayer", color = Color(0xFFF5F5F7), fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
    }
}
