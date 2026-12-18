package com.zapp.tv.data

import org.json.JSONArray
import org.json.JSONObject

/** Songs you've played in Music lately, for this profile (newest first, the last 60). */
class MusicHistory(private val settings: Settings) {
    fun recent(): List<MusicTrack> = runCatching {
        val a = JSONArray(settings.musicHistoryJson.ifBlank { "[]" })
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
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
            )
        }
    }.getOrDefault(emptyList())

    fun add(t: MusicTrack) {
        if (settings.incognito) return
        val list = listOf(t) + recent().filterNot { it.title.equals(t.title, true) && it.artist.equals(t.artist, true) }
        val a = JSONArray()
        list.take(60).forEach { x ->
            a.put(
                JSONObject().put("id", x.id).put("title", x.title).put("artist", x.artist).put("album", x.album ?: "")
                    .put("dur", x.durationSec ?: 0).put("art", x.artwork ?: "").put("isrc", x.isrc ?: "").put("addon", x.addonId),
            )
        }
        settings.musicHistoryJson = a.toString()
    }

    fun clear() {
        settings.musicHistoryJson = ""
    }
}
