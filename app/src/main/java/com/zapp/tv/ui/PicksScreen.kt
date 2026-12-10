package com.zapp.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.data.Taste
import kotlinx.coroutines.delay

private val LENGTH_CHOICES = listOf("Any length", "Under 90 minutes", "Up to 2 hours", "A series")
private val ERA_CHOICES = listOf("Any time", "New", "2000 onwards", "Classics")

/**
 * Picks: Axon's own suggestions, learned on this box from what each profile watches, finishes,
 * stops and rates. Choose a mood, how long you've got, when from, and who's on the couch (picks
 * then have to suit everyone); every card says why it's there. Hold OK on one to rate it, and the
 * picks follow.
 */
@Composable
fun PicksScreen(
    mvm: MediaViewModel,
    focusTick: Int,
    onOpen: (MetaPreview) -> Unit,
    onRateAFew: () -> Unit,
    /** Screen tests only: picks to show instead of asking TMDB. */
    sample: List<MediaViewModel.Pick>? = null,
    sampleSummary: String? = null,
    onSetUpTmdb: () -> Unit,
) {
    val first = remember { FocusRequester() }
    var handled by remember { mutableIntStateOf(focusTick) }
    var last by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(focusTick) {
        if (focusTick == handled) return@LaunchedEffect
        handled = focusTick
        delay(120)
        val back = last
        if (back == null) first.tryRequest() else {
            pending = back
            delay(700)
            if (pending != null) {
                pending = null
                first.tryRequest()
            }
        }
    }
    if (!mvm.tmdb.enabled && sample == null) {
        Column(Modifier.padding(start = RowInset, top = 40.dp, end = 40.dp)) {
            Text("Picks", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            Text(
                "Picks learns what you like from what you watch, finish and rate, and suggests films and series with a reason for each. It uses TMDB to know what titles are made of: add your free TMDB key to start.",
                color = ZappColors.Dim,
                fontSize = TextSize.Body,
                modifier = Modifier.width(600.dp),
            )
            Spacer(Modifier.height(18.dp))
            ZButton("Set up TMDB", onSetUpTmdb, style = ButtonStyle.Primary, focusRequester = first)
        }
        return
    }

    var query by remember { mutableStateOf(MediaViewModel.PicksQuery()) }
    var hero by remember { mutableStateOf<HeroItem?>(null) }
    var rating by remember { mutableStateOf<MetaPreview?>(null) }
    var asking by remember { mutableStateOf(false) }
    val summary by produceState(sampleSummary, mvm.tasteVersion) { if (sample == null) value = runCatching { mvm.tasteSummary() }.getOrNull() }
    val profiles by mvm.profiles.collectAsState()
    val others = if (mvm.isKids) emptyList() else profiles.filter { it.id != mvm.settings.profileId }

    ImmersiveLayout(
        mvm = mvm,
        focused = { hero },
        topRight = { ClockAndAvatar(mvm) },
        placeholder = {
            Column(Modifier.align(Alignment.BottomStart).padding(start = RowInset, bottom = 24.dp, end = 80.dp)) {
                Text("Picks", fontSize = TextSize.Hero, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    summary ?: "Rate a few things you've watched, or just keep watching: Picks learns what you like.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Body,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    ) {
        item(key = "moods") {
            MinimalScrolling {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = RowInset),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item(key = "ask") {
                        PickChip(query.ask?.let { "✦  \"" + it.take(28) + (if (it.length > 28) "…" else "") + "\"" } ?: "✦  Ask for anything", chosen = query.ask != null) { asking = true }
                    }
                    if (query.ask != null) {
                        item(key = "askclear") { PickChip("✕", chosen = false, quiet = true) { query = query.copy(ask = null) } }
                    }
                    items(Taste.moods, key = { "m:" + it.id }) { m ->
                        PickChip(m.label, chosen = query.ask == null && query.mood == m.id, requester = if (m.id == "any") first else null) { query = query.copy(mood = m.id, ask = null) }
                    }
                }
            }
        }
        item(key = "filters") {
            Spacer(Modifier.height(6.dp))
            MinimalScrolling {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(horizontal = RowInset),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item(key = "len") {
                        PickChip(LENGTH_CHOICES[query.length], chosen = query.length != 0) { query = query.copy(length = (query.length + 1) % LENGTH_CHOICES.size) }
                    }
                    item(key = "era") {
                        PickChip(ERA_CHOICES[query.era], chosen = query.era != 0) { query = query.copy(era = (query.era + 1) % ERA_CHOICES.size) }
                    }
                    if (others.isNotEmpty()) {
                        item(key = "gap") { Spacer(Modifier.width(10.dp)) }
                        item(key = "who") { Text("Watching with", color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(end = 2.dp)) }
                        items(others, key = { "p:" + it.id }) { p ->
                            val on = p.id in query.who
                            PickChip((if (on) "✓  " else "") + p.name, chosen = on) {
                                query = query.copy(who = if (on) query.who - p.id else query.who + p.id)
                            }
                        }
                    }
                    if (mvm.ratings.all().size < 5) {
                        item(key = "rate") { Spacer(Modifier.width(10.dp)) }
                        item(key = "rate2") { PickChip("Rate a few", chosen = false, quiet = true, onClick = onRateAFew) }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        item(key = "grid:$query:${mvm.tasteVersion}") {
            PicksGrid(
                mvm, query, sample,
                pendingId = pending,
                onPendingDone = { pending = null },
                onFocus = { hero = it; last = it.meta.id },
                onOpen = onOpen,
                onRate = { rating = it },
            )
        }
    }

    rating?.let { m ->
        RateDialog(mvm, m) { rating = null }
    }
    if (asking) {
        AskDialog(mvm, query.ask.orEmpty(), onAsk = { q -> query = query.copy(ask = q); asking = false }) { asking = false }
    }
}

@Composable
private fun PicksGrid(
    mvm: MediaViewModel,
    query: MediaViewModel.PicksQuery,
    sample: List<MediaViewModel.Pick>?,
    pendingId: String?,
    onPendingDone: () -> Unit,
    onFocus: (HeroItem) -> Unit,
    onOpen: (MetaPreview) -> Unit,
    onRate: (MetaPreview) -> Unit,
) {
    var problem by remember(query) { mutableStateOf<String?>(null) }
    val picks by produceState(sample, query, mvm.tasteVersion) {
        if (sample != null) return@produceState
        value = runCatching { mvm.picks(query, 36) }.getOrElse {
            problem = it.message ?: "Couldn't get picks just now."
            emptyList()
        }
    }
    val cardFocus = remember(query) { HashMap<String, FocusRequester>() }
    val perRow = 6
    val list = picks
    Column {
        RowHeader(
            heading(query),
            when {
                list == null -> null
                problem != null -> problem
                list.isEmpty() -> if (query.ask != null) "Nothing real came back for that. Try asking another way." else "Nothing that fits. Try another mood or fewer choices."
                else -> "Hold OK on a pick to rate it"
            },
        )
        if (list == null) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) { ZappLoader(28.dp) }
            return@Column
        }
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            list.chunked(perRow).forEach { chunk ->
                Row(Modifier.padding(start = RowInset), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    chunk.forEach { p ->
                        val req = cardFocus.getOrPut(p.meta.id) { FocusRequester() }
                        val wantsFocus = pendingId == p.meta.id
                        LaunchedEffect(wantsFocus) {
                            if (wantsFocus) {
                                req.tryRequest()
                                onPendingDone()
                            }
                        }
                        Column(Modifier.width(cardWidth(1, false))) {
                            PosterCard(
                                meta = p.meta,
                                modifier = Modifier.trackedFocusRequester(req),
                                onFocus = { onFocus(HeroItem(p.meta, p.reason)) },
                                onClick = { onOpen(p.meta) },
                                onLongClick = { onRate(p.meta) },
                                width = cardWidth(1, false),
                                showTitle = false,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                p.reason.substringAfter(" · "),
                                color = ZappColors.Faint,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** "Feel-good films under 90 minutes, for you and Mia" and so on. */
private fun heading(q: MediaViewModel.PicksQuery): String {
    val mood = Taste.moods.firstOrNull { it.id == q.mood }?.takeIf { it.id != "any" }?.label
    val what = if (q.length == 3) "series" else if (q.length != 0) "films" else "picks"
    q.ask?.let { return "For \"$it\"" }
    val parts = ArrayList<String>()
    parts += listOfNotNull(mood, what).joinToString(" ")
    when (q.length) {
        1 -> parts += "under 90 minutes"
        2 -> parts += "up to 2 hours"
    }
    when (q.era) {
        1 -> parts += "from the last few years"
        2 -> parts += "from 2000 on"
        3 -> parts += "from before 2000"
    }
    if (q.who.isNotEmpty()) parts += "to suit everyone watching"
    return parts.joinToString(", ").replaceFirstChar { it.uppercase() }.let { if (mood == null && parts.size == 1) "Picked for you" else it }
}

@Composable
private fun PickChip(label: String, chosen: Boolean, requester: FocusRequester? = null, quiet: Boolean = false, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        focusRequester = requester,
        shape = RoundedCornerShape(50),
        focusScale = 1.04f,
        restColor = if (chosen) ZappColors.GlassHigh else if (quiet) androidx.compose.ui.graphics.Color.Transparent else ZappColors.Glass,
    ) { focused ->
        val color = when {
            focused -> ZappColors.OnFocus
            chosen -> ZappColors.Text
            else -> ZappColors.Dim
        }
        if (label == "✕") {
            ActIcon(Act.Close, color, 16.dp, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
        } else {
            Text(
                label,
                color = color,
                fontSize = TextSize.Small,
                fontWeight = if (chosen || focused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }
}

/** Love it, like it or not for me: one press, and the picks follow. */
@Composable
private fun RateDialog(mvm: MediaViewModel, meta: MetaPreview, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier
                .width(420.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(meta.name, fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Text("Seen it, or not your thing? Your picks follow.", color = ZappColors.Dim, fontSize = TextSize.Small)
            Spacer(Modifier.height(18.dp))
            RatingButtons(mvm.ratingOf(meta.id), first = first) { r ->
                mvm.rate(meta, r)
                onClose()
            }
        }
    }
}

/**
 * Ask: type (or speak, with the remote's microphone on the keyboard) what you're in the mood for.
 * It shows exactly what will be sent, and to which service, before anything goes.
 */
@Composable
private fun AskDialog(mvm: MediaViewModel, initial: String, onAsk: (String) -> Unit, onClose: () -> Unit) {
    var text by remember { mutableStateOf(initial) }
    var showSent by remember { mutableStateOf(false) }
    val field = remember { FocusRequester() }
    val ai = mvm.askAi
    LaunchedEffect(Unit) {
        delay(60)
        field.tryRequest()
    }
    val sent by produceState<Pair<String, String>?>(null, text, showSent) {
        value = if (showSent && text.isNotBlank()) runCatching { mvm.askPrompt(text) }.getOrNull() else null
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus()
                .width(560.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Ask for anything", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            if (!ai.enabled) {
                Text(
                    "Ask uses an AI service with your own key: Claude, OpenAI, Gemini, Groq or any OpenAI-style service. Add one on the phone page (Settings, Phone setup, Accounts, AI). The key stays encrypted on this TV.",
                    color = ZappColors.Dim, fontSize = TextSize.Small,
                )
                ZButton("Close", onClose, focusRequester = field)
                return@Column
            }
            Text("Like \"films like Inception, but without the dreaming\" or \"a cosy 90-minute film for a rainy Sunday\".", color = ZappColors.Dim, fontSize = TextSize.Small)
            TvTextField("What are you in the mood for?", text, { text = it }, focusRequester = field, last = true)
            Text(
                "Sent to ${ai.provider.label}: your question, the line about your taste and the names of up to 40 titles you've enjoyed (so it doesn't suggest them). Nothing else. Each answer is checked on TMDB, so only real titles show.",
                color = ZappColors.Faint, fontSize = TextSize.Small,
            )
            sent?.let { (system, user) ->
                Text(system + "\n\n" + user, color = ZappColors.Faint, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 12, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZButton("Ask", { if (text.isNotBlank()) onAsk(text.trim()) }, style = ButtonStyle.Primary)
                ZButton(if (showSent) "Hide what's sent" else "Show exactly what's sent", { showSent = !showSent })
                ZButton("Cancel", onClose, style = ButtonStyle.Quiet)
            }
        }
    }
}
