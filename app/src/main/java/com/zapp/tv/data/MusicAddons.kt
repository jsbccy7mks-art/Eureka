package com.zapp.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** A music add-on (the Eclipse Music add-on format): its name and where to ask. */
data class MusicAddon(
    val id: String,
    val name: String,
    val icon: String?,
    /** The add-on's address without /manifest.json. Can hold a personal token, so it's kept encrypted. */
    val base: String,
    val resources: List<String>,
    /** Each setting's default, sent with every request as the add-on expects. */
    val settings: Map<String, String>,
)

data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationSec: Int?,
    val artwork: String?,
    val isrc: String?,
    /** Some add-ons give the audio link straight away. */
    val streamUrl: String?,
    val addonId: String,
)

data class MusicAlbum(val id: String, val title: String, val artist: String?, val artwork: String?, val year: String?, val trackCount: Int?, val addonId: String)
data class MusicArtist(val id: String, val name: String, val artwork: String?, val genres: List<String>, val addonId: String)
data class MusicPlaylist(val id: String, val title: String, val creator: String?, val artwork: String?, val trackCount: Int?, val addonId: String)

data class MusicResults(
    val tracks: List<MusicTrack> = emptyList(),
    val albums: List<MusicAlbum> = emptyList(),
    val artists: List<MusicArtist> = emptyList(),
    val playlists: List<MusicPlaylist> = emptyList(),
) {
    val isEmpty: Boolean get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()
    operator fun plus(o: MusicResults) = MusicResults(tracks + o.tracks, albums + o.albums, artists + o.artists, playlists + o.playlists)
}

data class MusicAlbumPage(val album: MusicAlbum, val description: String?, val tracks: List<MusicTrack>)
data class MusicArtistPage(
    val artist: MusicArtist,
    val bio: String?,
    val topTracks: List<MusicTrack>,
    val albums: List<MusicAlbum>,
    val videos: List<MusicTrack> = emptyList(),
    /** Singles and EPs, when the add-on or YouTube Music keeps them apart from the albums. */
    val singles: List<MusicAlbum> = emptyList(),
)

/** One release by an artist: an album, single or EP ([type]), with its exact [date] (yyyy-MM-dd). */
data class MusicRelease(val album: MusicAlbum, val type: String, val date: String)
data class MusicPlaylistPage(val playlist: MusicPlaylist, val description: String?, val tracks: List<MusicTrack>)

class MusicException(message: String) : Exception(message)

/**
 * Music add-ons in the Eclipse Music format: search, album, artist and playlist pages, and a link
 * to play each track. Add-on addresses are stored encrypted (they often carry a personal token)
 * and never written to the log.
 */
class MusicAddons(private val http: OkHttpClient, private val settings: Settings) {
    /** YouTube Music, built in (searched and raced alongside the add-ons when switched on). */
    var ytm: YouTubeMusic? = null
    private val yt: YouTubeMusic? get() = ytm?.takeIf { it.enabled }

    private companion object {
        const val KEY = "musicAddons"
    }

    // ---- installed add-ons

    fun installed(): List<MusicAddon> = runCatching {
        val a = JSONArray(settings.secret(KEY).ifBlank { "[]" })
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val s = o.optJSONObject("settings")
            MusicAddon(
                id = o.getString("id"),
                name = o.optString("name"),
                icon = o.optString("icon").takeIf { it.startsWith("http") },
                base = o.getString("base"),
                resources = o.optJSONArray("resources").strings(),
                settings = s?.keys()?.asSequence()?.associateWith { s.optString(it) }.orEmpty(),
            )
        }
    }.getOrDefault(emptyList())

    private fun save(list: List<MusicAddon>) {
        val a = JSONArray()
        list.forEach { m ->
            a.put(
                JSONObject().put("id", m.id).put("name", m.name).put("icon", m.icon).put("base", m.base)
                    .put("resources", JSONArray(m.resources))
                    .put("settings", JSONObject(m.settings as Map<*, *>)),
            )
        }
        settings.setSecret(KEY, a.toString())
    }

    fun remove(id: String) = save(installed().filterNot { it.id == id })

    /** Reads an add-on's manifest and installs it (replacing one with the same id). */
    suspend fun install(manifestUrl: String): MusicAddon = withContext(Dispatchers.IO) {
        // Some add-ons give their link without /manifest.json on the end: it's added here.
        val url = manifestUrl.trim()
            .let { if (it.startsWith("stremio://")) "https://" + it.removePrefix("stremio://") else it }
            .let { if (it.endsWith("manifest.json")) it else it.trimEnd('/') + "/manifest.json" }
        if (url.toHttpUrlOrNull() == null) throw MusicException("That isn't an add-on link.")
        val body = text(url) ?: throw MusicException("Couldn't open that add-on. Check the link and try again.")
        val o = runCatching { JSONObject(body) }.getOrNull() ?: throw MusicException("That link didn't give an add-on description.")
        val resources = o.optJSONArray("resources").strings()
        // Either it finds and plays music (search), or it plays songs found by your other music
        // add-ons (resolve, like Eclipse's Cloud).
        if ("stream" !in resources || ("search" !in resources && "resolve" !in resources)) throw MusicException("That doesn't look like a music add-on (it can't play songs).")
        val sets = o.optJSONArray("settings")
        val defaults = (0 until (sets?.length() ?: 0)).mapNotNull { sets?.optJSONObject(it) }
            .mapNotNull { s -> s.optString("key").takeIf { it.isNotBlank() }?.let { k -> k to s.opt("default")?.toString().orEmpty() } }
            .toMap()
        val addon = MusicAddon(
            id = o.optString("id").ifBlank { url },
            name = o.optString("name").ifBlank { "Music add-on" },
            icon = o.optString("icon").takeIf { it.startsWith("http") },
            base = url.removeSuffix("manifest.json").trimEnd('/'),
            resources = resources,
            settings = defaults,
        )
        save(installed().filterNot { it.id == addon.id } + addon)
        addon
    }

    // ---- asking add-ons

    private fun JSONArray?.strings(): List<String> = (0 until (this?.length() ?: 0)).mapNotNull { this?.optString(it)?.takeIf { s -> s.isNotBlank() } }
    private fun JSONArray?.objects(): List<JSONObject> = (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }
    private fun JSONObject.s(n: String): String? = if (isNull(n)) null else optString(n).takeIf { it.isNotBlank() && it != "null" }

    private fun text(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
            if (r.isSuccessful) r.body?.string() else null
        }
    }.getOrNull()

    /** [path]: the endpoint and the id, each one path segment (an id with a slash stays whole). */
    private fun url(a: MusicAddon, path: List<String>, query: Map<String, String> = emptyMap()): okhttp3.HttpUrl? {
        val b = (a.base + "/").toHttpUrlOrNull()?.newBuilder() ?: return null
        path.forEach { b.addPathSegment(it) }
        query.forEach { (k, v) -> b.addQueryParameter(k, v) }
        a.settings.forEach { (k, v) -> if (k !in query) b.addQueryParameter(k, v) }
        return b.build()
    }

    private fun getJson(a: MusicAddon, path: List<String>, query: Map<String, String> = emptyMap()): JSONObject? {
        val u = url(a, path, query) ?: return null
        return text(u.toString())?.let { runCatching { JSONObject(it) }.getOrNull() }
    }

    private fun track(o: JSONObject, addonId: String, albumArt: String? = null, albumTitle: String? = null): MusicTrack? {
        val id = o.s("id") ?: return null
        return MusicTrack(
            id = id,
            title = o.s("title") ?: o.s("name") ?: return null,
            artist = o.s("artist") ?: "",
            album = o.s("album") ?: albumTitle,
            durationSec = when {
                o.has("duration") -> o.optInt("duration").takeIf { it > 0 }
                o.has("durationMs") -> (o.optLong("durationMs") / 1000).toInt().takeIf { it > 0 }
                else -> null
            },
            artwork = o.s("artworkURL") ?: albumArt,
            isrc = o.s("isrc"),
            streamUrl = o.s("streamURL")?.takeIf { it.startsWith("http") },
            addonId = addonId,
        )
    }

    private fun album(o: JSONObject, addonId: String) = o.s("id")?.let { id ->
        MusicAlbum(id, o.s("title") ?: o.s("name") ?: "Album", o.s("artist"), o.s("artworkURL"), o.s("year"), o.optInt("trackCount").takeIf { it > 0 }, addonId)
    }

    private fun artist(o: JSONObject, addonId: String) = o.s("id")?.let { id ->
        MusicArtist(id, o.s("name") ?: o.s("title") ?: "Artist", o.s("artworkURL"), o.optJSONArray("genres").strings(), addonId)
    }

    private fun playlist(o: JSONObject, addonId: String) = o.s("id")?.let { id ->
        MusicPlaylist(id, o.s("title") ?: o.s("name") ?: "Playlist", o.s("creator"), o.s("artworkURL"), o.optInt("trackCount").takeIf { it > 0 }, addonId)
    }

    /** Searches every installed add-on together. */
    suspend fun search(query: String): MusicResults = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext MusicResults()
        coroutineScope {
            installed().filter { "search" in it.resources }.map { a ->
                async {
                    val o = getJson(a, listOf("search"), mapOf("q" to q)) ?: return@async MusicResults()
                    MusicResults(
                        tracks = o.optJSONArray("tracks").objects().mapNotNull { track(it, a.id) },
                        albums = o.optJSONArray("albums").objects().mapNotNull { album(it, a.id) },
                        artists = o.optJSONArray("artists").objects().mapNotNull { artist(it, a.id) },
                        playlists = o.optJSONArray("playlists").objects().mapNotNull { playlist(it, a.id) },
                    )
                }
            }.let { jobs -> jobs + listOfNotNull(yt?.let { y -> async { runCatching { y.search(q) }.getOrDefault(MusicResults()) } }) }
                .awaitAll().fold(MusicResults()) { acc, r -> acc + r }
        }
    }

    private fun addon(id: String) = installed().firstOrNull { it.id == id } ?: throw MusicException("That music add-on isn't installed any more.")

    suspend fun album(a0: MusicAlbum): MusicAlbumPage = withContext(Dispatchers.IO) {
        if (a0.addonId == YouTubeMusic.ID) return@withContext (ytm ?: throw MusicException("YouTube Music is off.")).album(a0)
        val a = if (a0.addonId == MusicDiscovery.UNMATCHED) matchAlbum(a0)?.let { it.copy(artwork = it.artwork ?: a0.artwork) } ?: throw MusicException("Couldn't find ${a0.title} in your music add-ons.") else a0
        val o = getJson(addon(a.addonId), listOf("album", a.id)) ?: throw MusicException("Couldn't open this album.")
        val al = album(o, a.addonId)?.let { it.copy(artwork = it.artwork ?: a.artwork, artist = it.artist ?: a.artist) } ?: a
        MusicAlbumPage(al, o.s("description"), o.optJSONArray("tracks").objects().mapNotNull { track(it, a.addonId, al.artwork, al.title) })
    }

    suspend fun artist(a0: MusicArtist): MusicArtistPage = withContext(Dispatchers.IO) {
        if (a0.addonId == YouTubeMusic.ID) return@withContext (ytm ?: throw MusicException("YouTube Music is off.")).artist(a0)
        val a = if (a0.addonId == MusicDiscovery.UNMATCHED) matchArtist(a0)?.let { it.copy(artwork = it.artwork ?: a0.artwork) } ?: throw MusicException("Couldn't find ${a0.name} in your music add-ons.") else a0
        val o = getJson(addon(a.addonId), listOf("artist", a.id)) ?: throw MusicException("Couldn't open this artist.")
        val ar = artist(o, a.addonId)?.let { it.copy(artwork = it.artwork ?: a.artwork) } ?: a
        MusicArtistPage(
            ar,
            o.s("bio"),
            o.optJSONArray("topTracks").objects().mapNotNull { track(it, a.addonId) },
            o.optJSONArray("albums").objects().mapNotNull { album(it, a.addonId) },
        )
    }

    suspend fun playlist(p: MusicPlaylist): MusicPlaylistPage = withContext(Dispatchers.IO) {
        if (p.addonId == YouTubeMusic.ID) return@withContext (ytm ?: throw MusicException("YouTube Music is off.")).playlist(p)
        val o = getJson(addon(p.addonId), listOf("playlist", p.id)) ?: throw MusicException("Couldn't open this playlist.")
        val pl = playlist(o, p.addonId)?.let { it.copy(artwork = it.artwork ?: p.artwork) } ?: p
        MusicPlaylistPage(pl, o.s("description"), o.optJSONArray("tracks").objects().mapNotNull { track(it, p.addonId, pl.artwork) })
    }

    // ---- playing

    private val streams = HashMap<String, Pair<Long, MusicStream>>()
    private fun cacheKey(t: MusicTrack) = t.addonId + "|" + t.id

    /** A stream got earlier (played, or got ready ahead) that hasn't expired. */
    fun cached(t: MusicTrack): MusicStream? = synchronized(streams) {
        streams[cacheKey(t)]?.takeIf { it.first > System.currentTimeMillis() }?.second
    }

    /**
     * The audio for a track: every installed add-on that could play it is asked at once (its own
     * add-on directly, add-ons that play songs found elsewhere by matching it, the rest by searching
     * them for it), and the first to come back with something playable wins. [ownOnly]: just the
     * track's own add-on (used when a stream from another one wouldn't play).
     */
    suspend fun stream(t: MusicTrack, ownOnly: Boolean = false, onNotice: (String) -> Unit = {}): MusicStream = withContext(Dispatchers.IO) {
        if (!ownOnly) cached(t)?.let { return@withContext it }
        val all = installed().filter { "stream" in it.resources }
        val own = all.firstOrNull { it.id == t.addonId }
        val tries = ArrayList<Pair<String, suspend () -> MusicStream>>()
        if (own != null) tries += own.name to { streamFrom(own, t.id, t.streamUrl, onNotice) }
        // YouTube Music: its own songs directly; anyone else's by finding the same song there.
        val y = ytm
        if (y != null && t.addonId == YouTubeMusic.ID) tries += YouTubeMusic.NAME to { y.stream(t) }
        if (y != null && y.enabled && t.addonId != YouTubeMusic.ID && !ownOnly) tries += YouTubeMusic.NAME to {
            val m = y.searchSongs("${t.artist} ${t.title}".trim()).let { found ->
                found.firstOrNull { similar(it.title, t.title) && (t.artist.isBlank() || similar(it.artist, t.artist)) }
                    ?: found.firstOrNull { similar(it.title, t.title) }
            } ?: throw MusicException("doesn't have it")
            y.stream(m)
        }
        if (!ownOnly) {
            for (p in all) {
                if (p.id == t.addonId) continue
                when {
                    "resolve" in p.resources -> tries += p.name to { streamFrom(p, resolve(p, t), null, onNotice) }
                    "search" in p.resources -> tries += p.name to {
                        val m = matchIn(p, t) ?: throw MusicException("doesn't have it")
                        streamFrom(p, m.id, m.streamUrl, onNotice)
                    }
                }
            }
        }
        if (tries.isEmpty()) throw MusicException("No music add-on can play this song.")
        val problems = java.util.Collections.synchronizedList(ArrayList<String>())
        val st = coroutineScope {
            val winner = kotlinx.coroutines.CompletableDeferred<MusicStream>()
            val jobs = tries.map { (name, attempt) ->
                launch {
                    try {
                        val s = attempt()
                        // Encrypted audio we can't unlock doesn't count.
                        if (s.encrypted && s.licenseUrl == null) problems += "$name: encrypted" else winner.complete(s)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        problems += "$name: ${e.message}"
                    }
                }
            }
            launch {
                jobs.joinAll()
                winner.completeExceptionally(MusicException(if (problems.size == 1) problems[0] else "None of your music add-ons could play this song."))
            }
            val r = winner.await()
            coroutineContext.cancelChildren()
            r
        }.copy(tried = problems.toList())
        remember(t, st)
        st
    }

    // ---- matching songs, albums and artists from elsewhere to your add-ons

    private fun norm(x: String) = x.lowercase()
        .replace(Regex("\\(.*?\\)|\\[.*?]"), " ")
        .replace(Regex("\\b(feat|ft|featuring)\\b.*"), " ")
        .filter { it.isLetterOrDigit() || it == ' ' }
        .split(' ').filter { it.isNotBlank() }.joinToString(" ")

    private fun similar(a: String, b: String): Boolean {
        val x = norm(a)
        val y = norm(b)
        return x.isNotEmpty() && y.isNotEmpty() && (x == y || x.contains(y) || y.contains(x))
    }

    /** One add-on's copy of a song: same title and artist, else its closest title. */
    private fun matchIn(a: MusicAddon, t: MusicTrack): MusicTrack? {
        val o = getJson(a, listOf("search"), mapOf("q" to "${t.artist} ${t.title}".trim())) ?: return null
        val found = o.optJSONArray("tracks").objects().mapNotNull { track(it, a.id) }
        return found.firstOrNull { similar(it.title, t.title) && (t.artist.isBlank() || similar(it.artist, t.artist)) }
            ?: found.firstOrNull { similar(it.title, t.title) }
    }

    /** The add-ons' own copy of a song: same title and artist, else the first result. */
    suspend fun matchTrack(t: MusicTrack): MusicTrack? {
        val found = search("${t.artist} ${t.title}".trim()).tracks
        return found.firstOrNull { similar(it.title, t.title) && similar(it.artist, t.artist) }
            ?: found.firstOrNull { similar(it.title, t.title) }
            ?: found.firstOrNull()
    }

    suspend fun matchAlbum(a: MusicAlbum): MusicAlbum? {
        val found = search("${a.artist.orEmpty()} ${a.title}".trim()).albums
        return found.firstOrNull { similar(it.title, a.title) && (a.artist == null || it.artist == null || similar(it.artist, a.artist)) }
            ?: found.firstOrNull { similar(it.title, a.title) }
    }

    suspend fun matchArtist(a: MusicArtist): MusicArtist? {
        val found = search(a.name).artists
        return found.firstOrNull { similar(it.name, a.name) } ?: found.firstOrNull()
    }

    private fun remember(t: MusicTrack, st: MusicStream) {
        val until = st.expiresAt?.let { it * 1000 - 60_000 } ?: (System.currentTimeMillis() + 10 * 60_000)
        synchronized(streams) {
            streams[cacheKey(t)] = until to st
            if (streams.size > 60) streams.keys.take(20).toList().forEach { streams.remove(it) }
        }
    }

    /** Asks a playing add-on for its own id of this song (by ISRC, title and artist). */
    private fun resolve(p: MusicAddon, t: MusicTrack): String {
        val q = buildMap {
            t.isrc?.let { put("isrc", it) }
            put("title", t.title)
            if (t.artist.isNotBlank()) put("artist", t.artist)
        }
        val u = url(p, listOf("resolve"), q) ?: throw MusicException("no link")
        val (code, body) = runCatching {
            http.newCall(Request.Builder().url(u).header("Accept", "application/json").build()).execute().use { r -> r.code to r.body?.string().orEmpty() }
        }.getOrElse { throw MusicException("couldn't reach it") }
        if (code == 401 || code == 403) throw MusicException("refused access ($code) — may need an Eclipse account or have other restrictions")
        if (code == 404) throw MusicException("doesn't have it")
        if (code !in 200..299) throw MusicException("error $code")
        val o = runCatching { JSONObject(body) }.getOrNull() ?: throw MusicException("unreadable answer")
        val item = if (o.has("item")) (if (o.isNull("item")) null else o.optJSONObject("item")) else o
        return item?.let { it.s("id") ?: it.optJSONObject("track")?.s("id") } ?: throw MusicException("doesn't have it")
    }

    /**
     * Tries an add-on with a well-known song and describes what came back: answer codes and the
     * names of the fields (never addresses or tokens), so a problem can be seen and fixed.
     */
    suspend fun test(a: MusicAddon): String = withContext(Dispatchers.IO) {
        val song = MusicTrack("q:Blinding Lights|The Weeknd", "Blinding Lights", "The Weeknd", "After Hours", 200, null, "USUG11904206", null, MusicDiscovery.UNMATCHED)
        fun call(path: List<String>, q: Map<String, String> = emptyMap()): Pair<Int, JSONObject?> {
            val u = url(a, path, q) ?: return -1 to null
            return runCatching {
                http.newCall(Request.Builder().url(u).header("Accept", "application/json").build()).execute().use { r ->
                    r.code to runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrNull()
                }
            }.getOrElse { -1 to null }
        }
        fun keys(o: JSONObject?) = o?.keys()?.asSequence()?.toList()?.joinToString(", ").orEmpty()
        val out = StringBuilder()
        var id: String? = null
        if ("resolve" in a.resources) {
            val (c, o) = call(listOf("resolve"), mapOf("isrc" to song.isrc!!, "title" to song.title, "artist" to song.artist))
            val item = if (o?.has("item") == true) o.optJSONObject("item") else o
            id = item?.s("id")
            out.append("Resolve: ${if (c < 0) "no answer" else "code $c"}${if (c == 401 || c == 403) " — refused access (may need an Eclipse account or have other restrictions)" else ""}; fields: ${keys(o)}")
            if (item != null && item !== o) out.append("; item: ${keys(item)}")
            out.append(if (id != null) "; found it." else "; didn't find it.")
        } else if ("search" in a.resources) {
            val (c, o) = call(listOf("search"), mapOf("q" to "The Weeknd Blinding Lights"))
            val first = o?.optJSONArray("tracks")?.optJSONObject(0)
            id = first?.s("id")
            out.append("Search: code $c${if (c == 401 || c == 403) " — refused access (may need an Eclipse account or have other restrictions)" else ""}; songs: ${o?.optJSONArray("tracks")?.length() ?: 0}")
            if (first != null) out.append("; song fields: ${keys(first)}")
        }
        if (id != null && "stream" in a.resources) {
            val (c, o) = call(listOf("stream", id))
            out.append("\nStream: code $c; fields: ${keys(o)}")
            o?.let {
                if (it.has("encrypted")) out.append("; encrypted: ${it.optBoolean("encrypted")}")
                it.s("manifest")?.let { m -> out.append("; manifest: $m") }
                it.s("codec")?.let { m -> out.append("; codec: $m") }
                it.optJSONObject("drm")?.let { d -> out.append("; drm fields: ${keys(d)}") }
                it.optJSONObject("video")?.let { v -> out.append("; video fields: ${keys(v)}") }
            }
        }
        out.toString().ifBlank { "This add-on can't be tested." }
    }

    private suspend fun streamFrom(a: MusicAddon, id: String, fallbackUrl: String?, onNotice: (String) -> Unit): MusicStream {
        val u = url(a, listOf("stream", id)) ?: throw MusicException("Couldn't ask the add-on for this song.")
        val started = System.currentTimeMillis()
        while (true) {
            val (code, body, retry) = runCatching {
                http.newCall(Request.Builder().url(u).header("Accept", "application/json").build()).execute().use { r ->
                    Triple(r.code, r.body?.string().orEmpty(), r.header("Retry-After")?.toLongOrNull())
                }
            }.getOrElse { throw MusicException("Couldn't reach ${a.name}.") }
            val o = runCatching { JSONObject(body) }.getOrNull()
            o?.optJSONObject("notice")?.s("message")?.let { onNotice("${a.name}: $it") }
            if (code in 200..299) {
                val link = o?.s("url")?.takeIf { it.startsWith("http") } ?: fallbackUrl ?: throw MusicException("${a.name} had no audio for this song.")
                return stream(o, link, a.name)
            }
            if (code == 503 && System.currentTimeMillis() - started < 30_000) {
                // Asked again a little sooner than it suggests: songs are often ready before that.
                delay(((retry ?: 2).coerceIn(1, 4)) * 1000)
                continue
            }
            if (code == 401 || code == 403) throw MusicException("${a.name} refused access ($code). It may need an Eclipse account, or have other restrictions; its link may also need making again.")
            throw MusicException(o?.optJSONObject("notice")?.s("message") ?: o?.s("error") ?: "${a.name} couldn't play this song (code $code).")
        }
    }

    private fun stream(o: JSONObject?, link: String, via: String): MusicStream {
        // Licence details for encrypted audio, under whichever name the add-on uses.
        fun lic(x: JSONObject?): String? = x?.let { it.s("licenseURL") ?: it.s("licenseUrl") ?: it.s("license_url") ?: it.s("widevineLicenseURL") ?: it.s("license") }
        val drm = o?.optJSONObject("drm")
        val wv = drm?.optJSONObject("widevine") ?: drm
        val license = lic(o) ?: lic(wv)
        val headersObj = wv?.optJSONObject("headers") ?: wv?.optJSONObject("licenseHeaders") ?: o?.optJSONObject("licenseHeaders")
        val headers = headersObj?.keys()?.asSequence()?.associateWith { headersObj.optString(it) }.orEmpty()
        val bits = o?.optInt("bitDepth")?.takeIf { it > 0 }
        val rate = o?.optInt("sampleRate")?.takeIf { it > 0 }
        val quality = o?.s("quality") ?: listOfNotNull(
            (o?.s("codec") ?: o?.s("format"))?.uppercase(),
            if (bits != null && rate != null) "$bits-bit / ${"%.1f".format(rate / 1000f).removeSuffix(".0")} kHz" else null,
        ).joinToString(" ").ifBlank { null }
        // A music video for the song, when the add-on has one: the largest size up to 1080p.
        val video = o?.optJSONObject("video")?.let { v ->
            val renditions = v.optJSONArray("renditions").objects().mapNotNull { r -> r.s("url")?.takeIf { it.startsWith("http") }?.let { it to r.optInt("height") } }
            val pick = renditions.filter { it.second in 1..1080 }.maxByOrNull { it.second }?.first
                ?: renditions.minByOrNull { it.second }?.first
                ?: v.s("url")?.takeIf { it.startsWith("http") }
            pick?.let { MusicVideo(it, muxed = v.optBoolean("muxed"), independent = v.optBoolean("independent")) }
        }
        return MusicStream(
            url = link,
            video = video,
            manifest = o?.s("manifest")?.lowercase()?.takeIf { it != "none" },
            encrypted = o?.optBoolean("encrypted") == true,
            licenseUrl = license?.takeIf { it.startsWith("http") },
            licenseHeaders = headers,
            quality = quality,
            via = via,
            expiresAt = o?.optLong("expiresAt")?.takeIf { it > 0 },
        )
    }
}

/** A song's music video. [muxed]: it has its own sound (kept silent here); [independent]: a different cut from the audio. */
data class MusicVideo(val url: String, val muxed: Boolean, val independent: Boolean)

/** A song's audio, ready to play. */
data class MusicStream(
    val url: String,
    /** Add-ons that couldn't play it, and why (shown under ⓘ on Now Playing). */
    val tried: List<String> = emptyList(),
    /** Its music video, if the add-on has one (played silently behind Now Playing). */
    val video: MusicVideo? = null,
    /** "hls" or "dash" for streamed formats; null for a plain file. */
    val manifest: String?,
    val encrypted: Boolean,
    val licenseUrl: String?,
    val licenseHeaders: Map<String, String>,
    /** "Lossless", "FLAC 24-bit / 96 kHz"… */
    val quality: String?,
    /** The add-on it comes from. */
    val via: String,
    /** When the link stops working (seconds), if the add-on says. */
    val expiresAt: Long?,
)
