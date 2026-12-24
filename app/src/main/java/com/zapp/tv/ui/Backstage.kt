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

    /** A film or a channel is on full screen, or Live TV is open with one in the corner. */
    var playing by mutableStateOf(false)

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

    private val oneAtATime = kotlinx.coroutines.sync.Mutex()

    /**
     * Runs a background job when the box has nothing better to do: one job at a time, never during a
     * film, and only once you've stopped pressing buttons and no trailer is playing. (A trailer can
     * loop for as long as you leave Home on, so after five minutes only the buttons count.)
     */
    suspend fun quietly(job: suspend () -> Unit) {
        oneAtATime.lock()
        try {
            val asked = android.os.SystemClock.elapsedRealtime()
            while (true) {
                awaitNoFilm()
                val rested = System.currentTimeMillis() - MiniPlayerState.lastKey > 4_000
                val waited = android.os.SystemClock.elapsedRealtime() - asked > 5 * 60_000L
                if (rested && (!TrailerMotion.on || waited)) break
                delay(1_000)
            }
            job()
        } finally {
            oneAtATime.unlock()
        }
    }
}

/** True for whatever is under a film, channel or the screensaver: moving effects there rest until seen again. */
val LocalOutOfSight = compositionLocalOf { false }
