package com.zapp.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Up and Down, pressed and held, in the channel list's kind of list. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class ListGlideTest {
    @get:Rule val rule = createComposeRule()
    private var focused = -1
    private var clicks = 0
    private var clicked = -1
    private val state = LazyListState()
    private lateinit var glide: ListGlide

    private fun list(count: Int) {
        val first = FocusRequester()
        rule.setContent {
            val memory = rememberFocusMemory()
            val scope = rememberCoroutineScope()
            val pivot = with(LocalDensity.current) { 181.dp.toPx() }
            glide = remember { ListGlide(state, memory, scope, pivot) }
            NoAutoScroll {
                LazyColumn(
                    state = state,
                    modifier = Modifier.fillMaxSize().glideHighlight(glide, 6.dp, 11.dp).onPreviewKeyEvent { glide.onKey(it) },
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                ) {
                    items(count, key = { it }) { i ->
                        val r = remember { FocusRequester() }
                        ListRow(
                            index = i,
                            onClick = { clicks++; clicked = i },
                            onLongClick = {},
                            modifier = Modifier.rememberFocus(memory, i).fillMaxWidth().height(56.dp),
                            focusRequester = if (i == 0) first else r,
                            onFocus = { focused = i },
                            glide = glide,
                        ) { Text("Row $i") }
                    }
                }
            }
        }
        rule.runOnIdle { first.requestFocus() }
        rule.waitForIdle()
    }

    private fun hold(key: Key, ms: Long) {
        rule.onRoot().performKeyInput {
            keyDown(key)
            advanceEventTime(ms)
            keyUp(key)
        }
        rule.waitForIdle()
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.waitForIdle()
    }

    /** Where the focused row is, from the top of the list. */
    private fun place() = rule.runOnIdle { state.layoutInfo.visibleItemsInfo.first { it.index == focused }.offset + state.layoutInfo.beforeContentPadding }

    @Test
    fun holdingRunsThroughTheListAndLandsOnARow() {
        list(500)
        press(Key.DirectionDown)
        assertEquals(1, focused)
        hold(Key.DirectionDown, 3_000)
        assertFalse(glide.on)
        val far = focused
        assertTrue("got to $far", far in 20..90)
        // It rests at the highlight's place (181 dp at two pixels each), and has focus.
        assertEquals(362f, place().toFloat(), 3f)
        press(Key.DirectionCenter)
        assertEquals(1, clicks)
        // One press is still one row.
        press(Key.DirectionDown)
        assertEquals(far + 1, focused)
        press(Key.DirectionUp)
        assertEquals(far, focused)
        hold(Key.DirectionUp, 1_500)
        assertTrue("back to $focused", focused < far - 5)
        assertFalse(glide.on)
    }

    @Test
    fun aPressMovesTheListNotTheHighlight() {
        list(500)
        repeat(8) { press(Key.DirectionDown) }
        assertEquals(8, focused)
        assertEquals(362f, place().toFloat(), 1f)
        rule.mainClock.autoAdvance = false
        for (key in listOf(Key.DirectionDown, Key.DirectionDown, Key.DirectionUp)) {
            rule.onRoot().performKeyInput { pressKey(key) }
            // Every frame until it's still again: the highlight hasn't moved by a pixel.
            repeat(40) {
                rule.mainClock.advanceTimeByFrame()
                assertEquals(362f, glide.highlight()!!.first, 0f)
            }
            assertFalse(glide.on)
            assertEquals(362f, place().toFloat(), 1f)
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        assertEquals(9, focused)
    }

    @Test
    fun okStraightAfterAPressIsForTheNewRow() {
        list(500)
        repeat(5) { press(Key.DirectionDown) }
        rule.onRoot().performKeyInput {
            pressKey(Key.DirectionDown)
            pressKey(Key.DirectionDown)
            pressKey(Key.DirectionCenter)
        }
        rule.waitForIdle()
        assertEquals(7, clicked)
        assertEquals(1, clicks)
        assertEquals(7, focused)
    }

    @Test
    fun itStopsAtBothEnds() {
        list(30)
        hold(Key.DirectionDown, 5_000)
        assertEquals(29, focused)
        assertFalse(glide.on)
        press(Key.DirectionUp)
        assertEquals(28, focused)
        hold(Key.DirectionUp, 5_000)
        assertEquals(0, focused)
        assertEquals(0, rule.runOnIdle { state.firstVisibleItemIndex })
        press(Key.DirectionDown)
        assertEquals(1, focused)
    }
}
