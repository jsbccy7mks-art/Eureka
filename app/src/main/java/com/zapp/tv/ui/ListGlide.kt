package com.zapp.tv.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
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
 * Up or Down held in a long list of equal rows. Moving focus a row at a time makes the highlight jump ahead and the
 * list catch up, over and over. Instead the highlight stays where it is and the list runs under it at a steady speed,
 * a little faster the longer it's held; letting go settles on a row, which then takes focus. Single presses are the
 * list's own.
 */
class ListGlide(
    private val state: LazyListState,
    private val memory: FocusMemory,
    private val scope: CoroutineScope,
    /** Where the highlight rests, from the top of the list. */
    private val pivotPx: Float,
) {
    /** The highlight is the list's own (drawn by [glideHighlight]); the row with focus doesn't show it. */
    var on by mutableStateOf(false)
        private set
    internal var top by mutableFloatStateOf(0f)
        private set
    internal var rowHeight by mutableFloatStateOf(0f)
        private set

    private var held = false
    private var direction = 1
    private var more = 0
    private var lastKey = 0L
    private var job: Job? = null

    /** From the list's own key handling, before anything else. True when it's been dealt with. */
    fun onKey(e: KeyEvent): Boolean {
        val way = when (e.key) {
            Key.DirectionDown -> 1
            Key.DirectionUp -> -1
            else -> {
                // Anything else while it runs: it settles first.
                held = false
                return on
            }
        }
        if (e.type == KeyEventType.KeyUp) {
            held = false
            return on
        }
        if (e.type != KeyEventType.KeyDown) return on
        lastKey = System.nanoTime()
        if (on) {
            if (e.nativeKeyEvent.repeatCount == 0) more += way else if (way == direction) held = true
            return true
        }
        if (e.nativeKeyEvent.repeatCount == 0) return false
        val from = memory.last as? Int ?: return false
        if (state.layoutInfo.visibleItemsInfo.none { it.index == from }) return false
        // At the very end already: as usual.
        if ((way < 0 && from == 0) || (way > 0 && from >= state.layoutInfo.totalItemsCount - 1)) return false
        direction = way
        held = true
        more = 0
        job?.cancel()
        job = scope.launch { run(from) }
        return true
    }

    private suspend fun run(from: Int) {
        try {
            var at = from.toFloat()
            place(at)
            on = true
            state.scroll {
                var last = withFrameNanos { it }
                var ran = 0f
                var goal = -1
                while (true) {
                    val frame = withFrameNanos { it }
                    val dt = ((frame - last) / 1e9f).coerceIn(0f, 0.05f)
                    last = frame
                    val end = (state.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                    // No word from the remote for a while (a lost key-up): the same as letting go.
                    if (held && System.nanoTime() - lastKey > LOST) held = false
                    if (held && goal < 0) {
                        ran += dt
                        at += direction * dt * (SLOW + (FAST - SLOW) * (ran / RAMP).coerceAtMost(1f))
                        at = at.coerceIn(0f, end.toFloat())
                    } else {
                        // Settling: on to the row it's nearly at, and any presses since.
                        if (goal < 0) goal = (at + direction * 0.35f).roundToInt()
                        goal = (goal + more).coerceIn(0, end)
                        more = 0
                        val left = goal - at
                        at = if (abs(left) < 0.02f) goal.toFloat() else at + left * (dt * 20f).coerceAtMost(1f)
                    }
                    val y = place(at) ?: break
                    val off = y - pivotPx
                    val most = rowHeight * maxOf(dt * FAST * 1.6f, 0.05f)
                    val moved = if (abs(off) > 0.5f) scrollBy(off.coerceIn(-most, most)) else 0f
                    place(at)
                    if (goal >= 0 && at == goal.toFloat() && (abs(off) <= 0.5f || abs(moved) < 0.5f)) break
                }
            }
            val to = at.roundToInt()
            repeat(6) {
                memory.requester(to)?.tryRequest()
                withFrameNanos { }
                if (memory.last == to) return
            }
        } finally {
            on = false
            held = false
        }
    }

    /** Works out where row [at] (and a bit) is, from a row that's on screen. */
    private fun place(at: Float): Float? {
        val info = state.layoutInfo
        val row = info.visibleItemsInfo.firstOrNull { it.offset + it.size > 0 && it.offset < info.viewportEndOffset } ?: return null
        rowHeight = row.size.toFloat()
        top = row.offset + info.beforeContentPadding + (at - row.index) * (row.size + info.mainAxisItemSpacing)
        return top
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

/** Draws the highlight of a list that's gliding, behind its rows. [side]: the list's padding left and right. */
fun Modifier.glideHighlight(glide: ListGlide, side: Dp, corner: Dp): Modifier = drawBehind {
    if (!glide.on) return@drawBehind
    val x = side.toPx()
    val r = CornerRadius(corner.toPx() * LookState.corners)
    val at = Offset(x, glide.top)
    val area = Size(size.width - 2 * x, glide.rowHeight)
    drawRoundRect(ZappColors.Focus.copy(alpha = 0.20f), at, area, r)
    drawRoundRect(ZappColors.Focus.copy(alpha = 0.85f), at, area, r, style = Stroke(1.5.dp.toPx()))
}

/**
 * A row of a long list: [FocusSurface] with nothing that moves. It fills with colour the moment it has focus. Several
 * new ones appear every second while a list runs, so what each costs to make is what decides how smooth that is.
 */
@Composable
fun ListRow(
    onClick: () -> Unit,
    modifier: Modifier,
    onLongClick: () -> Unit,
    focusRequester: FocusRequester,
    onFocus: () -> Unit,
    glide: ListGlide,
    corner: Dp = 11.dp,
    restColor: Color = Color.Transparent,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val click by rememberUpdatedState(onClick)
    val long by rememberUpdatedState(onLongClick)
    val focus by rememberUpdatedState(onFocus)
    // 0: up, 1: OK is down, 2: held long enough.
    val press = remember { IntArray(1) }
    // Only the row with focus looks at the glide, so starting and stopping redraws one row.
    val lit = focused && !glide.on
    val fill = if (lit) ZappColors.Focus else restColor
    Box(
        modifier
            .trackedFocusRequester(focusRequester)
            .onFocusChanged {
                if (it.isFocused != focused) {
                    focused = it.isFocused
                    press[0] = 0
                    if (it.isFocused) focus()
                }
            }
            .okKeys(press, { click() }, { long() })
            .focusable()
            .pointerInput(Unit) { detectTapGestures(onTap = { click() }, onLongPress = { long() }) }
            .drawBehind { if (fill != Color.Transparent) drawRoundRect(fill, cornerRadius = CornerRadius(corner.toPx() * LookState.corners)) },
    ) {
        content(lit)
    }
}
