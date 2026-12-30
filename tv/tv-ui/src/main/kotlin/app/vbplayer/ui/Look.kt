package app.vbplayer.ui

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** Barva průběhu a vybrané položky. Na černém pozadí mají všechny kontrast aspoň 4,5 : 1. */
internal enum class Accent(val label: String, val color: Color) {
    ORANGE("Oranžová", Color(0xFFFF5A36)),
    YELLOW("Žlutá", Color(0xFFFFC02E)),
    GREEN("Zelená", Color(0xFF34C77B)),
    BLUE("Modrá", Color(0xFF4DA3FF)),
    PURPLE("Fialová", Color(0xFFB98CFF)),
    PINK("Růžová", Color(0xFFFF6FA8)),
}

/** Písmo titulků. */
internal enum class SubtitleSize(val label: String, val sp: Int) { SMALL("Menší", 21), NORMAL("Normální", 26), LARGE("Větší", 33), HUGE("Největší", 42) }

/** Vzhled aplikace v této televizi. */
internal object Look {
    private var prefs: SharedPreferences? = null
    var accent by mutableStateOf(Accent.ORANGE)
        private set
    var subtitles by mutableStateOf(SubtitleSize.NORMAL)
        private set

    fun load(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences("vbplayer.look", Context.MODE_PRIVATE)
        accent = Accent.entries.find { it.name == prefs?.getString("accent", null) } ?: Accent.ORANGE
        subtitles = SubtitleSize.entries.find { it.name == prefs?.getString("subtitles", null) } ?: SubtitleSize.NORMAL
    }

    fun choose(value: Accent) { accent = value; prefs?.edit()?.putString("accent", value.name)?.apply() }
    fun choose(value: SubtitleSize) { subtitles = value; prefs?.edit()?.putString("subtitles", value.name)?.apply() }
}
