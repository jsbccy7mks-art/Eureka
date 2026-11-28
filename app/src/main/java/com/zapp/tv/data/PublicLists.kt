package com.zapp.tv.data

import com.zapp.tv.addons.MetaPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** A public list someone made on MDBList or Trakt, that can be a row on Home. */
data class PublicList(
    val source: String,
    val id: String,
    val name: String,
    val owner: String?,
    val count: Int,
    val likes: Int,
    val description: String?,
) {
    /** The Home layout id for this list's row. */
    val rowId: String get() = "list:$source:$id"
    val sourceName: String get() = if (source == MDBLIST) "MDBList" else "Trakt"

    companion object {
        const val MDBLIST = "mdb"
        const val TRAKT = "trakt"
    }
}

/**
 * Finds public lists on MDBList (your MDBList key) and Trakt (a free Trakt app Client ID), and
 * fetches what's in them. Posters come from the same picture service Stremio uses, by IMDb id, so a
 * row costs one call. Keys are stored encrypted and never written to the log.
 */
class PublicLists(private val http: OkHttpClient, private val settings: Settings) {
    companion object {
        const val TRAKT_KEY = "traktClientId"
        private const val MDB_KEY = "mdblistKey"
    }

    val hasMdbList: Boolean get() = settings.secret(MDB_KEY).isNotBlank()
    val hasTrakt: Boolean get() = settings.secret(TRAKT_KEY).isNotBlank()

    private fun getJson(url: okhttp3.HttpUrl, trakt: Boolean = false): String? = runCatching {
        val b = Request.Builder().url(url)
        if (trakt) {
            b.header("trakt-api-version", "2").header("trakt-api-key", settings.secret(TRAKT_KEY)).header("Content-Type", "application/json")
        }
        http.newCall(b.build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    }.getOrNull()

    private fun JSONObject.s(n: String): String? = if (isNull(n)) null else optString(n).takeIf { it.isNotBlank() && it != "null" }

    /** Checks a Trakt Client ID with a tiny search. */
    suspend fun checkTrakt(id: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.trakt.tv/search/list".toHttpUrl().newBuilder().addQueryParameter("query", "best").addQueryParameter("limit", "1").build()
            http.newCall(Request.Builder().url(url).header("trakt-api-version", "2").header("trakt-api-key", id).build()).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    /** Lists matching [query] from the sources asked for (and set up), most liked first. */
    suspend fun search(query: String, sources: Set<String>): List<PublicList> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()
        coroutineScope {
            val jobs = buildList {
                if (PublicList.MDBLIST in sources && hasMdbList) add(async { searchMdb(q) })
                if (PublicList.TRAKT in sources && hasTrakt) add(async { searchTrakt(q) })
            }
            jobs.awaitAll().flatten().filter { it.count > 0 }.sortedByDescending { it.likes }
        }
    }

    private fun searchMdb(q: String): List<PublicList> {
        val url = "https://api.mdblist.com/lists/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", q).addQueryParameter("apikey", settings.secret(MDB_KEY)).build()
        val body = getJson(url) ?: return emptyList()
        return runCatching {
            val a = JSONArray(body)
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { o ->
                PublicList(
                    source = PublicList.MDBLIST,
                    id = o.optString("id"),
                    name = o.s("name") ?: "List",
                    owner = o.s("user_name") ?: o.s("username"),
                    count = o.optInt("items"),
                    likes = o.optInt("likes"),
                    description = o.s("description"),
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun searchTrakt(q: String): List<PublicList> {
        val url = "https://api.trakt.tv/search/list".toHttpUrl().newBuilder()
            .addQueryParameter("query", q).addQueryParameter("limit", "40").build()
        val body = getJson(url, trakt = true) ?: return emptyList()
        return runCatching {
            val a = JSONArray(body)
            (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optJSONObject("list") }.map { l ->
                PublicList(
                    source = PublicList.TRAKT,
                    id = l.optJSONObject("ids")?.optLong("trakt")?.toString() ?: "",
                    name = l.s("name") ?: "List",
                    owner = l.optJSONObject("user")?.let { it.s("name") ?: it.s("username") },
                    count = l.optInt("item_count"),
                    likes = l.optInt("likes"),
                    description = l.s("description"),
                )
            }.filter { it.id.isNotBlank() && it.id != "0" }
        }.getOrDefault(emptyList())
    }

    // ---- what's in a list, kept for an hour

    private val itemCache = HashMap<String, Pair<Long, List<MetaPreview>>>()

    suspend fun items(rowId: String): List<MetaPreview> = withContext(Dispatchers.IO) {
        synchronized(itemCache) { itemCache[rowId] }?.let { (at, list) -> if (System.currentTimeMillis() - at < 3_600_000L) return@withContext list }
        val parts = rowId.split(':')
        if (parts.size < 3) return@withContext emptyList()
        val list = when (parts[1]) {
            PublicList.MDBLIST -> mdbItems(parts[2])
            PublicList.TRAKT -> traktItems(parts[2])
            else -> emptyList()
        }
        if (list.isNotEmpty()) synchronized(itemCache) { itemCache[rowId] = System.currentTimeMillis() to list }
        list
    }

    private fun meta(imdb: String?, type: String, title: String?, year: String?): MetaPreview? {
        if (imdb.isNullOrBlank() || !imdb.startsWith("tt")) return null
        return MetaPreview(
            id = imdb,
            type = type,
            name = title ?: imdb,
            poster = "https://images.metahub.space/poster/medium/$imdb/img",
            posterShape = "poster",
            background = "https://images.metahub.space/background/medium/$imdb/img",
            logo = "https://images.metahub.space/logo/medium/$imdb/img",
            description = null,
            releaseInfo = year,
            imdbRating = null,
            genres = emptyList(),
        )
    }

    private fun mdbItems(id: String): List<MetaPreview> {
        if (!hasMdbList) return emptyList()
        val url = "https://api.mdblist.com/lists/$id/items".toHttpUrl().newBuilder()
            .addQueryParameter("apikey", settings.secret(MDB_KEY)).addQueryParameter("limit", "100").build()
        val body = getJson(url) ?: return emptyList()
        return runCatching {
            fun parse(a: JSONArray?): List<Pair<Int, MetaPreview>> = (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }.mapNotNull { o ->
                val type = if (o.optString("mediatype") == "show") "series" else "movie"
                meta(o.s("imdb_id"), type, o.s("title"), o.s("release_year"))?.let { o.optInt("rank", Int.MAX_VALUE) to it }
            }
            val all = if (body.trimStart().startsWith("[")) parse(JSONArray(body)) else {
                val o = JSONObject(body)
                parse(o.optJSONArray("movies")) + parse(o.optJSONArray("shows"))
            }
            all.sortedBy { it.first }.map { it.second }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    private fun traktItems(id: String): List<MetaPreview> {
        if (!hasTrakt) return emptyList()
        val url = "https://api.trakt.tv/lists/$id/items/movie,show".toHttpUrl().newBuilder().addQueryParameter("limit", "100").build()
        val body = getJson(url, trakt = true) ?: return emptyList()
        return runCatching {
            val a = JSONArray(body)
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.mapNotNull { o ->
                val isShow = o.optString("type") == "show"
                val m = o.optJSONObject(if (isShow) "show" else "movie") ?: return@mapNotNull null
                meta(m.optJSONObject("ids")?.s("imdb"), if (isShow) "series" else "movie", m.s("title"), m.s("year"))
            }.distinctBy { it.id }
        }.getOrDefault(emptyList())
    }

    // ---- lists you've added (per profile)

    fun saved(): List<PublicList> = runCatching {
        val a = JSONArray(settings.homeListsJson.ifBlank { "[]" })
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            PublicList(o.getString("source"), o.getString("id"), o.optString("name"), o.s("owner"), o.optInt("count"), o.optInt("likes"), null)
        }
    }.getOrDefault(emptyList())

    fun add(l: PublicList) = save(saved().filterNot { it.rowId == l.rowId } + l)
    fun remove(rowId: String) = save(saved().filterNot { it.rowId == rowId })

    private fun save(list: List<PublicList>) {
        val a = JSONArray()
        list.forEach { l -> a.put(JSONObject().put("source", l.source).put("id", l.id).put("name", l.name).put("owner", l.owner).put("count", l.count).put("likes", l.likes)) }
        settings.homeListsJson = a.toString()
    }
}
