package com.zapp.tv.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What the film's sound is doing, a tenth of a second at a time: how loud the speech band is.
 * Filled while the film plays (see ListeningAudioSink), read by [SubtitleSync] to line subtitles up
 * with the voices. Only sound the box itself decodes can be heard; sound passed on to a TV or
 * amplifier untouched never reaches it.
 */
class SpeechEnvelope {
    enum class Kind { INT16, FLOAT, INT24, INT32 }

    /** Only listens while a film or episode plays. */
    @Volatile
    var enabled = false

    /** Whether the sound now playing is one this can hear: null until known, false when it is passed on as it is. */
    @Volatile
    var hearable: Boolean? = null
        private set

    /** The film's own clock time (µs) at the end of the last sound heard, or -1 before any. */
    @Volatile
    var lastTimeUs = -1L
        private set

    private val lock = Any()
    private var sumSq = DoubleArray(2048)
    private var counts = IntArray(2048)
    private var top = -1

    private var kind: Kind? = null
    private var channels = 0
    private var rate = 0
    private var binFrames = 1

    // Speech band: a high-pass near 300 Hz then a low-pass near 3.4 kHz (one pole each).
    private var hpA = 0.0
    private var lpB = 0.0
    private var lastIn = 0.0
    private var lastHp = 0.0
    private var lastLp = 0.0

    /** Forgets everything heard (a new film). */
    fun reset() {
        synchronized(lock) {
            java.util.Arrays.fill(sumSq, 0, min(sumSq.size, top + 1), 0.0)
            java.util.Arrays.fill(counts, 0, min(counts.size, top + 1), 0)
            top = -1
            lastTimeUs = -1L
            lastIn = 0.0
            lastHp = 0.0
            lastLp = 0.0
        }
    }

    /** The sound's format changed. [kind] null: not plain sound (passed on as it is, so nothing to hear). */
    fun setFormat(kind: Kind?, channels: Int, sampleRate: Int) {
        synchronized(lock) {
            this.kind = kind
            this.channels = channels
            this.rate = sampleRate
            hearable = kind != null && channels >= 1 && sampleRate >= 8000
            if (hearable == true) {
                binFrames = max(1, sampleRate / 10)
                val dt = 1.0 / sampleRate
                val rcHp = 1.0 / (2 * Math.PI * 300.0)
                val rcLp = 1.0 / (2 * Math.PI * 3400.0)
                hpA = rcHp / (rcHp + dt)
                lpB = dt / (rcLp + dt)
            }
            lastIn = 0.0
            lastHp = 0.0
            lastLp = 0.0
        }
    }

    /** A jump in the sound (a seek): the filters start afresh. */
    fun discontinuity() {
        synchronized(lock) {
            lastIn = 0.0
            lastHp = 0.0
            lastLp = 0.0
        }
    }

    /**
     * Listens to a buffer of sound that starts [presentationUs] into the film. The buffer is only
     * read (a copy of its view), never moved.
     */
    fun onBuffer(src: ByteBuffer, presentationUs: Long) {
        if (!enabled) return
        val k = kind ?: return
        val ch = channels
        val fs = rate
        if (hearable != true || presentationUs < 0) return
        // The player counts the first stretch it plays from a point far into its own clock, and may stamp
        // sound with that added; taken off, this is the film's time (the time subtitles are given in).
        val filmUs = if (presentationUs >= RENDERER_OFFSET_US / 2) presentationUs - RENDERER_OFFSET_US else presentationUs
        val buf = src.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        val bytes = when (k) {
            Kind.INT16 -> 2
            Kind.FLOAT -> 4
            Kind.INT24 -> 3
            Kind.INT32 -> 4
        }
        val stride = bytes * ch
        val frames = buf.remaining() / stride
        if (frames <= 0) return
        // Dialogue sits in the centre channel of surround sound; stereo is added together.
        val centre = ch == 3 || ch >= 5
        var pos = buf.position()
        var frame = filmUs * fs / 1_000_000L
        var bin = (frame / binFrames).toInt()
        var next = (bin + 1L) * binFrames
        var acc = 0.0
        var n = 0
        var xPrev = 0.0
        var hp = 0.0
        var lp = 0.0
        synchronized(lock) {
            xPrev = lastIn
            hp = lastHp
            lp = lastLp
        }
        repeat(frames) {
            if (frame >= next) {
                add(bin, acc, n)
                acc = 0.0
                n = 0
                bin = (frame / binFrames).toInt()
                next = (bin + 1L) * binFrames
            }
            val x: Double = when {
                centre -> sample(buf, pos + 2 * bytes, k)
                ch >= 2 -> (sample(buf, pos, k) + sample(buf, pos + bytes, k)) * 0.5
                else -> sample(buf, pos, k)
            }
            hp = hpA * (hp + x - xPrev)
            xPrev = x
            lp += lpB * (hp - lp)
            acc += lp * lp
            n++
            pos += stride
            frame++
        }
        add(bin, acc, n)
        lastTimeUs = filmUs + frames * 1_000_000L / fs
        synchronized(lock) {
            lastIn = xPrev
            lastHp = hp
            lastLp = lp
        }
    }

    private fun sample(b: ByteBuffer, i: Int, k: Kind): Double = when (k) {
        Kind.INT16 -> b.getShort(i) / 32768.0
        Kind.FLOAT -> b.getFloat(i).toDouble()
        Kind.INT24 -> {
            var v = (b.get(i).toInt() and 0xFF) or ((b.get(i + 1).toInt() and 0xFF) shl 8) or (b.get(i + 2).toInt() shl 16)
            v = (v shl 8) shr 8
            v / 8388608.0
        }
        Kind.INT32 -> b.getInt(i) / 2147483648.0
    }

    private fun add(bin: Int, sum: Double, n: Int) {
        if (n <= 0 || bin < 0 || bin >= MAX_BINS) return
        synchronized(lock) {
            if (bin >= sumSq.size) {
                val size = min(MAX_BINS, max(bin + 1, sumSq.size * 2))
                sumSq = sumSq.copyOf(size)
                counts = counts.copyOf(size)
            }
            sumSq[bin] += sum
            counts[bin] += n
            if (bin > top) top = bin
        }
    }

    /** How loud each tenth of a second was (dB), and which tenths were heard (most of one). */
    class Snapshot(val db: FloatArray, val heard: BooleanArray) {
        /** Seconds of film heard. */
        val seconds: Double get() = heard.count { it } / 10.0
    }

    fun snapshot(): Snapshot {
        synchronized(lock) {
            val n = top + 1
            val db = FloatArray(max(n, 0))
            val heard = BooleanArray(max(n, 0))
            val half = max(1, binFrames / 2)
            for (i in 0 until n) {
                val c = counts[i]
                if (c >= half) {
                    heard[i] = true
                    db[i] = (10.0 * log10(sumSq[i] / c + 1e-10)).toFloat()
                }
            }
            return Snapshot(db, heard)
        }
    }

    /** Seconds of film heard so far. */
    fun secondsHeard(): Double {
        synchronized(lock) {
            val half = max(1, binFrames / 2)
            var c = 0
            for (i in 0..top) if (counts[i] >= half) c++
            return c / 10.0
        }
    }

    companion object {
        /** Four hours' worth of tenths of a second. */
        const val MAX_BINS = 144_000

        /** What ExoPlayer adds to the time of what it plays first (a million seconds). */
        const val RENDERER_OFFSET_US = 1_000_000_000_000L
    }
}

/**
 * Lines a subtitle file up with a film by listening: the times people speak (from the sound) are
 * matched against the times the subtitles are on, trying a shift of up to two minutes either way and
 * the usual speed differences between releases (25 and 24 against 23.976 frames a second). Done on
 * tenths of a second, like the sound is kept.
 */
object SubtitleSync {
    const val BIN_MS = 100

    /** Subtitle time × this = film time, before the shift: the same speed, and the usual frame-rate mix-ups. */
    val RATIOS = doubleArrayOf(1.0, 1.001, 0.999, 25.0 / 23.976, 23.976 / 25.0, 25.0 / 24.0, 24.0 / 25.0)

    /** The film's time for a subtitle's time T is [rate] × T + [offsetMs]. */
    class Result(
        val offsetMs: Long,
        val rate: Double,
        /** How far the best match stands out from chance. */
        val z: Double,
        /** How much better than the best match that disagrees with it. */
        val margin: Double,
        val fromS: Double,
        val toS: Double,
    ) {
        val confident: Boolean get() = z >= MIN_Z && margin >= MIN_MARGIN

        /** Whether [other] puts the subtitles in the same place across what was heard (to within half a second). */
        fun agreesWith(other: Result): Boolean = disagreement(this, other, fromS) < 0.5 && disagreement(this, other, toS) < 0.5
    }

    const val MIN_Z = 5.0
    const val MIN_MARGIN = 1.4

    /** How far apart two answers put a subtitle that sits at film time [v] (seconds). */
    private fun disagreement(a: Result, b: Result, v: Double): Double {
        val t = (v - a.offsetMs / 1000.0) / a.rate
        return abs(b.rate * t + b.offsetMs / 1000.0 - v)
    }

    /**
     * How speech-like each tenth of a second sounded, 0 to 1: its loudness above the quiet of the
     * surrounding half minute. Unheard tenths (and those with no surroundings) count as 0 in [valid].
     */
    fun speechFrom(db: FloatArray, heard: BooleanArray): Pair<FloatArray, BooleanArray> {
        val n = db.size
        val a = FloatArray(n)
        val valid = BooleanArray(n)
        var first = -1
        var last = -1
        for (i in 0 until n) if (heard[i]) {
            if (first < 0) first = i
            last = i
        }
        if (first < 0) return Pair(a, valid)
        val window = FloatArray(300)
        var k = first - first % 10
        while (k <= last) {
            val lo = max(0, k - 150)
            val hi = min(n, k + 150)
            var m = 0
            for (i in lo until hi) if (heard[i]) window[m++] = db[i]
            if (m >= 30) {
                java.util.Arrays.sort(window, 0, m)
                val floor = window[(m * 0.2).toInt()]
                for (i in k until min(n, k + 10)) if (heard[i]) {
                    a[i] = ((db[i] - floor - 3f) / 12f).coerceIn(0f, 1f)
                    valid[i] = true
                }
            }
            k += 10
        }
        // A light smoothing (edges of speech are fuzzy).
        val s = FloatArray(n)
        for (i in 0 until n) if (valid[i]) {
            val l = if (i > 0 && valid[i - 1]) a[i - 1] else a[i]
            val r = if (i + 1 < n && valid[i + 1]) a[i + 1] else a[i]
            s[i] = (l + a[i] + r) / 3f
        }
        return Pair(s, valid)
    }

    /**
     * Finds where the subtitles belong. [starts] and [ends] are the cues' times in ms. Null when there
     * is too little to go on; otherwise the best answer, [Result.confident] when it clearly stands out.
     */
    fun solve(speech: FloatArray, valid: BooleanArray, starts: LongArray, ends: LongArray, maxLag: Int = 1200): Result? {
        val n = speech.size
        val m = min(starts.size, ends.size)
        var heard = 0
        var sum = 0.0
        var first = -1
        var last = -1
        for (i in 0 until n) if (valid[i]) {
            heard++
            sum += speech[i]
            if (first < 0) first = i
            last = i
        }
        if (heard < MIN_HEARD_BINS || m < MIN_CUES) return null
        val mean = sum / heard
        // Running totals of the speech (minus its average); the unheard count as nothing.
        val p = DoubleArray(n + 1)
        for (i in 0 until n) p[i + 1] = p[i] + (if (valid[i]) speech[i] - mean else 0.0)
        val lags = 2 * maxLag + 1
        val nr = RATIOS.size
        val scores = DoubleArray(nr * lags)
        for (ri in 0 until nr) {
            val r = RATIOS[ri]
            // Only the cues that could land on what was heard, for some shift.
            val sb = IntArray(m)
            val eb = IntArray(m)
            var c = 0
            for (j in 0 until m) {
                val s0 = Math.round(starts[j] * r / BIN_MS).toInt()
                val e0 = Math.round(ends[j] * r / BIN_MS).toInt()
                if (e0 + maxLag < first || s0 - maxLag > last) continue
                sb[c] = s0
                eb[c] = e0
                c++
            }
            for (li in 0 until lags) {
                val l = li - maxLag
                var total = 0.0
                for (j in 0 until c) {
                    val hi = min(max(eb[j] + l, 0), n)
                    val lo = min(max(sb[j] + l, 0), n)
                    total += p[hi] - p[lo]
                }
                scores[ri * lags + li] = total
            }
        }
        var best = 0
        for (i in 1 until scores.size) if (scores[i] > scores[best]) best = i
        val s1 = scores[best]
        val r1 = RATIOS[best / lags]
        val b1 = (best % lags - maxLag) * BIN_MS / 1000.0
        val v0 = first * BIN_MS / 1000.0
        val v1 = (last + 1) * BIN_MS / 1000.0
        // The best answer that puts the subtitles somewhere else, and how the rest are spread.
        var s2 = Double.NEGATIVE_INFINITY
        var cnt = 0
        var tot = 0.0
        var tot2 = 0.0
        for (i in scores.indices) {
            val r = RATIOS[i / lags]
            val b = (i % lags - maxLag) * BIN_MS / 1000.0
            val d0 = r * (v0 - b1) / r1 + b - v0
            val d1 = r * (v1 - b1) / r1 + b - v1
            if (abs(d0) <= 1.5 && abs(d1) <= 1.5) continue
            val s = scores[i]
            if (s > s2) s2 = s
            cnt++
            tot += s
            tot2 += s * s
        }
        if (cnt == 0) return null
        val mu = tot / cnt
        val sd = sqrt(max(tot2 / cnt - mu * mu, 1e-12))
        val z = (s1 - mu) / sd
        val margin = if (s2 > 0) s1 / s2 else Double.POSITIVE_INFINITY
        return Result(Math.round(b1 * 1000.0), r1, z, if (s1 > 0) margin else 0.0, v0, v1)
    }

    /** Two minutes of sound is the least worth trying on. */
    const val MIN_HEARD_BINS = 1200
    const val MIN_CUES = 20
}
