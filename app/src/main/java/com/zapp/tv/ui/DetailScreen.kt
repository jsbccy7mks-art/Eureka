package com.zapp.tv.ui

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.animation.core.tween
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.zapp.tv.addons.MetaDetail
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.addons.Video
import com.zapp.tv.data.WatchProgress

/**
 * [episodeId]: opened from a Continue watching or Up next card, the episode on that card.
 * [credits]: not a title but a person's or a network's page ([place] keeps where you were on it).
 * [returnTo]: back from such a page, the photo or logo to land on ("p:123", "c:45").
 */
data class DetailRequest(
    val type: String,
    val id: String,
    val preview: MetaPreview?,
    val episodeId: String? = null,
    val credits: CreditsRef? = null,
    val place: CreditsPlace? = null,
    val returnTo: String? = null,
)

/** What to play: a film (video == null) or one episode, and where to start. */
data class PlayRequest(
    val meta: MetaPreview,
    val video: Video?,
    val videos: List<Video>,
    val resumeMs: Long,
    val autoPlay: Boolean,
    val preferBingeGroup: String? = null,
    /** Where to start when only a percentage is known (synced from Simkl). */
    val resumePercent: Double? = null,
    /** Sources that already failed for this title, skipped by autoplay. */
    val failed: Set<String> = emptySet(),
    /** Start with the source used last time for this title (hold OK on Play), whatever Settings says. */
    val useLast: Boolean = false,
    /** Subtitles on or off for this time only (null: as in Settings). */
    val subtitles: Boolean? = null,
    /** Which try this is, when versions that didn't play are being swapped for the next (0: the first). */
    val attempt: Int = 0,
    /** Shown on the sources list after automatic tries ran out. */
    val notice: String? = null,
    /** Looking for a lighter version than this one (it kept stopping to load). */
    val lighter: LighterThan? = null,
    /** The source that was playing when the list was asked for from the player (its link or torrent): marked "Now playing". */
    val playingKey: String? = null,
) {
    val videoId: String get() = video?.id ?: meta.id
    val episodeLabel: String? get() = video?.let { episodeLabel(it) }
}

/** The version that kept stopping to load: its add-on, size in bytes (0 if unknown) and quality. */
data class LighterThan(val addon: String, val bytes: Long, val quality: Int)

fun episodeLabel(v: Video): String =
    if (v.season != null && v.episode != null) "S${v.season} E${v.episode}" + (v.title.takeIf { it.isNotBlank() }?.let { ", $it" } ?: "")
    else v.title

fun shortLabel(v: Video): String =
    if (v.season != null && v.episode != null) "S${v.season} E${v.episode}" else v.title


private fun runtimeMinutes(runtime: String?): Int? =
    runtime?.let { Regex("""(\d+)""").find(it)?.groupValues?.get(1)?.toIntOrNull() }?.takeIf { it in 1..600 }

/** What the page's words sit on, whatever the theme: its own background, taken most of the way to black. */
internal val Ink: Color get() = androidx.compose.ui.graphics.lerp(ZappColors.Bg, Color.Black, 0.65f)

/** The small capitals (who made it, the season, the way down): soft white in every theme, so they read over any picture. */
internal val SoftWhite = Color(0xB8F1F2F6)

// The page's buttons: all one height, shape and fill in every theme; Play is the bright one.
private val ActionHeight: androidx.compose.ui.unit.Dp get() = if (LookState.look == Look.Cinema) 36.dp else 40.dp
private val ActionShape = RoundedCornerShape(50)
private val ActionFill = Color(0x26FFFFFF)
private val PlayFill = Color(0x5CFFFFFF)
internal const val ACTION_TAG = "detailAction"

/** A round button with a symbol (library, sources, start over…). */
@Composable
private fun IconAction(symbol: String, onClick: () -> Unit) {
    val cinema = LookState.look == Look.Cinema
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.testTag(ACTION_TAG).size(ActionHeight),
        shape = ActionShape,
        restColor = ActionFill,
        focusScale = 1.06f,
    ) { focused ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            SymbolIcon(symbol, if (focused) ZappColors.OnFocus else ZappColors.Text, if (cinema) 17.dp else 20.dp, if (cinema) TextSize.Body else TextSize.Heading, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** One with a word on it (Trailer). */
@Composable
internal fun TextAction(label: String, requester: FocusRequester? = null, onClick: () -> Unit) {
    val cinema = LookState.look == Look.Cinema
    FocusSurface(onClick = onClick, focusRequester = requester, modifier = Modifier.testTag(ACTION_TAG).height(ActionHeight), shape = ActionShape, restColor = ActionFill, focusScale = 1.03f) { focused ->
        Box(Modifier.fillMaxHeight().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            Text(
                if (cinema) label.uppercase() else label,
                color = if (focused) ZappColors.OnFocus else ZappColors.Text,
                fontSize = if (cinema) TextSize.Label else TextSize.Small,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = if (cinema) 1.0.sp else 0.1.sp,
                maxLines = 1,
            )
        }
    }
}

/** Some of the cast, quietly, on the right: as many as there's room for beside the buttons. */
@Composable
private fun CastNames(names: List<String>, modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterEnd) {
        val fit = if (maxWidth < 170.dp) 0 else if (maxWidth < 360.dp) 1 else 2
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            names.take(fit).forEach { name ->
                Text(name.uppercase(), color = SoftWhite, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The title's picture at once in a size that loads quickly, then TMDB's full-size copy laid over it. */
@Composable
internal fun SharpArt(url: String, onError: () -> Unit, modifier: Modifier) {
    var plain by remember(url) { mutableStateOf(false) }
    val quick = if (plain) url else hiRes(url) ?: url
    Box(modifier) {
        AsyncImage(
            model = quick, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
            // (Not every picture has a large version.)
            onError = { if (quick != url) plain = true else onError() },
            modifier = Modifier.fillMaxSize(),
        )
        val full = remember(url) { fullRes(url) }
        if (full != null && !FocusStyle.lite) {
            var ready by remember(url) { mutableStateOf(false) }
            LaunchedEffect(url) {
                kotlinx.coroutines.delay(700)
                ready = true
            }
            if (ready) AsyncImage(model = full, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        }
    }
}

/**
 * Your rating, as one button beside the others: it shows what you gave it (or a faint thumbs up
 * if you haven't). OK opens it out into thumbs down, thumbs up and the heart, on the one you gave;
 * OK on one rates it (on the one you gave, clears it) and closes it. Back, or moving off it,
 * closes it as it was.
 */
@Composable
internal fun RateAction(current: com.zapp.tv.data.Rating?, onRate: (com.zapp.tv.data.Rating?) -> Unit) {
    val all = remember { listOf(com.zapp.tv.data.Rating.Dislike, com.zapp.tv.data.Rating.Like, com.zapp.tv.data.Rating.Love) }
    var open by remember { mutableStateOf(false) }
    // The one showing while it's closed. It stays put as it opens (the others slide out beside it),
    // so focus never has to jump.
    val shown = current ?: com.zapp.tv.data.Rating.Like
    // One requester each, always attached (adding one to a focused button would drop its focus).
    val requesters = remember { all.associateWith { FocusRequester() } }
    var inside by remember { mutableStateOf(false) }
    var focusedOn by remember { mutableStateOf<com.zapp.tv.data.Rating?>(null) }
    var refocus by remember { mutableStateOf<com.zapp.tv.data.Rating?>(null) }
    LaunchedEffect(inside) { if (!inside) open = false }
    LaunchedEffect(refocus) {
        val r = refocus ?: return@LaunchedEffect
        repeat(6) {
            if (focusedOn == r) return@repeat
            requesters[r]?.tryRequest()
            kotlinx.coroutines.delay(50)
        }
        refocus = null
    }
    BackHandler(enabled = open) {
        // Onto the one that stays, then close (so focus isn't left on one that's going).
        requesters[shown]?.tryRequest()
        open = false
    }
    val size = ActionHeight
    val outline = remember(LookState.look) { lookShape(ActionShape) }
    Row(
        Modifier
            .onFocusChanged { inside = it.hasFocus }
            // Open: the three sit together on a glass strip (a background, not a clip, so the one
            // you're on can still grow past it).
            .then(if (open) Modifier.background(ZappColors.GlassHigh, outline) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        all.forEach { r ->
            androidx.compose.animation.AnimatedVisibility(
                visible = open || r == shown,
                // Not clipped, so the one you're on is never cut off as it grows.
                enter = androidx.compose.animation.expandHorizontally(tween(160), clip = false) + androidx.compose.animation.fadeIn(tween(160)),
                exit = androidx.compose.animation.shrinkHorizontally(tween(140), clip = false) + androidx.compose.animation.fadeOut(tween(100)),
            ) {
                val on = current == r
                FocusSurface(
                    onClick = {
                        if (!open) {
                            open = true
                        } else {
                            val next = if (on) null else r
                            onRate(next)
                            open = false
                            // Cleared the one you were on: focus to the thumbs up that takes its place.
                            val stays = next ?: com.zapp.tv.data.Rating.Like
                            if (stays != r) refocus = stays
                        }
                    },
                    modifier = Modifier
                        .testTag(ACTION_TAG)
                        .semantics { contentDescription = r.name }
                        .size(size),
                    focusRequester = requesters[r],
                    onFocusChange = {
                        if (it) focusedOn = r else if (focusedOn == r) focusedOn = null
                    },
                    shape = ActionShape,
                    restColor = if (open) Color.Transparent else ActionFill,
                    focusScale = 1.06f,
                ) { focused ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        // Closed and not rated yet: a faint outline thumbs up.
                        val blank = current == null && !open
                        RatingGlyph(
                            r,
                            filled = on || (focused && !blank),
                            color = when {
                                on && r == com.zapp.tv.data.Rating.Love -> Color(0xFFFF5F8F)
                                focused -> ZappColors.OnFocus
                                on -> ZappColors.Text
                                blank -> ZappColors.Text.copy(alpha = 0.85f)
                                else -> ZappColors.Text.copy(alpha = 0.8f)
                            },
                            size = size * 0.5f,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Details: three calm "pages" you move down through.
 * 1. The title: artwork, poster lettering, a one-line tagline, facts, and the actions along the bottom.
 * 2. Episodes (series): the episode you're on fills the page; a season tab, a thread joining the
 *    episodes, and cards that grow when chosen.
 * 3. Cast and credits, then more like this, under a slim header that keeps the title in view.
 */
@Composable
fun DetailScreen(
    mvm: MediaViewModel,
    request: DetailRequest,
    focusTick: Int,
    onPlay: (PlayRequest) -> Unit,
    onClose: () -> Unit,
    onOpenTitle: (MetaPreview) -> Unit = {},
    /** Search for someone in the cast (OK on their photo), when there's no TMDB page for them. */
    onSearchPerson: (String) -> Unit = {},
    /** Someone's page, or the network's or studio's ([String]: what to land on when you come back). */
    onCredits: (CreditsRef, String) -> Unit = { _, _ -> },
) {
    val loaded by produceState<Pair<Boolean, MetaDetail?>>(false to null, request.id) {
        value = true to mvm.meta(request.type, request.id)
    }
    val (done, detail) = loaded
    val meta = detail?.preview ?: request.preview
    // Optional extras from TMDB (with your own key): photos, rating, reviews, recommendations.
    val answer by produceState<Pair<Boolean, com.zapp.tv.data.TmdbDetails?>>(false to null, request.id) { value = true to runCatching { mvm.tmdbDetails(request.id, request.type) }.getOrNull() }
    val tmdb = answer.second
    val progress by remember(request.id) { mvm.progressFor(request.id) }.collectAsState(initial = emptyList<WatchProgress>())
    val inLibrary by remember(request.id) { mvm.inLibrary(request.id) }.collectAsState(initial = false)
    // How well it fits your taste (from your ratings).
    val match by produceState<Int?>(null, request.id, mvm.tasteVersion) { value = mvm.matchPercent(request.id, request.type) }
    // Scores from MDBList (IMDb, Rotten Tomatoes, Metacritic, Letterboxd), when connected.
    val ratings by produceState(emptyList<com.zapp.tv.data.RatingBadge>(), request.id) { value = mvm.ratings(request.id, request.type) }
    val playFocus = remember { FocusRequester() }
    val now = rememberNow(30_000)
    val timeFormat = rememberTimeFormat()
    var trailerOpen by remember(request.id) { mutableStateOf(false) }
    // The trailer starts while you rest on Play, and stops at any press (resting again restarts it).
    var playFocused by remember(request.id) { mutableStateOf(false) }
    var keyTick by remember(request.id) { mutableIntStateOf(0) }
    var trailerShowing by remember(request.id) { mutableStateOf(false) }
    // Like the Home header: once the trailer is really playing, the page steps aside for it.
    var breathe by remember(request.id) { mutableStateOf(false) }
    LaunchedEffect(trailerShowing) {
        breathe = false
        if (trailerShowing) {
            kotlinx.coroutines.delay(600)
            breathe = true
        }
    }
    val textAlpha by androidx.compose.animation.core.animateFloatAsState(if (breathe) 0f else 1f, androidx.compose.animation.core.tween(250), label = "detailText")
    val logoAlpha by androidx.compose.animation.core.animateFloatAsState(if (breathe) 1f else 0f, androidx.compose.animation.core.tween(if (breathe) 700 else 200), label = "detailLogo")
    val logoShows by remember { androidx.compose.runtime.derivedStateOf { logoAlpha > 0f } }
    // Once the trailer is really playing it fills the whole screen, edge to edge, with a shade in
    // the theme's colour behind the logo; any press brings the page back. It fades across to full
    // screen in one step: growing there re-laid out the page and resized the video on every frame.
    var big by remember(request.id) { mutableStateOf(false) }
    val veil = remember(request.id) { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(breathe) {
        if (breathe != big) {
            if (breathe) veil.animateTo(0f, androidx.compose.animation.core.tween(180)) else veil.snapTo(0f)
            big = breathe
        }
        veil.animateTo(1f, androidx.compose.animation.core.tween(if (big) 380 else 250))
    }
    val full = if (big) 1f else 0f
    // The trailer hides the artwork behind it completely (see LocalTrailerCover).
    val covered = remember(request.id) { mutableStateOf(false) }
    val grow = 0f
    // Back while the trailer plays stops it and shows the page again, instead of leaving. The press
    // that stops it is noted as it goes down, because by the time Back is let go the trailer is
    // already off (so it would look like a plain Back).
    var backStoppedTrailer by remember(request.id) { mutableStateOf(false) }
    LaunchedEffect(backStoppedTrailer) {
        if (backStoppedTrailer) {
            kotlinx.coroutines.delay(1_500)
            backStoppedTrailer = false
        }
    }
    BackHandler {
        when {
            backStoppedTrailer -> backStoppedTrailer = false
            trailerShowing || breathe -> keyTick++
            else -> onClose()
        }
    }
    // Have the trailer's streams ready before Trailer is pressed (or Play rested on).
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(detail?.trailerYoutube) {
        detail?.trailerYoutube?.let { (appContext as com.zapp.tv.ZappApp).youtube.prefetch(it, trailerHeightCap()) }
    }

    // Back from someone's page: to their photo in the cast (the cast row asks for it once it's
    // drawn); if TMDB is slow or it isn't there any more, to Play after a moment.
    var returnTo by remember(request.id) { mutableStateOf(request.returnTo) }
    LaunchedEffect(done, focusTick) { if (done && returnTo == null) playFocus.tryRequest() }
    LaunchedEffect(done) {
        if (!done || returnTo == null) return@LaunchedEffect
        kotlinx.coroutines.delay(3_000)
        if (returnTo != null) {
            returnTo = null
            playFocus.tryRequest()
        }
    }

    val isSeries = request.type == "series" && !detail?.videos.isNullOrEmpty()
    val videos = detail?.videos.orEmpty()
    val nextUp = remember(videos, progress, request.episodeId) { nextUp(videos, progress, request.episodeId) }
    val seasons = remember(videos) { seasonsOf(videos) }
    var season by remember(request.id, nextUp.first?.season) { mutableStateOf(nextUp.first?.season ?: seasons.firstOrNull()) }
    var focusedEpisode by remember(request.id) { mutableStateOf<Video?>(null) }
    // TMDB's picture for the focused episode, and pictures that wouldn't load.
    var focusedStill by remember(request.id) { mutableStateOf<String?>(null) }
    val missingArt = remember(request.id) { androidx.compose.runtime.mutableStateListOf<String>() }
    var section by remember(request.id) { mutableIntStateOf(0) } // 0 title, 1 episodes or story, 2 cast, 3 more
    var episodeMenu by remember(request.id) { mutableStateOf<Video?>(null) }
    // Spoiler shield: episodes whose story you've chosen to see anyway.
    var revealed by remember(request.id) { mutableStateOf(setOf<String>()) }
    fun shielded(v: Video): Boolean {
        if (!mvm.settings.spoilerShield || v.id in revealed) return false
        val p = progress.firstOrNull { it.videoId == v.id }
        return p == null || (!p.watched && p.position < 60_000)
    }

    // Get ready for Play while you read: fetch the sources for what Play would start (the film, or
    // the next episode), then, after a few seconds here, get its debrid link ready too.
    val playTarget = if (request.type == "series") nextUp.first?.id else request.id
    LaunchedEffect(playTarget, done) {
        val target = playTarget ?: return@LaunchedEffect
        if (!done) return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        mvm.prefetchStreams(request.type, target)
        kotlinx.coroutines.delay(3_000)
        mvm.prepareLink(request.type, target, request.id, detail?.preview?.name ?: request.preview?.name.orEmpty())
    }

    fun episodeRequest(v: Video): PlayRequest? {
        val p = progress.firstOrNull { it.videoId == v.id }
        val resume = if (p != null && !p.watched) p.position else 0L
        val m = meta ?: return null
        return PlayRequest(m, v, videos, resume, mvm.settings.autoPlayFirst, resumePercent = p?.takeIf { !it.watched }?.percent)
    }
    fun playEpisode(v: Video) {
        episodeRequest(v)?.let(onPlay)
    }
    // Hold OK on Play: sources, start over, watched, trailer, My List…
    var playMenu by remember(request.id) { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .trapFocus()
            .onPreviewKeyEvent { e ->
                if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (e.key == androidx.compose.ui.input.key.Key.Back && (trailerShowing || breathe)) backStoppedTrailer = true
                keyTick++
                false
            }
            .background(Ink),
    ) {
        // ---- a blurred wash of the title's colours across the whole page
        // (Not drawn once the full-screen trailer hides it.)
        BlurredBackdrop(
            meta?.background ?: meta?.poster,
            Modifier.drawWithContent { if (!(big && covered.value && veil.value >= 1f)) drawContent() },
            // Barely there, so the dark side of the page is dark; Adaptive art keeps more of its colour.
            dim = if (LookState.look == Look.Adaptive) 0.74f else 0.88f,
        )
        // How the page is laid out: Classic (today's), a centred cinema screen, a billboard or a poster stage.
        val style = LookState.detail
        // ---- the picture behind everything: the title, or the episode you're on
        // TMDB's best picture without writing on it, then the add-on's. TMDB gets a moment to answer first, so the
        // picture isn't swapped for another just after it appears.
        var waited by remember(request.id) { mutableStateOf(false) }
        LaunchedEffect(request.id) {
            kotlinx.coroutines.delay(900)
            waited = true
        }
        val pictures = listOfNotNull(tmdb?.backdrop, meta?.background, meta?.poster)
        val titleArt = if (answer.first || waited) pictures.firstOrNull { it !in missingArt } else null
        // The add-on may link a picture that isn't there yet (new shows): then TMDB's, then the title's own.
        val backdrop = if (section == 1 && focusedEpisode != null) {
            listOfNotNull(focusedEpisode?.thumbnail, focusedStill, titleArt).firstOrNull { it !in missingArt }
        } else {
            titleArt
        }
        Box(
            Modifier
                .align(if (style == DetailStyle.Centred) Alignment.TopCenter else Alignment.TopEnd)
                .fillMaxWidth((when (style) { DetailStyle.Centred -> 0.62f; DetailStyle.Billboard -> 0.9f; else -> 0.78f }).let { it + (1f - it) * full })
                .fillMaxHeight(
                    (if (style == DetailStyle.Centred) (if (section == 1) 0.5f else 0.66f) else if (section == 1) 0.72f else 0.9f)
                        .let { it + (1f - it) * full },
                )
                // While the trailer plays it glides to the middle of the screen (moved and scaled
                // only, never re-laid out, so it stays smooth).
                .graphicsLayer {
                    // Page brightness dims the picture, but not the full-screen trailer.
                    alpha = (1f - (1f - LookState.artAlpha) * (1f - full)) * veil.value
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                    val k = 1f + 0.08f * grow
                    scaleX = k
                    scaleY = k
                    translationX = -(size.width / 0.78f - size.width) / 2f * grow
                }
                .clipToBounds()
                // Full screen there are no soft edges to blend, so no extra layer either: just the video.
                .graphicsLayer { compositingStrategy = if (big) androidx.compose.ui.graphics.CompositingStrategy.Auto else androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    // Full screen: no soft edges at all.
                    if (full >= 0.98f) return@drawWithContent
                    // A long soft fade on the left at rest; just a slight one on each side while playing.
                    val leftEnd = (when (style) { DetailStyle.Centred -> 0.22f; DetailStyle.Billboard -> 0.2f; else -> 0.3f - 0.08f * grow }) * (1f - full)
                    drawRect(Brush.horizontalGradient(*easedMask(start = 0f, end = leftEnd)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    if (style == DetailStyle.Centred) {
                        // A cinema screen: soft on every side.
                        drawRect(Brush.horizontalGradient(*easedMask(start = 1f, end = 1f - 0.22f * (1f - full))), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                        drawRect(Brush.verticalGradient(*easedMask(start = 0f, end = 0.1f * (1f - full))), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    }
                    if (grow > 0f) {
                        drawRect(Brush.horizontalGradient(*easedMask(start = 1f, end = 1f - 0.22f * grow)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                        drawRect(Brush.verticalGradient(*easedMask(start = 0f, end = 0.1f * grow)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    }
                    drawRect(Brush.verticalGradient(*easedMask(start = 1f, end = 0.58f + 0.42f * full)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                },
        ) {
            // Not drawn while the trailer completely covers it.
            androidx.compose.animation.Crossfade(targetState = backdrop, animationSpec = androidx.compose.animation.core.tween(600), label = "detailArt", modifier = Modifier.fillMaxSize().drawWithContent { if (!covered.value) drawContent() }) { u ->
                if (u != null) {
                    SharpArt(u, onError = { if (u !in missingArt) missingArt.add(u) }, modifier = Modifier.fillMaxSize().drift())
                }
            }
            if (section == 0) androidx.compose.runtime.CompositionLocalProvider(LocalTrailerCover provides covered) {
                DelayedTrailer(
                    detail?.trailerYoutube,
                    "${request.id}|$keyTick",
                    Modifier.fillMaxSize(),
                    onDetail = true,
                    imdbId = request.id,
                    enabled = playFocused && !trailerOpen,
                    onShowing = { trailerShowing = it },
                )
            }
        }
        // Only Adaptive art glows in the title's colours here, faintly and under the shade.
        if (!big && LookState.look == Look.Adaptive) AmbientGlow(0.3f, tint = rememberArtColor(meta?.poster ?: meta?.background))
        // What the words sit on: the left side dark and neutral in every theme, whatever the picture. It melts away as
        // the trailer fills the screen.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 1f - full }
                .drawBehind {
                    val ink = Ink
                    // Poster stage dims the picture behind the poster; the centred screen has its words underneath.
                    if (style == DetailStyle.Poster) drawRect(ink.copy(alpha = 0.55f))
                    if (style != DetailStyle.Centred) {
                        drawRect(
                            Brush.horizontalGradient(
                                0f to ink.copy(alpha = 0.97f), 0.3f to ink.copy(alpha = 0.92f), 0.46f to ink.copy(alpha = 0.76f),
                                0.6f to ink.copy(alpha = 0.36f), 0.7f to ink.copy(alpha = 0.12f), 0.8f to ink.copy(alpha = 0f),
                            ),
                        )
                    }
                },
        )
        // The shade over the full-screen trailer, in the theme's colour: deepest top left, where the
        // logo is.
        if (full > 0f) {
            val shade = androidx.compose.ui.graphics.lerp(ZappColors.Bg, ZappColors.Brand1, 0.35f)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = veil.value }
                    .background(Brush.linearGradient(0f to shade.copy(alpha = 0.8f), 0.4f to shade.copy(alpha = 0.25f), 0.65f to Color.Transparent, start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite)),
            )
        }

        if (!done && meta == null) {
            // The page's shape while it loads: logo, facts, story and buttons, shimmering.
            DetailSkeleton(Modifier.align(Alignment.BottomStart))
            return@Box
        }
        if (meta == null) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Couldn't load this title", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text("None of your add-ons returned details for it.", color = ZappColors.Dim, fontSize = TextSize.Body)
                Spacer(Modifier.height(14.dp))
                ZButton("Back", onClose, focusRequester = playFocus)
            }
            return@Box
        }

        val movieProgress = progress.firstOrNull { it.videoId == meta.id && !it.watched && (it.position > 30_000 || (it.percent ?: 0.0) > 1) }
        val minutes = runtimeMinutes(detail?.runtime)
        val endsAt: Long? = when {
            movieProgress != null && movieProgress.duration > 0 -> now + (movieProgress.duration - movieProgress.position)
            minutes != null -> now + minutes * 60_000L
            else -> null
        }
        val playLabel = if (isSeries) {
            val (v, resume) = nextUp
            when {
                v == null -> "Play"
                resume > 0 -> "Resume ${shortLabel(v)}"
                else -> "Play ${shortLabel(v)}"
            }
        } else if (movieProgress != null) "Resume" else "Play"
        fun mainRequest(): PlayRequest? = if (isSeries) {
            nextUp.first?.let { episodeRequest(it) }
        } else {
            PlayRequest(meta, null, emptyList(), movieProgress?.position ?: 0L, mvm.settings.autoPlayFirst, resumePercent = movieProgress?.percent)
        }
        fun playMain() {
            mainRequest()?.let(onPlay)
        }

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val screenHeight = maxHeight
            val scroll = remember(request.id) { androidx.compose.foundation.ScrollState(0) }
            val scope = rememberCoroutineScope()
            val px = with(androidx.compose.ui.platform.LocalDensity.current) { screenHeight.toPx() }.toInt()
            val headerPx = with(androidx.compose.ui.platform.LocalDensity.current) { 92.dp.toPx() }
            // Where the page is going, so the highlight can be there first.
            val going = remember(request.id) { androidx.compose.runtime.mutableIntStateOf(0) }
            fun goTo(sec: Int) {
                section = sec
                going.intValue = when (sec) {
                    0 -> 0
                    1 -> px
                    2 -> (2 * px).coerceAtMost(scroll.maxValue)
                    else -> scroll.maxValue
                }
                scope.launch {
                    scroll.animateScrollTo(
                        going.intValue,
                        androidx.compose.animation.core.tween(520, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                    )
                }
            }
            val dim by androidx.compose.animation.core.animateFloatAsState(if (section >= 2) 0.88f else 0f, androidx.compose.animation.core.tween(500), label = "dim")
            Box(Modifier.fillMaxSize().drawBehind { if (dim > 0f) drawRect(Ink.copy(alpha = dim)) })

            NoAutoScroll {
                Column(Modifier.fillMaxSize().tvScroll(scroll) { (going.intValue - scroll.value).toFloat() }) {
                    // ================================================= 1. the title
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(screenHeight)
                            .onFocusChanged { if (it.hasFocus && section != 0) goTo(0) },
                    ) {
                        // While the trailer plays: just the title's logo, top left.
                        if (logoShows) {
                            Box(
                                Modifier
                                    .align(Alignment.TopStart)
                                    .padding(start = 56.dp, top = 34.dp)
                                    .graphicsLayer { alpha = logoAlpha },
                            ) {
                                TitleLogo(meta.id, meta.logo, meta.name, Modifier.height(72.dp).widthIn(max = 340.dp), alignment = Alignment.TopStart) {
                                    MovieTitle(meta.name, if (meta.name.length > 24) 24.sp else 30.sp, maxLines = 1)
                                }
                            }
                        }
                        if (style == DetailStyle.Poster) {
                            // The poster, large, on the right.
                            Box(
                                Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(end = 72.dp, bottom = 36.dp)
                                    .fillMaxHeight(0.62f)
                                    .aspectRatio(2f / 3f)
                                    .graphicsLayer { alpha = textAlpha }
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(ZappColors.Panel)
                                    .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(10.dp)),
                            ) {
                                PosterArt(meta.id, meta.posterShape, meta.poster, meta.name)
                            }
                        }
                        Column(
                            Modifier
                                .align(Alignment.BottomStart)
                                .fillMaxWidth()
                                .drawBehind {
                                    // The centred screen's words climb over the foot of its picture, higher for a taller logo,
                                    // so their shade starts a little above wherever they do.
                                    if (style == DetailStyle.Centred && textAlpha > 0f) {
                                        val above = 70.dp.toPx()
                                        val tall = size.height + above
                                        val ink = Ink
                                        drawRect(
                                            Brush.verticalGradient(
                                                0f to ink.copy(alpha = 0f), above * 0.5f / tall to ink.copy(alpha = 0.38f * textAlpha), above / tall to ink.copy(alpha = 0.82f * textAlpha),
                                                (above + 60.dp.toPx()) / tall to ink.copy(alpha = 0.93f * textAlpha), 1f to ink.copy(alpha = 0.97f * textAlpha),
                                                startY = -above, endY = size.height,
                                            ),
                                            topLeft = androidx.compose.ui.geometry.Offset(0f, -above),
                                            size = androidx.compose.ui.geometry.Size(size.width, tall),
                                        )
                                    }
                                }
                                .padding(start = 56.dp, end = if (style == DetailStyle.Poster) 340.dp else 48.dp, bottom = 30.dp)
                                .graphicsLayer { alpha = textAlpha },
                            horizontalAlignment = if (style == DetailStyle.Centred) Alignment.CenterHorizontally else Alignment.Start,
                        ) {
                            val credit = when {
                                tmdb?.createdBy?.isNotEmpty() == true -> "CREATED BY " + tmdb!!.createdBy.take(2).joinToString(", ").uppercase()
                                isSeries && detail?.writers?.isNotEmpty() == true -> "CREATED BY " + detail.writers.first().uppercase()
                                detail?.directors?.isNotEmpty() == true -> "DIRECTED BY " + detail.directors.take(2).joinToString(", ").uppercase()
                                else -> null
                            }
                            Text(
                                listOfNotNull(tmdb?.network?.uppercase() ?: if (isSeries) "SERIES" else "FILM", credit).joinToString("   ·   "),
                                color = SoftWhite,
                                fontSize = TextSize.Label,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 2.2.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.riseIn(0, meta.id),
                            )
                            Spacer(Modifier.height(10.dp))
                            // The title's own logo when there is one, otherwise its name in poster lettering.
                            val big = style == DetailStyle.Billboard
                            TitleLogo(meta.id, meta.logo, meta.name, Modifier.riseIn(0, meta.id).heightIn(max = if (big) 98.dp else 80.dp).widthIn(max = if (big) 370.dp else 310.dp)) {
                                MovieTitle(
                                    meta.name,
                                    if (big) (if (meta.name.length > 24) 32.sp else 42.sp) else if (meta.name.length > 24) 27.sp else 34.sp,
                                    maxLines = 2,
                                    modifier = Modifier.widthIn(max = if (big) 440.dp else 400.dp),
                                    center = style == DetailStyle.Centred,
                                )
                            }
                            // Its tagline, after a short line.
                            val tagline = tmdb?.tagline
                            if (tagline != null) {
                                Spacer(Modifier.height(12.dp))
                                Row(Modifier.riseIn(1, meta.id), verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        Modifier
                                            .width(26.dp)
                                            .height(2.dp)
                                            .clip(RoundedCornerShape(50))
                                            .background(SoftWhite),
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Text(tagline, fontSize = TextSize.Heading, fontWeight = FontWeight.Medium, color = ZappColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 400.dp))
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(Modifier.riseIn(2, meta.id), verticalAlignment = Alignment.CenterVertically) {
                            tmdb?.certification?.let { c ->
                                Text(
                                    c,
                                    fontSize = TextSize.Label,
                                    fontWeight = FontWeight.SemiBold,
                                    color = ZappColors.Text,
                                    modifier = Modifier
                                        .border(1.dp, Color(0x66FFFFFF), RoundedCornerShape(4.dp))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            FactsLine(
                                meta.releaseInfo,
                                meta.imdbRating,
                                if (isSeries) (seasons.count { it > 0 }.takeIf { it > 0 }?.let { "$it season" + if (it > 1) "s" else "" }) else detail?.runtime,
                                meta.genres,
                                size = 12.sp,
                                modifier = Modifier.weight(1f, fill = false),
                                match = match,
                                color = ZappColors.Text,
                            )
                            }
                            // The story, in brief (all of it is one press down).
                            meta.description?.takeIf { it.isNotBlank() }?.let { d ->
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    d,
                                    color = Color(0xFFD6D9E2),
                                    fontSize = TextSize.Body,
                                    lineHeight = 19.sp,
                                    maxLines = if (style == DetailStyle.Centred) 2 else 3,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = if (style == DetailStyle.Centred) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start,
                                    modifier = Modifier.widthIn(max = if (style == DetailStyle.Centred) 620.dp else 400.dp).riseIn(2, meta.id),
                                )
                            }
                            if (style == DetailStyle.Poster) {
                                // With the poster taking the right side the buttons have no room beside the cast
                                // and the finishing time, so they sit on a line of their own above the buttons.
                                val starring = (tmdb?.cast?.map { it.name } ?: detail?.people.orEmpty().map { it.name }).take(3)
                                val tail = if (endsAt != null && !isSeries) "ENDS AT ${timeFormat.format(endsAt)}" else null
                                val line = (starring.map { it.uppercase() } + listOfNotNull(tail)).joinToString("   ·   ")
                                if (line.isNotEmpty()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(line, color = ZappColors.Dim, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.8.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                            Text(
                                "↓   " + if (isSeries) "EPISODES, CAST AND MORE" else "STORY, CAST AND MORE",
                                color = SoftWhite,
                                fontSize = TextSize.Tag,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 2.sp,
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.onFocusChanged { playFocused = it.hasFocus }) {
                                    PlayButton(playLabel, if (isSeries) progress.firstOrNull { it.videoId == nextUp.first?.id && !it.watched && it.position > 30_000 } else movieProgress, playFocus, onLongClick = { playMenu = true }) { playMain() }
                                }
                                Spacer(Modifier.width(8.dp))
                                if (detail?.trailerYoutube != null) {
                                    TextAction("Trailer") { trailerOpen = true }
                                    Spacer(Modifier.width(8.dp))
                                }
                                IconAction(if (inLibrary) "✓" else "+", { mvm.toggleLibrary(meta, inLibrary) })
                                Spacer(Modifier.width(8.dp))
                                if (!isSeries && movieProgress != null) {
                                    IconAction("↺", { onPlay(PlayRequest(meta, null, emptyList(), 0, mvm.settings.autoPlayFirst)) })
                                    Spacer(Modifier.width(8.dp))
                                }
                                IconAction("⋯", {
                                    if (isSeries) {
                                        nextUp.first?.let { v -> onPlay(PlayRequest(meta, v, videos, nextUp.second, autoPlay = false)) }
                                    } else {
                                        onPlay(PlayRequest(meta, null, emptyList(), movieProgress?.position ?: 0L, autoPlay = false))
                                    }
                                })
                                // Your rating, in one button that opens into the three.
                                if (meta.type == "movie" || isSeries) {
                                    Spacer(Modifier.width(8.dp))
                                    RateAction(mvm.ratingOf(meta.id)) { r -> mvm.rate(meta, r) }
                                }
                                if (endsAt != null && !isSeries && style != DetailStyle.Poster) {
                                    Spacer(Modifier.width(16.dp))
                                    Text("Ends at ${timeFormat.format(endsAt)}", color = SoftWhite, fontSize = TextSize.Small, fontWeight = FontWeight.Medium)
                                }
                                if (style == DetailStyle.Classic || style == DetailStyle.Billboard) {
                                    CastNames(tmdb?.cast?.map { it.name } ?: detail?.people.orEmpty().map { it.name }, Modifier.weight(1f).padding(start = 16.dp))
                                }
                            }
                            if (!done) {
                                // Still loading: a faint sweep of light where the details will go.
                                Spacer(Modifier.height(10.dp))
                                if (FocusStyle.lite) {
                                    Text("Loading details…", color = ZappColors.Faint, fontSize = TextSize.Small)
                                } else {
                                    Box(Modifier.width(220.dp).height(8.dp).clip(RoundedCornerShape(4.dp)).background(ZappColors.Glass)) {
                                        LoadingShimmer(Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                    }

                    // ================================================= 2. episodes
                    if (isSeries) {
                        val episodes = videos.filter { season == null || it.season == season }.sortedBy { it.episode ?: 0 }
                        // Each episode's rating (TMDB), shown small on its card.
                        val seasonInfo by produceState(com.zapp.tv.data.Tmdb.SeasonInfo(), request.id, season) {
                            value = com.zapp.tv.data.Tmdb.SeasonInfo()
                            season?.let { value = mvm.seasonInfo(request.id, it) }
                        }
                        val epRatings = if ((season ?: 0) > 0) seasonInfo.ratings else emptyMap()
                        LaunchedEffect(seasonInfo, focusedEpisode) {
                            focusedStill = focusedEpisode?.takeIf { it.season == season }?.episode?.let { seasonInfo.stills[it] }
                        }
                        val shown = focusedEpisode?.takeIf { it.season == season } ?: nextUp.first?.takeIf { it.season == season } ?: episodes.firstOrNull()
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(screenHeight)
                                .onFocusChanged { if (it.hasFocus && section != 1) goTo(1) },
                        ) {
                            // The episode you're on.
                            Column(Modifier.align(Alignment.TopStart).padding(start = 56.dp, top = 40.dp).widthIn(max = 600.dp)) {
                                if (shown != null) {
                                    Text(
                                        "SEASON ${shown.season ?: 0}   ·   EPISODE ${shown.episode ?: 0}",
                                        color = SoftWhite,
                                        fontSize = TextSize.Label,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 2.2.sp,
                                    )
                                    Spacer(Modifier.height(8.dp))
                                    Text(shown.title.ifBlank { "Episode ${shown.episode}" }, fontSize = TextSize.Hero, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    shown.released?.take(10)?.let {
                                        Spacer(Modifier.height(4.dp))
                                        Text(it, color = ZappColors.Dim, fontSize = TextSize.Small)
                                    }
                                    shown.overview?.let {
                                        Spacer(Modifier.height(8.dp))
                                        if (shielded(shown)) {
                                            Text("Story hidden by the spoiler shield  ·  hold OK on the episode to show it", color = ZappColors.Faint, fontSize = TextSize.Small)
                                        } else {
                                            Text(it, color = Color(0xFFC9CCD6), fontSize = TextSize.Small, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                            Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 26.dp)) {
                                // Season tabs.
                                if (seasons.size > 1) {
                                    // Seasons as tiles: a still from the season, its name, and how much you've watched.
                                    // Coming into the row lands on the season you're on (scrolled into view), not the first.
                                    val seasonMemory = rememberFocusMemory()
                                    val seasonState = androidx.compose.foundation.lazy.rememberLazyListState()
                                    LaunchedEffect(season, seasons.size) {
                                        seasonMemory.last = season
                                        val i = seasons.indexOf(season)
                                        if (i > 0 && seasonState.layoutInfo.visibleItemsInfo.none { it.index == i }) seasonState.scrollToItem((i - 1).coerceAtLeast(0))
                                    }
                                    MinimalScrolling {
                                        TvRow(
                                            state = seasonState,
                                            modifier = Modifier.restoreFocus(seasonMemory),
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            contentPadding = PaddingValues(horizontal = 56.dp),
                                        ) {
                                            items(seasons) { sn ->
                                                val eps = videos.filter { it.season == sn }
                                                val seen = eps.count { v -> progress.any { it.videoId == v.id && it.watched } }
                                                val still = eps.firstOrNull { it.thumbnail != null }?.thumbnail ?: meta.background
                                                FocusSurface(
                                                    onClick = { season = sn },
                                                    modifier = Modifier.rememberFocus(seasonMemory, sn).width(132.dp).height(62.dp),
                                                    shape = RoundedCornerShape(10.dp),
                                                    focusScale = 1f,
                                                    restColor = ZappColors.Glass,
                                                    focusColor = ZappColors.Glass,
                                                    ring = true,
                                                ) { focused ->
                                                    Artwork(still, "", fallback = meta.background)
                                                    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (sn == season || focused) 0.35f else 0.62f)))
                                                    Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 9.dp, vertical = 6.dp)) {
                                                        Text(seasonName(sn), fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, color = Color.White.copy(alpha = if (sn == season || focused) 1f else 0.75f), maxLines = 1)
                                                        Text(
                                                            if (seen == 0) "${eps.size} episodes" else if (seen >= eps.size) "Watched" else "$seen of ${eps.size} watched",
                                                            fontSize = TextSize.Tag,
                                                            color = Color.White.copy(alpha = 0.7f),
                                                            maxLines = 1,
                                                        )
                                                    }
                                                    if (eps.isNotEmpty() && seen > 0) {
                                                        ProgressLine((seen.toFloat() / eps.size).coerceIn(0f, 1f), Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp), track = Color(0x33FFFFFF))
                                                    }
                                                    if (sn == season) {
                                                        Box(Modifier.align(Alignment.TopEnd).padding(6.dp).size(6.dp).clip(androidx.compose.foundation.shape.CircleShape).background(ZappColors.Brand2))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(10.dp))
                                } else {
                                    Text(
                                        (season?.let { seasonName(it) } ?: "Episodes") + "  ·  ${episodes.size} episodes",
                                        fontSize = TextSize.Body,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(start = 56.dp, bottom = 10.dp),
                                    )
                                }
                                // The thread: one dot per episode; watched ones filled, the one you're on bright.
                                EpisodeThread(
                                    count = episodes.size,
                                    focusedIndex = episodes.indexOf(shown).coerceAtLeast(0),
                                    watched = episodes.map { v -> progress.any { it.videoId == v.id && it.watched } },
                                    modifier = Modifier.padding(horizontal = 56.dp).fillMaxWidth().height(18.dp),
                                )
                                Spacer(Modifier.height(10.dp))
                                val memory = rememberFocusMemory()
                                // Coming into the episodes lands on the one you're on (next up), with the row
                                // already moved along to it, until you've moved around the row yourself.
                                val episodeState = androidx.compose.foundation.lazy.rememberLazyListState()
                                val nextId = nextUp.first?.id
                                LaunchedEffect(nextId, season, episodes.size) {
                                    if (focusedEpisode != null && focusedEpisode?.season == season) return@LaunchedEffect
                                    val i = episodes.indexOfFirst { it.id == nextId }
                                    if (i >= 0) {
                                        memory.last = nextId
                                        episodeState.scrollToItem(i)
                                    } else {
                                        memory.last = null
                                        episodeState.scrollToItem(0)
                                    }
                                }
                                // Like a row on Home: same-sized cards, the one you're on held at the
                                // left edge as the row glides along under it.
                                val extra = EpisodeCardWidth + 24.dp
                                RowScrolling(56.dp + extra) {
                                    TvRow(
                                        state = episodeState,
                                        modifier = Modifier
                                            .extendLeft(extra)
                                            .fadeLeftOf(extra + 56.dp)
                                            .restoreFocus(memory),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        contentPadding = PaddingValues(start = 56.dp + extra, end = 56.dp),
                                    ) {
                                        items(episodes, key = { it.id }) { v ->
                                            val p = progress.firstOrNull { it.videoId == v.id }
                                            EpisodeCard(
                                                v,
                                                p,
                                                Modifier.rememberFocus(memory, v.id),
                                                upNext = v.id == nextUp.first?.id,
                                                onFocus = { focusedEpisode = v },
                                                rating = v.episode?.let { epRatings[it] },
                                                still = v.episode?.let { seasonInfo.stills[it] },
                                                showArt = meta.background,
                                                shield = shielded(v),
                                                onLongClick = { episodeMenu = v },
                                            ) { playEpisode(v) }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ================================================= 2. the story (films)
                    if (!isSeries) {
                        StorySection(
                            mvm = mvm,
                            meta = meta,
                            detail = detail,
                            tmdb = tmdb,
                            ratings = ratings,
                            watched = meta.id in WatchedMarks.ids,
                            playLabel = playLabel,
                            onPlay = { playMain() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(screenHeight)
                                .onFocusChanged { if (it.hasFocus && section != 1) goTo(1) },
                        )
                    }
                    // ================================================= 3. cast, credits and reviews
                    CastSection(
                        onSearchPerson = onSearchPerson,
                        onCredits = onCredits,
                        returnTo = returnTo,
                        onReturned = { returnTo = null },
                        meta = meta,
                        detail = detail,
                        tmdb = tmdb,
                        ratings = ratings,
                        mvm = mvm,
                        modifier = Modifier
                            .heightIn(min = screenHeight)
                            .onFocusChanged { if (it.hasFocus && section != 2) goTo(2) },
                    )
                    // ================================================= 4. more with, people also watched, more like this
                    MoreSection(
                        mvm = mvm,
                        meta = meta,
                        tmdb = tmdb,
                        onOpen = onOpenTitle,
                        // Each row brings itself into view just under the slim header.
                        onRowFocus = { rowTop ->
                            section = 3
                            going.intValue = (scroll.value + rowTop - headerPx).toInt().coerceIn(0, scroll.maxValue)
                            scope.launch {
                                scroll.animateScrollTo(
                                    going.intValue,
                                    androidx.compose.animation.core.tween(420, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                                )
                            }
                        },
                    )
                }
            }

            // Slim header over the last page, so you always know where you are.
            androidx.compose.animation.AnimatedVisibility(
                visible = section >= 2,
                enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { -it / 2 },
                exit = androidx.compose.animation.fadeOut(),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Ink, Ink.copy(alpha = 0.92f), Color.Transparent)))
                        .padding(start = 56.dp, end = 48.dp, top = 22.dp, bottom = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (meta.logo != null) {
                        AsyncImage(model = meta.logo, contentDescription = meta.name, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart, modifier = Modifier.heightIn(max = 34.dp).widthIn(max = 200.dp))
                    } else {
                        MovieTitle(meta.name, 22.sp, maxLines = 1, modifier = Modifier.widthIn(max = 360.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        if (isSeries) "${seasons.count { it > 0 }} seasons  ·  ${videos.size} episodes" else listOfNotNull(meta.releaseInfo, prettyRuntime(detail?.runtime)).joinToString("  ·  "),
                        color = ZappColors.Dim,
                        fontSize = TextSize.Small,
                    )
                    Spacer(Modifier.weight(1f))
                    Text("Up to go back", color = ZappColors.Faint, fontSize = TextSize.Small)
                }
            }
        }

        episodeMenu?.let { v ->
            EpisodeMenu(
                mvm = mvm,
                meta = meta,
                episode = v,
                videos = videos,
                progress = progress,
                onPlay = { change -> episodeRequest(v)?.let { onPlay(change(it)) } },
                onReveal = if (shielded(v)) ({ revealed = revealed + v.id }) else null,
                onClose = { episodeMenu = null },
            )
        }
        if (playMenu) {
            val base = if (isSeries) nextUp.first?.let { episodeRequest(it) } else PlayRequest(meta, null, emptyList(), movieProgress?.position ?: 0L, mvm.settings.autoPlayFirst, resumePercent = movieProgress?.percent)
            val inContinue = mvm.continueWatching.collectAsState().value.any { it.metaId == meta.id }
            PlayMenu(
                mvm = mvm,
                meta = meta,
                episode = if (isSeries) nextUp.first else null,
                base = base,
                progress = progress,
                inLibrary = inLibrary,
                inContinue = inContinue,
                hasTrailer = detail?.trailerYoutube != null,
                onPlay = { change -> base?.let { onPlay(change(it)) } },
                onTrailer = { trailerOpen = true },
                onClose = { playMenu = false },
            )
        }

        // Trailer with sound, full screen.
        if (trailerOpen && detail?.trailerYoutube != null) {
            FullTrailer(detail.trailerYoutube, imdbId = request.id) {
                trailerOpen = false
                playFocus.tryRequest()
            }
        }
    }
}

/** Hold OK on an episode: watched marks, including everything before it, and play from the start. */
@Composable
private fun EpisodeMenu(
    mvm: MediaViewModel,
    meta: MetaPreview,
    episode: Video,
    videos: List<Video>,
    progress: List<WatchProgress>,
    /** Plays this episode, with the given change to how (sources, from the start, subtitles). */
    onPlay: ((PlayRequest) -> PlayRequest) -> Unit,
    onReveal: (() -> Unit)? = null,
    onClose: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        first.tryRequest()
    }
    val p = progress.firstOrNull { it.videoId == episode.id }
    val watched = p?.watched == true
    // Everything before this one, specials aside.
    val regular = videos.filter { (it.season ?: 0) > 0 }
    val idx = regular.indexOfFirst { it.id == episode.id }
    val before = if (idx > 0) regular.take(idx) else emptyList()
    val unwatchedBefore = before.count { v -> progress.none { it.videoId == v.id && it.watched } }
    // The same, but only earlier episodes of this season.
    val beforeInSeason = before.filter { it.season == episode.season }
    val unwatchedInSeason = beforeInSeason.count { v -> progress.none { it.videoId == v.id && it.watched } }
    fun count(n: Int) = "$n episode" + if (n == 1) "" else "s"
    val seasonEps = videos.filter { it.season == episode.season }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus()
                .width(440.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 14.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.padding(horizontal = 10.dp)) {
                Text(episode.title.ifBlank { "Episode ${episode.episode}" }, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                Text("${meta.name}  ·  ${shortLabel(episode)}", color = ZappColors.Faint, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(8.dp))
            PlayChoices(mvm, meta, first, resumable = p != null && !p.watched && p.position > 30_000, onPlay = onPlay, onClose = onClose)
            MenuItem(if (watched) "○" else "◉", if (watched) "Mark as unwatched" else "Mark as watched", null) {
                mvm.setEpisodesWatched(meta, listOf(episode), !watched)
                onClose()
            }
            onReveal?.let { reveal ->
                MenuItem("◐", "Show its picture and story", null) {
                    reveal()
                    onClose()
                }
            }
            // Earlier episodes: this season's, and (when there are earlier seasons) all of them.
            if (beforeInSeason.isNotEmpty()) {
                MenuItem(
                    "⇤",
                    if (unwatchedInSeason > 0) "Mark previous in this season as watched" else "Previous in this season are watched",
                    null,
                    trailing = if (unwatchedInSeason > 0) count(unwatchedInSeason) else null,
                ) {
                    if (unwatchedInSeason > 0) mvm.setEpisodesWatched(meta, beforeInSeason, true)
                    onClose()
                }
            }
            if (before.size > beforeInSeason.size) {
                MenuItem(
                    "⇤",
                    if (unwatchedBefore > 0) "Mark all previous as watched" else "All previous episodes are watched",
                    null,
                    trailing = if (unwatchedBefore > 0) count(unwatchedBefore) else null,
                ) {
                    if (unwatchedBefore > 0) mvm.setEpisodesWatched(meta, before, true)
                    onClose()
                }
            }
            if (seasonEps.size > 1 && episode.season != null) {
                val seasonWatched = seasonEps.all { v -> progress.any { it.videoId == v.id && it.watched } }
                MenuItem("☰", if (seasonWatched) "Mark ${seasonName(episode.season)} as unwatched" else "Mark all of ${seasonName(episode.season)} as watched", null) {
                    mvm.setEpisodesWatched(meta, seasonEps, !seasonWatched)
                    onClose()
                }
            }
        }
    }
}

/**
 * The ways to play, at the top of the hold-OK menus: the source used last time, choosing a source
 * yourself, from the beginning, and subtitles the other way round from Settings for this time.
 */
@Composable
private fun PlayChoices(
    mvm: MediaViewModel,
    meta: MetaPreview,
    first: FocusRequester,
    resumable: Boolean,
    onPlay: ((PlayRequest) -> PlayRequest) -> Unit,
    onClose: () -> Unit,
) {
    fun go(change: (PlayRequest) -> PlayRequest) {
        onClose()
        onPlay(change)
    }
    val last = remember(meta.id) { mvm.lastSource(meta.id) }
    var firstUsed = false
    fun req(): FocusRequester? = if (firstUsed) null else first.also { firstUsed = true }
    if (last != null && last.addon.isNotBlank()) {
        val q = when {
            last.quality >= 2160 -> "4K"
            last.quality > 0 -> "${last.quality}p"
            else -> null
        }
        MenuItem("★", "Same source as last time", req(), trailing = listOfNotNull(last.addon, q).joinToString(" · ")) {
            go { it.copy(useLast = true, autoPlay = true, preferBingeGroup = last.binge) }
        }
    }
    MenuItem("☰", "Choose a source", req()) { go { it.copy(autoPlay = false) } }
    if (resumable) {
        MenuItem("↺", "Play from the beginning", null) { go { it.copy(resumeMs = 0, resumePercent = null) } }
    }
    val subsOn = mvm.settings.vodSubtitlesOn
    MenuItem("▭", if (subsOn) "Play with subtitles off" else "Play with subtitles on", null) { go { it.copy(subtitles = !subsOn) } }
}

/** Hold OK on Play: the ways to play, then watched, trailer, My List and Continue watching. */
@Composable
private fun PlayMenu(
    mvm: MediaViewModel,
    meta: MetaPreview,
    /** For a series, the episode Play would start. */
    episode: Video?,
    base: PlayRequest?,
    progress: List<WatchProgress>,
    inLibrary: Boolean,
    inContinue: Boolean,
    hasTrailer: Boolean,
    onPlay: ((PlayRequest) -> PlayRequest) -> Unit,
    onTrailer: () -> Unit,
    onClose: () -> Unit,
) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus()
                .width(440.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 14.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Column(Modifier.padding(horizontal = 10.dp)) {
                Text(meta.name, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                episode?.let {
                    Spacer(Modifier.height(3.dp))
                    Text(episodeLabel(it), color = ZappColors.Faint, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(8.dp))
            var focusSet = false
            if (base != null) {
                PlayChoices(mvm, meta, first, resumable = base.resumeMs > 0 || (base.resumePercent ?: 0.0) > 1, onPlay = onPlay, onClose = onClose)
                focusSet = true
            }
            // Watched: the film, or the episode Play would start.
            if (episode != null) {
                val w = progress.any { it.videoId == episode.id && it.watched }
                MenuItem(if (w) "○" else "◉", if (w) "Mark ${shortLabel(episode)} as unwatched" else "Mark ${shortLabel(episode)} as watched", if (focusSet) null else first) {
                    mvm.setEpisodesWatched(meta, listOf(episode), !w)
                    onClose()
                }
            } else {
                val w = meta.id in WatchedMarks.ids
                MenuItem(if (w) "○" else "◉", if (w) "Mark as unwatched" else "Mark as watched", if (focusSet) null else first) {
                    mvm.setWatched(meta, !w)
                    onClose()
                }
            }
            if (hasTrailer) {
                MenuItem("▶", "Watch the trailer", null) {
                    onClose()
                    onTrailer()
                }
            }
            MenuItem(if (inLibrary) "✓" else "+", if (inLibrary) "Remove from My List" else "Add to My List", null) {
                mvm.toggleLibrary(meta, inLibrary)
                onClose()
            }
            if (inContinue) {
                MenuItem("✕", "Remove from Continue watching", null) {
                    mvm.hideFromContinue(meta.id)
                    onClose()
                }
            }
        }
    }
}

/** Page two for films: the whole story, with the key facts beside it. */
@Composable
private fun StorySection(
    mvm: MediaViewModel,
    meta: MetaPreview,
    detail: MetaDetail?,
    tmdb: com.zapp.tv.data.TmdbDetails?,
    ratings: List<com.zapp.tv.data.RatingBadge>,
    watched: Boolean,
    playLabel: String,
    onPlay: () -> Unit,
    modifier: Modifier,
) {
    Box(modifier) {
        Row(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 56.dp, end = 56.dp, bottom = 40.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Column(Modifier.weight(1.6f)) {
                Text("THE STORY", color = SoftWhite, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.2.sp)
                Spacer(Modifier.height(12.dp))
                tmdb?.tagline?.let {
                    Text(it, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, color = ZappColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                }
                Text(
                    meta.description?.takeIf { it.isNotBlank() } ?: "No synopsis yet for this film.",
                    fontSize = TextSize.Heading,
                    lineHeight = 24.sp,
                    color = Color(0xFFD6D9E2),
                    maxLines = 9,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 640.dp),
                )
                Spacer(Modifier.height(22.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ZButton(playLabel, onPlay, style = ButtonStyle.Primary)
                    ZButton(if (watched) "Mark as unwatched" else "Mark as watched", { mvm.setWatched(meta, !watched) })
                }
            }
            Spacer(Modifier.width(48.dp))
            Column(Modifier.weight(1f)) {
                CreditLine("Directed by", detail?.directors?.take(2)?.joinToString(", ")?.ifBlank { null })
                CreditLine("Starring", (tmdb?.cast?.map { it.name } ?: detail?.people?.map { it.name } ?: detail?.cast).orEmpty().take(3).joinToString(", ").ifBlank { null })
                CreditLine("Genres", meta.genres.take(3).joinToString(", ").ifBlank { null })
                CreditLine("Released", detail?.released?.take(10) ?: meta.releaseInfo)
                CreditLine("Runtime", prettyRuntime(detail?.runtime))
                CreditLine("Rated", tmdb?.certification)
                if (ratings.isNotEmpty() || meta.imdbRating != null) {
                    Spacer(Modifier.height(10.dp))
                    ScoreCards(ratings, meta.imdbRating)
                }
            }
        }
    }
}

/** A line joining a season's episodes: watched ones filled, the one you're on larger and bright. */
@Composable
private fun EpisodeThread(count: Int, focusedIndex: Int, watched: List<Boolean>, modifier: Modifier) {
    if (count <= 0) return
    val a = ZappColors.Brand1
    val b = ZappColors.Brand2
    val faint = ZappColors.Line
    androidx.compose.foundation.Canvas(modifier) {
        val y = size.height / 2
        val n = count.coerceAtMost(40)
        val step = if (n > 1) size.width / (n - 1) else 0f
        drawLine(faint, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), strokeWidth = 2f)
        val lastWatched = watched.take(n).indexOfLast { it }
        if (lastWatched > 0) {
            drawLine(Brush.horizontalGradient(listOf(a, b)), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(step * lastWatched, y), strokeWidth = 3f)
        }
        for (i in 0 until n) {
            val x = if (n > 1) step * i else 0f
            val c = androidx.compose.ui.geometry.Offset(x, y)
            when {
                i == focusedIndex -> {
                    drawCircle(Color.White, radius = 7.dp.toPx(), center = c)
                    drawCircle(ZappColors.Bg, radius = 4.dp.toPx(), center = c)
                }
                watched.getOrNull(i) == true -> drawCircle(b, radius = 4.dp.toPx(), center = c)
                else -> {
                    drawCircle(ZappColors.Bg, radius = 4.5.dp.toPx(), center = c)
                    drawCircle(Color(0x88FFFFFF), radius = 4.5.dp.toPx(), center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                }
            }
        }
    }
}

/** One round photo in the crew or cast row: [personId] opens their page (null: search for them). */
internal data class CastEntry(val key: String, val name: String, val role: String?, val photo: String?, val personId: Long?)

/**
 * Page three: behind the camera (the network or studio, then the directors or creators, writers
 * and composer) above the cast, with the facts in a line beside the first heading (and a series'
 * scores beside the cast's); then reviews, all on the one screen. OK on a photo opens that
 * person's page, on the logo the network's or studio's.
 */
@Composable
internal fun CastSection(
    meta: MetaPreview,
    detail: MetaDetail?,
    tmdb: com.zapp.tv.data.TmdbDetails?,
    ratings: List<com.zapp.tv.data.RatingBadge> = emptyList(),
    modifier: Modifier = Modifier,
    mvm: MediaViewModel? = null,
    onSearchPerson: (String) -> Unit = {},
    onCredits: (CreditsRef, String) -> Unit = { _, _ -> },
    /** Back from a page opened here: the photo or logo to land on, once it's drawn. */
    returnTo: String? = null,
    onReturned: () -> Unit = {},
) {
    val cast = tmdb?.cast?.takeIf { it.isNotEmpty() }?.map { CastEntry("p:${it.id}", it.name, it.role, it.photo, it.id) }
        ?: detail?.people.orEmpty().map { CastEntry("n:${it.name}", it.name, it.role, it.photo, null) }
    // Its own keys, so someone who both directs and acts is found in the right row on the way back.
    val crew = tmdb?.crew.orEmpty().map { CastEntry("crew:${it.id}", it.name, it.role, it.photo, it.id) }
    val company = tmdb?.company
    fun openPerson(e: CastEntry) {
        if (e.personId != null) onCredits(CreditsRef(personId = e.personId, name = e.name, photo = e.photo), e.key)
        else onSearchPerson(e.name)
    }
    val hasCrew = crew.isNotEmpty() || company != null

    // Who made it (only without TMDB's crew), when, how long, the age rating, where from and awards,
    // in one quiet line beside the first heading; the series' scores beside the cast's.
    val names = if (hasCrew) emptyList() else {
        val creators = tmdb?.createdBy?.takeIf { it.isNotEmpty() } ?: if (meta.type == "series") detail?.writers else null
        listOfNotNull(
            creators?.take(2)?.joinToString(", ")?.ifBlank { null }?.let { "Created by $it" },
            tmdb?.network?.takeIf { meta.type == "series" }?.let { "Network $it" },
            detail?.directors?.take(2)?.joinToString(", ")?.ifBlank { null }?.let { "Directed by $it" },
            (tmdb?.writers?.takeIf { it.isNotEmpty() } ?: detail?.writers?.takeIf { meta.type != "series" })?.take(2)?.joinToString(", ")?.ifBlank { null }?.let { "Written by $it" },
            tmdb?.music?.take(2)?.joinToString(", ")?.ifBlank { null }?.let { "Music by $it" },
        )
    }
    val released = (detail?.released?.take(10) ?: meta.releaseInfo)?.let { r ->
        runCatching { java.time.LocalDate.parse(r).format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.UK)) }.getOrDefault(r)
    }
    val facts = listOfNotNull(
        released?.ifBlank { null },
        prettyRuntime(detail?.runtime),
        tmdb?.certification?.let { "Rated $it" },
        detail?.country?.ifBlank { null },
    )
    val awards = detail?.awards?.takeIf { it.isNotBlank() }
    val scores = meta.type == "series" && (ratings.isNotEmpty() || meta.imdbRating != null)

    @Composable
    fun FactsLine(modifier: Modifier) {
        Text(
            androidx.compose.ui.text.buildAnnotatedString {
                append(facts.joinToString("  ·  "))
                if (awards != null) {
                    if (facts.isNotEmpty()) append("  ·  ")
                    pushStyle(androidx.compose.ui.text.SpanStyle(color = ZappColors.Faint))
                    append(awards)
                    pop()
                }
            },
            color = ZappColors.Dim,
            fontSize = TextSize.Small,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
            modifier = modifier,
        )
    }

    @Composable
    fun Heading(title: String, withFacts: Boolean, withScores: Boolean) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 56.dp).heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically) {
            if (title.isNotEmpty()) {
                Text(title, fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Spacer(Modifier.width(24.dp))
            }
            if (withFacts && (facts.isNotEmpty() || awards != null)) FactsLine(Modifier.weight(1f)) else Spacer(Modifier.weight(1f))
            if (withScores && scores) {
                Spacer(Modifier.width(14.dp))
                ScoreCards(ratings, meta.imdbRating)
            }
        }
    }

    // Sized so the people, the facts and the reviews all fit on the one screen.
    Column(
        modifier
            .fillMaxWidth()
            .padding(top = 72.dp, bottom = 20.dp),
    ) {
        // Full width: behind the camera (the network or studio first), then the cast.
        if (hasCrew) {
            Heading("Behind the camera", withFacts = true, withScores = false)
            Spacer(Modifier.height(8.dp))
            PeopleRow(
                entries = crew,
                returnTo = returnTo,
                onReturned = onReturned,
                onOpen = ::openPerson,
                company = company,
                onCompany = { c -> onCredits(CreditsRef(company = c, name = c.name, series = meta.type == "series"), "c:${c.id}") },
            )
            Spacer(Modifier.height(12.dp))
        }
        if (cast.isNotEmpty()) {
            Heading("Cast", withFacts = !hasCrew, withScores = true)
            Spacer(Modifier.height(8.dp))
            PeopleRow(cast, returnTo, onReturned, ::openPerson)
        } else if (!hasCrew && (facts.isNotEmpty() || awards != null || scores)) {
            Heading("", withFacts = true, withScores = true)
        }
        // Without TMDB: who made it, underneath.
        if (names.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(names.joinToString("  ·  "), color = ZappColors.Text, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 56.dp))
        }

        val reviews = tmdb?.reviews.orEmpty()
        if (reviews.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Text("Reviews", fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 56.dp, bottom = 8.dp))
            val memory = rememberFocusMemory(startAtFirst = true)
            PivotScrolling(56.dp) {
                TvRow(
                    modifier = Modifier.fillMaxWidth().softRightEdge().restoreFocus(memory),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(horizontal = 56.dp),
                ) {
                    items(reviews.size) { i -> ReviewCard(reviews[i], Modifier.rememberFocus(memory, i)) }
                }
            }
        }
    }
}

/** A row of round photos with the name and role under each (the network's or studio's logo first). */
@Composable
internal fun PeopleRow(
    entries: List<CastEntry>,
    returnTo: String?,
    onReturned: () -> Unit,
    onOpen: (CastEntry) -> Unit,
    /** First in the row: the network's or studio's logo. */
    company: com.zapp.tv.data.TmdbCompany? = null,
    onCompany: (com.zapp.tv.data.TmdbCompany) -> Unit = {},
) {
    val memory = rememberFocusMemory(startAtFirst = true)
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    // One requester per photo, always attached: adding or removing one on the photo you're on
    // rebuilds its focus and drops focus to the start of the row.
    val requesters = remember { HashMap<String, FocusRequester>() }
    // Back from someone's page: bring their photo into view and put focus on it.
    val target = returnTo?.let { r -> entries.indexOfFirst { it.key == r } }?.takeIf { it >= 0 }
    // A request made before the screen can take focus is quietly dropped, so ask until it has it.
    var focusedKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(target) {
        if (target == null) return@LaunchedEffect
        val key = entries[target].key
        state.scrollToItem(target + if (company != null) 1 else 0)
        repeat(15) {
            kotlinx.coroutines.delay(100)
            if (focusedKey == key) {
                onReturned()
                return@LaunchedEffect
            }
            requesters[key]?.tryRequest()
        }
    }
    // Full width, starting at the page's margin, so the ring on the first one has room (not cut off).
    RowScrolling(56.dp) {
        TvRow(
            state = state,
            modifier = Modifier.fillMaxWidth().softRightEdge().restoreFocus(memory),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 56.dp),
        ) {
            if (company != null) item(key = "company") {
                CompanyTile(company, "c:${company.id}", Modifier.rememberFocus(memory, "company"), returnTo, onReturned) { onCompany(company) }
            }
            items(entries, key = { it.key }) { person ->
                // Round photos, with who they play (or their job) underneath.
                Column(Modifier.width(84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    FocusSurface(
                        onClick = { onOpen(person) },
                        modifier = Modifier
                            .rememberFocus(memory, person.key)
                            .trackedFocusRequester(requesters.getOrPut(person.key) { FocusRequester() })
                            .onFocusChanged { if (it.hasFocus) focusedKey = person.key else if (focusedKey == person.key) focusedKey = null }
                            .size(68.dp),
                        shape = androidx.compose.foundation.shape.CircleShape,
                        focusScale = 1.06f,
                        restColor = ZappColors.Glass,
                        focusColor = ZappColors.Glass,
                        ring = true,
                        ringCorner = 34.dp,
                    ) {
                        if (person.photo != null) {
                            AsyncImage(model = person.photo, contentDescription = person.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(initials(person.name), fontFamily = TitleFont, fontSize = TextSize.Title, color = ZappColors.Dim)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(person.name, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    person.role?.let { Text(it, fontSize = TextSize.Label, color = ZappColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                }
            }
        }
    }
}

/** The network's or studio's logo, as a button at the start of the crew row. */
@Composable
private fun CompanyTile(c: com.zapp.tv.data.TmdbCompany, key: String, modifier: Modifier, returnTo: String?, onReturned: () -> Unit, onClick: () -> Unit) {
    val back = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(returnTo == key) {
        if (returnTo != key) return@LaunchedEffect
        repeat(15) {
            kotlinx.coroutines.delay(100)
            if (focused) {
                onReturned()
                return@LaunchedEffect
            }
            back.tryRequest()
        }
    }
    Column(Modifier.width(104.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FocusSurface(
            onClick = onClick,
            modifier = modifier
                .trackedFocusRequester(back)
                .onFocusChanged { focused = it.hasFocus }
                .width(104.dp)
                .height(68.dp),
            // A card's corners (12dp, or square with that card style) are used for both the tile and
            // its ring, so the ring follows the tile exactly.
            shape = RoundedCornerShape(12.dp),
            focusScale = 1.06f,
            restColor = Color.White,
            focusColor = Color.White,
            ring = true,
            ringCorner = 12.dp,
        ) {
            CompanyLogo(c, Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(6.dp))
        Text(c.name, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Text(if (c.network) "Network" else "Studio", fontSize = TextSize.Label, color = ZappColors.Dim, maxLines = 1)
    }
}

@Composable
private fun ReviewCard(r: com.zapp.tv.data.TmdbReview, modifier: Modifier) {
    FocusSurface(
        onClick = {},
        modifier = modifier
            .width(330.dp)
            .height(118.dp)
            .border(1.dp, Color(0x1AFFFFFF), RoundedCornerShape(14.dp)),
        shape = RoundedCornerShape(14.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
        focusColor = ZappColors.GlassHigh,
        ring = true,
        ringCorner = 14.dp,
    ) {
        // The quote mark sits in the corner, out of the way of the words.
        Text(
            "“",
            fontFamily = TitleFont,
            fontSize = TextSize.Title,
            color = ZappColors.Brand2.copy(alpha = 0.7f),
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 14.dp),
        )
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                r.rating?.let { rating ->
                    val stars = (rating / 2).coerceIn(0.0, 5.0)
                    Text("★".repeat(stars.toInt()) + "☆".repeat(5 - stars.toInt()), color = ZappColors.Star, fontSize = TextSize.Label, letterSpacing = 1.sp)
                    Spacer(Modifier.width(10.dp))
                }
                Text("TMDB", color = ZappColors.Faint, fontSize = TextSize.Tag, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp)
            }
            Spacer(Modifier.height(4.dp))
            Text(r.text, color = ZappColors.Text, fontSize = TextSize.Small, lineHeight = 17.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(r.author, color = ZappColors.Dim, fontSize = TextSize.Label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Page four: more with the lead actor, what people also watched, and more like this. */
@Composable
private fun MoreSection(
    mvm: MediaViewModel,
    meta: MetaPreview,
    tmdb: com.zapp.tv.data.TmdbDetails?,
    onOpen: (MetaPreview) -> Unit,
    /** A row got focus: where its top is on screen now (px). */
    onRowFocus: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Tells the page where a row is when it's moved into, so the page can bring it into view.
    @Composable
    fun Modifier.reveal(): Modifier {
        var coords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
        return this
            .onGloballyPositioned { coords = it }
            .onFocusChanged { f -> if (f.hasFocus) coords?.takeIf { it.isAttached }?.let { onRowFocus(it.positionInRoot().y) } }
    }
    val similar by produceState(emptyList<MetaPreview>(), meta.id) {
        val genres = meta.genres.map { it.lowercase() }.toSet()
        val found = LinkedHashMap<String, MetaPreview>()
        for (ref in mvm.catalogs(meta.type).take(8)) {
            val page = runCatching { mvm.page(ref, 0) }.getOrNull() ?: continue
            for (m in page) {
                if (m.id == meta.id || found.containsKey(m.id)) continue
                if (genres.isEmpty() || m.genres.any { it.lowercase() in genres }) found[m.id] = m
            }
            value = found.values.take(20)
            if (found.size >= 20) break
        }
    }
    val lead = tmdb?.cast?.firstOrNull()
    val leadWork by produceState(emptyList<com.zapp.tv.data.TmdbItem>(), lead?.id) {
        value = if (lead != null && tmdb != null) runCatching { mvm.tmdbPersonWork(lead.id, tmdb.tmdbId) }.getOrDefault(emptyList()) else emptyList()
    }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    fun openTmdb(item: com.zapp.tv.data.TmdbItem) {
        scope.launch {
            val m = mvm.tmdbToPreview(item)
            if (m != null) onOpen(m) else android.widget.Toast.makeText(context, "Couldn't find ${item.name} in your add-ons", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    Column(
        modifier
            .fillMaxWidth()
            .padding(top = 90.dp, bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(28.dp),
    ) {
        var menuFor by remember { mutableStateOf<MetaPreview?>(null) }
        menuFor?.let { mm -> TitleMenu(mvm, mm) { menuFor = null } }
        if (lead != null && leadWork.isNotEmpty()) {
            Box(Modifier.reveal()) { TmdbRow("More with ${lead.name}", leadWork) { openTmdb(it) } }
        }
        if (tmdb?.recommendations?.isNotEmpty() == true) {
            Box(Modifier.reveal()) { TmdbRow("People also watched", tmdb.recommendations) { openTmdb(it) } }
        }
        if (similar.isNotEmpty()) {
            Column(Modifier.reveal()) {
                Text("More like this", fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 56.dp, bottom = 10.dp))
                val memory = rememberFocusMemory(startAtFirst = true)
                PivotScrolling(56.dp) {
                    TvRow(
                        modifier = Modifier.restoreFocus(memory),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(horizontal = 56.dp),
                    ) {
                        items(similar, key = { it.id }) { m ->
                            PosterCard(
                                meta = m,
                                modifier = Modifier.rememberFocus(memory, m.id),
                                onFocus = {},
                                onClick = { onOpen(m) },
                                onLongClick = { menuFor = m },
                                width = cardWidth(1, false),
                                showTitle = false,
                            )
                        }
                    }
                }
            }
        }
        if (similar.isEmpty() && leadWork.isEmpty() && tmdb?.recommendations.isNullOrEmpty()) {
            // Something to land on, so the page above can still be reached.
            Box(Modifier.reveal().padding(start = 56.dp)) { ZButton("Back to top", {}, style = ButtonStyle.Quiet) }
        }
    }
}

/** A row of TMDB titles; the one you're on opens wide, like the episodes. */
@Composable
internal fun TmdbRow(title: String, items: List<com.zapp.tv.data.TmdbItem>, onOpen: (com.zapp.tv.data.TmdbItem) -> Unit) {
    Column {
        Text(title, fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 56.dp, bottom = 10.dp))
        val memory = rememberFocusMemory(startAtFirst = true)
        val state = androidx.compose.foundation.lazy.rememberLazyListState()
        // The card you're on goes to the front, wherever it is by then: the one before it is closing and it is opening.
        var on by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(on) {
            val i = items.indexOfFirst { it.type + it.id == on }
            if (i >= 0) state.chaseItem(i, 0f, Motion.held)
        }
        NoAutoScroll {
            TvRow(
                state = state,
                left = { items.indexOfFirst { it.type + it.id == on }.takeIf { it >= 0 }?.let { state.away(it, 0f) } },
                modifier = Modifier.fillMaxWidth().softRightEdge().restoreFocus(memory),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(horizontal = 56.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                items(items, key = { it.type + it.id }) { item ->
                    var focused by remember { mutableStateOf(false) }
                    val wide = focused && item.backdrop != null
                    val w = androidx.compose.animation.core.animateDpAsState(if (wide) 300.dp else 114.dp, androidx.compose.animation.core.tween(220), label = "tw")
                    FocusSurface(
                        onClick = { onOpen(item) },
                        onFocusChange = {
                            focused = it
                            if (it) on = item.type + item.id else if (on == item.type + item.id) on = null
                        },
                        opensTo = if (item.backdrop != null) 300.dp else null,
                        modifier = Modifier
                            .rememberFocus(memory, item.type + item.id)
                            .movingWidth { w.value }
                            .height(171.dp),
                        shape = RoundedCornerShape(10.dp),
                        focusScale = 1f,
                        restColor = ZappColors.Glass,
                        focusColor = ZappColors.Glass,
                        ring = true,
                    ) {
                        Artwork(if (wide) item.backdrop else item.poster ?: item.backdrop, item.name)
                        if (wide) {
                            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xD9000000))))
                            Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                                Text(item.name, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                item.year?.let { Text(it, fontSize = TextSize.Small, color = Color(0xCCFFFFFF)) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreditLine(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Bottom) {
        Text(label.uppercase(), color = ZappColors.Faint, fontSize = TextSize.Tag, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp, maxLines = 1)
        // Dotted leader between the label and the value.
        androidx.compose.foundation.Canvas(Modifier.weight(1f).height(10.dp).padding(horizontal = 8.dp)) {
            var x = 0f
            while (x < size.width) {
                drawCircle(Color(0x44FFFFFF), radius = 1f, center = androidx.compose.ui.geometry.Offset(x, size.height - 2f))
                x += 6f
            }
        }
        Text(value, color = ZappColors.Text, fontSize = TextSize.Small, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
    }
}

/** The main action: a play triangle, the label, and how far you got when resuming. */
@Composable
internal fun PlayButton(label: String, progress: WatchProgress?, requester: FocusRequester, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        focusRequester = requester,
        modifier = Modifier.testTag(ACTION_TAG).height(ActionHeight),
        shape = ActionShape,
        focusScale = 1.03f,
        restColor = PlayFill,
    ) { focused ->
        val fg = if (focused) ZappColors.OnFocus else Color.White
        val cinema = LookState.look == Look.Cinema
        Row(
            Modifier.fillMaxHeight().padding(start = 18.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.foundation.Canvas(Modifier.size(9.dp)) {
                val w = size.width
                drawPath(
                    androidx.compose.ui.graphics.Path().apply {
                        moveTo(w * 0.1f, 0f)
                        lineTo(w, w * 0.5f)
                        lineTo(w * 0.1f, w)
                        close()
                    },
                    fg,
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(label, color = fg, fontSize = if (cinema) TextSize.Label else TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (progress != null) {
                Spacer(Modifier.width(12.dp))
                ProgressLine(
                    if (progress.duration > 1) (progress.position.toFloat() / progress.duration).coerceIn(0f, 1f)
                    else ((progress.percent ?: 0.0) / 100).toFloat().coerceIn(0f, 1f),
                    Modifier.width(46.dp),
                    track = if (focused) Color(0x33000000) else Color(0x40FFFFFF),
                    fill = fg,
                )
                Spacer(Modifier.width(10.dp))
                Text(minutesLeft(progress), color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim, fontSize = TextSize.Small, maxLines = 1)
            }
        }
    }
}

/**
 * The episode to offer first, and where to start it. [wanted]: the episode on the card you came
 * from (Continue watching or Up next), unless you've finished it since. Otherwise the episode you're
 * part-way through, else the next one waiting in Up next, else the one after the furthest you've
 * finished, else Season 1 Episode 1. Episodes are taken in season and episode order whatever order
 * the add-on lists them in (some list the newest first), so this never jumps to the latest release.
 */
internal fun nextUp(videos: List<Video>, progress: List<WatchProgress>, wanted: String? = null): Pair<Video?, Long> {
    if (videos.isEmpty()) return null to 0L
    val eps = inEpisodeOrder(videos)
    val byId = progress.associateBy { it.videoId }
    fun finished(w: WatchProgress) = w.watched || (w.duration > 0 && w.position >= w.duration * 0.9) || (w.percent ?: 0.0) >= 90.0
    fun partway(w: WatchProgress) = !finished(w) && (w.position > 30_000 || (w.percent ?: 0.0) > 1)
    fun startAt(v: Video) = byId[v.id]?.takeIf { partway(it) }?.position ?: 0L
    if (wanted != null) {
        eps.firstOrNull { it.id == wanted }?.let { v -> if (byId[v.id]?.let { finished(it) } != true) return v to startAt(v) }
    }
    val lastFinished = progress.filter { finished(it) }.maxOfOrNull { it.updatedAt } ?: 0L
    // Part-way through one since the last you finished.
    progress.filter { partway(it) && it.updatedAt >= lastFinished }.sortedByDescending { it.updatedAt }
        .firstNotNullOfOrNull { w -> eps.firstOrNull { it.id == w.videoId } }?.let { return it to startAt(it) }
    // The next one, waiting in Up next.
    progress.filter { !it.watched && (it.percent ?: 0.0) < 0 && it.updatedAt >= lastFinished }.sortedByDescending { it.updatedAt }
        .firstNotNullOfOrNull { w -> eps.firstOrNull { it.id == w.videoId } }?.let { return it to 0L }
    // The one after the furthest you've finished.
    val furthest = eps.indexOfLast { v -> byId[v.id]?.let { finished(it) } == true && (v.season ?: 0) > 0 }
    if (furthest >= 0) {
        eps.drop(furthest + 1).firstOrNull { v -> (v.season ?: 0) > 0 && byId[v.id]?.let { finished(it) } != true }?.let { return it to startAt(it) }
    }
    return (eps.firstOrNull { (it.season ?: 0) > 0 } ?: eps.first()) to 0L
}

/** Episodes in season and episode order, specials last (add-ons don't all list them in order). */
internal fun inEpisodeOrder(videos: List<Video>): List<Video> =
    videos.sortedWith(compareBy({ (it.season ?: 0) == 0 }, { it.season ?: 0 }, { it.episode ?: 0 }))

internal fun seasonsOf(videos: List<Video>): List<Int> =
    videos.mapNotNull { it.season }.distinct().sortedWith(compareBy({ it == 0 }, { it }))

internal fun seasonName(s: Int) = if (s == 0) "Specials" else "Season $s"

/** Episode cards on the details page: the size of Home's large wide cards. */
private val EpisodeCardWidth = 248.dp

/**
 * An episode, like a card on Home: the same size focused or not (only the ring and glow show where
 * you are), its number and title underneath, and the same marks (a bar for how far you got, a
 * tick when watched).
 */
@Composable
private fun EpisodeCard(v: Video, p: WatchProgress?, modifier: Modifier, upNext: Boolean = false, onFocus: () -> Unit = {}, rating: Double? = null, still: String? = null, showArt: String? = null, shield: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(Modifier.width(EpisodeCardWidth)) {
        FocusSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            onFocusChange = { if (it) onFocus() },
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(WideAspect),
            shape = RoundedCornerShape(10.dp),
            focusScale = 1f,
            restColor = ZappColors.Glass,
            focusColor = ZappColors.Glass,
            ring = true,
        ) {
            if (shield) {
                // Spoiler shield: a blur (on newer TVs) under a soft veil, so nothing gives the episode away.
                Box(Modifier.fillMaxSize().then(if (android.os.Build.VERSION.SDK_INT >= 31) Modifier.blur(22.dp) else Modifier)) { Artwork(v.thumbnail, shortLabel(v), fallback = still, lastResort = showArt) }
                Box(Modifier.fillMaxSize().background(if (android.os.Build.VERSION.SDK_INT >= 31) Color(0x55000000) else Color(0xD9101018)))
            } else {
                Artwork(v.thumbnail, shortLabel(v), fallback = still, lastResort = showArt)
            }
            val fraction = p?.takeIf { !it.watched && it.duration > 0 && it.position > 30_000 }?.let { (it.position.toFloat() / it.duration).coerceIn(0f, 1f) }
            if (fraction != null) {
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(34.dp).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x8C000000)))))
                val b1 = ZappColors.Brand1
                val b2 = ZappColors.Brand2
                androidx.compose.foundation.Canvas(Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 7.dp).fillMaxWidth().height(3.dp)) {
                    val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                    drawRoundRect(Color.White.copy(alpha = 0.28f), cornerRadius = r)
                    drawRoundRect(Brush.horizontalGradient(listOf(b1, b2), startX = 0f, endX = size.width), size = androidx.compose.ui.geometry.Size(size.width * fraction.coerceAtLeast(0.04f), size.height), cornerRadius = r)
                }
            }
            if (p?.watched == true) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x8C0A0A12))
                        .padding(3.dp),
                ) { WatchedTick(size = 14.dp) }
            }
            // The episode's rating, tiny, top left.
            rating?.let { r ->
                Text(
                    "★ %.1f".format(java.util.Locale.UK, r),
                    fontSize = TextSize.Label,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0xCC000000), androidx.compose.ui.geometry.Offset(0f, 1f), 5f)),
                    modifier = Modifier.align(Alignment.TopStart).padding(7.dp),
                )
            }
        }
        Spacer(Modifier.height(7.dp))
        Text((if (v.episode != null) "${v.episode}. " else "") + v.title.ifBlank { "Episode" }, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            when {
                upNext -> "Up next"
                p?.watched == true -> "Watched"
                p != null && p.position > 30_000 -> minutesLeft(p)
                else -> v.released?.take(10).orEmpty()
            },
            fontSize = TextSize.Label,
            color = if (upNext) ZappColors.Brand2 else ZappColors.Faint,
            maxLines = 1,
        )
    }
}


/** Shimmering blocks where the details page's title, facts, story and buttons will be. */
@Composable
private fun DetailSkeleton(modifier: Modifier) {
    val b = shimmerBrush()
    @Composable
    fun bar(w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp, r: androidx.compose.ui.unit.Dp = 6.dp) =
        Box(Modifier.width(w).height(h).clip(RoundedCornerShape(r)).background(b))
    Column(modifier.padding(start = 56.dp, bottom = 70.dp)) {
        bar(90.dp, 10.dp)
        Spacer(Modifier.height(14.dp))
        bar(280.dp, 60.dp, 10.dp)
        Spacer(Modifier.height(16.dp))
        bar(300.dp, 12.dp)
        Spacer(Modifier.height(16.dp))
        bar(390.dp, 11.dp)
        Spacer(Modifier.height(8.dp))
        bar(400.dp, 11.dp)
        Spacer(Modifier.height(8.dp))
        bar(320.dp, 11.dp)
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            bar(140.dp, 40.dp, 50.dp)
            bar(100.dp, 40.dp, 50.dp)
            bar(40.dp, 40.dp, 50.dp)
        }
    }
}
