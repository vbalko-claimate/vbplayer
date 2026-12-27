package app.vbplayer.ui

import kotlinx.coroutines.flow.StateFlow

/** Rozkoukané tituly na domovské obrazovce televize. Umí to jen televize, ne telefon. */
interface HomeRow {
    val shown: StateFlow<Boolean>
    fun show(on: Boolean)
}
