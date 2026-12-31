package com.zapp.tv.data

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Makes and keeps the Tidy list (each channel once, by country and subject; the rules are in [Tidy]), and chooses which
 * version of a channel plays: the one you picked, else the best picture, trying the next when one won't play.
 */
class TidyList(private val db: AppDatabase) {
    private companion object {
        const val CHANNEL = "ch"
        /** The version of a channel you chose. */
        const val PICK = "pick"
        /** The height of the picture a version turned out to have. */
        const val SEEN = "seen"
        /** How many pictures a second a channel turned out to have. */
        const val RATE = "rate"
        const val FAILED_FOR = 10 * 60_000L
    }

    /** The region to show for channels that have them. */
    @Volatile var region: () -> String = { "London" }

    private val dao = db.tidyDao()
    private val prefs = db.livePrefDao()
    private val lock = Mutex()
    /** Versions that wouldn't play, and when: tried last for a while. */
    private val failed = ConcurrentHashMap<String, Long>()
    /** What names were read as while a list is being made (reading tens of thousands is the slow part). */
    private val names = ConcurrentHashMap<String, Any>()
    @Volatile private var orderCache: Triple<Pair<Scope, Int>, Long, List<TidyOrder>>? = null

    private fun readName(name: String, group: String?, country: String?): Tidy.Parsed? =
        names.getOrPut("$country|$group|$name") { Tidy.read(name, group, country) ?: Unit } as? Tidy.Parsed

    private fun failedLately(playlistId: Long, streamUrl: String): Boolean =
        failed["$playlistId|$streamUrl"]?.let { System.currentTimeMillis() - it < FAILED_FOR } == true

    // ------------------------------------------------------------------ making it

    /**
     * Reads the names before new channels are swapped in, so the swap (with the new list in it, see [store]) stays
     * short and Live TV is never without a list.
     */
    suspend fun prepare(coming: List<Pair<String, String?>>, playlistId: Long) {
        coming.forEach { (name, group) -> readName(name, group, ChannelTags.country(name, group)) }
        dao.sources().forEach { if (it.playlistId != playlistId) readName(it.name, it.groupName, it.country) }
    }

    /** Works the list out and stores it; part of the transaction that swaps the channels. */
    suspend fun store() = store(workOut())

    fun done() = names.clear()

    /** Makes the list again from the channels there are now. */
    suspend fun build() = lock.withLock {
        withContext(Dispatchers.IO) {
            val stamp = dao.channelsStamp()
            val rows = workOut()
            // Channels loaded again meanwhile have made their own list already.
            db.withTransaction { if (dao.channelsStamp() == stamp) store(rows) }
            names.clear()
        }
    }

    suspend fun isEmpty(): Boolean = dao.count() == 0

    private suspend fun store(rows: List<TidyChannel>) {
        dao.clear()
        rows.chunked(1000).forEach { dao.insertAll(it) }
        orderCache = null
    }

    private suspend fun workOut(): List<TidyChannel> {
        val region = region()
        class V(val s: TidySource, val p: Tidy.Parsed) {
            val rank = Tidy.rank(p, region, s.height?.toInt(), s.picked, failedLately(s.playlistId, s.streamUrl))
            // Its place among the versions, once they're lined up: in its playlist, and in all of them.
            var here = 0
            var all = 0
        }
        val groups = LinkedHashMap<String, ArrayList<V>>()
        for (s in dao.sources()) {
            if (s.hidden) continue
            val p = readName(s.name, s.groupName, s.country) ?: continue
            groups.getOrPut(p.look) { ArrayList(2) }.add(V(s, p))
        }
        val out = ArrayList<TidyChannel>()
        // A country at a time: its well-known channels in their usual order, then the rest as the provider has them.
        groups.values.groupBy { if (it[0].p.genre == Tidy.Genre.Adult) Tidy.ADULT else it[0].s.country.orEmpty() }.forEach { (country, channels) ->
            // Versions can disagree on what a channel is about (they're in different groups): most of them decide.
            val sorted = channels.map { v -> v to v.groupingBy { it.p.genre }.eachCount().maxByOrNull { it.value }!!.key }
                .sortedWith(compareBy({ it.second.ordinal }, { it.first[0].p.place }, { it.first[0].s.playlistId }, { it.first[0].s.number }))
            sorted.forEachIndexed { i, (versions, genre) ->
                versions.sortBy { it.rank }
                versions.forEachIndexed { n, v -> v.all = n }
                versions.groupBy { it.s.playlistId }.values.forEach { l -> l.forEachIndexed { n, v -> v.here = n } }
                val best = versions[0]
                val logo = versions.firstNotNullOfOrNull { v -> v.s.logo?.takeIf { it.isNotBlank() } }
                for (v in versions) out.add(TidyChannel(v.s.id, v.s.playlistId, country, genre.ordinal, i + 1, best.p.name, logo, best.p.look, v.here, v.all))
            }
        }
        return out
    }

    // ------------------------------------------------------------------ reading it

    fun paged(scope: Scope, sort: Int, onNow: Boolean) =
        if (sort != ChannelSort.NAME) dao.pagedInOrder(scope.fromPlaylist, scope.toPlaylist, scope.country.orEmpty(), scope.genre?.ordinal, System.currentTimeMillis(), if (onNow) 1 else 0)
        else dao.paged(scope.fromPlaylist, scope.toPlaylist, scope.country.orEmpty(), scope.genre?.ordinal, System.currentTimeMillis(), sort, if (onNow) 1 else 0)

    fun counts(playlistId: Long): Flow<List<TidyCount>> = dao.observeCounts(firstPlaylistOf(playlistId), lastPlaylistOf(playlistId))

    private suspend fun order(scope: Scope, sort: Int): List<TidyOrder> {
        val now = System.currentTimeMillis()
        orderCache?.let { (key, at, list) -> if (key == (scope to sort) && now - at < 3_000) return list }
        return dao.order(scope.fromPlaylist, scope.toPlaylist, scope.country.orEmpty(), scope.genre?.ordinal, sort).also { orderCache = Triple(scope to sort, now, it) }
    }

    private suspend fun of(channel: Channel): TidyChannel? = dao.byId(channel.id) ?: dao.of(channel.playlistId, channel.streamUrl)

    /** A channel as the list shows it (its own name, number and logo). */
    private suspend fun shown(id: Long): Channel? {
        val c = db.channelDao().get(id) ?: return null
        val t = dao.byId(id) ?: return c
        return c.copy(name = t.name, number = t.place, logo = t.logo ?: c.logo)
    }

    suspend fun neighbor(scope: Scope, current: Channel, step: Int, sort: Int): Channel? {
        val here = of(current)
        var list = order(scope, sort)
        var at = list.indexOfFirst { it.look == here?.look }
        // Watching one from elsewhere (search, a reminder): on through its own country.
        if (at < 0 && here != null) {
            list = order(scope.copy(country = here.country, genre = null), sort)
            at = list.indexOfFirst { it.look == here.look }
        }
        if (list.isEmpty()) return null
        return shown((if (at < 0) list.first() else list[(at + step + list.size) % list.size]).id)
    }

    suspend fun indexOf(scope: Scope, streamUrl: String, sort: Int): Int {
        val t = if (!scope.all) dao.of(scope.playlistId, streamUrl) else db.playlistDao().getAll().firstNotNullOfOrNull { dao.of(it.id, streamUrl) }
        return if (t == null) -1 else order(scope, sort).indexOfFirst { it.look == t.look }
    }

    suspend fun named(playlistId: Long, name: String): Channel? = dao.named(playlistId, name)

    // ------------------------------------------------------------------ the versions of a channel

    data class Version(val channel: Channel, val label: String, /** The provider's own name for it. */ val detail: String)

    /** Every version of [channel], the one that's used first. Empty when it isn't in the list. */
    suspend fun versions(channel: Channel, everyPlaylist: Boolean): List<Version> {
        val t = of(channel) ?: return emptyList()
        return dao.versions(t.look)
            .filter { everyPlaylist || it.playlistId == channel.playlistId }
            .sortedBy { if (everyPlaylist) it.spotAll else it.spot }
            .mapNotNull { v -> shown(v.channelId)?.let { Version(it, Tidy.versionLabel(v.name, v.height?.toInt()), v.name) } }
    }

    /** Puts a channel's versions in order again, after one failed or you picked one. */
    private suspend fun rankAgain(look: String) = withContext(Dispatchers.IO) {
        val region = region()
        val rows = dao.versions(look).mapNotNull { v ->
            val p = Tidy.read(v.name, v.groupName, v.country) ?: return@mapNotNull null
            v to Tidy.rank(p, region, v.height?.toInt(), v.picked, failedLately(v.playlistId, v.streamUrl))
        }.sortedBy { it.second }.map { it.first }
        db.withTransaction {
            val here = HashMap<Long, Int>()
            rows.forEachIndexed { i, v ->
                val n = here[v.playlistId] ?: 0
                here[v.playlistId] = n + 1
                if (v.spot != n || v.spotAll != i) dao.setRank(v.channelId, n, i)
            }
        }
        orderCache = null
    }

    /** [channel] wouldn't play: the next version to try, or null when there's none that hasn't failed too. */
    suspend fun nextAfterFailure(channel: Channel, everyPlaylist: Boolean): Channel? {
        val t = of(channel) ?: return null
        failed["${channel.playlistId}|${channel.streamUrl}"] = System.currentTimeMillis()
        rankAgain(t.look)
        return versions(channel, everyPlaylist).map { it.channel }.firstOrNull { !failedLately(it.playlistId, it.streamUrl) }
    }

    /** You chose this version: it's the one used from now on. */
    suspend fun pick(channel: Channel) {
        val t = of(channel) ?: return
        dao.versions(t.look).filter { it.picked }.forEach { prefs.remove(it.playlistId, PICK, it.streamUrl) }
        prefs.put(listOf(LivePref(channel.playlistId, PICK, channel.streamUrl)))
        failed.remove("${channel.playlistId}|${channel.streamUrl}")
        rankAgain(t.look)
    }

    /** The picture [channel] really has, whatever its name says. It counts the next time the list is made; true when it's news. */
    suspend fun sawPicture(channel: Channel, height: Int): Boolean {
        if (prefs.get(channel.playlistId, SEEN, channel.streamUrl)?.position?.toInt() == height) return false
        prefs.put(listOf(LivePref(channel.playlistId, SEEN, channel.streamUrl, position = height.toDouble())))
        return true
    }

    /** How many pictures a second [channel] has, if it has been watched before. */
    suspend fun rateOf(channel: Channel): Float? = prefs.get(channel.playlistId, RATE, channel.streamUrl)?.position?.toFloat()

    suspend fun sawRate(channel: Channel, fps: Float) {
        if (rateOf(channel) != fps) prefs.put(listOf(LivePref(channel.playlistId, RATE, channel.streamUrl, position = fps.toDouble())))
    }

    /** Hides a channel with all its versions, or shows them again (then the list has to be made again: [build]). */
    suspend fun setHidden(channel: Channel, hidden: Boolean) {
        suspend fun mark(playlistId: Long, url: String) = (prefs.get(playlistId, CHANNEL, url) ?: LivePref(playlistId, CHANNEL, url)).copy(hidden = hidden)
        if (hidden) {
            val t = of(channel)
            val all = t?.let { x -> dao.versions(x.look).map { it.playlistId to it.streamUrl } }.orEmpty() + (channel.playlistId to channel.streamUrl)
            prefs.put(all.distinct().map { (pid, url) -> mark(pid, url) })
            t?.let { dao.remove(it.look) }
            orderCache = null
        } else {
            val raw = db.channelDao().get(channel.id) ?: channel
            val look = Tidy.read(raw.name, null, raw.tagCountry)?.look
            prefs.put(
                dao.hidden(channel.playlistId)
                    .filter { it.streamUrl == raw.streamUrl || (look != null && Tidy.read(it.name, null, it.tagCountry)?.look == look) }
                    .map { mark(it.playlistId, it.streamUrl) },
            )
        }
    }
}
