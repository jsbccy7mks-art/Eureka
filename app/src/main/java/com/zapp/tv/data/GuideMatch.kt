package com.zapp.tv.data

import java.text.Normalizer

/**
 * Works out which channel of a TV guide is which channel of a playlist, from their names. Both sides are boiled
 * down to the same short key: "UK| SKY SPORTS MAIN EVENT FHD" and the guide's "SkySpMainEvHD.uk" are both
 * "skysportsmainevent". It would rather leave a channel without a guide than give it the wrong one, so nothing
 * here is a "close enough" match.
 *
 * Plain Kotlin, so the rules can be tested without a phone.
 */
object GuideMatch {
    /** A channel of the guide, by its id there, and by how many minutes its times have to be moved. */
    data class Found(val id: String, val shift: Int = 0)

    private val brackets = Regex("\\[[^\\]]*]|\\([^)]*\\)|\\{[^}]*\\}")
    private val lead = Regex("^[\\s\\[(|*•·#_~▎▏█┃│║✦★-]*([A-Za-z0-9]{2,6})\\s*(?:[\\])|:/»►▎▏█┃│║✦★]+|\\s[-–—]\\s)\\s*")
    private val tags = setOf("vip", "4k", "8k", "uhd", "fhd", "hd", "sd", "hevc", "raw", "ppv", "ent", "tv", "new", "low", "lq", "hq", "plus")
    private val quality = Regex("(?i)(?<![a-z0-9])(?:uhd|fhd|qhd|hd|sd|hq|lq|4k|8k|hevc|[hx]\\.?26[45]|av1|raw|hdr(?:10)?|dolby|atmos|vip|backup|bkup|alt|(?:4320|3840|2160|1440|1080|720|576|480)[pi]?|\\d{2}\\s?fps)(?![a-z0-9])")
    private val later = Regex("(?i)(?:\\+\\s*|(?<![a-z])plus\\s+(?=[12](?!\\d)))(\\d)(?![0-9a-z])(?:\\s*h(?:our|r)?s?\\b)?")
    private val ownPlus = Regex("\\+(?=\\s*(?:hd|$))", RegexOption.IGNORE_CASE)
    private val camel = Regex("(?<=[a-z])(?=[A-Z])")

    private val longer = mapOf(
        "sp" to "sports", "sport" to "sports", "ev" to "event", "fball" to "football", "cent" to "central", "disc" to "discovery",
        "sci" to "science", "inv" to "investigation", "one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5",
        "scot" to "scotland", "wal" to "wales", "lon" to "london", "sth" to "south", "national" to "nat", "geographic" to "geo",
        "docs" to "documentaries", "doc" to "documentaries", "prem" to "premier",
    )
    private val regions = setOf(
        "london", "england", "granada", "anglia", "meridian", "yorkshire", "tyne", "tees", "border", "westcountry", "west", "country",
        "east", "north", "south", "midlands", "central", "wales", "scotland", "northern", "ireland", "ni", "channel", "islands", "region", "regional",
        // As providers shorten them: "BBC ONE YK LI", "BBC ONE NORTH EAST & CAM".
        "yk", "li", "yorks", "lincolnshire", "cam", "cambridge", "cumbria", "oxford", "ne", "nw", "se", "sw", "wm", "mid", "ci",
    )
    private val americanFeeds = setOf("east", "feed", "national", "eastern", "network", "tv", "channel")

    /** Whole names that mean another. */
    private val same = mapOf(
        "itv" to "itv1", "5" to "channel5", "4" to "channel4", "syfy" to "skysciencefi", "skysyfy" to "skysciencefi",
        "skysportspl" to "skysportspremierleague", "skysportsplus" to "skysports+", "comedycentralextra" to "comedyxtra", "uktvplay" to "",
        "crimeinvestigationnetwork" to "crimeinvestigation", "id" to "investigationdiscovery", "discoveryid" to "investigationdiscovery",
        "nickelodeonjunior" to "nickjr", "historychannel" to "skyhistory", "history" to "skyhistory", "history2" to "skyhistory2",
        "discoverychannel" to "discovery", "tlcuk" to "tlc", "lfc" to "lfctv", "mutdtv" to "mutv", "bbcnewschannel" to "bbcnews",
    )

    /** The name without the country, quality and other marks providers put round it, still as words ("Sky Sports Main Event"). */
    fun plain(name: String): String {
        var n = Normalizer.normalize(name, Normalizer.Form.NFKC)
        repeat(3) {
            val m = lead.find(n) ?: return@repeat
            val w = m.groupValues[1].lowercase()
            if (w in tags || ChannelTags.isCode(w)) n = n.substring(m.range.last + 1)
        }
        n = brackets.replace(n, " ")
        n = quality.replace(n, " ")
        return n.replace(Regex("\\s+"), " ").trim(' ', '|', ':', '-', '•', '*', '#')
    }

    /** [name] without its picture marks ("HD", "RAW"), the rest as it is. */
    internal fun unmarked(name: String): String = quality.replace(name, " ").replace(Regex("\\s+"), " ").trim()

    private class Name(val words: List<String>, val shift: Int) {
        val key: String get() = finish(words)
    }

    private fun finish(words: List<String>): String {
        val k = words.joinToString("")
        return same[k] ?: k
    }

    private fun read(name: String): Name {
        var n = plain(name.replace("ᴴᴰ", " HD "))
        var shift = 0
        later.find(n)?.let { m ->
            // "+1" at the end is an hour later; in the middle it's part of the name.
            if (n.substring(m.range.last + 1).none { it.isLetterOrDigit() }) {
                shift = m.groupValues[1].toInt() * 60
                n = n.substring(0, m.range.first)
            }
        }
        n = ownPlus.replace(n, " plus ").replace("&", " and ")
        n = Normalizer.normalize(camel.replace(n, " "), Normalizer.Form.NFD).filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
        var words = ChannelTags.words(n).split(' ').filter { it.isNotEmpty() && it != "hd" && it != "fhd" && it != "uhd" }
        // The UKTV channels' new names: "U&Dave" is Dave.
        if (words.size > 2 && words[0] == "u" && words[1] == "and") words = words.drop(2)
        words = words.filter { it != "and" && it != "the" }.map { longer[it] ?: it }
        // "PL" is only the Premier League after Sky Sports.
        if (words.size == 3 && words[0] == "sky" && words[1] == "sports" && words[2] == "pl") words = listOf("sky", "sports", "premier", "league")
        return Name(words, shift)
    }

    /** A name's words and how many minutes later it is ("+1"), for putting the versions of a channel together (see [Tidy]). */
    internal fun wordsOf(name: String): Pair<List<String>, Int> = read(name).let { it.words to it.shift }

    /** What some words come down to, with the names that mean another swapped. */
    internal fun keyOf(words: List<String>): String = finish(words)

    /** What a name comes down to, for looking through a guide's channels by name. */
    fun key(name: String): String = read(name).key

    /** A guide id as a name: "Sky.Sports.F1.HD.uk" gives "Sky Sports F1 HD". */
    private fun idName(id: String): String = id.replace(idCountry, "").replace('.', ' ').replace('_', ' ')
    private val idCountry = Regex("\\.[a-z]{2}\\d?$", RegexOption.IGNORE_CASE)

    // At the end of an id "ar" is Argentina (in a channel's name it's Arabic), and these are countries there's no name for here.
    private val arabic = setOf("sa", "ae", "eg", "qa", "kw", "lb", "jo", "iq", "ma", "dz", "tn")
    private val elsewhere = setOf("ar", "co", "ve", "cl", "pe", "uy", "ec", "bo", "py", "cr", "gt", "hn", "do", "pr", "bq", "th", "my", "sg", "vn", "id", "hk", "tw", "ua", "sk", "si", "ba", "mk", "ng", "ke", "gh")

    /** The country at the end of a guide id (".uk", ".us2"), if it has one ("other" for one Axon has no name for). */
    fun idCountryOf(id: String): String? = idCountry.find(id)?.value?.drop(1)?.take(2)?.lowercase()?.let {
        when (it) {
            in arabic -> "AR"
            in elsewhere -> "other"
            else -> ChannelTags.codeFor(it)
        }
    }

    /** A name as it's written, whatever the case and marks: some guides list the provider's very own names. */
    private fun asWritten(name: String): String =
        Normalizer.normalize(name, Normalizer.Form.NFKC).lowercase().filter { it.isLetterOrDigit() || it == '+' || it == '&' }

    /**
     * A guide's channels, ready to look names up in. [strict]: another playlist's channels, whose countries are known from
     * that playlist. A channel is only taken for one of the same country, or, where there's just one of the name, when
     * its country isn't known.
     */
    class Index(private val country: String?, private val strict: Boolean = false) {
        /** A guide channel, and the countries its id and names say it's for (none: they don't say). */
        private class Entry(val id: String, val countries: Set<String>)

        private val ids = HashMap<String, String>()
        private val written = HashMap<String, MutableList<Entry>>()
        private val full = HashMap<String, MutableList<Entry>>()
        private val general = HashMap<String, MutableList<Entry>>()

        private fun HashMap<String, MutableList<Entry>>.note(key: String, e: Entry) {
            val l = getOrPut(key) { ArrayList(1) }
            if (l.none { it.id == e.id }) l.add(e)
        }

        /**
         * The one for the wanted country, or else one that doesn't say. A guide for the whole world has a Discovery in
         * many countries, and another country's is worse than none.
         */
        private fun List<Entry>.pick(want: String?): String? {
            if (strict) return (firstOrNull { want != null && want in it.countries } ?: singleOrNull()?.takeIf { it.countries.isEmpty() })?.id
            if (country != null || want == null) return first().id
            return (firstOrNull { want in it.countries } ?: firstOrNull { it.countries.isEmpty() })?.id
        }

        private fun at(key: String, shift: Int) = if (shift == 0) key else "$key+$shift"

        /** The first channel to have a name keeps it. */
        fun add(id: String, names: List<String>, from: Set<String> = emptySet()) {
            ids.putIfAbsent(id.lowercase(), id)
            val e = Entry(id, if (country != null) emptySet() else (listOf(idCountryOf(id)) + names.map { ChannelTags.prefixCountry(it) } + from).filterNotNull().toSet())
            for (n in names) asWritten(n).let { if (it.length > 2) written.note(it, e) }
            // (A playlist's own ids can be mere numbers, and "4" is not Channel 4.)
            for (n in if (strict && idCountryOf(id) == null) names else names + idName(id)) {
                val r = read(n)
                val k = r.key
                if (k.isEmpty()) continue
                full.note(at(k, r.shift), e)
                if (r.words.lastOrNull() == "london") general.note(at(finish(r.words.dropLast(1)), r.shift), e)
                if (country == "US" || "US" in e.countries) general.note(at(finish(r.words.filter { it !in americanFeeds }), r.shift), e)
            }
        }

        private fun look(words: List<String>, shift: Int, loose: Boolean, want: String?): Found? {
            val k = finish(words)
            if (k.isEmpty()) return null
            full[at(k, shift)]?.pick(want)?.let { return Found(it) }
            if (loose) general[at(k, shift)]?.pick(want)?.let { return Found(it) }
            // The guide has the channel but not its "+1": the same programmes, that much later.
            if (shift > 0) {
                full[k]?.pick(want)?.let { return Found(it, shift) }
                if (loose) general[k]?.pick(want)?.let { return Found(it, shift) }
            }
            return null
        }

        /**
         * The guide's channel for a playlist's [name] (whose own guide id is [ownId]). [sure]: the playlist says the
         * channel is from this guide's country; without that only a full match on a name of some length counts.
         * [from] is the channel's country, for a guide that has every country in it.
         */
        fun find(name: String, ownId: String?, sure: Boolean, from: String? = null): Found? {
            val country = this.country ?: from
            ownId?.lowercase()?.let { own -> ids[own]?.let { return Found(it) } }
            written[asWritten(name)]?.pick(from)?.let { return Found(it) }
            val r = read(name)
            if (r.words.isEmpty()) return null
            if (!sure) return if (r.key.length >= 5) look(r.words, r.shift, loose = false, want = from) else null
            fun look(words: List<String>, shift: Int, loose: Boolean) = look(words, shift, loose, from)
            look(r.words, r.shift, loose = true)?.let { return it }
            // "UK BBC One", with nothing between the country and the name.
            if (r.words.size > 1 && ChannelTags.codeFor(r.words[0]) == country && country != null) look(r.words.drop(1), r.shift, true)?.let { return it }
            if (r.words.size > 1 && country != null && ChannelTags.codeFor(r.words.last()) == country) look(r.words.dropLast(1), r.shift, true)?.let { return it }
            if (country == "UK") {
                // The film channels lost their "Cinema", BT Sport became TNT Sports, and a region the guide doesn't have gets the main one.
                if (r.words.size > 2 && r.words[0] == "sky" && r.words[1] == "cinema") look(listOf("sky") + r.words.drop(2), r.shift, true)?.let { return it }
                if (r.words.size > 2 && r.words[0] == "bt" && r.words[1] == "sports") look(listOf("tnt") + r.words.drop(1), r.shift, true)?.let { return it }
                if (r.words[0] == "bbc" || r.words[0] == "itv") {
                    // ("ITV Granada" is ITV1 there.)
                    val main = if (r.words[0] == "itv" && r.words.size > 1 && r.words[1] in regions) listOf("itv", "1") + r.words.drop(1) else r.words
                    val cut = main.take(2) + main.drop(2).filter { it !in regions }
                    if (cut.size == 2 && cut != r.words) look(cut, r.shift, true)?.let { return it }
                }
            }
            if (country == "US") look(r.words.filter { it !in americanFeeds }, r.shift, true)?.let { return it }
            ownId?.takeIf { it.isNotBlank() }?.let { own ->
                val o = read(idName(own))
                if (o.key.length >= 4 && idCountryOf(own).let { it == null || it == country }) look(o.words, r.shift.takeIf { it > 0 } ?: o.shift, true)?.let { return it }
            }
            return null
        }
    }

    private val noNews = setOf(
        "", "noinformation", "noinformationavailable", "noinfo", "noprogrammeinformation", "noprograminformation", "noprogram", "noprogramme",
        "tobeannounced", "tba", "tbc", "untitled", "noepg", "noepgdata", "nodata", "notavailable", "programme", "program", "live", "offair",
    )

    /** What a programme that says nothing is stored as, however its guide put it. */
    const val NOTHING = "No information"

    private fun blank(text: String): Boolean = text.length < 40 && text.lowercase().filter { it.isLetterOrDigit() }.let { it in noNews && it != "live" && it != "offair" }

    /** Whether a programme only says that there's nothing to say: "No information", or "TBA" without a word about it. */
    fun nothing(title: String, description: String?): Boolean =
        blank(title) && (description.isNullOrBlank() || blank(description) || title.trim().startsWith("no", ignoreCase = true))

    /** Whether [title] says nothing: "No information", or only the channel's own name over again. */
    fun saysNothing(title: String, channel: String): Boolean {
        val t = title.lowercase().filter { it.isLetterOrDigit() }
        return t in noNews || key(title) == key(channel)
    }
}
