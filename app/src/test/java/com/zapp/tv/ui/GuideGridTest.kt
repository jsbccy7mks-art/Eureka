package com.zapp.tv.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import com.zapp.tv.data.Channel
import com.zapp.tv.data.ChannelRow
import com.zapp.tv.data.Programme
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Moving about the TV guide with the remote. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class GuideGridTest {
    @get:Rule val rule = createComposeRule()

    private val min = 60_000L
    private val hour = 60 * min
    /** Ten to an hour: the programme on now is nearly over on most channels, and the next one is the bigger block. */
    private val now = 495_000L * hour + 50 * min

    private val state = LazyListState()
    private lateinit var glide: ListGlide
    private lateinit var memory: FocusMemory
    private val cursor = GuideCursor(now)
    private var rested: GuideSelection? = null
    private var ok: Programme? = null
    private var oks = 0
    private var categories = -1

    /** Every channel's programmes have their own lengths and starts; channel 7 has a gap now, channel 9 nothing at all. */
    private fun programmes(n: Int): List<Programme> {
        if (n == 9) return emptyList()
        val length = listOf(60, 30, 45, 95, 20, 120)[n % 6] * min
        var at = now - 30 * hour - (n % 7) * 5 * min
        val out = ArrayList<Programme>()
        while (at < now + 40 * hour) {
            out.add(Programme(id = n * 100_000L + out.size, playlistId = 1, channelEpgId = "$n", start = at, stop = at + length, title = "$n/${out.size}", description = null))
            at += length
        }
        return if (n == 7) out.filterNot { it.start <= now && it.stop > now } else out
    }

    private fun row(n: Int) = ChannelRow(
        Channel(id = n + 1L, playlistId = 1, categoryId = null, number = n, name = "Channel $n", logo = null, streamUrl = "s$n", epgId = "$n", catchupDays = if (n % 5 == 0) 1 else 0),
        null, null, null, false,
    )

    private fun show() {
        val list = List(300) { row(it) }
        val time = java.text.SimpleDateFormat("HH:mm")
        rule.setContent {
            memory = rememberFocusMemory()
            val scope = rememberCoroutineScope()
            val pivot = with(LocalDensity.current) { GuidePivot.toPx() }
            glide = remember { ListGlide(state, memory, scope, pivot) }
            GuideGrid(
                count = list.size,
                rowAt = { list[it] },
                // (Read a moment after the row appears, as on the TV.)
                load = { c, from, to ->
                    delay(30)
                    programmes(c.number).filter { it.stop > from && it.start < to }
                },
                cursor = cursor,
                state = state,
                memory = memory,
                glide = glide,
                now = now,
                timeFormat = time,
                gridWidth = 700.dp,
                canReplay = { c, _ -> c.catchupDays > 0 },
                hasReminder = { _, _ -> false },
                onRest = { rested = it },
                onOk = { _, p -> oks++; ok = p },
                onMenu = {},
                onCategories = { categories = it },
                modifier = Modifier.fillMaxSize(),
            )
        }
        rule.waitForIdle()
        rule.runOnIdle { memory.requester(0)!!.requestFocus() }
        settle()
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        settle()
    }

    /** Long enough for the rows to be read and the header to follow. */
    private fun settle() {
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    private fun hold(key: Key, ms: Long) {
        rule.onRoot().performKeyInput {
            keyDown(key)
            advanceEventTime(ms)
            keyUp(key)
        }
        settle()
    }

    private fun onNow(p: Programme?) = p != null && p.start <= now && p.stop > now

    @Test
    fun goingDownStaysOnWhatsOnNow() {
        show()
        assertTrue("start: ${rested?.programme}", onNow(rested?.programme))
        for (n in 1..40) {
            press(Key.DirectionDown)
            assertEquals(n, rested!!.row.channel.number)
            val p = rested!!.programme
            when (n) {
                9 -> assertEquals(null, p)
                else -> assertTrue("channel $n: $p", onNow(p))
            }
            if (n == 7) assertEquals("No information", p!!.title)
        }
        hold(Key.DirectionDown, 2_500)
        assertTrue(rested!!.row.channel.number > 50)
        assertTrue(onNow(rested!!.programme))
        hold(Key.DirectionUp, 1_500)
        assertTrue(onNow(rested!!.programme))
        press(Key.DirectionCenter)
        assertEquals(1, oks)
        assertEquals(rested!!.programme, ok)
    }

    @Test
    fun theHighlightDoesntMoveUpOrDown() {
        show()
        repeat(6) { press(Key.DirectionDown) }
        val y = rule.runOnIdle { glide.highlight()!!.first }
        rule.mainClock.autoAdvance = false
        for (key in listOf(Key.DirectionDown, Key.DirectionDown, Key.DirectionUp)) {
            rule.onRoot().performKeyInput { pressKey(key) }
            repeat(40) {
                rule.mainClock.advanceTimeByFrame()
                assertEquals(y, glide.highlight()!!.first, 0f)
            }
            assertFalse(glide.on)
        }
        rule.mainClock.autoAdvance = true
    }

    @Test
    fun leftAndRightGoFromProgrammeToProgramme() {
        show()
        val first = rested!!.programme!!
        val all = programmes(0)
        val i = all.indexOf(first)
        for (k in 1..6) {
            press(Key.DirectionRight)
            assertEquals(all[i + k], rested!!.programme)
        }
        // Down at a later time: what's on then, on the next channel.
        val later = rested!!.programme!!
        press(Key.DirectionDown)
        val p = rested!!.programme!!
        assertTrue(p.start < later.stop && p.stop > later.start)
        press(Key.DirectionUp)
        assertEquals(later, rested!!.programme)
        for (k in 5 downTo -3) {
            press(Key.DirectionLeft)
            assertEquals(all[i + k], rested!!.programme)
        }
        // Back: to now, then to the categories.
        press(Key.Back)
        assertTrue(onNow(rested!!.programme))
        assertEquals(-1, categories)
        press(Key.Back)
        assertEquals(0, categories)
    }

    @Test
    fun holdingLeftGoesThroughThePastAndRightComesBack() {
        show()
        hold(Key.DirectionLeft, 3_000)
        val p = rested!!.programme!!
        assertTrue("${(now - p.start) / hour} hours back", now - p.start > 12 * hour)
        hold(Key.DirectionRight, 4_000)
        assertTrue(rested!!.programme!!.stop > now)
    }

    @Test
    fun withoutCatchupLeftReachesTheChannelsName() {
        show()
        press(Key.DirectionDown)
        repeat(12) { press(Key.DirectionLeft) }
        // Past the channel's name: the categories.
        assertEquals(1, categories)
    }
}
