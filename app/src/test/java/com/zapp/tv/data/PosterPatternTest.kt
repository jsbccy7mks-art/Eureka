package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterPatternTest {
    @Test
    fun theDefaultFillsInTheImdbNumber() {
        assertEquals(
            "https://btttr.cc/poster-n/imdb/poster-default/tt0111161.jpg?tag=none",
            PosterPattern.expand(PosterPattern.DEFAULT, "tt0111161"),
        )
    }

    @Test
    fun episodeIdsUseTheShowsNumber() {
        assertEquals(
            "https://btttr.cc/poster-n/imdb/poster-default/tt0944947.jpg?tag=none",
            PosterPattern.expand(PosterPattern.DEFAULT, "tt0944947:2:5"),
        )
    }

    @Test
    fun titlesWithoutAnImdbNumberGetNothing() {
        assertNull(PosterPattern.expand(PosterPattern.DEFAULT, "kitsu:1234"))
        assertNull(PosterPattern.expand(PosterPattern.DEFAULT, "tmdb:550"))
        assertNull(PosterPattern.expand(PosterPattern.DEFAULT, ""))
    }

    @Test
    fun anEmptyPatternMeansOff() {
        assertNull(PosterPattern.expand("", "tt0111161"))
        assertNull(PosterPattern.expand("   ", "tt0111161"))
    }

    @Test
    fun bothBlanksWorkAndEveryOneIsFilled() {
        assertEquals("https://x.test/tt0111161/tt0111161.jpg", PosterPattern.expand("https://x.test/{id}/{imdb_id}.jpg", "tt0111161"))
        assertEquals("https://x.test/tt0111161.jpg?k=1", PosterPattern.expand("https://x.test/{id}.jpg?k=1", "tt0111161"))
    }

    @Test
    fun onlyWebLinksWithABlankAreValid() {
        assertTrue(PosterPattern.valid(PosterPattern.DEFAULT))
        assertTrue(PosterPattern.valid("  http://x.test/{id}.jpg  "))
        assertFalse(PosterPattern.valid("https://x.test/poster.jpg"))
        assertFalse(PosterPattern.valid("btttr.cc/{imdb_id}.jpg"))
        assertFalse(PosterPattern.valid("javascript:alert({id})"))
        assertFalse(PosterPattern.valid("https://x.test/a b/{id}.jpg"))
    }

    @Test
    fun badOrMissingSavedValuesFallBackToTheDefault() {
        assertEquals(PosterPattern.DEFAULT, PosterPattern.orDefault(null))
        assertEquals(PosterPattern.DEFAULT, PosterPattern.orDefault(""))
        assertEquals(PosterPattern.DEFAULT, PosterPattern.orDefault("not a link"))
        assertEquals("https://x.test/{id}.jpg", PosterPattern.orDefault(" https://x.test/{id}.jpg "))
    }

    @Test
    fun siteShowsJustTheHost() {
        assertEquals("btttr.cc", PosterPattern.site(PosterPattern.DEFAULT))
        assertEquals("x.test:8080", PosterPattern.site("http://x.test:8080/{id}.jpg"))
    }
}
