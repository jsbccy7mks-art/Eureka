package com.zapp.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.data.Rating
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * "Rate films and series": a random mix of your library, what you've started or watched (marked
 * or not), what's like your likes and what's popular, as posters. OK goes Like, then Love, then
 * Dislike, then clear; hold OK if you haven't seen it, and it's gone for good. "Show more" brings
 * another batch. Rated titles stay on screen (with their mark) but never come back in a later batch.
 */
@Composable
fun RateAFewScreen(
    mvm: MediaViewModel,
    /** Screen tests only: the batches to show, instead of the real mix. */
    testBatch: (suspend () -> List<MetaPreview>)? = null,
    /** Screen tests only: told which title's card has just taken focus. */
    onCardFocus: (String) -> Unit = {},
    onDone: () -> Unit,
) {
    BackHandler(onBack = onDone)
    val mix = remember { mvm.newRateMix() }
    val titles = remember { mutableStateListOf<MetaPreview>() }
    var loaded by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var noMore by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val gridState = rememberLazyGridState()

    // One focus requester per card (by title), and one for the "Show more" button.
    val requesters = remember { HashMap<String, FocusRequester>() }
    fun requesterFor(id: String): FocusRequester = requesters.getOrPut(id) { FocusRequester() }
    val moreRequester = remember { FocusRequester() }

    // Focus never goes missing here: if something takes it away, it comes back to the card you were on.
    var hasFocus by remember { mutableStateOf(false) }
    var lastCard by remember { mutableStateOf<String?>(null) }

    // Adds the next batch. [focusNew]: scroll to it and put focus on its first card.
    suspend fun loadBatch(focusNew: Boolean) {
        if (loadingMore) return
        loadingMore = true
        val before = titles.size
        val batch = runCatching { testBatch?.invoke() ?: mix.next(30) }.getOrDefault(emptyList()).filter { m -> titles.none { it.id == m.id } }.distinctBy { it.id }
        titles.addAll(batch)
        noMore = batch.isEmpty()
        loadingMore = false
        loaded = true
        if (focusNew && batch.isNotEmpty()) {
            runCatching { gridState.scrollToItem(before) }
            delay(120)
            requesterFor(batch.first().id).tryRequest()
        }
    }

    LaunchedEffect(Unit) { loadBatch(false) }

    // First card (or the button, if there's nothing) once the first batch is in.
    LaunchedEffect(loaded) {
        if (!loaded) return@LaunchedEffect
        delay(150)
        (titles.firstOrNull()?.let { requesterFor(it.id) } ?: moreRequester).tryRequest()
    }

    LaunchedEffect(hasFocus, loaded) {
        if (!loaded || hasFocus) return@LaunchedEffect
        delay(250)
        if (!hasFocus) {
            val back = lastCard?.takeIf { id -> titles.any { it.id == id } }?.let { requesterFor(it) }
            (back ?: titles.firstOrNull()?.let { requesterFor(it.id) } ?: moreRequester).tryRequest()
        }
    }

    // "Haven't seen it": gone from here for good (not a rating). Focus moves on to the card that took its place.
    fun haventSeen(m: MetaPreview) {
        val i = titles.indexOfFirst { it.id == m.id }
        if (i < 0) return
        mvm.hideFromRating(m.id)
        titles.removeAt(i)
        val next = titles.getOrNull(minOf(i, titles.size - 1))
        lastCard = next?.id
        scope.launch {
            delay(80)
            (next?.let { requesterFor(it.id) } ?: moreRequester).tryRequest()
            // Running low: bring in more before the screen empties.
            if (titles.size < 8 && !noMore) loadBatch(false)
        }
    }

    val rated = mvm.ratings.byId
    Box(Modifier.fillMaxSize().trapFocus().onFocusChanged { hasFocus = it.hasFocus }.background(ZappColors.Bg)) {
        AmbientGlow(0.7f)
        Column(Modifier.fillMaxSize().padding(start = 56.dp, end = 56.dp, top = 34.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Rate films and series", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold)
                    Text(
                        "A mix of your library, what you've watched and what's popular. OK: like, love, dislike, or clear. Hold OK on one you haven't seen. The more you rate, the better For you gets.",
                        color = ZappColors.Dim, fontSize = TextSize.Body,
                    )
                }
                // How far along For you is, and a clear way out.
                val total = rated.size
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        if (total >= 5) "$total rated" else "$total of 5 rated",
                        color = if (total >= 5) Color(0xFF7EE2A8) else ZappColors.Text,
                        fontSize = TextSize.Body,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(if (total >= 5) "For you is ready on Home" else "For you starts at 5", color = ZappColors.Faint, fontSize = TextSize.Small)
                }
                Spacer(Modifier.padding(start = 16.dp))
                ZButton(if (total >= 5) "Done, see my picks" else "Done", onDone, style = ButtonStyle.Primary)
            }
            Spacer(Modifier.height(18.dp))
            if (!loaded) {
                ZappLoader(40.dp, Modifier.align(Alignment.CenterHorizontally))
            } else {
                if (titles.isEmpty()) {
                    Text(
                        if (mvm.tmdb.enabled) "Nothing to show right now. Try again in a moment."
                        else "Nothing in your library or watch history yet. Add your TMDB key (Settings, Accounts, TMDB) and popular films and series show up here too.",
                        color = ZappColors.Dim, fontSize = TextSize.Body,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                TvGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(PosterWidth + 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(bottom = 40.dp),
                ) {
                    itemsIndexed(titles, key = { _, m -> m.id }) { _, m ->
                        val r = rated[m.id]?.rating
                        // Only a title you haven't rated can be hidden as unseen.
                        val hideIt: (() -> Unit)? = if (r == null) ({ haventSeen(m) }) else null
                        Box {
                            PosterCard(
                                meta = m,
                                modifier = Modifier.focusRequesterSafe(requesterFor(m.id)),
                                onFocus = { lastCard = m.id; onCardFocus(m.id) },
                                onClick = {
                                    val next = when (r) {
                                        null -> Rating.Like
                                        Rating.Like -> Rating.Love
                                        Rating.Love -> Rating.Dislike
                                        Rating.Dislike -> null
                                    }
                                    mvm.rate(m, next)
                                },
                                onLongClick = hideIt,
                                showTitle = true,
                            )
                            if (r != null) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopStart)
                                        .padding(8.dp)
                                        .background(Color(0xCC000000), androidx.compose.foundation.shape.RoundedCornerShape(50))
                                        .padding(6.dp),
                                ) {
                                    RatingGlyph(r, filled = true, color = if (r == Rating.Love) Color(0xFFFF5F8F) else Color.White, size = 16.dp)
                                }
                            }
                        }
                    }
                    item(key = "more", span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                            ZButton(
                                text = when {
                                    loadingMore -> "Loading…"
                                    noMore -> "Nothing more right now, try again"
                                    else -> "Show more"
                                },
                                onClick = { if (!loadingMore) scope.launch { loadBatch(true) } },
                                focusRequester = moreRequester,
                            )
                        }
                    }
                }
            }
        }
    }
}
