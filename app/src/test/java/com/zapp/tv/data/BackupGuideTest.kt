package com.zapp.tv.data

import androidx.room.Room
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.concurrent.thread

/** The guide put together from the provider's and a backup, over a real (in-memory) database and a tiny server. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackupGuideTest {
    private val pages = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).also { ss ->
        thread(isDaemon = true) {
            while (!ss.isClosed) {
                val c = runCatching { ss.accept() }.getOrNull() ?: break
                runCatching {
                    c.use {
                        val r = it.getInputStream().bufferedReader()
                        val path = r.readLine().split(' ')[1]
                        while (r.readLine().isNotEmpty()) Unit
                        val body = pages[path]?.toByteArray()
                        it.getOutputStream().write("HTTP/1.1 ${if (body == null) 500 else 200} X\r\nContent-Length: ${body?.size ?: 0}\r\nConnection: close\r\n\r\n".toByteArray() + (body ?: ByteArray(0)))
                    }
                }
            }
        }
    }
    private val base = "http://127.0.0.1:${server.localPort}"
    private val app = RuntimeEnvironment.getApplication()
    private val now = System.currentTimeMillis()

    @After fun stop() = server.close()

    private fun time(at: Long) = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(at))

    private fun guide(channels: Map<String, Pair<String, List<String>>>): String = buildString {
        append("<?xml version=\"1.0\"?><tv>")
        channels.forEach { (id, c) -> append("<channel id=\"$id\"><display-name>${c.first}</display-name></channel>") }
        channels.forEach { (id, c) ->
            c.second.forEachIndexed { i, t ->
                val s = now - 1_800_000 + i * 3_600_000L
                append("<programme start=\"${time(s)}\" stop=\"${time(s + 3_600_000)}\" channel=\"$id\"><title>$t</title></programme>")
            }
        }
        append("</tv>")
    }

    @Test
    fun fillsTheGaps() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = PlaylistRepository(db, OkHttpClient(), File(app.cacheDir, "g${System.nanoTime()}"))
        repo.backupGuides = { listOf(GuideSource("uk", "UK guide", "$base/uk.xml", "UK")) }
        pages["/own.xml"] = guide(mapOf("bbc1" to ("BBC One" to listOf("Own News", "Own Film")), "f1" to ("F1" to listOf("No Information"))))
        pages["/uk.xml"] = guide(
            mapOf(
                "BBC.One.Lon.HD.uk" to ("BBC One Lon HD" to listOf("Backup News", "Backup Film")),
                "SkySp.F1.HD.uk" to ("Sky Sports F1 HD" to listOf("Practice", "Qualifying")),
                "ITV2.HD.uk" to ("ITV2 HD" to listOf("Quiz", "Drama")),
                "Dead.uk" to ("Dave" to emptyList()),
            ),
        )
        val p = db.playlistDao().insert(Playlist(name = "A", type = "m3u", url = "http://a", epgUrl = "$base/own.xml"))
        fun ch(n: Int, name: String, own: String?, country: String? = "UK") =
            Channel(playlistId = p, categoryId = null, number = n, name = name, logo = null, streamUrl = "s$n", epgId = own, ownEpgId = own, tagCountry = country)
        db.channelDao().insertAll(
            listOf(ch(1, "UK| BBC ONE HD", "BBC1"), ch(2, "UK| SKY SPORTS F1", "f1"), ch(3, "UK| ITV2 +1", null), ch(4, "UK| DAVE", "dave"), ch(5, "US| SKY SPORTS F1", "x", "US")),
        )

        suspend fun titles(n: Int): List<String> {
            val c = db.channelDao().forGuide(p).first { it.streamUrl == "s$n" }
            return c.epgId?.let { db.programmeDao().range(p, it, 0, Long.MAX_VALUE).map { x -> x.title } }.orEmpty()
        }
        suspend fun row(n: Int) = db.channelDao().forGuide(p).first { it.streamUrl == "s$n" }

        repo.refreshGuide(p)
        assertEquals(listOf("Own News", "Own Film"), titles(1)) // the provider's stays first
        assertEquals(listOf("Practice", "Qualifying"), titles(2)) // "No Information" counts as nothing
        assertEquals(listOf("Quiz", "Drama"), titles(3))
        assertEquals("g|uk|ITV2.HD.uk|60", row(3).epgId) // +1, an hour later
        assertTrue(titles(4).isEmpty())
        assertTrue(titles(5).isEmpty()) // not a UK channel
        val cover = repo.guideCoverage(p).first { it.country == "UK" }
        assertEquals(4, cover.total)
        assertEquals(3, cover.filled)

        // By hand: found by name, fetched at once, kept by the next update, and moved by an hour.
        val bbc = db.channelDao().let { d -> Channel(id = row(4).id, playlistId = p, categoryId = null, number = 4, name = "UK| DAVE", logo = null, streamUrl = "s4", epgId = "dave", ownEpgId = "dave", tagCountry = "UK") }
        val hit = repo.findGuideChannels(p, "Sky Sports F1").first()
        assertEquals("SkySp.F1.HD.uk", hit.guideId)
        assertEquals(2, repo.chooseGuide(bbc, hit.source, hit.guideId, 0))
        assertEquals(listOf("Practice", "Qualifying"), titles(4))
        repo.chooseGuide(bbc, hit.source, hit.guideId, 120)
        val moved = db.programmeDao().range(p, row(4).epgId!!, 0, Long.MAX_VALUE).first()
        assertEquals((now - 1_800_000 + 7_200_000) / 1000, moved.start / 1000)
        repo.refreshGuide(p)
        assertEquals("g|uk|SkySp.F1.HD.uk|120", row(4).epgId)
        assertEquals(listOf("Practice", "Qualifying"), titles(4))

        // The provider's guide stops answering: what it had stays, and the backup still works.
        pages.remove("/own.xml")
        repo.refreshGuide(p)
        assertEquals(listOf("Own News", "Own Film"), titles(1))
        assertEquals(listOf("Practice", "Qualifying"), titles(2))
        assertTrue(repo.guideProblem != null)

        // And back to automatic.
        repo.automaticGuide(bbc)
        assertEquals("dave", row(4).epgId)
        assertNull(db.guideMapDao().get(p, "s4"))
        db.close()
    }

    @Test
    fun catchupChannelsKeepTheirPast() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = PlaylistRepository(db, OkHttpClient())
        val h = 3_600_000L
        fun page(vararg p: Pair<Long, String>) = "<?xml version=\"1.0\"?><tv>" + listOf("a", "b").joinToString("") { id ->
            "<channel id=\"$id\"><display-name>$id</display-name></channel>" + p.joinToString("") { (s, t) -> "<programme start=\"${time(now + s * h)}\" stop=\"${time(now + (s + 1) * h)}\" channel=\"$id\"><title>$t</title></programme>" }
        } + "</tv>"
        val p = db.playlistDao().insert(Playlist(name = "A", type = "m3u", url = "http://a", epgUrl = "$base/own.xml"))
        fun ch(n: Int, id: String, days: Int) = Channel(playlistId = p, categoryId = null, number = n, name = "C$n", logo = null, streamUrl = "s$n", epgId = id, ownEpgId = id, catchupDays = days, catchupSource = "http://x/{utc}")
        db.channelDao().insertAll(listOf(ch(1, "a", 3), ch(2, "b", 0)))
        suspend fun titles(id: String) = db.programmeDao().range(p, id, 0, Long.MAX_VALUE).map { it.title }

        pages["/own.xml"] = page(-100L to "Too old", -50L to "Two days ago", -10L to "This morning", 0L to "Now", 1L to "Next")
        repo.refreshGuide(p)
        assertEquals(listOf("Two days ago", "This morning", "Now", "Next"), titles("a"))
        assertEquals(listOf("Now", "Next"), titles("b"))

        // A guide without the past doesn't take it away, and nothing is there twice.
        pages["/own.xml"] = page(0L to "Now", 1L to "Next", 2L to "Later")
        repo.refreshGuide(p)
        assertEquals(listOf("Two days ago", "This morning", "Now", "Next", "Later"), titles("a"))
        assertEquals(listOf("Now", "Next", "Later"), titles("b"))

        // The hours no guide has can be reached too.
        val c = ch(1, "a", 3)
        val all = repo.guideProgrammes(c, now - 60 * h, now + h)
        assertTrue(all.any { it.title == "Two days ago" } && all.count { it.title == "C1" } > 40)
        assertTrue(all.filter { it.stop < now }.all { repo.canCatchUp(c, it.start, it.stop) })
        db.close()
    }

    @Test
    fun editsAPlaylist() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = PlaylistRepository(db, OkHttpClient())
        pages["/one.m3u"] = "#EXTM3U\n#EXTINF:-1,BBC One\nhttp://x/1\n"
        pages["/two.m3u"] = "#EXTM3U\n#EXTINF:-1,BBC One\nhttp://x/1\n#EXTINF:-1,BBC Two\nhttp://x/2\n"
        val id = repo.addM3u("Mine", "$base/one.m3u", null)
        repo.edit(id, "Renamed", null, null, null, "")
        assertEquals("Renamed", db.playlistDao().get(id)!!.name)
        assertEquals(1, repo.channelCount(id))
        assertTrue(runCatching { repo.edit(id, "Broken", null, null, null, "$base/none.m3u") }.isFailure)
        assertEquals("Renamed", db.playlistDao().get(id)!!.name) // a wrong link changes nothing
        assertEquals(1, repo.channelCount(id))
        repo.edit(id, "", null, null, null, "$base/two.m3u")
        assertEquals(2, repo.channelCount(id))
        assertEquals("Renamed", db.playlistDao().get(id)!!.name)
        // Loaded again by itself, a list that has lost most of its channels is turned down; asked for, it's taken.
        pages["/two.m3u"] = "#EXTM3U\n" + (1..10).joinToString("") { "#EXTINF:-1,Channel $it\nhttp://x/$it\n" }
        repo.refresh(id, byItself = true)
        assertEquals(10, repo.channelCount(id))
        pages["/two.m3u"] = "#EXTM3U\n#EXTINF:-1,Channel 1\nhttp://x/1\n"
        assertTrue(runCatching { repo.refresh(id, byItself = true) }.isFailure)
        assertEquals(10, repo.channelCount(id))
        repo.refresh(id)
        assertEquals(1, repo.channelCount(id))
        repo.setGuideUrl(id, "https://guide.test/a.xml?key=secret")
        assertEquals("guide.test", repo.guideHost(db.playlistDao().get(id)!!))
        db.close()
    }

    /** An Axon from before backup guides, updated: Room itself checks the tables come out as it expects. */
    @Test
    fun updatesTheDatabase() = runBlocking {
        val db = AppDatabase.build(app)
        val p = db.playlistDao().insert(Playlist(name = "A", type = "m3u", url = "http://a"))
        db.channelDao().insertAll(listOf(Channel(playlistId = p, categoryId = null, number = 1, name = "BBC One", logo = null, streamUrl = "s1", epgId = "bbc1")))
        db.openHelper.writableDatabase.apply {
            execSQL("DROP TABLE guide_map")
            execSQL("DROP TABLE guide_channels")
            // The channels table as it was: made again without the new column, with its row and indexes.
            fun strings(q: String) = query(q).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
            val make = strings("SELECT sql FROM sqlite_master WHERE type = 'table' AND name = 'channels'").single()
            val indexes = strings("SELECT sql FROM sqlite_master WHERE type = 'index' AND tbl_name = 'channels' AND sql IS NOT NULL")
            val cut = make.replace(Regex(",\\s*`ownEpgId` TEXT"), "")
            assertTrue(cut != make)
            execSQL("DROP TABLE channels")
            execSQL(cut)
            indexes.forEach { execSQL(it) }
            execSQL("INSERT INTO channels (playlistId, number, name, streamUrl, epgId) VALUES ($p, 1, 'BBC One', 's1', 'bbc1')")
            version = 12
        }
        db.close()
        val again = AppDatabase.build(app)
        val c = again.channelDao().forGuide(p).single()
        assertEquals("bbc1", c.ownEpgId)
        assertEquals("bbc1", c.epgId)
        again.close()
    }
}
