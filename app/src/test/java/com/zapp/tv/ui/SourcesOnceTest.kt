package com.zapp.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import com.zapp.tv.ZappApp
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.addons.StreamBatch
import com.zapp.tv.addons.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Between Play and the film: it's started once, and the list of sources isn't seen. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class SourcesOnceTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var starting by mutableStateOf(false)
    private val picks = ArrayList<StreamItem>()

    private fun source(addon: String, n: Int) = StreamItem(addon, "http://x.example/$addon$n.mkv", null, null, null, null, "2160p $addon $n", "", emptyMap(), "Film.2160p.$addon$n.mkv", null)

    private fun listShows() = rule.onAllNodesWithText("All add-ons").fetchSemanticsNodes().isNotEmpty()

    /** Lets time go by, a tenth of a second at a time. */
    private fun wait(ms: Long, each: () -> Unit = {}) = repeat((ms / 100).toInt()) {
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        rule.mainClock.advanceTimeBy(100)
        each()
    }

    @Test
    fun noDolbyVisionWaitsForTheOtherAddOns() {
        val mvm = MediaViewModel(RuntimeEnvironment.getApplication() as ZappApp)
        mvm.settings.hdrMode = 3
        val film = MetaPreview("tt901", "movie", "A Film", null, "poster", null, null, null, null, null, emptyList())
        fun version(addon: String, name: String) = StreamItem(addon, "http://x.example/$name", null, null, null, null, name, "", emptyMap(), name, null)
        val before = mvm.prefetchStreams("movie", "tt901")
        // (With no add-ons set up here it's done at once: put back to still waiting for one.)
        repeat(200) {
            if (!before.finished.value) {
                org.robolectric.shadows.ShadowLooper.idleMainLooper()
                Thread.sleep(20)
            }
        }
        assertTrue(before.finished.value)
        before.finished.value = false
        val dv = version("One", "Film.2160p.WEB-DL.Dolby.Vision.HDR.H265.mkv")
        before.batches.add(StreamBatch("One", listOf(dv), null))
        // You watched the Dolby Vision one before you changed the setting.
        mvm.rememberSource("tt901", "tt901", dv)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                SourcesOverlay(
                    mvm, PlayRequest(film, null, emptyList(), 60_000L, autoPlay = true, useLast = true),
                    onPick = { s, _ -> picks += s; starting = true }, onClose = {}, starting = starting,
                )
            }
        }
        wait(3_000)
        assertEquals(emptyList<StreamItem>(), picks)
        val plain = version("Two", "Film.2160p.WEB-DL.HDR10.H265.mkv")
        rule.runOnUiThread { before.batches.add(StreamBatch("Two", listOf(plain), null)) }
        wait(13_000)
        assertEquals(listOf(plain), picks)
    }

    @Test
    fun aFilmIsStartedOnceAndTheListStaysAway() {
        val mvm = MediaViewModel(RuntimeEnvironment.getApplication() as ZappApp)
        val film = MetaPreview("tt900", "movie", "A Film", null, "poster", null, null, null, null, null, emptyList())
        val before = mvm.prefetchStreams("movie", "tt900")
        before.batches.add(StreamBatch("One", listOf(source("One", 1), source("One", 2)), null))
        // You were part-way through the second one.
        mvm.rememberSource("tt900", "tt900", source("One", 2))
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                SourcesOverlay(
                    mvm, PlayRequest(film, null, emptyList(), 60_000L, autoPlay = true, useLast = true),
                    onPick = { s, _ -> picks += s; starting = true }, onClose = {}, starting = starting,
                )
            }
        }
        val away = { assertFalse("the list shows", listShows()) }
        wait(500, away)
        assertEquals(listOf("2160p One 2"), picks.map { it.name })
        // Another add-on answers while it starts, and the start takes its time.
        rule.runOnUiThread { before.batches.add(StreamBatch("Two", listOf(source("Two", 1)), null)) }
        wait(14_000, away)
        assertEquals(1, picks.size)
        // A moment between two parts of the start.
        rule.runOnUiThread { starting = false }
        wait(100, away)
        rule.runOnUiThread { starting = true }
        wait(1_000, away)
        // It gives up: now the list.
        rule.runOnUiThread { starting = false }
        wait(1_500)
        assertTrue(listShows())
        assertEquals(1, picks.size)
    }
}
