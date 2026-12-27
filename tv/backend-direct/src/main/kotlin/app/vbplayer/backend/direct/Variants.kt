package app.vbplayer.backend.direct

import app.vbplayer.contract.Language
import app.vbplayer.contract.PlaybackPreferences
import app.vbplayer.contract.Quality
import app.vbplayer.contract.Variant

/** Kvalita z rozměrů obrazu. Platí vyšší výsledek, protože širokoúhlý film má nižší výšku. */
internal fun qualityOf(width: Int?, height: Int?): Quality? {
    val byHeight = height?.let { if (it >= 2160) Quality.UHD else if (it >= 1080) Quality.FHD else if (it >= 720) Quality.HD else Quality.SD }
    val byWidth = width?.let { if (it >= 3840) Quality.UHD else if (it >= 1920) Quality.FHD else if (it >= 1280) Quality.HD else Quality.SD }
    return listOfNotNull(byHeight, byWidth).maxOrNull()
}

/** Volba pro diváka a soubor, ze kterého se bude hrát. */
internal data class Option(val variant: Variant, val file: StreamVariant)

/** Soubor s více jazyky dá jednu volbu za každý jazyk. Bez výběru kvality zbude za jazyk první soubor. */
internal fun optionsOf(files: List<StreamVariant>, caps: AdapterCapabilities): List<Option> {
    val all = files.flatMap { file ->
        val languages = file.audioLanguages.takeIf { caps.audioLanguages && it.isNotEmpty() } ?: listOf(null)
        languages.map { l -> Option(Variant("${file.id}~${l.orEmpty()}", l?.let(::Language), qualityOf(file.width, file.height), file.qualityLabel), file) }
    }
    return if (caps.qualitySelection) all else all.distinctBy { it.variant.audio }
}

/** Nejdřív jazyk podle nastavení, potom nejlepší kvalita do limitu. Neznámá kvalita jen z nouze. */
internal fun choose(options: List<Option>, prefs: PlaybackPreferences): Option {
    val language = prefs.audioOrder.firstOrNull { l -> options.any { it.variant.audio == l } }
    val pool = if (language != null) options.filter { it.variant.audio == language } else options
    val known = pool.filter { it.variant.quality != null }
    return known.filter { it.variant.quality!! <= prefs.maxQuality }.maxByOrNull { it.variant.quality!! }
        ?: known.minByOrNull { it.variant.quality!! }
        ?: pool.first()
}
