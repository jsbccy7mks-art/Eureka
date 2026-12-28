@file:OptIn(UnstableApi::class)

package com.zapp.tv.ui

import android.media.MediaFormat
import androidx.annotation.OptIn
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import java.util.Locale
import kotlin.math.abs

/**
 * What the video track's format may be changed to on its way to the decoder (Settings, Playback,
 * Advanced). Read each time a film's format arrives, so a switch applies to the next film.
 */
class VideoFormatOptions(
    /** The frame rate to tell the decoder when the file states none (null: leave it). */
    val frameRateHint: () -> Float?,
    /** Play a Dolby Vision profile 8 film as its HDR10 base layer. */
    val dvAsHdr10: () -> Boolean,
    /** Settings, Playback, HDR says no Dolby Vision: whatever a file is called, it's played as the HDR10 picture underneath. */
    val noDolbyVision: () -> Boolean = { false },
) {
    companion object {
        val OFF = VideoFormatOptions({ null }, { false })
    }
}

/** Carried by a video track's Format (customData) when Dolby Vision is being played as HDR10, for Stream info. */
class Hdr10BaseMark(val profile: Int)

/** What the extractor saw of the video track, for Stream info (set on the loading thread). */
object VideoFormatNotes {
    /** The frame rate the file itself states (null: none). */
    @Volatile
    var declaredFps: Float? = null

    /** The rate the decoder was told instead, when the file stated none. */
    @Volatile
    var hintedFps: Float? = null

    fun clear() {
        declaredFps = null
        hintedFps = null
    }
}

/**
 * Watches how evenly the video's frames are handed to the screen, for Stream info: the gaps
 * between frames (a steady film at the right refresh rate has the same gap every time), how early
 * each frame was ready, and the frame rate the decoder was set up with. Passes every frame on to
 * [next] (the live frame rate measurer), since a player has room for one listener only.
 * Not called while a film is tunneled: the box times those frames itself.
 */
internal class FramePacing(private val next: VideoFrameMetadataListener) : VideoFrameMetadataListener {
    private val gaps = LongArray(RING)
    private var gapCount = 0
    private var gapNext = 0
    private var lastRelease = Long.MIN_VALUE
    private var frames = 0L
    private var stalls = 0
    private var late = 0L
    private var aheadSum = 0L
    private var aheadMin = Long.MAX_VALUE
    private var configured = -1f
    private var reported = -1f

    /** Frames handed to the screen since the film started. */
    val count: Long get() = synchronized(this) { frames }

    fun reset() {
        synchronized(this) {
            gapCount = 0
            gapNext = 0
            lastRelease = Long.MIN_VALUE
            frames = 0L
            stalls = 0
            late = 0L
            aheadSum = 0L
            aheadMin = Long.MAX_VALUE
            configured = -1f
            reported = -1f
        }
    }

    override fun onVideoFrameAboutToBeRendered(presentationTimeUs: Long, releaseTimeNs: Long, format: Format, mediaFormat: MediaFormat?) {
        next.onVideoFrameAboutToBeRendered(presentationTimeUs, releaseTimeNs, format, mediaFormat)
        val ahead = (releaseTimeNs - System.nanoTime()).coerceIn(-1_000_000_000L, 1_000_000_000L)
        synchronized(this) {
            frames++
            configured = format.frameRate
            if (reported < 0f && mediaFormat != null) reported = frameRateOf(mediaFormat)
            if (ahead < 0) late++
            aheadSum += ahead
            if (ahead < aheadMin) aheadMin = ahead
            if (lastRelease != Long.MIN_VALUE) {
                val gap = releaseTimeNs - lastRelease
                if (gap in MIN_GAP..MAX_GAP) {
                    gaps[gapNext] = gap
                    gapNext = (gapNext + 1) % RING
                    if (gapCount < RING) gapCount++
                } else if (gap > MAX_GAP) {
                    stalls++
                }
            }
            lastRelease = releaseTimeNs
        }
    }

    /** The rows for Stream info. [nominalFps] is the film's own rate; [tunnelingAsked] whether tunneling was asked for. */
    fun rows(nominalFps: Float?, tunnelingAsked: Boolean): List<Pair<String, String>> = synchronized(this) { build(nominalFps, tunnelingAsked) }

    private fun build(nominalFps: Float?, tunnelingAsked: Boolean): List<Pair<String, String>> {
        val rows = ArrayList<Pair<String, String>>()
        if (tunnelingAsked) {
            rows.add(
                "Tunneling" to if (frames == 0L) "On: the box times the frames itself, so no frame timing is shown" else "Asked for, but this decoder isn't tunneling",
            )
        }
        if (frames < 2) return rows
        val setTo = if (configured > 0f) rate(configured) + " fps" else "nothing (the file gave none)"
        rows.add("Decoder set to" to if (reported > 0f) "$setTo (codec says ${rate(reported)})" else setTo)
        val n = gapCount
        if (n >= 10) {
            val sorted = gaps.copyOf(n)
            sorted.sort()
            val median = sorted[n / 2]
            val expected = nominalFps?.takeIf { it > 1f }?.let { (1_000_000_000.0 / it).toLong() } ?: median
            var onBeat = 0
            for (g in sorted) if (abs(g - expected) <= TOLERANCE) onBeat++
            val text = "${100 * onBeat / n}% at ${ms(expected)}, longest ${ms(sorted[n - 1])}" + if (stalls > 0) ", $stalls over 0.25 s" else ""
            rows.add("Frame gaps" to text)
        }
        val avg = aheadSum / frames
        rows.add("Ready early" to "avg ${ms(avg)}, least ${ms(aheadMin)}, $late late")
        return rows
    }

    private fun frameRateOf(m: MediaFormat): Float {
        if (!m.containsKey(MediaFormat.KEY_FRAME_RATE)) return -1f
        return try {
            m.getFloat(MediaFormat.KEY_FRAME_RATE)
        } catch (e: Exception) {
            try {
                m.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat()
            } catch (e2: Exception) {
                -1f
            }
        }
    }

    private fun ms(ns: Long): String = String.format(Locale.UK, "%.1f ms", ns / 1_000_000.0)

    companion object {
        private const val RING = 600
        private const val MIN_GAP = 5_000_000L
        private const val MAX_GAP = 250_000_000L
        private const val TOLERANCE = 2_500_000L

        fun rate(f: Float): String = String.format(Locale.UK, "%.3f", f).trimEnd('0').trimEnd('.')
    }
}
