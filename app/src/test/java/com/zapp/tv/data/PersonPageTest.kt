package com.zapp.tv.data

import com.zapp.tv.ui.sortCredits
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** A person's page: what's kept, how both jobs on one title join, and each way of sorting. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PersonPageTest {
    private fun tmdb(): Tmdb {
        val s = Settings(RuntimeEnvironment.getApplication())
        return Tmdb(OkHttpClient(), s)
    }

    private val json = """
        {
          "id": 525, "name": "Christopher Nolan", "known_for_department": "Directing",
          "birthday": "1970-07-30", "deathday": null, "place_of_birth": "Westminster, London, England, UK",
          "biography": "A  director\n\nof films.", "profile_path": "/p.jpg",
          "combined_credits": {
            "cast": [
              {"id": 1, "media_type": "movie", "title": "Cameo Film", "character": "Man in Bar", "poster_path": "/a.jpg", "release_date": "2001-05-01", "vote_count": 400, "vote_average": 6.1, "popularity": 3.0},
              {"id": 2, "media_type": "tv", "name": "Late Show", "character": "Self - Guest", "poster_path": "/b.jpg", "first_air_date": "2015-09-08", "vote_count": 900, "vote_average": 6.0, "popularity": 50.0, "genre_ids": [10767]},
              {"id": 3, "media_type": "movie", "title": "Making Of", "character": "Himself", "poster_path": "/c.jpg", "release_date": "2010-01-01", "vote_count": 10, "vote_average": 7.0, "popularity": 1.0},
              {"id": 4, "media_type": "movie", "title": "No Poster", "character": "Someone", "poster_path": null, "release_date": "2012-01-01", "vote_count": 10, "vote_average": 7.0, "popularity": 1.0}
            ],
            "crew": [
              {"id": 27205, "media_type": "movie", "title": "Inception", "job": "Director", "poster_path": "/i.jpg", "release_date": "2010-07-15", "vote_count": 37000, "vote_average": 8.4, "popularity": 90.0},
              {"id": 27205, "media_type": "movie", "title": "Inception", "job": "Screenplay", "poster_path": "/i.jpg", "release_date": "2010-07-15", "vote_count": 37000, "vote_average": 8.4, "popularity": 90.0},
              {"id": 27205, "media_type": "movie", "title": "Inception", "job": "Producer", "poster_path": "/i.jpg", "release_date": "2010-07-15", "vote_count": 37000, "vote_average": 8.4, "popularity": 90.0},
              {"id": 872585, "media_type": "movie", "title": "Oppenheimer", "job": "Director", "poster_path": "/o.jpg", "release_date": "2023-07-19", "vote_count": 9000, "vote_average": 8.1, "popularity": 120.0},
              {"id": 77, "media_type": "movie", "title": "Following", "job": "Director", "poster_path": "/f.jpg", "release_date": "1998-09-12", "vote_count": 30, "vote_average": 9.1, "popularity": 8.0},
              {"id": 99, "media_type": "movie", "title": "The Odyssey", "job": "Director", "poster_path": "/y.jpg", "release_date": "2099-07-17", "vote_count": 0, "vote_average": 0, "popularity": 40.0},
              {"id": 55, "media_type": "movie", "title": "Some Produced Film", "job": "Producer", "poster_path": "/s.jpg", "release_date": "2016-01-01", "vote_count": 5000, "vote_average": 7.0, "popularity": 20.0}
            ]
          }
        }
    """.trimIndent()

    @Test
    fun keepsWhatTheyMadeAndWereIn() {
        val p = tmdb().personPageFrom(json)
        assertEquals("Christopher Nolan", p.name)
        assertEquals("Directing", p.known)
        assertEquals("1970-07-30", p.born)
        assertEquals(null, p.died)
        assertEquals("A director of films.", p.bio)
        val names = p.credits.map { it.item.name }
        // Chat shows, playing himself, no poster and producing are left out.
        assertFalse("Late Show" in names)
        assertFalse("Making Of" in names)
        assertFalse("No Poster" in names)
        assertFalse("Some Produced Film" in names)
        assertTrue("Cameo Film" in names)
        // Inception once, with both jobs (producer isn't one we show).
        val inception = p.credits.single { it.item.name == "Inception" }
        assertEquals("Director · Writer", inception.role)
        assertEquals("as Man in Bar", p.credits.single { it.item.name == "Cameo Film" }.role)
        // Best known first.
        assertEquals("Inception", p.credits.first().item.name)
    }

    @Test
    fun sorts() {
        val c = tmdb().personPageFrom(json).credits
        assertEquals("The Odyssey", sortCredits(c, "newest").first().item.name)
        assertEquals("Following", sortCredits(c, "oldest").first().item.name)
        // Following's 9.1 is from too few votes to top the list.
        assertEquals("Inception", sortCredits(c, "rated").first().item.name)
        assertEquals(listOf("Cameo Film", "Following", "Inception", "The Odyssey", "Oppenheimer"), sortCredits(c, "az").map { it.item.name })
        assertEquals("Inception", sortCredits(c, "popular").first().item.name)
    }
}
