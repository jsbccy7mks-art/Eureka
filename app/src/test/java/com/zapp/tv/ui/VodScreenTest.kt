package com.zapp.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.zapp.tv.ZappApp
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.data.VodNames
import com.zapp.tv.data.VodShelf
import com.zapp.tv.data.VodSort
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Moving around Live TV's Movies page with the remote: OK tells which card has focus. */
@RunWith(RobolectricTestRunner::class)
// (Real letters, so what's measured is what a TV would show.)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class VodScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var opened: MetaPreview? = null
    private val tick = mutableIntStateOf(0)
    private lateinit var app: ZappApp

    private fun settle(ms: Long = 1_500) {
        var left = ms
        while (left > 0) {
            Thread.sleep(25)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            rule.mainClock.advanceTimeBy(50)
            left -= 50
        }
    }

    private fun press(code: Int, times: Int = 1) = repeat(times) {
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
            rule.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        }
        settle(700)
    }

    private val up = android.view.KeyEvent.KEYCODE_DPAD_UP
    private val down = android.view.KeyEvent.KEYCODE_DPAD_DOWN
    private val left = android.view.KeyEvent.KEYCODE_DPAD_LEFT
    private val right = android.view.KeyEvent.KEYCODE_DPAD_RIGHT
    private val back = android.view.KeyEvent.KEYCODE_BACK

    /** What OK opens where the remote is now. */
    private fun ok(): String? {
        opened = null
        press(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        return opened?.name
    }

    private fun names(shelf: VodShelf, sort: VodSort) = runBlocking { app.vod.titles(false, shelf, sort, 60).map { it.name } }

    /** Every piece of text on screen, and where it is (dp). */
    private fun texts(): List<Pair<String, androidx.compose.ui.geometry.Rect>> {
        val out = ArrayList<Pair<String, androidx.compose.ui.geometry.Rect>>()
        rule.runOnUiThread {
            fun look(v: android.view.View) {
                if (v is androidx.compose.ui.node.RootForTest) v.semanticsOwner.getAllSemanticsNodes(mergingEnabled = false).forEach { n ->
                    val t = n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: return@forEach
                    val b = n.positionInRoot
                    out += t to androidx.compose.ui.geometry.Rect(b.x / 2, b.y / 2, (b.x + n.size.width) / 2, (b.y + n.size.height) / 2)
                }
                if (v is android.view.ViewGroup) for (i in 0 until v.childCount) look(v.getChildAt(i))
            }
            look(rule.activity.window.decorView)
        }
        return out
    }

    /** Nothing on the page sits on anything else, and the tabs and clock all fit. */
    @Test
    fun thePageIsLaidOutCleanly() {
        app = RuntimeEnvironment.getApplication() as ZappApp
        VodSamples.seed(app)
        val mvm = MediaViewModel(app)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                // The room beside the sidebar.
                Box(Modifier.fillMaxSize().padding(start = 72.dp).background(ZappColors.Bg)) {
                    val tab = remember { FocusRequester() }
                    VodScreen(mvm, false, tick.intValue, tab, {}) { opened = it }
                    LiveTabsHeader("movies", "Updating guide", true, tab) {}
                }
            }
        }
        settle(4_000)
        press(right)
        settle(2_500)
        val all = texts()
        fun at(text: String) = all.firstOrNull { it.first == text }?.second ?: throw AssertionError("no \"$text\" in ${all.map { it.first }}")
        // The line of tabs, left to right, with the clock still on screen.
        val tabs = listOf("Live TV", "Channels", "Guide", "Movies", "Series", "Sports", "Playlists").map { at(it) }
        tabs.zipWithNext { a, b -> assertTrue("$a $b in $tabs", a.right <= b.left && b.width > 20) }
        val clock = all.last { Regex("\\d{1,2}[:.]\\d\\d.*").matches(it.first) }.second
        assertTrue("$clock", clock.left >= tabs.last().right && clock.right <= 960 && clock.height in 10f..30f)
        // The header: its small label under the tabs, clear of the categories; its story above the first row.
        val label = all.first { it.first.startsWith("FILM") }.second
        val story = all.first { it.first.startsWith("A keeper") }.second
        val row = at("New this week")
        val line = at("Science".takeIf { s -> all.any { it.first == s } } ?: "Sci-fi and fantasy")
        assertTrue("label $label", label.top >= LiveTabsHeight.value - 2)
        assertTrue("story $story row $row", story.bottom <= row.top)
        assertTrue("label $label line $line", label.left > 72 + 28 + 200)
        // Row title and its posters fit above the bottom of the screen.
        assertTrue("row $row", row.bottom < 540 - 183)
        println("LAYOUT tabs=${tabs.map { it.left.toInt()..it.right.toInt() }} clock=$clock label=$label story=$story row=$row")
        // A category: posters in straight lines that fill the width without going off it.
        press(left)
        press(down, 4)
        press(right)
        settle(1_500)
        val wanted = names(VodShelf.Of(VodNames.Genre.Action), VodSort.Popular)
        val cards = texts().filter { it.first in wanted && it.second.left > 330 }.sortedWith(compareBy({ it.second.top }, { it.second.left }))
        println("LAYOUT cards=${cards.take(12)}")
        val sort = texts().first { it.first.startsWith("Popular") }.second
        val title = texts().first { it.first == "Action and adventure" && it.second.left > 330 }.second
        assertTrue("$title $sort", title.right <= sort.left && kotlin.math.abs(title.center.y - sort.center.y) < 4)
        // In sight with the first posters selected (the page is hidden above the header's foot, 41% and 40 dp down).
        assertTrue("$sort", sort.top >= 540 * 0.41f + 40)
        assertTrue(cards.all { it.second.right <= 960 - 20 })
    }

    private fun show() {
        app = RuntimeEnvironment.getApplication() as ZappApp
        VodSamples.seed(app)
        val mvm = MediaViewModel(app)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    VodScreen(mvm, false, tick.intValue, remember { FocusRequester() }, {}) { opened = it }
                }
            }
        }
        settle(4_000)
    }

    @Test
    fun theCategoriesLeadIntoTheRowsAndBack() {
        show()
        val new = names(VodShelf.New, VodSort.Popular)
        val top = names(VodShelf.TopRated, VodSort.Rating)
        press(right)
        assertEquals(new[0], ok())
        press(right, 2)
        assertEquals(new[2], ok())
        press(down)
        assertTrue(ok() in top)
        // Back goes to the row's first card, then to the categories; Right comes back to it.
        press(right)
        press(back)
        assertEquals(top[0], ok())
        press(back)
        opened = null
        press(right)
        assertEquals(top[0], ok())
        // Left from a row's first card: the categories again.
        press(left)
        press(down)
        press(right)
        assertEquals(names(VodShelf.New, VodSort.New)[0], ok())
    }

    @Test
    fun aCategoryIsAWallOfPosters() {
        show()
        // New, Top rated, 4K, Action.
        press(down, 4)
        press(right)
        val all = names(VodShelf.Of(VodNames.Genre.Action), VodSort.Popular)
        assertEquals(all[0], ok())
        press(right)
        assertEquals(all[1], ok())
        press(left)
        press(down)
        val under = all.indexOf(ok())
        assertTrue("$under", under in 4..8)
        press(down, 2)
        assertEquals(all[under * 3], ok())
        // Back from the title's page: on the same card.
        tick.intValue++
        settle(1_500)
        assertEquals(all[under * 3], ok())
        press(left)
        press(up, 4)
        press(right)
        assertEquals(names(VodShelf.New, VodSort.Popular)[0], ok())
    }
}
