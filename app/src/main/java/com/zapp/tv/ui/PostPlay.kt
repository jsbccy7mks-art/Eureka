package com.zapp.tv.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zapp.tv.addons.MetaPreview

/**
 * What to watch next, full screen, while the credits carry on in a small window: what you've just watched is on the right
 * (the credits, and how it was), what's next on the left, laid out like the details page, and the other suggestions in a
 * row along the bottom. Going along the row changes the page above it.
 */
@Composable
fun PostPlayPage(
    mvm: MediaViewModel,
    suggestions: List<MediaViewModel.Suggestion>,
    finished: MetaPreview? = null,
    /** Not rated yet: the remote starts on "How was it?" (thumbs up), then moves on to Play. */
    rateFirst: Boolean = false,
    /** The credits are over: the small window has gone, and this page is all there is. */
    over: Boolean = false,
    playFocus: FocusRequester = remember { FocusRequester() },
    /** The small window's, and the thumbs up's, so that the remote's way between them is laid down. */
    miniFocus: FocusRequester = remember { FocusRequester() },
    rateFocus: FocusRequester = remember { FocusRequester() },
    onPlay: (MetaPreview) -> Unit,
    onDetails: (MetaPreview) -> Unit,
) {
    // The title the page shows, and the card the remote is on (the page follows once you rest on one).
    var index by remember(suggestions) { mutableIntStateOf(0) }
    var picked by remember(suggestions) { mutableIntStateOf(0) }
    LaunchedEffect(picked) {
        if (picked == index) return@LaunchedEffect
        kotlinx.coroutines.delay(180)
        while (Motion.held) kotlinx.coroutines.delay(60)
        index = picked
    }
    val s = suggestions.getOrNull(index) ?: return
    val cards = remember(suggestions) { suggestions.map { FocusRequester() } }
    var inside by remember { mutableStateOf(false) }
    LaunchedEffect(suggestions, rateFirst) {
        kotlinx.coroutines.delay(200)
        // Asked again if the page wasn't ready for it.
        repeat(5) {
            if (rateFirst && finished != null) rateFocus.tryRequest() else playFocus.tryRequest()
            kotlinx.coroutines.delay(80)
            if (inside) return@LaunchedEffect
        }
    }
    // The small window took the remote with it as it went.
    LaunchedEffect(over) {
        if (!over) return@LaunchedEffect
        repeat(4) {
            kotlinx.coroutines.delay(90)
            if (!inside) playFocus.tryRequest()
        }
    }
    // Rated: a moment to see it lit, then on to Play.
    var rated by remember { mutableIntStateOf(0) }
    LaunchedEffect(rated) {
        if (rated == 0) return@LaunchedEffect
        kotlinx.coroutines.delay(450)
        playFocus.tryRequest()
    }
    // Get it ready to play while you look (films).
    LaunchedEffect(s.meta.id) {
        if (s.meta.type == "movie") {
            mvm.prefetchStreams("movie", s.meta.id)
            kotlinx.coroutines.delay(3_000)
            mvm.prepareLink("movie", s.meta.id, s.meta.id, s.meta.name)
        }
    }
    var trailerOn by remember(s.meta.id) { mutableStateOf(false) }
    LaunchedEffect(s.meta.id) {
        kotlinx.coroutines.delay(4_000)
        trailerOn = true
    }
    val missing = remember { androidx.compose.runtime.mutableStateListOf<String>() }

    Box(Modifier.fillMaxSize().background(Ink).onFocusChanged { inside = it.hasFocus }) {
        val adaptive = LookState.look == Look.Adaptive
        BlurredBackdrop(s.meta.background ?: s.meta.poster, dim = if (adaptive) 0.74f else 0.88f)
        // The picture (then its trailer, muted) at the top right, fading into the page.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .fillMaxWidth(0.78f)
                .fillMaxHeight(0.9f)
                .clipToBounds()
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.horizontalGradient(*easedMask(start = 0f, end = 0.3f)), blendMode = BlendMode.DstIn)
                    drawRect(Brush.verticalGradient(*easedMask(start = 1f, end = 0.5f)), blendMode = BlendMode.DstIn)
                },
        ) {
            val art = listOfNotNull(s.backdrop, s.meta.background, s.meta.poster).firstOrNull { it !in missing }
            androidx.compose.animation.Crossfade(targetState = art, animationSpec = tween(600), label = "ppBg", modifier = Modifier.fillMaxSize()) { u ->
                if (u != null) SharpArt(u, onError = { if (u !in missing) missing.add(u) }, modifier = Modifier.fillMaxSize().drift())
            }
            if (trailerOn && s.trailer != null) TrailerBackground(s.trailer, Modifier.fillMaxSize(), sound = false, underPlayer = true, imdbId = s.meta.id)
        }
        if (adaptive) AmbientGlow(0.3f, tint = rememberArtColor(s.meta.poster ?: s.meta.background))
        // What the words sit on: the left side and the foot of the page dark, whatever the picture.
        Box(
            Modifier.fillMaxSize().drawBehind {
                val ink = Ink
                drawRect(
                    Brush.horizontalGradient(
                        0f to ink.copy(alpha = 0.97f), 0.3f to ink.copy(alpha = 0.92f), 0.46f to ink.copy(alpha = 0.76f),
                        0.6f to ink.copy(alpha = 0.36f), 0.7f to ink.copy(alpha = 0.12f), 0.8f to ink.copy(alpha = 0f),
                    ),
                )
                drawRect(Brush.verticalGradient(0.55f to ink.copy(alpha = 0f), 0.75f to ink.copy(alpha = 0.82f), 1f to ink.copy(alpha = 0.95f)))
            },
        )

        // One optional press: how was the film you just watched? Under its credits.
        if (finished != null) {
            Row(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(end = EndMiniEnd, top = EndMiniTop + if (over) 0.dp else EndMiniHeight + 10.dp)
                    // As wide as the credits above it; by itself, as wide as the question.
                    .then(if (over) Modifier.widthIn(max = 440.dp) else Modifier.width(EndMiniWidth))
                    .clip(lookShape(RoundedCornerShape(10.dp)))
                    .background(Ink.copy(alpha = 0.78f))
                    .padding(start = 14.dp, end = 8.dp, top = 3.dp, bottom = 3.dp)
                    // Back here skips the question (on to Play) rather than leaving the screen.
                    .onPreviewKeyEvent { e ->
                        when (e.key) {
                            Key.Back, Key.Escape -> {
                                if (e.type == KeyEventType.KeyUp) playFocus.tryRequest()
                                true
                            }
                            Key.DirectionDown -> {
                                if (e.type == KeyEventType.KeyDown) playFocus.tryRequest()
                                true
                            }
                            Key.DirectionUp -> {
                                if (e.type == KeyEventType.KeyDown && !over) miniFocus.tryRequest()
                                true
                            }
                            else -> false
                        }
                    },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (over) "How was ${finished.name}?" else "How was it?",
                    color = Color.White,
                    fontSize = TextSize.Small,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = !over),
                )
                Spacer(Modifier.width(10.dp))
                RatingButtons(
                    mvm.ratingOf(finished.id), size = 34.dp, first = rateFocus, firstIndex = 1,
                    // Off its left end, to Play; off its right, nowhere.
                    each = { i ->
                        Modifier.onPreviewKeyEvent { e ->
                            val out = (i == 0 && e.key == Key.DirectionLeft) || (i == 2 && e.key == Key.DirectionRight)
                            if (out && i == 0 && e.type == KeyEventType.KeyDown) playFocus.tryRequest()
                            out
                        }
                    },
                ) { r ->
                    mvm.rate(finished, r)
                    rated++
                }
            }
        }

        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = if (suggestions.size > 1) 26.dp else 56.dp)) {
            Column(Modifier.padding(start = RowInset).widthIn(max = 440.dp)) {
                AnimatedContent(
                    targetState = index,
                    transitionSpec = { (fadeIn(tween(300)) togetherWith fadeOut(tween(120))) using androidx.compose.animation.SizeTransform(clip = false) },
                    label = "ppInfo",
                    contentAlignment = Alignment.BottomStart,
                ) { i ->
                    val cur = suggestions.getOrNull(i) ?: return@AnimatedContent
                    val m = cur.meta
                    Column {
                        Text(cur.reason, color = SoftWhite, fontSize = TextSize.Small, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(10.dp))
                        TitleLogo(m.id, m.logo, m.name, Modifier.heightIn(max = 80.dp).widthIn(max = 310.dp)) {
                            MovieTitle(m.name, if (m.name.length > 24) 27.sp else 34.sp, maxLines = 2)
                        }
                        Spacer(Modifier.height(11.dp))
                        FactsLine(m.releaseInfo, m.imdbRating, cur.runtime, m.genres, size = 12.sp, color = ZappColors.Text)
                        m.description?.takeIf { it.isNotBlank() }?.let {
                            Spacer(Modifier.height(10.dp))
                            Text(it, color = Color(0xFFD6D9E2), fontSize = TextSize.Body, lineHeight = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 400.dp))
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                // The buttons stay as the titles come and go above them, so the remote is never left on one that's leaving.
                fun step(key: Key, fromPlay: Boolean): Boolean {
                    when (key) {
                        Key.DirectionLeft -> if (!fromPlay) return false
                        Key.DirectionRight -> if (fromPlay) return false else if (finished != null) rateFocus.tryRequest() else if (!over) miniFocus.tryRequest()
                        Key.DirectionUp -> if (finished != null) rateFocus.tryRequest() else if (!over) miniFocus.tryRequest()
                        Key.DirectionDown -> if (suggestions.size > 1) cards[index].tryRequest()
                        else -> return false
                    }
                    return true
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.onPreviewKeyEvent { e -> e.type == KeyEventType.KeyDown && step(e.key, fromPlay = true) }) {
                        PlayButton("Play", null, playFocus) { onPlay(s.meta) }
                    }
                    Box(Modifier.onPreviewKeyEvent { e -> e.type == KeyEventType.KeyDown && step(e.key, fromPlay = false) }) {
                        TextAction("Details") { onDetails(s.meta) }
                    }
                }
            }
            if (suggestions.size > 1) {
                Spacer(Modifier.height(20.dp))
                RowHeader("More to watch")
                TvRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = RowInset, end = RowInset)) {
                    items(suggestions.size, key = { suggestions[it].meta.id }) { i ->
                        val m = suggestions[i].meta
                        PosterCard(
                            meta = m,
                            modifier = Modifier
                                .trackedFocusRequester(cards[i])
                                .onPreviewKeyEvent { e ->
                                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    when (e.key) {
                                        // Up to Play, for the one you're on.
                                        Key.DirectionUp -> {
                                            index = i
                                            playFocus.tryRequest()
                                            true
                                        }
                                        Key.DirectionDown -> true
                                        Key.DirectionLeft -> i == 0
                                        Key.DirectionRight -> i == suggestions.size - 1
                                        else -> false
                                    }
                                },
                            onFocus = { picked = i },
                            onClick = { onDetails(m) },
                            width = 150.dp,
                            landscape = true,
                            showTitle = false,
                        )
                    }
                }
            }
        }
    }
}

/** How big the credits are while something to watch next has the screen. */
internal val EndMiniWidth = 224.dp
internal val EndMiniHeight = 126.dp
internal val EndMiniTop = 40.dp
internal val EndMiniEnd = 56.dp

/** The credits' small window (its frame: the picture is under it). OK makes it full screen again. */
@Composable
internal fun EndMini(label: String, focus: FocusRequester, playFocus: FocusRequester, rateFocus: FocusRequester, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier) {
        FocusSurface(
            onClick = onClick,
            modifier = Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                val to = when (e.key) {
                    Key.DirectionDown -> rateFocus
                    Key.DirectionLeft -> playFocus
                    Key.DirectionUp, Key.DirectionRight -> null
                    else -> return@onPreviewKeyEvent false
                }
                if (e.type == KeyEventType.KeyDown) to?.tryRequest()
                true
            },
            focusRequester = focus,
            shape = RoundedCornerShape(10.dp),
            focusScale = 1f,
            restColor = Color.Transparent,
            focusColor = Color.Transparent,
            ring = true,
        ) {}
        Text(
            label,
            fontSize = TextSize.Tag,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            modifier = Modifier.align(Alignment.TopStart).padding(7.dp).clip(RoundedCornerShape(5.dp)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
