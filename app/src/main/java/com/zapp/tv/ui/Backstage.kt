package com.zapp.tv.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * What's behind a film, a channel or the screensaver. The pages stay built underneath (so Back is
 * instant) but aren't drawn, and their moving effects rest ([LocalOutOfSight]), so the player has
 * the box to itself. While a film or episode is starting or playing, the app's background jobs
 * (guide, syncs, update check) wait for it to finish ([awaitNoFilm]).
 */
object Backstage {
    /** A film, a channel or the screensaver fills the screen (the focus glow holds steady). */
    var covered by mutableStateOf(false)

    /** A film or episode is starting or playing (its sources screen included). */
    var film by mutableStateOf(false)

    /**
     * Returns straight away when no film is on; otherwise once it's over, plus [settleMs] so the page
     * you come back to settles first (and a film started straight after keeps it waiting).
     */
    suspend fun awaitNoFilm(settleMs: Long = 15_000) {
        while (film) {
            snapshotFlow { film }.first { !it }
            if (settleMs > 0) delay(settleMs)
        }
    }
}

/** True for whatever is under a film, channel or the screensaver: moving effects there rest until seen again. */
val LocalOutOfSight = compositionLocalOf { false }
