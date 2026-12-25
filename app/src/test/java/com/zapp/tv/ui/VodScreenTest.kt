package com.zapp.tv.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.zapp.tv.ZappApp
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.data.VodNames
import com.zapp.tv.data.VodShelf
import com.zapp.tv.data.VodSort
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Moving around Live TV's Movies page with the remote: OK tells which card has focus. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-xhdpi")
class VodScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private var opened: MetaPreview? = null
    private val tick = mutableIntStateOf(0)
    private lateinit var app: ZappApp

    private fun settle(ms: Long = 1_500) {
        var left = ms
        while (left > 0) {
            Thread.sleep(25)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            rule.mainClock.advanceTimeBy(50)
            left -= 50
        }
    }

    private fun press(code: Int, times: Int = 1) = repeat(times) {
        rule.runOnUiThread {
            rule.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
            rule.activity.dispatchKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        }
        settle(700)
    }

    private val up = android.view.KeyEvent.KEYCODE_DPAD_UP
    private val down = android.view.KeyEvent.KEYCODE_DPAD_DOWN
    private val left = android.view.KeyEvent.KEYCODE_DPAD_LEFT
    private val right = android.view.KeyEvent.KEYCODE_DPAD_RIGHT
    private val back = android.view.KeyEvent.KEYCODE_BACK

    /** What OK opens where the remote is now. */
    private fun ok(): String? {
        opened = null
        press(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
        return opened?.name
    }

    private fun names(shelf: VodShelf, sort: VodSort) = runBlocking { app.vod.titles(false, shelf, sort, 60).map { it.name } }

    private fun show() {
        app = RuntimeEnvironment.getApplication() as ZappApp
        VodSamples.seed(app)
        val mvm = MediaViewModel(app)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ZappTheme {
                Box(Modifier.fillMaxSize().background(ZappColors.Bg)) {
                    VodScreen(mvm, false, tick.intValue, remember { FocusRequester() }, {}) { opened = it }
                }
            }
        }
        settle(4_000)
    }

    @Test
    fun theCategoriesLeadIntoTheRowsAndBack() {
        show()
        val new = names(VodShelf.New, VodSort.Popular)
        val top = names(VodShelf.TopRated, VodSort.Rating)
        press(right)
        assertEquals(new[0], ok())
        press(right, 2)
        assertEquals(new[2], ok())
        press(down)
        assertTrue(ok() in top)
        // Back goes to the row's first card, then to the categories; Right comes back to it.
        press(right)
        press(back)
        assertEquals(top[0], ok())
        press(back)
        opened = null
        press(right)
        assertEquals(top[0], ok())
        // Left from a row's first card: the categories again.
        press(left)
        press(down)
        press(right)
        assertEquals(names(VodShelf.New, VodSort.New)[0], ok())
    }

    @Test
    fun aCategoryIsAWallOfPosters() {
        show()
        // New, Top rated, 4K, Action.
        press(down, 4)
        press(right)
        val all = names(VodShelf.Of(VodNames.Genre.Action), VodSort.Popular)
        assertEquals(all[0], ok())
        press(right)
        assertEquals(all[1], ok())
        press(left)
        press(down)
        val under = all.indexOf(ok())
        assertTrue("$under", under in 4..8)
        press(down, 2)
        assertEquals(all[under * 3], ok())
        // Back from the title's page: on the same card.
        tick.intValue++
        settle(1_500)
        assertEquals(all[under * 3], ok())
        press(left)
        press(up, 4)
        press(right)
        assertEquals(names(VodShelf.New, VodSort.Popular)[0], ok())
    }
}
