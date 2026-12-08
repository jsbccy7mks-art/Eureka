package com.zapp.tv.data

import com.zapp.tv.addons.StreamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Trusted release groups and the format check put sources in the right order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SourceRankTest {
    private fun stream(file: String, name: String = "Torrentio\n1080p") =
        StreamItem("A", "http://x/$file", null, null, null, null, name, "", emptyMap(), file, null)

    @Test
    fun groups() {
        ReleaseGroups.load(RuntimeEnvironment.getApplication())
        assertEquals(1, ReleaseGroups.tier(stream("Film.2019.1080p.BluRay.DTS.x264-CtrlHD.mkv")))
        assertEquals(ReleaseGroups.AVOID, ReleaseGroups.tier(stream("Film.2019.1080p.WEBRip.x264-YTS.mkv")))
        assertEquals(0, ReleaseGroups.tier(stream("Film.2019.1080p.WEB-DL.x264-NOBODYKNOWS.mkv")))
        // A trusted 1080p never jumps a plain 4K; a low-quality 4K drops below a good 1080p.
        assertTrue(1080 + ReleaseGroups.bonus(stream("a-CtrlHD.mkv")) < 2160)
        assertTrue(2160 + ReleaseGroups.bonus(stream("Film.2160p.x265-YTS.mkv")) < 1080)
    }

    @Test
    fun formats() {
        val s4k = stream("Film.2023.2160p.WEB-DL.DV.HDR.AV1-GRP.mkv", "4K AV1")
        assertEquals("av1_4k_10", FormatCheck.needs(s4k))
        assertEquals("hevc_4k_10", FormatCheck.needs(stream("Film.2023.2160p.BluRay.REMUX-GRP.mkv", "2160p")))
        assertEquals("dv_p5", FormatCheck.needs(stream("Film.2023.2160p.WEB-DL.DV.H265-GRP.mkv", "4K DV")))
        FormatCheck.last.value = FormatCheck.sample()
        // In the sample, 4K AV1 is software only and VC-1 can't play at all.
        assertEquals(-1_500, FormatCheck.bonus(s4k))
        assertEquals(-6_000, FormatCheck.bonus(stream("Film.1999.1080p.BluRay.VC-1-GRP.mkv")))
        assertEquals(0, FormatCheck.bonus(stream("Film.2023.1080p.WEB-DL.x264-GRP.mkv")))
    }
}
