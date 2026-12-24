package com.zapp.tv.data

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
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** A team you follow. */
data class SportTeam(val id: String, val name: String, val sport: String, val league: String?, val badge: String?)

/** A match or race. [start] in ms; scores when it's been played. */
data class SportEvent(
    val id: String,
    val title: String,
    val sport: String,
    val league: String?,
    val home: String?,
    val away: String?,
    val homeBadge: String?,
    val awayBadge: String?,
    val start: Long,
    val homeScore: String?,
    val awayScore: String?,
    val status: String?,
    val thumb: String?,
    /** How a fight ended, in words ("Benavidez stopped Cieślak in the third round"). Fights only. */
    val result: String? = null,
    /** False when only the day is known: [start] is then a guess at the usual time, never shown. */
    val timed: Boolean = true,
) {
    /** A UFC or boxing event (TheSportsDB files both under Fighting). [home] and [away] are the two fighters. */
    val fight: Boolean get() = sport == "Fighting"

    val finished: Boolean get() = if (fight) fightOver(System.currentTimeMillis()) else status == "FINISHED" || status == "AWARDED" ||
        (homeScore != null && awayScore != null && status !in INPLAY && System.currentTimeMillis() > start + 2 * 3_600_000L)

    /** A fight night is over once it has a result (or is marked FT), or eight hours after it was due to start. */
    private fun fightOver(now: Long): Boolean =
        status.equals("FT", true) || status.equals("FINISHED", true) || !result.isNullOrBlank() || now > start + if (timed) FIGHT_NIGHT else 14 * 3_600_000L

    /** Off: postponed, cancelled or suspended. */
    val off: Boolean get() = status?.uppercase().let { it == "POSTPONED" || it == "CANCELLED" || it == "SUSPENDED" }

    /** Still to come (or today, when the time isn't known). */
    fun ahead(now: Long): Boolean = !finished && !liveAt(now) && (start > now || (!timed && now < start + 14 * 3_600_000L))

    fun liveAt(now: Long): Boolean {
        if (!timed && status !in INPLAY) return false
        // Fight nights run for hours (prelims, then the main card), so one counts as on until it has a result.
        if (fight) return !finished && !off && now >= start - 10 * 60_000L && now <= start + FIGHT_NIGHT
        if (status in INPLAY) return true
        if (finished || off) return false
        return now >= start - 10 * 60_000L && now <= start + 2 * 3_600_000L + 30 * 60_000L && !(status?.contains("FT", true) == true || status?.contains("Finished", true) == true)
    }

    private companion object {
        val INPLAY = setOf("IN_PLAY", "PAUSED", "LIVE")
        /** How long a fight night can run, prelims to main event. */
        const val FIGHT_NIGHT = 8 * 3_600_000L
    }
}

/** A fight sport you can follow, and its league on TheSportsDB. */
data class FightSport(val id: String, val name: String, val leagueId: String)

/**
 * Sports fixtures from TheSportsDB. Works with its free shared key; your own key (Patreon) can be
 * added on the phone page for fuller data. Teams you follow are kept per profile.
 */
class Sports(private val http: OkHttpClient, private val settings: Settings) {
    companion object {
        /** TheSportsDB fills in midnight when it hasn't got a time; a real midnight (UTC) comes with the local time too. */
        fun timeKnown(utc: String?, local: String?): Boolean {
            fun blank(t: String?) = t == null || t.startsWith("00:00")
            return !blank(utc) || !blank(local)
        }

        val FIGHT_SPORTS = listOf(FightSport("ufc", "UFC", "4443"), FightSport("boxing", "Boxing", "4445"))

        private val VERSUS = Regex("\\s+(?:vs\\.?|v\\.?)\\s+", RegexOption.IGNORE_CASE)
        // "UFC 335 Oliveira", "Zuffa Boxing 7 Billam-Smith", "MVPW 03 Han": the fighter follows the event's number.
        private val NUMBERED = Regex("^(.*\\b\\d+)\\s+(\\D.*)$")
        private val PROMOTION = Regex("^(UFC(?:\\s+Fight\\s+Night|\\s+on\\s+\\w+)?|Zuffa\\s+Boxing)\\s+(.+)$", RegexOption.IGNORE_CASE)

        /** The event's own name and the first fighter, from the part of a title before "vs". */
        private fun splitLeft(left: String): Pair<String?, String> {
            var t = left.trim()
            var event: String? = null
            val colon = t.lastIndexOf(':')
            if (colon >= 0) {
                event = t.substring(0, colon).trim().ifBlank { null }
                t = t.substring(colon + 1).trim()
            }
            val m = NUMBERED.find(t) ?: PROMOTION.find(t)
            if (m != null) {
                event = listOfNotNull(event, m.groupValues[1].trim()).joinToString(" ")
                t = m.groupValues[2].trim()
            }
            return event to t
        }

        /**
         * The two fighters in a fight's title: "UFC 335 Oliveira vs Lopes" is Oliveira and Lopes,
         * "Keyshawn Davis vs Nahir Albright II" is Keyshawn Davis and Nahir Albright. Null when the
         * title doesn't name them ("UFC Fight Night 257").
         */
        fun fighters(title: String): Pair<String, String>? {
            val parts = title.split(VERSUS, limit = 2)
            if (parts.size < 2) return null
            val left = splitLeft(parts[0]).second
            val right = parts[1]
                .replace(Regex("\\s*\\(.*?\\)\\s*$"), "")
                .replace(Regex("\\s+(?:\\d+|II|III|IV)$"), "")
                .trim()
            return if (left.isBlank() || right.isBlank()) null else left to right
        }

        /** The event's name when the title has one ("UFC 335", "Zuffa Boxing 7"); null for a plain "Smith vs Puello". */
        fun fightEventName(title: String): String? {
            val parts = title.split(VERSUS, limit = 2)
            return if (parts.size < 2) title.trim().ifBlank { null } else splitLeft(parts[0]).first
        }

        /** The part of a fighter's name a TV guide uses: "Dalton Smith" is Smith, "O'Malley" is Malley, "Mosley Jr." is Mosley. */
        fun surname(name: String): String? {
            val words = name.trim().split(Regex("\\s+")).filterNot { it.trimEnd('.').lowercase() in setOf("jr", "sr", "ii", "iii", "iv") }
            val last = words.lastOrNull() ?: return null
            val core = last.split('\'', '\u2019').maxByOrNull { it.length }.orEmpty().trim(',', '.')
            return core.takeIf { it.length >= 3 }
        }
    }

    private fun key() = settings.secret("sportsDbKey").ifBlank { "123" }

    /** True when your own TheSportsDB key is set. The free key only gives each league's next and last event. */
    val hasOwnKey: Boolean get() = settings.secret("sportsDbKey").isNotBlank()

    private fun get(path: String, params: Map<String, String>): JSONObject? {
        val b = "https://www.thesportsdb.com/api/v1/json/${key()}/$path".toHttpUrl().newBuilder()
        params.forEach { (k, v) -> b.addQueryParameter(k, v) }
        return try {
            http.newCall(Request.Builder().url(b.build()).build()).execute().use { r -> if (r.isSuccessful) JSONObject(r.body?.string().orEmpty()) else null }
        } catch (e: Exception) {
            null
        }
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
    private fun JSONObject.s(n: String): String? = if (isNull(n)) null else optString(n).takeIf { it.isNotBlank() && it != "null" }

    suspend fun searchTeams(query: String): List<SportTeam> = withContext(Dispatchers.IO) {
        if (query.trim().length < 2) return@withContext emptyList()
        get("searchteams.php", mapOf("t" to query.trim()))?.optJSONArray("teams").objects().map {
            SportTeam(it.optString("idTeam"), it.optString("strTeam"), it.optString("strSport"), it.s("strLeague"), it.s("strBadge") ?: it.s("strTeamBadge"))
        }
    }

    // ---- teams you follow (this profile)
    fun followed(): List<SportTeam> = runCatching {
        val a = JSONArray(settings.sportsTeamsJson.ifBlank { "[]" })
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            SportTeam(o.getString("id"), o.getString("name"), o.optString("sport"), o.s("league"), o.s("badge"))
        }
    }.getOrDefault(emptyList())

    fun setFollowed(list: List<SportTeam>) {
        val a = JSONArray()
        list.forEach { t -> a.put(JSONObject().put("id", t.id).put("name", t.name).put("sport", t.sport).put("league", t.league).put("badge", t.badge)) }
        settings.sportsTeamsJson = a.toString()
    }

    // ---- fight sports you follow (this profile)
    fun followedFights(): List<String> = settings.sportsFights.split(',').map { it.trim() }.filter { id -> FIGHT_SPORTS.any { it.id == id } }

    fun setFollowedFights(ids: List<String>) {
        settings.sportsFights = FIGHT_SPORTS.map { it.id }.filter { it in ids }.joinToString(",")
    }

    // ---- who's showing it
    fun services(): List<String> = settings.sportsServices.split(',').map { it.trim() }.filter { n -> UkServices.ALL.any { it.first == n } }

    fun setServices(names: List<String>) {
        settings.sportsServices = UkServices.ALL.map { it.first }.filter { it in names }.joinToString(",")
    }

    /** Listings already asked for: by event id, or by day for football. */
    private val listings = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<TvListing>>>()

    /** True when the answer is there (kept six hours); false when TheSportsDB didn't answer. */
    private fun ask(key: String, path: String, params: Map<String, String>): Boolean {
        val o = get(path, params) ?: return false
        val rows = (o.optJSONArray("tvevent") ?: o.optJSONArray("tvevents")).objects()
        listings[key] = System.currentTimeMillis() to rows.map {
            TvListing(it.optString("strEvent"), it.optString("strChannel"), it.optString("strCountry"), time(it))
        }
        return true
    }

    /**
     * The UK channels listed for these events, by event id, for those that have any. Looks at what's on
     * now and the week ahead, soonest first. The free key allows few calls a minute, so it asks about a
     * handful at a time and the rest follow on later refreshes.
     */
    suspend fun listed(events: List<SportEvent>): Map<String, WhereOn> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val soon = events.filter { !it.finished && !it.off && it.start < now + 8 * 24 * 3_600_000L }.sortedBy { it.start }
        val day = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        fun football(e: SportEvent) = e.id.startsWith("fd:")
        fun keyOf(e: SportEvent) = if (football(e)) "day:" + day.format(e.start) else e.id.removePrefix("fight:")
        // football-data.org's matches have other ids, so they're found in the day's listing. The free key
        // gives one line of that, which isn't worth a call.
        var left = if (hasOwnKey) 40 else 8
        for (e in soon) {
            if (football(e) && !hasOwnKey) continue
            val k = keyOf(e)
            if (listings[k]?.let { now - it.first < 6 * 3_600_000L } == true) continue
            if (left-- <= 0) break
            val ok = if (football(e)) ask(k, "eventstv.php", mapOf("d" to day.format(e.start), "a" to "United_Kingdom", "s" to "Soccer"))
            else ask(k, "lookuptv.php", mapOf("id" to k))
            if (!ok) break
        }
        buildMap {
            for (e in soon) {
                val rows = listings[keyOf(e)]?.second ?: continue
                UkServices.listed(if (football(e)) UkServices.forMatch(rows, e.home, e.away, e.start) else rows)?.let { put(e.id, it) }
            }
        }
    }

    /** Every upcoming fight (and the latest results) for the fight sports you follow, soonest first. */
    suspend fun fights(ids: List<String>): List<SportEvent> = withContext(Dispatchers.IO) {
        coroutineScope {
            FIGHT_SPORTS.filter { it.id in ids }.map { s ->
                async {
                    fun list(path: String) = get(path, mapOf("id" to s.leagueId))?.let { it.optJSONArray("events") ?: it.optJSONArray("results") }.objects()
                    (list("eventsnextleague.php") + list("eventspastleague.php")).mapNotNull { fight(it, s) }
                }
            }.awaitAll().flatten().distinctBy { it.id }.sortedBy { it.start }
        }
    }

    private fun fight(o: JSONObject, s: FightSport): SportEvent? {
        val e = event(o) ?: return null
        if (e.id.isBlank()) return null
        val f = fighters(e.title)
        return e.copy(
            id = "fight:${e.id}",
            sport = "Fighting",
            league = s.name,
            home = f?.first,
            away = f?.second,
            homeBadge = null,
            awayBadge = null,
            homeScore = null,
            awayScore = null,
            result = o.s("strResult"),
        )
    }

    private fun time(o: JSONObject): Long? {
        o.s("strTimestamp")?.let { ts ->
            for (p in listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss")) {
                runCatching { return SimpleDateFormat(p, Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(ts)?.time }
            }
        }
        val d = o.s("dateEvent") ?: return null
        val t = o.s("strTime")?.take(8) ?: "00:00:00"
        return runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse("$d $t")?.time }.getOrNull()
    }

    /** For an event with a day but no time: the evening for fights, the afternoon for matches. Puts it on the right day. */
    private fun usualTime(o: JSONObject): Long? {
        val d = o.s("dateEvent") ?: return null
        val t = if (o.optString("strSport") == "Fighting") "21:00" else "15:00"
        return runCatching { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse("$d $t")?.time }.getOrNull()
    }

    private fun event(o: JSONObject): SportEvent? {
        val timed = timeKnown(o.s("strTime"), o.s("strTimeLocal"))
        val start = (if (timed) time(o) else usualTime(o)) ?: return null
        return SportEvent(
            id = o.optString("idEvent"),
            title = o.s("strEvent") ?: listOfNotNull(o.s("strHomeTeam"), o.s("strAwayTeam")).joinToString(" v "),
            sport = o.optString("strSport"),
            league = o.s("strLeague"),
            home = o.s("strHomeTeam"),
            away = o.s("strAwayTeam"),
            homeBadge = o.s("strHomeTeamBadge"),
            awayBadge = o.s("strAwayTeamBadge"),
            start = start,
            homeScore = o.s("intHomeScore"),
            awayScore = o.s("intAwayScore"),
            status = o.s("strStatus"),
            thumb = o.s("strThumb") ?: o.s("strPoster"),
            timed = timed,
        )
    }

    /** Upcoming and recent matches for the teams you follow, soonest first (recent results last). */
    suspend fun fixtures(teams: List<SportTeam>): List<SportEvent> = withContext(Dispatchers.IO) {
        coroutineScope {
            teams.map { t ->
                async {
                    val next = get("eventsnext.php", mapOf("id" to t.id))?.optJSONArray("events").objects().mapNotNull { event(it) }
                    val last = get("eventslast.php", mapOf("id" to t.id))?.optJSONArray("results").objects().mapNotNull { event(it) }
                    next + last
                }
            }.awaitAll().flatten().distinctBy { it.id }.sortedBy { it.start }
        }
    }
}
