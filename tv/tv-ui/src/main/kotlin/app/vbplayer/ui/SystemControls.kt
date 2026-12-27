package app.vbplayer.ui

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import app.vbplayer.contract.TitleCard
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.UUID

/** Přehrávání ohlášené televizi: „pozastav“, „další díl“ nebo ovládání z telefonu dojdou až sem. */
@OptIn(UnstableApi::class)
internal class SystemControls(context: Context, player: Player, hasNext: () -> Boolean, onNext: () -> Unit) {
    private val shown = object : ForwardingSimpleBasePlayer(player) {
        /** V přehrávači je vždy jen jeden díl, další zná až aplikace. */
        override fun getState(): State {
            val s = super.getState()
            return s.buildUpon().setAvailableCommands(s.availableCommands.buildUpon().addIf(COMMAND_SEEK_TO_NEXT, hasNext()).build()).build()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> =
            if (seekCommand == COMMAND_SEEK_TO_NEXT) { if (hasNext()) onNext(); Futures.immediateVoidFuture() } else super.handleSeek(mediaItemIndex, positionMs, seekCommand)

        fun refresh() = invalidateState()
    }

    // Při přechodu na další díl chvíli existují dvě, proto má každá své jméno.
    private val session = MediaSession.Builder(context, shown).setId(UUID.randomUUID().toString()).setCallback(object : MediaSession.Callback {
        /** Jen systém a aplikace, kterým divák ovládání médií povolil. */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult =
            if (controller.isTrusted || controller.packageName == context.packageName) super.onConnect(session, controller) else MediaSession.ConnectionResult.reject()
    }).build()

    fun refresh() = shown.refresh()
    fun release() = session.release()
}

@OptIn(UnstableApi::class)
internal fun describe(t: TitleCard): MediaMetadata {
    val episode = t.episode?.let { listOfNotNull(episodeName(t), it.name).joinToString("  ·  ") }
    // Interpreta vyplňujeme, jinak by televize ukázala jména zapsaná v souboru.
    return MediaMetadata.Builder().setTitle(t.title).setSubtitle(episode).setArtist(episode.orEmpty())
        .setArtworkUri((t.art.poster ?: t.art.backdrop)?.let(Uri::parse)).build()
}
