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
import androidx.compose.ui.input.key.nativeKeyEvent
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

private const val SLOT = 30 * 60_000L
private const val WINDOW = 4 * SLOT // two hours across the screen
private const val NEAR_EDGE = 10 * 60_000L
private val GuideRowHeight = 40.dp
private val ChannelColumn = 200.dp
private val GridGap = 8.dp

private fun floorSlot(t: Long) = t - Math.floorMod(t, SLOT)

private data class GuideFocus(val channelId: Long, val time: Long)

private data class GuideSelection(val row: ChannelRow, val programme: Programme?)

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

    // Channels with catch-up go back as far as the provider keeps them; the others two hours.
    val minStart = floorSlot(com.zapp.tv.data.CatchupGaps.oldest(com.zapp.tv.data.CatchupGaps.MOST_DAYS, now))
    val maxStart = floorSlot(now) + 44 * 2 * SLOT
    var windowStart by remember { mutableLongStateOf(floorSlot(System.currentTimeMillis())) }
    var pending by remember { mutableStateOf<GuideFocus?>(null) }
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

    LaunchedEffect(scope.playlistId, scope.listId, scope.country) { listState.scrollToItem(0) }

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
        val row = withTimeoutOrNull(4_000) {
            snapshotFlow { rows.peekOrNull(index) }.first { it != null }
        } ?: return@LaunchedEffect
        val t = System.currentTimeMillis()
        if (t < windowStart || t >= windowStart + WINDOW) windowStart = floorSlot(t)
        pending = GuideFocus(row.channel.id, t)
    }

    val categoryName = scope.title(categories)

    // Resting on a channel plays it in the picture at the top (Channel previews setting).
    LaunchedEffect(selection?.row?.channel?.streamUrl, vm.settings.preview) {
        val c = selection?.row?.channel ?: return@LaunchedEffect
        if (playback == null || !vm.settings.preview) return@LaunchedEffect
        delay(700)
        playback.play(c, preview = true)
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
            val okLabel = when {
                sel == null || selP == null -> "Watch"
                selP.stop <= now && vm.canCatchUp(sel.row.channel, selP.start, selP.stop) -> "Replay"
                selP.start > now -> if (vm.hasReminder(sel.row.channel, selP)) "Cancel reminder" else "Remind me"
                else -> "Watch"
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
            TimeRuler(windowStart, gridWidth, dpPerMs, now, timeFormat)
            Spacer(Modifier.height(6.dp))

            Box(Modifier.weight(1f)) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = PaddingValues(vertical = 2.dp),
                ) {
                    // Keyed by position (like the channel list): a reloading or changing list never pulls
                    // the row under the remote off the screen.
                    items(count = rows.itemCount, key = { it }) { index ->
                        val row = rows[index]
                        if (row == null) {
                            Spacer(
                                Modifier
                                    .fillMaxWidth()
                                    .height(GuideRowHeight),
                            )
                        } else {
                            GuideRow(
                                vm = vm,
                                row = row,
                                channelCellModifier = Modifier.rememberFocus(channelCells, index),
                                onChannelFocus = {},
                                onOpenCategories = {
                                    panelReturn = index
                                    panelOpen = true
                                },
                                onChannelMenu = { menuFor = row },
                                windowStart = windowStart,
                                minStart = if (row.channel.catchupDays > 0) floorSlot(com.zapp.tv.data.CatchupGaps.oldest(row.channel.catchupDays, now)) + SLOT else floorSlot(now) - 4 * SLOT,
                                maxStart = maxStart,
                                gridWidth = gridWidth,
                                dpPerMs = dpPerMs,
                                now = now,
                                timeFormat = timeFormat,
                                pending = pending,
                                onPendingDone = { pending = null },
                                onShift = { start, focus ->
                                    windowStart = start.coerceIn(minStart, maxStart)
                                    pending = focus
                                },
                                onSelect = { selection = it },
                                onWatch = onWatch,
                                onCatchUp = onCatchUp,
                            )
                        }
                    }
                }

                // "Now" line across the grid.
                if (now in windowStart until windowStart + WINDOW) {
                    val x = ChannelColumn + GridGap + ((now - windowStart) * dpPerMs).dp
                    // A soft glow in the theme's colours, with a sharp line through it.
                    Box(
                        Modifier
                            .offset(x = x - 14.dp)
                            .width(28.dp)
                            .fillMaxHeight()
                            .background(Brush.horizontalGradient(listOf(Color.Transparent, ZappColors.Brand1.copy(alpha = 0.22f), Color.Transparent))),
                    )
                    Box(
                        Modifier
                            .offset(x = x - 1.dp)
                            .width(2.dp)
                            .fillMaxHeight()
                            .background(Brush.verticalGradient(listOf(ZappColors.Brand1, ZappColors.Brand2))),
                    )
                    Box(
                        Modifier
                            .offset(x = x - 4.dp)
                            .size(8.dp)
                            .clip(RoundedCornerShape(50))
                            .background(ZappColors.Brand2),
                    )
                }
            }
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
                            Key.Back -> {
                                if (e.type == KeyEventType.KeyUp) closePanel()
                                true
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
            val showingVideo = playback != null && row != null && playback.isOn(row.channel) && vm.settings.preview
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
            } else if (playback?.buffering == true && playback.error == null) {
                ZappLoader(20.dp)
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
                KeyHint("‹", "Categories")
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

@Composable
private fun GuideRow(
    vm: AppViewModel,
    row: ChannelRow,
    channelCellModifier: Modifier,
    onChannelFocus: () -> Unit,
    onOpenCategories: () -> Unit,
    onChannelMenu: () -> Unit,
    windowStart: Long,
    minStart: Long,
    maxStart: Long,
    gridWidth: Dp,
    dpPerMs: Float,
    now: Long,
    timeFormat: java.text.DateFormat,
    pending: GuideFocus?,
    onPendingDone: () -> Unit,
    onShift: (Long, GuideFocus) -> Unit,
    onSelect: (GuideSelection) -> Unit,
    onWatch: (ChannelRow) -> Unit,
    onCatchUp: (ChannelRow, Programme) -> Unit,
) {
    val channel = row.channel
    val epgId = channel.epgId
    val programmes by produceState(emptyList<Programme>(), channel.playlistId, epgId, windowStart) {
        value = vm.guideProgrammes(channel, windowStart - 12 * SLOT, windowStart + WINDOW + 12 * SLOT)
    }
    val windowEnd = windowStart + WINDOW

    Row(
        Modifier
            .fillMaxWidth()
            .height(GuideRowHeight),
    ) {
        // Channel cell
        FocusSurface(
            onClick = { onWatch(row) },
            onLongClick = onChannelMenu,
            modifier = channelCellModifier
                .width(ChannelColumn)
                .fillMaxHeight()
                .onPreviewKeyEvent { e ->
                    // Left from the channel column opens the categories (instead of the sidebar).
                    if (e.key != Key.DirectionLeft) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown) onOpenCategories()
                    true
                },
            onFocusChange = {
                if (it) {
                    onChannelFocus()
                    onSelect(GuideSelection(row, null))
                }
            },
            shape = RoundedCornerShape(10.dp),
            restColor = ZappColors.Glass,
        ) { focused ->
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    channel.number.toString(),
                    color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint,
                    fontSize = TextSize.Label,
                    modifier = Modifier.width(30.dp),
                    maxLines = 1,
                )
                LogoTile(channel.logo, channel.name, 28.dp, onLight = focused)
                Spacer(Modifier.width(8.dp))
                Text(
                    channel.name,
                    color = if (focused) ZappColors.OnFocus else ZappColors.Text,
                    fontSize = TextSize.Small,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (channel.catchupDays > 0) {
                    Spacer(Modifier.width(5.dp))
                    CatchupMark(channel.catchupDays, focused)
                }
            }
        }

        Spacer(Modifier.width(GridGap))

        Box(
            Modifier
                .width(gridWidth)
                .fillMaxHeight(),
        ) {
            val visible = programmes.filter { it.stop > windowStart && it.start < windowEnd }
            if (visible.isEmpty()) {
                val requester = remember { FocusRequester() }
                // Always the same effect (never added or removed): a block that came and went here
                // rebuilt the cell just as it took focus, and the remote fell out of the guide.
                val mine = pending != null && pending.channelId == channel.id
                LaunchedEffect(if (mine) pending else null) {
                    if (mine) {
                        requester.tryRequest()
                        onPendingDone()
                    }
                }
                FocusSurface(
                    onClick = { onWatch(row) },
                    modifier = Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                        // In the past beside a channel with catch-up: Right comes back to now.
                        if (e.key != Key.DirectionRight || windowEnd > now) return@onPreviewKeyEvent false
                        if (e.type == KeyEventType.KeyDown) onShift(floorSlot(now), GuideFocus(channel.id, now))
                        true
                    },
                    focusRequester = requester,
                    onFocusChange = { if (it) onSelect(GuideSelection(row, null)) },
                    shape = RoundedCornerShape(10.dp),
                    focusScale = 1f,
                    restColor = Color(0x0AFFFFFF),
                ) { focused ->
                    Text(
                        text = if (epgId.isNullOrBlank()) "No guide for this channel" else "No information",
                        color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint,
                        fontSize = TextSize.Small,
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(horizontal = 12.dp),
                    )
                }
            } else {
                visible.forEach { p ->
                    key(p.id) {
                        val i = programmes.indexOf(p)
                        val from = maxOf(p.start, windowStart)
                        val to = minOf(p.stop, windowEnd)
                        val x = ((from - windowStart) * dpPerMs).dp
                        val w = (((to - from) * dpPerMs).dp - 3.dp).coerceAtLeast(3.dp)
                        val requester = remember { FocusRequester() }
                        val mine = pending != null && pending.channelId == channel.id && pending.time >= p.start && pending.time < p.stop
                        LaunchedEffect(if (mine) pending else null) {
                            if (mine) {
                                requester.tryRequest()
                                onPendingDone()
                            }
                        }
                        ProgrammeCell(
                            programme = p,
                            now = now,
                            timeFormat = timeFormat,
                            clippedLeft = p.start < windowStart,
                            requester = requester,
                            modifier = Modifier
                                .offset(x = x)
                                .width(w)
                                .fillMaxHeight()
                                .onPreviewKeyEvent { e ->
                                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    // Held, on a channel with catch-up: a screen (two hours) at a time through the past.
                                    if (channel.catchupDays > 0 && e.nativeKeyEvent.repeatCount >= 5 && (e.key == Key.DirectionLeft || (e.key == Key.DirectionRight && windowEnd < now))) {
                                        if (pending != null) return@onPreviewKeyEvent true
                                        val target = if (e.key == Key.DirectionLeft) maxOf(windowStart - WINDOW, minStart) else minOf(windowStart + WINDOW, floorSlot(now))
                                        if (target != windowStart) onShift(target, GuideFocus(channel.id, minOf(target + SLOT + 7 * 60_000L, now)))
                                        return@onPreviewKeyEvent true
                                    }
                                    when (e.key) {
                                        Key.DirectionRight -> {
                                            val next = programmes.getOrNull(i + 1)
                                            when {
                                                next == null -> {
                                                    if (p.stop > windowEnd && windowStart + SLOT <= maxStart) {
                                                        onShift(windowStart + SLOT, GuideFocus(channel.id, p.start))
                                                    }
                                                    true
                                                }
                                                next.start >= windowEnd - NEAR_EDGE -> {
                                                    val target = maxOf(floorSlot(next.start) - SLOT, windowStart + SLOT)
                                                    if (target <= maxStart) onShift(target, GuideFocus(channel.id, next.start))
                                                    true
                                                }
                                                else -> false
                                            }
                                        }
                                        Key.DirectionLeft -> {
                                            val prev = programmes.getOrNull(i - 1)
                                            when {
                                                prev == null -> {
                                                    if (p.start < windowStart && windowStart - SLOT >= minStart) {
                                                        onShift(windowStart - SLOT, GuideFocus(channel.id, p.start))
                                                        true
                                                    } else {
                                                        false
                                                    }
                                                }
                                                prev.stop <= windowStart + NEAR_EDGE -> {
                                                    val target = minOf(floorSlot(prev.start), windowStart - SLOT).coerceAtLeast(minStart)
                                                    if (target < windowStart && prev.stop > target) {
                                                        onShift(target, GuideFocus(channel.id, prev.start))
                                                        true
                                                    } else {
                                                        false
                                                    }
                                                }
                                                else -> false
                                            }
                                        }
                                        else -> false
                                    }
                                },
                            onFocus = { onSelect(GuideSelection(row, p)) },
                            // Finished programmes only: OK on the one on now watches it live (Start over is in the player).
                            replay = p.stop <= System.currentTimeMillis() && vm.canCatchUp(channel, p.start, p.stop),
                            reminder = vm.hasReminder(channel, p),
                            // Past programmes on catch-up channels play from the start; ones still to come set
                            // a reminder; anything else tunes in.
                            onClick = {
                                when {
                                    p.stop <= System.currentTimeMillis() && vm.canCatchUp(channel, p.start, p.stop) -> onCatchUp(row, p)
                                    p.start > System.currentTimeMillis() -> vm.toggleReminder(channel, p)
                                    else -> onWatch(row)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgrammeCell(
    programme: Programme,
    now: Long,
    timeFormat: java.text.DateFormat,
    clippedLeft: Boolean,
    requester: FocusRequester,
    modifier: Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    replay: Boolean = false,
    reminder: Boolean = false,
) {
    val airing = programme.start <= now && programme.stop > now
    val past = programme.stop <= now
    val sport = remember(programme.title) { looksLikeSport(programme.title) }
    FocusSurface(
        onClick = onClick,
        modifier = modifier,
        focusRequester = requester,
        onFocusChange = { if (it) onFocus() },
        shape = RoundedCornerShape(9.dp),
        focusScale = 1f,
        // On now: a touch of the theme's colour; sport: a touch of green.
        restColor = when {
            // Past, and watchable again on catch-up: tinted, so they stand out from the rest of the past.
            replay -> ZappColors.Signal.copy(alpha = 0.16f)
            sport -> if (airing) Color(0x3334D399) else Color(0x1A34D399)
            airing -> androidx.compose.ui.graphics.lerp(Color(0x24FFFFFF), ZappColors.Brand1.copy(alpha = 0.28f), 0.5f)
            else -> Color(0x10FFFFFF)
        },
    ) { focused ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = (if (clippedLeft) "‹ " else "") + (if (replay) "↺ " else "") + programme.title,
                color = when {
                    focused -> ZappColors.OnFocus
                    past && !replay -> ZappColors.Faint
                    else -> ZappColors.Text
                },
                fontSize = TextSize.Small,
                fontWeight = if (airing || focused) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (reminder) {
                    BellGlyph(if (focused) ZappColors.OnFocus else ZappColors.Brand2, 10.dp)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = timeFormat.format(programme.start) + if (replay) "  ·  ↺ Replay" else "",
                    color = if (focused) ZappColors.OnFocusDim else if (replay) ZappColors.Signal else ZappColors.Faint,
                    fontSize = TextSize.Label,
                    maxLines = 1,
                )
            }
        }
        if (airing && !focused) {
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth(progressOf(programme.start, programme.stop, now))
                    .height(2.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Brush.horizontalGradient(listOf(ZappColors.Brand1, ZappColors.Brand2))),
            )
        }
    }
}

private val SportWords = Regex(
    "\\b(v|vs)\\b|premier league|champions league|football|soccer|rugby|cricket|tennis|golf|formula 1|\\bf1\\b|grand prix|nfl|nba|mlb|nhl|boxing|ufc|darts|snooker|motogp|match of the day|sky sports|live:",
    RegexOption.IGNORE_CASE,
)

private fun looksLikeSport(title: String) = SportWords.containsMatchIn(title)
