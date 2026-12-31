package com.zapp.tv.data

import androidx.room.Room
import com.zapp.tv.ZappApp
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.Calendar

/** What's found to watch again, on programmes written the way real guides write them. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HighlightsTest {
    private val hour = 3_600_000L
    private val now = Calendar.getInstance().apply { clear(); set(2026, Calendar.DECEMBER, 31, 18, 0) }.timeInMillis

    private fun match(id: String, home: String, away: String, hoursAgo: Double, league: String = "Premier League", sport: String = "Soccer") = SportEvent(
        id, "$home v $away", sport, league, home, away, null, null, now - (hoursAgo * hour).toLong(), "2", "1", "FINISHED", null,
    )

    private var n = 0L

    private fun show(title: String, about: String? = null, hoursAgo: Double = 5.0, minutes: Int = 30, channel: String = "Sky Sports", country: String? = "UK", spot: Int = 0): PastShow {
        val start = now - (hoursAgo * hour).toLong()
        n++
        return PastShow(n, 1, "e$n", title, about, start, start + minutes * 60_000L, null, n, channel, country, spot)
    }

    private val united = match("1", "Man United", "Coventry City", 30.0)
    private val arsenal = match("2", "Arsenal", "Chelsea", 28.0)
    private val madrid = match("3", "Atleti", "Barça", 50.0, "Primera Division")
    private val events = listOf(united, arsenal, madrid)

    private fun pick(vararg shows: PastShow, teams: List<String> = emptyList(), leagues: List<String> = listOf("PL", "PD"), fights: List<String> = listOf("ufc"), events: List<SportEvent> = this.events) =
        Highlights.pick(shows.toList(), events, teams, leagues, fights, now)

    @Test
    fun findsWhichMatchTheyAreOf() {
        fun of(title: String, about: String? = null) = pick(show(title, about)).singleOrNull()?.event?.id
        assertEquals("1", of("Premier League Highlights — Manchester United v Coventry City", "Highlights of Manchester United's fixture. · (Episode, Classic Sport Event, Soccer)"))
        assertEquals("1", of("Premier League Highlights", "Manchester United v Coventry City\nHighlights of the fixture during match week 14."))
        assertEquals("2", of("Premier League", "PL: Arsenal v Chelsea Hls"))
        assertEquals("3", of("LaLiga Highlights — Atlético Madrid v FC Barcelona"))
        // The same clubs' other sides, other seasons, and what's still to come.
        assertNull(of("Premier League 2 — Highlights: Man United U21 v Coventry City U21"))
        assertTrue(pick(show("Under 18 Premier League — Highlights: Manchester United U18 v Coventry City U18")).isEmpty())
        assertTrue(pick(show("Women's Super League Highlights", "Arsenal Women v Chelsea Women")).isEmpty())
        assertTrue(pick(show("Premier League Highlights 2013/14", "Arsenal v Chelsea")).isEmpty())
        assertTrue(pick(show("Premier League Highlights", "1997/98: Arsenal v Chelsea")).isEmpty())
        assertTrue(pick(show("Premier League Highlights Preview", "Arsenal v Chelsea")).isEmpty())
        assertTrue(pick(show("Prem Classics", "Highlights of Arsenal v Chelsea")).isEmpty())
        // One from before the match can't be of it.
        assertNull(pick(show("Premier League Highlights — Arsenal v Chelsea", hoursAgo = 60.0)).single().event)
    }

    @Test
    fun onlyWhatYouFollow() {
        val shows = arrayOf(
            show("Match of the Day", "Gary and guests with the day's games.", 20.0, 90, "BBC One"),
            show("LaLiga Highlights — Matchday 17", "All the highlights. · (Sports, Classic Sport Event)", 18.0),
            show("Bundesliga Highlights", null, 16.0),
            show("UFC Fight Night Highlights", null, 14.0),
            show("Boxing Highlights", null, 13.0),
            show("PDC World Darts Championship — Day 8: Highlights", "2026-27 World Darts Championship", 12.0),
            show("Premier League Darts Highlights", null, 11.0),
            show("Carabao Cup Highlights", "Leeds United v Hull City", 10.0),
            show("Premier League Netbusters", "Relive the best goals from matchday 16, including Man City v Hull, Arsenal v Chelsea", 9.0, 60),
            show("Best of the Bloomberg Highlights", null, 8.0),
            show("Premier League Highlights", null, 7.0, country = "SA"),
        )
        fun titles(list: List<SportReplay>) = list.map { it.title }
        assertEquals(listOf("Premier League Netbusters", "UFC Fight Night Highlights", "LaLiga Highlights — Matchday 17", "Match of the Day"), titles(pick(*shows)))
        // (All of a round's, so not one match's.)
        assertTrue(pick(*shows).all { it.event == null })
        assertEquals(listOf("Carabao Cup Highlights"), titles(pick(*shows, teams = listOf("Leeds United"), leagues = emptyList(), fights = emptyList())))
        assertEquals("Leeds United v Hull City", pick(*shows, teams = listOf("Leeds United"), leagues = emptyList(), fights = emptyList()).single().detail)
        assertEquals(listOf("Bundesliga Highlights"), titles(pick(*shows, leagues = listOf("BL1"), fights = emptyList())))
        assertTrue(pick(*shows, leagues = emptyList(), fights = emptyList()).isEmpty())
    }

    @Test
    fun eachOnceAndTheBestOfThem() {
        val list = pick(
            show("Premier League Highlights — Arsenal v Chelsea", null, 20.0, 10, "beIN", "US"),
            show("PL Hls: Arsenal v Chelsea", null, 19.0, 10, "Sky Sports Mix"),
            show("Premier League Highlights", "Arsenal v Chelsea", 18.0, 30, "Sky Sports Football"),
            show("Match of the Day", "With Gary.", 20.0, 90, "BBC One", spot = 3),
            show("Match of the Day", "With Gary.", 10.0, 90, "BBC One HD", spot = 1),
            show("Match of the Day", "With Kelly.", 6.0, 90, "BBC One", spot = 3),
        )
        assertEquals(listOf("BBC One", "BBC One HD", "Sky Sports Football"), list.map { it.show.channelName })
    }

    @Test
    fun neverSaysHowItEnded() {
        assertEquals("Arsenal v Chelsea Highlights", Highlights.shown("Arsenal 2-1 Chelsea Highlights ᴸᴵⱽᴱ"))
        assertEquals("Highlights: Arsenal v Chelsea", Highlights.shown("Highlights: Arsenal v Chelsea 2 - 1"))
        assertEquals("EFL Highlights 2026/27", Highlights.shown("EFL Highlights 2026/27"))
        val r = pick(show("Premier League Highlights — Arsenal v Chelsea", "A late winner sank Chelsea.")).single()
        assertEquals("Arsenal v Chelsea: highlights", r.programme().title)
        assertNull(r.programme().description)
    }

    @Test
    fun clubsByAnyOfTheirNames() {
        fun names(text: String, club: String) = Highlights.names(Highlights.plain(text), club)
        assertTrue(names("Man Utd v Spurs", "Manchester United FC") && names("Man Utd v Spurs", "Tottenham"))
        assertTrue(names("Bayern Munich v Cologne", "FC Bayern München") && names("Bayern Munich v Cologne", "1. FC Köln"))
        assertFalse(names("Man City v Newcastle United", "Man United"))
        assertFalse(names("Barcelona v Valencia", "RCD Espanyol de Barcelona"))
        assertFalse(names("Sheffield Wednesday v Leeds", "Sheffield United"))
    }

    @Test
    fun theWholeMatch() {
        fun s(title: String, about: String?, kickOff: Double, minutes: Int = 150, channel: String = "Sky") = show(title, about, 28.0 - kickOff, minutes, channel)
        val live = s("Super Sunday", "Arsenal v Chelsea. London rivals meet at the Emirates (Kick-off 2pm).", -0.5, channel = "Sky Sports Main Event")
        val shows = listOf(
            s("Gillette Soccer Saturday", "Goals from everywhere, including Arsenal v Chelsea.", -2.0, 300, "Sky Sports News"),
            s("Premier League", "Leeds United v Hull City", -0.5, channel = "TNT Sports 1"),
            s("Prem Classics", "Arsenal v Chelsea", -0.5),
            s("Women's Super League", "Arsenal v Chelsea", -0.5),
            live,
        )
        val r = Highlights.whole(shows, arsenal, now)!!
        assertEquals("Sky Sports Main Event", r.show.channelName)
        assertFalse(r.highlights)
        assertEquals("Arsenal v Chelsea", r.programme().title)
        assertNull(Highlights.whole(shows - live, arsenal, now))
        val ufc = match("9", "Alex Pereira", "Magomed Ankalaev", 20.0, "UFC", "Fighting").copy(title = "UFC 335 Pereira vs Ankalaev")
        assertEquals("ufc", Highlights.whole(listOf(show("Live: UFC 335 — Pereira v Ankalaev", null, 20.0, 240)), ufc, now)!!.sport)
        assertEquals("9", pick(show("UFC 335 Highlights", null, 10.0), events = listOf(ufc)).single().event!!.id)
    }

    /** From the database: only channels with catch-up, only for as long as they keep it, and another version of a channel when the one it was on has none. */
    @Test
    fun onlyWhatCatchupStillHas() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as ZappApp
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = PlaylistRepository(db, OkHttpClient())
        val now = System.currentTimeMillis()
        val p = db.playlistDao().insert(Playlist(name = "A", type = "xtream", url = "http://a"))
        fun ch(k: Int, name: String, epg: String, days: Int) = Channel(playlistId = p, categoryId = null, number = k, name = name, logo = null, streamUrl = "xt:$k.ts", epgId = epg, ownEpgId = epg, tagCountry = "UK", catchupDays = days)
        db.channelDao().insertAll(listOf(ch(1, "UK: BBC ONE 4K", "bbc", 0), ch(2, "UK: BBC ONE HD", "bbchd", 3), ch(3, "UK: ITV 4", "itv4", 1)))
        assertTrue(repo.hasCatchup())
        repo.tidy.build()
        fun pr(epg: String, title: String, hoursAgo: Int, minutes: Int = 60, about: String? = null) = Programme(playlistId = p, channelEpgId = epg, start = now - hoursAgo * hour, stop = now - hoursAgo * hour + minutes * 60_000L, title = title, description = about)
        db.programmeDao().insertAll(
            listOf(
                pr("bbc", "Match of the Day", 20, about = "4K"), pr("bbchd", "Match of the Day", 20, 90), pr("bbchd", "Match of the Day", 80), pr("bbchd", "EastEnders", 19),
                pr("itv4", "EFL Highlights", 10), pr("itv4", "EFL Highlights", 40), pr("itv4", "EFL Highlights", 0, about = "On now"),
                pr("itv4", "FA Cup: Leeds United v Hull City", 6, 150),
            ),
        )
        assertEquals(listOf("ITV4" to 10L, "BBC One" to 20L), repo.pastHighlights(now).map { it.channelName to (now - it.start) / hour })
        fun ev(home: String, away: String, hoursAgo: Int) = SportEvent("x", "$home v $away", "Soccer", "FA Cup", home, away, null, null, now - hoursAgo * hour + 1_800_000L, "0", "0", "FINISHED", null)
        val leeds = repo.wholeOf(ev("Leeds United", "Hull City", 6), emptyList(), now)!!
        assertEquals("ITV4", leeds.show.channelName)
        assertNull(repo.wholeOf(ev("Arsenal", "Chelsea", 6), emptyList(), now))
        // It was on BBC One's 4K version, which has no catch-up: the HD one has.
        val ids = db.channelDao().forGuide(p).associate { it.name to it.id }
        val hit = ProgrammeHit(0, "Arsenal v Chelsea", now - 5 * hour, now - 3 * hour, null, ids.getValue("UK: BBC ONE 4K"), "BBC One", null)
        assertEquals(ids.getValue("UK: BBC ONE HD"), repo.wholeOf(ev("Arsenal", "Chelsea", 5), listOf(hit), now)!!.show.channelId)
        db.close()
    }
}
