package com.zapp.tv.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.zapp.tv.ZappApp
import com.zapp.tv.addons.MetaPreview
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The remote on the screen at the end of a film. OK tells where it is. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class PostPlayTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var did: String? = null
    private var over by mutableStateOf(false)
    private lateinit var mvm: MediaViewModel

    private val up = KeyEvent.KEYCODE_DPAD_UP
    private val down = KeyEvent.KEYCODE_DPAD_DOWN
    private val left = KeyEvent.KEYCODE_DPAD_LEFT
    private val right = KeyEvent.KEYCODE_DPAD_RIGHT

    private fun settle(ms: Long = 700) {
        var gone = 0L
        while (gone < ms) {
            Thread.sleep(8)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            rule.mainClock.advanceTimeBy(48)
            gone += 48
        }
    }

    private fun press(vararg codes: Int) = codes.forEach { code ->
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        settle()
    }

    /** What OK does where the remote is now. */
    private fun ok(): String? {
        did = null
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        return did
    }

    private fun film(n: String) = MetaPreview("tt90000$n", "movie", "Film $n", null, "poster", null, null, "What happens in film $n.", "2026", "7.1", listOf("Drama"))

    private fun open(rateFirst: Boolean) {
        val app = RuntimeEnvironment.getApplication() as ZappApp
        mvm = MediaViewModel(app)
        val play = FocusRequester()
        val mini = FocusRequester()
        val rate = FocusRequester()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize()) {
                    PostPlayPage(
                        mvm = mvm,
                        suggestions = listOf("1", "2", "3").map { MediaViewModel.Suggestion(film(it), "People also watched", null) },
                        finished = film("0"),
                        rateFirst = rateFirst,
                        over = over,
                        playFocus = play, miniFocus = mini, rateFocus = rate,
                        onPlay = { did = "play " + it.name },
                        onDetails = { did = "details " + it.name },
                    )
                    if (!over) EndMini("Credits", mini, play, rate, Modifier.align(Alignment.TopEnd).padding(end = 56.dp, top = 40.dp).size(EndMiniWidth, EndMiniHeight)) { did = "credits" }
                }
            }
        }
        settle(1_200)
    }

    @Test
    fun goingThroughTheTitlesNeverLosesTheRemote() {
        open(rateFirst = false)
        assertEquals("play Film 1", ok())
        press(right)
        assertEquals("details Film 1", ok())
        // On to the next, on its Play; and the next.
        press(right)
        assertEquals("play Film 2", ok())
        press(right, right)
        assertEquals("play Film 3", ok())
        // The last one: Right stops at its Details.
        press(right, right, right)
        assertEquals("details Film 3", ok())
        // Back through them.
        press(left)
        assertEquals("play Film 3", ok())
        press(left, left)
        assertEquals("play Film 1", ok())
        press(left, down)
        assertEquals("play Film 1", ok())
        // Quickly, without waiting for one to come before going on to the next.
        repeat(4) {
            rule.runOnUiThread {
                rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, right))
                rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, right))
            }
            rule.mainClock.advanceTimeBy(32)
        }
        settle()
        assertEquals("play Film 3", ok())
    }

    @Test
    fun theRatingTheCreditsAndTheButtons() {
        open(rateFirst = true)
        // It starts on the thumbs up; rated, it's on Play.
        assertEquals(null, ok())
        settle(900)
        assertEquals(com.zapp.tv.data.Rating.Like, mvm.ratingOf("tt900000"))
        assertEquals("play Film 1", ok())
        // Up to the rating, right along it to the credits, and down from there to Play.
        press(up, right, right)
        assertEquals("credits", ok())
        press(up, right)
        assertEquals("credits", ok())
        press(down)
        assertEquals("play Film 1", ok())
        // From Details up and down again: Play.
        press(right, up, down)
        assertEquals("play Film 1", ok())
    }

    @Test
    fun theCreditsEndingLeavesTheRemoteOnPlay() {
        open(rateFirst = false)
        press(up, right, right)
        assertEquals("credits", ok())
        rule.runOnUiThread { over = true }
        settle(1_000)
        assertEquals("play Film 1", ok())
        // Chosen already: it stays where it is.
        press(right, right)
        assertEquals("play Film 2", ok())
    }
}
