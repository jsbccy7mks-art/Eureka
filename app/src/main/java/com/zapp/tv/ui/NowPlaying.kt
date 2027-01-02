package com.zapp.tv.ui

import coil3.toBitmap

import coil3.request.allowHardware

import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.graphics.drawable.BitmapDrawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The cover's colours, for the moving wash behind Now Playing. */
private val coverPalettes = java.util.concurrent.ConcurrentHashMap<String, List<Int>>()

@Composable
internal fun rememberCoverColors(url: String?): List<Color>? {
    val context = LocalContext.current
    var colors by remember(url) { mutableStateOf(url?.let { coverPalettes[it] }?.map { Color(it) }) }
    LaunchedEffect(url) {
        if (url == null || colors != null) return@LaunchedEffect
        val found = withContext(Dispatchers.Default) {
            runCatching {
                val req = ImageRequest.Builder(context).data(url).size(96).allowHardware(false).build()
                val r = coil3.SingletonImageLoader.get(context).execute(req) as? SuccessResult ?: return@runCatching null
                val bmp = r.image.toBitmap() ?: return@runCatching null
                val p = androidx.palette.graphics.Palette.from(bmp).maximumColorCount(16).generate()
                listOfNotNull(p.vibrantSwatch, p.darkVibrantSwatch, p.mutedSwatch, p.darkMutedSwatch, p.lightVibrantSwatch, p.dominantSwatch)
                    .map { it.rgb }.distinct().take(4)
            }.getOrNull()
        }
        if (!found.isNullOrEmpty()) {
            coverPalettes[url] = found
            colors = found.map { Color(it) }
        }
    }
    return colors
}

/**
 * Four soft pools of the cover's colours drifting slowly over a deep background, like light moving
 * through a room. Drawn as plain gradients (no blur), so it's cheap even on a TV box.
 */
@Composable
internal fun ColourWash(colors: List<Color>?, playing: Boolean, deep: Boolean = false) {
    val raw = colors ?: listOf(ZappColors.Glow1, ZappColors.Glow2, ZappColors.Glow1, ZappColors.Glow2)
    // Deep: the cover's colours made richer and darker, and the clouds drift further and faster.
    val base = if (deep) raw.map { deepen(it, 0.55f) } else raw
    val c0 by animateColorAsState(base[0], tween(1600), label = "w0")
    val c1 by animateColorAsState(base.getOrElse(1) { base[0] }, tween(1600), label = "w1")
    val c2 by animateColorAsState(base.getOrElse(2) { base[0] }, tween(1600), label = "w2")
    val c3 by animateColorAsState(base.getOrElse(3) { base.getOrElse(1) { base[0] } }, tween(1600), label = "w3")
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playing) {
        // Slow drift while music plays; it rests when paused (and always in Performance mode).
        if (!playing || FocusStyle.lite) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) t += (now - last) / 1_000_000_000f
                last = now
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Color(0xFF07080C))
        val w = size.width
        val h = size.height
        fun pool(color: Color, cx: Float, cy: Float, r: Float, alpha: Float) {
            drawCircle(
                Brush.radialGradient(listOf(color.copy(alpha = alpha), color.copy(alpha = 0f)), center = Offset(cx, cy), radius = r),
                radius = r,
                center = Offset(cx, cy),
            )
        }
        val s = t / (if (deep) 9f else 22f)
        val a = if (deep) 1.8f else 1f
        val k = if (deep) 1.4f else 1f
        pool(c0, w * (0.22f + 0.10f * a * kotlin.math.sin(s * 1.0f)), h * (0.30f + 0.12f * a * kotlin.math.cos(s * 0.8f)), w * 0.55f, 0.55f * k)
        pool(c1, w * (0.78f + 0.08f * a * kotlin.math.cos(s * 0.7f)), h * (0.25f + 0.10f * a * kotlin.math.sin(s * 1.1f)), w * 0.50f, 0.45f * k)
        pool(c2, w * (0.65f + 0.12f * a * kotlin.math.sin(s * 0.6f + 2f)), h * (0.85f + 0.08f * a * kotlin.math.cos(s * 0.9f)), w * 0.55f, 0.42f * k)
        pool(c3, w * (0.15f + 0.08f * a * kotlin.math.cos(s * 0.5f + 1f)), h * (0.90f + 0.06f * a * kotlin.math.sin(s * 0.7f)), w * 0.45f, 0.35f * k)
        // A gentle darkening so white text always reads.
        drawRect(Brush.verticalGradient(listOf(Color(0x33000000), Color(0x66000000))))
        // Page brightness (Settings, Appearance, Style) darkens it further.
        val b = LookState.brightness
        if (b < 1f) drawRect(Color.Black.copy(alpha = (1f - b) * 0.9f))
    }
}

private fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** How long a song plays over its video before the cover and the buttons go down into the strip. */
private const val DOCK_AFTER_MS = 10_000L

/** The remote's buttons that bring the lyrics page's controls up (that press only wakes them). */
private val LyricsWakeKeys = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

/** The remote's buttons that wake the player from the strip (that first press only wakes it). */
private val DockWakeKeys = setOf(
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Menu,
)

/**
 * Now Playing: the cover on the left (it settles back a little while paused), the song on the right
 * with the seek bar, the play buttons (stop at their end) and a row of buttons, what's next underneath,
 * all over the music video, or a slow wash of the cover's own colours. Ten seconds into a song over its
 * video, the cover and the buttons slide down into a slim strip (cover, song, quality, progress) so the
 * video shows; a press of the remote brings them back.
 */
@Composable
fun NowPlayingScreen(
    music: MusicPlayer,
    lyricsOf: suspend (com.zapp.tv.data.MusicTrack, Int?) -> com.zapp.tv.data.Lyrics? = { _, _ -> null },
    library: com.zapp.tv.data.MusicLibrary? = null,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val t = music.current
    if (t == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val colors = rememberCoverColors(t.artwork)
    val playFocus = remember { FocusRequester() }
    val lyricsFocus = remember { FocusRequester() }
    val lyricsPane = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        // Opened with the lyrics already showing, the play button is hidden: start on the lyrics
        // (Down brings the bar, the play buttons and the row of buttons).
        if (music.showLyrics) lyricsPane.tryRequest() else playFocus.tryRequest()
    }
    // Held as state objects, and only read inside the seek bar, the clock and the lyrics: reading them
    // here would redraw this whole screen four times a second, behind a video.
    val position = remember { mutableLongStateOf(0L) }
    val duration = remember { mutableLongStateOf(0L) }
    LaunchedEffect(t.id) {
        while (true) {
            position.longValue = music.player.currentPosition
            duration.longValue = music.player.duration.takeIf { it > 0 } ?: (t.durationSec?.times(1000L) ?: 0L)
            delay(250)
        }
    }
    val coverScale by animateFloatAsState(if (music.playing || music.preparing != null) 1f else 0.86f, spring(dampingRatio = 0.62f, stiffness = 220f), label = "cover")

    // The song's music video behind the page, when the add-on gave none. With quality on Light:
    // Apple's short preview of it (a light loop); else its full video on YouTube (kept in time with
    // the song). With Sharp or Sharpest the YouTube video comes first and Apple's preview is the
    // fallback. Last, with artist clips on, a clip of the artist that loops on its own. The song's own
    // full video on YouTube is looked for as well, for the Watch button.
    val app = LocalContext.current.applicationContext as com.zapp.tv.ZappApp
    val videoMode = app.settings.musicVideos
    // The video button's on/off: off hides every background video here (the Music videos setting still says which kind).
    val videoOn = app.settings.musicVideoOn
    // Sharp and Sharpest need YouTube to answer; while it is refusing, Apple's preview comes first.
    val sharp = app.settings.musicVideoQuality >= 1 && !app.youtube.blocked
    val wantVideo = videoMode >= 1 && videoOn && music.stream?.video == null
    val pick by androidx.compose.runtime.produceState<MusicVideoPick?>(null, t.id, wantVideo, videoMode, sharp) {
        value = null
        if (!wantVideo) return@produceState
        // A moment after the song starts, so the music isn't made to wait for the picture.
        delay(800)
        var clip: String? = null
        if (!sharp) {
            clip = runCatching { app.musicDiscovery.videoPreview(t.title, t.artist) }.getOrNull()
            if (clip != null) value = MusicVideoPick(clipUrl = clip)
        }
        val own = runCatching { app.ytMusic.videoOf(t) }.getOrNull()
        if (sharp && own == null) clip = runCatching { app.musicDiscovery.videoPreview(t.title, t.artist) }.getOrNull()
        value = when {
            own != null && sharp -> MusicVideoPick(id = own, follow = true, watchId = own)
            clip != null -> MusicVideoPick(clipUrl = clip, watchId = own)
            own != null -> MusicVideoPick(id = own, follow = true, watchId = own)
            videoMode >= 2 && t.artist.isNotBlank() -> {
                val aClip = runCatching { app.musicDiscovery.artistPreviews(t.artist) }.getOrNull()?.firstOrNull()?.url
                val yClip = runCatching { app.ytMusic.artistClips(t.artist) }.getOrNull()?.firstOrNull()?.id
                when {
                    sharp && yClip != null -> MusicVideoPick(id = yClip, forSong = false)
                    aClip != null -> MusicVideoPick(clipUrl = aClip, forSong = false)
                    yClip != null -> MusicVideoPick(id = yClip, forSong = false)
                    else -> null
                }
            }
            else -> null
        }
    }

    // After a video watched full screen (from an artist's page) closes, focus comes back to the play button.
    var wasWatching by remember { mutableStateOf(false) }
    LaunchedEffect(music.watching) {
        if (music.watching != null) {
            wasWatching = true
        } else if (wasWatching) {
            wasWatching = false
            delay(150)
            playFocus.tryRequest()
        }
    }

    // With the lyrics open they get the whole page. Down brings the bar, the play buttons and the row of
    // buttons (like, lyrics, queue, video...); Up from the bar sends them away again.
    var controlsAwake by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var queueOpen by remember { mutableStateOf(false) }
    var lyricsSeen by remember { mutableStateOf(music.showLyrics) }
    LaunchedEffect(music.showLyrics) {
        if (music.showLyrics == lyricsSeen) return@LaunchedEffect
        lyricsSeen = music.showLyrics
        controlsAwake = false
        withFrameNanos { }
        withFrameNanos { }
        // Just opened: focus stays on the lyrics. Just closed: back on the Lyrics button.
        if (music.showLyrics) lyricsPane.tryRequest() else lyricsFocus.tryRequest()
    }
    val wakeScope = androidx.compose.runtime.rememberCoroutineScope()
    // The song's colour, darkened, laid over a video behind the page (as movie details tints its trailer).
    val songTint = androidx.compose.ui.graphics.lerp(MusicPageDark, colors?.firstOrNull() ?: ZappColors.Glow1, 0.2f)
    // With a video behind the page the colour wash is hidden, so it stops drifting: redrawing it on
    // every frame behind a video is wasted work on a weak box.
    val videoBehind = music.watching == null && videoOn && (pick != null || music.stream?.video != null)
    // Ten seconds into a song over its video, the cover and the buttons slide down into a slim strip along
    // the bottom and the video's dimming eases off, so the video can be seen. With no video behind the
    // page, they fade and the cover, seek bar and song stay centred over the moving colours instead. A press
    // of the arrows or OK brings the player back (that first press only wakes it, it isn't used on it); ten
    // quiet seconds send it away again. Not while paused, with the lyrics open, or with the queue or info open.
    var docked by remember { mutableStateOf(false) }
    // When a button was last pressed. A plain holder, not state: a held arrow key (seeking) repeats many
    // times a second, and nothing on this screen should be redrawn for each.
    val lastPress = remember { longArrayOf(0L) }
    val swallowed = remember { mutableSetOf<Key>() }
    val canDock = (music.playing || music.preparing != null) && !music.showLyrics && !info && !queueOpen
    // A new song, or playing again after a pause or a closed panel, starts with the full player up.
    LaunchedEffect(canDock, t.id) {
        docked = false
        if (!canDock) return@LaunchedEffect
        lastPress[0] = System.currentTimeMillis()
        while (true) {
            val left = lastPress[0] + DOCK_AFTER_MS - System.currentTimeMillis()
            if (left > 0) {
                delay(left)
            } else {
                docked = true
                delay(400)
            }
        }
    }
    val dock by animateFloatAsState(if (docked) 1f else 0f, tween(if (docked) 700 else 250), label = "dock")
    // How much of the video's dimming is left. Read while drawing, so the slide doesn't redraw this screen.
    val dimLevel: () -> Float = { 1f - 0.65f * dock }
    // A page with nothing focused can't be used at all (only Back works). If focus is ever lost, it goes
    // back to where you were: the play button or the lyrics.
    var screenFocused by remember { mutableStateOf(false) }
    LaunchedEffect(screenFocused, music.watching, info, queueOpen) {
        if (screenFocused || music.watching != null || info || queueOpen) return@LaunchedEffect
        while (true) {
            delay(450)
            when {
                !music.showLyrics || controlsAwake -> playFocus.tryRequest()
                else -> lyricsPane.tryRequest()
            }
        }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { e ->
                val k = e.key
                // Back is never held up: it leaves Now Playing as it always did.
                if (k == Key.Back) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyUp) return@onPreviewKeyEvent swallowed.remove(k)
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                // A fresh press (not a held key repeating) is never a leftover of an earlier wake.
                if (e.nativeKeyEvent.repeatCount == 0) swallowed.remove(k)
                if (docked && k in DockWakeKeys) {
                    // The press that wakes the player isn't also used on it.
                    swallowed.add(k)
                    docked = false
                    lastPress[0] = System.currentTimeMillis()
                    return@onPreviewKeyEvent true
                }
                lastPress[0] = System.currentTimeMillis()
                k in swallowed
            }
            .onFocusChanged { screenFocused = it.hasFocus }
            .trapFocus(),
    ) {
        ColourWash(colors, music.playing && !videoBehind, deep = true)
        // The song's music video, silent behind everything, when the add-on has one; else YouTube
        // Music's video for it, or a looping clip of the artist.
        if (music.watching == null && videoOn) {
            music.stream?.video?.let { v -> BackgroundVideo(music, v, dimLevel) }
            pick?.let { p ->
                androidx.compose.runtime.key(p.clipUrl, p.id) {
                    if (p.clipUrl != null) {
                        ClipBackdrop(p.clipUrl, Modifier.fillMaxSize(), paused = !music.playing, tint = songTint, dim = dimLevel)
                    } else if (p.id != null) {
                        // If YouTube won't give the video (it goes quiet now and then), Apple's preview of it stands in.
                        var unavailable by remember { mutableStateOf(false) }
                        val stand by androidx.compose.runtime.produceState<String?>(null, unavailable) {
                            value = if (unavailable) runCatching { app.musicDiscovery.videoPreview(t.title, t.artist) }.getOrNull() else null
                        }
                        if (unavailable) {
                            stand?.let { ClipBackdrop(it, Modifier.fillMaxSize(), paused = !music.playing, tint = songTint, dim = dimLevel) }
                        } else {
                            MusicVideoBackdrop(
                                p.id, Modifier.fillMaxSize(), music = music, follow = p.follow,
                                startMs = if (p.follow) 0L else 25_000L, paused = !music.playing,
                                tint = songTint, dim = dimLevel, onUnavailable = { unavailable = true },
                            )
                        }
                    }
                }
            }
        }
        val cinema = LookState.look == Look.Cinema
        // The cover and the controls sit together in the middle of the page, the video showing round them.
        // Down in the strip they fade away (still in place, so focus stays where it was).
        Row(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    this.alpha = 1f - dock
                    // Down into the strip over a video; with none, it just fades.
                    translationY = if (videoBehind) dock * 48.dp.toPx() else 0f
                }
                .padding(horizontal = 72.dp, vertical = 40.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // ---- the cover
            // About half the page's height, always square (it settles back a little while paused).
            val coverShape = lookShape(RoundedCornerShape(18.dp))
            Box(
                Modifier
                    .fillMaxHeight(0.58f)
                    .aspectRatio(1f),
                contentAlignment = Alignment.Center,
            ) {
                Crossfade(targetState = t.artwork, animationSpec = tween(500), label = "cover") { art ->
                    Box(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = coverScale
                                scaleY = coverScale
                            }
                            // Two shadows, a wide soft one and a tight dark one, so the cover lifts off the video.
                            .shadow(64.dp, coverShape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
                            .shadow(16.dp, coverShape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
                            .clip(coverShape)
                            .background(Color(0xFF1A1C24)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (art != null) {
                            AsyncImage(model = art, contentDescription = t.album ?: t.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            GlyphIcon(Glyph.Music, Color.White.copy(alpha = 0.35f), 120.dp)
                        }
                    }
                }
            }
            Spacer(Modifier.width(56.dp))
            // ---- the song, the bar and the buttons
            val lyrics by androidx.compose.runtime.produceState<com.zapp.tv.data.Lyrics?>(null, t.id) {
                value = null
                value = runCatching { lyricsOf(t, t.durationSec ?: (music.player.duration / 1000).toInt().takeIf { it > 0 }) }.getOrNull()
            }
            Column(
                Modifier.width(400.dp).fillMaxHeight(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (!music.showLyrics) {
                        Text(
                            "NOW PLAYING",
                            fontSize = TextSize.Tag,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.sp,
                            color = if (cinema) LookState.Gold else Color.White.copy(alpha = 0.55f),
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    Text(
                        t.title,
                        fontSize = if (music.showLyrics) 18.sp else 22.sp,
                        fontWeight = if (cinema) FontWeight.SemiBold else FontWeight.Bold,
                        fontFamily = if (cinema) CinemaFont else null,
                        letterSpacing = if (cinema) 0.5.sp else (-0.5).sp,
                        lineHeight = if (music.showLyrics) 24.sp else 28.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        maxLines = if (music.showLyrics) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                        color = Color.White,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    // The artist (OK opens their page) and the album.
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        if (t.artist.isNotBlank()) {
                            FocusSurface(
                                onClick = {
                                    // Close Now Playing here (the Music page takes the artist straight away).
                                    music.openArtist = t.artist
                                    music.fullScreen = false
                                    onClose()
                                },
                                modifier = Modifier.weight(1f, fill = false),
                                shape = RoundedCornerShape(8.dp),
                                focusScale = 1f,
                                focusColor = Color.White,
                            ) { f ->
                                Text(t.artist, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (f) Color(0xFF101218) else Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                            }
                        }
                        t.album?.let {
                            Text("  —  $it", fontSize = 14.sp, color = Color.White.copy(alpha = 0.55f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        }
                    }
                    if (!music.showLyrics) {
                        music.stream?.quality?.let {
                            Spacer(Modifier.height(8.dp))
                            QualityTag(it)
                        }
                    }
                }
                if (info) StreamInfo(music) { info = false }
                if (queueOpen) QueuePanel(music) { queueOpen = false }
                if (music.showLyrics) {
                    Spacer(Modifier.height(10.dp))
                    // The lyrics are what you're on: any arrow or OK brings the bar, play buttons and the other
                    // buttons (that press only wakes them; it isn't used on them).
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .focusRequester(lyricsPane)
                            .onPreviewKeyEvent { e ->
                                if (e.type == KeyEventType.KeyDown && e.key in LyricsWakeKeys) {
                                    swallowed.add(e.key)
                                    controlsAwake = true
                                    wakeScope.launch {
                                        withFrameNanos { }
                                        withFrameNanos { }
                                        playFocus.tryRequest()
                                    }
                                    true
                                } else {
                                    false
                                }
                            }
                            .focusable(),
                    ) {
                        LyricsView(lyrics, position, Modifier.fillMaxSize())
                    }
                }
                // With the lyrics open the bar and the buttons step aside for them; Down brings them back,
                // and Up from the bar sends them away again.
                androidx.compose.animation.AnimatedVisibility(
                    visible = !music.showLyrics || controlsAwake,
                    enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
                    exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically(),
                ) {
                    var seekFocused by remember { mutableStateOf(false) }
                    Column(
                        Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                            // With the lyrics open: Up from the bar goes back to the lyrics, and the bar and buttons step aside.
                            if (music.showLyrics && seekFocused && e.type == KeyEventType.KeyDown && e.key == Key.DirectionUp) {
                                lyricsPane.tryRequest()
                                controlsAwake = false
                                true
                            } else {
                                false
                            }
                        },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Spacer(Modifier.height(if (music.showLyrics) 12.dp else 22.dp))
                        Box(Modifier.onFocusChanged { seekFocused = it.hasFocus }) { SeekBar(music, position, duration) }
                        Spacer(Modifier.height(6.dp))
                        TimeRow(music, position, duration)
                        Spacer(Modifier.height(10.dp))
                        // Pause sits under the middle of the bar, stop at the far end of the same row.
                        Box(Modifier.fillMaxWidth()) {
                            Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.graphicsLayer { scaleX = -1f }) {
                                    PlayerIconButton(PlayerIcon.Next, 48.dp, 22.dp, null, tint = Color.White) { music.previous() }
                                }
                                Spacer(Modifier.width(24.dp))
                                PlayerIconButton(if (music.playing) PlayerIcon.Pause else PlayerIcon.Play, 64.dp, 30.dp, playFocus, tint = Color.White) { music.toggle() }
                                Spacer(Modifier.width(24.dp))
                                PlayerIconButton(PlayerIcon.Next, 48.dp, 22.dp, null, tint = Color.White) { music.next() }
                            }
                            // Stop: the music ends and Now Playing leaves the sidebar.
                            Box(Modifier.align(Alignment.CenterEnd)) {
                                MusicRoundButton(MusicIcon.Stop, 40.dp) {
                                    music.stop()
                                    music.fullScreen = false
                                    onClose()
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        // Like, lyrics, queue, radio and ⓘ (where it's playing from).
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        ) {
                            library?.let { lib ->
                                lib.version.intValue
                                val liked = lib.isLiked(t)
                                MusicRoundButton(if (liked) MusicIcon.HeartOn else MusicIcon.Heart, 40.dp, on = liked) { lib.setLiked(t, !liked) }
                            }
                            MusicRoundButton(MusicIcon.Lyrics, 40.dp, on = music.showLyrics, focusRequester = lyricsFocus) { music.showLyrics = !music.showLyrics }
                            MusicRoundButton(MusicIcon.Queue, 40.dp, on = queueOpen) { queueOpen = true }
                            MusicRoundButton(MusicIcon.Radio, 40.dp) { music.startRadio(t) }
                            MusicRoundButton(MusicIcon.Info, 40.dp, on = info) { info = !info }
                            // Background video on or off (only when there's a video to switch).
                            if (videoMode >= 1 || music.stream?.video != null) {
                                MusicRoundButton(MusicIcon.Video, 40.dp, on = videoOn) { app.settings.musicVideoOn = !videoOn }
                            }
                        }
                    }
                }
                // ---- what's next
                val upcoming = if (music.showLyrics) emptyList() else music.queue.drop(music.index + 1).take(1)
                if (upcoming.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text("UP NEXT", fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, color = Color.White.copy(alpha = 0.5f))
                    Spacer(Modifier.height(6.dp))
                    upcoming.forEach { n ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                            Box(Modifier.size(32.dp).clip(lookShape(RoundedCornerShape(6.dp))).background(Color(0x22FFFFFF))) {
                                n.artwork?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(n.title, fontSize = TextSize.Small, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            if (n.artist.isNotBlank()) {
                                Text("  ·  ${n.artist}", fontSize = TextSize.Small, color = Color.White.copy(alpha = 0.5f), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            }
                        }
                    }
                }
            }
        }
        // ---- the strip the cover and the buttons go down into, over the video
        androidx.compose.animation.AnimatedVisibility(
            visible = docked && videoBehind,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = androidx.compose.animation.fadeIn(tween(700)) + androidx.compose.animation.slideInVertically(tween(700)) { it / 3 },
            exit = androidx.compose.animation.fadeOut(tween(200)),
        ) {
            DockStrip(t, music.stream?.quality, position, duration)
        }
        // ---- with no video, what stays centred over the colours
        androidx.compose.animation.AnimatedVisibility(
            visible = docked && !videoBehind,
            enter = androidx.compose.animation.fadeIn(tween(700)),
            exit = androidx.compose.animation.fadeOut(tween(250)),
        ) {
            AmbientPlayer(t, music.stream?.quality, position, duration)
        }
    }
}

/**
 * With no video behind the page, ten seconds into a song: the buttons and the song's details go and this is
 * what stays over the moving colours, all centred: the cover, the seek bar under it, then the song's name
 * with its quality tag, and the artist. Nothing in it takes focus: a press of the remote brings the player back.
 */
@Composable
private fun AmbientPlayer(
    t: com.zapp.tv.data.MusicTrack,
    quality: String?,
    positionState: androidx.compose.runtime.LongState,
    durationState: androidx.compose.runtime.LongState,
) {
    val cinema = LookState.look == Look.Cinema
    val coverShape = lookShape(RoundedCornerShape(18.dp))
    Column(
        Modifier.fillMaxSize().padding(horizontal = 72.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(Modifier.fillMaxHeight(0.56f).aspectRatio(1f), contentAlignment = Alignment.Center) {
            Crossfade(targetState = t.artwork, animationSpec = tween(500), label = "ambientCover") { art ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .shadow(64.dp, coverShape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
                        .shadow(16.dp, coverShape, clip = false, ambientColor = Color.Black, spotColor = Color.Black)
                        .clip(coverShape)
                        .background(Color(0xFF1A1C24)),
                    contentAlignment = Alignment.Center,
                ) {
                    if (art != null) {
                        AsyncImage(model = art, contentDescription = t.album ?: t.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        GlyphIcon(Glyph.Music, Color.White.copy(alpha = 0.35f), 120.dp)
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
        Box(Modifier.width(340.dp)) { DockProgress(positionState, durationState) }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.widthIn(max = 560.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            Text(
                t.title,
                fontSize = 24.sp,
                fontWeight = if (cinema) FontWeight.SemiBold else FontWeight.Bold,
                fontFamily = if (cinema) CinemaFont else null,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (quality != null) {
                Spacer(Modifier.width(10.dp))
                QualityTag(quality, small = true)
            }
        }
        if (t.artist.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(t.artist, fontSize = TextSize.Heading, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * The strip along the bottom while the video has the page: a small cover, the song and artist, the quality
 * tag (Lossless...) and a thin progress line with the time played and the length. Nothing in it takes
 * focus: a press of the remote brings the full player back.
 */
@Composable
private fun DockStrip(
    t: com.zapp.tv.data.MusicTrack,
    quality: String?,
    positionState: androidx.compose.runtime.LongState,
    durationState: androidx.compose.runtime.LongState,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6070810))))
            .padding(start = 72.dp, end = 72.dp, top = 56.dp, bottom = 26.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(lookShape(RoundedCornerShape(8.dp))).background(Color(0xFF1A1C24))) {
                t.artwork?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        t.title,
                        fontSize = TextSize.Heading,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (quality != null) {
                        Spacer(Modifier.width(10.dp))
                        QualityTag(quality, small = true)
                    }
                }
                if (t.artist.isNotBlank()) {
                    Text(t.artist, fontSize = TextSize.Small, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        DockProgress(positionState, durationState)
    }
}

/** The strip's progress line, with the time played at one end and the song's length at the other. */
@Composable
private fun DockProgress(positionState: androidx.compose.runtime.LongState, durationState: androidx.compose.runtime.LongState) {
    val position = positionState.longValue
    val duration = durationState.longValue
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val cinema = LookState.look == Look.Cinema
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(clock(position), fontSize = TextSize.Label, color = Color.White.copy(alpha = 0.7f))
        Spacer(Modifier.width(12.dp))
        Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.25f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(if (cinema) LookState.Gold else Color.White.copy(alpha = 0.9f)))
        }
        Spacer(Modifier.width(12.dp))
        Text(if (duration > 0) clock(duration) else "", fontSize = TextSize.Label, color = Color.White.copy(alpha = 0.7f))
    }
}

/** The queue: what's playing and what's next. OK plays a song; hold OK to play it next or remove it. */
@Composable
private fun QueuePanel(music: MusicPlayer, onClose: () -> Unit) {
    music.queueTick
    val start = music.index
    val upcoming = music.queue.withIndex().drop(start).take(60)
    val first = remember { FocusRequester() }
    var menuFor by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.width(560.dp).heightIn(max = 520.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(18.dp)) {
            Text("Queue", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp, bottom = 10.dp))
            TvColumn(Modifier.wrapFocus(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(upcoming.size) { k ->
                    val (i, t) = upcoming[k]
                    val now = i == music.index
                    FocusSurface(
                        onClick = { music.jumpTo(i) },
                        onLongClick = if (now) null else ({ menuFor = i }),
                        modifier = Modifier.fillMaxWidth(),
                        focusRequester = if (k == 0) first else null,
                        shape = RoundedCornerShape(10.dp),
                        focusScale = 1f,
                        restColor = if (now) ZappColors.Glass else Color.Transparent,
                    ) { f ->
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(38.dp).clip(RoundedCornerShape(6.dp)).background(Color(0x22FFFFFF))) {
                                t.artwork?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.title, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (f) ZappColors.OnFocus else ZappColors.Text)
                                Text(if (now) "Playing now" else t.artist, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (f) ZappColors.OnFocusDim else ZappColors.Dim)
                            }
                        }
                    }
                }
            }
            Text("OK plays it  ·  hold OK to play next or remove", color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(start = 8.dp, top = 10.dp))
        }
    }
    menuFor?.let { i ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { menuFor = null }) {
            val f = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                delay(60)
                f.tryRequest()
            }
            Column(Modifier.wrapFocus().width(360.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                IconMenuItem(MusicIcon.PlayNext, "Play next", f) { music.moveNext(i); menuFor = null }
                IconMenuItem(MusicIcon.Queue, "Remove from the queue", null) { music.removeAt(i); menuFor = null }
            }
        }
    }
}

/** ⓘ on Now Playing: where the song is playing from, its quality, and which add-ons couldn't play it. */
@Composable
private fun StreamInfo(music: MusicPlayer, onClose: () -> Unit) {
    val t = music.current ?: return
    val st = music.stream
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.wrapFocus().width(460.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text("About this stream", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            @Composable
            fun line(k: String, v: String?) {
                if (v.isNullOrBlank()) return
                Row {
                    Text(k, color = ZappColors.Faint, fontSize = TextSize.Body, modifier = Modifier.width(140.dp))
                    Text(v, color = ZappColors.Text, fontSize = TextSize.Body)
                }
            }
            line("Playing from", st?.via ?: (if (music.preparing != null) "Finding it…" else null))
            line("Quality", st?.quality)
            line("Format", st?.manifest?.uppercase() ?: st?.let { "File" })
            line("Encrypted", st?.let { if (it.encrypted) "Yes" else "No" })
            line("Music video", st?.video?.let { "Yes" })
            line("ISRC", t.isrc)
            if (!st?.tried.isNullOrEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text("Also asked", color = ZappColors.Faint, fontSize = TextSize.Label, letterSpacing = 1.2.sp)
                st?.tried?.forEach { Text(it, color = ZappColors.Dim, fontSize = TextSize.Small) }
            }
            Spacer(Modifier.height(8.dp))
            ZButton("Close", onClose, style = ButtonStyle.Primary, focusRequester = first)
        }
    }
}

/** Lyrics on and off: a speech-bubble button, white when on. */
@Composable
private fun LyricsButton(on: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.size(56.dp),
        shape = androidx.compose.foundation.shape.CircleShape,
        focusScale = 1f,
        restColor = if (on) Color(0x33FFFFFF) else Color.Transparent,
        focusColor = Color.White,
        onFocusChange = { focused = it },
    ) {
        Canvas(Modifier.fillMaxSize().padding(16.dp)) {
            val c = if (focused) Color(0xFF101218) else Color.White
            val w = size.width
            val st = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.09f, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
            val p = androidx.compose.ui.graphics.Path().apply {
                moveTo(w * 0.12f, w * 0.18f)
                lineTo(w * 0.88f, w * 0.18f)
                lineTo(w * 0.88f, w * 0.68f)
                lineTo(w * 0.42f, w * 0.68f)
                lineTo(w * 0.22f, w * 0.88f)
                lineTo(w * 0.22f, w * 0.68f)
                lineTo(w * 0.12f, w * 0.68f)
                close()
            }
            drawPath(p, c, style = st)
            drawLine(c, Offset(w * 0.3f, w * 0.36f), Offset(w * 0.7f, w * 0.36f), strokeWidth = w * 0.08f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(c, Offset(w * 0.3f, w * 0.5f), Offset(w * 0.58f, w * 0.5f), strokeWidth = w * 0.08f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

/** Lyrics that keep time with the song: the line being sung bright, the rest soft, gliding up. */
@Composable
private fun LyricsView(lyrics: com.zapp.tv.data.Lyrics?, position: androidx.compose.runtime.LongState, modifier: Modifier) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val lines = lyrics?.lines.orEmpty()
    // Only when the line being sung changes does this redraw, not on every tick of the clock.
    val current by androidx.compose.runtime.remember(lines) {
        androidx.compose.runtime.derivedStateOf { if (lines.isEmpty()) -1 else lines.indexOfLast { it.first <= position.longValue + 250 } }
    }
    LaunchedEffect(current) {
        if (current >= 0) state.animateScrollToItem((current - 1).coerceAtLeast(0))
    }
    // The lines fade out at the top and bottom edges instead of being cut off.
    val faded = Modifier
        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            drawRect(
                Brush.verticalGradient(0f to Color.Transparent, 0.14f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent),
                blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
            )
        }
    Box(modifier.then(faded)) {
        when {
            lyrics == null -> Text("No lyrics for this song.", fontSize = 18.sp, color = Color.White.copy(alpha = 0.45f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
            lines.isEmpty() -> androidx.compose.foundation.lazy.LazyColumn(state = state) {
                items(lyrics.plain.orEmpty().lines().size) { i ->
                    Text(lyrics.plain.orEmpty().lines()[i], fontSize = 18.sp, lineHeight = 26.sp, color = Color.White.copy(alpha = 0.8f), textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
            else -> androidx.compose.foundation.lazy.LazyColumn(
                state = state,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                userScrollEnabled = false,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 24.dp, bottom = 80.dp),
            ) {
                items(lines.size) { i ->
                    val alpha by animateFloatAsState(
                        when {
                            i == current -> 1f
                            i < current -> 0.28f
                            else -> 0.45f
                        },
                        tween(350),
                        label = "line",
                    )
                    Text(
                        lines[i].second.ifBlank { "♪" },
                        fontSize = 22.sp,
                        lineHeight = 28.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                        color = Color.White.copy(alpha = alpha),
                    )
                }
            }
        }
    }
}

/**
 * A music video playing silently behind Now Playing, kept in time with the song (or looping on its
 * own when it's a different cut). Darkened so the words and buttons stay easy to read.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun BackgroundVideo(music: MusicPlayer, v: com.zapp.tv.data.MusicVideo, dim: () -> Float = { 1f }) {
    val context = LocalContext.current
    val player = remember(v.url) {
        androidx.media3.exoplayer.ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = if (v.independent) androidx.media3.common.Player.REPEAT_MODE_ONE else androidx.media3.common.Player.REPEAT_MODE_OFF
            setMediaItem(androidx.media3.common.MediaItem.fromUri(v.url))
            prepare()
        }
    }
    var showing by remember(v.url) { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(player) {
        val l = object : androidx.media3.common.Player.Listener {
            override fun onRenderedFirstFrame() { showing = true }
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            player.release()
        }
    }
    // Follow the song: play and pause with it, and stay within a moment of where it is.
    LaunchedEffect(player) {
        if (!v.independent) player.seekTo(music.player.currentPosition)
        while (true) {
            player.playWhenReady = music.playing
            if (!v.independent && music.playing) {
                val drift = kotlin.math.abs(player.currentPosition - music.player.currentPosition)
                if (drift > 400) player.seekTo(music.player.currentPosition + 150)
            }
            delay(1_000)
        }
    }
    val alpha by animateFloatAsState(if (showing) 1f else 0f, tween(900), label = "video")
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx -> android.view.TextureView(ctx) },
            update = { view -> player.setVideoTextureView(view) },
            modifier = Modifier.fillMaxSize(),
        )
        // Darker on the right where the words are, lighter over the left (and lighter all over while the
        // player is down in the strip).
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    this.alpha = dim()
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha
                }
                .background(Brush.horizontalGradient(listOf(Color(0xD0000000), Color(0xE8000000)))),
        )
    }
}

@Composable
private fun QualityTag(text: String, small: Boolean = false) {
    Text(
        text.uppercase(),
        fontSize = if (small) 9.sp else TextSize.Tag,
        fontWeight = FontWeight.Bold,
        letterSpacing = if (small) 1.sp else 1.2.sp,
        color = Color.White.copy(alpha = 0.85f),
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(if (small) 4.dp else 5.dp))
            .background(Color(0x26FFFFFF))
            .padding(horizontal = if (small) 6.dp else 7.dp, vertical = if (small) 2.dp else 3.dp),
    )
}

/** The time played and left (or what's being prepared, or the error), under the seek bar. */
@Composable
private fun TimeRow(music: MusicPlayer, positionState: androidx.compose.runtime.LongState, durationState: androidx.compose.runtime.LongState) {
    val position = positionState.longValue
    val duration = durationState.longValue
    Row(Modifier.widthIn(max = 720.dp)) {
        Text(clock(position), fontSize = TextSize.Small, color = Color.White.copy(alpha = 0.6f))
        Spacer(Modifier.width(16.dp))
        Text(
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = Modifier.weight(1f),
            text =
            music.preparing ?: music.error ?: (if (duration > 0) "-" + clock(duration - position) else ""),
            fontSize = TextSize.Small,
            color = if (music.error != null && music.preparing == null) ZappColors.Error else Color.White.copy(alpha = 0.6f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** The seek bar: thin at rest, thicker while it has focus; Left and Right move 10 seconds. */
@Composable
private fun SeekBar(music: MusicPlayer, positionState: androidx.compose.runtime.LongState, durationState: androidx.compose.runtime.LongState) {
    var focused by remember { mutableStateOf(false) }
    val cinema = LookState.look == Look.Cinema
    val thickness by animateFloatAsState(if (focused) (if (cinema) 6f else 10f) else (if (cinema) LookState.lineThickness.value else 5f), tween(160), label = "seek")
    val position = positionState.longValue
    val duration = durationState.longValue
    val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    Box(
        Modifier
            .widthIn(max = 720.dp)
            .fillMaxWidth()
            .height(24.dp)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { music.player.seekTo((music.player.currentPosition - 10_000).coerceAtLeast(0)); true }
                    Key.DirectionRight -> { if (duration > 0) music.player.seekTo((music.player.currentPosition + 10_000).coerceAtMost(duration - 1_000)); true }
                    Key.DirectionCenter, Key.Enter -> { music.toggle(); true }
                    else -> false
                }
            }
            .focusable(),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.fillMaxWidth().movingHeight { thickness.dp }.clip(if (cinema) RoundedCornerShape(1.dp) else RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.22f))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).then(
                // White, unless you've given seek bars a colour of your own.
                ZappColors.palette.bar?.let { Modifier.background(Brush.horizontalGradient(it)) }
                    ?: Modifier.background(if (cinema) LookState.Gold else Color.White.copy(alpha = if (focused) 1f else 0.85f)),
            ))
        }
    }
}
