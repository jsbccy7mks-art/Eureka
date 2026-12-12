package com.zapp.tv.data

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

/** Live TV lists across playlists, by country and by smart category, read from a real (in-memory) database. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveFilterTest {
    @Test
    fun scopesAskForTheRightRange() {
        val one = Scope(3, null)
        assertEquals(3L, one.fromPlaylist)
        assertEquals(3L, one.toPlaylist)
        assertTrue(one.canReorder)

        val every = Scope(ALL_PLAYLISTS, null)
        assertTrue(every.all)
        assertEquals(0L, every.fromPlaylist)
        assertEquals(Long.MAX_VALUE, every.toPlaylist)
        assertFalse(every.canReorder)

        val sport = Scope(1, -100L)
        assertNull(sport.dbCategoryId)
        assertEquals("sport", sport.smart?.genre)
        assertFalse(sport.special)
        assertFalse(sport.canReorder)

        assertEquals(42L, Scope(1, 42L).dbCategoryId)
        assertFalse(Scope(1, FAVORITES).canReorder)
    }

    @Test
    fun listsAcrossPlaylistsByCountryAndBySubject() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.channelDao()
        val a = db.playlistDao().insert(Playlist(name = "A", type = "m3u", url = "http://a"))
        val b = db.playlistDao().insert(Playlist(name = "B", type = "m3u", url = "http://b"))
        val cats = db.categoryDao().insertAll(
            listOf(
                Category(playlistId = a, remoteId = "sports", name = "UK | Sports", sortOrder = 0),
                Category(playlistId = a, remoteId = "other", name = "Other", sortOrder = 1),
            ),
        )

        fun channel(playlist: Long, number: Int, name: String, group: String?, category: Long?): Channel {
            val t = ChannelTags.of(name, group)
            return Channel(
                playlistId = playlist, categoryId = category, number = number, name = name, logo = null,
                streamUrl = "http://$playlist/$number", epgId = null,
                tagCountry = t.country, tagGenre = t.genre, tagQuality = t.quality, tagVersion = ChannelTags.VERSION,
            )
        }
        dao.insertAll(
            listOf(
                channel(a, 1, "UK| Sky Sports Main Event HD", "UK | Sports", cats[0]),
                channel(a, 2, "UK| BBC One HD", "UK | Entertainment", cats[1]),
                channel(a, 3, "US| ESPN", "US | Sports", cats[1]),
                channel(b, 1, "UK| BBC News 4K", "UK | News", null),
                channel(b, 2, "DE| Das Erste", null, null),
            ),
        )
        val top = Long.MAX_VALUE
        val sort = ChannelSort.NUMBER

        // One playlist keeps to its own channels.
        assertEquals(3, dao.order(a, a, null, null, null, 0, sort).size)
        assertEquals(2, dao.order(b, b, null, null, null, 0, sort).size)
        assertEquals(1, dao.order(a, a, cats[0], null, null, 0, sort).size)

        // Every playlist: one after the other, each in its own order.
        val every = dao.order(0, top, null, null, null, 0, sort).map { it.streamUrl }
        assertEquals(listOf("http://$a/1", "http://$a/2", "http://$a/3", "http://$b/1", "http://$b/2"), every)

        // Only one country, in either.
        assertEquals(3, dao.order(0, top, null, "UK", null, 0, sort).size)
        assertEquals(2, dao.order(a, a, null, "UK", null, 0, sort).size)
        assertEquals(1, dao.order(0, top, null, "DE", null, 0, sort).size)

        // Smart categories: by subject, by picture, and both with a country.
        assertEquals(2, dao.order(0, top, null, null, "sport", 0, sort).size)
        assertEquals(1, dao.order(0, top, null, "UK", "sport", 0, sort).size)
        assertEquals(1, dao.order(0, top, null, null, "news", 0, sort).size)
        assertEquals(3, dao.order(0, top, null, null, null, ChannelTags.Q_HD, sort).size)
        assertEquals(1, dao.order(0, top, null, null, null, ChannelTags.Q_4K, sort).size)

        // Counts for the lists beside them.
        val tags = dao.observeTagCounts(0, top, null).first()
        assertEquals(5, tags.sumOf { it.total })
        assertEquals(2, Smart.count(Smart.of(-100)!!, tags))
        assertEquals(3, Smart.count(Smart.of(-111)!!, tags))
        assertEquals(3, dao.observeTagCounts(0, top, "UK").first().sumOf { it.total })

        val countries = dao.observeCountryCounts(0, top).first().associate { it.country to it.total }
        assertEquals(mapOf<String?, Int>("UK" to 3, "US" to 1, "DE" to 1), countries)
        assertEquals(mapOf<String?, Int>("UK" to 2, "US" to 1), dao.observeCountryCounts(a, a).first().associate { it.country to it.total })

        val byCategory = dao.observeCategoryCounts(a, null).first().associate { it.categoryId to it.total }
        assertEquals(mapOf<Long?, Int>(cats[0] to 1, cats[1] to 2), byCategory)
        val ukByCategory = dao.observeCategoryCounts(a, "UK").first().associate { it.categoryId to it.total }
        assertEquals(mapOf<Long?, Int>(cats[0] to 1, cats[1] to 1), ukByCategory)

        // Channels stored before the tags existed are read again, once.
        dao.insertAll(listOf(Channel(playlistId = a, categoryId = cats[0], number = 4, name = "UK| Dave", logo = null, streamUrl = "http://$a/4", epgId = null)))
        val waiting = dao.untagged(ChannelTags.VERSION, 10)
        assertEquals(1, waiting.size)
        assertEquals("UK | Sports", waiting[0].groupName)
        val t = ChannelTags.of(waiting[0].name, waiting[0].groupName)
        dao.setTags(waiting[0].id, t.country, t.genre, t.quality, ChannelTags.VERSION)
        assertTrue(dao.untagged(ChannelTags.VERSION, 10).isEmpty())
        assertEquals(4, dao.order(0, top, null, "UK", null, 0, sort).size)

        db.close()
    }
}
