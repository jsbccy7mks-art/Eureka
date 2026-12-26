package com.zapp.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.zapp.tv.addons.MetaPreview
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Discover with a filter on: the posters fill the page, and the remote goes through them in straight lines. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class DiscoverGridTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var focused = ""
    private var pending by mutableStateOf<String?>("tt1")

    @Before fun hooks() {
        StillHooks.frames = ArrayList()
    }

    @After fun unhook() {
        StillHooks.frames = null
        StillHooks.on = null
    }

    private fun press(code: Int, times: Int = 1) = repeat(times) {
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
            rule.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        }
        frames(30)
    }

    private fun frames(n: Int) = repeat(n) {
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        rule.mainClock.advanceTimeByFrame()
    }

    /** The left and right edges of the card with focus, in dp. */
    private fun edges(): Pair<Float, Float> = StillHooks.on!!.requireLayoutCoordinates().let { it.positionInRoot().x / 2 to (it.positionInRoot().x + it.size.width) / 2 }

    @Test
    fun sevenAcrossFromEdgeToEdge() {
        // Beside the sidebar, and with it hidden.
        for (page in listOf(888.dp, 960.dp)) {
            val (across, card) = posterFit(page)
            assertEquals(7, across)
            assertEquals(page.value - 96f, (card * across + 12.dp * (across - 1)).value, 0.01f)
            assertTrue("$card", card >= 100.dp && card <= 122.dp)
        }
    }

    @Test
    fun theRemoteGoesThroughIt() {
        val titles = List(60) { MetaPreview("tt${it + 1}", "movie", "Film ${it + 1}", null, "poster", null, null, null, null, null, emptyList()) }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().padding(start = 72.dp)) {
                    BoxWithConstraints(Modifier.fillMaxSize()) {
                        val (across, card) = posterFit(maxWidth)
                        TvColumn(Modifier.fillMaxSize(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
                            posterGrid("grid", "Films on HBO Max", null, titles.chunked(across), card, false, pending, { pending = null }, { _, m -> focused = m.id }, {})
                        }
                    }
                }
            }
        }
        frames(60)
        assertEquals("tt1", focused)
        assertEquals(120f, edges().first, 1f)
        press(android.view.KeyEvent.KEYCODE_DPAD_RIGHT, 6)
        assertEquals("tt7", focused)
        // The last one ends as far from the right as the first is from the left.
        assertEquals(912f, edges().second, 1.5f)
        for (row in 2..8) {
            press(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals("tt${row * 7}", focused)
        }
        // The last line is shorter: the nearest there is.
        press(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals("tt60", focused)
        press(android.view.KeyEvent.KEYCODE_DPAD_UP, 8)
        assertTrue(focused, focused.removePrefix("tt").toInt() <= 7)
    }

    @Test
    fun hboMaxIsOneOfTheServices() {
        assertEquals("HBO Max", UK_SERVICES.single { it.first == 1899 }.second)
        assertTrue("1899" in ALL_SERVICES.split('|'))
    }
}
