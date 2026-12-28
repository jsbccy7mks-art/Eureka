package com.zapp.tv.data

/**
 * Dolby Vision profile 7 to profile 8.1, frame by frame, the way dovi_tool's conversion mode 2
 * does it (github.com/quietvoid/dovi_tool, MIT licence, Copyright (c) quietvoid).
 *
 * Profile 7 (Blu-ray remuxes) carries a base layer (ordinary HDR10 HEVC), an enhancement layer (in
 * HEVC NAL units of type 63) and, per frame, an RPU (type 62) with the Dolby Vision instructions for
 * both. Most TV boxes can't decode that; profile 8.1 (one layer) they can. So the enhancement layer
 * is dropped and each RPU is rewritten for one layer:
 * - header: the enhancement-layer flags off (el_spatial_resampling_filter_flag 0, disable_residual_flag 1)
 * - mapping: the enhancement layer's NLQ part removed, partitions 0; for a full enhancement layer
 *   (FEL) the reshaping curves set to no-op, as they were made to work with it
 * - display metadata: the profile 8.1 colour matrices; the extension blocks (L1, L2, L6, L8…) kept
 * - a new CRC32.
 * Parts that don't change are copied bit for bit, so the result matches dovi_tool exactly (checked
 * against its own test files).
 */
object DolbyVisionP7 {
    const val NAL_RPU = 62
    const val NAL_EL = 63

    /** A converted RPU NAL unit (2-byte header, escaped) and whether the source was a full enhancement layer. */
    class Rpu(val nal: ByteArray, val fel: Boolean)

    /** True for a profile 7 Dolby Vision format ("dvhe.07.06"). */
    fun isProfile7(codecs: String?): Boolean {
        val parts = codecs?.split('.') ?: return false
        return parts.size >= 2 && (parts[0] == "dvhe" || parts[0] == "dvh1") && parts[1] == "07"
    }

    /** True for a profile 8 Dolby Vision format ("dvhe.08.06"). */
    fun isProfile8(codecs: String?): Boolean {
        val parts = codecs?.split('.') ?: return false
        return parts.size >= 2 && (parts[0] == "dvhe" || parts[0] == "dvh1") && parts[1] == "08"
    }

    /** The profile 8 codecs string for a profile 7 one, same level ("dvhe.07.06" → "dvhe.08.06"). */
    fun profile8Codecs(codecs: String): String {
        val parts = codecs.split('.').toMutableList()
        parts[1] = "08"
        return parts.joinToString(".")
    }

    /**
     * One RPU NAL unit (from its 2-byte header to its end, still escaped) as profile 8.1, or null if
     * it isn't a profile 7 RPU this can convert (bad CRC, already profile 8, an unusual layout).
     * [keepFelMapping]: keep a full enhancement layer's reshaping curves (dovi_tool's mode 4).
     */
    fun convertRpuNal(src: ByteArray, off: Int, len: Int, keepFelMapping: Boolean = false): Rpu? =
        try {
            convert(src, off, len, keepFelMapping)
        } catch (e: RuntimeException) {
            null
        }

    private fun convert(src: ByteArray, off: Int, len: Int, keepFelMapping: Boolean): Rpu? {
        if (len < 27) return null
        if (((src[off].toInt() shr 1) and 0x3F) != NAL_RPU) return null
        val p = unescape(src, off + 2, len - 2)
        if (p.size < 25 || p[0] != 0x19.toByte()) return null
        var trailingZeroes = 0
        while (trailingZeroes < p.size && p[p.size - 1 - trailingZeroes] == 0.toByte()) trailingZeroes++
        val rpuEnd = p.size - trailingZeroes
        if (rpuEnd < 7 || p[rpuEnd - 1] != 0x80.toByte()) return null
        val crcStart = rpuEnd - 5
        if (crc32(p, 1, crcStart) != readInt(p, crcStart)) return null

        val r = BitReader(p, crcStart)
        r.skip(8) // 0x19

        // rpu_data_header
        if (r.bits(6) != 2L) return null // rpu_type
        val rpuFormat = r.bits(11)
        val vdrRpuProfile = r.bits(4)
        r.bits(4) // vdr_rpu_level
        if (!r.bit()) return null // vdr_seq_info_present_flag: always there in profile 7
        r.bit() // chroma_resampling_explicit_filter_flag
        val coefType = r.bits(2)
        val denom = if (coefType == 0L) r.ue() else 0L
        r.bits(2) // vdr_rpu_normalized_idc
        r.bit() // bl_video_full_range_flag
        if (rpuFormat and 0x700L != 0L) return null
        val blBitDepth = (r.ue() + 8).toInt()
        val elBitDepth = ((r.ue() and 0xFF) + 8).toInt()
        val vdrBitDepthMinus8 = r.ue()
        r.bit() // spatial_resampling_filter_flag
        val reserved3 = r.bits(3)
        val flagsAt = r.pos
        val elSpatial = r.bit()
        val disableResidual = r.bit()
        val afterFlags = r.pos
        val dmPresent = r.bit()
        val usePrev = r.bit()
        if (usePrev) r.ue() // prev_vdr_rpu_id
        val headerEnd = r.pos
        // Profile 7 only (profile 8 needs nothing; 4 isn't handled).
        if (vdrRpuProfile != 1L || !elSpatial || disableResidual || vdrBitDepthMinus8 != 4L) return null
        if (blBitDepth > 16 || elBitDepth > 16) return null
        val denomLen = when (coefType) {
            0L -> denom.toInt().takeIf { it in 0..32 } ?: return null
            1L -> 32
            else -> return null
        }

        // rpu_data_mapping
        var fel = false
        var mappingStart = 0
        var idsEnd = 0
        var pivotsEnd = 0
        var paramsStart = 0
        var paramsEnd = 0
        if (!usePrev) {
            mappingStart = r.pos
            r.ue(); r.ue(); r.ue() // vdr_rpu_id, mapping_color_space, mapping_chroma_format_idc
            idsEnd = r.pos
            val pieces = IntArray(3)
            for (c in 0 until 3) {
                val pivotsMinus2 = r.ue()
                if (pivotsMinus2 >= 8) return null
                pieces[c] = pivotsMinus2.toInt() + 1
                repeat(pivotsMinus2.toInt() + 2) { r.bits(blBitDepth) }
            }
            pivotsEnd = r.pos
            // Profile 7's NLQ parameters (dropped).
            if (r.bits(3) != 0L) return null // nlq_method_idc: linear dead zone
            r.bits(blBitDepth); r.bits(blBitDepth) // nlq_pred_pivot_value
            r.ue(); r.ue() // num_x_partitions_minus1, num_y_partitions_minus1 (written as 0)
            paramsStart = r.pos
            for (c in 0 until 3) {
                repeat(pieces[c]) {
                    when (r.ue()) {
                        0L -> { // polynomial
                            val order = r.ue()
                            if (order > 1) return null
                            if (order == 0L && r.bit()) return null // linear interpolation: dovi_tool doesn't take it either
                            repeat(order.toInt() + 2) {
                                if (coefType == 0L) r.se()
                                r.bits(denomLen)
                            }
                        }
                        1L -> { // MMR
                            val order = r.bits(2)
                            if (order > 2) return null
                            if (coefType == 0L) r.se()
                            r.bits(denomLen)
                            repeat((order.toInt() + 1) * 7) {
                                if (coefType == 0L) r.se()
                                r.bits(denomLen)
                            }
                        }
                        else -> return null
                    }
                }
            }
            paramsEnd = r.pos
            // rpu_data_nlq: all at their minimum is a minimal enhancement layer (MEL), anything else full (FEL).
            var mel = coefType == 0L
            for (c in 0 until 3) {
                if (r.bits(elBitDepth) != 0L) mel = false // nlq_offset
                if (coefType == 0L && r.ue() != 1L) mel = false // vdr_in_max_int
                if (r.bits(denomLen) != 0L) mel = false // vdr_in_max
                if (coefType == 0L && r.ue() != 0L) mel = false // linear_deadzone_slope_int
                if (r.bits(denomLen) != 0L) mel = false
                if (coefType == 0L && r.ue() != 0L) mel = false // linear_deadzone_threshold_int
                if (r.bits(denomLen) != 0L) mel = false
            }
            fel = !mel
        }

        // vdr_dm_data
        val compressed = reserved3 == 1L
        var dmStart = 0
        var dmIdsEnd = 0
        var eotfAt = 0
        var chromaAt = 0
        var numExtBlocks = 0L
        if (dmPresent) {
            dmStart = r.pos
            r.ue(); r.ue(); r.ue() // affected_dm_metadata_id, current_dm_metadata_id, scene_refresh_flag
            dmIdsEnd = r.pos
            if (!compressed) {
                r.skip(9 * 16 + 3 * 32 + 9 * 16) // ycc_to_rgb and rgb_to_lms: replaced
                eotfAt = r.pos
                r.skip(16 + 16 + 16 + 32 + 5) // signal_eotf…, signal_bit_depth
                r.skip(2) // signal_color_space: 0
                chromaAt = r.pos
                r.skip(2 + 2 + 12 + 12 + 10) // chroma format, full range, source min/max PQ, diagonal
            }
            numExtBlocks = r.ue()
        }
        // To a byte boundary (dm_alignment_zero_bit, or rpu_alignment_zero_bit with no display
        // metadata); everything from there to the CRC is copied byte for byte.
        while (r.pos % 8 != 0) if (r.bit()) return null
        val tailStart = r.pos / 8

        val w = BitWriter(p.size + 32)
        w.bits(8, 0x19)
        w.copy(p, 8, flagsAt)
        w.bit(false) // el_spatial_resampling_filter_flag
        w.bit(true) // disable_residual_flag
        w.copy(p, afterFlags, headerEnd)
        if (!usePrev) {
            if (fel && !keepFelMapping) {
                // No-op reshaping (profile 8.1's default): one piece, 0..1023, y = x.
                w.copy(p, mappingStart, idsEnd)
                repeat(3) {
                    w.ue(0)
                    w.bits(blBitDepth, 0)
                    w.bits(blBitDepth, 1023)
                }
                w.ue(0); w.ue(0)
                repeat(3) {
                    w.ue(0) // polynomial
                    w.ue(0) // poly_order_minus1
                    w.bit(false) // linear_interp_flag
                    if (coefType == 0L) w.se(0)
                    w.bits(denomLen, 0)
                    if (coefType == 0L) w.se(1)
                    w.bits(denomLen, 0)
                }
            } else {
                w.copy(p, mappingStart, pivotsEnd)
                w.ue(0); w.ue(0)
                w.copy(p, paramsStart, paramsEnd)
            }
        }
        if (dmPresent) {
            w.copy(p, dmStart, dmIdsEnd)
            if (!compressed) {
                for (v in P81_YCC_TO_RGB) w.bits(16, v.toLong() and 0xFFFF)
                for (v in P81_YCC_OFFSETS) w.bits(32, v)
                for (v in P81_RGB_TO_LMS) w.bits(16, v.toLong() and 0xFFFF)
                w.copy(p, eotfAt, eotfAt + 85)
                w.bits(2, 0)
                w.copy(p, chromaAt, chromaAt + 38)
            }
            w.ue(numExtBlocks)
        }
        w.align()
        w.bytes(p, tailStart, crcStart)
        val crc = crc32(w.buf, 1, w.byteLength)
        w.bits(32, crc.toLong() and 0xFFFFFFFFL)
        w.bits(8, 0x80)
        repeat(trailingZeroes) { w.bits(8, 0) }

        val escaped = escape(w.buf, w.byteLength)
        val nal = ByteArray(escaped.size + 2)
        nal[0] = 0x7C
        nal[1] = 0x01
        System.arraycopy(escaped, 0, nal, 2, escaped.size)
        return Rpu(nal, fel)
    }

    private val P81_YCC_TO_RGB = intArrayOf(9574, 0, 13802, 9574, -1540, -5348, 9574, 17610, 0)
    private val P81_YCC_OFFSETS = longArrayOf(16777216L, 134217728L, 134217728L)
    private val P81_RGB_TO_LMS = intArrayOf(7222, 8771, 390, 2654, 12430, 1300, 0, 422, 15962)

    /**
     * One video frame (start-code separated NAL units): the enhancement layer dropped and the RPU
     * converted. Keeps the last good RPU, used again if one frame's can't be converted.
     */
    class FrameConverter(
        private val keepFelMapping: Boolean = false,
        /** Takes the Dolby Vision data out altogether, leaving the ordinary HDR10 picture. */
        val strip: Boolean = false,
    ) {
        var converted = 0
            private set
        var failed = 0
            private set
        /** From the first RPU: true for a full enhancement layer, false for a minimal one. */
        var fel: Boolean? = null
            private set
        private var lastGood: ByteArray? = null

        /** Writes the converted frame [src] (from..to) into [out]. */
        fun convert(src: ByteArray, from: Int, to: Int, out: Bytes) {
            out.clear()
            // Start codes (00 00 01; a fourth zero in front belongs to the start code).
            var segStart = -1
            var nalStart = -1
            var i = from
            while (true) {
                val at = nextStartCode(src, i, to)
                val segEnd = if (at < 0) to else if (at - 1 >= maxOf(from, nalStart) && src[at - 1] == 0.toByte()) at - 1 else at
                if (nalStart < 0) {
                    out.add(src, from, segEnd) // anything before the first start code
                } else {
                    frameNal(src, segStart, nalStart, segEnd, out)
                }
                if (at < 0) break
                segStart = segEnd
                nalStart = at + 3
                i = nalStart
            }
        }

        private fun frameNal(src: ByteArray, segStart: Int, nalStart: Int, nalEnd: Int, out: Bytes) {
            if (nalEnd <= nalStart) {
                out.add(src, segStart, nalEnd)
                return
            }
            when ((src[nalStart].toInt() shr 1) and 0x3F) {
                NAL_EL -> Unit
                NAL_RPU -> if (!strip) {
                    val rpu = convertRpuNal(src, nalStart, nalEnd - nalStart, keepFelMapping)
                    if (rpu != null) {
                        converted++
                        if (fel == null) fel = rpu.fel
                        lastGood = rpu.nal
                        out.add(START_CODE, 0, 4)
                        out.add(rpu.nal, 0, rpu.nal.size)
                    } else {
                        failed++
                        val last = lastGood
                        if (last != null) {
                            out.add(START_CODE, 0, 4)
                            out.add(last, 0, last.size)
                        } else {
                            out.add(src, segStart, nalEnd)
                        }
                    }
                }
                else -> out.add(src, segStart, nalEnd)
            }
        }
    }

    private val START_CODE = byteArrayOf(0, 0, 0, 1)

    /** Index of the next 00 00 01 at or after [from], or -1. */
    private fun nextStartCode(d: ByteArray, from: Int, to: Int): Int {
        var i = from
        while (i + 2 < to) {
            val b = d[i + 2].toInt()
            when {
                b > 1 || b < 0 -> i += 3
                b == 1 && d[i] == 0.toByte() && d[i + 1] == 0.toByte() -> return i
                else -> i++
            }
        }
        return -1
    }

    /** A growable byte buffer. */
    class Bytes(capacity: Int = 1 shl 16) {
        var data = ByteArray(capacity)
            private set
        var size = 0
            private set

        fun clear() {
            size = 0
        }

        fun add(src: ByteArray, from: Int, to: Int) {
            val n = to - from
            if (n <= 0) return
            ensure(size + n)
            System.arraycopy(src, from, data, size, n)
            size += n
        }

        fun ensure(capacity: Int) {
            if (capacity > data.size) data = data.copyOf(maxOf(capacity, data.size * 2))
        }
    }

    // ------------------------------------------------------------------ bits, CRC, escaping

    private class BitReader(private val d: ByteArray, endByte: Int) {
        private val limit = endByte * 8
        var pos = 0

        fun bit(): Boolean {
            check(pos < limit)
            val b = (d[pos shr 3].toInt() shr (7 - (pos and 7))) and 1
            pos++
            return b == 1
        }

        fun bits(n: Int): Long {
            check(n in 0..64 && pos + n <= limit)
            var v = 0L
            repeat(n) { v = (v shl 1) or (if (bit()) 1L else 0L) }
            return v
        }

        fun skip(n: Int) {
            check(pos + n <= limit)
            pos += n
        }

        fun ue(): Long {
            var zeros = 0
            while (!bit()) {
                zeros++
                check(zeros < 32)
            }
            return (1L shl zeros) - 1 + bits(zeros)
        }

        fun se(): Long {
            val k = ue()
            return if (k and 1L == 1L) (k + 1) / 2 else -(k / 2)
        }
    }

    private class BitWriter(capacity: Int) {
        var buf = ByteArray(capacity)
            private set
        private var pos = 0
        val byteLength get() = (pos + 7) / 8

        fun bit(b: Boolean) {
            val i = pos shr 3
            if (i >= buf.size) buf = buf.copyOf(buf.size * 2)
            if (b) buf[i] = (buf[i].toInt() or (0x80 ushr (pos and 7))).toByte()
            pos++
        }

        fun bits(n: Int, v: Long) {
            for (k in n - 1 downTo 0) bit((v ushr k) and 1L == 1L)
        }

        fun ue(v: Long) {
            val x = v + 1
            val len = 64 - java.lang.Long.numberOfLeadingZeros(x)
            bits(len - 1, 0)
            bits(len, x)
        }

        fun se(v: Long) = ue(if (v > 0) 2 * v - 1 else -2 * v)

        fun align() {
            while (pos % 8 != 0) bit(false)
        }

        /** Copies bits [from, to) of [src]. */
        fun copy(src: ByteArray, from: Int, to: Int) {
            for (k in from until to) bit((src[k shr 3].toInt() shr (7 - (k and 7))) and 1 == 1)
        }

        /** Copies whole bytes [from, to) of [src]; the writer must be on a byte boundary. */
        fun bytes(src: ByteArray, from: Int, to: Int) {
            check(pos % 8 == 0)
            val n = to - from
            if (n <= 0) return
            val i = pos shr 3
            if (i + n > buf.size) buf = buf.copyOf(maxOf(buf.size * 2, i + n + 16))
            System.arraycopy(src, from, buf, i, n)
            pos += n * 8
        }
    }

    private val CRC_TABLE = IntArray(256) { n ->
        var c = n shl 24
        repeat(8) { c = if (c and Int.MIN_VALUE != 0) (c shl 1) xor 0x04C11DB7 else c shl 1 }
        c
    }

    /** CRC-32/MPEG-2, as Dolby Vision RPUs use. */
    internal fun crc32(d: ByteArray, from: Int, to: Int): Int {
        var crc = -1
        for (i in from until to) crc = (crc shl 8) xor CRC_TABLE[((crc ushr 24) xor (d[i].toInt() and 0xFF)) and 0xFF]
        return crc
    }

    private fun readInt(d: ByteArray, at: Int): Int =
        ((d[at].toInt() and 0xFF) shl 24) or ((d[at + 1].toInt() and 0xFF) shl 16) or ((d[at + 2].toInt() and 0xFF) shl 8) or (d[at + 3].toInt() and 0xFF)

    /** Removes emulation prevention bytes (00 00 03 → 00 00), as dovi_tool does. */
    internal fun unescape(d: ByteArray, off: Int, len: Int): ByteArray {
        if (len <= 2) return d.copyOfRange(off, off + len)
        val out = ByteArray(len)
        var n = 0
        out[n++] = d[off]
        out[n++] = d[off + 1]
        for (i in off + 2 until off + len) {
            if (!(d[i - 2] == 0.toByte() && d[i - 1] == 0.toByte() && d[i] == 3.toByte())) out[n++] = d[i]
        }
        return out.copyOf(n)
    }

    /** Adds emulation prevention bytes, as dovi_tool does. */
    internal fun escape(d: ByteArray, len: Int): ByteArray {
        val out = ArrayList<Byte>(len + 16)
        for (k in 0 until len) out.add(d[k])
        var i = 0
        while (i < out.size) {
            if (i > 2 && out[i - 2] == 0.toByte() && out[i - 1] == 0.toByte() && (out[i].toInt() and 0xFF) <= 3) out.add(i, 3)
            i++
        }
        return out.toByteArray()
    }
}
