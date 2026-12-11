package com.zapp.tv.data

import com.zapp.tv.ui.FocusStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Card and focus settings belong to each look, and Cinema starts glossy. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LookCardsTest {
    @Test
    fun eachLookKeepsItsOwnCardSettings() {
        val s = Settings(RuntimeEnvironment.getApplication())
        s.look = "axon"
        assertTrue(s.gloss)
        s.gloss = false
        s.focusZoom = 2

        s.look = "cinema"
        // Cinema starts from its own style: glossy, square corners, no pulsing glow.
        assertTrue(s.gloss)
        assertEquals(1, s.cardStyle)
        assertFalse(s.focusGlow)
        assertEquals(0, s.focusZoom)
        assertTrue(FocusStyle.gloss)
        s.glossStyle = 2
        s.spotlight = true
        assertTrue(FocusStyle.spotlight)
        assertEquals(2, FocusStyle.glossStyle)

        s.look = "axon"
        // Axon's own choices are back, untouched by Cinema's.
        assertFalse(s.gloss)
        assertFalse(FocusStyle.gloss)
        assertEquals(2, FocusStyle.zoom)
        assertFalse(FocusStyle.spotlight)
        assertEquals(0, FocusStyle.glossStyle)

        s.look = "cinema"
        assertTrue(FocusStyle.spotlight)
        assertEquals(2, FocusStyle.glossStyle)
    }
}
