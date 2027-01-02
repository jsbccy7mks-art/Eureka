package com.zapp.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** Someone in the cast or crew, from TMDB ([role]: who they play, or their job). */
data class TmdbPerson(val id: Long, val name: String, val role: String?, val photo: String?)

/** A TV network ([network]) or a film studio, from TMDB. */
data class TmdbCompany(val id: Long, val name: String, val logo: String?, val network: Boolean)

/** One title on a person's or a studio's page: what they did on it, and what it's sorted by. */
data class TmdbCredit(
    val item: TmdbItem,
    /** "as Bruce Wayne", "Director", "as Bruce Wayne · Director"… */
    val role: String?,
    /** The full date it came out ("2008-07-16"), or "" if TMDB doesn't know. */
    val date: String,
    val popularity: Double,
    val votes: Int,
    /** How well known it is for this person (a one-episode guest part counts for less). */
    val fame: Double = 0.0,
)

/** A person's page: who they are, and everything they've been in or made. */
data class TmdbPersonPage(
    val id: Long,
    val name: String,
    val photo: String?,
    /** "Acting", "Directing", "Writing"… */
    val known: String?,
    val born: String?,
    val died: String?,
    val place: String?,
    val bio: String?,
    val credits: List<TmdbCredit>,
)

/** A film or series with everything that sorting a big list of them needs. */
data class TmdbFull(
    val id: Long,
    val name: String,
    val original: String,
    val year: Int,
    val poster: String?,
    val backdrop: String?,
    val overview: String?,
    val rating: Double,
    val votes: Int,
    val popularity: Double,
    val genreIds: List<Int>,
)

/** One page of a network's or studio's titles, and how many there are in all. */
data class TmdbCompanyPage(val credits: List<TmdbCredit>, val pages: Int, val total: Int)

/** A series that has just started: what it is, the day it began, and how much TMDB's visitors are looking at it now. */
data class NewSeries(val item: TmdbItem, val started: java.time.LocalDate, val popularity: Double)

/** A film or series from TMDB (for "More with …" and "People also watched"). */
data class TmdbItem(
    val id: Long,
    val type: String,
    val name: String,
    val poster: String?,
    val backdrop: String?,
    val year: String?,
    val overview: String? = null,
    val rating: Double? = null,
    val genreIds: List<Int> = emptyList(),
)

/** TMDB's genre names, films and series together (their ids don't clash). */
val TMDB_GENRES: Map<Int, String> = mapOf(
    28 to "Action", 12 to "Adventure", 16 to "Animation", 35 to "Comedy", 80 to "Crime", 99 to "Documentary",
    18 to "Drama", 10751 to "Family", 14 to "Fantasy", 36 to "History", 27 to "Horror", 10402 to "Music",
    9648 to "Mystery", 10749 to "Romance", 878 to "Science Fiction", 10770 to "TV Movie", 53 to "Thriller",
    10752 to "War", 37 to "Western", 10759 to "Action & Adventure", 10762 to "Kids", 10763 to "News",
    10764 to "Reality", 10765 to "Sci-Fi & Fantasy", 10766 to "Soap", 10767 to "Talk", 10768 to "War & Politics",
)

data class TmdbReview(val author: String, val rating: Double?, val text: String)

data class TmdbDetails(
    val tmdbId: Long,
    val type: String,
    val tagline: String?,
    val certification: String?,
    val network: String?,
    val createdBy: List<String>,
    val writers: List<String>,
    val music: List<String>,
    val cast: List<TmdbPerson>,
    val reviews: List<TmdbReview>,
    val recommendations: List<TmdbItem>,
    /** The best official YouTube trailer (highest resolution, official, newest). */
    val trailerKey: String? = null,
    /** The title's trailers, best first (the first is [trailerKey]); the next is tried when one won't play. */
    val trailerKeys: List<String> = emptyList(),
    /** English title logo. */
    val logo: String? = null,
    /** A backdrop without text, in high resolution. */
    val backdrop: String? = null,
    /** The franchise this film belongs to (Harry Potter, Bond…), if any. */
    val collection: TmdbCollectionRef? = null,
    val genres: List<Pair<Int, String>> = emptyList(),
    val directors: List<String> = emptyList(),
    /** Minutes (a film's length, or a typical episode's). */
    val runtime: Int = 0,
    val year: Int = 0,
    /** The original language ("en", "ko"…). */
    val language: String? = null,
    /** TMDB's keywords ("time travel", "heist"…), for taste. */
    val keywords: List<String> = emptyList(),
    val voteAverage: Double = 0.0,
    val voteCount: Int = 0,
    val name: String = "",
    val poster: String? = null,
    /** Behind the camera, with photos: directors or creators first, then writers and the composer. */
    val crew: List<TmdbPerson> = emptyList(),
    /** The series' network, or the film's studio. */
    val company: TmdbCompany? = null,
)

/** Episodes aired so far ([total]) and each season's episode count. */
data class AiredEpisodes(val total: Int, val seasons: Map<Int, Int>)

data class TmdbCollectionRef(val id: Long, val name: String, val poster: String?, val backdrop: String?)

/** One film in a collection. */
data class TmdbCollectionPart(val item: TmdbItem, val overview: String?, val released: String?)

data class TmdbCollection(
    val id: Long,
    val name: String,
    val overview: String?,
    val poster: String?,
    val backdrop: String?,
    val parts: List<TmdbCollectionPart>,
)

/**
 * TMDB, with your own API key (added on the phone page): cast photos, credits, age ratings,
 * reviews, recommendations and other work by the cast. Everything else works without it.
 */
class Tmdb(private val http: OkHttpClient, private val settings: Settings) {
    private val details = ConcurrentHashMap<String, TmdbDetails>()
    /** Titles TMDB doesn't have, and when it said so (it may by tomorrow). (These maps can't hold a null: putting one in fails.) */
    private val without = ConcurrentHashMap<String, Long>()
    private val credits = ConcurrentHashMap<Long, List<TmdbItem>>()
    /** IMDb ids by TMDB title; "" when it hasn't got one. */
    private val imdbIds = ConcurrentHashMap<String, String>()

    val enabled: Boolean get() = settings.secret("tmdbKey").isNotBlank()

    private fun get(path: String, params: Map<String, String> = emptyMap()): JSONObject? {
        val key = settings.secret("tmdbKey").ifBlank { return null }
        val b = "https://api.themoviedb.org/3/$path".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> b.addQueryParameter(k, v) }
        // A long key is a "read access token"; a short one is the classic API key.
        val bearer = key.length > 40
        if (!bearer) b.addQueryParameter("api_key", key)
        val req = Request.Builder().url(b.build()).apply { if (bearer) header("Authorization", "Bearer $key") }.build()
        // A few requests at a time (Home asks for well over a hundred at once), and a short wait and
        // another go when TMDB says "too many" or has a hiccup, instead of giving up on the title.
        for (attempt in 0..2) {
            var waitMs = 0L
            gate.acquire()
            try {
                http.newCall(req).execute().use { r ->
                    if (r.isSuccessful) return JSONObject(r.body?.string().orEmpty())
                    if (r.code != 429 && r.code < 500) return null // a real "no" (not found, bad key)
                    waitMs = (r.header("Retry-After")?.toLongOrNull()?.coerceIn(1, 5) ?: (attempt + 1L)) * 1000L
                }
            } catch (e: Exception) {
                waitMs = (attempt + 1L) * 700L
            } finally {
                gate.release()
            }
            if (attempt < 2) Thread.sleep(waitMs)
        }
        return null
    }

    private val gate = java.util.concurrent.Semaphore(8, true)

    private fun img(path: String?, size: String): String? = path?.takeIf { it.isNotBlank() && it != "null" }?.let { "https://image.tmdb.org/t/p/$size$it" }

    /** A text field, "" when it's missing or null (optString gives "null" for a JSON null). */
    private fun JSONObject.str(name: String): String = if (isNull(name)) "" else optString(name)

    /** Checks a key by asking TMDB for its configuration. */
    suspend fun check(): Boolean = withContext(Dispatchers.IO) { get("configuration") != null }

    /**
     * The best of a title's wide pictures: one with no writing on it, sharp enough for a TV, and the best liked. (A single
     * vote of ten doesn't beat dozens of eights; with no votes, TMDB's own order.)
     */
    internal fun bestBackdrop(all: JSONArray?): String? {
        val plain = all.objects().filter { (it.isNull("iso_639_1") || it.optString("iso_639_1").isBlank()) && it.optString("file_path").isNotBlank() }
        return plain.filter { it.optInt("width") >= 1920 }.ifEmpty { plain }.maxByOrNull {
            val votes = it.optInt("vote_count")
            ((it.optDouble("vote_average").takeIf { v -> !v.isNaN() } ?: 0.0) * votes + 5.0 * 4) / (votes + 4)
        }?.optString("file_path")
    }

    /** For tests: what TMDB would say about a title. */
    internal fun know(imdbId: String, type: String, d: TmdbDetails) {
        details["$type|$imdbId"] = d
    }

    suspend fun details(imdbId: String, type: String): TmdbDetails? = withContext(Dispatchers.IO) {
        val cacheKey = "$type|$imdbId"
        details[cacheKey]?.let { return@withContext it }
        without[cacheKey]?.let { if (System.currentTimeMillis() - it < 6 * 3_600_000L) return@withContext null }
        val imdb = imdbId.substringBefore(':')
        val found = get("find/$imdb", mapOf("external_source" to "imdb_id")) ?: return@withContext null
        val tv = type == "series"
        val id = (if (tv) found.optJSONArray("tv_results") else found.optJSONArray("movie_results"))?.optJSONObject(0)?.optLong("id")
            // New ones often aren't linked to IMDb there yet: Stremio's catalogue knows which TMDB title it is.
            ?: cinemeta("meta/$type/$imdb")?.optJSONObject("meta")?.optLong("moviedb_id")?.takeIf { it > 0 }
            ?: run {
                without[cacheKey] = System.currentTimeMillis()
                return@withContext null
            }
        val kind = if (tv) "tv" else "movie"
        val o = get("$kind/$id", mapOf(
                "append_to_response" to "credits,reviews,recommendations,videos,images,keywords," + if (tv) "content_ratings" else "release_dates",
                "include_image_language" to "en,null",
                "include_video_language" to "en,null",
            )) ?: return@withContext null

        val cast = castOf(o.optJSONObject("credits")?.optJSONArray("cast").objects())
        val crew = o.optJSONObject("credits")?.optJSONArray("crew").objects()
        fun crewJob(vararg jobs: String) = crew.filter { it.optString("job") in jobs }.map { it.optString("name") }.distinct().take(3)
        // Behind the camera, with photos (for the row above the cast): one entry each, jobs joined.
        val makers = LinkedHashMap<Long, TmdbPerson>()
        fun addMaker(p: JSONObject, job: String) {
            val pid = p.optLong("id").takeIf { it > 0 } ?: return
            val name = p.optString("name").takeIf { it.isNotBlank() } ?: return
            val had = makers[pid]
            makers[pid] = if (had == null) TmdbPerson(pid, name, job, img(p.str("profile_path"), "w185"))
            else if (had.role?.split(" · ")?.contains(job) == true) had
            else had.copy(role = listOfNotNull(had.role, job).joinToString(" · "))
        }
        o.optJSONArray("created_by").objects().take(3).forEach { addMaker(it, "Creator") }
        crew.filter { it.optString("job") == "Director" }.take(3).forEach { addMaker(it, "Director") }
        crew.filter { it.optString("job") in setOf("Screenplay", "Writer", "Story") }.distinctBy { it.optLong("id") }.take(3).forEach { addMaker(it, "Writer") }
        crew.filter { it.optString("job") == "Original Music Composer" }.take(1).forEach { addMaker(it, "Composer") }
        // The series' network, or the film's studio (the first one with a logo, if any has one).
        val company = if (tv) {
            o.optJSONArray("networks").objects().firstOrNull()?.let { n ->
                TmdbCompany(n.optLong("id"), n.optString("name"), img(n.optString("logo_path"), "w300"), network = true)
            }
        } else {
            o.optJSONArray("production_companies").objects().let { c -> c.firstOrNull { it.str("logo_path").isNotBlank() } ?: c.firstOrNull() }?.let { n ->
                TmdbCompany(n.optLong("id"), n.optString("name"), img(n.optString("logo_path"), "w300"), network = false)
            }
        }?.takeIf { it.id > 0 && it.name.isNotBlank() }
        val certification = if (tv) {
            o.optJSONObject("content_ratings")?.optJSONArray("results").objects().let { r ->
                (r.firstOrNull { it.optString("iso_3166_1") == "GB" } ?: r.firstOrNull { it.optString("iso_3166_1") == "US" })?.optString("rating")
            }
        } else {
            o.optJSONObject("release_dates")?.optJSONArray("results").objects().let { r ->
                (r.firstOrNull { it.optString("iso_3166_1") == "GB" } ?: r.firstOrNull { it.optString("iso_3166_1") == "US" })
                    ?.optJSONArray("release_dates").objects().map { it.optString("certification") }.firstOrNull { it.isNotBlank() }
            }
        }?.takeIf { it.isNotBlank() }
        val reviews = o.optJSONObject("reviews")?.optJSONArray("results").objects().take(8).map {
            TmdbReview(
                it.optString("author").ifBlank { "Someone" },
                it.optJSONObject("author_details")?.optDouble("rating")?.takeIf { r -> !r.isNaN() },
                it.optString("content").replace(Regex("\\s+"), " ").trim(),
            )
        }.filter { it.text.isNotBlank() }
        val recs = o.optJSONObject("recommendations")?.optJSONArray("results").objects().take(20).map { item(it, kind) }
        // Trailers: official YouTube trailers first, then the sharpest (TMDB records 2160 for 4K), then newest.
        val trailers = o.optJSONObject("videos")?.optJSONArray("results").objects()
            .filter { it.optString("site") == "YouTube" && it.optString("key").isNotBlank() && it.optString("type") in setOf("Trailer", "Teaser") }
            .sortedWith(
                compareByDescending<JSONObject> { it.optString("type") == "Trailer" }
                    .thenByDescending { it.optBoolean("official") }
                    .thenByDescending { it.optInt("size") }
                    .thenByDescending { it.optString("published_at") },
            ).map { it.optString("key") }.distinct().take(5)
        val trailer = trailers.firstOrNull()
        TrailerCandidates.register(trailers)
        val images = o.optJSONObject("images")
        val logo = images?.optJSONArray("logos").objects()
            .filter { it.optString("iso_639_1") == "en" }
            .maxByOrNull { it.optDouble("vote_average") }?.optString("file_path")
        val backdrop = bestBackdrop(images?.optJSONArray("backdrops")) ?: o.optString("backdrop_path").takeIf { it.isNotBlank() }
        val d = TmdbDetails(
            tmdbId = id,
            type = kind,
            tagline = o.optString("tagline").takeIf { it.isNotBlank() },
            certification = certification,
            network = o.optJSONArray("networks").objects().firstOrNull()?.optString("name")
                ?: o.optJSONArray("production_companies").objects().firstOrNull()?.optString("name"),
            createdBy = o.optJSONArray("created_by").objects().map { it.optString("name") }.filter { it.isNotBlank() },
            writers = crewJob("Screenplay", "Writer", "Story"),
            music = crewJob("Original Music Composer", "Music"),
            cast = cast,
            reviews = reviews,
            recommendations = recs,
            trailerKey = trailer,
            trailerKeys = trailers,
            genres = o.optJSONArray("genres").objects().map { it.optInt("id") to it.optString("name") },
            directors = crewJob("Director"),
            collection = o.optJSONObject("belongs_to_collection")?.let { c ->
                TmdbCollectionRef(
                    c.optLong("id"),
                    c.optString("name").removeSuffix(" Collection").removeSuffix(" collection"),
                    img(c.optString("poster_path"), "w342"),
                    img(c.optString("backdrop_path"), "w1280"),
                )
            },
            logo = img(logo, "w500"),
            backdrop = img(backdrop, "w1280"),
            runtime = if (tv) o.optJSONArray("episode_run_time")?.optInt(0) ?: 0 else o.optInt("runtime"),
            year = (if (tv) o.optString("first_air_date") else o.optString("release_date")).take(4).toIntOrNull() ?: 0,
            language = o.optString("original_language").takeIf { it.isNotBlank() },
            keywords = o.optJSONObject("keywords")?.let { k -> (k.optJSONArray("keywords") ?: k.optJSONArray("results")).objects().map { it.optString("name") } }.orEmpty().filter { it.isNotBlank() }.take(15),
            voteAverage = o.optDouble("vote_average").takeIf { !it.isNaN() } ?: 0.0,
            voteCount = o.optInt("vote_count"),
            name = o.optString("title").ifBlank { o.optString("name") },
            poster = img(o.optString("poster_path"), "w342"),
            crew = makers.values.take(7),
            company = company,
        )
        details[cacheKey] = d
        d
    }

    private fun item(it: JSONObject, fallbackKind: String): TmdbItem {
        val kind = it.optString("media_type").ifBlank { fallbackKind }
        val date = it.optString("release_date").ifBlank { it.optString("first_air_date") }
        val g = it.optJSONArray("genre_ids")
        return TmdbItem(
            id = it.optLong("id"),
            type = if (kind == "tv") "series" else "movie",
            name = it.optString("title").ifBlank { it.optString("name") },
            poster = img(it.optString("poster_path"), "w342"),
            backdrop = img(it.optString("backdrop_path"), "w780"),
            year = date.take(4).takeIf { y -> y.length == 4 },
            overview = it.optString("overview").takeIf { o -> o.isNotBlank() },
            rating = it.optDouble("vote_average").takeIf { r -> !r.isNaN() && r > 0 },
            genreIds = if (g == null) emptyList() else (0 until g.length()).map { i -> g.optInt(i) },
        )
    }

    /** Popular films right now (for "Rate a few"). */
    suspend fun popular(): List<TmdbItem> = withContext(Dispatchers.IO) {
        get("trending/movie/week")?.optJSONArray("results").objects().filter { it.optString("poster_path").isNotBlank() }.map { item(it, "movie") }
    }

    /**
     * Titles from any TMDB list (trending, now playing, discover…): [kind] "movie" or "tv" (lists
     * that mix them say which each one is).
     */
    suspend fun titles(path: String, params: Map<String, String>, kind: String, page: Int = 1): List<TmdbItem> = withContext(Dispatchers.IO) {
        get(path, params + ("page" to page.toString()))?.optJSONArray("results").objects()
            .filter { it.optString("poster_path").isNotBlank() }
            .map { item(it, kind) }
    }

    /**
     * Series that began from [from] to [to]: those in English, and those in any language that are on [services] in the UK.
     * What everyone is looking at today comes first (a series that came out yesterday is there at once, but takes a few
     * days to climb TMDB's popularity), then the most popular. Null when TMDB didn't answer (so whoever asked can keep
     * what it had).
     */
    suspend fun newSeries(from: java.time.LocalDate, to: java.time.LocalDate, services: String, page: Int = 1): List<NewSeries>? = withContext(Dispatchers.IO) {
        val p = mapOf(
            "first_air_date.gte" to from.toString(), "first_air_date.lte" to to.toString(), "sort_by" to "popularity.desc",
            // Not the news, or chat shows.
            "without_genres" to "10763|10767", "page" to page.toString(),
        )
        val answers = listOf(
            mapOf("with_original_language" to "en"),
            mapOf("with_watch_providers" to services, "watch_region" to "GB", "with_watch_monetization_types" to "flatrate|free|ads"),
        ).mapNotNull { get("discover/tv", p + it)?.optJSONArray("results") }
        val hot = if (page > 1) emptyList() else listOf("day", "week").flatMap { t -> (1..2).flatMap { n -> get("trending/tv/$t", mapOf("page" to n.toString()))?.optJSONArray("results").objects() } }
        if (answers.isEmpty() && hot.isEmpty()) return@withContext null
        fun series(o: JSONObject): NewSeries? {
            val day = runCatching { java.time.LocalDate.parse(o.str("first_air_date")) }.getOrNull()?.takeIf { it in from..to } ?: return null
            val s = item(o, "tv")
            return if (s.poster == null || s.genreIds.any { it == 10763 || it == 10767 }) null else NewSeries(s, day, o.optDouble("popularity").takeIf { !it.isNaN() } ?: 0.0)
        }
        val popular = answers.flatMap { it.objects() }.mapNotNull { series(it) }.sortedByDescending { it.popularity }
        val known = popular.mapTo(HashSet()) { it.item.id }
        (hot.filter { it.str("original_language") == "en" || it.optLong("id") in known }.mapNotNull { series(it) } + popular).distinctBy { it.item.id }
    }

    // ---- for the provider's films and series ([VodLibrary]): whole pages at a time, with all that sorting them needs

    private fun full(o: JSONObject): TmdbFull {
        val g = o.optJSONArray("genre_ids")
        val named = o.optJSONArray("genres")
        return TmdbFull(
            id = o.optLong("id"),
            name = o.str("title").ifBlank { o.str("name") },
            original = o.str("original_title").ifBlank { o.str("original_name") },
            year = o.str("release_date").ifBlank { o.str("first_air_date") }.take(4).toIntOrNull() ?: 0,
            poster = img(o.str("poster_path"), "w342"),
            backdrop = img(o.str("backdrop_path"), "w780"),
            overview = o.str("overview").takeIf { it.isNotBlank() },
            rating = o.optDouble("vote_average").takeIf { !it.isNaN() } ?: 0.0,
            votes = o.optInt("vote_count"),
            popularity = o.optDouble("popularity").takeIf { !it.isNaN() } ?: 0.0,
            genreIds = if (g != null) (0 until g.length()).map { g.optInt(it) } else named.objects().map { it.optInt("id") },
        )
    }

    /** One page of a list, and how many pages it has; null when TMDB didn't answer. */
    suspend fun fullPage(path: String, params: Map<String, String>, page: Int): Pair<List<TmdbFull>, Int>? = withContext(Quiet.io) {
        val o = get(path, params + ("page" to page.toString())) ?: return@withContext null
        o.optJSONArray("results").objects().map { full(it) } to o.optInt("total_pages")
    }

    suspend fun fullTitle(id: Long, tv: Boolean): TmdbFull? = withContext(Quiet.io) { get("${if (tv) "tv" else "movie"}/$id")?.let { full(it) } }

    /** Well rated but less famous titles in these genres ("Hidden gems for you"). */
    suspend fun gems(genreIds: List<Int>, tv: Boolean = false): List<TmdbItem> = withContext(Dispatchers.IO) {
        if (genreIds.isEmpty()) return@withContext emptyList()
        val kind = if (tv) "tv" else "movie"
        get(
            "discover/$kind",
            mapOf(
                "with_genres" to genreIds.take(2).joinToString("|"),
                "vote_average.gte" to "7.2",
                "vote_count.gte" to "250",
                "vote_count.lte" to "4000",
                "sort_by" to "vote_average.desc",
            ),
        )?.optJSONArray("results").objects().filter { it.optString("poster_path").isNotBlank() }.map { item(it, kind) }
    }

    /** What TMDB has for a season's episodes, by episode number: ratings (out of 10) and pictures. */
    data class SeasonInfo(val ratings: Map<Int, Double> = emptyMap(), val stills: Map<Int, String> = emptyMap())

    // Kept six hours: a new episode's picture and rating often arrive after it's out.
    private val seasonCache = ConcurrentHashMap<String, Pair<Long, SeasonInfo>>()

    suspend fun season(tvId: Long, season: Int): SeasonInfo = withContext(Dispatchers.IO) {
        val k = "$tvId|$season"
        val had = seasonCache[k]
        if (had != null && System.currentTimeMillis() - had.first < 6 * 3_600_000L) return@withContext had.second
        val o = get("tv/$tvId/season/$season") ?: return@withContext had?.second ?: SeasonInfo()
        val eps = o.optJSONArray("episodes").objects()
        val info = SeasonInfo(
            ratings = eps.filter { it.optInt("vote_count") >= 3 && it.optDouble("vote_average") > 0 }
                .associate { it.optInt("episode_number") to it.optDouble("vote_average") },
            stills = eps.mapNotNull { e -> img(e.str("still_path"), "w780")?.let { e.optInt("episode_number") to it } }.toMap(),
        )
        seasonCache[k] = System.currentTimeMillis() to info
        info
    }

    /** The film or series with this name (and year, if known), or null: for checking that a suggested title is real. */
    suspend fun findTitle(name: String, year: Int?, tv: Boolean): TmdbItem? = withContext(Dispatchers.IO) {
        if (name.isBlank()) return@withContext null
        val kind = if (tv) "tv" else "movie"
        val params = HashMap<String, String>().apply {
            put("query", name)
            if (year != null && year > 1900) put(if (tv) "first_air_date_year" else "primary_release_year", year.toString())
        }
        fun pick(o: JSONObject?) = o?.optJSONArray("results").objects()
            .filter { it.optString("poster_path").isNotBlank() }
            .maxByOrNull { r ->
                val t = (r.optString("title").ifBlank { r.optString("name") }).lowercase()
                (if (t == name.lowercase()) 1000.0 else 0.0) + r.optDouble("popularity").let { if (it.isNaN()) 0.0 else it }
            }?.let { item(it, kind) }
        pick(get("search/$kind", params)) ?: if (year != null) pick(get("search/$kind", mapOf("query" to name))) else null
    }

    /** People whose name matches (actors and directors), most popular first. */
    suspend fun searchPeople(query: String): List<TmdbPerson> = withContext(Dispatchers.IO) {
        if (query.length < 3) return@withContext emptyList()
        val o = get("search/person", mapOf("query" to query)) ?: return@withContext emptyList()
        o.optJSONArray("results").objects()
            .filter { it.optString("profile_path").isNotBlank() && it.optDouble("popularity") > 1.0 }
            .sortedByDescending { it.optDouble("popularity") }
            .take(8)
            .map { TmdbPerson(it.optLong("id"), it.optString("name"), it.optString("known_for_department").takeIf { d -> d.isNotBlank() }, img(it.optString("profile_path"), "w185")) }
    }

    /** Films and series someone was in, most popular first. */
    suspend fun personWork(personId: Long, exceptTmdbId: Long): List<TmdbItem> = withContext(Dispatchers.IO) {
        credits[personId]?.let { return@withContext it }
        val o = get("person/$personId/combined_credits") ?: return@withContext emptyList()
        val list = o.optJSONArray("cast").objects()
            .filter { (it.optString("media_type") == "movie" || it.optString("media_type") == "tv") && it.optLong("id") != exceptTmdbId && it.optString("poster_path").isNotBlank() }
            .sortedByDescending { it.optDouble("popularity") }
            .distinctBy { it.optLong("id") }
            .take(15)
            .map { item(it, "movie") }
        credits[personId] = list
        list
    }

    private val people = ConcurrentHashMap<Long, TmdbPersonPage>()

    /**
     * Everything someone has been in or made (films and series), for their page. Chat shows, news
     * and award shows they appear on as themselves are left out; a title they both acted in and
     * directed is one entry with both jobs.
     */
    suspend fun person(personId: Long): TmdbPersonPage? = withContext(Dispatchers.IO) {
        people[personId]?.let { return@withContext it }
        val o = get("person/$personId", mapOf("append_to_response" to "combined_credits")) ?: return@withContext null
        val cc = o.optJSONObject("combined_credits")
        val page = personPage(o, cc?.optJSONArray("cast").objects(), cc?.optJSONArray("crew").objects())
        people[personId] = page
        page
    }

    private fun personPage(o: JSONObject, cast: List<JSONObject>, crew: List<JSONObject>): TmdbPersonPage {
        val selfShows = setOf(10763, 10764, 10767) // news, reality, talk
        val selfPart = Regex("(?i)\\b(self|himself|herself|themselves|themself)\\b")
        class Acc(val o: JSONObject, val roles: LinkedHashSet<String>, var fame: Double)
        val byTitle = LinkedHashMap<String, Acc>()
        fun fameOf(it: JSONObject): Double = it.optInt("vote_count") + (it.optDouble("popularity").takeIf { p -> !p.isNaN() } ?: 0.0) * 10
        fun add(it: JSONObject, role: String?, weight: Double) {
            val kind = it.optString("media_type")
            if (kind != "movie" && kind != "tv") return
            if (it.str("poster_path").isBlank()) return
            val key = kind + it.optLong("id")
            val acc = byTitle.getOrPut(key) { Acc(it, LinkedHashSet(), 0.0) }
            role?.let { r -> acc.roles.add(r) }
            acc.fame = maxOf(acc.fame, fameOf(it) * weight)
        }
        cast.forEach {
            val character = it.str("character").trim()
            val g = it.optJSONArray("genre_ids")
            val genres = if (g == null) emptyList() else (0 until g.length()).map { i -> g.optInt(i) }
            if (it.optString("media_type") == "tv" && genres.any { id -> id in selfShows }) return@forEach
            if (selfPart.containsMatchIn(character)) return@forEach
            // A guest part in an episode or two of a long series counts for less than a lead role.
            val weight = if (it.optString("media_type") == "tv" && it.optInt("episode_count") in 1..2) 0.25 else 1.0
            add(it, character.takeIf { c -> c.isNotBlank() }?.let { c -> "as $c" }, weight)
        }
        val jobs = mapOf(
            "Director" to "Director", "Creator" to "Creator", "Screenplay" to "Writer", "Writer" to "Writer",
            "Story" to "Writer", "Novel" to "Book", "Original Music Composer" to "Composer", "Music" to "Composer",
        )
        crew.forEach { c ->
            val job = jobs[c.optString("job")] ?: return@forEach
            val weight = if (c.optString("media_type") == "tv" && job == "Director" && c.optInt("episode_count") in 1..2) 0.4 else 1.0
            add(c, job, weight)
        }
        val credits = byTitle.values.map { a ->
            val kind = a.o.optString("media_type")
            TmdbCredit(
                item = item(a.o, kind),
                role = a.roles.joinToString(" · ").takeIf { it.isNotBlank() },
                date = a.o.str("release_date").ifBlank { a.o.str("first_air_date") },
                popularity = a.o.optDouble("popularity").takeIf { !it.isNaN() } ?: 0.0,
                votes = a.o.optInt("vote_count"),
                fame = a.fame,
            )
        }.sortedByDescending { it.fame }
        fun date(field: String) = o.str(field).takeIf { it.length >= 4 }
        return TmdbPersonPage(
            id = o.optLong("id"),
            name = o.optString("name"),
            photo = img(o.str("profile_path"), "h632"),
            known = o.str("known_for_department").takeIf { it.isNotBlank() },
            born = date("birthday"),
            died = date("deathday"),
            place = o.str("place_of_birth").takeIf { it.isNotBlank() },
            bio = o.str("biography").replace(Regex("\\s+"), " ").trim().takeIf { it.isNotBlank() },
            credits = credits,
        )
    }

    /** For tests: a person's page from TMDB's own answer. */
    internal fun personPageFrom(json: String): TmdbPersonPage {
        val o = JSONObject(json)
        val cc = o.optJSONObject("combined_credits")
        return personPage(o, cc?.optJSONArray("cast").objects(), cc?.optJSONArray("crew").objects())
    }

    /**
     * A network's series or a studio's films ([tv]) or series, one page of 20 at a time, in the
     * order chosen: "popular", "newest", "oldest", "rated" or "az".
     */
    suspend fun companyTitles(company: TmdbCompany, tv: Boolean, sort: String, page: Int): TmdbCompanyPage? = withContext(Dispatchers.IO) {
        val kind = if (tv) "tv" else "movie"
        val dateField = if (tv) "first_air_date" else "primary_release_date"
        val today = java.time.LocalDate.now().toString()
        val params = HashMap<String, String>()
        params[if (company.network) "with_networks" else "with_companies"] = company.id.toString()
        when (sort) {
            "newest" -> { params["sort_by"] = "$dateField.desc"; params["$dateField.lte"] = today }
            "oldest" -> { params["sort_by"] = "$dateField.asc"; params["$dateField.gte"] = "1900-01-01" }
            "rated" -> { params["sort_by"] = "vote_average.desc"; params["vote_count.gte"] = if (tv) "50" else "100" }
            "az" -> { params["sort_by"] = if (tv) "name.asc" else "title.asc"; params["vote_count.gte"] = "5" }
            else -> params["sort_by"] = "popularity.desc"
        }
        params["page"] = page.toString()
        val o = get("discover/$kind", params) ?: return@withContext null
        val list = o.optJSONArray("results").objects()
            .filter { it.str("poster_path").isNotBlank() }
            .map {
                TmdbCredit(
                    item = item(it, kind),
                    role = null,
                    date = it.str("release_date").ifBlank { it.str("first_air_date") },
                    popularity = it.optDouble("popularity").takeIf { p -> !p.isNaN() } ?: 0.0,
                    votes = it.optInt("vote_count"),
                )
            }
        TmdbCompanyPage(list, o.optInt("total_pages").coerceAtMost(500), o.optInt("total_results"))
    }

    private val collections = ConcurrentHashMap<Long, TmdbCollection>()

    /** A franchise's films, in release order. */
    suspend fun collection(id: Long): TmdbCollection? = withContext(Dispatchers.IO) {
        collections[id]?.let { return@withContext it }
        val o = get("collection/$id") ?: return@withContext null
        val parts = o.optJSONArray("parts").objects()
            .filter { it.optString("release_date").isNotBlank() }
            .sortedBy { it.optString("release_date") }
            .map { p ->
                TmdbCollectionPart(
                    item(p, "movie").copy(poster = img(p.optString("poster_path"), "w500"), backdrop = img(p.optString("backdrop_path"), "w1280")),
                    p.optString("overview").takeIf { it.isNotBlank() },
                    p.optString("release_date").takeIf { it.isNotBlank() },
                )
            }
        val c = TmdbCollection(
            id = id,
            name = o.optString("name").removeSuffix(" Collection").removeSuffix(" collection"),
            overview = o.optString("overview").takeIf { it.isNotBlank() },
            poster = img(o.optString("poster_path"), "w500"),
            backdrop = img(o.optString("backdrop_path"), "original"),
            parts = parts,
        )
        collections[id] = c
        c
    }


    // ------------------------------------------------------------ the collections catalogue

    /** Well-known films (TMDB ids, with their genre ids), by [sort], [pages] pages of 20. */
    suspend fun discoverFilms(params: Map<String, String>, pages: Int): List<Pair<Long, List<Int>>> = withContext(Dispatchers.IO) {
        (1..pages).flatMap { p ->
            get("discover/movie", params + ("page" to p.toString()))?.optJSONArray("results").objects().map { o ->
                val g = o.optJSONArray("genre_ids")
                o.optLong("id") to (if (g == null) emptyList() else (0 until g.length()).map { g.optInt(it) })
            }
        }.distinctBy { it.first }
    }

    /** The franchise a film (by TMDB id) belongs to, if any. */
    suspend fun filmCollection(tmdbId: Long): TmdbCollectionRef? = withContext(Dispatchers.IO) {
        val c = get("movie/$tmdbId")?.optJSONObject("belongs_to_collection") ?: return@withContext null
        TmdbCollectionRef(
            c.optLong("id"),
            c.optString("name").removeSuffix(" Collection").removeSuffix(" collection"),
            img(c.optString("poster_path"), "w500"),
            img(c.optString("backdrop_path"), "w780"),
        )
    }

    /**
     * A collection made from a search of TMDB (a studio, a decade, a theme) rather than a franchise:
     * its best-known films, shown in release order.
     */
    suspend fun discoverCollection(id: Long, name: String, overview: String?, params: Map<String, String>, tv: Boolean = false, byDate: Boolean = true): TmdbCollection? = withContext(Dispatchers.IO) {
        collections[id]?.let { return@withContext it }
        val dateField = if (tv) "first_air_date" else "release_date"
        val found = (1..2).flatMap { p -> get(if (tv) "discover/tv" else "discover/movie", params + ("page" to p.toString()))?.optJSONArray("results").objects() }
            .filter { it.optString("poster_path").isNotBlank() && it.optString(dateField).isNotBlank() }
            .distinctBy { it.optLong("id") }
            .take(30)
        if (found.isEmpty()) return@withContext null
        // Franchise-like collections run in date order; services and seasons keep TMDB's order (most popular first).
        val ordered = if (byDate) found.sortedBy { it.optString(dateField) } else found
        val parts = ordered.map { p ->
            TmdbCollectionPart(
                item(p, if (tv) "tv" else "movie").copy(poster = img(p.optString("poster_path"), "w500"), backdrop = img(p.optString("backdrop_path"), "w1280")),
                p.optString("overview").takeIf { it.isNotBlank() },
                p.optString(dateField).takeIf { it.isNotBlank() },
            )
        }
        val top = found.first()
        val c = TmdbCollection(
            id = id,
            name = name,
            overview = overview,
            poster = img(top.optString("poster_path"), "w500"),
            backdrop = img(top.optString("backdrop_path"), "original"),
            parts = parts,
        )
        collections[id] = c
        c
    }

    /**
     * How many episodes of a series have aired (specials left out), and how many each season has,
     * so a series can count as finished once you've seen them all. Null if TMDB doesn't know it.
     */
    suspend fun airedEpisodes(imdbId: String): AiredEpisodes? = withContext(Dispatchers.IO) {
        val found = get("find/${imdbId.substringBefore(':')}", mapOf("external_source" to "imdb_id")) ?: return@withContext null
        val id = found.optJSONArray("tv_results")?.optJSONObject(0)?.optLong("id") ?: return@withContext null
        val o = get("tv/$id") ?: return@withContext null
        val seasons = o.optJSONArray("seasons").objects()
            .filter { it.optInt("season_number") > 0 }
            .associate { it.optInt("season_number") to it.optInt("episode_count") }
        val last = o.optJSONObject("last_episode_to_air") ?: return@withContext AiredEpisodes(0, seasons)
        val ls = last.optInt("season_number")
        val le = last.optInt("episode_number")
        val total = seasons.filterKeys { it in 1 until ls }.values.sum() + if (ls > 0) le else 0
        AiredEpisodes(total, seasons)
    }

    /** Titles from a TMDB search, with their genre ids. */
    suspend fun discoverItems(params: Map<String, String>, pages: Int, tv: Boolean = false): List<Pair<TmdbItem, List<Int>>> = withContext(Dispatchers.IO) {
        (1..pages).flatMap { p ->
            get(if (tv) "discover/tv" else "discover/movie", params + ("page" to p.toString()))?.optJSONArray("results").objects()
                .filter { it.optString("poster_path").isNotBlank() }
                .map { o ->
                    val g = o.optJSONArray("genre_ids")
                    item(o, if (tv) "tv" else "movie") to (if (g == null) emptyList() else (0 until g.length()).map { g.optInt(it) })
                }
        }.distinctBy { it.first.id }
    }

    private val keywordIds = ConcurrentHashMap<String, Long>()

    /** TMDB's id for a keyword ("christmas"), so seasonal collections can ask for it. */
    suspend fun keywordId(word: String): Long? = withContext(Dispatchers.IO) {
        keywordIds[word]?.let { return@withContext it.takeIf { id -> id > 0 } }
        // A failed request isn't remembered, so the next try asks again.
        val res = get("search/keyword", mapOf("query" to word)) ?: return@withContext null
        val r = res.optJSONArray("results").objects()
        val id = (r.firstOrNull { it.optString("name").equals(word, true) } ?: r.firstOrNull())?.optLong("id") ?: 0L
        keywordIds[word] = id
        id.takeIf { it > 0 }
    }

    private var providerLogos: Map<Int, String>? = null

    /** Streaming services' logos (by TMDB provider id), as offered in the UK. */
    suspend fun providerLogos(): Map<Int, String> = withContext(Dispatchers.IO) {
        providerLogos?.let { return@withContext it }
        val out = HashMap<Int, String>()
        listOf("movie", "tv").forEach { kind ->
            get("watch/providers/$kind", mapOf("watch_region" to "GB"))?.optJSONArray("results").objects().forEach { p ->
                img(p.optString("logo_path"), "w300")?.let { out.putIfAbsent(p.optInt("provider_id"), it) }
            }
        }
        if (out.isNotEmpty()) providerLogos = out
        out
    }

    private val networkLogos = ConcurrentHashMap<Int, String>()

    /**
     * A network's wide logo (TMDB network id), but only when TMDB names it as one of [names]; null otherwise.
     * A failed request is asked again next time; a real answer (a logo, or none) is remembered.
     */
    suspend fun networkLogo(id: Int, names: List<String>): String? = withContext(Dispatchers.IO) {
        networkLogos[id]?.let { return@withContext it.ifBlank { null } }
        val j = get("network/$id") ?: return@withContext null
        val name = j.str("name").trim().lowercase()
        val url = if (names.any { name.startsWith(it) }) img(j.str("logo_path"), "w300") else null
        networkLogos[id] = url.orEmpty()
        url
    }

    /** Whether [imdbId] got an answer about this one (even if it was "none"), rather than no answer at all. */
    fun imdbAnswered(item: TmdbItem): Boolean = imdbIds.containsKey("${item.type}|${item.id}")

    /** Stremio's own catalogue (no key needed), or null when it doesn't answer. */
    private fun cinemeta(path: String): JSONObject? = runCatching {
        http.newCall(Request.Builder().url("https://v3-cinemeta.strem.io/$path.json").build()).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()) else null }
    }.getOrNull()

    private fun plain(s: String) = s.lowercase().replace("&", "and").replace(Regex("[^\\p{L}\\p{N}]"), "")

    /** The IMDb id Stremio's catalogue has for a TMDB title: "" when it has none, null when it didn't answer. */
    private fun fromCinemeta(item: TmdbItem): String? {
        val name = plain(item.name).ifEmpty { return "" }
        val q = java.net.URLEncoder.encode(item.name, "UTF-8").replace("+", "%20")
        val found = cinemeta("catalog/${item.type}/top/search=$q")?.optJSONArray("metas") ?: return null
        for (m in found.objects().filter { plain(it.str("name")) == name && it.str("releaseInfo").take(4) == item.year }.take(3)) {
            val id = m.str("id").takeIf { it.startsWith("tt") } ?: continue
            // It says which TMDB title each one is. (If it doesn't, the same name and year will do.)
            val theirs = cinemeta("meta/${item.type}/$id")?.optJSONObject("meta")?.optLong("moviedb_id") ?: 0L
            if (theirs == 0L || theirs == item.id) return id
        }
        return ""
    }

    /** The IMDb id for a TMDB title, so it can open in Axon. */
    suspend fun imdbId(item: TmdbItem): String? = withContext(Dispatchers.IO) {
        val key = "${item.type}|${item.id}"
        imdbIds[key]?.let { return@withContext it.ifEmpty { null } }
        // Only a real answer is remembered: a failed request is asked again next time.
        val o = get("${if (item.type == "series") "tv" else "movie"}/${item.id}/external_ids") ?: return@withContext null
        var id = o.str("imdb_id").takeIf { it.startsWith("tt") }.orEmpty()
        // A new title can be out before anyone has linked it to IMDb there.
        val recent = (item.year?.toIntOrNull() ?: 0) >= java.time.LocalDate.now().year - 1
        if (id.isEmpty() && recent) id = fromCinemeta(item) ?: return@withContext null
        imdbIds[key] = id
        id.ifEmpty { null }
    }

    /** The first of the cast: one entry each, so someone who plays two parts isn't there twice but has both named. */
    internal fun castOf(cast: List<JSONObject>): List<TmdbPerson> = cast
        .groupBy { it.optLong("id").takeIf { id -> id > 0 } ?: it.optString("name") }.values.take(16)
        .map { parts ->
            val p = parts.first()
            val roles = parts.map { it.optString("character").trim() }.filter { it.isNotBlank() }.distinct()
            TmdbPerson(p.optLong("id"), p.optString("name"), roles.joinToString(" · ").ifBlank { null }, img(p.optString("profile_path"), "w185"))
        }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
}
