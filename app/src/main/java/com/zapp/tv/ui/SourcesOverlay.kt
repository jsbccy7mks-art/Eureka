package com.zapp.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.zapp.tv.addons.StreamBatch
import com.zapp.tv.addons.StreamItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Lists every source the add-ons offer for a film or episode. With autoplay on, it starts the
 * first playable source (following your add-on order) as soon as the add-ons have answered.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun SourcesOverlay(
    mvm: MediaViewModel,
    request: PlayRequest,
    /** The version to play, and whether you chose it from the list yourself. */
    onPick: (StreamItem, byHand: Boolean) -> Unit,
    onClose: () -> Unit,
    /** The chosen version is being got ready (TV switching, subtitles) and the player isn't open yet. */
    starting: Boolean = false,
) {
    // A pick that fails (a debrid service that can't get it) drops back to the list.
    var picked by remember(request.videoId) { mutableStateOf(false) }
    val pick: (StreamItem) -> Unit = {
        picked = true
        onPick(it, false)
    }
    BackHandler(onBack = onClose)
    val addons by mvm.addons.collectAsState()
    val order = addons.map { it.manifest.name }
    // Usually already fetched by the details page; otherwise fetched now.
    val pre = remember(request.videoId) { mvm.prefetchStreams(request.meta.type, request.videoId) }
    val batches = pre.batches
    val finished = pre.finished.value
    var autoPlay by remember(request.videoId) { mutableStateOf(request.autoPlay) }
    val firstFocus = remember { FocusRequester() }
    val askedNames = remember(request.videoId, addons) { mvm.askedAddons(request.meta.type, request.videoId) }
    val expected = askedNames.size


    // The version played last time for this film or episode (marked "Last used" when none is playing now).
    val lastKey = remember(request.videoId) { mvm.lastSource(request.meta.id)?.takeIf { it.videoId == request.videoId }?.key }

    val settings = mvm.settings
    val viaDebrid = mvm.debridConnected
    val debridName = mvm.debridNames().firstOrNull()

    // Ask the debrid services which torrents they already have, where they can tell.
    var ready by remember(request.videoId) { mutableStateOf<Set<String>?>(null) }
    val hashes = batches.flatMap { b -> b.streams.mapNotNull { it.infoHash?.lowercase() } }.distinct()
    LaunchedEffect(finished, hashes.size) {
        if (viaDebrid && hashes.isNotEmpty() && (finished || hashes.size % 25 == 0)) {
            ready = runCatching { mvm.debrid.ready(hashes) }.getOrNull() ?: ready
        }
    }
    fun isReady(s: StreamItem): Boolean? = when {
        s.infoHash != null && ready != null -> s.infoHash.lowercase() in ready!! || s.markedReady == true
        else -> s.markedReady
    }
    val cap = when (settings.maxQuality) { 1 -> 1080; 2 -> 720; else -> Int.MAX_VALUE }
    val context = androidx.compose.ui.platform.LocalContext.current
    // If the HDR setting would leave nothing at all, it steps aside rather than leave an empty list. (Not before the
    // other add-ons have had their say: the first to answer may have nothing but Dolby Vision.)
    var late by remember(request.videoId, request.attempt) { mutableStateOf(false) }
    LaunchedEffect(request.videoId, request.attempt) {
        delay(10_000)
        late = true
    }
    val hdrMode = remember(batches.size, settings.hdrMode, finished || late) {
        settings.hdrMode.let { m ->
            if (!(finished || late) || batches.any { b -> b.streams.any { com.zapp.tv.data.PictureFilter.keep(context, m, it) } } || batches.none { it.streams.isNotEmpty() }) m else -1
        }
    }
    fun keep(s: StreamItem): Boolean {
        if (s.qualityRank > cap) return false
        if (hdrMode >= 0 && !com.zapp.tv.data.PictureFilter.keep(context, hdrMode, s)) return false
        if (!settings.cachedOnly) return true
        return when {
            s.infoHash != null -> viaDebrid && isReady(s) == true
            s.playable -> isReady(s) != false
            else -> false
        }
    }
    // Ready first, then quality, nudged by how each add-on and release has done on this box.
    val stats = mvm.sourceStats
    // (No Dolby Vision, and only Dolby Vision to be had: one with an HDR10 picture underneath, which is what will play.)
    fun rank(s: StreamItem): Int = com.zapp.tv.data.SourceRank.score(context, settings, stats, s, isReady(s) == true, hdrMode) -
        (if (hdrMode < 0 && settings.hdrMode == 3 && s.pictureKind == 3) 5_000 else 0)

    // Worked out only when the sources or what's ready change (not on every move down the list).
    val sorted = remember(batches.size, order) { batches.sortedBy { b -> order.indexOf(b.addonName).let { if (it < 0) Int.MAX_VALUE else it } } }
    val all = remember(sorted, ready, hdrMode, cap, settings.cachedOnly, settings.bestFirst, request.playingKey) {
        pinPlayingFirst(
            sorted.flatMap { b ->
                val kept = b.streams.filter(::keep)
                if (settings.bestFirst) kept.sortedByDescending(::rank) else kept
            },
            sorted.flatMap { it.streams },
            request.playingKey,
        )
    }
    val hiddenCount = sorted.sumOf { it.streams.size } - all.size

    // The add-on list on the left: every add-on's sources, or one add-on's only.
    var only by remember(request.videoId) { mutableStateOf<String?>(null) }
    val counts = remember(all) { all.groupingBy { it.addonName }.eachCount() }
    LaunchedEffect(counts) { if (only != null && (counts[only] ?: 0) == 0) only = null }
    val shown = remember(all, only) { only?.let { o -> all.filter { it.addonName == o } } ?: all }
    val addonNames = remember(order, sorted) {
        askedNames + sorted.map { it.addonName }.filter { it.isNotBlank() && it !in askedNames }.distinct()
    }
    val listMemory = remember(request.videoId) { FocusMemory() }
    val listState = rememberLazyListState()
    // Another add-on chosen: its sources from the top, and Right goes to the first of them.
    LaunchedEffect(only) {
        listMemory.last = null
        listState.scrollToItem(0)
    }
    val entryFocus = remember(request.videoId) { HashMap<String, FocusRequester>() }
    fun entryFor(key: String) = entryFocus.getOrPut(key) { FocusRequester() }
    val toList: () -> Unit = {
        listMemory.last = null
        firstFocus.tryRequest()
    }
    fun canPlay(s: StreamItem) = (s.playable || (viaDebrid && s.infoHash != null)) && (s.url ?: s.infoHash) !in request.failed
    // What autoplay wants: with Best first, the top-scoring playable source across every add-on (the add-on
    // order only breaks a tie); otherwise the first playable one in the list.
    fun bestPlayable(): StreamItem? =
        if (settings.bestFirst) all.filter { canPlay(it) }.maxByOrNull { rank(it) } else all.firstOrNull { canPlay(it) }
    // The first add-on may answer before a slower one that has the 4K: autoplay gives the rest a few seconds.
    var waited by remember(request.videoId, request.attempt) { mutableStateOf(false) }
    LaunchedEffect(autoPlay, request.videoId, request.attempt) {
        if (autoPlay) {
            delay(6_000)
            waited = true
        }
    }
    // After a version kept stopping to load: one clearly smaller (or lower quality), from the same
    // add-on first. None found: the list, with a note.
    val lighter = request.lighter
    var noLighter by remember(request.videoId, request.attempt) { mutableStateOf(false) }
    fun isLighter(s: StreamItem): Boolean {
        val l = lighter ?: return true
        if (!canPlay(s)) return false
        return when {
            l.bytes > 0 && s.sizeBytes > 0 -> s.sizeBytes < l.bytes * 0.7
            else -> s.qualityRank < l.quality
        }
    }
    fun lighterPick(): StreamItem? = all.firstOrNull { isLighter(it) && it.addonName == lighter?.addon } ?: all.firstOrNull { isLighter(it) }

    // Autoplay: wait briefly for the add-ons to answer, then take the first playable source.
    // (Once only: this looks again as each add-on answers and after a few seconds' wait, and picking again while the
    // film was starting threw that start away, showed the list for a moment and began again.)
    LaunchedEffect(autoPlay, finished, batches.size, waited) {
        if (!autoPlay || picked) return@LaunchedEffect
        if (lighter != null) {
            val firstDone = sorted.firstOrNull()?.addonName == order.firstOrNull { name -> addons.any { it.manifest.name == name && it.addon.enabled } }
            val same = all.firstOrNull { isLighter(it) && it.addonName == lighter.addon }
            when {
                same != null -> pick(same)
                finished -> lighterPick()?.let { pick(it) } ?: run {
                    noLighter = true
                    autoPlay = false
                }
                firstDone && lighter.addon.isBlank() -> lighterPick()?.let { pick(it) }
            }
            return@LaunchedEffect
        }
        // Same source as last time first (when resuming, or the next episode of the same release),
        // then the same "binge group" (a series' release), then the same add-on at the same quality.
        val last = if (mvm.settings.sameSource || request.useLast) mvm.lastSource(request.meta.id) else null
        val exact = last?.takeIf { it.videoId == request.videoId && it.key != null }?.let { l -> all.firstOrNull { canPlay(it) && (it.url ?: it.infoHash) == l.key } }
        val group = (request.preferBingeGroup ?: last?.binge)?.let { g -> all.firstOrNull { canPlay(it) && it.bingeGroup == g } }
        val preferred = exact ?: group
        val firstAddonDone = sorted.firstOrNull()?.addonName == order.firstOrNull { name -> addons.any { it.manifest.name == name && it.addon.enabled } }
        if (preferred != null) {
            pick(preferred)
        } else if (finished || firstAddonDone) {
            val style = last?.let { l -> all.firstOrNull { canPlay(it) && it.addonName == l.addon && it.qualityRank == l.quality } }
            val best = bestPlayable()
            // Nothing yet, and others still to answer.
            if (style == null && best == null && !finished) return@LaunchedEffect
            // Only a first answer without 4K waits (for a few seconds, or until every add-on is in).
            if (style == null && !finished && !waited && settings.bestFirst && best != null && best.qualityRank < 2160) return@LaunchedEffect
            (style ?: best)?.let { pick(it) } ?: run { autoPlay = false }
        }
    }
    // Long enough: the best of what's there. (Chosen in an effect of its own, which sees the sources as they are now; the
    // one that waited still had the list from when it began, usually an empty one.)
    var timeUp by remember(request.videoId, request.attempt) { mutableStateOf(false) }
    LaunchedEffect(autoPlay) {
        if (autoPlay) {
            delay(12_000)
            timeUp = true
        }
    }
    LaunchedEffect(timeUp) {
        if (!timeUp || !autoPlay || picked) return@LaunchedEffect
        if (lighter != null) lighterPick()?.let { pick(it) } ?: run { noLighter = true }
        else bestPlayable()?.let { pick(it) }
        autoPlay = false
    }
    val resolving = mvm.resolving
    LaunchedEffect(resolving) { if (resolving == null && picked) autoPlay = false }
    // The start stopped without opening the player: the list.
    var began by remember { mutableStateOf(false) }
    LaunchedEffect(starting) {
        if (starting) began = true else if (began && picked) {
            delay(300)
            autoPlay = false
        }
    }
    // The list's first row is built when the list is first laid out, a moment after this runs (at once when
    // the sources were fetched earlier, as from the player): so a single request found nothing to focus and
    // the remote was left on a page behind. Ask again until something here has focus.
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(all.isNotEmpty(), autoPlay) {
        if (autoPlay || all.isEmpty()) return@LaunchedEffect
        // For as long as the list is up: whenever nothing here has focus (it never had it, or lost it
        // to something else), take it. Cheap, and the remote can never be left on something unseen.
        while (true) {
            if (!hasFocus) firstFocus.tryRequest()
            delay(if (hasFocus) 400 else 100)
        }
    }

    // Autoplay, or a debrid service fetching the chosen source: the Zapp starting screen, which the
    // player keeps showing until the first picture, so it all reads as one quick start.
    // Also while a picked version is starting (the TV switching, the subtitles): the list never shows
    // between the starting screen and the player. A start that fails comes back here to the list.
    val startingNow = picked && starting
    val busy = autoPlay || resolving != null || startingNow
    // Between one part of the start and the next there can be a moment with neither: the list only comes back when
    // the start has really stopped.
    var held by remember { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) held = true else {
            delay(300)
            held = false
        }
    }
    if (busy || (picked && held)) {
        Box(Modifier.fillMaxSize().trapFocus()) {
            StartingScreen(
                background = request.meta.background ?: request.video?.thumbnail ?: request.meta.poster,
                title = request.meta.name,
                subtitle = request.episodeLabel,
                status = resolving ?: attemptNote(request),
            )
            if (resolving == null && !picked) {
                val stop = remember { FocusRequester() }
                LaunchedEffect(Unit) { stop.tryRequest() }
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp)) {
                    ZButton("Let me choose", { autoPlay = false }, style = ButtonStyle.Quiet, focusRequester = stop)
                }
            }
        }
        return
    }

    Box(
        Modifier
            .fillMaxSize()
            .trapFocus()
            .onFocusChanged { hasFocus = it.hasFocus }
            .background(ZappColors.Bg),
    ) {
        (request.meta.background ?: request.meta.poster)?.let {
            AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.25f, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to ZappColors.Bg.copy(alpha = 0.6f), 1f to ZappColors.Bg)))

        Row(Modifier.fillMaxSize().padding(start = 56.dp, top = 40.dp, end = 40.dp, bottom = 20.dp)) {
            Column(Modifier.width(250.dp)) {
                Text(request.meta.name, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 3, overflow = TextOverflow.Ellipsis)
                request.episodeLabel?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = ZappColors.Dim, fontSize = TextSize.Body, maxLines = 2)
                }
                Spacer(Modifier.height(16.dp))
                val waiting = (expected - batches.size).coerceAtLeast(0)
                Text(
                    when {
                        !finished && waiting > 0 -> "Asking ${if (waiting == 1) "1 add-on" else "$waiting add-ons"}…"
                        all.isEmpty() -> "No sources found."
                        mvm.fromProvider(request.meta.id) -> if (all.size == 1) "1 version" else "${all.size} versions"
                        else -> "${all.size} sources from ${sorted.count { it.streams.isNotEmpty() }} add-ons"
                    },
                    color = ZappColors.Faint,
                    fontSize = TextSize.Small,
                )
                if (hiddenCount > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "$hiddenCount hidden by your source settings" + if (settings.cachedOnly) " (ready-to-play only)" else "",
                        color = ZappColors.Faint,
                        fontSize = TextSize.Small,
                    )
                }
                val showAddons = !autoPlay && all.isNotEmpty()
                sorted.filter { it.error != null && (!showAddons || it.addonName.isBlank()) }.forEach {
                    Spacer(Modifier.height(4.dp))
                    Text(if (it.addonName.isBlank()) it.error.orEmpty() else "${it.addonName}: ${it.error}", color = ZappColors.Faint, fontSize = TextSize.Small, maxLines = 2)
                }
                (request.notice ?: if (noLighter) "No lighter version found. Choose one below." else null)?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(it, color = Color(0xFFFFC94A), fontSize = TextSize.Small)
                }
                if (request.resumeMs > 0) {
                    Spacer(Modifier.height(12.dp))
                    Text("Resumes at ${formatClock(request.resumeMs)}", color = ZappColors.Signal, fontSize = TextSize.Small)
                }
                if (showAddons) {
                    Spacer(Modifier.height(22.dp))
                    // Left from the sources comes back to the add-on chosen; moving through the list
                    // shows each add-on's sources as you go.
                    Column(
                        Modifier
                            .weight(1f, fill = false)
                            .focusProperties {
                                enter = { entryFor(only ?: ALL_ADDONS).orDefault() }
                                // Up at the top or Down at the bottom stays here (not off into the sources).
                                exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Up || d == androidx.compose.ui.focus.FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default }
                            }
                            .focusGroup()
                            .tvScroll(),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        AddonEntry("All add-ons", all.size.toString(), null, only == null, true, entryFor(ALL_ADDONS), { only = null }, toList)
                        addonNames.forEach { name ->
                            val batch = sorted.firstOrNull { it.addonName == name }
                            val n = counts[name] ?: 0
                            AddonEntry(
                                name,
                                if (batch == null && !finished) "…" else n.toString(),
                                batch?.error ?: if (batch == null && finished) "No answer" else null,
                                only == name,
                                n > 0,
                                entryFor(name),
                                { only = name },
                                toList,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.width(28.dp))
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (autoPlay) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = ZappColors.Accent, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.height(14.dp))
                        Text("Finding the best source…", fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(14.dp))
                        val stop = remember { FocusRequester() }
                        LaunchedEffect(Unit) { stop.tryRequest() }
                        ZButton("Let me choose", { autoPlay = false }, focusRequester = stop)
                    }
                } else if (all.isEmpty()) {
                    Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (!finished) {
                            CircularProgressIndicator(color = ZappColors.Accent, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
                        } else {
                            Text(
                                if (hiddenCount > 0) "Nothing ready to play. Turn off \"Ready to play only\" in Settings to see all $hiddenCount sources."
                                else "None of your add-ons found a source for this.",
                                color = ZappColors.Dim,
                                fontSize = TextSize.Body,
                            )
                            Spacer(Modifier.height(14.dp))
                            val back = remember { FocusRequester() }
                            LaunchedEffect(Unit) { back.tryRequest() }
                            ZButton("Back", onClose, focusRequester = back)
                        }
                    }
                } else {
                    TvColumn(
                        Modifier.focusProperties { enter = { if (listMemory.last == null) firstFocus.orDefault() else listMemory.target() } },
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(bottom = 30.dp),
                    ) {
                        items(shown.size) { i ->
                            val s = shown[i]
                            val showHeader = i == 0 || shown[i - 1].addonName != s.addonName
                            Column {
                                if (showHeader) {
                                    Text(
                                        s.addonName,
                                        color = ZappColors.Dim,
                                        fontSize = TextSize.Small,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(start = 4.dp, top = if (i == 0) 0.dp else 10.dp, bottom = 6.dp),
                                    )
                                }
                                val rowKey = s.url ?: s.infoHash
                                val didntPlay = rowKey in request.failed
                                // The one you were watching (when you came here from the player), else the one used last time.
                                val badge = sourceBadge(rowKey, request.playingKey, lastKey)
                                StreamRow(
                                    s, if (i == 0) firstFocus else null, if (s.playable) null else if (s.infoHash != null) debridName else null, isReady(s) == true,
                                    if (didntPlay) "Didn't play just now" else (if (settings.formatAware) com.zapp.tv.data.FormatCheck.note(s) else null) ?: stats.note(s),
                                    if (settings.trustedGroups) com.zapp.tv.data.ReleaseGroups.label(s) else null,
                                    Modifier.rememberFocus(listMemory, s.addonName + "|" + (s.url ?: s.infoHash ?: s.name)),
                                    badge = badge,
                                ) {
                                    // Picking one by hand is allowed even if it failed a moment ago.
                                    if (canPlay(s) || (didntPlay && (s.playable || (viaDebrid && s.infoHash != null)))) {
                                        picked = true
                                        onPick(s, true)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamRow(s: StreamItem, requester: FocusRequester?, debrid: String?, readyNow: Boolean, learned: String? = null, group: String? = null, modifier: Modifier = Modifier, badge: String? = null, onClick: () -> Unit) {
    val note = when {
        s.playable -> null
        // Ready: the "Ready" tag says it (before, "Ready on TorBox" as well, which squeezed the row).
        s.infoHash != null && debrid != null -> if (readyNow) null else "Through $debrid (may need downloading first)"
        s.infoHash != null -> "Torrent: connect a debrid service in Settings to play it"
        s.externalUrl != null -> "Opens a website, which Axon can't show"
        s.ytId != null -> "YouTube video"
        else -> "Not playable"
    }
    FocusSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        focusRequester = requester,
        shape = RoundedCornerShape(12.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
    ) { focused ->
        Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.Top) {
            Box(
                Modifier
                    .width(58.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(
                        when {
                            focused -> Color(0xFFE2E7F2)
                            s.quality == "4K" -> ZappColors.AccentFrom.copy(alpha = 0.55f)
                            s.quality == "1080p" -> ZappColors.Accent.copy(alpha = 0.35f)
                            else -> ZappColors.GlassHigh
                        },
                    )
                    .padding(vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(s.quality ?: "SD?", fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, color = if (focused) ZappColors.OnFocus else Color.White)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    s.name.replace('\n', ' '),
                    color = if (focused) ZappColors.OnFocus else if (s.playable || debrid != null) ZappColors.Text else ZappColors.Faint,
                    fontSize = TextSize.Body,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (s.description.isNotBlank()) {
                    Text(
                        s.description,
                        color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim,
                        fontSize = TextSize.Small,
                        lineHeight = 15.sp,
                        // Same height focused or not, so moving down the list never re-lays it out.
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val tags = s.tags
                if (tags.isNotEmpty() || note != null || readyNow || learned != null || group != null || badge != null) {
                    Spacer(Modifier.height(5.dp))
                    // One line, the same whether highlighted or not: tags that don't fit are left off
                    // the end, and the note shortens (before, a long line squeezed the note to a letter
                    // wide and the row grew down the screen).
                    OneLine(gap = 6.dp, lastShrinks = note != null) {
                        // First, so it's never the one left off when the line is full.
                        badge?.let { Tag(it, highlight = true, onLight = focused) }
                        if (readyNow) Tag("Ready", onLight = focused)
                        learned?.let { Tag(it, highlight = it == "Reliable", onLight = focused) }
                        group?.let { Tag(it, highlight = it == "Top release", onLight = focused) }
                        tags.forEach { Tag(it, onLight = focused) }
                        note?.let { Text(it, color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            s.size?.let {
                Spacer(Modifier.width(12.dp))
                Text(it, color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim, fontSize = TextSize.Small, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/**
 * The tag a source in the list gets: "Now playing" for the one you were watching (when you came here from
 * the player), else "Last used" for the one played last time for this film or episode. [rowKey] is the
 * source's link or torrent.
 */
internal fun sourceBadge(rowKey: String?, playingKey: String?, lastKey: String?): String? = when {
    rowKey.isNullOrBlank() -> null
    rowKey == playingKey -> "Now playing"
    playingKey == null && rowKey == lastKey -> "Last used"
    else -> null
}

/**
 * The list with the version you were watching (when you came here from the player) first, even when the
 * source settings would have hidden it. [kept] is the list as filtered and ranked, [everything] every
 * source the add-ons gave; no match for [playingKey] leaves [kept] as it was.
 */
internal fun pinPlayingFirst(kept: List<StreamItem>, everything: List<StreamItem>, playingKey: String?): List<StreamItem> {
    if (playingKey.isNullOrBlank()) return kept
    fun key(s: StreamItem) = s.url ?: s.infoHash
    val playing = kept.firstOrNull { key(it) == playingKey } ?: everything.firstOrNull { key(it) == playingKey } ?: return kept
    return listOf(playing) + kept.filter { it !== playing }
}

private const val ALL_ADDONS = "\u0000all"

/** One add-on in the list on the left of the sources: its name, how many sources, any problem. */
@Composable
private fun AddonEntry(
    name: String,
    count: String,
    problem: String?,
    selected: Boolean,
    canChoose: Boolean,
    requester: FocusRequester,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    @Composable
    fun Body(focused: Boolean) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    name,
                    color = when {
                        focused -> ZappColors.OnFocus
                        !canChoose -> ZappColors.Faint
                        selected -> ZappColors.Text
                        else -> ZappColors.Dim
                    },
                    fontSize = TextSize.Small,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                problem?.let {
                    Text(it, color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(10.dp))
            Text(count, color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, fontSize = TextSize.Small)
        }
    }
    if (!canChoose) {
        Body(false)
        return
    }
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        selected = selected,
        focusRequester = requester,
        onFocusChange = { if (it) onFocused() },
        shape = RoundedCornerShape(10.dp),
        focusScale = 1f,
    ) { focused -> Body(focused) }
}

/**
 * Lays its items out in one line, left to right, leaving off any that don't fit. With
 * [lastShrinks], the last item (a note) keeps room for itself and is shortened to what's left.
 */
@Composable
private fun OneLine(gap: androidx.compose.ui.unit.Dp, lastShrinks: Boolean, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content) { items, c ->
        val space = gap.roundToPx()
        val max = if (c.hasBoundedWidth) c.maxWidth else Int.MAX_VALUE / 2
        val shrink = if (lastShrinks) items.lastOrNull() else null
        val fixed = if (shrink != null) items.dropLast(1) else items
        val reserve = shrink?.let { minOf(it.maxIntrinsicWidth(c.maxHeight), 150.dp.roundToPx()) + space } ?: 0
        val placed = ArrayList<Pair<androidx.compose.ui.layout.Placeable, Int>>()
        var end = 0
        for (m in fixed) {
            val w = m.maxIntrinsicWidth(c.maxHeight)
            val start = if (placed.isEmpty()) 0 else end + space
            if (start + w + reserve > max) break
            placed += m.measure(androidx.compose.ui.unit.Constraints(maxWidth = w, maxHeight = c.maxHeight)) to start
            end = start + placed.last().first.width
        }
        if (shrink != null) {
            val start = if (placed.isEmpty()) 0 else end + space
            val room = max - start
            if (room >= 24.dp.roundToPx()) {
                placed += shrink.measure(androidx.compose.ui.unit.Constraints(maxWidth = room, maxHeight = c.maxHeight)) to start
                end = start + placed.last().first.width
            }
        }
        val height = placed.maxOfOrNull { it.first.height } ?: 0
        layout(end.coerceIn(c.minWidth, max), height.coerceAtLeast(c.minHeight)) {
            placed.forEach { (p, x) -> p.placeRelative(x, (height - p.height) / 2) }
        }
    }
}

/** How many versions Axon tries by itself before handing the choice back. */
const val MAX_TRIES = 5

/** "Trying another version · Attempt 2 of 5" while retries are under way. */
fun attemptNote(request: PlayRequest): String? =
    if (request.attempt > 0 && request.autoPlay) "Trying another version · Attempt ${request.attempt + 1} of $MAX_TRIES" else null
