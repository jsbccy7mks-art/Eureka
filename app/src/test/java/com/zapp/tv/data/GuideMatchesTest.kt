package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GuideMatchesTest {
    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L
    private val hit = ProgrammeHit(1, "Leeds v Spurs", now, now + hour, null, 7, "Sky Sports Main Event", "http://x/l.png")

    @Test
    fun looksOncePerGuideAndAgainNearTheStart() {
        val start = now + 30 * hour
        val none = GuideMatches(guideAt = now - hour)
        assertTrue(none.due("a", start, now))
        assertNull(none.ready("a", start, now))

        val m = none.with("a", SavedMatch(start, now, listOf(hit)))
        assertFalse(m.due("a", start, now))
        assertFalse(m.due("a", start, start - 2 * hour))
        assertTrue(m.due("a", start, start - hour / 2))
        assertFalse(m.with("a", SavedMatch(start, start - hour / 2, listOf(hit))).due("a", start, start + hour))
        assertTrue(m.copy(guideAt = now + hour).due("a", start, now + hour))
        assertTrue(m.due("a", start + hour, now))
    }

    @Test
    fun aFoundChannelStaysUpWhileItsLookedForAgain() {
        val start = now + 30 * hour
        val newGuide = GuideMatches(guideAt = now + 1)
        assertEquals(listOf(hit), newGuide.with("a", SavedMatch(start, now, listOf(hit))).ready("a", start, now))
        // Nothing found before, or its time has moved: that's not an answer any more.
        assertNull(newGuide.with("a", SavedMatch(start, now, emptyList())).ready("a", start, now))
        assertNull(newGuide.with("a", SavedMatch(start, now, listOf(hit))).ready("a", start + hour, now))
        // Looked for in this guide and not there: that is one.
        assertEquals(emptyList<ProgrammeHit>(), GuideMatches().with("a", SavedMatch(start, now, emptyList())).ready("a", start, now))
    }

    @Test
    fun savedAndReadBack() {
        val m = GuideMatches(5, mapOf("fight:1" to SavedMatch(now, now, listOf(hit)), "old" to SavedMatch(now - 72 * hour, 1, emptyList())))
        assertEquals(m, GuideMatches.fromJson(m.toJson()))
        assertEquals(setOf("fight:1"), m.trimmed(now).found.keys)
        assertEquals(GuideMatches(), GuideMatches.fromJson("not json"))
    }
}
