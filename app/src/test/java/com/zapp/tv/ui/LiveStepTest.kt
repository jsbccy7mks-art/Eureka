package com.zapp.tv.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.zapp.tv.ZappApp
import com.zapp.tv.data.Tidy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** How much of Live TV is put together again as you go through the categories, and as the list opens: a TV box has little to spare. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
@OptIn(InternalComposeTracingApi::class)
class LiveStepTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val news = listOf("BBC News", "Sky News", "GB News", "TalkTV", "CNN", "CNBC", "Bloomberg", "Al Jazeera", "Euronews", "France 24", "DW News", "BBC Parliament")
    private val kids = listOf("CBBC", "CBeebies", "CITV", "Disney Channel", "Disney Junior", "Nickelodeon", "Nick Jr", "Nicktoons", "Cartoon Network", "Boomerang", "Pop", "Tiny Pop")

    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).also { ss ->
        thread(isDaemon = true) {
            while (!ss.isClosed) {
                val c = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching {
                    c.use {
                        val r = it.getInputStream().bufferedReader()
                        while (r.readLine().isNotEmpty()) Unit
                        val body = ("#EXTM3U\n" + (news + kids).joinToString("") { n -> "#EXTINF:-1 group-title=\"UK\",UK: $n\nhttp://x/${n.hashCode()}\n" }).toByteArray()
                        it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray() + body)
                    }
                }
            }
        }
    }

    @Volatile private var counting = false
    private val built = ArrayList<String>()
    private val tracer = object : CompositionTracer {
        override fun isTraceInProgress() = counting
        override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
            if (counting) synchronized(built) { built += info.substringBefore(" (").substringAfterLast('.') }
        }
        override fun traceEventEnd() = Unit
    }

    private fun settle(ms: Long) {
        var left = ms
        while (left > 0) {
            Thread.sleep(20)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            rule.mainClock.advanceTimeBy(48)
            left -= 48
        }
    }

    private fun key(code: Int, action: Int, repeat: Int = 0) = rule.runOnUiThread { rule.activity.dispatchKeyEvent(KeyEvent(0, 0, action, code, repeat)) }

    private fun press(code: Int) {
        key(code, KeyEvent.ACTION_DOWN)
        key(code, KeyEvent.ACTION_UP)
    }

    private fun there(text: String) = rule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun count(what: String) = synchronized(built) { built.count { it == what } }

    @Test
    fun aStepRedrawsLittleAndOpeningLaysOutOnce() {
        Composer.setTracer(tracer)
        val app = RuntimeEnvironment.getApplication() as ZappApp
        runBlocking { app.repository.addM3u("Mine", "http://127.0.0.1:${server.localPort}/a.m3u", null) }
        val vm = AppViewModel(app)
        vm.settings.preview = false
        val playback = Playback(app, CoroutineScope(Dispatchers.Main), vm.settings) { "" }
        repeat(150) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            if (vm.categories.value.none { Tidy.isId(it.id) }) Thread.sleep(25)
        }
        rule.runOnUiThread {
            if (vm.categories.value.none { it.inside }) vm.toggleCountry("UK")
            vm.selectCategory(Tidy.id("UK", Tidy.Genre.News))
        }
        val tick = mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent { ZappTheme { LiveScreen(vm, playback, tick.intValue) {} } }
        settle(1_500)
        rule.runOnUiThread { tick.intValue = 1 }
        settle(1_500)
        assertTrue("the news", there("Sky News") && there("United Kingdom  ·  News"))

        // One step down: the highlight moves, and until you rest nothing else is touched.
        synchronized(built) { built.clear() }
        counting = true
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        settle(200)
        counting = false
        assertEquals("the page: $built", 0, count("LiveScreen"))
        assertEquals("the channels: $built", 0, count("ChannelItem"))
        assertTrue("the category lines: $built", count("CategoryItemRow") <= 2)
        settle(1_200)
        assertTrue("then the list", there("Kids") && there("CBeebies"))
        assertFalse(there("Sky News"))
        // In their order, from the list's index.
        val shown = (kids + "Nick Jr Too").filter { there(it) }
        assertTrue("$shown", shown.size >= 6 && shown.first() == "CBBC")

        // Opening it: one new width, from the first frame that has it, and then only sliding.
        fun width() = rule.onNodeWithTag("channels", useUnmergedTree = true).fetchSemanticsNode().size.width
        val narrow = width()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        val widths = ArrayList<Int>()
        repeat(60) {
            Thread.sleep(4)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            rule.mainClock.advanceTimeByFrame()
            widths += width()
        }
        assertEquals("$widths", 2, (widths + narrow).distinct().size)
        assertEquals("$widths", widths.sorted(), widths)
        assertEquals((200 + 18) * 2, widths.last() - narrow)

        // Back: the categories again, in one go too.
        press(KeyEvent.KEYCODE_BACK)
        settle(800)
        assertEquals(narrow, width())
        rule.runOnUiThread { playback.player.release() }
        server.close()
    }

    @Test
    fun backCountsOnlyWhereItBegan() {
        fun e(action: Int, repeat: Int = 0) = androidx.compose.ui.input.key.KeyEvent(KeyEvent(0, 0, action, KeyEvent.KEYCODE_BACK, repeat))
        val down = KeyEvent.ACTION_DOWN
        val up = KeyEvent.ACTION_UP
        // Held in the list: the player opens half way through, and hears the rest of it.
        val opened = BackPress()
        assertFalse(opened.onKey(e(down, 5)) || opened.onKey(e(down, 6)) || opened.onKey(e(up)))
        // A press of its own closes it, once.
        assertFalse(opened.onKey(e(down)))
        assertTrue(opened.onKey(e(up)))
        assertFalse(opened.onKey(e(up)))
    }
}
