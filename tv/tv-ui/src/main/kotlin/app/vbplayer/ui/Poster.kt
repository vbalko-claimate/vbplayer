package app.vbplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.vbplayer.contract.Artwork
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.TitleKind
import coil3.compose.AsyncImage

/**
 * Obrázek přes celou kartu. Když chybí nebo se nestáhne, je místo něj název.
 * Podklad se kreslí jen do načtení: v mřížce je vidět přes dvacet karet a každá vrstva navíc na televizi zdržuje.
 */
@Composable
internal fun BoxScope.Cover(url: String?, title: String) {
    var broken by remember(url) { mutableStateOf(false) }
    var loaded by remember(url) { mutableStateOf(false) }
    val shape = RoundedCornerShape(8.dp)
    if (url != null && !broken) AsyncImage(
        url, null, Modifier.fillMaxSize().then(if (loaded) Modifier else Modifier.background(Vb.surface1, shape)).clip(shape),
        onSuccess = { loaded = true }, onError = { broken = true }, contentScale = ContentScale.Crop,
    )
    else Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Vb.surface2, Vb.surface1)), shape)) {
        Line(title, Vb.t16.copy(color = Vb.ink, fontWeight = FontWeight.Bold), Modifier.align(Alignment.BottomStart).padding(12.dp, 12.dp, 12.dp, 18.dp), maxLines = 4)
    }
}

/**
 * Stejný obrázek u tří a více různých titulů je náhradní obrázek zdroje. Vlastní karta s názvem řekne víc.
 * Co se jednou pozná, platí všude: v jiné řadě může být takový titul jen jeden.
 */
internal class StandIns {
    private val known = mutableSetOf<String>()

    fun clean(items: List<TitleCard>): List<TitleCard> {
        val titles = items.filter { it.kind != TitleKind.EPISODE }.distinctBy { it.id }
        for (urls in listOf(titles.mapNotNull { it.art.poster }, titles.mapNotNull { it.art.backdrop })) known += urls.groupingBy { it }.eachCount().filterValues { it >= 3 }.keys
        fun String?.real() = takeIf { it !in known }
        // Nedotčená karta zůstane táž, jinak by se při načtení další stránky překreslily všechny.
        return items.map { t -> Artwork(t.art.poster.real(), t.art.backdrop.real(), t.art.still.real()).let { if (it == t.art) t else t.copy(art = it) } }
    }

    companion object { val shared = StandIns() }
}
