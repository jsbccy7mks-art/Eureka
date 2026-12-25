package com.zapp.tv.ui

import com.zapp.tv.addons.Video
import org.junit.Assert.assertEquals
import org.junit.Test

/** When a show's next episode counts as out. */
class EpisodeDatesTest {
    private fun ep(s: Int, e: Int, released: String?) = Video("tt1:$s:$e", "Episode $e", s, e, released, null, null)

    // A double bill out on Christmas morning, listed as 4 am the day after.
    private val show = listOf(
        ep(0, 1, "2026-12-29T04:00:00.000Z"),
        ep(1, 1, "2026-12-26T04:00:00.000Z"),
        ep(1, 2, "2026-12-26T04:00:00.000Z"),
        ep(1, 3, "2027-01-04T04:00:00.000Z"),
        ep(1, 4, null),
    )
    private val christmas = releaseTime("2026-12-25T16:24:00Z")!!

    @Test
    fun theOtherHalfOfADoubleBillIsOut() {
        assertEquals(true, episodeOut(show[2], show, setOf("tt1:1:1"), christmas))
    }

    @Test
    fun butNotBeforeYouveWatchedTheFirst() {
        assertEquals(false, episodeOut(show[2], show, emptySet(), christmas))
    }

    @Test
    fun nextWeeksIsStillToCome() {
        assertEquals(false, episodeOut(show[3], show, setOf("tt1:1:1", "tt1:1:2"), christmas))
        assertEquals(true, episodeOut(show[3], show, setOf("tt1:1:1", "tt1:1:2"), releaseTime("2027-01-04")!! + 5 * 3_600_000L))
        // A special dated later says nothing about the episodes.
        assertEquals(false, episodeOut(show[2], show, setOf("tt1:0:1"), christmas))
    }

    @Test
    fun noDateMeansNotAnnouncedUnlessTheShowHasNone() {
        assertEquals(null, episodeOut(show[4], show, emptySet(), christmas))
        val undated = listOf(ep(1, 1, null), ep(1, 2, null))
        assertEquals(true, episodeOut(undated[1], undated, setOf("tt1:1:1"), christmas))
    }
}
