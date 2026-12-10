package com.zapp.tv.ui

import com.zapp.tv.data.LibraryItem
import com.zapp.tv.data.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The screensaver's pictures: one per title, only titles with wide artwork, hidden ones left out. */
class ScreensaverSlidesTest {
    private fun progress(id: String, background: String?, hidden: Boolean = false) =
        WatchProgress(videoId = id, metaId = id, type = "movie", name = "Film $id", episodeLabel = null, poster = null, background = background, position = 10, duration = 100, watched = false, hidden = hidden, updatedAt = 1)

    private fun saved(id: String) = LibraryItem(metaId = id, type = "series", name = "Series $id", poster = null, addedAt = 1)

    @Test fun picksTitlesWithArtwork() {
        val slides = saverSlides(
            listOf(
                progress("tt1", "https://art/1.jpg"),
                progress("tt2", null),
                progress("tmdb:3", null),
                progress("tt4", "https://art/4.jpg", hidden = true),
            ),
            listOf(saved("tt1"), saved("tt5"), saved("kitsu:6")),
        )
        val byId = slides.associateBy { it.id }
        assertEquals(setOf("tt1", "tt2", "tt5"), byId.keys)
        assertEquals("its own artwork first", "https://art/1.jpg", byId.getValue("tt1").backdrop)
        assertTrue("Cinemeta's for IMDb titles without any", byId.getValue("tt2").backdrop.contains("metahub.space/background/large/tt2"))
        assertEquals("Series tt5", byId.getValue("tt5").name)
    }
}
