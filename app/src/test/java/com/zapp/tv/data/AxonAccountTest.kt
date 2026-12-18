package com.zapp.tv.data

import androidx.room.Room
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * The optional Axon account on the TV: sign in, link a profile, merge both ways, then follow changes
 * (the account's Supabase table is faked, with the same change numbers and soft deletes the real one has).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AxonAccountTest {

    /** A tiny stand-in for the account's server: sign-in, and the `sync_items` table with a change number on every write. */
    internal class FakeAccount : Interceptor {
        var userId = "u-1"
        var rev = 100L
        var clock = 1_795_600_000_000L
        val rows = ArrayList<JSONObject>()
        var signOuts = 0
        /** When set, the next renewals of the sign-in are answered with this (status to body). */
        var refreshFail: Pair<Int, String>? = null
        /** When set, every request to the table is answered with this status. */
        var tableFail = 0
        var renewals = 0

        private fun iso(ms: Long): String {
            val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'+00:00'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            return f.format(ms)
        }

        /** What the web version (or another TV) does to the account. */
        fun put(kind: String, key: String, data: JSONObject, device: String = "web-1", deleted: Boolean = false) {
            rows.removeAll { it.getString("kind") == kind && it.getString("key") == key }
            rows.add(
                JSONObject().put("user_id", userId).put("kind", kind).put("key", key).put("data", data)
                    .put("deleted", deleted).put("device", device).put("rev", ++rev).put("updated_at", iso(clock)),
            )
        }

        fun row(kind: String, key: String): JSONObject? = rows.firstOrNull { it.getString("kind") == kind && it.getString("key") == key }

        private fun reply(request: okhttp3.Request, code: Int, body: String) =
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()

        private fun keyMatches(filter: String?, key: String): Boolean {
            if (filter == null) return true
            return when {
                filter == "not.like.*|*" -> !key.contains('|')
                filter.startsWith("like.") && filter.endsWith("|*") -> key.startsWith(filter.removePrefix("like.").removeSuffix("*"))
                filter.startsWith("in.(") -> Regex("\"([^\"]*)\"").findAll(filter).any { it.groupValues[1] == key }
                filter.startsWith("eq.") -> key == filter.removePrefix("eq.")
                else -> true
            }
        }

        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            val path = req.url.encodedPath
            val body = req.body?.let { b -> Buffer().also { b.writeTo(it) }.readUtf8() }.orEmpty()
            if (path.endsWith("/auth/v1/token")) {
                if (req.url.queryParameter("grant_type") == "password" && JSONObject(body).optString("password") == "wrong") return reply(req, 400, "{}")
                val renewing = req.url.queryParameter("grant_type") == "refresh_token"
                if (renewing) {
                    refreshFail?.let { return reply(req, it.first, it.second) }
                    renewals++
                }
                return reply(
                    req, 200,
                    JSONObject().put("access_token", "A-$rev").put("refresh_token", if (renewing) "R-r$renewals" else "R-1").put("expires_in", 3600)
                        .put("user", JSONObject().put("id", userId)).toString(),
                )
            }
            if (path.endsWith("/auth/v1/logout")) {
                signOuts++
                return reply(req, 204, "")
            }
            if (!path.endsWith("/rest/v1/sync_items")) return reply(req, 404, "{}")
            if (tableFail != 0) return reply(req, tableFail, "{}")
            val kindFilter = req.url.queryParameter("kind")
            val keyFilter = req.url.queryParameter("key")
            when (req.method) {
                "GET" -> {
                    var list = rows.filter { r ->
                        val kind = r.getString("kind")
                        val okKind = when {
                            kindFilter == null -> true
                            kindFilter.startsWith("in.(") -> kindFilter.removePrefix("in.(").removeSuffix(")").split(',').contains(kind)
                            kindFilter.startsWith("eq.") -> kind == kindFilter.removePrefix("eq.")
                            else -> true
                        }
                        val okDeleted = if (req.url.queryParameter("deleted") == "eq.false") !r.getBoolean("deleted") else true
                        val since = req.url.queryParameter("rev")?.takeIf { it.startsWith("gt.") }?.removePrefix("gt.")?.toLong()
                        okKind && okDeleted && keyMatches(keyFilter, r.getString("key")) && (since == null || r.getLong("rev") > since)
                    }
                    val order = req.url.queryParameter("order") ?: "rev.asc"
                    list = if (order == "rev.desc") list.sortedByDescending { it.getLong("rev") } else list.sortedBy { it.getLong("rev") }
                    val offset = req.url.queryParameter("offset")?.toInt() ?: 0
                    val limit = req.url.queryParameter("limit")?.toInt() ?: 1000
                    list = list.drop(offset).take(limit)
                    val out = JSONArray()
                    list.forEach { r -> out.put(if (req.url.queryParameter("select") == "rev") JSONObject().put("rev", r.getLong("rev")) else JSONObject(r.toString())) }
                    return reply(req, 200, out.toString())
                }
                "POST" -> {
                    val sent = JSONArray(body)
                    for (i in 0 until sent.length()) {
                        val o = sent.getJSONObject(i)
                        put(o.getString("kind"), o.getString("key"), o.getJSONObject("data"), o.optString("device"), o.optBoolean("deleted"))
                    }
                    return reply(req, 201, "")
                }
                "PATCH" -> {
                    val patch = JSONObject(body)
                    rows.filter { keyMatches(keyFilter, it.getString("key")) && (kindFilter == null || it.getString("kind") == kindFilter.removePrefix("eq.")) }.forEach {
                        it.put("deleted", patch.optBoolean("deleted")).put("device", patch.optString("device")).put("rev", ++rev).put("updated_at", iso(clock))
                    }
                    return reply(req, 204, "")
                }
            }
            return reply(req, 405, "{}")
        }
    }

    private class Env {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val settings = Settings(app)
        val server = FakeAccount()
        val axon = AxonAccount(db, OkHttpClient.Builder().addInterceptor(server).build(), settings, "https://fake.invalid")
        var pid = 0L

        init {
            runBlocking { pid = db.profileDao().insert(Profile(name = "Sam", color = 0, kids = false, pin = null, sortOrder = 0, createdAt = 1)) }
        }

        fun progress(videoId: String) = runBlocking { db.mediaDao().progress(pid, videoId) }
        fun library() = runBlocking { db.mediaDao().libraryIds(pid) }
    }

    private fun movie(name: String, pos: Long, dur: Long, lw: Long, watched: Boolean = false) = JSONObject()
        .put("type", "movie").put("name", name).put("poster", "").put("background", "").put("aid", JSONObject.NULL)
        .put("pos", pos).put("dur", dur).put("watched", watched).put("lw", lw)

    private fun episode(name: String, show: String, s: Int, e: Int, pos: Long, dur: Long, lw: Long, watched: Boolean) = JSONObject()
        .put("type", "series").put("metaId", show).put("name", name).put("poster", "").put("background", "").put("aid", JSONObject.NULL)
        .put("season", s).put("episode", e).put("pos", pos).put("dur", dur).put("watched", watched).put("lw", lw)

    private fun localProgress(pid: Long, metaId: String, type: String, videoId: String, name: String, pos: Long, dur: Long, at: Long, watched: Boolean = false) =
        WatchProgress(
            profileId = pid, videoId = videoId, metaId = metaId, type = type, name = name, episodeLabel = null, poster = null, background = null,
            position = pos, duration = dur, watched = watched, hidden = false, updatedAt = at,
        )

    @Test
    fun readsTheTimesTheServerGives() {
        assertEquals(1_795_599_000_000L, AxonAccount.parseIso("2026-11-25T09:30:00Z"))
        assertEquals(1_795_599_000_123L, AxonAccount.parseIso("2026-11-25T09:30:00.123456+00:00"))
        assertEquals(1_795_599_000_000L, AxonAccount.parseIso("2026-11-25T10:30:00+01:00"))
        assertEquals(1_795_599_000_000L, AxonAccount.parseIso("2026-11-25T04:30:00-05:00"))
        assertEquals(0L, AxonAccount.parseIso(""))
        assertEquals(0L, AxonAccount.parseIso("yesterday"))
    }

    @Test
    fun aWrongPasswordIsSaidPlainly() = runBlocking {
        val t = Env()
        try {
            t.axon.signIn(t.pid, "sam@example.com", "wrong")
            fail("A wrong password must not sign in")
        } catch (e: AxonAccountException) {
            assertTrue(e.message!!, e.message!!.contains("email and password"))
        }
        assertFalse(t.axon.signedIn())
    }

    @Test
    fun signedOutNothingIsQueuedAndNothingBreaks() = runBlocking {
        val t = Env()
        assertFalse(t.axon.ready(t.pid))
        t.axon.queueLibrary(t.pid, "tt0068646", "movie", "The Godfather", null, true)
        t.axon.queueProgress(t.pid, "tt0111161", "movie", "tt0111161", 1000, 5000, 1)
        assertEquals(0, t.axon.pending(t.pid))
        assertEquals(0, t.axon.flush(t.pid))
    }

    @Test
    fun signsInMergesBothWaysThenFollowsChanges() = runBlocking {
        val t = Env()
        val s = t.server
        // What this TV already has: a film part-watched, and a film in the library.
        t.db.mediaDao().saveProgress(localProgress(t.pid, "tt0111161", "movie", "tt0111161", "The Shawshank Redemption", 2_000_000, 8_000_000, 1_795_400_000_000))
        t.db.mediaDao().addToLibraryList(listOf(LibraryItem(profileId = t.pid, metaId = "tt0068646", type = "movie", name = "The Godfather", poster = null, addedAt = 1_795_400_000_000)))
        // What the account already has: a film part-watched, an episode watched, a Watchlist title.
        s.put("progress", "tt0468569", movie("The Dark Knight", 1_200, 9_000, 1_795_500_000_000).put("metaId", "tt0468569"))
        s.put("progress", "tt0903747:1:2", episode("Breaking Bad", "tt0903747", 1, 2, 2_700, 2_700, 1_795_500_000_000, true))
        s.put("library", "tt0816692", movie("Interstellar", 0, 0, 1_795_500_000_000))

        t.axon.signIn(t.pid, "sam.jones@example.com", "secret")
        assertTrue(t.axon.signedIn())
        assertEquals("sam.jones@example.com", t.axon.user())
        assertEquals("main", t.axon.linkedProfile(t.pid)) // the only profile there is
        assertTrue(t.axon.ready(t.pid))

        val first = t.axon.sync(t.pid)
        assertEquals(1, first.progress)
        assertEquals(1, first.watched)
        assertEquals(1, first.library)
        assertEquals(2, first.sent) // the film and the library title only this TV had

        val dark = t.progress("tt0468569")!!
        assertEquals(1_200_000L, dark.position)
        assertEquals(9_000_000L, dark.duration)
        assertFalse(dark.watched)
        val ep = t.progress("tt0903747:1:2")!!
        assertTrue(ep.watched)
        assertEquals("S1 E2", ep.episodeLabel)
        assertEquals(setOf("tt0068646", "tt0816692"), t.library().toSet())
        // And the account got what only the TV had.
        val shaw = s.row("progress", "tt0111161")!!.getJSONObject("data")
        assertEquals(2_000L, shaw.getLong("pos"))
        assertEquals(8_000L, shaw.getLong("dur"))
        assertNotNull(s.row("library", "tt0068646"))

        // The web version moves the film further on: the TV follows (its own rows are not applied back).
        s.clock += 60_000
        s.put("progress", "tt0111161", movie("The Shawshank Redemption", 6_000, 8_000, s.clock).put("metaId", "tt0111161"))
        val second = t.axon.sync(t.pid)
        assertEquals(1, second.progress)
        assertEquals(6_000_000L, t.progress("tt0111161")!!.position)

        // The web version takes the film out of Continue watching: it goes from the TV too.
        s.clock += 60_000
        s.put("progress", "tt0468569", movie("The Dark Knight", 1_200, 9_000, s.clock).put("metaId", "tt0468569"), deleted = true)
        val third = t.axon.sync(t.pid)
        assertEquals(1, third.removed)
        assertNull(t.progress("tt0468569"))

        // Nothing new: nothing moves.
        val quiet = t.axon.sync(t.pid)
        assertEquals(AxonAccount.Summary(0, 0, 0, 0, 0), quiet)
    }

    @Test
    fun whatYouDoOnTheTvGoesUp() = runBlocking {
        val t = Env()
        val s = t.server
        s.put("progress", "tt0903747:1:2", episode("Breaking Bad", "tt0903747", 1, 2, 2_700, 2_700, 1_795_500_000_000, true))
        s.put("library", "tt0816692", movie("Interstellar", 0, 0, 1_795_500_000_000))
        t.axon.signIn(t.pid, "sam@example.com", "secret")
        t.axon.sync(t.pid)

        // Watching a film: where you got to is sent.
        t.db.mediaDao().saveProgress(localProgress(t.pid, "tt0111161", "movie", "tt0111161", "The Shawshank Redemption", 7_000_000, 8_000_000, 1_795_700_000_000))
        t.axon.queueProgress(t.pid, "tt0111161", "movie", "tt0111161", 7_000_000, 8_000_000, 1_795_700_000_000)
        // Marking an episode watched by hand, un-marking another, taking a title off the Watchlist, adding one.
        t.axon.queueWatched(t.pid, "tt0903747", "series", "tt0903747:1:3", "Breaking Bad", true)
        t.axon.queueWatched(t.pid, "tt0903747", "series", "tt0903747:1:2", "Breaking Bad", false)
        t.axon.queueLibrary(t.pid, "tt0816692", "movie", "Interstellar", null, false)
        t.axon.queueLibrary(t.pid, "tt0068646", "movie", "The Godfather", "https://example.com/p.jpg", true)
        // Live channels and add-on ids are never sent.
        t.axon.queueProgress(t.pid, "yt:abc", "movie", "yt:abc", 1000, 5000, 1)
        t.axon.queueLibrary(t.pid, "kitsu:1", "series", "Some anime", null, true)
        assertEquals(5, t.axon.pending(t.pid))

        assertEquals(5, t.axon.flush(t.pid))
        assertEquals(0, t.axon.pending(t.pid))

        val shaw = s.row("progress", "tt0111161")!!
        assertEquals(7_000L, shaw.getJSONObject("data").getLong("pos"))
        assertEquals("tv-" + t.settings.installId, shaw.getString("device"))
        val watched = s.row("progress", "tt0903747:1:3")!!.getJSONObject("data")
        assertTrue(watched.getBoolean("watched"))
        assertEquals(2_700L, watched.getLong("pos")) // an episode counts as 45 minutes when nothing is known
        assertTrue(s.row("progress", "tt0903747:1:2")!!.getBoolean("deleted"))
        assertTrue(s.row("library", "tt0816692")!!.getBoolean("deleted"))
        assertFalse(s.row("library", "tt0068646")!!.getBoolean("deleted"))
        assertNull(s.row("progress", "yt:abc"))
        assertNull(s.row("library", "kitsu:1"))
    }

    @Test
    fun aRenewedSignInIsOnDiskAtOnce() = runBlocking {
        val t = Env()
        t.axon.signIn(t.pid, "sam@example.com", "secret")
        t.settings.setAcctLongFor(1L, "axonExpires", 0) // the access key has run out, so the next request renews it
        t.axon.accountProfiles()
        assertEquals(1, t.server.renewals)
        // A second Settings reads the same file: the new renewal key is what it finds.
        assertEquals("R-r1", Settings(t.app).acctSecretFor(1L, "axonRefresh"))
    }

    @Test
    fun aBusyOrOddAnswerWhenRenewingKeepsYouSignedIn() = runBlocking {
        val t = Env()
        t.axon.signIn(t.pid, "sam@example.com", "secret")
        for (status in listOf(429, 408, 400)) {
            t.settings.setAcctLongFor(1L, "axonExpires", 0)
            t.server.refreshFail = status to (if (status == 400) "{\"error_code\":\"validation_failed\",\"msg\":\"unexpected\"}" else "{}")
            try {
                t.axon.accountProfiles()
                fail("The renewal was refused")
            } catch (e: AxonAccountException) {
                // expected
            }
            assertTrue("still signed in after $status", t.axon.signedIn())
            assertEquals("", t.axon.whySignedOut())
        }
        t.server.refreshFail = null
        t.axon.accountProfiles() // and it works again once Axon answers
        assertTrue(t.axon.signedIn())
    }

    @Test
    fun aSignInAxonEndedSaysWhy() = runBlocking {
        val t = Env()
        t.axon.signIn(t.pid, "sam@example.com", "secret")
        t.settings.setAcctLongFor(1L, "axonExpires", 0)
        t.server.refreshFail = 400 to "{\"code\":400,\"error_code\":\"refresh_token_already_used\",\"msg\":\"Invalid Refresh Token: Already Used\"}"
        try {
            t.axon.accountProfiles()
            fail("The sign-in was ended")
        } catch (e: AxonAccountException) {
            assertTrue(e.message!!, e.message!!.contains("signed this TV out"))
        }
        assertFalse(t.axon.signedIn())
        assertTrue(t.axon.whySignedOut(), t.axon.whySignedOut().contains("already been used"))
        // Signing in again clears the reason.
        t.server.refreshFail = null
        t.axon.signIn(t.pid, "sam@example.com", "secret")
        assertTrue(t.axon.signedIn())
        assertEquals("", t.axon.whySignedOut())
    }

    @Test
    fun oneRefusedRequestAfterARenewalDoesNotSignYouOut() = runBlocking {
        val t = Env()
        t.axon.signIn(t.pid, "sam@example.com", "secret")
        t.server.tableFail = 401
        try {
            t.axon.accountProfiles()
            fail("The request was refused")
        } catch (e: AxonAccountException) {
            // expected
        }
        assertTrue(t.axon.signedIn())
        assertEquals("", t.axon.whySignedOut())
    }

    @Test
    fun anotherAccountStartsFresh() = runBlocking {
        val t = Env()
        t.axon.signIn(t.pid, "sam@example.com", "secret")
        t.axon.queueLibrary(t.pid, "tt0068646", "movie", "The Godfather", null, true)
        assertEquals(1, t.axon.pending(t.pid))

        t.server.userId = "u-2"
        t.axon.signIn(t.pid, "pat@example.com", "secret")
        assertEquals("pat@example.com", t.axon.user())
        assertEquals(0, t.axon.pending(t.pid)) // the other account's changes never go to this one

        t.axon.signOut()
        assertFalse(t.axon.signedIn())
        assertEquals("", t.axon.user())
        assertEquals("", t.axon.linkedProfile(t.pid))
        assertEquals(1, t.server.signOuts)
    }

    @Test
    fun severalAccountProfilesAreChosenByName() = runBlocking {
        val t = Env()
        val profile = { name: String -> JSONObject().put("name", name).put("color", 0).put("kids", false).put("order", 0) }
        t.server.put("profile", "p2", profile("Sam"))
        t.server.put("profile", "p3", profile("Kids").put("order", 1))
        t.axon.signIn(t.pid, "someone@example.com", "secret")
        assertEquals("p2", t.axon.linkedProfile(t.pid)) // same name as this TV's profile
        assertEquals("Sam", t.axon.linkedProfileName(t.pid))
        // The account's first profile has no row of its own yet, so it is named from the email.
        val names = t.axon.profiles().map { it.name }
        assertEquals(listOf("Someone", "Sam", "Kids"), names)
    }
}
