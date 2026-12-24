package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class WhereOnTest {
    private fun at(iso: String) = java.time.Instant.parse(iso).toEpochMilli()

    @Test
    fun usualHomeOfACompetition() {
        val sunday = at("2026-12-27T16:30:00Z")
        assertEquals("Usually on Sky Sports or TNT Sports", UkServices.usual("Premier League", sunday)?.text)
        assertEquals("Usually on Premier Sports or Disney+", UkServices.usual("Primera Division", sunday)?.text)
        assertEquals("Usually on TNT Sports", UkServices.usual("UFC", sunday)?.text)
        assertNull(UkServices.usual("Boxing", sunday))
        assertNull(UkServices.usual("Egyptian Premier League", sunday))
        assertNull(UkServices.usual(null, sunday))
    }

    @Test
    fun saturdayAtThreeIsNotOnTv() {
        assertEquals("Saturday 3 pm: not usually live on UK TV", UkServices.usual("Premier League", at("2026-12-26T15:00:00Z"))?.text)
        // Summer time: 14:00 UTC is 3 pm in London.
        assertTrue(UkServices.usual("Championship", at("2027-04-10T14:00:00Z"))!!.names.isEmpty())
        assertEquals("Usually on Sky Sports or TNT Sports", UkServices.usual("Premier League", at("2026-12-26T17:30:00Z"))?.text)
        assertEquals("Usually on Sky Sports or BBC", UkServices.usual("Bundesliga", at("2027-01-16T15:00:00Z"))?.text)
    }

    @Test
    fun nothingIsSaidOnceADealHasEnded() {
        assertTrue(UkServices.usual("UEFA Champions League", at("2027-05-29T19:00:00Z")) != null)
        assertNull(UkServices.usual("UEFA Champions League", at("2027-09-15T19:00:00Z")))
    }

    @Test
    fun listingKeepsUkChannelsOnce() {
        val w = UkServices.listed(
            listOf(
                TvListing("A vs B", "DAZN PPV HD", "United Kingdom", null),
                TvListing("A vs B", "DAZN PPV", "United Kingdom", null),
                TvListing("A vs B", "ESPN", "United States", null),
                TvListing("A vs B", "Prime Video", "United Kingdom", null),
            ),
        )!!
        assertEquals("On DAZN PPV, Prime Video", w.text)
        assertEquals(setOf(UkServices.DAZN, UkServices.PRIME), w.services)
        assertEquals("On Prime Video, DAZN PPV", w.yoursFirst(setOf(UkServices.PRIME)).text)
        assertTrue(w.onYours(setOf(UkServices.PRIME)))
        assertFalse(w.onYours(setOf(UkServices.SKY)))
        assertNull(UkServices.listed(listOf(TvListing("A vs B", "ESPN", "United States", null))))
    }

    @Test
    fun aMaybeOnlyCountsWhenYouHaveThemAll() {
        val w = UkServices.usual("Premier League", at("2026-12-27T16:30:00Z"))!!
        assertFalse(w.onYours(setOf(UkServices.SKY)))
        assertTrue(w.onYours(setOf(UkServices.SKY, UkServices.TNT)))
        assertFalse(UkServices.usual("Premier League", at("2026-12-26T15:00:00Z"))!!.onYours(setOf(UkServices.SKY, UkServices.TNT)))
    }

    @Test
    fun channelsBelongToServices() {
        assertEquals(UkServices.SKY, UkServices.of("Sky Sports Main Event HD"))
        assertEquals(UkServices.TNT, UkServices.of("TNT Sports 1"))
        assertEquals(UkServices.BBC, UkServices.of("BBC One"))
        assertEquals(UkServices.ITV, UkServices.of("ITV1"))
        assertEquals(UkServices.LIGUE1, UkServices.of("Ligue 1+"))
        assertNull(UkServices.of("Celtic TV"))
        // Every service you can tick is recognised by its own name.
        UkServices.ALL.forEach { (n, _) -> assertEquals(n, UkServices.of(n)) }
    }

    @Test
    fun aDaysListingFindsTheRightMatch() {
        val t = at("2026-12-26T20:00:00Z")
        val rows = listOf(
            TvListing("Newcastle United vs Manchester City", "Sky Sports Main Event", "United Kingdom", t),
            TvListing("Leeds United vs Manchester United", "TNT Sports 1", "United Kingdom", t),
            TvListing("Atlético Madrid vs Real Madrid", "Premier Sports 1", "United Kingdom", t),
        )
        fun on(h: String, a: String, s: Long = t) = UkServices.forMatch(rows, h, a, s).map { it.channel }
        assertEquals(listOf("Sky Sports Main Event"), on("Newcastle", "Man City"))
        assertEquals(listOf("TNT Sports 1"), on("Leeds United", "Man United"))
        assertEquals(listOf("Premier Sports 1"), on("Atleti", "Real Madrid"))
        assertEquals(emptyList<String>(), on("Newcastle", "Man United"))
        assertEquals(emptyList<String>(), on("Man City", "Newcastle"))
        assertEquals(emptyList<String>(), on("Newcastle", "Man City", t + 24 * 3_600_000L))
        assertEquals(emptyList<String>(), on("Newcastle", "TBC"))
    }
}
