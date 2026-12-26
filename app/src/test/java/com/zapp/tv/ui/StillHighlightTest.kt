package com.zapp.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The highlight, frame by frame, as the remote goes through rows, grids and lists. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class StillHighlightTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var focused = ""
    private val where = HashMap<String, LayoutCoordinates>()
    private val up = android.view.KeyEvent.KEYCODE_DPAD_UP
    private val down = android.view.KeyEvent.KEYCODE_DPAD_DOWN
    private val left = android.view.KeyEvent.KEYCODE_DPAD_LEFT
    private val right = android.view.KeyEvent.KEYCODE_DPAD_RIGHT

    @Before fun hooks() {
        StillHooks.frames = ArrayList()
    }

    @After fun unhook() {
        StillHooks.frames = null
        StillHooks.on = null
    }

    private fun show(content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent { ZappTheme { Box(Modifier.fillMaxSize()) { content() } } }
        frames(60)
    }

    @Composable
    private fun Thing(id: String, modifier: Modifier, card: Boolean) {
        val first = remember { FocusRequester() }
        if (id == "0" || id == "0:0") LaunchedEffect(Unit) { first.requestFocus() }
        FocusSurface(
            onClick = {}, modifier = modifier.onGloballyPositioned { where[id] = it }, focusRequester = first, onFocusChange = { if (it) focused = id },
            focusScale = 1f, ring = card,
        ) {}
    }

    /** Where the highlight is now, on the screen. */
    private fun highlight(card: Boolean): Rect? {
        var r: Rect? = null
        rule.runOnUiThread {
            if (card) {
                r = StillHooks.frames!!.firstOrNull { it.owner != null }?.let { f -> f.place()?.translate(f.requireLayoutCoordinates().positionInRoot()) }
            } else StillHooks.on?.takeIf { it.isAttached }?.let { n ->
                val c = n.requireLayoutCoordinates()
                r = Rect(c.positionInRoot() - n.remaining(), androidx.compose.ui.geometry.Size(c.size.width.toFloat(), c.size.height.toFloat()))
            }
        }
        return r
    }

    private fun card(id: String): Rect = where.getValue(id).let { Rect(it.positionInRoot(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }

    private fun frames(n: Int, each: () -> Unit = {}) = repeat(n) {
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        rule.mainClock.advanceTimeByFrame()
        each()
    }

    /** One press; every place the highlight was in until everything came to rest. */
    private fun press(code: Int, card: Boolean): List<Rect> {
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
            rule.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        }
        val seen = ArrayList<Rect>()
        frames(28) { highlight(card)?.let { seen += it } }
        // It has ended up on the thing with focus, exactly.
        assertEquals(focused, card(focused), highlight(card))
        return seen
    }

    private fun still(seen: List<Rect>, before: Rect, what: String) {
        assertTrue(what, seen.size > 20)
        seen.forEachIndexed { i, r -> assertTrue("$what, frame $i: $before then $r", kotlin.math.abs(r.left - before.left) <= 0.5f && kotlin.math.abs(r.top - before.top) <= 0.5f) }
    }

    @Composable
    private fun Rows() = PivotScrolling(180.dp) {
        TvColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 180.dp, bottom = 300.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(12) { r ->
                RowScrolling(48.dp, further = 134.dp) {
                    TvRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 48.dp)) {
                        items(25) { c -> Thing("$r:$c", Modifier.width(122.dp).height(183.dp), true) }
                    }
                }
            }
        }
    }

    @Test
    fun postersSlideUnderAStillOutline() {
        show { Rows() }
        assertEquals("0:0", focused)
        // Across the screen it moves, straight there; once the row slides it doesn't, not by a pixel.
        repeat(6) { press(right, true) }
        for (n in 7..16) {
            val before = highlight(true)!!
            still(press(right, true), before, "right to $focused")
            assertEquals("0:$n", focused)
        }
        // Down through the rows: only the page moves.
        for (n in 1..6) {
            val before = highlight(true)!!
            val seen = press(down, true)
            assertEquals("$n", focused.substringBefore(':'))
            seen.forEachIndexed { i, r -> assertEquals("down to $focused, frame $i", before.top, r.top, 0.5f) }
        }
    }

    @Test
    fun whereTheRowCantMoveTheOutlineDoes() {
        show { Rows() }
        val a = highlight(true)!!
        val seen = press(right, true)
        // Never back on itself, and it ends on the next poster.
        seen.zipWithNext { x, y -> assertTrue("$x $y", y.left >= x.left - 0.01f) }
        assertTrue(seen.first().left < seen.last().left)
        assertEquals(a.left + 2 * 134, seen.last().left, 1f)
    }

    @Test
    fun itAlwaysEndsUpOnWhatHasFocus() {
        show { Rows() }
        val dice = java.util.Random(5)
        // (Each press checks that it's exactly on the poster with focus.)
        repeat(60) { press(listOf(right, right, left, down, down, up)[dice.nextInt(6)], true) }
        repeat(26) { press(right, true) }
        assertTrue(focused, focused.endsWith(":24"))
        repeat(12) { press(down, true) }
        assertTrue(focused, focused.startsWith("11:"))
    }

    @Test
    fun aLongListRunsUnderAStillHighlight() {
        show {
            TvColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                items(60) { i -> Thing("$i", Modifier.fillMaxWidth().height(44.dp), false) }
            }
        }
        repeat(5) { press(down, false) }
        for (n in 6..30) {
            val before = highlight(false)!!
            still(press(down, false), before, "down to $focused")
            assertEquals("$n", focused)
        }
        for (n in 29 downTo 20) {
            val before = highlight(false)!!
            still(press(up, false), before, "up to $focused")
        }
        repeat(45) { press(down, false) }
        assertEquals("59", focused)
        repeat(60) { press(up, false) }
        assertEquals("0", focused)
    }

    @Test
    fun aPageOfSettingsToo() {
        show {
            Column(Modifier.fillMaxSize().tvScroll()) {
                repeat(40) { i -> Thing("$i", Modifier.fillMaxWidth().height(if (i % 3 == 0) 60.dp else 44.dp), false) }
            }
        }
        repeat(6) { press(down, false) }
        for (n in 7..24) {
            val before = highlight(false)!!
            still(press(down, false), before, "down to $focused")
            assertEquals("$n", focused)
        }
        repeat(20) { press(down, false) }
        assertEquals("39", focused)
    }

    @Test
    fun andAGrid() {
        show {
            TvGrid(GridCells.Fixed(5), Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(80) { i -> Thing("$i", Modifier.size(120.dp, 180.dp), true) }
            }
        }
        repeat(2) { press(down, true) }
        for (n in 3..12) {
            val before = highlight(true)!!
            still(press(down, true), before, "down to $focused")
            assertEquals("${n * 5}", focused)
        }
        repeat(4) { press(down, true) }
        assertEquals("75", focused)
    }

    /** The things it takes from the thing with focus itself, for pages with cards of their own. */
    private fun onIt(): Rect = StillHooks.on!!.requireLayoutCoordinates().let { Rect(it.positionInRoot(), androidx.compose.ui.geometry.Size(it.size.width.toFloat(), it.size.height.toFloat())) }

    @Test
    fun cardsThatOpenWideDoItUnderAStillOutline() {
        val items = List(14) { com.zapp.tv.data.TmdbItem(id = 100L + it, type = "movie", name = "Film $it", poster = null, backdrop = "file:///none/$it.jpg", year = "2020", rating = null) }
        show {
            Column(Modifier.fillMaxSize()) {
                Thing("0", Modifier.size(200.dp, 60.dp), false)
                TmdbRow("More", items) {}
            }
        }
        press(down)
        val home = highlight(true)!!
        assertEquals(onIt(), home)
        assertEquals(600f, home.width, 1f)
        repeat(7) { n ->
            val seen = press(right)
            seen.forEachIndexed { i, r -> assertTrue("card ${n + 1}, frame $i: $home then $r", kotlin.math.abs(r.left - home.left) <= 1f && kotlin.math.abs(r.width - home.width) <= 1f) }
            assertEquals(onIt(), highlight(true))
        }
        // The last ones can't get to the front: there the outline does the going.
        repeat(6) { press(right) }
        val last = onIt()
        assertEquals(last, highlight(true))
        assertTrue("$last", last.left > home.left && last.right <= 1920f - 111f)
    }

    /** A press on a page of its own cards, and every place the outline was in. */
    private fun press(code: Int): List<Rect> {
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
            rule.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        }
        val seen = ArrayList<Rect>()
        frames(50) { highlight(true)?.let { seen += it } }
        return seen
    }

    @Test
    fun theOneYouLeaveGoesBackCompletely() {
        lateinit var state: androidx.compose.foundation.lazy.LazyListState
        show {
            state = androidx.compose.foundation.lazy.rememberLazyListState()
            TvColumn(Modifier.fillMaxSize(), state = state) { items(60) { i -> Thing("$i", Modifier.fillMaxWidth().height(44.dp), true) } }
        }
        repeat(4) { press(down, true) }
        val of = StillHooks.on!!.of
        assertEquals(1f, of.lit.floatValue, 0f)
        press(down, true)
        // The one you left has faded back completely, and nothing of it is still moving.
        assertEquals(0f, of.lit.floatValue, 0f)
        assertEquals(1f, of.scale.floatValue, 0f)
    }

    @Test
    fun scrollingAPageByItselfTakesTheHighlightAlong() {
        lateinit var state: androidx.compose.foundation.lazy.LazyListState
        show {
            state = androidx.compose.foundation.lazy.rememberLazyListState()
            TvColumn(Modifier.fillMaxSize(), state = state) { items(60) { i -> Thing("$i", Modifier.fillMaxWidth().height(44.dp), false) } }
        }
        repeat(8) { press(down, false) }
        frames(10) { highlight(false) }
        rule.runOnUiThread { state.dispatchRawDelta(60f) }
        frames(4) { assertEquals(card(focused), highlight(false)) }
    }
}
