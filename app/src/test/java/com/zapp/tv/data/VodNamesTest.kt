package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What providers call their films and series, and what's made of it. */
class VodNamesTest {
    private fun check(raw: String, title: String, year: Int, language: String = "", quality: Int = 0) {
        val p = VodNames.read(raw, null, 2026)!!
        assertEquals(raw, "$title|$year|$language|$quality", "${p.title}|${p.year}|${VodNames.LANGUAGES[p.language].first}|${p.quality}")
    }

    @Test
    fun namesAreCleaned() {
        check("|EN| Dune (2021) [4K]", "Dune", 2021, "en", 4)
        check("EN - Dune: Part Two (2024)", "Dune: Part Two", 2024, "en")
        check("4K-DE - Alien 1979", "Alien", 1979, "de", 4)
        check("[AR-SUBS] Joker (2019)", "Joker", 2019, "ar")
        check("4K-A+ - Severance (2022)", "Severance", 2022, "", 4)
        check("The.Matrix.1999", "The Matrix", 1999)
        check("D+ - Andor (2022-2025)", "Andor", 2022)
        check("NF - The Office (US) (2005)", "The Office (US)", 2005, "en")
        check("US| Friends (1994) [Multi-Sub]", "Friends", 1994, "en")
        check("Breaking Bad S01", "Breaking Bad", 0)
        assertTrue(VodNames.read("Sing 2 (2021) CAM")!!.cam)
        assertNull(VodNames.read("  "))
    }

    @Test
    fun realTitlesAreLeftAlone() {
        check("IT: Welcome to Derry (2025)", "IT: Welcome to Derry", 2025)
        check("IT - Chapter Two (2019)", "IT - Chapter Two", 2019)
        check("Us (2019)", "Us", 2019)
        check("1917 (2019)", "1917", 2019)
        check("1917", "1917", 0)
        check("Blade Runner 2049 (2017) 4K", "Blade Runner 2049", 2017, "", 4)
        check("2012 (2009)", "2012", 2009)
        check("Mission: Impossible (1996)", "Mission: Impossible", 1996)
        check("Max Payne (2008)", "Max Payne", 2008)
        check("Alien - Romulus (2024)", "Alien - Romulus", 2024)
    }

    @Test
    fun versionsOfOneFilmAreOne() {
        val looks = listOf("|EN| Dune (2021) [4K]", "DE - Dune (2021)", "Dune 2021 FHD", "FR| DUNE (2021) (MULTI)").map { VodNames.read(it, null, 2026)!!.look }
        assertEquals(1, looks.distinct().size)
        assertFalse(VodNames.read("Dune (1984)")!!.look == looks[0])
        assertFalse(VodNames.read("The Office (UK) (2001)")!!.look == VodNames.read("The Office (US) (2001)")!!.look)
        assertEquals(VodNames.simple("Amélie"), VodNames.simple("AMELIE"))
    }

    @Test
    fun categoriesSayWhatTheyreAbout() {
        assertEquals(VodNames.Genre.Action, VodNames.shelf("EN - ACTION").genre)
        assertEquals("en", VodNames.LANGUAGES[VodNames.shelf("EN - ACTION").language].first)
        assertEquals("tr", VodNames.LANGUAGES[VodNames.shelf("TURKISH SERIES").language].first)
        assertEquals("", VodNames.LANGUAGES[VodNames.shelf("NEW IN CINEMAS").language].first)
        assertEquals(4, VodNames.shelf("4K UHD MOVIES").quality)
        assertTrue(VodNames.shelf("FOR ADULTS").adult)
        assertTrue(VodNames.shelf("XXX VOD").adult)
        assertFalse(VodNames.shelf("XXL MOVIES").adult)
    }

    @Test
    fun namesAreTriedWithoutTheExtras() {
        assertEquals(listOf("QZX - Heat", "Heat"), VodNames.tries("QZX - Heat"))
        assertEquals(listOf("Heat"), VodNames.tries("Heat"))
        assertEquals("Blade Runner", VodNames.tries("Blade Runner (Final) - Director's Cut").last())
        assertEquals(listOf("The Office"), VodNames.tries("The Office (US)"))
        assertTrue(VodNames.near("Harry Potter and the Philosopher's Stone", "Harry Potter and the Sorcerer's Stone"))
        assertTrue(VodNames.near("Rocky II", "Rocky 2"))
        assertFalse(VodNames.near("Rocky", "Rocky II"))
        assertFalse(VodNames.near("The Batman", "Batman Forever Young"))
        assertFalse(VodNames.near("Heat", "Dead Heat Summer"))
    }

    @Test
    fun tmdbTitlesAreToldApart() {
        assertTrue(VodNames.same("Dune", 2021, "Dune", null, 2021))
        assertTrue(VodNames.same("Dune", 2020, "Dune", null, 2021))
        assertFalse(VodNames.same("Dune", 2021, "Dune", null, 1984))
        assertTrue(VodNames.same("The Office (US)", 2005, "The Office", null, 2005))
        assertFalse(VodNames.same("Dune", 0, "Dune World", null, 2021))
        assertEquals(VodNames.Genre.SciFi.bit or VodNames.Genre.Action.bit, VodNames.genreBits(listOf(878, 28)))
    }
}
