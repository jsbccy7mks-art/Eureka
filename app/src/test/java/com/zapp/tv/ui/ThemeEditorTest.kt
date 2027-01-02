package com.zapp.tv.ui

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.zapp.tv.ZappApp
import com.zapp.tv.data.Settings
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

/** Your own colours: each part goes where it should, words can always be read, and the remote finds its way about. */
@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class ThemeEditorTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app get() = RuntimeEnvironment.getApplication() as ZappApp
    private val s: Settings get() = app.settings

    private val up = KeyEvent.KEYCODE_DPAD_UP
    private val down = KeyEvent.KEYCODE_DPAD_DOWN
    private val left = KeyEvent.KEYCODE_DPAD_LEFT
    private val right = KeyEvent.KEYCODE_DPAD_RIGHT
    private val ok = KeyEvent.KEYCODE_DPAD_CENTER
    private val back = KeyEvent.KEYCODE_BACK

    @Before
    @After
    fun asItWas() {
        s.look = "axon"
        s.themeParts = emptyMap()
        s.theme = "aurora"
        s.glowLevel = 1
        s.trueBlack = false
        s.artGlow = true
        SettingsHelp.clear()
    }

    private fun settle(ms: Long = 500) {
        var gone = 0L
        while (gone < ms) {
            Thread.sleep(6)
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

    private fun show(content: @Composable () -> Unit) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                // As much room as Settings has for it.
                CompositionLocalProvider(LocalHelpAtFoot provides true) { Box(Modifier.padding(start = 340.dp, top = 28.dp).width(580.dp).height(438.dp)) { content() } }
            }
        }
        settle(1_000)
    }

    private val at: String? get() = SettingsHelp.title
    private fun rect(text: String): Rect? = rule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.boundsInRoot

    // ------------------------------------------------------------------ the colours

    @Test
    fun readyMadeThemesAreAsTheyWere() {
        for (p in Palettes.all + LookPalettes.Bold + LookPalettes.Adaptive + LookPalettes.cinema(CinemaTone.Gold)) {
            ZappColors.palette = p
            assertEquals(p.brand2, ZappColors.Accent)
            assertEquals(p.brand1, ZappColors.AccentFrom)
            assertEquals(listOf(p.brand1, p.brand2), listOf(ZappColors.Glow1, ZappColors.Glow2))
            assertEquals(if (p.id == "mono") listOf(Color(0xFFC8C8C8), Color.White) else listOf(p.brand1, p.brand2), barColors())
            assertEquals(p.signal, ZappColors.Progress)
            assertEquals(Color(0xFFA3A7B4), ZappColors.Dim)
            assertEquals(Color(0xFF6B7080), ZappColors.Faint)
            assertEquals(ZappColors.Bg, ZappColors.OnFocus)
            assertEquals(Color.White, ZappColors.wordsOn(Color.White))
        }
        // And a theme of two swatches from before this.
        s.customColors = 3 to 9
        s.theme = "custom"
        assertEquals(Palettes.Swatches[3], ZappColors.Brand1)
        assertEquals(Palettes.Swatches[9], ZappColors.Accent)
        assertEquals(Color(0xFF07070A), ZappColors.Bg)
        assertEquals(Color(0xFF131318), ZappColors.Panel)
        assertEquals(lerp(Palettes.Swatches[3], Color.White, 0.8f), ZappColors.Focus)
        assertEquals(Color(0xFF6B7080), ZappColors.Faint)
        s.customColors = 0 to 7
    }

    @Test
    fun eachPartGoesWhereItShould() {
        val red = Color(0xFFE0162B)
        val gold = Color(0xFFFFC94A)
        s.theme = "custom"
        s.themeParts = mapOf(ThemePart.Bar1 to red)
        // One colour all the way along, unless the far end has its own.
        assertEquals(listOf(red, red), barColors())
        assertEquals(red, ZappColors.Progress)
        assertEquals(ZappColors.Brand2, ZappColors.Accent)
        s.themeParts = s.themeParts + (ThemePart.Bar2 to gold) + (ThemePart.Highlight to gold) + (ThemePart.Details to Color(0xFF22C58B)) + (ThemePart.Glow1 to red)
        assertEquals(listOf(red, gold), barColors())
        assertEquals(gold, ZappColors.Focus)
        assertEquals(gold, ZappColors.palette.ring)
        assertEquals(Color(0xFF22C58B), ZappColors.Accent)
        assertEquals(red, ZappColors.Glow2)
        // Kept as text, and back again.
        assertEquals(s.themeParts, OwnTheme.read(OwnTheme.write(s.themeParts)))
        assertEquals(emptyMap<ThemePart, Color>(), OwnTheme.read("not json"))
        // Another look has its own colours; back in Axon they're yours again.
        s.look = "cinema"
        assertEquals(null, ZappColors.palette.bar)
        s.look = "axon"
        assertEquals(listOf(red, gold), barColors())
    }

    @Test
    fun wordsCanAlwaysBeRead() {
        val poor = ArrayList<String>()
        fun check(what: String, a: Color, b: Color, least: Float) {
            val c = OwnTheme.contrast(a, b)
            if (c < least - 0.05f) poor += "$what ${OwnTheme.code(a)} on ${OwnTheme.code(b)}: $c"
        }
        val any = (0 until 360 step 30).flatMap { h -> listOf(0f, 0.5f, 1f).flatMap { st -> listOf(0.3f, 0.65f, 1f).map { Shade(h.toFloat(), st, it) } } }
        for (x in any) {
            val page = OwnTheme.colour(ThemePart.Background, x)
            val bright = OwnTheme.colour(ThemePart.Highlight, x)
            val p = OwnTheme.of(mapOf(ThemePart.Background to page, ThemePart.Panels to page, ThemePart.Highlight to bright, ThemePart.Details to bright), Color.Blue, Color.Red)
            for (on in listOf(p.bg, p.panel)) {
                check("words", ZappColors.Text, on, 7f)
                check("lesser words", p.dim!!, on, 4.5f)
                check("least words", p.faint!!, on, 3f)
                check("details", p.accent!!, on, 3f)
            }
            check("highlight", p.onFocus!!, p.focus!!, 4.5f)
        }
        // A code typed in, far too light for a page, comes out dark enough too.
        check("words", ZappColors.Text, OwnTheme.fit(ThemePart.Background, Color(0xFFFFE0F0)), 7f)
        assertEquals(emptyList<String>(), poor)
    }

    @Test
    fun thePageIsTheColourYouChose() {
        s.theme = "custom"
        s.themeParts = mapOf(ThemePart.Background to Color(0xFF0E2A4A))
        s.glowLevel = 3
        rule.mainClock.autoAdvance = false
        rule.setContent { ZappTheme { Box(Modifier.fillMaxSize()) { AmbientBackground() } } }
        settle()
        var b: android.graphics.Bitmap? = null
        rule.runOnUiThread {
            val v = rule.activity.window.decorView
            b = android.graphics.Bitmap.createBitmap(v.width, v.height, android.graphics.Bitmap.Config.ARGB_8888).also { v.draw(android.graphics.Canvas(it)) }
        }
        for ((x, y) in listOf(60 to 60, 960 to 540, 1860 to 1020)) assertEquals(Color(0xFF0E2A4A).toArgb(), b!!.getPixel(x, y))
    }

    // ------------------------------------------------------------------ the remote

    @Test
    fun choosingWithTheRemote() {
        s.theme = "custom"
        s.trueBlack = true
        var done = 0
        show { ThemeEditor(s) { done++ } }
        assertEquals("First colour", at)
        // Down the list to the seek bar: what's beside it follows.
        press(down, down)
        assertEquals("Background", at)
        press(down, down, down, down)
        assertEquals("Seek bar", at)
        assertTrue(rect("Brightness") != null)
        // Right, onto Automatic; down to the first colour, along one, and OK.
        press(right)
        assertEquals("Automatic", at)
        press(down, right, ok)
        assertEquals(OwnTheme.Bright[1], s.themeParts[ThemePart.Bar1])
        assertEquals(listOf(OwnTheme.Bright[1], OwnTheme.Bright[1]), barColors())
        // The sliders: Left and Right move them and stay on them.
        press(down, down)
        assertEquals("Colour", at)
        press(right, right)
        assertEquals("Colour", at)
        val turned = s.themeParts.getValue(ThemePart.Bar1)
        assertTrue(turned != OwnTheme.Bright[1])
        press(down)
        assertEquals("Strength", at)
        press(down, left, left, left)
        assertEquals("Brightness", at)
        assertTrue(s.themeParts.getValue(ThemePart.Bar1) != turned)
        // Held down to black and up again, it's still the same colour.
        rule.runOnUiThread { for (n in 0..40) rule.activity.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, left, n)); rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, left)) }
        settle()
        assertEquals(Color.Black, s.themeParts[ThemePart.Bar1])
        rule.runOnUiThread { for (n in 0..40) rule.activity.dispatchKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, right, n)); rule.activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, right)) }
        settle()
        val again = OwnTheme.shade(ThemePart.Bar1, s.themeParts.getValue(ThemePart.Bar1))
        assertEquals(OwnTheme.shade(ThemePart.Bar1, turned).hue, again.hue, 4f)
        assertEquals(1f, again.light, 0.02f)
        // Back: to the part, then out.
        press(back)
        assertEquals("Seek bar", at)
        assertEquals(0, done)
        // A page colour takes over from True black, and Automatic gives it back to the theme.
        press(up, up, up, up)
        assertEquals("Background", at)
        press(right, down, down, ok)
        assertEquals(OwnTheme.Dark[8], s.themeParts[ThemePart.Background])
        assertEquals(false, s.trueBlack)
        assertEquals(OwnTheme.Dark[8], ZappColors.Bg)
        press(up, up, ok)
        assertEquals(null, s.themeParts[ThemePart.Background])
        // Left from there is the list again.
        press(left)
        assertEquals("Background", at)
        press(back)
        assertEquals(1, done)
    }

    /** Every part's choices fit beside the list, and nothing sits on anything else. */
    @Test
    fun itAllFits() {
        s.theme = "custom"
        show { ThemeEditor(s) {} }
        val wrong = ArrayList<String>()
        for (p in ThemePart.entries) {
            assertEquals(p.label, at)
            val texts = listOfNotNull("Colour", "Strength", "Brightness", "Glow strength".takeIf { p.group == "Pages" && !p.page }, "Colour code")
            val spots = texts.map { t -> rect(t) ?: Rect.Zero.also { wrong += "${p.label}: no $t" } }
            spots.zipWithNext { a, b -> if (a.bottom > b.top) wrong += "${p.label}: $a runs into $b" }
            // (The pane is 340 to 920 dp across, and 28 to 466 down; 2 px to the dp. A glow's page scrolls.)
            spots.forEach { if (it.left < (340 + 232) * 2 || it.right > 920 * 2) wrong += "${p.label}: $it is outside" }
            if (spots.size == 4 && spots.last().bottom + 42 * 2 > 466 * 2 + 1) wrong += "${p.label}: the code is cut off, ${spots.last()}"
            press(down)
        }
        assertEquals(emptyList<String>(), wrong)
        assertEquals("Start again from", at)
        // And round to the top.
        press(down)
        assertEquals("First colour", at)
    }

    /** From Appearance and back: the first time it starts as the theme you're using, and Back lands on the row again. */
    @Test
    fun fromAppearanceAndBack() {
        s.theme = "sunset"
        val vm = AppViewModel(app)
        val top = androidx.compose.ui.focus.FocusRequester()
        show {
            // Settings comes into a page from a spot at the top of it.
            androidx.compose.foundation.layout.Column {
                Box(Modifier.size(1.dp).focusRequester(top).focusable())
                AppearancePane(vm) {}
            }
        }
        rule.runOnUiThread { top.requestFocus() }
        settle()
        var n = 0
        press(down)
        while (at != "Edit your colours" && n++ < 20) {
            // (The group it's in starts folded.)
            if (at == "Style" && rect("Edit your colours") == null) press(ok)
            press(down)
        }
        assertEquals("Edit your colours", at)
        press(ok)
        settle(600)
        assertEquals("First colour", at)
        assertEquals("custom", s.theme)
        if (s.themeParts.isNotEmpty()) assertEquals(Palettes.Sunset.brand1, ZappColors.Brand1)
        press(back)
        settle(600)
        assertEquals("Edit your colours", at)
    }
}
