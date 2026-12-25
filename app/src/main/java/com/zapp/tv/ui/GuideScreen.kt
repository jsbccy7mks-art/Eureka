@file:OptIn(ExperimentalComposeUiApi::class)

package com.zapp.tv.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.size
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import com.zapp.tv.data.ChannelRow
import com.zapp.tv.data.GuideInfo
import com.zapp.tv.data.Programme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun GuideScreen(
    vm: AppViewModel,
    focusTick: Int,
    playback: Playback? = null,
    onCatchUp: (ChannelRow, Programme) -> Unit = { _, _ -> },
    onWatch: (ChannelRow) -> Unit,
) {
    val scope = vm.scope.collectAsState().value ?: return
    val categories by vm.categories.collectAsState()
    val rows = vm.guideChannels.collectAsLazyPagingItems()
    val liveOnly by vm.guideLiveOnly.collectAsState()
    val guideInfo by produceState<GuideInfo?>(null, scope.playlistId, vm.guideStatus) {
        value = vm.guideInfo(scope.playlistId)
    }
    val listState = rememberLazyListState()
    val now = rememberNow()
    val timeFormat = rememberTimeFormat()

    val cursor = remember { GuideCursor(System.currentTimeMillis()) }
    var selection by remember { mutableStateOf<GuideSelection?>(null) }
    var handledTick by remember { mutableIntStateOf(focusTick) }
    // Left from the channel column: the categories slide in over the guide.
    var panelOpen by remember { mutableStateOf(false) }
    var panelReturn by remember { mutableIntStateOf(-1) }
    val panelState = rememberLazyListState()
    val panelSelected = remember { FocusRequester() }
    val channelCells = rememberFocusMemory()
    var menuFor by remember { mutableStateOf<ChannelRow?>(null) }
    val coroutines = androidx.compose.runtime.rememberCoroutineScope()
    val pivotPx = with(androidx.compose.ui.platform.LocalDensity.current) { GuidePivot.toPx() }
    val glide = remember(listState, channelCells, pivotPx) { ListGlide(listState, channelCells, coroutines, pivotPx) }

    LaunchedEffect(scope.playlistId, scope.listId, scope.country) {
        listState.scrollToItem(0)
        channelCells.last = 0
    }

    var panelHasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(panelOpen) {
        if (!panelOpen) return@LaunchedEffect
        val i = categories.filter { !it.hidden }.indexOfFirst { it.id == scope.listId }
        if (i >= 0) panelState.scrollToItem((i - 3).coerceAtLeast(0))
        // Into the panel, on the category you're in (asked again if the list wasn't ready the first time).
        repeat(4) {
            delay(80)
            if (panelHasFocus) return@LaunchedEffect
            panelSelected.tryRequest()
        }
    }

    /** Closes the category panel and puts focus back in the guide ([row] -1: where it was). */
    fun closePanel(row: Int = panelReturn) {
        panelOpen = false
        coroutines.launch {
            delay(60)
            (channelCells.requester(row) ?: channelCells.requester(listState.firstVisibleItemIndex))?.tryRequest()
        }
    }

    LaunchedEffect(focusTick) {
        if (focusTick == handledTick) return@LaunchedEffect
        handledTick = focusTick
        val url = vm.lastChannelUrl
        var index = if (url != null) vm.indexInScope(url) else -1
        if (index < 0) index = 0
        listState.scrollToItem((index - 2).coerceAtLeast(0))
        withTimeoutOrNull(4_000) { snapshotFlow { rows.peekOrNull(index) }.first { it != null } } ?: return@LaunchedEffect
        // On what's on now, on the channel you were on. (Asked again if the row wasn't ready the first time.)
        cursor.toNow(System.currentTimeMillis())
        cursor.channels = false
        repeat(8) {
            channelCells.requester(index)?.tryRequest()
            delay(60)
            if (glide.current >= 0) return@LaunchedEffect
        }
    }

    val categoryName = scope.title(categories)

    val previews = playback != null && vm.settings.preview
    /** OK on a channel: it plays in the picture at the top; OK again (it's the one playing) opens it full screen. */
    fun open(row: ChannelRow) {
        if (playback != null && previews && !playback.isOn(row.channel)) {
            vm.lastChannelUrl = row.channel.streamUrl
            playback.play(row.channel, preview = true)
        } else {
            onWatch(row)
        }
    }

    // No picture behind the page (it was a lot for the box to draw beside the video): the theme's own glow only.
    Box(Modifier.fillMaxSize()) {

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .padding(start = 28.dp, end = 32.dp, bottom = 18.dp),
    ) {
        val gridWidth = maxWidth - ChannelColumn - GridGap
        val dpPerMs = gridWidth.value / WINDOW

        Column(Modifier.fillMaxSize()) {
            val sel = selection
            val selP = sel?.programme
            val watch = when {
                !previews || sel == null -> "Watch"
                playback?.isOn(sel.row.channel) == true -> "Full screen"
                else -> "Preview"
            }
            val okLabel = when {
                sel == null || selP == null -> watch
                selP.stop <= now && vm.canCatchUp(sel.row.channel, selP.start, selP.stop) -> "Replay"
                selP.start > now -> if (vm.hasReminder(sel.row.channel, selP)) "Cancel reminder" else "Remind me"
                else -> watch
            }
            val info = guideInfo
            val message = when {
                info == null -> null
                !info.hasSource -> "This playlist has no TV guide link. Add one in Live TV, Playlists, Guide link."
                info.programmes == 0 && vm.guideStatus != null -> "Downloading the TV guide…"
                info.programmes == 0 && info.updated == 0L -> "The TV guide hasn't downloaded yet. Press Update guide."
                info.programmes == 0 -> "The TV guide is empty: none of its channels match this playlist."
                liveOnly && rows.itemCount == 0 && rows.loadState.refresh is LoadState.NotLoading ->
                    "Nothing on air right now in this list. Switch to All channels."
                else -> null
            }
            val playlistName = if (scope.all) "All playlists" else vm.playlists.collectAsState().value.firstOrNull { it.playlist.id == scope.playlistId }?.playlist?.name
            // Like TiviMate: the picture top left, what you're on beside it, then the whole grid below.
            GuideHeader(
                vm = vm,
                playback = playback,
                selection = selection,
                context = listOfNotNull(playlistName, categoryName).joinToString("  ·  "),
                now = now,
                timeFormat = timeFormat,
                okLabel = okLabel,
                message = message,
                liveOnly = liveOnly,
                updated = info?.updated ?: 0L,
                onLiveOnly = { if (it != liveOnly) vm.toggleGuideLiveOnly() },
                onUpdate = { vm.refreshGuideFor(scope.playlistId) },
            )
            Spacer(Modifier.height(8.dp))
            TimeRuler(cursor.windowStart, gridWidth, dpPerMs, now, timeFormat)
            Spacer(Modifier.height(6.dp))

            GuideGrid(
                count = rows.itemCount,
                rowAt = { rows[it] },
                load = { c, from, to -> vm.guideProgrammes(c, from, to) },
                cursor = cursor,
                state = listState,
                memory = channelCells,
                glide = glide,
                now = now,
                timeFormat = timeFormat,
                gridWidth = gridWidth,
                canReplay = { c, p -> vm.canCatchUp(c, p.start, p.stop) },
                hasReminder = { c, p -> vm.hasReminder(c, p) },
                onRest = { selection = it },
                // Past programmes on catch-up channels play from the start; ones still to come set a reminder;
                // anything else is the channel itself.
                onOk = { row, p ->
                    val t = System.currentTimeMillis()
                    when {
                        p != null && p.stop <= t && vm.canCatchUp(row.channel, p.start, p.stop) -> onCatchUp(row, p)
                        p != null && p.start > t -> vm.toggleReminder(row.channel, p)
                        else -> open(row)
                    }
                },
                onMenu = { menuFor = it },
                onCategories = {
                    panelReturn = it
                    panelOpen = true
                },
                modifier = Modifier.weight(1f),
            )
        }
    }

    // ------------------------------------------------------------ category panel
    androidx.compose.animation.AnimatedVisibility(
        visible = panelOpen,
        enter = androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(220)) { -it / 3 } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(180)),
        exit = androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(200)) { -it / 3 } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)),
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.horizontalGradient(0f to Color(0xF0000000), 0.45f to Color(0xA0000000), 1f to Color(0x30000000))),
            )
            Column(
                Modifier
                    .width(250.dp)
                    .fillMaxHeight()
                    .background(ZappColors.Panel.copy(alpha = 0.96f))
                    .padding(start = 18.dp, end = 14.dp, top = 18.dp, bottom = 16.dp)
                    .onPreviewKeyEvent { e ->
                        when (e.key) {
                            // Back again goes on, out of the guide, as from the categories in the channel list.
                            Key.Back -> {
                                if (e.type == KeyEventType.KeyUp) panelOpen = false
                                false
                            }
                            Key.DirectionRight -> {
                                if (e.type == KeyEventType.KeyDown) closePanel()
                                true
                            }
                            else -> false
                        }
                    }
                    .onFocusChanged { panelHasFocus = it.hasFocus }
                    // Focus stays in the panel while it's open.
                    .focusProperties { exit = { FocusRequester.Cancel } }
                    .focusGroup(),
            ) {
                Text("Categories", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp))
                Spacer(Modifier.height(4.dp))
                Text("OK to show it in the guide", color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(start = 12.dp))
                Spacer(Modifier.height(10.dp))
                CategoryList(
                    vm = vm,
                    categories = categories,
                    selectedId = scope.listId,
                    playlistId = scope.playlistId,
                    state = panelState,
                    selectedRequester = panelSelected,
                    modifier = Modifier.weight(1f),
                    onPick = { item ->
                        if (item.count == 0) {
                            vm.showToast("No channels in ${item.name}")
                        } else {
                            vm.selectCategory(item.id)
                            panelOpen = false
                            coroutines.launch {
                                listState.scrollToItem(0)
                                delay(60)
                                channelCells.requester(0)?.tryRequest()
                            }
                        }
                    },
                )
            }
        }
    }

    menuFor?.let { row -> ChannelMenu(vm, row, onMove = null, moveHint = null) { menuFor = null } }
    }
}

/**
 * The top of the guide: the picture (the channel you're on, playing if previews are on) and,
 * beside it, the programme: title, when, how far in, what it's about. The list's name sits top
 * right, with the guide's own few controls and key hints along the bottom.
 */
@Composable
private fun GuideHeader(
    vm: AppViewModel,
    playback: Playback?,
    selection: GuideSelection?,
    context: String,
    now: Long,
    timeFormat: java.text.DateFormat,
    okLabel: String,
    message: String?,
    liveOnly: Boolean,
    updated: Long,
    onLiveOnly: (Boolean) -> Unit,
    onUpdate: () -> Unit,
) {
    val dayFormat = remember { SimpleDateFormat("EEE d MMM", Locale.getDefault()) }
    val row = selection?.row
    val p = selection?.programme
    Row(
        Modifier
            .fillMaxWidth()
            .height(168.dp),
    ) {
        // The picture.
        Box(
            Modifier
                .fillMaxHeight()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            // The picture stays on the channel you chose while you look through others.
            val playing = playback?.channel?.takeIf { vm.settings.preview }
            val showingVideo = playing != null
            // Inside the curve: a few dp in from the edge, so the square picture fits the rounded box.
            if (playback != null && vm.settings.preview) PreviewVideo(playback, Modifier.fillMaxSize().padding(4.5.dp))
            if (!showingVideo) {
                Box(
                    Modifier
                        .fillMaxSize()
                        // Black first: the video's window is see-through, so the picture's edges stay as they were.
                        .background(Color.Black)
                        .background(Brush.linearGradient(listOf(ZappColors.Brand1.copy(alpha = 0.25f), ZappColors.Panel, ZappColors.Brand2.copy(alpha = 0.15f)))),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        p?.icon != null -> AsyncImage(model = p.icon, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        row != null -> LogoTile(url = row.channel.logo, fallback = row.channel.name, size = 56.dp)
                        else -> LogoMark(34.dp)
                    }
                }
            } else {
                if (playback?.buffering == true && playback.error == null) ZappLoader(20.dp)
                if (playing != null && row != null && playback?.isOn(row.channel) == false) {
                    Text(
                        "Playing: ${playing.name}",
                        color = Color.White,
                        fontSize = TextSize.Tag,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(10.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.6f))
                            .padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
            }
        }
        Spacer(Modifier.width(18.dp))
        // What you're on.
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    p?.title ?: row?.channel?.name ?: "TV guide",
                    fontSize = TextSize.Title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    context + if (updated > 0) "  ·  Updated ${timeFormat.format(updated)}" else "",
                    color = ZappColors.Faint,
                    fontSize = TextSize.Small,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.height(4.dp))
            if (p != null && row != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (p.start <= now && p.stop > now) {
                        LivePill()
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        "${row.channel.name}  ·  ${dayFormat.format(p.start)}, ${timeFormat.format(p.start)} – ${timeFormat.format(p.stop)}",
                        color = ZappColors.Dim,
                        fontSize = TextSize.Small,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (p.start <= now && p.stop > now) {
                        Spacer(Modifier.width(10.dp))
                        ProgressLine(progressOf(p.start, p.stop, now), Modifier.width(70.dp), thickness = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("${((p.stop - now) / 60_000).coerceAtLeast(1)} min left", color = ZappColors.Faint, fontSize = TextSize.Small, maxLines = 1)
                    }
                }
                if (row.channel.catchupDays > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "↺  Catch-up: watch anything from the last ${row.channel.catchupDays} days. Go left to a past programme (hold to go faster) and press OK.",
                        color = ZappColors.Signal,
                        fontSize = TextSize.Small,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                p.description?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = ZappColors.Dim, fontSize = TextSize.Small, lineHeight = 16.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(
                    if (row != null) "${row.channel.name}  ·  No guide information" else "Move onto a programme to see what it's about. OK on one that hasn't started sets a reminder.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    maxLines = 2,
                )
            }
            Spacer(Modifier.weight(1f))
            if (message != null) {
                Text(message, color = ZappColors.Live, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Segmented(
                    options = listOf("all" to "All channels", "live" to "On now only"),
                    value = if (liveOnly) "live" else "all",
                    onChange = { onLiveOnly(it == "live") },
                )
                ZButton(
                    text = if (vm.guideStatus != null) "Updating…" else "Update guide",
                    onClick = onUpdate,
                    style = ButtonStyle.Quiet,
                )
                Spacer(Modifier.weight(1f))
                KeyHint("OK", okLabel)
                Spacer(Modifier.width(4.dp))
                KeyHint("Back", "Categories")
            }
        }
    }
}

@Composable
private fun TimeRuler(windowStart: Long, gridWidth: Dp, dpPerMs: Float, now: Long, timeFormat: java.text.DateFormat) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(22.dp),
    ) {
        Box(Modifier.width(ChannelColumn + GridGap)) {
            val dayFormat = remember { SimpleDateFormat("EEE, d MMM", Locale.getDefault()) }
            Text(
                text = if (windowStart / 86_400_000L == now / 86_400_000L) "${dayFormat.format(now)}, ${timeFormat.format(now)}" else dayFormat.format(windowStart),
                color = ZappColors.Faint,
                fontSize = TextSize.Small,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        Box(Modifier.width(gridWidth)) {
            for (k in 0 until 4) {
                val t = windowStart + k * SLOT
                Text(
                    text = timeFormat.format(t),
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.offset(x = (k * SLOT * dpPerMs).dp + 4.dp),
                )
            }
        }
    }
}
