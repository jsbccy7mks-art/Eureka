package com.zapp.tv.data

import java.text.Normalizer
import java.util.Calendar

/** A programme that has been on a channel with catch-up, so it can be played again. */
data class PastShow(
    val programmeId: Long,
    val playlistId: Long,
    val epgId: String,
    val title: String,
    val description: String?,
    val start: Long,
    val stop: Long,
    val icon: String?,
    val channelId: Long,
    val channelName: String,
    val country: String?,
    /** Its place among the versions of its channel in the Tidy list (0 is the one the list shows). */
    val spot: Int,
)

/** Something to watch again on the Sports page. Nothing in it says how a match ended. */
data class SportReplay(
    /** "football", "ufc" or "boxing": the page's tabs. */
    val sport: String,
    /** The competition or sport ("Premier League"). */
    val label: String,
    val title: String,
    /** What it's of when the title doesn't say ("Man United v Coventry"). */
    val detail: String?,
    /** The match or fight it's of, when it's one of those you follow. */
    val event: SportEvent?,
    val highlights: Boolean,
    val show: PastShow,
) {
    val key: String get() = "${show.playlistId}|${show.epgId}|${show.start}"
    val minutes: Int get() = ((show.stop - show.start) / 60_000L).toInt()

    /** For the player, without the guide's description, which may give the score away. */
    fun programme(): Programme = Programme(
        id = show.programmeId, playlistId = show.playlistId, channelEpgId = show.epgId, start = show.start, stop = show.stop,
        title = when {
            event == null -> title
            highlights -> "${event.title}: highlights"
            else -> event.title
        },
        description = null, icon = show.icon,
    )
}

/**
 * Finds sport to watch again among the programmes that have been on: highlights of what you follow, and whole matches.
 * Plain Kotlin working on what the TV guide says, so the rules can be tested.
 */
object Highlights {
    private const val HOUR = 3_600_000L

    // ------------------------------------------------------------------ reading a programme

    private val marked = Regex("\\bhighlights?\\b|\\bh(?:lt)?ls?\\b|\\bhlts\\b|\\bmatch of the day\\b|\\bmotd2?\\b|\\bnetbusters\\b|\\bgoals (?:show|round ?up)\\b")
    private val inWords = Regex("\\bhighlights (?:of|from)\\b|\\bhls\\b")

    /** The same clubs' other sides (wherever it says so), and shows that aren't about what's just been played (by their titles). */
    private val otherSides = Regex("\\bu ?(?:1[5-9]|2[0-3])s?\\b|\\bunder ?\\d\\d\\b|\\bwom[ae]ns?\\b|\\bwsl\\b|\\byouth\\b|\\bacademy\\b|\\breserves?\\b|\\bpremier league 2\\b|\\besports\\b|\\blegends\\b")
    private val notNow = Regex("\\bpreview\\b|\\bclassics?\\b|\\bgreatest\\b|\\bretro\\b|\\bflashback\\b|\\byears\\b|\\bof the (?:season|decade|century)\\b|\\bfan vote\\b|\\bfans vote\\b")

    /** People in a studio talking about a day's matches, on while they're played. */
    private val studio = Regex("\\bsoccer saturday\\b|\\bfinal score\\b|\\bnews\\b|\\bfocus\\b|\\bgoals express\\b|\\bcountdown\\b|\\bscore centre\\b|\\bgoal(?:s)? (?:rush|zone|centre)\\b")

    /** One of the competitions to follow, by what a guide calls it: what must be there, and what makes it another one. */
    private class Comp(val code: String, val name: String, yes: String, no: String = "^$") {
        private val yes = Regex(yes)
        private val no = Regex(no)
        fun isIn(text: String) = yes.containsMatchIn(text) && !no.containsMatchIn(text)
    }

    private val comps = listOf(
        Comp("PL", "Premier League", "\\bpremier league\\b|\\bmatch of the day\\b|\\bmotd2?\\b", "\\b(?:scottish|darts|indian|netball|cricket|t20|kabaddi|russian|egyptian|saudi|caribbean|snooker|international cup|fa cup|euros?|world cup|afcon|carabao|kickabout|top 10)\\b"),
        Comp("ELC", "Championship", "\\befl\\b|\\bsky bet championship\\b|\\bfootball league\\b", "\\b(?:cup|trophy|league (?:one|two|1|2)|national league)\\b"),
        Comp("CL", "Champions League", "\\bchampions league\\b", "\\b(?:caf|afc|concacaf|ofc|asian|african|hockey|handball|volleyball|basketball|cricket|t20|rugby|table tennis)\\b"),
        Comp("PD", "La Liga", "\\bla ?liga\\b", "\\bhypermotion\\b|\\bla ?liga 2\\b"),
        Comp("BL1", "Bundesliga", "\\bbundesliga\\b", "\\b2 bundesliga\\b|\\bbundesliga 2\\b|\\b(?:frauen|austrian?|handball|basketball)\\b"),
        Comp("SA", "Serie A", "\\bserie a\\b", "\\b(?:brazil\\w*|brasil\\w*|ecuador|femminile|basket\\w*)\\b"),
        Comp("FL1", "Ligue 1", "\\bligue 1\\b"),
        Comp("DED", "Eredivisie", "\\beredivisie\\b"),
        Comp("PPL", "Primeira Liga", "\\bprimeira liga\\b|\\bliga portugal\\b", "\\bliga portugal 2\\b"),
        Comp("BSA", "Brasileirão", "\\bbrasileir\\w*\\b|\\bbrazilian serie a\\b"),
        Comp("EC", "European Championship", "\\buefa euro\\b|\\beuro 20\\d\\d\\b", "\\bqualif\\w*\\b"),
        Comp("WC", "World Cup", "\\bfifa world cup\\b|\\bworld cup football\\b", "\\bclub\\b"),
    )
    private val football = Regex("\\bv\\b|\\bvs\\b|\\bleague\\b|\\bcup\\b|\\bfootball\\b|\\bsoccer\\b|\\bmatch\\b|\\bliga\\b")
    private val ufc = Regex("\\bufc\\b")
    private val boxing = Regex("\\bboxing\\b")

    /** Small letters, no accents or signs, one space between words, and the usual short forms of clubs written out. */
    internal fun plain(text: String): String {
        val t = Normalizer.normalize(text.replace("&amp;", "&").replace("&apos;", "'"), Normalizer.Form.NFKD).replace(Regex("\\p{M}+"), "").lowercase().replace("'s ", " ").replace("'", "")
        return t.split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.joinToString(" ") { short[it] ?: it }
    }

    private val short = mapOf(
        "man" to "manchester", "utd" to "united", "spurs" to "tottenham", "wolves" to "wolverhampton", "nottm" to "nottingham", "sheff" to "sheffield", "atleti" to "atletico", "psg" to "paris",
        "munchen" to "munich", "internazionale" to "inter", "milano" to "milan", "gladbach" to "monchengladbach", "mgladbach" to "monchengladbach", "koln" to "cologne", "lyonnais" to "lyon", "rennais" to "rennes", "brestois" to "brest", "qpr" to "queens", "barca" to "barcelona", "hsv" to "hamburg", "hamburger" to "hamburg",
    )
    private val filler = setOf("fc", "afc", "cf", "sc", "ac", "as", "ss", "ssc", "cd", "ud", "ca", "rc", "rcd", "sv", "vfb", "vfl", "tsg", "club", "de", "del", "la", "the", "and", "1")

    /** Words that several clubs have: never enough by themselves. */
    private val shared = setOf(
        "united", "city", "town", "rovers", "county", "athletic", "albion", "wanderers", "real", "sporting", "manchester", "madrid", "milan", "sheffield", "bristol", "borussia", "west", "north", "end", "park", "saint", "st",
        "racing", "deportivo", "stade", "olympique", "germain", "rangers", "hove", "forest", "dynamo", "royal", "union",
    )

    /** Whether [text] (already [plain]) names this club, fully or by a word that's only its own. */
    internal fun names(text: String, club: String): Boolean {
        val words = plain(club).split(' ').filter { it.isNotEmpty() && it !in filler }
            // "RCD Espanyol de Barcelona" is not Barcelona.
            .let { w -> if ("espanyol" in w) w - "barcelona" else w }
        if (words.isEmpty()) return false
        val padded = " $text "
        if (padded.contains(" ${words.joinToString(" ")} ")) return true
        return words.any { it.length >= 3 && it !in shared && padded.contains(" $it ") }
    }

    private val season = Regex("\\b((?:19|20)?\\d\\d)\\s?[/-]\\s?((?:\\d\\d)?\\d\\d)\\b")
    private val year = Regex("\\b(19|20)\\d\\d\\b")
    private val yearFirst = Regex("^\\W*(?:19|20)\\d\\d\\b")
    private val fromYear = Regex("\\b(?:from|of) (?:the )?((?:19|20)\\d\\d)\\b")

    /** Whether it's about a season gone by ("2013/14", "1997: Coventry City v ..."). */
    internal fun old(title: String, description: String?, now: Long): Boolean {
        val c = Calendar.getInstance().apply { timeInMillis = now }
        val y = c.get(Calendar.YEAR)
        // Football's year turns in the summer.
        val began = if (c.get(Calendar.MONTH) >= Calendar.JULY) y else y - 1
        fun oldSeason(t: String) = season.findAll(t).any { m ->
            val a = m.groupValues[1].toInt() % 100
            val b = m.groupValues[2].toInt() % 100
            // (Two numbers in a row; anything else is a date.)
            b == (a + 1) % 100 && (m.groupValues[1].length == 4 || '/' in m.value) && a != began % 100
        }
        val now2 = setOf(began, began + 1)
        if (oldSeason(title) || year.findAll(season.replace(title, " ")).any { it.value.toInt() !in now2 }) return true
        val d = description?.trim().orEmpty()
        if (oldSeason(d)) return true
        if (yearFirst.find(d)?.value?.filter { it.isDigit() }?.toInt()?.let { it !in now2 } == true) return true
        return fromYear.findAll(d).any { it.groupValues[1].toInt() !in now2 }
    }

    private val score = Regex("(?<![\\d/-])\\d{1,2}\\s?[-–]\\s?\\d{1,2}(?![\\d/-])")
    private val scoreBetween = Regex("(?<=[\\p{L})])\\s+\\d{1,2}\\s?[-–]\\s?\\d{1,2}\\s+(?=[\\p{L}(])")
    private val versus = Regex("\\s(?:vs?\\.?|@)\\s", RegexOption.IGNORE_CASE)
    private val small = Regex("[\\u1D2C-\\u1D6A\\u2C7C\\u2C7D\\u02B0-\\u02B8\\u1D9C]+")

    /** A line from the guide to show: no score in it, nor "LIVE" in little letters. */
    internal fun shown(line: String): String = small.replace(line.replace("&amp;", "&").replace("&apos;", "'"), "")
        .replace(scoreBetween, if (versus.containsMatchIn(line)) " " else " v ").replace(score, "")
        .replace(Regex("\\s+"), " ").trim(' ', '-', '–', '—', '|', ':', ',')

    /** (Without what sort of programme it is, which some guides put after it: "· (Sports, Classic Sport Event)".) */
    private fun firstLine(description: String?): String = description?.lineSequence()?.firstOrNull { it.isNotBlank() }?.substringBefore("· (")?.trim().orEmpty()

    // ------------------------------------------------------------------ which match

    /** Whether [show] is of [e]: both sides are named in it. */
    private fun isOf(text: String, e: SportEvent): Boolean {
        if (e.fight) {
            val pair = if (e.home != null && e.away != null) e.home to e.away else Sports.fighters(e.title)
            val both = listOfNotNull(pair?.first, pair?.second).mapNotNull { Sports.surname(it) }.map { plain(it) }
            if (both.size == 2 && both.all { " $text ".contains(" $it ") }) return true
            // "UFC 335 Highlights": the event by its number.
            return Sports.fightEventName(e.title)?.let { plain(it) }?.takeIf { n -> n.any { it.isDigit() } && n.length >= 5 }?.let { " $text ".contains(" $it ") } == true
        }
        val home = e.home ?: return false
        val away = e.away ?: return false
        return names(text, home) && names(text, away)
    }

    /** Whether [raw] has the match written out, "Arsenal v Chelsea", rather than both clubs somewhere in it. */
    private fun writtenOut(raw: String, e: SportEvent): Boolean {
        if (e.fight) return isOf(plain(raw), e)
        val home = e.home ?: return false
        val away = e.away ?: return false
        return versus.findAll(raw).any { m ->
            val left = plain(raw.substring(maxOf(0, m.range.first - 32), m.range.first))
            val right = plain(raw.substring(m.range.last + 1, minOf(raw.length, m.range.last + 33)))
            (names(left, home) && names(right, away)) || (names(left, away) && names(right, home))
        }
    }

    /** Yours first: channels from here, then the ones next door, then others in English or that don't say. */
    private fun from(country: String?): Int? = when (country) {
        "UK" -> 0
        "IE" -> 1
        null -> 2
        "US", "CA", "AU", "NZ", "ZA" -> 3
        else -> null
    }

    private fun sportOf(e: SportEvent): String = if (!e.fight) "football" else if (e.league.equals("UFC", true)) "ufc" else "boxing"

    /**
     * The highlights among [shows] that are of something you follow, newest first and each once: of a match or fight in
     * [events], of a league in [leagues] (football-data's codes), of a club in [teams], or of UFC or boxing ([fights]).
     */
    fun pick(shows: List<PastShow>, events: List<SportEvent>, teams: List<String>, leagues: List<String>, fights: List<String>, now: Long): List<SportReplay> {
        val done = events.filter { !it.off && it.start < now }.sortedByDescending { it.start }
        val following = comps.filter { it.code in leagues }
        val found = HashMap<String, SportReplay>()
        for (s in shows) {
            val rank = from(s.country) ?: continue
            if (s.stop > now) continue
            val title = plain(s.title)
            val line = firstLine(s.description)
            val about = plain(line).take(200)
            if (!marked.containsMatchIn(title) && !inWords.containsMatchIn(about)) continue
            if (otherSides.containsMatchIn("$title $about") || notNow.containsMatchIn(title) || old(s.title, s.description, now)) continue
            val text = "$title $about"
            // It has to have been on after the match, and within the week.
            // Several matches in one show is the round's, not any one's.
            val several = versus.findAll(s.title + " | " + line).count() > 1 && !versus.containsMatchIn(s.title)
            val event = if (several) null else done.firstOrNull { e -> s.start >= e.start + (if (e.fight) 2 * HOUR else HOUR * 3 / 2) && s.start < e.start + 7 * 24 * HOUR && isOf(text, e) }
            // (What the description says about other competitions doesn't make it one of theirs.)
            val comp = following.firstOrNull { it.isIn(title) } ?: following.firstOrNull { c -> comps.none { it.isIn(title) } && c.isIn(about) }
            val replay = when {
                event != null -> SportReplay(sportOf(event), event.league ?: event.sport, event.title, null, event, true, s)
                "ufc" in fights && ufc.containsMatchIn(title) -> SportReplay("ufc", "UFC", shown(s.title), null, null, true, s)
                "boxing" in fights && boxing.containsMatchIn(title) -> SportReplay("boxing", "Boxing", shown(s.title), null, null, true, s)
                ufc.containsMatchIn(title) || boxing.containsMatchIn(title) -> null
                comp != null -> SportReplay("football", comp.name, shown(s.title), null, null, true, s)
                football.containsMatchIn(text) && teams.any { names(text, it) } -> SportReplay("football", "Your teams", shown(s.title), null, null, true, s)
                else -> null
            }?.let { r ->
                val match = shown(line).takeIf { r.event == null && it.length <= 60 && versus.containsMatchIn(it) && !versus.containsMatchIn(r.title) }
                r.copy(detail = match)
            } ?: continue
            // The same show on another channel, or on again, is one card. With nothing to tell them apart, a day's is its own.
            val key = event?.let { "e|${it.id}" } ?: ("s|$title|" + about.take(80).ifEmpty { (s.start / (24 * HOUR)).toString() })
            val had = found[key]
            if (had == null || better(replay, rank, had)) found[key] = replay
        }
        return found.values.sortedByDescending { it.show.start }.take(40)
    }

    private fun better(a: SportReplay, rank: Int, b: SportReplay): Boolean {
        val other = from(b.show.country) ?: 9
        if (rank != other) return rank < other
        // Of one match, the longer highlights; of one show, the best version of its channel, then the latest showing (kept longest).
        if (a.event != null && kotlin.math.abs(a.minutes - b.minutes) >= 5) return a.minutes > b.minutes
        if (a.show.spot != b.show.spot) return a.show.spot < b.show.spot
        return a.show.start > b.show.start
    }

    /** The whole of [e], among the [shows] that were on when it was played; null when none of them says it's that. */
    fun whole(shows: List<PastShow>, e: SportEvent, now: Long): SportReplay? {
        val best = shows.filter { s ->
            from(s.country) != null && s.stop <= now && s.stop - s.start >= 45 * 60_000L && run {
                val title = plain(s.title)
                !marked.containsMatchIn(title) && !notNow.containsMatchIn(title) && !studio.containsMatchIn(title) && !otherSides.containsMatchIn(title + " " + plain(firstLine(s.description)).take(200)) &&
                    !old(s.title, s.description, now) && writtenOut(s.title + "  |  " + s.description.orEmpty().take(400), e)
            }
        }.minWithOrNull(
            // Closest to the start: a fight night's main card rather than what went before it, a match rather than the day it's in.
            compareBy({ from(it.country) }, { if (writtenOut(it.title, e) || writtenOut(firstLine(it.description).take(70), e)) 0 else 1 }, { it.spot }, { kotlin.math.abs(it.start - e.start) }),
        ) ?: return null
        return SportReplay(sportOf(e), e.league ?: e.sport, e.title, null, e, false, best)
    }
}
