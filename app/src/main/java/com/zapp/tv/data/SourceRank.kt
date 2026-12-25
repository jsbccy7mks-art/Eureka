package com.zapp.tv.data

import android.content.Context
import com.zapp.tv.addons.StreamItem

/**
 * How sources are put in order, in one place for the sources list, auto-play and the background
 * preparing of links: ready first, then quality, nudged by who made the release, whether this box
 * can play its format, how it has done here before, and the HDR setting.
 */
object SourceRank {
    fun score(context: Context, settings: Settings, stats: SourceStats, s: StreamItem, ready: Boolean, hdrMode: Int): Int =
        (if (ready) 10_000 else 0) + s.nudge + s.qualityRank + stats.bonus(s) +
            (if (hdrMode >= 0) PictureFilter.bonus(context, hdrMode, s).let { if (it > 0 && stats.oftenFails(s)) 0 else it } else 0) +
            (if (settings.trustedGroups) ReleaseGroups.bonus(s) else 0) +
            (if (settings.formatAware) FormatCheck.bonus(s) else 0)
}
