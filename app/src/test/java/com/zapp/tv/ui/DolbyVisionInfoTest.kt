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

    @Test
    fun doubleRatesShowEachFrameTwice() {
        val film = 24000f / 1001f
        assertTrue(DisplayMatch.rateScore(50f, 25f, double = true) < DisplayMatch.rateScore(25f, 25f, double = true))
        assertTrue(DisplayMatch.rateScore(59.94006f, 30000f / 1001f, double = true) < DisplayMatch.rateScore(29.97003f, 30000f / 1001f, double = true))
        assertTrue(DisplayMatch.rateScore(47.952f, film, double = true) < DisplayMatch.rateScore(23.976025f, film, double = true))
        // No 48 Hz on the TV: 23.976 still beats 24 and 60.
        assertTrue(DisplayMatch.rateScore(23.976025f, film, double = true) < DisplayMatch.rateScore(24f, film, double = true))
        assertTrue(DisplayMatch.rateScore(23.976025f, film, double = true) < DisplayMatch.rateScore(60f, film, double = true))
        // 50 fps isn't doubled to 100 Hz.
        assertTrue(DisplayMatch.rateScore(50f, 50f, double = true) < DisplayMatch.rateScore(100f, 50f, double = true))
        // Off: the exact rate.
        assertTrue(DisplayMatch.rateScore(25f, 25f) < DisplayMatch.rateScore(50f, 25f))
    }

    @Test
    fun preferDolbyVisionOrHdrWithinTheSameQuality() {
        val pf = com.zapp.tv.data.PictureFilter
        // Prefer Dolby Vision: Dolby Vision, then HDR, then normal.
        assertTrue(pf.bonusFor(4, 2, true, true) > pf.bonusFor(4, 1, true, true))
        assertTrue(pf.bonusFor(4, 1, true, true) > pf.bonusFor(4, 0, true, true))
        // Prefer HDR: HDR, then Dolby Vision, then normal.
        assertTrue(pf.bonusFor(5, 1, true, true) > pf.bonusFor(5, 3, true, true))
        assertTrue(pf.bonusFor(5, 3, true, true) > 0)
        // Never more than a step in quality (1080p to 4K) with the other nudges on top.
        assertTrue(com.zapp.tv.data.PictureFilter.FIRST + 300 + 180 < 2160 - 1080)
        // Firm: a preferred picture beats a normal one of the same quality even when the normal one is a top release
        // group (300) with a good record here (180); and the second choice is only a little behind the first.
        assertTrue(com.zapp.tv.data.PictureFilter.SECOND > 300 + 180)
        assertTrue(com.zapp.tv.data.PictureFilter.FIRST > com.zapp.tv.data.PictureFilter.SECOND)
        assertTrue(pf.bonusFor(5, 2, true, true) > 300 + 180)
        assertTrue(pf.bonusFor(4, 1, true, true) > 300 + 180)
        // A screen without HDR still puts them last, as Auto does.
        assertTrue(pf.bonusFor(4, 2, false, false) < 0)
        // Every choice listed once.
        assertEquals(6, pf.choices.distinct().size)
        assertEquals(6, pf.choices.map { pf.label(it) }.distinct().size)
    }
}
