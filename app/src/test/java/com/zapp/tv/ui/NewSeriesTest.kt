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

    private val server = Interceptor { chain ->
        val u = chain.request().url
        asked += u
        val english = u.queryParameter("with_original_language") == "en"
        val list = if (english) {
            listOf(show(1, "Small Show", "2026-11-20", 40.0), show(2, "Harry Potter", "2026-12-25", 900.0), show(3, "No Picture", "2026-12-20", 500.0, null))
        } else listOf(show(4, "La Serie", "2026-12-10", 300.0), show(2, "Harry Potter", "2026-12-25", 900.0), show(5, "No Date", "", 800.0))
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (offline) 401 else 200).message("ok")
            .body(JSONObject().put("results", JSONArray(list)).toString().toResponseBody("application/json".toMediaType())).build()
    }

    private fun tmdb(): Tmdb {
        val settings = Settings(RuntimeEnvironment.getApplication())
        settings.setSecret("tmdbKey", "abc")
        return Tmdb(OkHttpClient.Builder().addInterceptor(server).build(), settings)
    }

    @Test
    fun theMostPopularComesFirstWhicheverListItsIn() = runBlocking {
        val today = LocalDate.of(2026, 12, 26)
        val got = tmdb().newSeries(today.minusWeeks(6), today, "8|1899")!!
        assertEquals(listOf("Harry Potter", "La Serie", "Small Show"), got.map { it.item.name })
        assertEquals(LocalDate.of(2026, 12, 25), got.first().started)
        assertTrue(got.all { it.item.type == "series" })
        // Up to today and no further, and other languages only when they're on a UK service.
        assertEquals(2, asked.size)
        for (u in asked) {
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
