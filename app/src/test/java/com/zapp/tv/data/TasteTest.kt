package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Picks' taste model: what counts, how titles score, and the reasons it gives. */
class TasteTest {
    private val now = 1_765_000_000_000L
    private val day = 86_400_000L

    private fun prog(id: String, type: String, name: String, pos: Long, dur: Long, watched: Boolean, ago: Long, video: String = id) =
        WatchProgress(videoId = video, metaId = id, type = type, name = name, episodeLabel = null, poster = null, background = null,
            position = pos, duration = dur, watched = watched, hidden = false, updatedAt = now - ago)

    private val arrival = TitleFeatures("tt1", "movie", "Arrival", listOf(878, 18), listOf("Amy Adams"), listOf("Denis Villeneuve"), year = 2016, language = "en", vote = 7.6, votes = 18000)
    private val dune = TitleFeatures("tt2", "movie", "Dune", listOf(878, 12), listOf("Timothée Chalamet"), listOf("Denis Villeneuve"), year = 2021, language = "en", vote = 7.8, votes = 12000)
    private val sicario = TitleFeatures("tt3", "movie", "Sicario", listOf(80, 53), listOf("Emily Blunt"), listOf("Denis Villeneuve"), year = 2015, language = "en", vote = 7.4, votes = 9000)
    private val scream = TitleFeatures("tt4", "movie", "Scream", listOf(27, 9648), listOf("Neve Campbell"), listOf("Wes Craven"), year = 1996, language = "en", vote = 7.0, votes = 7000)

    @Test
    fun signals() {
        val s = Taste.signals(
            listOf(RatedTitle("tt1", "movie", "Arrival", null, Rating.Love, now)),
            listOf(
                prog("tt2", "movie", "Dune", 9_000_000, 9_500_000, true, day),
                prog("tt4", "movie", "Scream", 15 * 60_000L, 110 * 60_000L, false, 10 * day),
                prog("tt9", "series", "Show", 0, 1, true, day, "tt9:1:1"),
            ) + (2..6).map { prog("tt9", "series", "Show", 1, 1, true, day, "tt9:1:$it") },
            now,
        ).associateBy { it.id }
        assertEquals("love", s["tt1"]!!.kind)
        assertEquals("finished", s["tt2"]!!.kind)
        assertEquals("stopped", s["tt4"]!!.kind)
        assertTrue(s["tt4"]!!.weight < 0)
        assertEquals("binged", s["tt9"]!!.kind)
    }

    @Test
    fun scoresAndReasons() {
        val signals = listOf(
            TasteSignal("tt1", "movie", "Arrival", 3.0, "love", now),
            TasteSignal("tt2", "movie", "Dune", 1.2, "finished", now),
            TasteSignal("tt4", "movie", "Scream", -1.0, "stopped", now),
        )
        val m = Taste.build(signals, listOf(arrival, dune, scream).associateBy { it.id })
        // A Villeneuve thriller fits better than a horror film.
        assertTrue(Taste.score(m, sicario) > Taste.score(m, scream.copy(id = "tt5", name = "Scream 2")))
        assertEquals("Because you love Denis Villeneuve's films", Taste.reason(m, sicario))
        assertEquals("You love sci-fi and drama, especially Denis Villeneuve.", Taste.summary(m))
        assertTrue(Taste.percent(m, sicario) > 60)
    }

    @Test
    fun clusters() {
        val f = (1..4).associate { i ->
            "s$i" to TitleFeatures("s$i", "movie", "SciFi $i", listOf(878, 53))
        } + (1..3).associate { i -> "c$i" to TitleFeatures("c$i", "movie", "Comedy $i", listOf(35, 10749)) }
        val signals = f.keys.map { TasteSignal(it, "movie", f[it]!!.name, 1.5, "finished", now) }
        val c = Taste.clusters(Taste.build(signals, f), f)
        assertEquals(listOf("sci-fi thrillers", "romcoms"), c.map { it.name })
    }

    @Test
    fun moods() {
        val feelgood = Taste.moods.first { it.id == "feelgood" }
        assertTrue(Taste.fitsMood(feelgood, listOf(35, 10749)))
        assertTrue(!Taste.fitsMood(feelgood, listOf(35, 27)))
        // Series genres count as their film ones.
        assertTrue(Taste.fitsMood(Taste.moods.first { it.id == "mind" }, listOf(10765)))
    }
}
