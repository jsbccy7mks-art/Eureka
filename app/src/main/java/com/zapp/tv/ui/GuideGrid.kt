@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.zapp.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zapp.tv.data.CatchupGaps
import com.zapp.tv.data.Channel
import com.zapp.tv.data.ChannelRow
import com.zapp.tv.data.Programme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

internal const val SLOT = 30 * 60_000L
internal const val WINDOW = 4 * SLOT // two hours across the screen
private const val NEAR_EDGE = 10 * 60_000L
internal val GuideRowHeight = 40.dp
private val RowGap = 4.dp
internal val ChannelColumn = 200.dp
internal val GridGap = 8.dp
/** Where the highlight rests: two rows down. */
internal val GuidePivot = 2.dp + (GuideRowHeight + RowGap) * 2

internal fun floorSlot(t: Long) = t - Math.floorMod(t, SLOT)

/** What the remote is on in the guide: a channel, and one of its programmes (null: the channel itself, or nothing listed). */
internal data class GuideSelection(val row: ChannelRow, val programme: Programme?)

/**
 * Where you are in the guide, apart from the row: the two hours on screen, and a moment in them. Going up and down
 * keeps the moment, so on what's on now you stay on what's on now, whatever the programmes' lengths. (It used to be
 * whichever block was nearest, which could be the next programme.)
 */
internal class GuideCursor(now: Long) {
    var windowStart by mutableLongStateOf(floorSlot(now))
        private set
    /** On the channel's name rather than on a programme. */
    var channels by mutableStateOf(false)
    private var live by mutableStateOf(true)
    private var moment by mutableLongStateOf(now)

    val windowEnd: Long get() = windowStart + WINDOW

    fun showsNow(now: Long): Boolean = now >= windowStart && now < windowEnd

    fun toNow(now: Long) {
        windowStart = floorSlot(now)
        live = true
        moment = now
    }

    /** The programme of [list] you're on: the one on at the moment, or the nearest there is on screen. */
    fun pick(list: List<Programme>, now: Long): Programme? {
        val t = (if (live) now else moment).coerceIn(windowStart, windowEnd - 1)
        val shown = list.filter { it.stop > windowStart && it.start < windowEnd }
        return shown.lastOrNull { it.start <= t && it.stop > t } ?: shown.minByOrNull { if (it.start > t) it.start - t else t - it.stop }
    }

    /** Onto [p]. A little way into it, so the rows above and below that start a few minutes apart line up with it. */
    private fun onto(p: Programme, list: List<Programme>, now: Long) {
        live = p.start <= now && p.stop > now && showsNow(now)
        val from = maxOf(p.start, windowStart)
        val to = minOf(p.stop, windowEnd)
        val next = list.firstOrNull { it.start > from }?.start ?: Long.MAX_VALUE
        moment = from + minOf((to - from) / 2, 10 * 60_000L, (next - from) / 2).coerceAtLeast(0)
    }

    fun right(list: List<Programme>, now: Long, maxStart: Long) {
        val p = pick(list, now)
        val next = p?.let { list.firstOrNull { n -> n.start > p.start } }
        when {
            p == null || (next == null && p.stop <= windowEnd) -> if (windowEnd <= now) toNow(now)
            next == null -> if (windowStart + SLOT <= maxStart) {
                windowStart += SLOT
                onto(p, list, now)
            }
            next.start >= windowEnd - NEAR_EDGE -> {
                val to = maxOf(floorSlot(next.start) - SLOT, windowStart + SLOT)
                if (to <= maxStart) {
                    windowStart = to
                    onto(next, list, now)
                }
            }
            else -> onto(next, list, now)
        }
    }

    /** False when there's nothing further left: the channel's name is next. */
    fun left(list: List<Programme>, now: Long, minStart: Long): Boolean {
        val p = pick(list, now) ?: return false
        val prev = list.lastOrNull { it.start < p.start }
        if (prev == null) {
            if (p.start >= windowStart || windowStart - SLOT < minStart) return false
            windowStart -= SLOT
            onto(p, list, now)
            return true
        }
        if (prev.stop <= windowStart + NEAR_EDGE) {
            val to = minOf(floorSlot(prev.start), windowStart - SLOT).coerceAtLeast(minStart)
            if (to >= windowStart || prev.stop <= to) return false
            windowStart = to
        }
        onto(prev, list, now)
        return true
    }

    /** Held on a channel with catch-up: a screen at a time through the past, and back to now. */
    fun leap(way: Int, now: Long, minStart: Long) {
        val to = if (way < 0) maxOf(windowStart - WINDOW, minStart) else minOf(windowStart + WINDOW, floorSlot(now))
        if (to == windowStart) return
        if (to == floorSlot(now)) {
            toNow(now)
        } else {
            windowStart = to
            live = false
            moment = to + WINDOW / 2
        }
    }

    companion object {
        /** [list] with something to be on at [now]: a gap in the listings there is a block of its own. */
        fun withNow(list: List<Programme>, playlistId: Long, from: Long, to: Long, now: Long): List<Programme> {
            if (list.isEmpty() || now < from || now >= to || list.any { it.start <= now && it.stop > now }) return list
            if (list.none { it.stop > from && it.start < to }) return list
            val start = maxOf(from, list.filter { it.stop <= now }.maxOfOrNull { it.stop } ?: from)
            val stop = minOf(to, list.filter { it.start > now }.minOfOrNull { it.start } ?: to)
            val gap = Programme(id = -start, playlistId = playlistId, channelEpgId = "", start = start, stop = stop, title = "No information", description = null)
            return (list + gap).sortedBy { it.start }
        }
    }
}

/** A row as it's drawn: its channel, and its programmes once they're read. */
private class GuideLine(val row: ChannelRow, val programmes: List<Programme>?)

/**
 * The guide's rows. Focus is on a whole row, and [cursor] says where along it you are; the one highlight is drawn over
 * the rows. So a programme arriving late, or the two hours moving on, never takes focus away, and up and down work as
 * in the channel list: the highlight stays still and the rows move under it ([ListGlide]).
 */
@Composable
internal fun GuideGrid(
    count: Int,
    rowAt: @Composable (Int) -> ChannelRow?,
    load: suspend (Channel, Long, Long) -> List<Programme>,
    cursor: GuideCursor,
    state: LazyListState,
    memory: FocusMemory,
    glide: ListGlide,
    now: Long,
    timeFormat: java.text.DateFormat,
    gridWidth: Dp,
    canReplay: (Channel, Programme) -> Boolean,
    hasReminder: (Channel, Programme) -> Boolean,
    /** What you've come to rest on (not every row passed on the way). */
    onRest: (GuideSelection) -> Unit,
    onOk: (ChannelRow, Programme?) -> Unit,
    onMenu: (ChannelRow) -> Unit,
    /** Back, or Left from the channels' names, with the row you were on. */
    onCategories: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lines = remember { mutableStateMapOf<Int, GuideLine>() }
    val time by rememberUpdatedState(now)
    val rest by rememberUpdatedState(onRest)
    val dpPerMs = gridWidth.value / WINDOW

    fun selected(index: Int): GuideSelection? {
        val line = lines[index] ?: return null
        return GuideSelection(line.row, if (cursor.channels) null else line.programmes?.let { cursor.pick(it, time) })
    }

    LaunchedEffect(Unit) {
        var any = false
        snapshotFlow { selected(glide.current) }.collectLatest { s ->
            if (s == null) return@collectLatest
            if (any) {
                delay(120)
                while (Motion.held) delay(60)
            }
            any = true
            rest(s)
        }
    }

    fun side(way: Int, repeat: Int) {
        val index = glide.current
        val line = lines[index] ?: return
        val list = line.programmes ?: return
        val days = line.row.channel.catchupDays
        val oldest = if (days > 0) floorSlot(CatchupGaps.oldest(days, time)) + SLOT else floorSlot(time) - 4 * SLOT
        if (cursor.channels) {
            if (way > 0) cursor.channels = false else if (repeat == 0) onCategories(index)
            return
        }
        if (days > 0 && repeat >= 5 && (way < 0 || cursor.windowEnd < time)) {
            // Every other repeat: slow enough to see the hours go by.
            if (repeat % 2 == 1) cursor.leap(way, time, oldest)
            return
        }
        if (way > 0) cursor.right(list, time, floorSlot(time) + 44 * 2 * SLOT)
        else if (!cursor.left(list, time, oldest) && repeat == 0) cursor.channels = true
    }

    Box(modifier) {
        NoAutoScroll {
            LazyColumn(
                state = state,
                modifier = Modifier
                    .fillMaxSize()
                    .restoreFocus(memory)
                    .onPreviewKeyEvent { e ->
                        if (glide.onKey(e)) return@onPreviewKeyEvent true
                        when (e.key) {
                            Key.DirectionLeft, Key.DirectionRight -> {
                                if (e.type == KeyEventType.KeyDown) side(if (e.key == Key.DirectionLeft) -1 else 1, e.nativeKeyEvent.repeatCount)
                                true
                            }
                            // Back: to now if you've gone elsewhere, else the categories (as in the channel list).
                            Key.Back -> {
                                if (e.type == KeyEventType.KeyUp) {
                                    if (cursor.showsNow(time)) onCategories(glide.current) else cursor.toNow(time)
                                }
                                true
                            }
                            else -> false
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(RowGap),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                // Keyed by position (like the channel list): a reloading or changing list never pulls
                // the row under the remote off the screen.
                items(count = count, key = { it }) { index ->
                    val row = rowAt(index)
                    val requester = remember { FocusRequester() }
                    ListRow(
                        index = index,
                        onClick = { selected(index)?.let { onOk(it.row, it.programme) } },
                        onLongClick = { lines[index]?.let { onMenu(it.row) } },
                        modifier = Modifier.rememberFocus(memory, index).fillMaxWidth().height(GuideRowHeight),
                        focusRequester = requester,
                        onFocus = {},
                        glide = glide,
                    ) {
                        if (row != null) GuideLineContent(index, row, load, lines, cursor.windowStart, now, timeFormat, gridWidth, dpPerMs, canReplay, hasReminder)
                    }
                }
            }
        }

        // "Now" line across the grid.
        if (cursor.showsNow(now)) {
            val x = ChannelColumn + GridGap + ((now - cursor.windowStart) * dpPerMs).dp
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

        GuideHighlight(cursor, glide, lines, now, gridWidth, dpPerMs)
    }
}

/** The highlight: at the glide's height, as wide as what you're on, sliding along when that changes. */
@Composable
private fun GuideHighlight(cursor: GuideCursor, glide: ListGlide, lines: Map<Int, GuideLine>, now: Long, gridWidth: Dp, dpPerMs: Float) {
    val gridX = (ChannelColumn + GridGap).value
    val time by rememberUpdatedState(now)
    // Left edge and width in dp; null while the row's programmes are still being read (it stays as it was).
    val spot by remember(gridWidth) {
        derivedStateOf {
            if (cursor.channels) return@derivedStateOf 0f to ChannelColumn.value
            val list = lines[glide.row]?.programmes ?: return@derivedStateOf null
            val p = cursor.pick(list, time) ?: return@derivedStateOf gridX to gridWidth.value
            val from = maxOf(p.start, cursor.windowStart)
            val to = minOf(p.stop, cursor.windowEnd)
            gridX + (from - cursor.windowStart) * dpPerMs to ((to - from) * dpPerMs - 3f).coerceAtLeast(3f)
        }
    }
    val last = remember { arrayOf(gridX to gridWidth.value) }
    spot?.let { last[0] = it }
    val x by animateFloatAsState(last[0].first, tween(110), label = "x")
    val w by animateFloatAsState(last[0].second, tween(110), label = "w")
    Box(
        Modifier.fillMaxSize().drawBehind {
            val (y, h) = glide.highlight() ?: return@drawBehind
            val at = Offset(x.dp.toPx(), y)
            val area = Size(w.dp.toPx(), h)
            val r = CornerRadius(9.dp.toPx() * LookState.corners)
            drawRoundRect(ZappColors.Focus.copy(alpha = 0.20f), at, area, r)
            drawRoundRect(ZappColors.Focus.copy(alpha = 0.9f), at, area, r, style = Stroke(1.5.dp.toPx()))
        },
    )
}

@Composable
private fun GuideLineContent(
    index: Int,
    row: ChannelRow,
    load: suspend (Channel, Long, Long) -> List<Programme>,
    lines: MutableMap<Int, GuideLine>,
    windowStart: Long,
    now: Long,
    timeFormat: java.text.DateFormat,
    gridWidth: Dp,
    dpPerMs: Float,
    canReplay: (Channel, Programme) -> Boolean,
    hasReminder: (Channel, Programme) -> Boolean,
) {
    val channel = row.channel
    val windowEnd = windowStart + WINDOW
    var read by remember(channel.streamUrl) { mutableStateOf<List<Programme>?>(null) }
    LaunchedEffect(channel.streamUrl, channel.epgId, windowStart) {
        read = load(channel, windowStart - 12 * SLOT, windowEnd + 12 * SLOT)
    }
    val programmes = remember(read, windowStart, now) { read?.let { GuideCursor.withNow(it, channel.playlistId, windowStart, windowEnd, now) } }
    SideEffect {
        val had = lines[index]
        if (had == null || had.row !== row || had.programmes !== programmes) lines[index] = GuideLine(row, programmes)
    }
    DisposableEffect(index) { onDispose { lines.remove(index) } }

    Row(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .width(ChannelColumn)
                .fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .background(ZappColors.Glass)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(channel.number.toString(), color = ZappColors.Faint, fontSize = TextSize.Label, modifier = Modifier.width(30.dp), maxLines = 1)
            LogoTile(channel.logo, channel.name, 28.dp, quick = true)
            Spacer(Modifier.width(8.dp))
            Text(
                channel.name,
                color = ZappColors.Text,
                fontSize = TextSize.Small,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (channel.catchupDays > 0) {
                Spacer(Modifier.width(5.dp))
                CatchupMark(channel.catchupDays, false)
            }
        }
        Spacer(Modifier.width(GridGap))
        Box(Modifier.width(gridWidth).fillMaxHeight()) {
            val shown = programmes.orEmpty().filter { it.stop > windowStart && it.start < windowEnd }
            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize().background(Color(0x0AFFFFFF), RoundedCornerShape(10.dp))) {
                    if (programmes != null) {
                        Text(
                            text = if (channel.epgId.isNullOrBlank()) "No guide for this channel" else "No information",
                            color = ZappColors.Faint,
                            fontSize = TextSize.Small,
                            modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = 12.dp),
                        )
                    }
                }
            }
            shown.forEach { p ->
                key(p.id) {
                    val from = maxOf(p.start, windowStart)
                    val to = minOf(p.stop, windowEnd)
                    ProgrammeCell(
                        programme = p,
                        now = now,
                        timeFormat = timeFormat,
                        clippedLeft = p.start < windowStart,
                        // Finished programmes only: OK on the one on now watches it live (Start over is in the player).
                        replay = p.stop <= now && canReplay(channel, p),
                        reminder = hasReminder(channel, p),
                        modifier = Modifier
                            .offset(x = ((from - windowStart) * dpPerMs).dp)
                            .width((((to - from) * dpPerMs).dp - 3.dp).coerceAtLeast(3.dp))
                            .fillMaxHeight(),
                    )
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
    replay: Boolean,
    reminder: Boolean,
    modifier: Modifier,
) {
    val airing = programme.start <= now && programme.stop > now
    val past = programme.stop <= now
    val sport = remember(programme.title) { looksLikeSport(programme.title) }
    Box(
        modifier.background(
            // On now: a touch of the theme's colour; sport: a touch of green.
            when {
                // Past, and watchable again on catch-up: tinted, so they stand out from the rest of the past.
                replay -> ZappColors.Signal.copy(alpha = 0.16f)
                sport -> if (airing) Color(0x3334D399) else Color(0x1A34D399)
                airing -> androidx.compose.ui.graphics.lerp(Color(0x24FFFFFF), ZappColors.Brand1.copy(alpha = 0.28f), 0.5f)
                else -> Color(0x10FFFFFF)
            },
            RoundedCornerShape(9.dp),
        ),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = (if (clippedLeft) "‹ " else "") + (if (replay) "↺ " else "") + programme.title,
                color = if (past && !replay) ZappColors.Faint else ZappColors.Text,
                fontSize = TextSize.Small,
                fontWeight = if (airing) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (reminder) {
                    BellGlyph(ZappColors.Brand2, 10.dp)
                    Spacer(Modifier.width(4.dp))
                }
                Text(
                    text = timeFormat.format(programme.start) + if (replay) "  ·  ↺ Replay" else "",
                    color = if (replay) ZappColors.Signal else ZappColors.Faint,
                    fontSize = TextSize.Label,
                    maxLines = 1,
                )
            }
        }
        if (airing) {
            ProgressLine(
                progressOf(programme.start, programme.stop, now),
                Modifier.align(Alignment.BottomStart).fillMaxWidth(),
                track = Color.Transparent,
                thickness = 2.dp,
            )
        }
    }
}

private val SportWords = Regex(
    "\\b(v|vs)\\b|premier league|champions league|football|soccer|rugby|cricket|tennis|golf|formula 1|\\bf1\\b|grand prix|nfl|nba|mlb|nhl|boxing|ufc|darts|snooker|motogp|match of the day|sky sports|live:",
    RegexOption.IGNORE_CASE,
)

private fun looksLikeSport(title: String) = SportWords.containsMatchIn(title)
