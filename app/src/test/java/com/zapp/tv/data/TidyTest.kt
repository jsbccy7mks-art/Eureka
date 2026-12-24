package com.zapp.tv.data

import androidx.paging.PagingSource
import androidx.room.Room
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The Tidy list, on names as a real provider writes them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TidyTest {
    private fun read(name: String, group: String? = null) = Tidy.read(name, group, ChannelTags.country(name, group))

    @Test
    fun versionsAreOneChannel() {
        val looks = listOf("UK: SKY SPORTS F1 HEVC 4K", "VIP: SKY SPORTS F1 ᴿᴬᵂ", "NOW: SKY SPORTS F1 ᴴᴰ", "UK: SKY SPORT F1 SD", "UK: SKY SPORTS F1 ◉").map { read(it)!! }
        assertEquals(1, looks.map { it.look }.toSet().size)
        assertEquals("Sky Sports F1", looks[0].name)
        assertEquals(Tidy.Genre.Sport, looks[0].genre)
        assertTrue(looks[0].quality > looks[1].quality && looks[1].quality > looks[2].quality && looks[2].quality > looks[3].quality)
        assertEquals("ITV1", read("UK: ITV GRANADA HD")!!.name)
        assertEquals("North West", read("UK: ITV GRANADA HD")!!.region)
        assertEquals("ITV2 +1", read("UK: ITV 2 +1 ◉")!!.name)
        assertEquals("U&Dave", read("UK: DAVE HD")!!.name)
        // Two towns' stations stay two.
        assertFalse(read("US: FOX 2 HD [SAN FRANCISCO]")!!.look == read("US: FOX 2 HD [DETROIT]")!!.look)
    }

    @Test
    fun leavesOutWhatIsntAChannel() {
        assertNull(read("#### CHRISTMAS ᴿᴬᵂ ####"))
        assertNull(read("ENDED | A vs B"))
        assertEquals(Tidy.Genre.Always, read("UK: 24/7 FRIENDS")!!.genre)
        assertEquals(Tidy.Genre.Events, read("UK: PL REPLAY 3")!!.genre)
        assertEquals(Tidy.Genre.Kids, read("DE: SOMETHING", "DE| KINDER")!!.genre)
    }

    @Test
    fun eventsAndAdultHaveTheirOwnSections() {
        val on = read("US (ESPN+ 367) | SEC Network +: E Texas A&M vs. #2 Texas (E Texas A&M vs. #2 Texas) (2026-12-29 20:00:15)")!!
        val idle = read("- NO EVENT STREAMING - | 8K EXCLUSIVE | US: ESPN+ PPV 622")!!
        assertEquals(Tidy.Genre.Ppv, on.genre)
        assertTrue(on.name, on.name.startsWith("SEC Network") && on.name.endsWith("ESPN+ 367"))
        assertEquals("ESPN+ PPV 622 (no event)", idle.name)
        assertEquals("US", ChannelTags.country("- NO EVENT STREAMING - | 8K EXCLUSIVE | US: ESPN+ PPV 622", null))
        assertEquals("UK", ChannelTags.country("NO EVENT STREAMING NOW - | 8K EXCLUSIVE | GB: DAZN PPV 7", null))
        assertTrue(on.place < idle.place)
        assertEquals("DAZN PPV 12", read("UK: DAZN PPV 12 ᴿᴬᵂ")!!.name)
        assertFalse(read("UK: DAZN PPV 12")!!.look == read("UK: DAZN PPV 13")!!.look)
        assertEquals(Tidy.Genre.Adult, read("ADULT: SOMETHING ᴿᴬᵂ")!!.genre)
        for (g in listOf("ᴬᴰᵁᴸᵀ", "FOR ADULTS (18+)", "+18 | VIP", "XXX", "FR| ADULTE")) assertEquals(g, Tidy.Genre.Adult, read("SOME CHANNEL HD", g)!!.genre)
        assertFalse(read("SOME CHANNEL HD", "UK| KIDS")!!.genre == Tidy.Genre.Adult)
        assertFalse(read("US: ADULT SWIM HD")!!.genre == Tidy.Genre.Adult)
    }

    @Test
    fun idsGoThereAndBack() {
        for (c in listOf("", "UK", "ZA")) for (g in listOf(null) + Tidy.Genre.entries) {
            val id = Tidy.id(c, g)
            assertEquals(c, Tidy.countryOf(id))
            assertEquals(g, Tidy.genreOf(id))
            assertFalse(Tidy.isHeading(id))
        }
        assertTrue(Tidy.isHeading(Tidy.headingId("UK")))
        assertFalse(Tidy.isId(FAVORITES))
        assertFalse(Tidy.isId(null))
    }

    @Test
    fun theListItself() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), AppDatabase::class.java).allowMainThreadQueries().build()
        val tidy = TidyList(db)
        val p = db.playlistDao().insert(Playlist(name = "A", type = "m3u", url = "http://a"))
        val names = listOf(
            "#### UK ####", "UK: SKY SPORTS F1 HD", "UK: BBC ONE WALES 4K ◉", "UK: BBC ONE LONDON ᴿᴬᵂ", "UK: SKY SPORTS F1 HEVC 4K", "UK: ITV 1 HD",
            "UK: BBC ONE HD", "US: ESPN HD", "SOMETHING ELSE", "UK: SKY NEWS",
        )
        db.channelDao().insertAll(
            names.mapIndexed { i, n -> Channel(playlistId = p, categoryId = null, number = i + 1, name = n, logo = null, streamUrl = "s$i", epgId = null, tagCountry = ChannelTags.country(n, null), tagVersion = ChannelTags.VERSION) },
        )
        val uk = Scope(p, null, "UK", tidy = true)
        suspend fun list(scope: Scope): List<Channel> {
            val page = tidy.paged(scope, ChannelSort.NUMBER, false).load(PagingSource.LoadParams.Refresh(null, 50, false))
            return (page as PagingSource.LoadResult.Page).data.map { it.channel }
        }
        tidy.build()
        assertEquals(listOf("BBC One", "ITV1", "Sky Sports F1", "Sky News"), list(uk).map { it.name })
        assertEquals(listOf(1, 2, 3, 4), list(uk).map { it.number })
        assertEquals("s3", list(uk)[0].streamUrl) // London's, not Wales in 4K
        assertEquals("s4", list(uk)[2].streamUrl) // the 4K one
        assertEquals(listOf("Sky Sports F1"), list(uk.copy(genre = Tidy.Genre.Sport)).map { it.name })
        assertEquals(1, list(Scope(p, null, "", tidy = true)).size)
        assertEquals(4, tidy.counts(p).first().filter { it.country == "UK" }.sumOf { it.total })

        // Up and down go through channels, whichever version is on.
        val hd = db.channelDao().get(list(uk)[2].id - 3)!!
        assertEquals("s1", hd.streamUrl)
        assertEquals("Sky News", tidy.neighbor(uk, hd, 1, ChannelSort.NUMBER)!!.name)
        assertEquals(2, tidy.indexOf(uk, "s1", ChannelSort.NUMBER))

        // One that won't play gives way to the next; when they've all failed there's nothing more to try.
        assertEquals("s1", tidy.nextAfterFailure(list(uk)[2], false)!!.streamUrl)
        assertEquals("s1", list(uk)[2].streamUrl)
        assertNull(tidy.nextAfterFailure(hd, false))

        // The one you pick stays, also when the list is made again.
        val wales = tidy.versions(list(uk)[0], false).first { it.channel.streamUrl == "s2" }
        tidy.pick(wales.channel)
        tidy.build()
        assertEquals("s2", list(uk)[0].streamUrl)
        assertEquals("BBC One", list(uk)[0].name)

        // Hidden with all its versions, and back.
        val bbc = list(uk)[0]
        tidy.setHidden(bbc, true)
        assertEquals("ITV1", list(uk)[0].name)
        tidy.build()
        assertEquals("ITV1", list(uk)[0].name)
        tidy.setHidden(db.channelDao().get(bbc.id)!!, false)
        tidy.build()
        assertEquals(3, tidy.versions(list(uk)[0], false).size)

        // A "4K" that turns out to be ordinary loses to a real one.
        assertTrue(tidy.sawPicture(bbc, 576))
        assertFalse(tidy.sawPicture(bbc, 576))
        db.close()
    }
}
