package app.vbplayer.backend.direct

/** Seriály, u kterých se hlídají nové díly: z historie, z pokračování a z Chci vidět. */
internal fun LocalState.followed(): Set<String> =
    (watched.values.sortedByDescending { it.at }.mapNotNull { it.card.seriesId } + upNext.keys + watchlist.filter { it.kind == "SERIES" }.map { it.id }).toSet()

private val ORDER = compareBy<SourceEpisode>({ it.season }, { it.episode })

/**
 * Porovná díly od zdroje s tím, co televize znala. Napoprvé si je jen zapamatuje.
 * Kdo měl seriál dokoukaný, tomu se nový díl vrátí do pokračování.
 */
internal fun LocalState.noticed(series: SourceTitle, episodes: List<SourceEpisode>, now: Long): LocalState {
    val last = episodes.maxWithOrNull(ORDER) ?: return this
    // Bez rozkoukaného dílu a bez dílu na řadě je seriál dokoukaný, poslední zhlédnutý byl tedy i poslední vydaný.
    val mine = watched.values.filter { it.card.seriesId == series.id }
    val done = mine.takeIf { series.id !in upNext && it.isNotEmpty() && it.all { w -> w.finished } }?.map { it.card }?.maxWithOrNull(compareBy({ it.season }, { it.number }))
    val old = this.episodes[series.id]
    val season = old?.season ?: done?.season; val number = old?.number ?: done?.number
    fun SourceEpisode.after(s: Int, n: Int) = this.season > s || this.season == s && episode > n
    val grew = season != null && number != null && last.after(season, number)
    val next = done?.takeIf { grew }?.let { d -> episodes.filter { it.after(d.season, d.number) }.minWithOrNull(ORDER) }
    return copy(
        episodes = this.episodes + (series.id to LastEpisode(last.season, last.episode, now, grew || old?.fresh == true)),
        upNext = if (next == null) upNext else upNext + (series.id to UpNext(next.toCard(series).toStored(), now)),
    )
}

/** Divák seriál otevřel nebo pustil, upozornění splnilo účel. */
internal fun LocalState.looked(series: String): LocalState =
    episodes[series]?.takeIf { it.fresh }?.let { copy(episodes = episodes + (series to it.copy(fresh = false))) } ?: this

/** Sloučí zálohu s tím, co v televizi je. Nic nesmaže, u stejného titulu platí novější záznam. */
internal fun LocalState.merged(other: LocalState): LocalState {
    fun <T> join(a: Map<String, T>, b: Map<String, T>, at: (T) -> Long) = (a.keys + b.keys).associateWith { k -> listOfNotNull(a[k], b[k]).maxBy(at) }
    val seen = join(watched, other.watched) { it.at }
    return copy(
        watched = seen,
        upNext = join(upNext, other.upNext) { it.at },
        watchlist = (watchlist + other.watchlist).distinctBy { it.id },
        episodes = join(episodes, other.episodes) { it.at },
    )
}
