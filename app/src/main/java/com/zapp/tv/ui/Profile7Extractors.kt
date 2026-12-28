@file:OptIn(UnstableApi::class)

package com.zapp.tv.ui

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ForwardingExtractor
import androidx.media3.extractor.ForwardingExtractorOutput
import androidx.media3.extractor.ForwardingExtractorsFactory
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.mkv.MatroskaExtractor
import androidx.media3.extractor.mp4.FragmentedMp4Extractor
import androidx.media3.extractor.mp4.Mp4Extractor
import com.zapp.tv.data.DolbyVisionP7
import java.io.EOFException

/**
 * Settings, Picture, "Convert Dolby Vision profile 7": Blu-ray remuxes (MKV and MP4) are turned into
 * profile 8.1 as the film is read from the file, before the decoder sees it (see [DolbyVisionP7]).
 * The video track is announced as profile 8, the enhancement layer never reaches the decoder, and
 * each frame's Dolby Vision data is rewritten. If the very first frame's can't be converted, the
 * film plays as it is instead.
 */
class Profile7ExtractorsFactory(
    private val enabled: () -> Boolean,
    private val options: VideoFormatOptions = VideoFormatOptions.OFF,
) : ForwardingExtractorsFactory(DefaultExtractorsFactory()) {
    override fun createExtractors(): Array<Extractor> = super.createExtractors().map(::wrap).toTypedArray()

    override fun createExtractors(uri: Uri, responseHeaders: Map<String, List<String>>): Array<Extractor> =
        super.createExtractors(uri, responseHeaders).map(::wrap).toTypedArray()

    private fun wrap(e: Extractor): Extractor {
        val base = e.underlyingImplementation
        return if (base is MatroskaExtractor || base is Mp4Extractor || base is FragmentedMp4Extractor) Profile7Extractor(e, enabled, options) else e
    }
}

/**
 * Carried by a converted video track's Format (customData), for Stream info: the enhancement layer
 * the film had, "FEL" or "MEL", once the first frame is converted.
 */
class Profile7Mark {
    @Volatile
    var layer: String? = null
}

private class Profile7Extractor(delegate: Extractor, private val enabled: () -> Boolean, private val options: VideoFormatOptions) : ForwardingExtractor(delegate) {
    private val outputs = ArrayList<Profile7TrackOutput>()

    override fun init(output: ExtractorOutput) {
        super.init(
            object : ForwardingExtractorOutput(output) {
                private val made = HashMap<Int, TrackOutput>()

                override fun track(id: Int, type: Int): TrackOutput {
                    made[id]?.let { return it }
                    val inner = super.track(id, type)
                    val made1 = if (type == C.TRACK_TYPE_VIDEO) Profile7TrackOutput(inner, enabled, options).also { outputs += it } else inner
                    made[id] = made1
                    return made1
                }
            },
        )
    }

    override fun seek(position: Long, timeUs: Long) {
        super.seek(position, timeUs)
        // A sample half read before the seek is thrown away by the player too.
        outputs.forEach { it.reset() }
    }
}

/**
 * Holds each video sample until it's complete, converts it, and passes it on. Untouched (straight
 * through) for anything that isn't profile 7.
 */
internal class Profile7TrackOutput(private val down: TrackOutput, private val enabled: () -> Boolean, private val options: VideoFormatOptions) : TrackOutput {
    private var active = false
    private var original: Format? = null
    private var mark = Profile7Mark()
    private var buf = ByteArray(1 shl 20)
    private var len = 0
    private val out = DolbyVisionP7.Bytes(1 shl 20)
    private val frame = DolbyVisionP7.Bytes(1 shl 16)
    private var converter = DolbyVisionP7.FrameConverter()
    private val scratch = ParsableByteArray()

    fun reset() {
        len = 0
    }

    override fun durationUs(durationUs: Long) = down.durationUs(durationUs)

    override fun format(format: Format) {
        val seven = DolbyVisionP7.isProfile7(format.codecs)
        // No Dolby Vision wanted: its data never reaches the decoder, so the TV can't be put into it.
        val strip = (seven || DolbyVisionP7.isProfile8(format.codecs)) && runCatching { options.noDolbyVision() }.getOrDefault(false)
        val p7 = !strip && seven && runCatching { enabled() }.getOrDefault(false)
        if ((p7 || strip) && (!active || converter.strip != strip)) {
            converter = DolbyVisionP7.FrameConverter(strip = strip)
            mark = Profile7Mark()
            len = 0
        }
        active = p7 || strip
        original = format
        val announced = when {
            strip -> hdr10Base(format)
            p7 -> {
                val b = format.buildUpon().setCodecs(DolbyVisionP7.profile8Codecs(format.codecs!!))
                if (format.customData == null) b.setCustomData(mark)
                b.build()
            }
            asHdr10Base(format) -> hdr10Base(format)
            else -> format
        }
        down.format(withFrameRate(announced))
    }

    /** Settings, Playback, Advanced: Dolby Vision profile 8 as it is read, to be played as its HDR10 base layer. */
    private fun asHdr10Base(f: Format): Boolean = DolbyVisionP7.isProfile8(f.codecs) && runCatching { options.dvAsHdr10() }.getOrDefault(false)

    /**
     * The same video announced as plain HEVC, so the box's ordinary HEVC decoder plays it (the
     * Dolby Vision data in the stream is simply ignored): the HDR10 picture underneath.
     */
    private fun hdr10Base(f: Format): Format {
        val b = f.buildUpon().setSampleMimeType(MimeTypes.VIDEO_H265).setCodecs(null)
        if (f.customData == null) b.setCustomData(Hdr10BaseMark(if (DolbyVisionP7.isProfile7(f.codecs)) 7 else 8))
        return b.build()
    }

    /**
     * Settings, Playback, Advanced: a file that states no frame rate (MKVs often don't) leaves the
     * decoder to guess; with the option on it is told the rate measured before the film started.
     * What the file said is kept for Stream info.
     */
    private fun withFrameRate(f: Format): Format {
        val declared = f.frameRate.takeIf { it > 0f }
        VideoFormatNotes.declaredFps = declared
        VideoFormatNotes.hintedFps = null
        if (declared != null) return f
        val hint = runCatching { options.frameRateHint() }.getOrNull()?.takeIf { it > 1f } ?: return f
        VideoFormatNotes.hintedFps = hint
        return f.buildUpon().setFrameRate(hint).build()
    }

    override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
        if (!active) return down.sampleData(input, length, allowEndOfInput, sampleDataPart)
        grow(len + length)
        val n = input.read(buf, len, length)
        if (n == C.RESULT_END_OF_INPUT) {
            if (allowEndOfInput) return C.RESULT_END_OF_INPUT
            throw EOFException()
        }
        len += n
        return n
    }

    override fun sampleData(data: ParsableByteArray, length: Int, sampleDataPart: Int) {
        if (!active) return down.sampleData(data, length, sampleDataPart)
        grow(len + length)
        data.readBytes(buf, len, length)
        len += length
    }

    override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
        if (!active) return down.sampleMetadata(timeUs, flags, size, offset, cryptoData)
        val end = len - offset
        val start = end - size
        if (start < 0) {
            // Shouldn't happen: pass on what there is as it is.
            pass(buf, 0, len)
            down.sampleMetadata(timeUs, flags, len - offset, offset, cryptoData)
            len = 0
            return
        }
        if (cryptoData != null) {
            pass(buf, start, end)
        } else if ((flags and C.BUFFER_FLAG_HAS_SUPPLEMENTAL_DATA) != 0 && size >= 4) {
            // size of the frame (4 bytes) · frame · supplemental data (HDR10+)
            val frameSize = ((buf[start].toInt() and 0xFF) shl 24) or ((buf[start + 1].toInt() and 0xFF) shl 16) or
                ((buf[start + 2].toInt() and 0xFF) shl 8) or (buf[start + 3].toInt() and 0xFF)
            val frameEnd = (start + 4 + frameSize).coerceAtMost(end)
            convertFrame(start + 4, frameEnd)
            val newSize = frame.size
            val head = byteArrayOf((newSize ushr 24).toByte(), (newSize ushr 16).toByte(), (newSize ushr 8).toByte(), newSize.toByte())
            out.clear()
            out.add(head, 0, 4)
            out.add(frame.data, 0, frame.size)
            out.add(buf, frameEnd, end)
            if (!fallBack(start, end)) pass(out.data, 0, out.size)
        } else {
            convertFrame(start, end)
            if (!fallBack(start, end)) pass(frame.data, 0, frame.size)
        }
        down.sampleMetadata(timeUs, flags, written, 0, cryptoData)
        if (active) {
            // Anything after this sample belongs to the next one.
            System.arraycopy(buf, end, buf, 0, offset)
            len = offset
        } else {
            // Fell back: what's already here of the next sample goes straight on, like the rest.
            if (offset > 0) pass(buf, end, end + offset)
            len = 0
        }
    }

    private var written = 0

    private fun convertFrame(from: Int, to: Int) {
        converter.convert(buf, from, to, frame)
        if (mark.layer == null) converter.fel?.let { mark.layer = if (it) "FEL" else "MEL" }
    }

    /**
     * The very first Dolby Vision frame couldn't be converted: the film goes on as it is (announced
     * as profile 7 again), this frame included. Returns true if it did.
     */
    private fun fallBack(start: Int, end: Int): Boolean {
        if (converter.converted > 0 || converter.failed == 0) return false
        active = false
        original?.let { down.format(withFrameRate(it)) }
        pass(buf, start, end)
        return true
    }

    private fun pass(data: ByteArray, from: Int, to: Int) {
        val n = to - from
        written = n
        if (n <= 0) return
        scratch.reset(data, to)
        scratch.position = from
        down.sampleData(scratch, n, TrackOutput.SAMPLE_DATA_PART_MAIN)
    }

    private fun grow(capacity: Int) {
        if (capacity > buf.size) buf = buf.copyOf(maxOf(capacity, buf.size * 2))
    }
}
