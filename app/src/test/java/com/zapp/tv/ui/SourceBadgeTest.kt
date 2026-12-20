package com.zapp.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
