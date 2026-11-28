package com.zapp.tv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
data class MusicArtistPage(val artist: MusicArtist, val bio: String?, val topTracks: List<MusicTrack>, val albums: List<MusicAlbum>)
data class MusicPlaylistPage(val playlist: MusicPlaylist, val description: String?, val tracks: List<MusicTrack>)

class MusicException(message: String) : Exception(message)

/**
 * Music add-ons in the Eclipse Music format: search, album, artist and playlist pages, and a link
 * to play each track. Add-on addresses are stored encrypted (they often carry a personal token)
 * and never written to the log.
 */
class MusicAddons(private val http: OkHttpClient, private val settings: Settings) {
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
        val url = manifestUrl.trim().let { if (it.startsWith("stremio://")) "https://" + it.removePrefix("stremio://") else it }
        if (url.toHttpUrlOrNull() == null || !url.endsWith("manifest.json")) throw MusicException("That isn't an add-on link. It should end in manifest.json.")
        val body = text(url) ?: throw MusicException("Couldn't open that add-on. Check the link and try again.")
        val o = runCatching { JSONObject(body) }.getOrNull() ?: throw MusicException("That link didn't give an add-on description.")
        val resources = o.optJSONArray("resources").strings()
        if ("stream" !in resources || "search" !in resources) throw MusicException("That doesn't look like a music add-on (it can't search and play).")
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
            }.awaitAll().fold(MusicResults()) { acc, r -> acc + r }
        }
    }

    private fun addon(id: String) = installed().firstOrNull { it.id == id } ?: throw MusicException("That music add-on isn't installed any more.")

    suspend fun album(a: MusicAlbum): MusicAlbumPage = withContext(Dispatchers.IO) {
        val o = getJson(addon(a.addonId), listOf("album", a.id)) ?: throw MusicException("Couldn't open this album.")
        val al = album(o, a.addonId)?.let { it.copy(artwork = it.artwork ?: a.artwork, artist = it.artist ?: a.artist) } ?: a
        MusicAlbumPage(al, o.s("description"), o.optJSONArray("tracks").objects().mapNotNull { track(it, a.addonId, al.artwork, al.title) })
    }

    suspend fun artist(a: MusicArtist): MusicArtistPage = withContext(Dispatchers.IO) {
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
        val o = getJson(addon(p.addonId), listOf("playlist", p.id)) ?: throw MusicException("Couldn't open this playlist.")
        val pl = playlist(o, p.addonId)?.let { it.copy(artwork = it.artwork ?: p.artwork) } ?: p
        MusicPlaylistPage(pl, o.s("description"), o.optJSONArray("tracks").objects().mapNotNull { track(it, p.addonId, pl.artwork) })
    }

    /**
     * The audio link for a track. When the add-on is still getting it ready (it answers 503 with a
     * Retry-After), [onNotice] gets its message and it's asked again, for up to about 30 seconds.
     */
    suspend fun stream(t: MusicTrack, onNotice: (String) -> Unit = {}): String = withContext(Dispatchers.IO) {
        val a = addon(t.addonId)
        val u = url(a, listOf("stream", t.id)) ?: throw MusicException("Couldn't ask the add-on for this song.")
        val started = System.currentTimeMillis()
        while (true) {
            val (code, body, retry) = runCatching {
                http.newCall(Request.Builder().url(u).header("Accept", "application/json").build()).execute().use { r ->
                    Triple(r.code, r.body?.string().orEmpty(), r.header("Retry-After")?.toLongOrNull())
                }
            }.getOrElse { throw MusicException("Couldn't reach the music add-on.") }
            val o = runCatching { JSONObject(body) }.getOrNull()
            o?.optJSONObject("notice")?.s("message")?.let(onNotice)
            if (code in 200..299) {
                return@withContext o?.s("url")?.takeIf { it.startsWith("http") }
                    ?: t.streamUrl
                    ?: throw MusicException("The add-on had no audio for this song.")
            }
            if (code == 503 && System.currentTimeMillis() - started < 30_000) {
                delay(((retry ?: 3).coerceIn(1, 10)) * 1000)
                continue
            }
            if (code == 401 || code == 403) throw MusicException("The add-on turned this down (code $code). It may only work in its own app, or its link may need making again.")
            throw MusicException(o?.optJSONObject("notice")?.s("message") ?: o?.s("error") ?: "The add-on couldn't play this song (code $code).")
        }
        throw MusicException("Couldn't play this song.")
    }
}
