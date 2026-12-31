package com.zapp.tv.ui

import androidx.room.Room
import com.zapp.tv.ZappApp
import com.zapp.tv.data.AppDatabase
import com.zapp.tv.data.Channel
import com.zapp.tv.data.TidyList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Which refresh rate a channel gets, on a box set to 59.94 Hz with the usual others to choose from. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveRateTest {
    private val own = 59.94006f
    private val rates = listOf(60f, own, 50f, 30f, 29.97003f, 25f, 24f, 23.976025f)

    private fun go(fps: Float, now: Float = own, rates: List<Float> = this.rates) = DisplayMatch.liveRate(now, own, rates, fps)

    @Test
    fun onlyWhenTheChannelNeedsIt() {
        // UK channels: 50 Hz, never 25, where the menus would crawl.
        assertEquals(50f, go(25f)!!, 0f)
        assertEquals(50f, go(50f)!!, 0f)
        // American ones suit the TV as it is, whichever side of 60 they are.
        for (fps in listOf(30000f / 1001f, 30f, 60000f / 1001f, 60f)) assertNull("$fps", go(fps))
        // On from one UK channel to the next: it's there already. To an American one: back to the TV's own.
        assertNull(go(25f, now = 50f))
        assertNull(go(50f, now = 50f))
        assertEquals(own, go(60f, now = 50f)!!, 0f)
        // A film channel: only if the TV has 48.
        assertNull(go(24000f / 1001f))
        assertEquals(47.952f, go(24000f / 1001f, rates = rates + 47.952f)!!, 0f)
        // From a film's 23.976: whatever the channel needs.
        assertEquals(50f, go(25f, now = 23.976025f)!!, 0f)
        assertEquals(own, go(30f, now = 23.976025f)!!, 0f)
        // A TV with only 60, or 100 beside 50.
        assertNull(go(25f, rates = listOf(60f, own)))
        assertEquals(50f, go(25f, rates = rates + 100f)!!, 0f)
    }

    @Test
    fun whatSuitsWhat() {
        assertTrue(DisplayMatch.suits(50f, 25f) && DisplayMatch.suits(60f, 60000f / 1001f) && DisplayMatch.suits(own, 30f) && DisplayMatch.suits(100f, 50f))
        assertFalse(DisplayMatch.suits(own, 25f) || DisplayMatch.suits(own, 50f) || DisplayMatch.suits(60f, 24f) || DisplayMatch.suits(50f, 60f) || DisplayMatch.suits(24f, 25f))
    }

    @Test
    fun aChannelsRateIsRemembered() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication() as ZappApp, AppDatabase::class.java).allowMainThreadQueries().build()
        val tidy = TidyList(db)
        val c = Channel(playlistId = 1, categoryId = null, number = 1, name = "UK: BBC ONE", logo = null, streamUrl = "xt:1.ts", epgId = null)
        assertNull(tidy.rateOf(c))
        tidy.sawRate(c, 25f)
        assertEquals(25f, tidy.rateOf(c)!!, 0f)
        tidy.sawRate(c, 50f)
        assertEquals(50f, tidy.rateOf(c)!!, 0f)
        // The picture's height, kept beside it, is something else.
        assertTrue(tidy.sawPicture(c, 1080))
        assertEquals(50f, tidy.rateOf(c)!!, 0f)
        db.close()
    }
}
