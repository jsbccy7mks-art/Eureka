package com.zapp.tv.data

import java.text.Normalizer

/**
 * The Tidy channel list: every channel once, under its country and what it's about. This works out, from a channel's
 * name (and its group where the name doesn't say), which channel it is, which version of it, and where it belongs.
 *
 * Plain Kotlin, so the rules can be tested without a phone.
 */
object Tidy {
    /** Raised whenever the rules change, so the list is made again. */
    const val VERSION = 3

    /** What a channel is about, in the order the lists come. */
    enum class Genre(val label: String) {
        Entertainment("Entertainment"), Films("Films"), Sport("Sport"), News("News"), Kids("Kids"), Documentaries("Documentaries"),
        Music("Music"), Locals("Local stations"), Ppv("PPV and events"), Events("Replays"), Always("24/7 channels"), Radio("Radio"), Other("Other"), Adult("Adult"),
    }

    /** What a channel's name says. */
    class Parsed(
        /** The same for every version of one channel. */
        val look: String,
        /** Its name to show ("Sky Sports F1"). */
        val name: String,
        val genre: Genre,
        /** Its place among the country's well-known channels; [UNKNOWN] when it isn't one. */
        val place: Int,
        /** How good the name says the picture is: higher is better. */
        val quality: Int,
        /** Which part of the country it's for ("Yorkshire"), for the channels that have regions. */
        val region: String?,
    )

    const val UNKNOWN = 100_000

    /** Adult channels have a section of their own, last, whatever country they're from. */
    const val ADULT = "XX"

    fun countryLabel(code: String): String = when (code) {
        "" -> "Other countries"
        ADULT -> "Adult"
        else -> ChannelTags.countryName(code)
    }

    // ------------------------------------------------------------------ the UK's own channels, in order

    /** "Name=another name for it"; the order here is the order in the list. */
    private val uk: Map<Genre, String> = mapOf(
        Genre.Entertainment to "BBC One=BBC 1, BBC Two=BBC 2, ITV1=ITV, Channel 4, Channel 5=5, BBC Three=BBC 3=BBC 3 / CBBC, BBC Four=BBC 4=BBC 4 / CBeebies, ITV2, ITV3, ITV4, ITV Quiz, E4, E4 Extra, More4, 4seven, " +
            "Sky One=Sky 1, Sky Max, Sky Showcase, Sky Atlantic, Sky Witness, Sky Comedy, Sky Mix, Sky Replay, Sky Crime, Sky Arts, Sky Sci-Fi=Syfy, U&Dave=Dave, U&Dave ja vu, U&Drama=Drama, U&Gold=Gold, U&alibi=alibi, U&W=W, " +
            "5STAR, 5USA, 5Action, 5SELECT, Comedy Central, Comedy Central Extra=ComedyXtra=Comedy Cent Xtra, E! Entertainment=E!, Quest, Quest Red, Really, DMAX, TLC, Challenge, Pick=Pick TV, Blaze, Great! TV=Great TV Channel, Great! Mystery, " +
            "That's TV, Rewind TV, Talking Pictures TV=Talking Pictures, CBS Reality, CBS Drama, CBS Justice, Court TV, MTV, HGTV, Food Network, Travel Channel, AMC, Lifetime, London Live, S4C, BBC Alba, BBC Scotland, STV, UTV, RTE One, RTE Two, TG4, Virgin Media One, Virgin Media Two, Virgin Media Three, BET, BBC Brit, BBC First, BBC Lifestyle",
        Genre.Films to "Sky Cinema Premiere=Sky Premiere=Sky Cinema Premier, Sky Cinema Select=Sky Cinema Select/Feel Good, Sky Cinema Hits, Sky Cinema Greats=Sky Greats, Sky Cinema Family=Sky Family, Sky Cinema Action=Sky Action, Sky Cinema Comedy, Sky Cinema Thriller=Sky Thriller, " +
            "Sky Cinema Drama=Sky Drama=Sky Cinema Drama/Christmas, Sky Cinema Sci-Fi/Horror=Sky ScFi/Hor=Sky Cinema Scifi Horror=Sky Cinema Sci-Fi, Sky Cinema Animation, Sky Cinema Christmas, Film4, Great! Movies, Great! Movies Action=Great! Action, Great! Movies Classic=Great Classic, Great! Romance, Legend, Legend Xtra, " +
            "Horror Channel, Horror Xtra, Movies4Men, Paramount=Paramount Network, MUBI",
        Genre.Sport to "Sky Sports Main Event, Sky Sports Premier League, Sky Sports Football, Sky Sports Cricket, Sky Sports F1, Sky Sports Golf, Sky Sports Tennis, Sky Sports Action, Sky Sports NFL, Sky Sports Mix, Sky Sports News, Sky Sports Racing, Sky Sports+, Sky Sports Arena, " +
            "TNT Sports 1=BT Sport 1, TNT Sports 2=BT Sport 2, TNT Sports 3=BT Sport 3, TNT Sports 4=BT Sport 4, TNT Sports 5, TNT Sports 6, TNT Sports 7, TNT Sports 8, TNT Sports 9, TNT Sports 10, TNT Sports Ultimate, " +
            "Eurosport 1, Eurosport 2, Premier Sports 1, Premier Sports 2, Premier Sports Rugby, LaLiga TV, Viaplay Sports 1, Viaplay Sports 2, DAZN, DAZN 1, MUTV, LFC TV=LFCTV, Chelsea TV, Racing TV=Racing, Edge Sport, FreeSports, BFBS Sport 1, BFBS Sport 2",
        Genre.News to "BBC News=BBC News Channel, Sky News, GB News, TalkTV, CNN, CNBC, Bloomberg, Al Jazeera=Al Jazeera En, Euronews, France 24, DW News=DW, BBC World News, BBC Parliament, NBC News Now, Arise News, i24 News, RT News",
        Genre.Kids to "CBBC=BBC CBBC, CBeebies=BBC CBeebies, CITV, Disney Channel, Disney Junior=Disney Jr, Disney XD, Nickelodeon=Nick, Nick Jr=Nick Junior, Nick Jr Too=Nick Junior Too, Nicktoons, Cartoon Network, Cartoonito, Boomerang, Sky Kids, Pop, Pop Max, Tiny Pop, Baby TV",
        Genre.Documentaries to "Sky Documentaries, Sky Nature, Sky History, Sky History 2, Discovery=Discovery Channel, Discovery Science, Discovery Turbo, Discovery History, Discovery+=Discovery Plus, National Geographic=Nat Geo, Nat Geo Wild=National Geographic Wild, " +
            "Animal Planet=Animal Plnt, Crime + Investigation=Crime Investigation, Investigation Discovery=ID, Smithsonian Channel, PBS America, U&Yesterday=Yesterday, U&Eden=Eden, Love Nature, BBC Earth, Together TV",
        Genre.Music to "MTV Music, MTV Hits, MTV Base, MTV Dance, MTV Live, MTV 80s, MTV 90s, 4Music=4 Music, The Box, Box Hits, Kerrang!, Kiss, Magic, Now 70s, Now 80s, Now 90s, Now Rock, That's 60s, That's 70s, That's 80s, That's 90s, Clubland TV, Vevo Pop",
    )

    private val us: Map<Genre, String> = mapOf(
        Genre.Entertainment to "ABC, CBS, NBC, FOX, The CW=CW, PBS, TNT, TBS, USA Network=USA, FX, FXX, AMC, A&E, Bravo, E!=E! Entertainment, Comedy Central, Paramount Network=Paramount, Syfy, Freeform, Lifetime, truTV, BET, BET Her, Oxygen, WE tv, IFC, SundanceTV, OWN, " +
            "MTV, MTV2, VH1, CMT, Pop, GSN=Game Show Network, ION, ION Television, TV Land, TV One, TLC, HGTV, Food Network, Cooking Channel, Travel Channel, Magnolia Network, Logo, Ovation, Reelz, Up TV, INSP, MeTV, Antenna TV, Cozi TV, Laff, Grit, Bounce TV, Court TV, Adult Swim, Telemundo, Univision, UniMas",
        Genre.Films to "HBO, HBO 2, HBO Comedy, HBO Signature, HBO Zone, HBO Family, Cinemax, MoreMax, ActionMax, ThrillerMax, Showtime, Showtime 2, Showtime Extreme, Showtime Next, Showtime Showcase, The Movie Channel, Starz, Starz Edge, Starz Cinema, Starz Comedy, Starz Encore, MGM+, FXM, FX Movie Channel, TCM, " +
            "Hallmark Channel, Hallmark Mystery=Hallmark Movies & Mysteries, Hallmark Family=Hallmark Drama, Lifetime Movies=LMN, Sony Movie Channel",
        Genre.Sport to "ESPN, ESPN2=ESPN 2, ESPNU, ESPNews, ESPN Deportes, FOX Sports 1=FS1, FOX Sports 2=FS2, NBC Sports, CBS Sports Network, NFL Network, NFL RedZone, NBA TV, MLB Network, NHL Network, Golf Channel, Tennis Channel, Big Ten Network, SEC Network, ACC Network, beIN Sports, Willow, FOX Deportes, TUDN",
        Genre.News to "CNN, HLN, FOX News=Fox News Channel, MSNBC=MS NOW, CNBC, FOX Business, NewsNation, Newsmax, OAN=One America News, Bloomberg, C-SPAN, C-SPAN 2, C-SPAN 3, The Weather Channel=Weather Channel, BBC News, Al Jazeera",
        Genre.Kids to "Disney Channel, Disney Junior=Disney Jr, Disney XD, Nickelodeon=Nick, Nick Jr, Nicktoons, TeenNick, Cartoon Network, Boomerang, PBS Kids, Universal Kids, BabyFirst=BabyFirst TV",
        Genre.Documentaries to "Discovery=Discovery Channel, Discovery Life, Science Channel=Discovery Science=Science, National Geographic=Nat Geo, Nat Geo Wild=National Geographic Wild, History=History Channel, History 2=Vice, Animal Planet, Investigation Discovery=ID, American Heroes Channel=AHC, Smithsonian Channel, FYI, Motor Trend, Destination America, Crime + Investigation",
    )

    private class Known(val name: String, val genre: Genre, val place: Int)

    private val ukByKey = byKey(uk)
    private val usByKey = byKey(us)

    private fun byKey(all: Map<Genre, String>): Map<String, Known> = buildMap {
        var place = 0
        for (g in Genre.entries) all[g]?.split(", ")?.forEach { line ->
            val names = line.split('=')
            val k = Known(names[0], g, place++)
            for (n in names) putIfAbsent(GuideMatch.key(n), k)
        }
    }

    // ------------------------------------------------------------------ regions

    /** The parts of the UK to choose from, for BBC One, ITV1 and the like. */
    val regions = listOf("London", "East", "East Midlands", "West Midlands", "North West", "North East", "Yorkshire", "South", "South East", "South West", "West", "Channel Islands", "Scotland", "Wales", "Northern Ireland")

    // Longest first: "south east" before "south".
    private val regionWords = listOf(
        "northern ireland" to "Northern Ireland", "north west" to "North West", "n west" to "North West", "north east" to "North East", "ne" to "North East", "east midlands" to "East Midlands", "e mid" to "East Midlands",
        "west midlands" to "West Midlands", "wm" to "West Midlands", "midlands" to "West Midlands", "south east" to "South East", "s east" to "South East", "south west" to "South West", "s west" to "South West", "west country" to "South West", "westcountry" to "South West",
        "channel island" to "Channel Islands", "channel islands" to "Channel Islands", "ci" to "Channel Islands", "tyne tees" to "North East", "border" to "North East", "yorkshire" to "Yorkshire", "yorks" to "Yorkshire", "yk li" to "Yorkshire", "lincolnshire" to "Yorkshire",
        "granada" to "North West", "anglia" to "East", "meridian" to "South", "central" to "West Midlands", "cambridge" to "East", "oxford" to "South", "scotland" to "Scotland", "wales" to "Wales", "ni" to "Northern Ireland",
        "london" to "London", "england" to "London", "south" to "South", "north" to "North West", "east" to "East", "west" to "West",
    )
    private val itvRegions = setOf("granada", "anglia", "meridian", "central", "yorkshire", "tyne", "border", "westcountry", "west", "wales", "london", "channel")
    private val regional = setOf("bbc1", "bbc2", "itv1", "channel4")

    // ------------------------------------------------------------------ what a name is about

    private val divider = Regex("#{2,}|={3,}|\\*{3,}|_{3,}|-{4,}|[▬━─═]{2,}|[★☆✦]{3,}")
    private val over = Regex("(?i)^\\s*(?:ended|end)\\s*\\|")
    private val noEvent = Regex("(?i)\\s*-?\\s*no event(?: streaming)?(?: now)?\\s*-?\\s*")
    private val adult = Regex("(?i)\\b(?:adults?(?!\\s*swim)|xxx+|x-rated|porn\\w*|playboy|hustler|brazzers|redlight|dorcel|penthouse)\\b|(?<!\\d)18\\s?\\+|\\+\\s?18(?!\\d)|^\\s*xx\\s*[:|]")
    // What a provider calls the group they're in, in a few more languages.
    private val adultGroup = Regex("(?i)\\badult(?:s|e|es|o|os|i)?\\b|\\bx{2,}\\b|\\berot\\w*|\\bsex\\w*|for men\\b")
    // A slot named only by its number, with no word on what's in it: "DAZN PPV 12", "MONO MAX EVENT 3".
    private val slot = Regex("(?i)^[^|]*\\b(?:ppv|events?|game pass|match)\\b\\s*(?:\\|\\s*match\\s*)?\\d*\\s*-?\\s*$|^[^|]*\\b(?:dazn|amazon|espn plus)\\s*\\d+\\s*ppv\\s*$")
    private val ppv = Regex("(?i)\\bppv\\b|no event|\\bevents?\\s*\\d+|\\bgame ?pass\\b|\\bflo\\s?college|\\bflsp\\b|\\bnfhs\\b|\\bespn ?(?:\\+|plus)\\s*\\d|\\bv(?:s|\\.)\\s|\\d{2}:\\d{2}|^\\s*(?:next|uefa|setanta)\\s*\\|")
    private val events = Regex("(?i)\\breplay\\b|\\bhighlights\\b|red button|\\bbbc stream\\b")
    private val stamp = Regex("\\s*\\((?:\\d{4}-\\d{2}-\\d{2}[^)]*)\\)")
    private val exclusive = Regex("(?i)^\\s*(?:\\d+k )?exclusive\\s*$")
    private val countryMark = Regex("^\\s*([A-Za-z]{2,4})\\s*(?::\\s*|(?=\\())")

    private fun withoutCountry(part: String): String =
        countryMark.find(part)?.takeIf { ChannelTags.isCode(it.groupValues[1]) || it.groupValues[1].uppercase() in setOf("MENA", "ARG", "TS", "MA") }?.let { part.substring(it.range.last + 1) } ?: part

    /** "US (ESPN+ 367) | SEC Network: A vs. B (2026-12-29 20:00)" as "SEC Network: A vs. B  ·  ESPN+ 367", and whether there's anything on it. */
    private fun eventName(whole: String): Pair<String, Boolean> {
        val idle = noEvent.containsMatchIn(whole)
        val parts = noEvent.replace(whole, " ").split('|').map { stamp.replace(it, "").trim() }
            .filter { p -> p.any { it.isLetterOrDigit() } && !exclusive.matches(p) }
            .map { part -> nicer(GuideMatch.unmarked(withoutCountry(part))).let { p -> if (p.startsWith("(") && p.indexOf(')') == p.length - 1) p.drop(1).dropLast(1) else p } }
            .filter { it.isNotEmpty() }
        if (parts.isEmpty()) return "" to false
        if (idle) return "${parts.last()} (no event)" to false
        // A slot with nothing written on it: "(FLSP 288) |  (2098-12-31 08:06:13)".
        if (parts.size == 1 && stamp.containsMatchIn(whole) && '|' in whole) return parts[0] to false
        // "A vs B (A vs B)" says it twice.
        val what = parts.last().let { p -> Regex("^(.*?)\\s*\\(([^()]*)\\)$").find(p)?.takeIf { it.groupValues[1].endsWith(it.groupValues[2].trim()) || it.groupValues[2].contains(" vs") }?.groupValues?.get(1) ?: p }
        return (if (parts.size > 1) "$what  ·  ${parts.first()}" else what) to true
    }

    // A club's own slot: "EPL ARSENAL", "LA LIGA - BARCELONA".
    private val club = Regex("(?i)^(?:epl\\b(?!.*bein)|efl\\b|(?:la liga|serie a|bundesliga|ligue 1) - )")
    private val always = Regex("(?i)24/7|\\bsky mix \\w+ (?:\\d+|info)|\\bseries? info$|\\b(?:netflix|apple tv\\+?|prime video|iplayer|hbo|disney\\+?)\\s+(?:series?|premiere|movies?)\\b|reality show \\d|every night!?$")
    // An American network's station in one town: "ABC 7 (KABC) LOS ANGELES".
    private val local = Regex("(?i)^(?:abc|nbc|cbs|fox|cw|the cw|pbs|telemundo|univision|unimas|ion|my ?(?:network ?)?tv|mynetwork)\\b(?!.*\\b(?:news|sports?|business|deportes|life|kids|soul|weather)\\b)")
    private val callSign = Regex("\\b(?!WEST\\b|WACO\\b|KENT\\b|KEY\\b)[KW][A-Z]{2,3}\\b(?:-\\w+)?")
    private val rules: List<Pair<Regex, Genre>> = listOf(
        Regex("(?i)\\bradio\\b|\\bfm\\b|\\bdab\\b") to Genre.Radio,
        Regex("(?i)\\b(?:kids?|cartoon\\w*|nick\\w*|disney (?:jr|junior|xd|channel)|cbeebies|cbbc|boomerang|baby\\w*|junior|jr|toon\\w*|kidz|chu chu|duck tv|minimax|clan|gulli|kika)\\b") to Genre.Kids,
        Regex("(?i)\\bnews\\w*|\\bcnn|\\bcnbc\\b|\\bmsnbc\\b|bloomberg|jazeera|\\bbfm\\b|\\bheadlines\\b|c-?span|weather|\\bparliament\\b|\\bndtv\\b|\\baaj tak\\b|noticias|tagesschau|\\bn-?tv\\b") to Genre.News,
        Regex("(?i)\\bsports?\\w*|\\bespn\\w*|\\bdazn\\b|football|futbol|soccer|\\bgolf\\b|cricket|tennis|\\bnba\\b|\\bnfl\\b|\\bnhl\\b|\\bmlb\\b|\\bufc\\b|\\bwwe\\b|\\bepl\\b|\\befl\\b|la ?liga|serie a|bundesliga|ligue 1|\\bf1\\b|racing|\\btsn\\b|rugby|boxing|fight|\\bbein\\b|eurosport|\\bmutv\\b|motogp|\\bwillow\\b|supersport") to Genre.Sport,
        Regex("(?i)\\b(?:movies?|cinema\\w*|films?|cine\\w*|hbo|cinemax|showtime|starz|epix|mgm\\+?|tcm|action movies|horror|thriller|hallmark)\\b") to Genre.Films,
        Regex("(?i)discovery|\\bnat(?:ional)?\\s*geo\\w*|\\bhistory\\b|animal|documentar\\w*|\\bdocs?\\b|\\bnature\\b|\\bscience\\b|\\bwild\\b|smithsonian|\\bplanet\\b|\\bcuriosity\\b|\\bviasat (?:explore|history|nature)") to Genre.Documentaries,
        Regex("(?i)\\bmusic\\w*|\\bmtv\\b|\\bvh1\\b|\\bvevo\\b|karaoke|- direct$|\\bhits\\b|\\btrace\\b|\\bcmt\\b|\\bdeluxe\\b|\\bstingray\\b") to Genre.Music,
    )
    private val groupRules: List<Pair<Regex, Genre>> = listOf(
        Regex("(?i)24/7|24-7") to Genre.Always,
        Regex("(?i)\\bppv\\b|\\bevents?\\b|replay") to Genre.Events,
        Regex("(?i)radio") to Genre.Radio,
        Regex("(?i)kids?|child|enfant|kinder|infantil|bambini|cartoon") to Genre.Kids,
        Regex("(?i)sports?|football|futbol|soccer|cricket|deportes") to Genre.Sport,
        Regex("(?i)news|noticias|\\binfo\\b|nachrichten") to Genre.News,
        Regex("(?i)movie|cinema|film|\\bcine\\b|peliculas") to Genre.Films,
        Regex("(?i)docu|knowledge|factual|nature") to Genre.Documentaries,
        Regex("(?i)music|musique|musik") to Genre.Music,
        Regex("(?i)entertain|general|variety|generalist|national|series|lifestyle|locals?\\b|network|freeview") to Genre.Entertainment,
    )

    // ------------------------------------------------------------------ names

    private val keepUpper = setOf(
        "bbc", "itv", "cnn", "tnt", "mtv", "mutv", "lfc", "gb", "cbbc", "hgtv", "dmax", "tlc", "qvc", "s4c", "rte", "utv", "stv", "nfl", "nba", "ufc", "wwe", "espn", "amc", "cbs", "nbc", "abc", "hbo", "pbs",
        "usa", "us", "uk", "tv", "id", "ppv", "dazn", "dw", "rt", "nhl", "mlb", "vh1", "tcm", "cnbc", "ndtv", "bet", "cmt", "epl", "efl", "aew", "nxt", "csi", "ncis", "afc", "fc", "flsp", "spfl", "nfhs", "mxgp", "mls", "ncaa", "cw", "abc", "hln", "oan", "ifc", "gsn", "own", "lmn", "fyi", "aka", "ii", "iii", "tsn", "ctv", "cbc", "bfbs", "gbc", "jml", "fxx", "fx", "aaj", "ary", "atn", "ptc", "b4u", "zdf", "ard", "rtl", "tf1", "ytv", "nesn", "msnbc", "ahc", "bfm", "ssc", "mbc", "osn", "edm", "ci", "ni",
    )

    /** "SKY SPORTS F1" as "Sky Sports F1"; a name that isn't shouted is left as it is. */
    private fun nicer(name: String): String {
        val n = Normalizer.normalize(name, Normalizer.Form.NFKC).filter { it.isLetterOrDigit() || it.isWhitespace() || it in "&+!'’.,/:()-" }.replace(Regex("\\s+"), " ").trim(' ', '-', ':', '/', ',')
        if (n.any { it.isLowerCase() }) return n
        return n.split(' ').joinToString(" ") { w ->
            val bare = w.filter { it.isLetterOrDigit() }.lowercase()
            when {
                bare in keepUpper || bare.any { it.isDigit() } -> w
                bare.length in 2..3 && bare.none { it in "aeiouy" } -> w
                else -> w.lowercase().let { l -> buildString { var up = true; for (ch in l) { append(if (up && ch.isLetter()) ch.uppercaseChar() else ch); up = ch in "-/(&." } } }
            }
        }
    }

    private val res8 = Regex("(?i)(?<![a-z0-9])(?:8k|4320p?)(?![a-z0-9])")
    private val res4 = Regex("(?i)(?<![a-z0-9])(?:4k|uhd|2160p?|3840p?)(?![a-z0-9])")
    private val resRaw = Regex("(?i)(?<![a-z0-9])raw(?![a-z0-9])")
    private val resFull = Regex("(?i)(?<![a-z0-9])(?:fhd|1080[pi]?)(?![a-z0-9])")
    private val resHd = Regex("(?i)(?<![a-z0-9])(?:hd|720p?)(?![a-z0-9])")
    private val resSd = Regex("(?i)(?<![a-z0-9])(?:sd|lq|low|480[pi]?|576[pi]?)(?![a-z0-9])")
    private val hevc = Regex("(?i)(?<![a-z0-9])(?:hevc|[hx]\\.?265)(?![a-z0-9])")
    private val spare = Regex("(?i)(?<![a-z0-9])(?:backup|bkup|alt|low bw)(?![a-z0-9])")

    /** Raw is the broadcast untouched, so it's the best of the ordinary HD ones; a backup is only that. */
    private fun qualityOf(plain: String): Int {
        val base = when {
            res8.containsMatchIn(plain) -> 405
            res4.containsMatchIn(plain) -> 400
            resRaw.containsMatchIn(plain) -> 320
            resFull.containsMatchIn(plain) -> 300
            resHd.containsMatchIn(plain) -> 200
            resSd.containsMatchIn(plain) -> 50
            else -> 150
        }
        return base + (if (hevc.containsMatchIn(plain)) 0 else 2) - (if (spare.containsMatchIn(plain)) 60 else 0)
    }

    /** The same scale for a picture that has been seen (its height), whatever the name says. */
    fun qualityOfHeight(height: Int): Int = when {
        height >= 1600 -> 402
        height >= 900 -> 310
        height >= 650 -> 200
        else -> 50
    }

    /** What sets a version apart, for the Versions list: "4K, HEVC", "RAW", "HD". */
    fun versionLabel(name: String, height: Int?): String {
        val n = Normalizer.normalize(name, Normalizer.Form.NFKC)
        val said = when {
            res8.containsMatchIn(n) -> "8K"
            res4.containsMatchIn(n) -> "4K"
            resFull.containsMatchIn(n) -> "Full HD"
            resHd.containsMatchIn(n) -> "HD"
            resSd.containsMatchIn(n) -> "SD"
            else -> null
        }
        val seen = height?.let { if (it >= 1600) "4K" else if (it >= 900) "Full HD" else if (it >= 650) "HD" else "SD" }
        val parts = listOfNotNull(seen ?: said, if (resRaw.containsMatchIn(n)) "RAW" else null, if (hevc.containsMatchIn(n)) "HEVC" else null, if (spare.containsMatchIn(n)) "Backup" else null)
        return parts.ifEmpty { listOf("Standard") }.joinToString(" · ") + if (seen != null && said != null && seen != said) "  (called $said)" else ""
    }

    private val mark = Regex("^[^A-Za-z0-9]*([A-Za-z0-9&+ -]{1,12}?)\\s*[:|]")

    // A provider's own label before a channel whose country is known: "NOW: SKY SPORTS F1", "VIP: ...".
    private val mine = Regex("(?i)^[^A-Za-z0-9]*(?:now|vip|sky|sports?|new)\\s*[:|]\\s*")

    /** What [name] is, or null for something that isn't a channel to list: a heading, or an event that's over. */
    fun read(name: String, group: String?, country: String?): Parsed? {
        val whole = Normalizer.normalize(name, Normalizer.Form.NFKC)
        if (divider.containsMatchIn(whole) || over.containsMatchIn(whole)) return null
        // (Group titles are often in small capitals, which only read as letters once made ordinary.)
        val section = group?.let { Normalizer.normalize(it, Normalizer.Form.NFKC) }
        if (adult.containsMatchIn(whole) || (section != null && (adult.containsMatchIn(section) || adultGroup.containsMatchIn(section)))) {
            val bare = GuideMatch.plain(whole.replace(Regex("(?i)^[^A-Za-z0-9]*(?:adults?|xxx?|18\\+)\\s*[:|]\\s*"), ""))
            // Only the same name in another quality is the same channel here: nothing else is known about them.
            val key = GuideMatch.unmarked(whole).lowercase().filter { it.isLetterOrDigit() }.ifEmpty { return null }
            return Parsed("$ADULT|$key", nicer(bare).ifBlank { whole.trim() }, Genre.Adult, UNKNOWN, qualityOf(whole), null)
        }
        val said = if (country == null) name else mine.replace(whole, "")
        val plain = GuideMatch.plain(said)
        if (plain.isBlank()) return null
        val quality = qualityOf(whole)
        // Event slots are each their own, by their whole name: those with something on first.
        if (ppv.containsMatchIn(whole)) {
            val (shown, on) = eventName(whole)
            if (shown.isEmpty()) return null
            val waiting = !on || slot.containsMatchIn(plain)
            return Parsed((country ?: "?") + "|ppv|" + whole.lowercase().filter { it.isLetterOrDigit() || it == '+' }, shown, Genre.Ppv, UNKNOWN + if (waiting) 1_000 else 0, quality, null)
        }
        val prefix = mark.find(whole)?.groupValues?.get(1)?.trim()?.lowercase().orEmpty()

        var (words, shift) = GuideMatch.wordsOf(said)
        // "UK BBC ONE", with nothing between the country and the name.
        if (words.size > 1 && country != null && words[0].length == 2 && ChannelTags.codeFor(words[0]) == country) words = words.drop(1)
        if (words.isEmpty()) return null
        // "ITV Granada" is ITV1 there.
        if (country == "UK" && words.size > 1 && words[0] == "itv" && words[1] in itvRegions) words = listOf("itv", "1") + words.drop(1)
        var region: String? = null
        if (country == "UK" && words.size > 2) {
            val base = GuideMatch.keyOf(words.take(2))
            if (base in regional) {
                val rest = " " + words.drop(2).filter { it != "+" }.joinToString(" ") + " "
                regionWords.firstOrNull { rest.contains(" ${it.first} ") }?.let {
                    region = it.second
                    words = words.take(2)
                }
            }
        }
        val key = GuideMatch.keyOf(words)
        if (key.isEmpty()) return null
        val known = when (country) {
            "UK", "IE" -> ukByKey[key]
            "US" -> usByKey[key]
            else -> null
        }
        // Local stations: the town (often in brackets) is what tells them apart.
        if (known == null && country == "US" && local.containsMatchIn(plain)) {
            val town = GuideMatch.plain(said.replace(Regex("\\(\\w\\)"), " ").replace(Regex("[\\[\\]()]"), " "))
            val short = town.replace(callSign, " ").replace(Regex("\\s+"), " ").trim()
            return Parsed("US|" + GuideMatch.key(town), nicer(if (' ' in short) short else town), Genre.Locals, UNKNOWN, quality, null)
        }
        // Channels that don't say where they're from are only the same one within the same part of the list.
        val look = (country ?: "?$prefix") + "|" + (known?.let { GuideMatch.key(it.name) } ?: key) + if (shift > 0) "+$shift" else ""
        val later = if (shift > 0) " +${shift / 60}" else ""
        if (known != null) return Parsed(look, known.name + later, known.genre, known.place + if (shift > 0) 1_000 else 0, quality, region)
        val genre = when {
            always.containsMatchIn(whole) || prefix == "24/7" -> Genre.Always
            events.containsMatchIn(whole) || club.containsMatchIn(plain) -> Genre.Events
            else -> rules.firstOrNull { it.first.containsMatchIn(plain) }?.second
                ?: section?.let { g -> groupRules.firstOrNull { it.first.containsMatchIn(g) }?.second }
                ?: Genre.Other
        }
        val shown = nicer(plain).replace(Regex("\\s*\\+\\s*\\d$"), "").replace(Regex("^24/7:? (?=\\S)"), "")
        return Parsed(look, shown.ifBlank { name } + later, genre, UNKNOWN, quality, region)
    }

    /** Lower comes first: your region, what you picked, then the best picture; one that just failed goes last. */
    fun rank(p: Parsed, region: String, height: Int?, picked: Boolean, failed: Boolean): Int {
        val where = when (p.region) {
            region -> 4_000
            // Without a region it's the ordinary one, which is London's.
            null -> if (region == "London") 4_000 else 3_000
            "London" -> 2_000
            else -> 1_000
        }
        return -(where + (height?.let { qualityOfHeight(it) } ?: p.quality) + (if (picked) 50_000 else 0) - (if (failed) 100_000 else 0))
    }

    // ------------------------------------------------------------------ the list's own ids

    /**
     * The country and category lines need ids beside the provider's categories (which are above 0) and Axon's own lists
     * (-1 to -10): a country's two letters and the genre, as a number below -100,000. Genre null is the country's All line.
     */
    fun id(country: String, genre: Genre?): Long = -(100_000L + code(country) * 100L + (genre?.ordinal?.plus(1) ?: 0))

    /** The line that opens and closes a country. */
    fun headingId(country: String): Long = -(100_000L + code(country) * 100L + 99)

    fun isId(id: Long?): Boolean = id != null && id <= -100_000L

    fun isHeading(id: Long?): Boolean = isId(id) && (-id!! - 100_000L) % 100 == 99L

    fun genreOf(id: Long): Genre? = ((-id - 100_000L) % 100).toInt().let { if (it in 1..Genre.entries.size) Genre.entries[it - 1] else null }

    fun countryOf(id: Long): String {
        val c = ((-id - 100_000L) / 100).toInt()
        return if (c == 0) "" else "${'A' + (c - 1) / 26}${'A' + (c - 1) % 26}"
    }

    private fun code(country: String): Int = if (country.length != 2) 0 else (country[0] - 'A') * 26 + (country[1] - 'A') + 1
}
