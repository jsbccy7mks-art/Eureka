package com.zapp.tv.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Profile 7 to 8.1, checked against dovi_tool's own results (test resources, dovi/). */
class DolbyVisionP7Test {
    private fun load(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream("dovi/$name.bin")!!.use { it.readBytes() }

    // The files are a start code and an RPU; as a NAL unit: 7C 01 and the RPU.
    private fun nal(file: ByteArray) = byteArrayOf(0x7C, 0x01) + file.copyOfRange(4, file.size)

    private fun payload(nal: ByteArray) = nal.copyOfRange(2, nal.size)

    @Test
    fun minimalEnhancementLayerMatchesDoviTool() {
        val src = nal(load("mel_orig"))
        val rpu = DolbyVisionP7.convertRpuNal(src, 0, src.size)
        assertNotNull(rpu)
        assertFalse(rpu!!.fel)
        assertArrayEquals(payload(nal(load("mel_to_81"))), payload(rpu.nal))
    }

    @Test
    fun fullEnhancementLayerMatchesDoviTool() {
        val src = nal(load("fel_orig"))
        // dovi_tool's file keeps the reshaping curves (its mode 4).
        val kept = DolbyVisionP7.convertRpuNal(src, 0, src.size, keepFelMapping = true)
        assertNotNull(kept)
        assertTrue(kept!!.fel)
        assertArrayEquals(payload(nal(load("fel_to_81"))), payload(kept.nal))
        // What Axon uses (mode 2): no-op curves, so shorter, and a valid profile 8 RPU.
        val noop = DolbyVisionP7.convertRpuNal(src, 0, src.size)
        assertNotNull(noop)
        assertTrue(noop!!.nal.size < kept.nal.size)
        assertNull(DolbyVisionP7.convertRpuNal(noop.nal, 0, noop.nal.size))
    }

    @Test
    fun otherProfilesAreLeftAlone() {
        for (name in listOf("profile8", "profile5", "mel_to_81")) {
            val src = nal(load(name))
            assertNull(name, DolbyVisionP7.convertRpuNal(src, 0, src.size))
        }
        val bad = nal(load("mel_orig")).also { it[40] = (it[40].toInt() xor 0x10).toByte() }
        assertNull("bad CRC", DolbyVisionP7.convertRpuNal(bad, 0, bad.size))
    }

    @Test
    fun framesLoseTheEnhancementLayer() {
        val rpu = nal(load("mel_orig"))
        val converted = DolbyVisionP7.convertRpuNal(rpu, 0, rpu.size)!!.nal
        val sc = byteArrayOf(0, 0, 0, 1)
        val slice = byteArrayOf(0x02, 0x01, 0x55, 0x66, 0x00, 0x00, 0x03, 0x01, 0x77)
        val el = byteArrayOf(0x7E, 0x01, 0x11, 0x22, 0x33)
        val frame = sc + slice + sc + el + sc + el + sc + rpu
        val out = DolbyVisionP7.Bytes()
        val conv = DolbyVisionP7.FrameConverter()
        conv.convert(frame, 0, frame.size, out)
        assertArrayEquals(sc + slice + sc + converted, out.data.copyOf(out.size))
        assertEquals(1, conv.converted)
        assertEquals(false, conv.fel)

        // A frame whose RPU is damaged gets the last good one.
        val bad = rpu.copyOf().also { it[40] = (it[40].toInt() xor 0x10).toByte() }
        val f2 = sc + slice + sc + bad
        conv.convert(f2, 0, f2.size, out)
        assertArrayEquals(sc + slice + sc + converted, out.data.copyOf(out.size))
        assertEquals(1, conv.failed)
    }

    @Test
    fun codecsStrings() {
        assertTrue(DolbyVisionP7.isProfile7("dvhe.07.06"))
        assertFalse(DolbyVisionP7.isProfile7("dvhe.08.06"))
        assertFalse(DolbyVisionP7.isProfile7(null))
        assertEquals("dvhe.08.06", DolbyVisionP7.profile8Codecs("dvhe.07.06"))
    }
}
