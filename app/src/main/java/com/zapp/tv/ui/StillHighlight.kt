@file:OptIn(ExperimentalFoundationApi::class)

package com.zapp.tv.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListDefaults
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.traverseAncestors
import androidx.compose.ui.relocation.BringIntoViewModifierNode
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * One press, one movement.
 *
 * When focus moves on and the list then follows, the highlight drops onto the next thing and is pulled back with it: a
 * small jiggle on every press. Here the highlight is drawn where the thing you're on will come to rest, from the first
 * frame: the lists say how far they've still got to go ([StillScroller]), and the highlight is drawn that much further
 * along. So while a list slides under it, the highlight doesn't move at all, and where the list has nowhere to go, it
 * does the moving. Nothing about where focus goes, or how lists scroll, is different.
 *
 * Buttons and lines of a list draw their own highlight there ([HighlightNode]). A poster's outline has to lie over its
 * neighbours too, so the list around it draws that ([FrameNode]), and it glides from one poster to the next.
 */

private object StillKey

/** What a scrolling thing has left to scroll in either direction, in pixels. */
internal interface Reach {
    val vertical: Boolean
    val running: Boolean
    fun back(): Float
    fun forward(): Float
}

private class ListReach(private val state: LazyListState) : Reach {
    override val vertical get() = state.layoutInfo.orientation == Orientation.Vertical
    override val running get() = state.isScrollInProgress

    /** What a line takes up, going by those in sight. */
    private fun step(): Float {
        val shown = state.layoutInfo.visibleItemsInfo
        return shown.sumOf { it.size }.toFloat() / shown.size + state.layoutInfo.mainAxisItemSpacing
    }

    override fun back(): Float {
        val first = state.layoutInfo.visibleItemsInfo.firstOrNull() ?: return 0f
        return (first.index * (if (first.index == 0) 0f else step()) - first.offset).coerceAtLeast(0f)
    }

    override fun forward(): Float {
        val info = state.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull() ?: return 0f
        val more = info.totalItemsCount - 1 - last.index
        return (last.offset + last.size + info.afterContentPadding - info.viewportEndOffset + (if (more > 0) more * step() else 0f)).coerceAtLeast(0f)
    }
}

private class GridReach(private val state: LazyGridState) : Reach {
    override val vertical get() = true
    override val running get() = state.isScrollInProgress

    override fun back(): Float {
        val info = state.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull() ?: return 0f
        if (first.index == 0) return (-first.offset.y).toFloat().coerceAtLeast(0f)
        return first.row.coerceAtLeast(1) * (first.size.height + info.mainAxisItemSpacing).toFloat() - first.offset.y
    }

    override fun forward(): Float {
        val info = state.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull() ?: return 0f
        val across = info.visibleItemsInfo.maxOf { it.column } + 1
        val more = (info.totalItemsCount - 1 - last.index + across - 1 - last.column) / across
        return (last.offset.y + last.size.height + info.afterContentPadding - info.viewportEndOffset + more * (last.size.height + info.mainAxisItemSpacing)).toFloat().coerceAtLeast(0f)
    }
}

private class PageReach(private val state: ScrollState) : Reach {
    override val vertical get() = true
    override val running get() = state.isScrollInProgress
    override fun back() = state.value.toFloat()
    override fun forward() = (state.maxValue - state.value).toFloat()
}

/** A scrolling thing, on the way up from a highlight. */
internal class StillScroller(var reach: Reach, var left: (() -> Float?)?) : Modifier.Node(), TraversableNode, CompositionLocalConsumerModifierNode {
    override val traverseKey: Any get() = StillKey

    /** How far it will still scroll to bring [item] (or, for a page that goes by whole rows, the row it's in) into place. */
    fun remaining(item: LayoutCoordinates, toTop: Boolean): Float {
        val own = left
        val d = when {
            own != null -> own() ?: return 0f
            toTop -> return -reach.back()
            else -> {
                val here = requireLayoutCoordinates()
                val r = here.localBoundingBoxOf(item, clipBounds = false)
                val spec = currentValueOf(LocalBringIntoViewSpec)
                if (reach.vertical) spec.calculateScrollDistance(r.top, r.height, here.size.height.toFloat())
                else spec.calculateScrollDistance(r.left, r.width, here.size.width.toFloat())
            }
        }
        return d.coerceIn(-reach.back(), reach.forward())
    }
}

private data class ScrollerElement(val state: Any, val left: (() -> Float?)?) : ModifierNodeElement<StillScroller>() {
    private fun reach(): Reach = when (state) {
        is LazyListState -> ListReach(state)
        is LazyGridState -> GridReach(state)
        else -> PageReach(state as ScrollState)
    }

    override fun create() = StillScroller(reach(), left)
    override fun update(node: StillScroller) {
        node.reach = reach()
        node.left = left
    }
}

/**
 * Tells the highlights inside how far this list has still got to go. [left]: for pages that scroll themselves (not by
 * following focus), what's left, or null.
 */
internal fun Modifier.stillScroller(state: Any, left: (() -> Float?)? = null): Modifier = this then ScrollerElement(state, left)

/** Everything in here scrolls into place as one: a page moves to the whole row, not just to the card in it. */
internal class WholeNode : Modifier.Node(), TraversableNode, BringIntoViewModifierNode {
    override val traverseKey: Any get() = StillKey

    override suspend fun bringIntoView(childCoordinates: LayoutCoordinates, boundsProvider: () -> Rect?) {
        bringIntoView { if (isAttached) requireLayoutCoordinates().size.let { Rect(0f, 0f, it.width.toFloat(), it.height.toFloat()) } else null }
    }
}

private data object WholeElement : ModifierNodeElement<WholeNode>() {
    override fun create() = WholeNode()
    override fun update(node: WholeNode) = Unit
}

fun Modifier.asOneInView(): Modifier = this then WholeElement

/** A page's header: coming up to it shows the whole top of the page. */
internal class TopNode : Modifier.Node(), TraversableNode {
    override val traverseKey: Any get() = StillKey
}

private data object TopElement : ModifierNodeElement<TopNode>() {
    override fun create() = TopNode()
    override fun update(node: TopNode) = Unit
}

/** (The page itself still scrolls to its top; this is so the highlight knows.) */
fun Modifier.atPageTop(): Modifier = this then TopElement

// ---------------------------------------------------------------- the highlight of one thing

/**
 * The highlight of one [FocusSurface]: what it looks like (plain values, set as it's composed), and how far it has come
 * (read only while drawing). Its movements are run by [HighlightNode] when there's something to move: a page has dozens
 * of cards, and only ever one with focus, so the others set nothing up at all.
 */
internal class Highlight {
    var ring = false
    var corner = 0f
    var tint: Color? = null
    var rises = false
    var grow = 1f
    var scaleMs = 140
    var sheens = false
    /** For a card that opens wide: how wide it will be, so its outline is there from the start. */
    var opensTo: Float? = null
    var pulse: () -> Float = { 0.5f }
    /** Its fill at rest, and with focus. */
    var rest = Color.Transparent
    var focusFill = Color.Transparent
    var focused: () -> Boolean = { false }

    /** 0 to 1 as it gets focus: its fill, outline and lift. */
    val lit = mutableFloatStateOf(0f)
    val scale = mutableFloatStateOf(1f)
    val sheen = mutableFloatStateOf(0f)
    var pressed = false
        private set

    internal var node: HighlightNode? = null
    /** Its outline is drawn by the list around it. */
    val framed: Boolean get() = node?.frame != null

    fun focus(on: Boolean) {
        if (!on) pressed = false
        node?.focus(on)
        node?.move()
    }

    fun press(down: Boolean) {
        if (pressed == down) return
        pressed = down
        node?.move()
    }
}

/** Says when it's been moved. (Only things that have had focus have one: with one on every card, every card hears of every frame of a scroll.) */
private class MovedNode(private val tell: () -> Unit) : Modifier.Node(), GlobalPositionAwareModifierNode {
    override fun onGloballyPositioned(coordinates: LayoutCoordinates) = tell()
}

internal class HighlightNode(var of: Highlight, var shape: Shape) : DelegatingNode(), DrawModifierNode {
    private val way = ArrayList<TraversableNode>(4)
    var frame: FrameNode? = null
        private set
    private var inList = false
    /** Just landed: the lists around it are about to set off. (Counted in frames, so a box that's slow with one is given longer.) */
    private var fresh = false
    private var settling: Job? = null
    private var moved: MovedNode? = null
    /** For each of [way]: null until its list moves for this landing; then true while the highlight goes ahead of it. */
    private val ahead = HashMap<StillScroller, Boolean>(4)

    private var scaling: Job? = null
    private var scaleTo = 1f
    private var lighting: Job? = null
    private var litTo = 0f
    private var shining: Job? = null

    override fun onAttach() {
        of.node = this
        look()
        // As it should be by now: it may have lost focus while it was away.
        val on = of.focused()
        scaleTo = if (on) of.grow else 1f
        litTo = if (on) 1f else 0f
        of.scale.floatValue = scaleTo
        of.lit.floatValue = litTo
        of.sheen.floatValue = 0f
    }

    /** Takes its size, light and sheen to where they should be now. */
    fun move() {
        if (!isAttached) return
        val h = of
        val on = h.focused()
        val size = if (on && h.pressed) h.grow * 0.96f else if (on) h.grow else 1f
        if (size != scaleTo) {
            scaleTo = size
            scaling?.cancel()
            // A subtle dip while OK is held, then back up: feels like a real button.
            scaling = coroutineScope.launch { animate(h.scale.floatValue, size, animationSpec = tween(if (h.pressed) 80 else h.scaleMs)) { v, _ -> h.scale.floatValue = v } }
        }
        val light = if (on) 1f else 0f
        if (light != litTo) {
            litTo = light
            lighting?.cancel()
            lighting = coroutineScope.launch { animate(h.lit.floatValue, light, animationSpec = tween(110)) { v, _ -> h.lit.floatValue = v } }
            // Sheen: a streak of light crosses the card once as you land on it (and is gone at once when you leave).
            shining?.cancel()
            h.sheen.floatValue = 0f
            if (on && h.sheens) shining = coroutineScope.launch { animate(0f, 1f, animationSpec = tween(750, delayMillis = 60, easing = FastOutSlowInEasing)) { v, _ -> h.sheen.floatValue = v } }
        }
    }

    override fun onDetach() {
        frame?.drop(of, gone = true)
        if (of.node === this) of.node = null
        way.clear()
        frame = null
        fresh = false
    }

    fun swap(to: Highlight) {
        if (of === to) return
        if (of.node === this) of.node = null
        of = to
        to.node = this
        scaling?.cancel()
        lighting?.cancel()
        shining?.cancel()
        scaleTo = 1f
        litTo = 0f
    }

    private fun look() {
        way.clear()
        frame = null
        inList = false
        traverseAncestors(StillKey) { n ->
            // The furthest out draws the outlines, so they can go from one row to another.
            if (n is FrameNode) frame = n else way += n
            if (n is StillScroller) inList = true
            true
        }
        if (!of.ring) frame = null
    }

    fun focus(on: Boolean) {
        settling?.cancel()
        fresh = false
        if (on && isAttached) {
            look()
            if (StillHooks.frames != null) StillHooks.on = this
            ahead.clear()
            if (moved == null) moved = delegate(MovedNode { if (of.focused()) redraw() })
            if (inList) {
                fresh = true
                settling = coroutineScope.launch {
                    repeat(6) { withFrameNanos { } }
                    // If nothing has scrolled by now: where it is, is where it stays.
                    fresh = false
                    redraw()
                }
            }
            frame?.take(of)
        } else {
            frame?.drop(of)
        }
        redraw()
    }

    private fun redraw() {
        if (!isAttached) return
        invalidateDraw()
        if (frame?.owner === of) frame?.changed()
    }

    /** How far all the lists it's in are still going to move it (what to take away from where it is now). */
    fun remaining(): Offset {
        var x = 0f
        var y = 0f
        var whole: LayoutCoordinates? = null
        var top = false
        for (n in way) when (n) {
            is WholeNode -> if (n.isAttached) whole = n.requireLayoutCoordinates()
            is TopNode -> top = true
            is StillScroller -> if (n.isAttached) {
                val vertical = n.reach.vertical
                // (Just landed: the list is about to start.) Once it has come to rest, or if it never set off, the
                // highlight stays with its item whatever else scrolls the list. A slide of a whole page isn't gone
                // ahead of either: there'd be nothing under the highlight for most of it.
                if (!n.reach.running && !fresh) {
                    ahead[n] = false
                } else if (ahead[n] != false) {
                    val d = n.remaining(if (vertical) whole ?: requireLayoutCoordinates() else requireLayoutCoordinates(), vertical && top)
                    if (ahead[n] == null && d != 0f) {
                        val room = n.requireLayoutCoordinates().size.let { if (vertical) it.height else it.width }
                        ahead[n] = kotlin.math.abs(d) <= room * 0.6f
                    }
                    if (ahead[n] == true) {
                        if (vertical) y += d else x += d
                    }
                }
                if (vertical) {
                    whole = null
                    top = false
                }
            }
        }
        return Offset(x, y)
    }

    override fun ContentDrawScope.draw() {
        val outline = shape.createOutline(size, layoutDirection, this)
        if (of.ring || !inList) {
            val c = if (of.lit.floatValue <= 0f) of.rest else if (of.lit.floatValue >= 1f) of.focusFill else lerp(of.rest, of.focusFill, of.lit.floatValue)
            if (c != Color.Transparent) drawOutline(outline, c)
        } else {
            val on = of.focused()
            if (!on && of.rest != Color.Transparent) drawOutline(outline, of.rest)
            if (on) {
                val d = remaining()
                translate(-d.x, -d.y) { drawOutline(outline, of.focusFill) }
            }
        }
        drawContent()
    }
}

private data class HighlightElement(val of: Highlight, val shape: Shape, val rest: Color, val focusFill: Color, val grow: Float) : ModifierNodeElement<HighlightNode>() {
    override fun create() = HighlightNode(of, shape)
    override fun update(node: HighlightNode) {
        node.swap(of)
        node.shape = shape
        node.move()
        node.invalidateDraw()
    }
}

internal fun Modifier.highlight(of: Highlight, shape: Shape): Modifier = this then HighlightElement(of, shape, of.rest, of.focusFill, of.grow)

// ---------------------------------------------------------------- the outline of the poster you're on

/** Draws the outline (and glow) of whichever poster inside has focus. */
internal class FrameNode : Modifier.Node(), DrawModifierNode, TraversableNode {
    override val traverseKey: Any get() = StillKey

    var owner: Highlight? = null
        private set
    private var leaving: Highlight? = null
    private var alpha = 0f
    /** Where the outline was last drawn, and where it set off from to get to a new poster (null: it's there). */
    var shown: Rect? = null
        private set
    private var from: Rect? = null
    private var along = 1f
    private var going: Job? = null

    fun take(h: Highlight) {
        val still = shown != null && (owner != null || alpha > 0.2f)
        owner = h
        leaving = null
        if (still) {
            // From poster to poster it's there at once, or glides over if this one is somewhere else.
            alpha = 1f
            from = shown
            along = 0f
        } else {
            from = null
            along = 1f
            alpha = 0f
        }
        going?.cancel()
        going = coroutineScope.launch {
            if (still) animate(0f, 1f, animationSpec = tween(if (Motion.held) 70 else 120, easing = FastOutSlowInEasing)) { v, _ -> if (owner === h) { along = v; changed() } }
            else animate(0f, 1f, animationSpec = tween(110)) { v, _ -> if (owner === h) { alpha = v; changed() } }
        }
        changed()
    }

    fun drop(h: Highlight, gone: Boolean = false) {
        if (owner !== h) return
        owner = null
        leaving = if (gone) null else h
        going?.cancel()
        going = coroutineScope.launch {
            // (On to the next poster in the same breath: nothing fades.)
            delay(20)
            if (owner != null) return@launch
            animate(alpha, 0f, animationSpec = tween(90)) { v, _ -> if (owner == null) { alpha = v; changed() } }
            if (owner == null) {
                shown = null
                leaving = null
            }
        }
        changed()
    }

    fun changed() {
        if (isAttached) invalidateDraw()
    }

    /** Where [h] will come to rest, as big as it will be. */
    private fun rest(h: Highlight): Rect? {
        val n = h.node?.takeIf { it.isAttached } ?: return null
        val c = n.requireLayoutCoordinates()
        if (!c.isAttached) return null
        val size = c.size
        if (size.width == 0 || size.height == 0) return null
        val now = h.scale.floatValue
        val k = if (h.grow == 1f || h.pressed) now else h.grow
        val d = n.remaining()
        // (With whatever the page itself does to it: the poster in the middle of a collection is a little bigger.)
        val box = requireLayoutCoordinates().localBoundingBoxOf(c, clipBounds = false)
        val tall = box.height / now * k
        val top = box.center.y - tall / 2f - d.y
        val opens = h.opensTo
        if (opens != null) {
            val start = box.center.x - box.width / now / 2f - d.x - (k - 1f) * opens / 2f
            return Rect(start, top, start + opens * k, top + tall)
        }
        val wide = box.width / now * k
        val left = box.center.x - wide / 2f - d.x
        return Rect(left, top, left + wide, top + tall)
    }

    private fun DrawScope.on(r: Rect, raise: Float, block: DrawScope.() -> Unit) =
        inset(r.left, r.top - raise, size.width - r.right, size.height - r.bottom + raise) { block() }

    /** Where the outline is at this moment. */
    fun place(): Rect? {
        val goal = owner?.let { rest(it) }
        val start = from
        val r = when {
            goal == null -> shown
            start == null || along >= 1f -> goal
            else -> Rect(
                start.left + (goal.left - start.left) * along, start.top + (goal.top - start.top) * along,
                start.right + (goal.right - start.right) * along, start.bottom + (goal.bottom - start.bottom) * along,
            )
        }
        shown = r
        return r
    }

    override fun onAttach() {
        StillHooks.frames?.add(this)
    }

    override fun ContentDrawScope.draw() {
        val h = owner ?: leaving
        val r = place()
        if (h == null || r == null || alpha <= 0.01f) {
            drawContent()
            return
        }
        val raise = if (h.rises) 4.dp.toPx() else 0f
        on(r, raise) { drawFocusGlow(h.corner, h.pulse(), alpha) }
        drawContent()
        on(r, raise) { drawFocusRing(h.corner, h.pulse(), alpha, h.tint) }
    }
}

private data object FrameElement : ModifierNodeElement<FrameNode>() {
    override fun create() = FrameNode()
    override fun update(node: FrameNode) = Unit
}

/** The outline of the poster you're on is drawn here, over all the posters. (The lists below have it already.) */
internal fun Modifier.focusFrame(): Modifier =
    // On a layer of its own: as the outline moves and glows only this is drawn again, not the page around it.
    this.graphicsLayer {} then FrameElement

/** For the tests: the frames there are, and the thing that has focus. */
internal object StillHooks {
    var frames: MutableList<FrameNode>? = null
    var on: HighlightNode? = null
}

// ---------------------------------------------------------------- lists that do all this

/** [LazyColumn], with a still highlight. */
@Composable
fun TvColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    left: (() -> Float?)? = null,
    /** How much beyond the edges is kept ready (see [RowsReady]); null is the list's own way, which waits until you scroll. */
    ready: LazyLayoutCacheWindow? = null,
    content: LazyListScope.() -> Unit,
) = LazyColumn(
    modifier = Modifier.focusFrame().then(modifier).stillScroller(state, left),
    state = state,
    contentPadding = contentPadding,
    verticalArrangement = verticalArrangement,
    horizontalAlignment = horizontalAlignment,
    cacheWindow = ready ?: LazyListDefaults.cacheWindow(state),
    content = { OnceEach(this).content() },
)

/**
 * A page of rows: the next one is put together and laid out while you rest, so that pressing Down only has to move it (a row
 * is eight cards or so, and a TV box took several frames over building them as the page started to slide), and the one
 * you've left is kept for a while.
 */
internal val RowsReady = LazyLayoutCacheWindow(ahead = 360.dp, behind = 240.dp, isNonScrollCachingEnabled = true)

/** The same for a row's cards: the next two or so. */
private val CardsReady = LazyLayoutCacheWindow(ahead = 260.dp, behind = 140.dp, isNonScrollCachingEnabled = true)


/**
 * Lists that come from somewhere else (a cast, an add-on's episodes, a search) can name the same thing twice, and a list
 * with one key twice is a crash. Here the second one goes by a key of its own instead, so both are shown.
 */
@OptIn(ExperimentalFoundationApi::class)
private class OnceEach(private val list: LazyListScope) : LazyListScope by list {
    private val seen = HashSet<Any>()

    override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
        list.item(if (key == null || seen.add(key)) key else another(key), contentType, content)
    }

    override fun items(count: Int, key: ((index: Int) -> Any)?, contentType: (index: Int) -> Any?, itemContent: @Composable LazyItemScope.(index: Int) -> Unit) {
        // (Very long lists are Axon's own, such as channels, and go by their place.)
        val again = if (key == null || count > 1_000) null else {
            var found: HashMap<Int, Any>? = null
            for (i in 0 until count) {
                val k = key(i)
                if (!seen.add(k)) (found ?: HashMap<Int, Any>().also { found = it })[i] = another(k)
            }
            found
        }
        list.items(count, if (key == null || again == null) key else { i -> again[i] ?: key(i) }, contentType, itemContent)
    }

    private fun another(key: Any): String {
        var n = 2
        while (!seen.add("$key (again $n)")) n++
        return "$key (again $n)"
    }
}

/** [LazyRow], with a still highlight. */
@Composable
fun TvRow(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalAlignment: Alignment.Vertical = Alignment.Top,
    left: (() -> Float?)? = null,
    content: LazyListScope.() -> Unit,
) = LazyRow(
    modifier = Modifier.focusFrame().then(modifier).stillScroller(state, left),
    state = state,
    contentPadding = contentPadding,
    horizontalArrangement = horizontalArrangement,
    verticalAlignment = verticalAlignment,
    cacheWindow = CardsReady,
    content = { OnceEach(this).content() },
)

/** [LazyVerticalGrid], with a still highlight. */
@Composable
fun TvGrid(
    columns: GridCells,
    modifier: Modifier = Modifier,
    state: LazyGridState = rememberLazyGridState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    content: LazyGridScope.() -> Unit,
) = LazyVerticalGrid(
    columns = columns,
    modifier = Modifier.focusFrame().then(modifier).stillScroller(state),
    state = state,
    contentPadding = contentPadding,
    verticalArrangement = verticalArrangement,
    horizontalArrangement = horizontalArrangement,
    content = content,
)

/** [verticalScroll], with a still highlight. */
@Composable
fun Modifier.tvScroll(state: ScrollState = rememberScrollState(), left: (() -> Float?)? = null): Modifier =
    focusFrame().stillScroller(state, left).verticalScroll(state)

/** A width that changes while it's on screen: only the layout is done again for it, nothing is rebuilt. */
fun Modifier.movingWidth(width: () -> Dp): Modifier = layout { m, c ->
    val w = width().roundToPx().coerceIn(c.minWidth, c.maxWidth)
    val p = m.measure(c.copy(minWidth = w, maxWidth = w))
    layout(w, p.height) { p.place(0, 0) }
}

/** As [movingWidth], for a height. */
fun Modifier.movingHeight(height: () -> Dp): Modifier = layout { m, c ->
    val h = height().roundToPx().coerceIn(c.minHeight, c.maxHeight)
    val p = m.measure(c.copy(minHeight = h, maxHeight = h))
    layout(p.width, h) { p.place(0, 0) }
}
