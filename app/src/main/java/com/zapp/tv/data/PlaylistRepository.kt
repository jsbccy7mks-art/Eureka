package com.zapp.tv.data

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

const val FAVORITES = -2L
const val RECENT = -3L
/** The channels you can replay past programmes on (catch-up). */
const val CATCHUP = -5L

/** "All playlists": lists that span every playlist, in place of one playlist's id. */
const val ALL_PLAYLISTS = -10L

/** The first and last playlist ids a list covers (a range, so a single playlist still uses its index). */
internal fun firstPlaylistOf(playlistId: Long): Long = if (playlistId == ALL_PLAYLISTS) 0L else playlistId

internal fun lastPlaylistOf(playlistId: Long): Long = if (playlistId == ALL_PLAYLISTS) Long.MAX_VALUE else playlistId

private const val KIND_CATEGORY = "cat"
private const val KIND_CHANNEL = "ch"

/** What a channel list shows: one playlist, and all channels, a category, favourites or recently watched. */
data class GuideInfo(val hasSource: Boolean, val programmes: Int, val updated: Long)

/** How channel lists are ordered (Settings, Live TV). */
object ChannelSort {
    const val NUMBER = 0
    const val NAME = 1
    const val OWN = 2
}

/** A category with whether you've hidden it, in your order. */
data class CategoryView(val category: Category, val hidden: Boolean)

/**
 * [playlistId] is [ALL_PLAYLISTS] for every playlist at once. [country] keeps only channels of one country
 * ("UK"); favourites and recently watched are your own lists and always show everything.
 */
data class Scope(
    val playlistId: Long,
    val categoryId: Long?,
    val country: String? = null,
    /** The Tidy list: [country] (empty for channels that don't say) and [genre] (null for all of it) instead of a category. */
    val tidy: Boolean = false,
    val genre: Tidy.Genre? = null,
) {
    /** The line in the category list this is. */
    val listId: Long? get() = if (tidy && !special) Tidy.id(country.orEmpty(), genre) else categoryId
    /** The country as a filter (none for channels that don't say). */
    val onlyCountry: String? get() = country?.ifEmpty { null }

    val favorites: Boolean get() = categoryId == FAVORITES
    val recent: Boolean get() = categoryId == RECENT
    val catchup: Boolean get() = categoryId == CATCHUP
    /** A list Axon makes up (not one of the provider's categories): can't be reordered. */
    val special: Boolean get() = favorites || recent || catchup
    /** Every playlist at once. */
    val all: Boolean get() = playlistId == ALL_PLAYLISTS
    val fromPlaylist: Long get() = firstPlaylistOf(playlistId)
    val toPlaylist: Long get() = lastPlaylistOf(playlistId)
    /** Moving channels about only makes sense inside one playlist's own list. */
    val canReorder: Boolean get() = !special && !all && !tidy
}

/** Channels in number order in one playlist come straight from an index; the other orders are sorted. */
private fun Scope.byNumber(sort: Int): Boolean = sort == ChannelSort.NUMBER && !all

private suspend fun ChannelDao.orderIn(scope: Scope, sort: Int): List<ChannelOrder> =
    if (scope.byNumber(sort)) orderByNumber(scope.playlistId, scope.categoryId, scope.country)
    else order(scope.fromPlaylist, scope.toPlaylist, scope.categoryId, scope.country, sort)

/** A replay link and the moment it actually starts from (some providers only take whole minutes). */
data class CatchupLink(val urls: List<String>, val start: Long)

/** How a provider's film or episode is written down (without the login). */
const val VOD_LINK = "axvod:"

private data class XtreamLogin(val server: String, val user: String, val pass: String)

class PlaylistRepository(
    private val db: AppDatabase,
    private val http: OkHttpClient,
    /** Where the backup guides' files are kept between updates. */
    private val guideDir: File? = null,
) {
    /** The backup guides in use (Live TV, Playlists, Backup guides), best first. */
    @Volatile var backupGuides: () -> List<GuideSource> = { emptyList() }

    /** What went wrong with a guide in the last update, in a sentence; null when all was well. */
    @Volatile var guideProblem: String? = null
        private set

    /** Each channel once, by country and subject. */
    val tidy = TidyList(db)

    private val xtream = XtreamClient(http)
    private val guideLock = Mutex()

    @Volatile
    private var activeSource: PagingSource<Int, ChannelRow>? = null

    /** The playlists' names, to say whose guide a channel uses. */
    private val names = ConcurrentHashMap<Long, String>()

    /** Decrypted Xtream logins, kept in memory only, used to build playable links. */
    private val logins = ConcurrentHashMap<Long, XtreamLogin>()

    val playlists: Flow<List<Playlist>> = db.playlistDao().observeAll()
    val channelCounts: Flow<List<PlaylistCount>> = db.channelDao().observeCounts()
    val catchupCounts: Flow<List<PlaylistCount>> = db.channelDao().observeCatchupCounts()

    suspend fun playlistsOnce(): List<Playlist> = db.playlistDao().getAll()

    fun categories(playlistId: Long): Flow<List<Category>> = db.categoryDao().observeForPlaylist(playlistId)

    /** A playlist's categories in your order, each marked if you've hidden it. */
    fun categoryViews(playlistId: Long): Flow<List<CategoryView>> =
        combine(categories(playlistId), db.livePrefDao().observe(playlistId, KIND_CATEGORY)) { cats, prefs ->
            val byRef = prefs.associateBy { it.ref }
            cats.sortedWith(compareBy<Category>({ byRef[it.remoteId]?.position ?: it.sortOrder.toDouble() }, { it.sortOrder }))
                .map { CategoryView(it, byRef[it.remoteId]?.hidden == true) }
        }

    fun categoryCounts(playlistId: Long, country: String? = null): Flow<List<CategoryCount>> =
        db.channelDao().observeCategoryCounts(playlistId, country)

    fun favoriteCount(playlistId: Long): Flow<Int> =
        db.favoriteDao().observeCount(firstPlaylistOf(playlistId), lastPlaylistOf(playlistId))

    fun catchupCount(playlistId: Long, country: String? = null): Flow<Int> =
        db.channelDao().observeCatchupCount(firstPlaylistOf(playlistId), lastPlaylistOf(playlistId), country)

    /** How many channels All channels shows in a playlist (or all of them). */
    fun shownCount(playlistId: Long, country: String? = null): Flow<Int> =
        db.channelDao().observeShownCount(firstPlaylistOf(playlistId), lastPlaylistOf(playlistId), country)

    /** Channels by country in a playlist (or all of them), for the Country list. */
    fun countryCounts(playlistId: Long): Flow<List<CountryCount>> =
        db.channelDao().observeCountryCounts(firstPlaylistOf(playlistId), lastPlaylistOf(playlistId))

    suspend fun channelCount(playlistId: Long): Int = db.channelDao().count(playlistId)

    // ------------------------------------------------------------------ channel lists

    fun channels(scope: Scope, sort: Int = ChannelSort.NUMBER): Flow<PagingData<ChannelRow>> =
        Pager(
            PagingConfig(
                pageSize = 50,
                prefetchDistance = 100,
                initialLoadSize = 100,
                enablePlaceholders = true,
                jumpThreshold = 150,
            ),
        ) {
            val now = System.currentTimeMillis()
            val dao = db.channelDao()
            val source = when {
                scope.favorites -> dao.pagedFavoriteRows(scope.fromPlaylist, scope.toPlaylist, now)
                scope.recent -> dao.pagedRecentRows(scope.fromPlaylist, scope.toPlaylist, now)
                scope.catchup -> dao.pagedCatchupRows(scope.fromPlaylist, scope.toPlaylist, scope.onlyCountry, now)
                scope.tidy -> tidy.paged(scope, sort, onNow = false)
                scope.byNumber(sort) -> dao.pagedRowsByNumber(scope.playlistId, scope.categoryId, scope.country, now)
                else -> dao.pagedRows(scope.fromPlaylist, scope.toPlaylist, scope.categoryId, scope.country, now, sort)
            }
            activeSource = source
            source
        }.flow

    /** Re-reads the visible page so "now playing" titles move on, without losing the scroll position. */
    fun refreshNowPlaying() {
        activeSource?.invalidate()
    }

    suspend fun neighbor(scope: Scope, current: Channel, forward: Boolean, sort: Int = ChannelSort.NUMBER): Channel? {
        val dao = db.channelDao()
        val step = if (forward) 1 else -1
        if (scope.special) {
            val list = when {
                scope.favorites -> dao.favoriteChannels(scope.fromPlaylist, scope.toPlaylist)
                scope.recent -> dao.recentChannels(scope.fromPlaylist, scope.toPlaylist)
                else -> dao.catchupChannels(scope.fromPlaylist, scope.toPlaylist, scope.onlyCountry)
            }
            if (list.isEmpty()) return null
            val i = list.indexOfFirst { it.streamUrl == current.streamUrl }
            if (i < 0) return list.first()
            return list[(i + step + list.size) % list.size]
        }
        if (scope.tidy) return tidy.neighbor(scope, current, step, sort)
        // In the order the list shows, without hidden channels; a hidden channel you're on moves to the first.
        val order = orderOf(scope, sort)
        if (order.isEmpty()) return null
        val i = order.indexOfFirst { it.streamUrl == current.streamUrl }
        val next = if (i < 0) order.first() else order[(i + step + order.size) % order.size]
        return dao.get(next.id)
    }

    // The order of the list being zapped through, kept for a moment (the mini guide asks several times running).
    @Volatile private var orderCache: Triple<Pair<Scope, Int>, Long, List<ChannelOrder>>? = null

    private suspend fun orderOf(scope: Scope, sort: Int): List<ChannelOrder> {
        val now = System.currentTimeMillis()
        orderCache?.let { (key, at, list) -> if (key == (scope to sort) && now - at < 3_000) return list }
        return db.channelDao().orderIn(scope, sort).also { orderCache = Triple(scope to sort, now, it) }
    }

    /** Position of a channel inside a list, or -1. */
    suspend fun indexInScope(scope: Scope, streamUrl: String, sort: Int = ChannelSort.NUMBER): Int {
        val dao = db.channelDao()
        if (scope.favorites) return dao.favoriteChannels(scope.fromPlaylist, scope.toPlaylist).indexOfFirst { it.streamUrl == streamUrl }
        if (scope.recent) return dao.recentChannels(scope.fromPlaylist, scope.toPlaylist).indexOfFirst { it.streamUrl == streamUrl }
        if (scope.catchup) return dao.catchupChannels(scope.fromPlaylist, scope.toPlaylist, scope.onlyCountry).indexOfFirst { it.streamUrl == streamUrl }
        if (scope.tidy) return tidy.indexOf(scope, streamUrl, sort)
        return dao.orderIn(scope, sort).indexOfFirst { it.streamUrl == streamUrl }
    }

    // ------------------------------------------------------------------ your own order and hidden things

    /** Hides a category (or shows it again) everywhere in Live TV. */
    suspend fun setCategoryHidden(playlistId: Long, remoteId: String, hidden: Boolean) {
        orderCache = null
        val dao = db.livePrefDao()
        val old = dao.get(playlistId, KIND_CATEGORY, remoteId)
        dao.put(listOf((old ?: LivePref(playlistId, KIND_CATEGORY, remoteId)).copy(hidden = hidden)))
    }

    /**
     * Moves a category up ([by] -1) or down (+1) among the shown ones, by swapping places with its
     * neighbour. Returns false at either end.
     */
    suspend fun moveCategory(playlistId: Long, remoteId: String, by: Int): Boolean {
        val dao = db.livePrefDao()
        val prefs = dao.all(playlistId, KIND_CATEGORY).associateBy { it.ref }
        val cats = db.categoryDao().forPlaylist(playlistId)
        fun place(c: Category) = prefs[c.remoteId]?.position ?: c.sortOrder.toDouble()
        val shown = cats.filter { prefs[it.remoteId]?.hidden != true }.sortedWith(compareBy<Category>({ place(it) }, { it.sortOrder }))
        val i = shown.indexOfFirst { it.remoteId == remoteId }
        val j = i + by
        if (i < 0 || j !in shown.indices) return false
        val a = shown[i]
        val b = shown[j]
        val (pa, pb) = swapped(place(a), place(b), by)
        dao.put(
            listOf(
                (prefs[a.remoteId] ?: LivePref(playlistId, KIND_CATEGORY, a.remoteId)).copy(position = pa),
                (prefs[b.remoteId] ?: LivePref(playlistId, KIND_CATEGORY, b.remoteId)).copy(position = pb),
            ),
        )
        return true
    }

    /** Moves a category to the top or the bottom of the shown ones. */
    suspend fun moveCategoryToEnd(playlistId: Long, remoteId: String, top: Boolean): Boolean {
        val dao = db.livePrefDao()
        val prefs = dao.all(playlistId, KIND_CATEGORY).associateBy { it.ref }
        val cats = db.categoryDao().forPlaylist(playlistId)
        fun place(c: Category) = prefs[c.remoteId]?.position ?: c.sortOrder.toDouble()
        val shown = cats.filter { prefs[it.remoteId]?.hidden != true }
        if (shown.none { it.remoteId == remoteId }) return false
        val others = shown.filter { it.remoteId != remoteId }.map { place(it) }
        if (others.isEmpty()) return false
        val at = if (top) others.min() - 1.0 else others.max() + 1.0
        dao.put(listOf((prefs[remoteId] ?: LivePref(playlistId, KIND_CATEGORY, remoteId)).copy(position = at)))
        return true
    }

    /** Puts every category back in the provider's order (hidden ones stay hidden). */
    suspend fun resetCategoryOrder(playlistId: Long) {
        val dao = db.livePrefDao()
        val kept = dao.all(playlistId, KIND_CATEGORY).filter { it.hidden }.map { it.copy(position = null) }
        dao.clear(playlistId, KIND_CATEGORY)
        if (kept.isNotEmpty()) dao.put(kept)
    }

    /** Hides a channel (or shows it again): it's left out of every list, the guide, search and zapping. */
    suspend fun setChannelHidden(channel: Channel, hidden: Boolean) {
        orderCache = null
        val dao = db.livePrefDao()
        val old = dao.get(channel.playlistId, KIND_CHANNEL, channel.streamUrl)
        dao.put(listOf((old ?: LivePref(channel.playlistId, KIND_CHANNEL, channel.streamUrl)).copy(hidden = hidden)))
    }

    fun hiddenChannels(playlistId: Long): Flow<List<Channel>> = db.channelDao().observeHidden(playlistId)

    /** The channel you watched last in a playlist (for "Start on the last channel"). */
    suspend fun lastWatched(playlistId: Long): Channel? =
        db.channelDao().recentChannels(firstPlaylistOf(playlistId), lastPlaylistOf(playlistId)).firstOrNull()

    /** Finds a channel again after a refresh gave it a new id: same playlist, same name. */
    suspend fun channelNamed(playlistId: Long, name: String): Channel? = db.channelDao().named(playlistId, name) ?: tidy.named(playlistId, name)

    /** Moves a channel up or down one place in your own order, within the list it's in. */
    suspend fun moveChannel(scope: Scope, channel: Channel, by: Int): Boolean {
        if (!scope.canReorder) return false
        orderCache = null
        val order = db.channelDao().orderIn(scope, ChannelSort.OWN)
        val i = order.indexOfFirst { it.streamUrl == channel.streamUrl }
        val j = i + by
        if (i < 0 || j !in order.indices) return false
        val a = order[i]
        val b = order[j]
        val (pa, pb) = swapped(a.position ?: a.number.toDouble(), b.position ?: b.number.toDouble(), by)
        val dao = db.livePrefDao()
        dao.put(
            listOf(
                (dao.get(scope.playlistId, KIND_CHANNEL, a.streamUrl) ?: LivePref(scope.playlistId, KIND_CHANNEL, a.streamUrl)).copy(position = pa),
                (dao.get(scope.playlistId, KIND_CHANNEL, b.streamUrl) ?: LivePref(scope.playlistId, KIND_CHANNEL, b.streamUrl)).copy(position = pb),
            ),
        )
        return true
    }

    /** Moves a channel to the top or the bottom of your own order, within the list it's in. */
    suspend fun moveChannelToEnd(scope: Scope, channel: Channel, top: Boolean): Boolean {
        if (!scope.canReorder) return false
        orderCache = null
        val order = db.channelDao().orderIn(scope, ChannelSort.OWN)
        val others = order.filter { it.streamUrl != channel.streamUrl }.map { it.position ?: it.number.toDouble() }
        if (others.isEmpty() || order.none { it.streamUrl == channel.streamUrl }) return false
        val at = if (top) others.min() - 1.0 else others.max() + 1.0
        val dao = db.livePrefDao()
        dao.put(listOf((dao.get(scope.playlistId, KIND_CHANNEL, channel.streamUrl) ?: LivePref(scope.playlistId, KIND_CHANNEL, channel.streamUrl)).copy(position = at)))
        return true
    }

    /** New places for two neighbours swapping (the moving one first), never ending up equal. */
    private fun swapped(moving: Double, other: Double, by: Int): Pair<Double, Double> =
        if (moving != other) other to moving else (if (by < 0) other - 0.001 else other + 0.001) to other

    // ------------------------------------------------------------------ guide lookups

    suspend fun searchChannels(query: String, preferPlaylist: Long): List<ChannelRow> =
        db.channelDao().searchRows(query.trim(), preferPlaylist, System.currentTimeMillis(), 60)

    suspend fun searchProgrammes(query: String): List<ProgrammeHit> =
        db.programmeDao().search(query.trim(), System.currentTimeMillis(), 40)

    suspend fun channel(id: Long): Channel? = db.channelDao().get(id)

    /**
     * Channels showing a match, from the TV guide: programmes around its start time whose title
     * mentions both teams (or one of them, when nothing mentions both).
     */
    suspend fun channelsFor(home: String?, away: String?, start: Long): List<ProgrammeHit> {
        fun short(t: String) = t.replace(Regex("\\b(FC|AFC|CF|SC|United|City)\\b", RegexOption.IGNORE_CASE), "").trim().ifBlank { t }
        val names = listOfNotNull(home, away).map { short(it) }.filter { it.length >= 3 }
        if (names.isEmpty()) return emptyList()
        val window = (start - 45 * 60_000L)..(start + 45 * 60_000L)
        val hits = names.flatMap { n -> db.programmeDao().searchBetween(n, start - 3 * 3_600_000L, start + 45 * 60_000L + 1, 80) }
            .filter { it.start in window || (it.start <= start && it.stop > start + 10 * 60_000L) }
            .distinctBy { it.channelId }
        val both = hits.filter { h -> names.all { h.title.contains(it, ignoreCase = true) } }
        return (both.ifEmpty { hits }).sortedBy { kotlin.math.abs(it.start - start) }.take(6)
    }

    /**
     * Channels showing a fight, from the TV guide. A fight night runs for hours (prelims, then the
     * main card, often in the early hours here), so this looks from two hours before the listed start
     * to seven after, for programmes that name both fighters, or one of them with UFC, boxing or
     * fight in the title, or the event itself ("UFC 335"). Closest to the listed start first.
     */
    suspend fun channelsForFight(surnames: List<String>, event: String?, start: Long): List<ProgrammeHit> {
        val from = start - 2 * 3_600_000L
        val to = start + 7 * 3_600_000L
        suspend fun search(q: String) = db.programmeDao().searchBetween(q, from, to, 80)
        val names = surnames.filter { it.length >= 3 }.distinct()
        val words = listOf("ufc", "boxing", "fight", "mma")
        val named = names.flatMap { search(it) }.distinctBy { it.programmeId }
        val both = if (names.size >= 2) named.filter { h -> names.all { h.title.contains(it, ignoreCase = true) } } else emptyList()
        val one = named.filter { h -> words.any { h.title.contains(it, ignoreCase = true) } }
        val byEvent = event?.trim()?.takeIf { it.length >= 4 }?.let { search(it) }.orEmpty()
        val picked = both.ifEmpty { (one + byEvent).distinctBy { it.programmeId } }
        return picked.sortedBy { kotlin.math.abs(it.start - start) }.distinctBy { it.channelId }.take(6)
    }

    // ------------------------------------------------------------------ sport to watch again

    suspend fun hasCatchup(): Boolean = db.channelDao().anyCatchup()

    suspend fun pastHighlights(now: Long): List<PastShow> = db.programmeDao().pastHighlights(now)

    /**
     * The whole of a match or fight that's over, from catch-up. By what the guide said was on the channels that have it;
     * failing that, on another version of a channel it was found on ([seen]), which may have catch-up where that one doesn't.
     */
    suspend fun wholeOf(e: SportEvent, seen: List<ProgrammeHit>, now: Long): SportReplay? {
        if (!e.timed) return null
        val shows = if (e.fight) {
            val pair = if (e.home != null && e.away != null) e.home to e.away else Sports.fighters(e.title)
            val name = listOfNotNull(pair?.first, pair?.second).mapNotNull { Sports.surname(it) }.firstOrNull()
            val event = Sports.fightEventName(e.title)?.trim()?.takeIf { it.length >= 5 && it.any(Char::isDigit) }
            if (name == null && event == null) emptyList()
            else db.programmeDao().pastBetween(e.start - 2 * HOUR, e.start + 5 * HOUR, HOUR, name ?: event!!, event.orEmpty(), now)
        } else {
            // On at kick-off and for most of an hour after it.
            db.programmeDao().pastBetween(e.start + 50 * 60_000L, e.start + 15 * 60_000L, 45 * 60_000L, "", "", now)
        }
        Highlights.whole(shows, e, now)?.let { return it }
        for (h in seen) {
            if (h.stop > now) continue
            val look = db.tidyDao().byId(h.channelId)?.look ?: continue
            val c = (db.channelDao().get(h.channelId)?.takeIf { it.catchupDays > 0 } ?: db.tidyDao().withCatchup(look))?.takeIf { canCatchUp(it, h.start, h.stop, now) } ?: continue
            val show = PastShow(h.programmeId, c.playlistId, c.epgId.orEmpty(), h.title, null, h.start, h.stop, h.icon, c.id, db.tidyDao().byId(c.id)?.name ?: c.name, c.tagCountry, 0)
            return SportReplay(if (!e.fight) "football" else e.league.orEmpty().lowercase(), e.league ?: e.sport, e.title, null, e, false, show)
        }
        return null
    }

    /** Guide channels: everything in the list, or only channels with a programme on now. */
    fun guideChannels(scope: Scope, liveOnly: Boolean, sort: Int = ChannelSort.NUMBER): Flow<PagingData<ChannelRow>> {
        if (!liveOnly || scope.special) return channels(scope, sort)
        if (scope.tidy) {
            return Pager(PagingConfig(pageSize = 50, prefetchDistance = 50, initialLoadSize = 100, enablePlaceholders = true, jumpThreshold = 150)) {
                tidy.paged(scope, sort, onNow = true)
            }.flow
        }
        return Pager(
            PagingConfig(pageSize = 50, prefetchDistance = 50, initialLoadSize = 100, enablePlaceholders = true, jumpThreshold = 150),
        ) {
            db.channelDao().pagedOnNowRows(scope.fromPlaylist, scope.toPlaylist, scope.categoryId, scope.country, System.currentTimeMillis(), sort)
        }.flow
    }

    /** What the guide has for a playlist, so screens can explain an empty guide. */
    suspend fun guideInfo(playlistId: Long): GuideInfo {
        if (playlistId == ALL_PLAYLISTS) {
            val all = db.playlistDao().getAll().map { guideInfo(it.id) }
            return GuideInfo(hasSource = all.any { it.hasSource }, programmes = all.sumOf { it.programmes }, updated = all.maxOfOrNull { it.updated } ?: 0)
        }
        val p = db.playlistDao().get(playlistId) ?: return GuideInfo(hasSource = false, programmes = 0, updated = 0)
        return GuideInfo(
            hasSource = guideUrlFor(p) != null || backupGuides().isNotEmpty() || db.playlistDao().getAll().any { it.id != p.id && guideUrlFor(it) != null },
            programmes = db.programmeDao().count(playlistId),
            updated = p.epgUpdated,
        )
    }

    suspend fun setGuideUrl(playlistId: Long, url: String) {
        val trimmed = url.trim()
        db.playlistDao().setEpgUrl(playlistId, if (trimmed.isEmpty()) null else Secrets.encrypt(withScheme(trimmed)))
    }

    suspend fun guideUrlShown(playlistId: Long): String =
        db.playlistDao().get(playlistId)?.epgUrl?.let { Secrets.decrypt(it) }.orEmpty()

    suspend fun nowNext(channel: Channel): List<Programme> {
        val epgId = channel.epgId?.takeIf { it.isNotBlank() } ?: return emptyList()
        return db.programmeDao().upcoming(channel.playlistId, epgId, System.currentTimeMillis(), 4)
    }

    suspend fun programmes(playlistId: Long, epgId: String, from: Long, to: Long): List<Programme> =
        db.programmeDao().range(playlistId, epgId, from, to)

    /** A channel's programmes for the guide. With catch-up, times no guide covers are there too, hour by hour. */
    suspend fun guideProgrammes(channel: Channel, from: Long, to: Long): List<Programme> {
        val list = channel.epgId?.takeIf { it.isNotBlank() }?.let { db.programmeDao().range(channel.playlistId, it, from, to) }.orEmpty()
        val now = System.currentTimeMillis()
        val days = if (canCatchUp(channel, now - 2 * HOUR, now - HOUR, now)) channel.catchupDays else 0
        return CatchupGaps.fill(list, channel.playlistId, channel.name, days, from, to, now)
    }

    // ------------------------------------------------------------------ favourites

    suspend fun isFavorite(channel: Channel): Boolean =
        db.favoriteDao().exists(channel.playlistId, channel.streamUrl)

    /** Returns true when the channel is now a favourite. */
    suspend fun toggleFavorite(channel: Channel): Boolean {
        val dao = db.favoriteDao()
        return if (dao.exists(channel.playlistId, channel.streamUrl)) {
            dao.delete(channel.playlistId, channel.streamUrl)
            false
        } else {
            dao.insert(
                Favorite(
                    playlistId = channel.playlistId,
                    streamUrl = channel.streamUrl,
                    name = channel.name,
                    addedAt = System.currentTimeMillis(),
                ),
            )
            true
        }
    }

    // ------------------------------------------------------------------ playing

    /** Turns a stored link into one the player can open. Xtream logins are only added here. */
    fun playableUrl(channel: Channel): String {
        val url = channel.streamUrl
        if (!url.startsWith("xt:")) return url
        val login = logins[channel.playlistId] ?: return url
        return xtream.livePrefix(login.server, login.user, login.pass) + url.removePrefix("xt:")
    }

    // ---- films and series (see [VodLibrary]). Their links are kept as "axvod:m:<playlist>:<id>.mp4"; the login is
    // only added when one is played.

    fun vodUrl(url: String): String {
        if (!url.startsWith(VOD_LINK)) return url
        val (kind, playlist, file) = url.removePrefix(VOD_LINK).split(':', limit = 3).takeIf { it.size == 3 } ?: return url
        val login = playlist.toLongOrNull()?.let { logins[it] } ?: return url
        return xtream.titlePrefix(login.server, login.user, login.pass, series = kind == "s") + file
    }

    private suspend fun loginOf(playlistId: Long): XtreamLogin {
        logins[playlistId]?.let { return it }
        cacheLogins(playlistsOnce())
        return logins[playlistId] ?: error("The saved login can't be read.")
    }

    internal suspend fun vodCategories(playlistId: Long, series: Boolean): List<XtreamClient.XtreamCategory> =
        loginOf(playlistId).let { xtream.titleCategories(it.server, it.user, it.pass, series) }

    internal suspend fun vodTitles(playlistId: Long, series: Boolean, each: (XtreamClient.XtreamTitle) -> Unit) =
        loginOf(playlistId).let { xtream.titles(it.server, it.user, it.pass, series, each) }

    internal suspend fun vodInfo(playlistId: Long, series: Boolean, id: Long): org.json.JSONObject? =
        loginOf(playlistId).let { xtream.titleInfo(it.server, it.user, it.pass, series, id) }

    /**
     * Whether this programme can be replayed on its channel: it has started (so the one on now can be
     * watched from its start) and is within the days the provider keeps.
     */
    fun canCatchUp(channel: Channel, start: Long, stop: Long, now: Long = System.currentTimeMillis()): Boolean =
        channel.catchupDays > 0 && start < now - 60_000 && stop > now - channel.catchupDays * 86_400_000L &&
            (channel.streamUrl.startsWith("xt:") || channel.catchupSource != null)

    // The provider's time zone, per Xtream login (catch-up links are written in it).
    private val serverZones = ConcurrentHashMap<Long, java.util.TimeZone>()

    private suspend fun serverZone(playlistId: Long): java.util.TimeZone = serverZones[playlistId] ?: withContext(Dispatchers.IO) {
        val login = logins[playlistId]
        val tz = login?.let { runCatching { xtream.serverTimeZone(it.server, it.user, it.pass) }.getOrNull() } ?: java.util.TimeZone.getDefault()
        if (login != null) serverZones[playlistId] = tz
        tz
    }

    /**
     * The replay links for [channel] from [start] to [stop] (wall-clock): the usual one first, then
     * the provider's other form where there is one, tried in turn if the first won't play.
     */
    suspend fun catchupLinks(channel: Channel, start: Long, stop: Long): CatchupLink? {
        val url = channel.streamUrl
        val source = channel.catchupSource
        if (url.startsWith("xt:") || source == "xc") {
            // Xtream: whole minutes, written in the provider's own time zone.
            val at = start / 60_000 * 60_000
            val minutes = ((stop - at + 59_999) / 60_000).coerceAtLeast(1)
            val (server, user, pass, id) = if (url.startsWith("xt:")) {
                val login = logins[channel.playlistId] ?: return null
                listOf(login.server, login.user, login.pass, url.removePrefix("xt:").substringBefore('.'))
            } else {
                xtreamParts(url) ?: return null
            }
            val zone = if (url.startsWith("xt:")) serverZone(channel.playlistId) else java.util.TimeZone.getDefault()
            val stamp = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.US).apply { timeZone = zone }.format(at)
            val u = android.net.Uri.encode(user)
            val p = android.net.Uri.encode(pass)
            return CatchupLink(
                listOf(
                    "$server/timeshift/$u/$p/$minutes/$stamp/$id.ts",
                    "$server/streaming/timeshift.php?username=$u&password=$p&stream=$id&start=$stamp&duration=$minutes",
                ),
                at,
            )
        }
        source ?: return null
        if (source == "flussonic") {
            val s = start / 1000
            val d = ((stop - start) / 1000).coerceAtLeast(60)
            val base = url.substringBeforeLast('/')
            val last = url.substringAfterLast('/').substringBefore('?')
            val links = when {
                last == "mpegts" -> listOf("$base/timeshift_abs-$s.ts")
                last.endsWith(".m3u8") -> listOf("$base/${last.removeSuffix(".m3u8")}-$s-$d.m3u8", "$base/archive-$s-$d.m3u8")
                else -> listOf("$base/archive-$s-$d.m3u8")
            }
            return CatchupLink(links, start)
        }
        val template = if (source.startsWith("append:")) {
            // "?utc=…" added to a link that already has a "?" joins with "&".
            val add = source.removePrefix("append:")
            url + if (add.startsWith("?") && url.contains('?')) "&" + add.drop(1) else add
        } else {
            source
        }
        return CatchupLink(listOf(fillCatchup(template, start, stop)), start)
    }

    /** Server, user, password and stream id from an Xtream-style live link in an M3U playlist. */
    private fun xtreamParts(url: String): List<String>? {
        val m = Regex("""^(https?://[^/]+)/(?:live/)?([^/]+)/([^/]+)/(\d+)(?:\.\w+)?$""").find(url) ?: return null
        return listOf(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
    }

    /**
     * Fills a catch-up link template's time placeholders: {utc} {start} \${start} {utcend} {end}
     * {lutc} {duration} {offset} and the date parts {Y} {m} {d} {H} {M} {S}, plus Kodi's formatted
     * forms like {utc:Y-m-d H:M:S}, \${start:...}, {utcend:...} and {duration:60} (in minutes).
     */
    private fun fillCatchup(template: String, start: Long, stop: Long): String {
        val now = System.currentTimeMillis()
        fun parts(t: Long, fmt: String): String {
            val c = java.util.Calendar.getInstance().apply { timeInMillis = t }
            fun two(n: Int) = n.toString().padStart(2, '0')
            val b = StringBuilder()
            for (ch in fmt) b.append(
                when (ch) {
                    'Y' -> c.get(java.util.Calendar.YEAR).toString()
                    'm' -> two(c.get(java.util.Calendar.MONTH) + 1)
                    'd' -> two(c.get(java.util.Calendar.DAY_OF_MONTH))
                    'H' -> two(c.get(java.util.Calendar.HOUR_OF_DAY))
                    'M' -> two(c.get(java.util.Calendar.MINUTE))
                    'S' -> two(c.get(java.util.Calendar.SECOND))
                    else -> ch.toString()
                },
            )
            return b.toString()
        }
        var out = template
        // Formatted forms first: {utc:fmt}, ${start:fmt}, {utcend:fmt}, ${end:fmt}, {lutc:fmt}, {duration:n}.
        out = Regex("""\$?\{(utc|start|utcend|end|lutc|timestamp|now):([^}]+)}""").replace(out) { m ->
            val t = when (m.groupValues[1]) {
                "utc", "start" -> start
                "utcend", "end" -> stop
                else -> now
            }
            parts(t, m.groupValues[2])
        }
        out = Regex("""\$?\{duration:(\d+)}""").replace(out) { m -> ((stop - start) / 1000 / (m.groupValues[1].toLongOrNull() ?: 1).coerceAtLeast(1)).toString() }
        val s = (start / 1000).toString()
        val e = (stop / 1000).toString()
        val n = (now / 1000).toString()
        return out
            .replace("\${start}", s).replace("{utc}", s).replace("{start}", s)
            .replace("\${end}", e).replace("{utcend}", e).replace("{end}", e)
            .replace("\${timestamp}", n).replace("{lutc}", n).replace("{now}", n)
            .replace("\${duration}", ((stop - start) / 1000).toString()).replace("{duration}", ((stop - start) / 1000).toString())
            .replace("\${offset}", ((now - start) / 1000).toString()).replace("{offset}", ((now - start) / 1000).toString())
            .replace("{Y}", parts(start, "Y")).replace("{m}", parts(start, "m")).replace("{d}", parts(start, "d"))
            .replace("{H}", parts(start, "H")).replace("{M}", parts(start, "M")).replace("{S}", parts(start, "S"))
    }

    /** The programme on [channel] at [at] (wall-clock), from the guide. */
    suspend fun programmeAt(channel: Channel, at: Long): Programme? {
        val epgId = channel.epgId?.takeIf { it.isNotBlank() } ?: return null
        return db.programmeDao().range(channel.playlistId, epgId, at - 6 * 3_600_000L, at + 1).lastOrNull { it.start <= at && it.stop > at }
    }

    /** The programme after [p] on [channel], from the guide. */
    suspend fun programmeAfter(channel: Channel, p: Programme): Programme? {
        return guideProgrammes(channel, p.stop - 60_000, p.stop + 12 * 3_600_000L).firstOrNull { it.start >= p.stop - 60_000 && it.start > p.start }
    }

    /** Keeps the in-memory login cache in step with the database. */
    fun cacheLogins(playlists: List<Playlist>) {
        val ids = HashSet<Long>()
        for (p in playlists) {
            names[p.id] = p.name
            if (p.type != TYPE_XTREAM) continue
            ids.add(p.id)
            logins[p.id] = XtreamLogin(p.url, Secrets.decrypt(p.username).orEmpty(), Secrets.decrypt(p.password).orEmpty())
        }
        logins.keys.retainAll(ids)
    }

    suspend fun recordWatched(channel: Channel) {
        db.recentDao().upsert(
            RecentChannel(
                playlistId = channel.playlistId,
                streamUrl = channel.streamUrl,
                name = channel.name,
                logo = channel.logo,
                watchedAt = System.currentTimeMillis(),
            ),
        )
        db.recentDao().trim(40)
    }

    fun recentRows(now: Long, limit: Int): Flow<List<ChannelRow>> = db.channelDao().observeRecentRows(now, limit)

    fun favoriteRows(now: Long, limit: Int): Flow<List<ChannelRow>> = db.channelDao().observeFavoriteRows(now, limit)

    fun onNowRows(playlistId: Long, now: Long, limit: Int): Flow<List<ChannelRow>> =
        db.channelDao().observeOnNowRows(firstPlaylistOf(playlistId), lastPlaylistOf(playlistId), now, limit)

    // ------------------------------------------------------------------ channel tags

    /** This channel with its country worked out from its name and group. */
    private fun Channel.tagged(group: String?): Channel =
        copy(tagCountry = ChannelTags.country(name, group), tagVersion = ChannelTags.VERSION)

    /**
     * Reads the name and group of channels stored before the tags existed (or under older rules) and
     * tags them. Runs in the background after an update; once it's done there's nothing left to do.
     */
    suspend fun tagChannels() = withContext(Dispatchers.IO) {
        val dao = db.channelDao()
        while (true) {
            val batch = dao.untagged(ChannelTags.VERSION, 4_000)
            if (batch.isEmpty()) break
            db.withTransaction {
                for (c in batch) {
                    dao.setCountry(c.id, ChannelTags.country(c.name, c.groupName), ChannelTags.VERSION)
                }
            }
        }
    }

    // ------------------------------------------------------------------ one-time upgrade

    /**
     * Brings data from older versions up to date without losing anything:
     * encrypts stored logins and replaces logins inside Xtream links with short tokens.
     * Safe to run on every start; it only changes what still needs changing.
     */
    suspend fun upgradeStoredData() = withContext(Dispatchers.IO) {
        for (p in db.playlistDao().getAll()) {
            try {
                if (p.type == TYPE_XTREAM) {
                    val user = Secrets.decrypt(p.username).orEmpty()
                    val pass = Secrets.decrypt(p.password).orEmpty()
                    if (user.isNotEmpty() || pass.isNotEmpty()) {
                        val prefix = xtream.livePrefix(p.url, user, pass)
                        db.withTransaction {
                            db.channelDao().tokenizeStreams(p.id, prefix)
                            db.favoriteDao().tokenizeStreams(p.id, prefix)
                            db.recentDao().tokenizeStreams(p.id, prefix)
                        }
                    }
                    if (!Secrets.isEncrypted(p.username) || !Secrets.isEncrypted(p.password)) {
                        db.playlistDao().update(
                            p.copy(username = Secrets.encrypt(p.username), password = Secrets.encrypt(p.password), epgUrl = Secrets.encrypt(p.epgUrl)),
                        )
                    }
                } else if (!Secrets.isEncrypted(p.url) || (p.epgUrl != null && !Secrets.isEncrypted(p.epgUrl))) {
                    db.playlistDao().update(p.copy(url = Secrets.encrypt(p.url) ?: p.url, epgUrl = Secrets.encrypt(p.epgUrl)))
                }
            } catch (e: Exception) {
                // Leave this playlist as it was; it still works with plain values.
            }
        }
    }

    // ------------------------------------------------------------------ adding playlists

    suspend fun addXtream(
        name: String,
        server: String,
        user: String,
        pass: String,
        format: String,
        epgUrl: String?,
    ): Long = withContext(Dispatchers.IO) {
        val normalized = xtream.normalizeServer(server)
        xtream.authenticate(normalized, user.trim(), pass.trim())
        val playlist = Playlist(
            name = name.trim().ifBlank { hostName(normalized) ?: "Xtream playlist" },
            type = TYPE_XTREAM,
            url = normalized,
            username = Secrets.encrypt(user.trim()),
            password = Secrets.encrypt(pass.trim()),
            format = if (format == "m3u8") "m3u8" else "ts",
            epgUrl = Secrets.encrypt(epgUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { withScheme(it) }),
        )
        val id = db.playlistDao().insert(playlist)
        try {
            importXtream(playlist.copy(id = id))
        } catch (e: Exception) {
            db.playlistDao().delete(id)
            throw e
        }
        id
    }

    suspend fun addM3u(name: String, url: String, epgUrl: String?): Long = withContext(Dispatchers.IO) {
        val cleaned = withScheme(url.trim())
        val playlist = Playlist(
            name = name.trim().ifBlank { hostName(cleaned) ?: "M3U playlist" },
            type = TYPE_M3U,
            url = Secrets.encrypt(cleaned) ?: cleaned,
            epgUrl = Secrets.encrypt(epgUrl?.trim()?.takeIf { it.isNotEmpty() }?.let { withScheme(it) }),
        )
        val id = db.playlistDao().insert(playlist)
        try {
            importM3u(playlist.copy(id = id))
        } catch (e: Exception) {
            db.playlistDao().delete(id)
            throw e
        }
        id
    }

    /**
     * Changes a playlist you already have; anything null or blank stays as it is. A new address or login is tried
     * first, and the channels fetched with it, so a mistake leaves the playlist working as before. Favourites, hidden
     * channels and chosen guides stay with it.
     */
    suspend fun edit(playlistId: Long, name: String?, server: String?, user: String?, pass: String?, link: String?) = withContext(Dispatchers.IO) {
        fun String?.given() = this?.trim()?.takeIf { it.isNotEmpty() }
        val p = db.playlistDao().get(playlistId) ?: error("That playlist isn't on the TV any more.")
        val named = p.copy(name = name.given() ?: p.name)
        if (p.type == TYPE_XTREAM) {
            val oldUser = Secrets.decrypt(p.username).orEmpty()
            val oldPass = Secrets.decrypt(p.password).orEmpty()
            val newServer = server.given()?.let { xtream.normalizeServer(it) } ?: p.url
            val newUser = user.given() ?: oldUser
            val newPass = pass.given() ?: oldPass
            if (newServer != p.url || newUser != oldUser || newPass != oldPass) {
                xtream.authenticate(newServer, newUser, newPass)
                try {
                    importXtream(named.copy(url = newServer, username = Secrets.encrypt(newUser), password = Secrets.encrypt(newPass)))
                } catch (e: Exception) {
                    // The channels still on the TV play with the login they came with.
                    logins[p.id] = XtreamLogin(p.url, oldUser, oldPass)
                    throw e
                }
                return@withContext
            }
        } else {
            val newLink = link.given()?.let { withScheme(it) }
            if (newLink != null && newLink != Secrets.decrypt(p.url)) {
                importM3u(named.copy(url = Secrets.encrypt(newLink) ?: newLink))
                return@withContext
            }
        }
        if (named.name != p.name) db.playlistDao().update(named)
    }

    /** Where a playlist's guide link of your own goes to ("example.com"), never the link itself. Null when there is none. */
    fun guideHost(p: Playlist): String? =
        Secrets.decrypt(p.epgUrl)?.takeIf { it.isNotBlank() }?.let { BackupGuides.linkName(it) }

    /**
     * Loads a playlist's channels again. [byItself]: nobody asked for it just now, so a list that has suddenly lost most
     * of its channels (the provider having a bad moment) is turned down rather than put in place of a good one.
     */
    suspend fun refresh(playlistId: Long, byItself: Boolean = false) {
        withContext(Dispatchers.IO) {
            val p = db.playlistDao().get(playlistId) ?: return@withContext
            val least = if (byItself) db.channelDao().count(playlistId) / 2 else 0
            if (p.type == TYPE_XTREAM) importXtream(p, least) else importM3u(p, least)
        }
    }

    suspend fun delete(playlistId: Long) {
        withContext(Dispatchers.IO) {
            logins.remove(playlistId)
            db.withTransaction {
                db.programmeDao().deleteForPlaylist(playlistId)
                db.programmeDao().clearStaging(playlistId)
                db.favoriteDao().deleteForPlaylist(playlistId)
                db.recentDao().deleteForPlaylist(playlistId)
                db.livePrefDao().deleteForPlaylist(playlistId)
                db.guideMapDao().deleteForPlaylist(playlistId)
                db.guideMapDao().clearChannels(ownSource(playlistId))
                db.playlistDao().delete(playlistId) // categories and channels cascade
            }
        }
        tidy.build()
    }

    private fun withScheme(s: String): String =
        if (s.startsWith("http://", true) || s.startsWith("https://", true)) s else "http://$s"

    private fun hostName(url: String): String? =
        url.substringAfter("://").substringBefore('/').substringBefore(':').takeIf { it.isNotBlank() }

    // ------------------------------------------------------------------ importing channels

    private suspend fun importXtream(p: Playlist, least: Int = 0) {
        val server = p.url
        val user = Secrets.decrypt(p.username).orEmpty()
        val pass = Secrets.decrypt(p.password).orEmpty()
        if (user.isEmpty() || pass.isEmpty()) error("The saved login can't be read. Remove this playlist and add it again.")
        logins[p.id] = XtreamLogin(server, user, pass)
        serverZones.remove(p.id) // read again (the provider may have moved)

        // Download first, replace afterwards, so a failed refresh never wipes a working playlist.
        val cats = xtream.liveCategories(server, user, pass)
        val streams = xtream.liveStreams(server, user, pass)
        if (streams.isEmpty()) error("This account has no live channels.")
        if (streams.size < least) error("The provider sent only part of its channels.")

        val categoryEntities = cats.mapIndexed { i, c ->
            Category(playlistId = p.id, remoteId = c.id, name = c.name.ifBlank { "Other" }, sortOrder = i)
        }
        val groupByRemote = cats.associate { it.id to it.name }
        tidy.prepare(streams.map { s -> s.name.ifBlank { "Channel ${s.id}" } to s.categoryId?.let { groupByRemote[it] } }, p.id)
        val guides = db.guideMapDao().all(p.id).associateBy { it.streamUrl }

        db.withTransaction {
            db.channelDao().deleteForPlaylist(p.id)
            db.categoryDao().deleteForPlaylist(p.id)

            val ids = db.categoryDao().insertAll(categoryEntities)
            val categoryIdByRemote = HashMap<String, Long>()
            cats.forEachIndexed { i, c -> categoryIdByRemote[c.id] = ids[i] }

            streams.chunked(1000).forEachIndexed { chunkIndex, chunk ->
                val rows = chunk.mapIndexed { i, s ->
                    Channel(
                        playlistId = p.id,
                        categoryId = s.categoryId?.let { categoryIdByRemote[it] },
                        number = chunkIndex * 1000 + i + 1,
                        name = s.name.ifBlank { "Channel ${s.id}" },
                        logo = s.icon?.takeIf { it.isNotBlank() },
                        streamUrl = "xt:${s.id}.${p.format}",
                        epgId = guides["xt:${s.id}.${p.format}"]?.key ?: s.epgId?.takeIf { it.isNotBlank() },
                        ownEpgId = s.epgId?.takeIf { it.isNotBlank() },
                        catchupDays = s.archiveDays,
                    ).tagged(s.categoryId?.let { groupByRemote[it] })
                }
                db.channelDao().insertAll(rows)
            }

            db.playlistDao().update(p.copy(lastUpdated = System.currentTimeMillis()))
            tidy.store()
        }
        tidy.done()
    }

    private suspend fun importM3u(p: Playlist, least: Int = 0) {
        val link = Secrets.decrypt(p.url).orEmpty()
        if (link.isEmpty()) error("The saved playlist link can't be read. Remove this playlist and add it again.")
        val request = Request.Builder().url(link).header("User-Agent", USER_AGENT).build()
        val result = http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("The server answered with HTTP ${response.code}.")
            val body = response.body ?: error("The server sent an empty answer.")
            body.charStream().buffered().use { M3uParser.parse(it) }
        }
        if (result.channels.isEmpty()) error("No channels found. Check that the link is an M3U playlist.")
        if (result.channels.size < least) error("The provider sent only part of its channels.")

        val guides = db.guideMapDao().all(p.id).associateBy { it.streamUrl }

        fun ParsedChannel.groupName(): String = group ?: "Uncategorized"

        tidy.prepare(result.channels.map { it.name to it.groupName() }, p.id)
        val groups = result.channels.map { it.groupName() }.distinct()
        val categoryEntities = groups.mapIndexed { i, g ->
            Category(playlistId = p.id, remoteId = g, name = g, sortOrder = i)
        }

        db.withTransaction {
            db.channelDao().deleteForPlaylist(p.id)
            db.categoryDao().deleteForPlaylist(p.id)

            val ids = db.categoryDao().insertAll(categoryEntities)
            val categoryIdByGroup = HashMap<String, Long>()
            groups.forEachIndexed { i, g -> categoryIdByGroup[g] = ids[i] }

            result.channels.chunked(1000).forEachIndexed { chunkIndex, chunk ->
                val rows = chunk.mapIndexed { i, c ->
                    Channel(
                        playlistId = p.id,
                        categoryId = categoryIdByGroup[c.groupName()],
                        number = chunkIndex * 1000 + i + 1,
                        name = c.name,
                        logo = c.logo,
                        streamUrl = c.url,
                        epgId = guides[c.url]?.key ?: c.epgId,
                        ownEpgId = c.epgId,
                        catchupDays = c.catchupDays,
                        catchupSource = c.catchupSource,
                    ).tagged(c.group)
                }
                db.channelDao().insertAll(rows)
            }

            db.playlistDao().update(
                p.copy(
                    epgUrl = p.epgUrl?.takeIf { it.isNotBlank() } ?: Secrets.encrypt(result.epgUrl),
                    lastUpdated = System.currentTimeMillis(),
                ),
            )
            tidy.store()
        }
        tidy.done()
    }

    // ------------------------------------------------------------------ TV guide

    private fun guideUrlFor(p: Playlist): String? {
        Secrets.decrypt(p.epgUrl)?.takeIf { it.isNotBlank() }?.let { return it }
        if (p.type == TYPE_XTREAM) {
            return xtream.epgUrl(p.url, Secrets.decrypt(p.username).orEmpty(), Secrets.decrypt(p.password).orEmpty())
        }
        return null
    }

    fun hasGuideSource(p: Playlist): Boolean = guideUrlFor(p) != null

    /** The playlist's own guide, in the list of guide channels to choose from. */
    private fun ownSource(playlistId: Long) = "${BackupGuides.OWN}:$playlistId"

    private fun openOwnGuide(url: String): InputStream {
        val response = http.newCall(Request.Builder().url(url).header("User-Agent", USER_AGENT).build()).execute()
        if (!response.isSuccessful) {
            response.close()
            error("The guide server answered with HTTP ${response.code}.")
        }
        val body = response.body ?: error("The guide server sent an empty answer.")
        return BackupGuides.unzipped(body.byteStream())
    }

    /** Reading a big guide is long, heavy work: at background priority, so the screen keeps up. */
    private inline fun <T> quietly(block: () -> T): T {
        val priority = android.os.Process.getThreadPriority(0)
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
        try {
            return block()
        } finally {
            android.os.Process.setThreadPriority(priority)
        }
    }

    /** One playlist's guide while it's being put together. */
    private class Making(val p: Playlist, val channels: List<GuideRow>, before: List<GuideMap>, looks: List<TidyLook>, val now: Long) {
        /** Which channel each one is in the Tidy list, for those whose country is known. "BBC 1 4K" and "BBC ONE YK LI" are both BBC One. */
        val looks: Map<Long, String> = looks.filter { !it.look.startsWith("?") }.associate { it.id to it.look }
        val spots: Map<Long, Int> = looks.associate { it.id to it.spot }

        /** Guides with holes that another guide for the channel couldn't be fitted to: their times are different. */
        val unsure = LinkedHashSet<String>()

        val byHand = before.filter { it.byHand }.associateBy { it.streamUrl }
        val old = before.filter { !it.byHand }.associateBy { it.streamUrl }

        /** Channels without a guide id, found in the playlist's own guide by name, and the ones found in other guides. */
        val namedHere = HashMap<Long, String>()
        val found = HashMap<Long, GuideMap>()

        /** By what programmes are stored under: when there's something on, what was filled in from elsewhere, and the channels using it. */
        val covers = HashMap<String, Cover>()
        val filled = HashMap<String, Cover>()
        val users = LinkedHashMap<String, MutableList<GuideRow>>()

        /** Channels with catch-up keep their past programmes for as long as the provider does. */
        val back = HashMap<String, Int>()
        var total = 0
        var problem: String? = null
        var ownError: Exception? = null

        fun own(c: GuideRow): String? = (c.ownEpgId ?: c.epgId?.takeIf { !it.startsWith("g|") })?.takeIf { it.isNotBlank() }

        fun keeps(key: String, c: GuideRow) {
            if (c.catchupDays > 0) back[key] = maxOf(back[key] ?: 0, c.catchupDays)
        }

        /** The channel of the playlist's own guide that [c] uses; null when it has none, or you chose it another guide. */
        fun ownInUse(c: GuideRow): String? {
            val hand = byHand[c.streamUrl] ?: return own(c) ?: namedHere[c.id]
            return hand.guideId.takeIf { hand.source == BackupGuides.OWN && hand.shift == 0 }
        }

        fun holes(key: String): List<Span> = covers[key]?.holes(now).orEmpty()

        fun trouble(what: String) {
            problem = listOfNotNull(problem, what).joinToString(". ")
        }
    }

    /**
     * Takes programmes to the staging table (or to [into]), a couple of thousand at a time. Under a key in [holes] only
     * the parts that fall in those are kept: the guide that's there stays as it is.
     */
    private inner class Stager(
        private val playlistId: Long,
        private val now: Long,
        private val making: Making? = null,
        private val holes: Map<String, List<Span>> = emptyMap(),
        /** Days of past programmes to keep for what's stored under a key (channels with catch-up). */
        private val days: (key: String) -> Int = { 0 },
        private val into: (List<StagedProgramme>) -> Unit = { db.programmeDao().insertStagingBlocking(it) },
    ) {
        val to = now + 48 * HOUR
        private val batch = ArrayList<StagedProgramme>(2000)
        var total = 0
            private set

        fun from(key: String): Long = minOf(now - 3 * HOUR, CatchupGaps.oldest(days(key), now))

        fun add(key: String, start: Long, stop: Long, title: String, description: String?, icon: String?) {
            if (stop <= from(key) || start >= to) return
            val says = !GuideMatch.nothing(title, description)
            fun row(a: Long, b: Long) {
                batch.add(StagedProgramme(playlistId = playlistId, channelEpgId = key, start = a, stop = b, title = if (says) title.ifBlank { "Untitled" } else GuideMatch.NOTHING, description = description, icon = icon))
            }
            val gaps = holes[key]
            if (gaps == null) {
                if (says) making?.covers?.getOrPut(key) { Cover() }?.add(start, stop)
                row(start, stop)
            } else if (says) {
                for (s in Cover.pieces(gaps, start, stop)) {
                    making?.covers?.getOrPut(key) { Cover() }?.add(s.start, s.stop)
                    making?.filled?.getOrPut(key) { Cover() }?.add(s.start, s.stop)
                    row(s.start, s.stop)
                }
            }
            if (batch.size >= 2000) flush()
        }

        fun flush() {
            if (batch.isEmpty()) return
            into(ArrayList(batch))
            total += batch.size
            batch.clear()
        }
    }

    /**
     * Reads the programmes of the guide channels in [targets] (lower-case id to what to store it under, and how many
     * minutes to move it) from a guide file. Returns how many there were.
     */
    private fun readProgrammes(
        input: InputStream,
        targets: Map<String, List<Pair<String, Int>>>,
        stager: Stager,
        onChannel: (id: String, names: List<String>) -> Unit = { _, _ -> },
    ): Int {
        val from = System.currentTimeMillis() - 3 * HOUR
        // Moved times can come from a little outside the usual two days.
        val most = furthest(targets)
        input.use {
            EpgParser.parse(
                input = it,
                onChannel = onChannel,
                wanted = { channel, start, stop -> start < stager.to + most && targets[channel.lowercase()].let { l -> l != null && (stop > from - most || l.any { t -> stop > stager.from(t.first) - most }) } },
                onProgramme = { channel, start, stop, title, description, icon ->
                    targets[channel.lowercase()]?.forEach { (key, shift) -> stager.add(key, start + shift * 60_000L, stop + shift * 60_000L, title, description, icon) }
                },
            )
        }
        stager.flush()
        return stager.total
    }

    private fun furthest(targets: Map<String, List<Pair<String, Int>>>): Long =
        targets.values.maxOfOrNull { l -> l.maxOfOrNull { kotlin.math.abs(it.second) } ?: 0 }?.times(60_000L) ?: 0L

    /** What to take from one guide: the channel ids there with where each goes, and the guides that only have holes filled. */
    private class Plan(val targets: Map<String, List<Pair<String, Int>>>, val holes: Map<String, List<Span>>, val whole: List<Pair<String, GuideRow>>)

    /**
     * Works out what [w] can use of the guide called [source]: all of a channel for the ones in [here], which have
     * nothing, and the missing hours for those whose guide has holes in it. [find] looks a channel up there, and [starts]
     * has when each of its channels' programmes begin: hours are only added from a guide that keeps the same times. The
     * [last] time round there's no such guide to be had: one with other times may then follow on where the channel's own
     * stops, as it would at the next update anyway.
     */
    private fun plan(
        w: Making,
        source: String,
        here: List<GuideRow>,
        picked: List<GuideMap>,
        starts: Map<String, Minutes>,
        id: (String) -> String,
        fits: (GuideRow) -> Boolean,
        last: Boolean,
        keys: Collection<String> = w.users.keys,
        find: (GuideRow) -> GuideMatch.Found?,
    ): Plan {
        val targets = HashMap<String, MutableList<Pair<String, Int>>>()
        fun want(guideId: String, key: String, shift: Int) {
            val l = targets.getOrPut(id(guideId)) { ArrayList(1) }
            if (l.none { it.first == key }) l.add(key to shift)
        }
        val whole = ArrayList<Pair<String, GuideRow>>()
        for (c in here) {
            val f = find(c) ?: continue
            val m = GuideMap(w.p.id, c.streamUrl, source, f.id, f.shift, byHand = false)
            w.found[c.id] = m
            w.keeps(m.key, c)
            want(m.guideId, m.key, m.shift)
            whole.add(m.key to c)
        }
        val holes = HashMap<String, List<Span>>()
        for (key in keys) {
            if (w.holes(key).isEmpty()) continue
            for (c in w.users[key].orEmpty().take(8)) {
                if (!fits(c)) continue
                val f = find(c) ?: continue
                val times = starts[f.id] ?: continue
                val cover = w.covers[key] ?: break
                val fitting = cover.agrees(times, f.shift)
                if (!fitting) w.unsure.add(key)
                val gaps = if (fitting) cover.holes(w.now) else if (last) cover.tail(w.now) else emptyList()
                if (gaps.isEmpty()) continue
                want(f.id, key, f.shift)
                holes[key] = gaps
                break
            }
        }
        picked.forEach { want(it.guideId, it.key, it.shift) }
        return Plan(targets, holes, whole)
    }

    /** What was found in a guide can have holes of its own, for the next guide to fill. */
    private fun settle(w: Making, plan: Plan, chosen: Set<String>) {
        for ((key, c) in plan.whole) if (key !in chosen) w.users.getOrPut(key) { ArrayList(1) }.add(c)
    }

    /** Another playlist's guide, ready to be looked through: its channels by name, by what they are in the Tidy list, and when each has something on. */
    private class Lender(val table: String, val index: GuideMatch.Index, val byLook: Map<String, String>, val starts: Map<String, Minutes>)

    /** Its guide is here already: in the staging table if it was read in this round ([made]), otherwise as it was last stored. */
    private fun lender(q: Playlist, made: Making?, channels: List<GuideRow>, looks: List<TidyLook>, now: Long): Lender? {
        val table = if (made != null) "programmes_staging" else "programmes"
        val byId = LinkedHashMap<String, MutableList<GuideRow>>()
        for (c in channels) {
            val id = (if (made != null) made.ownInUse(c) else c.epgId?.takeIf { it.isNotBlank() && !it.startsWith("g|") }) ?: continue
            byId.getOrPut(id) { ArrayList(1) }.add(c)
        }
        if (byId.isEmpty()) return null

        // Which of its channels say something, and when.
        val starts = HashMap<String, Minutes>()
        val live = HashSet<String>()
        val title = HashMap<String, String>()
        val varied = HashSet<String>()
        db.query(
            "SELECT channelEpgId, start, stop, title FROM $table WHERE playlistId = ? AND stop > ? AND start < ? AND channelEpgId NOT LIKE 'g|%'",
            arrayOf<Any?>(q.id, now - 3 * HOUR, now + 48 * HOUR),
        ).use { c ->
            while (c.moveToNext()) {
                val t = c.getString(3)
                if (GuideMatch.nothing(t, null)) continue
                val id = c.getString(0)
                starts.getOrPut(id) { Minutes() }.add(c.getLong(1))
                if (c.getLong(2) > now && c.getLong(1) < now + 24 * HOUR) live.add(id)
                if (title.getOrPut(id) { t } != t) varied.add(id)
            }
        }
        val index = GuideMatch.Index(null, strict = true)
        val idOf = HashMap<Long, String>()
        for ((id, cs) in byId) {
            if (id !in live || (id !in varied && cs.any { GuideMatch.saysNothing(title[id].orEmpty(), it.name) })) continue
            index.add(id, cs.map { it.name }.distinct(), cs.mapNotNullTo(HashSet()) { it.tagCountry })
            cs.forEach { idOf[it.id] = id }
        }
        // (The version the list shows comes first.)
        val byLook = HashMap<String, String>()
        for (l in looks) if (!l.look.startsWith("?")) idOf[l.id]?.let { byLook.putIfAbsent(l.look, it) }
        return Lender(table, index, byLook, starts)
    }

    /**
     * Fills from another playlist's guide. A channel is found by its name there; the [last] time round, being the same
     * one in the Tidy list will do. [again] are the channels whose names haven't been looked up yet, or are worth another go.
     */
    private fun borrow(w: Making, q: Playlist, from: Lender, here: List<GuideRow>, picked: List<GuideMap>, chosen: Set<String>, last: Boolean = false, again: Set<Long> = emptySet()) {
        val now = w.now
        val table = from.table
        val plan = plan(w, PLAYLIST + q.id, here, picked, from.starts, id = { it }, fits = { true }, last = last) { c ->
            // Two providers can use the same number for different channels; an id with its country in it is the channel's own.
            val named = if (last && c.id !in again) null else from.index.find(c.name, w.own(c)?.takeIf { GuideMatch.idCountryOf(it) != null }, sure = c.tagCountry != null, from = c.tagCountry)
            named ?: if (last) w.looks[c.id]?.let { from.byLook[it] }?.let { GuideMatch.Found(it) } else null
        }
        if (plan.targets.isEmpty()) return

        // Which rows those are, and then only those with their words (which are most of the size).
        val most = furthest(plan.targets)
        val rows = ArrayList<Long>()
        db.query(
            "SELECT id, channelEpgId FROM $table WHERE playlistId = ? AND stop > ? AND start < ? AND channelEpgId NOT LIKE 'g|%'",
            arrayOf<Any?>(q.id, now - 3 * HOUR - most, now + 48 * HOUR + most),
        ).use { c -> while (c.moveToNext()) if (plan.targets.containsKey(c.getString(1))) rows.add(c.getLong(0)) }
        val stager = Stager(w.p.id, now, w, plan.holes, days = { w.back[it] ?: 0 })
        for (part in rows.chunked(400)) {
            val read = ArrayList<StagedProgramme>(part.size)
            db.query("SELECT channelEpgId, start, stop, title, description, icon FROM $table WHERE id IN (${part.joinToString(",")})", null).use { c ->
                while (c.moveToNext()) read.add(StagedProgramme(playlistId = q.id, channelEpgId = c.getString(0), start = c.getLong(1), stop = c.getLong(2), title = c.getString(3), description = c.getString(4), icon = c.getString(5)))
            }
            for (r in read) plan.targets[r.channelEpgId]?.forEach { (key, shift) -> stager.add(key, r.start + shift * 60_000L, r.stop + shift * 60_000L, r.title, r.description, r.icon) }
        }
        stager.flush()
        w.total += stager.total
        settle(w, plan, chosen)
    }

    private suspend fun rememberChannels(source: String, found: List<Pair<String, List<String>>>) {
        db.withTransaction {
            db.guideMapDao().clearChannels(source)
            found.chunked(1000).forEach { part ->
                db.guideMapDao().putChannels(
                    part.map { (id, names) ->
                        val name = names.firstOrNull { it.isNotBlank() } ?: id
                        GuideChannel(source, id, name, GuideMatch.key(name))
                    },
                )
            }
        }
    }

    /** [refreshGuides] for one playlist: how many programmes were stored, or -1 when there is no guide to read at all. */
    suspend fun refreshGuide(playlistId: Long, fresh: Boolean = false): Int {
        var stored = 0
        refreshGuides(listOf(playlistId), fresh) { _, n, e ->
            if (e != null) throw e
            stored = n
        }
        return stored
    }

    /**
     * Downloads and stores the guides of [ids]. Every playlist's own guide is read first. Then each gets what it's
     * missing, whole channels and the holes in the others, from the other playlists' guides and after that from the
     * backup guides. [done] is told how each playlist went.
     *
     * New rows go into a separate staging table and are swapped in with one transaction at the end:
     * the old guide stays visible meanwhile, and open channel lists only reload once.
     */
    suspend fun refreshGuides(ids: List<Long>, fresh: Boolean = false, done: suspend (id: Long, stored: Int, error: Exception?) -> Unit) = guideLock.withLock {
        withContext(Dispatchers.IO) {
            guideProblem = null
            val sources = if (guideDir == null) emptyList() else backupGuides()
            val all = db.playlistDao().getAll()
            val round = LinkedHashMap<Long, Making>()
            val lenders = HashMap<Long, Lender?>()
            try {
                for (id in ids.distinct()) {
                    val p = all.firstOrNull { it.id == id }
                    if (p == null) {
                        done(id, 0, null)
                        continue
                    }
                    try {
                        round[id] = readOwn(p, alone = sources.isEmpty() && all.size < 2)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        db.programmeDao().clearStaging(id)
                        done(id, 0, e)
                    }
                }
                for ((id, w) in round) {
                    val stored = try {
                        complete(w, round, lenders, all.filter { it.id != id }, sources, fresh)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        done(id, 0, e)
                        continue
                    }
                    w.problem?.let { p -> if (guideProblem?.contains(p) != true) guideProblem = listOfNotNull(guideProblem, p).joinToString(". ") }
                    done(id, stored, null)
                }
            } finally {
                withContext(kotlinx.coroutines.NonCancellable) { round.keys.forEach { db.programmeDao().clearStaging(it) } }
            }
        }
    }

    /** The playlist's own guide, into the staging table. Its ids are matched without regard to case, and channels without one by name. */
    private suspend fun readOwn(p: Playlist, alone: Boolean): Making {
        val playlistId = p.id
        val now = System.currentTimeMillis()
        val programmeDao = db.programmeDao()
        programmeDao.clearStaging(playlistId)
        val channels = db.channelDao().forGuide(playlistId)
        val w = Making(p, channels, db.guideMapDao().all(playlistId), db.tidyDao().looks(playlistId), now)
        val byUrl = channels.associateBy { it.streamUrl }
        for (m in w.byHand.values) byUrl[m.streamUrl]?.let { w.keeps(m.key, it) }
        val url = guideUrlFor(p) ?: return w
        try {
            val targets = HashMap<String, MutableList<Pair<String, Int>>>()
            fun want(id: String, key: String, shift: Int) {
                val l = targets.getOrPut(id.lowercase()) { ArrayList(1) }
                if (l.none { it.first == key }) l.add(key to shift)
            }
            val unnamed = HashMap<String, MutableList<Long>>()
            for (c in channels) {
                if (w.byHand.containsKey(c.streamUrl)) continue
                val id = w.own(c)
                if (id == null) {
                    val key = EpgParser.normalizeName(c.name)
                    if (key.isNotEmpty()) unnamed.getOrPut(key) { ArrayList() }.add(c.id)
                } else {
                    want(id, id, 0)
                    w.keeps(id, c)
                }
            }
            val byId = channels.associateBy { it.id }
            w.byHand.values.filter { it.source == BackupGuides.OWN }.forEach { want(it.guideId, it.key, it.shift) }
            val seen = ArrayList<Pair<String, List<String>>>()
            w.total += quietly {
                readProgrammes(openOwnGuide(url), targets, Stager(playlistId, now, w, days = { w.back[it] ?: 0 })) { id, names ->
                    seen.add(id to names.take(1))
                    if (unnamed.isNotEmpty()) for (n in names) {
                        val ids = unnamed.remove(EpgParser.normalizeName(n)) ?: continue
                        ids.forEach { n1 -> w.namedHere[n1] = id; byId[n1]?.let { w.keeps(id, it) } }
                        want(id, id, 0)
                    }
                }
            }
            rememberChannels(ownSource(playlistId), seen.distinctBy { it.first })
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (alone) throw e
            // It didn't answer: what it said last time stays, and the other guides still have their turn.
            w.ownError = e
            w.trouble("Your provider's guide didn't answer")
            w.covers.clear()
            w.total = 0
            programmeDao.clearStaging(playlistId)
            programmeDao.keepOldOwn(playlistId, now)
            programmeDao.keepOld(playlistId, now, "g|${BackupGuides.OWN}|%")
        }
        return w
    }

    /** What [w]'s own guide leaves out, from the other playlists and the backup guides, and then the swap. */
    private suspend fun complete(w: Making, round: Map<Long, Making>, lenders: MutableMap<Long, Lender?>, others: List<Playlist>, sources: List<GuideSource>, fresh: Boolean): Int {
        val playlistId = w.p.id
        val now = w.now
        val programmeDao = db.programmeDao()

        // Channels with nothing in it: no programmes, ones that are over, or only "No information".
        val health = programmeDao.stagedHealth(playlistId, now).associateBy { it.id }
        if (w.ownError != null) w.total += health.size
        fun nothingIn(h: GuideHealth?, c: GuideRow) = h == null || h.ends < now + HOUR / 2 || (h.titles < 2 && GuideMatch.saysNothing(h.title, c.name))
        val empty = w.channels.filterTo(ArrayList()) { c -> !w.byHand.containsKey(c.streamUrl) && nothingIn((w.own(c) ?: w.namedHere[c.id])?.let { health[it] }, c) }
        // The others may still have holes in their day. (Not a guide you chose yourself, which stays as it is, nor last time's.)
        val hands = w.byHand.values.mapTo(HashSet()) { it.key }
        if (w.ownError == null) {
            val none = empty.mapTo(HashSet()) { it.id }
            for (c in w.channels) {
                if (c.id in none || w.byHand.containsKey(c.streamUrl)) continue
                val key = w.own(c) ?: w.namedHere[c.id] ?: continue
                if (key !in hands) w.users.getOrPut(key) { ArrayList(1) }.add(c)
            }
        }
        val chosen = w.byHand.values.filter { it.source != BackupGuides.OWN }.groupBy { it.source }

        // 1. Your other playlists.
        suspend fun fromPlaylists(here: () -> List<GuideRow>, last: Boolean, again: Set<Long>) {
            for (q in others) {
                val left = here()
                val picked = if (last) emptyList() else chosen[PLAYLIST + q.id].orEmpty()
                if (left.isEmpty() && picked.isEmpty() && w.users.keys.none { w.holes(it).isNotEmpty() }) continue
                val made = round[q.id]
                if (q.id !in lenders) {
                    val channels = made?.channels ?: db.channelDao().forGuide(q.id)
                    val looks = db.tidyDao().looks(q.id)
                    lenders[q.id] = quietly { lender(q, made, channels, looks, now) }
                }
                val from = lenders[q.id] ?: continue
                quietly { borrow(w, q, from, left, picked, hands, last, again) }
            }
        }

        // 2. The backup guides, one after another, each for what is still missing.
        val away = HashSet<String>()
        val every = sources + chosen.keys.filter { k -> sources.none { it.key == k } }.mapNotNull { k -> knownSource(k) }
        suspend fun fromBackups(wanting: () -> List<GuideRow>, last: Boolean) {
            for (source in every) {
                if (source.key in away) continue
                val inUse = sources.any { it.key == source.key }
                fun fits(c: GuideRow) = inUse && (source.country == null || c.tagCountry == null || c.tagCountry == source.country)
                val here = wanting().filter(::fits)
                val picked = if (last) emptyList() else chosen[source.key].orEmpty()
                val keys: Collection<String> = if (last) w.unsure.toList() else w.users.keys
                if (here.isEmpty() && picked.isEmpty() && keys.none { k -> w.users[k].orEmpty().any(::fits) && (if (last) w.covers[k]?.tail(now).orEmpty() else w.holes(k)).isNotEmpty() }) continue
                try {
                    val file = BackupGuides.file(http, guideDir!!, source, if (fresh) HOUR else 6 * HOUR)
                    val seen = ArrayList<Pair<String, List<String>>>()
                    val live = HashSet<String>()
                    val starts = HashMap<String, Minutes>()
                    quietly {
                        // Once for its channels and when they have something on, then again for the programmes.
                        BackupGuides.unzipped(file.inputStream()).use { input ->
                            EpgParser.parse(input, { id, names -> seen.add(id to names) }, { _, _, _, _, _, _ -> }, { id, start, stop ->
                                if (stop > now && start < now + 24 * HOUR) live.add(id)
                                if (stop > now - 3 * HOUR && start < now + 48 * HOUR) starts.getOrPut(id) { Minutes() }.add(start)
                                false
                            })
                        }
                        val index = GuideMatch.Index(source.country)
                        for ((id, names) in seen) if (id in live) index.add(id, names)
                        val plan = plan(w, source.key, here, picked, starts, id = { it.lowercase() }, fits = ::fits, last = last, keys = keys) { c ->
                            // A link of yours can be for anywhere: the channel's name decides, unless the guide says another country.
                            index.find(c.name, w.own(c), sure = source.country == null || c.tagCountry != null, from = c.tagCountry)
                        }
                        if (plan.targets.isNotEmpty()) w.total += readProgrammes(BackupGuides.unzipped(file.inputStream()), plan.targets, Stager(playlistId, now, w, plan.holes, days = { w.back[it] ?: 0 }))
                        settle(w, plan, hands)
                    }
                    if (!last) rememberChannels(source.key, seen.filter { it.first in live }.distinctBy { it.first })
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Whatever this guide gave last time stays (its new rows, if any were read, go first).
                    away.add(source.key)
                    w.trouble("The ${source.label} didn't answer")
                    w.found.entries.removeAll { it.value.source == source.key }
                    programmeDao.dropStaged(playlistId, "g|${source.key}|%")
                    programmeDao.keepOld(playlistId, now, "g|${source.key}|%")
                    for (c in here) w.old[c.streamUrl]?.takeIf { it.source == source.key }?.let { w.found[c.id] = it }
                    if (w.found.isNotEmpty()) w.total++
                }
            }
        }

        fromPlaylists({ empty.filter { !w.found.containsKey(it.id) } }, last = false, again = emptySet())
        fromBackups({ empty.filter { !w.found.containsKey(it.id) } }, last = false)

        // 3. A guide you chose that has nothing in it any more: until it has, the channel gets one like any other.
        val dead = if (w.byHand.isEmpty()) emptyList() else {
            val after = programmeDao.stagedHealth(playlistId, now).associateBy { it.id }
            w.channels.filter { c -> w.byHand[c.streamUrl]?.let { nothingIn(after[it.key], c) } == true }
        }
        fun left() = (empty + dead).filter { !w.found.containsKey(it.id) }
        // The versions of one channel show the same programmes: what one has is good for all of them.
        fun fromVersions() {
            val none = (empty + dead).mapTo(HashSet()) { it.id }
            val has = HashMap<String, GuideMap>()
            for (c in w.channels.sortedBy { w.spots[it.id] ?: Int.MAX_VALUE }) {
                val look = w.looks[c.id] ?: continue
                if (look in has) continue
                (w.found[c.id] ?: if (c.id in none) null else w.ownInUse(c)?.let { GuideMap(playlistId, c.streamUrl, BackupGuides.OWN, it, 0, byHand = false) })?.let { has[look] = it }
            }
            for (c in left()) w.looks[c.id]?.let { has[it] }?.let { m ->
                w.found[c.id] = m.copy(streamUrl = c.streamUrl)
                w.keeps(m.key, c)
            }
        }
        fromVersions()
        // 4. Once more for what's left, less strictly: see [borrow] and [plan].
        val again = dead.mapTo(HashSet()) { it.id }
        for (k in w.unsure) w.users[k]?.forEach { again.add(it.id) }
        fromPlaylists(::left, last = true, again = again)
        fromBackups({ dead.filter { !w.found.containsKey(it.id) } }, last = true)
        fromVersions()

        // A guide that didn't answer may have filled some holes last time: those stay filled.
        if (away.isNotEmpty()) for (key in w.users.keys) {
            val gaps = w.holes(key)
            if (gaps.isEmpty()) continue
            val stager = Stager(playlistId, now, w, mapOf(key to gaps))
            for (r in programmeDao.range(playlistId, key, gaps.first().start, gaps.last().stop)) stager.add(key, r.start, r.stop, r.title, r.description, r.icon)
            stager.flush()
        }

        if (w.total == 0) {
            w.ownError?.let { throw it }
            if (guideUrlFor(w.p) == null && sources.isEmpty()) {
                // (Looked through the others for nothing: not again until the next update.)
                if (others.isNotEmpty()) db.playlistDao().setEpgUpdated(playlistId, now)
                return -1
            }
            error("The guide downloaded, but none of its channels match this playlist.")
        }

        db.withTransaction {
            val firsts = programmeDao.stagedFirsts(playlistId).associate { it.id to it.begins }
            for ((key, d) in w.back) programmeDao.keepPast(playlistId, key, CatchupGaps.oldest(d, now), firsts[key] ?: now)
            programmeDao.deleteForPlaylist(playlistId)
            programmeDao.promoteStaging(playlistId)
            for ((key, cover) in w.filled) for (s in cover.list()) programmeDao.deleteNothing(playlistId, key, s.start, s.stop)
            db.guideMapDao().clearFound(playlistId)
            // Never over one you chose while this was running.
            val hand = db.guideMapDao().all(playlistId).associateBy { it.streamUrl }
            w.found.values.filter { !hand.containsKey(it.streamUrl) }.distinctBy { it.streamUrl }.chunked(500).forEach { db.guideMapDao().put(it) }
            val lost = dead.mapTo(HashSet()) { it.id }
            val ids = HashMap<String, String?>()
            for (c in w.channels) {
                val found = w.found[c.id]?.key
                ids[c.streamUrl] = hand[c.streamUrl]?.key?.takeIf { found == null || c.id !in lost } ?: found ?: w.own(c) ?: w.namedHere[c.id]
            }
            // (By their links: the channels may have been loaded again meanwhile, which gives them new ids.)
            for (c in db.channelDao().forGuide(playlistId)) if (c.streamUrl in ids && ids[c.streamUrl] != c.epgId) db.channelDao().setEpgId(c.id, ids[c.streamUrl])
            programmeDao.deleteEndedBefore(CatchupGaps.oldest(CatchupGaps.MOST_DAYS, now))
            db.playlistDao().setEpgUpdated(playlistId, System.currentTimeMillis())
        }
        return w.total
    }

    // ------------------------------------------------------------------ the guide of one channel, by hand

    /** A backup guide by its key, also one that's switched off (a channel you chose from it still uses it). */
    private fun knownSource(key: String): GuideSource? =
        (backupGuides() + BackupGuides.sources(BackupGuides.countries.toSet(), emptyList())).firstOrNull { it.key == key }

    /** Guide channels whose name has [words] in it: the playlist's own guide and the backups in use. */
    suspend fun findGuideChannels(playlistId: Long, words: String): List<GuideChannel> {
        val look = GuideMatch.key(words)
        if (look.isEmpty()) return emptyList()
        return db.guideMapDao().findChannels(listOf(ownSource(playlistId)) + backupGuides().map { it.key }, look, words.trim())
    }

    fun guideLabel(source: String): String =
        if (source.startsWith(BackupGuides.OWN)) "Your provider"
        else source.takeIf { it.startsWith(PLAYLIST) }?.removePrefix(PLAYLIST)?.toLongOrNull()?.let { names[it] } ?: knownSource(source)?.label ?: "Another guide"

    /** Which guide channel this one uses now, whether found, chosen or the playlist's own; null when it has none. */
    suspend fun guideOf(channel: Channel): GuideMap? =
        db.guideMapDao().get(channel.playlistId, channel.streamUrl)
            ?: (channel.ownEpgId ?: channel.epgId)?.takeIf { it.isNotBlank() && !it.startsWith("g|") }
                ?.let { GuideMap(channel.playlistId, channel.streamUrl, BackupGuides.OWN, it, 0, byHand = false) }

    suspend fun guideName(m: GuideMap): String =
        db.guideMapDao().channelName(
            when {
                m.source == BackupGuides.OWN -> ownSource(m.playlistId)
                m.source.startsWith(PLAYLIST) -> "${BackupGuides.OWN}:${m.source.removePrefix(PLAYLIST)}"
                else -> m.source
            },
            m.guideId,
        ) ?: m.guideId

    /**
     * Gives [channel] the guide channel [guideId] of [source], its times moved by [shift] minutes, and fetches its
     * programmes. Returns how many there are.
     */
    suspend fun chooseGuide(channel: Channel, source: String, guideId: String, shift: Int): Int = withContext(Dispatchers.IO) {
        val from = if (source.startsWith(BackupGuides.OWN)) BackupGuides.OWN else source
        val m = GuideMap(channel.playlistId, channel.streamUrl, from, guideId, shift, byHand = true)
        val rows = ArrayList<StagedProgramme>()
        // Already here with other times (a different shift, or another channel using it): only moved.
        val was = db.guideMapDao().get(channel.playlistId, channel.streamUrl)?.takeIf { it.source == from && it.guideId == guideId }?.let { it.key to it.shift }
            ?: (BackupGuides.storeKey(from, guideId, 0) to 0)
        val have = db.programmeDao().range(channel.playlistId, was.first, 0, Long.MAX_VALUE)
        if (have.isNotEmpty()) {
            val move = (shift - was.second) * 60_000L
            have.mapTo(rows) { StagedProgramme(playlistId = it.playlistId, channelEpgId = m.key, start = it.start + move, stop = it.stop + move, title = it.title, description = it.description, icon = it.icon) }
        } else {
            val input = if (from == BackupGuides.OWN) {
                openOwnGuide(guideUrlFor(db.playlistDao().get(channel.playlistId) ?: error("This playlist is gone.")) ?: error("This playlist has no guide of its own."))
            } else {
                BackupGuides.unzipped(BackupGuides.file(http, guideDir ?: error("No guide."), knownSource(from) ?: error("That guide isn't in use any more."), 24 * HOUR).inputStream())
            }
            quietly { readProgrammes(input, mapOf(guideId.lowercase() to listOf(m.key to shift)), Stager(channel.playlistId, System.currentTimeMillis(), days = { channel.catchupDays }, into = { rows.addAll(it) })) }
        }
        guideLock.withLock {
            db.withTransaction {
                db.programmeDao().deleteFor(channel.playlistId, m.key)
                rows.chunked(500).forEach { part ->
                    db.programmeDao().insertAll(part.map { Programme(playlistId = it.playlistId, channelEpgId = it.channelEpgId, start = it.start, stop = it.stop, title = it.title, description = it.description, icon = it.icon) })
                }
                db.guideMapDao().put(listOf(m))
                db.channelDao().setEpgIdOf(channel.playlistId, channel.streamUrl, m.key)
            }
        }
        rows.size
    }

    /** Back to the guide Axon finds by itself (the next update looks for it). */
    suspend fun automaticGuide(channel: Channel) {
        db.withTransaction {
            db.guideMapDao().remove(channel.playlistId, channel.streamUrl)
            db.channelDao().setEpgIdOf(channel.playlistId, channel.streamUrl, channel.ownEpgId)
        }
    }

    suspend fun guideCoverage(playlistId: Long): List<GuideCoverage> = db.channelDao().guideCoverage(playlistId, System.currentTimeMillis())

    companion object {
        const val HOUR = 3_600_000L

        /** A guide source that is another of your playlists: this and its id. */
        private const val PLAYLIST = "pl"
    }
}
