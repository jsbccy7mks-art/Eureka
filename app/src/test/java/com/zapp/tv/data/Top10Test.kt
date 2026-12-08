package com.zapp.tv.data

import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Top 10 rows: the country and service list, adding, moving and removing rows, and the phone page. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Top10Test {
    private fun make(): Pair<Top10, Settings> {
        val app = RuntimeEnvironment.getApplication()
        val s = Settings(app)
        val http = OkHttpClient()
        return Top10(app, http, s, Tmdb(http, s)) to s
    }

    @Test
    fun index() {
        val (t, _) = make()
        assertEquals("united-kingdom", t.countries.first().id)
        val uk = t.services("united-kingdom").map { it.first.id }
        assertEquals("netflix", uk.first())
        assertTrue("now" in uk)
        assertEquals("Top 10 films on Netflix", t.title(Top10.Row("united-kingdom", "netflix", "movie")))
        assertEquals("Top 10 series on Netflix · Germany", t.title(Top10.Row("germany", "netflix", "series")))
    }

    @Test
    fun rows() {
        val (t, s) = make()
        s.homeRowsJson = JSONArray().put(JSONObject().put("id", "continue").put("on", true)).put(JSONObject().put("id", "forYou").put("on", true)).toString()
        t.fromPhone(JSONObject().put("action", "add").put("country", "united-kingdom").put("service", "netflix").put("type", "both"))
        t.add(listOf(Top10.Row("united-kingdom", "disney", "movie")))
        val order = JSONArray(s.homeRowsJson).let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("id") } }
        // Under Continue watching, in the order added, before the rest.
        assertEquals(
            listOf("continue", Top10.rowKey(Top10.Row("united-kingdom", "netflix", "movie")), Top10.rowKey(Top10.Row("united-kingdom", "netflix", "series")), Top10.rowKey(Top10.Row("united-kingdom", "disney", "movie")), "forYou"),
            order,
        )
        t.fromPhone(JSONObject().put("action", "up").put("country", "united-kingdom").put("service", "disney").put("type", "movie"))
        assertEquals("disney", t.rowsInOrder()[1].service)
        t.remove(Top10.Row("united-kingdom", "netflix", "series"))
        assertEquals(2, t.rows().size)
        val phone = t.forPhone()
        assertEquals(2, phone.getJSONArray("rows").length())
        assertTrue(phone.getJSONObject("services").getJSONArray("united-kingdom").length() > 5)
    }
}
