package com.zapp.tv.ui

import com.zapp.tv.addons.Video

/** An add-on's release date ("2026-12-26T04:00:00.000Z", or just the day) as a time. */
internal fun releaseTime(text: String?): Long? {
    if (text.isNullOrBlank()) return null
    for (f in listOf("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd")) {
        try {
            return java.text.SimpleDateFormat(f, java.util.Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(text)?.time
        } catch (e: Exception) {
            // next
        }
    }
    return null
}

/**
 * Is [next] out? Yes once its date has passed, or when you've already watched an episode ([seen])
 * dated the same or later: they came out together and the listed date is behind (a Christmas morning
 * double bill listed as the small hours of the next day). With no date: yes only if the show has no
 * dates at all; otherwise null, not announced yet.
 */
internal fun episodeOut(next: Video?, episodes: List<Video>, seen: Set<String>, now: Long): Boolean? {
    next ?: return true
    val at = releaseTime(next.released) ?: return if (episodes.none { releaseTime(it.released) != null }) true else null
    return at <= now || episodes.any { it.id in seen && (it.season ?: 0) > 0 && (releaseTime(it.released) ?: 0L) >= at }
}
