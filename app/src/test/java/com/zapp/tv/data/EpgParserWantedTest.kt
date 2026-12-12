package com.zapp.tv.data

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A big guide is read quickly by not looking at programmes nobody asked for. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EpgParserWantedTest {
    private val guide = """
        <tv>
          <channel id="bbc1"><display-name>BBC One</display-name></channel>
          <programme start="20261125090000 +0000" stop="20261125100000 +0000" channel="bbc1">
            <title>Morning</title><desc>First</desc><icon src="http://img/1.png"/>
          </programme>
          <programme start="20261125100000 +0000" stop="20261125110000 +0000" channel="bbc1">
            <title>Late Morning</title><desc>Second</desc>
          </programme>
          <programme start="20261125090000 +0000" stop="20261125100000 +0000" channel="other">
            <title>Not Ours</title>
          </programme>
        </tv>
    """.trimIndent()

    private fun read(wanted: ((String, Long, Long) -> Boolean)?): List<String> {
        val titles = ArrayList<String>()
        val onProgramme: (String, Long, Long, String, String?, String?) -> Unit = { _, _, _, title, _, _ -> titles.add(title) }
        if (wanted == null) EpgParser.parse(guide.byteInputStream(), { _, _ -> }, onProgramme)
        else EpgParser.parse(guide.byteInputStream(), { _, _ -> }, onProgramme, wanted)
        return titles
    }

    @Test
    fun everythingIsReadWhenNothingIsFiltered() {
        assertEquals(listOf("Morning", "Late Morning", "Not Ours"), read(null))
    }

    @Test
    fun unwantedProgrammesAreSkippedAndTheRestStayWhole() {
        val cut = EpgParser.parseTime("20261125095000 +0000")!!
        // Only bbc1, and only what hasn't ended yet at 09:50.
        val titles = read { channel, _, stop -> channel == "bbc1" && stop > cut }
        assertEquals(listOf("Morning", "Late Morning"), titles)

        var seen: Triple<String, String?, String?>? = null
        EpgParser.parse(
            guide.byteInputStream(), { _, _ -> },
            { _, _, _, title, desc, icon -> if (title == "Morning") seen = Triple(title, desc, icon) },
            { channel, _, _ -> channel == "bbc1" },
        )
        assertEquals(Triple("Morning", "First", "http://img/1.png"), seen)
    }

    @Test
    fun skippingProgrammesDoesNotLoseTheNextOnesTitle() {
        val ten = EpgParser.parseTime("20261125100000 +0000")!!
        // The 09:00 ones are skipped (before and after the one kept); the 10:00 one keeps its title.
        assertEquals(listOf("Late Morning"), read { _, start, _ -> start >= ten })
    }
}
