package com.zapp.tv.ui

import com.zapp.tv.addons.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/** Which source in the Sources list is tagged "Now playing" or "Last used". */
class SourceBadgeTest {
    @Test
    fun theOneYouWereWatchingIsNowPlaying() {
        assertEquals("Now playing", sourceBadge("https://a/1", playingKey = "https://a/1", lastKey = "https://a/1"))
        assertNull(sourceBadge("https://a/2", playingKey = "https://a/1", lastKey = "https://a/1"))
    }

    @Test
    fun withNothingPlayingTheLastUsedOneIsTagged() {
        assertEquals("Last used", sourceBadge("abc123", playingKey = null, lastKey = "abc123"))
        assertNull(sourceBadge("def456", playingKey = null, lastKey = "abc123"))
    }

    @Test
    fun whileOneIsPlayingTheLastUsedTagStaysOffTheOthers() {
        // (Last used and playing are the same source anyway, since starting one remembers it.)
        assertNull(sourceBadge("https://a/2", playingKey = "https://a/1", lastKey = "https://a/2"))
    }

    @Test
    fun noLinkMeansNoTag() {
        assertNull(sourceBadge(null, playingKey = null, lastKey = null))
        assertNull(sourceBadge("", playingKey = "", lastKey = ""))
    }

    private fun stream(url: String?, hash: String? = null) = StreamItem(
        addonName = "A", url = url, infoHash = hash, fileIdx = null, externalUrl = null, ytId = null,
        name = "n", description = "d", headers = emptyMap(), filename = null, bingeGroup = null,
    )

    @Test
    fun theVersionYouWereWatchingGoesFirst() {
        val a = stream("https://a/1"); val b = stream("https://a/2"); val c = stream("https://a/3")
        val out = pinPlayingFirst(listOf(a, b, c), listOf(a, b, c), "https://a/3")
        assertEquals(listOf(c, a, b), out)
    }

    @Test
    fun itComesBackEvenWhenTheSourceSettingsHidHer() {
        val a = stream("https://a/1"); val hidden = stream(null, "abc123")
        val out = pinPlayingFirst(listOf(a), listOf(a, hidden), "abc123")
        assertEquals(2, out.size)
        assertSame(hidden, out[0])
    }

    @Test
    fun nothingToPinLeavesTheListAlone() {
        val a = stream("https://a/1"); val b = stream("https://a/2")
        val kept = listOf(a, b)
        assertSame(kept, pinPlayingFirst(kept, kept, null))
        assertSame(kept, pinPlayingFirst(kept, kept, ""))
        // Gone from what the add-ons answered: the list as it is.
        assertSame(kept, pinPlayingFirst(kept, kept, "https://a/9"))
    }
}
