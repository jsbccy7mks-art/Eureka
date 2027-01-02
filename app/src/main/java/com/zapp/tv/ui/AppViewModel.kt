package com.zapp.tv.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import com.zapp.tv.BuildConfig
import com.zapp.tv.ZappApp
import com.zapp.tv.data.ALL_PLAYLISTS
import com.zapp.tv.data.Channel
import com.zapp.tv.data.ChannelSort
import com.zapp.tv.data.ChannelTags
import com.zapp.tv.data.CountryCount
import com.zapp.tv.data.CategoryView
import com.zapp.tv.data.ChannelRow
import com.zapp.tv.data.FAVORITES
import com.zapp.tv.data.GuideInfo
import com.zapp.tv.data.ProgrammeHit
import com.zapp.tv.data.Playlist
import com.zapp.tv.data.RECENT
import com.zapp.tv.data.Programme
import com.zapp.tv.data.Scope
import com.zapp.tv.data.SetupServer
import com.zapp.tv.data.TYPE_XTREAM
import com.zapp.tv.data.Updater
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class PlaylistItem(val playlist: Playlist, val channelCount: Int, val catchupCount: Int = 0)

/** A line in the category list. [ref] is the category's own id (for hiding and moving it). */
data class CategoryItem(val id: Long?, val name: String, val count: Int, val ref: String? = null, val hidden: Boolean = false, /** A country in the Tidy list: whether its subjects are showing. */ val open: Boolean? = null, /** Inside a country. */ val inside: Boolean = false)

/** The "Hidden categories" line at the bottom of the category list. */
const val HIDDEN_CATEGORIES = -4L

/** Raised when the guide is put together in a new way (1: backup guides), so it is fetched again. */
private const val GUIDE_RULES = 4

/** A line in the Country list: [code] is null for every country. */
data class CountryOption(val code: String?, val label: String, val count: Int)

/** A programme you asked to be told about when it starts. Channel id and name only, no links. */
data class Reminder(val playlistId: Long, val channelId: Long, val channelName: String, val title: String, val start: Long, val stop: Long)

private const val INSTALLING = "Installing the update. Axon closes when it's done, so open it again from your TV's home screen."

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Updater.Release) : UpdateState
    data class Downloading(val release: Updater.Release, val progress: Float) : UpdateState
    data class Installing(val release: Updater.Release) : UpdateState
    data class Failed(val message: String, val release: Updater.Release?) : UpdateState
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app), SetupServer.Handler {

    private val zapp = app as ZappApp
    private val repo = zapp.repository
    val settings = zapp.settings
    val setupServer = SetupServer(app, this)

    // ------------------------------------------------------------ playlists

    val playlists: StateFlow<List<PlaylistItem>> =
        combine(repo.playlists, repo.channelCounts, repo.catchupCounts) { list, counts, catchup ->
            val byId = counts.associate { it.playlistId to it.total }
            val catchupById = catchup.associate { it.playlistId to it.total }
            list.map { PlaylistItem(it, byId[it.id] ?: 0, catchupById[it.id] ?: 0) }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** False until the database has answered once, so the welcome screen doesn't flash. */
    var loaded by mutableStateOf(false)
        private set

    // ------------------------------------------------------------ what is being browsed

    private val scopeFlow = MutableStateFlow<Scope?>(null)
    val scope: StateFlow<Scope?> = scopeFlow

    /** Live TV's Country filter ("UK"), or null for every country. */
    private val countryFlow = MutableStateFlow(settings.liveCountry)
    val country: StateFlow<String?> = countryFlow

    fun setCountry(code: String?) {
        settings.liveCountry = code
        countryFlow.value = code
        val s = scopeFlow.value ?: return
        // A category may have none of the country's channels, so it goes back to All channels (your own lists stay).
        if (!s.tidy && s.country != code) scopeFlow.value = s.copy(country = code, categoryId = if (s.special) s.categoryId else null)
    }

    /** The countries found in the channels being browsed (the UK first, then the biggest), for the Country list. */
    val countryOptions: StateFlow<List<CountryOption>> = scopeFlow
        .map { it?.playlistId }
        .distinctUntilChanged()
        .flatMapLatest { pid -> if (pid == null) flowOf(emptyList<CountryCount>()) else repo.countryCounts(pid) }
        .combine(countryFlow) { counts, chosen ->
            val total = counts.sumOf { it.total }
            val found = counts.mapNotNull { c -> c.country?.let { CountryOption(it, ChannelTags.countryShort(it), c.total) } }
                .sortedWith(compareBy<CountryOption>({ it.code != "UK" }, { -it.count }))
                // A country you chose stays in the list even where it has no channels, so you can see why a list is empty.
                .let { list -> if (chosen != null && list.none { it.code == chosen }) list + CountryOption(chosen, ChannelTags.countryShort(chosen), 0) else list }
            if (found.isEmpty()) emptyList<CountryOption>() else listOf(CountryOption(null, "All countries", total)) + found
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // ---- the Tidy list (each channel once, by country and subject) or the provider's own

    /** The country that's open in the category list, or null when they're all closed. */
    private val openCountryFlow = MutableStateFlow<String?>(null)

    /** The list is being made for the first time. */
    var tidyBusy by mutableStateOf(false)
        private set

    /** A list to start from: where you last were in the Tidy one, or all of the provider's. */
    private fun startScope(playlistId: Long, categoryId: Long? = null): Scope =
        if (!settings.liveTidy) Scope(playlistId, categoryId, countryFlow.value)
        else Scope(playlistId, categoryId, settings.tidyCountry, tidy = true, genre = com.zapp.tv.data.Tidy.Genre.entries.firstOrNull { it.name == settings.tidyGenre })

    private val recentListFlow = MutableStateFlow(settings.recentList)

    /** Shows or hides Recently watched above the categories. */
    fun setRecentList(on: Boolean) {
        settings.recentList = on
        recentListFlow.value = on
        val s = scopeFlow.value ?: return
        if (!on && s.recent) scopeFlow.value = startScope(s.playlistId)
    }

    fun setTidy(on: Boolean) {
        if (settings.liveTidy == on) return
        settings.liveTidy = on
        val s = scopeFlow.value ?: return
        scopeFlow.value = startScope(s.playlistId)
        if (on) openCountryFlow.value = settings.tidyCountry
    }

    fun setRegion(region: String) {
        if (settings.liveRegion == region) return
        settings.liveRegion = region
        remakeTidy(0)
        showToast("BBC One, ITV1 and the like are now for $region")
    }

    /** OK on a country: its subjects open under it, or close again. */
    fun toggleCountry(code: String) {
        openCountryFlow.value = if (openCountryFlow.value == code) null else code
    }

    private var tidyJob: kotlinx.coroutines.Job? = null

    /** Makes the Tidy list again in a moment (several changes in a row are one). */
    private fun remakeTidy(wait: Long = 2_000) {
        tidyJob?.cancel()
        tidyJob = viewModelScope.launch {
            delay(wait)
            try {
                repo.tidy.build()
                settings.tidyMade = com.zapp.tv.data.Tidy.VERSION
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // The one there was stays; it's tried again the next time Axon opens.
                settings.tidyMade = 0
            }
        }
    }

    /** Every version of [channel], for the player's Versions. */
    suspend fun versions(channel: Channel): List<com.zapp.tv.data.TidyList.Version> = repo.tidy.versions(channel, scopeFlow.value?.all == true)

    /** A version chosen in the player: used from now on. */
    fun pickVersion(channel: Channel) {
        viewModelScope.launch { repo.tidy.pick(channel) }
    }

    /** [channel] won't play: the next version of it, if there's another to try (only in the Tidy list). */
    suspend fun nextVersion(channel: Channel): Channel? =
        if (!settings.liveTidy) null else repo.tidy.nextAfterFailure(channel, scopeFlow.value?.all == true)

    /** What a channel's picture turned out to be. The Tidy list uses it from the next time Axon opens, so nothing moves about now. */
    fun sawPicture(channel: Channel, height: Int) {
        viewModelScope.launch { if (repo.tidy.sawPicture(channel, height)) settings.tidyMade = 0 }
    }

    suspend fun rateOf(channel: Channel): Float? = repo.tidy.rateOf(channel)

    suspend fun sawRate(channel: Channel, fps: Float) = repo.tidy.sawRate(channel, fps)

    /** How channel lists are ordered (Settings, Live TV): number, name or your own order. */
    private val sortFlow = MutableStateFlow(settings.channelSort)
    val channelSort: StateFlow<Int> = sortFlow

    fun setChannelSort(sort: Int) {
        settings.channelSort = sort
        sortFlow.value = sort
    }

    val channels: Flow<PagingData<ChannelRow>> = combine(scopeFlow.filterNotNull(), sortFlow) { s, sort -> s to sort }
        .flatMapLatest { (s, sort) -> repo.channels(s, sort) }
        .cachedIn(viewModelScope)

    /** Guide grid: "On now only" filter, remembered between visits. */
    private val liveOnlyFlow = MutableStateFlow(settings.guideLiveOnly)
    val guideLiveOnly: StateFlow<Boolean> = liveOnlyFlow

    fun toggleGuideLiveOnly() {
        val v = !liveOnlyFlow.value
        liveOnlyFlow.value = v
        settings.guideLiveOnly = v
    }

    val guideChannels: Flow<PagingData<ChannelRow>> = combine(scopeFlow.filterNotNull(), liveOnlyFlow, sortFlow) { s, live, sort -> Triple(s, live, sort) }
        .flatMapLatest { (s, live, sort) -> repo.guideChannels(s, live, sort) }
        .cachedIn(viewModelScope)

    suspend fun guideInfo(playlistId: Long): GuideInfo = repo.guideInfo(playlistId)

    // ---- one channel's guide, and the backup guides

    suspend fun guideCoverage(playlistId: Long) = repo.guideCoverage(playlistId)

    suspend fun findGuideChannels(playlistId: Long, words: String) = repo.findGuideChannels(playlistId, words)

    suspend fun guideOf(channel: Channel) = repo.guideOf(channel)

    suspend fun guideName(m: com.zapp.tv.data.GuideMap) = repo.guideName(m)

    fun guideLabel(source: String) = repo.guideLabel(source)

    fun chooseGuide(channel: Channel, source: String, guideId: String, shift: Int) {
        showToast("Getting the guide for ${channel.name}…")
        viewModelScope.launch {
            try {
                val n = repo.chooseGuide(channel, source, guideId, shift)
                repo.refreshNowPlaying()
                val now = System.currentTimeMillis()
                val on = repo.programmeAt(channel.copy(epgId = com.zapp.tv.data.BackupGuides.storeKey(source.substringBefore(':'), guideId, shift)), now)
                showToast(if (on != null) "On now: ${on.title}" else if (n > 0) "Guide set" else "That guide channel has nothing on at the moment", 4_000)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showToast("Couldn't get that guide: ${e.message ?: "unknown error"}", 4_000)
            }
        }
    }

    fun automaticGuide(channel: Channel) {
        viewModelScope.launch {
            repo.automaticGuide(channel)
            refreshGuide(listOf(channel.playlistId), manual = true)
        }
    }

    /** The choice of backup guides changed: the guide is put together again. */
    fun setBackupGuides(countries: Set<String>, links: List<String>) {
        if (countries == settings.guideCountries && links == settings.guideLinks) return
        settings.guideCountries = countries
        settings.guideLinks = links
        refreshGuideAll()
    }

    suspend fun guideUrl(playlistId: Long): String = repo.guideUrlShown(playlistId)

    fun saveGuideUrl(playlistId: Long, url: String, onDone: () -> Unit) {
        viewModelScope.launch {
            repo.setGuideUrl(playlistId, url)
            onDone()
            if (url.isBlank()) showToast("Guide link removed") else refreshGuide(listOf(playlistId), manual = true)
        }
    }

    // ------------------------------------------------------------ search

    data class SearchResults(val query: String, val channels: List<ChannelRow>, val programmes: List<ProgrammeHit>)

    private val searchQuery = MutableStateFlow("")
    var searchText by mutableStateOf("")
        private set

    fun setSearch(text: String) {
        searchText = text
        searchQuery.value = text
    }

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    val searchResults: StateFlow<SearchResults?> = searchQuery
        .debounce(300)
        .map { it.trim() }
        .distinctUntilChanged()
        .map { q ->
            if (q.length < 2) {
                null
            } else {
                val prefer = scopeFlow.value?.playlistId ?: -1L
                SearchResults(q, repo.searchChannels(q, prefer), repo.searchProgrammes(q))
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    suspend fun channelById(id: Long): Channel? = repo.channel(id)

    // ------------------------------------------------------------ sports

    val sports get() = zapp.sports
    val football get() = zapp.football

    val musicAddons get() = zapp.music
    val musicDiscovery get() = zapp.musicDiscovery
    val ytMusic get() = zapp.ytMusic
    val youtube get() = zapp.youtube
    val musicLibrary get() = zapp.musicLibrary
    val musicHistory get() = zapp.musicHistory
    val musicPlays get() = zapp.musicPlays

    /** Bumped when music add-ons change, so the Music page re-reads them. */
    var musicTick by mutableStateOf(0)
    var followedTeams by mutableStateOf<List<com.zapp.tv.data.SportTeam>>(emptyList())
        private set
    var followedLeagues by mutableStateOf<List<String>>(emptyList())
        private set
    private var teamFixtures by mutableStateOf<List<com.zapp.tv.data.SportEvent>>(emptyList())
    private var leagueFixtures by mutableStateOf<List<com.zapp.tv.data.SportEvent>>(emptyList())

    /** Matches for the teams and leagues you follow. A team's match that's also in a followed league is shown once. */
    val fixtures: List<com.zapp.tv.data.SportEvent>
        get() {
            val leagues = leagueFixtures
            if (leagues.isEmpty()) return teamFixtures
            fun k(n: String?) = n?.lowercase()?.filter { it.isLetter() }?.take(4)
            val extra = teamFixtures.filterNot { t ->
                leagues.any { l -> kotlin.math.abs(l.start - t.start) < 45 * 60_000L && (k(l.home) == k(t.home) || k(l.away) == k(t.away)) }
            }
            return (leagues + extra).sortedBy { it.start }
        }
    var fixturesLoading by mutableStateOf(false)
        private set
    private var fixturesAt = 0L

    /** Fight sports this profile follows (UFC, boxing), by id. */
    var followedFights by mutableStateOf<List<String>>(emptyList())
        private set
    private var fightEvents by mutableStateOf<List<com.zapp.tv.data.SportEvent>>(emptyList())
    private var fightsAt = 0L

    /** Every upcoming fight and the latest results for the fight sports you follow. */
    val fights: List<com.zapp.tv.data.SportEvent>
        get() {
            val names = com.zapp.tv.data.Sports.FIGHT_SPORTS.filter { it.id in followedFights }.map { it.name }
            return fightEvents.filter { it.league in names }
        }

    /** Music searches, newest first (for suggestions before you type). */
    fun musicRecentSearches(): List<String> = settings.musicSearches

    fun musicRecent(q: String) {
        val t = q.trim()
        if (t.length < 2 || settings.incognito) return
        settings.musicSearches = (listOf(t) + settings.musicSearches.filterNot { it.equals(t, true) }).take(10)
    }

    /** Goalscorers and minutes for live and recent football matches (from ESPN), by match id. */
    var matchGoals by mutableStateOf<Map<String, List<com.zapp.tv.data.MatchGoal>>>(emptyMap())
        private set
    private var goalsJob: kotlinx.coroutines.Job? = null

    private fun refreshGoals() {
        if (goalsJob?.isActive == true) return
        val list = fixtures
        goalsJob = viewModelScope.launch {
            val found = runCatching { zapp.espnScores.goals(list) }.getOrDefault(emptyMap())
            // Keep what's known for matches ESPN didn't answer for this time.
            if (found.isNotEmpty()) matchGoals = matchGoals + found
        }
    }

    /** The sports services this profile has. */
    var sportsServices by mutableStateOf<Set<String>>(emptySet())
        private set
    private var listedOn by mutableStateOf<Map<String, com.zapp.tv.data.WhereOn>>(emptyMap())
    private var listedJob: kotlinx.coroutines.Job? = null
    private var listedAt = 0L

    /** Looks up who's showing what's coming up (at most every ten minutes). */
    private fun refreshListed(force: Boolean) {
        val now = System.currentTimeMillis()
        if (listedJob?.isActive == true || (!force && now - listedAt < 10 * 60_000L)) return
        val list = fights + fixtures
        if (list.isEmpty()) return
        listedAt = now
        listedJob = viewModelScope.launch {
            val found = runCatching { sports.listed(list) }.getOrDefault(emptyMap())
            if (found.isNotEmpty()) listedOn = listedOn + found
        }
    }

    /** Who shows this in the UK: from its listing, or who usually has the competition. Null when it's over or not known. */
    fun whereOn(e: com.zapp.tv.data.SportEvent): com.zapp.tv.data.WhereOn? {
        if (e.finished || e.off) return null
        val zuffa = e.fight && e.title.startsWith("Zuffa Boxing", ignoreCase = true)
        val w = listedOn[e.id]
            ?: if (zuffa) com.zapp.tv.data.WhereOn(listOf(com.zapp.tv.data.UkServices.SKY), false) else com.zapp.tv.data.UkServices.usual(e.league, e.start, e.timed)
        return w?.yoursFirst(sportsServices)
    }

    fun setSportsService(name: String, on: Boolean) {
        sports.setServices(sports.services().filter { it != name } + if (on) listOf(name) else emptyList())
        sportsServices = sports.services().toSet()
    }

    /** Why league matches couldn't be shown, if they couldn't. */
    var leagueProblem by mutableStateOf<String?>(null)
        private set

    /**
     * Reloads what this profile follows and its matches. Teams are fetched at most every 10 minutes
     * unless asked; leagues are cached by [com.zapp.tv.data.FootballData] (a minute while anything is live).
     */
    fun refreshSports(force: Boolean = false) {
        followedTeams = sports.followed()
        followedLeagues = football.followed()
        followedFights = sports.followedFights()
        sportsServices = sports.services().toSet()
        if (followedTeams.isEmpty()) teamFixtures = emptyList()
        if (followedLeagues.isEmpty() || !football.hasKey) leagueFixtures = emptyList()
        if (followedFights.isEmpty()) fightEvents = emptyList()
        val teamsDue = followedTeams.isNotEmpty() && (force || System.currentTimeMillis() - fixturesAt > 10 * 60_000L || teamFixtures.isEmpty())
        val leaguesDue = followedLeagues.isNotEmpty() && football.hasKey
        val fightsDue = followedFights.isNotEmpty() && (force || System.currentTimeMillis() - fightsAt > 10 * 60_000L || fightEvents.isEmpty())
        if (!teamsDue && !leaguesDue && !fightsDue) return
        fixturesLoading = true
        viewModelScope.launch {
            try {
                if (leaguesDue) {
                    leagueFixtures = football.matches(followedLeagues, force)
                    leagueProblem = football.problem
                }
                if (teamsDue) {
                    teamFixtures = sports.fixtures(followedTeams)
                    fixturesAt = System.currentTimeMillis()
                }
                if (fightsDue) {
                    // A failed fetch comes back empty: keep what's shown rather than blanking it.
                    val got = zapp.espnScores.withTimes(sports.fights(followedFights))
                    if (got.isNotEmpty() || force || fightEvents.isEmpty()) fightEvents = got
                    fightsAt = System.currentTimeMillis()
                }
                refreshTables()
                refreshGoals()
                refreshListed(force)
                matchGuide()
                if (pastShows != null) refreshHighlights()
            } finally {
                fixturesLoading = false
            }
        }
    }

    var leagueTables by mutableStateOf<List<com.zapp.tv.data.LeagueTable>>(emptyList())
        private set

    /** Tables for the leagues your teams play in. */
    fun refreshTables() {
        if (followedTeams.isEmpty() || !football.hasKey) {
            leagueTables = emptyList()
            return
        }
        viewModelScope.launch { leagueTables = football.tablesFor(followedTeams, followedLeagues) }
    }

    /** Live scores: refetches the leagues (the client keeps calls inside the free plan's limit). */
    fun refreshLiveScores() {
        if (followedLeagues.isEmpty() || !football.hasKey) {
            refreshGoals()
            return
        }
        viewModelScope.launch {
            leagueFixtures = football.matches(followedLeagues, force = true)
            leagueProblem = football.problem
            refreshGoals()
        }
    }

    /** While a fight night is on, picks up results every five minutes. */
    fun refreshLiveFights() {
        if (followedFights.isEmpty() || System.currentTimeMillis() - fightsAt < 5 * 60_000L) return
        fightsAt = System.currentTimeMillis()
        viewModelScope.launch {
            val got = zapp.espnScores.withTimes(sports.fights(followedFights))
            if (got.isNotEmpty()) fightEvents = got
        }
    }

    fun followFight(id: String, on: Boolean) {
        val list = sports.followedFights().filter { it != id } + if (on) listOf(id) else emptyList()
        sports.setFollowedFights(list)
        refreshSports(force = true)
    }

    fun followLeague(code: String, on: Boolean) {
        val list = football.followed().filter { it != code } + if (on) listOf(code) else emptyList()
        football.setFollowed(list)
        refreshSports(force = true)
    }

    /** Sets (or removes) a reminder for a match found in the guide. */
    fun remindHit(h: com.zapp.tv.data.ProgrammeHit) {
        viewModelScope.launch {
            val ch = repo.channel(h.channelId) ?: return@launch
            val on = reminders.any { it.playlistId == ch.playlistId && it.channelName == ch.name && it.start == h.start }
            reminders = if (on) {
                reminders.filterNot { it.playlistId == ch.playlistId && it.channelName == ch.name && it.start == h.start }
            } else {
                reminders + Reminder(ch.playlistId, ch.id, ch.name, h.title, h.start, h.stop)
            }
            saveReminders()
            val at = android.text.format.DateFormat.getTimeFormat(getApplication<Application>()).format(h.start)
            showToast(if (on) "Reminder removed" else "We'll remind you at $at when it starts on ${ch.name}")
        }
    }

    fun hasReminder(h: com.zapp.tv.data.ProgrammeHit): Boolean = reminders.any { it.channelId == h.channelId && it.start == h.start }

    fun follow(team: com.zapp.tv.data.SportTeam, on: Boolean) {
        val list = sports.followed().filter { it.id != team.id } + if (on) listOf(team) else emptyList()
        sports.setFollowed(list)
        refreshSports(force = true)
    }

    /** Which channels your guide has for what's coming up: worked out after each guide update and kept, so cards know at once. */
    private var guideMatches by mutableStateOf(com.zapp.tv.data.GuideMatches())
    private val guideMatchesFile = File(zapp.filesDir, "guide_matches.json")
    private val guideMatchesLoaded = viewModelScope.launch {
        val had = withContext(Dispatchers.IO) { runCatching { guideMatchesFile.readText() }.getOrNull() } ?: return@launch
        guideMatches = com.zapp.tv.data.GuideMatches.fromJson(had).trimmed(System.currentTimeMillis())
    }

    /** The channels already found for this one; null when nobody has looked yet. */
    fun savedHits(e: com.zapp.tv.data.SportEvent): List<com.zapp.tv.data.ProgrammeHit>? = guideMatches.ready(e.id, e.start, System.currentTimeMillis())

    /** Where a match is on in your TV guide: what's saved, or a look now if there's nothing saved (or its channel has gone). */
    suspend fun channelsFor(e: com.zapp.tv.data.SportEvent): List<com.zapp.tv.data.ProgrammeHit> {
        guideMatchesLoaded.join()
        savedHits(e)?.let { hits -> if (hits.isEmpty() || repo.channel(hits[0].channelId) != null) return hits }
        return findInGuide(e)
    }

    private suspend fun findInGuide(e: com.zapp.tv.data.SportEvent): List<com.zapp.tv.data.ProgrammeHit> {
        val asked = System.currentTimeMillis()
        val hits = try {
            if (e.fight) {
                val pair = if (e.home != null && e.away != null) e.home to e.away else com.zapp.tv.data.Sports.fighters(e.title)
                val surnames = listOfNotNull(pair?.first, pair?.second).mapNotNull { com.zapp.tv.data.Sports.surname(it) }
                repo.channelsForFight(surnames, com.zapp.tv.data.Sports.fightEventName(e.title), e.start)
            } else {
                repo.channelsFor(e.home, e.away, e.start)
            }
        } catch (x: CancellationException) {
            throw x
        } catch (x: Exception) {
            return emptyList()
        }
        guideMatches = guideMatches.with(e.id, com.zapp.tv.data.SavedMatch(e.start, asked, hits))
        return hits
    }

    // ---- sport to watch again

    /** Highlights of what you follow that catch-up still has, newest first. */
    var highlights by mutableStateOf<List<com.zapp.tv.data.SportReplay>>(emptyList())
        private set
    private var pastShows: List<com.zapp.tv.data.PastShow>? = null
    private var pastShowsAt = 0L
    private var highlightsJob: kotlinx.coroutines.Job? = null
    private var highlightsAgain = false

    /** Looks for highlights again. The guide is only gone through every ten minutes, or when it's new ([fresh]); called when the Sports page opens. */
    fun refreshHighlights(fresh: Boolean = false) {
        if (fresh) pastShowsAt = 0L
        highlightsAgain = true
        if (highlightsJob?.isActive == true) return
        highlightsJob = viewModelScope.launch {
            while (highlightsAgain) {
                highlightsAgain = false
                val now = System.currentTimeMillis()
                val teams = sports.followed().map { it.name }
                val leagues = football.followed()
                val fightIds = sports.followedFights()
                if (teams.isEmpty() && leagues.isEmpty() && fightIds.isEmpty()) {
                    highlights = emptyList()
                    continue
                }
                val events = fixtures + fights
                try {
                    val shows = pastShows?.takeIf { now - pastShowsAt < 10 * 60_000L }
                        ?: withContext(Dispatchers.IO) { repo.pastHighlights(now) }.also { pastShows = it; pastShowsAt = now }
                    highlights = withContext(Dispatchers.Default) { com.zapp.tv.data.Highlights.pick(shows, events, teams, leagues, fightIds, now) }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Without them the page is as it was.
                }
            }
        }
    }

    /** What catch-up has of a match or fight that's over: its highlights, then the whole of it. */
    suspend fun replaysOf(e: com.zapp.tv.data.SportEvent): List<com.zapp.tv.data.SportReplay> {
        val now = System.currentTimeMillis()
        val short = highlights.firstOrNull { it.event?.id == e.id }
        val whole = try {
            withContext(Dispatchers.IO) { repo.wholeOf(e, guideMatches.found[e.id]?.hits.orEmpty(), now) }
        } catch (x: CancellationException) {
            throw x
        } catch (x: Exception) {
            null
        }
        return listOfNotNull(short, whole)
    }

    /** Why there's nothing to watch again of a match that's over. */
    suspend fun noReplay(e: com.zapp.tv.data.SportEvent): String =
        if (!repo.hasCatchup()) "None of your channels have catch-up, so ${e.title} can't be watched again" else "Your catch-up channels don't have ${e.title}"

    /** The channel a replay is on, as long as the provider still has it. */
    suspend fun replayChannel(r: com.zapp.tv.data.SportReplay): Channel? = repo.channel(r.show.channelId)?.takeIf { repo.canCatchUp(it, r.show.start, r.show.stop) }

    private var matchJob: kotlinx.coroutines.Job? = null
    private var matchAgain = false

    /**
     * Finds everything coming up that hasn't been looked for since the guide last changed (and again within
     * an hour of its start), soonest first, in quiet moments, then saves it all.
     */
    private fun matchGuide() {
        matchAgain = true
        if (matchJob?.isActive == true) return
        matchJob = viewModelScope.launch {
            guideMatchesLoaded.join()
            while (matchAgain) {
                matchAgain = false
                val now = System.currentTimeMillis()
                val due = (fights + fixtures).distinctBy { it.id }
                    .filter { !it.finished && !it.off && it.start < now + 14 * 86_400_000L && guideMatches.due(it.id, it.start, now) }.sortedBy { it.start }
                if (due.isEmpty()) continue
                Backstage.quietly {
                    for (e in due) {
                        if (Backstage.film) break // The rest next time round.
                        while (Motion.moving) delay(300)
                        findInGuide(e)
                    }
                }
                val text = guideMatches.trimmed(now).toJson()
                withContext(Dispatchers.IO) {
                    runCatching {
                        val part = File(guideMatchesFile.path + ".part")
                        part.writeText(text)
                        part.renameTo(guideMatchesFile)
                    }
                }
            }
        }
    }

    /** The guide or the channels have changed: everything is looked for again. */
    private suspend fun guideChanged() {
        guideMatchesLoaded.join()
        guideMatches = guideMatches.copy(guideAt = System.currentTimeMillis())
        if (pastShows != null) refreshHighlights(fresh = true)
        refreshSports()
        matchGuide()
    }

    /**
     * The category list: your own lists, All channels and then the playlist's own categories. For all playlists at once
     * there are no provider categories. With a Country filter, counts are of that country's channels and
     * empty categories are left out.
     */
    val categories: StateFlow<List<CategoryItem>> = scopeFlow
        .map { Triple(it?.playlistId, if (it?.tidy == true) null else it?.country, it?.tidy == true) }
        .distinctUntilChanged()
        .flatMapLatest { (pid, country, tidy) ->
            if (pid == null) {
                flowOf(emptyList<CategoryItem>())
            } else if (tidy) {
                combine(repo.tidy.counts(pid), repo.favoriteCount(pid), openCountryFlow) { counts, favs, open ->
                    val countries = counts.groupBy { it.country }.mapValues { (_, l) -> l.sumOf { it.total } }.toList()
                        .sortedWith(compareBy<Pair<String, Int>>({ if (it.first == "UK") 0 else if (it.first == com.zapp.tv.data.Tidy.ADULT) 3 else if (it.first.isEmpty()) 2 else 1 }, { -it.second }))
                    buildList {
                        add(CategoryItem(RECENT, "Recently watched", -1))
                        add(CategoryItem(FAVORITES, "Favourites", favs))
                        for ((code, total) in countries) {
                            val name = com.zapp.tv.data.Tidy.countryLabel(code)
                            add(CategoryItem(com.zapp.tv.data.Tidy.headingId(code), name, total, open = open == code))
                            if (open != code) continue
                            add(CategoryItem(com.zapp.tv.data.Tidy.id(code, null), "All", total, inside = true))
                            if (code == com.zapp.tv.data.Tidy.ADULT) continue
                            val byGenre = counts.filter { it.country == code }.associate { it.category to it.total }
                            for (g in com.zapp.tv.data.Tidy.Genre.entries) byGenre[g.ordinal]?.let { add(CategoryItem(com.zapp.tv.data.Tidy.id(code, g), g.label, it, inside = true)) }
                        }
                    }
                }
            } else if (pid == ALL_PLAYLISTS) {
                combine(repo.shownCount(pid, country), repo.favoriteCount(pid), repo.catchupCount(pid, country)) { shown, favs, catchups ->
                    buildList {
                        add(CategoryItem(RECENT, "Recently watched", -1))
                        add(CategoryItem(FAVORITES, "Favourites", favs))
                        if (catchups > 0) add(CategoryItem(com.zapp.tv.data.CATCHUP, "Catch-up", catchups))
                        add(CategoryItem(null, "All channels", shown))
                    }
                }
            } else {
                combine(
                    combine(repo.categoryViews(pid), repo.categoryCounts(pid, country)) { cats, counts -> cats to counts },
                    combine(repo.favoriteCount(pid), repo.catchupCount(pid, country)) { favs, catchups -> favs to catchups },
                ) { (cats, counts), (favs, catchups) ->
                    val byCategory = counts.associate { it.categoryId to it.total }
                    val (hidden, shown) = cats.partition { it.hidden }
                    fun item(v: CategoryView) = CategoryItem(v.category.id, v.category.name, byCategory[v.category.id] ?: 0, v.category.remoteId, v.hidden)
                    // With a country chosen, categories with none of its channels are left out.
                    val own = shown.map { item(it) }.filter { country == null || it.count > 0 }
                    buildList {
                        add(CategoryItem(RECENT, "Recently watched", -1))
                        add(CategoryItem(FAVORITES, "Favourites", favs))
                        // Only when some channels have it.
                        if (catchups > 0) add(CategoryItem(com.zapp.tv.data.CATCHUP, "Catch-up", catchups))
                        // All channels leaves out hidden categories, so its count does too.
                        add(CategoryItem(null, "All channels", shown.sumOf { byCategory[it.category.id] ?: 0 } + (byCategory[null] ?: 0)))
                        addAll(own)
                        if (hidden.isNotEmpty()) {
                            add(CategoryItem(HIDDEN_CATEGORIES, "Hidden categories", hidden.size))
                            hidden.forEach { add(item(it)) }
                        }
                    }
                }
            }
        }
        .combine(recentListFlow) { list, recent -> if (recent) list else list.filter { it.id != RECENT } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** Last channel watched or focused, so lists can return to it. */
    var lastChannelUrl: String? = null

    // ------------------------------------------------------------ status

    var busy by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
        private set
    var guideStatus by mutableStateOf<String?>(null)
        private set
    var toast by mutableStateOf<ToastMessage?>(null)
        private set

    fun showToast(text: String, durationMs: Long = 2600) {
        toast = ToastMessage(text, System.nanoTime(), durationMs)
    }

    fun clearError() {
        error = null
    }

    // ------------------------------------------------------------ home rows

    /** Ticks once a minute so "on now" rows move on. */
    private val minute = kotlinx.coroutines.flow.flow {
        while (true) {
            // (Not while a film plays: the rows are out of sight, so they catch up after.)
            Backstage.awaitNoFilm(settleMs = 0)
            emit(System.currentTimeMillis())
            delay(60_000)
        }
    }

    val homeRecent: StateFlow<List<ChannelRow>> = minute
        .flatMapLatest { now -> repo.recentRows(now, 20) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val homeFavorites: StateFlow<List<ChannelRow>> = minute
        .flatMapLatest { now -> repo.favoriteRows(now, 30) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val homeOnNow: StateFlow<List<ChannelRow>> = combine(minute, scopeFlow.map { it?.playlistId }.distinctUntilChanged()) { now, pid -> now to pid }
        .flatMapLatest { (now, pid) -> if (pid == null) flowOf(emptyList()) else repo.onNowRows(pid, now, 30) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        repo.tidy.region = { settings.liveRegion }
        openCountryFlow.value = settings.tidyCountry
        repo.backupGuides = { com.zapp.tv.data.BackupGuides.sources(settings.guideCountries, settings.guideLinks) }
        viewModelScope.launch {
            // Bring older data up to date (encrypt logins) before anything reads it.
            repo.upgradeStoredData()
            // Channels stored before the tags existed are read once, in the background.
            launch {
                runCatching { repo.tagChannels() }
                // The Tidy list, when there's none yet, its rules changed, or it's learned something about the pictures.
                val none = repo.tidy.isEmpty()
                if (none || settings.tidyMade != com.zapp.tv.data.Tidy.VERSION) {
                    tidyBusy = none
                    if (!none) delay(8_000)
                    remakeTidy(0)
                    tidyJob?.join()
                    tidyBusy = false
                }
            }
            launch { settleCountry() }
            repo.playlists.collect { list ->
                repo.cacheLogins(list)
                loaded = true
                ensureScope(list)
            }
        }
        // Quietly look for a new app version 20 seconds after opening (once things have settled),
        // then every four hours while the app stays open.
        viewModelScope.launch {
            delay(20_000)
            while (true) {
                // Never in the middle of a film, or while you're moving around.
                Backstage.quietly { checkForUpdates(manual = false) }
                delay(4 * 3_600_000L)
            }
        }
        viewModelScope.launch { watchReminders() }
        // After a restore: playlists that came from the backup have no channels yet, so fetch them.
        if (settings.takeFlag(com.zapp.tv.data.Backup.REFRESH_AFTER_RESTORE)) {
            viewModelScope.launch {
                delay(1_500)
                val counts = repo.channelCounts.first().associate { it.playlistId to it.total }
                for (p in repo.playlistsOnce()) {
                    if ((counts[p.id] ?: 0) > 0) continue
                    runCatching { repo.refresh(p.id) }
                    refreshGuide(listOf(p.id), manual = false)
                }
            }
        }
        // Channel lists again once a day, so event channels have today's names: only while nothing is playing and you've
        // stopped moving around, one playlist after another, each followed by its guide.
        viewModelScope.launch {
            val tried = HashMap<Long, Long>()
            delay(40_000)
            while (true) {
                if (settings.dailyPlaylists && !Backstage.playing) Backstage.quietly {
                    val now = System.currentTimeMillis()
                    // A little under a day, or it would come later every evening. One that failed waits three hours.
                    val due = repo.playlistsOnce().filter { it.lastUpdated in 1..(now - 22 * 3_600_000L) && now - (tried[it.id] ?: 0) > 3 * 3_600_000L }
                    for (p in due) {
                        if (Backstage.playing || busy != null) break
                        tried[p.id] = now
                        try {
                            repo.refresh(p.id, byItself = true)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            continue // The list there was stays.
                        }
                        refreshGuide(listOf(p.id), manual = false)?.join()
                    }
                }
                delay(5 * 60_000L)
            }
        }
        // Automatic guide updates, checked at start and every 30 minutes while the app is open.
        viewModelScope.launch {
            delay(20_000)
            while (true) {
                opened.tryReceive()
                // The heaviest job (downloading and reading guide files): never during a film, nor
                // beside another job, and only once you've stopped moving around.
                val hours = settings.guideHours
                if (hours > 0) Backstage.quietly {
                    // The first time with new ways to fill it, straight away rather than when the old guide runs out.
                    val changed = settings.guideRules < GUIDE_RULES
                    val stale = repo.playlistsOnce().filter { changed || System.currentTimeMillis() - it.epgUpdated > hours * 3_600_000L }
                    refreshGuide(stale.map { it.id }, manual = false)?.join()
                    if (changed) settings.guideRules = GUIDE_RULES
                }
                // Or as soon as Axon is opened again: the half hour stands still while the box sleeps.
                kotlinx.coroutines.withTimeoutOrNull(30 * 60_000L) {
                    opened.receive()
                    delay(15_000)
                }
            }
        }
        // Matches and fights about to start are looked for in the guide once more.
        viewModelScope.launch {
            while (true) {
                delay(5 * 60_000L)
                matchGuide()
            }
        }
        // Keep "now playing" titles current.
        viewModelScope.launch {
            while (true) {
                delay(60_000)
                Backstage.awaitNoFilm(settleMs = 0)
                // Not under your thumb: the list is read again once you've stopped moving.
                while (Motion.moving) delay(300)
                repo.refreshNowPlaying()
            }
        }
    }

    /** The country you were in may have no channels (another playlist): the first one there is, then. */
    private suspend fun settleCountry() {
        categories.collect { list ->
            val s = scopeFlow.value ?: return@collect
            if (!s.tidy || s.special) return@collect
            val headings = list.filter { it.open != null }
            if (headings.isEmpty() || headings.any { com.zapp.tv.data.Tidy.countryOf(it.id!!) == s.country.orEmpty() }) return@collect
            val first = com.zapp.tv.data.Tidy.countryOf(headings.first().id!!)
            openCountryFlow.value = first
            scopeFlow.value = s.copy(country = first, genre = null)
        }
    }

    private fun ensureScope(list: List<Playlist>) {
        if (list.isEmpty()) {
            scopeFlow.value = null
            return
        }
        val current = scopeFlow.value
        // Every playlist at once stays while there's more than one to put together.
        val stillThere = current != null && (list.any { it.id == current.playlistId } || (current.all && list.size > 1))
        if (!stillThere) {
            val saved = settings.currentPlaylistId
            val pid = if (saved == ALL_PLAYLISTS && list.size > 1) ALL_PLAYLISTS else list.firstOrNull { it.id == saved }?.id ?: list.first().id
            scopeFlow.value = startScope(pid)
        }
    }

    /** One playlist, or [ALL_PLAYLISTS] to browse every playlist's channels together. */
    fun selectPlaylist(id: Long) {
        settings.currentPlaylistId = id
        if (scopeFlow.value?.playlistId != id) scopeFlow.value = startScope(id)
    }

    fun nextPlaylist() {
        val list = playlists.value
        if (list.size < 2) return
        val i = list.indexOfFirst { it.playlist.id == scopeFlow.value?.playlistId }
        val next = list[(i + 1).mod(list.size)]
        selectPlaylist(next.playlist.id)
        showToast("Watching ${next.playlist.name}")
    }

    /** Jump straight to a list, e.g. from the Home screen, so zapping follows that list. */
    fun setScope(playlistId: Long, categoryId: Long?) {
        if (settings.currentPlaylistId != playlistId) settings.currentPlaylistId = playlistId
        scopeFlow.value = startScope(playlistId, categoryId)
    }

    fun resolveUrl(channel: Channel): String = repo.playableUrl(channel)

    fun canCatchUp(channel: Channel, start: Long, stop: Long): Boolean = repo.canCatchUp(channel, start, stop)

    suspend fun catchupLinks(channel: Channel, start: Long, stop: Long): com.zapp.tv.data.CatchupLink? = repo.catchupLinks(channel, start, stop)

    suspend fun programmeAt(channel: Channel, at: Long): com.zapp.tv.data.Programme? = repo.programmeAt(channel, at)

    suspend fun programmeAfter(channel: Channel, p: com.zapp.tv.data.Programme): com.zapp.tv.data.Programme? = repo.programmeAfter(channel, p)

    fun recordWatched(channel: Channel) {
        if (settings.incognito) return
        viewModelScope.launch { repo.recordWatched(channel) }
    }

    fun selectCategory(categoryId: Long?) {
        val s = scopeFlow.value ?: return
        if (com.zapp.tv.data.Tidy.isHeading(categoryId)) return
        if (s.tidy && categoryId != null && com.zapp.tv.data.Tidy.isId(categoryId)) {
            if (s.listId == categoryId) return
            val country = com.zapp.tv.data.Tidy.countryOf(categoryId)
            val genre = com.zapp.tv.data.Tidy.genreOf(categoryId)
            // Live TV never opens on the adult section: it goes back to where you were before it.
            if (country != com.zapp.tv.data.Tidy.ADULT) {
                settings.tidyCountry = country
                settings.tidyGenre = genre?.name.orEmpty()
            }
            scopeFlow.value = s.copy(categoryId = null, country = country, genre = genre)
            return
        }
        if (s.categoryId != categoryId) scopeFlow.value = s.copy(categoryId = categoryId)
    }

    suspend fun neighbor(current: Channel, forward: Boolean): Channel? {
        val s = scopeFlow.value ?: return null
        return repo.neighbor(s, current, forward, sortFlow.value)
    }

    suspend fun indexInScope(streamUrl: String): Int {
        val s = scopeFlow.value ?: return -1
        return repo.indexInScope(s, streamUrl, sortFlow.value)
    }

    // ------------------------------------------------------------ hiding and moving

    fun categoryViews(playlistId: Long): Flow<List<CategoryView>> = repo.categoryViews(playlistId)

    fun hiddenChannels(playlistId: Long): Flow<List<Channel>> = repo.hiddenChannels(playlistId)

    fun setCategoryHidden(playlistId: Long, ref: String, name: String, hidden: Boolean, quiet: Boolean = false) {
        viewModelScope.launch {
            repo.setCategoryHidden(playlistId, ref, hidden)
            remakeTidy()
            if (!quiet) showToast(if (hidden) "$name hidden. It's under Hidden categories." else "$name shown again")
        }
    }

    // Moves are done one at a time, so quick presses all count.
    private val moveLock = Mutex()

    fun moveCategoryToEnd(playlistId: Long, ref: String, top: Boolean) {
        viewModelScope.launch { moveLock.withLock { repo.moveCategoryToEnd(playlistId, ref, top) } }
    }

    /** Moves a channel to the top or the bottom of your own order (switching to it if needed). */
    fun moveChannelToEnd(channel: Channel, top: Boolean) {
        val s = scopeFlow.value ?: return
        viewModelScope.launch { moveLock.withLock { repo.moveChannelToEnd(s, channel, top) } }
    }

    fun moveCategory(playlistId: Long, ref: String, by: Int) {
        viewModelScope.launch { moveLock.withLock { repo.moveCategory(playlistId, ref, by) } }
    }

    fun resetCategoryOrder(playlistId: Long) {
        viewModelScope.launch {
            repo.resetCategoryOrder(playlistId)
            showToast("Categories are back in the playlist's order")
        }
    }

    fun setChannelHidden(channel: Channel, hidden: Boolean) {
        viewModelScope.launch {
            // In the Tidy list a channel is all its versions.
            if (settings.liveTidy) repo.tidy.setHidden(channel, hidden) else repo.setChannelHidden(channel, hidden)
            if (!hidden || !settings.liveTidy) remakeTidy(if (hidden) 2_000 else 300)
            showToast(if (hidden) "${channel.name} hidden. Show it again in Settings, Live TV." else "${channel.name} shown again")
        }
    }

    /** Moving channels needs your own order; sorting by number switches to it (the order stays the same). */
    fun useOwnOrder() {
        if (sortFlow.value == ChannelSort.OWN) return
        setChannelSort(ChannelSort.OWN)
        showToast("Channels now follow your own order. You can change this in Settings, Live TV.", durationMs = 4_000)
    }

    /** Moves a channel one place up or down in the list you're in. True when it moved. */
    suspend fun moveChannel(channel: Channel, by: Int): Boolean {
        val s = scopeFlow.value ?: return false
        return moveLock.withLock { repo.moveChannel(s, channel, by) }
    }

    suspend fun lastWatchedChannel(): Channel? {
        val s = scopeFlow.value ?: return null
        return repo.lastWatched(s.playlistId)
    }

    // ------------------------------------------------------------ reminders

    var reminders by mutableStateOf(loadReminders())
        private set

    /** A reminder whose programme is starting, for the "switch over?" pop-up. */
    var dueReminder by mutableStateOf<Reminder?>(null)
        private set

    fun hasReminder(channel: Channel, p: Programme): Boolean =
        reminders.any { it.playlistId == channel.playlistId && it.channelName == channel.name && it.start == p.start }

    fun toggleReminder(channel: Channel, p: Programme) {
        val on = hasReminder(channel, p)
        reminders = if (on) {
            reminders.filterNot { it.playlistId == channel.playlistId && it.channelName == channel.name && it.start == p.start }
        } else {
            reminders + Reminder(channel.playlistId, channel.id, channel.name, p.title, p.start, p.stop)
        }
        saveReminders()
        val at = android.text.format.DateFormat.getTimeFormat(getApplication<Application>()).format(p.start)
        showToast(if (on) "Reminder removed" else "We'll remind you at $at when ${p.title} starts")
    }

    fun dismissReminder() {
        dueReminder = null
    }

    /** The channel a reminder is for (found by name if the playlist has been refreshed since). */
    suspend fun channelFor(r: Reminder): Channel? =
        repo.channel(r.channelId)?.takeIf { it.name == r.channelName } ?: repo.channelNamed(r.playlistId, r.channelName)

    private fun loadReminders(): List<Reminder> = runCatching {
        val a = JSONArray(settings.remindersJson.ifBlank { "[]" })
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Reminder(o.getLong("p"), o.getLong("c"), o.getString("n"), o.getString("t"), o.getLong("s"), o.getLong("e"))
        }
    }.getOrDefault(emptyList())

    private fun saveReminders() {
        val a = JSONArray()
        reminders.forEach { r ->
            a.put(JSONObject().put("p", r.playlistId).put("c", r.channelId).put("n", r.channelName).put("t", r.title).put("s", r.start).put("e", r.stop))
        }
        settings.remindersJson = a.toString()
    }

    /** Fires reminders as their programmes start (half a minute early), and forgets ones that have ended. */
    private suspend fun watchReminders() {
        while (true) {
            // Waits first: this starts while the view model is still being built.
            delay(10_000)
            val now = System.currentTimeMillis()
            if (reminders.isNotEmpty()) {
                val due = reminders.filter { it.start - 30_000 <= now }
                if (due.isNotEmpty()) {
                    reminders = reminders - due.toSet()
                    saveReminders()
                    // Only ones still on air are worth a pop-up (not ones missed while the TV was off).
                    due.filter { it.stop > now && now - it.start < 15 * 60_000L }.maxByOrNull { it.start }?.let { dueReminder = it }
                }
            }
        }
    }

    suspend fun nowNext(channel: Channel): List<Programme> = repo.nowNext(channel)

    suspend fun programmes(playlistId: Long, epgId: String, from: Long, to: Long): List<Programme> =
        repo.programmes(playlistId, epgId, from, to)

    suspend fun guideProgrammes(channel: Channel, from: Long, to: Long): List<Programme> = repo.guideProgrammes(channel, from, to)

    suspend fun isFavorite(channel: Channel): Boolean = repo.isFavorite(channel)

    fun toggleFavorite(channel: Channel, onChanged: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val now = repo.toggleFavorite(channel)
            onChanged(now)
            showToast(if (now) "Added ${channel.name} to Favourites" else "Removed ${channel.name} from Favourites")
        }
    }

    // ------------------------------------------------------------ playlist actions

    private fun launchBusy(message: String, onDone: () -> Unit = {}, block: suspend () -> Unit) {
        if (busy != null) return
        busy = message
        error = null
        viewModelScope.launch {
            try {
                block()
                onDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            } finally {
                busy = null
            }
        }
    }

    fun addXtream(name: String, server: String, user: String, pass: String, format: String, epg: String, onDone: () -> Unit) =
        launchBusy("Downloading channels…", onDone) {
            val id = repo.addXtream(name, server, user, pass, format, epg)
            selectPlaylist(id)
            guideForNew(id)
        }

    fun addM3u(name: String, url: String, epg: String, onDone: () -> Unit) =
        launchBusy("Downloading channels…", onDone) {
            val id = repo.addM3u(name, url, epg)
            selectPlaylist(id)
            guideForNew(id)
        }

    fun refresh(playlistId: Long) = launchBusy("Refreshing channels…") {
        repo.refresh(playlistId)
        showToast("Channels refreshed")
        refreshGuide(listOf(playlistId), manual = false)
    }

    fun refreshAll() = launchBusy("Refreshing channels…") {
        val list = repo.playlistsOnce()
        list.forEach { repo.refresh(it.id) }
        showToast("All playlists refreshed")
        refreshGuide(list.map { it.id }, manual = false)
    }

    fun delete(playlistId: Long) = launchBusy("Removing playlist…") {
        repo.delete(playlistId)
        showToast("Playlist removed")
    }

    fun refreshGuideAll() {
        viewModelScope.launch { refreshGuide(repo.playlistsOnce().map { it.id }, manual = true) }
    }

    fun refreshGuideFor(playlistId: Long) =
        refreshGuide(if (playlistId == ALL_PLAYLISTS) playlists.value.map { it.playlist.id } else listOf(playlistId), manual = true)

    private val opened = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)

    /** Axon is on the screen (again): the guide is looked at now, and updated if it's old. */
    fun onShown() {
        opened.trySend(Unit)
    }

    /** A new playlist's guide, and then the others', which may have been waiting for something it has. */
    private fun guideForNew(id: Long) {
        viewModelScope.launch {
            refreshGuide(listOf(id), manual = false)?.join()
            val others = repo.playlistsOnce().map { it.id } - id
            if (others.isNotEmpty()) Backstage.quietly { refreshGuide(others, manual = false)?.join() }
        }
    }

    /** Guide downloads run in the background; the top bar shows a small status while they do. */
    private fun refreshGuide(ids: List<Long>, manual: Boolean): kotlinx.coroutines.Job? {
        if (ids.isEmpty()) return null
        return viewModelScope.launch {
            guideStatus = "Updating guide"
            // All of them together: each playlist's own guide first, then the gaps, which one may fill for another.
            val stored = ArrayList<Int>()
            val errors = LinkedHashMap<Long, Exception>()
            try {
                repo.refreshGuides(ids, fresh = manual) { id, n, e -> if (e != null) errors[id] = e else stored.add(n) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errors[0] = e
            } finally {
                guideStatus = null
            }
            if (manual) {
                val why = errors.values.firstOrNull()?.message ?: "unknown error"
                val names = errors.keys.mapNotNull { id -> playlists.value.firstOrNull { it.playlist.id == id }?.playlist?.name }.joinToString(", ")
                when {
                    errors.isNotEmpty() && stored.none { it >= 0 } -> showToast("Guide update failed: $why")
                    errors.isNotEmpty() -> showToast("Guide updated, but not for $names: $why", 5_000)
                    stored.none { it >= 0 } -> showToast("This playlist has no guide link")
                    else -> showToast(repo.guideProblem?.let { "Guide updated, but: $it." } ?: "Guide updated", if (repo.guideProblem != null) 5_000 else 2_600)
                }
            }
            repo.refreshNowPlaying()
            guideChanged()
        }
    }

    // ------------------------------------------------------------ app updates

    val currentBuild: Int = BuildConfig.VERSION_CODE

    var update by mutableStateOf<UpdateState>(UpdateState.Idle)
        private set

    private var downloadedUpdate: Pair<Int, Updater.Download>? = null

    /** A new build was found by the background check and hasn't been mentioned yet. */
    var updateNotice by mutableStateOf(false)
        private set
    private var noticedBuild = -1

    /** Shows the "update ready" message (called once nothing is playing). */
    fun showUpdateNotice() {
        if (!updateNotice) return
        updateNotice = false
        showToast("A new version of Axon is ready. Install it from Settings, System.", durationMs = 8_000)
    }

    fun checkForUpdates(manual: Boolean) {
        if (update is UpdateState.Checking || update is UpdateState.Downloading || update is UpdateState.Installing) return
        update = UpdateState.Checking
        viewModelScope.launch {
            update = try {
                val release = zapp.updater.latest()
                settings.lastUpdateCheck = System.currentTimeMillis()
                if (release.build > currentBuild) {
                    // Told once per new build; the message waits until nothing is playing.
                    if (!manual && noticedBuild != release.build) {
                        noticedBuild = release.build
                        updateNotice = true
                    }
                    UpdateState.Available(release)
                } else {
                    UpdateState.UpToDate
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (manual) UpdateState.Failed(e.message ?: "Couldn't check for updates.", null) else UpdateState.Idle
            }
        }
    }

    fun installUpdate() {
        val release = when (val u = update) {
            is UpdateState.Available -> u.release
            is UpdateState.Failed -> u.release
            else -> null
        } ?: return
        viewModelScope.launch {
            try {
                val cached = downloadedUpdate
                val file = if (cached != null && cached.first == release.build && cached.second.apk.exists()) {
                    cached.second
                } else {
                    update = UpdateState.Downloading(release, 0f)
                    zapp.updater.download(release) { p ->
                        viewModelScope.launch(Dispatchers.Main) { update = UpdateState.Downloading(release, p) }
                    }.also { downloadedUpdate = release.build to it }
                }
                update = UpdateState.Installing(release)
                // Said before it happens: closing by itself could look like a crash.
                if (file.speed != null) showToast(INSTALLING, durationMs = 5 * 60_000)
                val installed = try {
                    zapp.updater.install(file)
                } finally {
                    if (toast?.text == INSTALLING) toast = null
                }
                update = when (installed) {
                    Updater.InstallResult.Started, Updater.InstallResult.Cancelled -> UpdateState.Available(release)
                    Updater.InstallResult.NeedsPermission -> UpdateState.Failed(
                        "Axon needs permission to install updates. Allow it on the screen that opened, then press Install again. " +
                            "On Fire TV: Settings, My Fire TV, Developer options, Install unknown apps, Axon.",
                        release,
                    )
                    Updater.InstallResult.NoInstaller -> UpdateState.Failed(
                        "This TV has no app installer. Use the Downloader app with the code below instead.",
                        release,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                update = UpdateState.Failed(e.message ?: "The update couldn't be downloaded.", release)
            }
        }
    }

    // ------------------------------------------------------------ crash reports

    var lastCrash by mutableStateOf(com.zapp.tv.data.CrashReporter.read(app))
        private set

    fun clearCrash() {
        com.zapp.tv.data.CrashReporter.clear(getApplication())
        lastCrash = null
    }

    override fun crashReport(): String? = lastCrash

    override fun connectionsForPhone(): JSONObject {
        fun st(on: Boolean, text: String) = JSONObject().put("on", on).put("text", text)
        val pid = settings.profileId
        val nuvio = zapp.nuvio
        val debrid = zapp.debrid.connected.map { it.name }
        return JSONObject()
            .put("stremio", if (zapp.stremio.signedIn) st(true, "Connected" + settings.stremioUser.takeIf { it.isNotBlank() }?.let { " as $it" }.orEmpty()) else st(false, "Not connected"))
            .put("axon", if (zapp.axon.signedIn()) st(true, "Signed in" + zapp.axon.user().takeIf { it.isNotBlank() }?.let { " as $it" }.orEmpty() + zapp.axon.linkedProfileName(pid).takeIf { it.isNotBlank() }?.let { ", profile $it" }.orEmpty()) else st(false, "Not signed in"))
            .put("nuvio", if (nuvio.signedIn(pid)) st(true, "Connected" + nuvio.user(pid).takeIf { it.isNotBlank() }?.let { " as $it" }.orEmpty() + nuvio.linkedProfileName(pid).takeIf { it.isNotBlank() }?.let { ", profile $it" }.orEmpty()) else st(false, "Not connected"))
            .put("simkl", when {
                zapp.simkl.client.signedIn -> st(true, "Connected")
                settings.simklClientId.isNotBlank() -> st(false, "App ID saved. Connect Simkl on the TV (Settings, Accounts).")
                else -> st(false, "Not connected")
            })
            .put("debrid", if (debrid.isNotEmpty()) st(true, "Connected: " + debrid.joinToString(", ")) else st(false, "Not connected"))
            .put("tmdb", if (zapp.tmdb.enabled) st(true, "Connected") else st(false, "Not connected"))
            .put("mdblist", if (zapp.mdblist.enabled) st(true, "Connected") else st(false, "Not connected"))
            .put("posters", if (!settings.posterPatternOn) st(false, "Off on the TV (Settings, Appearance)") else st(true, "Posters come from " + com.zapp.tv.data.PosterPattern.site(settings.posterPattern) + if (settings.posterPattern == com.zapp.tv.data.PosterPattern.DEFAULT) " (the default)" else ""))
            .put("ai", if (zapp.askAi.enabled) st(true, "Connected: " + zapp.askAi.provider.label) else st(false, "Not connected"))
            .put("seekr", when {
                !zapp.seekr.hasKey -> st(false, "Not connected")
                !settings.seekrOn -> st(false, "Key saved, switched off on the TV")
                else -> st(true, "Connected")
            })
            .put("music", zapp.music.installed().let { l -> if (l.isNotEmpty()) st(true, "Installed: " + l.joinToString(", ") { it.name }) else st(false, "None installed") })
            .put("youtube", if (zapp.ytMusic.signedIn) st(true, "Signed in") else if (zapp.ytMusic.hasClient) st(true, "Client saved: sign in on the TV (Settings, Music)") else st(false, "Not set up"))
            .put("trakt", if (zapp.publicLists.hasTrakt) st(true, "Connected") else st(false, "Not connected"))
            .put("football", if (zapp.football.hasKey) st(true, "Connected") else st(false, "Not connected"))
            .put("sportsdb", if (settings.secret("sportsDbKey").isNotBlank()) st(true, "Using your own key") else st(false, "Using the free shared key"))
    }

    init {
        if (lastCrash != null) {
            viewModelScope.launch {
                delay(2_500)
                showToast("Axon closed unexpectedly last time. The report is in Settings, System.")
            }
        }
    }

    // ------------------------------------------------------------ phone setup

    fun startSetup() = setupServer.start(viewModelScope)

    fun stopSetup() = setupServer.stop()

    override suspend fun playlistsForPhone(): JSONArray {
        val array = JSONArray()
        repo.playlistsOnce().forEach {
            // Enough to edit it there. Logins and links stay on the TV: only where they go to is told.
            array.put(
                JSONObject().put("id", it.id).put("name", it.name).put("type", it.type)
                    .put("server", if (it.type == TYPE_XTREAM) it.url else "").put("guide", repo.guideHost(it).orEmpty()),
            )
        }
        zapp.media.installedAddons().forEach {
            array.put(JSONObject().put("name", it.manifest.name).put("type", "addon"))
        }
        return array
    }

    override suspend fun top10ForPhone(change: JSONObject?): JSONObject {
        change?.let {
            zapp.top10.fromPhone(it)
            if (it.optString("action") == "add") showToast("Top 10 row added from your phone")
        }
        return zapp.top10.forPhone()
    }

    override suspend fun backupForPhone(passphrase: String, forSomeoneElse: Boolean): Pair<String, ByteArray> = withContext(Dispatchers.Main) {
        if (busy != null) fail("Your TV is busy right now. Try again in a moment.")
        if (passphrase.length < com.zapp.tv.data.Backup.MIN_PASSPHRASE) fail("Use a passphrase of at least ${com.zapp.tv.data.Backup.MIN_PASSPHRASE} characters.")
        busy = if (forSomeoneElse) "Making a copy for your phone…" else "Making a backup for your phone…"
        try {
            val saved = withContext(Dispatchers.IO) { zapp.backup.create(passphrase, forSomeoneElse = forSomeoneElse) }
            showToast(if (forSomeoneElse) "Copy sent to your phone" else "Backup sent to your phone")
            saved.name to saved.bytes
        } finally {
            busy = null
        }
    }

    override suspend fun restoreFromLink(link: String, passphrase: String): String = withContext(Dispatchers.Main) {
        if (busy != null) fail("Your TV is busy right now. Try again in a moment.")
        busy = "Fetching the backup from the link…"
        try {
            withContext(Dispatchers.IO) {
                val json = com.zapp.tv.data.Backup.open(zapp.backupLink.download(link), passphrase)
                zapp.backup.restore(json, passphrase)
            }
        } catch (e: Exception) {
            busy = null
            throw e
        }
        busy = "Restored. Axon is restarting…"
        viewModelScope.launch { delay(1_500); zapp.backup.restart() }
        "Restored. Your TV is restarting Axon with the backup."
    }

    override suspend fun restoreFromPhone(bytes: ByteArray, passphrase: String): String = withContext(Dispatchers.Main) {
        if (busy != null) fail("Your TV is busy right now. Try again in a moment.")
        busy = "Restoring the backup from your phone…"
        try {
            withContext(Dispatchers.IO) {
                val json = com.zapp.tv.data.Backup.open(bytes, passphrase)
                zapp.backup.restore(json, passphrase)
            }
        } catch (e: Exception) {
            busy = null
            throw e
        }
        busy = "Restored. Axon is restarting…"
        // Give the phone its answer first.
        viewModelScope.launch { delay(1_500); zapp.backup.restart() }
        "Restored. Your TV is restarting Axon with the backup."
    }

    /** A playlist already on the TV, changed on the phone: its name, address or login, and its guide. */
    private suspend fun editFromPhone(body: JSONObject): String {
        val id = body.optLong("id", -1)
        val guide = body.optString("epg").trim().let { if (it.isEmpty() || it.startsWith("http://", true) || it.startsWith("https://", true)) it else "http://$it" }
        if (guide.isNotEmpty() && !Regex("^https?://[^\\s/]+\\S*$", RegexOption.IGNORE_CASE).matches(guide)) fail("That guide link doesn't look right. Copy the whole link again.")
        busy = "Saving the changes from your phone…"
        try {
            repo.edit(id, body.optString("name"), body.optString("server"), body.optString("username"), body.optString("password"), body.optString("url"))
        } finally {
            busy = null
        }
        val name = repo.playlistsOnce().firstOrNull { it.id == id }?.name ?: "The playlist"
        val said = when {
            guide.isNotEmpty() && body.optString("guideUse") == "instead" -> {
                repo.setGuideUrl(id, guide)
                refreshGuide(listOf(id), manual = true)
                "$name now uses this guide. Your TV is fetching it."
            }
            guide.isNotEmpty() -> {
                if (guide in settings.guideLinks) refreshGuide(listOf(id), manual = true)
                else setBackupGuides(settings.guideCountries, settings.guideLinks + guide)
                "Guide added. Your TV is fetching it, and fills in the channels that have none."
            }
            body.optBoolean("ownGuide") -> {
                repo.setGuideUrl(id, "")
                // An M3U playlist's own guide link is inside it: read again.
                if (repo.playlistsOnce().firstOrNull { it.id == id }?.type != TYPE_XTREAM) runCatching { repo.refresh(id) }
                refreshGuide(listOf(id), manual = true)
                "$name is back to its own guide."
            }
            else -> {
                refreshGuide(listOf(id), manual = false)
                "$name is saved."
            }
        }
        showToast("$name changed from your phone")
        return said
    }

    override suspend fun addFromPhone(body: JSONObject): String = withContext(Dispatchers.Main) {
        if (busy != null) fail("Your TV is busy right now. Try again in a moment.")
        if (body.optString("type") == "edit") return@withContext editFromPhone(body)
        busy = "Adding a playlist from your phone…"
        try {
            val name = body.optString("name")
            val epg = body.optString("epg")
            val id = when (body.optString("type")) {
                TYPE_XTREAM -> {
                    val server = body.optString("server")
                    val user = body.optString("username")
                    val pass = body.optString("password")
                    if (server.isBlank() || user.isBlank() || pass.isBlank()) {
                        fail("Fill in the server address, username and password.")
                    }
                    repo.addXtream(name, server, user, pass, body.optString("format", "ts"), epg)
                }
                "m3u" -> {
                    val url = body.optString("url")
                    if (url.isBlank()) fail("Paste the playlist link first.")
                    repo.addM3u(name, url, epg)
                }
                "debrid" -> {
                    val key = body.optString("debridKey").trim()
                    if (key.length < 8) fail("Paste the API key first.")
                    when (body.optString("debridService")) {
                        "pm" -> settings.setSecret("pmKey", key)
                        "tb" -> settings.setSecret("tbKey", key)
                        else -> fail("Choose Premiumize or TorBox.")
                    }
                    val name = if (body.optString("debridService") == "pm") "Premiumize" else "TorBox"
                    showToast("$name connected from your phone")
                    onAxonSetupChanged?.invoke()
                    return@withContext "$name is connected. Torrent sources will play through it."
                }
                "tmdb" -> {
                    val key = body.optString("tmdbKey").trim()
                    if (key.length < 16) fail("Paste your TMDB API key or read access token.")
                    settings.setSecret("tmdbKey", key)
                    if (!zapp.tmdb.check()) {
                        settings.setSecret("tmdbKey", "")
                        fail("TMDB didn't accept that key. Copy it again from themoviedb.org/settings/api.")
                    }
                    showToast("TMDB connected from your phone")
                    onAxonSetupChanged?.invoke()
                    return@withContext "TMDB is connected. Details pages now show cast photos, reviews and more."
                }
                "seekr" -> {
                    val key = body.optString("seekrKey").trim()
                    if (key.length < 12) fail("Paste your Seekr API key.")
                    if (!zapp.seekr.check(key)) fail("Seekr didn't accept that key. Copy it again from your Seekr account.")
                    settings.setSecret(com.zapp.tv.data.SeekrPreviews.KEY, key)
                    settings.seekrOn = true
                    zapp.seekr.keyChanged()
                    showToast("Seekr connected from your phone")
                    return@withContext "Seekr is connected. The seek bar now shows pictures while you skip through films and episodes."
                }
                "youtube" -> {
                    val id = body.optString("ytClientId").trim()
                    val secret = body.optString("ytClientSecret").trim()
                    if (!id.endsWith(".apps.googleusercontent.com")) fail("That doesn't look like a Google Client ID (it ends in .apps.googleusercontent.com).")
                    if (secret.length < 10) fail("Paste the Client secret too.")
                    settings.setSecret(com.zapp.tv.data.YouTubeMusic.CLIENT_ID, id)
                    settings.setSecret(com.zapp.tv.data.YouTubeMusic.CLIENT_SECRET, secret)
                    musicTick++
                    showToast("YouTube app saved from your phone. Sign in on the TV: Settings, Music.")
                    return@withContext "Saved. On the TV, go to Settings, Music, Sign in to YouTube."
                }
                "trakt" -> {
                    val key = body.optString("traktClientId").trim()
                    if (key.length < 20) fail("Paste your Trakt app's Client ID.")
                    if (!zapp.publicLists.checkTrakt(key)) fail("Trakt didn't accept that Client ID. Copy it again from your Trakt app's page.")
                    settings.setSecret(com.zapp.tv.data.PublicLists.TRAKT_KEY, key)
                    showToast("Trakt connected from your phone")
                    return@withContext "Connected. Settings, Home, Add a list can now search Trakt's public lists."
                }
                "football" -> {
                    val key = body.optString("footballKey").trim()
                    if (key.length < 16) fail("Paste your football-data.org API token.")
                    if (!zapp.football.check(key)) fail("football-data.org didn't accept that token. Copy it again from the email they sent you.")
                    settings.setSecret(com.zapp.tv.data.FootballData.KEY, key)
                    if (zapp.football.followed().isEmpty()) zapp.football.setFollowed(listOf("PL", "ELC"))
                    refreshSports(force = true)
                    showToast("Football connected from your phone")
                    return@withContext "Connected. Sports now shows the Premier League and Championship. Choose more leagues on the TV under Sports, Leagues."
                }
                "posters" -> {
                    val link = body.optString("posterUrl").trim()
                    if (link.isBlank()) {
                        settings.posterPattern = com.zapp.tv.data.PosterPattern.DEFAULT
                        settings.posterPatternOn = true
                        showToast("Poster link back to the default")
                        return@withContext "Back to the default: Better Posters (btttr.cc)."
                    }
                    if (!com.zapp.tv.data.PosterPattern.valid(link)) fail("The link must start with https:// and have {imdb_id} in it, where the film's IMDb number goes.")
                    settings.posterPattern = link
                    settings.posterPatternOn = true
                    showToast("Poster link saved from your phone")
                    return@withContext "Saved. Posters now come from that link."
                }
                "sportsdb" -> {
                    val key = body.optString("sportsDbKey").trim()
                    if (key.length < 3) fail("Paste your TheSportsDB key.")
                    settings.setSecret("sportsDbKey", key)
                    refreshSports(force = true)
                    showToast("TheSportsDB key saved")
                    return@withContext "Saved. Sports now uses your own TheSportsDB key."
                }
                "ai" -> {
                    val key = body.optString("aiKey").trim()
                    if (key.length < 12) fail("Paste your AI service's API key.")
                    val p = com.zapp.tv.data.AskAi.Provider.entries.firstOrNull { it.name == body.optString("aiProvider") } ?: com.zapp.tv.data.AskAi.Provider.Claude
                    zapp.askAi.connect(p, key, body.optString("aiModel"), body.optString("aiBase"))?.let { fail(it) }
                    showToast("${p.label} connected for Picks")
                    return@withContext "${p.label} is connected. On the TV, open Picks and choose Ask for anything."
                }
                "mdblist" -> {
                    val key = body.optString("mdblistKey").trim()
                    if (key.length < 10) fail("Paste your MDBList API key.")
                    settings.setSecret("mdblistKey", key)
                    if (!zapp.mdblist.check()) {
                        settings.setSecret("mdblistKey", "")
                        fail("MDBList didn't accept that key. Copy it again from mdblist.com/preferences.")
                    }
                    showToast("MDBList connected from your phone")
                    onAxonSetupChanged?.invoke()
                    return@withContext "MDBList is connected. Details pages now show IMDb, Rotten Tomatoes, Metacritic and Letterboxd scores."
                }
                "stremio" -> {
                    val email = body.optString("stremioEmail").trim()
                    val pass = body.optString("stremioPassword")
                    if (email.isBlank() || pass.isBlank()) fail("Enter your Stremio email and password.")
                    zapp.stremio.signIn(email, pass)
                    onStremioSignedIn?.invoke()
                    showToast("Stremio connected from your phone")
                    return@withContext "Signed in to Stremio. Your library and Continue watching are coming across now."
                }
                "axon" -> {
                    val email = body.optString("axonEmail").trim()
                    val pass = body.optString("axonPassword")
                    if (email.isBlank() || pass.isBlank()) fail("Enter your Axon account email and password.")
                    val pid = settings.profileId
                    try {
                        zapp.axon.signIn(pid, email, pass)
                    } catch (e: com.zapp.tv.data.AxonAccountException) {
                        fail(e.message ?: "Couldn't sign in to your Axon account.")
                    }
                    onAxonSignedIn?.invoke()
                    showToast("Axon account signed in from your phone")
                    val keysNote = if (zapp.axon.vaultOpen()) "" else " The keys saved in your account didn't open with that password, so add-ons and keys aren't brought across."
                    return@withContext if (zapp.axon.linkedProfile(pid).isNotBlank()) {
                        "Signed in. Your Continue watching, watched list, Watchlist, add-ons, keys and profiles are syncing now.$keysNote"
                    } else {
                        "Signed in. Your add-ons, keys and profiles are syncing now. On your TV, choose which Axon account profile to sync this one with.$keysNote"
                    }
                }
                "nuvio" -> {
                    val email = body.optString("nuvioEmail").trim()
                    val pass = body.optString("nuvioPassword")
                    if (email.isBlank() || pass.isBlank()) fail("Enter your Nuvio email and password.")
                    val pid = settings.profileId
                    zapp.nuvio.signIn(pid, body.optString("nuvioServer"), email, pass)
                    onNuvioSignedIn?.invoke()
                    showToast("Nuvio connected from your phone")
                    return@withContext if (zapp.nuvio.linkedProfile(pid) != 0) {
                        "Connected to Nuvio. Your progress, watched list and library are syncing now."
                    } else {
                        "Connected to Nuvio. On your TV, choose which Nuvio profile to sync with."
                    }
                }
                "simkl" -> {
                    val id = body.optString("simklClientId").filter { it.isLetterOrDigit() }
                    if (id.length < 10) fail("That doesn't look like a Simkl Client ID.")
                    settings.simklClientId = id
                    showToast("Simkl app ID saved. Connect Simkl in Settings, Accounts.")
                    return@withContext "Saved. On your TV, go to Settings, Accounts, then Connect Simkl."
                }
                "music" -> {
                    val link = body.optString("musicUrl").trim()
                    if (link.isBlank()) fail("Paste the music add-on link first.")
                    val addon = try {
                        zapp.music.install(link)
                    } catch (e: com.zapp.tv.data.MusicException) {
                        fail(e.message ?: "Couldn't install that music add-on.")
                    }
                    musicTick++
                    showToast("Installed ${addon.name} from your phone")
                    return@withContext "Installed ${addon.name}. Open Music on your TV to search and play."
                }
                "addon" -> {
                    val link = body.optString("addonUrl")
                    if (link.isBlank()) fail("Paste the add-on install link first.")
                    val addon = zapp.media.addAddon(link)
                    showToast("Installed ${addon.manifest.name} from your phone")
                    onAxonSetupChanged?.invoke()
                    return@withContext "Installed ${addon.manifest.name}. Its catalogues are on your TV now."
                }
                else -> fail("Choose Xtream login or M3U link.")
            }
            val count = repo.channelCount(id)
            selectPlaylist(id)
            guideForNew(id)
            showToast("Playlist added from your phone")
            "Added ${formatCount(count)} channels. They're ready on your TV."
        } finally {
            busy = null
        }
    }

    /** Set by the screen so a Stremio sign-in from the phone starts a sync straight away. */
    var onStremioSignedIn: (() -> Unit)? = null

    /** Set by the screen so a Nuvio sign-in from the phone shows the profile choice and syncs. */
    var onNuvioSignedIn: (() -> Unit)? = null

    /** Set by the screen so an Axon account sign-in from the phone shows the profile choice and syncs. */
    var onAxonSignedIn: (() -> Unit)? = null

    /** Something an Axon account carries (an add-on, a key) was just set up from the phone. */
    var onAxonSetupChanged: (() -> Unit)? = null

    private fun fail(message: String): Nothing = throw IllegalStateException(message)

    override fun onCleared() {
        setupServer.stop()
        super.onCleared()
    }
}
