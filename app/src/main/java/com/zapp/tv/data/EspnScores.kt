package com.zapp.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/** A goal in a match: who scored, when, and for which side. */
data class MatchGoal(val home: Boolean, val player: String, val minute: String, val penalty: Boolean, val ownGoal: Boolean, val order: Double)

/**
 * Goalscorers and their minutes for football matches, from ESPN's public scores feed (no key). Only
 * adds goals to matches the app already knows about (from football-data.org or TheSportsDB): each is
 * found on ESPN by competition, day and the two clubs. A match ESPN doesn't have just shows no goals.
 */
class EspnScores(private val http: OkHttpClient) {
    /** ESPN's name for a competition, from the competition's name as the other sources write it. */
    private fun slug(league: String?): String? {
        val l = league?.lowercase() ?: return null
        return when {
            "brazil" in l || "brasileir" in l -> "bra.1"
            "scottish" in l || "scotland" in l -> "sco.1"
            "premier league" in l -> "eng.1"
            "championship" in l && "european" !in l -> "eng.2"
            "league one" in l -> "eng.3"
            "league two" in l -> "eng.4"
            "fa cup" in l -> "eng.fa"
            "league cup" in l || "efl cup" in l || "carabao" in l -> "eng.league_cup"
            "champions league" in l -> "uefa.champions"
            "europa conference" in l || "conference league" in l -> "uefa.europa.conf"
            "europa league" in l -> "uefa.europa"
            "la liga" in l || "primera division" in l || "primera división" in l -> "esp.1"
            "bundesliga" in l -> "ger.1"
            "serie a" in l -> "ita.1"
            "ligue 1" in l -> "fra.1"
            "eredivisie" in l -> "ned.1"
            "primeira liga" in l || "liga portugal" in l -> "por.1"
            "mls" in l || "major league soccer" in l -> "usa.1"
            "world cup" in l -> "fifa.world"
            "european championship" in l || l == "euro" || "uefa euro" in l -> "uefa.euro"
            else -> null
        }
    }

    private class Game(val start: Long, val home: List<String>, val away: List<String>, val goals: List<MatchGoal>, val live: Boolean)

    // Each competition's days, kept a minute while a match is on and ten minutes otherwise.
    private val cache = ConcurrentHashMap<String, Pair<Long, List<Game>>>()

    private val day = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    /** Goals for the matches in [events] that are on now or finished in the last few days, by match id. */
    suspend fun goals(events: List<SportEvent>, now: Long = System.currentTimeMillis()): Map<String, List<MatchGoal>> = withContext(Dispatchers.IO) {
        val wanted = events.filter { e ->
            e.home != null && e.away != null && !e.off && (e.liveAt(now) || (e.finished && now - e.start < 4 * DAY))
        }.mapNotNull { e -> slug(e.league)?.let { it to e } }
        if (wanted.isEmpty()) return@withContext emptyMap()
        // One request per competition and day (ESPN won't take a range of days). Its days run on US
        // time, so a match in the small hours (UK) is on the day before there too.
        val byLeague = wanted.groupBy({ it.first }, { it.second })
        coroutineScope {
            byLeague.map { (slug, list) ->
                async {
                    val days = list.flatMap { e ->
                        listOfNotNull(day.format(e.start), if (hourUtc(e.start) < 8) day.format(e.start - DAY) else null)
                    }.distinct()
                    val games = days.map { d -> async { games(slug, d) } }.awaitAll().filterNotNull().flatten()
                    if (games.isEmpty()) return@async emptyList<Pair<String, List<MatchGoal>>>()
                    list.mapNotNull { e ->
                        val g = games.firstOrNull { g ->
                            kotlin.math.abs(g.start - e.start) < 4 * 3_600_000L &&
                                g.home.any { FootballData.sameClub(it, e.home!!) } && g.away.any { FootballData.sameClub(it, e.away!!) }
                        } ?: return@mapNotNull null
                        e.id to g.goals
                    }
                }
            }.awaitAll().flatten().toMap()
        }
    }

    private val fightDays = ConcurrentHashMap<String, Pair<Long, List<Pair<String, Long>>>>()

    /** UFC cards TheSportsDB has no time for, with ESPN's (when the first fight starts). The others are returned as they are. */
    suspend fun withTimes(fights: List<SportEvent>, now: Long = System.currentTimeMillis()): List<SportEvent> = withContext(Dispatchers.IO) {
        var left = 8
        fights.map { e ->
            if (e.timed || e.league != "UFC" || e.finished || e.start > now + 60 * DAY) return@map e
            val d = day.format(e.start)
            val known = fightDays[d]?.takeIf { now - it.first < 6 * 3_600_000L }?.second
            val cards = known ?: if (left-- > 0) ufcCards(d)?.also { fightDays[d] = now to it } else null
            timeFor(e.title, cards.orEmpty())?.let { e.copy(start = it, timed = true) } ?: e
        }
    }

    private fun ufcCards(date: String): List<Pair<String, Long>>? {
        val url = "https://site.api.espn.com/apis/site/v2/sports/mma/ufc/scoreboard?dates=$date"
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()) else null }
                ?.optJSONArray("events").objects().mapNotNull { ev ->
                    val at = ev.s("date")?.let { runCatching { iso.parse(it)?.time }.getOrNull() } ?: return@mapNotNull null
                    ev.optString("name") to at
                }
        }.getOrNull()
    }

    private fun hourUtc(t: Long): Int = ((t / 3_600_000L) % 24).toInt()

    private fun games(slug: String, date: String): List<Game>? {
        val key = "$slug|$date"
        val now = System.currentTimeMillis()
        cache[key]?.let { (at, g) ->
            // A minute while a match is on; finished days rarely change.
            val ttl = if (g.any { it.live }) 60_000L else 15 * 60_000L
            if (now - at < ttl) return g
        }
        val url = "https://site.api.espn.com/apis/site/v2/sports/soccer/$slug/scoreboard?dates=$date"
        val body = runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        }.getOrNull() ?: return cache[key]?.second
        val games = runCatching { parse(JSONObject(body)) }.getOrNull() ?: return cache[key]?.second
        cache[key] = now to games
        if (cache.size > 120) cache.keys.firstOrNull()?.let { cache.remove(it) }
        return games
    }

    private fun parse(o: JSONObject): List<Game> {
        val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val isoSec = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        return o.optJSONArray("events").objects().mapNotNull { ev ->
            val c = ev.optJSONArray("competitions")?.optJSONObject(0) ?: return@mapNotNull null
            val date = (c.s("date") ?: ev.s("date")) ?: return@mapNotNull null
            val start = runCatching { iso.parse(date)?.time }.getOrNull() ?: runCatching { isoSec.parse(date)?.time }.getOrNull() ?: return@mapNotNull null
            val sides = c.optJSONArray("competitors").objects()
            val home = sides.firstOrNull { it.s("homeAway") == "home" } ?: return@mapNotNull null
            val away = sides.firstOrNull { it.s("homeAway") == "away" } ?: return@mapNotNull null
            fun names(side: JSONObject) = side.optJSONObject("team")?.let { t -> listOfNotNull(t.s("displayName"), t.s("shortDisplayName"), t.s("name"), t.s("location")) }.orEmpty()
            val homeId = home.optJSONObject("team")?.s("id") ?: home.s("id")
            val awayId = away.optJSONObject("team")?.s("id") ?: away.s("id")
            val state = (c.optJSONObject("status") ?: ev.optJSONObject("status"))?.optJSONObject("type")?.s("state")
            val goals = c.optJSONArray("details").objects().mapNotNull { d ->
                val text = d.optJSONObject("type")?.s("text").orEmpty().lowercase()
                val scoring = d.optBoolean("scoringPlay", false) || ("goal" in text && "disallow" !in text && "no goal" !in text)
                if (!scoring || d.optBoolean("shootout", false)) return@mapNotNull null
                val teamId = d.optJSONObject("team")?.s("id")
                val isHome = when (teamId) {
                    null -> return@mapNotNull null
                    homeId -> true
                    awayId -> false
                    else -> return@mapNotNull null
                }
                val athlete = d.optJSONArray("athletesInvolved")?.optJSONObject(0)
                    ?: d.optJSONArray("participants")?.optJSONObject(0)?.optJSONObject("athlete")
                val player = athlete?.let { it.s("shortName") ?: it.s("displayName") ?: it.s("fullName") } ?: return@mapNotNull null
                val clock = d.optJSONObject("clock")
                val shown = clock?.s("displayValue")?.replace("'", "′")?.trim()
                val minute = shown ?: clock?.optDouble("value")?.takeIf { !it.isNaN() }?.let { "${(it / 60).toInt() + 1}′" } ?: return@mapNotNull null
                MatchGoal(
                    home = isHome,
                    player = player,
                    minute = minute,
                    penalty = d.optBoolean("penaltyKick", false) || ("penalty" in text && "own" !in text),
                    ownGoal = d.optBoolean("ownGoal", false) || "own goal" in text,
                    order = clock?.optDouble("value")?.takeIf { !it.isNaN() } ?: 0.0,
                )
            }.sortedBy { it.order }
            Game(start, names(home), names(away), goals, state == "in")
        }
    }

    private fun JSONObject.s(n: String): String? = if (isNull(n)) null else optString(n).takeIf { it.isNotBlank() && it != "null" }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

    companion object {
        private const val DAY = 86_400_000L

        private fun plain(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

        /** The time of the card with both fighters in its name, or of the day's only card when either side doesn't name them. */
        fun timeFor(title: String, cards: List<Pair<String, Long>>): Long? {
            val names = Sports.fighters(title)?.toList()?.mapNotNull { Sports.surname(it) }?.map { plain(it) }.orEmpty()
            if (names.size == 2) cards.firstOrNull { (n, _) -> names.all { it in plain(n) } }?.let { return it.second }
            val only = cards.singleOrNull() ?: return null
            return only.second.takeIf { names.size < 2 || Sports.fighters(only.first) == null }
        }
    }
}
