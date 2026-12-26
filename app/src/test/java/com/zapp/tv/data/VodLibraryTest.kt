package com.zapp.tv.data

import androidx.room.Room
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The provider's films and series, sorted (a made-up provider and a made-up TMDB). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VodLibraryTest {
    private class Film(val id: Long, val name: String, val year: Int, val genre: Int, val original: String = name)

    private val films = listOf(Film(1, "Dune", 2021, 878), Film(2, "Dune", 1984, 878), Film(3, "Heat", 1995, 80), Film(4, "Paddington", 2014, 10751), Film(5, "The Godfather", 1972, 80, "The Godfather"))

    private inner class Server : Interceptor {
        val movies = ArrayList<JSONObject>()
        var down = false
        val asked: MutableList<String> = java.util.Collections.synchronizedList(ArrayList())
        /** TMDB can't be reached; or answers "no" to anything with this in it. */
        var offline = false
        var refuses: String? = null
        /** As [refuses], but only the first time it's asked. */
        var hiccup: String? = null
        fun movie(id: Int, name: String, cat: String = "1", added: Long = 1_700_000_000L + id) {
            movies += JSONObject().put("stream_id", id).put("name", name).put("category_id", cat).put("added", "$added").put("container_extension", "mkv").put("rating", "7.1").put("stream_icon", "http://p/$id.jpg")
        }

        private fun tmdb(f: Film) = JSONObject().put("id", f.id).put("title", f.name).put("original_title", f.original).put("release_date", "${f.year}-05-01").put("poster_path", "/${f.id}.jpg")
            .put("genre_ids", JSONArray().put(f.genre)).put("vote_average", 8.0).put("vote_count", 5000).put("popularity", 100 - f.id)

        override fun intercept(chain: Interceptor.Chain): Response {
            val u = chain.request().url
            val body: Any = if (u.host == "api.themoviedb.org") {
                asked += u.toString()
                if (hiccup?.let { it in u.toString() } == true) {
                    hiccup = null
                    return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(400).message("no").body("{}".toResponseBody("application/json".toMediaType())).build()
                }
                if (offline || refuses?.let { it in u.toString() } == true)
                    return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(400).message("no").body("{}".toResponseBody("application/json".toMediaType())).build()
                when {
                    u.encodedPath.endsWith("/external_ids") -> JSONObject().put("imdb_id", "tt000000" + u.pathSegments[2])
                    "/search/movie" in u.encodedPath -> {
                        val q = u.queryParameter("query")!!
                        val y = u.queryParameter("primary_release_year")?.toInt()
                        JSONObject().put("total_pages", 1).put("results", JSONArray(films.filter { (VodNames.simple(q) in VodNames.simple(it.name) || (q == "Der Pate" && it.id == 5L)) && (y == null || y == it.year) }.map { tmdb(it) }))
                    }
                    u.encodedPath.endsWith("/movie/popular") && u.queryParameter("page") == "1" -> JSONObject().put("total_pages", 1).put("results", JSONArray(films.take(2).map { tmdb(it) }))
                    else -> JSONObject().put("total_pages", 1).put("results", JSONArray())
                }
            } else when (u.queryParameter("action")) {
                "get_vod_categories" -> JSONArray()
                    .put(JSONObject().put("category_id", "1").put("category_name", "EN - MOVIES")).put(JSONObject().put("category_id", "2").put("category_name", "DE| FILME"))
                    .put(JSONObject().put("category_id", "3").put("category_name", "XXX ADULTS"))
                "get_vod_streams" -> JSONArray(if (down) movies.take(1) else movies)
                "get_series_categories" -> JSONArray()
                "get_series" -> JSONArray().put(JSONObject().put("series_id", 77).put("name", "EN - Small Town (2020)").put("category_id", "9").put("cover", "http://p/s.jpg").put("genre", "Drama, Crime").put("last_modified", "1700000500"))
                "get_series_info" -> JSONObject().put("info", JSONObject().put("plot", "A town.")).put(
                    "episodes",
                    JSONObject().put("1", JSONArray().put(JSONObject().put("id", "901").put("episode_num", 1).put("season", 1).put("title", "EN - Small Town (2020) - S01E01 - Hello").put("container_extension", "mp4"))
                        .put(JSONObject().put("id", "902").put("episode_num", 2).put("season", 1).put("title", "Small Town S01E02").put("container_extension", "mkv"))),
                )
                else -> JSONObject()
            }
            return Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("ok").body(body.toString().toResponseBody("application/json".toMediaType())).build()
        }
    }

    private val server = Server()
    private lateinit var settings: Settings
    private lateinit var vod: VodLibrary
    private lateinit var repo: PlaylistRepository
    private var pid = 0L

    @Before
    fun setUp() {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val store = Room.inMemoryDatabaseBuilder(app, VodStore::class.java).allowMainThreadQueries().build()
        val http = OkHttpClient.Builder().addInterceptor(server).build()
        settings = Settings(app)
        settings.setSecret("tmdbKey", "abc")
        repo = PlaylistRepository(db, http)
        vod = VodLibrary(store, repo, Tmdb(http, settings), settings)
        runBlocking {
            pid = db.playlistDao().insert(Playlist(name = "Mine", type = TYPE_XTREAM, url = "http://box.example:8080", username = Secrets.encrypt("sam"), password = Secrets.encrypt("pw/1")))
        }
        server.movie(10, "EN - Dune (2021)")
        server.movie(11, "4K-EN - Dune (2021)")
        server.movie(12, "DE| Dune (2021)", "2")
        server.movie(13, "EN - Dune (1984)")
        server.movie(14, "EN - Heat (1995) CAM")
        server.movie(15, "DE| Der Pate (1972)", "2")
        server.movie(16, "EN - A Home Video Nobody Knows (2003)")
        server.movie(17, "Something Rude", "3")
        server.movie(18, "Paddington")
    }

    private fun names(shelf: VodShelf, sort: VodSort = VodSort.Popular, series: Boolean = false) = runBlocking { vod.titles(series, shelf, sort, 50).map { "${it.name} ${it.year}" } }

    private fun lookAllUp() = runBlocking {
        var n = 0
        while (true) {
            val step = vod.lookUpSome()
            if (step == VodLibrary.Step.Done) break
            assertEquals(VodLibrary.Step.More, step)
            assertTrue(++n < 300)
        }
    }

    @Test
    fun eachFilmIsThereOnceWithItsVersions() = runBlocking {
        assertTrue(vod.due())
        vod.refresh()
        assertFalse(vod.due())
        assertNull(vod.problem)
        // Yours (English, or not said), the newest first. The one only in German and the adult one aren't among them.
        assertEquals(listOf("Paddington 0", "A Home Video Nobody Knows 2003", "Heat 1995", "Dune 1984", "Dune 2021"), names(VodShelf.New, VodSort.New))
        assertEquals(listOf("Something Rude 0"), names(VodShelf.Adult))
        assertEquals(listOf("Dune 2021"), names(VodShelf.Uhd))
        assertEquals(setOf("Dune 2021", "Der Pate 1972"), names(VodShelf.Language(VodNames.languageIndex("de"))).toSet())
        val dune = vod.titles(false, VodShelf.Uhd, VodSort.Popular, 1).single()
        assertEquals(3, dune.versions)
        // Your language first, then the best picture; the links don't hold the login.
        val s = vod.sources("movie", vod.preview(dune).id)
        assertEquals(listOf("4K · English", "English", "German"), s.map { it.name })
        assertEquals("axvod:m:$pid:11.mkv", s[0].url)
        assertEquals(2160, s[0].qualityRank)
        assertEquals("http://box.example:8080/movie/sam/pw%2F1/11.mkv", repo.vodUrl(s[0].url!!))
        assertTrue(s[2].nudge < s[1].nudge)
    }

    @Test
    fun titlesAreMatchedAndPutInCategories() = runBlocking {
        vod.refresh()
        lookAllUp()
        assertEquals(listOf("Dune 2021", "Dune 1984"), names(VodShelf.Of(VodNames.Genre.SciFi)))
        assertEquals(listOf("Heat 1995"), names(VodShelf.Of(VodNames.Genre.Crime)))
        // No year in the provider's name: found by the name alone, and it has one now.
        assertEquals(listOf("Paddington 2014"), names(VodShelf.Of(VodNames.Genre.Family)))
        assertEquals(listOf("A Home Video Nobody Knows 2003"), names(VodShelf.Other))
        // Under its German name.
        assertEquals(setOf("Dune 2021", "The Godfather 1972"), names(VodShelf.Language(VodNames.languageIndex("de"))).toSet())
        val c = vod.counts(false)
        assertEquals(5, c.all)
        assertEquals(1, c.other)
        assertEquals(1, c.adult)
        assertEquals(1, c.uhd)
        assertEquals(listOf(VodNames.languageIndex("de") to 2), c.languages)
        // The adult one was never asked about.
        assertFalse(server.asked.any { "Rude" in it })
        // Opened: by its IMDb id from then on.
        val heat = vod.titles(false, VodShelf.Of(VodNames.Genre.Crime), VodSort.Popular, 1).single()
        assertEquals("tt0000003", vod.imdb(heat))
        assertEquals("Heat", vod.title("tt0000003")!!.name)
        assertEquals("axvod:m:$pid:14.mkv", vod.sources("movie", "tt0000003").single().url)
    }

    @Test
    fun titlesStillWaitingAreNotOther() = runBlocking {
        vod.refresh()
        val c = vod.counts(false)
        assertEquals(5, c.waiting)
        assertEquals(0, c.other)
        assertEquals(5, names(VodShelf.Waiting).size)
        assertTrue(names(VodShelf.Other).isEmpty())
        lookAllUp()
        assertEquals(0, vod.counts(false).waiting)
        assertEquals(1, vod.counts(false).other)
    }

    @Test
    fun oneMissedAnswerIsAskedForAgain() = runBlocking {
        vod.refresh()
        server.hiccup = "Heat"
        lookAllUp()
        assertNull(server.hiccup)
        assertEquals(listOf("Heat 1995"), names(VodShelf.Of(VodNames.Genre.Crime)))
        assertEquals(1, vod.counts(false).other)
    }

    @Test
    fun itWaitsForAGoodMoment() = runBlocking {
        vod.refresh()
        val go = kotlinx.coroutines.CompletableDeferred<Unit>()
        vod.calm = { go.await() }
        val step = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default).launch { vod.lookUpSome() }
        kotlinx.coroutines.delay(400)
        assertTrue(server.asked.isEmpty())
        go.complete(Unit)
        step.join()
        assertTrue(server.asked.isNotEmpty())
    }

    @Test
    fun oneBadNameDoesntHoldUpTheRest() = runBlocking {
        vod.refresh()
        server.refuses = "Home"
        lookAllUp()
        assertEquals(listOf("Heat 1995"), names(VodShelf.Of(VodNames.Genre.Crime)))
        assertEquals(listOf("Paddington 2014"), names(VodShelf.Of(VodNames.Genre.Family)))
    }

    @Test
    fun withoutAConnectionNothingIsGivenUpOn() = runBlocking {
        vod.refresh()
        server.offline = true
        assertEquals(VodLibrary.Step.NoAnswer, vod.lookUpSome())
        assertEquals(5, vod.counts(false).waiting)
        server.offline = false
        lookAllUp()
        assertEquals(0, vod.counts(false).waiting)
    }

    @Test
    fun extraWordsAndWrongYearsAreFoundToo() = runBlocking {
        server.movies.clear()
        server.movie(40, "QZX - Heat (1995)")
        server.movie(41, "Paddington [Some Group] (2014)")
        // The year it was added, not when it came out.
        server.movie(42, "EN - The Godfather (2024)")
        vod.refresh()
        lookAllUp()
        assertEquals(setOf("Heat 1995", "The Godfather 1972"), names(VodShelf.Of(VodNames.Genre.Crime)).toSet())
        assertEquals(listOf("Paddington 2014"), names(VodShelf.Of(VodNames.Genre.Family)))
        assertEquals(0, vod.counts(false).other)
    }

    @Test
    fun aVersionWithoutAYearJoinsTheOthers() = runBlocking {
        server.movie(30, "EN - Paddington (2014) 4K")
        vod.refresh()
        val before = vod.preview(vod.titles(false, VodShelf.New, VodSort.New, 50).first { it.name == "Paddington" && it.year == 0 }).id
        lookAllUp()
        val p = vod.titles(false, VodShelf.Of(VodNames.Genre.Family), VodSort.Popular, 5).single()
        assertEquals(2, p.versions)
        // The id it had still leads to it, also after the lists are read again.
        assertEquals(p.id, vod.title(before)!!.id)
        server.movies.first { it.getInt("stream_id") == 18 }.put("added", "1800000000")
        vod.refresh()
        assertEquals(2, vod.title(before)!!.versions)
    }

    @Test
    fun whatTheProviderTakesAwayGoes() = runBlocking {
        vod.refresh()
        // Most of it missing at once is a bad moment: everything stays.
        server.down = true
        vod.refresh()
        assertEquals(5, vod.counts(false).all)
        server.down = false
        server.movies.removeAll { it.getInt("stream_id") in setOf(14, 11) }
        vod.refresh()
        assertEquals(4, vod.counts(false).all)
        assertEquals(0, vod.counts(false).uhd)
    }

    @Test
    fun aSeriesHasItsEpisodes() = runBlocking {
        vod.refresh()
        val t = vod.titles(true, VodShelf.Of(VodNames.Genre.Drama), VodSort.Popular, 5).single()
        val id = vod.preview(t).id
        assertTrue(VodLibrary.isOwn(id))
        val d = vod.detail(t, id)!!
        assertEquals("A town.", d.preview.description)
        assertEquals(listOf("$id:1:1" to "Hello", "$id:1:2" to "Episode 2"), d.videos.map { it.id to it.title })
        assertEquals("http://box.example:8080/series/sam/pw%2F1/902.mkv", repo.vodUrl(vod.sources("series", "$id:1:2").single().url!!))
        assertTrue(vod.sources("series", "$id:2:1").isEmpty())
    }
}
