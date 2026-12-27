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

/** Vzhled aplikace v této televizi. */
internal object Look {
    private var prefs: SharedPreferences? = null
    var accent by mutableStateOf(Accent.ORANGE)
        private set

    fun load(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences("vbplayer.look", Context.MODE_PRIVATE)
        accent = Accent.entries.find { it.name == prefs?.getString("accent", null) } ?: Accent.ORANGE
    }

    fun choose(value: Accent) { accent = value; prefs?.edit()?.putString("accent", value.name)?.apply() }
}
