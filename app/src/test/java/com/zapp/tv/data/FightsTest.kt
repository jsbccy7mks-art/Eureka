package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FightsTest {

    @Test
    fun fightersComeFromTheTitle() {
        assertEquals("Oliveira" to "Lopes", Sports.fighters("UFC 335 Oliveira vs Lopes"))
        assertEquals("Dvalishvili" to "O'Malley", Sports.fighters("UFC 316 Dvalishvili vs O'Malley 2"))
        assertEquals("Keyshawn Davis" to "Nahir Albright", Sports.fighters("Keyshawn Davis vs Nahir Albright II"))
        assertEquals("Billam-Smith" to "Rozicki", Sports.fighters("Zuffa Boxing 7 Billam-Smith vs Rozicki"))
        assertEquals("Han" to "Holm", Sports.fighters("MVPW 03 Han vs Holm 2"))
        assertEquals("Ankalaev" to "Walker", Sports.fighters("UFC Fight Night: Ankalaev vs. Walker"))
        assertEquals("Evans" to "Salmon", Sports.fighters("UFC Fight Night Evans vs Salmon"))
        assertEquals("Moreno" to "Erceg", Sports.fighters("UFC on ESPN 64 Moreno vs Erceg"))
        assertEquals("Dalton Smith" to "Alberto Puello", Sports.fighters("Dalton Smith vs Alberto Puello"))
        assertNull(Sports.fighters("UFC Fight Night 257"))
        assertNull(Sports.fighters("U Next Boxing 5"))
    }

    @Test
    fun eventNameIsWhatComesBeforeTheFighters() {
        assertEquals("UFC 335", Sports.fightEventName("UFC 335 Oliveira vs Lopes"))
        assertEquals("Zuffa Boxing 7", Sports.fightEventName("Zuffa Boxing 7 Billam-Smith vs Rozicki"))
        assertEquals("UFC Fight Night", Sports.fightEventName("UFC Fight Night: Ankalaev vs. Walker"))
        assertEquals("UFC Fight Night 257", Sports.fightEventName("UFC Fight Night 257"))
        assertNull(Sports.fightEventName("Dalton Smith vs Alberto Puello"))
    }

    @Test
    fun surnameIsWhatTheGuideUses() {
        assertEquals("Smith", Sports.surname("Dalton Smith"))
        assertEquals("Malley", Sports.surname("O'Malley"))
        assertEquals("Malley", Sports.surname("Sean O’Malley"))
        assertEquals("Mosley", Sports.surname("Shane Mosley Jr."))
        assertEquals("Billam-Smith", Sports.surname("Chris Billam-Smith"))
        assertEquals("Han", Sports.surname("Han"))
        assertNull(Sports.surname("Li"))
    }

    private fun fight(start: Long, status: String? = null, result: String? = null) = SportEvent(
        id = "fight:1", title = "UFC 335 Oliveira vs Lopes", sport = "Fighting", league = "UFC",
        home = "Oliveira", away = "Lopes", homeBadge = null, awayBadge = null, start = start,
        homeScore = null, awayScore = null, status = status, thumb = null, result = result,
    )

    @Test
    fun aFightNightIsOnUntilItHasAResult() {
        val now = System.currentTimeMillis()
        val hour = 3_600_000L
        assertFalse(fight(now + 2 * hour).liveAt(now))
        assertTrue(fight(now - 1 * hour).liveAt(now))
        // The main card often starts hours after the prelims.
        assertTrue(fight(now - 5 * hour).liveAt(now))
        assertFalse(fight(now - 5 * hour).finished)

        val done = fight(now - 3 * hour, status = "FT", result = "Oliveira won by submission in round two.")
        assertTrue(done.finished)
        assertFalse(done.liveAt(now))
        assertTrue(fight(now - 2 * hour, result = "Lopes won on points.").finished)
        assertTrue(fight(now - 9 * hour).finished)
        assertFalse(fight(now - 9 * hour).liveAt(now))
    }

    @Test
    fun cancelledFightsAreOff() {
        val now = System.currentTimeMillis()
        val off = fight(now + 3_600_000L, status = "Cancelled")
        assertTrue(off.off)
        assertFalse(off.liveAt(now + 3_600_000L))
    }
}
