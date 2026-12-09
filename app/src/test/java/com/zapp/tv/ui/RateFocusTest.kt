package com.zapp.tv.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.zapp.tv.ZappApp
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.data.Rating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Rate films and series keeps focus where you are: after a rating, after "Haven't seen it" (hold
 * OK) and after "Show more". Runs with every build (and blocks it).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
@OptIn(ExperimentalTestApi::class)
class RateFocusTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun title(i: Int) = MetaPreview("tt${1000 + i}", if (i % 2 == 0) "movie" else "series", "Title $i", null, "poster", null, null, null, "2024", null, emptyList())

    private fun send(e: KeyEvent) {
        rule.activity.dispatchKeyEvent(e)
    }

    private fun key(code: Int) {
        rule.runOnUiThread {
            send(KeyEvent(KeyEvent.ACTION_DOWN, code))
            send(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        rule.mainClock.advanceTimeBy(300)
    }

    private fun longPress(code: Int) {
        rule.runOnUiThread {
            val t = android.os.SystemClock.uptimeMillis()
            send(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
            send(KeyEvent(t, t + 500, KeyEvent.ACTION_DOWN, code, 1))
            send(KeyEvent(t, t + 600, KeyEvent.ACTION_UP, code, 0))
        }
        rule.mainClock.advanceTimeBy(300)
    }

    /** Lets the main looper catch up, moving the clock as it goes. */
    private fun settle(ms: Long) {
        var left = ms
        while (left > 0) {
            Thread.sleep(40)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            rule.mainClock.advanceTimeBy(100)
            left -= 100
        }
    }

    private fun hasFocus() = rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty()

    @Test fun focusStaysWhereYouAre() {
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val mvm = MediaViewModel(app)
        rule.mainClock.autoAdvance = false
        val batches = ArrayDeque(listOf((0 until 30).map(::title), (30 until 60).map(::title)))
        val focused = mutableStateOf("none")
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    RateAFewScreen(mvm, testBatch = { batches.removeFirstOrNull() ?: emptyList() }, onCardFocus = { focused.value = it }) {}
                }
            }
        }
        settle(1500)
        assertEquals("the first card starts with focus", "tt1000", focused.value)

        // OK rates (Like), and focus stays on the card.
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        settle(300)
        assertEquals(Rating.Like, mvm.ratingOf("tt1000"))
        assertEquals("tt1000", focused.value)
        assertTrue("focus lost after rating", hasFocus())

        // Hold OK on the next one: hidden for good (not rated), and focus moves to the card that took its place.
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(300)
        assertEquals("tt1001", focused.value)
        longPress(KeyEvent.KEYCODE_DPAD_CENTER)
        settle(600)
        assertTrue("hidden title not saved", "tt1001" in mvm.settings.rateHiddenIds)
        assertNull(mvm.ratingOf("tt1001"))
        assertEquals("focus should move on to the card that took its place", "tt1002", focused.value)
        assertTrue("focus lost after hiding", hasFocus())

        // Down to "Show more" and OK: the next batch arrives and its first card has focus.
        repeat(12) { key(KeyEvent.KEYCODE_DPAD_DOWN) }
        settle(300)
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        settle(1500)
        assertEquals("the first card of the new batch should have focus", "tt1030", focused.value)
        assertTrue("focus lost after Show more", hasFocus())
    }
}
