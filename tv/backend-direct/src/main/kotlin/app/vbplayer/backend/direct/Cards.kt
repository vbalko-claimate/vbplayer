package app.vbplayer.backend.direct

import app.vbplayer.contract.Artwork
import app.vbplayer.contract.EpisodeRef
import app.vbplayer.contract.Progress
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.TitleId
import app.vbplayer.contract.TitleKind

internal fun SourceTitle.toCard(seasonCount: Int? = null) = TitleCard(
    id = TitleId(id),
    kind = if (type == SourceType.SERIES) TitleKind.SERIES else TitleKind.MOVIE,
    title = title,
    year = year,
    synopsis = description,
    art = Artwork(posterUrl, backdropUrl),
    durationMs = durationSeconds?.let { it * 1000L },
    seasonCount = seasonCount,
    genres = genres,
    rating = rating?.takeIf { it > 0.0 && it <= 10.0 },
)

internal fun SourceEpisode.toCard(series: SourceTitle) = TitleCard(
    id = TitleId(id),
    kind = TitleKind.EPISODE,
    title = series.title,
    year = series.year,
    synopsis = description ?: series.description,
    art = Artwork(series.posterUrl, series.backdropUrl, stillUrl),
    durationMs = durationSeconds?.let { it * 1000L },
    genres = series.genres,
    rating = series.rating?.takeIf { it > 0.0 && it <= 10.0 },
    episode = EpisodeRef(TitleId(seriesId), season, episode, title),
)

internal fun TitleCard.toStored() = StoredCard(
    id.raw, kind.name, title, year, synopsis, art.poster, art.backdrop, art.still, durationMs, seasonCount, genres, rating,
    episode?.seriesId?.raw, episode?.season ?: 0, episode?.number ?: 0, episode?.name,
)

internal fun StoredCard.toCard() = TitleCard(
    id = TitleId(id),
    kind = TitleKind.valueOf(kind),
    title = title,
    year = year,
    synopsis = synopsis,
    art = Artwork(poster, backdrop, still),
    durationMs = durationMs,
    seasonCount = seasonCount,
    genres = genres,
    rating = rating,
    episode = seriesId?.let { EpisodeRef(TitleId(it), season, number, episodeName) },
)

/** Doplní, co o titulu ví jen tato televize. */
internal fun TitleCard.with(local: LocalState) = copy(
    progress = local.watched[id.raw]?.let { if (it.finished) Progress.Finished else Progress.Partial(it.positionMs, it.durationMs) } ?: Progress.None,
    newEpisode = local.episodes[episode?.seriesId?.raw ?: id.raw]?.fresh == true,
    watchlisted = kind != TitleKind.EPISODE && local.watchlist.any { it.id == id.raw },
)

/** Karta titulu, který televize zná z historie nebo ze seznamu. */
internal fun LocalState.cardOf(id: String): TitleCard? =
    (watched[id]?.card ?: upNext.values.firstOrNull { it.card.id == id }?.card ?: watchlist.firstOrNull { it.id == id })?.toCard()

/** Rozkoukané filmy a u každého seriálu jeden díl: rozkoukaný, jinak ten na řadě. Od naposledy sledovaného. */
internal fun LocalState.continuing(): List<TitleCard> {
    val (episodes, movies) = watched.values.partition { it.card.seriesId != null }
    val partial = episodes.filter { !it.finished }.groupBy { it.card.seriesId!! }.mapValues { (_, l) -> l.maxBy { it.at } }
    val series = (partial.keys + upNext.keys).map { id ->
        val open = partial[id]; val next = upNext[id]
        if (next == null || (open != null && open.at >= next.at)) open!!.card to open.at else next.card to next.at
    }
    return (series + movies.filter { !it.finished }.map { it.card to it.at }).sortedByDescending { it.second }.map { it.first.toCard().with(this) }
}

/** Doplní díl na řadě za dokoukaný [doneId]. Když mezitím divák seriál odebral nebo pustil jinde, nic nemění. */
internal fun LocalState.resolved(series: String, doneId: String, next: StoredCard?): LocalState {
    val waiting = upNext[series]?.takeIf { it.pending && it.card.id == doneId } ?: return this
    return copy(upNext = if (next == null) upNext - series else upNext + (series to UpNext(next, waiting.at)))
}

/** Dokoukané filmy a seriály, ve kterých už není v čem pokračovat. Díly samotné ne. Od posledního. */
internal fun LocalState.done(): List<TitleCard> {
    val (episodes, movies) = watched.values.filter { it.finished }.partition { it.card.seriesId != null }
    val open = continuing().mapNotNull { it.episode?.seriesId?.raw }
    val series = episodes.groupBy { it.card.seriesId!! }.filterKeys { it !in open }.map { (id, l) ->
        val last = l.maxBy { it.at }
        TitleCard(TitleId(id), TitleKind.SERIES, last.card.title, last.card.year, art = Artwork(last.card.poster, last.card.backdrop), genres = last.card.genres, rating = last.card.rating).with(this).copy(progress = Progress.Finished) to last.at
    }
    return (series + movies.map { it.card.toCard().with(this) to it.at }).sortedByDescending { it.second }.map { it.first }
}

/** Žánr, který divák sleduje nejčastěji. */
internal data class Taste(val type: SourceType, val genre: String)

/** Z historie a Chci vidět, seriál se počítá jednou. Jeden titul ještě vkus není. */
internal fun LocalState.taste(): Taste? = (watched.values.map { it.card } + watchlist).distinctBy { it.seriesId ?: it.id }
    .flatMap { c -> c.genres.distinct().map { Taste(if (c.kind == TitleKind.MOVIE.name) SourceType.MOVIE else SourceType.SERIES, it) } }
    .groupingBy { it }.eachCount().filterValues { it >= 2 }
    .entries.sortedWith(compareByDescending<Map.Entry<Taste, Int>> { it.value }.thenBy { it.key.genre }).firstOrNull()?.key

/** Titul nebo díl z něj už divák viděl, rozkoukal nebo má v Chci vidět. */
internal fun LocalState.knows(id: String) = id in watched || id in upNext || watched.values.any { it.card.seriesId == id } || watchlist.any { it.id == id }
