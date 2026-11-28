package com.zapp.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** One club's line in a league table. */
data class TableRow(val position: Int, val team: String, val fullName: String, val crest: String?, val played: Int, val won: Int, val draw: Int, val lost: Int, val goalDiff: Int, val points: Int)

/** A league's current table. [mine] holds the positions of the clubs you follow. */
data class LeagueTable(val code: String, val name: String, val emblem: String?, val rows: List<TableRow>, val mine: Set<Int>)

/** A league or cup football-data.org covers on its free plan. */
data class Competition(val code: String, val name: String, val country: String)

/**
 * Football fixtures, live scores and results for whole leagues, from football-data.org (free key).
 * The free plan allows 10 calls a minute, so every league you follow is fetched in one call and the
 * answer is kept for a minute (longer when nothing is live). The key is stored encrypted and is never
 * written to the log.
 */
class FootballData(private val http: OkHttpClient, private val settings: Settings) {
    companion object {
        const val KEY = "footballDataKey"
        val COMPETITIONS = listOf(
            Competition("PL", "Premier League", "England"),
            Competition("ELC", "Championship", "England"),
            Competition("CL", "Champions League", "Europe"),
            Competition("PD", "La Liga", "Spain"),
            Competition("BL1", "Bundesliga", "Germany"),
            Competition("SA", "Serie A", "Italy"),
            Competition("FL1", "Ligue 1", "France"),
            Competition("DED", "Eredivisie", "Netherlands"),
            Competition("PPL", "Primeira Liga", "Portugal"),
            Competition("BSA", "Brasileirão", "Brazil"),
            Competition("EC", "European Championship", "Europe"),
            Competition("WC", "World Cup", "World"),
        )
        private val LIVE = setOf("IN_PLAY", "PAUSED", "LIVE")

        /** Leagues with a single table (cups are left out), and TheSportsDB's names for them. */
        val LEAGUES = mapOf(
            "PL" to "English Premier League",
            "ELC" to "English League Championship",
            "PD" to "Spanish La Liga",
            "BL1" to "German Bundesliga",
            "SA" to "Italian Serie A",
            "FL1" to "French Ligue 1",
            "DED" to "Dutch Eredivisie",
            "PPL" to "Portuguese Primeira Liga",
            "BSA" to "Brazilian Serie A",
        )

        /** Club names compared loosely: "Manchester United" matches "Manchester United FC". */
        fun sameClub(a: String, b: String): Boolean {
            fun n(x: String) = x.lowercase().replace(Regex("\\b(a?fc|cf|sc)\\b"), "").filter { it.isLetter() }
            val x = n(a)
            val y = n(b)
            return x.length >= 3 && y.length >= 3 && (x == y || x.contains(y) || y.contains(x))
        }
        private const val DAY = 86_400_000L
    }

    val hasKey: Boolean get() = settings.secret(KEY).isNotBlank()

    /** Why the last fetch of matches came back empty-handed (null when it worked). Shown on the Sports page. */
    @Volatile var problem: String? = null
        private set

    // ---- leagues this profile follows
    fun followed(): List<String> = settings.sportsLeagues.split(',').map { it.trim() }.filter { c -> COMPETITIONS.any { it.code == c } }

    fun setFollowed(codes: List<String>) {
        settings.sportsLeagues = COMPETITIONS.map { it.code }.filter { it in codes }.joinToString(",")
    }

    private val lock = Mutex()
    private var cacheKey = ""
    private var cacheAt = 0L
    private var cache: List<SportEvent> = emptyList()

    /** Checks a key by asking for one competition. True when football-data.org accepts it. */
    suspend fun check(key: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url("https://api.football-data.org/v4/competitions/PL").header("X-Auth-Token", key).build())
                .execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    /** Matches in the leagues you follow from three days ago to a week ahead, soonest first. */
    suspend fun matches(codes: List<String>, force: Boolean = false): List<SportEvent> = withContext(Dispatchers.IO) {
        val key = settings.secret(KEY)
        if (key.isBlank() || codes.isEmpty()) return@withContext emptyList()
        lock.withLock {
            val now = System.currentTimeMillis()
            val id = codes.sorted().joinToString(",")
            val anyLive = cache.any { it.status in LIVE || it.liveAt(now) }
            val maxAge = if (anyLive) 55_000L else if (force) 60_000L else 10 * 60_000L
            if (id == cacheKey && now - cacheAt < maxAge) return@withLock cache

            val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            val url = "https://api.football-data.org/v4/matches".toHttpUrl().newBuilder()
                .addQueryParameter("competitions", id)
                .addQueryParameter("dateFrom", day.format(now - 3 * DAY))
                .addQueryParameter("dateTo", day.format(now + 6 * DAY)) // the free plan allows ten days per call
                .build()
            var code = 0
            val body = runCatching {
                http.newCall(Request.Builder().url(url).header("X-Auth-Token", key).build()).execute().use { r ->
                    code = r.code
                    if (r.isSuccessful) r.body?.string() else null
                }
            }.getOrNull()
            if (body == null) {
                problem = when (code) {
                    0 -> "Couldn't reach football-data.org. Check the internet connection."
                    400, 401, 403 -> "football-data.org turned the request down (code $code). Check your token on the phone page (Accounts, Football), or that the leagues are in the free plan."
                    429 -> "Too many requests to football-data.org just now. It will try again in a minute."
                    else -> "football-data.org had a problem (code $code). It will try again shortly."
                }
                // Try again soon rather than keeping an empty answer for ten minutes.
                cacheAt = 0
                return@withLock cache.takeIf { id == cacheKey }.orEmpty()
            }

            val list = runCatching {
                val a = JSONObject(body).optJSONArray("matches")
                (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it)?.let(::event) }.sortedBy { it.start }
            }.getOrDefault(emptyList())
            problem = if (list.isEmpty()) "football-data.org has no matches in your leagues from 3 days ago to a week ahead." else null
            cache = list
            cacheKey = id
            cacheAt = now
            list
        }
    }

    private val tables = HashMap<String, Pair<Long, LeagueTable?>>()

    /**
     * Tables for the leagues your teams play in (worked out from TheSportsDB's league name, or by
     * finding the club in a league you follow). Each is kept for half an hour.
     */
    suspend fun tablesFor(teams: List<SportTeam>, followedLeagues: List<String>): List<LeagueTable> = withContext(Dispatchers.IO) {
        val key = settings.secret(KEY)
        if (key.isBlank() || teams.isEmpty()) return@withContext emptyList()
        val byName = teams.mapNotNull { t -> LEAGUES.entries.firstOrNull { it.value.equals(t.league, true) }?.key }
        val codes = (byName + followedLeagues.filter { it in LEAGUES }).distinct()
        codes.mapNotNull { code ->
            val t = table(code, key) ?: return@mapNotNull null
            val mine = t.rows.filter { r -> teams.any { sameClub(it.name, r.fullName) || sameClub(it.name, r.team) } }.map { it.position }.toSet()
            if (mine.isEmpty()) null else t.copy(mine = mine)
        }
    }

    private suspend fun table(code: String, key: String): LeagueTable? = lock.withLock {
        val now = System.currentTimeMillis()
        tables[code]?.let { (at, t) -> if (now - at < 30 * 60_000L) return@withLock t }
        val body = runCatching {
            http.newCall(Request.Builder().url("https://api.football-data.org/v4/competitions/$code/standings").header("X-Auth-Token", key).build())
                .execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        }.getOrNull() ?: return@withLock tables[code]?.second
        val t = runCatching {
            val o = JSONObject(body)
            val comp = o.optJSONObject("competition")
            val st = o.optJSONArray("standings")
            val total = (0 until (st?.length() ?: 0)).mapNotNull { st?.optJSONObject(it) }.firstOrNull { it.optString("type") == "TOTAL" }
                ?: return@runCatching null
            val a = total.optJSONArray("table")
            val rows = (0 until (a?.length() ?: 0)).mapNotNull { a?.optJSONObject(it) }.map { r ->
                val team = r.optJSONObject("team")
                TableRow(
                    position = r.optInt("position"),
                    team = team?.s("shortName") ?: team?.s("name") ?: "?",
                    fullName = team?.s("name") ?: team?.s("shortName") ?: "?",
                    crest = team?.s("crest"),
                    played = r.optInt("playedGames"),
                    won = r.optInt("won"),
                    draw = r.optInt("draw"),
                    lost = r.optInt("lost"),
                    goalDiff = r.optInt("goalDifference"),
                    points = r.optInt("points"),
                )
            }
            LeagueTable(code, comp?.s("name") ?: COMPETITIONS.firstOrNull { it.code == code }?.name ?: code, comp?.s("emblem"), rows, emptySet())
        }.getOrNull()
        tables[code] = now to t
        t
    }

    private fun JSONObject.s(n: String): String? = if (isNull(n)) null else optString(n).takeIf { it.isNotBlank() && it != "null" }

    private fun event(o: JSONObject): SportEvent? {
        val start = o.s("utcDate")?.let { ts ->
            runCatching { SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(ts)?.time }.getOrNull()
        } ?: return null
        val home = o.optJSONObject("homeTeam")
        val away = o.optJSONObject("awayTeam")
        val comp = o.optJSONObject("competition")
        val full = o.optJSONObject("score")?.optJSONObject("fullTime")
        fun name(t: JSONObject?) = t?.s("shortName") ?: t?.s("name")
        val homeName = name(home) ?: "TBC"
        val awayName = name(away) ?: "TBC"
        return SportEvent(
            id = "fd:" + o.optString("id"),
            title = "$homeName v $awayName",
            sport = "Soccer",
            league = comp?.s("name"),
            home = homeName,
            away = awayName,
            homeBadge = home?.s("crest"),
            awayBadge = away?.s("crest"),
            start = start,
            homeScore = full?.s("home"),
            awayScore = full?.s("away"),
            status = o.s("status"),
            thumb = comp?.s("emblem"),
        )
    }
}
