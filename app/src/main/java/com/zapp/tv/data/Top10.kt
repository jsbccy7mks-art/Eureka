package com.zapp.tv.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.zapp.tv.addons.MetaPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Top 10 rows: what's most watched on a streaming service in a country, as Home rows. The way
 * charts are found follows Ranked Poster v2 (MIT licence): the daily chart copy kept by the
 * fp-crawler project on GitHub, then JustWatch's daily popularity chart when that has nothing.
 * Each title is matched to its IMDb id (with TMDB when you have a key, else Cinemeta), so it opens
 * like any other title; anything that can't be matched is left out. A chart is checked again
 * after a few hours, and the last good one is kept for up to a week if the sources fail.
 */
class Top10(private val context: Context, private val http: OkHttpClient, private val settings: Settings, private val tmdb: Tmdb) {
    data class Country(val id: String, val code: String, val name: String)
    data class Service(val id: String, val name: String, val jw: List<String>)

    /** One row: a service's films or series chart in a country. */
    data class Row(val country: String, val service: String, val type: String) {
        val id get() = "$country|$service|$type"
    }

    private class Index(val countries: List<Country>, val services: Map<String, Service>, val regions: Map<String, Map<String, String>>)

    private val index: Index by lazy {
        val o = runCatching { JSONObject(context.assets.open("top10_index.json").bufferedReader().use { it.readText() }) }.getOrDefault(JSONObject())
        val cs = o.optJSONArray("countries") ?: JSONArray()
        val ss = o.optJSONArray("services") ?: JSONArray()
        val rs = o.optJSONObject("regions") ?: JSONObject()
        Index(
            (0 until cs.length()).map { cs.getJSONObject(it).let { c -> Country(c.getString("id"), c.getString("code"), c.getString("name")) } }
                .sortedWith(compareBy({ it.id != "united-kingdom" }, { it.id != "global" }, { it.name })),
            (0 until ss.length()).map { ss.getJSONObject(it) }.associate { s ->
                val jw = s.optJSONArray("jw") ?: JSONArray()
                s.getString("id") to Service(s.getString("id"), s.getString("name"), (0 until jw.length()).map { jw.getString(it) })
            },
            rs.keys().asSequence().associateWith { c -> rs.getJSONObject(c).let { r -> r.keys().asSequence().associateWith { r.getString(it) } } },
        )
    }

    val countries: List<Country> get() = index.countries
    fun country(id: String) = index.countries.firstOrNull { it.id == id }
    fun service(id: String) = index.services[id]

    /** Services with charts in a country (the big ones first), with which kinds: "m" films, "s" series. */
    fun services(country: String): List<Pair<Service, String>> {
        val big = listOf("netflix", "amazon-prime", "disney", "apple-tv", "paramount", "hbo-max", "now")
        return index.regions[country].orEmpty().mapNotNull { (id, kinds) -> index.services[id]?.let { it to kinds } }
            .sortedWith(compareBy({ big.indexOf(it.first.id).let { i -> if (i < 0) 99 else i } }, { it.first.name.lowercase() }))
    }

    /** "Top 10 films on Netflix" (and the country when it's not the UK). */
    fun title(r: Row): String {
        val s = service(r.service)?.name ?: r.service
        val c = country(r.country)?.name
        return "Top 10 ${if (r.type == "series") "series" else "films"} on $s" + if (r.country == "united-kingdom" || c == null) "" else " · $c"
    }

    // ---- your rows (per profile)

    /** Bumped when rows are added, removed or moved (from the TV or the phone), so screens follow. */
    var version by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    fun rows(): List<Row> = runCatching {
        val a = JSONArray(settings.acctStrFor(settings.profileId, "top10Rows").ifBlank { "[]" })
        (0 until a.length()).mapNotNull { i ->
            a.getString(i).split('|').takeIf { it.size == 3 }?.let { Row(it[0], it[1], it[2]) }
        }
    }.getOrDefault(emptyList())

    private fun save(rows: List<Row>) = settings.setAcctStrFor(settings.profileId, "top10Rows", JSONArray(rows.map { it.id }.distinct()).toString())

    /** Adds rows (films, series or both). They go on Home just under Continue watching, after any other Top 10 rows. */
    fun add(new: List<Row>) {
        val rows = rows()
        val added = new.filter { it !in rows }
        if (added.isEmpty()) return
        save(rows + added)
        // Placed in the saved Home order straight away, switched on and numbered.
        val saved = runCatching { JSONArray(settings.homeRowsJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
        val list = (0 until saved.length()).map { saved.getJSONObject(it) }.toMutableList()
        var at = list.indexOfLast { it.optString("id").startsWith(ROW_PREFIX) }.let { if (it >= 0) it + 1 else (list.indexOfFirst { o -> o.optString("id") == "continue" } + 1).coerceAtLeast(0) }
        for (r in added) {
            list.add(at.coerceAtMost(list.size), JSONObject().put("id", rowKey(r)).put("on", true).put("size", 1).put("landscape", false).put("top10", true))
            at++
        }
        settings.homeRowsJson = JSONArray(list).toString()
        version++
    }

    fun remove(r: Row) {
        save(rows().filter { it != r })
        val saved = runCatching { JSONArray(settings.homeRowsJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
        val list = (0 until saved.length()).map { saved.getJSONObject(it) }.filter { it.optString("id") != rowKey(r) }
        settings.homeRowsJson = JSONArray(list).toString()
        version++
    }

    /** Moves a Top 10 row up or down past the next Top 10 row in Home's order (from the phone page). */
    fun move(r: Row, by: Int) {
        val saved = runCatching { JSONArray(settings.homeRowsJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
        val list = (0 until saved.length()).map { saved.getJSONObject(it) }.toMutableList()
        val i = list.indexOfFirst { it.optString("id") == rowKey(r) }
        if (i < 0) return
        val tops = list.indices.filter { list[it].optString("id").startsWith(ROW_PREFIX) }
        val pos = tops.indexOf(i)
        val j = tops.getOrNull(pos + by) ?: return
        val tmp = list[i]
        list[i] = list[j]
        list[j] = tmp
        settings.homeRowsJson = JSONArray(list).toString()
        // The list of rows follows the same order.
        save(tops.map { list[it] }.mapNotNull { o -> rows().firstOrNull { rowKey(it) == o.optString("id") } } + rows().filter { r2 -> tops.none { list[it].optString("id") == rowKey(r2) } })
        version++
    }

    /** For the phone page: the countries, each one's services, and your rows in Home's order. */
    fun forPhone(): JSONObject = JSONObject()
        .put("countries", JSONArray(countries.map { JSONObject().put("id", it.id).put("name", it.name) }))
        .put("services", JSONObject().also { o ->
            countries.forEach { c -> o.put(c.id, JSONArray(services(c.id).map { (s, k) -> JSONObject().put("id", s.id).put("name", s.name).put("kinds", k) })) }
        })
        .put("rows", JSONArray(rowsInOrder().map { JSONObject().put("country", it.country).put("service", it.service).put("type", it.type).put("title", title(it)) }))

    /** A change from the phone page: add (films, series or both), remove, or move up or down. */
    fun fromPhone(o: JSONObject) {
        val country = o.optString("country")
        val service = o.optString("service")
        val type = o.optString("type")
        when (o.optString("action")) {
            "add" -> {
                val kinds = services(country).firstOrNull { it.first.id == service }?.second ?: throw IllegalStateException("That service has no Top 10 in that country.")
                val rows = buildList {
                    if (type != "series" && 'm' in kinds) add(Row(country, service, "movie"))
                    if (type != "movie" && 's' in kinds) add(Row(country, service, "series"))
                }
                if (rows.isEmpty()) throw IllegalStateException("That service only has ${if ('m' in kinds) "films" else "series"} there.")
                add(rows)
            }
            "remove" -> remove(Row(country, service, type))
            "up" -> move(Row(country, service, type), -1)
            "down" -> move(Row(country, service, type), 1)
            else -> throw IllegalStateException("Unknown change.")
        }
    }

    /** Rows in Home's order (for the phone page). */
    fun rowsInOrder(): List<Row> {
        val saved = runCatching { JSONArray(settings.homeRowsJson.ifBlank { "[]" }) }.getOrDefault(JSONArray())
        val order = (0 until saved.length()).map { saved.getJSONObject(it).optString("id") }
        return rows().sortedBy { order.indexOf(rowKey(it)).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }

    // ---- charts

    private val prefs = context.getSharedPreferences("top10_charts", Context.MODE_PRIVATE)
    private val memory = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<MetaPreview>>>()

    /** The last saved chart for a row, without going online (for showing Home straight away). */
    fun cached(r: Row): List<MetaPreview>? {
        memory[r.id]?.let { return it.second }
        val o = runCatching { JSONObject(prefs.getString(r.id, null) ?: return null) }.getOrNull() ?: return null
        if (System.currentTimeMillis() - o.optLong("at") > WEEK) return null
        return decode(o.optJSONArray("items")).also { memory[r.id] = o.optLong("at") to it }
    }

    /** The row's ten titles: fresh if the saved one is a few hours old, else the saved one. */
    suspend fun chart(r: Row): List<MetaPreview> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val saved = runCatching { JSONObject(prefs.getString(r.id, null) ?: "") }.getOrNull()
        if (saved != null && now - saved.optLong("at") < REFRESH) return@withContext cached(r).orEmpty()
        val fresh = runCatching { fetch(r) }.getOrNull()
        if (!fresh.isNullOrEmpty()) {
            prefs.edit().putString(r.id, JSONObject().put("at", now).put("items", encode(fresh)).toString()).apply()
            memory[r.id] = now to fresh
            return@withContext fresh
        }
        cached(r).orEmpty()
    }

    /** One entry before matching: its place, name, and whatever ids the source gave. */
    private data class Entry(val rank: Int, val title: String, val year: String?, val imdb: String?, val tmdb: Long?)

    private suspend fun fetch(r: Row): List<MetaPreview> {
        val entries = runCatching { fromCrawler(r) }.getOrNull().takeUnless { it.isNullOrEmpty() }
            ?: runCatching { fromJustWatch(r) }.getOrNull().orEmpty()
        return coroutineScope {
            entries.sortedBy { it.rank }.take(10).map { e -> async { runCatching { match(e, r.type) }.getOrNull() } }.awaitAll()
        }.filterNotNull().distinctBy { it.id }
    }

    private val crawler = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, JSONObject>>()

    /** The daily copy of FlixPatrol's charts for a country (fp-crawler, on GitHub), shared by that country's rows for an hour. */
    private fun fromCrawler(r: Row): List<Entry> {
        val now = System.currentTimeMillis()
        val doc = crawler[r.country]?.takeIf { now - it.first < 3_600_000 }?.second ?: run {
            val req = Request.Builder().url("https://raw.githubusercontent.com/0xConstant1/fp-crawler/main/catalogs/${r.country}.json").build()
            http.newCall(req).execute().use { resp -> if (!resp.isSuccessful) return emptyList(); JSONObject(resp.body?.string().orEmpty()) }
                .also { crawler[r.country] = now to it }
        }
        val wanted = "${r.service}.${if (r.type == "series") "series" else "movies"}"
        val charts = doc.optJSONArray("charts") ?: return emptyList()
        val chart = (0 until charts.length()).map { charts.getJSONObject(it) }.firstOrNull { it.optString("catalog_id") == wanted } ?: return emptyList()
        // Too old to be called this week's: leave it to the next source.
        val day = (chart.optString("date").ifBlank { doc.optString("date") }).take(10)
        val time = runCatching { java.time.LocalDate.parse(day).toEpochDay() * 86_400_000L }.getOrNull()
        if (time != null && now - time > WEEK) return emptyList()
        val list = chart.optJSONArray("entries") ?: return emptyList()
        val mediaType = if (r.type == "series") "tv" else "movie"
        return (0 until list.length()).mapNotNull { i ->
            val e = list.optJSONObject(i) ?: return@mapNotNull null
            val rank = e.optInt("rank")
            val title = e.optString("title").trim()
            if (rank !in 1..10 || title.isBlank()) return@mapNotNull null
            val t = e.optJSONObject("tmdb")?.takeIf { it.optString("media_type") == mediaType }
            Entry(rank, title, t?.optString("release_date")?.take(4)?.takeIf { it.length == 4 }, null, t?.optLong("id")?.takeIf { it > 0 })
        }.distinctBy { it.rank }
    }

    /** JustWatch's daily popularity chart for the service, when the first source has nothing. */
    private fun fromJustWatch(r: Row): List<Entry> {
        val code = country(r.country)?.code?.takeIf { it != "GLOBAL" } ?: return emptyList()
        val packages = service(r.service)?.jw.orEmpty().ifEmpty { return emptyList() }
        val q = "query Charts(\$country: Country!, \$filter: StreamingChartsFilter, \$first: Int!, \$language: Language!) { streamingCharts(country:\$country,filter:\$filter,first:\$first) { edges { streamingChartInfo { rank } node { ... on MovieOrShowOrSeason { content(country:\$country,language:\$language) { title originalReleaseDate externalIds { tmdbId imdbId } } } } } } }"
        val vars = JSONObject().put("country", code).put("language", "en-US").put("first", 10)
            .put("filter", JSONObject().put("objectType", if (r.type == "series") "SHOW" else "MOVIE").put("category", "DAILY_POPULARITY_SAME_CONTENT_TYPE").put("packages", JSONArray(packages)))
        val req = Request.Builder().url("https://apis.justwatch.com/graphql")
            .header("Origin", "https://www.justwatch.com").header("Referer", "https://www.justwatch.com/")
            .post(JSONObject().put("query", q).put("variables", vars).toString().toRequestBody("application/json".toMediaType()))
            .build()
        val o = http.newBuilder().readTimeout(15, TimeUnit.SECONDS).build().newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            JSONObject(resp.body?.string().orEmpty())
        }
        val edges = o.optJSONObject("data")?.optJSONObject("streamingCharts")?.optJSONArray("edges") ?: return emptyList()
        return (0 until edges.length()).mapNotNull { i ->
            val e = edges.optJSONObject(i) ?: return@mapNotNull null
            val c = e.optJSONObject("node")?.optJSONObject("content") ?: return@mapNotNull null
            val ids = c.optJSONObject("externalIds")
            Entry(
                i + 1,
                c.optString("title"),
                c.optString("originalReleaseDate").take(4).takeIf { it.length == 4 },
                ids?.optString("imdbId")?.takeIf { it.startsWith("tt") },
                ids?.optString("tmdbId")?.toLongOrNull(),
            )
        }
    }

    /** A chart entry as a card with its IMDb id, or null if it can't be matched for sure. */
    private suspend fun match(e: Entry, type: String): MetaPreview? {
        val tv = type == "series"
        var imdb = e.imdb
        if (imdb == null && e.tmdb != null && tmdb.enabled) {
            imdb = tmdb.imdbId(TmdbItem(e.tmdb, if (tv) "series" else "movie", e.title, null, null, e.year))
        }
        if (imdb == null && tmdb.enabled) {
            tmdb.findTitle(e.title, e.year?.toIntOrNull(), tv)?.takeIf { normal(it.name) == normal(e.title) }?.let { imdb = tmdb.imdbId(it) }
        }
        // Cinemeta: also supplies the description and genres for the card.
        val cm = cinemeta(e.title, e.year, type, imdb)
        val id = imdb ?: cm?.optString("id")?.takeIf { it.startsWith("tt") } ?: return null
        return MetaPreview(
            id, type, cm?.optString("name")?.ifBlank { null } ?: e.title,
            "https://images.metahub.space/poster/medium/$id/img", "poster",
            "https://images.metahub.space/background/medium/$id/img",
            null,
            cm?.optString("description")?.ifBlank { null },
            cm?.optString("releaseInfo")?.ifBlank { null } ?: e.year,
            cm?.optString("imdbRating")?.ifBlank { null },
            cm?.optJSONArray("genres")?.let { g -> (0 until g.length()).map { g.getString(it) } }.orEmpty(),
        )
    }

    /** Cinemeta's entry for a title: by id when known, else by name (and year) with an exact name match. */
    private fun cinemeta(title: String, year: String?, type: String, imdb: String?): JSONObject? = runCatching {
        if (imdb != null) {
            val req = Request.Builder().url("https://v3-cinemeta.strem.io/meta/$type/$imdb.json").build()
            return@runCatching http.newCall(req).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()).optJSONObject("meta") else null }
        }
        val q = java.net.URLEncoder.encode(title, "UTF-8").replace("+", "%20")
        val req = Request.Builder().url("https://v3-cinemeta.strem.io/catalog/$type/top/search=$q.json").build()
        val metas = http.newCall(req).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()).optJSONArray("metas") else null } ?: return@runCatching null
        val all = (0 until metas.length()).mapNotNull { metas.optJSONObject(it) }.filter { normal(it.optString("name")) == normal(title) }
        // Several with the same name: the year decides, or it's left out rather than guessed.
        when {
            all.size == 1 -> all[0]
            year != null -> all.firstOrNull { it.optString("releaseInfo").take(4) == year }
            else -> null
        }
    }.getOrNull()

    private fun normal(s: String) = s.lowercase().replace("&", "and").replace(Regex("[^a-z0-9]"), "")

    private fun encode(list: List<MetaPreview>) = JSONArray(list.map { m ->
        JSONObject().put("id", m.id).put("type", m.type).put("name", m.name).put("description", m.description ?: "")
            .put("year", m.releaseInfo ?: "").put("rating", m.imdbRating ?: "").put("genres", JSONArray(m.genres))
    })

    private fun decode(a: JSONArray?): List<MetaPreview> = (0 until (a?.length() ?: 0)).mapNotNull { i ->
        val o = a!!.optJSONObject(i) ?: return@mapNotNull null
        val id = o.optString("id")
        val g = o.optJSONArray("genres")
        MetaPreview(
            id, o.optString("type"), o.optString("name"),
            "https://images.metahub.space/poster/medium/$id/img", "poster",
            "https://images.metahub.space/background/medium/$id/img",
            null,
            o.optString("description").ifBlank { null }, o.optString("year").ifBlank { null }, o.optString("rating").ifBlank { null },
            (0 until (g?.length() ?: 0)).map { g!!.getString(it) },
        )
    }

    companion object {
        /** Home row ids for Top 10 rows start with this (they're catalogues of a built-in "add-on"). */
        const val ADDON_ID = "axon.top10"
        const val ROW_PREFIX = "catalog:$ADDON_ID:"
        private const val REFRESH = 3 * 3_600_000L
        private const val WEEK = 7 * 86_400_000L

        fun rowKey(r: Row) = "$ROW_PREFIX${r.type}:${r.country}|${r.service}"

        /**
         * The main services' TMDB network ids, with the names TMDB must give each one. The logo is only used
         * when the name fits, so an id that turns out to be wrong shows nothing instead of another service's logo.
         */
        val NETWORKS: Map<String, Pair<Int, List<String>>> = mapOf(
            "netflix" to (213 to listOf("netflix")),
            "amazon-prime" to (1024 to listOf("prime video", "amazon")),
            "disney" to (2739 to listOf("disney")),
            "apple-tv" to (2552 to listOf("apple tv")),
            "paramount" to (4330 to listOf("paramount")),
            "hbo-max" to (3186 to listOf("hbo max", "max")),
            "hulu" to (453 to listOf("hulu")),
            "peacock" to (3353 to listOf("peacock")),
            "crunchyroll" to (1112 to listOf("crunchyroll")),
            "starz" to (318 to listOf("starz")),
        )
    }
}
