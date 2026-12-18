package com.zapp.tv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Settings, Playback, Advanced: the frame rate hint follows Match frame rate until it is switched by hand. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PlaybackDefaultsTest {
    @Test
    fun theFrameRateHintFollowsMatchFrameRateUntilSetByHand() {
        val s = Settings(RuntimeEnvironment.getApplication())
        // Matching is on by default, so the film's rate is found anyway and the decoder is told it.
        assertTrue(s.frameRateMode != 0)
        assertTrue(s.frameRateHint)
        // Matching off: no extra wait is added for the hint.
        s.frameRateMode = 0
        assertFalse(s.frameRateHint)
        s.frameRateMode = 2
        assertTrue(s.frameRateHint)
        // Switched off by hand: stays off whatever matching does, and survives a restart.
        s.frameRateHint = false
        s.frameRateMode = 2
        assertFalse(s.frameRateHint)
        assertFalse(Settings(RuntimeEnvironment.getApplication()).frameRateHint)
        // Switched on by hand with matching off: on (it then finds the rate itself).
        s.frameRateMode = 0
        s.frameRateHint = true
        assertTrue(s.frameRateHint)
    }

    @Test
    fun otherExperimentsStayOffUnlessSwitchedOn() {
        val s = Settings(RuntimeEnvironment.getApplication())
        assertFalse(s.tunneledPlayback)
        assertFalse(s.syncCodec)
        assertFalse(s.handsOffRefresh)
        assertFalse(s.dvAsHdr10)
        assertFalse(s.dvKeepRefresh)
    }
}
