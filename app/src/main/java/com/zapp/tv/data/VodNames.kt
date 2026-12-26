package com.zapp.tv.data

import java.text.Normalizer

/**
 * Reads what a provider calls its films and series ("|EN| Dune (2021) [4K]", "NF - The Crown (US)", "4K-DE - Alien 1979"):
 * the title itself, its year, language and picture, and, from the name of the category it's in, what it's about.
 *
 * Plain Kotlin, so the rules can be tested without a phone.
 */
object VodNames {
    /** Raised whenever the rules change, so names already stored are read again. */
    const val VERSION = 1

    /** Axon's own categories, in the order they come; a title can be in several. [tmdb]: TMDB's genres in it. */
    enum class Genre(val label: String, val tmdb: List<Int>) {
        Action("Action and adventure", listOf(28, 12, 10759)),
        Comedy("Comedy", listOf(35)),
        Drama("Drama", listOf(18, 10766)),
        Crime("Crime and thriller", listOf(80, 53, 9648)),
        SciFi("Sci-fi and fantasy", listOf(878, 14, 10765)),
        Horror("Horror", listOf(27)),
        Family("Family", listOf(10751, 10762)),
        Animation("Animation", listOf(16)),
        Romance("Romance", listOf(10749)),
        Documentary("Documentaries", listOf(99)),
        History("War, history and westerns", listOf(10752, 36, 37, 10768)),
        Reality("Reality and talk", listOf(10764, 10767, 10763)),
        // (New ones only at the end: a title's categories are kept by their place here.)
        Music("Music and concerts", listOf(10402)),
        ;

        val bit: Int get() = 1 shl ordinal
    }

    fun genreBits(tmdbIds: Collection<Int>): Int = Genre.entries.fold(0) { bits, g -> if (g.tmdb.any { it in tmdbIds }) bits or g.bit else bits }

    /** Languages by their place here (0: the name doesn't say, or several at once). Only ever added to at the end. */
    val LANGUAGES: List<Pair<String, String>> = listOf(
        "" to "Not said", "en" to "English", "de" to "German", "fr" to "French", "es" to "Spanish", "it" to "Italian", "pt" to "Portuguese", "nl" to "Dutch",
        "pl" to "Polish", "tr" to "Turkish", "ar" to "Arabic", "hi" to "Hindi and Indian", "ru" to "Russian", "sv" to "Swedish", "no" to "Norwegian", "da" to "Danish",
        "fi" to "Finnish", "el" to "Greek", "ro" to "Romanian", "bg" to "Bulgarian", "hu" to "Hungarian", "cs" to "Czech and Slovak", "sq" to "Albanian", "sr" to "Ex-Yugoslav",
        "fa" to "Persian", "ku" to "Kurdish", "ur" to "Urdu", "pa" to "Punjabi", "ta" to "Tamil", "te" to "Telugu", "ml" to "Malayalam", "kn" to "Kannada",
        "bn" to "Bengali", "ko" to "Korean", "ja" to "Japanese", "zh" to "Chinese", "th" to "Thai", "vi" to "Vietnamese", "id" to "Indonesian and Malay", "tl" to "Filipino",
        "he" to "Hebrew", "uk" to "Ukrainian", "so" to "Somali", "af" to "African",
    )

    fun languageIndex(code: String): Int = LANGUAGES.indexOfFirst { it.first == code }.coerceAtLeast(0)

    class Parsed(
        val title: String,
        val year: Int,
        /** A place in [LANGUAGES]. */
        val language: Int,
        /** 4 for 4K, 3 for 1080p, 2 for 720p, 1 for SD, 0 when it doesn't say. */
        val quality: Int,
        /** Filmed in the cinema: always the last choice. */
        val cam: Boolean,
        /** The same for every version of one title. */
        val look: String,
    )

    /** What the name of a provider's category says about what's in it. */
    class Shelf(val language: Int, val quality: Int, val genre: Genre?, val adult: Boolean)

    // ------------------------------------------------------------------ the words

    private val languageWords: Map<String, String> = buildMap {
        fun lang(code: String, vararg words: String) { for (w in words) put(w, code) }
        lang("en", "en", "eng", "english", "uk", "gb", "us", "usa", "au", "ie", "ca", "nz")
        lang("de", "de", "ger", "german", "deutsch", "at", "ch", "germany")
        lang("fr", "fr", "fra", "fre", "french", "vf", "vff", "vostfr", "truefrench", "france", "francais", "qc")
        lang("es", "es", "esp", "spa", "spanish", "lat", "latino", "latin", "castellano", "mx", "ar-la", "spain")
        lang("it", "it", "ita", "italian", "italy", "italia")
        lang("pt", "pt", "por", "portuguese", "br", "brazil", "portugal", "brasil")
        lang("nl", "nl", "dutch", "ned", "netherlands", "nederland", "be")
        lang("pl", "pl", "pol", "polish", "poland", "polska", "lektor")
        lang("tr", "tr", "tur", "turkish", "turkey", "turk", "turkce")
        lang("ar", "ar", "ara", "arab", "arabic", "ksa", "egy", "egypt", "eg")
        lang("hi", "hi", "hin", "hindi", "in", "ind", "india", "indian", "bollywood")
        lang("ru", "ru", "rus", "russian", "russia")
        lang("sv", "se", "sw", "swe", "swedish", "sweden")
        lang("no", "no", "nor", "norwegian", "norway")
        lang("da", "dk", "dan", "danish", "denmark")
        lang("fi", "fi", "fin", "finnish", "finland")
        lang("el", "gr", "gre", "greek", "greece")
        lang("ro", "ro", "rom", "romanian", "romania")
        lang("bg", "bg", "bul", "bulgarian", "bulgaria")
        lang("hu", "hu", "hun", "hungarian", "hungary")
        lang("cs", "cz", "cs", "cze", "czech", "sk", "slovak", "czechia")
        lang("sq", "al", "alb", "albanian", "albania", "sq", "shqip")
        lang("sr", "exyu", "ex-yu", "yu", "rs", "srb", "serbian", "hr", "cro", "croatian", "ba", "bosnian", "mk", "macedonian", "si", "slovenian")
        lang("fa", "fa", "ir", "per", "persian", "farsi", "iran")
        lang("ku", "ku", "kur", "kurdish", "kurd")
        lang("ur", "ur", "urd", "urdu", "pk", "pak", "pakistan", "pakistani")
        lang("pa", "pb", "punjabi")
        lang("ta", "ta", "tam", "tamil")
        lang("te", "te", "tel", "telugu")
        lang("ml", "ml", "mal", "malayalam")
        lang("kn", "kn", "kan", "kannada")
        lang("bn", "bn", "ben", "bengali", "bangla", "bd")
        lang("ko", "ko", "kr", "kor", "korean", "korea")
        lang("ja", "jp", "ja", "jap", "jpn", "japanese", "japan")
        lang("zh", "cn", "zh", "chi", "chinese", "china", "hk", "tw")
        lang("th", "th", "tha", "thai", "thailand")
        lang("vi", "vn", "vie", "vietnamese", "vietnam")
        lang("id", "id", "indo", "indonesian", "indonesia", "my", "malay", "malaysia")
        lang("tl", "ph", "tl", "filipino", "tagalog", "philippines", "pinoy")
        lang("he", "il", "heb", "hebrew", "israel")
        lang("uk", "ua", "ukr", "ukrainian", "ukraine")
        lang("so", "so", "som", "somali", "somalia")
        lang("af", "af", "afr", "africa", "african", "nollywood")
    }

    private val qualityWords: Map<String, Int> = mapOf(
        "4k" to 4, "uhd" to 4, "2160p" to 4, "2160" to 4, "8k" to 4, "fhd" to 3, "1080p" to 3, "1080" to 3, "fullhd" to 3,
        "hd" to 2, "720p" to 2, "720" to 2, "sd" to 1, "480p" to 1, "576p" to 1, "lq" to 1,
    )

    private val camWords = setOf("cam", "hdcam", "ts", "hdts", "telesync", "camrip", "tc", "hdtc")

    /** Services, and how it was made: say nothing about the title, so they go. */
    private val otherWords = setOf(
        "nf", "netflix", "amz", "amzn", "amazon", "prime", "a+", "apple", "appletv", "atv", "atv+", "d+", "dsnp", "disney", "disney+", "hbo", "max", "hmax", "hulu", "p+", "pmtp", "paramount",
        "paramount+", "osn", "osn+", "shahid", "starz", "stz", "peacock", "pcok", "sky", "now", "crunchyroll", "discovery", "discovery+", "viaplay", "vip", "vod", "new", "top", "multi", "multisub", "multisubs",
        "multi-sub", "multi-subs", "multi-lang", "multilang", "multi-audio", "dual", "dualaudio", "dual-audio", "audio", "sub", "subs", "subbed", "subtitles", "subtitled", "dub", "dubbed", "vo", "vost", "org", "original",
        "hevc", "h265", "x265", "h264", "x264", "hdr", "hdr10", "hdr10+", "dv", "dovi", "dolby", "vision", "atmos", "web", "webdl", "web-dl", "webrip", "bluray", "blu-ray", "bdrip", "brrip", "dvdrip", "hdrip",
        "remux", "60fps", "50fps", "3d", "imax", "3d-sbs", "sbs", "movie", "movies", "film", "films", "series", "tv",
    )

    /** Real words as well as codes: only a tag when a bar or bracket says so, never from "Us: …" or "It - …". */
    private val alsoWords = setOf("us", "it", "in", "no", "so", "my", "id", "max", "now", "new", "top", "he", "at", "be", "original", "prime", "film", "vision", "sky", "movie", "series", "apple", "al", "ma", "pa", "ch", "sub", "dub", "org", "turkey", "africa", "japan", "china", "india", "brazil", "spain", "france")

    // ------------------------------------------------------------------ reading a name

    private class Tags {
        var language = 0
        var quality = 0
        var cam = false
    }

    private val split = Regex("[\\s/_&,.]+")

    /** Whether [text] is nothing but tags; if so what they say goes in [into]. */
    private fun allTags(text: String, into: Tags, strict: Boolean = false): Boolean {
        val words = text.trim().split(split).filter { it.isNotBlank() }
        if (words.isEmpty() || words.size > 6) return false
        val found = Tags()
        for (w in words) {
            val whole = w.lowercase()
            // "4k-a+", "ar-subs", "en+fr".
            val parts = if (known(whole)) listOf(whole) else whole.split('-').flatMap { p -> if (known(p)) listOf(p) else p.split('+') }.filter { it.isNotEmpty() }
            if (parts.isEmpty() || !parts.all { known(it) }) return false
            parts.forEach { p ->
                languageWords[p]?.let { if (found.language == 0) found.language = languageIndex(it) }
                qualityWords[p]?.let { found.quality = maxOf(found.quality, it) }
                if (p in camWords) found.cam = true
            }
        }
        // A bare "Us" or "Max" before a colon or dash is as likely the title.
        if (strict && words.size == 1 && words[0].lowercase() in alsoWords && words[0] != words[0].uppercase()) return false
        if (into.language == 0) into.language = found.language
        into.quality = maxOf(into.quality, found.quality)
        into.cam = into.cam || found.cam
        return true
    }

    private fun known(w: String) = w in languageWords || w in qualityWords || w in otherWords || w in camWords

    private val opened = Regex("^\\s*[|\\[({┃▎★✦●•]+\\s*([^|\\])}┃▎★✦●•]{1,28}?)\\s*[|\\])}┃▎★✦●•]+\\s*[-:]?\\s*")
    private val barred = Regex("^\\s*([^|┃▎★✦●•:]{1,28}?)\\s*[|┃▎★✦●•]+\\s*")
    private val dashed = Regex("^\\s*(.{1,28}?)\\s*(?:\\s[-–—]\\s|:\\s+)")
    private val bracketed = Regex("\\s*[\\[({]([^\\[\\](){}]{1,40})[\\])}]")
    private val yearInBrackets = Regex("[\\[(]\\s*((?:19|20)\\d{2})(?:\\s*[-–]\\s*(?:(?:19|20)\\d{2})?)?\\s*[\\])]")
    private val yearAtEnd = Regex("[\\s\\-–.,]+((?:19|20)\\d{2})$")
    private val seasonAtEnd = Regex("[\\s\\-–:]+(?:s\\d{1,2}|season\\s*\\d{1,2})$", RegexOption.IGNORE_CASE)
    private val regionAtEnd = Regex("\\s*\\((US|UK|AU|NZ|CA)\\)$")
    private val spaces = Regex("\\s+")

    fun read(raw: String, shelf: Shelf? = null, thisYear: Int = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)): Parsed? {
        var s = raw.replace(' ', ' ').replace(spaces, " ").trim()
        if (s.isEmpty()) return null
        val tags = Tags()
        // Tags at the front, as many as there are.
        for (i in 0 until 4) {
            val m = opened.find(s)?.takeIf { allTags(it.groupValues[1], tags) }
                ?: barred.find(s)?.takeIf { allTags(it.groupValues[1], tags) }
                ?: dashed.find(s)?.takeIf { d -> !itIsTheTitle(d.groupValues[1], s.substring(d.range.last + 1)) && allTags(d.groupValues[1], tags, strict = true) }
                ?: break
            val rest = s.substring(m.range.last + 1).trim()
            if (rest.isEmpty()) break
            s = rest
        }
        var year = 0
        yearInBrackets.findAll(s).lastOrNull()?.takeIf { it.range.first > 0 }?.let { m ->
            year = m.groupValues[1].toInt()
            s = (s.substring(0, m.range.first) + " " + s.substring(m.range.last + 1)).replace(spaces, " ").trim()
        }
        // The same title in two countries (The Office) is two titles.
        var region = ""
        // Brackets that only hold tags, and tags left standing at the end.
        for (i in 0 until 6) {
            val r = regionAtEnd.find(s)
            if (r != null && r.range.first > 0 && region.isEmpty()) {
                region = r.groupValues[1]
                if (tags.language == 0) tags.language = languageIndex("en")
                s = s.substring(0, r.range.first).trim()
                continue
            }
            val b = bracketed.findAll(s).lastOrNull { it.range.first > 0 && allTags(it.groupValues[1], tags) }
            if (b != null) {
                s = (s.substring(0, b.range.first) + " " + s.substring(b.range.last + 1)).replace(spaces, " ").trim()
                continue
            }
            val last = s.substringAfterLast(' ', "")
            val bare = last.trim('-', '|', '.', ',').lowercase()
            if (s.contains(' ') && (last == "-" || last == "|" || bare in qualityWords && bare.any { it.isDigit() } || bare in setOf("fhd", "uhd", "hevc", "hdcam", "camrip", "hdts", "multisub") || (bare == "hd" && last == "HD") || (bare == "cam" && last == "CAM"))) {
                if (bare.isNotEmpty()) allTags(bare, tags)
                s = s.substringBeforeLast(' ').trim()
                continue
            }
            break
        }
        s = s.trim(' ', '-', '|', '–', '.', ',', ':')
        if (year == 0) {
            yearAtEnd.find(s)?.takeIf { it.range.first > 0 && it.groupValues[1].toInt() in 1915..thisYear + 1 }?.let { m ->
                year = m.groupValues[1].toInt()
                s = s.substring(0, m.range.first).trim(' ', '-', '–', '.', ',')
            }
        }
        seasonAtEnd.find(s)?.takeIf { it.range.first > 0 }?.let { s = s.substring(0, it.range.first).trim() }
        if (year !in 1888..thisYear + 3) year = 0
        // Names with dots for spaces ("The.Matrix").
        if (' ' !in s && raw.count { it == '.' } >= 2) s = s.replace('.', ' ').trim()
        val key = simple(s)
        if (key.isEmpty()) return null
        val title = if (region.isEmpty()) s else "$s ($region)"
        return Parsed(
            title = title,
            year = year,
            language = if (tags.language != 0) tags.language else shelf?.language ?: 0,
            quality = if (tags.quality != 0) tags.quality else shelf?.quality ?: 0,
            cam = tags.cam,
            look = look(title, year),
        )
    }

    /** "IT - Chapter Two", "IT: Welcome to Derry". */
    private fun itIsTheTitle(head: String, rest: String): Boolean =
        head.trim().equals("it", true) && listOf("chapter", "welcome").any { rest.trim().startsWith(it, true) }

    /** A title boiled down to its letters and digits, for telling whether two are the same. */
    fun simple(title: String): String {
        val out = StringBuilder(title.length)
        var plain = true
        for (c in title) if (c.code > 127) { plain = false; break }
        val t = if (plain) title else Normalizer.normalize(title.replace('ß', 's').replace("ł", "l").replace("ø", "o").replace("æ", "ae"), Normalizer.Form.NFD)
        for (c in t) when {
            c == '&' -> out.append("and")
            c.isLetterOrDigit() -> out.append(c.lowercaseChar())
        }
        return out.toString()
    }

    fun look(title: String, year: Int): String = simple(title) + "|" + year

    /** A title's own number, the same every time it's read (FNV-1a, never negative). */
    fun idOf(series: Boolean, look: String): Long {
        var h = -0x340d631b7bdddcdbL
        for (c in (if (series) "s" else "m") + look) {
            h = h xor c.code.toLong()
            h *= 0x100000001b3L
        }
        return h and Long.MAX_VALUE
    }

    // ------------------------------------------------------------------ reading a category

    private val adultWords = Regex("(^|[^a-z])(xxx|adults?|porn\\w*|18\\s*\\+|\\+\\s*18|onlyfans|brazzers|playboy|erotic\\w*|hentai)([^a-z]|$)", RegexOption.IGNORE_CASE)

    private val genreWords: List<Pair<Genre, List<String>>> = listOf(
        Genre.Documentary to listOf("docu", "doku", "documentaries"),
        Genre.Animation to listOf("animation", "animated", "anime", "cartoon"),
        Genre.Family to listOf("kids", "family", "children", "familie", "enfants", "infantil"),
        Genre.Horror to listOf("horror", "horreur", "terror", "korku"),
        Genre.SciFi to listOf("sci-fi", "scifi", "science fiction", "sci fi", "fantasy", "fantastique"),
        Genre.Crime to listOf("crime", "thriller", "krimi", "mystery", "suspense", "policier"),
        Genre.Romance to listOf("romance", "romantic", "romantik", "liebe"),
        Genre.History to listOf("western", "war movies", "history", "historical", "guerre"),
        Genre.Reality to listOf("reality", "talk show", "tv show"),
        Genre.Comedy to listOf("comedy", "comedies", "comedie", "komödie", "komedi", "stand up", "stand-up", "comedia"),
        Genre.Action to listOf("action", "adventure", "aksiyon", "abenteuer", "marvel", "superhero"),
        Genre.Drama to listOf("drama", "drame", "soap"),
        Genre.Music to listOf("concert", "music", "musik", "musique"),
    )

    fun shelf(name: String): Shelf {
        val tags = Tags()
        var s = name.trim()
        for (i in 0 until 4) {
            val m = opened.find(s)?.takeIf { allTags(it.groupValues[1], tags) } ?: barred.find(s)?.takeIf { allTags(it.groupValues[1], tags) }
                ?: dashed.find(s)?.takeIf { allTags(it.groupValues[1], tags, strict = true) } ?: break
            s = s.substring(m.range.last + 1).trim()
            if (s.isEmpty()) break
        }
        // Whole words for languages elsewhere in the name; short codes only from the front ("New in cinemas" isn't Hindi).
        val words = name.lowercase().split(Regex("[^\\p{L}\\p{N}+]+"))
        if (tags.language == 0) tags.language = words.firstNotNullOfOrNull { w -> if (w.length >= 5) languageWords[w]?.let { languageIndex(it) } else null } ?: 0
        if (tags.quality == 0 && words.any { it == "4k" || it == "uhd" }) tags.quality = 4
        val low = name.lowercase()
        return Shelf(tags.language, tags.quality, genreWords.firstOrNull { (_, w) -> w.any { it in low } }?.first, adultWords.containsMatchIn(name))
    }

    /** Every category a provider's own list of genres ("Drama, Crime") puts a title in. */
    fun genresIn(text: String): Int {
        val low = text.lowercase()
        return genreWords.fold(0) { bits, (g, w) -> if (w.any { it in low }) bits or g.bit else bits }
    }

    private val shortTag = Regex("^[A-Z0-9+&]{2,6}\\s*(?:[|]|\\s-)\\s*(?=\\S)")
    private val anyBrackets = Regex("\\s*[\\[({][^\\[\\](){}]*[\\])}]")
    private val cuts = Regex("(?i)[\\s\\-–:]+(?:the\\s+)?(?:director'?s cut|extended(?: (?:cut|edition|version))?|unrated|uncut|remastered|theatrical(?: cut)?|imax(?: edition)?|final cut|special edition|\\d+th anniversary.*)$")

    /**
     * What to look a title up as: its name, then the name without anything a provider may have added that the rules above
     * don't know (a short code in front, words in brackets, "Extended Cut", a second name).
     */
    fun tries(title: String): List<String> {
        val name = withoutRegion(title)
        var plain = name
        for (i in 0 until 2) plain = plain.replace(shortTag, "")
        plain = plain.replace(anyBrackets, "").substringBefore(" / ").substringBefore(" | ").split(Regex("(?i)\\s(?:aka|a\\.k\\.a\\.)\\s")).first()
        plain = plain.replace(cuts, "").replace('_', ' ').replace(spaces, " ").trim(' ', '-', '|', '–', ':', '.', ',')
        return listOf(name, plain).filter { simple(it).isNotEmpty() }.distinctBy { simple(it) }
    }

    private val small = setOf("the", "a", "an", "of", "and", "in", "to")
    private val roman = mapOf("ii" to "2", "iii" to "3", "iv" to "4", "vi" to "6", "vii" to "7", "viii" to "8")

    private fun wordsOf(s: String): Set<String> = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+|['’]"), "")
        .split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() && it !in small }.mapTo(HashSet()) { roman[it] ?: it }

    /** Nearly the same name ("Harry Potter and the Philosopher's Stone", "… Sorcerer's Stone"), but never another part of it. */
    fun near(a: String, b: String): Boolean {
        val x = wordsOf(a)
        val y = wordsOf(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x.filterTo(HashSet()) { w -> w.all { it.isDigit() } } != y.filterTo(HashSet()) { w -> w.all { it.isDigit() } }) return false
        val shared = x.count { it in y }
        return shared >= 0.6 * maxOf(x.size, y.size) || (shared == minOf(x.size, y.size) && shared >= 2)
    }

    /** Without the country at the end ("The Office (US)"), as TMDB has it. */
    fun withoutRegion(title: String): String = title.replace(regionAtEnd, "")

    /** Whether a TMDB title is this one: the same name (or its original one), a year apart at most. */
    fun same(title: String, year: Int, name: String, original: String?, itsYear: Int): Boolean {
        if (year != 0 && itsYear != 0 && kotlin.math.abs(year - itsYear) > 1) return false
        val a = simple(title.replace(regionAtEnd, ""))
        if (a.isEmpty()) return false
        return a == simple(name) || (original != null && a == simple(original)) || a.removePrefix("the") == simple(name).removePrefix("the")
    }
}
