package com.zapp.tv.ui

import androidx.media3.common.Format
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import com.zapp.tv.data.DolbyVisionP7
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FramePacingTest {
    private val none = object : VideoFrameMetadataListener {
        override fun onVideoFrameAboutToBeRendered(presentationTimeUs: Long, releaseTimeNs: Long, format: Format, mediaFormat: android.media.MediaFormat?) {}
    }

    private fun feed(p: FramePacing, gapsNs: List<Long>, fps: Float) {
        val format = Format.Builder().setFrameRate(fps).build()
        var release = System.nanoTime() + 2_000_000_000L
        var pts = 0L
        p.onVideoFrameAboutToBeRendered(pts, release, format, null)
        for (g in gapsNs) {
            release += g
            pts += g / 1000
            p.onVideoFrameAboutToBeRendered(pts, release, format, null)
        }
    }

    private fun row(rows: List<Pair<String, String>>, name: String) = rows.firstOrNull { it.first == name }?.second

    @Test
    fun aSteadyFilmOnItsOwnRefreshRateIsAllOnBeat() {
        val p = FramePacing(none)
        feed(p, List(60) { 41_708_333L }, 23.976f)
        val rows = p.rows(23.976f, false)
        assertTrue(row(rows, "Frame gaps")!!.startsWith("100% at 41.7 ms"))
        assertEquals("23.976 fps", row(rows, "Decoder set to"))
    }

    @Test
    fun pulldownOnA60HzTvShowsAsOffBeat() {
        val p = FramePacing(none)
        // 23.976 on 59.94: alternately two and three screen refreshes.
        feed(p, List(60) { if (it % 2 == 0) 33_367_000L else 50_050_000L }, 23.976f)
        val rows = p.rows(23.976f, false)
        assertTrue(row(rows, "Frame gaps")!!.startsWith("0% at 41.7 ms"))
    }

    @Test
    fun aFileWithNoRateIsReported() {
        val p = FramePacing(none)
        feed(p, List(20) { 41_708_333L }, Format.NO_VALUE.toFloat())
        assertTrue(row(p.rows(23.976f, false), "Decoder set to")!!.startsWith("nothing"))
    }

    @Test
    fun tunnelingAskedForExplainsTheMissingNumbers() {
        val p = FramePacing(none)
        val rows = p.rows(23.976f, true)
        assertTrue(row(rows, "Tunneling")!!.startsWith("On"))
        assertEquals(1, rows.size)
    }

    @Test
    fun profile8IsRecognisedButNotTheOthers() {
        assertTrue(DolbyVisionP7.isProfile8("dvhe.08.06"))
        assertTrue(DolbyVisionP7.isProfile8("dvh1.08.07"))
        assertFalse(DolbyVisionP7.isProfile8("dvhe.07.06"))
        assertFalse(DolbyVisionP7.isProfile8("dvhe.05.06"))
        assertFalse(DolbyVisionP7.isProfile8("hvc1.2.4.L153.B0"))
        assertFalse(DolbyVisionP7.isProfile8(null))
    }
}
