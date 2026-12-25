package com.zapp.tv.data

import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader

const val USER_AGENT = "Zapp/0.5 (Android TV)"

class XtreamClient(private val http: OkHttpClient) {

    data class XtreamCategory(val id: String, val name: String)

    data class XtreamStream(
        val id: String,
        val name: String,
        val icon: String?,
        val epgId: String?,
        val categoryId: String?,
        /** Days of catch-up the provider keeps (0: none). */
        val archiveDays: Int = 0,
    )

    /** Accepts things like "host:8080", "http://host:8080/", "http://host:8080/c/". */
    fun normalizeServer(input: String): String {
        var s = input.trim()
        if (!s.startsWith("http://", ignoreCase = true) && !s.startsWith("https://", ignoreCase = true)) {
            s = "http://$s"
        }
        s = s.substringBefore("/player_api.php").substringBefore("/get.php").trimEnd('/')
        if (s.endsWith("/c")) s = s.removeSuffix("/c")
        return s
    }

    fun authenticate(server: String, user: String, pass: String) {
        val body = getString(apiUrl(server, user, pass, null))
        val info = try {
            JSONObject(body).optJSONObject("user_info")
        } catch (e: Exception) {
            null
        } ?: error("The server did not answer like an Xtream panel. Check the server address.")

        val auth = info.opt("auth")?.toString()
        if (auth != "1" && auth != "true") {
            error("Login rejected. Check the username and password.")
        }
    }

    /**
     * The provider's own time zone (catch-up links are written in it, not the TV's). From the
     * server's own setting, or worked out from its clock when that's missing; null if neither.
     */
    fun serverTimeZone(server: String, user: String, pass: String): java.util.TimeZone? {
        val info = runCatching { JSONObject(getString(apiUrl(server, user, pass, null))).optJSONObject("server_info") }.getOrNull() ?: return null
        info.optString("timezone").takeIf { it.isNotBlank() }?.let { id ->
            val tz = java.util.TimeZone.getTimeZone(id)
            // getTimeZone gives GMT for names it doesn't know; only trust it if the name matched.
            if (tz.id == id || id.equals("GMT", true) || id.equals("UTC", true)) return tz
        }
        // Its clock ("2026-11-30 01:00:00") against the real time: the difference is its offset.
        val local = info.optString("time_now").takeIf { it.isNotBlank() } ?: return null
        val utcSecs = info.optString("timestamp_now").toLongOrNull() ?: return null
        val asUtc = runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(local)?.time
        }.getOrNull() ?: return null
        val offsetMin = Math.round((asUtc / 1000 - utcSecs) / 60.0 / 15.0) * 15 // to the nearest quarter hour
        return java.util.SimpleTimeZone((offsetMin * 60_000).toInt(), "Server")
    }

    fun liveCategories(server: String, user: String, pass: String): List<XtreamCategory> =
        readArray<XtreamCategory>(apiUrl(server, user, pass, "get_live_categories")) { r ->
            var id: String? = null
            var name = ""
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "category_id" -> id = r.readAsString()
                    "category_name" -> name = r.readAsString().orEmpty()
                    else -> r.skipValue()
                }
            }
            r.endObject()
            if (id == null) null else XtreamCategory(id, name)
        }

    fun liveStreams(server: String, user: String, pass: String): List<XtreamStream> =
        readArray<XtreamStream>(apiUrl(server, user, pass, "get_live_streams")) { r ->
            var id: String? = null
            var name = ""
            var icon: String? = null
            var epg: String? = null
            var cat: String? = null
            var archive = 0
            var archiveDays = 0
            r.beginObject()
            while (r.hasNext()) {
                when (r.nextName()) {
                    "stream_id" -> id = r.readAsString()
                    "name" -> name = r.readAsString().orEmpty()
                    "stream_icon" -> icon = r.readAsString()
                    "epg_channel_id" -> epg = r.readAsString()
                    "category_id" -> cat = r.readAsString()
                    "tv_archive" -> archive = r.readAsString()?.toIntOrNull() ?: 0
                    "tv_archive_duration" -> archiveDays = r.readAsString()?.toIntOrNull() ?: 0
                    else -> r.skipValue()
                }
            }
            r.endObject()
            if (id == null) null else XtreamStream(id, name, icon, epg, cat, if (archive == 1) archiveDays.coerceAtLeast(1) else 0)
        }

    // ------------------------------------------------------------------ films and series

    /** A film or a series as the provider lists it. */
    data class XtreamTitle(
        val id: Long,
        val name: String,
        val icon: String?,
        val categoryId: String?,
        val added: Long,
        val ext: String,
        val rating: Double,
        val adult: Boolean,
        val tmdb: Long,
        val year: Int,
        val plot: String?,
        val genre: String?,
        val backdrop: String?,
    )

    fun titleCategories(server: String, user: String, pass: String, series: Boolean): List<XtreamCategory> {
        val out = ArrayList<XtreamCategory>()
        eachIn(apiUrl(server, user, pass, if (series) "get_series_categories" else "get_vod_categories")) { r ->
            var id: String? = null
            var name = ""
            r.beginObject()
            while (r.hasNext()) when (r.nextName()) {
                "category_id" -> id = r.readAsString()
                "category_name" -> name = r.readAsString().orEmpty()
                else -> r.skipValue()
            }
            r.endObject()
            id?.let { out += XtreamCategory(it, name) }
        }
        return out
    }

    /** Every film (or series), one at a time as they arrive: there can be well over a hundred thousand. */
    fun titles(server: String, user: String, pass: String, series: Boolean, each: (XtreamTitle) -> Unit) {
        eachIn(apiUrl(server, user, pass, if (series) "get_series" else "get_vod_streams")) { r ->
            var id: Long? = null
            var name = ""
            var icon: String? = null
            var cat: String? = null
            var added = 0L
            var ext = ""
            var rating = 0.0
            var adult = false
            var tmdb = 0L
            var year = 0
            var plot: String? = null
            var genre: String? = null
            var backdrop: String? = null
            r.beginObject()
            while (r.hasNext()) when (r.nextName()) {
                "stream_id", "series_id" -> id = r.readAsString()?.trim()?.toLongOrNull() ?: id
                "name" -> name = r.readAsString().orEmpty()
                "stream_icon", "cover" -> icon = r.readAsString()?.takeIf { it.startsWith("http") } ?: icon
                "category_id" -> cat = r.readAsString()
                "added", "last_modified" -> added = r.readAsString()?.trim()?.toLongOrNull() ?: added
                "container_extension" -> ext = r.readAsString().orEmpty()
                "rating" -> rating = r.readAsString()?.trim()?.toDoubleOrNull()?.takeIf { it in 0.0..10.0 } ?: 0.0
                "is_adult" -> adult = r.readAsString()?.trim().let { it == "1" || it == "true" }
                "tmdb", "tmdb_id" -> tmdb = r.readAsString()?.trim()?.toLongOrNull() ?: tmdb
                "year", "releaseDate", "release_date" -> r.readAsString()?.trim()?.take(4)?.toIntOrNull()?.takeIf { it in 1888..2100 }?.let { year = it }
                "plot" -> plot = r.readAsString()?.trim()?.takeIf { it.isNotEmpty() }
                "genre" -> genre = r.readAsString()
                "backdrop_path" -> backdrop = r.firstText()?.takeIf { it.startsWith("http") }
                else -> r.skipValue()
            }
            r.endObject()
            id?.let { each(XtreamTitle(it, name, icon, cat, added, ext, rating, adult, tmdb, year, plot, genre, backdrop)) }
        }
    }

    /** All a provider says about one film or series (for a series, its episodes too); null when it doesn't know it. */
    fun titleInfo(server: String, user: String, pass: String, series: Boolean, id: Long): JSONObject? {
        val url = apiUrl(server, user, pass, if (series) "get_series_info" else "get_vod_info").newBuilder()
            .addQueryParameter(if (series) "series_id" else "vod_id", id.toString()).build()
        return try { JSONObject(getString(url)) } catch (e: org.json.JSONException) { null }
    }

    /** The part of every film's or episode's link that carries the login. */
    fun titlePrefix(server: String, user: String, pass: String, series: Boolean): String =
        "$server/${if (series) "series" else "movie"}/${Uri.encode(user)}/${Uri.encode(pass)}/"

    /** Text, or the first text in a list. */
    private fun JsonReader.firstText(): String? {
        if (peek() != JsonToken.BEGIN_ARRAY) return readAsString()
        var found: String? = null
        beginArray()
        while (hasNext()) { val t = readAsString(); if (found == null) found = t }
        endArray()
        return found
    }

    /** Reads a list one item at a time. A provider with none answers with an empty object, or nothing: no items. */
    private fun eachIn(url: HttpUrl, item: (JsonReader) -> Unit) {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("The server answered with HTTP ${response.code}.")
            val body = response.body ?: return
            JsonReader(BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8))).use { r ->
                r.isLenient = true
                val start = try { r.peek() } catch (e: java.io.EOFException) { return }
                if (start != JsonToken.BEGIN_ARRAY) return
                r.beginArray()
                while (r.hasNext()) if (r.peek() == JsonToken.BEGIN_OBJECT) item(r) else r.skipValue()
                r.endArray()
            }
        }
    }

    fun streamUrl(server: String, user: String, pass: String, streamId: String, format: String): String =
        livePrefix(server, user, pass) + "$streamId.$format"

    /** The part of every live link that carries the login. */
    fun livePrefix(server: String, user: String, pass: String): String =
        "$server/live/${Uri.encode(user)}/${Uri.encode(pass)}/"

    fun epgUrl(server: String, user: String, pass: String): String =
        "$server/xmltv.php".toHttpUrl().newBuilder()
            .addQueryParameter("username", user)
            .addQueryParameter("password", pass)
            .build()
            .toString()

    private fun apiUrl(server: String, user: String, pass: String, action: String?): HttpUrl {
        val base = "$server/player_api.php".toHttpUrl()
        return base.newBuilder()
            .addQueryParameter("username", user)
            .addQueryParameter("password", pass)
            .apply { if (action != null) addQueryParameter("action", action) }
            .build()
    }

    private fun getString(url: HttpUrl): String {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("The server answered with HTTP ${response.code}.")
            return response.body?.string() ?: error("The server sent an empty answer.")
        }
    }

    /** Streams a JSON array item by item so very large channel lists stay light on memory. */
    private fun <T> readArray(url: HttpUrl, parseItem: (JsonReader) -> T?): List<T> {
        val request = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("The server answered with HTTP ${response.code}.")
            val body = response.body ?: error("The server sent an empty answer.")
            val reader = JsonReader(BufferedReader(InputStreamReader(body.byteStream(), Charsets.UTF_8)))
            reader.use { r ->
                if (r.peek() != JsonToken.BEGIN_ARRAY) {
                    error("The server returned no channel list. Check that the account is active.")
                }
                val items = ArrayList<T>()
                r.beginArray()
                while (r.hasNext()) {
                    val item = parseItem(r)
                    if (item != null) items.add(item)
                }
                r.endArray()
                return items
            }
        }
    }

    private fun JsonReader.readAsString(): String? = when (peek()) {
        JsonToken.NULL -> {
            nextNull()
            null
        }
        JsonToken.STRING, JsonToken.NUMBER -> nextString()
        JsonToken.BOOLEAN -> nextBoolean().toString()
        else -> {
            skipValue()
            null
        }
    }
}
