package app.vbplayer.ui

import app.vbplayer.contract.Quality
import app.vbplayer.contract.Variant

/**
 * Pozná, že se video nestíhá načítat: třetí zadrhnutí během pěti minut, nebo jedno čekání delší než 12 s.
 * Jestli za to může síť, nebo zdroj, odtud poznat nejde.
 */
internal class StallWatch {
    private val stalls = ArrayDeque<Long>()
    private var stuckSince: Long? = null
    private var calmSince: Long? = null
    var slow = false; private set

    /** Obraz se zastavil sám uprostřed přehrávání. Posun a změna kvality se nepočítají. */
    fun stalled(now: Long) { stalls += now }

    /** Divák skočil jinam, čekání se počítá znovu. */
    fun jumped() { stuckSince = null }

    /** [stuck] = divák chce hrát a obraz stojí. */
    fun tick(now: Long, stuck: Boolean) {
        if (stuck) { stuckSince = stuckSince ?: now; calmSince = null } else { stuckSince = null; calmSince = calmSince ?: now }
        while (stalls.isNotEmpty() && now - stalls.first() > WINDOW_MS) stalls.removeFirst()
        if (!slow) slow = stalls.size >= 3 || stuckSince?.let { now - it >= LONG_WAIT_MS } == true
        else if (calmSince?.let { now - it >= CALM_MS } == true) restart()
    }

    fun restart() { stalls.clear(); stuckSince = null; calmSince = null; slow = false }

    private companion object { const val WINDOW_MS = 5 * 60_000L; const val LONG_WAIT_MS = 12_000L; const val CALM_MS = 20_000L }
}

/**
 * Nejlepší z horších kvalit ve stejném jazyce, nejvýš [atMost]. null = není na co přejít,
 * nebo zdroj kvalitu neuvádí a nedá se poznat, co je horší.
 */
internal fun lighterVariant(variants: List<Variant>, selectedId: String, atMost: Quality? = null): Variant? {
    val now = variants.find { it.id == selectedId } ?: return null
    val quality = now.quality ?: return null
    if (atMost != null && quality <= atMost) return null
    return variants.filter { v -> v.audio == now.audio && v.quality?.let { it < quality && (atMost == null || it <= atMost) } == true }.maxByOrNull { it.quality!! }
}
