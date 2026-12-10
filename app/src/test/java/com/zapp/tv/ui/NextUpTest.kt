package com.zapp.tv.ui

import com.zapp.tv.addons.Video
import com.zapp.tv.data.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Test

/** Which episode a show's page offers first, whatever order the add-on lists them in. */
class NextUpTest {
    private fun ep(s: Int, e: Int) = Video("tt1:$s:$e", "Episode $e", s, e, "2020-01-01", null, null)

    // Newest first, as some add-ons list them, with specials at the top.
    private val newestFirst = listOf(ep(0, 1)) + (3 downTo 1).flatMap { s -> (5 downTo 1).map { e -> ep(s, e) } }

    private fun row(s: Int, e: Int, position: Long = 0, duration: Long = 2_400_000, watched: Boolean = false, at: Long, percent: Double? = null) =
        WatchProgress(videoId = "tt1:$s:$e", metaId = "tt1", type = "series", name = "Show", episodeLabel = null, poster = null, background = null,
            position = position, duration = duration, watched = watched, hidden = false, updatedAt = at, percent = percent ?: (position * 100.0 / duration))

    @Test
    fun nothingWatchedStartsAtTheBeginningNotTheNewest() {
        assertEquals("tt1:1:1", nextUp(newestFirst, emptyList()).first?.id)
    }

    @Test
    fun partWayThroughResumesThatEpisode() {
        val progress = listOf(row(1, 2, watched = true, position = 2_400_000, at = 1), row(1, 3, position = 600_000, at = 2))
        val (v, at) = nextUp(newestFirst, progress)
        assertEquals("tt1:1:3", v?.id)
        assertEquals(600_000L, at)
    }

    @Test
    fun afterTheFurthestFinishedEvenListedNewestFirst() {
        val progress = listOf(row(1, 5, watched = true, position = 2_400_000, at = 5), row(1, 4, watched = true, position = 2_400_000, at = 9))
        assertEquals("tt1:2:1", nextUp(newestFirst, progress).first?.id)
    }

    @Test
    fun theCardsEpisodeWins() {
        val progress = listOf(row(2, 2, position = 900_000, at = 10), row(1, 4, position = 300_000, at = 20))
        val (v, at) = nextUp(newestFirst, progress, wanted = "tt1:2:2")
        assertEquals("tt1:2:2", v?.id)
        assertEquals(900_000L, at)
    }

    @Test
    fun aFinishedCardEpisodeMovesOn() {
        val progress = listOf(row(2, 2, watched = true, position = 2_400_000, at = 10))
        assertEquals("tt1:2:3", nextUp(newestFirst, progress, wanted = "tt1:2:2").first?.id)
    }

    @Test
    fun aBarelyStartedEpisodeDoesNotCount() {
        val progress = listOf(row(1, 2, watched = true, position = 2_400_000, at = 1), row(3, 5, position = 10_000, duration = 2_400_000, at = 2))
        assertEquals("tt1:1:3", nextUp(newestFirst, progress).first?.id)
    }

    @Test
    fun nextEpisodeFollowsSeasonOrder() {
        assertEquals("tt1:2:1", inEpisodeOrder(newestFirst).let { eps -> eps[eps.indexOfFirst { it.id == "tt1:1:5" } + 1].id })
        assertEquals("tt1:0:1", inEpisodeOrder(newestFirst).last().id)
    }
}
