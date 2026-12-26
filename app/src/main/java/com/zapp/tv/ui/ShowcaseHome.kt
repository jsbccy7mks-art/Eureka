package com.zapp.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zapp.tv.addons.MetaDetail
import com.zapp.tv.addons.MetaPreview
import kotlinx.coroutines.delay

/** Home's header, as far as focus and scrolling go: it counts as a row with this id. */
internal const val HERO_ROW = "showcase-hero"

private val HeroHeight = 320.dp

/** Where a row sits in the page once the remote is on it: just under the top bar. */
private val RowsPivot = 10.dp

/**
 * Home in the Showcase look: a wide rounded header with the day's featured title (Play and More
 * info), then the rows underneath, peeking in at the bottom. Rows scroll under the remote on their
 * own (see [chaseItem]): the page glides so the row you're on sits just under the bar.
 *
 * [focusRow] says which row has the remote ([HERO_ROW] for the header), [rowKeys] the ids of the
 * rows in order, and [rows] adds them.
 */
@Composable
internal fun ShowcaseLayout(
    mvm: MediaViewModel,
    featured: MetaPreview?,
    heroFocus: FocusRequester,
    focusRow: () -> String?,
    rowKeys: List<String>,
    /** Bumped by Back from further down: scroll to the top and put the remote on the header. */
    topTick: Int,
    onHeroFocus: (MetaPreview) -> Unit,
    onOpen: (MetaPreview) -> Unit,
    header: (@Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)?,
    rows: LazyListScope.() -> Unit,
) {
    val listState = rememberLazyListState()
    val pivot = with(LocalDensity.current) { RowsPivot.toPx() }
    val key by remember { derivedStateOf { focusRow() } }
    LaunchedEffect(key) {
        val k = key ?: return@LaunchedEffect
        val index = if (k == HERO_ROW) 0 else rowKeys.indexOf(k) + 1
        if (index <= 0 && k != HERO_ROW) return@LaunchedEffect
        listState.chaseItem(index, if (index == 0) 0f else pivot, Motion.held)
    }
    LaunchedEffect(topTick) {
        if (topTick > 0) {
            listState.scrollToItem(0)
            delay(80)
            heroFocus.tryRequest()
        }
    }
    CompositionLocalProvider(LocalShowcase provides mvm) {
        // The page moves itself; the list's own follow-the-focus is off.
        NoAutoScroll {
            TvColumn(
                state = listState,
                left = {
                    val k = focusRow()
                    val i = if (k == HERO_ROW) 0 else rowKeys.indexOf(k) + 1
                    if (k == null || (i <= 0 && k != HERO_ROW)) null else listState.away(i, if (i == 0) 0f else pivot)
                },
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 420.dp),
            ) {
                if (header != null) {
                    item(key = "header") { Box(Modifier.fillMaxWidth().height(360.dp)) { header() } }
                } else {
                    item(key = HERO_ROW) { ShowcaseHero(mvm, featured, heroFocus, onHeroFocus, onOpen) }
                }
                rows()
            }
        }
    }
}

/** The wide rounded header: the featured title's picture, logo, facts and synopsis, with Play and More info. */
@Composable
private fun ShowcaseHero(
    mvm: MediaViewModel,
    meta: MetaPreview?,
    heroFocus: FocusRequester,
    onHeroFocus: (MetaPreview) -> Unit,
    onOpen: (MetaPreview) -> Unit,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = RowInset, end = RowInset, bottom = 22.dp)
            .height(HeroHeight)
            .clip(RoundedCornerShape(18.dp)),
    ) {
        if (meta == null) {
            Box(Modifier.fillMaxSize().background(shimmerBrush()))
            return@Box
        }
        val detail by produceState<MetaDetail?>(null, meta.id) {
            value = runCatching { mvm.meta(meta.type, meta.id) }.getOrNull()
        }
        val d = detail?.takeIf { it.preview.id == meta.id }
        val p = d?.preview ?: meta
        Artwork(p.background ?: meta.background ?: meta.poster, meta.name)
        // Darker where the words are (left and bottom), so they read over any picture.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to ZappColors.Bg.copy(alpha = 0.95f), 0.5f to ZappColors.Bg.copy(alpha = 0.5f), 0.85f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to ZappColors.Bg.copy(alpha = 0.6f))))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 36.dp, bottom = 30.dp, end = 36.dp)
                .widthIn(max = 540.dp),
        ) {
            TitleLogo(
                id = meta.id,
                logo = p.logo ?: meta.logo,
                name = meta.name,
                modifier = Modifier.heightIn(max = 92.dp).widthIn(max = 380.dp),
            ) {
                MovieTitle(meta.name, TextSize.Hero, maxLines = 2)
            }
            Spacer(Modifier.height(10.dp))
            FactsLine(
                year = p.releaseInfo ?: meta.releaseInfo,
                rating = p.imdbRating ?: meta.imdbRating,
                runtime = d?.runtime,
                genres = p.genres.ifEmpty { meta.genres },
                size = TextSize.Body,
            )
            val story = p.description ?: meta.description
            if (!story.isNullOrBlank()) {
                Text(
                    story,
                    color = ZappColors.Text.copy(alpha = 0.85f),
                    fontSize = TextSize.Heading,
                    lineHeight = 21.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
            // Either button: the header has the remote (and it counts as the top of Home).
            Row(Modifier.onFocusChanged { if (it.hasFocus) onHeroFocus(meta) }) {
                HeroButton("Play", heroFocus) { onOpen(meta) }
                Spacer(Modifier.width(10.dp))
                HeroButton("More info", null) { onOpen(meta) }
            }
        }
    }
}

/** A header button: dim glass at rest, solid white under the remote. */
@Composable
private fun HeroButton(label: String, requester: FocusRequester?, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        focusRequester = requester,
        shape = RoundedCornerShape(50),
        focusScale = 1.05f,
        restColor = Color(0x47FFFFFF),
        focusColor = Color.White,
    ) { focused ->
        Box(Modifier.height(42.dp).padding(horizontal = 28.dp), contentAlignment = Alignment.Center) {
            Text(
                label,
                fontSize = TextSize.Title,
                fontWeight = FontWeight.SemiBold,
                color = if (focused) ZappColors.OnFocus else Color.White,
                maxLines = 1,
            )
        }
    }
}


/** Home's row of mood tiles, as far as focus and scrolling go: it counts as a row with this id. */
internal const val MOODS_ROW = "showcase-moods"

/**
 * The left of a spotlight row: its title and a line about it, with an Explore all button (the
 * cards of the row sit beside it).
 */
@Composable
internal fun SpotlightPanel(title: String, blurb: String, onFocus: () -> Unit, onExplore: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(end = 20.dp), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
        Text(
            title,
            fontSize = TextSize.Hero,
            fontWeight = FontWeight.Bold,
            color = ZappColors.Text,
            lineHeight = 34.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            blurb,
            fontSize = TextSize.Body,
            lineHeight = 19.sp,
            color = ZappColors.Dim,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp, bottom = 18.dp),
        )
        FocusSurface(
            onClick = onExplore,
            onFocusChange = { if (it) onFocus() },
            shape = RoundedCornerShape(50),
            focusScale = 1.04f,
            restColor = Color(0x47FFFFFF),
            focusColor = Color.White,
        ) { focused ->
            Box(Modifier.height(38.dp).padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Explore all",
                    fontSize = TextSize.Heading,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) ZappColors.OnFocus else Color.White,
                    maxLines = 1,
                )
            }
        }
    }
}

/** A row of flat dark tiles, one per mood; OK opens everything that fits it. */
@Composable
internal fun MoodTiles(
    moods: List<Pair<String, String>>,
    pendingId: String?,
    onPendingDone: () -> Unit,
    onFocusTile: (String) -> Unit,
    onPick: (String, String) -> Unit,
) {
    val memory = rememberFocusMemory()
    Column {
        RowHeader("Browse by mood")
        // Slides only as far as needed (the page's own scrolling is off here).
        MinimalScrolling {
            TvRow(
                modifier = Modifier.restoreFocus(memory),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(start = RowInset, end = RowInset),
            ) {
                itemsIndexed(moods, key = { _, m -> m.first }) { index, (id, label) ->
                    val requester = remember { FocusRequester() }
                    val wantsFocus = pendingId == id || (pendingId == "" && index == 0)
                    LaunchedEffect(wantsFocus) {
                        if (wantsFocus) {
                            requester.tryRequest()
                            onPendingDone()
                        }
                    }
                    FocusSurface(
                        onClick = { onPick(id, label) },
                        modifier = Modifier
                            .width(196.dp)
                            .height(92.dp)
                            .rememberFocus(memory, id)
                            .focusRequesterSafe(requester),
                        onFocusChange = { if (it) onFocusTile(id) },
                        shape = RoundedCornerShape(10.dp),
                        focusScale = 1f,
                        restColor = Color(0xFF17171A),
                        focusColor = Color(0xFF17171A),
                        ring = true,
                        ringCorner = 10.dp,
                    ) { _ ->
                        Text(
                            label.uppercase(),
                            fontSize = TextSize.Heading,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.6.sp,
                            color = ZappColors.Text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp),
                        )
                    }
                }
            }
        }
    }
}
