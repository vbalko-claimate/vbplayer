package app.vbplayer.ui

import app.vbplayer.contract.ErrorCode
import app.vbplayer.contract.Progress
import app.vbplayer.contract.Quality
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.TitleKind

/** Nadpis a rada pro diváka. Bez technických kódů. */
internal fun messageFor(code: ErrorCode): Pair<String, String> = when (code) {
    ErrorCode.OFFLINE -> "Televize není připojená k internetu" to "Zkontrolujte Wi-Fi nebo kabel. Jakmile bude síť, zkuste to znovu."
    ErrorCode.TIMEOUT -> "Zdroj neodpovídá" to "Trvá to déle než obvykle."
    ErrorCode.SERVICE_DOWN -> "Zdroj je nedostupný" to "Na vaší straně je vše v pořádku. Zkuste to za chvíli."
    ErrorCode.AUTH_REQUIRED -> "Nejdřív se přihlaste ke zdroji" to "Tenhle obsah vyžaduje účet ke zdroji."
    ErrorCode.AUTH_FAILED -> "Údaje ke zdroji nesedí" to "Zkontrolujte je v nastavení."
    ErrorCode.SOURCE_DENIED -> "Zdroj odmítl přístup" to "Zkontrolujte svůj účet ke zdroji."
    ErrorCode.SUBSCRIPTION_ENDED -> "Předplatné u zdroje skončilo" to "Prodlužte si ho na webu zdroje a pak to zkuste znovu."
    ErrorCode.RATE_LIMITED -> "Příliš mnoho dotazů" to "Zkuste to za chvíli."
    ErrorCode.NOT_FOUND -> "Titul už není v nabídce" to ""
    ErrorCode.NO_STREAM -> "Titul teď nejde přehrát" to "Zdroj videa není dostupný. Ostatní tituly fungují."
    ErrorCode.UNSUPPORTED -> "Tuhle funkci zdroj neumí" to ""
    ErrorCode.INTERNAL -> "Něco se pokazilo" to "Zkuste to prosím znovu."
}

/**
 * Totéž pro přehrávač. Zdroj často neřekne, proč video nedal, a u přihlášeného diváka to bývá skončeným předplatným.
 * Jistě to nevíme, proto jen rada.
 */
internal fun playbackMessage(code: ErrorCode, signedIn: Boolean): Pair<String, String> = when {
    signedIn && code in setOf(ErrorCode.NO_STREAM, ErrorCode.SERVICE_DOWN, ErrorCode.SOURCE_DENIED) ->
        messageFor(code).first to "Pokud se to opakuje i u jiných titulů, zkontrolujte na webu zdroje, jestli vám neskončilo předplatné."
    else -> messageFor(code)
}

/** 4:05 nebo 1:04:05 */
internal fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    val rest = "%02d".format(s % 60)
    return if (s >= 3600) "${s / 3600}:${"%02d".format(s / 60 % 60)}:$rest" else "${s / 60}:$rest"
}

internal fun length(ms: Long): String {
    val m = (ms + 30_000) / 60_000
    return listOfNotNull("${m / 60} h".takeIf { m >= 60 }, "${m % 60} min".takeIf { m % 60 > 0 || m < 60 }).joinToString(" ")
}

internal fun qualityName(q: Quality) = when (q) { Quality.SD -> "SD"; Quality.HD -> "HD"; Quality.FHD -> "Full HD"; Quality.UHD -> "4K" }

internal fun seasons(n: Int) = "$n " + if (n in 1..4) "série" else "sérií"

internal fun episodeName(t: TitleCard) = t.episode?.let { "${it.season}. série, ${it.number}. díl" }

internal fun facts(t: TitleCard): String = listOfNotNull(
    when (t.kind) { TitleKind.SERIES -> "Seriál"; TitleKind.MOVIE -> "Film"; TitleKind.EPISODE -> episodeName(t) },
    t.year?.toString(),
    if (t.kind == TitleKind.SERIES) t.seasonCount?.let(::seasons) else t.durationMs?.let(::length),
).joinToString("  ·  ")

internal fun fraction(t: TitleCard): Float? = (t.progress as? Progress.Partial)?.takeIf { it.durationMs > 0 }?.let { (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f) }

internal fun remaining(p: Progress.Partial) = "zbývá ${length(p.durationMs - p.positionMs)}"

/** Nenápadně vedle nadpisu, když je obsah z mezipaměti. */
internal const val STALE = "Zdroj neodpovídá, ukazuji uložený seznam"
