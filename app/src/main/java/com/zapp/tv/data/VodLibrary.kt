package com.zapp.tv.data

import androidx.sqlite.db.SimpleSQLiteQuery
import com.zapp.tv.addons.MetaDetail
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.addons.StreamItem
import com.zapp.tv.addons.Video
import com.zapp.tv.addons.normalizeLang
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/** What a list of films or series shows. */
sealed interface VodShelf {
    data object New : VodShelf
    data object Popular : VodShelf
    data object TopRated : VodShelf
    data object Uhd : VodShelf
    data class Of(val genre: VodNames.Genre) : VodShelf
    data class Language(val index: Int) : VodShelf
    /** Titles Axon hasn't got to yet, and that the provider says nothing about. */
    data object Waiting : VodShelf
    /** Titles in no category: not on TMDB, and the provider doesn't say. */
    data object Other : VodShelf
    data object Adult : VodShelf
}

enum class VodSort(val label: String) { Popular("Popular"), New("Newest"), Rating("Top rated"), Name("A to Z") }

/**
 * The films and series that come with your Xtream playlists, sorted by Axon: each title once, in Axon's own categories,
 * with its poster and rating from TMDB. The provider's lists are read once a day, and titles are looked up a few at a time
 * in the background, the popular and the newest first.
 */
class VodLibrary(private val store: VodStore, private val repo: PlaylistRepository, private val tmdb: Tmdb, private val settings: Settings) {
    private val dao = store.dao()
    private val matching = Mutex()

    /** How many titles have been read so far while the lists are being fetched; null when they aren't. */
    private val readingFlow = MutableStateFlow<Int?>(null)
    val reading: StateFlow<Int?> = readingFlow

    /** The lists have been asked for, at some time or just now: if there's nothing in them, there is nothing. */
    private val settledFlow = MutableStateFlow(false)
    val settled: StateFlow<Boolean> = settledFlow

    /** Goes up when there's something new to show. */
    private val versionFlow = MutableStateFlow(0)
    val version: StateFlow<Int> = versionFlow

    /** Why the lists couldn't be read the last time, in a sentence. */
    @Volatile var problem: String? = null
        private set

    // ------------------------------------------------------------------ your language

    private val myLanguage: Int get() = VodNames.languageIndex(normalizeLang(settings.audioLanguage)).takeIf { it != 0 } ?: VodNames.languageIndex("en")

    /** Your language, and titles that don't say. */
    private val mine: Long get() = 1L or (1L shl myLanguage)

    // ------------------------------------------------------------------ reading the provider's lists

    suspend fun isEmpty(): Boolean = withContext(Dispatchers.IO) { dao.size() == 0 }

    /** Whether the lists have been read before (someone uses them), so it's worth keeping them up to date. */
    suspend fun used(): Boolean = withContext(Dispatchers.IO) { dao.state(SYNCED) != null }

    suspend fun due(): Boolean = withContext(Dispatchers.IO) {
        val at = dao.state(SYNCED)?.toLongOrNull() ?: return@withContext true
        val old = System.currentTimeMillis() - at > 22 * 3_600_000L || dao.state(FROM) != sources()
        if (!old) settledFlow.value = true
        old
    }

    /** Which playlists the lists come from: a new one means reading again. */
    private suspend fun sources(): String = repo.playlistsOnce().filter { it.type == TYPE_XTREAM }.joinToString(",") { "${it.id}|${it.url.hashCode()}" }

    // (Never beside looking titles up, which can put two of them together while their versions are being written.)
    suspend fun refresh() = matching.withLock {
        // (Only the very first time is anyone waiting.)
        withContext(if (isEmpty()) Dispatchers.IO else Quiet.io) {
            try {
                val lists = repo.playlistsOnce().filter { it.type == TYPE_XTREAM }
                val from = sources()
                var changed = dao.keepPlaylists(lists.map { it.id }.ifEmpty { listOf(-1L) }) > 0
                readingFlow.value = 0
                val problems = ArrayList<String>()
                var worked = 0
                for (p in lists) for (series in listOf(false, true)) {
                    try {
                        if (load(p.id, series)) changed = true
                        worked++
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        problems += e.message?.takeIf { it.length < 120 && "://" !in it } ?: "The provider didn't answer."
                    }
                    // Shown as soon as the first of them is in.
                    if (changed) {
                        sumUp()
                        versionFlow.value++
                    }
                }
                problem = problems.firstOrNull()
                if (worked > 0 || lists.isEmpty()) {
                    dao.putState(VodState(SYNCED, System.currentTimeMillis().toString()))
                    dao.putState(VodState(FROM, from))
                }
                if (changed) {
                    dao.removeEmpty()
                    versionFlow.value++
                }
            } finally {
                readingFlow.value = null
                settledFlow.value = true
            }
        }
    }

    /** One playlist's films or series. Only what changed since the last time is written. True when something did. */
    private suspend fun load(playlistId: Long, series: Boolean): Boolean {
        val shelves = repo.vodCategories(playlistId, series).associate { it.id to VodNames.shelf(it.name) }
        val marks = dao.marks(playlistId, series)
        val ids = LongArray(marks.size) { marks[it].remoteId }
        val stamps = IntArray(marks.size) { marks[it].stamp }
        val seen = java.util.BitSet(ids.size)
        val aliases = dao.aliases().associate { it.old to it.now }
        val thisYear = java.time.LocalDate.now().year
        val items = ArrayList<VodItem>(BATCH)
        val titles = ArrayList<VodTitle>(BATCH)
        var changed = false
        var count = 0
        fun write() {
            if (items.isEmpty()) return
            together {
                dao.addTitles(titles)
                dao.putItems(items)
            }
            changed = true
            items.clear()
            titles.clear()
        }
        repo.vodTitles(playlistId, series) { t ->
            count++
            if (count % 500 == 0) readingFlow.value = (readingFlow.value ?: 0) + 500
            var stamp = VodNames.VERSION
            for (part in arrayOf<Any?>(t.name, t.added, t.ext, t.categoryId)) stamp = stamp * 31 + (part?.hashCode() ?: 0)
            val at = java.util.Arrays.binarySearch(ids, t.id)
            if (at >= 0) seen.set(at)
            if (at >= 0 && stamps[at] == stamp) return@vodTitles
            val shelf = t.categoryId?.let { shelves[it] }
            val p = VodNames.read(t.name, shelf, thisYear) ?: return@vodTitles
            val adult = t.adult || shelf?.adult == true
            val year = if (p.year != 0) p.year else t.year
            val own = VodNames.idOf(series, (if (adult) "x|" else "") + VodNames.look(p.title, year))
            val id = aliases[own] ?: own
            items += VodItem(playlistId, series, t.id, id, t.name.trim(), t.ext.ifBlank { "mp4" }.filter { it.isLetterOrDigit() }, p.language, p.quality, p.cam, t.added, stamp)
            if (id == own) titles += VodTitle(
                id = id, series = series, adult = adult, name = p.title, year = year, tmdbId = if (adult) 0 else t.tmdb, poster = t.icon, backdrop = t.backdrop, overview = t.plot,
                rating = t.rating, genres = (shelf?.genre?.bit ?: 0) or (t.genre?.let { VodNames.genresIn(it) } ?: 0), added = t.added,
                // (Counted properly once everything's in.)
                languages = 1L shl p.language, versions = 1,
            )
            if (items.size >= BATCH) write()
        }
        write()
        // Gone from the provider; unless most of it is, which is the provider having a bad moment.
        if (count >= ids.size / 2) {
            val gone = ids.indices.filter { !seen[it] }.map { ids[it] }
            gone.chunked(500).forEach { dao.removeItems(playlistId, series, it) }
            if (gone.isNotEmpty()) changed = true
        }
        return changed
    }

    private fun together(writes: () -> Unit) = store.runInTransaction(Runnable { writes() })

    private fun save(sums: List<VodSum>) {
        val new = sums.filter { it.changed }
        if (new.isNotEmpty()) together { new.forEach { dao.setSums(it.titleId, it.versions, it.languages, it.uhd, it.added) } }
    }

    /** Every title's languages, versions and date, from its versions. */
    private fun sumUp() {
        var after = -1L
        while (true) {
            val page = dao.sums(after, 2_000)
            if (page.isEmpty()) return
            save(page)
            after = page.last().titleId
        }
    }

    // ------------------------------------------------------------------ looking titles up on TMDB

    /** How a step of [lookUpSome] went: there's more to do, it's all done, or TMDB isn't answering just now. */
    enum class Step { More, Done, NoAnswer }

    /** Goes up every so often while titles find their categories, for the counts beside them. */
    private val sortedFlow = MutableStateFlow(0)
    val sorted: StateFlow<Int> = sortedFlow
    private var sortedAt = 0L

    private fun moved() {
        val now = System.currentTimeMillis()
        if (now - sortedAt < 12_000) return
        sortedAt = now
        sortedFlow.value++
    }

    /** Waits for a good moment, before each question to TMDB while the titles are being sorted. */
    @Volatile var calm: suspend () -> Unit = {}

    /** Several at once (but not all of TMDB's patience: Home asks it things too), the answers in the same order. */
    private suspend fun <T, A> several(list: List<T>, ask: suspend (T) -> A): List<A> = coroutineScope {
        val room = Semaphore(5)
        list.map {
            async {
                room.withPermit {
                    calm()
                    ask(it)
                }
            }
        }.awaitAll()
    }

    /**
     * Looks up the next few titles, a second or two of work. In order: what's popular now and the best rated, the newest
     * titles in your language, then year by year through the best-known films and series, then one by one whatever is left
     * in your language, and last the other languages.
     */
    suspend fun lookUpSome(): Step = matching.withLock {
        if (!tmdb.enabled) return@withLock Step.Done
        withContext(Quiet.io) {
            if (dao.size() == 0) return@withContext Step.Done
            // Better at finding them than the last time: those it couldn't place get another go.
            if (dao.state(RULES) != FINDING) {
                dao.askAllAgain()
                dao.putState(VodState(RULES, FINDING))
            }
            val today = java.time.LocalDate.now().toEpochDay().toString()
            if (dao.state(POPULAR) != today) {
                if (!popular()) return@withContext Step.NoAnswer
                dao.askAgain(System.currentTimeMillis() - 30 * 86_400_000L)
                dao.putState(VodState(POPULAR, today))
                versionFlow.value++
                return@withContext Step.More
            }
            if (dao.state(NEWEST) != today) {
                for (series in listOf(false, true)) if (!oneByOne(dao.waiting(series, mine, NEW_FIRST))) return@withContext Step.NoAnswer
                dao.putState(VodState(NEWEST, today))
                versionFlow.value++
                return@withContext Step.More
            }
            for (series in listOf(false, true)) {
                if (dao.state(SWEPT + series) != null) continue
                return@withContext byYear(series)
            }
            if (franchises()) return@withContext Step.More
            // (Read a few hundred at a time: finding which are left takes longer than looking them up.)
            if (queue.isEmpty()) for (mask in listOf(mine, -1L)) for (series in listOf(false, true)) if (queue.isEmpty()) queue.addAll(dao.waiting(series, mask, 600).map { it.id })
            if (queue.isEmpty()) {
                sortedFlow.value++
                return@withContext Step.Done
            }
            val next = List(minOf(40, queue.size)) { queue.removeFirst() }
            if (oneByOne(dao.titles(next).filter { it.state == VodStore.WAITING })) Step.More else Step.NoAnswer
        }
    }

    private val queue = ArrayDeque<Long>()

    /** False when TMDB answered none of it. */
    private suspend fun popular(): Boolean {
        var answered = false
        for (tv in listOf(false, true)) {
            val kind = if (tv) "tv" else "movie"
            val pages = listOf("trending/$kind/week" to 3, "$kind/popular" to 15, "$kind/top_rated" to 12).flatMap { (path, n) -> (1..n).map { path to it } }
            for (list in several(pages) { (path, page) -> tmdb.fullPage(path, emptyMap(), page)?.first }) if (list != null) {
                answered = true
                apply(tv, list)
            }
        }
        return answered
    }

    /** The best-known titles of each year, from this one back; twenty to a request rather than one. */
    private suspend fun byYear(tv: Boolean): Step {
        val now = java.time.LocalDate.now().year
        val at = dao.state(SWEEP + tv)?.split(',')?.mapNotNull { it.toIntOrNull() }
        var year = at?.getOrNull(0) ?: now
        var page = at?.getOrNull(1) ?: 1
        var dry = at?.getOrNull(2) ?: 0
        for (i in 0 until 3) {
            if (year < 1920) {
                dao.putState(VodState(SWEPT + tv, "1"))
                versionFlow.value++
                return Step.More
            }
            val most = if (year > now - 25) 40 else if (year > now - 50) 15 else 5
            val answers = several((page..minOf(page + 4, most)).toList()) { p ->
                tmdb.fullPage(
                    "discover/${if (tv) "tv" else "movie"}",
                    mapOf((if (tv) "first_air_date_year" else "primary_release_year") to year.toString(), "sort_by" to "popularity.desc", "vote_count.gte" to "3"),
                    p,
                )
            }
            // (One page missing among others doesn't matter: its titles are looked up by name later.)
            if (answers.all { it == null }) return Step.NoAnswer
            for ((list, _) in answers.filterNotNull()) dry = if (apply(tv, list) > 0) 0 else dry + 1
            val pages = answers.maxOf { it?.second ?: 0 }
            page += answers.size
            // Page after page of titles you don't have: on to the year before.
            if (page > minOf(most, pages) || dry >= 5) {
                year--
                page = 1
                dry = 0
            }
            dao.putState(VodState(SWEEP + tv, "$year,$page,$dry"))
        }
        moved()
        return Step.More
    }

    /** Fills in the titles among yours that are in [list]. Returns how many are there. */
    private fun apply(tv: Boolean, list: List<TmdbFull>): Int {
        if (list.isEmpty()) return 0
        // Yours by the id they'd have under this name and year (or a year either side), and by TMDB's own number.
        val wanted = HashMap<Long, TmdbFull>()
        for (away in intArrayOf(0, 1, -1)) for (t in list) for (name in listOf(t.name, t.original).distinct()) {
            if (t.year > 0) wanted.putIfAbsent(VodNames.idOf(tv, VodNames.look(name, t.year + away)), t)
        }
        val known = dao.byTmdb(tv, list.map { it.id }).associateBy { it.id }
        val named = wanted.keys.chunked(900).flatMap { dao.titles(it) }.filter { it.id !in known }
        val byNumber = list.associateBy { it.id }
        val again = ArrayList<Long>()
        together {
            known.values.forEach { t -> fill(t, byNumber.getValue(t.tmdbId), again) }
            named.filter { it.state != VodStore.FOUND }.forEach { t -> fill(t, wanted.getValue(t.id), again) }
        }
        if (again.isNotEmpty()) save(dao.sumsOf(again))
        return known.size + named.size
    }

    /** [title] is TMDB's [t]. If another of yours already is, they're versions of one title and are put together. */
    private fun fill(title: VodTitle, t: TmdbFull, again: MutableList<Long>) {
        val other = dao.byTmdb(title.series, listOf(t.id)).firstOrNull { it.id != title.id && it.state == VodStore.FOUND }
        if (other != null) {
            dao.moveItems(title.id, other.id)
            dao.moveAliases(title.id, other.id)
            dao.putAlias(VodAlias(title.id, other.id))
            dao.removeTitle(title.id)
            again += other.id
            return
        }
        // (Read again: its count of versions may have changed since.)
        val now = dao.titles(listOf(title.id)).firstOrNull() ?: return
        dao.updateTitle(
            now.copy(
                name = t.name.ifBlank { now.name }, year = if (t.year > 0) t.year else now.year, tmdbId = t.id, imdbId = if (now.tmdbId == t.id) now.imdbId else null,
                poster = t.poster ?: now.poster, backdrop = t.backdrop ?: now.backdrop, overview = t.overview ?: now.overview,
                rating = t.rating, votes = t.votes, popularity = t.popularity, genres = VodNames.genreBits(t.genreIds).takeIf { it != 0 } ?: now.genres,
                state = VodStore.FOUND, askedAt = System.currentTimeMillis(),
            ),
        )
    }

    private class Answer(val title: VodTitle, val found: TmdbFull?, val answered: Boolean)

    /** Titles looked up by name. False when TMDB isn't answering at all (they wait for another time). */
    private suspend fun oneByOne(titles: List<VodTitle>): Boolean {
        for (some in titles.chunked(40)) {
            suspend fun ask(list: List<VodTitle>) = several(list) { t ->
                try {
                    Answer(t, find(t), true)
                } catch (e: NoAnswer) {
                    Answer(t, null, false)
                }
            }
            var answers = ask(some)
            val silent = answers.filter { !it.answered }
            if (silent.isNotEmpty() && silent.size < answers.size) {
                // Some got through: the others once more, in a moment.
                kotlinx.coroutines.delay(1_500)
                answers = answers.filter { it.answered } + ask(silent.map { it.title })
            }
            if (answers.none { it.answered }) {
                // One or two on their own may be names TMDB can't take; a whole batch is the connection.
                if (some.size > 3) return false
            }
            val again = ArrayList<Long>()
            together {
                for (a in answers) {
                    // (Put together with another a moment ago: nothing left to do.)
                    val now = dao.titles(listOf(a.title.id)).firstOrNull() ?: continue
                    if (a.found != null) fill(now, a.found, again)
                    // Not there: asked about again in a month. No answer for this one: tomorrow. Never holding up the rest.
                    else dao.updateTitle(now.copy(state = VodStore.UNKNOWN, askedAt = System.currentTimeMillis() - if (a.answered) 0L else 30 * 86_400_000L))
                }
            }
            if (again.isNotEmpty()) save(dao.sumsOf(again.distinct()))
            moved()
        }
        return true
    }

    private class NoAnswer : Exception()

    private suspend fun find(t: VodTitle): TmdbFull? {
        if (t.tmdbId > 0) tmdb.fullTitle(t.tmdbId, t.series)?.takeIf { it.id == t.tmdbId }?.let { return it }
        val path = "search/${if (t.series) "tv" else "movie"}"
        val yearIs = if (t.series) "first_air_date_year" else "primary_release_year"
        suspend fun search(name: String, params: Map<String, String> = emptyMap()) = (tmdb.fullPage(path, params + ("query" to name), 1) ?: throw NoAnswer()).first
        fun best(list: List<TmdbFull>) = list.maxByOrNull { (if (it.year == t.year) 1_000_000.0 else 0.0) + it.votes + it.popularity }
        // As it's called, then without whatever else the provider put in the name.
        for (name in VodNames.tries(t.name)) {
            if (t.year != 0) {
                val dated = search(name, mapOf(yearIs to t.year.toString()))
                best(dated.filter { VodNames.same(name, t.year, it.name, it.original, it.year) })?.let { return it }
                best(dated.filter { VodNames.near(name, it.name) || VodNames.near(name, it.original) })?.let { return it }
                // The only one that year under a name in another language ("Der Pate").
                dated.singleOrNull()?.takeIf { it.votes >= 10 && (' ' in name || name == t.name) }?.let { return it }
            }
            val any = search(name)
            best(any.filter { VodNames.same(name, t.year, it.name, it.original, it.year) })?.let { return it }
            if (t.year != 0) {
                best(any.filter { kotlin.math.abs(it.year - t.year) <= 1 && (VodNames.near(name, it.name) || VodNames.near(name, it.original)) })?.let { return it }
                // The year's wrong (some providers put when they added it), and only one title is called this.
                any.filter { VodNames.same(name, 0, it.name, it.original, it.year) }.singleOrNull()?.takeIf { it.votes >= 50 }?.let { return it }
            } else {
                any.firstOrNull()?.takeIf { it.votes >= 50 && VodNames.near(name, it.name) }?.let { return it }
            }
        }
        return null
    }

    // ------------------------------------------------------------------ franchises

    /** The franchises Axon knows (Collections), for finding which you have films of. */
    @Volatile var franchiseIds: () -> List<Pair<Long, String>> = { emptyList() }

    /** Looks at some franchises not looked at this month. True when it did any. */
    private suspend fun franchises(): Boolean {
        val had = dao.collections().associateBy { it.id }
        val old = System.currentTimeMillis() - 30 * 86_400_000L
        val due = franchiseIds().filter { (id, _) -> id > 0 && (had[id]?.checkedAt ?: 0) < old }.take(30)
        for ((id, name) in due) {
            val parts = tmdb.collection(id)?.parts?.map { it.item.id }.orEmpty()
            dao.putCollection(VodCollection(id, name, parts.joinToString(","), System.currentTimeMillis()))
        }
        return due.isNotEmpty()
    }

    data class Franchise(val id: Long, val name: String, val titles: List<VodTitle>, val total: Int)

    /** Franchises you have two or more films of, the most popular first. */
    suspend fun yourFranchises(): List<Franchise> = withContext(Dispatchers.IO) {
        val all = dao.collections().map { it to it.parts.split(',').mapNotNull { p -> p.toLongOrNull() } }
        val have = all.flatMap { it.second }.distinct().chunked(900).flatMap { dao.byTmdb(false, it) }
            .filter { it.versions > 0 && it.languages and mine != 0L }.associateBy { it.tmdbId }
        all.mapNotNull { (c, parts) ->
            val yours = parts.mapNotNull { have[it] }
            if (yours.size < 2) null else Franchise(c.id, c.name, yours, parts.size)
        }.sortedByDescending { f -> f.titles.maxOf { it.popularity } }
    }

    // ------------------------------------------------------------------ what the pages show

    class Counts(val all: Int, val uhd: Int, val genres: Map<VodNames.Genre, Int>, val languages: List<Pair<Int, Int>>, val waiting: Int, val other: Int, val adult: Int)

    suspend fun counts(series: Boolean): Counts = withContext(Dispatchers.IO) {
        val rows = dao.counts(series)
        val clean = rows.filter { !it.adult }
        val ours = clean.filter { it.languages and mine != 0L }
        Counts(
            all = ours.sumOf { it.total },
            uhd = ours.sumOf { if (it.uhd and mine != 0L) it.total else 0 },
            genres = VodNames.Genre.entries.associateWith { g -> ours.sumOf { if (it.genres and g.bit != 0) it.total else 0 } },
            // Your own language isn't there: that's what everything else shows.
            languages = VodNames.LANGUAGES.indices.filter { it != 0 && it != myLanguage }.map { i -> i to clean.sumOf { if (it.languages and (1L shl i) != 0L) it.total else 0 } }
                .filter { it.second > 0 }.sortedByDescending { it.second },
            waiting = ours.sumOf { if (it.genres == 0 && it.waiting && tmdb.enabled) it.total else 0 },
            other = ours.sumOf { if (it.genres == 0 && !(it.waiting && tmdb.enabled)) it.total else 0 },
            adult = rows.sumOf { if (it.adult) it.total else 0 },
        )
    }

    /** [since]: only what was added after then (seconds). */
    suspend fun titles(series: Boolean, shelf: VodShelf, sort: VodSort, limit: Int, offset: Int = 0, since: Long = 0): List<VodTitle> = withContext(Dispatchers.IO) {
        val where = StringBuilder("series = ? AND adult = ? AND versions > 0")
        val args = arrayListOf<Any>(if (series) 1 else 0, if (shelf == VodShelf.Adult) 1 else 0)
        if (shelf != VodShelf.Adult) {
            where.append(" AND (languages & ?) != 0")
            args += if (shelf is VodShelf.Language) 1L shl shelf.index else mine
        }
        when (shelf) {
            is VodShelf.Of -> { where.append(" AND (genres & ?) != 0"); args += shelf.genre.bit }
            VodShelf.Uhd -> { where.append(" AND (uhd & ?) != 0"); args += mine }
            VodShelf.Waiting -> where.append(" AND genres = 0 AND state = 0")
            // (Without TMDB nothing is being looked up, so they're all here.)
            VodShelf.Other -> where.append(if (tmdb.enabled) " AND genres = 0 AND state != 0" else " AND genres = 0")
            // Without TMDB there's only the provider's own rating; a perfect ten there means nobody has rated it.
            VodShelf.TopRated -> where.append(if (tmdb.enabled) " AND votes >= ${if (series) 200 else 500}" else " AND rating < 9.6 AND rating > 0")
            else -> Unit
        }
        if (since > 0) { where.append(" AND added > ?"); args += since }
        val order = when (sort) {
            VodSort.Popular -> "popularity DESC, added DESC"
            VodSort.New -> "added DESC, popularity DESC"
            VodSort.Rating -> "(CASE WHEN votes >= 50 THEN rating ELSE rating / 10 END) DESC, votes DESC"
            VodSort.Name -> "name COLLATE NOCASE"
        }
        dao.list(SimpleSQLiteQuery("SELECT * FROM vod_titles WHERE $where ORDER BY ${if (shelf == VodShelf.TopRated && sort == VodSort.Rating) "rating DESC" else order}, id LIMIT $limit OFFSET $offset", args.toTypedArray()))
    }

    /** Popular titles in any of these TMDB genres, for a row made to your taste. */
    suspend fun inGenres(series: Boolean, tmdbGenres: List<Int>, limit: Int): List<VodTitle> = withContext(Dispatchers.IO) {
        val bits = VodNames.genreBits(tmdbGenres)
        if (bits == 0) return@withContext emptyList()
        // In all of them where there are several ("sci-fi thrillers"), the well liked ones.
        dao.list(
            SimpleSQLiteQuery(
                "SELECT * FROM vod_titles WHERE series = ? AND adult = 0 AND versions > 0 AND (languages & ?) != 0 AND (genres & ?) = ? AND rating >= 6.3 ORDER BY popularity DESC, id LIMIT $limit",
                arrayOf<Any>(if (series) 1 else 0, mine, bits, bits),
            ),
        )
    }

    /** Which of these IMDb ids your provider has. */
    suspend fun have(series: Boolean, imdbIds: List<String>): Set<String> = withContext(Dispatchers.IO) { imdbIds.chunked(900).flatMap { dao.whichImdb(series, it) }.toSet() }

    // ------------------------------------------------------------------ one title

    /** The title behind a page's or episode's id: "tt0111161", "vod_123" or "vod_123:1:2". */
    suspend fun title(id: String): VodTitle? = withContext(Dispatchers.IO) {
        val bare = id.substringBefore(':')
        if (bare.startsWith("tt")) return@withContext dao.byImdb(bare)
        val n = bare.substringAfter('_', "").toLongOrNull() ?: return@withContext null
        dao.titles(listOf(n)).firstOrNull() ?: dao.alias(n)?.let { dao.titles(listOf(it)).firstOrNull() }
    }

    /** Its IMDb id, which everything else in Axon goes by (trailers, subtitles, Continue watching): asked for once. */
    suspend fun imdb(t: VodTitle): String? = withContext(Dispatchers.IO) {
        if (t.imdbId != null || t.tmdbId == 0L || t.adult || t.state != VodStore.FOUND || !tmdb.enabled) return@withContext t.imdbId
        val id = tmdb.imdbId(TmdbItem(t.tmdbId, if (t.series) "series" else "movie", t.name, null, null, null)) ?: return@withContext null
        dao.titles(listOf(t.id)).firstOrNull()?.let { dao.updateTitle(it.copy(imdbId = id)) }
        id
    }

    fun preview(t: VodTitle, id: String = t.imdbId ?: idFor(t)): MetaPreview = MetaPreview(
        id = id, type = if (t.series) "series" else "movie", name = t.name, poster = t.poster, posterShape = "poster", background = t.backdrop, logo = null,
        description = t.overview, releaseInfo = t.year.takeIf { it > 0 }?.toString(),
        imdbRating = t.rating.takeIf { it > 0 }?.let { String.format(java.util.Locale.UK, "%.1f", it) },
        genres = VodNames.Genre.entries.filter { t.genres and it.bit != 0 }.map { it.label },
    )

    /** Titles as cards, each once (a list can't have the same one twice). */
    fun cards(titles: List<VodTitle>): List<MetaPreview> = titles.map { preview(it) }.distinctBy { it.id }

    private class Info(val json: JSONObject?, val at: Long = System.currentTimeMillis())
    private val infos = ConcurrentHashMap<String, Info>()

    private suspend fun info(item: VodItem): JSONObject? {
        val key = "${item.playlistId}|${item.series}|${item.remoteId}"
        infos[key]?.takeIf { System.currentTimeMillis() - it.at < 30 * 60_000L }?.let { return it.json }
        val o = withContext(Dispatchers.IO) { runCatching { repo.vodInfo(item.playlistId, item.series, item.remoteId) }.getOrNull() } ?: return null
        if (infos.size > 40) infos.clear()
        infos[key] = Info(o)
        return o
    }

    private fun JSONObject.text(vararg names: String): String? =
        names.firstNotNullOfOrNull { n -> if (isNull(n)) null else optString(n).trim().takeIf { it.isNotEmpty() && it != "null" && it != "[]" } }

    private class Episode(val id: String, val season: Int, val number: Int, val title: String, val ext: String, val info: JSONObject?)

    /** The episodes in a provider's answer: seasons as a list or by number, whichever it sends. */
    private fun episodes(o: JSONObject?): List<Episode> {
        val all = o?.opt("episodes") ?: return emptyList()
        val seasons: List<Pair<Int, JSONArray>> = when (all) {
            is JSONObject -> all.keys().asSequence().mapNotNull { k -> all.optJSONArray(k)?.let { (k.toIntOrNull() ?: 0) to it } }.toList()
            is JSONArray -> (0 until all.length()).mapNotNull { i -> all.optJSONArray(i)?.let { i to it } }
            else -> emptyList()
        }
        return seasons.flatMap { (n, list) ->
            (0 until list.length()).mapNotNull { i ->
                val e = list.optJSONObject(i) ?: return@mapNotNull null
                val id = e.text("id") ?: return@mapNotNull null
                Episode(id, e.text("season")?.toIntOrNull() ?: n, e.text("episode_num")?.toIntOrNull() ?: (i + 1), e.text("title").orEmpty(), e.text("container_extension") ?: "mp4", e.optJSONObject("info"))
            }
        }
    }

    /** The versions of a title, the one Axon would play first: your language, then the best picture. */
    private suspend fun versions(t: VodTitle): List<VodItem> {
        val my = myLanguage
        return withContext(Dispatchers.IO) { dao.items(t.id) }.sortedWith(compareBy({ it.language != my && it.language != 0 }, { it.cam }, { -it.quality }))
    }

    /** A title's page made from what the provider and TMDB say, for titles no add-on knows. [id]: what the page goes by. */
    suspend fun detail(t: VodTitle, id: String): MetaDetail? {
        val items = versions(t)
        val first = items.firstOrNull() ?: return null
        val o = info(first)
        val i = o?.optJSONObject("info")
        fun names(s: String?) = s?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val p = preview(t, id)
        val back = i?.opt("backdrop_path").let { b -> (if (b is JSONArray) b.optString(0) else b as? String)?.takeIf { it.startsWith("http") } }
        // A series can be split over several of the provider's entries: all of their episodes, each once.
        val videos = if (!t.series) emptyList() else items.take(6).flatMap { episodes(info(it)) }
            .distinctBy { it.season to it.number }.sortedWith(compareBy({ if (it.season == 0) Int.MAX_VALUE else it.season }, { it.number }))
            .map { e ->
                Video(
                    id = "$id:${e.season}:${e.number}", title = episodeTitle(e.title, t.name, e.number), season = e.season, episode = e.number,
                    released = e.info?.text("air_date", "releasedate", "release_date")?.takeIf { d -> Regex("\\d{4}-\\d\\d-\\d\\d.*").matches(d) }?.take(10)?.plus("T00:00:00.000Z"),
                    thumbnail = e.info?.text("movie_image", "cover_big")?.takeIf { it.startsWith("http") }, overview = e.info?.text("plot", "overview"),
                )
            }
        return MetaDetail(
            preview = p.copy(
                poster = p.poster ?: i?.text("movie_image", "cover_big", "cover")?.takeIf { it.startsWith("http") }, background = p.background ?: back,
                description = p.description ?: i?.text("plot", "description"), genres = p.genres.ifEmpty { names(i?.text("genre")) },
            ),
            runtime = i?.text("duration_secs")?.toIntOrNull()?.takeIf { it > 60 }?.let { "${it / 60} min" } ?: i?.text("episode_run_time")?.toIntOrNull()?.takeIf { it > 0 }?.let { "$it min" },
            cast = names(i?.text("cast", "actors")), directors = names(i?.text("director")), videos = videos,
            trailerYoutube = i?.text("youtube_trailer")?.takeIf { Regex("[\\w-]{11}").matches(it) }, released = i?.text("releasedate", "releaseDate"),
        )
    }

    /** Providers write "EN - The Bear (2022) - S01E02 - Hands": the episode's own name only. */
    private fun episodeTitle(raw: String, show: String, number: Int): String {
        val after = Regex("(?i)s\\d{1,3}\\s*[.x-]?\\s*e\\d{1,4}\\s*[-–:.]*\\s*").find(raw)?.let { raw.substring(it.range.last + 1) } ?: raw
        val t = after.trim(' ', '-', '–', ':')
        return if (t.isEmpty() || VodNames.simple(t) == VodNames.simple(show)) "Episode $number" else t
    }

    /** The versions of a film or an episode, as sources to play. Empty when the provider hasn't got it. */
    suspend fun sources(type: String, videoId: String): List<StreamItem> {
        val t = title(videoId) ?: return emptyList()
        val my = myLanguage
        val names = withContext(Dispatchers.IO) { repo.playlistsOnce() }.associate { it.id to it.name }
        fun source(v: VodItem, link: String, what: String) = StreamItem(
            addonName = names[v.playlistId] ?: "Your playlist", url = link, infoHash = null, fileIdx = null, externalUrl = null, ytId = null,
            name = listOfNotNull(
                when (v.quality) { 4 -> "4K"; 3 -> "1080p"; 2 -> "720p"; 1 -> "480p"; else -> null },
                VodNames.LANGUAGES[v.language].second.takeIf { v.language != 0 }, "Cinema recording".takeIf { v.cam },
            ).joinToString(" · ").ifEmpty { "Standard" },
            description = what, headers = emptyMap(), filename = null, bingeGroup = "$VOD_LINK${v.playlistId}:${v.remoteId}".takeIf { v.series },
            nudge = (if (v.language != my && v.language != 0) -50_000 else 0) + (if (v.cam) -20_000 else 0),
        )
        val items = versions(t)
        if (type != "series") return items.map { source(it, "${VOD_LINK}m:${it.playlistId}:${it.remoteId}.${it.ext}", it.name) }
        val at = videoId.split(':')
        val season = at.getOrNull(at.size - 2)?.toIntOrNull() ?: return emptyList()
        val number = at.last().toIntOrNull() ?: return emptyList()
        return items.take(6).mapNotNull { v ->
            val e = episodes(info(v)).firstOrNull { it.season == season && it.number == number } ?: return@mapNotNull null
            source(v, "${VOD_LINK}s:${v.playlistId}:${e.id}.${e.ext.filter { c -> c.isLetterOrDigit() }}", v.name + if (e.title.isNotBlank()) "\n${e.title}" else "")
        }
    }

    companion object {
        private const val BATCH = 500
        private const val NEW_FIRST = 120
        /** Raised when Axon gets better at finding titles on TMDB. */
        private const val FINDING = "3"
        private const val RULES = "rules"
        private const val SYNCED = "synced"
        private const val FROM = "from"
        private const val POPULAR = "popular"
        private const val NEWEST = "newest"
        private const val SWEEP = "sweep:"
        private const val SWEPT = "swept:"

        /** The id a title goes by in Axon when it has no IMDb one. Adult titles have their own kind: nothing about them is kept. */
        fun idFor(t: VodTitle): String = (if (t.adult) "vodx_" else "vod_") + t.id

        fun isOwn(id: String): Boolean = id.startsWith("vod_") || id.startsWith("vodx_")

        fun isAdult(id: String): Boolean = id.startsWith("vodx_")
    }
}
