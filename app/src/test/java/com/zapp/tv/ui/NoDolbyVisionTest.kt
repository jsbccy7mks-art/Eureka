package com.zapp.tv.ui

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.TrackOutput
import com.zapp.tv.addons.StreamItem
import com.zapp.tv.addons.plainLetters
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings, Playback, HDR: No Dolby Vision. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NoDolbyVisionTest {
    private fun kind(name: String, group: String? = null) = StreamItem("A", "http://x/1", null, null, null, null, name, "", emptyMap(), null, group).pictureKind

    @Test
    fun itsKnownHoweverItsWritten() {
        for (n in listOf(
            "Film.2160p.WEB-DL.DV.HDR.H265", "Film 2160p Dolby Vision HDR10", "Film.2160p.Dolby.Vision.HDR10+", "Film DolbyVision | HDR", "Film.2160p.DoVi.HDR",
            "4K DV|HDR10", "4K DVHDR", "4K HDR10+DV", "4K DV P8 HDR", "\u1D05\u1D20 \u2022 \u029C\u1D05\u0280", "\uD835\uDDD7\uD835\uDDE9 \uD835\uDDDB\uD835\uDDD7\uD835\uDDE5",
        )) assertEquals(n, 2, kind(n))
        assertEquals(3, kind("Film.2160p.WEB-DL.DV.H265"))
        assertEquals(3, kind("Film 4K DV 10bit"))
        assertEquals(3, kind("Film 4K", "addon|4k|dv"))
        // Not these.
        assertEquals(0, kind("Film.DVDRip.x264"))
        assertEquals(0, kind("Ludovico.2160p.WEB"))
        assertEquals(1, kind("Film.2160p.HDR10.DVD5"))
        assertEquals("Film 4K", plainLetters("Film 4K"))
    }

    /** What reaches the decoder. */
    private class Out : TrackOutput {
        var format: Format? = null
        val bytes = java.io.ByteArrayOutputStream()
        val sizes = ArrayList<Int>()
        override fun format(format: Format) {
            this.format = format
        }
        override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int = error("not used")
        override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
            val b = ByteArray(length)
            data.readBytes(b, 0, length)
            bytes.write(b)
        }
        override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
            sizes += size
        }
    }

    private val sc = byteArrayOf(0, 0, 0, 1)
    private val slice = byteArrayOf(0x02, 0x01, 0x55, 0x66, 0x77)
    private val el = byteArrayOf(0x7E, 0x01, 0x11, 0x22)
    private val rpu = byteArrayOf(0x7C, 0x01, 0x19, 0x08, 0x09)

    private fun play(codecs: String, no: Boolean): Out {
        val out = Out()
        val track = Profile7TrackOutput(out, { true }, VideoFormatOptions({ null }, { false }, { no }))
        track.format(Format.Builder().setSampleMimeType(MimeTypes.VIDEO_DOLBY_VISION).setCodecs(codecs).setWidth(3840).setHeight(2160).build())
        val frame = sc + slice + sc + el + sc + rpu
        repeat(2) {
            track.sampleData(ParsableByteArray(frame), frame.size, TrackOutput.SAMPLE_DATA_PART_MAIN)
            track.sampleMetadata(it * 41_000L, C.BUFFER_FLAG_KEY_FRAME, frame.size, 0, null)
        }
        return out
    }

    @Test
    fun aFileThatTurnsOutToBeDolbyVisionPlaysAsHdr10() {
        for ((codecs, profile) in listOf("dvhe.08.06" to 8, "dvh1.08.06" to 8, "dvhe.07.06" to 7)) {
            val out = play(codecs, no = true)
            assertEquals(codecs, MimeTypes.VIDEO_H265, out.format!!.sampleMimeType)
            assertEquals(null, out.format!!.codecs)
            assertEquals(profile, (out.format!!.customData as Hdr10BaseMark).profile)
            // Only the ordinary picture is left.
            assertArrayEquals(sc + slice + sc + slice, out.bytes.toByteArray())
            assertEquals(List(2) { sc.size + slice.size }, out.sizes)
        }
    }

    @Test
    fun withTheSettingOffNothingChanges() {
        val out = play("dvhe.08.06", no = false)
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, out.format!!.sampleMimeType)
        assertEquals("dvhe.08.06", out.format!!.codecs)
        assertTrue(out.bytes.size() == 2 * (3 * sc.size + slice.size + el.size + rpu.size))
    }

    @Test
    fun oneWithNoOrdinaryPictureStaysAsItIs() {
        // Played as HDR10 its colours would be wrong: Axon goes to another version instead.
        assertEquals(MimeTypes.VIDEO_DOLBY_VISION, play("dvhe.05.06", no = true).format!!.sampleMimeType)
    }
}
