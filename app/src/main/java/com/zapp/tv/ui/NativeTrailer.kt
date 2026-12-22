package com.zapp.tv.ui

import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import com.zapp.tv.ZappApp
import com.zapp.tv.data.TrailerCandidates
import com.zapp.tv.data.YtChunksFactory
import com.zapp.tv.data.YtSource
import kotlinx.coroutines.delay

private const val YT_UA = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"

/** What this TV can comfortably show behind the page. */
object TrailerDevice {
    /** Bytes of memory the box has (0 if unknown). */
    @Volatile var totalMemory = 0L

    /** 2 GB or less: 4K trailers behind the page use a lot of its memory (said in Settings). */
    val small: Boolean get() = totalMemory in 1 until 2_400L * 1024 * 1024
}

fun trailerHeightCap(): Int = when (FocusStyle.trailerQuality) {
    0 -> 1080
    1 -> 1440
    else -> 2160
}

/** Builds a trailer's (or tune's) player, already loading and set to play. */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun buildTrailerPlayer(context: android.content.Context, source: YtSource, audioOnly: Boolean, loop: Boolean, startMs: Long, play: Boolean = true, videoOnly: Boolean = false): ExoPlayer {
    val factory = DefaultMediaSourceFactory(TrailerCache.factory(context, YT_UA))
    // Tunes start almost at once. Pictures wait for enough to play without stopping again:
    // a little for 1080p, more for 1440p and 4K, whose pieces are much bigger. A memory cap keeps
    // high-bitrate trailers from crowding out the rest of the app.
    val startBufferMs = when {
        audioOnly || source.video == null -> 500
        source.height > 1080 -> 3_500
        else -> 1_500
    }
    val tune = audioOnly || source.video == null
    val quick = if (tune) {
        androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(maxOf(4_000, startBufferMs + 2_000), 30_000, startBufferMs, startBufferMs + 2_000)
            .setTargetBufferBytes(64 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
    } else {
        // Pictures: a deep buffer, so a slow patch in the download never shows as a stutter. Waits for
        // five seconds before starting (ten after running dry); the memory cap is smaller on a small box.
        androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 120_000, 5_000, 10_000)
            .setTargetBufferBytes(if (TrailerDevice.small) 48 * 1024 * 1024 else 100 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
    }
    // HLS: start on the best variant straight away, rather than working up from a blurry one.
    val meter = androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(context)
        .setInitialBitrateEstimate(30_000_000L)
        .build()
    return ExoPlayer.Builder(context).setMediaSourceFactory(factory).setLoadControl(quick).setBandwidthMeter(meter).build().apply {
        if (audioOnly) {
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, true)
                .setMaxVideoSize(256, 144)
                .build()
        }
        if (videoOnly) {
            // Silent pictures (music videos behind a page): no sound is downloaded or decoded at all.
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true)
                .build()
        }
        if (source.hls && !tune && source.height > 0) {
            // An HLS trailer offers several sizes: never one above the setting, and the best of the rest.
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setMaxVideoSize(source.height * 16 / 9 + 8, source.height)
                .setForceHighestSupportedBitrate(true)
                .build()
        }
        val main = source.video ?: source.audio!!
        val item = MediaItem.Builder().setUri(main).apply { if (source.hls) setMimeType(MimeTypes.APPLICATION_M3U8) }.build()
        if (source.video != null && source.audio != null && !source.hls && !videoOnly) {
            setMediaSource(MergingMediaSource(factory.createMediaSource(item), factory.createMediaSource(MediaItem.fromUri(source.audio))))
        } else {
            setMediaSource(factory.createMediaSource(item))
        }
        this.volume = 0f
        repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        if (startMs > 0) seekTo(startMs)
        playWhenReady = play
        prepare()
    }
}

/**
 * A YouTube video played by Zapp's own player: it stays invisible until its first frame is
 * actually drawn, then fades in (with its sound rising, if wanted); it fills its box like artwork
 * (never zoomed beyond that). Errors call [onFailed].
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun NativeVideo(
    source: YtSource,
    modifier: Modifier = Modifier,
    sound: Boolean,
    volume: Float = 0.7f,
    loop: Boolean = true,
    startMs: Long = 0L,
    paused: Boolean = false,
    onFailed: () -> Unit = {},
    onEnded: () -> Unit = {},
    onPlayer: (ExoPlayer?) -> Unit = {},
    /** The picture (or, for audio, the sound) has actually started. */
    onPlaying: () -> Unit = {},
    /** Sound only (theme tunes): no picture is decoded or drawn, even from a video stream. */
    audioOnly: Boolean = false,
    /** Meant to play while a film is open (the muted end-of-film page): not silenced by it. */
    underPlayer: Boolean = false,
    /** Picture only: the sound isn't even downloaded (music videos behind a page). */
    videoOnly: Boolean = false,
) {
    val context = LocalContext.current
    val failed by rememberUpdatedState(onFailed)
    val ended by rememberUpdatedState(onEnded)
    val holder = remember(source) {
        PlayerHolder(buildTrailerPlayer(context, source, audioOnly, loop, startMs, play = underPlayer || !TrailerGate.filmOpen, videoOnly = videoOnly))
    }
    val player = holder.player
    val stats = remember(player) { TrailerStats(source) }
    var shown by remember(player) { mutableStateOf(false) }
    var videoAspect by remember(player) { mutableFloatStateOf(16f / 9f) }
    var texture by remember { mutableStateOf<TextureView?>(null) }
    DisposableEffect(player) {
        onPlayer(player)
        if (!underPlayer) TrailerPlayers.players.add(player)
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // Never under a film or a channel, whatever started it.
                if (isPlaying && !underPlayer && TrailerGate.filmOpen) {
                    player.volume = 0f
                    player.playWhenReady = false
                }
            }
            override fun onRenderedFirstFrame() { shown = true }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    videoAspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                }
            }
            override fun onPlaybackStateChanged(state: Int) {
                // Audio only (theme tunes): "shown" once it's ready to play.
                if (state == Player.STATE_READY && (audioOnly || source.video == null)) shown = true
                if (state == Player.STATE_ENDED) ended()
            }
            override fun onPlayerError(error: PlaybackException) {
                (context.applicationContext as ZappApp).youtube.note(error.errorCodeName + (error.cause?.message?.let { " ($it)" } ?: ""))
                failed()
            }
        }
        player.addListener(l)
        val analytics = stats.analytics()
        player.addAnalyticsListener(analytics)
        val watch = object : Player.Listener {
            override fun onRenderedFirstFrame() { stats.renderedFirstFrame() }
            override fun onPlaybackStateChanged(state: Int) { stats.state(state) }
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK || reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) stats.jumped()
            }
        }
        player.addListener(watch)
        onDispose {
            onPlayer(null)
            player.removeListener(l)
            player.removeListener(watch)
            player.removeAnalyticsListener(analytics)
            TrailerPlayers.players.remove(player)
            holder.handedOn = true
            player.release()
        }
    }
    LaunchedEffect(paused, player) { player.playWhenReady = !paused && (underPlayer || !TrailerGate.filmOpen) }
    // The diagnostics panel (Settings), for pictures only: tunes and the end-of-film page stay out of it.
    if (!audioOnly && source.video != null && !underPlayer) {
        LaunchedEffect(player) { diagnoseTrailer(context, player, stats) }
    }

    // Fade in on the first frame; sound rises with it.
    val alpha = remember(player) { Animatable(0f) }
    val cover = LocalTrailerCover.current
    DisposableEffect(player) { onDispose { cover?.value = false } }
    val playingNow by rememberUpdatedState(onPlaying)
    LaunchedEffect(shown) {
        if (shown) {
            playingNow()
            alpha.animateTo(1f, tween(450))
            if (!audioOnly && source.video != null) cover?.value = true
        }
    }
    LaunchedEffect(shown, sound, volume) {
        if (!shown) return@LaunchedEffect
        val target = if (sound) volume.coerceIn(0f, 1f) else 0f
        val from = player.volume
        val steps = 12
        for (i in 1..steps) {
            player.volume = from + (target - from) * i / steps
            delay(60)
        }
    }

    if (audioOnly || source.video == null) return // sound only: nothing to draw

    BoxWithConstraints(modifier.clipToBounds(), contentAlignment = Alignment.Center) {
        // Cover the box (like artwork), keeping the video's shape.
        val boxAspect = if (maxHeight.value > 0) maxWidth / maxHeight else 16f / 9f
        val (w, h) = if (videoAspect > boxAspect) (maxHeight * videoAspect) to maxHeight else maxWidth to (maxWidth / videoAspect)
        AndroidView(
            modifier = Modifier.requiredSize(w, h),
            factory = { ctx ->
                TextureView(ctx).also { tv ->
                    tv.isFocusable = false
                    tv.alpha = 0f
                    player.setVideoTextureView(tv)
                    texture = tv
                }
            },
            update = { tv ->
                tv.alpha = alpha.value
            },
            onRelease = { tv -> player.clearVideoTextureView(tv) },
        )
    }
}

/**
 * The trailer, from YouTube in Axon's player when it can be found; else IMDb's trailer for [imdbId]
 * in Axon's player; else YouTube's web player.
 */
@Composable
fun TrailerBackground(youtubeId: String, modifier: Modifier = Modifier, sound: Boolean = false, startMs: Long = 4_000L, underPlayer: Boolean = false, imdbId: String? = null, onPlaying: () -> Unit = {}) {
    val yt = (LocalContext.current.applicationContext as ZappApp).youtube
    val cap = trailerHeightCap()
    var source by remember(youtubeId, cap) { mutableStateOf(yt.cached(youtubeId, cap)) }
    var web by remember(youtubeId) { mutableStateOf(false) }
    var fromImdb by remember(youtubeId) { mutableStateOf(false) }
    var otherTried by remember(youtubeId) { mutableIntStateOf(0) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    suspend fun backup() {
        // The title's next trailer on TMDB's list first, then IMDb's, then YouTube's web player.
        while (!fromImdb && otherTried < TrailerCandidates.TRIES) {
            val other = TrailerCandidates.alternate(youtubeId, otherTried++) ?: break
            yt.resolve(other, cap)?.let {
                source = it
                return
            }
        }
        if (!fromImdb && imdbId != null) {
            fromImdb = true
            yt.imdbTrailer(imdbId)?.let {
                source = it
                return
            }
        }
        web = true
    }
    LaunchedEffect(youtubeId, cap) {
        if (source == null) source = yt.resolve(youtubeId, cap)
        if (source == null) backup()
    }
    val s = source
    when {
        web -> {
            if (!underPlayer) WebTrailerDiagnostics()
            WebTrailer(youtubeId, modifier, sound, underPlayer = underPlayer, onPlaying = onPlaying)
        }
        // IMDb's trailers start from the beginning (no YouTube intro card to skip).
        s != null -> NativeVideo(s, modifier, sound = sound, startMs = if (fromImdb) 0L else startMs, onFailed = { scope.launch { backup() } }, onPlaying = onPlaying, underPlayer = underPlayer)
    }
}

/**
 * A trailer full screen with sound, and simple controls: OK pauses, Left and Right go back and
 * forward ten seconds; a thin line shows where you are. Back closes it.
 */
@Composable
fun FullTrailer(
    youtubeId: String,
    imdbId: String? = null,
    label: String = "Trailer",
    maxHeight: Int? = null,
    /** A plain video file to play as it is (no YouTube lookup). */
    directUrl: String? = null,
    /** A plain video file to fall back to when YouTube's won't play. */
    fallbackUrl: String? = null,
    /** Looks a plain video file up when YouTube's won't play and there's no [fallbackUrl] (null if there is none). */
    fallbackLookup: (suspend () -> String?)? = null,
    /** False for music videos: YouTube's web player refuses most of them, so say so instead of showing it. */
    webFallback: Boolean = true,
    /** If no picture has appeared after this long (ms), give up on this source and try the next. 0 = never. */
    stallMs: Long = 0L,
    onClose: () -> Unit,
) {
    TrailerMotion.Hold()
    val yt = (LocalContext.current.applicationContext as ZappApp).youtube
    val cap = maxHeight ?: trailerHeightCap()
    val key = youtubeId + "|" + directUrl
    var source by remember(key) {
        mutableStateOf(directUrl?.let { YtSource(it, null, false, 0, Long.MAX_VALUE) } ?: yt.cached(youtubeId, cap))
    }
    var web by remember(key) { mutableStateOf(false) }
    var fromImdb by remember(key) { mutableStateOf(false) }
    var fromFallback by remember(key) { mutableStateOf(directUrl != null) }
    var otherTried by remember(key) { mutableIntStateOf(0) }
    var failed by remember(key) { mutableStateOf<String?>(null) }
    var gotFrame by remember(key) { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    suspend fun backup() {
        // The title's next trailer on TMDB's list, before anything else (never for a plain file or a music video).
        while (!fromFallback && !fromImdb && otherTried < TrailerCandidates.TRIES) {
            val other = TrailerCandidates.alternate(youtubeId, otherTried++) ?: break
            yt.resolve(other, cap)?.let {
                gotFrame = false
                source = it
                return
            }
        }
        if (!fromFallback) {
            fromFallback = true
            val url = fallbackUrl ?: fallbackLookup?.let { runCatching { it() }.getOrNull() }
            if (url != null) {
                gotFrame = false
                source = YtSource(url, null, false, 0, Long.MAX_VALUE)
                return
            }
        }
        if (!fromImdb && imdbId != null) {
            fromImdb = true
            yt.imdbTrailer(imdbId)?.let {
                gotFrame = false
                source = it
                return
            }
        }
        if (webFallback) web = true
        else {
            source = null
            failed = "Couldn't play this video.\n" + yt.lastReport.ifBlank { "YouTube didn't give a stream for it." }
        }
    }
    LaunchedEffect(key) {
        if (source == null) source = yt.resolve(youtubeId, cap)
        if (source == null) backup()
    }
    // A source that never shows a picture (a stream that opens but doesn't start) isn't left as black.
    LaunchedEffect(source, stallMs) {
        if (stallMs > 0 && source != null && !gotFrame) {
            delay(stallMs)
            if (!gotFrame && !web && failed == null) backup()
        }
    }
    androidx.activity.compose.BackHandler(onBack = onClose)
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var paused by remember { mutableStateOf(false) }
    var poke by remember { mutableIntStateOf(0) }
    var barVisible by remember { mutableStateOf(true) }
    LaunchedEffect(poke, paused) {
        barVisible = true
        if (!paused) {
            delay(3_000)
            barVisible = false
        }
    }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    LaunchedEffect(player) {
        while (true) {
            player?.let { pos = it.currentPosition; dur = it.duration.coerceAtLeast(0L) }
            delay(250)
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); focus.tryRequest() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Back || e.key == Key.Escape) return@onPreviewKeyEvent false // BackHandler closes it
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent e.key == Key.DirectionCenter || e.key == Key.Enter
                poke++
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.MediaPlayPause, Key.Spacebar -> { paused = !paused; true }
                    Key.DirectionLeft, Key.MediaRewind -> { player?.let { it.seekTo((it.currentPosition - 10_000).coerceAtLeast(0)) }; true }
                    Key.DirectionRight, Key.MediaFastForward -> { player?.let { it.seekTo(it.currentPosition + 10_000) }; true }
                    else -> true
                }
            }
            .trackedFocusRequester(focus)
            .focusable(),
    ) {
        val s = source
        when {
            web -> {
                WebTrailerDiagnostics()
                WebTrailer(youtubeId, Modifier.fillMaxSize(), sound = true)
            }
            s != null -> androidx.compose.runtime.key(s) {
                NativeVideo(
                    s, Modifier.fillMaxSize(), sound = true, volume = 1f, loop = false, startMs = 0L, paused = paused,
                    onFailed = { scope.launch { backup() } }, onEnded = onClose, onPlayer = { player = it },
                    onPlaying = { gotFrame = true },
                )
            }
            failed != null -> Text(
                failed.orEmpty() + "\n\nBack to close", color = Color(0xCCFFFFFF), fontSize = TextSize.Body,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 80.dp),
            )
            else -> ZappLoader(40.dp, Modifier.align(Alignment.Center))
        }
        if (!web && failed == null && barVisible) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 56.dp, vertical = 30.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (paused) "Paused" else label, color = Color.White, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text("${formatClock(pos)} / ${formatClock(dur)}   ·   OK pause   ·   ◀ ▶ 10 s   ·   Back close", color = Color(0xB3FFFFFF), fontSize = TextSize.Small)
                }
                Spacer(Modifier.height(8.dp))
                ProgressLine(if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f, Modifier.fillMaxWidth(), track = Color(0x33FFFFFF), fill = Color.White)
            }
        }
    }
}

/** A collection's theme tune, quietly, from Zapp's player when it can be found, else the web player. */
@Composable
fun ThemeMusic(youtubeId: String, volume: Int) {
    val yt = (LocalContext.current.applicationContext as ZappApp).youtube
    var source by remember(youtubeId) { mutableStateOf(yt.cachedAudio(youtubeId)) }
    var web by remember(youtubeId) { mutableStateOf(false) }
    LaunchedEffect(youtubeId) {
        if (source == null) source = yt.resolve(youtubeId, 0, audioOnly = true)
        if (source == null) web = true
    }
    val s = source
    when {
        web -> WebThemeMusic(youtubeId, volume)
        s != null -> NativeVideo(s, sound = true, volume = volume.coerceIn(5, 80) / 100f, loop = true, onFailed = { web = true }, audioOnly = true)
    }
}

/** A plain audio link (a theme preview), quietly, on a loop. */
@Composable
fun PreviewMusic(url: String, volume: Int, onPlaying: () -> Unit = {}, onFailed: () -> Unit = {}) {
    val source = remember(url) { YtSource(null, url, false, 0, Long.MAX_VALUE) }
    NativeVideo(source, sound = true, volume = volume.coerceIn(5, 80) / 100f, loop = true, audioOnly = true, onPlaying = onPlaying, onFailed = onFailed)
}


/** Holds a trailer's player; one made for a page that never appeared (abandoned) is let go. */
private class PlayerHolder(val player: ExoPlayer) : androidx.compose.runtime.RememberObserver {
    var handedOn = false
    override fun onRemembered() {}
    override fun onForgotten() {}
    override fun onAbandoned() {
        if (!handedOn) player.release()
    }
}

/** Every trailer and tune playing on a page (not the film's own player). */
object TrailerPlayers {
    val players = mutableSetOf<ExoPlayer>()
    val webs = mutableSetOf<android.webkit.WebView>()

    /** A film or channel has opened: everything behind it goes quiet and stops at once. */
    fun hush() {
        players.forEach { p ->
            p.volume = 0f
            p.playWhenReady = false
        }
        webs.forEach { w ->
            w.evaluateJavascript("try{P.mute();P.pauseVideo();}catch(e){}", null)
            w.onPause()
        }
    }
}

/**
 * Instant trailers: once you've rested on a title, the first seconds of its trailer are saved to the
 * box's storage, so the player starts from there the moment the wait is over. Nothing is decoded
 * until it plays (a hidden, ready player kept hold of one of the box's few video decoders, which
 * made the trailer on screen choppy). Kept across restarts, oldest let go first.
 */
@androidx.annotation.OptIn(UnstableApi::class)
object TrailerCache {
    @Volatile private var cache: androidx.media3.datasource.cache.SimpleCache? = null

    private fun cache(context: android.content.Context): androidx.media3.datasource.cache.SimpleCache? = cache ?: synchronized(this) {
        cache ?: runCatching {
            androidx.media3.datasource.cache.SimpleCache(
                java.io.File(context.applicationContext.cacheDir, "trailer-start"),
                androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor(400L * 1024 * 1024),
                androidx.media3.database.StandaloneDatabaseProvider(context.applicationContext),
            )
        }.getOrNull().also { cache = it }
    }

    /** The same file whatever its (expiring) link: YouTube's video and format, or IMDb's address. */
    private fun keyOf(uri: android.net.Uri): String {
        if (uri.host?.endsWith("googlevideo.com") == true) {
            val id = uri.getQueryParameter("id")
            val itag = uri.getQueryParameter("itag")
            if (id != null && itag != null) return "yt:$id:$itag"
        }
        return uri.buildUpon().clearQuery().build().toString()
    }

    fun factory(context: android.content.Context, userAgent: String): androidx.media3.datasource.DataSource.Factory {
        val upstream = com.zapp.tv.data.YtChunksFactory(userAgent)
        val c = cache(context) ?: return upstream
        return androidx.media3.datasource.cache.CacheDataSource.Factory()
            .setCache(c)
            .setCacheKeyFactory { spec -> keyOf(spec.uri) }
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** Saves the start of [source]: enough for the first several seconds at its size. */
    suspend fun preload(context: android.content.Context, source: YtSource) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (source.hls || TrailerGate.filmOpen) return@withContext
        val f = factory(context, YT_UA) as? androidx.media3.datasource.cache.CacheDataSource.Factory ?: return@withContext
        val videoBytes = when {
            source.height > 1440 -> 24L * 1024 * 1024
            source.height > 1080 -> 12L * 1024 * 1024
            else -> 6L * 1024 * 1024
        }
        val audioBytes = if (source.video == null) 1L * 1024 * 1024 else 600L * 1024
        for ((url, bytes) in listOf(source.video to videoBytes, source.audio to audioBytes)) {
            url ?: continue
            val writer = androidx.media3.datasource.cache.CacheWriter(
                f.createDataSource(),
                androidx.media3.datasource.DataSpec.Builder().setUri(url).setPosition(0).setLength(bytes).build(),
                null,
                null,
            )
            val job = coroutineContext[kotlinx.coroutines.Job]
            val stop = job?.invokeOnCompletion { writer.cancel() }
            try {
                writer.cache()
            } catch (e: Exception) {
                // Cancelled (you moved on) or the download failed: the player fetches it itself.
            } finally {
                stop?.dispose()
            }
            if (job?.isActive == false) return@withContext
        }
    }
}
