package com.zapp.tv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DolbyVisionInfoTest {
    @Test
    fun profilesAreNamed() {
        assertEquals("Profile 7 (Blu-ray, two layers)", dolbyVisionProfile("dvhe.07.06"))
        assertEquals("Profile 8 (one layer, HDR10 underneath)", dolbyVisionProfile("dvh1.08.06"))
        assertEquals("Profile 5 (streaming, one layer)", dolbyVisionProfile("dvhe.05.06"))
        assertNull(dolbyVisionProfile("hvc1.2.4.L153.B0"))
        assertNull(dolbyVisionProfile(null))
    }

    @Test
    fun a23976FilmGets23976HzNot24() {
        val film = 24000f / 1001f
        assertTrue(DisplayMatch.rateScore(23.976025f, film) < DisplayMatch.rateScore(24f, film))
        assertTrue(DisplayMatch.rateScore(24f, 24f) < DisplayMatch.rateScore(23.976025f, 24f))
        // No 23.976 on the TV: 24 Hz is still better than 60.
        assertTrue(DisplayMatch.rateScore(24f, film) < DisplayMatch.rateScore(60f, film))
    }
}
