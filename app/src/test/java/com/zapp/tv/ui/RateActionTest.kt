package com.zapp.tv.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.zapp.tv.data.Rating
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The rating button on the details page: OK opens it out on the one you gave, OK on one rates it
 * and closes it, the same one again clears it, and Back or moving off closes it as it was, with
 * focus never lost. Runs with every build (and blocks it).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class RateActionTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun key(code: Int) {
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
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

    /** The label of the button with focus (null: nothing has focus). */
    private fun focused(): String? =
        rule.onAllNodes(isFocused(), useUnmergedTree = true).fetchSemanticsNodes()
            .firstNotNullOfOrNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() }

    private fun showing(label: String) =
        rule.onAllNodes(hasContentDescription(label), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test fun opensPicksClearsAndCloses() {
        val rating = mutableStateOf<Rating?>(null)
        val start = FocusRequester()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                var startFocused by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    repeat(10) {
                        if (!startFocused) start.tryRequest()
                        kotlinx.coroutines.delay(100)
                    }
                }
                Row(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    FocusSurface(
                        onClick = {},
                        modifier = Modifier.semantics { contentDescription = "Sources" }.size(40.dp),
                        focusRequester = start,
                        onFocusChange = { startFocused = it },
                    ) {}
                    RateAction(rating.value) { rating.value = it }
                }
            }
        }
        settle(1500)
        assertEquals("starts on the button before it", "Sources", focused())

        // Closed and not rated: just the thumbs up.
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(300)
        assertEquals("Like", focused())
        assertTrue("closed, the others shouldn't show", !showing("Dislike") && !showing("Love"))

        // OK opens it, still on the thumbs up; right to the heart and OK rates it and closes it.
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        settle(400)
        assertTrue("open, all three should show", showing("Dislike") && showing("Love"))
        assertEquals("opens on the one showing", "Like", focused())
        key(KeyEvent.KEYCODE_DPAD_RIGHT)
        settle(300)
        assertEquals("Love", focused())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        settle(600)
        assertEquals(Rating.Love, rating.value)
        assertEquals("stays on the heart once closed", "Love", focused())
        assertTrue("closed after picking", !showing("Dislike") && !showing("Like"))

        // OK opens it on the heart; OK on the heart again clears it, and focus goes to the thumbs up
        // that takes its place.
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        settle(400)
        assertEquals("opens on the one you gave", "Love", focused())
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        settle(700)
        assertNull("the same one again clears it", rating.value)
        assertEquals("focus moves to the thumbs up", "Like", focused())
        assertTrue("closed after clearing", !showing("Dislike") && !showing("Love"))

        // Open, left to thumbs down, then Back: closed, unchanged, back on the thumbs up.
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        settle(400)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        settle(300)
        assertEquals("Dislike", focused())
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle(600)
        assertNull("Back changes nothing", rating.value)
        assertEquals("Back lands on the one that stays", "Like", focused())
        assertTrue("closed after Back", !showing("Dislike") && !showing("Love"))

        // Open, then off it to the left: it closes, unchanged.
        key(KeyEvent.KEYCODE_DPAD_CENTER)
        settle(400)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        settle(300)
        key(KeyEvent.KEYCODE_DPAD_LEFT)
        settle(600)
        assertEquals("Sources", focused())
        assertNull(rating.value)
        assertTrue("closed after moving off", !showing("Dislike") && !showing("Love"))
    }
}
