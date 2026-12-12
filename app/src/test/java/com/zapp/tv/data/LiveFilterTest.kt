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

/** Live TV lists across playlists and by country, read from a real (in-memory) database. */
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

        assertFalse(Scope(1, 42L).special)
        assertTrue(Scope(1, 42L).canReorder)
        assertFalse(Scope(1, FAVORITES).canReorder)
    }

    @Test
    fun listsAcrossPlaylistsAndByCountry() = runBlocking {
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
            return Channel(
                playlistId = playlist, categoryId = category, number = number, name = name, logo = null,
                streamUrl = "http://$playlist/$number", epgId = null,
                tagCountry = ChannelTags.country(name, group), tagVersion = ChannelTags.VERSION,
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
        assertEquals(3, dao.order(a, a, null, null, sort).size)
        assertEquals(2, dao.order(b, b, null, null, sort).size)
        assertEquals(1, dao.order(a, a, cats[0], null, sort).size)

        // Every playlist: one after the other, each in its own order.
        val every = dao.order(0, top, null, null, sort).map { it.streamUrl }
        assertEquals(listOf("http://$a/1", "http://$a/2", "http://$a/3", "http://$b/1", "http://$b/2"), every)

        // Only one country, in either.
        assertEquals(3, dao.order(0, top, null, "UK", sort).size)
        assertEquals(2, dao.order(a, a, null, "UK", sort).size)
        assertEquals(1, dao.order(0, top, null, "DE", sort).size)

        // One playlist in number order has a list of its own (it reads straight from the index);
        // it has to give exactly what the general one does.
        for (playlist in listOf(a, b)) for (category in listOf(null, cats[0], cats[1])) for (country in listOf(null, "UK", "US")) {
            assertEquals(
                dao.order(playlist, playlist, category, country, ChannelSort.NUMBER).map { it.id },
                dao.orderByNumber(playlist, category, country).map { it.id },
            )
        }

        // A hidden category's channels are left out of All channels, in both kinds of list.
        db.livePrefDao().put(listOf(LivePref(playlistId = a, kind = "cat", ref = "other", hidden = true)))
        assertEquals(1, dao.order(a, a, null, null, sort).size)
        assertEquals(1, dao.orderByNumber(a, null, null).size)
        assertEquals(1, dao.observeShownCount(a, a, null).first())
        // ...but still there when you open that category.
        assertEquals(2, dao.orderByNumber(a, cats[1], null).size)
        db.livePrefDao().put(listOf(LivePref(playlistId = a, kind = "cat", ref = "other", hidden = false)))

        // Counts for the lists beside them.
        assertEquals(5, dao.observeShownCount(0, top, null).first())
        assertEquals(3, dao.observeShownCount(0, top, "UK").first())
        assertEquals(3, dao.observeShownCount(a, a, null).first())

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
        val t = ChannelTags.country(waiting[0].name, waiting[0].groupName)
        dao.setCountry(waiting[0].id, t, ChannelTags.VERSION)
        assertTrue(dao.untagged(ChannelTags.VERSION, 10).isEmpty())
        assertEquals(4, dao.order(0, top, null, "UK", sort).size)

        db.close()
    }
}
