package com.zapp.tv.data

/**
 * Works out which country a channel is for from what its name and group title say. Providers mark
 * it in their own ways ("UK| BBC One HD", "[UK] Sky Sports", a group called "United Kingdom"), so
 * this reads the common ones and leaves a channel untagged when it can't tell, rather than guessing.
 *
 * Plain Kotlin, so the rules can be tested without a phone.
 */
object ChannelTags {
    /** Raised whenever the rules change, so channels already stored are looked at again. */
    const val VERSION = 3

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

    /** The country a short word stands for ("uk", "usa"), or null. */
    internal fun codeFor(word: String): String? = codeOf[word.lowercase()]

    /** The country a name is marked with at its start ("UK: BBC One"), and only that. */
    internal fun prefixCountry(name: String): String? = fromPrefix(name)

    internal fun isCode(word: String): Boolean = word.length <= 4 && codeFor(word) != null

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

    private val anyMark = Regex("^[^A-Za-z0-9]*([A-Za-z0-9&+-]{1,10}(?: [A-Za-z0-9]{1,4})?)\\s*[:|]")
    private val britishMarks = setOf("vip", "now", "sky", "4k", "8k", "uhd", "fhd", "hd", "sport", "sports", "bt", "tnt", "new", "ppv")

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
        // "- NO EVENT STREAMING - | 8K EXCLUSIVE | US: ESPN+ PPV 622": the country is on the part that names the slot.
        if (name.contains("no event", ignoreCase = true) && name.contains('|')) fromPrefix(name.substringAfterLast('|'))?.let { return it }
        countryOfName(name)?.let { return it }
        group?.takeIf { it.isNotBlank() }?.let { g -> countryOfGroup(g)?.let { return it } }
        // "AZ: BBC News" is another country's copy of it, whichever country that is.
        val marked = anyMark.find(name)?.groupValues?.get(1)?.lowercase()
        if (marked != null && marked !in britishMarks) return null
        val p = padded(name)
        return if (hasAny(p, ukBrands)) "UK" else null
    }
}
