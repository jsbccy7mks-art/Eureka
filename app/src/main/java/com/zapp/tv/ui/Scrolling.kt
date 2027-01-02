@file:OptIn(ExperimentalFoundationApi::class)

package com.zapp.tv.ui

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlinx.coroutines.launch

// Quick off the mark and settles without a long slow tail, so moving feels direct.
private val TvEasing = CubicBezierEasing(0.25f, 0.9f, 0.3f, 1f)

/**
 * TV-style scrolling: the focused item glides to a fixed spot ([pivot] from the start of the list)
 * instead of the list jumping only when focus reaches the edge. Near the ends the list stops and
 * focus moves on by itself, as on Google TV.
 */
private class PivotSpec(pivot: Float, private val stillAtTop: (() -> Boolean)?) : BringIntoViewSpec {
    // Lists rest on whole pixels, so the highlight does too.
    private val pivotPx = kotlin.math.round(pivot)
    override val scrollAnimationSpec: AnimationSpec<Float>
        get() = if (Motion.held) tween(durationMillis = 130, easing = androidx.compose.animation.core.LinearEasing) else tween(durationMillis = 170, easing = TvEasing)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // While the page is at its top, things already well in view (the header, its buttons) leave it still.
        if (stillAtTop?.invoke() == true && offset >= 0f && offset + size <= containerSize * 0.8f) return 0f
        // Things bigger than the window (or nearly) just line up with the pivot.
        return offset - pivotPx
    }
}

@Composable
fun PivotScrolling(pivot: Dp, stillAtTop: (() -> Boolean)? = null, content: @Composable () -> Unit) {
    val px = with(LocalDensity.current) { pivot.toPx() }
    val spec = remember(px) { PivotSpec(px, stillAtTop) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * Rows: focus walks freely across the cards on screen until it's about halfway along (plus
 * [furtherPx] more); from there the row slides and focus stays at that point, so upcoming
 * cards are always in view. Going back, focus walks back to the first card's place before the row
 * slides the other way. At either end the row stops, so focus walks the rest of the way to the
 * first or last card.
 */
private class RowSpec(start: Float, private val middle: Float, private val furtherPx: Float) : BringIntoViewSpec {
    private val startPx = kotlin.math.round(start)
    override val scrollAnimationSpec: AnimationSpec<Float>
        get() = if (Motion.held) tween(durationMillis = 130, easing = androidx.compose.animation.core.LinearEasing) else tween(durationMillis = 160, easing = TvEasing)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        // Never so far along that less than half of the next card shows.
        val further = minOf(furtherPx, containerSize - size * 1.5f - (containerSize * middle - size / 2f))
        val farthest = kotlin.math.round(maxOf(startPx, containerSize * middle - size / 2f + further.coerceAtLeast(0f)))
        return when {
            offset < startPx -> offset - startPx
            offset > farthest -> offset - farthest
            else -> 0f
        }
    }
}

/**
 * For horizontal rows; [start] is where the first card sits (the row's start padding). Home's rows
 * pass one card's step (card and gap) as [further], so focus goes one card further before they slide.
 */
@Composable
fun RowScrolling(start: Dp, middle: Float = 0.5f, further: Dp = 0.dp, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val px = with(density) { start.toPx() }
    val furtherPx = with(density) { further.toPx() }
    val spec = remember(px, middle, furtherPx) { RowSpec(px, middle, furtherPx) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/** A scroller that doesn't move by itself when focus changes; the screen scrolls it on purpose. */
private object NoScrollSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

@Composable
fun NoAutoScroll(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides NoScrollSpec, content = content)
}

/** Scroll only as far as needed to show the focused item (for short lists such as season tabs). */
private object MinimalSpec : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 160, easing = TvEasing)
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val end = offset + size
        return when {
            offset >= 0 && end <= containerSize -> 0f
            offset < 0 -> offset
            else -> end - containerSize
        }
    }
}

@Composable
fun MinimalScrolling(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBringIntoViewSpec provides MinimalSpec, content = content)
}

/**
 * What every list does that doesn't say otherwise: the item you're on goes to just under a third of the way along (as
 * Android TV has it), at the speed of all the others.
 */
internal object TvSpec : BringIntoViewSpec {
    override val scrollAnimationSpec: AnimationSpec<Float>
        get() = if (Motion.held) tween(durationMillis = 130, easing = androidx.compose.animation.core.LinearEasing) else tween(durationMillis = 170, easing = TvEasing)

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val rest = containerSize * 0.3f
        // Too big to show whole from there: as low as shows all of it.
        val at = if (size <= containerSize && containerSize - rest < size) containerSize - size else rest
        return offset - kotlin.math.round(at)
    }
}

/** Hide everything above [line] (it stays laid out and focusable, just invisible). */
fun Modifier.fadeAbove(line: Dp): Modifier = drawWithContent {
    // A plain clip: much cheaper than a blended mask, and a clean edge.
    // Only the top edge is cut; the sides and bottom are left open so focus glows aren't clipped.
    val big = 200.dp.toPx()
    clipRect(left = -big, top = line.toPx(), right = size.width + big, bottom = size.height + big) { this@drawWithContent.drawContent() }
}

/** Hide everything left of [line]; the right edge fades softly (see [softRightEdge]). */
fun Modifier.fadeLeftOf(line: Dp): Modifier = this.softRightEdge().drawWithContent {
    // Only the left edge is cut; above and below stay open so a focused card's glow isn't sliced off.
    val big = 200.dp.toPx()
    // A little room left of the line so the first card's focus glow isn't cut off (less than the gap
    // between cards, so the card before it stays hidden).
    clipRect(left = line.toPx() - 9.dp.toPx(), top = -big, right = size.width + big, bottom = size.height + big) { this@drawWithContent.drawContent() }
}

/**
 * Cards running off the right of the screen fade out over the last [width] instead of being cut
 * off. Only that strip is blended (a small layer, not the whole row); above and below stay open so
 * focus glows aren't clipped. Off in Performance mode.
 */
fun Modifier.softRightEdge(width: Dp = 110.dp): Modifier = drawWithContent {
    if (FocusStyle.lite) {
        drawContent()
        return@drawWithContent
    }
    // (As much room as a glow needs and no more: every row has one of these, and the whole of it is drawn twice over.)
    val big = 44.dp.toPx()
    val w = width.toPx().coerceAtMost(size.width)
    val start = size.width - w
    // Everything left of the strip as normal.
    clipRect(left = -big, top = -big, right = start, bottom = size.height + big) { this@drawWithContent.drawContent() }
    // The strip on its own layer, faded towards the edge on a smooth curve.
    val bounds = androidx.compose.ui.geometry.Rect(start, -big, size.width + big, size.height + big)
    val canvas = drawContext.canvas
    canvas.saveLayer(bounds, androidx.compose.ui.graphics.Paint())
    clipRect(left = start, top = -big, right = size.width + big, bottom = size.height + big) { this@drawWithContent.drawContent() }
    drawRect(
        Brush.horizontalGradient(
            *Array(9) { i ->
                val t = i / 8f
                t to Color.Black.copy(alpha = 1f - t * t * (3f - 2f * t))
            },
            startX = start,
            endX = size.width,
        ),
        topLeft = androidx.compose.ui.geometry.Offset(start, -big),
        size = androidx.compose.ui.geometry.Size(size.width + big - start, size.height + 2 * big),
        blendMode = BlendMode.DstIn,
    )
    canvas.restore()
}

/**
 * Let a row reach [extra] further left than its slot (under the margin), so the card before the
 * one you're on stays laid out and Left always finds it.
 */
fun Modifier.extendLeft(extra: Dp): Modifier = layout { measurable, constraints ->
    val e = extra.roundToPx()
    val w = if (constraints.hasBoundedWidth) constraints.maxWidth + e else constraints.maxWidth
    val p = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
    layout(constraints.maxWidth, p.height) { p.place(-e, 0) }
}

/** Up and Down never leave this list (no jumping to the sidebar from the top row). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.trapVertical(): Modifier = this
    .focusProperties {
        exit = { d -> if (d == FocusDirection.Up || d == FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default }
    }
    .focusGroup()

/** Like [trapVertical], but Up from the top goes to [up] (the Search and Settings buttons). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.trapVertical(up: FocusRequester?): Modifier = this
    .focusProperties {
        exit = { d ->
            when (d) {
                FocusDirection.Up -> up ?: FocusRequester.Cancel
                FocusDirection.Down -> FocusRequester.Cancel
                else -> FocusRequester.Default
            }
        }
    }
    .focusGroup()

/** Like [trapVertical], but Up from the top goes to whatever [up] says at that moment (null: it stays put). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.trapVerticalTo(up: () -> FocusRequester?): Modifier = this
    .focusProperties {
        exit = { d ->
            when (d) {
                FocusDirection.Up -> up() ?: FocusRequester.Cancel
                FocusDirection.Down -> FocusRequester.Cancel
                else -> FocusRequester.Default
            }
        }
    }
    .focusGroup()

/**
 * The arrow keys never move focus out of this (an overlay over other screens). Only arrows are
 * blocked: something opened on top (the player, a dialog) can still take focus.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.trapFocus(): Modifier = this
    .focusProperties {
        exit = { d ->
            if (d == FocusDirection.Up || d == FocusDirection.Down || d == FocusDirection.Left || d == FocusDirection.Right) {
                FocusRequester.Cancel
            } else {
                FocusRequester.Default
            }
        }
    }
    .focusGroup()

/**
 * A row that remembers which card you're on; Back from further along it scrolls to the start and
 * puts you on the first card (the next Back goes on to whatever the page does with Back).
 */
class RowStart {
    var index = 0
    val first = FocusRequester()
}

@Composable
fun rememberRowStart(): RowStart = remember { RowStart() }

@Composable
fun Modifier.backToStart(row: RowStart, state: androidx.compose.foundation.lazy.LazyListState): Modifier {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return this.onPreviewKeyEvent { e ->
        if (e.key != androidx.compose.ui.input.key.Key.Back || row.index <= 0) return@onPreviewKeyEvent false
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) {
            row.index = 0
            scope.launch {
                state.scrollToItem(0)
                repeat(6) {
                    kotlinx.coroutines.delay(30)
                    if (runCatching { row.first.requestFocus() }.isSuccess) return@launch
                }
            }
        }
        true
    }
}

/** As [MinimalScrolling], stopping [margin] short of the bottom, so a soft fade there never covers the item you're on. */
@Composable
fun MarginScrolling(margin: Dp, content: @Composable () -> Unit) {
    val px = with(LocalDensity.current) { margin.toPx() }
    val spec = remember(px) {
        object : BringIntoViewSpec {
            override val scrollAnimationSpec: AnimationSpec<Float> = tween(durationMillis = 160, easing = TvEasing)
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
                offset < 0 -> offset
                offset + size > containerSize - px -> offset + size - (containerSize - px)
                else -> 0f
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}
