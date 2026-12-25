package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CatchupGapsTest {
    private val hour = 3_600_000L
    private val now = 495_000L * hour + 25 * 60_000L // 25 past an hour
    private fun p(start: Long, stop: Long, title: String) = Programme(id = 1, playlistId = 1, channelEpgId = "a", start = start, stop = stop, title = title, description = null)
    private fun fill(list: List<Programme>, days: Int = 3, from: Long = now - 96 * hour, to: Long = now + 10 * hour) = CatchupGaps.fill(list, 1, "Sky", days, from, to, now)

    @Test
    fun aChannelWithNoGuideHasEveryHourOfItsThreeDays() {
        val l = fill(emptyList())
        assertTrue(l.first().start <= now - 72 * hour)
        assertTrue(l.first().start > now - 74 * hour)
        assertTrue(l.last().start <= now && l.last().stop > now)
        l.zipWithNext().forEach { (a, b) -> assertEquals(a.stop, b.start) }
        assertEquals(l.size, l.map { it.id }.toSet().size)
    }

    @Test
    fun onlyTheGapsAreFilled() {
        val a = p(now - 5 * hour, now - 4 * hour, "Film")
        val b = p(now - 30 * 60_000L, now + hour, "News")
        val c = p(now + hour, now + 2 * hour, "Later")
        val l = fill(listOf(a, b, c), from = now - 5 * hour)
        assertEquals(listOf("Film", "News", "Later"), l.filter { it.title != "Sky" }.map { it.title })
        assertEquals(l.map { it.start }.sorted(), l.map { it.start })
        assertEquals("Later", l.last().title) // nothing made up after now
        l.zipWithNext().forEach { (x, y) -> assertTrue(y.start - x.stop <= 60_000L && y.start >= x.stop) }
    }

    @Test
    fun nothingChangesWithoutCatchup() {
        assertEquals(emptyList<Programme>(), fill(emptyList(), days = 0))
        // A provider that says a month still gets a week.
        assertTrue(fill(emptyList(), days = 30, from = 0).first().start > now - 170 * hour)
    }
}
