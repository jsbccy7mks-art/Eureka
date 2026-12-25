package com.zapp.tv.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Up and Down in a long list of equal rows. Moving focus and letting the list follow makes the highlight drop a row and
 * be pulled back, on every press. Instead there is one highlight, the list's own: it stays where it is and the rows
 * move under it, one for a press, or at a steady speed (a little faster the longer) while held. Near the ends, where
 * the list can't move, the highlight does. The list itself must not scroll on focus ([NoAutoScroll]).
 */
class ListGlide(
    private val state: LazyListState,
    private val memory: FocusMemory,
    private val scope: CoroutineScope,
    pivot: Float,
) {
    /** Where the highlight rests, from the top of the list (whole pixels, as rows are). */
    private val pivotPx = pivot.roundToInt().toFloat()

    var on by mutableStateOf(false)
        private set
    /** The row with focus, or -1 when focus is elsewhere. */
    internal var current by mutableIntStateOf(-1)
    private var top by mutableFloatStateOf(0f)
    /** The row the highlight is on: the one going under it while the list runs. */
    private var under by mutableIntStateOf(-1)
    internal val row: Int get() = if (on) under else current

    private var held = false
    private var direction = 1
    private var goal = -1
    private var lastKey = 0L
    private var job: Job? = null

    /** From the list's own key handling, before anything else. True when it's been dealt with. */
    fun onKey(e: KeyEvent): Boolean {
        val way = when (e.key) {
            Key.DirectionDown -> 1
            Key.DirectionUp -> -1
            else -> {
                // Anything else is for the row you've landed on, which already has focus unless the list is running.
                val landed = goal >= 0 && memory.last == goal
                held = false
                return on && !landed
            }
        }
        if (e.type == KeyEventType.KeyUp) {
            held = false
            return on
        }
        if (e.type != KeyEventType.KeyDown) return on
        lastKey = System.nanoTime()
        val end = state.layoutInfo.totalItemsCount - 1
        val again = e.nativeKeyEvent.repeatCount > 0
        if (on) {
            if (again) {
                direction = way
                held = true
            } else if (goal >= 0) {
                direction = way
                goal = (goal + way).coerceIn(0, end)
                memory.requester(goal)?.tryRequest()
            }
            return true
        }
        val from = memory.last as? Int ?: return false
        if (state.layoutInfo.visibleItemsInfo.none { it.index == from }) return false
        // At the very end already: as usual (out of the list, if there's somewhere to go; not by holding).
        if ((way < 0 && from == 0) || (way > 0 && from >= end)) return again
        direction = way
        held = again
        goal = from + way
        under = goal
        job?.cancel()
        on = true
        job = scope.launch { run(from) }
        // Straight away, so OK right after is for the new row.
        memory.requester(goal)?.tryRequest()
        return true
    }

    private suspend fun run(from: Int) {
        try {
            var at = from.toFloat()
            place(at)
            state.scroll {
                var last = withFrameNanos { it }
                var ran = 0f
                while (true) {
                    val frame = withFrameNanos { it }
                    val dt = ((frame - last) / 1e9f).coerceIn(0f, 0.05f)
                    last = frame
                    val end = (state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                    // No word from the remote for a while (a lost key-up): the same as letting go.
                    if (held && System.nanoTime() - lastKey > LOST) held = false
                    if (held) {
                        goal = -1
                        ran += dt
                        at += direction * dt * (SLOW + (FAST - SLOW) * (ran / RAMP).coerceAtMost(1f))
                        at = at.coerceIn(0f, end.toFloat())
                    } else {
                        // On to the row that was pressed for, or the one it's nearly at.
                        if (goal < 0) goal = (at + direction * 0.35f).roundToInt()
                        goal = goal.coerceIn(0, end)
                        ran = 0f
                        val left = goal - at
                        at = if (abs(left) < 0.02f) goal.toFloat() else at + left * (dt * 18f).coerceAtMost(1f)
                        if (memory.last != goal) memory.requester(goal)?.tryRequest()
                    }
                    under = if (held) at.roundToInt() else goal
                    val y = place(at) ?: break
                    val off = y - pivotPx
                    val most = height * maxOf(dt * FAST * 1.6f, 0.05f)
                    val moved = if (abs(off) > 0.5f) scrollBy(off.coerceIn(-most, most)) else 0f
                    place(at)
                    if (!held && at == goal.toFloat() && (abs(off) <= 0.5f || abs(moved) < 0.5f)) break
                }
            }
            repeat(6) {
                if (goal < 0 || memory.last == goal) return
                memory.requester(goal)?.tryRequest()
                withFrameNanos { }
            }
        } finally {
            on = false
            held = false
        }
    }

    private var height = 0f

    /** Works out where row [at] (and a bit) is, from a row that's on screen. */
    private fun place(at: Float): Float? {
        val info = state.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.offset + it.size > 0 && it.offset < info.viewportEndOffset } ?: return null
        height = row.size.toFloat()
        top = row.offset + info.beforeContentPadding + (at - row.index) * (row.size + info.mainAxisItemSpacing)
        return top
    }

    /** Where the highlight is now, and how tall: null when focus isn't in the list. */
    internal fun highlight(): Pair<Float, Float>? {
        val info = state.layoutInfo
        val (y, h) = if (on) {
            top to height
        } else {
            val row = info.visibleItemsInfo.firstOrNull { it.index == current } ?: return null
            (row.offset + info.beforeContentPadding).toFloat() to row.size.toFloat()
        }
        // Rows sit on whole pixels; the highlight doesn't shake along with the rounding.
        return (if (abs(y - pivotPx) < 1.6f) pivotPx else y) to h
    }

    private companion object {
        // Rows a second, to begin with and after [RAMP] seconds.
        const val SLOW = 11f
        const val FAST = 26f
        const val RAMP = 2.2f
        const val LOST = 700_000_000L
    }
}

/** OK: a click on letting go, or a long click once held. */
private fun Modifier.okKeys(press: IntArray, click: () -> Unit, long: () -> Unit): Modifier = onKeyEvent { e ->
    if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) return@onKeyEvent false
    when (e.type) {
        KeyEventType.KeyDown -> {
            if (e.nativeKeyEvent.repeatCount == 0) press[0] = 1
            else if (press[0] == 1) {
                press[0] = 2
                long()
            }
            true
        }
        KeyEventType.KeyUp -> {
            val fire = press[0] == 1
            press[0] = 0
            if (fire) click()
            true
        }
        else -> false
    }
}

/** Draws the list's highlight, behind its rows. [side]: the list's padding left and right. */
fun Modifier.glideHighlight(glide: ListGlide, side: Dp, corner: Dp): Modifier = drawBehind {
    val (y, h) = glide.highlight() ?: return@drawBehind
    val x = side.toPx()
    val r = CornerRadius(corner.toPx() * LookState.corners)
    val at = Offset(x, y)
    val area = Size(size.width - 2 * x, h)
    drawRoundRect(ZappColors.Focus.copy(alpha = 0.20f), at, area, r)
    drawRoundRect(ZappColors.Focus.copy(alpha = 0.85f), at, area, r, style = Stroke(1.5.dp.toPx()))
}

/**
 * A row of a [ListGlide] list. It looks the same with and without focus (the highlight is the list's), so moving
 * through the list redraws no rows at all.
 */
@Composable
fun ListRow(
    index: Int,
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: () -> Unit,
    focusRequester: FocusRequester,
    onFocus: () -> Unit,
    glide: ListGlide,
    corner: Dp = 11.dp,
    restColor: Color = Color.Transparent,
    content: @Composable BoxScope.() -> Unit,
) {
    val click by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLongClick)
    val focus by rememberUpdatedState(onFocus)
    // 0: up, 1: OK is down, 2: held long enough.
    val press = remember { IntArray(1) }
    val has = remember { BooleanArray(1) }
    Box(
        modifier
            .trackedFocusRequester(focusRequester)
            .onFocusChanged {
                if (it.isFocused != has[0]) {
                    has[0] = it.isFocused
                    press[0] = 0
                    if (it.isFocused) {
                        glide.current = index
                        focus()
                    } else if (glide.current == index) {
                        glide.current = -1
                    }
                }
            }
            .okKeys(press, { click() }, { long() })
            .focusable()
            .pointerInput(Unit) { detectTapGestures(onTap = { click() }, onLongPress = { long() }) }
            .drawBehind { if (restColor != Color.Transparent) drawRoundRect(restColor, cornerRadius = CornerRadius(corner.toPx() * LookState.corners)) },
        content = content,
    )
}
