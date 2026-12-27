package app.vbplayer

import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.tv.TvContract.WatchNextPrograms
import android.net.Uri
import app.vbplayer.contract.LibraryPort
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.Progress
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.TitleId
import app.vbplayer.contract.TitleKind
import app.vbplayer.contract.VbLog
import app.vbplayer.ui.HomeRow
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged

/** Jedna karta v řadě televize. [minute] je místo, kde divák skončil, [NEXT] = díl, který je teprve na řadě. */
internal data class Tile(val id: String, val minute: Long)
internal data class Placed(val row: Long, val tile: Tile)
internal const val NEXT = -1L
internal data class Changes(val drop: List<Long>, val add: List<String>)

/**
 * Co v řadě smazat a co přidat. Kartu, kterou divák z řady odebral, televize jen skryje a dál ji vrací,
 * takže se ukáže zase až po dalším sledování.
 */
internal fun changes(wanted: List<Tile>, placed: List<Placed>): Changes {
    val kept = placed.filter { it.tile in wanted }
    return Changes((placed - kept.toSet()).map { it.row }, wanted.filter { w -> kept.none { it.tile == w } }.map { it.id })
}

/** Řada rozkoukaných titulů na domovské obrazovce televize. O tom, jestli ji ukáže, rozhoduje televize. */
internal class WatchNext(private val context: Context) : HomeRow {
    private val prefs = context.getSharedPreferences("vbplayer.homerow", Context.MODE_PRIVATE)
    override val shown = MutableStateFlow(prefs.getBoolean("shown", true))
    override fun show(on: Boolean) { shown.value = on; prefs.edit().putBoolean("shown", on).apply() }

    @OptIn(FlowPreview::class)
    suspend fun follow(library: LibraryPort) {
        // Při přehrávání se pozice ukládá každou půlminutu, řada tak často přepisovat nepotřebuje.
        combine(library.library(), shown) { l, on -> if (!on) emptyList() else (l as? Outcome.Ok)?.value?.inProgress.orEmpty().take(MOST) }
            .distinctUntilChanged().debounce(1_500).collect(::sync)
    }

    private fun sync(cards: List<TitleCard>) {
        try {
            val byId = cards.associateBy { it.id.raw }
            val change = changes(cards.map(::tile), placed())
            change.drop.forEach { context.contentResolver.delete(ContentUris.withAppendedId(WatchNextPrograms.CONTENT_URI, it), null, null) }
            val now = System.currentTimeMillis()
            change.add.forEach { id -> val card = byId.getValue(id); context.contentResolver.insert(WatchNextPrograms.CONTENT_URI, values(card, now - cards.indexOf(card) * 1_000L)) }
            if (change.drop.isNotEmpty() || change.add.isNotEmpty()) VbLog.i("HomeRow", "removed ${change.drop.size}, added ${change.add.size}")
        } catch (e: RuntimeException) {
            // Bez řady se dá žít, některé televize ji aplikacím nedovolí.
            VbLog.w("HomeRow", "sync failed: ${e.javaClass.simpleName}")
        }
    }

    private fun tile(t: TitleCard) = Tile(t.id.raw, (t.progress as? Progress.Partial)?.let { it.positionMs / 60_000 } ?: NEXT)

    private fun placed(): List<Placed> = buildList {
        // Televize vrací jen řádky této aplikace.
        val columns = arrayOf(WatchNextPrograms._ID, WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_FLAG1)
        context.contentResolver.query(WatchNextPrograms.CONTENT_URI, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) add(Placed(c.getLong(0), Tile(c.getString(1).orEmpty(), c.getLong(2))))
        }
    }

    private fun values(t: TitleCard, at: Long) = ContentValues().apply {
        val tile = tile(t); val partial = t.progress as? Progress.Partial; val episode = t.episode
        put(WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID, tile.id)
        put(WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_FLAG1, tile.minute)
        put(WatchNextPrograms.COLUMN_TYPE, if (t.kind == TitleKind.MOVIE) WatchNextPrograms.TYPE_MOVIE else WatchNextPrograms.TYPE_TV_EPISODE)
        put(WatchNextPrograms.COLUMN_WATCH_NEXT_TYPE, if (partial != null) WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE else WatchNextPrograms.WATCH_NEXT_TYPE_NEXT)
        put(WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS, at)
        put(WatchNextPrograms.COLUMN_TITLE, t.title)
        put(WatchNextPrograms.COLUMN_SHORT_DESCRIPTION, t.synopsis)
        if (episode != null) {
            put(WatchNextPrograms.COLUMN_EPISODE_TITLE, episode.name)
            put(WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER, "${episode.season}")
            put(WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER, "${episode.number}")
        }
        val wide = t.art.still ?: t.art.backdrop
        put(WatchNextPrograms.COLUMN_POSTER_ART_URI, wide ?: t.art.poster)
        put(WatchNextPrograms.COLUMN_POSTER_ART_ASPECT_RATIO, if (wide != null) WatchNextPrograms.ASPECT_RATIO_16_9 else WatchNextPrograms.ASPECT_RATIO_2_3)
        partial?.let {
            put(WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS, it.positionMs.toInt())
            put(WatchNextPrograms.COLUMN_DURATION_MILLIS, it.durationMs.toInt())
        }
        put(WatchNextPrograms.COLUMN_INTENT_URI, intentFor(context, t.id).toUri(Intent.URI_INTENT_SCHEME))
    }

    companion object {
        private const val MOST = 10
        private const val SCHEME = "vbplayer"

        /** Plocha Google TV. Do řady pustí jen aplikace, které Google schválil. */
        private const val GOOGLE_TV = "com.google.android.apps.tv.launcherx"

        /** null = zařízení řadu nemá, třeba telefon, nebo ji této aplikaci neukáže. */
        fun on(context: Context): WatchNext? = WatchNext(context).takeIf { context.packageManager.run { hasSystemFeature(PackageManager.FEATURE_LEANBACK) && !installed(GOOGLE_TV) } }

        private fun PackageManager.installed(name: String) = try { getPackageInfo(name, 0); true } catch (_: PackageManager.NameNotFoundException) { false }

        private fun intentFor(context: Context, id: TitleId) = Intent(Intent.ACTION_VIEW, Uri.Builder().scheme(SCHEME).authority("title").appendPath(id.raw).build())
            .setComponent(ComponentName(context, MainActivity::class.java))

        fun titleOf(intent: Intent?): TitleId? = intent?.data?.takeIf { it.scheme == SCHEME && it.authority == "title" }?.lastPathSegment?.let(::TitleId)
    }
}
