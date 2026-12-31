package com.zapp.tv.ui

import androidx.compose.runtime.mutableIntStateOf
import android.content.Context
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import kotlin.math.abs
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.common.Tracks
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.zapp.tv.data.Channel
import com.zapp.tv.data.Settings
import com.zapp.tv.data.USER_AGENT
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One player for the whole app. The preview corner and fullscreen share it, so pressing OK on
 * a channel that is already previewing goes fullscreen instantly, without reconnecting.
 */
/** A film or episode being played (as opposed to a live channel). */
data class MediaInfo(
    /** The film id or "showId:season:episode". */
    val videoId: String,
    val metaId: String,
    val type: String,
    val title: String,
    val episodeLabel: String?,
    val poster: String?,
    val background: String?,
    val url: String,
    val headers: Map<String, String>,
    /** Subtitles from add-ons, added as extra tracks. */
    val subtitles: List<com.zapp.tv.addons.ExternalSubtitle> = emptyList(),
)

/** One audio or subtitle choice in the player's menus. */
data class TrackChoice(
    val label: String,
    val detail: String,
    val selected: Boolean,
    val group: Tracks.Group,
    val index: Int,
)

/**
 * The frame rate of a stream that doesn't say (live channels usually don't): worked out from the
 * gaps between frames as they're drawn. The middle gap of the last couple of dozen frames, snapped
 * to the standard rates, so a skipped frame or a jump doesn't throw it. Kept once found.
 */
@OptIn(UnstableApi::class)
internal class LiveFrameRate : androidx.media3.exoplayer.video.VideoFrameMetadataListener {
    private val gaps = LongArray(40)
    private var count = 0
    private var last = Long.MIN_VALUE

    @Volatile
    var fps: Float? = null
        private set

    fun reset() {
        synchronized(this) {
            count = 0
            last = Long.MIN_VALUE
            fps = null
        }
    }

    override fun onVideoFrameAboutToBeRendered(presentationTimeUs: Long, releaseTimeNs: Long, format: Format, mediaFormat: android.media.MediaFormat?) {
        if (fps != null) return
        synchronized(this) {
            if (last != Long.MIN_VALUE && presentationTimeUs > last) {
                gaps[count % gaps.size] = presentationTimeUs - last
                count++
                if (count >= 30) {
                    val n = minOf(count, gaps.size)
                    val middle = gaps.copyOf(n).sorted()[n / 2]
                    val rate = 1_000_000f / middle
                    if (rate.isFinite() && rate in 10f..121f) fps = com.zapp.tv.data.FrameRateProbe.snap(rate, middle.toFloat())
                }
            }
            last = presentationTimeUs
        }
    }
}

@OptIn(UnstableApi::class)
class Playback(
    private val appContext: Context,
    private val scope: CoroutineScope,
    private val settings: Settings,
    private val resolve: (Channel) -> String,
) {
    private val context: Context get() = appContext

    private val dataSourceFactory = DefaultHttpDataSource.Factory()
        .setUserAgent(USER_AGENT)
        .setAllowCrossProtocolRedirects(true)
        .setConnectTimeoutMs(10_000)
        .setReadTimeoutMs(15_000)

    /** What the film's sound is doing, heard as it plays (for Auto sync of subtitles). Made before the player, which feeds it. */
    private val speech = com.zapp.tv.data.SpeechEnvelope()

    /**
     * The player. After a Dolby Vision or HDR film it is replaced by a fresh one (see
     * [stopAndLetGoOfPicture]), so always read it when needed rather than keeping a copy.
     */
    var player: ExoPlayer by mutableStateOf(createPlayer(context, settings.largeBuffer, settings.syncCodec, dataSourceFactory, videoOptions(), speech) { settings.convertProfile7 })
        private set

    /** Whether the player in use was made with the synchronous decoder option (it takes a new player to change). */
    private var builtWithSyncCodec = settings.syncCodec

    /** Settings, Playback, HDR: No Dolby Vision, or SDR only. */
    private val noDolbyVision: Boolean get() = settings.hdrMode == 3 || settings.hdrMode == 2

    /** The film playing is Dolby Vision with no ordinary picture underneath, and Settings says not to play that. */
    var dolbyVisionOnly by mutableStateOf(false)
        private set

    private fun isDolbyVision(v: Format): Boolean =
        v.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION || v.codecs?.startsWith("dvh") == true || v.codecs?.startsWith("dva") == true

    /** The changes the extractor may make to a film's video format (Settings, Playback, Advanced). */
    private fun videoOptions(): VideoFormatOptions = VideoFormatOptions(
        frameRateHint = { if (settings.frameRateHint) DisplayMatch.videoFps else null },
        dvAsHdr10 = { settings.dvAsHdr10 },
        noDolbyVision = { noDolbyVision },
    )

    // ---- pause and rewind live TV (see Timeshift)
    private val timeshift = com.zapp.tv.data.Timeshift((context.applicationContext as com.zapp.tv.ZappApp).sharedHttp, context.cacheDir)
    /** Live TV is being kept, so it can be paused and rewound. */
    var timeshiftOn by mutableStateOf(false)
        private set
    /** The piece the current playback started from (plain streams). */
    private var tsFromPiece = 0
    private var tsWatch: Job? = null
    /** Channels that wouldn't play through Axon's own server: played directly from then on. */
    private val directOnly = HashSet<String>()
    /** Channels whose address turned out to be an HLS playlist. */
    private val hlsKnown = HashSet<String>()
    /** Channels this box couldn't play and keep at once: kept only once you pause. */
    private val tooHeavy = HashSet<String>()

    /**
     * The channel is showing in the small preview (the Live TV or Guide corner): it only passes through,
     * without the rolling copy on disk (a busy 4K or HDR channel made the box lag). Going full screen starts
     * the copy on the same stream, so there's no reconnect.
     */
    private var previewOnly = false

    /** The channel comes through Axon's own server, kept ([timeshiftOn]) or only passed through. */
    private var through = false
    private var throughHls = false

    /** Whether this channel can be kept for pause and rewind (and should be, when it's full screen). */
    private fun wantsCopy(c: Channel): Boolean {
        val url = resolve(c)
        return settings.liveRewind && timeshift.suits(url) && !directOnly.contains(url)
    }

    private fun endCopy() {
        tsWatch?.cancel()
        timeshift.stop()
        timeshiftOn = false
        through = false
        throughHls = false
    }

    /** The live channel's address: through Axon's own server when that's possible. */
    private fun liveSource(c: Channel): MediaItem {
        val url = resolve(c)
        endCopy()
        liveAnchor = null
        droppedLately = 0
        droppedSpells = 0
        if (!wantsCopy(c)) return MediaItem.fromUri(url)
        val hls = timeshift.looksHls(url) || hlsKnown.contains(url)
        val keep = !previewOnly && !tooHeavy.contains(url)
        through = true
        throughHls = hls
        timeshiftOn = keep
        tsFromPiece = 0
        val local = timeshift.start(url, mapOf("User-Agent" to USER_AGENT), hls, keep)
        // Safety net: if the channel won't come this way, it's played directly, without rewind.
        tsWatch = scope.launch {
            for (i in 0 until 36) {
                delay(250)
                if (channel?.streamUrl != c.streamUrl || !through) return@launch
                if (timeshift.isPlaylist && hlsKnown.add(url)) {
                    startAgain(c)
                    return@launch
                }
                if (timeshift.failed || (player.playbackState == Player.STATE_IDLE && player.playerError != null && i > 12)) break
                if (player.playbackState == Player.STATE_READY) return@launch
                if (i == 35 && timeshift.hasData) return@launch
            }
            directOnly.add(url)
            startAgain(c)
        }
        return MediaItem.Builder().setUri(local).setMimeType(if (hls) MimeTypes.APPLICATION_M3U8 else MimeTypes.VIDEO_MP2T).build()
    }

    private fun startAgain(c: Channel) {
        retryJob?.cancel()
        retries = 0
        error = null
        player.setMediaItem(liveSource(c))
        player.prepare()
        player.playWhenReady = true
    }

    /** Starts keeping the channel that has only been passing through; the picture carries on. */
    private fun startKeeping() {
        if (!through || timeshiftOn) return
        timeshift.keep()
        timeshiftOn = true
    }

    /** Keeping the channel is too much for the box: it plays on without the copy (unless you're back in it, or paused). */
    private fun easeOff() {
        val c = channel ?: return
        if (!through || !fullscreen) return
        if (behindLive() > 1_000 || !player.playWhenReady) {
            timeshift.keep()
            return
        }
        tooHeavy.add(resolve(c))
        timeshift.light()
        timeshiftOn = false
    }

    /** Frames the box had no time to show, lately (see [easeOff]). */
    private var droppedLately = 0
    private var droppedSince = 0L
    private var droppedSpells = 0

    private fun framesDropped(n: Int) {
        if (!timeshiftOn || !fullscreen) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - droppedSince > 30_000) {
            // Two bad half minutes, one after the other.
            droppedSpells = if (droppedLately > 150 && now - droppedSince < 60_000) droppedSpells + 1 else 0
            droppedLately = 0
            droppedSince = now
            if (droppedSpells >= 2) {
                droppedSpells = 0
                easeOff()
                return
            }
        }
        droppedLately += n
    }

    // An HLS channel's time bar slides along as it plays, so "live" is worked out against the clock: this is
    // the clock less the place in the channel, taken as it starts at live.
    private var liveAnchor: Long? = null
    /** How far behind live it will be when it next starts (after a pause longer than is kept). */
    private var anchorBehind = 0L
    private val liveWindow = androidx.media3.common.Timeline.Window()

    /** The channel is one the player can move about in by itself (HLS), kept by Axon or with a long playlist of its own. */
    private fun windowed(): Boolean {
        if (channel == null || media != null || replay != null || (through && !throughHls)) return false
        return !player.currentTimeline.isEmpty && player.isCurrentMediaItemDynamic && player.isCurrentMediaItemSeekable
    }

    /** The place on screen, counted from a point that doesn't slide. */
    private fun fixedPosition(): Long =
        player.currentTimeline.getWindow(player.currentMediaItemIndex, liveWindow).positionInFirstPeriodMs + player.currentPosition

    /** How long ago what's on screen was live. */
    private fun rawBehind(): Long = when {
        through && !throughHls -> timeshift.pieceStart(tsFromPiece).takeIf { it > 0 }?.let { System.currentTimeMillis() - it - player.currentPosition } ?: 0L
        windowed() -> liveAnchor?.let { android.os.SystemClock.elapsedRealtime() - it - fixedPosition() } ?: 0L
        else -> 0L
    }.coerceAtLeast(0)

    /** Whether there is anything to go back to on this channel (its catch-up aside). */
    fun canRewindLive(): Boolean = timeshiftOn || (windowed() && player.duration > 45_000)

    /** Why this channel can't be rewound here, in a sentence; null when it can. */
    fun noRewindReason(): String? {
        val c = channel ?: return null
        return when {
            canRewindLive() -> null
            !settings.liveRewind -> "Rewind is off. Turn on Pause live TV in Settings, Live TV."
            through && tooHeavy.contains(resolve(c)) -> "This box can't play this channel and keep it for rewind at the same time. Pausing still works."
            else -> "This channel can't be rewound."
        }
    }

    /** The wall-clock moment now on screen (live TV). */
    fun liveWatching(): Long = System.currentTimeMillis() - rawBehind()

    /** How far behind live the picture is, in ms (0 when live). */
    fun behindLive(): Long = (rawBehind() - 4_000).coerceAtLeast(0)

    /** The oldest moment that can be rewound to (wall-clock). */
    fun liveOldest(): Long = when {
        through && !throughHls -> if (timeshiftOn) timeshift.oldest else System.currentTimeMillis()
        canRewindLive() -> liveWatching() - player.currentPosition
        else -> System.currentTimeMillis()
    }

    /** Moves through what's been kept of the channel; back to live when it reaches the present. */
    fun seekLive(deltaMs: Long) {
        val c = channel ?: return
        val can = canRewindLive()
        val now = System.currentTimeMillis()
        val wanted = liveWatching() + deltaMs
        if (deltaMs < 0) {
            val oldest = liveOldest()
            // Further back than Axon has kept (or with Pause live TV off): the provider's catch-up, if any.
            if ((!can || wanted < oldest) && onRewindPast?.invoke(c, wanted) == true) return
            // Already at the start of what there is.
            if (can && liveWatching() - oldest < 3_000) return
        }
        if (!can) return
        if (wanted >= now - 5_000) {
            if (rawBehind() > 5_000) goLive()
            return
        }
        if (windowed()) {
            player.seekTo((player.currentPosition + deltaMs).coerceAtLeast(1_000))
        } else if (through && !throughHls) {
            playFrom(timeshift.pieceAt(wanted.coerceAtLeast(timeshift.oldest)))
        } else {
            return
        }
        player.playWhenReady = true
    }

    private fun playFrom(piece: Int) {
        tsFromPiece = piece
        player.setMediaItem(MediaItem.Builder().setUri(timeshift.liveUrl(piece)).setMimeType(MimeTypes.VIDEO_MP2T).build())
        player.prepare()
    }

    fun goLive() {
        if (through && !throughHls) {
            // A moment back from the very newest, so there's something to show straight away.
            playFrom(timeshift.pieceAt(System.currentTimeMillis() - 2_000))
        } else if (windowed()) {
            liveAnchor = null
            anchorBehind = 0L
            player.seekToDefaultPosition()
        } else {
            return
        }
        player.playWhenReady = true
    }

    // ---- catch-up replays (past programmes from the provider's archive)

    /** A programme being replayed: its channel, the stretch of time it covers, and how to get links into it. */
    class Replay(
        val channel: Channel,
        /** Wall-clock start and end of the replay (the programme, plus a little either side). */
        val from: Long,
        val to: Long,
        /** Replay links from a moment to the end (Axon's catch-up rules for this channel). */
        val links: suspend (from: Long, to: Long) -> com.zapp.tv.data.CatchupLink?,
    )

    /** The replay playing, or null. Its whole programme is the timeline; moving re-asks the provider. */
    var replay by mutableStateOf<Replay?>(null)
        private set
    /** Wall-clock moment the current replay stream starts at. */
    private var replayBase = 0L
    /** Where you've moved to in the replay, while the stream from there is being fetched. */
    private var replayPending by mutableStateOf<Long?>(null)
    /** The provider's other replay links, tried in turn if one won't play. */
    private var replayOthers: List<String> = emptyList()
    private var replayJob: Job? = null
    /**
     * The replay reached its end ([reachedLive] false), or you moved it up to the present (true):
     * what comes next is the app's call.
     */
    var onReplayEnd: ((reachedLive: Boolean) -> Unit)? = null

    /**
     * Rewinding live TV further back than Axon has kept: the app can take over from the provider's
     * catch-up and return true, or return false to stop at the oldest moment kept.
     */
    var onRewindPast: ((channel: Channel, wallClock: Long) -> Boolean)? = null

    /** Starts replaying [r] from wall-clock [at]. [info] describes it for the player. */
    fun playReplay(info: MediaInfo, r: Replay, at: Long) {
        replayJob?.cancel()
        replay = r
        replayPending = null
        media = info
        buffering = true
        error = null
        replayJob = scope.launch { loadReplay(info, r, at) }
    }

    private suspend fun loadReplay(info: MediaInfo, r: Replay, at: Long) {
        val link = runCatching { r.links(at.coerceIn(r.from, r.to), r.to) }.getOrNull()
        if (replay !== r) return
        if (link == null || link.urls.isEmpty()) {
            buffering = false
            error = "This programme can't be replayed."
            return
        }
        replayBase = link.start
        replayOthers = link.urls.drop(1)
        playMedia(info.copy(url = link.urls.first()), 0, keepReplay = true)
        replayPending = null
    }

    /** Where the replay is, from the start of its programme (ms). */
    private fun replayPosition(r: Replay): Long =
        (replayPending ?: (replayBase - r.from + player.currentPosition)).coerceIn(0, r.to - r.from)

    /**
     * Moves the replay to [pos] from its start. Waits until you stop pressing, then asks the provider
     * for the stream from there (replay streams can't be moved through like a file). Reaching the
     * present ends the replay (the app goes back to live).
     */
    private fun replaySeek(r: Replay, pos: Long) {
        val info = media ?: return
        val target = pos.coerceIn(0, (r.to - r.from - 5_000).coerceAtLeast(0))
        replayPending = target
        replayJob?.cancel()
        replayJob = scope.launch {
            delay(700)
            val wall = r.from + target
            if (wall >= System.currentTimeMillis() - 60_000) {
                replayPending = null
                onReplayEnd?.invoke(true)
                return@launch
            }
            loadReplay(info, r, wall)
        }
    }

    /** Where playback is (ms): in a replay, from the start of its programme. */
    fun positionMs(): Long = replay?.let { replayPosition(it) } ?: player.currentPosition

    /** How long what's playing is (ms): a replay is as long as its programme. */
    fun lengthMs(): Long = replay?.let { it.to - it.from } ?: player.duration

    /** How far ahead of the playhead data is ready (ms, in the same terms as [positionMs]). */
    fun bufferedMs(): Long = positionMs() + (player.bufferedPosition - player.currentPosition).coerceAtLeast(0L)

    /** Moves playback to [ms] (in a replay, from the start of its programme). */
    fun seekToMs(ms: Long) {
        cancelSkipAim()
        val r = replay
        if (r != null) replaySeek(r, ms) else player.seekTo(ms)
    }

    /**
     * A skip (the remote's Left and Right, the seek bar's steps): lands on the nearest point the
     * picture can start from (a keyframe) within [NEAR_US] of [ms], so it shows straight away instead
     * of first decoding its way to the exact frame. Exact when there's no such point that close.
     */
    fun skipToMs(ms: Long) {
        cancelSkipAim()
        val r = replay
        if (r != null) {
            replaySeek(r, ms)
            return
        }
        player.setSeekParameters(SeekParameters(NEAR_US, NEAR_US))
        player.seekTo(ms)
        // Everything else (Skip intro, chapters, resuming) stays exact. The player takes these in order.
        player.setSeekParameters(SeekParameters.EXACT)
    }

    /**
     * Where a skip waiting to happen will land (the seek bar shows it), or null when none is waiting.
     * Only used on Dolby Vision films, see [skipBy].
     */
    var skipAimMs by mutableStateOf<Long?>(null)
        private set
    private val skipHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val skipNow = Runnable { skipAimMs?.let { skipToMs(it) } }

    private fun cancelSkipAim() {
        skipHandler.removeCallbacks(skipNow)
        skipAimMs = null
    }

    /** Tests have no real picture to look at: this says there is a Dolby Vision one. */
    internal var dolbyVisionForTests = false

    /** Whether the picture playing is Dolby Vision (as the TV is told: a profile 7 film converted to 8.1 counts, one played as HDR10 doesn't). */
    fun playingDolbyVision(): Boolean {
        if (dolbyVisionForTests) return true
        val v = player.videoFormat ?: return false
        return v.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION || v.codecs?.startsWith("dvh") == true || v.codecs?.startsWith("dva") == true
    }

    /**
     * A skip by [deltaMs] from the remote (Left and Right, held or not). Every jump makes the video
     * decoder start over, and on a Dolby Vision film that can make the TV drop out of Dolby Vision and
     * back, which flashes. So on those films the presses are gathered (the seek bar moves along at
     * once) and the picture jumps a single time, a moment after the last press. Anything else jumps
     * straight away, as before.
     */
    fun skipBy(deltaMs: Long) {
        val d = lengthMs()
        fun clamp(t: Long): Long = (if (d > 0 && d != C.TIME_UNSET) t.coerceAtMost((d - 1_000).coerceAtLeast(0)) else t).coerceAtLeast(0)
        if (replay != null || !playingDolbyVision()) {
            skipToMs(clamp(positionMs() + deltaMs))
            return
        }
        skipAimMs = clamp((skipAimMs ?: positionMs()) + deltaMs)
        skipHandler.removeCallbacks(skipNow)
        skipHandler.postDelayed(skipNow, SKIP_GATHER_MS)
    }

    /** The film or episode playing, or null for live TV. */
    var media by mutableStateOf<MediaInfo?>(null)
        private set

    var tracks by mutableStateOf(Tracks.EMPTY)
        private set
    var cues by mutableStateOf<List<Cue>>(emptyList())
        private set

    // ---- subtitle timing (films and series)
    /** Positive: subtitles later; negative: earlier. */
    var subtitleOffsetMs by mutableStateOf(0L)
    /**
     * 1.0, unless the subtitles run at another speed than the film (Auto sync finds this: a release
     * at 25 frames a second against one at 23.976). A subtitle at time T shows at rate × T + offset.
     */
    var subtitleRate by mutableStateOf(1.0)
    /** What the subtitles showed, and when (for showing them later). */
    private val cueHistory = ArrayList<Pair<Long, List<Cue>>>()
    /** Add-on subtitles by their track label, so they can be read directly (for showing them earlier). */
    private var externalLabels: Map<String, String> = emptyMap()
    private val parsedSubs = java.util.concurrent.ConcurrentHashMap<String, List<SubCue>>()
    private var parsing: String? = null

    data class SubCue(val start: Long, val end: Long, val text: String)

    fun setSubtitleOffset(ms: Long) {
        subtitleOffsetMs = ms.coerceIn(-MAX_SYNC_MS, MAX_SYNC_MS)
        media?.let { settings.setSubtitleOffset(it.videoId, subtitleOffsetMs) }
    }

    /** Sets both parts of the subtitle timing (Auto sync's answer), kept for this title. */
    fun setSubtitleTiming(ms: Long, rate: Double) {
        subtitleOffsetMs = ms.coerceIn(-MAX_SYNC_MS, MAX_SYNC_MS)
        subtitleRate = rate
        media?.let {
            settings.setSubtitleOffset(it.videoId, subtitleOffsetMs)
            settings.setSubtitleRate(it.videoId, rate)
        }
    }

    /** The add-on subtitle file in use, if one is selected. */
    private fun selectedExternalUrl(): String? {
        for (g in tracks.groups) {
            if (g.type != C.TRACK_TYPE_TEXT) continue
            for (i in 0 until g.length) if (g.isTrackSelected(i)) g.getTrackFormat(i).label?.let { l -> externalLabels[l]?.let { return it } }
        }
        return null
    }

    /**
     * The subtitle text to show now, allowing for the timing offset (null: show the player's own).
     * Add-on subtitles are read directly, so they can move either way; subtitles inside the video
     * can be moved later.
     */
    fun subtitleTextNow(http: okhttp3.OkHttpClient, scope: CoroutineScope): List<String>? {
        val offset = subtitleOffsetMs
        val rate = subtitleRate
        if (offset == 0L && rate == 1.0) return null
        val raw = player.currentPosition - offset
        // The subtitle file's own time for what is on screen now.
        val pos = if (rate == 1.0) raw else (raw / rate).toLong()
        selectedExternalUrl()?.let { url ->
            val parsed = parsedSubs[url]
            if (parsed == null) {
                if (parsing != url) {
                    parsing = url
                    scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                        val text = runCatching {
                            http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { it.body?.string().orEmpty() }
                        }.getOrNull()
                        if (text != null) parsedSubs[url] = parseSubs(text)
                    }
                }
            } else {
                return parsed.filter { pos >= it.start && pos < it.end }.map { it.text }
            }
        }
        if (offset > 0) {
            val entry = cueHistory.lastOrNull { it.first <= raw } ?: return emptyList()
            return entry.second.mapNotNull { c -> c.text?.toString()?.takeIf { it.isNotBlank() } }
        }
        return null
    }

    private fun parseSubs(text: String): List<SubCue> {
        val out = ArrayList<SubCue>()
        val time = Regex("""(\d{1,2}):(\d{2}):(\d{2})[.,](\d{3})|(\d{2}):(\d{2})[.,](\d{3})""")
        fun ms(m: MatchResult): Long {
            val g = m.groupValues
            return if (g[1].isNotEmpty()) g[1].toLong() * 3_600_000 + g[2].toLong() * 60_000 + g[3].toLong() * 1000 + g[4].toLong()
            else g[5].toLong() * 60_000 + g[6].toLong() * 1000 + g[7].toLong()
        }
        for (b in text.replace("\r", "").split(Regex("\n\\s*\n"))) {
            val lines = b.trim().lines()
            val i = lines.indexOfFirst { "-->" in it }
            if (i < 0) continue
            val times = time.findAll(lines[i]).toList()
            if (times.size < 2) continue
            val body = lines.drop(i + 1).joinToString("\n").replace(Regex("<[^>]+>"), "").replace(Regex("\\{[^}]*\\}"), "").trim()
            if (body.isNotEmpty()) out.add(SubCue(ms(times[0]), ms(times[1]), body))
        }
        return out
    }

    // ---- Auto sync: add-on subtitles lined up with the film by listening to it

    /** Whether Auto sync is listening now. */
    var syncBusy by mutableStateOf(false)
        private set

    /** What Auto sync is doing or found, in words for the Subtitles panel (null: nothing yet). */
    var syncStatus by mutableStateOf<String?>(null)
        private set

    /** A short note over the picture when Auto sync has finished (cleared by whoever shows it). */
    var syncNote by mutableStateOf<String?>(null)

    private var syncJob: Job? = null

    /**
     * Starts Auto sync for the add-on subtitle showing, or stops it if it is running. It listens as the
     * film plays (a few minutes of people talking are needed) and matches when they speak against
     * when the subtitles are on; nothing changes unless the match is clear and holds up.
     */
    fun autoSync() {
        if (syncJob?.isActive == true) {
            cancelAutoSync()
            syncStatus = "Stopped."
            return
        }
        val m = media ?: return
        val url = selectedExternalUrl()
        if (url == null) {
            syncStatus = "Pick one of the add-on subtitles first (they're named after the add-on). Subtitles inside the video are already in time with it."
            return
        }
        syncBusy = true
        syncStatus = "Starting…"
        syncJob = scope.launch {
            try {
                runAutoSync(m.videoId, url)
            } finally {
                syncBusy = false
            }
        }
    }

    /** Stops Auto sync without a word (a new film, or the film was stopped). */
    fun cancelAutoSync() {
        syncJob?.cancel()
        syncJob = null
        syncBusy = false
        syncStatus = null
    }

    private suspend fun runAutoSync(videoId: String, url: String) {
        val http = (appContext.applicationContext as com.zapp.tv.ZappApp).sharedHttp
        syncStatus = "Reading the subtitles…"
        val cues = parsedSubs[url] ?: kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val text = http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { it.body?.string().orEmpty() }
                parseSubs(text)
            }.getOrNull()
        }?.also { parsedSubs[url] = it }
        if (cues == null || cues.size < com.zapp.tv.data.SubtitleSync.MIN_CUES) {
            syncStatus = "Couldn't read enough of those subtitles to match them."
            return
        }
        val starts = LongArray(cues.size) { cues[it].start }
        val ends = LongArray(cues.size) { cues[it].end }
        // A clear match is taken once it comes up again, at least half a minute of listening later.
        var anchor: com.zapp.tv.data.SubtitleSync.Result? = null
        var anchorHeard = 0.0
        var lastTry = -100.0
        while (true) {
            if (media?.videoId != videoId || selectedExternalUrl() != url) {
                // A different film or subtitle now: whatever this was doing no longer applies.
                syncStatus = null
                return
            }
            if (speech.hearable == false) {
                syncStatus = "The sound of this film goes straight to your TV or amplifier as it is, so there is nothing here to listen to. " +
                    "It works with sound the box decodes itself, so another audio track (Audio menu) may do."
                return
            }
            val heard = speech.secondsHeard()
            if (heard >= SYNC_FIRST_TRY_S && heard - lastTry >= 5.0) {
                lastTry = heard
                // The sound's clock has to be the film's: a sound far from where the picture is can't be matched.
                val at = speech.lastTimeUs
                if (player.isPlaying && at >= 0 && abs(at / 1000 - player.currentPosition) > 30_000) {
                    syncStatus = "Couldn't tell where in the film the sound is, so nothing was changed."
                    return
                }
                val snap = speech.snapshot()
                val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    val (a, valid) = com.zapp.tv.data.SubtitleSync.speechFrom(snap.db, snap.heard)
                    com.zapp.tv.data.SubtitleSync.solve(a, valid, starts, ends)
                }
                if (result != null && result.confident) {
                    val held = anchor
                    if (held != null && held.agreesWith(result) && heard - anchorHeard >= SYNC_HOLD_S) {
                        applySync(result)
                        return
                    }
                    if (held == null || !held.agreesWith(result)) {
                        anchor = result
                        anchorHeard = heard
                    }
                }
            }
            if (heard >= SYNC_GIVE_UP_S) {
                syncStatus = "Couldn't find a clear match after ${SYNC_GIVE_UP_S.toInt() / 60} minutes of listening, so nothing was changed. " +
                    "These subtitles may be for a different cut of the film. Try another one from the Subtitles menu."
                return
            }
            val m = heard.toInt() / 60
            val sec = heard.toInt() % 60
            syncStatus = "Listening: %d:%02d so far. Keep watching; it needs some talking, and takes a few minutes.".format(Locale.UK, m, sec)
            delay(10_000)
        }
    }

    private fun applySync(r: com.zapp.tv.data.SubtitleSync.Result) {
        val off = r.offsetMs
        val rate = r.rate
        val inTime = abs(off) < 150 && rate == 1.0
        setSubtitleTiming(if (inTime) 0L else off, rate)
        val parts = ArrayList<String>()
        if (abs(off) >= 150) parts.add("moved %.1f s %s".format(Locale.UK, abs(off) / 1000.0, if (off > 0) "later" else "earlier"))
        if (rate != 1.0) parts.add("%s %.1f%%".format(Locale.UK, if (rate > 1.0) "stretched" else "tightened", abs(rate - 1.0) * 100))
        val note = if (inTime) "The subtitles were already in time" else "Subtitles synced: " + parts.joinToString(", ")
        syncStatus = "$note. Kept for this title; Left and Right on Sync below fine-tune it."
        syncNote = note
    }

    var channel by mutableStateOf<Channel?>(null)
        private set
    var buffering by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var aspect by mutableFloatStateOf(16f / 9f)
    /** Height of the picture now playing, in pixels (0 until known). */
    var videoHeight by mutableIntStateOf(0)
    var videoWidth by mutableIntStateOf(0)
        private set

    /** How the picture fills the screen: 0 fit, 1 fill (crop the edges), 2 stretch. */
    var pictureMode by mutableIntStateOf(0)

    /**
     * Night mode: evens out the sound for late-night watching. Loud moments (explosions, music) are
     * held down and quiet ones (speech) brought up, so you can hear the dialogue without waking
     * the house. Android's dynamics processor (a compressor and a limiter) on the film's sound.
     * (It can't work while sound goes to an amplifier untouched, e.g. Dolby passthrough.)
     */
    var boost by mutableStateOf(false)
        private set
    private var night: android.media.audiofx.DynamicsProcessing? = null
    private var lift: android.media.audiofx.LoudnessEnhancer? = null

    fun toggleBoost(on: Boolean) {
        boost = on
        applyBoost()
    }

    private fun applyBoost() {
        runCatching { night?.release() }
        runCatching { lift?.release() }
        night = null
        lift = null
        if (!boost) return
        val session = player.audioSessionId
        if (session == C.AUDIO_SESSION_ID_UNSET) return
        try {
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                val channels = (player.audioFormat?.channelCount ?: 2).coerceIn(1, 8)
                val cfg = android.media.audiofx.DynamicsProcessing.Config.Builder(
                    android.media.audiofx.DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                    channels,
                    false, 0, // no EQ before
                    true, 1, // one-band compressor
                    false, 0, // no EQ after
                    true, // a limiter at the end
                ).build()
                val dp = android.media.audiofx.DynamicsProcessing(0, session, cfg)
                for (ch in 0 until channels) {
                    val band = dp.getMbcBandByChannelIndex(ch, 0)
                    band.attackTime = 3f
                    band.releaseTime = 180f
                    band.ratio = 4f
                    band.threshold = -32f
                    band.kneeWidth = 6f
                    band.noiseGateThreshold = -90f
                    band.expanderRatio = 1f
                    band.preGain = 0f
                    band.postGain = 10f
                    dp.setMbcBandByChannelIndex(ch, 0, band)
                    val limiter = dp.getLimiterByChannelIndex(ch)
                    limiter.isEnabled = true
                    limiter.attackTime = 1f
                    limiter.releaseTime = 60f
                    limiter.ratio = 10f
                    limiter.threshold = -3f
                    limiter.postGain = 0f
                    dp.setLimiterByChannelIndex(ch, limiter)
                }
                dp.enabled = true
                night = dp
            } else {
                lift = android.media.audiofx.LoudnessEnhancer(session).apply {
                    setTargetGain(500)
                    enabled = true
                }
            }
        } catch (e: Exception) {
            night = null
            lift = null
        }
    }

    /** True while the fullscreen player owns the video output. */
    var fullscreen by mutableStateOf(false)

    private var retries = 0
    private var retryJob: Job? = null
    private var pendingPercent: Double? = null

    /** The channel playing has shown a picture since it was opened. */
    private var started = false

    /** A channel won't start: the app can take over with another version (true), or false to go on trying. */
    var onWontStart: ((Channel) -> Boolean)? = null

    /** The app had no other version: tried again as usual. */
    fun keepTrying() {
        started = true
        retry()
    }

    private val listener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (boost) applyBoost()
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.height > 0) videoHeight = videoSize.height
            if (videoSize.width > 0) videoWidth = videoSize.width
            if (videoSize.height > 0 && videoSize.width > 0) {
                aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            buffering = playbackState == Player.STATE_BUFFERING
            // The channel stopped coming, and asking again didn't help.
            if (playbackState == Player.STATE_ENDED && through && media == null && tsWatch?.isActive != true) error = "This channel isn't playing right now."
            // A replay played to its end: on to whatever comes next.
            if (playbackState == Player.STATE_ENDED && replay != null && replayPending == null) onReplayEnd?.invoke(false)
            if (playbackState == Player.STATE_READY) {
                if (liveAnchor == null && windowed()) {
                    liveAnchor = android.os.SystemClock.elapsedRealtime() - fixedPosition() - anchorBehind
                    anchorBehind = 0L
                }
                retries = 0
                started = true
                error = null
                val pct = pendingPercent
                val d = player.duration
                if (pct != null && d > 0 && d != C.TIME_UNSET) {
                    pendingPercent = null
                    player.seekTo((d * pct / 100).toLong())
                }
            }
        }

        override fun onTracksChanged(t: Tracks) {
            tracks = t
            dolbyVisionOnly = noDolbyVision && media != null && replay == null &&
                t.groups.any { g -> g.type == C.TRACK_TYPE_VIDEO && (0 until g.length).any { g.isTrackSelected(it) && isDolbyVision(g.getTrackFormat(it)) } }
            // Late subtitles just loaded because one was picked from the menu: turn that one on.
            // (Several can share a name, "English · OpenSubtitles", so it's the nth of that name.)
            val (want, nth) = pickWhenLoaded ?: return
            var seen = 0
            for (g in t.groups) {
                if (g.type != C.TRACK_TYPE_TEXT) continue
                for (i in 0 until g.length) {
                    if (g.getTrackFormat(i).label == want && seen++ == nth) {
                        pickWhenLoaded = null
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                            .build()
                        return
                    }
                }
            }
        }

        override fun onCues(cueGroup: CueGroup) {
            cues = cueGroup.cues
            if (media != null) {
                cueHistory.add(player.currentPosition to cueGroup.cues)
                while (cueHistory.size > 400) cueHistory.removeAt(0)
            }
        }

        override fun onPlayerError(e: PlaybackException) {
            // A replay link that won't play: the provider's other form, if it has one.
            val m = media
            if (replay != null && m != null && replayOthers.isNotEmpty()) {
                val next = replayOthers.first()
                replayOthers = replayOthers.drop(1)
                playMedia(m.copy(url = next), 0, keepReplay = true)
                return
            }
            // Paused for longer than an HLS channel is kept: on from the oldest moment there is.
            if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && windowed() && player.duration > 60_000) {
                anchorBehind = (player.duration - 20_000).coerceAtLeast(0)
                liveAnchor = null
                player.seekTo(5_000)
                player.prepare()
                return
            }
            // A live channel that never started: another version of it, after one more try, if there is one.
            val live = channel
            if (retries >= 1 && live != null && m == null && replay == null && !started && onWontStart?.invoke(live) == true) return
            if (retries < 3) {
                retries += 1
                val attempt = retries
                retryJob?.cancel()
                retryJob = scope.launch {
                    delay(1_000L * attempt)
                    liveAnchor = null
                    player.seekToDefaultPosition()
                    player.prepare()
                }
            } else {
                buffering = false
                error = "This channel isn't playing right now."
            }
        }
    }

    // Counts watching time for Your month / Your year (every half minute while something plays).
    init {
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(30_000)
                if (player.isPlaying && !fullscreenPreviewOnly() && !settings.incognito) {
                    runCatching { com.zapp.tv.data.WatchLog.add(appContext, if (media != null) "vod" else "live", channel?.name, 30) }
                }
            }
        }
    }

    /** A channel playing only as a small preview (Live TV corner, Home header) isn't counted as watching. */
    private fun fullscreenPreviewOnly(): Boolean = media == null && !fullscreen

    /** For Stream info: which decoders the box chose, and whether the sound leaves it undecoded. */
    private var videoDecoderName: String? = null
    private var audioDecoderName: String? = null
    private var audioOutEncoding: Int = C.ENCODING_INVALID

    @OptIn(UnstableApi::class)
    private val decoders = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
        override fun onVideoDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
            videoDecoderName = decoderName
        }

        override fun onDroppedVideoFrames(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
            framesDropped(droppedFrames)
        }

        override fun onAudioDecoderInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
            audioDecoderName = decoderName
        }

        override fun onAudioTrackInitialized(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig) {
            audioOutEncoding = audioTrackConfig.encoding
        }
    }

    /** Measures the frame rate of live channels from the frames themselves (their streams rarely say). */
    private val liveRate = LiveFrameRate()

    /** Pictures a second of what's playing, timed as they come; null until there have been enough of them. */
    val measuredFps: Float? get() = liveRate.fps

    /** HDR or Dolby Vision is on the screen. */
    val showsHdr: Boolean get() = dynamicRange() != null

    /** Watches how evenly frames reach the screen (Stream info); passes each on to [liveRate]. */
    private val pacing = FramePacing(liveRate)

    init {
        timeshift.onTooSlow = { scope.launch { easeOff() } }
        player.addListener(listener)
        player.addAnalyticsListener(decoders)
        player.setVideoFrameMetadataListener(pacing)
    }

    fun isOn(c: Channel?): Boolean = c != null && channel?.streamUrl == c.streamUrl

    /** What's actually playing, in short: "4K", "HDR10", "23.976 fps", "Dolby Atmos 5.1". */
    @OptIn(UnstableApi::class)
    fun techParts(): List<String> {
        val sound = listOfNotNull(soundFormat(), soundChannels()).joinToString(" ").takeIf { it.isNotBlank() }
        return listOfNotNull(resolution(), dynamicRange(), frameRateLabel(), sound)
    }

    /**
     * The frame rate as "24 fps", "23.976 fps" or "60 fps": the film's own rate when it's known,
     * else what the stream says, else (live channels) what was measured from the frames; null if none.
     */
    @OptIn(UnstableApi::class)
    fun frameRateLabel(): String? {
        val f = (DisplayMatch.videoFps ?: player.videoFormat?.frameRate?.takeIf { it > 1f } ?: liveRate.fps)?.takeIf { it > 1f } ?: return null
        val number = if (abs(f - Math.round(f)) < 0.01f) "${Math.round(f)}" else String.format(java.util.Locale.UK, "%.3f", f).trimEnd('0').trimEnd('.')
        return "$number fps"
    }

    /**
     * The badges by the title in the player: the picture and sound worth showing off ("4K",
     * "Dolby Vision", "Dolby Atmos", "5.1"). Plain AAC and stereo stay in Stream info; the frame rate
     * is a badge on Live TV only.
     */
    fun techBadges(): List<String> = listOfNotNull(
        resolution(),
        dynamicRange(),
        soundFormat()?.takeIf { it != "AAC" },
        soundChannels()?.takeIf { it != "Mono" && it != "Stereo" },
    )

    @OptIn(UnstableApi::class)
    private fun resolution(): String? {
        val v = player.videoFormat
        val h = if (videoHeight > 0) videoHeight else v?.height ?: 0
        val w = if (videoWidth > 0) videoWidth else v?.width ?: 0
        // By width first: widescreen films have the black bars cropped off, so a 4K film is
        // 3840 wide but often only about 1600 tall (that used to read as "1080p").
        return when {
            w >= 3200 || h >= 2000 -> "4K"
            w >= 1800 || h >= 1000 -> "1080p"
            w >= 1200 || h >= 700 -> "720p"
            w > 0 || h > 0 -> "SD"
            else -> null
        }
    }

    @OptIn(UnstableApi::class)
    private fun dynamicRange(): String? {
        val v = player.videoFormat ?: return null
        return when {
            v.customData is Hdr10BaseMark -> "HDR10"
            v.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION || v.codecs?.startsWith("dvh") == true || v.codecs?.startsWith("dva") == true -> "Dolby Vision"
            v.colorInfo?.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10"
            v.colorInfo?.colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
            else -> null
        }
    }

    @OptIn(UnstableApi::class)
    private fun soundFormat(): String? = when (player.audioFormat?.sampleMimeType) {
        MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Atmos"
        MimeTypes.AUDIO_TRUEHD -> "Dolby TrueHD"
        MimeTypes.AUDIO_E_AC3 -> "Dolby Digital+"
        MimeTypes.AUDIO_AC3 -> "Dolby Digital"
        MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> "DTS"
        MimeTypes.AUDIO_AAC -> "AAC"
        else -> null
    }

    @OptIn(UnstableApi::class)
    private fun soundChannels(): String? = when (val n = player.audioFormat?.channelCount) {
        null, Format.NO_VALUE -> null
        1 -> "Mono"
        2 -> "Stereo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "${n}ch"
    }

    fun play(c: Channel, preview: Boolean = false) {
        FilmStartBuffer.film = false
        if (isOn(c) && error == null && player.playbackState != Player.STATE_IDLE) {
            // Already playing, in the corner or through the copy: going full screen carries on with the
            // same stream, so there's no reconnect and no wait, and what plays is kept from here on.
            channel = c
            if (!preview) {
                previewOnly = false
                if (!tooHeavy.contains(resolve(c))) startKeeping()
            }
            return
        }
        previewOnly = preview
        afterHold = null
        started = false
        retryJob?.cancel()
        replayJob?.cancel()
        replay = null
        replayPending = null
        retries = 0
        error = null
        buffering = true
        channel = c
        media = null
        cancelAutoSync()
        speech.enabled = false
        cues = emptyList()
        liveRate.reset()
        pacing.reset()
        applyPreferences()
        dataSourceFactory.setDefaultRequestProperties(emptyMap())
        player.setMediaItem(liveSource(c))
        player.prepare()
        player.playWhenReady = true
    }

    /**
     * Left full screen with the channel still playing in the corner: the same stream carries on, at live
     * and without the rolling copy, so the list stays light to move through.
     */
    fun backToPreview() {
        if (channel == null || media != null || !settings.preview) return
        previewOnly = true
        if (!through) return
        if (behindLive() > 1_000) goLive()
        player.playWhenReady = true
        timeshift.light()
        timeshiftOn = false
    }

    /** Plays a film or episode, optionally from where it was left. */
    fun playMedia(info: MediaInfo, startMs: Long, startPercent: Double? = null, keepReplay: Boolean = false) {
        cancelSkipAim()
        afterHold = null
        pauseWatch?.cancel()
        lastPause = null
        // The synchronous decoder option needs a new player; one that is on screen keeps its own until next time.
        if (!fullscreen && builtWithSyncCodec != settings.syncCodec) rebuildPlayer()
        if (!keepReplay) {
            replayJob?.cancel()
            replay = null
            replayPending = null
        }
        FilmStartBuffer.film = true
        dolbyVisionOnly = false
        lateSubtitles = emptyList()
        pickWhenLoaded = null
        pendingPercent = if (startMs <= 0 && startPercent != null && startPercent > 1 && startPercent < 95) startPercent else null
        retryJob?.cancel()
        retries = 0
        error = null
        buffering = true
        channel = null
        endCopy()
        media = info
        cues = emptyList()
        liveRate.reset()
        pacing.reset()
        VideoFormatNotes.clear()
        cueHistory.clear()
        subtitleOffsetMs = settings.subtitleOffset(info.videoId)
        subtitleRate = settings.subtitleRate(info.videoId)
        cancelAutoSync()
        speech.reset()
        speech.enabled = true
        externalLabels = labelMap(info.subtitles)
        applyPreferences(vod = true)
        dataSourceFactory.setDefaultRequestProperties(info.headers)
        player.setMediaItem(mediaItemFor(info), startMs.coerceAtLeast(0))
        player.prepare()
        player.playWhenReady = true
    }

    /**
     * Add-on subtitles that arrived after the film started, while subtitles weren't wanted
     * automatically: offered in the Subtitles menu, and only loaded (which means reloading the film
     * from where it is, a moment's pause) when one is picked.
     */
    var lateSubtitles by mutableStateOf<List<com.zapp.tv.addons.ExternalSubtitle>>(emptyList())
        private set
    /** A late subtitle picked from the menu (its name, and which of that name), turned on once loaded. */
    private var pickWhenLoaded: Pair<String, Int>? = null

    /**
     * The menu's names for add-on subtitles (also their track labels once loaded). Files from one
     * add-on in one language would share a name, so the later ones are numbered: "English · OpenSubtitles (2)".
     * Each name is then one file: without this, a subtitle moved by the timing control was read from
     * the wrong one of them.
     */
    private fun subtitleLabels(subs: List<com.zapp.tv.addons.ExternalSubtitle>): List<String> = uniqueSubtitleLabels(subs)

    private fun labelMap(subs: List<com.zapp.tv.addons.ExternalSubtitle>): Map<String, String> =
        subtitleLabels(subs).zip(subs.map { it.url }).toMap()

    /** The menu's names for the subtitles that arrived after the start. */
    fun lateSubtitleLabels(): List<String> = subtitleLabels(lateSubtitles)

    /**
     * Add-on subtitles that arrived after the film started. Loading them means reloading the film
     * from where it is, so that only happens straight away when subtitles come on by themselves
     * (Settings) and none are showing yet; otherwise they wait in the menu ([lateSubtitles]).
     */
    fun addSubtitles(subs: List<com.zapp.tv.addons.ExternalSubtitle>) {
        val m = media ?: return
        if (subs.isEmpty() || m.subtitles.isNotEmpty()) return
        if (!settings.subtitlesOn || subtitlesShowing) {
            lateSubtitles = subs
            return
        }
        loadLate(subs)
    }

    /** A late subtitle picked from the menu: loaded (with the rest that came late), then turned on. */
    fun useLateSubtitle(sub: com.zapp.tv.addons.ExternalSubtitle) {
        val subs = lateSubtitles.ifEmpty { return }
        val label = subtitleLabels(subs).getOrNull(subs.indexOfFirst { it === sub }) ?: return
        lateSubtitles = emptyList()
        pickWhenLoaded = label to 0
        loadLate(subs)
    }

    private fun loadLate(subs: List<com.zapp.tv.addons.ExternalSubtitle>) {
        val m = media ?: return
        val with = m.copy(subtitles = subs)
        media = with
        externalLabels = labelMap(subs)
        val at = player.currentPosition
        val playing = player.playWhenReady
        player.setMediaItem(mediaItemFor(with), at.coerceAtLeast(0))
        player.prepare()
        player.playWhenReady = playing
    }

    private fun mediaItemFor(info: MediaInfo): MediaItem {
        val labels = subtitleLabels(info.subtitles)
        return MediaItem.Builder()
            .setUri(info.url)
            .setSubtitleConfigurations(
                info.subtitles.mapIndexed { i, s ->
                    val lang = com.zapp.tv.addons.normalizeLang(s.lang)
                    MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(s.url))
                        .setMimeType(if (s.url.substringBefore('?').endsWith(".vtt", true)) MimeTypes.TEXT_VTT else MimeTypes.APPLICATION_SUBRIP)
                        .setLanguage(lang.ifBlank { null })
                        .setLabel(labels[i])
                        .build()
                },
            )
            .build()
    }

    fun retry() {
        media?.let { m ->
            val at = player.currentPosition
            playMedia(m, at)
            return
        }
        val c = channel ?: return
        error = null
        retries = 0
        buffering = true
        player.setMediaItem(liveSource(c))
        player.prepare()
        player.playWhenReady = true
    }

    /** Subtitles on or off for the film now starting only (null: as in Settings). */
    var subtitlesOverride: Boolean? = null

    /** Audio language and subtitle defaults from Settings; clears any per-stream choices. */
    fun applyPreferences(vod: Boolean = false) {
        val b = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setPreferredAudioLanguage(settings.audioLanguage.ifEmpty { null })
        // Settings, Playback, Advanced: films only, Android doesn't ask the TV for a refresh rate of its own.
        player.setVideoChangeFrameRateStrategy(
            if (vod && settings.handsOffRefresh) C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF else C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS,
        )
        // Films and series have their own on/off, separate from live TV.
        if (if (vod) subtitlesOverride ?: settings.vodSubtitlesOn else settings.subtitlesOn) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setPreferredTextLanguage(settings.subtitleLanguage.ifEmpty { Locale.getDefault().language })
                .setSelectUndeterminedTextLanguage(true)
        } else {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        player.trackSelectionParameters = b.build()
        // Settings, Playback, Advanced: tunneled playback, films only. Set on the selector, after the
        // line above (plain track selection parameters don't carry it, and would clear it).
        val selector = player.trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector
        selector?.setParameters(selector.buildUponParameters().setTunnelingEnabled(vod && settings.tunneledPlayback).build())
    }

    fun choices(type: Int): List<TrackChoice> {
        val list = ArrayList<TrackChoice>()
        for (group in tracks.groups) {
            if (group.type != type) continue
            for (i in 0 until group.length) {
                if (!group.isTrackSupported(i)) continue
                val f = group.getTrackFormat(i)
                list.add(
                    TrackChoice(
                        label = f.label?.takeIf { it.isNotBlank() } ?: languageName(f.language) ?: "Track ${list.size + 1}",
                        detail = if (type == C.TRACK_TYPE_AUDIO) audioDetail(f) else textDetail(f),
                        selected = group.isTrackSelected(i),
                        group = group,
                        index = i,
                    ),
                )
            }
        }
        // Your preferred language (English unless you changed it) comes first in the menus.
        val preferred = (if (type == C.TRACK_TYPE_AUDIO) settings.audioLanguage else settings.subtitleLanguage).ifEmpty { "en" }
        return list.sortedBy { c ->
            val lang = c.group.getTrackFormat(c.index).language?.lowercase().orEmpty()
            if (lang == preferred || lang.startsWith("$preferred-") || (preferred == "en" && lang == "eng")) 0 else 1
        }
    }

    val subtitlesShowing: Boolean
        get() = tracks.groups.any { it.type == C.TRACK_TYPE_TEXT && it.isSelected }

    fun select(choice: TrackChoice) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(choice.group.type, false)
            .setOverrideForType(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.index))
            .build()
    }

    fun subtitlesOff() {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .build()
        cues = emptyList()
    }

    /** Technical details for the stream info panel. */
    fun details(): List<Pair<String, String>> {
        val rows = ArrayList<Pair<String, String>>()
        player.videoFormat?.let { v ->
            if (v.width > 0 && v.height > 0) rows.add("Resolution" to "${v.width} × ${v.height}")
            val streamFps = DisplayMatch.videoFps ?: v.frameRate.takeIf { it > 0 }
            val fps = streamFps ?: liveRate.fps
            if (fps != null) rows.add("Frame rate" to String.format(Locale.UK, "%.3f", fps).trimEnd('0').trimEnd('.') + " fps" + if ((streamFps != null && DisplayMatch.videoFpsMeasured) || streamFps == null) " (measured)" else "")
            if (media != null) rows.add("File says" to (VideoFormatNotes.declaredFps?.let { FramePacing.rate(it) + " fps" } ?: "no frame rate"))
            rows.add("Video" to codecName(v.sampleMimeType, v.codecs))
            val converted = v.customData as? Profile7Mark
            val plain = v.customData as? Hdr10BaseMark
            if (plain != null) {
                rows.add("Dolby Vision" to "Profile ${plain.profile}, played as HDR10")
            } else if (converted != null) {
                rows.add("Dolby Vision" to (converted.layer?.let { "Profile 7 ($it), converted to 8.1" } ?: "Profile 7, converted to 8.1"))
            } else {
                dolbyVisionProfile(v.codecs)?.let { rows.add("Dolby Vision" to it) }
            }
            videoDecoderName?.let { rows.add("Video decoder" to it) }
            rows.addAll(pacing.rows(streamFps ?: liveRate.fps, (player.trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector)?.parameters?.tunnelingEnabled == true))
            if (v.bitrate > 0) rows.add("Video bitrate" to "${v.bitrate / 1000} kbps")
        }
        player.audioFormat?.let { a ->
            rows.add("Audio" to audioDetail(a))
            if (a.sampleRate > 0) rows.add("Sample rate" to "${a.sampleRate / 1000.0} kHz".replace(".0 ", " "))
            // Who turns the sound into sound: the TV or amplifier (passed on untouched), the box's
            // own decoder, or the box's processor (FFmpeg, for DTS, TrueHD and the like).
            val soundBy = when {
                audioOutEncoding != C.ENCODING_INVALID && !androidx.media3.common.util.Util.isEncodingLinearPcm(audioOutEncoding) -> "Your TV or amplifier (passed on)"
                audioDecoderName?.contains("ffmpeg", ignoreCase = true) == true -> "The box's processor (software)"
                audioDecoderName != null -> "The box (hardware)"
                else -> null
            }
            soundBy?.let { rows.add("Sound decoded by" to it) }
        }
        // For a pause that stops the sound but not the picture: what was on at the time.
        if (media != null) {
            val tunneled = (player.trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector)?.parameters?.tunnelingEnabled == true
            if (!tunneled) rows.add("Tunneling" to "Off")
            lastPause?.let { rows.add("Last pause" to it) }
            rows.add("Scrubbing mode" to if (player.isScrubbingModeEnabled) "On (the sound is off while it is)" else "Off")
        }
        // What the TV itself is showing (to check frame rate matching).
        runCatching {
            (appContext.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplay(android.view.Display.DEFAULT_DISPLAY)?.mode
        }.getOrNull()?.let { m ->
            rows.add("TV" to "${m.physicalWidth} × ${m.physicalHeight} at " + String.format(Locale.UK, "%.3f", m.refreshRate).trimEnd('0').trimEnd('.') + " Hz")
        }
        if (media != null) DisplayMatch.switchResult?.let { rows.add("TV switch" to it) }
        val buffered = player.totalBufferedDuration
        if (buffered > 0) rows.add("Buffered" to String.format(Locale.UK, "%.1f s", buffered / 1000.0))
        player.videoDecoderCounters?.let {
            it.ensureUpdated()
            rows.add("Dropped frames" to it.droppedBufferCount.toString())
            rows.add("Skipped frames" to it.skippedOutputBufferCount.toString())
            if (it.maxConsecutiveDroppedBufferCount > 1) rows.add("Longest drop run" to "${it.maxConsecutiveDroppedBufferCount} frames")
        }
        if (rows.isEmpty()) rows.add("Status" to "Waiting for the stream")
        return rows
    }

    // ---- the TV switching mode before a film has been matched: held meanwhile, then on as it was

    /** Whether to play once the switch is done (null: not held). Pausing during it changes this. */
    private var afterHold: Boolean? = null

    fun holdForDisplay() {
        afterHold = player.playWhenReady
        player.playWhenReady = false
    }

    fun letGoAfterDisplay() {
        val play = afterHold ?: return
        afterHold = null
        player.playWhenReady = play
    }

    private var mediaKeyAt = 0L

    /** The remote's own play/pause key. TVs that pass their remote on can send it twice for one press: that's one. */
    fun mediaKey() {
        val t = android.os.SystemClock.elapsedRealtime()
        if (t - mediaKeyAt < 350) return
        mediaKeyAt = t
        togglePause()
    }

    private var pauseWatch: Job? = null
    /** What came of the last pause, for Stream info. */
    private var lastPause: String? = null

    /**
     * Makes sure a paused film's picture has stopped too. Now and then a box went on showing it with the sound off:
     * if frames still reach the screen after a pause, the film is set to where it is, which empties the decoder. A
     * tunneled film's frames can't be counted (the box shows them itself), so there it's always done.
     */
    private fun watchPause() {
        pauseWatch?.cancel()
        if (media == null) return
        pauseWatch = scope.launch {
            delay(300)
            if (player.playWhenReady || media == null) return@launch
            val tunneled = pacing.count == 0L &&
                (player.trackSelector as? androidx.media3.exoplayer.trackselection.DefaultTrackSelector)?.parameters?.tunnelingEnabled == true
            if (tunneled) {
                player.seekTo(player.currentPosition)
                lastPause = "Tunneled: stopped by hand"
                return@launch
            }
            val frames = pacing.count
            val at = player.currentPosition
            delay(600)
            if (player.playWhenReady || media == null) return@launch
            val ran = pacing.count - frames
            if (ran > 5) {
                player.seekTo(player.currentPosition)
                lastPause = "The picture ran on ($ran frames, ${player.currentPosition - at} ms): stopped"
            } else {
                lastPause = "Picture and sound stopped"
            }
        }
    }

    fun togglePause() {
        afterHold?.let {
            afterHold = !it
            return
        }
        // Scrubbing mode (holding Left or Right) switches the sound off; it never stays on through a pause.
        if (player.isScrubbingModeEnabled) player.setScrubbingModeEnabled(false)
        // A channel that is only passing through is kept from here, so playing picks up where you paused.
        if (player.playWhenReady && fullscreen && error == null) startKeeping()
        player.playWhenReady = !player.playWhenReady
        if (player.playWhenReady) pauseWatch?.cancel() else watchPause()
    }

    fun stop() {
        cancelSkipAim()
        afterHold = null
        pauseWatch?.cancel()
        cancelAutoSync()
        speech.enabled = false
        retryJob?.cancel()
        replayJob?.cancel()
        replay = null
        replayPending = null
        endCopy()
        player.stop()
        player.clearMediaItems()
        channel = null
        media = null
        buffering = false
        error = null
    }

    /** Whether the picture playing now is Dolby Vision or HDR. */
    fun playingHdr(): Boolean {
        val v = player.videoFormat ?: return false
        if (v.customData is Hdr10BaseMark) return true
        if (v.sampleMimeType == MimeTypes.VIDEO_DOLBY_VISION || v.codecs?.startsWith("dvh") == true || v.codecs?.startsWith("dva") == true) return true
        val transfer = v.colorInfo?.colorTransfer
        return transfer == C.COLOR_TRANSFER_ST2084 || transfer == C.COLOR_TRANSFER_HLG
    }

    /**
     * Stops the film and leaves the screen it was on. After Dolby Vision or HDR the video decoder
     * is let go of completely, not just parked: a stopped player keeps its decoder, and some boxes
     * then stay in Dolby Vision/HDR output while the app's own (ordinary) screens are drawn, which
     * shows as a black screen or wrong colours until the box is restarted. Releasing the player
     * frees the decoder so the TV drops back to its normal picture; a fresh player is made for
     * whatever plays next. Anything else is just stopped, as before.
     */
    fun stopAndLetGoOfPicture() {
        val hdr = playingHdr()
        stop()
        if (hdr) {
            rebuildPlayer()
            letGoOfHdrAt = System.currentTimeMillis()
        }
    }

    /** When a Dolby Vision or HDR picture was last let go of (the TV's picture changes soon after). */
    var letGoOfHdrAt = 0L
        private set

    private fun rebuildPlayer() {
        val old = player
        old.removeListener(listener)
        old.removeAnalyticsListener(decoders)
        player = createPlayer(context, settings.largeBuffer, settings.syncCodec, dataSourceFactory, videoOptions(), speech) { settings.convertProfile7 }
        builtWithSyncCodec = settings.syncCodec
        player.addListener(listener)
        player.addAnalyticsListener(decoders)
        liveRate.reset()
        pacing.reset()
        player.setVideoFrameMetadataListener(pacing)
        // The night-mode sound effect belongs to the old player's audio session.
        applyBoost()
        runCatching { old.release() }
    }

    fun release() {
        retryJob?.cancel()
        runCatching { night?.release() }
        runCatching { lift?.release() }
        timeshift.stop()
        player.removeListener(listener)
        player.release()
    }

    companion object {
        /** The furthest the subtitles can be moved by hand or by Auto sync. */
        const val MAX_SYNC_MS = 300_000L
        /** Auto sync's first try comes after this many seconds of film were heard, and it gives up after this many. */
        const val SYNC_FIRST_TRY_S = 150.0
        const val SYNC_GIVE_UP_S = 720.0
        /** A match must come up again after this much more listening before it is used. */
        const val SYNC_HOLD_S = 30.0

        /** How far either side of the aimed-for spot a skip may land (to start from a keyframe). */
        const val NEAR_US = 2_000_000L

        /** How long after the last press a Dolby Vision skip waits, to gather the presses into one jump. */
        const val SKIP_GATHER_MS = 600L

        fun languageName(code: String?): String? {
            val c = code?.trim()?.takeIf { it.isNotEmpty() && it != "und" } ?: return null
            val name = Locale.forLanguageTag(c).getDisplayLanguage(Locale.UK)
            return name.takeIf { it.isNotBlank() && it != c } ?: c.uppercase()
        }

        private fun codecName(mime: String?, codecs: String?): String = when (mime) {
            MimeTypes.VIDEO_H264 -> "H.264"
            MimeTypes.VIDEO_H265 -> "HEVC (H.265)"
            MimeTypes.VIDEO_AV1 -> "AV1"
            MimeTypes.VIDEO_VP9 -> "VP9"
            MimeTypes.VIDEO_MPEG2 -> "MPEG-2"
            MimeTypes.AUDIO_AAC -> "AAC"
            MimeTypes.AUDIO_AC3 -> "Dolby Digital"
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital Plus"
            MimeTypes.AUDIO_AC4 -> "Dolby AC-4"
            MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
            MimeTypes.AUDIO_TRUEHD -> "Dolby TrueHD"
            MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2 -> "MPEG audio"
            MimeTypes.AUDIO_OPUS -> "Opus"
            else -> codecs?.substringBefore('.')?.uppercase() ?: mime?.substringAfter('/')?.uppercase() ?: "Unknown"
        }

        private fun audioDetail(f: Format): String {
            val channels = when (f.channelCount) {
                1 -> "mono"
                2 -> "stereo"
                6 -> "5.1"
                8 -> "7.1"
                Format.NO_VALUE -> null
                else -> "${f.channelCount} channels"
            }
            return listOfNotNull(codecName(f.sampleMimeType, f.codecs), channels).joinToString(", ")
        }

        private fun textDetail(f: Format): String = when (f.sampleMimeType) {
            MimeTypes.APPLICATION_DVBSUBS -> "DVB subtitles"
            MimeTypes.APPLICATION_CEA608, MimeTypes.APPLICATION_CEA708 -> "Closed captions"
            MimeTypes.TEXT_VTT -> "WebVTT"
            MimeTypes.APPLICATION_SUBRIP -> "SubRip"
            MimeTypes.APPLICATION_TTML -> "TTML"
            else -> "Subtitles"
        } + if ((f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0) ", forced" else ""

        @OptIn(UnstableApi::class)
        private fun createPlayer(context: Context, largeBuffer: Boolean, syncCodec: Boolean, dataSourceFactory: DefaultHttpDataSource.Factory, videoOptions: VideoFormatOptions, speech: com.zapp.tv.data.SpeechEnvelope, convertProfile7: () -> Boolean): ExoPlayer {
            // Films and episodes warmed up on their details page start from the box's own copy.
            val sources = com.zapp.tv.data.StreamWarmer.playerSource(context, dataSourceFactory)
            // Small start-up buffer so channels open quickly when zapping; a larger one for unsteady providers.
            val loadControl = if (largeBuffer) FilmStartBuffer(30_000, 90_000, 2_500, 6_000) else FilmStartBuffer(10_000, 30_000, 1_000, 2_500)
            // The FFmpeg audio decoder steps in only for sound the TV can't play or pass on itself
            // (DTS, TrueHD and the like); everything else still goes to the TV's own decoders.
            // (With a listener on the sound output: see ListeningAudioSink.)
            val renderers = ListeningRenderersFactory(context, speech)
                .setExtensionRendererMode(androidx.media3.exoplayer.DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            // Settings, Playback, Advanced: the video decoder is fed one frame at a time instead of in the background.
            if (syncCodec) renderers.forceDisableMediaCodecAsynchronousQueueing()
            return ExoPlayer.Builder(context, renderers)
                .setLoadControl(loadControl)
                // Dolby Vision profile 7 (Blu-ray remuxes) turned into 8.1 as it's read (Profile7Extractors).
                .setMediaSourceFactory(DefaultMediaSourceFactory(context, Profile7ExtractorsFactory(convertProfile7, videoOptions)).setDataSourceFactory(sources))
                .build()
        }
    }
}

/**
 * Small video window. A SurfaceView, like the full-screen picture: the video goes to a hardware overlay,
 * so playing it doesn't make the page redraw on every frame (a TextureView did, which a slow box felt).
 * A SurfaceView can't be clipped round, so a caller keeps it a few dp inside its rounded box (with the
 * box's black around it), where its square corners sit inside the curve. While full screen owns the
 * picture this isn't drawn at all, so a stale frame can't sit over it.
 */
@Composable
fun PreviewVideo(playback: Playback, modifier: Modifier = Modifier) {
    if (playback.fullscreen) return
    AndroidView(
        factory = { ctx -> SurfaceView(ctx) },
        update = { view -> playback.player.setVideoSurfaceView(view) },
        onRelease = { view -> playback.player.clearVideoSurfaceView(view) },
        modifier = modifier,
    )
}

/** Fullscreen video (SurfaceView, the most efficient path for big pictures). */
@Composable
fun FullscreenVideo(playback: Playback, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx -> SurfaceView(ctx).also { playback.player.setVideoSurfaceView(it) } },
        onRelease = { view -> playback.player.clearVideoSurfaceView(view) },
        modifier = modifier,
    )
}


/**
 * Films and episodes wait for a little more video before they start (and after a stall) than live
 * channels do, so they don't stop to buffer straight after starting. Channels keep the quick start.
 * Every other part of the player's own load control is passed through unchanged.
 */
@OptIn(UnstableApi::class)
private class FilmStartBuffer(minMs: Int, maxMs: Int, startMs: Int, rebufferMs: Int) : androidx.media3.exoplayer.LoadControl {
    // The player's own load control, set up through its builder; every call goes straight to it,
    // except the check before playback starts.
    // Films keep up to two minutes ready ahead, in as much memory as the box can spare (big 4K files
    // filled the player's usual allowance with only 10 to 15 seconds). Channels keep their own limit.
    private val liveMaxUs = maxMs * 1_000L
    private val inner: DefaultLoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(maxOf(minMs, 30_000), maxOf(maxMs, 120_000), startMs, rebufferMs)
        .setTargetBufferBytes(filmBufferBytes())
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()

    override fun onPrepared(playerId: androidx.media3.exoplayer.analytics.PlayerId) = inner.onPrepared(playerId)
    override fun onTracksSelected(
        parameters: androidx.media3.exoplayer.LoadControl.Parameters,
        trackGroups: androidx.media3.exoplayer.source.TrackGroupArray,
        trackSelections: Array<out androidx.media3.exoplayer.trackselection.ExoTrackSelection?>,
    ) = inner.onTracksSelected(parameters, trackGroups, trackSelections)
    override fun onStopped(playerId: androidx.media3.exoplayer.analytics.PlayerId) = inner.onStopped(playerId)
    override fun onReleased(playerId: androidx.media3.exoplayer.analytics.PlayerId) = inner.onReleased(playerId)
    override fun getAllocator(playerId: androidx.media3.exoplayer.analytics.PlayerId): androidx.media3.exoplayer.upstream.Allocator = inner.getAllocator(playerId)
    override fun getBackBufferDurationUs(playerId: androidx.media3.exoplayer.analytics.PlayerId): Long = inner.getBackBufferDurationUs(playerId)
    override fun retainBackBufferFromKeyframe(playerId: androidx.media3.exoplayer.analytics.PlayerId): Boolean = inner.retainBackBufferFromKeyframe(playerId)
    override fun shouldContinueLoading(parameters: androidx.media3.exoplayer.LoadControl.Parameters): Boolean =
        if (!film && parameters.bufferedDurationUs >= liveMaxUs) false else inner.shouldContinueLoading(parameters)
    override fun shouldContinuePreloading(
        playerId: androidx.media3.exoplayer.analytics.PlayerId,
        timeline: androidx.media3.common.Timeline,
        mediaPeriodId: androidx.media3.exoplayer.source.MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ): Boolean = inner.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)

    override fun shouldStartPlayback(parameters: androidx.media3.exoplayer.LoadControl.Parameters): Boolean {
        if (!inner.shouldStartPlayback(parameters)) return false
        if (!film) return true
        val need = if (parameters.rebuffering) REBUFFER_US else START_US
        return parameters.bufferedDurationUs >= need
    }

    companion object {
        @Volatile var film = false

        /** Half of the memory the app may use, at least the player's usual allowance and at most 400 MB. */
        fun filmBufferBytes(): Int {
            val half = Runtime.getRuntime().maxMemory() / 2
            return half.coerceIn(132L * 1024 * 1024, 400L * 1024 * 1024).toInt()
        }
        private const val START_US = 3_000_000L
        private const val REBUFFER_US = 5_000_000L
    }
}

/**
 * The Dolby Vision profile from a codecs string ("dvhe.07.06" → profile 7), with what it means for
 * playback; null when the video isn't Dolby Vision.
 */
internal fun dolbyVisionProfile(codecs: String?): String? {
    val c = codecs?.split(',')?.map { it.trim() }?.firstOrNull { it.startsWith("dvh") || it.startsWith("dva") || it.startsWith("dav1") } ?: return null
    return when (val p = c.split('.').getOrNull(1)?.toIntOrNull()) {
        null -> "Yes"
        4 -> "Profile 4 (two layers)"
        5 -> "Profile 5 (streaming, one layer)"
        7 -> "Profile 7 (Blu-ray, two layers)"
        8 -> "Profile 8 (one layer, HDR10 underneath)"
        9 -> "Profile 9 (AVC)"
        10 -> "Profile 10 (AV1)"
        else -> "Profile $p"
    }
}

/**
 * Menu names for add-on subtitles: language and add-on, with the later files of the same language
 * from the same add-on numbered ("English · OpenSubtitles (2)"), so each name is one file.
 */
internal fun uniqueSubtitleLabels(subs: List<com.zapp.tv.addons.ExternalSubtitle>): List<String> {
    val seen = HashMap<String, Int>()
    return subs.map { s ->
        val lang = com.zapp.tv.addons.normalizeLang(s.lang)
        val base = (Playback.languageName(lang) ?: s.lang) + " · " + s.addonName
        val n = (seen[base] ?: 0) + 1
        seen[base] = n
        if (n == 1) base else "$base ($n)"
    }
}
