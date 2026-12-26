package com.zapp.tv.ui

import android.app.Application
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import com.zapp.tv.data.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * Skipping with the remote: on a Dolby Vision film the presses are gathered into one jump (each jump
 * can make the TV flash out of Dolby Vision and back), anything else jumps at once.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SkipGatherTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    /** (Left running, its half-minute check carries on into other tests.) */
    @After fun stop() = scope.cancel()

    private fun playback(): Playback {
        val app = RuntimeEnvironment.getApplication() as Application
        return Playback(app, scope, Settings(app)) { "" }
    }

    @Test
    fun dolbyVisionPressesAreGatheredAndTheBarMovesAlong() {
        val p = playback()
        p.dolbyVisionForTests = true
        p.skipBy(10_000)
        assertEquals(10_000L, p.skipAimMs)
        p.skipBy(10_000)
        p.skipBy(60_000)
        assertEquals(80_000L, p.skipAimMs)
        // Going back from the aimed-for spot, not from where the picture still is.
        p.skipBy(-10_000)
        assertEquals(70_000L, p.skipAimMs)
        assertEquals(0L, p.positionMs())
        // Still waiting for more presses halfway through the wait...
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Playback.SKIP_GATHER_MS / 2))
        assertEquals(70_000L, p.skipAimMs)
        // ...and one jump once it's over.
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Playback.SKIP_GATHER_MS))
        assertNull(p.skipAimMs)
    }

    @Test
    fun aPressDuringTheWaitRestartsIt() {
        val p = playback()
        p.dolbyVisionForTests = true
        p.skipBy(10_000)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Playback.SKIP_GATHER_MS - 100))
        p.skipBy(10_000)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(Playback.SKIP_GATHER_MS - 100))
        assertEquals(20_000L, p.skipAimMs)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertNull(p.skipAimMs)
    }

    @Test
    fun stoppingForgetsAWaitingSkip() {
        val p = playback()
        p.dolbyVisionForTests = true
        p.skipBy(10_000)
        p.stop()
        assertNull(p.skipAimMs)
    }

    @Test
    fun otherFilmsJumpAtOnceWithNothingWaiting() {
        val p = playback()
        p.skipBy(10_000)
        assertNull(p.skipAimMs)
    }
}
