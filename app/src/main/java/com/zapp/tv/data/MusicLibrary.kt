package com.zapp.tv.data

import androidx.compose.runtime.mutableIntStateOf
import org.json.JSONArray
import org.json.JSONObject

/** A playlist you made in Axon. */
data class OwnPlaylist(val id: String, val name: String, val tracks: List<MusicTrack>)

/**
 * Your music in Axon, for this profile: songs you've liked, albums, artists and playlists you've
 * saved, playlists you've made, and what you opened lately ("Jump back in"). Kept on the TV.
 */
class MusicLibrary(private val settings: Settings) {
    /** Bumped on every change, so screens showing the library redraw. */
    val version = mutableIntStateOf(0)

    private fun read(): JSONObject = runCatching { JSONObject(settings.musicLibraryJson.ifBlank { "{}" }) }.getOrDefault(JSONObject())
    private fun write(o: JSONObject) {
        settings.musicLibraryJson = o.toString()
        version.intValue++
    }

    private fun JSONArray?.objects(): List<JSONObject> = (0 until (this?.length() ?: 0)).mapNotNull { this?.optJSONObject(it) }
    private fun JSONObject.str(k: String) = optString(k).ifBlank { null }

    // ---- packing

    private fun pack(t: MusicTrack) = JSONObject().put("id", t.id).put("title", t.title).put("artist", t.artist).put("album", t.album ?: "")
        .put("dur", t.durationSec ?: 0).put("art", t.artwork ?: "").put("isrc", t.isrc ?: "").put("addon", t.addonId)
    private fun track(o: JSONObject) = MusicTrack(o.optString("id"), o.optString("title"), o.optString("artist"), o.str("album"), o.optInt("dur").takeIf { it > 0 }, o.str("art"), o.str("isrc"), null, o.optString("addon"))
    private fun pack(a: MusicAlbum) = JSONObject().put("id", a.id).put("title", a.title).put("artist", a.artist ?: "").put("art", a.artwork ?: "").put("year", a.year ?: "").put("addon", a.addonId)
    private fun album(o: JSONObject) = MusicAlbum(o.optString("id"), o.optString("title"), o.str("artist"), o.str("art"), o.str("year"), null, o.optString("addon"))
    private fun pack(a: MusicArtist) = JSONObject().put("id", a.id).put("name", a.name).put("art", a.artwork ?: "").put("addon", a.addonId)
    private fun artist(o: JSONObject) = MusicArtist(o.optString("id"), o.optString("name"), o.str("art"), emptyList(), o.optString("addon"))
    private fun pack(p: MusicPlaylist) = JSONObject().put("id", p.id).put("title", p.title).put("creator", p.creator ?: "").put("art", p.artwork ?: "").put("count", p.trackCount ?: 0).put("addon", p.addonId)
    private fun playlist(o: JSONObject) = MusicPlaylist(o.optString("id"), o.optString("title"), o.str("creator"), o.str("art"), o.optInt("count").takeIf { it > 0 }, o.optString("addon"))

    private fun same(a: MusicTrack, b: MusicTrack) = a.title.equals(b.title, true) && a.artist.equals(b.artist, true)

    // ---- liked songs

    fun likedSongs(): List<MusicTrack> = read().optJSONArray("songs").objects().map(::track)
    fun isLiked(t: MusicTrack): Boolean = likedSongs().any { same(it, t) }
    fun setLiked(t: MusicTrack, on: Boolean) {
        val o = read()
        val list = likedSongs().filterNot { same(it, t) }.let { if (on) listOf(t) + it else it }
        o.put("songs", JSONArray(list.take(2000).map(::pack)))
        write(o)
    }

    // ---- saved albums, artists, playlists

    fun albums(): List<MusicAlbum> = read().optJSONArray("albums").objects().map(::album)
    fun isSaved(a: MusicAlbum) = albums().any { it.title.equals(a.title, true) && (it.artist ?: "").equals(a.artist ?: "", true) }
    fun setSaved(a: MusicAlbum, on: Boolean) {
        val o = read()
        val list = albums().filterNot { it.title.equals(a.title, true) && (it.artist ?: "").equals(a.artist ?: "", true) }.let { if (on) listOf(a) + it else it }
        o.put("albums", JSONArray(list.map(::pack)))
        write(o)
    }

    fun artists(): List<MusicArtist> = read().optJSONArray("artists").objects().map(::artist)
    fun isFollowed(a: MusicArtist) = artists().any { it.name.equals(a.name, true) }
    fun setFollowed(a: MusicArtist, on: Boolean) {
        val o = read()
        val list = artists().filterNot { it.name.equals(a.name, true) }.let { if (on) listOf(a) + it else it }
        o.put("artists", JSONArray(list.map(::pack)))
        write(o)
    }

    fun playlists(): List<MusicPlaylist> = read().optJSONArray("playlists").objects().map(::playlist)
    fun isSaved(p: MusicPlaylist) = playlists().any { it.id == p.id && it.addonId == p.addonId }
    fun setSaved(p: MusicPlaylist, on: Boolean) {
        val o = read()
        val list = playlists().filterNot { it.id == p.id && it.addonId == p.addonId }.let { if (on) listOf(p) + it else it }
        o.put("playlists", JSONArray(list.map(::pack)))
        write(o)
    }

    // ---- playlists you make

    fun own(): List<OwnPlaylist> = read().optJSONArray("own").objects().map { p ->
        OwnPlaylist(p.optString("id"), p.optString("name"), p.optJSONArray("tracks").objects().map(::track))
    }

    private fun saveOwn(list: List<OwnPlaylist>) {
        val o = read()
        o.put("own", JSONArray(list.map { p -> JSONObject().put("id", p.id).put("name", p.name).put("tracks", JSONArray(p.tracks.map(::pack))) }))
        write(o)
    }

    fun create(name: String, first: MusicTrack? = null): OwnPlaylist {
        val p = OwnPlaylist("own:" + System.currentTimeMillis(), name.trim().ifBlank { "My playlist" }, listOfNotNull(first))
        saveOwn(listOf(p) + own())
        return p
    }

    /** A new playlist holding [tracks] in one go (copying your liked songs, say). */
    fun createWith(name: String, tracks: List<MusicTrack>): OwnPlaylist {
        val p = OwnPlaylist("own:" + System.currentTimeMillis(), name.trim().ifBlank { "My playlist" }, tracks.distinctBy { it.title.lowercase() + "|" + it.artist.lowercase() })
        saveOwn(listOf(p) + own())
        return p
    }

    fun addTo(id: String, t: MusicTrack) = saveOwn(own().map { p -> if (p.id == id && p.tracks.none { same(it, t) }) p.copy(tracks = p.tracks + t) else p })
    fun removeFrom(id: String, t: MusicTrack) = saveOwn(own().map { p -> if (p.id == id) p.copy(tracks = p.tracks.filterNot { same(it, t) }) else p })
    fun delete(id: String) = saveOwn(own().filterNot { it.id == id })
    fun rename(id: String, name: String) = saveOwn(own().map { if (it.id == id) it.copy(name = name.trim().ifBlank { it.name }) else it })

    // ---- jump back in: albums and playlists opened lately

    /** An album or playlist opened lately (newest first). */
    fun recentPlaces(): List<Any> = read().optJSONArray("recent").objects().mapNotNull { o ->
        when (o.optString("kind")) {
            "album" -> album(o)
            "playlist" -> playlist(o)
            else -> null
        }
    }

    fun opened(a: MusicAlbum) = addRecent(pack(a).put("kind", "album"))
    fun opened(p: MusicPlaylist) = addRecent(pack(p).put("kind", "playlist"))

    private fun addRecent(entry: JSONObject) {
        if (settings.incognito) return
        val o = read()
        val old = o.optJSONArray("recent").objects().filterNot { it.optString("kind") == entry.optString("kind") && it.optString("title").equals(entry.optString("title"), true) }
        o.put("recent", JSONArray((listOf(entry) + old).take(16)))
        // Not counted as a change worth redrawing for (it would rebuild the page you're opening).
        settings.musicLibraryJson = o.toString()
    }
}
