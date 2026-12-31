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
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.hasText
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

    private val story = "When a famous red bag is stolen by a rogue helper with a grudge, winter itself is suddenly at risk. With the biggest night of the year fast approaching, its owner recruits a thief, who quickly assembles a crew of skilled misfits to win it back before anyone finds out."

    private fun film(n: String) = MetaPreview("tt90000$n", "movie", "Film $n", null, "poster", "https://x.example/$n.jpg", null, story, "2026", "7.1", listOf("Drama"))

    private var turn by mutableStateOf(0)

    private fun open(rateFirst: Boolean, count: Int = 6) {
        val app = RuntimeEnvironment.getApplication() as ZappApp
        mvm = MediaViewModel(app)
        val play = FocusRequester()
        val mini = FocusRequester()
        val rate = FocusRequester()
        val suggestions = (1..count).map { MediaViewModel.Suggestion(film("$it"), "Because you watched Film 0", null, "98 min") }
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                androidx.compose.runtime.key(turn) {
                    Box(Modifier.fillMaxSize()) {
                        PostPlayPage(
                            mvm = mvm,
                            suggestions = suggestions,
                            finished = film("0"),
                            rateFirst = rateFirst,
                            over = over,
                            playFocus = play, miniFocus = mini, rateFocus = rate,
                            onPlay = { did = "play " + it.name },
                            onDetails = { did = "details " + it.name },
                        )
                        if (!over) EndMini("Credits", mini, play, rate, Modifier.align(Alignment.TopEnd).padding(end = EndMiniEnd, top = EndMiniTop).size(EndMiniWidth, EndMiniHeight)) { did = "credits" }
                    }
                }
            }
        }
        settle(1_200)
    }

    @Test
    fun alongTheRowAndBackToPlay() {
        open(rateFirst = false)
        assertEquals("play Film 1", ok())
        press(right)
        assertEquals("details Film 1", ok())
        // Down to the card of what's shown; along it, the page follows.
        press(down)
        assertEquals("details Film 1", ok())
        press(right, right)
        assertEquals("details Film 3", ok())
        press(up)
        assertEquals("play Film 3", ok())
        press(down)
        assertEquals("details Film 3", ok())
        // To its end and no further, and Up straight after a quick press is for the card you were on.
        press(right, right, right, right, right)
        assertEquals("details Film 6", ok())
        for (k in listOf(left, up)) rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, k))
            rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, k))
        }
        settle()
        assertEquals("play Film 5", ok())
        press(down, left, left, left, left, left, left, down)
        assertEquals("details Film 1", ok())
        press(up, left)
        assertEquals("play Film 1", ok())
    }

    @Test
    fun theRatingTheCreditsAndTheButtons() {
        open(rateFirst = true)
        // It starts on the thumbs up; rated, it's on Play.
        assertEquals(null, ok())
        settle(900)
        assertEquals(com.zapp.tv.data.Rating.Like, mvm.ratingOf("tt900000"))
        assertEquals("play Film 1", ok())
        // Up to the rating, up from that to the credits, and back the same way.
        press(up, up)
        assertEquals("credits", ok())
        press(up, right)
        assertEquals("credits", ok())
        press(down, down)
        assertEquals("play Film 1", ok())
        // From the credits, Left is to Play; from Details, Right is to the rating, and off its left end back to Play.
        press(up, up, left)
        assertEquals("play Film 1", ok())
        press(right, right, right, right, up)
        assertEquals("credits", ok())
        press(down, left, left)
        assertEquals("play Film 1", ok())
    }

    @Test
    fun theCreditsEndingLeavesTheRemoteOnPlay() {
        open(rateFirst = false)
        press(up, up)
        assertEquals("credits", ok())
        rule.runOnUiThread { over = true }
        settle(1_000)
        assertEquals("play Film 1", ok())
        // Chosen already: it stays where it is.
        press(down, right)
        assertEquals("details Film 2", ok())
    }

    @Test
    fun oneSuggestionHasNoRow() {
        open(rateFirst = false, count = 1)
        assertEquals(null, rect("More to watch"))
        press(down, right)
        assertEquals("details Film 1", ok())
    }

    // ------------------------------------------------------------------ how it looks

    private fun rect(text: String): Rect? = rule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.boundsInRoot

    private fun light(c: Int): Double {
        fun lin(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin(android.graphics.Color.red(c)) + 0.7152 * lin(android.graphics.Color.green(c)) + 0.0722 * lin(android.graphics.Color.blue(c))
    }

    /** In every theme, with pure white pictures: everything in its place, nothing on top of anything, and readable. */
    @Test
    @OptIn(coil3.annotation.DelicateCoilApi::class)
    fun everyThemeIsLaidOutAndReadable() {
        val app = RuntimeEnvironment.getApplication() as ZappApp
        coil3.SingletonImageLoader.setUnsafe(
            coil3.ImageLoader.Builder(app).components {
                add(coil3.intercept.Interceptor { chain ->
                    if ("logo" in chain.request.data.toString()) coil3.request.ErrorResult(null, chain.request, IllegalStateException("none"))
                    else coil3.request.SuccessResult(coil3.ColorImage(android.graphics.Color.WHITE, 1920, 1080), chain.request, coil3.decode.DataSource.MEMORY)
                })
            }.build(),
        )
        val faults = ArrayList<String>()
        try {
            open(rateFirst = false)
            for (look in Look.entries) {
                rule.runOnUiThread {
                    mvm.settings.look = look.id
                    turn++
                }
                settle(1_800)
                fun need(t: String): Rect = rect(t) ?: Rect.Zero.also { faults += "${look.label}: no \"$t\"" }
                val more = rect("More to watch") ?: need("MORE TO WATCH")
                val left = listOf(need("Because you watched"), need("Film 1"), need("IMDb 7.1"), need("When a famous red bag"), need("Play"), more)
                left.zipWithNext { a, b -> if (a.bottom > b.top + 1f) faults += "${look.label}: $a runs into $b" }
                if (left.first().top < 80f) faults += "${look.label}: too high ${left.first()}"
                left.forEach { if (it.left < 80f || it.right > 1100f) faults += "${look.label}: too wide $it" }
                if (need("IMDb 7.1").height > 50f) faults += "${look.label}: the facts take two lines"
                val how = need("How was it?")
                val credits = need("Credits")
                if (how.top < (40 + 126) * 2 || how.left < (960 - 56 - 224) * 2 || how.left > credits.left + 40) faults += "${look.label}: rating at $how, credits at $credits"
                // The cards end above the edge of the screen.
                if (more.bottom + 80 * 2 > 1080f - 30f) faults += "${look.label}: the row is too low, $more"
                var b: android.graphics.Bitmap? = null
                rule.runOnUiThread {
                    val v = rule.activity.window.decorView
                    b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
                }
                for ((n, r) in listOf("reason" to left[0], "facts" to left[2], "story" to left[3], "more" to more, "rating" to how)) {
                    val all = ArrayList<Double>()
                    for (y in r.top.toInt() until r.bottom.toInt()) for (x in r.left.toInt() until r.right.toInt() step 2) all += light(b!!.getPixel(x, y))
                    if (all.isEmpty()) continue
                    all.sort()
                    val c = (all[(all.size * 0.985).toInt()] + 0.05) / (all[all.size / 2] + 0.05)
                    if (c < 4.5) faults += "${look.label}: $n stands out only ${"%.1f".format(c)}"
                }
                // And there is a picture (between the words and the credits).
                if (light(b!!.getPixel(1230, 160)) < 0.25) faults += "${look.label}: no picture"
            }
        } finally {
            coil3.SingletonImageLoader.reset()
            app.settings.look = "axon"
        }
        assertEquals(emptyList<String>(), faults)
    }
}
