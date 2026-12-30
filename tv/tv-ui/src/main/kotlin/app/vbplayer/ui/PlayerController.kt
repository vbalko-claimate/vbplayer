package app.vbplayer.ui

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import app.vbplayer.contract.ErrorCode
import app.vbplayer.contract.Outcome
import app.vbplayer.contract.PlaybackEvent
import app.vbplayer.contract.PlaybackPort
import app.vbplayer.contract.PlaybackSession
import app.vbplayer.contract.StartAt
import app.vbplayer.contract.TitleCard
import app.vbplayer.contract.TitleId
import app.vbplayer.contract.Variant
import app.vbplayer.contract.VbLog
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Krok posunu v ms. Podržení zrychluje: 4 kroky po 10 s, 8 po 30 s, dál po minutě. */
internal fun seekStep(repeats: Int): Long = if (repeats < 4) 10_000 else if (repeats < 12) 30_000 else 60_000

/** Kam posunout z [from]. Vpřed nejdál 5 s před konec, ale nikdy zpátky, když už film dál je. */
internal fun seekTarget(from: Long, direction: Int, step: Long, duration: Long): Long =
    if (direction > 0) maxOf(from, minOf(from + step, duration - 5_000)) else (from - step).coerceAtLeast(0)

private const val HELD_STEP_MS = 120L
/** Obraz při posunu se mění nejvýš takhle často, každý je dotaz na zdroj. */
private const val PREVIEW_MS = 400L

/** Jestli už nabídnout další díl. Kde začínají titulky, většinou nikdo neví, proto půl minuty před koncem. */
internal fun nextDue(position: Long, duration: Long, credits: Long?): Boolean = duration > 0 && position >= (credits ?: maxOf(duration - 30_000, duration / 2))

/** Kolik smí zabrat stažené video. Výchozích 131 MB by se do paměti malé televize nevešlo. */
internal fun bufferBytes(heapMb: Int): Int = (heapMb * 3 / 8).coerceIn(32, 128) * 1024 * 1024

/** Jeden otevřený titul: přehrávač, posun a hlášení pozice backendu. */
@Stable
@OptIn(UnstableApi::class)
internal class PlayerController(
    context: Context,
    private val port: PlaybackPort,
    private val scope: CoroutineScope,
    private val online: () -> Boolean,
    private val memory: PlayerMemory,
    /** Další díl na povel z televize, třeba hlasem. */
    onNext: () -> Unit,
) {
    var session by mutableStateOf<PlaybackSession?>(null); private set
    var error by mutableStateOf<ErrorCode?>(null); private set
    var waiting by mutableStateOf(true); private set
    var playing by mutableStateOf(false); private set
    var position by mutableLongStateOf(0); private set
    var duration by mutableLongStateOf(0); private set
    /** Kam divák míří, dokud nepustí šipku. null = neposouvá. */
    var target by mutableStateOf<Long?>(null); private set
    val seeking by derivedStateOf { target != null }
    val speed get() = memory.speed
    var ended by mutableStateOf(false); private set
    var next by mutableStateOf<TitleCard?>(null); private set
    /** Čas nabídnout další díl. Posun zpátky nabídku zase schová. */
    val nextDue by derivedStateOf { next != null && target == null && error == null && (ended || nextDue(position, duration, session?.creditsStartMs)) }

    var subtitles by mutableStateOf<List<TrackChoice>>(emptyList()); private set
    /** null = vypnuté */
    var subtitle by mutableStateOf<TrackChoice?>(null); private set
    /** Vybrané titulky se nestáhly. Film hraje dál bez nich. */
    var subtitleFailed by mutableStateOf(false); private set
    /** O kolik později se titulky ukazují. Jen pro tenhle titul, u dalšího může sedět všechno. */
    var subtitleShift by mutableLongStateOf(0); private set
    var cues by mutableStateOf<List<Cue>>(emptyList()); private set
    /** Zvukové stopy uvnitř souboru. Varianty zdroje jsou v session. */
    var audioTracks by mutableStateOf<List<TrackChoice>>(emptyList()); private set
    var audioTrack by mutableStateOf<TrackChoice?>(null); private set

    /** Video se nestíhá načítat. */
    var slow by mutableStateOf(false); private set
    /** Na co přejít, aby se nesekalo. null = nic lehčího není. */
    val lighter by derivedStateOf { session?.let { lighterVariant(it.variants, it.selectedVariantId) } }

    private val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
    private val renderers = ShiftingRenderers(context)
    val player: ExoPlayer = ExoPlayer.Builder(context, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(http))
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .setLoadControl(DefaultLoadControl.Builder().setTargetBufferBytes(bufferBytes(context.getSystemService(ActivityManager::class.java).memoryClass)).build())
        .build()
    private val remote = SystemControls(context, player, { next != null }, onNext)

    private var id: TitleId? = null
    private var begin = StartAt.RESUME
    private var openedAt = 0L
    private var firstFrame = false
    private var renewedAt = Long.MIN_VALUE / 2
    private var stopped = false
    private var repeats = 0
    private var steppedAt = 0L
    private var commit: Job? = null
    /** Kde se hrálo, než posun začal ukazovat jiná místa. null = obraz se nehnul. */
    private var origin: Long? = null
    private var previewedAt = 0L
    private val stalls = StallWatch()
    private var lastState = Player.STATE_IDLE
    private var jumped = false

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                waiting = state == Player.STATE_BUFFERING
                if (waiting && lastState == Player.STATE_READY && player.playWhenReady && !jumped) stalls.stalled(SystemClock.elapsedRealtime())
                if (state == Player.STATE_READY) jumped = false
                lastState = state
                if (state == Player.STATE_ENDED) { finish(PlaybackEvent.Completed(duration)); ended = true }
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { playing = playWhenReady; if (!playWhenReady) savePosition() }
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) { jumped = true; stalls.jumped() }
            }
            override fun onTracksChanged(tracks: Tracks) = readTracks(tracks)
            override fun onCues(cueGroup: CueGroup) { cues = cueGroup.cues; if (cues.isNotEmpty()) subtitleFailed = false }
            override fun onPlayerError(e: PlaybackException) = failed(e)
            override fun onRenderedFirstFrame() {
                if (firstFrame) return
                firstFrame = true
                val message = "první obraz za ${SystemClock.elapsedRealtime() - openedAt} ms, ${player.videoSize.width}x${player.videoSize.height}, ${player.videoFormat?.sampleMimeType}"
                Log.i("VBPlayer", message)
                VbLog.i("Player", message)
            }
        })
        player.addAnalyticsListener(object : AnalyticsListener {
            override fun onLoadError(eventTime: AnalyticsListener.EventTime, load: LoadEventInfo, data: MediaLoadData, e: IOException, wasCanceled: Boolean) {
                if (!wasCanceled && session?.subtitles?.any { it.url == load.dataSpec.uri.toString() } == true) subtitleFailed = true
            }
        })
        scope.launch {
            var saved = SystemClock.elapsedRealtime()
            while (isActive) {
                delay(500)
                refreshClock()
                val now = SystemClock.elapsedRealtime()
                // Bez sítě o tom řekne chyba, nižší kvalita by nepomohla.
                stalls.tick(now, waiting && player.playWhenReady && target == null && session != null && error == null && online())
                if (stalls.slow && !slow) VbLog.w("Player", "slow stream: ${player.videoSize.width}x${player.videoSize.height}, buffered=${player.totalBufferedDuration} ms")
                slow = stalls.slow
                if (player.isPlaying && now - saved >= 30_000) { saved = now; savePosition() }
            }
        }
    }

    fun open(title: TitleId, start: StartAt) {
        id = title; begin = start; error = null; ended = false; waiting = true; openedAt = SystemClock.elapsedRealtime(); firstFrame = false; stalls.restart(); slow = false
        scope.launch {
            when (val o = port.open(title, start)) {
                is Outcome.Failed -> fail(o.error.code)
                is Outcome.Ok -> { load(capped(o.value), o.value.startPositionMs); player.setPlaybackSpeed(memory.speed); player.play(); port.report(o.value.id, PlaybackEvent.Started(position)) }
            }
        }
    }

    /** Po přechodu na nižší kvalitu v ní začne i další díl. */
    private suspend fun capped(s: PlaybackSession): PlaybackSession {
        val v = memory.ceiling?.let { lighterVariant(s.variants, s.selectedVariantId, it) } ?: return s
        return (port.selectVariant(s.id, v.id) as? Outcome.Ok)?.value ?: s
    }

    /** „Od začátku“ platí i pro další pokus. Pozice se ukládá až od 10 s, do té doby je v historii ta stará. */
    fun retry() { id?.let { open(it, if (begin == StartAt.BEGINNING && position < 10_000) begin else StartAt.RESUME) } }

    private fun load(s: PlaybackSession, at: Long) {
        session = s; next = s.next; jumped = true
        http.setDefaultRequestProperties(s.source.headers)
        cues = emptyList(); subtitleFailed = false
        // Titulky zapne až readTracks, dřív se neví, které film má.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverrides()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).setPreferredAudioLanguage(s.source.audioLanguage?.iso).build()
        val side = s.subtitles.map {
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(it.url)).setId(it.id).setLanguage(it.language.iso).setLabel(it.label).setMimeType(it.mimeType).build()
        }
        player.setMediaItem(MediaItem.Builder().setUri(s.source.url).setMimeType(s.source.mimeType).setSubtitleConfigurations(side).setMediaMetadata(describe(s.title)).build(), at)
        remote.refresh()
        if (!stopped) player.prepare()
        position = at
        duration = s.title.durationMs ?: 0
    }

    private fun readTracks(tracks: Tracks) {
        subtitles = choicesOf(tracks, C.TRACK_TYPE_TEXT)
        audioTracks = choicesOf(tracks, C.TRACK_TYPE_AUDIO)
        audioTrack = audioTracks.firstOrNull { a -> a.override?.let { o -> tracks.groups.any { it.mediaTrackGroup == o.mediaTrackGroup && it.isTrackSelected(o.trackIndices[0]) } } == true }
        show(pickSubtitle(subtitles, memory.wish, session?.selectedSubtitleId))
    }

    private fun show(choice: TrackChoice?) {
        subtitle = choice
        if (choice == null) cues = emptyList()
        override(C.TRACK_TYPE_TEXT, choice?.override)
    }

    private fun override(type: Int, track: TrackSelectionOverride?) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
            .setTrackTypeDisabled(type, track == null).apply { track?.let(::setOverrideForType) }.build()
    }

    fun chooseSubtitle(choice: TrackChoice?) {
        memory.wish = if (choice == null) SubtitleWish.OFF else SubtitleWish(choice.language, choice.label)
        subtitleFailed = false
        show(choice)
    }

    fun shiftSubtitles(ms: Long) { subtitleShift = ms.coerceIn(-10_000, 10_000); renderers.shiftMs = subtitleShift }

    fun chooseAudio(choice: TrackChoice) = override(C.TRACK_TYPE_AUDIO, choice.override)

    /** Jiný dabing nebo kvalita od zdroje. Hraje se dál od stejného místa. */
    fun chooseVariant(id: String) {
        val s = session ?: return
        if (id == s.selectedVariantId) return
        memory.ceiling = null; stalls.restart(); slow = false
        val at = player.currentPosition
        savePosition()
        waiting = true
        scope.launch {
            when (val o = port.selectVariant(s.id, id)) {
                is Outcome.Failed -> fail(o.error.code)
                is Outcome.Ok -> if (o.value.source.url == s.source.url) {
                    session = o.value; waiting = player.playbackState == Player.STATE_BUFFERING
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                        .setPreferredAudioLanguage(o.value.source.audioLanguage?.iso).build()
                } else load(o.value, at)
            }
        }
    }

    fun chooseLighter(v: Variant) { chooseVariant(v.id); memory.ceiling = v.quality }

    fun chooseSpeed(value: Float) { memory.speed = value; player.setPlaybackSpeed(value) }

    fun restart() { cancelSeek(); position = 0; player.seekTo(0); player.play() }

    private fun refreshClock() {
        if (session == null || error != null) return
        position = here()
        player.duration.takeIf { it != C.TIME_UNSET }?.let { duration = it }
    }

    fun togglePlay() { if (player.playWhenReady) player.pause() else player.play() }
    fun play() = player.play()
    fun pause() = player.pause()

    fun seek(direction: Int, held: Boolean) {
        val now = SystemClock.elapsedRealtime()
        // Televize opakuje držené tlačítko až 20× za sekundu, to by film přeletělo.
        if (held && now - steppedAt < HELD_STEP_MS) return
        steppedAt = now
        repeats = if (held) repeats + 1 else 0
        if (duration <= 0) return
        target = seekTarget(target ?: player.currentPosition, direction, seekStep(repeats), duration)
        // Pár jednotlivých stisků skočí jednou na konci. Kdo šipku drží, potřebuje vidět, kudy jede.
        if (repeats > 1) preview()
        commit?.cancel()
        commit = scope.launch { delay(600); commitSeek() }
    }

    /** Tažení po ose. Přeskočí se až po puštění. */
    fun scrub(to: Long) { if (duration <= 0) return; commit?.cancel(); target = to.coerceIn(0, (duration - 5_000).coerceAtLeast(0)); preview() }

    /** Přehrávač sám ukáže obraz z místa, kam divák míří. Druhý dekodér na náhledy malá televize nemá. */
    private fun preview() {
        val to = target ?: return
        val now = SystemClock.elapsedRealtime()
        // Dokud se neukázal předchozí obraz, další by ho jen zrušil.
        if (now - previewedAt < if (player.playbackState == Player.STATE_BUFFERING) 4 * PREVIEW_MS else PREVIEW_MS) return
        previewedAt = now
        if (origin == null) { origin = player.currentPosition; player.setSeekParameters(SeekParameters.CLOSEST_SYNC); player.isScrubbingModeEnabled = true }
        player.seekTo(to)
    }

    /** Skutečné místo ve filmu, i když obraz zrovna ukazuje jiné. */
    private fun here() = origin ?: player.currentPosition

    private fun endPreview(): Long? {
        val from = origin ?: return null
        origin = null; player.isScrubbingModeEnabled = false; player.setSeekParameters(SeekParameters.EXACT)
        return from
    }

    fun commitSeek() {
        val to = target ?: return
        commit?.cancel(); target = null; endPreview()
        position = to
        player.seekTo(to)
        savePosition()
    }

    fun cancelSeek() { commit?.cancel(); target = null; endPreview()?.let { position = it; player.seekTo(it) } }

    private fun savePosition() { val s = session ?: return; if (error == null) port.report(s.id, PlaybackEvent.Position(here(), duration)) }
    private fun finish(event: PlaybackEvent) { session?.let { port.report(it.id, event) }; session = null }

    private fun fail(code: ErrorCode) { waiting = false; error = code }

    /** Adresa mohla vypršet: jednou si řekneme o novou sami, druhé selhání do minuty ukážeme. */
    private fun failed(e: PlaybackException) {
        val s = session ?: return
        val at = here()
        savePosition()
        cancelSeek()
        Log.w("VBPlayer", "přehrávač selhal: ${e.errorCodeName}")
        VbLog.w("Player", "playback failed: ${e.errorCodeName} code=${e.errorCode} pos=$at/${duration}")
        val network = e.errorCode in 2000..2999
        if (!network) return fail(ErrorCode.NO_STREAM)
        if (!online()) return fail(ErrorCode.OFFLINE)
        val now = SystemClock.elapsedRealtime()
        if (now - renewedAt < 60_000) return fail(ErrorCode.SERVICE_DOWN)
        renewedAt = now; waiting = true
        VbLog.i("Player", "refreshing expired stream")
        scope.launch {
            when (val o = port.refresh(s.id)) {
                is Outcome.Failed -> { VbLog.w("Player", "refresh failed: ${o.error.code}"); fail(o.error.code) }
                is Outcome.Ok -> load(o.value, at)
            }
        }
    }

    /** Aplikace zmizela z obrazovky: pozastavit a uvolnit dekodér ostatním. */
    fun background() { stopped = true; cancelSeek(); player.pause(); savePosition(); player.stop() }
    fun foreground() { if (stopped) { stopped = false; if (session != null && error == null) player.prepare() } }

    fun close() {
        commit?.cancel()
        if (error == null) finish(PlaybackEvent.Stopped(here(), duration))
        session = null
        remote.release()
        player.release()
    }
}
