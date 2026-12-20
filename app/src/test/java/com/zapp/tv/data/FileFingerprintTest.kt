package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** What identifies a file for subtitle add-ons: the OpenSubtitles hash, and how it is sent. */
class FileFingerprintTest {
    private val chunk = FileFingerprints.CHUNK

    // The same sum, worked out another way.
    private fun expected(size: Long, head: ByteArray, tail: ByteArray): String {
        var h = size
        for (b in listOf(head, tail)) {
            val longs = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN).asLongBuffer()
            while (longs.hasRemaining()) h += longs.get()
        }
        return String.format(java.util.Locale.US, "%016x", h)
    }

    @Test
    fun aFileOfZerosHashesToItsSize() {
        assertEquals("00000000000f4240", FileFingerprints.openSubtitlesHash(1_000_000, ByteArray(chunk), ByteArray(chunk)))
    }

    @Test
    fun everyWordOfTheStartAndEndCounts() {
        val head = ByteArray(chunk)
        val tail = ByteArray(chunk)
        head[0] = 1
        tail[chunk - 8] = 2
        assertEquals("00000000000f4243", FileFingerprints.openSubtitlesHash(1_000_000, head, tail))
    }

    @Test
    fun matchesTheSumWorkedOutAnotherWay() {
        val rnd = java.util.Random(42)
        val head = ByteArray(chunk).also { rnd.nextBytes(it) }
        val tail = ByteArray(chunk).also { rnd.nextBytes(it) }
        val size = 652_174_912L
        assertEquals(expected(size, head, tail), FileFingerprints.openSubtitlesHash(size, head, tail))
    }

    @Test
    fun theSumWrapsAround() {
        val head = ByteArray(chunk)
        val tail = ByteArray(chunk)
        // The highest bit of the first word set: the total goes past 64 bits' worth of positive numbers.
        head[7] = 0x80.toByte()
        head[15] = 0x80.toByte()
        assertEquals(expected(5_000_000, head, tail), FileFingerprints.openSubtitlesHash(5_000_000, head, tail))
    }

    @Test
    fun aFileTooSmallHasNoHash() {
        assertNull(FileFingerprints.openSubtitlesHash(1000, ByteArray(chunk), ByteArray(chunk)))
        assertNull(FileFingerprints.openSubtitlesHash(1_000_000, ByteArray(100), ByteArray(chunk)))
    }

    @Test
    fun theExtraPartCarriesNameHashAndSize() {
        val f = FileFingerprint("8e245d9679d31e12", 652_174_912L, "The Wizard of Oz 1939.mp4")
        assertEquals("filename=The%20Wizard%20of%20Oz%201939.mp4&videoHash=8e245d9679d31e12&videoSize=652174912", f.extra)
        assertTrue(f.any)
    }

    @Test
    fun partsThatAreMissingAreLeftOut() {
        assertEquals("filename=a.mkv", FileFingerprint(null, null, "a.mkv").extra)
        assertEquals("videoSize=123", FileFingerprint(null, 123L, null).extra)
        assertEquals("", FileFingerprint(null, null, "  ").extra)
        assertFalse(FileFingerprint(null, null, null).any)
    }

    @Test
    fun aNameInTheLinkIsFoundWhenItLooksLikeAFile() {
        assertEquals("The.Film.2020.1080p.mkv", FileFingerprints.nameFromUrl("https://host.example/dl/abc/The.Film.2020.1080p.mkv?token=xyz"))
        assertEquals("My Film (2020).mp4", FileFingerprints.nameFromUrl("https://host.example/My%20Film%20(2020).mp4"))
        assertNull(FileFingerprints.nameFromUrl("https://host.example/stream/abc123"))
        assertNull(FileFingerprints.nameFromUrl("https://host.example/playlist.m3u8"))
    }
}
