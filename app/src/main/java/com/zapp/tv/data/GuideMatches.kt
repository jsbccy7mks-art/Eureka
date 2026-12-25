package com.zapp.tv.data

import org.json.JSONArray
import org.json.JSONObject

/** The channels your guide has for a match or fight, worked out at [at] for an event starting at [start]. */
data class SavedMatch(val start: Long, val at: Long, val hits: List<ProgrammeHit>)

/** Matches and fights already found in the guide, kept between openings. [guideAt]: when the guide or channels last changed. */
data class GuideMatches(val guideAt: Long = 0, val found: Map<String, SavedMatch> = emptyMap()) {
    /** Worth looking (again): never looked, its time moved, the guide has changed since, or it's within an hour and wasn't checked in that hour. */
    fun due(id: String, start: Long, now: Long): Boolean {
        val s = found[id] ?: return true
        return s.start != start || s.at < guideAt || (now >= start - HOUR && s.at < start - HOUR)
    }

    /** What to show without looking: also while a new look is due, unless its time moved. */
    fun ready(id: String, start: Long, now: Long): List<ProgrammeHit>? {
        val s = found[id] ?: return null
        return s.hits.takeIf { !due(id, start, now) || (s.start == start && it.isNotEmpty()) }
    }

    fun with(id: String, m: SavedMatch): GuideMatches = copy(found = found + (id to m))

    /** Without the ones that were over two days ago. */
    fun trimmed(now: Long): GuideMatches = copy(found = found.filterValues { it.start > now - 48 * HOUR })

    fun toJson(): String {
        val o = JSONObject()
        for ((id, m) in found) {
            val hits = JSONArray()
            for (h in m.hits) {
                hits.put(
                    JSONObject().put("p", h.programmeId).put("t", h.title).put("s", h.start).put("e", h.stop).put("i", h.icon ?: "")
                        .put("c", h.channelId).put("n", h.channelName).put("l", h.channelLogo ?: ""),
                )
            }
            o.put(id, JSONObject().put("start", m.start).put("at", m.at).put("hits", hits))
        }
        return JSONObject().put("guideAt", guideAt).put("found", o).toString()
    }

    companion object {
        private const val HOUR = 3_600_000L

        fun fromJson(text: String): GuideMatches = runCatching {
            val o = JSONObject(text)
            val f = o.getJSONObject("found")
            GuideMatches(
                o.optLong("guideAt"),
                f.keys().asSequence().associateWith { id ->
                    val m = f.getJSONObject(id)
                    val a = m.getJSONArray("hits")
                    SavedMatch(
                        m.getLong("start"), m.getLong("at"),
                        (0 until a.length()).map { k ->
                            val h = a.getJSONObject(k)
                            ProgrammeHit(
                                h.getLong("p"), h.getString("t"), h.getLong("s"), h.getLong("e"), h.optString("i").ifBlank { null },
                                h.getLong("c"), h.getString("n"), h.optString("l").ifBlank { null },
                            )
                        },
                    )
                },
            )
        }.getOrDefault(GuideMatches())
    }
}
