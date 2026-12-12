package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A channel's country is read from its name and group title. */
class ChannelTagsTest {
    private fun country(name: String, group: String? = null) = ChannelTags.country(name, group)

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
}
