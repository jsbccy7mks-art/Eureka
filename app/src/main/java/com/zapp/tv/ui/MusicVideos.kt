package com.zapp.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.zapp.tv.ZappApp
import kotlinx.coroutines.delay

/** The picture size for music videos behind a page: small, since it's dimmed and silent (and the box may be weak). */
fun musicVideoCap(): Int = if (TrailerDevice.small) 360 else 480

/**
 * What plays behind Now Playing: an Apple preview loop ([clipUrl], a plain short video file), else a
 * YouTube video ([id]; [follow] means it's the song's own, kept in time with it). [watchId] is the
 * song's own full video on YouTube, for the Watch button, when it has one.
 */
data class MusicVideoPick(
    val clipUrl: String? = null,
    val id: String? = null,
    val follow: Boolean = false,
    val watchId: String? = null,
    /** False when it's only a clip of the artist (so there's no video of this song to watch). */
    val forSong: Boolean = true,
) {
    val canWatch: Boolean get() = forSong && (watchId != null || clipUrl != null)
}

/**
 * A short silent video file looping behind a page (Apple's music-video previews): small and plain, so
 * it's easy on the box. Fades in on its first frame; fills the space like artwork; no sound is decoded.
 * Errors just leave the page as it was.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
fun ClipBackdrop(
    url: String,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
    shade: Brush? = Brush.horizontalGradient(listOf(Color(0x99000000), Color(0xCC000000))),
) {
    val context = LocalContext.current
    val player = remember(url) {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true)
                .build()
            setMediaItem(androidx.media3.common.MediaItem.fromUri(url))
            prepare()
        }
    }
    var showing by remember(url) { mutableStateOf(false) }
    var aspect by remember(url) { mutableStateOf(16f / 9f) }
    androidx.compose.runtime.DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { showing = true }
            override fun onVideoSizeChanged(size: androidx.media3.common.VideoSize) {
                if (size.width > 0 && size.height > 0) aspect = size.width * size.pixelWidthHeightRatio / size.height
            }
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            player.release()
        }
    }
    LaunchedEffect(player, paused) { player.playWhenReady = !paused }
    val fade by animateFloatAsState(if (showing) 1f else 0f, tween(900), label = "clip")
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.clipToBounds().graphicsLayer { alpha = fade }, contentAlignment = androidx.compose.ui.Alignment.Center) {
        // Cover the space (like artwork), keeping the video's shape.
        val boxAspect = if (maxHeight.value > 0) maxWidth / maxHeight else 16f / 9f
        val (w, h) = if (aspect > boxAspect) (maxHeight * aspect) to maxHeight else maxWidth to (maxWidth / aspect)
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx -> android.view.TextureView(ctx).also { it.isFocusable = false } },
            update = { view -> player.setVideoTextureView(view) },
            onRelease = { view -> player.clearVideoTextureView(view) },
            modifier = Modifier.requiredSize(w, h),
        )
        if (shade != null) Box(Modifier.fillMaxSize().background(shade))
    }
}

/**
 * A music video playing silently behind a page, in Axon's own player (picture only: no sound is
 * downloaded). [follow]: it's the song's own video, so it stays within a moment of the music and
 * pauses with it; otherwise it's a clip that loops on its own, starting [startMs] in (past the intro).
 * [shade] is drawn over it once it shows, so words on top stay easy to read.
 */
@Composable
fun MusicVideoBackdrop(
    videoId: String,
    modifier: Modifier = Modifier,
    music: MusicPlayer? = null,
    follow: Boolean = false,
    startMs: Long = 0L,
    paused: Boolean = false,
    shade: Brush? = Brush.horizontalGradient(listOf(Color(0x99000000), Color(0xCC000000))),
) {
    val yt = (LocalContext.current.applicationContext as ZappApp).youtube
    val cap = musicVideoCap()
    var source by remember(videoId, cap) { mutableStateOf(yt.cached(videoId, cap)) }
    LaunchedEffect(videoId, cap) { if (source == null) source = yt.resolve(videoId, cap) }
    var player by remember(videoId) { mutableStateOf<ExoPlayer?>(null) }
    var shown by remember(videoId) { mutableStateOf(false) }
    val s = source
    if (s != null) {
        // The song's own video starts where the song is now; a clip starts a little way in.
        val start = remember(videoId) { if (follow && music != null) music.player.currentPosition else startMs }
        Box(modifier) {
            NativeVideo(
                s, Modifier.fillMaxSize(), sound = false, loop = true, startMs = start, paused = paused, videoOnly = true,
                onPlayer = { player = it }, onPlaying = { shown = true },
            )
            if (shade != null) {
                val a by animateFloatAsState(if (shown) 1f else 0f, tween(900), label = "dim")
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = a }.background(shade))
            }
        }
        // Stay within a moment of the song (a different cut of it is fine: it just re-joins now and then).
        LaunchedEffect(player, follow) {
            val p = player
            if (p == null || !follow || music == null) return@LaunchedEffect
            while (true) {
                delay(2_000)
                if (music.playing && p.playbackState == Player.STATE_READY) {
                    val mine = music.player.currentPosition
                    if (kotlin.math.abs(p.currentPosition - mine) > 1_500) p.seekTo(mine + 300)
                }
            }
        }
    }
}
