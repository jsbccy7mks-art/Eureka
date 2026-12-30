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

    /** A guide of hour-long programmes: id, then (when the first begins, in minutes from now, and titles; null leaves an hour out). */
    private fun day(vararg channels: Triple<String, Int, List<String?>>): String = buildString {
        append("<?xml version=\"1.0\"?><tv>")
        for ((id, from, titles) in channels) {
            append("<channel id=\"$id\"><display-name>$id</display-name></channel>")
            titles.forEachIndexed { i, t ->
                val s = now + from * 60_000L + i * 3_600_000L
                if (t != null) append("<programme start=\"${time(s)}\" stop=\"${time(s + 3_600_000)}\" channel=\"$id\"><title>$t</title></programme>")
            }
        }
        append("</tv>")
    }

    private fun hours(name: String, vararg at: Int) = (0..9).map { if (at.isEmpty() || it in at) "$name$it" else null }

    private suspend fun titles(db: AppDatabase, playlist: Long, n: Int): List<String> =
        db.channelDao().forGuide(playlist).first { it.streamUrl == "s$n" }.epgId?.let { db.programmeDao().range(playlist, it, 0, Long.MAX_VALUE).map { x -> x.title } }.orEmpty()

    @Test
    fun playlistsFillEachOthersGaps() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = PlaylistRepository(db, OkHttpClient())
        val a = db.playlistDao().insert(Playlist(name = "First", type = "m3u", url = "http://a", epgUrl = "$base/a.xml"))
        val b = db.playlistDao().insert(Playlist(name = "Second", type = "m3u", url = "http://b", epgUrl = "$base/b.xml"))
        fun ch(p: Long, n: Int, name: String, own: String?, country: String? = "UK") =
            Channel(playlistId = p, categoryId = null, number = n, name = name, logo = null, streamUrl = "s$n", epgId = own, ownEpgId = own, tagCountry = country)
        db.channelDao().insertAll(
            listOf(
                ch(a, 1, "UK| ITV1 HD", null), ch(a, 2, "UK| SKY NEWS", "a.sky"), ch(a, 3, "US| DISCOVERY CHANNEL", null, "US"), ch(a, 4, "UK| CHANNEL 4", "4"),
                ch(a, 5, "UK| DAVE", "a.dave"), ch(a, 6, "UK| GOLD", "a.gold"), ch(a, 7, "UK| QUEST", "a.quest"), ch(a, 8, "UK| ITV2", "a.itv2"),
                ch(b, 1, "UK: ITV 1 FHD", "77"), ch(b, 2, "UK: SKY NEWS", "5"), ch(b, 3, "UK: DISCOVERY CHANNEL", "9"), ch(b, 4, "UK: FOOD NETWORK", "4"),
                ch(b, 5, "UK: DAVE FHD", "12"), ch(b, 6, "UK: GOLD", "13"), ch(b, 7, "UK: QUEST", "14"), ch(b, 8, "UK: ITV2 HD", null),
            ),
        )
        // Quest's guide was chosen by hand.
        db.guideMapDao().put(listOf(GuideMap(a, "s7", BackupGuides.OWN, "a.quest", 0, byHand = true)))
        pages["/a.xml"] = day(
            Triple("a.sky", -30, hours("Mine", 0, 1, 2, 3)), Triple("a.dave", -30, hours("Mine", 0, 1, 2, 6, 7, 8).map { it ?: "No Information" }),
            Triple("a.gold", -30, hours("Mine", 0, 1, 2, 3)), Triple("a.quest", -30, hours("Mine", 0, 1)), Triple("a.itv2", -30, hours("Mine")),
        )
        // Gold's times there are twenty minutes out.
        pages["/b.xml"] = day(*listOf("77", "5", "9", "4", "12", "14").map { Triple(it, -30, hours("Theirs")) }.toTypedArray(), Triple("13", -10, hours("Theirs")))
        repo.cacheLogins(repo.playlistsOnce())

        suspend fun check(what: String) {
            assertEquals(what, hours("Theirs"), titles(db, a, 1)) // nothing of its own: all of it
            assertEquals(what, listOf("Mine0", "Mine1", "Mine2", "Mine3") + hours("Theirs").drop(4), titles(db, a, 2)) // only what's after its own stops
            assertEquals(what, emptyList<String>(), titles(db, a, 3)) // another country's
            assertEquals(what, emptyList<String>(), titles(db, a, 4)) // the same number, but another channel
            assertEquals(what, (0..9).map { if (it in listOf(3, 4, 5, 9)) "Theirs$it" else "Mine$it" }, titles(db, a, 5)) // the hours that said nothing
            assertEquals(what, listOf("Mine0", "Mine1", "Mine2", "Mine3") + hours("Theirs").drop(3), titles(db, a, 6)) // other times: only once its own has stopped
            assertEquals(what, listOf("Mine0", "Mine1"), titles(db, a, 7)) // chosen by hand
        }
        // Together: the first gets what the second has just read, and the other way round.
        repo.tidy.build()
        val told = ArrayList<Pair<Long, Int>>()
        repo.refreshGuides(listOf(a, b)) { id, n, e ->
            assertNull(e)
            told.add(id to n)
        }
        check("together")
        assertEquals(hours("Mine"), titles(db, b, 8))
        assertEquals(listOf(a, b), told.map { it.first })
        assertTrue(told.all { it.second > 0 })
        assertNull(repo.guideProblem)
        assertEquals("pl$b", db.guideMapDao().get(a, "s1")!!.source)
        assertEquals("Second", repo.guideLabel("pl$b"))
        assertEquals("77", repo.guideName(db.guideMapDao().get(a, "s1")!!))
        // Alone: from what the other had last time. Nothing is ever there twice.
        repo.refreshGuide(a)
        check("alone")
        repo.refreshGuide(a)
        check("again")
        // One that doesn't answer keeps what it had, and the other can still use it.
        pages.remove("/b.xml")
        repo.refreshGuides(listOf(a, b)) { _, _, e -> assertNull(e) }
        check("without the second")
        assertEquals(hours("Theirs"), titles(db, b, 1))
        assertTrue(repo.guideProblem != null)
        // A playlist without a guide of any kind has the other's.
        val c = db.playlistDao().insert(Playlist(name = "Third", type = "m3u", url = "http://c"))
        db.channelDao().insertAll(listOf(ch(c, 1, "Sky News", null), ch(c, 2, "Some Channel", null, null)))
        assertTrue(repo.guideInfo(c).hasSource)
        assertTrue(repo.refreshGuide(c) > 0)
        assertEquals(10, titles(db, c, 1).size)
        db.close()
    }

    /** The channel the Tidy list calls BBC One has the same guide whichever playlist it's in, and whatever that calls it. */
    @Test
    fun theSameChannelHasTheSameGuide() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val repo = PlaylistRepository(db, OkHttpClient())
        val a = db.playlistDao().insert(Playlist(name = "Strong", type = "m3u", url = "http://a", epgUrl = "$base/a.xml"))
        val b = db.playlistDao().insert(Playlist(name = "Strong 8K", type = "m3u", url = "http://b", epgUrl = "$base/b.xml"))
        fun ch(p: Long, n: Int, name: String, own: String?) =
            Channel(playlistId = p, categoryId = null, number = n, name = name, logo = null, streamUrl = "s$n", epgId = own, ownEpgId = own, tagCountry = "UK")
        db.channelDao().insertAll(
            listOf(
                ch(a, 1, "UK| BBC ONE FHD", "bbc1"), ch(a, 2, "UK| QUEST", "quest"), ch(a, 3, "UK| DAVE", "dave"),
                // A label in front that says nothing about the channel; a version of Sky News without a guide beside one that has it.
                ch(b, 1, "NOW: BBC ONE 4K", "none"), ch(b, 2, "UK: QUEST", "q"), ch(b, 3, "UK: DAVE", "d"), ch(b, 4, "NOW: SKY NEWS 4K", null), ch(b, 5, "UK: SKY NEWS HD", "sky"),
            ),
        )
        repo.tidy.build()
        // Quest was given a guide by hand that isn't there any more, and Dave's own has other times and stops this evening.
        db.guideMapDao().put(listOf(GuideMap(b, "s2", "linkgone", "Quest.uk", 0, byHand = true)))
        pages["/a.xml"] = day(Triple("bbc1", -30, hours("One")), Triple("quest", -30, hours("Quest")), Triple("dave", -10, hours("Dave")))
        pages["/b.xml"] = day(Triple("d", -30, hours("Own", 0, 1, 2, 3)), Triple("sky", -30, hours("Sky")))
        repo.refreshGuides(listOf(a, b)) { _, _, e -> assertNull(e) }
        assertEquals(hours("One"), titles(db, b, 1))
        assertEquals(hours("Quest"), titles(db, b, 2))
        assertEquals(hours("Sky"), titles(db, b, 4))
        assertEquals(hours("Sky"), titles(db, b, 5))
        // (The one that's on when its own stops, then the rest.)
        assertEquals(listOf("Own0", "Own1", "Own2", "Own3") + hours("Dave").drop(3), titles(db, b, 3))
        // What you chose is remembered, for when that guide is back.
        assertEquals("linkgone", db.guideMapDao().get(b, "s2")!!.source)
        // The channels loaded again, and once more alone: the same.
        repo.tidy.build()
        repo.refreshGuide(b)
        assertEquals(hours("One"), titles(db, b, 1))
        assertEquals(hours("Quest"), titles(db, b, 2))
        assertEquals(hours("Sky"), titles(db, b, 4))
        db.close()
    }

    @Test
    fun aBackupFillsTheRestOfTheDay() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        fun repo() = PlaylistRepository(db, OkHttpClient(), File(app.cacheDir, "g${System.nanoTime()}")).also { it.backupGuides = { listOf(GuideSource("uk", "UK guide", "$base/uk.xml", "UK")) } }
        val p = db.playlistDao().insert(Playlist(name = "A", type = "m3u", url = "http://a", epgUrl = "$base/own.xml"))
        db.channelDao().insertAll(listOf(Channel(playlistId = p, categoryId = null, number = 1, name = "UK| SKY NEWS", logo = null, streamUrl = "s1", epgId = "news", ownEpgId = "news", tagCountry = "UK")))
        pages["/own.xml"] = day(Triple("news", -30, hours("Mine", 0, 1, 2, 3)))
        pages["/uk.xml"] = day(Triple("Sky.News.HD.uk", -30, hours("Backup")))
        val all = listOf("Mine0", "Mine1", "Mine2", "Mine3") + hours("Backup").drop(4)
        repo().refreshGuide(p)
        assertEquals(all, titles(db, p, 1))
        assertEquals("news", db.channelDao().forGuide(p).single().epgId) // still its own guide
        // The backup is away: what it filled in stays.
        pages.remove("/uk.xml")
        repo().refreshGuide(p)
        assertEquals(all, titles(db, p, 1))
        db.close()
    }

    @Test
    fun findsTheHoles() {
        val m = 60_000L
        val h = 60 * m
        val c = Cover()
        c.add(0, h)
        c.add(h, 2 * h)
        c.add(5 * h, 6 * h) // three hours missing
        c.add(6 * h + 10 * m, 7 * h) // ten minutes is nothing
        c.add(2 * h, 2 * h + 30 * m) // out of order
        assertEquals(listOf(Span(2 * h + 30 * m, 5 * h), Span(7 * h, 10 * h)), c.gaps(0, 10 * h))
        val gaps = c.gaps(0, 10 * h)
        assertEquals(listOf(Span(2 * h + 30 * m, 3 * h)), Cover.pieces(gaps, 2 * h, 3 * h)) // cut to fit
        assertEquals(emptyList<Span>(), Cover.pieces(gaps, 4 * h + 57 * m, 6 * h)) // three minutes left of a long one
        assertEquals(listOf(Span(3 * h, 3 * h + 3 * m)), Cover.pieces(gaps, 3 * h, 3 * h + 3 * m)) // a short one whole
        assertEquals(emptyList<Span>(), Cover.pieces(gaps, 0, h))
        // The one you're in, and what begins in the next day.
        assertEquals(listOf(Span(2 * h + 30 * m, 5 * h), Span(7 * h, 51 * h)), c.holes(3 * h))
        assertEquals(listOf(Span(7 * h, 51 * h + 30 * m)), c.holes(3 * h + 30 * m).drop(1))

        assertTrue(GuideMatch.nothing("No Information", "No information available for this channel"))
        assertTrue(GuideMatch.nothing("TBA", null) && GuideMatch.nothing("", null))
        assertTrue(!GuideMatch.nothing("TBA", "Two fights from Leeds") && !GuideMatch.nothing("Live", null) && !GuideMatch.nothing("No Time to Die", null))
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
