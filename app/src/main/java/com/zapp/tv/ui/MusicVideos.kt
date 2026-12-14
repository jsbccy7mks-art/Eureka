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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.zapp.tv.ZappApp
import kotlinx.coroutines.delay

/**
 * The picture size of a YouTube music video behind a page. "Light" (0) is small, since it's dimmed and
 * silent (and the box may be weak); "Sharp" (1) and "Sharpest" (2) are chosen in Settings, so they
 * ask for 720p and 1080p whatever the box.
 */
fun musicVideoCap(quality: Int = 0): Int = when (quality) {
    0 -> if (TrailerDevice.small) 360 else 480
    1 -> 720
    else -> 1080
}

/** The dark of the Now Playing page, which the edges of a video melt into. */
val MusicPageDark = Color(0xFF07080C)

/**
 * Everything laid over a video behind a page, painted once into one small picture and drawn as a single
 * layer (several see-through layers over a playing video are costly on a weak box):
 * - with a [tint] (the song's colour, darkened right down), movie details' shade: deepest at the top
 *   left, easing off across the picture, with a deeper band along the bottom. Kept thin (about half
 *   solid) and dark so the video's own blacks and contrast show through instead of a hazy veil;
 * - otherwise the plain black [shade];
 * - and, with an [edge] colour, the page's own colour fading in from the left and the bottom only (the
 *   top and right run off the screen), so the video melts into the page like a streaming app's header
 *   and never looks like a box.
 * The gradients are smooth, so a quarter-size picture stretched to fit looks the same.
 */
@Composable
private fun BackdropOverlay(shade: Brush?, tint: Color?, edge: Color?, modifier: Modifier = Modifier) {
    Box(
        modifier.drawWithCache {
            val w = size.width.toInt().coerceAtLeast(1)
            val h = size.height.toInt().coerceAtLeast(1)
            val sw = (w / 4).coerceAtLeast(2)
            val sh = (h / 4).coerceAtLeast(2)
            val bitmap = ImageBitmap(sw, sh)
            CanvasDrawScope().draw(this, layoutDirection, androidx.compose.ui.graphics.Canvas(bitmap), Size(sw.toFloat(), sh.toFloat())) {
                paintBackdrop(shade, tint, edge)
            }
            onDrawBehind {
                drawImage(bitmap, dstSize = IntSize(w, h), filterQuality = FilterQuality.Low)
            }
        },
    )
}

private fun DrawScope.paintBackdrop(shade: Brush?, tint: Color?, edge: Color?) {
    val w = size.width
    if (tint != null) {
        // The song's colour: deepest at the top left, easing off across the picture, deeper along the bottom.
        drawRect(
            Brush.linearGradient(
                0f to tint.copy(alpha = 0.58f), 0.5f to tint.copy(alpha = 0.5f), 1f to tint.copy(alpha = 0.44f),
                start = Offset.Zero, end = Offset.Infinite,
            ),
        )
        drawRect(Brush.verticalGradient(0.6f to tint.copy(alpha = 0f), 1f to tint.copy(alpha = 0.6f)))
    } else if (shade != null) {
        drawRect(shade)
    }
    if (edge != null) {
        // A hero, not a frame: the picture runs off the top and the right of the screen, and only the
        // left (a short, light fade) and the bottom melt into the page.
        drawRect(
            Brush.horizontalGradient(
                0f to edge.copy(alpha = 0.55f), 0.12f to edge.copy(alpha = 0.3f), 0.3f to edge.copy(alpha = 0.1f), 0.5f to edge.copy(alpha = 0f),
                startX = 0f, endX = w,
            ),
        )
        drawRect(Brush.verticalGradient(0.7f to edge.copy(alpha = 0f), 1f to edge.copy(alpha = 0.6f)))
    }
}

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
    shade: Brush? = Brush.horizontalGradient(listOf(Color(0xD0000000), Color(0xE8000000))),
    edge: Color? = MusicPageDark,
    tint: Color? = null,
    /** How much of the dimming is left, 1 for all of it. Read while drawing, so it can change smoothly. */
    dim: () -> Float = { 1f },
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
        BackdropOverlay(
            shade, tint, edge,
            Modifier.fillMaxSize().graphicsLayer {
                this.alpha = dim()
                compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
            },
        )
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
    shade: Brush? = Brush.horizontalGradient(listOf(Color(0xD0000000), Color(0xE8000000))),
    edge: Color? = MusicPageDark,
    tint: Color? = null,
    /** How much of the dimming is left, 1 for all of it. Read while drawing, so it can change smoothly. */
    dim: () -> Float = { 1f },
    /** Called when YouTube won't give (or won't play) this video, so the caller can show something else. */
    onUnavailable: () -> Unit = {},
) {
    val app = LocalContext.current.applicationContext as ZappApp
    val yt = app.youtube
    val cap = musicVideoCap(app.settings.musicVideoQuality)
    var source by remember(videoId, cap) { mutableStateOf(yt.cached(videoId, cap)) }
    val unavailable by androidx.compose.runtime.rememberUpdatedState(onUnavailable)
    LaunchedEffect(videoId, cap) {
        if (source == null) {
            source = yt.resolve(videoId, cap)
            if (source == null) unavailable()
        }
    }
    var player by remember(videoId) { mutableStateOf<ExoPlayer?>(null) }
    var shown by remember(videoId) { mutableStateOf(false) }
    val s = source
    if (s != null) {
        // The song's own video starts where the song is now; a clip starts a little way in.
        val start = remember(videoId) { if (follow && music != null) music.player.currentPosition else startMs }
        Box(modifier) {
            NativeVideo(
                s, Modifier.fillMaxSize(), sound = false, loop = true, startMs = start, paused = paused, videoOnly = true,
                onPlayer = { player = it }, onPlaying = { shown = true }, onFailed = { unavailable() },
            )
            if (shade != null || edge != null || tint != null) {
                val a by animateFloatAsState(if (shown) 1f else 0f, tween(900), label = "dim")
                BackdropOverlay(
                    shade, tint, edge,
                    Modifier.fillMaxSize().graphicsLayer {
                        alpha = a * dim()
                        compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                    },
                )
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
