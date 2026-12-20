package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Auto sync: hearing a film's speech, and lining subtitles up with it. */
class SubtitleSyncTest {
    // A small repeatable source of numbers (the same sequence on every machine).
    private class Lcg(seed: Long) {
        private var s = seed
        fun u(): Double {
            s = s * 6364136223846793005L + 1442695040888963407L
            return (s ushr 11).toDouble() / (1L shl 53).toDouble()
        }
        fun g(): Double {
            var t = 0.0
            repeat(12) { t += u() }
            return t - 6.0
        }
    }

    /** Dialogue in scenes of a few lines each: (start, end) in seconds, over about 25 minutes. */
    private fun cues(seed: Long): List<Pair<Double, Double>> {
        val r = Lcg(seed)
        var t = 25.0
        val out = ArrayList<Pair<Double, Double>>()
        while (t < 1500) {
            val n = 3 + (r.u() * 8).toInt()
            repeat(n) {
                val d = 1 + 3 * r.u()
                out.add(Pair(t, t + d))
                t += d + 0.3 + 2.2 * r.u()
            }
            t += 5 + 55 * r.u()
        }
        return out
    }

    /**
     * How loud each tenth of a second of a 30 minute film was: a quiet, wandering background, loud
     * music and effects now and then, and the voices (some lines not in the subtitles' timing exactly)
     * at the times the cues say, [shift] seconds later and [rate] times as slow.
     */
    private fun loudness(seed: Long, cues: List<Pair<Double, Double>>, rate: Double, shift: Double): FloatArray {
        val r = Lcg(seed)
        val n = 18000
        val e = DoubleArray(n) { -48.0 }
        var w = 0.0
        for (i in 0 until n) {
            w = 0.98 * w + 0.4 * r.g()
            e[i] += max(-8.0, min(8.0, w))
        }
        var i = 0
        while (true) {
            i += (-300 * ln(1 - r.u())).toInt()
            if (i >= n) break
            val d = 10 + (40 * r.u()).toInt()
            val amp = 10 + 12 * r.u()
            for (j in i until min(n, i + d)) e[j] += amp
            i += d
        }
        for ((s, t) in cues) {
            if (r.u() < 0.1) continue
            val a = ((rate * s + shift + 0.15 * r.g()) * 10).toInt()
            val c = ((rate * t + shift + 0.15 * r.g()) * 10).toInt()
            if (a < 0 || c >= n) continue
            for (j in a until c) e[j] = max(e[j], -30 + 3 * r.g())
        }
        for (k in 0 until n) e[k] += 1.5 * r.g()
        return FloatArray(n) { e[it].toFloat() }
    }

    private fun solve(db: FloatArray, fromS: Int, secs: Int, subs: List<Pair<Double, Double>>): SubtitleSync.Result? {
        val heard = BooleanArray(db.size) { it >= fromS * 10 && it < (fromS + secs) * 10 }
        val (a, valid) = SubtitleSync.speechFrom(db, heard)
        val starts = LongArray(subs.size) { (subs[it].first * 1000).toLong() }
        val ends = LongArray(subs.size) { (subs[it].second * 1000).toLong() }
        return SubtitleSync.solve(a, valid, starts, ends)
    }

    @Test
    fun findsWhereTheSubtitlesAreLate() {
        val subs = cues(11)
        val r = solve(loudness(5, subs, 1.0, 7.3), 400, 600, subs)
        assertNotNull(r)
        assertEquals(7300.0, r!!.offsetMs.toDouble(), 250.0)
        assertEquals(1.0, r.rate, 1e-9)
        assertTrue("z ${r.z} margin ${r.margin}", r.confident)
    }

    @Test
    fun findsASubtitleFileAtAnotherFrameRate() {
        val subs = cues(11)
        val r = solve(loudness(6, subs, 25.0 / 23.976, -4.2), 700, 600, subs)
        assertNotNull(r)
        assertEquals(25.0 / 23.976, r!!.rate, 1e-6)
        assertEquals(-4200.0, r.offsetMs.toDouble(), 350.0)
        assertTrue("z ${r.z} margin ${r.margin}", r.confident)
    }

    @Test
    fun doesNotTrustSubtitlesThatAreForSomethingElse() {
        val film = cues(11)
        val other = cues(99)
        val r = solve(loudness(7, film, 1.0, 3.0), 400, 600, other)
        assertNotNull(r)
        assertFalse("z ${r!!.z} margin ${r.margin}", r.confident)
    }

    @Test
    fun tooLittleSoundGivesNoAnswer() {
        val subs = cues(11)
        assertNull(solve(loudness(5, subs, 1.0, 7.3), 400, 60, subs))
    }

    @Test
    fun twoAnswersAgreeWhenTheyPutSubtitlesInTheSamePlace() {
        val a = SubtitleSync.Result(7300, 1.0, 6.0, 2.0, 400.0, 1000.0)
        assertTrue(a.agreesWith(SubtitleSync.Result(7350, 1.0, 5.5, 1.8, 400.0, 1000.0)))
        assertFalse(a.agreesWith(SubtitleSync.Result(9300, 1.0, 6.0, 2.0, 400.0, 1000.0)))
        // A tenth of a percent in speed is nothing over a few minutes but 1 s over the quarter hour.
        assertTrue(a.agreesWith(SubtitleSync.Result(7300, 1.0001, 6.0, 2.0, 400.0, 1000.0)))
        assertFalse(a.agreesWith(SubtitleSync.Result(7300, 1.001, 6.0, 2.0, 400.0, 1000.0)))
    }

    @Test
    fun aClearAnswerNeedsBothHeightAndMargin() {
        assertTrue(SubtitleSync.Result(0, 1.0, 5.0, 1.4, 0.0, 600.0).confident)
        assertFalse(SubtitleSync.Result(0, 1.0, 4.9, 3.0, 0.0, 600.0).confident)
        assertFalse(SubtitleSync.Result(0, 1.0, 9.0, 1.3, 0.0, 600.0).confident)
    }

    // ---- hearing the sound

    private fun pcm(frames: Int, channels: Int, wave: (Int, Int) -> Double): ByteBuffer {
        val b = ByteBuffer.allocate(frames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) for (c in 0 until channels) b.putShort((wave(i, c) * 16000).toInt().toShort())
        b.flip()
        return b
    }

    private fun tone(i: Int) = sin(2 * PI * 1000 * i / 48000.0)

    @Test
    fun hearsTheLoudPartAtTheRightTimes() {
        val env = SpeechEnvelope()
        env.enabled = true
        env.setFormat(SpeechEnvelope.Kind.INT16, 2, 48000)
        // 2 s of a 1 kHz tone then 2 s of silence, starting 5 s into the film.
        val buf = pcm(48000 * 4, 2) { i, _ -> if (i < 96000) tone(i) else 0.0 }
        env.onBuffer(buf, 5_000_000L)
        assertEquals(0, buf.position())
        assertEquals(48000 * 4 * 4, buf.limit())
        val snap = env.snapshot()
        assertFalse(snap.heard[49])
        assertTrue(snap.heard[50])
        assertTrue(snap.heard[89])
        assertTrue("loud ${snap.db[55]}, quiet ${snap.db[75]}", snap.db[55] > snap.db[75] + 40)
        assertEquals(4.0, env.secondsHeard(), 0.2)
    }

    @Test
    fun soundStampedWithThePlayersOwnOffsetIsReadAsTheFilmsTime() {
        val env = SpeechEnvelope()
        env.enabled = true
        env.setFormat(SpeechEnvelope.Kind.INT16, 2, 48000)
        env.onBuffer(pcm(48000, 2) { i, _ -> tone(i) }, SpeechEnvelope.RENDERER_OFFSET_US + 20_000_000L)
        val snap = env.snapshot()
        assertFalse(snap.heard[199])
        assertTrue(snap.heard[200])
        assertTrue(snap.heard[209])
        assertEquals(21_000_000L, env.lastTimeUs)
    }

    @Test
    fun surroundSoundIsHeardInTheCentreChannelWhereTheDialogueIs() {
        fun heardAt(channel: Int): Float {
            val env = SpeechEnvelope()
            env.enabled = true
            env.setFormat(SpeechEnvelope.Kind.INT16, 6, 48000)
            env.onBuffer(pcm(48000, 6) { i, c -> if (c == channel) tone(i) else 0.0 }, 0L)
            return env.snapshot().db[5]
        }
        assertTrue(heardAt(2) > heardAt(0) + 40)
    }

    @Test
    fun soundPassedOnAsItIsCannotBeHeard() {
        val env = SpeechEnvelope()
        env.enabled = true
        env.setFormat(null, 6, 48000)
        assertEquals(false, env.hearable)
        env.onBuffer(ByteBuffer.allocate(4800), 0L)
        assertEquals(0.0, env.secondsHeard(), 0.0)
    }

    @Test
    fun listensToNothingUntilAFilmIsPlaying() {
        val env = SpeechEnvelope()
        env.setFormat(SpeechEnvelope.Kind.INT16, 2, 48000)
        env.onBuffer(pcm(48000, 2) { i, _ -> tone(i) }, 0L)
        assertEquals(0.0, env.secondsHeard(), 0.0)
        env.enabled = true
        env.onBuffer(pcm(48000, 2) { i, _ -> tone(i) }, 0L)
        assertEquals(1.0, env.secondsHeard(), 0.2)
        env.reset()
        assertEquals(0.0, env.secondsHeard(), 0.0)
    }
}
