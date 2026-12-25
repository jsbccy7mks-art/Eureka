package com.zapp.tv.ui

import com.zapp.tv.ZappApp
import com.zapp.tv.data.Playlist
import com.zapp.tv.data.TYPE_XTREAM
import com.zapp.tv.data.VodItem
import com.zapp.tv.data.VodNames
import com.zapp.tv.data.VodState
import com.zapp.tv.data.VodStore
import com.zapp.tv.data.VodTitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

/** A made-up provider's films and series, already sorted, for the tests of the Movies and Series pages. */
internal object VodSamples {
    private val first = listOf("Quiet", "Northern", "Paper", "Iron", "Low", "Glass", "Signal", "Hollow", "Salt", "Cold", "Amber", "Last")
    private val second = listOf("Harbour", "Lights", "Moons", "Coast", "Tide", "City", "Fires", "Bay", "Line", "Engines", "Orchard", "Winter")

    fun seed(app: ZappApp, picture: (Int, Boolean) -> String? = { _, _ -> null }) = runBlocking(Dispatchers.IO) {
        val f = ZappApp::class.java.getDeclaredField("database\$delegate").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val db = (f.get(app) as Lazy<com.zapp.tv.data.AppDatabase>).value
        val url = "http://example.invalid"
        val now = System.currentTimeMillis()
        val pid = db.playlistDao().insert(Playlist(name = "Home", type = TYPE_XTREAM, url = url, lastUpdated = now, epgUpdated = now))
        val dao = VodStore.build(app).dao()
        for (series in listOf(false, true)) {
            val titles = (0 until 144).map { i ->
                val name = "${first[i % 12]} ${second[(i / 12 + i) % 12]}"
                val year = 2026 - i % 30
                VodTitle(
                    id = VodNames.idOf(series, VodNames.look(name, year)), series = series, adult = i == 143, name = name, year = year,
                    poster = picture(i, false), backdrop = picture(i, true), overview = "A keeper, a storm, and the winter that changed a small town for good. A made-up story for the tests.",
                    rating = 9.0 - i % 40 / 10.0, votes = 1000, popularity = 500.0 - i, genres = (1 shl (i % 11)) or VodNames.Genre.Action.bit * (i % 2),
                    languages = if (i % 9 == 8) 1L shl 2 else 2L, uhd = if (i % 5 == 0) 2L else 0L, added = now / 1000 - i * 3_600L * 7, versions = 1, state = VodStore.FOUND,
                )
            }
            dao.addTitles(titles)
            dao.putItems(titles.mapIndexed { i, t -> VodItem(pid, series, 1000L + i, t.id, "EN - ${t.name} (${t.year})", "mkv", 1, 3, false, t.added, 0) })
        }
        dao.putState(VodState("synced", now.toString()))
        dao.putState(VodState("from", "$pid|${url.hashCode()}"))
    }
}
