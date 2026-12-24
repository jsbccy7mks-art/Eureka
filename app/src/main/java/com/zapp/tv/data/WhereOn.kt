package com.zapp.tv.data

import java.util.Calendar
import java.util.TimeZone

/**
 * Who shows a match or fight in the UK. [confirmed]: a listing names this very event. Otherwise it's
 * who holds the competition's rights, so it may be any one of [names], or not televised at all.
 */
data class WhereOn(val names: List<String>, val confirmed: Boolean, val note: String? = null) {
    /** "On DAZN, Prime Video", "Usually on Sky Sports or TNT Sports", or why it isn't on. */
    val text: String
        get() = when {
            note != null -> note
            confirmed -> "On " + names.take(3).joinToString(", ")
            names.size == 1 -> "Usually on " + names[0]
            else -> "Usually on " + names.dropLast(1).joinToString(", ") + " or " + names.last()
        }

    val services: Set<String> get() = names.mapNotNull { UkServices.of(it) }.toSet()

    /** The ones you have come first. */
    fun yoursFirst(mine: Set<String>): WhereOn =
        if (mine.isEmpty()) this else copy(names = names.sortedBy { if (UkServices.of(it) in mine) 0 else 1 })

    /** True when you can watch it on what you have. When it's only one of several that may have it, you need them all to be sure. */
    fun onYours(mine: Set<String>): Boolean = if (confirmed) services.any { it in mine } else services.isNotEmpty() && mine.containsAll(services)
}

/** One line of a TV listing for an event. */
data class TvListing(val event: String, val channel: String, val country: String, val start: Long?)

object UkServices {
    const val SKY = "Sky Sports"
    const val TNT = "TNT Sports"
    const val DAZN = "DAZN"
    const val PRIME = "Prime Video"
    const val PREMIER = "Premier Sports"
    const val DISNEY = "Disney+"
    const val LIGUE1 = "Ligue 1+"
    const val PARAMOUNT = "Paramount+"
    const val NETFLIX = "Netflix"
    const val BBC = "BBC"
    const val ITV = "ITV"

    /** The services you can say you have, with what each is mostly for. */
    val ALL = listOf(
        SKY to "Premier League, Championship, Bundesliga",
        TNT to "Premier League, Champions League, FA Cup, UFC. Also in HBO Max",
        DAZN to "Boxing, Serie A",
        PRIME to "Some Champions League and boxing",
        PREMIER to "La Liga, Eredivisie, Brasileirão",
        DISNEY to "One La Liga match a week",
        LIGUE1 to "Ligue 1",
        PARAMOUNT to "Some fights and football",
        NETFLIX to "Some big fights",
        BBC to "Some FA Cup and Bundesliga, World Cup, Euros",
        ITV to "Some League Cup, World Cup, Euros",
    )

    /** Which service a channel belongs to: "Sky Sports Main Event HD" is Sky Sports. */
    fun of(channel: String): String? {
        val c = channel.lowercase().replace("bt sport", "tnt sports")
        return when {
            "sky sports" in c || c.startsWith("sky box office") -> SKY
            "tnt sport" in c || "hbo max" in c || "discovery+" in c || "discovery plus" in c -> TNT
            "dazn" in c -> DAZN
            "prime video" in c || "amazon" in c -> PRIME
            "premier sports" in c || "laliga tv" in c || "la liga tv" in c -> PREMIER
            "disney" in c -> DISNEY
            Regex("ligue ?1 ?(\\+|plus|pass)").containsMatchIn(c) -> LIGUE1
            "paramount" in c -> PARAMOUNT
            "netflix" in c -> NETFLIX
            Regex("\\bbbc\\b").containsMatchIn(c) -> BBC
            Regex("\\bitv").containsMatchIn(c) -> ITV
            else -> null
        }
    }

    private class Rights(val until: String, vararg val names: String)

    // Who shows what live in the UK, checked December 2026. [until] is when the deal ends (or when to
    // check again): after that nothing is said, rather than something out of date.
    private val PL = Rights("2029-06", SKY, TNT)
    private val EFL = Rights("2029-06", SKY)
    private val UCL = Rights("2027-06", TNT, PRIME)
    private val UEL = Rights("2027-06", TNT)
    private val LIGA = Rights("2028-06", PREMIER, DISNEY)
    private val BUNDES = Rights("2027-06", SKY, BBC)
    private val SERIE_A = Rights("2027-06", DAZN, TNT, DISNEY)
    private val LIGUE = Rights("2029-06", LIGUE1)
    private val FINALS = Rights("2030-08", BBC, ITV)
    private val UFC = Rights("2027-06", TNT)

    /** By the names football-data.org and TheSportsDB give each competition. Whole names only: there are many "Premier League"s. */
    private val RIGHTS: Map<String, Rights> = mapOf(
        "premier league" to PL, "english premier league" to PL,
        "championship" to EFL, "english league championship" to EFL,
        "english league 1" to EFL, "english league 2" to EFL,
        "efl cup" to Rights("2027-06", SKY, ITV), "english football league cup" to Rights("2027-06", SKY, ITV),
        "fa cup" to Rights("2029-06", TNT, BBC),
        "uefa champions league" to UCL, "champions league" to UCL,
        "uefa europa league" to UEL, "uefa conference league" to UEL, "uefa europa conference league" to UEL,
        "primera division" to LIGA, "la liga" to LIGA, "spanish la liga" to LIGA,
        "bundesliga" to BUNDES, "german bundesliga" to BUNDES,
        "serie a" to SERIE_A, "italian serie a" to SERIE_A,
        "ligue 1" to LIGUE, "french ligue 1" to LIGUE,
        "eredivisie" to Rights("2027-06", PREMIER), "dutch eredivisie" to Rights("2027-06", PREMIER),
        "campeonato brasileiro série a" to Rights("2027-06", PREMIER), "brazilian serie a" to Rights("2027-06", PREMIER),
        "scottish premiership" to Rights("2027-06", SKY, PREMIER), "scottish premier league" to Rights("2027-06", SKY, PREMIER),
        "fifa world cup" to FINALS, "european championship" to FINALS, "uefa european championships" to FINALS,
        "ufc" to UFC,
    )
    private val AFTERNOON = setOf(PL, EFL)

    /** Who usually shows this competition. Boxing has no usual home, so only a listing can say. */
    fun usual(league: String?, start: Long, timed: Boolean = true): WhereOn? {
        val r = RIGHTS[league?.trim()?.lowercase()] ?: return null
        val c = Calendar.getInstance(TimeZone.getTimeZone("Europe/London")).apply { timeInMillis = start }
        val month = "%04d-%02d".format(java.util.Locale.US, c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        if (month > r.until) return null
        // English matches kicking off at 3 on a Saturday aren't shown live in the UK.
        if (timed && r in AFTERNOON && c.get(Calendar.DAY_OF_WEEK) == Calendar.SATURDAY && c.get(Calendar.HOUR_OF_DAY) == 15) {
            return WhereOn(emptyList(), false, "Saturday 3 pm: not usually live on UK TV")
        }
        return WhereOn(r.names.toList(), false)
    }

    private val UK = setOf("united kingdom", "uk", "great britain", "england", "scotland", "wales", "northern ireland")
    private val TAIL = Regex("\\s+(?:u?hd|fhd|4k|uk)$", RegexOption.IGNORE_CASE)

    /** The UK channels in a listing, each once and without "HD". Null when none of them is in the UK. */
    fun listed(rows: List<TvListing>): WhereOn? {
        val names = rows.filter { it.country.trim().lowercase() in UK }.map { r ->
            var n = r.channel.trim()
            while (TAIL.containsMatchIn(n)) n = n.replace(TAIL, "")
            n
        }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
        return if (names.isEmpty()) null else WhereOn(names, true)
    }

    private val COMMON = setOf("fc", "afc", "cf", "sc", "ac", "as", "ss", "cd", "ud", "rc", "sv", "vfb", "vfl", "club", "de", "the", "and")
    /** Words shared by different clubs: never enough on their own. */
    private val SHARED = setOf("united", "city", "town", "rovers", "county", "athletic", "albion", "wanderers", "real", "sporting", "manchester", "madrid", "milan", "sheffield", "bristol", "borussia")
    private val SHORT = mapOf("man" to "manchester", "utd" to "united", "spurs" to "tottenham", "wolves" to "wolverhampton", "nottm" to "nottingham", "sheff" to "sheffield", "atleti" to "atletico")

    private fun words(n: String): Set<String> =
        java.text.Normalizer.normalize(n.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }.map { SHORT[it] ?: it }.filterNot { it in COMMON }.toSet()

    private fun sameTeam(a: String, b: String): Boolean {
        val x = words(a); val y = words(b)
        if (x.isEmpty() || y.isEmpty()) return false
        return x.containsAll(y) || y.containsAll(x) || (x intersect y).any { it !in SHARED }
    }

    private val VERSUS = Regex("\\s+(?:vs\\.?|v\\.?)\\s+", RegexOption.IGNORE_CASE)

    /** The lines of a day's listing that are this match: both teams, at about the same time. */
    fun forMatch(rows: List<TvListing>, home: String?, away: String?, start: Long): List<TvListing> {
        if (home == null || away == null) return emptyList()
        return rows.filter { r ->
            val p = r.event.split(VERSUS)
            p.size == 2 && (r.start == null || kotlin.math.abs(r.start - start) <= 2 * 3_600_000L) &&
                sameTeam(p[0], home) && sameTeam(p[1], away)
        }
    }
}
