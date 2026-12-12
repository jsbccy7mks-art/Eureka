package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Channels are sorted by country, subject and picture from their names and group titles. */
class ChannelTagsTest {
    private fun country(name: String, group: String? = null) = ChannelTags.of(name, group).country
    private fun genre(name: String, group: String? = null) = ChannelTags.of(name, group).genre
    private fun quality(name: String, group: String? = null) = ChannelTags.of(name, group).quality

    @Test
    fun wordsKeepLettersAndDigitsApart() {
        assertEquals("itv 1 hd", ChannelTags.words("ITV1 HD"))
        assertEquals("uk bbc one", ChannelTags.words("|UK| BBC One"))
        assertEquals("children s", ChannelTags.words("Children's"))
    }

    @Test
    fun countryFromAMarkInFront() {
        assertEquals("UK", country("UK| BBC One HD"))
        assertEquals("UK", country("[UK] Sky Sports Main Event"))
        assertEquals("UK", country("UK: ITV1"))
        assertEquals("UK", country("UK - Channel 4"))
        assertEquals("UK", country("|UK| Dave"))
        assertEquals("UK", country("┃UK┃ Gold"))
        assertEquals("UK", country("GB: Film4"))
        assertEquals("US", country("US| CNN"))
        assertEquals("US", country("USA: ESPN"))
        assertEquals("DE", country("DE| Das Erste"))
        assertEquals("IT", country("IT| Rai 1"))
        assertEquals("IN", country("IN| Star Plus"))
    }

    @Test
    fun aNameThatOnlyStartsLikeACodeIsLeftAlone() {
        // "AT-X" and "TV-Pass" aren't marks, and "Sky" isn't a country.
        assertNull(country("AT-X"))
        assertNull(country("24/7 Simpsons"))
        assertNull(country("PPV: UFC 310"))
        assertNull(country("Sky Mix"))
        assertNull(country("Mystery Channel"))
    }

    @Test
    fun countryAtTheEndOrInTheName() {
        assertEquals("UK", country("Sky Cinema Premiere UK"))
        assertEquals("DE", country("DAZN 1 DE"))
        assertEquals("UK", country("UK Gold"))
        assertEquals("DE", country("Sky Sport Deutschland"))
        assertEquals("AU", country("Sky News Australia"))
        assertEquals("IT", country("Sky Sport Italia"))
        assertEquals("UK", country("BBC Scotland"))
        assertEquals("IE", country("TV3 Ireland"))
        // Northern Ireland is the UK, not Ireland.
        assertEquals("UK", country("UTV Northern Ireland"))
    }

    @Test
    fun wordsThatAreAlsoCodesAreNotTakenForCountries() {
        assertNull(country("It Is What It Is"))
        assertNull(country("Be Wild"))
        assertNull(country("Al Jazeera English"))
        assertNull(country("Ch 5 Plus"))
        assertNull(country("No Limits"))
    }

    @Test
    fun countryFromTheGroup() {
        assertEquals("UK", country("BBC One", "UK | Entertainment"))
        assertEquals("UK", country("Some Channel", "United Kingdom"))
        assertEquals("UK", country("Some Channel", "SPORT UK"))
        assertEquals("US", country("Some Channel", "[US] News"))
        assertEquals("FR", country("Some Channel", "France Cinéma"))
        assertNull(country("Some Channel", "Entertainment"))
    }

    @Test
    fun theNameBeatsTheGroup() {
        assertEquals("DE", country("DE| Sky Sport", "UK | Sports"))
    }

    @Test
    fun wellKnownUkChannelsWithoutAMark() {
        assertEquals("UK", country("BBC One HD"))
        assertEquals("UK", country("Sky Sports Premier League"))
        assertEquals("UK", country("ITV2"))
        assertEquals("UK", country("Channel 4 HD"))
        assertEquals("UK", country("E4"))
    }

    @Test
    fun genreFromTheName() {
        assertEquals("sport", genre("Sky Sports Main Event"))
        assertEquals("sport", genre("Sky Sports News"))
        assertEquals("sport", genre("Eurosport 1"))
        assertEquals("sport", genre("TNT Sports 2"))
        assertEquals("sport", genre("UFC 310 PPV"))
        assertEquals("news", genre("BBC News"))
        assertEquals("news", genre("CNN International"))
        assertEquals("news", genre("France 24"))
        assertEquals("movies", genre("Sky Cinema Action"))
        assertEquals("movies", genre("Film4"))
        assertEquals("kids", genre("CBeebies"))
        assertEquals("kids", genre("Cartoon Network"))
        assertEquals("kids", genre("Disney Junior"))
        assertEquals("docs", genre("National Geographic"))
        assertEquals("docs", genre("Discovery Channel"))
        assertEquals("docs", genre("History 2"))
        assertEquals("music", genre("MTV Hits"))
        assertEquals("music", genre("Kerrang!"))
        assertEquals("music", genre("VH1"))
    }

    @Test
    fun genreIsNotReadFromInsideOtherWords() {
        assertNull(genre("Transport Today"))
        assertNull(genre("Quiz Night"))
        assertNull(genre("Dave"))
        assertNull(genre("ITV1"))
    }

    @Test
    fun genreFromTheGroupOnlyWhenItNamesOneThing() {
        assertEquals("sport", genre("Main Event", "UK | Sports"))
        assertEquals("kids", genre("Pop", "Kids"))
        assertNull(genre("Dave", "Movies & Sport"))
        assertNull(genre("Dave", "Entertainment"))
        // The name still wins over a group that says something else.
        assertEquals("news", genre("Sky News", "UK | Sports"))
    }

    @Test
    fun qualityFromTheName() {
        assertEquals(ChannelTags.Q_4K, quality("UK| BBC One 4K"))
        assertEquals(ChannelTags.Q_4K, quality("Sky Sports UHD"))
        assertEquals(ChannelTags.Q_FHD, quality("ITV1 FHD"))
        assertEquals(ChannelTags.Q_FHD, quality("ITV1 1080p"))
        assertEquals(ChannelTags.Q_HD, quality("BBC One HD"))
        assertEquals(ChannelTags.Q_HD, quality("BBC One ᴴᴰ"))
        assertEquals(ChannelTags.Q_FHD, quality("BBC One ᶠᴴᴰ"))
        assertEquals(ChannelTags.Q_4K, quality("BBC One ᵁᴴᴰ"))
        assertEquals(ChannelTags.Q_SD, quality("BBC One SD"))
        assertEquals(ChannelTags.Q_UNKNOWN, quality("BBC One"))
        // Not inside other words.
        assertEquals(ChannelTags.Q_UNKNOWN, quality("Shdow TV"))
    }

    @Test
    fun qualityFromTheGroupWhenTheNameIsSilent() {
        assertEquals(ChannelTags.Q_4K, quality("BBC One", "UK | 4K"))
        assertEquals(ChannelTags.Q_HD, quality("BBC One", "UK | HD Channels"))
        assertEquals(ChannelTags.Q_SD, quality("BBC One SD", "UK | HD Channels"))
    }

    @Test
    fun smartCategoriesCount() {
        val counts = listOf(
            TagCount("sport", ChannelTags.Q_HD, 10),
            TagCount("sport", ChannelTags.Q_UNKNOWN, 5),
            TagCount("news", ChannelTags.Q_4K, 2),
            TagCount(null, ChannelTags.Q_FHD, 7),
        )
        val sport = Smart.of(-100)!!
        val hd = Smart.of(-111)!!
        val k4 = Smart.of(-110)!!
        assertEquals(15, Smart.count(sport, counts))
        assertEquals(19, Smart.count(hd, counts))
        assertEquals(2, Smart.count(k4, counts))
        assertNull(Smart.of(-2))
        assertNull(Smart.of(null))
        assertNull(Smart.of(5))
    }
}
