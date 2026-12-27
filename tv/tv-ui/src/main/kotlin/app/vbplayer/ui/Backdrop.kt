package app.vbplayer.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas as Drawing
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.transformations
import coil3.size.Scale
import coil3.size.Size
import coil3.toBitmap
import coil3.transform.Transformation
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

private val WIDTH = 720.dp
private val HEIGHT = 405.dp

/**
 * Obrázek vybraného titulu vpravo nahoře. Doleva a dolů přechází do pozadí, aby text i řady zůstaly čitelné.
 * Přechody jsou součástí obrázku: průhledné plochy v každém snímku slabá grafika televize nestíhá.
 */
@Composable
internal fun Backdrop(url: String?, strength: () -> Float = { 1f }) {
    val context = LocalContext.current
    val size = with(LocalDensity.current) { IntSize(WIDTH.roundToPx(), HEIGHT.roundToPx()) }
    var old by remember { mutableStateOf<ImageBitmap?>(null) }
    var now by remember { mutableStateOf<ImageBitmap?>(null) }
    val fade = remember { Animatable(1f) }
    suspend fun show(next: ImageBitmap?) {
        if (next == null && now == null) return
        old = now; now = next
        fade.snapTo(0f); fade.animateTo(1f, tween(200))
        old = null
    }
    LaunchedEffect(url, size) {
        if (url == null) return@LaunchedEffect show(null)
        val loading = async { load(context, url, size) }
        // Obrázek jiného titulu nesmí u nového popisu zůstat, když se ten jeho stahuje dlouho.
        val quick = withTimeoutOrNull(250) { loading.await() }
        if (quick == null) show(null)
        show(quick ?: loading.await())
    }
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.align(Alignment.TopEnd).size(WIDTH, HEIGHT)) {
            val area = IntSize(this.size.width.toInt(), this.size.height.toInt())
            old?.let { drawImage(it, dstSize = area, alpha = strength() * if (now == null) 1f - fade.value else 1f) }
            now?.let { drawImage(it, dstSize = area, alpha = strength() * fade.value) }
        }
    }
}

private suspend fun load(context: Context, url: String, size: IntSize): ImageBitmap? {
    val request = ImageRequest.Builder(context).data(url).size(size.width, size.height).scale(Scale.FILL).transformations(Shaded(size)).build()
    return (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toBitmap()?.asImageBitmap()
}

/** Ořízne obrázek na plochu a rovnou do něj nakreslí přechody. */
private class Shaded(private val area: IntSize) : Transformation() {
    override val cacheKey = "shaded-${area.width}x${area.height}"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = area.width.toFloat(); val h = area.height.toFloat()
        val out = Bitmap.createBitmap(area.width, area.height, Bitmap.Config.ARGB_8888)
        val scale = maxOf(w / input.width, h / input.height)
        val left = (w - input.width * scale) / 2; val top = (h - input.height * scale) / 2
        Drawing(out).apply {
            drawColor(Vb.bg.toArgb())
            drawBitmap(input, null, RectF(left, top, left + input.width * scale, top + input.height * scale), Paint(Paint.FILTER_BITMAP_FLAG))
            fun shade(x: Float, y: Float, vararg stops: Pair<Float, Color>) = drawRect(0f, 0f, w, h, Paint(Paint.DITHER_FLAG).apply {
                shader = LinearGradient(0f, 0f, x, y, IntArray(stops.size) { stops[it].second.toArgb() }, FloatArray(stops.size) { stops[it].first }, Shader.TileMode.CLAMP)
            })
            shade(w, 0f, 0f to Vb.bg, .35f to Vb.bg.copy(alpha = .85f), .55f to Vb.bg.copy(alpha = .55f), .9f to Vb.bg.copy(alpha = 0f))
            shade(0f, h, .35f to Vb.bg.copy(alpha = 0f), 1f to Vb.bg)
        }
        // V paměti grafiky, ať se při prvním vykreslení nic nekopíruje.
        val fast = out.copy(Bitmap.Config.HARDWARE, false) ?: return out
        out.recycle()
        return fast
    }
}
