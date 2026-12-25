package com.zapp.tv.data

/**
 * The provider keeps a channel's last days whether or not a guide says what was on. Where it doesn't, the time is
 * split into hours under the channel's name, so all of it can be reached and replayed.
 */
object CatchupGaps {
    private const val HOUR = 3_600_000L

    /** Never further back than this, however long a provider says it keeps things. */
    const val MOST_DAYS = 7

    /** The oldest moment to show for a channel that keeps [days]. */
    fun oldest(days: Int, now: Long): Long = now - days.coerceIn(0, MOST_DAYS) * 24 * HOUR

    /** [list] (in order of start) between [from] and [to], with every gap up to now filled. The hour that's on now is one too. */
    fun fill(list: List<Programme>, playlistId: Long, name: String, days: Int, from: Long, to: Long, now: Long): List<Programme> {
        if (days <= 0) return list
        val until = now - Math.floorMod(now, HOUR) + HOUR
        var at = maxOf(from, oldest(days, now)).let { it - Math.floorMod(it, HOUR) }
        val end = minOf(to, until)
        val out = ArrayList<Programme>(list.size + 8)
        fun gap(stop: Long) {
            while (at < stop) {
                val next = minOf(at - Math.floorMod(at, HOUR) + HOUR, stop)
                // (A minute or less is only the guide being untidy.)
                if (next - at > 60_000L) out.add(Programme(id = -at, playlistId = playlistId, channelEpgId = "", start = at, stop = next, title = name, description = null))
                at = next
            }
        }
        for (p in list) {
            gap(minOf(p.start, end))
            out.add(p)
            at = maxOf(at, p.stop)
        }
        gap(end)
        return out
    }
}
