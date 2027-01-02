package com.zapp.tv.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zapp.tv.addons.MetaDetail
import com.zapp.tv.addons.MetaPreview
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign

/**
 * Set (to the view model) while Home is drawn in the Showcase look: its rows then open the card
 * you're on into a wide one with the trailer, and show the title's facts and synopsis underneath.
 * Everywhere else it's null, and rows are the classic ones.
 */
internal val LocalShowcase = compositionLocalOf<MediaViewModel?> { null }

/** Room kept under a row, once it has the remote, for the title's facts and synopsis. */
private val InfoHeight = 104.dp

/** Showcase posters are bigger than the classic ones; the card that opens is 16:9 at the same height. */
internal fun showcasePosterWidth(size: Int): Dp = when (size) {
    0 -> 136.dp
    2 -> 184.dp
    else -> 160.dp
}

/**
 * What a row adds to its cards, by title id: a progress bar (0 to 1), the line shown first under
 * the row ("S1 E6 · Lottery Tickets") with a second beside it ("6m left"), a tag on the card
 * ("New"), and whether the cards are numbered (Top 10).
 */
internal class ShowcaseExtras(
    val progress: Map<String, Float> = emptyMap(),
    val caption: Map<String, String> = emptyMap(),
    val note: Map<String, String> = emptyMap(),
    val tags: Map<String, String> = emptyMap(),
    val ranked: Boolean = false,
)

/**
 * Glides the list so that item [index] sits [pivotPx] from the start of its viewport. It looks at
 * where the item really is on every frame, so it stays right while cards above or before it open
 * and close (their sizes change as focus moves).
 */
internal suspend fun LazyListState.chaseItem(index: Int, pivotPx: Float, fast: Boolean = false) {
    if (layoutInfo.visibleItemsInfo.none { it.index == index }) scrollToItem(index)
    val tau = if (fast) 26f else 50f
    // (One scroll from start to finish, not one for each frame.)
    scroll {
        var began = 0L
        var last = 0L
        var calm = 0
        var stuck = 0
        var done = false
        var frames = 0
        while (!done && frames++ < 80) androidx.compose.runtime.withFrameNanos { now ->
            // (Moved within the frame itself: afterwards would be the next one, a step behind the cards.)
            val dt = if (last == 0L) 16f else ((now - last) / 1_000_000f).coerceIn(1f, 50f)
            last = now
            if (began == 0L) began = now
            val delta = away(index, pivotPx)
            if (delta == null) {
                done = true
            } else if (abs(delta) < 1f) {
                calm++
                // Not done until the cards have finished opening and closing.
                if (calm >= 3 && now - began > 260_000_000L) done = true
            } else {
                calm = 0
                val step = delta * (1f - exp(-dt / tau))
                // (At the end of the row it can't go any further.)
                if (abs(scrollBy(if (abs(step) < 1f) sign(delta) else step)) < 0.5f) stuck++ else stuck = 0
                if (stuck >= 4 && now - began > 300_000_000L) done = true
            }
        }
    }
}

/** How far item [index] is from [pivotPx]; null when it isn't on screen. */
internal fun LazyListState.away(index: Int, pivotPx: Float): Float? =
    layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.let { it.offset - kotlin.math.round(pivotPx) }

/**
 * A row for Home in the Showcase look: the card the remote is on opens up wide (backdrop, logo and,
 * after the usual wait, its trailer) and sits first in the row, with the title's facts and synopsis
 * under it. The cards beside it stay posters.
 */
@Composable
internal fun ShowcaseRow(
    mvm: MediaViewModel,
    title: String,
    subtitle: String?,
    items: List<MetaPreview>,
    posterWidth: Dp,
    gap: Dp,
    pendingId: String?,
    onPendingDone: () -> Unit,
    onFocusItem: (MetaPreview) -> Unit,
    onOpen: (MetaPreview) -> Unit,
    onLongPress: ((MetaPreview) -> Unit)?,
    onNearEnd: () -> Unit = {},
    onSeeAll: (() -> Unit)? = null,
    badges: Map<String, String> = emptyMap(),
    extras: ShowcaseExtras = ShowcaseExtras(),
    /** Spotlight rows: a panel on the left (title, blurb, Explore all) with the cards beside it. */
    panel: (@Composable () -> Unit)? = null,
    panelWidth: Dp = 0.dp,
    /** Ahead of the title in the row's header (a Top 10 row's service logo). */
    lead: (@Composable () -> Unit)? = null,
) {
    val memory = rememberFocusMemory()
    val rowStart = rememberRowStart()
    val listState = rememberLazyListState()
    var rowFocused by remember { mutableStateOf(false) }
    var focusedId by remember { mutableStateOf<String?>(null) }
    val focusedMeta = items.firstOrNull { it.id == focusedId }
    // The title's details (trailer, synopsis) are fetched once the remote has rested on it a moment.
    val detail by produceState<MetaDetail?>(null, focusedId, rowFocused) {
        value = null
        val m = focusedMeta
        // (A collection card has no add-on page: nothing to fetch.)
        if (!rowFocused || m == null || m.type == "collection") return@produceState
        delay(450)
        value = runCatching { mvm.meta(m.type, m.id) }.getOrNull()
    }
    // The card you're on is always the first one showing.
    val focusedIndex = items.indexOfFirst { it.id == focusedId }
    LaunchedEffect(focusedIndex, rowFocused) {
        if (rowFocused && focusedIndex >= 0) listState.chaseItem(focusedIndex, 0f, Motion.held)
    }
    val expandedWidth = posterWidth * 1.5f * (16f / 9f)
    val cardHeight = posterWidth * 1.5f
    Column(Modifier.onFocusChanged { rowFocused = it.hasFocus }) {
        if (panel == null) RowHeader(title, subtitle, lead)
        // The row moves itself (above); the list's own follow-the-focus is off.
        NoAutoScroll {
            Row {
                if (panel != null) {
                    Box(Modifier.padding(start = RowInset).width(panelWidth).height(cardHeight)) { panel() }
                }
                TvRow(
                    state = listState,
                    left = { items.indexOfFirst { it.id == focusedId }.takeIf { it >= 0 }?.let { listState.away(it, 0f) } },
                    modifier = Modifier
                        .weight(1f)
                        .then(if (panel != null) Modifier else Modifier.fadeLeftOf(RowInset))
                        .backToStart(rowStart, listState)
                        .restoreFocus(memory),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                    // Room after the last card, so even it can slide to the front.
                    contentPadding = PaddingValues(start = if (panel != null) 8.dp else RowInset, end = 800.dp),
                ) {
                    if (items.isEmpty()) {
                        items(8) {
                            Box(
                                Modifier
                                    .width(posterWidth)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(shimmerBrush()),
                            )
                        }
                    }
                    itemsIndexed(items, key = { _, m -> m.id }) { index, meta ->
                        val requester = if (index == 0) rowStart.first else remember { FocusRequester() }
                        // Always the same effect (never added or removed around the card, which can rebuild it as it takes focus).
                        val wantsFocus = pendingId == meta.id || (pendingId == "" && index == 0)
                        LaunchedEffect(wantsFocus) {
                            if (wantsFocus) {
                                requester.tryRequest()
                                onPendingDone()
                            }
                        }
                        val card: @Composable () -> Unit = {
                            ShowcaseCard(
                                meta = meta,
                                detail = detail?.takeIf { it.preview.id == meta.id },
                                posterWidth = posterWidth,
                                expandedWidth = expandedWidth,
                                cardHeight = cardHeight,
                                badge = badges[meta.id],
                                progress = extras.progress[meta.id],
                                tag = extras.tags[meta.id],
                                rank = if (extras.ranked) index + 1 else null,
                                modifier = Modifier
                                    .rememberFocus(memory, meta.id)
                                    .focusRequesterSafe(requester),
                                onFocus = {
                                    rowStart.index = index
                                    focusedId = meta.id
                                    onFocusItem(meta)
                                    if (index >= items.size - 8) onNearEnd()
                                },
                                onClick = { onOpen(meta) },
                                onLongClick = onLongPress?.let { f -> { f(meta) } },
                            )
                        }
                        card()
                    }
                    if (onSeeAll != null) {
                        item(key = "seeAll") { SeeAllCard(posterWidth, false, onSeeAll) }
                    }
                }
            }
        }
        // The facts and synopsis of the title you're on. Only the row with the remote opens this room.
        val infoHeight = animateDpAsState(if (rowFocused) InfoHeight else 0.dp, tween(if (FocusStyle.lite) 0 else 180), label = "info")
        Box(
            Modifier
                .fillMaxWidth()
                .movingHeight { infoHeight.value }
                .clipToBounds()
                .padding(start = RowInset, end = 150.dp),
        ) {
            if (rowFocused && focusedMeta != null) {
                val rank = if (extras.ranked) items.indexOfFirst { it.id == focusedMeta.id } + 1 else 0
                ShowcaseInfo(
                    meta = focusedMeta,
                    detail = detail?.takeIf { it.preview.id == focusedMeta.id },
                    caption = extras.caption[focusedMeta.id],
                    note = extras.note[focusedMeta.id],
                    rankTag = if (rank > 0) "No. $rank in ${title.removePrefix("Top 10").trim().removePrefix("in ").trim().ifBlank { title }}" else null,
                )
            }
        }
    }
}

@Composable
private fun ShowcaseInfo(meta: MetaPreview, detail: MetaDetail?, caption: String?, note: String?, rankTag: String?) {
    val p = detail?.preview ?: meta
    Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (rankTag != null) {
                Text(
                    rankTag,
                    fontSize = TextSize.Small,
                    fontWeight = FontWeight.Bold,
                    color = ZappColors.wordsOn(ZappColors.AccentFrom),
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(ZappColors.AccentFrom.copy(alpha = 0.9f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
                Spacer(Modifier.width(12.dp))
            }
            if (caption != null) {
                Text(caption, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, color = ZappColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (note != null) {
                    Text("   ·   $note", fontSize = TextSize.Body, color = ZappColors.Dim, maxLines = 1)
                }
            } else {
                FactsLine(
                    year = p.releaseInfo ?: meta.releaseInfo,
                    rating = p.imdbRating ?: meta.imdbRating,
                    runtime = detail?.runtime,
                    genres = p.genres.ifEmpty { meta.genres },
                    size = TextSize.Body,
                    modifier = Modifier.weight(1f, fill = false),
                )
            }
        }
        val story = p.description ?: meta.description
        if (!story.isNullOrBlank()) {
            Text(
                story,
                color = ZappColors.Dim,
                fontSize = TextSize.Body,
                lineHeight = 19.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp).widthIn(max = 700.dp),
            )
        }
    }
}

/**
 * One card of a Showcase row. At rest a poster; with the remote on it, it widens to a 16:9 card
 * (the trailer never has to be cropped) with the backdrop and the title's logo, and after the usual
 * wait the trailer plays inside it.
 */
@Composable
private fun ShowcaseCard(
    meta: MetaPreview,
    detail: MetaDetail?,
    posterWidth: Dp,
    expandedWidth: Dp,
    cardHeight: Dp,
    badge: String?,
    progress: Float?,
    tag: String?,
    rank: Int?,
    modifier: Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
) {
    var focused by remember { mutableStateOf(false) }
    val opening = animateFloatAsState(if (focused) 1f else 0f, tween(if (FocusStyle.lite) 0 else 260, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "open")
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .movingWidth { posterWidth + (expandedWidth - posterWidth) * opening.value }
            .height(cardHeight),
        onFocusChange = { f ->
            focused = f
            if (f) onFocus()
        },
        shape = RoundedCornerShape(10.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
        focusColor = ZappColors.Glass,
        ring = true,
        opensTo = expandedWidth,
    ) { _ ->
        val isOpen by remember { androidx.compose.runtime.derivedStateOf { opening.value > 0.01f } }
        // The poster, giving way to the wide card as it opens.
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - opening.value }) {
            PosterArt(meta.id, meta.posterShape, meta.poster, meta.name)
        }
        if (isOpen) {
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = opening.value }) {
                Artwork(meta.background ?: detail?.preview?.background ?: meta.poster, meta.name)
                // Plays inside the card, once it has opened and the wait is over (never cropped: the card is 16:9).
                if (focused) {
                    DelayedTrailer(
                        youtubeId = detail?.trailerYoutube,
                        key = meta.id,
                        modifier = Modifier.fillMaxSize(),
                        imdbId = meta.id.takeIf { it.startsWith("tt") },
                    )
                }
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xD9000000))))
                Box(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 18.dp, top = 18.dp, bottom = if (progress != null) 22.dp else 18.dp)) {
                    TitleLogo(
                        id = meta.id,
                        logo = meta.logo ?: detail?.preview?.logo,
                        name = meta.name,
                        modifier = Modifier.heightIn(max = 58.dp).widthIn(max = expandedWidth * 0.5f),
                    ) {
                        Text(
                            meta.name,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            color = Color.White,
                            modifier = Modifier.widthIn(max = expandedWidth * 0.6f),
                        )
                    }
                }
            }
        }
        CardMarks(meta.id)
        if (rank != null) RankNumber(rank, Modifier.align(Alignment.TopStart))
        tag?.let { t ->
            Text(
                t,
                fontSize = TextSize.Tag,
                fontWeight = FontWeight.Bold,
                color = ZappColors.wordsOn(ZappColors.AccentFrom),
                maxLines = 1,
                modifier = Modifier
                    .align(if (rank != null) Alignment.TopEnd else Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(ZappColors.AccentFrom.copy(alpha = 0.92f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        if (progress != null && progress > 0f) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66FFFFFF))) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(ZappColors.Bar1))
            }
        }
        badge?.let { b ->
            Text(
                b,
                fontSize = TextSize.Small,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0x99000000), androidx.compose.ui.geometry.Offset(0f, 1f), 4f)),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 12.dp),
            )
        }
    }
}
