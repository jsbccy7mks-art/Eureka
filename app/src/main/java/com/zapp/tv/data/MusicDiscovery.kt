package com.zapp.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** A Music Home row: songs, or albums, or artists. */
data class MusicRow(
    val id: String,
    val title: String,
    val tracks: List<MusicTrack> = emptyList(),
    val albums: List<MusicAlbum> = emptyList(),
    val artists: List<MusicArtist> = emptyList(),
    val playlists: List<MusicPlaylist> = emptyList(),
)

/** Lyrics: timed lines (ms) when there are any, otherwise plain text. */
data class Lyrics(val lines: List<Pair<Long, String>>, val plain: String?)

/** A short official music-video preview from Apple (about 30 seconds, a plain video file). */
data class MusicClip(val title: String, val artist: String, val url: String, val art: String?)

/** Artist photo, banner and story (TheAudioDB). */
data class ArtistInfo(val photo: String?, val banner: String?, val bio: String?)

/**
 * What to listen to, and what goes with it, from free public services: charts (the UK's most
 * played, and Deezer's worldwide chart), new releases and similar artists (Deezer), artist photos
 * and stories (TheAudioDB) and synced lyrics (LRCLIB). None of these play music: songs found here
 * are matched to your music add-ons when you play them (see [MusicAddons]).
 */
class MusicDiscovery(private val http: OkHttpClient) {
    /** Songs and albums found here aren't from an add-on yet; they're matched when played or opened. */
    companion object {
        const val UNMATCHED = ""
        /** Mixes Axon makes from your listening (opened like a playlist). */
        const val MIX = "builtin.mix"
        const val LIKED_MIX = "mix:liked"

        /** Mood shortcuts: id, name on the tile, and what to look for. */
        val MOODS = listOf(
            Triple("chill", "Chill", "chill vibes"),
            Triple("workout", "Workout", "workout"),
            Triple("party", "Party", "party hits"),
            Triple("focus", "Focus", "focus study"),
        )
        /** The "add-on" of a track that is an Apple music-video preview (its streamUrl is the video file). */
        const val CLIP = "builtin.apple-clip"
    }

    private val cache = HashMap<String, Pair<Long, Any>>()

    @Suppress("UNCHECKED_CAST")
    private fun <T> cached(key: String, maxAgeMs: Long, load: () -> T): T {
        synchronized(cache) { cache[key] }?.let { (at, v) -> if (System.currentTimeMillis() - at < maxAgeMs) return v as T }
        val v = load()
        if (v != null && !(v is List<*> && v.isEmpty())) synchronized(cache) { cache[key] = System.currentTimeMillis() to (v as Any) }
        return v
    }

    private fun json(url: String): String? {
        for (attempt in 0..2) {
            val body = runCatching {
                http.newCall(Request.Builder().url(url).header("User-Agent", "Axon (Android TV)").build()).execute().use { r ->
                    if (r.isSuccessful) r.body?.string() else null
                }
            }.getOrNull()
            // Deezer answers "quota exceeded" with a normal reply when too many questions arrive at
            // once (Music Home asks dozens). Wait a moment and ask again, instead of calling it empty.
            val busy = body != null && body.length < 300 && body.contains("Quota limit", ignoreCase = true)
            if (body != null && !busy) return body
            if (!busy) return null
            Thread.sleep(700L * (attempt + 1))
        }
        return null
    }

    private fun JSONArray?.objects(): List<JSONObject> = (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }
    private fun JSONObject.s(n: String): String? = if (isNull(n)) null else optString(n).takeIf { it.isNotBlank() && it != "null" }

    private fun unmatched(title: String, artist: String, album: String?, art: String?, sec: Int?, isrc: String? = null) =
        MusicTrack("q:$title|$artist", title, artist, album, sec, art, isrc, null, UNMATCHED)

    // ---- UK charts (the most played songs and albums in the UK)

    private fun ukFeed(kind: String): List<JSONObject> {
        val body = json("https://rss.applemarketingtools.com/api/v2/gb/music/most-played/50/$kind.json") ?: return emptyList()
        return runCatching { JSONObject(body).optJSONObject("feed")?.optJSONArray("results").objects() }.getOrDefault(emptyList())
    }

    private fun bigArt(u: String?) = u?.replace("100x100bb", "600x600bb")

    suspend fun ukSongs(): List<MusicTrack> = withContext(Dispatchers.IO) {
        cached("ukSongs", 3 * 3_600_000L) {
            ukFeed("songs").mapNotNull { o ->
                val t = o.s("name") ?: return@mapNotNull null
                unmatched(t, o.s("artistName").orEmpty(), null, bigArt(o.s("artworkUrl100")), null)
            }
        }
    }

    suspend fun ukAlbums(): List<MusicAlbum> = withContext(Dispatchers.IO) {
        cached("ukAlbums", 3 * 3_600_000L) {
            ukFeed("albums").mapNotNull { o ->
                val t = o.s("name") ?: return@mapNotNull null
                MusicAlbum("q:$t|${o.s("artistName").orEmpty()}", t, o.s("artistName"), bigArt(o.s("artworkUrl100")), o.s("releaseDate")?.take(4), null, UNMATCHED)
            }
        }
    }

    // ---- Deezer: worldwide chart, new releases, similar artists

    private fun deezerTrack(o: JSONObject): MusicTrack? {
        val t = o.s("title") ?: return null
        val al = o.optJSONObject("album")
        return unmatched(t, o.optJSONObject("artist")?.s("name").orEmpty(), al?.s("title"), al?.s("cover_xl") ?: al?.s("cover_big"), o.optInt("duration").takeIf { it > 0 }, o.s("isrc"))
    }

    suspend fun worldChart(): List<MusicTrack> = withContext(Dispatchers.IO) {
        cached("world", 3 * 3_600_000L) {
            val body = json("https://api.deezer.com/chart/0/tracks?limit=50") ?: return@cached emptyList()
            runCatching { JSONObject(body).optJSONArray("data").objects().mapNotNull { deezerTrack(it) } }.getOrDefault(emptyList())
        }
    }

    suspend fun newReleases(): List<MusicAlbum> = withContext(Dispatchers.IO) {
        cached("releases", 6 * 3_600_000L) {
            val body = json("https://api.deezer.com/editorial/0/releases?limit=40") ?: return@cached emptyList()
            runCatching {
                JSONObject(body).optJSONArray("data").objects().mapNotNull { o ->
                    val t = o.s("title") ?: return@mapNotNull null
                    val artist = o.optJSONObject("artist")?.s("name")
                    MusicAlbum("q:$t|${artist.orEmpty()}", t, artist, o.s("cover_xl") ?: o.s("cover_big"), o.s("release_date")?.take(4), null, UNMATCHED)
                }
            }.getOrDefault(emptyList())
        }
    }

    private fun deezerArtistId(name: String): Long? {
        fun find(q: String): Long? {
            val u = "https://api.deezer.com/search/artist".toHttpUrl().newBuilder().addQueryParameter("q", q).addQueryParameter("limit", "1").build()
            val body = json(u.toString()) ?: return null
            return runCatching { JSONObject(body).optJSONArray("data").objects().firstOrNull()?.optLong("id")?.takeIf { it > 0 } }.getOrNull()
        }
        // "A & B" or "A feat. B" finds nobody: fall back to the first name.
        val first = name.split(" & ", " feat. ", " ft. ", " x ").first().trim()
        return find(name) ?: if (first.isNotBlank() && first != name) find(first) else null
    }

    /** Artists like [name]. */
    suspend fun similarArtists(name: String): List<MusicArtist> = withContext(Dispatchers.IO) {
        cached("similar:$name", 24 * 3_600_000L) {
            val id = deezerArtistId(name) ?: return@cached emptyList()
            val body = json("https://api.deezer.com/artist/$id/related?limit=12") ?: return@cached emptyList()
            runCatching {
                JSONObject(body).optJSONArray("data").objects().mapNotNull { o ->
                    val n = o.s("name") ?: return@mapNotNull null
                    MusicArtist("q:$n", n, o.s("picture_xl") ?: o.s("picture_big"), emptyList(), UNMATCHED)
                }
            }.getOrDefault(emptyList())
        }
    }

    /** A mix of songs by artists like [name] (a few each), for "More like" and for carrying on when a queue ends. */
    suspend fun similarSongs(name: String, perArtist: Int = 2, artists: Int = 8): List<MusicTrack> = withContext(Dispatchers.IO) {
        cached("similarSongs:$name", 12 * 3_600_000L) {
            similarArtistsBlocking(name).take(artists).flatMap { a ->
                val id = deezerArtistId(a) ?: return@flatMap emptyList()
                val body = json("https://api.deezer.com/artist/$id/top?limit=$perArtist") ?: return@flatMap emptyList()
                runCatching { JSONObject(body).optJSONArray("data").objects().mapNotNull { deezerTrack(it) } }.getOrDefault(emptyList())
            }.shuffled()
        }
    }

    /** A radio of [name]: some of their best-known songs mixed with songs by artists like them. */
    suspend fun radio(name: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        val own = deezerArtistId(name)?.let { id ->
            json("https://api.deezer.com/artist/$id/top?limit=8")?.let { body ->
                runCatching { JSONObject(body).optJSONArray("data").objects().mapNotNull { deezerTrack(it) } }.getOrNull()
            }
        }.orEmpty()
        val others = similarSongs(name, perArtist = 3, artists = 10)
        // Theirs spread through the mix, not all at the start.
        val mix = ArrayList<MusicTrack>()
        val a = own.shuffled().iterator()
        others.forEachIndexed { i, t ->
            if (i % 3 == 0 && a.hasNext()) mix += a.next()
            mix += t
        }
        a.forEachRemaining { mix += it }
        mix.distinctBy { it.title.lowercase() + "|" + it.artist.lowercase() }
    }

    // ---- Apple's music-video previews (iTunes Search: free, no key)

    private fun clipNorm(s: String) = s.lowercase()
        .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .substringBefore(" - ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()

    private fun firstArtist(name: String) = name.split(" & ", ", ", " feat. ", " ft. ", " x ").first().trim()

    private fun sameArtist(found: String, wanted: String): Boolean {
        val f = clipNorm(found)
        val w = clipNorm(wanted)
        return w.isNotEmpty() && (f.contains(w) || w.contains(f))
    }

    /** Music-video previews from Apple's catalogue for [term], as clips (their previews are https, so TVs allow them). */
    private fun appleClips(term: String, limit: Int): List<MusicClip>? {
        val u = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .addQueryParameter("entity", "musicVideo")
            .addQueryParameter("country", "GB")
            .addQueryParameter("limit", limit.toString())
            .build()
        val body = json(u.toString()) ?: return null // no answer (offline, or Apple is limiting questions)
        return runCatching {
            JSONObject(body).optJSONArray("results").objects().mapNotNull { o ->
                val url = o.s("previewUrl")?.replaceFirst("http://", "https://")?.takeIf { it.startsWith("https://") } ?: return@mapNotNull null
                val title = o.s("trackName") ?: return@mapNotNull null
                MusicClip(title, o.s("artistName").orEmpty(), url, o.s("artworkUrl100")?.replace("100x100bb", "480x270bb"))
            }
        }.getOrNull()
    }

    /** Apple's preview of [artist]'s official video for [title], when it has one (a short loop to play behind the song). */
    suspend fun videoPreview(title: String, artist: String): String? = withContext(Dispatchers.IO) {
        val a = firstArtist(artist)
        if (title.isBlank() || a.isBlank()) return@withContext null
        // "" is remembered for "Apple answered, and has no video of it", so that isn't asked again every time.
        cached<String?>("clip:${a.lowercase()}|${title.lowercase()}", 12 * 3_600_000L) {
            val want = clipNorm(title)
            val found = appleClips("$a ${title.substringBefore(" (").substringBefore(" - ")}", 10) ?: return@cached null
            found.firstOrNull { sameArtist(it.artist, a) && clipNorm(it.title).let { t -> t == want || t.startsWith(want) || want.startsWith(t) } }?.url ?: ""
        }?.ifEmpty { null }
    }

    /** Apple's previews of [artist]'s music videos, most relevant first. */
    suspend fun artistPreviews(artist: String): List<MusicClip> = withContext(Dispatchers.IO) {
        val a = firstArtist(artist)
        if (a.length < 2) return@withContext emptyList()
        cached("clips:${a.lowercase()}", 12 * 3_600_000L) {
            (appleClips(a, 25) ?: emptyList()).filter { sameArtist(it.artist, a) }.distinctBy { clipNorm(it.title) }
        }
    }

    /** A check for Settings: Apple's answer for one well-known song and artist, and whether a preview downloads. */
    suspend fun testPreviews(): String = withContext(Dispatchers.IO) {
        val lines = ArrayList<String>()
        val raw = appleClips("The Weeknd Blinding Lights", 10)
        lines += "5. Apple search: " + when {
            raw == null -> "no answer from Apple (offline, or it is limiting questions for a minute)."
            raw.isEmpty() -> "answered, with no music videos for it."
            else -> "${raw.size} music videos came back (first: \"${raw.first().title}\" by ${raw.first().artist})."
        }
        val song = videoPreview("Blinding Lights", "The Weeknd")
        lines += "6. Preview of the song: " + (song?.let { "matched (${it.substringAfter("://").substringBefore("/")})." } ?: "no match.")
        val artist = artistPreviews("The Weeknd")
        lines += "7. Previews for the artist: " + if (artist.isEmpty()) "none." else "${artist.size} found."
        val url = song ?: artist.firstOrNull()?.url
        if (url != null) {
            val code = runCatching {
                http.newCall(Request.Builder().url(url).header("Range", "bytes=0-1023").build()).execute().use { it.code.toString() }
            }.getOrElse { "error (${it.javaClass.simpleName})" }
            lines += "8. Downloading a preview: code $code (200 or 206 is good)."
        }
        lines.joinToString("\n")
    }

    // ---- Axon's own mixes, from what you play

    /**
     * The artists you like most, most first: every song in Recently played counts once and every song
     * you've liked counts three times, so a few likes outweigh a lot of plays.
     */
    fun topArtists(recent: List<MusicTrack>, n: Int = 5, liked: List<MusicTrack> = emptyList()): List<String> {
        val counts = LinkedHashMap<String, Int>()
        fun add(t: MusicTrack, weight: Int) {
            val a = t.artist.split(" & ", ", ").first().trim()
            if (a.isNotBlank()) counts[a] = (counts[a] ?: 0) + weight
        }
        recent.forEach { add(it, 1) }
        liked.forEach { add(it, 3) }
        return counts.entries.sortedByDescending { it.value }.map { it.key }.take(n)
    }

    /** Mix cards for Home: Your Mix, Discover, a Liked Mix, and a mix for each artist you like most. */
    fun mixes(recent: List<MusicTrack>, liked: List<MusicTrack> = emptyList()): List<MusicPlaylist> {
        val top = topArtists(recent, 4, liked)
        if (top.isEmpty()) return emptyList()
        val pool = liked + recent
        val art = { a: String -> pool.firstOrNull { it.artist.contains(a, true) && it.artwork != null }?.artwork }
        return buildList {
            add(MusicPlaylist("mix:you", "Your Mix", top.take(3).joinToString(", "), art(top[0]), null, MIX))
            add(MusicPlaylist("mix:discover", "Discover", "New to you, from what you play", art(top.getOrElse(1) { top[0] }), null, MIX))
            if (liked.size >= 3) add(MusicPlaylist(LIKED_MIX, "Liked Mix", "Your likes, and more like them", liked.firstOrNull { it.artwork != null }?.artwork, null, MIX))
            top.forEach { a -> add(MusicPlaylist("mix:artist:$a", "$a Mix", "$a and artists like them", art(a), null, MIX)) }
        }
    }

    /** The artists you like most, dealt into up to three groups (the 1st, 4th and 7th together, and so on). */
    private fun dailyGroups(recent: List<MusicTrack>, liked: List<MusicTrack>): List<List<String>> {
        val top = topArtists(recent, 9, liked)
        if (top.size < 3) return emptyList()
        return (0 until 3).map { k -> top.filterIndexed { i, _ -> i % 3 == k } }.filter { it.isNotEmpty() }
    }

    /** Three Daily Mixes for Home, each built round a few of the artists you like most (new songs every day). */
    fun dailyMixes(recent: List<MusicTrack>, liked: List<MusicTrack>): List<MusicPlaylist> {
        val pool = liked + recent
        val art = { a: String -> pool.firstOrNull { it.artist.contains(a, true) && it.artwork != null }?.artwork }
        return dailyGroups(recent, liked).mapIndexed { k, group ->
            val names = if (group.size > 2) group.take(2).joinToString(", ") + " and more" else group.joinToString(", ")
            MusicPlaylist("mix:daily:$k", "Daily Mix ${k + 1}", names, art(group[0]), null, MIX)
        }
    }

    /** Albums by [artists] released in the last six months, newest first. */
    suspend fun newFromArtists(artists: List<String>): List<MusicAlbum> = withContext(Dispatchers.IO) {
        cached("newFrom:" + artists.joinToString("|"), 6 * 3_600_000L) {
            val cutoff = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(System.currentTimeMillis() - 180L * 86_400_000L))
            artists.flatMap { a ->
                val id = deezerArtistId(a) ?: return@flatMap emptyList()
                val body = json("https://api.deezer.com/artist/$id/albums?limit=8") ?: return@flatMap emptyList()
                runCatching {
                    JSONObject(body).optJSONArray("data").objects().mapNotNull { o ->
                        val date = o.s("release_date") ?: return@mapNotNull null
                        if (date < cutoff) return@mapNotNull null
                        val t = o.s("title") ?: return@mapNotNull null
                        date to MusicAlbum("q:$t|$a", t, a, o.s("cover_xl") ?: o.s("cover_big"), date.take(4), null, UNMATCHED)
                    }
                }.getOrDefault(emptyList())
            }.sortedByDescending { it.first }.map { it.second }.distinctBy { it.id }.take(20)
        }
    }

    /**
     * An artist's releases, newest first: albums, singles and EPs, each with its exact date (from Deezer,
     * which knows the dates and the kind). Releases that haven't come out yet are left out, and so are
     * repeats of the same title (deluxe and radio-edit versions).
     */
    suspend fun latestReleases(name: String): List<MusicRelease> = withContext(Dispatchers.IO) {
        cached("releases:$name", 6 * 3_600_000L) {
            val id = deezerArtistId(name) ?: return@cached emptyList()
            val body = json("https://api.deezer.com/artist/$id/albums?limit=100") ?: return@cached emptyList()
            val today = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            val extra = Regex("\\s*[(\\[].*$")
            runCatching {
                JSONObject(body).optJSONArray("data").objects().mapNotNull { o ->
                    val date = o.s("release_date") ?: return@mapNotNull null
                    if (date > today) return@mapNotNull null
                    val t = o.s("title") ?: return@mapNotNull null
                    val type = when (o.s("record_type")?.lowercase()) {
                        "single" -> "Single"
                        "ep" -> "EP"
                        else -> "Album"
                    }
                    MusicRelease(MusicAlbum("q:$t|$name", t, name, o.s("cover_xl") ?: o.s("cover_big"), date.take(4), null, UNMATCHED), type, date)
                }
                    .sortedByDescending { it.date }
                    .distinctBy { it.type + ":" + it.album.title.lowercase().replace(extra, "").trim() }
            }.getOrDefault(emptyList())
        }
    }

    /** The mood shortcuts on Home: a tile each, opening songs for that mood. */
    fun moodMixes(): List<MusicPlaylist> = MOODS.map { (id, label, _) -> MusicPlaylist("mix:mood:$id", label, "Mood", null, null, MIX) }

    private fun moodBlocking(query: String): List<MusicTrack> {
        val u = "https://api.deezer.com/search/playlist".toHttpUrl().newBuilder().addQueryParameter("q", query).addQueryParameter("limit", "1").build()
        val id = json(u.toString())?.let { body ->
            runCatching { JSONObject(body).optJSONArray("data").objects().firstOrNull()?.optLong("id") }.getOrNull()
        }?.takeIf { it > 0 } ?: return emptyList()
        val body = json("https://api.deezer.com/playlist/$id/tracks?limit=50") ?: return emptyList()
        return runCatching { JSONObject(body).optJSONArray("data").objects().mapNotNull { deezerTrack(it) } }.getOrDefault(emptyList())
    }

    private fun moodTracks(id: String): List<MusicTrack> {
        val query = MOODS.firstOrNull { it.first == id }?.third ?: return emptyList()
        return cached("mood:$id", 6 * 3_600_000L) { moodBlocking(query) }.shuffled().take(40)
    }

    /** The songs in a mix. */
    suspend fun mixTracks(id: String, recent: List<MusicTrack>, liked: List<MusicTrack> = emptyList()): List<MusicTrack> = withContext(Dispatchers.IO) {
        val top = topArtists(recent, 5, liked)
        val played = (recent + liked).map { it.artist.lowercase() }.toSet()
        suspend fun woven(artists: List<String>): List<MusicTrack> {
            val lists = artists.map { radio(it).take(12) }
            val out = ArrayList<MusicTrack>()
            for (i in 0 until 12) lists.forEach { l -> l.getOrNull(i)?.let { out += it } }
            return out
        }
        when {
            id == "mix:you" -> {
                // Some of what you play and like, woven with songs like it.
                val out = woven(top.take(3))
                ((recent + liked).shuffled().take(10) + out).distinctBy { it.title.lowercase() + "|" + it.artist.lowercase() }.shuffled()
            }
            id == LIKED_MIX -> {
                // Your likes, with songs by the artists you like most and artists like them.
                val out = woven(topArtists(emptyList(), 3, liked))
                (liked.shuffled().take(10) + out).distinctBy { it.title.lowercase() + "|" + it.artist.lowercase() }.shuffled()
            }
            id == "mix:discover" -> top.flatMap { similarSongs(it, perArtist = 2, artists = 6) }
                .filterNot { t -> played.any { t.artist.lowercase().contains(it) } }
                .distinctBy { it.title.lowercase() + "|" + it.artist.lowercase() }.shuffled().take(40)
            id.startsWith("mix:daily:") -> {
                val k = id.removePrefix("mix:daily:").toIntOrNull() ?: 0
                val group = dailyGroups(recent, liked).getOrNull(k)
                if (group == null) {
                    emptyList()
                } else {
                    // A few of your own songs by them, woven with songs like theirs; a different order each day.
                    val day = System.currentTimeMillis() / 86_400_000L
                    val mine = (liked + recent).filter { t -> group.any { g -> t.artist.contains(g, true) } }
                    (mine.shuffled(java.util.Random(day * 7 + k)).take(8) + woven(group))
                        .distinctBy { it.title.lowercase() + "|" + it.artist.lowercase() }
                        .shuffled(java.util.Random(day * 13 + k))
                }
            }
            id.startsWith("mix:artist:") -> radio(id.removePrefix("mix:artist:")).take(40)
            id.startsWith("mix:mood:") -> moodTracks(id.removePrefix("mix:mood:"))
            else -> emptyList()
        }
    }

    private fun similarArtistsBlocking(name: String): List<String> {
        val id = deezerArtistId(name) ?: return emptyList()
        val body = json("https://api.deezer.com/artist/$id/related?limit=12") ?: return emptyList()
        return runCatching { JSONObject(body).optJSONArray("data").objects().mapNotNull { it.s("name") } }.getOrDefault(emptyList())
    }

    // ---- TheAudioDB: artist photo, banner and story

    suspend fun artistInfo(name: String): ArtistInfo? = withContext(Dispatchers.IO) {
        cached("adb:$name", 24 * 3_600_000L) {
            val u = "https://www.theaudiodb.com/api/v1/json/123/search.php".toHttpUrl().newBuilder().addQueryParameter("s", name).build()
            val body = json(u.toString()) ?: return@cached null
            runCatching {
                val a = JSONObject(body).optJSONArray("artists").objects().firstOrNull() ?: return@runCatching null
                ArtistInfo(
                    photo = a.s("strArtistThumb"),
                    banner = a.s("strArtistFanart") ?: a.s("strArtistFanart2") ?: a.s("strArtistWideThumb"),
                    bio = a.s("strBiographyEN"),
                )
            }.getOrNull()
        }
    }

    // ---- LRCLIB: synced lyrics

    suspend fun lyrics(t: MusicTrack, durationSec: Int?): Lyrics? = withContext(Dispatchers.IO) {
        cached("lyrics:${t.title}|${t.artist}", 24 * 3_600_000L) {
            val u = "https://lrclib.net/api/get".toHttpUrl().newBuilder()
                .addQueryParameter("track_name", t.title)
                .addQueryParameter("artist_name", t.artist)
                .apply {
                    t.album?.let { addQueryParameter("album_name", it) }
                    durationSec?.let { addQueryParameter("duration", it.toString()) }
                }.build()
            val one = json(u.toString())?.let { runCatching { JSONObject(it) }.getOrNull() }
                ?: run {
                    // No exact match: the best search result.
                    val s = "https://lrclib.net/api/search".toHttpUrl().newBuilder().addQueryParameter("track_name", t.title).addQueryParameter("artist_name", t.artist).build()
                    json(s.toString())?.let { runCatching { JSONArray(it) }.getOrNull() }.objects().firstOrNull { it.s("syncedLyrics") != null }
                }
                ?: return@cached null
            val synced = one.s("syncedLyrics")?.let(::parseLrc).orEmpty()
            if (synced.isEmpty() && one.s("plainLyrics") == null) null else Lyrics(synced, one.s("plainLyrics"))
        }
    }

    private fun parseLrc(text: String): List<Pair<Long, String>> {
        val re = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?]")
        return text.lines().flatMap { line ->
            val stamps = re.findAll(line).toList()
            if (stamps.isEmpty()) return@flatMap emptyList()
            val words = line.substring(stamps.last().range.last + 1).trim()
            stamps.map { m ->
                val min = m.groupValues[1].toLong()
                val sec = m.groupValues[2].toLong()
                val frac = m.groupValues[3].let { f -> if (f.isEmpty()) 0L else f.padEnd(3, '0').take(3).toLong() }
                (min * 60_000 + sec * 1000 + frac) to words
            }
        }.sortedBy { it.first }
    }
}
