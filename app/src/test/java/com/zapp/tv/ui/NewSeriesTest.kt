package com.zapp.tv.ui

import com.zapp.tv.ZappApp
import com.zapp.tv.data.Settings
import com.zapp.tv.data.Tmdb
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/** The New series row on Home. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NewSeriesTest {
    private val asked: MutableList<HttpUrl> = java.util.Collections.synchronizedList(ArrayList())
    private var offline = false

    private fun show(id: Long, name: String, day: String, popularity: Double, poster: String? = "/$id.jpg") =
        JSONObject().put("id", id).put("name", name).put("first_air_date", day).put("popularity", popularity).put("poster_path", poster ?: JSONObject.NULL).put("genre_ids", JSONArray().put(18))

    private val year = LocalDate.now().year
    /** External ids are refused (a bad moment). */
    private var noIds = false

    private val server = Interceptor { chain ->
        val u = chain.request().url
        asked += u
        val path = u.encodedPath
        fun results(vararg l: JSONObject) = JSONObject().put("results", JSONArray(l.toList()))
        val harry = show(2, "Harry Potter", "2026-12-25", 20.0)
        var code = if (offline) 401 else 200
        val body = when {
            u.host == "v3-cinemeta.strem.io" -> when {
                "/search=" in path -> JSONObject().put("metas", JSONArray(
                    if ("Harry" in u.toString()) listOf(
                        JSONObject().put("id", "tt32374361").put("name", "Harry Potter: Wizards of Baking").put("releaseInfo", "$year"),
                        JSONObject().put("id", "tt99").put("name", "Harry Potter").put("releaseInfo", "$year"),
                        JSONObject().put("id", "tt13918446").put("name", "Harry Potter").put("releaseInfo", "$year-"),
                    ) else emptyList<JSONObject>()))
                "tt13918446" in path -> JSONObject().put("meta", JSONObject().put("moviedb_id", 2))
                else -> JSONObject().put("meta", JSONObject().put("moviedb_id", 777))
            }
            path.endsWith("/external_ids") -> {
                if (noIds) code = 404
                // TMDB hasn't linked Harry Potter, or the unknown one, to IMDb.
                if (path.contains("/1/")) JSONObject().put("imdb_id", "tt0000001") else JSONObject().put("imdb_id", JSONObject.NULL)
            }
            "/trending/tv/day" in path && u.queryParameter("page") == "1" -> results(
                show(8, "An Old One", "2019-04-01", 999.0).put("original_language", "en"), harry.put("original_language", "en"),
                show(9, "Telenovela", "2026-12-20", 999.0).put("original_language", "es"), show(10, "Next Year", "2027-01-05", 999.0).put("original_language", "en"),
            )
            "/trending/" in path -> results()
            u.queryParameter("with_original_language") == "en" -> results(show(1, "Small Show", "2026-11-20", 40.0), show(3, "No Picture", "2026-12-20", 500.0, null))
            else -> results(show(4, "La Serie", "2026-12-10", 300.0), show(5, "No Date", "", 800.0))
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("ok").body(body.toString().toResponseBody("application/json".toMediaType())).build()
    }

    private fun tmdb(): Tmdb {
        val settings = Settings(RuntimeEnvironment.getApplication())
        settings.setSecret("tmdbKey", "abc")
        return Tmdb(OkHttpClient.Builder().addInterceptor(server).build(), settings)
    }

    @Test
    fun whatEveryoneIsLookingAtComesFirstThenTheMostPopular() = runBlocking {
        val today = LocalDate.of(2026, 12, 26)
        val got = tmdb().newSeries(today.minusWeeks(6), today, "8|1899")!!
        assertEquals(listOf("Harry Potter", "La Serie", "Small Show"), got.map { it.item.name })
        assertEquals(LocalDate.of(2026, 12, 25), got.first().started)
        assertTrue(got.all { it.item.type == "series" })
        // Up to today and no further, and other languages only when they're on a UK service.
        val searches = asked.filter { it.encodedPath.endsWith("/discover/tv") }
        assertEquals(2, searches.size)
        for (u in searches) {
            assertEquals("2026-11-14", u.queryParameter("first_air_date.gte"))
            assertEquals("2026-12-26", u.queryParameter("first_air_date.lte"))
            assertTrue(u.queryParameter("with_original_language") == "en" || (u.queryParameter("with_watch_providers") == "8|1899" && u.queryParameter("watch_region") == "GB"))
        }
    }

    @Test
    fun noAnswerIsntAnEmptyList() = runBlocking {
        offline = true
        val today = LocalDate.of(2026, 12, 26)
        assertNull(tmdb().newSeries(today.minusWeeks(6), today, "8"))
    }

    private fun item(id: Long, name: String, y: Int = year) = com.zapp.tv.data.TmdbItem(id, "series", name, null, null, "$y")

    @Test
    fun aNewSeriesTmdbHasntLinkedToImdbIsStillFound() = runBlocking {
        val t = tmdb()
        // By name and year, and it's the one that says it's this TMDB title.
        assertEquals("tt13918446", t.imdbId(item(2, "Harry Potter")))
        assertEquals("tt0000001", t.imdbId(item(1, "Small Show")))
        // Nobody knows this one: no id, and no harm done, now or the next time it's asked.
        assertNull(t.imdbId(item(6, "Unheard Of")))
        assertNull(t.imdbId(item(6, "Unheard Of")))
        assertTrue(t.imdbAnswered(item(6, "Unheard Of")))
        // An old one without a link isn't looked for elsewhere.
        asked.clear()
        assertNull(t.imdbId(item(7, "Harry Potter", 1999)))
        assertEquals(1, asked.size)
    }

    @Test
    fun noAnswerAboutATitleIsAskedAgain() = runBlocking {
        val t = tmdb()
        noIds = true
        assertNull(t.imdbId(item(2, "Harry Potter")))
        assertEquals(false, t.imdbAnswered(item(2, "Harry Potter")))
        noIds = false
        assertEquals("tt13918446", t.imdbId(item(2, "Harry Potter")))
    }

    @Test
    fun itSaysWhenEachOneStarted() {
        val today = LocalDate.of(2027, 1, 2)
        assertEquals("Started today", startedLine(today, today))
        assertEquals("Started yesterday", startedLine(LocalDate.of(2027, 1, 1), today))
        assertEquals("Started 25 December", startedLine(LocalDate.of(2026, 12, 25), today))
    }

    @Test
    fun itGoesNearTheTopOfAHomeThatsAlreadyArranged() {
        val mvm = MediaViewModel(RuntimeEnvironment.getApplication() as ZappApp)
        fun row(id: String, on: Boolean = true) = JSONObject().put("id", id).put("on", on)
        mvm.settings.homeRowsJson = JSONArray(listOf(row("continue"), row("newEpisodes"), row("forYou"), row("season", false), row("library"))).toString()
        val rows = mvm.homeLayout(emptyList())
        val on = rows.filter { it.on }.map { it.id }
        assertEquals(listOf("continue", "newEpisodes"), on.take(2))
        assertTrue("$on", on.indexOf(NEW_SERIES_ROW) in 2 until on.indexOf("forYou"))
        val mine = rows.single { it.id == NEW_SERIES_ROW }
        assertEquals("New series", mine.label)
        assertEquals("Smart rows", mine.source)
        // Hidden, it stays hidden.
        mvm.updateRow(rows, NEW_SERIES_ROW) { it.copy(on = false) }
        assertEquals(false, mvm.homeLayout(emptyList()).single { it.id == NEW_SERIES_ROW }.on)
    }
}
