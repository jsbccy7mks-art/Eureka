package com.zapp.tv.ui

import coil3.toBitmap

import coil3.request.crossfade

import coil3.request.allowHardware

import android.annotation.SuppressLint
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.palette.graphics.Palette
import coil3.imageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

// ---------------------------------------------------------------------------- colour from artwork

/** The colour of the title on screen, shared so the whole app's glow (and the sidebar) can follow it. */
object ArtTint {
    var color by mutableStateOf<Color?>(null)
}

private val artColors = ConcurrentHashMap<String, Int>()

/**
 * The most vivid colour in a picture (from a tiny copy of it), for tinting the page's glow so each
 * title has its own mood. Null until worked out, or when switched off in Settings.
 */
@Composable
fun rememberArtColor(url: String?): Color? {
    val context = LocalContext.current
    var color by remember { mutableStateOf<Color?>(null) }
    LaunchedEffect(url, FocusStyle.artGlow, FocusStyle.lite) {
        if (url == null || !FocusStyle.artGlow || FocusStyle.lite) {
            color = null
            return@LaunchedEffect
        }
        artColors[url]?.let {
            color = Color(it)
            return@LaunchedEffect
        }
        artColorOf(context, url)?.let { color = Color(it) }
    }
    return color
}

/** The colour a picture is known by, worked out once and remembered. Null when it can't be read, or colours from artwork are off. */
internal suspend fun artColorOf(context: android.content.Context, url: String): Int? {
    if (!FocusStyle.artGlow || FocusStyle.lite) return null
    artColors[url]?.let { return it }
    return withContext(Dispatchers.Default) {
        try {
            val req = ImageRequest.Builder(context).data(url).size(96).allowHardware(false).build()
            val result = context.imageLoader.execute(req) as? SuccessResult ?: return@withContext null
            val bmp = result.image.toBitmap() ?: return@withContext null
            val p = Palette.from(bmp).maximumColorCount(16).generate()
            (p.vibrantSwatch ?: p.lightVibrantSwatch ?: p.darkVibrantSwatch ?: p.dominantSwatch)?.rgb
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }?.also { artColors[url] = it }
}

// ---------------------------------------------------------------------------- slow drift

/** A slow, gentle zoom and pan, so still artwork feels alive (off with "Moving artwork"). */
fun Modifier.drift(): Modifier = composed {
    if (!FocusStyle.drift || FocusStyle.lite) return@composed this
    // Back and forth over 26 s; it holds still while you're moving around (smoother scrolling), and
    // stops altogether under a film or channel.
    val hidden = LocalOutOfSight.current
    var p by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val dir = remember { floatArrayOf(1f) }
    // Still while a trailer plays too (see TrailerMotion).
    val still = hidden || TrailerMotion.on
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { t ->
                if (last == 0L || Motion.moving) {
                    last = t
                } else if (t - last >= 66_000_000L) {
                    // (It moves a pixel or two a second, so fifteen times a second is as smooth as sixty and a quarter of the work.)
                    val step = (t - last).coerceAtMost(200_000_000L) / 26_000_000_000f
                    var next = p + dir[0] * step
                    if (next >= 1f) { next = 1f; dir[0] = -1f }
                    if (next <= 0f) { next = 0f; dir[0] = 1f }
                    p = next
                    last = t
                }
            }
        }
    }
    graphicsLayer {
        val s = 1.04f + 0.07f * p
        scaleX = s
        scaleY = s
        translationX = size.width * (0.015f - 0.03f * p)
        translationY = size.height * (-0.01f + 0.015f * p)
    }
}

// ---------------------------------------------------------------------------- shimmer

/** Soft moving highlight for things that are still loading. */
@Composable
fun shimmerBrush(): Brush {
    val x = if (LocalOutOfSight.current) {
        -1f
    } else {
        val t = rememberInfiniteTransition(label = "shimmer")
        val v by t.animateFloat(-1f, 2f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "x")
        v
    }
    val base = ZappColors.Glass
    return Brush.linearGradient(
        listOf(base, Color(0x26FFFFFF), base),
        start = Offset(x * 600f - 300f, 0f),
        end = Offset(x * 600f, 300f),
    )
}

/**
 * Gentle dark corners over the pages, like a cinema screen: nothing in the middle or along the top
 * and bottom, a faint shade into each corner. Still, drawn once; off in Performance mode.
 */
@Composable
fun Vignette(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val r = kotlin.math.hypot(size.width / 2f, size.height / 2f)
                val shade = Brush.radialGradient(
                    0f to Color.Transparent,
                    0.62f to Color.Transparent,
                    0.8f to Color.Black.copy(alpha = 0.06f),
                    0.92f to Color.Black.copy(alpha = 0.13f),
                    1f to Color.Black.copy(alpha = 0.18f),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = r,
                )
                onDrawBehind { drawRect(shade) }
            },
    )
}

// ---------------------------------------------------------------------------- arriving in turn

/**
 * Arrives in turn: fades in and rises a few dp, [order] short steps after the first, the first
 * time it's shown for [key]. Shown at once while a direction is held (fast scrolling) and in
 * Performance mode.
 */
fun Modifier.riseIn(order: Int, key: Any? = Unit): Modifier = composed {
    val instant = FocusStyle.lite || Motion.held
    val a = remember(key) { androidx.compose.animation.core.Animatable(if (instant) 1f else 0f) }
    LaunchedEffect(key) {
        if (a.value >= 1f) return@LaunchedEffect
        delay(order * 70L)
        a.animateTo(1f, tween(340, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    graphicsLayer {
        alpha = a.value
        translationY = (1f - a.value) * 10.dp.toPx()
    }
}

// ---------------------------------------------------------------------------- frosted dialogs

/** Call inside a Dialog: blurs the page behind it (Android 12 and newer; just dims on older TVs). */
@Composable
fun DialogBlurBehind() {
    val view = LocalView.current
    DisposableEffect(view) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (view.parent as? DialogWindowProvider)?.window?.let { w ->
                w.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                w.attributes = w.attributes.apply { blurBehindRadius = 48 }
                w.setDimAmount(0.45f)
            }
        }
        onDispose {}
    }
}

// ---------------------------------------------------------------------------- clock

/** Small clock (with the "Your month" button when there is one) for the top right of Home, Movies and Series. */
/** Set by the app so headers can open Search and Settings. */
object NavShortcuts {
    var search: () -> Unit = {}
    var settings: () -> Unit = {}
    /** Down from the buttons: back to the page (on Home, its first row: Continue watching). */
    var down: () -> Unit = {}
    /** Opens Rate films (from Settings). */
    var rate: () -> Unit = {}
    /** The mini player's play/pause button, so Up from the top row of Home can land on it. */
    val requester = androidx.compose.ui.focus.FocusRequester()
    /** The "Your month" pill, for Up when no mini player is up. */
    val pill = androidx.compose.ui.focus.FocusRequester()
    /** Which of the two is on screen right now (set by the mini player and the pill themselves). */
    var barShown = false
    var pillShown = false
    /** When Up last aimed at the pill. It takes focus only then; if focus lands on it any other way (say a card went away), it sends focus back down to the page. */
    var pillAskedAt = 0L
    /** Where Up from the top row of a page goes: the mini player, else the pill, else nowhere (stays put). */
    fun upTarget(): androidx.compose.ui.focus.FocusRequester? = when {
        barShown -> requester
        pillShown -> pill.also { pillAskedAt = System.currentTimeMillis() }
        else -> null
    }
}

/**
 * The "Your month / Your year" pill beside the clock, when one is ready (Up from the top of Home can reach it).
 * [onlyWhenAskedFor]: on pages where Up is what reaches it, focus that lands on it any other way is sent back down.
 */
@Composable
fun HeaderShortcuts(onlyWhenAskedFor: Boolean = false) {
    Row(
        Modifier.onPreviewKeyEvent { e ->
            if (e.key == androidx.compose.ui.input.key.Key.DirectionDown) {
                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) NavShortcuts.down()
                true
            } else {
                false
            }
        },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Your month / Your year, when one is ready (first week of the month; mid-December on).
        WrappedPeriod.ready()?.let { p ->
            androidx.compose.runtime.DisposableEffect(Unit) {
                NavShortcuts.pillShown = true
                onDispose { NavShortcuts.pillShown = false }
            }
            FocusSurface(
                onClick = { WrappedState.open = p },
                focusRequester = NavShortcuts.pill,
                onFocusChange = { f -> if (onlyWhenAskedFor && f && !NavShortcuts.barShown && System.currentTimeMillis() - NavShortcuts.pillAskedAt > 1500) NavShortcuts.down() },
                shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                focusScale = 1.06f,
                restColor = Color.White.copy(alpha = 0.1f),
            ) { focused ->
                Text(
                    "✦  Your ${p.title}",
                    fontSize = TextSize.Small,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) ZappColors.OnFocus else ZappColors.Text,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
        }
    }
}

@Composable
fun ClockAndAvatar(mvm: MediaViewModel) {
    val now = rememberNow(15_000)
    val fmt = rememberTimeFormat()
    Row(verticalAlignment = Alignment.CenterVertically) {
        // Pages whose top row reaches the pill with Up: focus landing on it any other way goes back to the page.
        HeaderShortcuts(onlyWhenAskedFor = true)
        // A reminder while Incognito is on (Settings, Accounts).
        if (mvm.settings.incognito) Text("Incognito", fontSize = TextSize.Small, color = ZappColors.Faint, letterSpacing = 0.6.sp)
        Spacer(Modifier.width(14.dp))
        Text(fmt.format(now), fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold, color = ZappColors.Text)
    }
}

// ---------------------------------------------------------------------------- trailers

/**
 * A muted YouTube trailer filling its box, cropped like artwork. It stays invisible until it's
 * actually playing (so errors or loading never show) and fades in over the picture.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebTrailer(youtubeId: String, modifier: Modifier = Modifier, sound: Boolean = false, underPlayer: Boolean = false, onPlaying: () -> Unit = {}) {
    var playing by remember(youtubeId) { mutableStateOf(false) }
    val playingNow by androidx.compose.runtime.rememberUpdatedState(onPlaying)
    LaunchedEffect(playing) { if (playing) playingNow() }
    val alpha by animateFloatAsState(if (playing) 1f else 0f, tween(900), label = "trailer")
    val best = FocusStyle.trailerBest
    val html = remember(youtubeId, sound, best) {
        // Always starts muted: sound (if wanted) comes on at the moment the picture appears,
        // so you never hear a trailer before you see it.
        val unmute = if (sound) "P.unMute();P.setVolume(70);" else ""
        val id = youtubeId.filter { it.isLetterOrDigit() || it == '-' || it == '_' }
        // Best: the player is laid out at 4K so YouTube picks its sharpest stream; Auto: 720p-sized.
        val w = if (best) 3840 else 1280
        val h = if (best) 2160 else 720
        val vq = if (best) "hd2160" else "default"
        """
        <html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;padding:0;background:#000;overflow:hidden;width:100%;height:100%}
        /* Scaled down to cover the box like artwork, zoomed a little to crop away YouTube's title bar and logo. */
        #p{position:fixed;top:50%;left:50%;width:${w}px;height:${h}px;margin:-${h / 2}px 0 0 -${w / 2}px;pointer-events:none;border:0;transform-origin:50% 50%}
        /* Nothing can reach the player, so YouTube never shows its buttons. */
        #shield{position:fixed;left:0;top:0;right:0;bottom:0;z-index:5;background:transparent}</style></head>
        <body><div id="p"></div><div id="shield"></div>
        <script>
        var P=null;
        function fit(){var el=document.getElementById('p');if(!el)return;
          var k=Math.max(window.innerWidth/$w,window.innerHeight/$h)*1.32;el.style.transform='scale('+k+')';}
        window.addEventListener('resize',fit);
        </script>
        <script src="https://www.youtube.com/iframe_api"></script>
        <script>
        function onYouTubeIframeAPIReady(){
          P=new YT.Player('p',{videoId:'$id',width:'$w',height:'$h',
            playerVars:{autoplay:1,mute:1,controls:0,showinfo:0,cc_load_policy:0,loop:1,playlist:'$id',modestbranding:1,playsinline:1,rel:0,iv_load_policy:3,disablekb:1,fs:0,start:4,vq:'$vq'},
            events:{
              onReady:function(e){fit();e.target.mute();try{e.target.setPlaybackQuality('$vq');}catch(x){}e.target.playVideo();},
              onStateChange:function(e){
                // Show only while really playing, and only after YouTube's start-up overlay has gone.
                if(e.data==1){ if(!window.seen){window.seen=true;setTimeout(function(){${unmute}Zapp.playing();},2600);} else {Zapp.playing();} }
                if(e.data==0||e.data==2||e.data==3){Zapp.stopped();}
              },
              onError:function(){Zapp.stopped();}
            }});
          fit();
        }
        </script></body></html>
        """.trimIndent()
    }
    // The fade is applied to the web view itself and dropped once fully shown, so the video isn't
    // drawn through an extra layer (which can put the sound out of step with the picture).
    Box(modifier) {
        AndroidView(
            update = { it.alpha = alpha },
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    isFocusable = false
                    isFocusableInTouchMode = false
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    settings.javaScriptEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.domStorageEnabled = true
                    // The desktop player: with controls off it shows no buttons at all (the phone
                    // player still pops up play/pause and skip arrows), and it offers 4K streams.
                    settings.userAgentString = DESKTOP_UA
                    settings.useWideViewPort = false
                    webChromeClient = WebChromeClient()
                    addJavascriptInterface(
                        object {
                            @JavascriptInterface
                            fun playing() {
                                post { playing = true }
                            }

                            @JavascriptInterface
                            fun stopped() {
                                post { playing = false }
                            }
                        },
                        "Zapp",
                    )
                    loadDataWithBaseURL("https://zapp.tv/", html, "text/html", "utf-8", null)
                    if (!underPlayer) TrailerPlayers.webs.add(this)
                }
            },
            onRelease = {
                TrailerPlayers.webs.remove(it)
                it.destroy()
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

/** What's covering the page, so trailers underneath stop (and never play over a film). */
/** Who's watching or a PIN pad is showing: nothing behind it should take focus. */
object ProfileGate {
    var open by mutableStateOf(false)
}

object TrailerGate {
    var appVisible by mutableStateOf(true)
    /** The player or the sources screen is open. */
    var playing by mutableStateOf(false)
    /** A details page is open over Home, Movies or Series. */
    var detailOpen by mutableStateOf(false)
    /** A film, episode or channel is starting or open (its sources screen included). */
    var filmOpen by mutableStateOf(false)
}

/** Shows [TrailerBackground] once the same title has been on screen for a moment. [onDetail]: the details page's own trailer. */
@Composable
fun DelayedTrailer(
    youtubeId: String?,
    key: Any?,
    modifier: Modifier = Modifier,
    onDetail: Boolean = false,
    enabled: Boolean = true,
    sound: Boolean = FocusStyle.trailerSound,
    /** For IMDb's trailer, when YouTube's won't play. */
    imdbId: String? = null,
    onShowing: (Boolean) -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var show by remember(key) { mutableStateOf(false) }
    // Never behind something full screen (What's new, Rate films).
    val allowed = enabled && TrailerGate.appVisible && !TrailerGate.playing && !OverlayFocus.open && (onDetail || !TrailerGate.detailOpen)
    // Once you've rested on the title, find its trailer (YouTube, else IMDb) and save its first
    // seconds, so it starts at once when the wait is over. Not for every title you pass: YouTube
    // asks a box that looks things up too often to prove it isn't a bot.
    LaunchedEffect(key, youtubeId, allowed) {
        if (youtubeId == null || !FocusStyle.trailers || !allowed) return@LaunchedEffect
        delay(1_200)
        val yt = (context.applicationContext as com.zapp.tv.ZappApp).youtube
        val src = yt.resolve(youtubeId, trailerHeightCap()) ?: imdbId?.let { yt.imdbTrailer(it) } ?: return@LaunchedEffect
        TrailerCache.preload(context, src)
    }
    // The wait: its own length on the details page.
    LaunchedEffect(key, youtubeId, FocusStyle.trailers, FocusStyle.trailerDelay, FocusStyle.detailTrailerDelay, allowed) {
        show = false
        if (youtubeId == null || !FocusStyle.trailers || !allowed) return@LaunchedEffect
        delay((if (onDetail) FocusStyle.detailTrailerDelay else FocusStyle.trailerDelay) * 1_000L)
        show = true
    }
    // "Showing" means the trailer is actually on screen (its first frame), not just asked for.
    var playing by remember(key) { mutableStateOf(false) }
    LaunchedEffect(show) { if (!show) playing = false }
    LaunchedEffect(show, playing) { onShowing(show && playing) }
    if (show && playing) TrailerMotion.Hold()
    if (show && youtubeId != null) TrailerBackground(youtubeId, modifier, sound = sound, imdbId = imdbId, onPlaying = { playing = true })
}

/**
 * A soft wash of colour from a picture, filling the screen: the artwork shrunk right down and
 * stretched back up (so it's blurred on every TV), plus a real blur where Android can, then dimmed.
 */
@Composable
fun BlurredBackdrop(url: String?, modifier: Modifier = Modifier, dim: Float = 0.45f) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(modifier.fillMaxSize()) {
        androidx.compose.animation.Crossfade(targetState = url, animationSpec = tween(800), label = "blurBg") { u ->
            if (u != null) {
                coil3.compose.AsyncImage(
                    model = remember(u) {
                        coil3.request.ImageRequest.Builder(context).data(u).size(48, 27).crossfade(false).build()
                    },
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            // A touch larger so the soft edges stay off screen.
                            scaleX = 1.15f
                            scaleY = 1.15f
                        }
                        // The tiny picture stretched up is soft already; the real blur is skipped in Performance mode.
                        .then(if (android.os.Build.VERSION.SDK_INT >= 31 && !FocusStyle.lite) Modifier.blur(40.dp) else Modifier),
                )
            }
        }
        // Page brightness darkens it further.
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 1f - (1f - dim) * LookState.artAlpha)))
    }
}
