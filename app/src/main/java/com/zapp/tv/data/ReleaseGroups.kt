package com.zapp.tv.data

import android.content.Context
import com.zapp.tv.addons.StreamItem
import org.json.JSONObject

/**
 * Trusted release groups: who made a release says a lot about how good it is. The group names come
 * from TRaSH Guides' tier lists (MIT licence, credited in assets/release_groups.json and the
 * changelog); how Axon uses them is its own: a nudge within the same quality, never above it, and
 * known low-quality groups sink below the next quality down.
 */
object ReleaseGroups {
    /** Best groups (1) to good ones (3); 0 unknown; [AVOID] a known low-quality group or retag. */
    const val AVOID = -1

    private class Lists(val tiers: List<List<Regex>>, val avoid: List<Regex>, val avoidTitle: List<Regex>)

    @Volatile private var lists: Lists? = null

    /** Reads the lists once (a few hundred short patterns); safe to call from anywhere. */
    fun load(context: Context) {
        if (lists != null) return
        val o = runCatching {
            JSONObject(context.assets.open("release_groups.json").bufferedReader().use { it.readText() })
        }.getOrNull() ?: JSONObject()
        fun list(key: String): List<Regex> {
            val a = o.optJSONArray(key) ?: return emptyList()
            // Some patterns use look-behinds Java can't run: those few are left out.
            return (0 until a.length()).mapNotNull { runCatching { Regex(a.getString(it), RegexOption.IGNORE_CASE) }.getOrNull() }
        }
        lists = Lists(listOf(list("tier1"), list("tier2"), list("tier3")), list("avoid"), list("avoidTitle"))
    }

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** The release's tier: 1 best, 2, 3, 0 unknown, or [AVOID]. */
    fun tier(s: StreamItem): Int {
        val l = lists ?: return 0
        val title = (s.filename ?: s.description.lineSequence().firstOrNull { '.' in it || '-' in it } ?: s.name).trim()
        return cache.getOrPut(title) {
            val group = SourceStats.releaseGroup(s)
            when {
                group != null && l.avoid.any { it.containsMatchIn(group) } -> AVOID
                l.avoidTitle.any { it.containsMatchIn(title) } -> AVOID
                group == null -> 0
                else -> l.tiers.indexOfFirst { t -> t.any { it.containsMatchIn(group) } }.let { if (it < 0) 0 else it + 1 }
            }
        }
    }

    /**
     * A sorting nudge: best groups up to +300 (a quality step is about 1,000, so a 1080p never jumps
     * above a 4K for this), low-quality groups -1,500 (below the next quality down).
     */
    fun bonus(s: StreamItem): Int = when (tier(s)) {
        1 -> 300
        2 -> 200
        3 -> 100
        AVOID -> -1_500
        else -> 0
    }

    /** The tag shown on a source, or null. */
    fun label(s: StreamItem): String? = when (tier(s)) {
        1 -> "Top release"
        2, 3 -> "Trusted release"
        AVOID -> "Low quality release"
        else -> null
    }
}
