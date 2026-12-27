package app.vbplayer.contract

import java.util.Locale

/** Český název jazyka pro diváka, u neznámého kódu kód sám. */
fun languageName(iso: String): String {
    val cs = Locale.forLanguageTag("cs")
    return Locale.forLanguageTag(iso).getDisplayLanguage(cs).ifBlank { iso }.replaceFirstChar { it.titlecase(cs) }
}
