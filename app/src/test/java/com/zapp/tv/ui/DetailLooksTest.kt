package com.zapp.tv.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import coil3.ColorImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.request.ErrorResult
import coil3.request.SuccessResult
import com.zapp.tv.ZappApp
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.data.TmdbDetails
import com.zapp.tv.data.TmdbPerson
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The details page in every theme and every layout: everything in its place, and readable over the worst picture there is (a white one). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
@OptIn(coil3.annotation.DelicateCoilApi::class)
class DetailLooksTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = RuntimeEnvironment.getApplication() as ZappApp
    private lateinit var mvm: MediaViewModel

    @Before fun whitePictures() {
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(app).components {
                add(coil3.intercept.Interceptor { chain ->
                    // No logo, so the name is in lettering; every other picture is plain white.
                    if ("logo" in chain.request.data.toString()) ErrorResult(null, chain.request, IllegalStateException("none"))
                    else SuccessResult(ColorImage(android.graphics.Color.WHITE, 1920, 1080), chain.request, coil3.decode.DataSource.MEMORY)
                })
            }.build(),
        )
    }

    @After fun putBack() {
        SingletonImageLoader.reset()
        app.settings.detailStyle = "auto"
        app.settings.look = "axon"
    }

    private fun settle(ms: Long) {
        var left = ms
        while (left > 0) {
            Thread.sleep(15)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            rule.mainClock.advanceTimeBy(100)
            left -= 100
        }
    }

    private fun node(text: String): SemanticsNode? = rule.onAllNodes(hasText(text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()

    private fun box(what: String, text: String): Rect = (node(text) ?: throw AssertionError("$what: no \"$text\"")).boundsInRoot

    private fun picture(): Bitmap {
        var b: Bitmap? = null
        rule.runOnUiThread {
            val v = rule.activity.window.decorView
            b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        return b!!
    }

    private fun luminance(c: Int): Double {
        fun lin(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * lin(android.graphics.Color.red(c)) + 0.7152 * lin(android.graphics.Color.green(c)) + 0.0722 * lin(android.graphics.Color.blue(c))
    }

    /** How far the lettering in [r] stands out from what's behind it (4.5 is the usual least for reading). */
    private fun contrast(b: Bitmap, r: Rect): Double {
        val all = ArrayList<Double>()
        for (y in r.top.toInt() until r.bottom.toInt()) for (x in r.left.toInt() until r.right.toInt() step 2) all += luminance(b.getPixel(x, y))
        all.sort()
        return (all[(all.size * 0.985).toInt()] + 0.05) / (all[all.size / 2] + 0.05)
    }

    private fun show(looks: List<Look>) {
        mvm = MediaViewModel(app)
        mvm.settings.setSecret("tmdbKey", "abc")
        mvm.tmdb.know(
            "tt900900", "movie",
            TmdbDetails(
                tmdbId = 1, type = "movie", tagline = "Naughty, meet nice.", certification = "PG", network = "Grey Harbour Productions", createdBy = listOf("Adam Longsurname"),
                writers = emptyList(), music = emptyList(), cast = listOf(TmdbPerson(1, "Alan Richardson", null, null), TmdbPerson(2, "Arnold Schwarzenberger", null, null)),
                reviews = emptyList(), recommendations = emptyList(), backdrop = "https://image.tmdb.org/t/p/w1280/white.jpg",
            ),
        )
        val film = MetaPreview(
            "tt900900", "movie", "The Long Winter Road", null, "poster", "https://x.example/addon.jpg", null,
            "When a famous red bag is stolen by a rogue helper with a grudge, winter itself is suddenly at risk. With the biggest night of the year fast approaching, its owner recruits a thief, who quickly assembles a crew of skilled misfits to win it back.",
            "2026", "5.6", listOf("Action", "Comedy", "Crime"),
        )
        // Every fault in every theme, not just the first.
        val faults = ArrayList<String>()
        fun check(what: String, ok: Boolean) { if (!ok) faults += what }
        fun same(what: String, want: Any?, got: Any?) = check("$what: $got, not $want", want == got)
        var turn by mutableIntStateOf(0)
        rule.mainClock.autoAdvance = false
        rule.setContent { ZappTheme { key(turn) { DetailScreen(mvm, DetailRequest("movie", "tt900900", film), 1, onPlay = {}, onClose = {}) } } }
        for (look in looks) for (style in DetailStyle.entries) {
            val what = "${look.label}, ${style.label}"
            rule.runOnUiThread {
                mvm.settings.look = look.id
                mvm.settings.detailStyle = style.id
                turn++
            }
            settle(2_600)
            assertEquals(what, look, LookState.look)
            assertEquals(what, style, LookState.detail)
            val made = box(what, "GREY HARBOUR")
            val name = box(what, "The Long Winter Road")
            val tagline = box(what, "Naughty, meet nice")
            val facts = box(what, "IMDb 5.6")
            val story = box(what, "When a famous red bag")
            val down = box(what, "STORY, CAST AND MORE")
            val play = box(what, "Play")
            // One under the other, none touching, all on the screen.
            val order = listOf("made" to made, "name" to name, "tagline" to tagline, "facts" to facts, "story" to story, "down" to down, "play" to play)
            order.zipWithNext { (a, x), (b, y) -> check("$what: $a $x runs into $b $y", x.bottom <= y.top + 1f) }
            check("$what: $made", made.top >= 40f)
            check("$what: $play", play.bottom <= 1080f - 40f)
            order.forEach { (n, r) -> check("$what: $n $r", r.left >= 60f && r.right <= 1860f) }
            // Everything about it on one line, and no badges.
            same("$what: one line", true, facts.height < 50f)
            for (gone in listOf("4K", "DOLBY VISION", "ATMOS")) same("$what: $gone", null, node(gone))
            // The buttons are one height, in one line.
            val buttons = rule.onAllNodes(hasTestTag(ACTION_TAG), useUnmergedTree = true).fetchSemanticsNodes()
            check("$what: ${buttons.size} buttons", buttons.size >= 4)
            same("$what: heights", 1, buttons.map { it.size.height }.distinct().size)
            same("$what: tops", 1, buttons.map { it.positionInRoot.y.toInt() }.distinct().size)
            // Readable over white, which really is there.
            val b = picture()
            for ((n, r) in listOf("made" to made, "tagline" to tagline, "facts" to facts, "story" to story, "down" to down)) {
                val c = contrast(b, r)
                check("$what: $n stands out only ${"%.1f".format(c)}", c >= 4.5)
            }
            if (style != DetailStyle.Poster) {
                val at = if (style == DetailStyle.Centred) 960 to 160 else 1700 to 200
                check("$what: no picture", luminance(b.getPixel(at.first, at.second)) > 0.5)
                // Its dark side is dark, with no colour of its own.
                if (style != DetailStyle.Centred) b.getPixel(100, 200).let { c ->
                    val rgb = listOf(android.graphics.Color.red(c), android.graphics.Color.green(c), android.graphics.Color.blue(c))
                    check("$what: left side $rgb", rgb.max() < 60 && rgb.max() - rgb.min() <= 14)
                }
            }
        }
        assertTrue(faults.joinToString("\n", prefix = "${faults.size}:\n"), faults.isEmpty())
    }

    @Test fun axon() = show(listOf(Look.Axon, Look.Showcase))

    @Test fun cinemaAndBold() = show(listOf(Look.Cinema, Look.Bold))

    @Test fun adaptive() = show(listOf(Look.Adaptive))

    @Test
    fun theBestLikedPictureWithoutWriting() {
        fun pic(path: String, votes: Int, average: Double, lang: String? = null, width: Int = 3840) =
            JSONObject().put("file_path", path).put("vote_count", votes).put("vote_average", average).put("iso_639_1", lang ?: JSONObject.NULL).put("width", width)
        val t = app.tmdb
        // Dozens of eights beat one ten; one with writing on it doesn't count, nor a small one when there's a sharp one.
        assertEquals("/b", t.bestBackdrop(JSONArray(listOf(pic("/a", 1, 10.0), pic("/b", 40, 8.0), pic("/c", 90, 9.5, "en"), pic("/d", 80, 9.0, width = 1280)))))
        // No votes yet: TMDB's own order.
        assertEquals("/a", t.bestBackdrop(JSONArray(listOf(pic("/a", 0, 0.0), pic("/b", 0, 0.0)))))
        assertEquals("/d", t.bestBackdrop(JSONArray(listOf(pic("/d", 2, 5.0, width = 1280)))))
        assertEquals(null, t.bestBackdrop(null))
        assertEquals("https://image.tmdb.org/t/p/original/a.jpg", fullRes("https://image.tmdb.org/t/p/w1280/a.jpg"))
        assertEquals(null, fullRes("https://images.metahub.space/background/large/tt1/img"))
    }
}
