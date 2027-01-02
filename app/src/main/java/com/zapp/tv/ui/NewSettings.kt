package com.zapp.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/**
 * Settings added recently get a small dot until you've moved over them, and so do the section and
 * group they're in, so nothing new gets missed. Add each new setting here as it's made.
 */
object NewSettings {
    /** A new setting: its title (or "group:<title>" for a whole new group), its section, and its group. */
    private data class Entry(val key: String, val section: String, val group: String? = null)

    private val entries = listOf<Entry>(
        // 0.99.153
        Entry("Edit your colours", "Appearance", "Style"),
        // 0.99.123
        Entry("Refresh playlists every day", "Live", "Guide and playlists"),
        // 0.99.120
        Entry("Channel list", "Live", "Channel lists"),
        Entry("Your region", "Live", "Channel lists"),
        // 0.99.113
        Entry("Search with", "Addons"),
        // 0.61.0: Live TV lists.
        Entry("Start on the last channel", "Live", "Watching"),
        Entry("Sort channels", "Live", "Channel lists"),
        Entry("group:Categories", "Live"),
        Entry("group:Hidden channels", "Live"),
        // 0.63.0
        Entry("HDR", "Playback", "Choosing sources"),
        // 0.89.0
        Entry("Prefer trusted release groups", "Playback", "Choosing sources"),
        Entry("Put formats this box can't play last", "Playback", "Choosing sources"),
        Entry("Check this box", "Playback", "Format check"),
        Entry("group:AI for Picks", "Accounts"),
        // 0.90.0
        Entry("Top 10 rows", "HomeLayout"),
        Entry("Poster spacing", "HomeLayout"),
        Entry("Size of every row", "HomeLayout"),
        Entry("Next episode without known credits", "Playback", "Episodes and endings"),
        // 0.99.40
        Entry("Poster URL", "Appearance", "Appearance advanced"),
        Entry("Poster URL link", "Appearance", "Appearance advanced"),
        // 0.99.36: card options, each look's own.
        Entry("Film grain", "Appearance", "Appearance advanced"),
        Entry("Clean posters", "Appearance", "Card style"),
        Entry("Focus zoom", "Appearance", "Focus"),
        Entry("Lift and shadow", "Appearance", "Focus"),
        Entry("Spotlight", "Appearance", "Focus"),
    )

    private var settings: com.zapp.tv.data.Settings? = null
    private val seen = mutableStateOf<Set<String>>(emptySet())

    fun init(s: com.zapp.tv.data.Settings) {
        if (settings != null) return
        settings = s
        seen.value = s.seenSettings.split('\n').filter { it.isNotBlank() }.toSet()
    }

    private fun unseen() = entries.filter { it.key !in seen.value }

    fun isNew(title: String): Boolean = entries.any { it.key == title } && title !in seen.value
    fun sectionHasNew(section: String): Boolean = unseen().any { it.section == section }
    fun groupHasNew(group: String): Boolean = unseen().any { it.group == group }

    fun markSeen(key: String) {
        if (entries.none { it.key == key } || key in seen.value) return
        seen.value = seen.value + key
        settings?.seenSettings = seen.value.joinToString("\n")
    }
}

/** The little "new" dot. */
@Composable
fun NewDot(modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Box(modifier.size(7.dp).clip(CircleShape).background(ZappColors.Accent))
}
