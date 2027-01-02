@file:OptIn(ExperimentalComposeUiApi::class)

package com.zapp.tv.ui

import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.zapp.tv.addons.CatalogRef
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.data.ChannelRow
import com.zapp.tv.data.WatchProgress
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.layout.BoxScope
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How far the header's picture (and trailer) is lifted, as a fraction of the screen height. */
private const val TRAILER_LIFT = 0.035f

/** What the big header at the top of Home, Movies and Series is showing. */
data class HeroItem(val meta: MetaPreview, val rowTitle: String, val progress: WatchProgress? = null)

/** What a header is showing: a title, and its details once they're here. */
@androidx.compose.runtime.Immutable
private data class HeroShown(val item: HeroItem? = null, val detail: com.zapp.tv.addons.MetaDetail? = null)

/** The cards beside the one you're on (said by the row), so the header can get their pictures ready. */
internal object Beside {
    var of = ""
        private set
    var titles: List<MetaPreview> = emptyList()
        private set

    fun on(row: List<MetaPreview>, index: Int) {
        of = row.getOrNull(index)?.id.orEmpty()
        titles = listOfNotNull(row.getOrNull(index + 1), row.getOrNull(index - 1), row.getOrNull(index + 2))
    }
}

/** Reads what a header shows of a title into memory, at the size it's drawn, before it's shown. */
private class HeaderArt(private val context: android.content.Context) {
    private val loader = coil3.SingletonImageLoader.get(context)
    private val density = context.resources.displayMetrics.density
    // (The biggest any header style draws it; the smaller ones use the same one.)
    private val high = (context.resources.displayMetrics.heightPixels * 0.66f).toInt()

    suspend fun ready(m: MetaPreview, background: String?) = kotlinx.coroutines.coroutineScope {
        val picture = (background ?: m.poster)?.takeIf { it.isNotBlank() }
        if (picture != null) launch { read(picture, high * 16 / 9, high, coil3.size.Scale.FILL) }
        (m.logo ?: fallbackLogo(m.id))?.let { launch { read(it, (300 * density).toInt(), (56 * density).toInt(), coil3.size.Scale.FIT) } }
        (m.poster ?: picture)?.let { launch { artColorOf(context, it) } }
        Unit
    }

    private suspend fun read(url: String, w: Int, h: Int, scale: coil3.size.Scale) {
        loader.execute(coil3.request.ImageRequest.Builder(context).data(url).size(w, h).scale(scale).precision(coil3.size.Precision.INEXACT).build())
    }
}

/**
 * The shared look of Home, Movies and Series: artwork of whatever you're resting on across the top,
 * its details over it, and rows of cards below that glide into place as you move.
 * [header] replaces the details (for empty states); [placeholder] shows before anything is focused.
 */
@Composable
fun ImmersiveLayout(
    mvm: MediaViewModel,
    /**
     * The title with focus. A function, read only by the header: the page around it (all its rows)
     * isn't rebuilt every time focus moves one card along.
     */
    focused: () -> HeroItem?,
    header: (@Composable BoxScope.() -> Unit)? = null,
    placeholder: (@Composable BoxScope.() -> Unit)? = null,
    /** Changing this scrolls back to the first row (e.g. when Continue watching appears). */
    scrollToTop: Any? = null,
    /** Bumping this scrolls back to the first row (Back from further down). */
    topTick: Int = 0,
    topRight: (@Composable () -> Unit)? = null,
    /** Extra height for the header, where something else is across the top of it (Live TV's tabs). */
    extraTop: androidx.compose.ui.unit.Dp = 0.dp,
    /** Trailers behind the header. */
    trailers: Boolean = true,
    /** Where Up from the top row goes (null: it stays). */
    onUp: (() -> androidx.compose.ui.focus.FocusRequester?)? = null,
    rows: LazyListScope.() -> Unit,
) {
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(scrollToTop) { if (scrollToTop != null) listState.scrollToItem(0) }
    LaunchedEffect(topTick) { if (topTick > 0) listState.animateScrollToItem(0) }
    // What the header shows: the title, and what's known about it. One state, so a new title is one change.
    val shownState = remember { mutableStateOf(HeroShown()) }
    var shown by shownState
    // The header follows focus once you pause on a card, so tapping along a row stays smooth (the
    // backdrop, its colours and the glow aren't redone for every card you pass). Its picture, logo and colour are read
    // before it changes, so they come in together instead of one after another.
    val focusedNow by androidx.compose.runtime.rememberUpdatedState(focused)
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        val art = HeaderArt(context)
        androidx.compose.runtime.snapshotFlow { focusedNow() }.collectLatest { f ->
            val now = shown.item
            if (now != null && f?.meta?.id != now.meta.id) {
                delay(160)
                while (Motion.held) delay(60)
            }
            if (f == null) {
                shown = HeroShown()
                return@collectLatest
            }
            kotlinx.coroutines.coroutineScope {
                val asked = async { runCatching { mvm.meta(f.meta.type, f.meta.id) }.getOrNull() }
                when {
                    now == null -> shown = HeroShown(f)
                    now.meta.id == f.meta.id -> shown = HeroShown(f, shown.detail)
                    else -> {
                        val atLeast = launch { delay(80) }
                        kotlinx.coroutines.withTimeoutOrNull(420) {
                            art.ready(f.meta, f.meta.background ?: asked.await()?.preview?.background)
                        }
                        atLeast.join()
                        shown = HeroShown(f, if (asked.isCompleted) asked.await() else null)
                    }
                }
                val d = asked.await()
                if (d != null && shown.detail !== d) shown = HeroShown(f, d)
                // Resting here: the pictures of the cards on either side, for when you move on.
                delay(500)
                while (Motion.moving) delay(120)
                if (Beside.of == f.meta.id) for (m in Beside.titles) {
                    art.ready(m, m.background ?: runCatching { mvm.meta(m.type, m.id) }.getOrNull()?.preview?.background)
                    delay(60)
                }
            }
        }
    }
    // Scores for the title you're resting on (MDBList, when connected).
    val heroRatings = produceState<Pair<String, List<com.zapp.tv.data.RatingBadge>>?>(null, mvm) {
        androidx.compose.runtime.snapshotFlow { shownState.value.item?.meta }.collectLatest { m ->
            if (m == null || !mvm.mdblist.enabled) return@collectLatest
            delay(300)
            value = m.id to mvm.ratings(m.id, m.type)
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenHeight = maxHeight
        val style = LookState.hero
        // A little shorter than before, so the first row sits higher (more room for the bigger
        // headers, less for Minimal).
        // (The picture and trailer sit a little higher, see TRAILER_LIFT, so the rows cover less of them.)
        val heroHeight = screenHeight * when (style) {
            HeroStyle.Classic, HeroStyle.Letterbox -> 0.41f
            HeroStyle.Billboard -> 0.46f
            HeroStyle.PosterStage -> 0.45f
            HeroStyle.Minimal -> 0.2f
        } + extraTop
        // (Everything that follows the title is in a part of its own, so the rows aren't gone over when it changes.)
        // Minimal has no picture (and so no trailer).
        HeroPicture({ shownState.value }, picture = style != HeroStyle.Minimal, trailers = trailers, style = style)

        // The rows run the full height of the screen but are hidden above the header line. The row
        // above the one you're on is therefore still laid out (just invisible), so Up always finds it
        // instead of jumping to the sidebar.
        PivotScrolling(heroHeight + 30.dp) {
            TvColumn(
                state = listState,
                // The next row is put together while you rest, not as you press Down.
                ready = RowsReady,
                modifier = Modifier
                    .fillMaxSize()
                    .fadeAbove(heroHeight)
                    // Down never leaves the rows; Up from the top row goes to the mini player (or the "Your month"
                    // pill) in the top right, and stays put when neither is there.
                    .trapVerticalTo { if (onUp != null) onUp() else if (topRight != null) NavShortcuts.upTarget() else null },
                verticalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(top = heroHeight + 4.dp, bottom = screenHeight * 0.5f),
                content = rows,
            )
        }
        Box(Modifier.fillMaxWidth().height(heroHeight)) {
            if (header != null) header() else HeroWords({ shownState.value }, { heroRatings.value }, placeholder, style)
        }
        if (topRight != null) {
            Box(Modifier.align(Alignment.TopEnd).padding(top = 26.dp, end = 40.dp)) { topRight() }
        }
    }
}

/**
 * Colour stops fading from solid page colour at [start] to clear at [end] (fractions of the box),
 * following a smooth curve rather than a straight line.
 */
fun easedFade(start: Float, end: Float): Array<Pair<Float, Color>> {
    val steps = 12
    val out = ArrayList<Pair<Float, Color>>()
    for (i in 0..steps) {
        val t = i / steps.toFloat()
        val pos = start + (end - start) * t
        val alpha = 1f - (t * t * (3f - 2f * t)) // smoothstep
        out.add(pos to ZappColors.Bg.copy(alpha = alpha))
    }
    if (start > end) out.reverse()
    return out.toTypedArray()
}

/** The picture (or trailer) of the title the header is on, and its colour in the glow behind the whole screen. */
@Composable
private fun HeroPicture(shown: () -> HeroShown, picture: Boolean, trailers: Boolean, style: HeroStyle) {
    val (hero, detail) = shown()
    val url = hero?.meta?.let { it.background ?: detail?.preview?.background ?: it.poster }
    if (picture) {
        Backdrop(
            url,
            trailer = if (trailers) detail?.takeIf { it.preview.id == hero?.meta?.id }?.trailerYoutube else null,
            trailerKey = hero?.meta?.id,
            style = style,
        )
    }
    // The title's colour tints the glow behind the whole screen, sidebar included.
    val art = rememberArtColor(hero?.meta?.poster ?: url)
    LaunchedEffect(art) { ArtTint.color = art }
    DisposableEffect(Unit) { onDispose { ArtTint.color = null } }
}

/** What the header says about the title it's on. */
@Composable
private fun HeroWords(shown: () -> HeroShown, ratings: () -> Pair<String, List<com.zapp.tv.data.RatingBadge>>?, placeholder: (@Composable BoxScope.() -> Unit)?, style: HeroStyle) {
    val (hero, detail) = shown()
    Box(Modifier.fillMaxSize()) {
        if (hero == null && placeholder != null) placeholder() else HeroInfo(hero, detail, ratings(), style)
    }
}

/** Artwork of the title you're on, filling the top right and fading into the page. */
@Composable
private fun Backdrop(url: String?, trailer: String? = null, trailerKey: Any? = null, grow: Float = 0f, onTrailer: (Boolean) -> Unit = {}, style: HeroStyle = HeroStyle.Classic) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fullW = constraints.maxWidth.toFloat()
        val fullH = constraints.maxHeight.toFloat()
        // Where the picture sits: top right (Classic, Poster stage), in the middle like a cinema
        // screen (Letterbox) or right across the top (Billboard). Always a whole 16:9 picture, so a
        // trailer is never cropped or enlarged.
        // The picture runs on well below the header line, so its long soft lower fade happens behind the
        // cards: down to the first row's heading it's at (or close to) full strength.
        val picHeight = if (style == HeroStyle.Classic) 0.64f else 0.6f
        val covered = remember { mutableStateOf(false) }
        val placement: Modifier = when (style) {
            HeroStyle.Letterbox -> Modifier.align(Alignment.TopCenter).fillMaxHeight(0.5f).aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
            HeroStyle.Billboard -> Modifier.align(Alignment.TopEnd).fillMaxHeight(0.66f).aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
            else -> Modifier.align(Alignment.TopEnd).fillMaxHeight(picHeight).aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
        }
        // The picture itself fades out (rather than being covered with page colour), so whatever is
        // behind it, the glow included, shows through evenly right up to the sidebar.
        Box(
            placement
                // A whole 16:9 picture ending just below the header, so the rows cover only its
                // faded bottom edge and the picture (and trailer) isn't cut off behind the cards.
                // While the trailer plays it glides to the middle of the screen and grows. Only moved
                // and scaled (never re-laid out), so it stays smooth.
                .graphicsLayer {
                    // Page brightness (Settings, Appearance, Style) dims the picture.
                    alpha = LookState.artAlpha
                    // Up a little: more of the trailer shows above the rows (its top edge is mostly bars).
                    translationY = -fullH * TRAILER_LIFT
                    val w = fullH * picHeight * 16f / 9f
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                    val k = 1f + 0.3f * grow
                    scaleX = k
                    scaleY = k
                    translationX = -((fullW - w) / 2f).coerceAtLeast(0f) * grow
                }
                .clipToBounds()
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    when (style) {
                        HeroStyle.Letterbox -> {
                            // A vignette: soft on every edge, like a screen in a dark cinema.
                            val dst = androidx.compose.ui.graphics.BlendMode.DstIn
                            drawRect(Brush.horizontalGradient(*easedMask(start = 0f, end = 0.24f)), blendMode = dst)
                            drawRect(Brush.horizontalGradient(*easedMask(start = 1f, end = 0.76f)), blendMode = dst)
                            drawRect(Brush.verticalGradient(*easedMask(start = 0f, end = 0.08f)), blendMode = dst)
                            drawRect(Brush.verticalGradient(*easedMask(start = 1f, end = 0.62f)), blendMode = dst)
                            return@drawWithContent
                        }
                        HeroStyle.Billboard -> {
                            // Clear under the title on the left (the fade is gentle, so most of the picture
                            // shows), and fading out behind the rows.
                            val dst = androidx.compose.ui.graphics.BlendMode.DstIn
                            drawRect(Brush.horizontalGradient(*easedMask(start = 0f, end = 0.62f)), blendMode = dst)
                            drawRect(Brush.verticalGradient(*easedMask(start = 1f, end = 0.7f)), blendMode = dst)
                            return@drawWithContent
                        }
                        else -> Unit
                    }
                    // A long soft fade on the left at rest; while playing, gentle fades on every edge.
                    drawRect(Brush.horizontalGradient(*easedMask(start = 0f, end = 0.5f - 0.28f * grow)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    if (grow > 0f) {
                        drawRect(Brush.horizontalGradient(*easedMask(start = 1f, end = 1f - 0.22f * grow)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                        drawRect(Brush.verticalGradient(*easedMask(start = 0f, end = 0.1f * grow)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    }
                    drawRect(Brush.verticalGradient(*easedMask(start = 1f, end = 0.7f - 0.08f * grow)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                },
        ) {
            // Leaving a title whose trailer is playing: its picture stays out of it (it would only flash by), and the new
            // one fades in by itself.
            val before = remember { arrayOfNulls<String>(2) }
            if (before[0] != url) {
                before[1] = if (androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { covered.value }) before[0] else null
                before[0] = url
            }
            Crossfade(
                targetState = url,
                animationSpec = tween(300),
                label = "backdrop",
                // Not drawn while the trailer completely covers it.
                modifier = Modifier.fillMaxSize().drawWithContent { if (!covered.value) drawContent() },
            ) { u ->
                Box(Modifier.fillMaxSize()) {
                    if (u != null && (u == url || u != before[1])) {
                        AsyncImage(
                            model = u,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize().drift(),
                        )
                    }
                }
            }
            androidx.compose.runtime.CompositionLocalProvider(LocalTrailerCover provides covered) {
                DelayedTrailer(trailer, trailerKey, Modifier.fillMaxSize(), imdbId = trailerKey?.toString(), onShowing = onTrailer)
            }
        }
    }
}

/** Mask stops: clear at [start], fully shown at [end], on the same smooth curve as [easedFade]. */
fun easedMask(start: Float, end: Float): Array<Pair<Float, Color>> =
    easedFade(start, end).map { (pos, c) -> pos to Color.Black.copy(alpha = 1f - c.alpha) }.toTypedArray()

@Composable
private fun HeroInfo(item: HeroItem?, detail: com.zapp.tv.addons.MetaDetail?, ratings: Pair<String, List<com.zapp.tv.data.RatingBadge>>? = null, style: HeroStyle = HeroStyle.Classic) {
    if (style != HeroStyle.Classic) {
        StyledHero(item, detail, ratings, style)
        return
    }
    // Fixed slots (label, title, facts, two lines of text, one line of cast), so moving between
    // titles only changes what's shown, never where it sits.
    // A fixed-size block sitting low in the header, just above the rows: same place for every title.
    Box(Modifier.fillMaxSize()) {
    Column(
        Modifier
            .align(Alignment.BottomStart)
            .padding(start = 64.dp, bottom = 20.dp)
            .width(380.dp),
    ) {
        AnimatedContent(
            targetState = item,
            transitionSpec = { (fadeIn(tween(150)) togetherWith fadeOut(tween(90))) using null },
            contentKey = { it?.meta?.id + "|" + it?.progress?.videoId },
            label = "hero",
        ) { h ->
            Column(Modifier.fillMaxWidth()) {
                if (h == null) return@Column
                val d = detail?.takeIf { it.preview.id == h.meta.id }
                val m = h.meta
                val logo = m.logo ?: d?.preview?.logo
                val description = m.description ?: d?.preview?.description
                Text(
                    (if (m.type == "series") "SERIES" else if (m.type == "movie") "FILM" else m.type.uppercase()) + "  ·  " + h.rowTitle.uppercase(),
                    color = ZappColors.Faint,
                    fontSize = TextSize.Tag,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.riseIn(0),
                )
                Spacer(Modifier.height(8.dp))
                Box(Modifier.height(56.dp).fillMaxWidth().riseIn(0), contentAlignment = Alignment.BottomStart) {
                    TitleLogo(m.id, logo, m.name, Modifier.height(56.dp).widthIn(max = 300.dp)) {
                        // One line, smaller for long titles, so it always sits neatly in its slot.
                        MovieTitle(
                            m.name,
                            when {
                                m.name.length > 30 -> 20.sp
                                m.name.length > 20 -> 24.sp
                                else -> 30.sp
                            },
                            maxLines = 1,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                val p = h.progress
                if (p != null) {
                    Row(Modifier.height(16.dp).riseIn(1), verticalAlignment = Alignment.CenterVertically) {
                        ProgressLine(
                            if (p.duration > 1) (p.position.toFloat() / p.duration).coerceIn(0f, 1f)
                            else ((p.percent ?: 0.0) / 100).toFloat().coerceIn(0f, 1f),
                            Modifier.width(110.dp),
                            track = Color(0x33FFFFFF),
                            fill = Color.White,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(listOfNotNull(p.episodeLabel, minutesLeft(p)).joinToString("  ·  "), color = ZappColors.Dim, fontSize = TextSize.Small, maxLines = 1)
                    }
                } else {
                    Row(Modifier.height(16.dp).riseIn(1), verticalAlignment = Alignment.CenterVertically) {
                        FactsLine(
                            m.releaseInfo ?: d?.preview?.releaseInfo,
                            m.imdbRating ?: d?.preview?.imdbRating ?: ratings?.takeIf { it.first == m.id }?.second?.firstOrNull { it.source == "IMDb" }?.value,
                            d?.runtime,
                            m.genres.ifEmpty { d?.preview?.genres ?: emptyList() },
                            size = 11.5.sp,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        // Home shows IMDb only; every other score is on the details page.
                    }
                }
                Spacer(Modifier.height(9.dp))
                Text(
                    description.orEmpty(),
                    color = ZappColors.Dim,
                    // Smaller synopsis lettering, so more of it fits in the same space.
                    fontSize = SynopsisSize,
                    lineHeight = SynopsisLine,
                    minLines = 4,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.riseIn(2),
                )
            }
        }
    }
    }
}

/** "FILM  ·  CONTINUE WATCHING": what it is and which row it's from. */
@Composable
private fun HeroLabel(h: HeroItem, center: Boolean) {
    val m = h.meta
    Text(
        (if (m.type == "series") "SERIES" else if (m.type == "movie") "FILM" else m.type.uppercase()) + "  ·  " + h.rowTitle.uppercase(),
        color = LookState.accent,
        fontSize = TextSize.Tag,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 2.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** The synopsis in every Home header: small lettering on close lines, so plenty of it fits. */
private val SynopsisSize = 11.sp
private val SynopsisLine = 14.sp

/** How far you are through it (Continue watching), or its year, length, genres and score. */
@Composable
private fun HeroMeta(h: HeroItem, d: com.zapp.tv.addons.MetaDetail?, ratings: Pair<String, List<com.zapp.tv.data.RatingBadge>>?, center: Boolean) {
    val m = h.meta
    val p = h.progress
    Row(
        Modifier.height(16.dp).fillMaxWidth().riseIn(1),
        horizontalArrangement = if (center) Arrangement.Center else Arrangement.Start,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (p != null) {
            ProgressLine(
                if (p.duration > 1) (p.position.toFloat() / p.duration).coerceIn(0f, 1f)
                else ((p.percent ?: 0.0) / 100).toFloat().coerceIn(0f, 1f),
                Modifier.width(110.dp),
                track = Color(0x33FFFFFF),
                fill = Color.White,
            )
            Spacer(Modifier.width(10.dp))
            Text(listOfNotNull(p.episodeLabel, minutesLeft(p)).joinToString("  ·  "), color = ZappColors.Dim, fontSize = TextSize.Small, maxLines = 1)
        } else {
            FactsLine(
                m.releaseInfo ?: d?.preview?.releaseInfo,
                m.imdbRating ?: d?.preview?.imdbRating ?: ratings?.takeIf { it.first == m.id }?.second?.firstOrNull { it.source == "IMDb" }?.value,
                d?.runtime,
                m.genres.ifEmpty { d?.preview?.genres ?: emptyList() },
                size = 11.5.sp,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

/**
 * The other headers: Letterbox (centred, under the cinema screen), Billboard (a big title on the
 * left), Poster stage (a large poster beside the details) and Minimal (just the title and facts).
 * Classic is [HeroInfo]'s own. Like it, the details change in place and sit in the same spot for every title.
 */
@Composable
private fun StyledHero(item: HeroItem?, detail: com.zapp.tv.addons.MetaDetail?, ratings: Pair<String, List<com.zapp.tv.data.RatingBadge>>?, style: HeroStyle) {
    Box(Modifier.fillMaxSize()) {
        if (style == HeroStyle.Letterbox) {
            // A little shade under the centred title, so it reads over the picture.
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to ZappColors.Bg.copy(alpha = 0.8f))))
        }
        AnimatedContent(
            targetState = item,
            transitionSpec = { (fadeIn(tween(150)) togetherWith fadeOut(tween(90))) using null },
            contentKey = { it?.meta?.id + "|" + it?.progress?.videoId },
            label = "hero-styled",
            modifier = Modifier
                .align(if (style == HeroStyle.Letterbox) Alignment.BottomCenter else Alignment.BottomStart)
                .padding(start = if (style == HeroStyle.Letterbox) 0.dp else 64.dp, bottom = 20.dp),
        ) { h ->
            if (h == null) return@AnimatedContent
            val m = h.meta
            val d = detail?.takeIf { it.preview.id == m.id }
            val logo = m.logo ?: d?.preview?.logo
            val description = m.description ?: d?.preview?.description
            when (style) {
                HeroStyle.Classic -> Unit
                HeroStyle.Letterbox -> Column(Modifier.width(560.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    HeroLabel(h, true)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.height(54.dp).fillMaxWidth().riseIn(0), contentAlignment = Alignment.BottomCenter) {
                        TitleLogo(m.id, logo, m.name, Modifier.height(54.dp).widthIn(max = 320.dp), alignment = Alignment.BottomCenter) {
                            MovieTitle(m.name, if (m.name.length > 30) 20.sp else if (m.name.length > 20) 24.sp else 30.sp, maxLines = 1, center = true)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.width(48.dp).height(1.dp).background(LookState.accent.copy(alpha = 0.85f)))
                    Spacer(Modifier.height(10.dp))
                    HeroMeta(h, d, ratings, true)
                }
                HeroStyle.Billboard -> Column(Modifier.width(460.dp)) {
                    HeroLabel(h, false)
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.height(76.dp).fillMaxWidth().riseIn(0), contentAlignment = Alignment.BottomStart) {
                        TitleLogo(m.id, logo, m.name, Modifier.height(76.dp).widthIn(max = 360.dp)) {
                            MovieTitle(m.name, if (m.name.length > 30) 26.sp else if (m.name.length > 20) 32.sp else 42.sp, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    HeroMeta(h, d, ratings, false)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        description.orEmpty(),
                        color = ZappColors.Dim,
                        fontSize = SynopsisSize,
                        lineHeight = SynopsisLine,
                        // Five small lines: the room the old "OK Details" hint took goes to the synopsis.
                        minLines = 5,
                        maxLines = 5,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.width(420.dp).riseIn(2),
                    )
                }
                HeroStyle.PosterStage -> Row(verticalAlignment = Alignment.Bottom) {
                    Box(
                        Modifier
                            .width(104.dp)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(ZappColors.Panel)
                            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(8.dp)),
                    ) {
                        PosterArt(m.id, m.posterShape, m.poster, m.name)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.width(300.dp)) {
                        HeroLabel(h, false)
                        Spacer(Modifier.height(8.dp))
                        Box(Modifier.height(46.dp).fillMaxWidth().riseIn(0), contentAlignment = Alignment.BottomStart) {
                            TitleLogo(m.id, logo, m.name, Modifier.height(46.dp).widthIn(max = 260.dp)) {
                                MovieTitle(m.name, if (m.name.length > 30) 18.sp else if (m.name.length > 20) 22.sp else 27.sp, maxLines = 1)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        HeroMeta(h, d, ratings, false)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            description.orEmpty(),
                            color = ZappColors.Dim,
                            fontSize = SynopsisSize,
                            lineHeight = SynopsisLine,
                            minLines = 4,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.riseIn(2),
                        )
                    }
                }
                HeroStyle.Minimal -> Column(Modifier.width(520.dp)) {
                    Box(Modifier.height(34.dp).fillMaxWidth().riseIn(0), contentAlignment = Alignment.BottomStart) {
                        TitleLogo(m.id, logo, m.name, Modifier.height(34.dp).widthIn(max = 220.dp)) {
                            MovieTitle(m.name, 22.sp, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    HeroMeta(h, d, ratings, false)
                }
            }
        }
    }
}

/**
 * Hold OK on a title: library, watched, (Continue watching) remove, and the row's own settings,
 * which open in place. [row] null: no row settings (Library, Search and so on).
 */
@Composable
fun RowOptionsDialog(
    mvm: MediaViewModel,
    meta: MetaPreview?,
    row: HomeRowSetting?,
    progress: WatchProgress?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onChange: ((HomeRowSetting) -> HomeRowSetting) -> Unit,
    onMove: (Int) -> Unit,
    onRemoveTitle: (WatchProgress) -> Unit,
    onClose: () -> Unit,
    canHide: Boolean = true,
    /** A card was marked watched (a Continue watching card leaves the row; others pass null): focus goes back to the page. */
    onMarkedWatched: (WatchProgress?) -> Unit = {},
    /** Hold Move up or Move down: straight to the top (true) or the bottom. */
    onMoveEnd: ((Boolean) -> Unit)? = null,
    /** An Up next card: Remove from Up next. */
    onRemoveUpNext: (() -> Unit)? = null,
) {
    val first = remember { FocusRequester() }
    var rowOpen by remember { mutableStateOf(meta == null) }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    val inLibrary by (meta?.let { mvm.inLibrary(it.id) } ?: kotlinx.coroutines.flow.flowOf(false)).collectAsState(false)
    val watched = meta?.id in WatchedMarks.ids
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
                Text(meta?.name ?: row?.title.orEmpty(), fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val sub = listOfNotNull(progress?.episodeLabel?.substringBefore(","), row?.title?.takeIf { meta != null }).joinToString("  ·  ")
                if (sub.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(sub, color = ZappColors.Faint, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(8.dp))
            if (meta != null) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Rate", color = ZappColors.Dim, fontSize = TextSize.Body, modifier = Modifier.width(54.dp))
                    RatingButtons(mvm.ratingOf(meta.id), size = 38.dp) { r -> mvm.rate(meta, r) }
                }
                Spacer(Modifier.height(4.dp))
            }
            var firstUsed = false
            fun firstOnce(): FocusRequester? = if (!firstUsed) { firstUsed = true; first } else null
            if (meta != null) {
                MenuItem(if (inLibrary) "✓" else "+", if (inLibrary) "Remove from library" else "Add to library", firstOnce()) {
                    mvm.toggleLibrary(meta, inLibrary)
                    onClose()
                }
                val episode = progress?.takeIf { it.type == "series" }
                if (episode != null) {
                    MenuItem("◉", "Mark ${episode.episodeLabel?.substringBefore(",") ?: "episode"} as watched", firstOnce()) {
                        mvm.markContinueWatched(episode)
                        onMarkedWatched(episode)
                        onClose()
                    }
                } else {
                    MenuItem(if (watched) "○" else "◉", if (watched) "Mark as unwatched" else "Mark as watched", firstOnce()) {
                        if (progress != null) {
                            mvm.markContinueWatched(progress)
                            onMarkedWatched(progress)
                        } else {
                            mvm.setWatched(meta, !watched)
                            onMarkedWatched(null)
                        }
                        onClose()
                    }
                }
                if (progress != null) {
                    MenuItem("✕", "Remove from Continue watching", firstOnce()) { onRemoveTitle(progress) }
                }
                if (onRemoveUpNext != null) {
                    MenuItem("✕", "Remove from Up next", firstOnce()) { onRemoveUpNext() }
                }
            }
            if (row != null) {
                MenuItem("☰", "Row settings", firstOnce(), trailing = if (rowOpen) "▴" else "▾") { rowOpen = !rowOpen }
                androidx.compose.animation.AnimatedVisibility(
                    visible = rowOpen,
                    enter = androidx.compose.animation.expandVertically() + fadeIn(),
                    exit = androidx.compose.animation.shrinkVertically() + fadeOut(),
                ) {
                    Column(
                        Modifier.padding(start = 10.dp, end = 10.dp, top = 6.dp, bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        OptionLine("Card size") {
                            Box(Modifier.focusGroup()) {
                                Segmented(
                                    listOf("0" to "Small", "1" to "Medium", "2" to "Large"),
                                    row.size.toString(),
                                ) { v -> onChange { it.copy(size = v.toInt()) } }
                            }
                        }
                        if (row.id != CONTINUE_ROW && row.id != NEW_EPISODES_ROW) {
                            OptionLine("Cards") {
                                Segmented(
                                    listOf("poster" to "Posters", "landscape" to "Landscape"),
                                    if (row.landscape) "landscape" else "poster",
                                ) { v -> onChange { it.copy(landscape = v == "landscape") } }
                            }
                            OptionLine("Ranked") {
                                Segmented(
                                    listOf("off" to "Off", "on" to "Top 10"),
                                    if (row.top10 == true) "on" else "off",
                                ) { v -> onChange { it.copy(top10 = v == "on") } }
                            }
                        }
                        var renaming by remember { mutableStateOf(false) }
                        if (renaming) RenameRowDialog(row, onRename = { n -> onChange { it.copy(name = n) } }) { renaming = false }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ZButton("Rename", { renaming = true })
                            var ends by remember { mutableStateOf(false) }
                            if (canMoveUp) ZButton("Move up", { onMove(-1) }, onLongClick = onMoveEnd?.let { { ends = true } })
                            if (canMoveDown) ZButton("Move down", { onMove(1) }, onLongClick = onMoveEnd?.let { { ends = true } })
                            if (ends && onMoveEnd != null) MoveEndsDialog(row?.label.orEmpty(), { onMoveEnd(true) }, { onMoveEnd(false) }) { ends = false }
                            if (canHide) ZButton("Hide row", {
                                onChange { it.copy(on = false) }
                                onClose()
                            }, style = ButtonStyle.Quiet)
                        }
                        if (canHide) {
                            Text("Hidden rows can be switched back on in Settings, Home.", color = ZappColors.Faint, fontSize = TextSize.Small)
                        }
                    }
                }
            }
        }
    }
}

/** The long-press menu for a title outside Home's rows (Library, Search, details pages). */
@Composable
fun TitleMenu(mvm: MediaViewModel, meta: MetaPreview, onClose: () -> Unit) =
    RowOptionsDialog(mvm, meta, null, null, false, false, {}, {}, {}, onClose, canHide = false)

/** One line of a long-press menu: a small symbol, the action, and optionally something on the right. */
@Composable
fun MenuItem(symbol: String, label: String, requester: FocusRequester?, trailing: String? = null, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = requester,
        shape = RoundedCornerShape(12.dp),
        focusScale = 1f,
    ) { focused ->
        Row(Modifier.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(30.dp), contentAlignment = Alignment.CenterStart) {
                SymbolIcon(symbol, if (focused) ZappColors.OnFocus else ZappColors.Dim, 18.dp, TextSize.Body)
            }
            Text(label, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, color = if (focused) ZappColors.OnFocus else ZappColors.Text, modifier = Modifier.weight(1f))
            trailing?.let {
                // A lone arrow on the right (open or closed) is drawn too; anything else stays as words.
                if (it == "▾" || it == "▴") ActIcon(if (it == "▾") Act.ChevronDown else Act.ChevronUp, if (focused) ZappColors.OnFocusDim else ZappColors.Faint, 16.dp)
                else Text(it, fontSize = TextSize.Small, color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint)
            }
        }
    }
}

/** Long press on something you can reorder: straight to the top or the bottom of its list. */
@Composable
fun MoveEndsDialog(title: String, onTop: (() -> Unit)?, onBottom: (() -> Unit)?, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus().width(380.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            Spacer(Modifier.height(6.dp))
            MenuItem("⤒", "Move to top", first) { onTop?.invoke(); onClose() }
            MenuItem("⤓", "Move to bottom", null) { onBottom?.invoke(); onClose() }
        }
    }
}

@Composable
private fun OptionLine(label: String, content: @Composable () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = ZappColors.Dim, fontSize = TextSize.Body, modifier = Modifier.width(96.dp))
        content()
    }
}

/**
 * A soft picture behind a whole screen (Live TV, the guide): top right, faded out towards the
 * left and bottom, dimmed so text stays easy to read. It also tints the app's glow.
 */
@Composable
fun SoftBackdrop(url: String?, strength: Float = 0.55f) {
    val art = rememberArtColor(url)
    LaunchedEffect(art) { ArtTint.color = art }
    DisposableEffect(Unit) { onDispose { ArtTint.color = null } }
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.75f)
                .fillMaxHeight(0.85f)
                .clipToBounds()
                .graphicsLayer {
                    compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen
                    alpha = strength
                }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.horizontalGradient(*easedMask(start = 0f, end = 0.7f)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    drawRect(Brush.verticalGradient(*easedMask(start = 1f, end = 0.45f)), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                },
        ) {
            Crossfade(targetState = url, animationSpec = tween(700), label = "softBackdrop", modifier = Modifier.fillMaxSize()) { u ->
                if (u != null) {
                    AsyncImage(
                        model = u,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        alignment = Alignment.TopCenter,
                        modifier = Modifier.fillMaxSize().drift(),
                    )
                }
            }
        }
    }
}


/** Rename a Home row: type a new name (OK opens the keyboard), or go back to its own name. */
@Composable
fun RenameRowDialog(row: HomeRowSetting, onRename: (String?) -> Unit, onClose: () -> Unit) {
    var text by remember(row.id) { mutableStateOf(row.label) }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        field.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.wrapFocus()
                .width(440.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Rename row", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            Text("Its own name: ${row.title}", color = ZappColors.Faint, fontSize = TextSize.Small)
            TvTextField("Name", text, { text = it }, focusRequester = field, last = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZButton("Save", {
                    onRename(text.trim().takeIf { it.isNotBlank() && it != row.title })
                    onClose()
                }, style = ButtonStyle.Primary)
                if (row.name != null) ZButton("Use its own name", {
                    onRename(null)
                    onClose()
                })
                ZButton("Cancel", onClose, style = ButtonStyle.Quiet)
            }
        }
    }
}


/** The trailer's glide to the middle: eases in gently and settles slowly. */
val TrailerGlide = androidx.compose.animation.core.CubicBezierEasing(0.45f, 0f, 0.15f, 1f)
