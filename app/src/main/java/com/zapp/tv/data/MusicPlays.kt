package com.zapp.tv.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * A log of the songs you play in Music, kept a month at a time (for Music Wrapped): each song once,
 * with how many times it started that month. Only the month being played is read and written as you
 * listen, so it stays light.
 */
class MusicPlays(private val settings: Settings) {
    data class Play(val track: MusicTrack, val count: Int)

    /** What a month or a year of listening adds up to. */
    data class Stats(val plays: Int, val songs: Int, val minutes: Int, val topSongs: List<MusicTrack>, val topArtists: List<String>)

    private val monthNames = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")

    private fun ym(year: Int, month: Int) = "%04d-%02d".format(year, month)

    private fun read(key: String): List<Play> = runCatching {
        val a = JSONArray(settings.musicPlays(key).ifBlank { "[]" })
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Play(
                MusicTrack(
                    id = o.getString("id"),
                    title = o.getString("title"),
                    artist = o.optString("artist"),
                    album = o.optString("album").ifBlank { null },
                    durationSec = o.optInt("dur").takeIf { it > 0 },
                    artwork = o.optString("art").ifBlank { null },
                    isrc = o.optString("isrc").ifBlank { null },
                    streamUrl = null,
                    addonId = o.optString("addon"),
                ),
                o.optInt("n", 1),
            )
        }
    }.getOrDefault(emptyList())

    private fun write(key: String, list: List<Play>) {
        val a = JSONArray()
        list.forEach { p ->
            val x = p.track
            a.put(
                JSONObject().put("id", x.id).put("title", x.title).put("artist", x.artist).put("album", x.album ?: "")
                    .put("dur", x.durationSec ?: 0).put("art", x.artwork ?: "").put("isrc", x.isrc ?: "").put("addon", x.addonId).put("n", p.count),
            )
        }
        settings.setMusicPlays(key, a.toString())
    }

    /** A song started playing. */
    fun add(t: MusicTrack) {
        if (settings.incognito) return
        val c = Calendar.getInstance()
        val key = ym(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1)
        val list = read(key).toMutableList()
        val at = list.indexOfFirst { it.track.title.equals(t.title, true) && it.track.artist.equals(t.artist, true) }
        if (at >= 0) list[at] = list[at].copy(count = list[at].count + 1) else list += Play(t, 1)
        write(key, if (list.size > 400) list.sortedByDescending { it.count }.take(400) else list)
    }

    fun month(year: Int, month: Int): List<Play> = read(ym(year, month))

    fun year(year: Int): List<Play> {
        val merged = LinkedHashMap<String, Play>()
        for (m in 1..12) {
            read(ym(year, m)).forEach { p ->
                val k = (p.track.title + "|" + p.track.artist).lowercase()
                val old = merged[k]
                merged[k] = if (old != null) old.copy(count = old.count + p.count) else p
            }
        }
        return merged.values.toList()
    }

    /** The plays behind a Wrapped id: a year ("2026") or a month ("2026-12"). */
    fun listFor(id: String): List<Play> {
        val key = id.removePrefix("wrapped:")
        return if (key.length == 4) year(key.toIntOrNull() ?: 0) else read(key)
    }

    fun stats(list: List<Play>): Stats {
        val plays = list.sumOf { it.count }
        val seconds = list.sumOf { (it.track.durationSec ?: 210) * it.count }
        val artists = LinkedHashMap<String, Int>()
        list.forEach { p ->
            val a = p.track.artist.split(" & ", ", ").first().trim()
            if (a.isNotBlank()) artists[a] = (artists[a] ?: 0) + p.count
        }
        return Stats(
            plays = plays,
            songs = list.size,
            minutes = seconds / 60,
            topSongs = list.sortedByDescending { it.count }.map { it.track }.take(25),
            topArtists = artists.entries.sortedByDescending { it.value }.take(5).map { it.key },
        )
    }

    /** "34 plays, 21 different songs, about 2 h 10 min of music. Most played: A, B, C." */
    fun about(s: Stats): String {
        val time = if (s.minutes >= 60) "${s.minutes / 60} h ${s.minutes % 60} min" else "${s.minutes} min"
        val artists = if (s.topArtists.isEmpty()) "" else " Most played artists: ${s.topArtists.joinToString(", ")}."
        return "${s.plays} plays, ${s.songs} different songs, about $time of music.$artists"
    }

    /** The Wrapped cards for Music Home: this month so far, last month, and the year (in December and January). */
    fun cards(): List<MusicPlaylist> {
        val now = Calendar.getInstance()
        val y = now.get(Calendar.YEAR)
        val m = now.get(Calendar.MONTH) + 1
        val out = ArrayList<MusicPlaylist>()
        fun card(id: String, title: String, list: List<Play>, atLeast: Int) {
            if (list.sumOf { it.count } < atLeast) return
            val art = list.sortedByDescending { it.count }.firstOrNull { it.track.artwork != null }?.track?.artwork
            out += MusicPlaylist("wrapped:$id", title, "${list.sumOf { it.count }} plays", art, null, MusicDiscovery.MIX)
        }
        card(ym(y, m), "Your ${monthNames[m - 1]}", month(y, m), 5)
        val py = if (m == 1) y - 1 else y
        val pm = if (m == 1) 12 else m - 1
        card(ym(py, pm), "Your ${monthNames[pm - 1]}", month(py, pm), 10)
        if (m == 12 || m == 1) {
            val wy = if (m == 1) y - 1 else y
            card(wy.toString(), "Your $wy", year(wy), 20)
        }
        return out
    }
}
