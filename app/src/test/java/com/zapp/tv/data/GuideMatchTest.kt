package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Matching a playlist's channel names to a real UK guide's own short ones. */
class GuideMatchTest {
    private val uk = GuideMatch.Index("UK").apply {
        listOf(
            "SkySpMainEvHD.uk", "SkySp.PL.HD.uk", "SkySp.F1.HD.uk", "SkySp.Fball.HD.uk", "SkySp+HD.uk", "TNT.Sports.1.HD.uk", "TNT.Sports.10.HD.uk",
            "BBC.One.NI.HD.uk", "BBC.One.Lon.HD.uk", "BBC.One.ScotHD.uk", "ITV1.HD.uk", "ITV1+1.uk", "ITV2.HD.uk", "Channel.5.HD.uk", "5.USA.uk",
            "U.and.Dave.HD.uk", "Nat.Geo.HD.uk", "Crime+Inv.HD.uk", "ComedyCentHD.uk", "Sky.Action.HD.uk", "Sky.Sci-Fi.HD.uk", "POP.uk",
        ).forEach { add(it, emptyList()) }
    }

    private fun check(name: String, id: String?, shift: Int = 0, own: String? = null, sure: Boolean = true) =
        assertEquals(name, id?.let { GuideMatch.Found(it, shift) }, uk.find(name, own, sure))

    @Test
    fun findsTheRightChannel() {
        check("UK| SKY SPORTS MAIN EVENT FHD", "SkySpMainEvHD.uk")
        check("UK - Sky Sports Premier League 4K", "SkySp.PL.HD.uk")
        check("VIP| UK| Sky Sports F1 HEVC", "SkySp.F1.HD.uk")
        check("UK: SKY SPORTS+", "SkySp+HD.uk")
        check("UK| BT SPORT 1 HD", "TNT.Sports.1.HD.uk")
        check("UK BBC ONE HD", "BBC.One.Lon.HD.uk")
        check("UK| BBC 1 SCOTLAND", "BBC.One.ScotHD.uk")
        check("UK| ITV 1 GRANADA", "ITV1.HD.uk")
        check("UK| 5 HD", "Channel.5.HD.uk")
        check("UK| DAVE HD", "U.and.Dave.HD.uk")
        check("UK| CRIME & INVESTIGATION", "Crime+Inv.HD.uk")
        check("UK| SKY CINEMA ACTION", "Sky.Action.HD.uk")
        check("UK| SYFY", "Sky.Sci-Fi.HD.uk")
    }

    @Test
    fun plusOneIsAnHourLater() {
        check("UK| ITV1 +1", "ITV1+1.uk")
        check("UK| ITV2+1", "ITV2.HD.uk", shift = 60)
    }

    @Test
    fun ratherNothingThanTheWrongOne() {
        check("UK| TNT SPORTS 2", null)
        check("UK| SKY MAX", null)
        check("POP", null, sure = false)
        check("UK| Anything", "POP.uk", own = "pop.uk")
    }

    /** One guide for the whole world: the right country's channel, or none. */
    @Test
    fun everyCountryInOneGuide() {
        val world = GuideMatch.Index(null).apply {
            add("DiscoveryTurbo.ar", listOf("Discovery Turbo"))
            add("DiscoveryTurbo(DITURBO).uk", listOf("Discovery Turbo", "UK: DISCOVERY TURBO HD"))
            add("History.mx", listOf("History"))
            add("p3.c1", listOf("UK: SKY SPORTS RACING HD"))
            add("SkySportF1.it", listOf("IT - Sky Sport F1"))
        }
        fun find(name: String, from: String?) = world.find(name, null, sure = true, from = from)?.id
        assertEquals("DiscoveryTurbo(DITURBO).uk", find("UK: DISCOVERY TURBO FHD", "UK"))
        assertEquals("p3.c1", find("UK: SKY SPORTS RACING HD", "UK"))
        assertEquals("p3.c1", find("UK| SKY SPORTS RACING 4K", "UK"))
        assertNull(find("UK: HISTORY HD", "UK"))
        assertNull(find("UK: SKY SPORTS F1 HD", "UK"))
    }

    @Test
    fun emptyTitles() {
        assertTrue(GuideMatch.saysNothing("No Information", "BBC One"))
        assertTrue(GuideMatch.saysNothing("Sky Sports F1", "UK| SKY SPORTS F1 HD"))
        assertFalse(GuideMatch.saysNothing("Match of the Day", "BBC One"))
        assertNull(GuideMatch.idCountryOf("bbc1"))
        assertEquals("US", GuideMatch.idCountryOf("ESPN.HD.us2"))
    }
}
