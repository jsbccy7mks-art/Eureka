package com.zapp.tv.data

/**
 * Sorts a channel by what its name and group title say: which country it's for, what it's about
 * and how sharp the picture is. Providers mark these in their own ways ("UK| BBC One HD",
 * "[UK] Sky Sports", a group called "United Kingdom"), so this reads the common ones and leaves a
 * channel untagged when it can't tell, rather than guessing.
 *
 * Plain Kotlin, so the rules can be tested without a phone.
 */
object ChannelTags {
    /** Raised whenever the rules change, so channels already stored are looked at again. */
    const val VERSION = 1

    const val Q_UNKNOWN = 0
    const val Q_SD = 1
    const val Q_HD = 2
    const val Q_FHD = 3
    const val Q_4K = 4

    data class Tags(val country: String?, val genre: String?, val quality: Int)

    fun of(name: String, group: String?): Tags =
        Tags(country = country(name, group), genre = genre(name, group), quality = quality(name, group))

    // ------------------------------------------------------------------ text helpers

    /** Lower case words one space apart, with letters and digits kept apart ("ITV1 HD" gives "itv 1 hd"). */
    internal fun words(text: String): String {
        val out = StringBuilder(text.length + 8)
        // 0 nothing yet or a gap, 1 a letter, 2 a digit.
        var last = 0
        for (ch in text) {
            val kind = when {
                ch.isLetter() -> 1
                ch.isDigit() -> 2
                else -> 0
            }
            if (kind == 0) {
                last = 0
                continue
            }
            if (out.isNotEmpty() && (last == 0 || last != kind)) out.append(' ')
            out.append(ch.lowercaseChar())
            last = kind
        }
        return out.toString()
    }

    private fun padded(text: String): String = " ${words(text)} "

    private fun hasAny(text: String, phrases: List<String>): Boolean = phrases.any { text.contains(it) }

    // ------------------------------------------------------------------ country

    private class Country(val code: String, val label: String, val aliases: List<String>, val loose: Boolean = false)

    private val countries = listOf(
        Country("UK", "United Kingdom", listOf("uk", "gb", "gbr", "united kingdom", "great britain", "britain", "british", "england", "scotland", "wales", "northern ireland"), loose = true),
        Country("US", "United States", listOf("us", "usa", "united states"), loose = true),
        Country("IE", "Ireland", listOf("ie", "irl", "ireland"), loose = true),
        Country("CA", "Canada", listOf("ca", "can", "canada"), loose = true),
        Country("AU", "Australia", listOf("au", "aus", "australia"), loose = true),
        Country("NZ", "New Zealand", listOf("nz", "new zealand"), loose = true),
        Country("DE", "Germany", listOf("de", "ger", "deu", "germany", "deutschland"), loose = true),
        Country("FR", "France", listOf("fr", "fra", "france"), loose = true),
        Country("ES", "Spain", listOf("es", "esp", "spain", "españa"), loose = true),
        Country("PT", "Portugal", listOf("pt", "prt", "portugal"), loose = true),
        Country("NL", "Netherlands", listOf("nl", "nld", "netherlands", "holland"), loose = true),
        Country("PL", "Poland", listOf("pl", "pol", "poland", "polska"), loose = true),
        Country("TR", "Turkey", listOf("tr", "tur", "turkey"), loose = true),
        Country("GR", "Greece", listOf("gr", "grc", "greece"), loose = true),
        Country("DK", "Denmark", listOf("dk", "dnk", "denmark"), loose = true),
        Country("FI", "Finland", listOf("fi", "fin", "finland"), loose = true),
        Country("RU", "Russia", listOf("ru", "rus", "russia"), loose = true),
        Country("RO", "Romania", listOf("ro", "rou", "romania"), loose = true),
        // Short words that are also codes (it, in, no, be, at, se): only trusted with a mark beside them.
        Country("IT", "Italy", listOf("it", "ita", "italy", "italia")),
        Country("IN", "India", listOf("in", "ind", "india")),
        Country("NO", "Norway", listOf("no", "nor", "norway")),
        Country("BE", "Belgium", listOf("be", "bel", "belgium")),
        Country("AT", "Austria", listOf("at", "aut", "austria")),
        Country("SE", "Sweden", listOf("se", "swe", "sweden")),
        Country("CH", "Switzerland", listOf("ch", "che", "switzerland")),
        Country("AR", "Arabic", listOf("ar", "ara", "arabic")),
        Country("BR", "Brazil", listOf("br", "bra", "brazil", "brasil")),
        Country("MX", "Mexico", listOf("mx", "mex", "mexico")),
        Country("PK", "Pakistan", listOf("pk", "pak", "pakistan")),
        Country("BG", "Bulgaria", listOf("bg", "bgr", "bulgaria")),
        Country("HU", "Hungary", listOf("hu", "hun", "hungary")),
        Country("CZ", "Czechia", listOf("cz", "cze", "czech")),
        Country("HR", "Croatia", listOf("hr", "hrv", "croatia")),
        Country("RS", "Serbia", listOf("rs", "srb", "serbia")),
        Country("AL", "Albania", listOf("alb", "albania")),
        Country("IL", "Israel", listOf("il", "isr", "israel")),
        Country("ZA", "South Africa", listOf("za", "south africa")),
        Country("PH", "Philippines", listOf("ph", "phl", "philippines")),
        Country("JP", "Japan", listOf("jp", "jpn", "japan")),
        Country("KR", "South Korea", listOf("kr", "kor", "korea")),
        Country("CN", "China", listOf("cn", "chn", "china")),
    )

    private val codeOf: Map<String, String> = buildMap {
        for (c in countries) for (a in c.aliases) putIfAbsent(words(a), c.code)
    }

    /** Codes ("uk", "ger") that may be read from a lone word; the rest need a "|" or ":" beside them. */
    private val looseWords: Set<String> = buildSet {
        for (c in countries) if (c.loose) for (a in c.aliases) if (a.length <= 3) add(words(a))
    }

    /** Whole country names (and the odd long code), longest first so "northern ireland" beats "ireland". */
    private val countryNames: List<Pair<String, String>> = buildList {
        for (c in countries) for (a in c.aliases) if (a.length >= 4 || a == "usa") add(padded(a) to c.code)
    }.sortedByDescending { it.first.length }

    private val labelOf: Map<String, String> = countries.associate { it.code to it.label }

    /** What to call a country in a list. */
    fun countryName(code: String): String = labelOf[code] ?: code

    /** Short form for buttons: "UK", "US", otherwise the name. */
    fun countryShort(code: String): String = if (code == "UK" || code == "US") code else countryName(code)

    // "UK| BBC One", "[UK] BBC One", "UK: BBC One", "UK - BBC One", "|UK| BBC One".
    private val prefixMark = Regex("^[\\s\\[(|*•·_~▎▏█┃│║]*([A-Za-z]{2,3})\\s*(?:[\\])|:/»►┃│║]|\\s*[-–—]\\s)")

    // Well-known UK channels whose names carry no mark; only used when nothing else says where a channel is from.
    private val ukBrands = listOf(
        "bbc", "itv", "itvx", "s4c", "stv", "utv", "cbbc", "cbeebies", "citv", "channel 4", "channel 5", "film 4", "more 4", "e 4",
        "sky sports", "sky news", "sky cinema", "sky atlantic", "sky witness", "sky showcase", "tnt sports", "bt sport", "premier sports",
        "gb news", "talksport", "talk tv", "talking pictures", "really", "yesterday", "dave",
    ).map { padded(it) }

    private fun fromPrefix(text: String): String? {
        val m = prefixMark.find(text) ?: return null
        return codeOf[m.groupValues[1].lowercase()]
    }

    private fun fromNames(text: String): String? = countryNames.firstOrNull { text.contains(it.first) }?.second

    private fun countryOfName(name: String): String? {
        fromPrefix(name)?.let { return it }
        val p = padded(name)
        fromNames(p)?.let { return it }
        val parts = words(name).split(' ')
        val first = parts.firstOrNull()
        val last = parts.lastOrNull()
        if (parts.size > 1 && first in looseWords) return codeOf[first]
        if (parts.size > 1 && last in looseWords) return codeOf[last]
        return null
    }

    private fun countryOfGroup(group: String): String? {
        fromPrefix(group)?.let { return it }
        val p = padded(group)
        fromNames(p)?.let { return it }
        return words(group).split(' ').firstOrNull { it in looseWords }?.let { codeOf[it] }
    }

    /** The country a channel is for ("UK", "US", "DE"…), or null when nothing says. */
    fun country(name: String, group: String?): String? {
        countryOfName(name)?.let { return it }
        group?.takeIf { it.isNotBlank() }?.let { g -> countryOfGroup(g)?.let { return it } }
        val p = padded(name)
        return if (hasAny(p, ukBrands)) "UK" else null
    }

    // ------------------------------------------------------------------ genre

    private class Genre(val key: String, phrases: List<String>) {
        val phrases: List<String> = phrases.map { padded(it) }
    }

    // In this order, so "Sky Sports News" is sport and "Disney Movies" is for kids.
    private val genres = listOf(
        Genre(
            "sport",
            listOf(
                "sport", "sports", "football", "soccer", "premier league", "la liga", "laliga", "bundesliga", "serie a", "ligue 1",
                "champions league", "europa league", "nba", "nfl", "nhl", "mlb", "ufc", "wwe", "boxing", "mma", "f 1", "formula 1",
                "motogp", "motorsport", "motorsports", "golf", "tennis", "cricket", "rugby", "darts", "snooker", "racing", "eurosport",
                "supersport", "sportsnet", "espn", "bein", "dazn", "olympic", "olympics", "setanta", "fight", "fights", "ppv",
            ),
        ),
        Genre(
            "kids",
            listOf(
                "kids", "kid", "children", "cbbc", "cbeebies", "citv", "cartoon", "cartoons", "cartoon network", "cartoonito",
                "nickelodeon", "nick", "nick jr", "nicktoons", "disney channel", "disney junior", "disney jr", "disney xd",
                "boomerang", "tiny pop", "milkshake", "baby tv", "babytv", "pbs kids", "duck tv", "jim jam",
            ),
        ),
        Genre(
            "news",
            listOf(
                "news", "cnn", "jazeera", "msnbc", "euronews", "france 24", "dw", "cnbc", "bloomberg", "weather", "newsmax",
            ),
        ),
        Genre("movies", listOf("movie", "movies", "cinema", "cine", "film", "films", "tcm", "cinemax", "starz")),
        Genre(
            "docs",
            listOf(
                "documentary", "documentaries", "docs", "discovery", "national geographic", "nat geo", "natgeo", "history",
                "animal planet", "smithsonian", "love nature", "curiosity", "crime investigation", "science",
            ),
        ),
        Genre("music", listOf("music", "mtv", "vh 1", "vevo", "box hits", "the box", "kerrang", "trace", "stingray", "mezzo", "radio", "karaoke")),
    )

    private fun genresIn(text: String): List<String> {
        val p = padded(text)
        return genres.filter { g -> hasAny(p, g.phrases) }.map { it.key }
    }

    /**
     * What a channel is about: sport, news, movies, kids, docs or music. The name decides; the group
     * only does when it names exactly one of these (a group of "Entertainment and Movies" says nothing).
     */
    fun genre(name: String, group: String?): String? {
        genresIn(name).firstOrNull()?.let { return it }
        val g = group?.takeIf { it.isNotBlank() } ?: return null
        return genresIn(g).singleOrNull()
    }

    // ------------------------------------------------------------------ quality

    private val is4k = Regex("(?<![a-z0-9])(4k|uhd|2160p?)(?![a-z0-9])")
    private val isFhd = Regex("(?<![a-z0-9])(fhd|1080[pi]?|full ?hd)(?![a-z0-9])")
    private val isHd = Regex("(?<![a-z0-9])(hd|720p?)(?![a-z0-9])")
    private val isSd = Regex("(?<![a-z0-9])(sd|576[pi]?|480p?)(?![a-z0-9])")

    private fun qualityOf(text: String): Int {
        val t = text.lowercase()
        return when {
            is4k.containsMatchIn(t) || t.contains("ᵁᴴᴰ") || t.contains("⁴ᴷ") -> Q_4K
            isFhd.containsMatchIn(t) || t.contains("ᶠᴴᴰ") -> Q_FHD
            isHd.containsMatchIn(t) || t.contains("ᴴᴰ") -> Q_HD
            isSd.containsMatchIn(t) || t.contains("ˢᴰ") -> Q_SD
            else -> Q_UNKNOWN
        }
    }

    /** How sharp the picture is, 0 (not said) to 4 (4K). The name wins over the group. */
    fun quality(name: String, group: String?): Int {
        val n = qualityOf(name)
        if (n != Q_UNKNOWN) return n
        return group?.let { qualityOf(it) } ?: Q_UNKNOWN
    }
}

/**
 * Categories Axon makes up from the tags, by what a channel is about or how sharp it is. Their ids
 * sit below every real category's (and below the favourites, recent and catch-up ones).
 */
object Smart {
    class Def(val id: Long, val name: String, val genre: String? = null, val minQuality: Int = 0)

    const val FIRST = -100L

    val all: List<Def> = listOf(
        Def(-100, "Sport", genre = "sport"),
        Def(-101, "News", genre = "news"),
        Def(-102, "Movies", genre = "movies"),
        Def(-103, "Kids", genre = "kids"),
        Def(-104, "Documentaries", genre = "docs"),
        Def(-105, "Music", genre = "music"),
        Def(-110, "4K", minQuality = ChannelTags.Q_4K),
        Def(-111, "HD and up", minQuality = ChannelTags.Q_HD),
    )

    fun of(id: Long?): Def? = if (id == null || id > FIRST) null else all.firstOrNull { it.id == id }

    /** How many channels are in a smart category, from counts of channels by genre and quality. */
    fun count(def: Def, counts: List<TagCount>): Int = counts.sumOf {
        if ((def.genre == null || it.genre == def.genre) && it.quality >= def.minQuality) it.total else 0
    }
}
