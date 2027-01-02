package com.zapp.tv.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.zapp.tv.ZappApp
import com.zapp.tv.addons.MetaPreview
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Collections

/** Home as you move about it: the next row is there before you press Down, and the header's picture is read before it's shown. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
@OptIn(coil3.annotation.DelicateCoilApi::class)
class HomeStepTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val read = Collections.synchronizedList(ArrayList<String>())
    private val made = HashSet<String>()
    private var focused by mutableStateOf<HeroItem?>(null)

    @After
    fun after() = coil3.SingletonImageLoader.reset()

    private fun frame(n: Int = 1) = repeat(n) {
        Thread.sleep(6)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        rule.mainClock.advanceTimeByFrame()
    }

    private fun press(code: Int) = rule.runOnUiThread {
        rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }

    private fun there(text: String) = rule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().any { it.boundsInRoot.width > 0f }

    private fun film(r: Int, c: Int) = MetaPreview("tt$r${100 + c}", "movie", "Film $r-$c", null, "poster", "https://x.example/pic-$r-$c.jpg", "https://x.example/logo-$r-$c.png", "About it", "2026", "7.1", listOf("Drama"))

    private fun open(): MediaViewModel {
        val app = RuntimeEnvironment.getApplication() as ZappApp
        coil3.SingletonImageLoader.setUnsafe(
            coil3.ImageLoader.Builder(app).components {
                add(coil3.intercept.Interceptor { chain ->
                    val url = chain.request.data.toString()
                    read += url
                    // (The names are easier to look for than a logo.)
                    if ("logo" in url) coil3.request.ErrorResult(null, chain.request, IllegalStateException("none"))
                    else coil3.request.SuccessResult(coil3.ColorImage(android.graphics.Color.GRAY, 1280, 720), chain.request, coil3.decode.DataSource.MEMORY)
                })
            }.build(),
        )
        val mvm = MediaViewModel(app)
        val first = FocusRequester()
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                ImmersiveLayout(mvm, focused = { focused }, trailers = false) {
                    items(12, key = { it }) { r ->
                        Column {
                            RowHeader("Row $r")
                            TvRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(start = RowInset, end = RowInset)) {
                                items(20, key = { it }) { c ->
                                    remember { made += "$r-$c" }
                                    val m = film(r, c)
                                    PosterCard(
                                        meta = m,
                                        modifier = if (r == 0 && c == 0) Modifier.focusRequesterSafe(first) else Modifier,
                                        onFocus = {
                                            focused = HeroItem(m, "Row $r")
                                            Beside.on(List(20) { film(r, it) }, c)
                                        },
                                        onClick = {},
                                        width = 114.dp,
                                        showTitle = true,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        frame(20)
        rule.runOnUiThread { first.requestFocus() }
        frame(90)
        return mvm
    }

    /** The cards in sight, by their titles. */
    private fun cards() = (0 until 12).flatMap { r -> (0 until 20).map { c -> r to c } }.filter { (r, c) ->
        rule.onAllNodes(hasText("Film $r-$c"), useUnmergedTree = true).fetchSemanticsNodes().any { it.boundsInRoot.top > 440f && it.boundsInRoot.width > 0f }
    }.map { (r, c) -> "$r-$c" }

    @Test
    fun theNextRowIsThereBeforeYouPressDown() {
        open()
        val sights = ArrayList<Int>()
        repeat(4) { n ->
            val before = made.toSet()
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            frame(8)
            val shown = cards()
            sights += shown.size
            assertTrue("something's in sight: $shown", shown.size >= 8)
            assertEquals("step $n: built as it slid", emptyList<String>(), shown.filter { it !in before })
            frame(70)
            assertEquals("Row ${n + 1}", focused?.rowTitle)
        }
        // Not the whole page at once, though: that would be slow to open and heavy to keep.
        assertTrue("built too much: ${made.map { it.substringBefore('-') }.distinct().sorted()}", made.none { it.startsWith("9-") || it.startsWith("10-") || it.startsWith("11-") })
    }

    @Test
    fun theHeaderIsReadyForTheCardsBesideYou() {
        open()
        assertEquals("Film 0-0", focused?.meta?.name)
        assertTrue("the next ones' pictures: $read", read.any { "pic-0-1." in it } && read.any { "logo-0-1." in it } && read.any { "pic-0-2." in it })
        // (Not everyone's.)
        assertTrue(read.none { "pic-0-5." in it })
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        // The header keeps still while you might be passing, then changes soon after.
        fun header(name: String) = rule.onAllNodes(hasText(name), useUnmergedTree = true).fetchSemanticsNodes().any { it.boundsInRoot.top < 440f && it.boundsInRoot.width > 0f }
        frame(8)
        assertTrue(header("Film 0-0") && !header("Film 0-1"))
        frame(18)
        assertTrue("it should have changed by now", header("Film 0-1"))
        frame(30)
        assertTrue(!header("Film 0-0"))
        // Tapping along: nothing is fetched for the ones you pass.
        read.clear()
        repeat(4) {
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            frame(6)
        }
        assertTrue("$read", read.none { "pic-0-3." in it || "pic-0-4." in it })
        frame(40)
        assertTrue(header("Film 0-5"))
    }
}
