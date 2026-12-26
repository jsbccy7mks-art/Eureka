package com.zapp.tv.ui

import android.app.Application
import com.zapp.tv.data.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** The remote's play/pause key, and pausing while the TV switches mode. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PauseTest {
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    /** (Left running, its half-minute check carries on into other tests.) */
    @After fun stop() = scope.cancel()

    private fun playback(): Playback {
        val app = RuntimeEnvironment.getApplication() as Application
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5))
        return Playback(app, scope, Settings(app)) { "" }
    }

    @Test
    fun aKeySentTwiceIsOnePress() {
        val p = playback()
        p.player.playWhenReady = true
        p.mediaKey()
        ShadowSystemClock.advanceBy(Duration.ofMillis(40))
        p.mediaKey()
        assertFalse(p.player.playWhenReady)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(1))
        p.mediaKey()
        assertTrue(p.player.playWhenReady)
    }

    @Test
    fun pausingWhileTheTvSwitchesIsKept() {
        val p = playback()
        p.player.playWhenReady = true
        p.holdForDisplay()
        assertFalse(p.player.playWhenReady)
        p.togglePause()
        p.letGoAfterDisplay()
        assertFalse(p.player.playWhenReady)
        // And left alone, it carries on.
        p.togglePause()
        p.holdForDisplay()
        p.letGoAfterDisplay()
        assertTrue(p.player.playWhenReady)
    }
}
