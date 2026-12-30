package app.vbplayer.ui

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextOutput
import java.util.ArrayList

/** Titulky ukazuje o [shiftMs] později, záporné dřív. Platí pro titulky v souboru i přiložené a mění se za běhu. */
@OptIn(UnstableApi::class)
internal class ShiftingRenderers(context: Context) : DefaultRenderersFactory(context) {
    @Volatile var shiftMs = 0L

    override fun buildTextRenderers(context: Context, output: TextOutput, outputLooper: Looper, extensionRendererMode: Int, out: ArrayList<Renderer>) {
        val made = ArrayList<Renderer>()
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, made)
        made.mapTo(out) { Shifted(it) }
    }

    private inner class Shifted(renderer: Renderer) : ForwardingRenderer(renderer) {
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) = super.render(positionUs - shiftMs * 1000, elapsedRealtimeUs)
        // Opožděné titulky by jinak na konci filmu nikdy neskončily a s nimi ani film.
        override fun isEnded() = super.isEnded() || shiftMs > 0 && hasReadStreamToEnd()
    }
}

/** „0,5 s později“ */
internal fun shiftName(ms: Long) = if (ms == 0L) "žádný" else "%.1f s ".format(java.util.Locale.ROOT, kotlin.math.abs(ms) / 1000.0).replace('.', ',') + if (ms > 0) "později" else "dřív"
