package com.zapp.tv.ui

import com.zapp.tv.addons.MetaPreview
import org.junit.Assert.assertEquals
import org.junit.Test

class RatePromptTest {
    private val show = MetaPreview("tt0903747", "series", "A Show", null, "poster", null, null, null, "2008", null, emptyList())

    @Test
    fun filmsAreAskedOnceAndSeasonsOnceEach() {
        assertEquals("tt0903747", RatePrompt.key(show, null))
        assertEquals("tt0903747:s2", RatePrompt.key(show, 2))
    }
}
