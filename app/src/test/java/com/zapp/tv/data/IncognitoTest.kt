package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

/** Incognito is per profile, and while it is on the places that remember what you play and set keep nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IncognitoTest {
    private fun track(name: String) = MusicTrack(name, name, "Artist", null, 200, null, null, null, "addon")

    @Test
    fun offByDefaultAndEachProfileHasItsOwn() {
        val s = Settings(RuntimeEnvironment.getApplication())
        assertFalse(s.incognito)
        s.incognito = true
        assertTrue(s.incognito)
        s.profileId = 2
        assertFalse(s.incognito) // the second profile is not incognito
        s.incognito = true
        s.profileId = 1
        s.incognito = false
        assertFalse(s.incognito)
        s.profileId = 2
        assertTrue(s.incognito)
    }

    @Test
    fun musicIsRememberedUntilIncognitoIsOn() {
        val s = Settings(RuntimeEnvironment.getApplication())
        val history = MusicHistory(s)
        val plays = MusicPlays(s)
        val c = Calendar.getInstance()
        history.add(track("one"))
        plays.add(track("one"))
        assertEquals(listOf("one"), history.recent().map { it.title })

        s.incognito = true
        history.add(track("two"))
        plays.add(track("two"))
        plays.add(track("one"))
        assertEquals(listOf("one"), history.recent().map { it.title })
        val month = plays.month(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        assertEquals(listOf("one"), month.map { it.track.title })
        assertEquals(1, month.single().count)

        s.incognito = false
        history.add(track("two"))
        assertEquals(listOf("two", "one"), history.recent().map { it.title })
    }

    @Test
    fun subtitleTimingIsNotKeptWhileIncognito() {
        val s = Settings(RuntimeEnvironment.getApplication())
        s.setSubtitleOffset("tt0111161", 500)
        assertEquals(500L, s.subtitleOffset("tt0111161"))
        s.incognito = true
        s.setSubtitleOffset("tt0111161", 900)
        s.setSubtitleOffset("tt0068646", 300)
        assertEquals(500L, s.subtitleOffset("tt0111161"))
        assertEquals(0L, s.subtitleOffset("tt0068646"))
    }
}
