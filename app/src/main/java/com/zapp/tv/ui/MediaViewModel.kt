package com.zapp.tv.ui

import kotlinx.coroutines.async
import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.zapp.tv.ZappApp
import com.zapp.tv.addons.CatalogRef
import com.zapp.tv.addons.InstalledAddon
import com.zapp.tv.addons.MetaDetail
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.addons.StreamBatch
import com.zapp.tv.addons.Video
import com.zapp.tv.data.LibraryItem
import com.zapp.tv.data.WatchProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

const val CINEMETA_URL = "https://v3-cinemeta.strem.io/manifest.json"

/** One Home screen row as the user arranged it. */
/**
 * One Home row: whether it shows, its card size (0 small, 1 medium, 2 large) and whether its
 * cards are posters or landscape artwork.
 */
const val CONTINUE_ROW = "continue"
const val BECAUSE_ROW = "because"
const val NEW_EPISODES_ROW = "newEpisodes"
const val LIBRARY_ROW = "library"
const val COLLECTIONS_ROW = "collections"

/** The collection shelves, in order. Each can also be a Home row ("collections:<id>"). */
val COLLECTION_SHELVES = listOf(
    "yours" to "Your collections",
    "seasonal" to "In season",
    "finish" to "Finish what you started",
    "networks" to "Streaming services",
    "superheroes" to "Superheroes",
    "action" to "Action and adventure",
    "scifi" to "Sci-fi",
    "fantasy" to "Fantasy",
    "horror" to "Horror",
    "family" to "Animation and family",
    "comedy" to "Comedy",
    "crime" to "Crime and thriller",
    "more" to "More collections",
    "studios" to "Studios",
    "decades" to "Decades",
    "themes" to "Themes",
)
const val SPORTS_ROW = "sports"
const val FIGHTS_ROW = "fights"
const val FOR_YOU_ROW = "forYou"
/** Your separate tastes as rows: "taste:0" to "taste:2". */
const val TASTE_ROW = "taste:"
const val LOVED_ROW = "loved"
const val GEMS_ROW = "gems"
const val SEASON_ROW = "season"
/** Series that started in the last few weeks. */
const val NEW_SERIES_ROW = "newSeries"
/** The New series row is looked up again this often. */
const val NEW_SERIES_MS = 3 * 3_600_000L

/** "Started today", "Started yesterday", "Started 25 December". */
internal fun startedLine(day: java.time.LocalDate, today: java.time.LocalDate): String = when (java.time.temporal.ChronoUnit.DAYS.between(day, today)) {
    0L -> "Started today"
    1L -> "Started yesterday"
    else -> "Started " + day.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM", java.util.Locale.UK))
}

/** Kids profiles' own Home rows (TMDB, family titles only). */
val KIDS_ROWS = listOf(
    "kids:popular" to "Popular with kids right now",
    "kids:new" to "New for kids on your services",
    "kids:because" to "Because they watched…",
    "kids:studios" to "From Disney, Pixar, DreamWorks and Illumination",
    "kids:disney" to "Disney+ for kids",
    "kids:netflix" to "Netflix for kids",
    "kids:animated" to "Animated favourites",
    "kids:series" to "Kids' series",
    "kids:preschool" to "Little ones' series",
    "kids:princess" to "Princesses and fairy tales",
    "kids:animals" to "Animals",
    "kids:dinos" to "Dinosaurs and dragons",
    "kids:heroes" to "Superheroes",
    "kids:family" to "Family film night",
    "kids:sing" to "Sing-alongs",
    "kids:classic" to "Classic cartoons",
    "kids:little" to "For little ones",
)

/** Kids profiles' age limits, as UK film ratings. */
val KIDS_CERTS = listOf("U", "PG", "12")

/** Collections kids see besides family franchises: Pixar, Ghibli, DreamWorks, Animated Classics, Family Christmas. */
val KIDS_COLLECTIONS = setOf(-100_003L, -110_342L, -100_521L, -14L, -303L)

data class HomeRowSetting(
    val id: String,
    val title: String,
    val on: Boolean,
    val size: Int = 1,
    val landscape: Boolean = false,
    /** Shown as a Top 10: big numbers beside the first ten posters. Null means not chosen yet. */
    val top10: Boolean? = null,
    /** Your own name for the row (null: its usual name). */
    val name: String? = null,
    /** Where it comes from, for Home layout: "Smart row", an add-on's name, "Collections"… */
    val source: String = "",
) {
    /** The name shown: yours, else its own. */
    val label: String get() = name ?: title
}

class MediaViewModel(app: Application) : AndroidViewModel(app) {
    private val zapp = app as ZappApp

    init {
        // Made now rather than when first asked for: a store that a background job makes while a page is being drawn is
        // too new for that page to read, and Compose stops the app over it.
        listOf(zapp.ratings, zapp.musicLibrary, zapp.top10)
    }
    private val repo = zapp.media
    val settings = zapp.settings

    val addons: StateFlow<List<InstalledAddon>> =
        repo.addons.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val continueWatching: StateFlow<List<WatchProgress>> =
        repo.continueWatching().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    // Titles synced from Simkl or Stremio often arrive without pictures: fill them in from your
    // add-ons once, and save them so Continue watching always has artwork.
    private val artworkTried = HashSet<String>()

    /** The show's own artwork and logo for Continue watching cards (by title id). */
    data class ShowArt(val background: String?, val logo: String?, val name: String)
    val showArt = androidx.compose.runtime.mutableStateMapOf<String, ShowArt>()

    init {
        viewModelScope.launch {
            continueWatching.collect { list ->
                for (p in list) {
                    if (!artworkTried.add(p.metaId)) continue
                    val d = runCatching { meta(p.type, p.metaId) }.getOrNull() ?: continue
                    showArt[p.metaId] = ShowArt(d.preview.background, d.preview.logo, d.preview.name)
                    // Synced titles sometimes arrive with no picture, or with only their id as a name.
                    val badName = p.name.isBlank() || Regex("^tt\\d+").containsMatchIn(p.name)
                    if (p.background == null || p.poster == null || badName) {
                        val thumb = d.videos.firstOrNull { it.id == p.videoId }?.thumbnail
                        repo.saveProgress(
                            p.copy(
                                name = if (badName) d.preview.name else p.name,
                                poster = p.poster ?: d.preview.poster,
                                background = p.background ?: thumb ?: d.preview.background,
                            ),
                        )
                    }
                }
            }
        }
    }

    val library: StateFlow<List<LibraryItem>> =
        repo.library.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** When each title was last played (library sort). */
    val lastWatched: StateFlow<Map<String, Long>> =
        repo.lastWatched.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    /** Episodes you've finished: Up next is worked out again when this changes, whether or not the next one is out. */
    val finishedEpisodes: StateFlow<Set<String>> =
        repo.finishedEpisodes.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    /** Release years for library titles (library sort), filled in as details arrive. */
    val libraryYears = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    private val libraryTried = HashSet<String>()

    init {
        // Synced library titles often arrive without a poster: fill them in once from your add-ons
        // (or TMDB) and save them. The year comes along for sorting.
        viewModelScope.launch {
            library.collect { list ->
                for (item in list) {
                    if (!libraryTried.add(item.metaId)) continue
                    val d = runCatching { meta(item.type, item.metaId) }.getOrNull() ?: continue
                    d.preview.releaseInfo?.let { Regex("\\d{4}").find(it)?.value?.toIntOrNull() }?.let { libraryYears[item.metaId] = it }
                    val badName = item.name.isBlank() || Regex("^tt\\d+").containsMatchIn(item.name)
                    if (item.poster == null || badName) {
                        repo.updateLibraryItem(item.copy(poster = item.poster ?: d.preview.poster, name = if (badName) d.preview.name else item.name))
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ profiles

    val profileStore = zapp.profiles
    val profiles: StateFlow<List<com.zapp.tv.data.Profile>> =
        profileStore.all.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    /** The profile in use (null until profiles have loaded). */
    val currentProfile: com.zapp.tv.data.Profile?
        get() = profiles.value.firstOrNull { it.id == settings.profileId } ?: profiles.value.firstOrNull()

    val isKids: Boolean get() = currentProfile?.kids == true

    fun switchProfile(id: Long) {
        settings.profileId = id
        ratings.load()
        recomputeTaste()
        nuvioVersion++
        syncNuvio(quiet = true)
        axonVersion++
        syncAxon(quiet = true)
    }

    fun addProfile(name: String, color: Int, kids: Boolean, kidsLimit: Int = 1, avatar: Int = 0) = viewModelScope.launch {
        val id = profileStore.add(name, color, kids, avatar)
        if (kids) settings.setKidsLimit(id, kidsLimit)
    }

    // ---- kids profiles: only titles up to the profile's age limit

    /** The highest UK film rating this kids profile sees: U, PG or 12. */
    val kidsCert: String get() = KIDS_CERTS[settings.kidsLimit(settings.profileId).coerceIn(0, 2)]

    /** TMDB discover limits for this kids profile: films up to its rating; series made for children or families. */
    fun kidsParams(tv: Boolean, p: MutableMap<String, String>) {
        if (tv) {
            if (p["with_genres"] == null) p["with_genres"] = if (kidsCert == "U") "10762" else "10762|10751"
            p["without_genres"] = listOfNotNull(p["without_genres"], "80|10768").joinToString("|")
        } else {
            p["certification_country"] = "GB"
            p["certification.lte"] = kidsCert
            p["without_genres"] = listOfNotNull(p["without_genres"], if (kidsCert == "12") "27" else "27|53|80|10752").joinToString("|")
        }
    }

    /** A TMDB title a kids profile may see: series for children or families; films never horror (and gentler below 12). */
    fun kidsOk(item: com.zapp.tv.data.TmdbItem): Boolean = if (item.type == "series") {
        item.genreIds.any { it == 10762 || it == 10751 } && item.genreIds.none { it == 80 || it == 10768 }
    } else {
        item.genreIds.none { it == 27 || (kidsCert != "12" && (it == 53 || it == 80 || it == 10752)) }
    }

    /** The same check for a card (by its genre names). */
    fun kidsOk(meta: MetaPreview): Boolean {
        val g = meta.genres.map { it.lowercase() }
        return if (meta.type == "series") {
            g.any { it == "kids" || it == "family" } && g.none { it == "crime" || it == "war & politics" }
        } else {
            g.none { it == "horror" || (kidsCert != "12" && (it == "thriller" || it == "crime" || it == "war")) }
        }
    }
    fun updateProfile(p: com.zapp.tv.data.Profile) = viewModelScope.launch { profileStore.update(p) }
    fun setPin(p: com.zapp.tv.data.Profile, pin: String?) = viewModelScope.launch { profileStore.setPin(p, pin) }
    fun deleteProfile(id: Long) = viewModelScope.launch { profileStore.delete(id) }
    fun pinMatches(p: com.zapp.tv.data.Profile, entered: String) = profileStore.pinMatches(p, entered)

    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
        private set

    fun clearMessage() {
        message = null
    }

    // ------------------------------------------------------------ Simkl

    sealed interface SimklState {
        data object NeedsAppId : SimklState
        data object SignedOut : SimklState
        data class WaitingForPhone(val code: String, val link: String, val shortLink: String) : SimklState
        data class SignedIn(val user: String) : SimklState
        data class Failed(val message: String) : SimklState
    }

    private val simkl = zapp.simkl

    var simklState by mutableStateOf(currentSimklState())
        private set
    var simklSyncing by mutableStateOf(false)
        private set
    var simklMessage by mutableStateOf<String?>(null)
        private set
    private var signInJob: Job? = null

    private fun currentSimklState(): SimklState = when {
        settings.simklClientId.isBlank() -> SimklState.NeedsAppId
        simkl.client.signedIn -> SimklState.SignedIn(settings.simklUser)
        else -> SimklState.SignedOut
    }

    fun refreshSimklState() {
        if (simklState !is SimklState.WaitingForPhone) simklState = currentSimklState()
    }

    /** Starts the device sign-in: shows a code and QR link, then waits for approval on the phone. */
    fun connectSimkl() {
        signInJob?.cancel()
        signInJob = viewModelScope.launch {
            try {
                val code = simkl.client.deviceCode()
                simklState = SimklState.WaitingForPhone(code.userCode, code.verificationUriComplete, code.verificationUri)
                var interval = code.interval * 1000L
                val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
                while (System.currentTimeMillis() < deadline) {
                    delay(interval)
                    when (val r = simkl.client.poll(code.deviceCode)) {
                        is com.zapp.tv.data.SimklClient.Poll.Done -> {
                            simkl.client.saveTokens(r.access, r.refresh)
                            settings.simklUser = simkl.client.userName()
                            simklState = SimklState.SignedIn(settings.simklUser)
                            syncSimkl(force = true)
                            return@launch
                        }
                        com.zapp.tv.data.SimklClient.Poll.SlowDown -> interval += 5_000
                        com.zapp.tv.data.SimklClient.Poll.Expired -> break
                        is com.zapp.tv.data.SimklClient.Poll.Failed -> {
                            simklState = SimklState.Failed(r.message)
                            return@launch
                        }
                        com.zapp.tv.data.SimklClient.Poll.Pending -> Unit
                    }
                }
                simklState = SimklState.Failed("The code ran out of time. Try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                simklState = SimklState.Failed(e.message ?: "Couldn't reach Simkl.")
            }
        }
    }

    fun cancelSimklSignIn() {
        signInJob?.cancel()
        simklState = currentSimklState()
    }

    fun disconnectSimkl() {
        simkl.client.signOut()
        simklState = currentSimklState()
        simklMessage = null
    }

    fun syncSimkl(force: Boolean = false) {
        if (simklSyncing || !simkl.client.signedIn) return
        simklSyncing = true
        viewModelScope.launch {
            try {
                val s = simkl.pull(force)
                simklMessage = when {
                    s == null -> "Already up to date"
                    s.watched + s.inProgress + s.library == 0 -> "Up to date"
                    else -> "Brought in ${s.watched} watched, ${s.inProgress} in progress, ${s.library} for your library"
                }
            } catch (e: com.zapp.tv.data.SimklClient.NotSignedIn) {
                simklState = currentSimklState()
                simklMessage = "Simkl signed Axon out. Connect it again."
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                simklMessage = e.message ?: "Couldn't reach Simkl."
            } finally {
                simklSyncing = false
            }
        }
    }

    /** Called by the player: "start", "pause" or "stop" with how far through the video it is. */
    fun scrobble(event: String, info: MediaInfo, percent: Double, durationMs: Long = 0L) {
        if (info.videoId.startsWith("catchup:")) return // TV replays aren't films or series
        if (com.zapp.tv.data.VodLibrary.isOwn(info.metaId)) return // no service would know what it is
        if (settings.incognito) return // nothing is told to Simkl, Stremio, Nuvio or your Axon account
        // Stremio: send where you got to when you pause or stop.
        if (event != "start") {
            flushNuvio()
            flushAxon()
        }
        if (event != "start" && stremio.signedIn && durationMs > 0) {
            val d = durationMs
            viewModelScope.launch {
                runCatching {
                    stremio.pushProgress(info.metaId, info.videoId, info.type, info.title, info.poster, (d * percent / 100).toLong(), d)
                }
            }
        }
        if (!simkl.client.signedIn) return
        viewModelScope.launch { simkl.scrobble(event, info.videoId, info.type, info.title, percent) }
    }

    init {
        // Sync with Simkl shortly after start and every 30 minutes while Zapp is open.
        viewModelScope.launch {
            delay(8_000)
            while (true) {
                // Not during a film (what you're watching is still told to Simkl as it happens), and
                // each in turn, while you're not moving around.
                Backstage.quietly { if (simkl.client.signedIn) syncSimkl(); while (simklSyncing) delay(300) }
                Backstage.quietly { if (stremio.signedIn) syncStremio(quiet = true); while (stremioWorking) delay(300) }
                Backstage.quietly { syncNuvio(quiet = true); while (nuvioSyncing) delay(300) }
                Backstage.quietly { syncAxon(quiet = true); while (axonSyncing) delay(300) }
                delay(30 * 60_000L)
            }
        }
    }

    // ------------------------------------------------------------ Stremio

    val stremio = zapp.stremio
    var stremioStatus by mutableStateOf<String?>(null)
        private set
    var stremioWorking by mutableStateOf(false)
        private set
    /** Bumped when the Stremio sign-in changes, so screens re-read it. */
    var stremioVersion by mutableStateOf(0)
        private set

    fun syncStremio(quiet: Boolean = false) {
        if (stremioWorking || !stremio.signedIn) return
        stremioWorking = true
        if (!quiet) stremioStatus = "Syncing with Stremio…"
        viewModelScope.launch {
            try {
                val s = stremio.pull()
                stremioStatus = "Synced: ${s.library} new in library, ${s.inProgress} in progress updated."
            } catch (e: Exception) {
                stremioStatus = e.message ?: "Couldn't reach Stremio."
            } finally {
                stremioWorking = false
            }
        }
    }

    fun stremioSignedInFromPhone() {
        stremioVersion++
        syncStremio()
    }

    fun signOutStremio() {
        stremio.signOut()
        stremioStatus = null
        stremioVersion++
    }

    // ------------------------------------------------------------ Nuvio sync

    val nuvio = zapp.nuvio
    var nuvioSyncStatus by mutableStateOf<String?>(null)
        private set
    var nuvioSyncing by mutableStateOf(false)
        private set
    /** Bumped when the Nuvio connection changes, so screens re-read it. */
    var nuvioVersion by mutableStateOf(0)
        private set
    var nuvioProfiles by mutableStateOf<List<com.zapp.tv.data.NuvioSync.NuvioProfile>>(emptyList())
        private set
    private var nuvioLastFlush = 0L

    fun nuvioReady(): Boolean {
        val pid = settings.profileId
        return nuvio.signedIn(pid) && nuvio.linkedProfile(pid) != 0
    }

    fun syncNuvio(quiet: Boolean = false, everything: Boolean = false) {
        val pid = settings.profileId
        if (nuvioSyncing || !nuvio.signedIn(pid) || nuvio.linkedProfile(pid) == 0) return
        nuvioSyncing = true
        if (!quiet) nuvioSyncStatus = if (everything) "Pulling everything from Nuvio…" else "Syncing with Nuvio…"
        viewModelScope.launch {
            try {
                val s = if (everything) nuvio.pullAgain(pid) else nuvio.sync(pid)
                nuvioSyncStatus = if (s.progress + s.watched + s.library + s.removed + s.sent == 0) {
                    "Up to date"
                } else {
                    buildList {
                        if (s.progress > 0) add("${s.progress} in progress")
                        if (s.watched > 0) add("${s.watched} watched")
                        if (s.library > 0) add("${s.library} for your library")
                        if (s.removed > 0) add("${s.removed} removed")
                        if (s.sent > 0) add("${s.sent} sent to Nuvio")
                    }.joinToString(", ").replaceFirstChar { it.uppercase() }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nuvioSyncStatus = e.message ?: "Couldn't reach Nuvio."
            } finally {
                nuvioSyncing = false
                nuvioVersion++
            }
        }
    }

    /** Sends queued changes now, or (when [force] is false) at most about once a minute. */
    fun flushNuvio(force: Boolean = true) {
        val pid = settings.profileId
        if (!nuvio.signedIn(pid) || nuvio.linkedProfile(pid) == 0) return
        val now = System.currentTimeMillis()
        if (!force && now - nuvioLastFlush < 60_000) return
        nuvioLastFlush = now
        viewModelScope.launch {
            try {
                nuvio.flush(pid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Stays queued; sent on the next sync or flush.
            }
        }
    }

    /** Back to Zapp after it was in the background. */
    fun onAppResumed() {
        val pid = settings.profileId
        if (System.currentTimeMillis() - nuvio.lastSync(pid) > 2 * 60_000) syncNuvio(quiet = true)
        if (System.currentTimeMillis() - axon.lastSync(pid) > 2 * 60_000) syncAxon(quiet = true)
    }

    fun loadNuvioProfiles() {
        val pid = settings.profileId
        if (!nuvio.signedIn(pid)) return
        viewModelScope.launch {
            try {
                nuvioProfiles = nuvio.profiles(pid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nuvioSyncStatus = e.message
            }
        }
    }

    fun linkNuvioProfile(p: com.zapp.tv.data.NuvioSync.NuvioProfile) = viewModelScope.launch {
        nuvio.linkProfile(settings.profileId, p)
        nuvioVersion++
        syncNuvio()
    }

    fun nuvioSignedInFromPhone() {
        nuvioVersion++
        loadNuvioProfiles()
        syncNuvio()
    }

    fun disconnectNuvio() = viewModelScope.launch {
        nuvio.signOut(settings.profileId)
        nuvioSyncStatus = null
        nuvioProfiles = emptyList()
        nuvioVersion++
    }

    // ------------------------------------------------------------ Axon account (optional sign-in; syncs with the web version and the Mac app)

    val axon = zapp.axon
    var axonSyncStatus by mutableStateOf<String?>(null)
        private set
    var axonSyncing by mutableStateOf(false)
        private set
    /** Bumped when the Axon account connection changes, so screens re-read it. */
    var axonVersion by mutableStateOf(0)
        private set
    var axonProfiles by mutableStateOf<List<com.zapp.tv.data.AxonAccount.WebProfile>>(emptyList())
        private set
    private var axonLastFlush = 0L

    /** Set when something changed (an add-on, a key) while a sync was running: one more follows it. */
    private var axonAgain = false

    fun syncAxon(quiet: Boolean = false, everything: Boolean = false) {
        if (!axon.signedIn()) return
        if (axonSyncing) {
            axonAgain = true
            return
        }
        axonSyncing = true
        if (!quiet) axonSyncStatus = if (everything) "Pulling everything from your Axon account…" else "Syncing with your Axon account…"
        viewModelScope.launch {
            try {
                // Add-ons, keys and profiles first (they can link this profile), then what's been watched.
                var setupError: String? = null
                val setup = try {
                    zapp.axonSetup.sync()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    setupError = e.message ?: "Couldn't reach your Axon account."
                    null
                }
                val pid = settings.profileId
                val s = if (axon.ready(pid)) (if (everything) axon.pullAgain(pid) else axon.sync(pid)) else null
                // The Home layout goes to the account too, so the website and the Mac app follow it.
                runCatching { pushHomeLayout() }.onFailure { if (it is CancellationException) throw it }
                val words = buildList {
                    if (s != null) {
                        if (s.progress > 0) add("${s.progress} in progress")
                        if (s.watched > 0) add("${s.watched} watched")
                        if (s.library > 0) add("${s.library} for your library")
                        if (s.removed > 0) add("${s.removed} removed")
                        if (s.sent > 0) add("${s.sent} sent to your account")
                    }
                    if (setup != null) addAll(setup.words())
                }
                axonSyncStatus = when {
                    words.isNotEmpty() -> words.joinToString(", ").replaceFirstChar { it.uppercase() }
                    setupError != null -> setupError
                    setup?.note != null -> setup.note
                    s == null -> "Choose which Axon account profile this one is."
                    else -> "Up to date"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                axonSyncStatus = e.message ?: "Couldn't reach your Axon account."
            } finally {
                axonSyncing = false
                axonVersion++
                if (axonAgain) {
                    axonAgain = false
                    syncAxon(quiet = true)
                }
            }
        }
    }

    /** This profile's Home rows (their order, which are on, and the Top 10 charts) as the account keeps them. */
    private suspend fun pushHomeLayout() {
        val pid = settings.profileId
        if (isKids || !axon.ready(pid)) return
        val refs = catalogs(null).associateBy { it.key }
        val rows = homeLayout(refs.values.toList())
        val arr = JSONArray()
        rows.forEach { r ->
            // The titles go too, for the rows the website and the Mac app can't make themselves (For you, your
            // tastes, the season's, public lists, an add-on they don't have). Never a private add-on's.
            val smart = homeShown[r.id].takeIf { homeShownFor == pid }
            val ref = refs[r.id]
            val items = when {
                !r.on -> null
                smart != null -> smart.second
                r.id.startsWith("list:") -> listRowItems[r.id]
                ref != null && ref.addon.addon.id > 0 && !com.zapp.tv.data.isAdultAddon(ref.addon) -> cachedPage(ref)
                else -> null
            }?.filter { it.id.startsWith("tt") && ':' !in it.id && (it.type == "movie" || it.type == "series") }?.take(20).orEmpty()
            val o = JSONObject().put("id", r.id).put("title", r.name ?: smart?.first ?: r.title).put("on", r.on).put("landscape", r.landscape).put("top10", r.top10 == true)
            if (items.isNotEmpty()) o.put("items", JSONArray().apply { items.forEach { put(JSONObject().put("id", it.id).put("type", it.type).put("name", it.name)) } })
            arr.put(o)
        }
        val charts = JSONArray()
        top10.rowsInOrder().forEach { charts.put(it.id) }
        axon.pushLayout(pid, JSONObject().put("v", 1).put("rows", arr).put("top10", charts).toString())
    }

    /** What Home's own rows are showing (row id to its title and titles), for the website and the Mac app. */
    private var homeShown: Map<String, Pair<String, List<MetaPreview>>> = emptyMap()
    private var homeShownFor = -1L

    fun homeShows(rows: Map<String, Pair<String, List<MetaPreview>>>) {
        if (isKids) return
        val same = homeShown.keys == rows.keys && rows.all { (k, v) -> homeShown[k]?.second?.map { it.id } == v.second.map { it.id } }
        val sameProfile = homeShownFor == settings.profileId
        homeShown = rows
        homeShownFor = settings.profileId
        if (!same || !sameProfile) pushLayoutSoon()
    }

    private var layoutPush: Job? = null

    init {
        // Top 10 charts added, removed or moved (from the TV or the phone page) go to the account with the rest of Home.
        viewModelScope.launch {
            snapshotFlow { zapp.top10.version }.drop(1).collect { pushLayoutSoon() }
        }
    }

    init {
        // The poster settings go to the account a few seconds after they're changed (the Mac app and the website follow them).
        viewModelScope.launch {
            snapshotFlow { Triple(settings.posterPattern, settings.posterPatternOn, settings.cleanPosters) }.drop(1).debounce(4_000).collect {
                try {
                    zapp.axonSetup.postersChanged()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Sent with the next sync.
                }
            }
        }
    }

    /** A few seconds after the Home layout changes (so a run of changes goes as one). */
    fun pushLayoutSoon() {
        if (!axon.signedIn()) return
        layoutPush?.cancel()
        layoutPush = viewModelScope.launch {
            delay(4000)
            try {
                pushHomeLayout()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Sent with the next sync.
            }
        }
    }

    /** Sends queued changes now, or (when [force] is false) at most about once a minute. */
    fun flushAxon(force: Boolean = true) {
        val pid = settings.profileId
        if (!axon.ready(pid)) return
        val now = System.currentTimeMillis()
        if (!force && now - axonLastFlush < 60_000) return
        axonLastFlush = now
        viewModelScope.launch {
            try {
                axon.flush(pid)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Stays queued; sent on the next sync or flush.
            }
        }
    }

    fun loadAxonProfiles() {
        if (!axon.signedIn()) return
        viewModelScope.launch {
            try {
                axonProfiles = axon.profiles()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                axonSyncStatus = e.message
            }
        }
    }

    fun linkAxonProfile(p: com.zapp.tv.data.AxonAccount.WebProfile) = viewModelScope.launch {
        axon.linkProfile(settings.profileId, p)
        axonVersion++
        syncAxon()
    }

    fun axonSignedInFromPhone() {
        axonVersion++
        loadAxonProfiles()
        syncAxon()
    }

    fun disconnectAxon() = viewModelScope.launch {
        axon.signOut()
        axonSyncStatus = null
        axonProfiles = emptyList()
        axonVersion++
    }

    // ------------------------------------------------------------ Nuvio import

    var nuvioStatus by mutableStateOf<String?>(null)
        private set
    var nuvioWorking by mutableStateOf(false)
        private set

    /** Copies add-ons from Nuvio TV's "Manage from phone" page into Zapp, skipping ones already here. */
    fun importFromNuvio(otherDevice: String?) {
        if (nuvioWorking) return
        nuvioWorking = true
        nuvioStatus = "Looking for Nuvio…"
        viewModelScope.launch {
            try {
                val found = repo.nuvio.find(otherDevice)
                if (found == null) {
                    nuvioStatus = "Couldn't find Nuvio's add-on page. In Nuvio, open Add-ons and choose Manage from phone, " +
                        "then press Home (don't close it) and try again."
                    return@launch
                }
                if (found.addons.isEmpty()) {
                    nuvioStatus = "Found Nuvio, but it has no add-ons to bring over."
                    return@launch
                }
                val added = ArrayList<String>()
                val skipped = ArrayList<String>()
                val failed = ArrayList<String>()
                for ((url, name) in found.addons) {
                    nuvioStatus = "Adding $name…"
                    try {
                        repo.addAddon(url)
                        added.add(name)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        if (e.message?.contains("already installed") == true) skipped.add(name) else failed.add(name)
                    }
                }
                nuvioStatus = buildString {
                    append(if (added.isEmpty()) "Nothing new to add." else "Brought over ${added.size}: ${added.joinToString(", ")}.")
                    if (skipped.isNotEmpty()) append(" Already here: ${skipped.size}.")
                    if (failed.isNotEmpty()) append(" Couldn't add: ${failed.joinToString(", ")}.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                nuvioStatus = e.message ?: "Something went wrong reading Nuvio's list."
            } finally {
                nuvioWorking = false
            }
        }
    }

    // ------------------------------------------------------------ debrid services

    sealed interface DebridSignIn {
        data object None : DebridSignIn
        data class Waiting(val service: String, val code: String, val link: String, val shortLink: String) : DebridSignIn
        data class Failed(val message: String) : DebridSignIn
    }

    val debrid = zapp.debrid

    /** How sources have done on this box (sources that learn). */
    val sourceStats get() = zapp.sourceStats
    var debridSignIn by mutableStateOf<DebridSignIn>(DebridSignIn.None)
        private set
    private var debridJob: Job? = null

    /** True when at least one debrid service is connected (re-read when sign-ins change). */
    val debridConnected: Boolean
        get() {
            settings.debridVersion
            return debrid.connected.isNotEmpty()
        }

    fun debridNames(): List<String> {
        settings.debridVersion
        return debrid.connected.map { it.name }
    }

    fun connectRealDebrid() {
        debridJob?.cancel()
        debridJob = viewModelScope.launch {
            try {
                val d = debrid.realDebrid.startSignIn()
                debridSignIn = DebridSignIn.Waiting("Real-Debrid", d.userCode, d.directUrl, d.url)
                val deadline = System.currentTimeMillis() + d.expiresIn * 1000L
                while (System.currentTimeMillis() < deadline) {
                    delay(d.interval * 1000L)
                    if (debrid.realDebrid.poll(d)) {
                        debridSignIn = DebridSignIn.None
                        message = "Real-Debrid connected"
                        return@launch
                    }
                }
                debridSignIn = DebridSignIn.Failed("The code ran out of time. Try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                debridSignIn = DebridSignIn.Failed(e.message ?: "Couldn't reach Real-Debrid.")
            }
        }
    }

    fun connectAllDebrid() {
        debridJob?.cancel()
        debridJob = viewModelScope.launch {
            try {
                val p = debrid.allDebrid.startSignIn()
                debridSignIn = DebridSignIn.Waiting("AllDebrid", p.pin, p.url, "alldebrid.com/pin")
                val deadline = System.currentTimeMillis() + p.expiresIn * 1000L
                while (System.currentTimeMillis() < deadline) {
                    delay(5_000)
                    if (debrid.allDebrid.poll(p)) {
                        debridSignIn = DebridSignIn.None
                        message = "AllDebrid connected"
                        return@launch
                    }
                }
                debridSignIn = DebridSignIn.Failed("The PIN ran out of time. Try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                debridSignIn = DebridSignIn.Failed(e.message ?: "Couldn't reach AllDebrid.")
            }
        }
    }

    fun cancelDebridSignIn() {
        debridJob?.cancel()
        debridSignIn = DebridSignIn.None
    }

    fun disconnectDebrid(id: String) {
        debrid.all.firstOrNull { it.id == id }?.signOut()
    }

    var resolving by mutableStateOf<String?>(null)
        private set

    /** A short message on the starting screen while something is got ready (e.g. matching the TV). */
    fun showStarting(text: String?) {
        resolving = text
    }

    // ------------------------------------------------------------ getting ready before Play

    /** Sources for one film or episode, fetched ahead (from its details page) and shared with the sources screen. */
    class Prefetch(val type: String, val videoId: String) {
        val batches = androidx.compose.runtime.mutableStateListOf<StreamBatch>()
        val finished = mutableStateOf(false)
        val startedAt = System.currentTimeMillis()
        var job: kotlinx.coroutines.Job? = null
        val fresh: Boolean get() = System.currentTimeMillis() - startedAt < 10 * 60_000L
    }
    private val prefetches = LinkedHashMap<String, Prefetch>()

    /** Debrid links already fetched, by torrent and file, kept for 10 minutes (links can expire). */
    private val readyLinks = HashMap<String, Pair<String, Long>>()
    private fun linkKey(s: com.zapp.tv.addons.StreamItem) = "${s.infoHash?.lowercase()}|${s.fileIdx}|${s.filename}"

    /**
     * Starts (or reuses) asking the add-ons for a title's sources. Called by the details page, so
     * the list is usually there already when you press Play.
     */
    fun prefetchStreams(type: String, videoId: String): Prefetch {
        val key = "$type|$videoId"
        prefetches[key]?.takeIf { p ->
            p.fresh && p.job?.isCancelled != true && !(p.finished.value && p.batches.all { it.streams.isEmpty() })
        }?.let { return it }
        val p = Prefetch(type, videoId)
        prefetches[key] = p
        // Keep only the last few.
        while (prefetches.size > 3) {
            val oldest = prefetches.keys.first()
            prefetches.remove(oldest)?.job?.cancel()
        }
        prefetchSubtitles(type, videoId)
        p.job = viewModelScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(30_000) {
                streams(type, videoId).collect { p.batches.add(it) }
            }
            p.finished.value = true
        }
        return p
    }

    /**
     * Level 2: once the sources are in, picks the one autoplay would choose and, for a torrent,
     * gets its debrid link ready, so Play goes straight to the picture.
     */
    fun prepareLink(type: String, videoId: String, metaId: String, title: String, nextEpisode: Boolean = false) {
        // (The next episode from Up next always plays the first source, whatever the autoplay setting.)
        if ((!settings.autoPlayFirst && !nextEpisode) || !settings.prepareLinks || !debridConnected) return
        val p = prefetchStreams(type, videoId)
        viewModelScope.launch {
            kotlinx.coroutines.withTimeoutOrNull(30_000) { snapshotFlow { p.finished.value }.first { it } }
            val order = addons.value.map { it.manifest.name }
            val cap = when (settings.maxQuality) { 1 -> 1080; 2 -> 720; else -> Int.MAX_VALUE }
            val all = p.batches.sortedBy { b -> order.indexOf(b.addonName).let { if (it < 0) Int.MAX_VALUE else it } }
                .flatMap { b ->
                    val ctx = getApplication<android.app.Application>()
                    val kept = b.streams.filter { it.qualityRank <= cap && com.zapp.tv.data.PictureFilter.keep(ctx, settings.hdrMode, it) }
                    if (settings.bestFirst) kept.sortedByDescending { com.zapp.tv.data.SourceRank.score(ctx, settings, sourceStats, it, it.markedReady == true, settings.hdrMode) } else kept
                }
            // Only sources the debrid service already has (cached): they cost nothing to add and use no
            // download slot. If none are cached, nothing is prepared and Play works as usual.
            val hashes = all.mapNotNull { it.infoHash?.lowercase() }.distinct()
            if (hashes.isEmpty()) return@launch
            val cached = runCatching { debrid.ready(hashes) }.getOrNull()
            fun ok(s: com.zapp.tv.addons.StreamItem): Boolean {
                val h = s.infoHash?.lowercase() ?: return false
                return if (cached != null) h in cached else s.markedReady == true
            }
            val last = if (settings.sameSource) lastSource(metaId) else null
            val choice = last?.takeIf { it.videoId == videoId && it.key != null }?.let { l -> all.firstOrNull { ok(it) && (it.url ?: it.infoHash) == l.key } }
                ?: last?.binge?.let { g -> all.firstOrNull { ok(it) && it.bingeGroup == g } }
                ?: last?.let { l -> all.firstOrNull { ok(it) && it.addonName == l.addon && it.qualityRank == l.quality } }
                ?: (if (settings.bestFirst) {
                    // The same source autoplay will take: the top score across every add-on.
                    val ctx = getApplication<android.app.Application>()
                    all.filter { ok(it) }.maxByOrNull { com.zapp.tv.data.SourceRank.score(ctx, settings, sourceStats, it, it.markedReady == true, settings.hdrMode) }
                } else all.firstOrNull { ok(it) })
                ?: return@launch
            val k = linkKey(choice)
            if (readyLinks[k]?.let { System.currentTimeMillis() - it.second < 10 * 60_000L } == true) return@launch
            runCatching { debrid.resolve(com.zapp.tv.data.TorrentRef(choice.infoHash!!.lowercase(), choice.fileIdx, choice.filename, title, choice.trackers, choice.resolveService)) }
                .getOrNull()?.let { (_, url) ->
                    readyLinks[k] = url to System.currentTimeMillis()
                    // The first few seconds of the video too, so Play shows the picture at once.
                    if (settings.warmStream) com.zapp.tv.data.StreamWarmer.warm(getApplication(), viewModelScope, url)
                    // While you read the page: the film's frame rate, so the TV can switch before it starts.
                    if (settings.frameRateMode != 0) com.zapp.tv.data.FrameRateProbe.probe(url, emptyMap(), timeoutMs = 25_000)
                }
        }
    }

    /** Whether a title has a version that isn't Dolby Vision to go to instead ([not]: the ones already tried). */
    fun hasPlainVersion(type: String, videoId: String, not: Set<String>): Boolean = prefetchStreams(type, videoId).batches.any { b ->
        b.streams.any { s ->
            s.pictureKind < 2 && s.qualityRank >= 720 && s.markedReady != false && (s.playable || (debridConnected && s.infoHash != null)) && (s.url ?: s.infoHash) !in not
        }
    }

    /** Turns a torrent source into a playable link through the connected debrid service(s). */
    private var resolveJob: kotlinx.coroutines.Job? = null
    private var resolveTurn = 0

    /** Backing out while a debrid link is being fetched: stop waiting for it (it won't start the film). */
    fun cancelResolve() {
        resolveTurn++
        resolveJob?.cancel()
        resolveJob = null
        resolving = null
    }

    fun resolveTorrent(stream: com.zapp.tv.addons.StreamItem, title: String, onReady: (String) -> Unit, onError: (String) -> Unit) {
        val hash = stream.infoHash ?: return onError("This source has no torrent to fetch.")
        // Got ready earlier (from the details page): straight to the player.
        readyLinks[linkKey(stream)]?.takeIf { System.currentTimeMillis() - it.second < 10 * 60_000L }?.let { return onReady(it.first) }
        // A newer request replaces one still waiting (it may never answer).
        resolveJob?.cancel()
        val turn = ++resolveTurn
        resolving = "Getting it from ${debrid.order(stream.resolveService).firstOrNull()?.name ?: "your debrid service"}…"
        resolveJob = viewModelScope.launch {
            try {
                val (_, url) = debrid.resolve(com.zapp.tv.data.TorrentRef(hash.lowercase(), stream.fileIdx, stream.filename, title, stream.trackers, stream.resolveService))
                readyLinks[linkKey(stream)] = url to System.currentTimeMillis()
                onReady(url)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onError(e.message ?: "Couldn't play this source.")
            } finally {
                // (Not when a newer one has taken over: the words on screen are its own.)
                if (turn == resolveTurn) resolving = null
            }
        }
    }

    // ------------------------------------------------------------ add-ons

    fun addAddon(url: String, onDone: () -> Unit = {}) {
        if (busy != null) return
        busy = "Installing add-on…"
        message = null
        viewModelScope.launch {
            try {
                val a = repo.addAddon(url)
                message = "Installed ${a.manifest.name}"
                onDone()
                syncAxon(quiet = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message ?: "That add-on couldn't be installed."
            } finally {
                busy = null
            }
        }
    }

    fun removeAddon(id: Long) = viewModelScope.launch {
        repo.removeAddon(id)
        syncAxon(quiet = true)
    }

    fun setEnabled(id: Long, enabled: Boolean) = viewModelScope.launch { repo.setEnabled(id, enabled) }

    fun move(id: Long, up: Boolean) = viewModelScope.launch { repo.move(id, up) }
    fun moveToEnd(id: Long, top: Boolean) = viewModelScope.launch { repo.moveToEnd(id, top) }

    fun refreshAddons() {
        if (busy != null) return
        busy = "Refreshing add-ons…"
        viewModelScope.launch {
            try {
                repo.refreshManifests()
                message = "Add-ons refreshed"
            } finally {
                busy = null
            }
        }
    }

    // ------------------------------------------------------------ browsing

    suspend fun catalogs(type: String?): List<CatalogRef> = repo.catalogs(type) + top10Refs().filter { type == null || it.def.type == type }

    // ---- Top 10 rows: a built-in "add-on" whose catalogues are the charts you chose

    val top10 get() = zapp.top10

    /** Bumped when Top 10 rows are added, removed or moved (here or from the phone), so Home and Settings follow. */
    val top10Version: Int get() = top10.version

    private val top10Addon by lazy {
        com.zapp.tv.addons.InstalledAddon(
            com.zapp.tv.data.Addon(id = -1, manifestUrl = "", addonId = com.zapp.tv.data.Top10.ADDON_ID, name = "Top 10", version = "1", description = null, logo = null, manifestJson = "{}", enabled = true, sortOrder = 0, addedAt = 0),
            com.zapp.tv.addons.Manifest(com.zapp.tv.data.Top10.ADDON_ID, "Top 10", "1", null, null, listOf("movie", "series"), null, emptyList(), emptyList(), false),
            "",
        )
    }

    fun top10Refs(): List<CatalogRef> = top10.rows().map { r ->
        val name = top10.title(r).removePrefix("Top 10 films on ").removePrefix("Top 10 series on ")
        CatalogRef(top10Addon, com.zapp.tv.addons.CatalogDef(r.type, "${r.country}|${r.service}", "Top 10 on $name", emptyList()))
    }

    private fun top10Row(ref: CatalogRef): com.zapp.tv.data.Top10.Row? {
        if (ref.addon.addon.addonId != com.zapp.tv.data.Top10.ADDON_ID) return null
        val (country, service) = ref.def.id.split('|').takeIf { it.size == 2 } ?: return null
        return com.zapp.tv.data.Top10.Row(country, service, ref.def.type)
    }

    fun addTop10(rows: List<com.zapp.tv.data.Top10.Row>) = top10.add(rows)
    fun removeTop10(r: com.zapp.tv.data.Top10.Row) = top10.remove(r)

    fun cachedPage(ref: CatalogRef): List<MetaPreview>? =
        if (top10Row(ref) != null) top10.cached(top10Row(ref)!!) else repo.cachedFirstPage(ref)?.let { list -> if (isKids) list.filter { com.zapp.tv.data.ProfileStore.kidsSafe(it.genres) } else list }

    private val warmed = java.util.Collections.synchronizedSet(HashSet<String>())

    /**
     * Gets rows ready before you scroll to them: each catalogue's first page, and the pictures of
     * its first cards, so rows further down are already there when they come into view.
     */
    /** The first posters of the rows you're about to come to, ready to be drawn. */
    fun postersAhead(rows: List<List<MetaPreview>>, landscape: Boolean = false, size: Int = 1) {
        val loader = coil3.SingletonImageLoader.get(getApplication())
        // As big as the card will draw it, so it isn't read a second time.
        val w = (cardWidth(size, landscape).value * getApplication<android.app.Application>().resources.displayMetrics.density).toInt() + 2
        val h = if (landscape) (w / WideAspect).toInt() + 2 else w * 3 / 2 + 2
        for (row in rows) for (m in row.take(9)) {
            val pic = cardPicture(m, landscape) ?: continue
            if (!ahead.add(pic)) continue
            loader.enqueue(coil3.request.ImageRequest.Builder(getApplication()).data(pic).size(w, h).scale(coil3.size.Scale.FILL).build())
        }
        // (Asked for again after a while: memory may have needed the room.)
        if (ahead.size > 120) ahead.clear()
    }

    private val ahead = HashSet<String>()

    /** The picture a card draws first (see PosterCard). */
    private fun cardPicture(m: MetaPreview, landscape: Boolean): String? =
        if (landscape && m.posterShape != "landscape") (m.background ?: m.poster)?.takeIf { it.isNotBlank() } else posterPics(m.id, m.posterShape, m.poster).firstOrNull { !it.isNullOrBlank() }

    /** [wide]: the rows (by key) that show wide cards. */
    fun warmRows(refs: List<CatalogRef>, wide: Set<String> = emptySet()) {
        val todo = refs.filter { warmed.add(it.key) }
        if (todo.isEmpty()) return
        viewModelScope.launch {
            val gate = kotlinx.coroutines.sync.Semaphore(4)
            val loader = coil3.SingletonImageLoader.get(getApplication())
            todo.map { ref ->
                async {
                    gate.withPermit {
                        val items = runCatching { page(ref, 0) }.getOrDefault(emptyList())
                        // The posters the cards will show (the plain ones, usually, not the add-on's own), onto the
                        // box's storage: memory is kept for the rows near you (see [postersAhead]).
                        items.take(9).forEach { m ->
                            val pic = cardPicture(m, ref.key in wide) ?: return@forEach
                            loader.enqueue(
                                coil3.request.ImageRequest.Builder(getApplication()).data(pic).size(40, 60)
                                    .memoryCachePolicy(coil3.request.CachePolicy.DISABLED).build(),
                            )
                        }
                    }
                }
            }.awaitAll()
        }
    }

    suspend fun page(ref: CatalogRef, skip: Int): List<MetaPreview> =
        if (top10Row(ref) != null) (if (skip > 0) emptyList() else top10.chart(top10Row(ref)!!)) else repo.catalogPage(ref, skip).let { list -> if (isKids) list.filter { com.zapp.tv.data.ProfileStore.kidsSafe(it.genres) } else list }

    suspend fun meta(type: String, id: String): MetaDetail? {
        if (com.zapp.tv.data.VodLibrary.isOwn(id)) return ownMeta(type, id)
        val m = repo.meta(type, id) ?: return if (fromProvider(id)) vod.title(id)?.let { vod.detail(it, id) } else null
        if (!tmdb.enabled || !id.startsWith("tt")) return m
        val t = runCatching { tmdb.details(id, type) }.getOrNull() ?: return m
        // TMDB's official trailer (often 4K) over the add-on's, and its art where the add-on has none.
        return m.copy(
            trailerYoutube = t.trailerKey ?: m.trailerYoutube,
            preview = m.preview.copy(
                logo = m.preview.logo ?: t.logo,
                background = m.preview.background ?: t.backdrop,
            ),
        )
    }

    /** The add-ons that will be asked for a title's sources (none for one opened from Live TV's Movies or Series). */
    fun askedAddons(type: String, videoId: String): List<String> =
        if (fromProvider(videoId.substringBefore(':'))) emptyList()
        else addons.value.filter { it.addon.enabled && it.manifest.supports("stream", type, videoId) }.map { it.manifest.name }

    /** Everyone who offers this title, each answer as it comes; ends once they've all answered. */
    fun streams(type: String, videoId: String): Flow<StreamBatch> {
        val id = videoId.substringBefore(':')
        val asked = askedAddons(type, videoId).size
        val theirs = repo.streams(type, videoId).take(asked.coerceAtLeast(1))
        return when {
            fromProvider(id) -> providerSources(type, videoId)
            // Last played from your provider: still there to carry on with, beside what the add-ons have.
            lastSource(id)?.key?.startsWith(com.zapp.tv.data.VOD_LINK) == true ->
                if (asked == 0) providerSources(type, videoId) else kotlinx.coroutines.flow.merge(providerSources(type, videoId), theirs)
            else -> theirs
        }
    }

    // ------------------------------------------------------------ your provider's films and series (Live TV, Movies and Series)

    val vod get() = zapp.vod

    /** Titles opened from Live TV's Movies or Series: they play from your provider. */
    private val fromVod = HashSet<String>()

    fun fromProvider(id: String): Boolean = com.zapp.tv.data.VodLibrary.isOwn(id) || id in fromVod

    /** Notes where a title was opened from, which decides who's asked for its sources. */
    fun openedFrom(id: String, provider: Boolean) {
        if (if (provider) fromVod.add(id) else fromVod.remove(id)) prefetches.keys.filter { it.substringAfter('|').substringBefore(':') == id }.forEach { prefetches.remove(it)?.job?.cancel() }
    }

    private fun providerSources(type: String, videoId: String): Flow<StreamBatch> = kotlinx.coroutines.flow.flow {
        val list = try {
            vod.sources(type, videoId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            emptyList()
        }
        emit(StreamBatch(list.firstOrNull()?.addonName.orEmpty(), list, if (list.isEmpty()) "Your provider doesn't have this ${if (type == "series") "episode" else "film"}." else null))
    }

    /** The link to give the player: your provider's login is only added here, and never kept. */
    fun playable(url: String): String = zapp.repository.vodUrl(url)

    /** What Axon knows about a title it calls by its own number: the usual page if TMDB knew it, else the provider's word. */
    private suspend fun ownMeta(type: String, id: String): MetaDetail? {
        val t = vod.title(id) ?: return null
        val m = vod.imdb(t)?.let { meta(type, it) } ?: return vod.detail(t, id)
        return m.copy(preview = m.preview.copy(id = id), videos = m.videos.map { v -> if (v.season != null && v.episode != null) v.copy(id = "$id:${v.season}:${v.episode}") else v })
    }

    /** The card you chose, as the title to open: by its IMDb id if it has one, so it's the same title everywhere in Axon. */
    suspend fun openFromProvider(card: MetaPreview): MetaPreview {
        val t = vod.title(card.id)
        val id = t?.let { kotlinx.coroutines.withTimeoutOrNull(3_000) { runCatching { vod.imdb(it) }.getOrNull() } } ?: card.id
        openedFrom(id, provider = true)
        return card.copy(id = id)
    }

    private val vodWake = kotlinx.coroutines.channels.Channel<Unit>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var vodJob: Job? = null

    /** Movies or Series has been opened: the lists are read if they're old (or never were), and sorted from then on. */
    fun wantVod() {
        if (vodJob?.isActive == true) vodWake.trySend(Unit) else vodJob = viewModelScope.launch { keepVod() }
    }

    private suspend fun keepVod() {
        // Between one question to TMDB and the next: not while you're moving about, or a film's on.
        vod.calm = {
            Backstage.awaitNoFilm(5_000)
            while (Motion.moving || Motion.held) delay(150)
        }
        while (true) {
            try {
                val first = vod.isEmpty()
                if (vod.due()) {
                    // The first time someone's waiting for it; after that it's done when the box has nothing better to do.
                    if (first) vod.refresh() else Backstage.quietly { vod.refresh() }
                }
                vod.franchiseIds = { catalogue.filter { it.kind == "franchise" }.map { it.id to it.name } }
                if (tmdb.enabled && catalogue.isEmpty()) loadCatalogue()
                // Straight on to what's popular now, so the first page has its posters and order.
                if (first) repeat(2) { vod.lookUpSome() }
                // The rest a second's worth at a time: it stops for a film and while you're moving about, but not for a
                // trailer or a channel, which it only goes easier beside. (Waiting for the box to be idle took days.)
                var tries = 0
                while (true) {
                    Backstage.awaitNoFilm(5_000)
                    while (Motion.moving || Motion.held) delay(200)
                    when (vod.lookUpSome()) {
                        com.zapp.tv.data.VodLibrary.Step.Done -> break
                        com.zapp.tv.data.VodLibrary.Step.More -> {
                            tries = 0
                            delay(if (TrailerMotion.on || Backstage.playing) 900 else 150)
                        }
                        // The connection or TMDB is having a moment: soon again, then less often.
                        com.zapp.tv.data.VodLibrary.Step.NoAnswer -> delay((15_000L shl tries.coerceAtMost(5)).also { tries++ })
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Tried again next time round.
            }
            kotlinx.coroutines.withTimeoutOrNull(30 * 60_000L) { vodWake.receive() }
        }
    }

    init {
        // Someone who uses Movies and Series finds them up to date.
        viewModelScope.launch {
            delay(75_000)
            if (vodJob?.isActive != true && runCatching { vod.used() }.getOrDefault(false)) wantVod()
        }
    }

    /** What you've started and last played from your provider. */
    fun startedFromProvider(series: Boolean, all: List<WatchProgress>): List<WatchProgress> {
        val sources = try { JSONObject(settings.lastSourcesJson.ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
        return all.filter {
            (it.type == "series") == series && (it.percent ?: 0.0) >= 0 &&
                (com.zapp.tv.data.VodLibrary.isOwn(it.metaId) || sources.optJSONObject(it.metaId)?.optString("k").orEmpty().startsWith(com.zapp.tv.data.VOD_LINK))
        }
    }

    // Subtitles are fetched while the sources load, so they're ready when playback starts.
    private val subtitleJobs = HashMap<String, kotlinx.coroutines.Deferred<List<com.zapp.tv.addons.ExternalSubtitle>>>()

    fun prefetchSubtitles(type: String, videoId: String) {
        // Asked again if the last try found nothing (an add-on that was slow or down then).
        subtitleJobs[videoId]?.let { job ->
            if (!job.isCompleted || runCatching { job.getCompleted() }.getOrNull().orEmpty().isNotEmpty()) return
        }
        val langs = subtitleLanguages()
        subtitleJobs[videoId] = viewModelScope.async {
            try {
                repo.subtitles(type, videoId, langs)
            } catch (e: Exception) {
                emptyList()
            }
        }
    }

    private fun subtitleLanguages(): Set<String> =
        setOf("en", com.zapp.tv.addons.normalizeLang(settings.subtitleLanguage.ifBlank { "en" }))

    /**
     * Subtitles asked for with the playing file's details (its hash, size and name: see
     * FileFingerprint), so add-ons can put the ones made for that very release first. Waits at most [waitMs].
     */
    suspend fun subtitlesForFile(type: String, videoId: String, extra: String, waitMs: Long = 3_000): List<com.zapp.tv.addons.ExternalSubtitle> {
        val key = "$videoId|$extra"
        // Asked again if the last try found nothing (an add-on that was slow or down then).
        subtitleJobs[key]?.let { job ->
            if (job.isCompleted && runCatching { job.getCompleted() }.getOrNull().orEmpty().isEmpty()) subtitleJobs.remove(key)
        }
        val langs = subtitleLanguages()
        val job = subtitleJobs.getOrPut(key) {
            viewModelScope.async {
                try {
                    repo.subtitles(type, videoId, langs, extra)
                } catch (e: Exception) {
                    emptyList()
                }
            }
        }
        return kotlinx.coroutines.withTimeoutOrNull(waitMs) { job.await() }.orEmpty()
    }

    /** The prefetched subtitles, waiting at most [waitMs] for them. */
    suspend fun subtitlesFor(type: String, videoId: String, waitMs: Long = 3_000): List<com.zapp.tv.addons.ExternalSubtitle> {
        prefetchSubtitles(type, videoId)
        return kotlinx.coroutines.withTimeoutOrNull(waitMs) { subtitleJobs[videoId]?.await() }.orEmpty()
    }

    // ------------------------------------------------------------ search

    /** Your last searches, newest first (kept per profile). */
    var recentSearches by mutableStateOf(settings.recentSearches)
        private set

    fun addRecentSearch(q: String) {
        val t = q.trim()
        if (t.length < 2 || settings.incognito) return
        recentSearches = (listOf(t) + recentSearches.filterNot { it.equals(t, ignoreCase = true) }).take(10)
        settings.recentSearches = recentSearches
    }

    private val searchQuery = MutableStateFlow("")

    /**
     * The best results across all your add-ons, in one row: how well the title matches, then a
     * boost for what's in your library, what you're watching or have watched, and its rating.
     */
    fun bestMatches(results: List<Pair<CatalogRef, List<MetaPreview>>>, query: String): List<MetaPreview> {
        val q = query.trim().lowercase()
        if (q.length < 2) return emptyList()
        val lib = library.value.map { it.metaId }.toHashSet()
        val watching = continueWatching.value.map { it.metaId }.toHashSet()
        val seen = watchedTitles.value
        val all = LinkedHashMap<String, MetaPreview>()
        results.forEach { (_, list) -> list.forEach { m -> all.putIfAbsent(m.id, m) } }
        fun score(m: MetaPreview): Double {
            val n = m.name.lowercase()
            var s = when {
                n == q -> 60.0
                n.startsWith(q) -> 35.0
                n.split(' ', ':', '-').any { it.startsWith(q) } -> 22.0
                n.contains(q) -> 12.0
                else -> 0.0
            }
            if (m.id in lib) s += 30
            if (m.id in watching) s += 25
            if (m.id in seen) s += 15
            s += (m.imdbRating?.toDoubleOrNull() ?: 0.0) * 1.5
            return s
        }
        return all.values.sortedByDescending(::score).take(15)
    }

    fun search(text: String) {
        searchQuery.value = text.trim()
    }

    @OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val searchResults: StateFlow<List<Pair<CatalogRef, List<MetaPreview>>>?> = searchQuery
        .debounce(250)
        .distinctUntilChanged()
        // Typing on drops the search before it straight away.
        .flatMapLatest { q ->
            if (q.length < 2) {
                kotlinx.coroutines.flow.flowOf(null)
            } else {
                repo.search(q, settings.searchCinemetaOnly).map { res ->
                    if (!isKids) res else res.map { (ref, list) -> ref to list.filter { com.zapp.tv.data.ProfileStore.kidsSafe(it.genres) } }.filter { it.second.isNotEmpty() }
                }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // ------------------------------------------------------------ progress and library

    suspend fun progress(videoId: String): WatchProgress? = repo.progress(videoId)

    fun progressFor(metaId: String): Flow<List<WatchProgress>> = repo.progressFor(metaId)

    fun saveProgress(info: MediaInfo, position: Long, duration: Long) {
        if (duration <= 0 || info.videoId.startsWith("catchup:") || settings.incognito || com.zapp.tv.data.VodLibrary.isAdult(info.metaId)) return
        viewModelScope.launch {
            repo.saveProgress(
                WatchProgress(
                    videoId = info.videoId,
                    metaId = info.metaId,
                    type = info.type,
                    name = info.title,
                    episodeLabel = info.episodeLabel,
                    poster = info.poster,
                    background = info.background,
                    position = position,
                    duration = duration,
                    watched = position >= duration * 0.9,
                    hidden = false,
                    updatedAt = System.currentTimeMillis(),
                    percent = position * 100.0 / duration,
                ),
            )
            nuvio.queueProgress(settings.profileId, info.metaId, info.type, info.videoId, position, duration, System.currentTimeMillis())
            flushNuvio(force = false)
            axon.queueProgress(settings.profileId, info.metaId, info.type, info.videoId, position, duration, System.currentTimeMillis())
            flushAxon(force = false)
        }
    }

    /**
     * After an episode is finished, its next episode goes to the front of Continue watching
     * ("Up next"). Marked with percent -1 until you start it.
     */
    fun markUpNext(info: MediaInfo, next: Video, finished: Video? = null) = viewModelScope.launch {
        if (settings.incognito || com.zapp.tv.data.VodLibrary.isAdult(info.metaId) || repo.progress(next.id) != null) return@launch
        // Not out yet: Up next shows it as coming (with its date) when it's close, not as ready.
        val out = episodeOut(next, listOfNotNull(finished, next), setOfNotNull(finished?.id), System.currentTimeMillis())
        if (out != true && releasedAt(next.released) != null) return@launch
        repo.saveProgress(
            WatchProgress(
                videoId = next.id,
                metaId = info.metaId,
                type = info.type,
                name = info.title,
                episodeLabel = episodeLabel(next),
                poster = info.poster,
                background = next.thumbnail ?: info.background,
                position = 0,
                duration = 0,
                watched = false,
                hidden = false,
                updatedAt = System.currentTimeMillis() + 1,
                percent = -1.0,
            ),
        )
    }

    // ------------------------------------------------------------ smarter Home rows

    /** "Because you watched …": titles from your catalogues sharing a genre with what you watched last. */
    /**
     * "Because you watched …": one of the last five things you really watched (a film you finished,
     * or a series you've watched two or more episodes of), a different one each day. With TMDB,
     * what people who watched it also watched, same kind (series give series), ranked by your
     * taste, without anything you've seen, rated down or are part-way through; without TMDB,
     * titles in your catalogues that share at least two of its genres.
     */
    suspend fun becauseYouWatched(@Suppress("UNUSED_PARAMETER") seed: MetaPreview? = null): Pair<String, List<MetaPreview>>? {
        val progress = runCatching { zapp.mediaDao.allProgress(settings.profileId) }.getOrDefault(emptyList())
        val seeds = progress.groupBy { it.metaId }.mapNotNull { (id, rows) ->
            val first = rows.first()
            val really = if (first.type == "movie") rows.any { it.watched || (it.duration > 0 && it.position >= it.duration * 0.8) }
            else rows.count { it.watched && it.videoId != it.metaId } >= 2
            if (!really) null else Triple(id, first, rows.maxOf { it.updatedAt })
        }.sortedByDescending { it.third }.take(5)
        if (seeds.isEmpty()) return null
        val day = java.time.LocalDate.now().toEpochDay().toInt()
        val skip = watchedTitles.value + ratings.all().filter { it.rating == com.zapp.tv.data.Rating.Dislike }.map { it.metaId } + progress.map { it.metaId }
        // Today's title first; if it gives too little, the next one.
        for (k in seeds.indices) {
            val (id, row, _) = seeds[(day + k).mod(seeds.size)]
            val type = row.type
            val name = (showArt[id]?.name ?: row.name).takeIf { it.isNotBlank() && !it.startsWith("tt") } ?: runCatching { repo.meta(type, id)?.preview?.name }.getOrNull() ?: continue
            val list = if (tmdb.enabled && id.startsWith("tt")) {
                val recs = runCatching { tmdb.details(id, type)?.recommendations }.getOrNull().orEmpty().filter { it.type == type }
                val m = runCatching { tasteModel() }.getOrNull()
                val ranked = recs.mapIndexed { i, item ->
                    val quick = com.zapp.tv.data.TitleFeatures(item.id.toString(), item.type, item.name, item.genreIds, year = item.year?.toIntOrNull() ?: 0, vote = item.rating ?: 0.0, votes = 300)
                    item to ((m?.let { com.zapp.tv.data.Taste.score(it, quick) } ?: 0.0) + 1.5 * (1.0 - i / 20.0))
                }.sortedByDescending { it.second }.map { it.first }
                kotlinx.coroutines.coroutineScope {
                    ranked.take(24).map { async { runCatching { tmdbToPreview(it) }.getOrNull() } }.awaitAll().filterNotNull()
                }.filter { it.id !in skip && it.id != id && (!isKids || kidsOk(it)) }.distinctBy { it.id }.take(20)
            } else {
                val genres = (runCatching { repo.meta(type, id) }.getOrNull()?.preview?.genres.orEmpty()).map { it.lowercase() }.toSet()
                if (genres.size < 2) continue
                val found = LinkedHashMap<String, MetaPreview>()
                for (ref in catalogs(type).take(8)) {
                    val page = runCatching { page(ref, 0) }.getOrNull() ?: continue
                    for (c in page) if (c.id != id && c.id !in skip && c.genres.count { it.lowercase() in genres } >= 2) found.putIfAbsent(c.id, c)
                    if (found.size >= 20) break
                }
                found.values.take(20).toList()
            }
            if (list.size >= 3) return name to list
        }
        return null
    }

    /** A card in the Up next row: the show, which episode, and its badge ("Up next", "New", "In 5 days"). */
    data class UpNextItem(val meta: MetaPreview, val episode: String, val badge: String, val upcoming: Boolean, val thumbnail: String? = null, val videoId: String? = null) {
        /** As a Continue watching card: the show, the episode and its badge in place of the time left. */
        fun asCard() = WatchProgress(
            videoId = "upnext:${meta.id}", metaId = meta.id, type = "series", name = meta.name,
            episodeLabel = episode, poster = meta.poster, background = thumbnail ?: meta.background,
            position = 0, duration = 0, watched = false, hidden = false, updatedAt = 0,
        )
    }

    /** Bumped when a show is removed from Up next (or brought back), so the row is worked out again. */
    var upNextVersion by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    /** Shows removed from Up next: id to (when, name). Each stays out until you watch another episode of it. */
    private fun upNextRemoved(): Map<String, Pair<Long, String>> {
        val o = runCatching { org.json.JSONObject(settings.acctStrFor(settings.profileId, "upNextHidden").ifBlank { "{}" }) }.getOrNull() ?: return emptyMap()
        return o.keys().asSequence().associateWith { k -> o.optJSONObject(k).let { (it?.optLong("t") ?: 0L) to (it?.optString("n").orEmpty()) } }
    }

    private fun saveUpNextRemoved(map: Map<String, Pair<Long, String>>) {
        val o = org.json.JSONObject()
        map.forEach { (k, v) -> o.put(k, org.json.JSONObject().put("t", v.first).put("n", v.second)) }
        settings.setAcctStrFor(settings.profileId, "upNextHidden", o.toString())
    }

    /** Hold OK on an Up next card, Remove from Up next: gone until you watch another episode of it. */
    fun hideFromUpNext(meta: MetaPreview) {
        saveUpNextRemoved(upNextRemoved() + (meta.id to (System.currentTimeMillis() to meta.name)))
        upNextVersion++
    }

    /** A title hidden from Continue watching or Up next, for the list in Settings, Home. */
    data class HiddenTitle(val metaId: String, val name: String, val where: String, val upNext: Boolean)

    suspend fun hiddenTitles(): List<HiddenTitle> {
        val pid = settings.profileId
        val progress = runCatching { zapp.mediaDao.allProgress(pid) }.getOrDefault(emptyList())
        val lastSeen = progress.groupBy { it.metaId }.mapValues { (_, rows) -> rows.maxOf { it.updatedAt } }
        suspend fun nameOf(id: String, fallback: String) = showArt[id]?.name?.takeIf { it.isNotBlank() } ?: fallback.takeIf { it.isNotBlank() && !it.startsWith("tt") } ?: runCatching { repo.meta("series", id)?.preview?.name }.getOrNull() ?: fallback
        val fromContinue = runCatching { zapp.mediaDao.hiddenProgress(pid) }.getOrDefault(emptyList()).distinctBy { it.metaId }.map { w ->
            HiddenTitle(w.metaId, nameOf(w.metaId, w.name), listOfNotNull("Continue watching", w.episodeLabel?.substringBefore(",")?.takeIf { it.isNotBlank() }).joinToString("  ·  "), false)
        }
        val fromUpNext = upNextRemoved().entries.filter { (id, v) -> v.first >= (lastSeen[id] ?: 0L) }.sortedByDescending { it.value.first }.map { (id, v) ->
            HiddenTitle(id, nameOf(id, v.second), "Up next", true)
        }
        return fromContinue + fromUpNext
    }

    /** Brings a hidden title back to its row. */
    fun restoreHidden(t: HiddenTitle) = viewModelScope.launch {
        if (t.upNext) {
            saveUpNextRemoved(upNextRemoved() - t.metaId)
            upNextVersion++
            return@launch
        }
        val pid = settings.profileId
        val rows = runCatching { zapp.mediaDao.progressOfMeta(pid, t.metaId) }.getOrDefault(emptyList())
        repo.unhideFromContinue(t.metaId)
        // With Nuvio or the Axon account syncing: send it on too, so a sync doesn't hide it again.
        val unhidden = rows.filter { !it.watched && (it.percent ?: 0.0) >= 0 && it.duration > 0 }.maxByOrNull { it.updatedAt }
        if (unhidden != null && nuvioReady()) {
            nuvio.queueProgress(pid, unhidden.metaId, unhidden.type, unhidden.videoId, unhidden.position, unhidden.duration, unhidden.updatedAt)
            flushNuvio(force = false)
        }
        if (unhidden != null && axon.ready(pid)) {
            axon.queueProgress(pid, unhidden.metaId, unhidden.type, unhidden.videoId, unhidden.position, unhidden.duration, unhidden.updatedAt)
            flushAxon(force = false)
        }
        upNextVersion++
    }

    /**
     * Up next: one card per show. First the next episodes after ones you finished, then episodes
     * out in the last 10 days that you haven't started, then episodes coming in the next 30 days
     * (or 6 months, or none: Settings, Home), with when. Anything you're part-way through is in
     * Continue watching instead; shows you removed stay out until you watch another episode.
     */
    suspend fun upNext(library: List<LibraryItem>, queued: List<WatchProgress>): List<UpNextItem> {
        val now = System.currentTimeMillis()
        val day = 86_400_000L
        val soonFor = settings.upNextSoonDays * day
        val out = ArrayList<UpNextItem>()
        val shows = HashSet<String>()
        // Series you've watched in the last 14 days (most recent first), and your library's series.
        val progress = runCatching { zapp.mediaDao.allProgress(settings.profileId) }.getOrDefault(emptyList())
        fun finished(w: WatchProgress) = w.watched || (w.duration > 0 && w.position >= w.duration * 0.9) || (w.percent ?: 0.0) >= 90.0
        // Part-way, as Continue watching counts it (over 30 seconds): a barely started episode
        // doesn't take the show off both rows.
        fun partway(w: WatchProgress) = !finished(w) && !w.hidden && (w.position > 30_000 || (w.percent ?: 0.0) > 1)
        val bySeries = progress.filter { it.type == "series" && it.videoId != it.metaId }.groupBy { it.metaId }
        val lastSeen = bySeries.mapValues { (_, rows) -> rows.maxOf { it.updatedAt } }
        // Removed by hand: out until you watch another episode (then the note is dropped).
        val removedAll = upNextRemoved()
        val removed = removedAll.filter { (id, v) -> v.first >= (lastSeen[id] ?: 0L) }.keys
        if (removed.size != removedAll.size) saveUpNextRemoved(removedAll.filterKeys { it in removed })
        fun outNow(v: Video?, eps: List<Video>, metaId: String): Boolean? =
            episodeOut(v, eps, bySeries[metaId].orEmpty().filter { finished(it) }.map { it.videoId }.toSet(), now)
        // Dates move, and the app can stay open for days: details no older than six hours.
        val fresh = 6 * 3_600_000L
        val recent = now - 14 * day
        val inLibrary = library.filter { it.type == "series" }.map { it.metaId }.toSet()
        val queuedShows = queued.filter { (it.percent ?: 0.0) < 0 }.distinctBy { it.metaId }.filter { it.metaId !in removed }
        queuedShows.forEach { shows.add(it.metaId) }
        val candidates = (lastSeen.entries.sortedByDescending { it.value }.map { it.key } + inLibrary)
            .distinct().filter { it !in shows && it !in removed && (it in inLibrary || (lastSeen[it] ?: 0L) >= recent) }.take(40)
        val ready = ArrayList<Pair<UpNextItem, Long>>()
        val soon = ArrayList<Pair<UpNextItem, Long>>()
        kotlinx.coroutines.coroutineScope {
            // Next episodes queued after one you finished: first, unless they aren't out yet.
            val fromQueue = queuedShows.map { p ->
                async {
                    val label = p.episodeLabel?.substringBefore(",").orEmpty()
                    val d = runCatching { repo.meta("series", p.metaId, fresh) }.getOrNull()
                    val v = d?.videos?.firstOrNull { it.id == p.videoId }
                    val isOut = if (d == null) true else outNow(v, d.videos, p.metaId)
                    val at = releasedAt(v?.released)
                    when {
                        isOut == true -> UpNextItem(p.asPreview(), label, "Up next", false, videoId = p.videoId) to 0L
                        at != null && at - now <= soonFor -> UpNextItem(p.asPreview(), label, airsIn(at, now), true, videoId = p.videoId) to at
                        else -> null
                    }
                }
            }
            candidates.map { id ->
                async {
                    val rows = bySeries[id].orEmpty()
                    val done = rows.filter { finished(it) }
                    if (done.isEmpty()) return@async null
                    val watched = done.map { it.videoId }.toSet()
                    // Part-way through an episode since the last one you finished: that's in Continue
                    // watching. Once you finish it, the show comes here with the one after.
                    val lastFinished = done.maxOf { it.updatedAt }
                    if (rows.any { partway(it) && it.updatedAt > lastFinished }) return@async null
                    val d = runCatching { repo.meta("series", id, fresh) }.getOrNull() ?: return@async null
                    val eps = inEpisodeOrder(d.videos.filter { (it.season ?: 0) > 0 })
                    // The episode after the furthest one you've finished, that you haven't watched.
                    val last = eps.indexOfLast { it.id in watched }
                    if (last < 0) return@async null
                    val next = eps.drop(last + 1).firstOrNull { it.id !in watched } ?: return@async null
                    val label = "S${next.season} E${next.episode}"
                    val at = releasedAt(next.released)
                    val seen = lastSeen[id] ?: 0L
                    val isOut = outNow(next, d.videos, id)
                    if (isOut == true) {
                        // Ready to watch: only shows you've watched in the last 14 days.
                        if (seen < recent) return@async null
                        val badge = if (at != null && now - at <= 10 * day) "New" else "Up next"
                        Triple(true, UpNextItem(d.preview, label, badge, false, next.thumbnail, next.id), seen)
                    } else if (at != null && at - now <= soonFor) {
                        // Caught up, and more is coming soon.
                        Triple(false, UpNextItem(d.preview, label, airsIn(at, now), true, next.thumbnail, next.id), at)
                    } else {
                        null
                    }
                }
            }.awaitAll().filterNotNull().forEach { (isReady, item, key) ->
                if (isReady) ready.add(item to key) else soon.add(item to key)
                // The show's logo and artwork for its card, like Continue watching's.
                if (!showArt.containsKey(item.meta.id)) showArt[item.meta.id] = ShowArt(item.meta.background, item.meta.logo, item.meta.name)
            }
            fromQueue.awaitAll().filterNotNull().forEach { (item, at) -> if (item.upcoming) soon.add(item to at) else out.add(item) }
        }
        out += ready.sortedByDescending { it.second }.map { it.first }
        out += soon.sortedBy { it.second }.map { it.first }
        return out.take(15)
    }

    private fun airsIn(at: Long, now: Long): String {
        val cal = java.util.Calendar.getInstance()
        fun day(t: Long): Long {
            cal.timeInMillis = t
            return cal.get(java.util.Calendar.YEAR) * 400L + cal.get(java.util.Calendar.DAY_OF_YEAR)
        }
        val days = (day(at) - day(now)).toInt().let { if (it < 0) it + 400 else it }
        return when {
            days == 0 -> "Today"
            days == 1 -> "Tomorrow"
            days < 14 -> "In $days days"
            else -> {
                // The year too when it isn't this year's.
                cal.timeInMillis = now
                val year = cal.get(java.util.Calendar.YEAR)
                cal.timeInMillis = at
                val pattern = if (cal.get(java.util.Calendar.YEAR) == year) "d MMM" else "d MMM yyyy"
                java.text.SimpleDateFormat(pattern, java.util.Locale.UK).format(java.util.Date(at))
            }
        }
    }

    private fun releasedAt(text: String?): Long? = releaseTime(text)

    /** Intro, recap and credits timings for a film or episode (null when IntroDB doesn't know it). */
    suspend fun segments(videoId: String, type: String): com.zapp.tv.data.Segments? = if (com.zapp.tv.data.VodLibrary.isOwn(videoId)) null else zapp.introDb.segments(videoId, type)

    /** The source last used for a title: its link or torrent, binge group, add-on and quality. */
    data class LastSource(val videoId: String, val key: String?, val binge: String?, val addon: String, val quality: Int)

    fun rememberSource(metaId: String, videoId: String, s: com.zapp.tv.addons.StreamItem) {
        if (settings.incognito || com.zapp.tv.data.VodLibrary.isAdult(metaId)) return
        val o = try { JSONObject(settings.lastSourcesJson.ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
        o.put(
            metaId,
            JSONObject().put("v", videoId).put("k", s.url ?: s.infoHash ?: "").put("b", s.bingeGroup ?: "")
                .put("a", s.addonName).put("q", s.qualityRank).put("t", System.currentTimeMillis()),
        )
        // Keep the 300 most recent.
        if (o.length() > 300) {
            val oldest = o.keys().asSequence().minByOrNull { o.optJSONObject(it)?.optLong("t") ?: 0L }
            oldest?.let { o.remove(it) }
        }
        settings.lastSourcesJson = o.toString()
    }

    fun lastSource(metaId: String): LastSource? = try {
        JSONObject(settings.lastSourcesJson.ifBlank { "{}" }).optJSONObject(metaId)?.let {
            LastSource(it.optString("v"), it.optString("k").ifBlank { null }, it.optString("b").ifBlank { null }, it.optString("a"), it.optInt("q"))
        }
    } catch (e: Exception) {
        null
    }

    // ---- collections (TMDB): franchises, studios, decades and themes

    /**
     * One collection as a card. [kind] is franchise, studio, decade or theme; [yours] how many of
     * its films you've saved or watched; [note] a short line under the name ("2 of 5 watched").
     */
    data class CollectionSummary(
        val id: Long,
        val name: String,
        val poster: String?,
        val backdrop: String?,
        val yours: Int = 0,
        val kind: String = "franchise",
        val shelf: String = "",
        val note: String? = null,
        /** Streaming services: a few of what's popular on it, for the card's poster wall. */
        val posters: List<String> = emptyList(),
        /** Streaming services: the service's own colour (ARGB). */
        val tint: Long = 0,
    )

    /** A row of collections in Library (and, if you add it, on Home). */
    data class CollectionShelf(val id: String, val title: String, val items: List<CollectionSummary>)

    /** A collection made from a TMDB search rather than a franchise. Ids are negative so they never meet TMDB's. */
    private data class Curated(
        val id: Long,
        val kind: String,
        val name: String,
        val blurb: String,
        val params: Map<String, String>,
        /** The same for series, where the collection has both (a text button switches). */
        val tvParams: Map<String, String>? = null,
        /** A TMDB keyword to add (looked up by name), e.g. "christmas". */
        val keyword: String? = null,
        /** Opens on series rather than films. */
        val seriesFirst: Boolean = false,
        /** In the order TMDB gives (most popular first) rather than by date. */
        val popularOrder: Boolean = false,
        /** A streaming service's TMDB provider id (for its logo). */
        val provider: Int = 0,
    )

    /** Each service's own colour, for the glow behind its logo. */
    private val SERVICE_COLOURS = mapOf(
        8 to 0xFFE50914, 9 to 0xFF00A8E1, 337 to 0xFF1A44D4, 1899 to 0xFF7A5CFF, 350 to 0xFFB8BCC4, 531 to 0xFF0064FF,
        39 to 0xFF1BD4A6, 38 to 0xFFFF4C98, 41 to 0xFFD8F55A, 103 to 0xFF7BD34B,
    )

    /** Streaming services available in the UK, each a collection of what's on it. */
    private val networks: List<Curated> = UK_SERVICES.map { (p, name) ->
        val base = mapOf("with_watch_providers" to p.toString(), "watch_region" to "GB", "with_watch_monetization_types" to "flatrate|free|ads", "sort_by" to "popularity.desc")
        Curated(
            -(200_000L + p), "network", name, "Popular on $name in the UK right now.",
            base + ("vote_count.gte" to "80"), base + ("vote_count.gte" to "40"),
            seriesFirst = true, popularOrder = true, provider = p,
        )
    }

    /** The collections for the time of year (none between seasons). Christmas runs from mid-November. */
    private fun seasonal(today: java.time.LocalDate = java.time.LocalDate.now()): List<Curated> {
        val m = today.monthValue
        val d = today.dayOfMonth
        fun before(y: Int) = mapOf("primary_release_date.lte" to "$y-12-31")
        fun from(y: Int) = mapOf("primary_release_date.gte" to "$y-01-01")
        val votes = mapOf("sort_by" to "vote_count.desc")
        fun c(id: Long, name: String, blurb: String, params: Map<String, String>, keyword: String? = null, tv: Map<String, String>? = null) =
            Curated(id, "seasonal", name, blurb, votes + params, tv?.let { mapOf("sort_by" to "popularity.desc") + it }, keyword)
        return when {
            (m == 11 && d >= 15) || m == 12 || (m == 1 && d <= 6) -> listOf(
                c(-301, "Christmas Classics", "The ones that make it Christmas.", before(1999), "christmas", emptyMap()),
                c(-302, "Christmas Favourites", "Newer festive favourites.", from(2000), "christmas", emptyMap()),
                c(-303, "Family Christmas", "For everyone on the sofa.", mapOf("with_genres" to "10751"), "christmas", mapOf("with_genres" to "10751")),
                c(-304, "Christmas Comedies", "Festive films to laugh at.", mapOf("with_genres" to "35"), "christmas", mapOf("with_genres" to "35")),
            )
            m == 10 -> listOf(
                c(-311, "Halloween Night", "Trick or treat.", emptyMap(), "halloween", emptyMap()),
                c(-312, "Horror Classics", "Before scares were digital.", before(1999) + ("with_genres" to "27")),
                c(-313, "Family Halloween", "Spooky, not scary.", mapOf("with_genres" to "10751"), "halloween"),
            )
            m == 2 && d <= 14 -> listOf(
                c(-321, "Romance Classics", "Love stories that last.", before(1999) + ("with_genres" to "10749")),
                c(-322, "Modern Romance", "Love stories since 2000.", from(2000) + ("with_genres" to "10749")),
                c(-323, "Romantic Comedies", "Love, with laughs.", mapOf("with_genres" to "10749,35")),
            )
            (m == 3 && d >= 20) || (m == 4 && d <= 25) -> listOf(
                c(-331, "Easter Holidays", "Films for the whole family.", mapOf("with_genres" to "10751")),
                c(-332, "Animated Adventures", "Big adventures, drawn and animated.", mapOf("with_genres" to "16,12")),
            )
            (m == 6 && d >= 15) || m == 7 || m == 8 -> listOf(
                c(-341, "Summer Blockbusters", "Big, loud and best on a big screen.", mapOf("with_genres" to "28,12", "vote_count.gte" to "3000")),
                c(-342, "Sunny Comedies", "Light, warm and funny.", mapOf("with_genres" to "35", "vote_average.gte" to "6.8", "vote_count.gte" to "1500")),
            )
            else -> emptyList()
        }
    }

    private fun curatedById(id: Long): Curated? = curated.firstOrNull { it.id == id } ?: networks.firstOrNull { it.id == id } ?: seasonal().firstOrNull { it.id == id }

    /** Whether a collection has a series version to switch to, and which it opens on. */
    fun collectionHasSeries(id: Long) = curatedById(id)?.tvParams != null
    fun collectionSeriesFirst(id: Long) = curatedById(id)?.seriesFirst == true

    /** In-season collections and streaming services, made live (not part of the weekly catalogue). */
    private var special by mutableStateOf<List<CollectionSummary>>(emptyList())
    private var specialJob: kotlinx.coroutines.Job? = null

    private fun loadSpecial() {
        if (specialJob?.isActive == true || (special.isNotEmpty())) return
        specialJob = viewModelScope.launch {
            // Each seasonal card gets a different film's picture (the best-known ones turn up in several).
            val found = seasonal().map { d -> async { d to collection(d.id) } }.awaitAll()
            val used = HashSet<String>()
            val season = found.mapNotNull { (d, c) ->
                c ?: return@mapNotNull null
                val pics = listOfNotNull(c.backdrop?.replace("/original/", "/w780/")) + c.parts.mapNotNull { it.item.backdrop?.replace("/w1280/", "/w780/") }
                val pick = pics.firstOrNull { it !in used } ?: pics.firstOrNull()
                pick?.let { used.add(it) }
                CollectionSummary(d.id, d.name, c.poster, pick, kind = "seasonal", shelf = "seasonal")
            }
            val logos = runCatching { tmdb.providerLogos() }.getOrDefault(emptyMap())
            val services = networks.map { d ->
                async {
                    val wall = runCatching { collection(d.id, series = true) }.getOrNull()?.parts?.mapNotNull { it.item.poster }?.take(4).orEmpty()
                    CollectionSummary(d.id, d.name, logos[d.provider], null, kind = "network", shelf = "networks", posters = wall, tint = SERVICE_COLOURS[d.provider] ?: 0xFF6E8BFF)
                }
            }.awaitAll()
            special = season + services
        }
    }

    /**
     * Pictures for a collection's card when it has none of its own (or they won't load): backdrops
     * of its films, best first, and up to four posters for a mosaic as the last resort.
     */
    suspend fun collectionArt(id: Long): Pair<List<String>, List<String>> {
        val c = collection(id) ?: return emptyList<String>() to emptyList()
        val backdrops = listOfNotNull(c.backdrop?.replace("/original/", "/w780/")) + c.parts.mapNotNull { it.item.backdrop?.replace("/w1280/", "/w780/") }
        return backdrops.distinct().take(6) to c.parts.mapNotNull { it.item.poster }.take(4)
    }

    private val curated: List<Curated> = run {
        fun studio(company: Int, name: String, blurb: String) =
            Curated(-(100_000L + company), "studio", name, blurb, mapOf("with_companies" to company.toString(), "sort_by" to "vote_count.desc"))
        fun span(from: Int?, to: Int?): Map<String, String> = buildMap {
            from?.let { put("primary_release_date.gte", "$it-01-01") }
            to?.let { put("primary_release_date.lte", "$it-12-31") }
        }
        fun decade(id: Long, name: String, from: Int, blurb: String) =
            Curated(id, "decade", name, blurb, span(from, from + 9) + mapOf("sort_by" to "vote_count.desc"))
        fun theme(id: Long, name: String, blurb: String, genres: String, from: Int? = null, to: Int? = null, extra: Map<String, String> = emptyMap()) =
            Curated(id, "theme", name, blurb, span(from, to) + mapOf("with_genres" to genres, "sort_by" to "vote_count.desc") + extra)
        listOf(
            studio(3, "Pixar", "Every Pixar film, from Toy Story on."),
            studio(10342, "Studio Ghibli", "Hand-drawn worlds from Miyazaki, Takahata and friends."),
            studio(41077, "A24", "The independent studio's best-loved films."),
            studio(420, "Marvel Studios", "The Marvel Cinematic Universe, film by film."),
            studio(1, "Lucasfilm", "Star Wars, Indiana Jones and more."),
            studio(521, "DreamWorks Animation", "Shrek, Kung Fu Panda, How to Train Your Dragon and more."),
            studio(3172, "Blumhouse", "Modern horror, made small and scary."),
            decade(-1, "'70s Classics", 1970, "The decade's best-known films."),
            decade(-2, "'80s Classics", 1980, "The decade's best-known films."),
            decade(-3, "'90s Classics", 1990, "The decade's best-known films."),
            decade(-4, "2000s Favourites", 2000, "The decade's best-known films."),
            decade(-5, "2010s Favourites", 2010, "The decade's best-known films."),
            theme(-11, "'80s Action", "Explosions, one-liners and synth.", "28", 1980, 1989),
            theme(-12, "'90s Action", "The blockbusters of the nineties.", "28", 1990, 1999),
            theme(-13, "Modern Horror", "The scariest films since 2010.", "27", from = 2010),
            theme(-14, "Animated Classics", "Animation from before 2000.", "16", to = 1999),
            theme(-15, "Mind-Bending Sci-Fi", "Science fiction that stays with you.", "878", extra = mapOf("vote_average.gte" to "7.4", "vote_count.gte" to "1500")),
            theme(-16, "Space Adventures", "Out among the stars.", "878,12"),
            theme(-17, "Crime Classics", "Gangsters, heists and detectives, before 2000.", "80", to = 1999),
            theme(-18, "Feel-Good Comedies", "Comedies people love.", "35", extra = mapOf("vote_average.gte" to "7.2", "vote_count.gte" to "1500")),
            theme(-19, "War Epics", "War on the big screen.", "10752"),
            theme(-20, "Westerns", "Out on the frontier.", "37"),
        )
    }

    /** Franchises you have at least one film of (saved or watched). */
    var collections by mutableStateOf<List<CollectionSummary>>(emptyList())
        private set
    /** Franchises you've started but not finished. */
    private var unfinished by mutableStateOf<List<CollectionSummary>>(emptyList())
    /** Every franchise, studio, decade and theme found on TMDB. */
    private var catalogue by mutableStateOf<List<CollectionSummary>>(emptyList())
    private var collectionsJob: kotlinx.coroutines.Job? = null
    private var catalogueJob: kotlinx.coroutines.Job? = null

    /** Changes when the Collections layout, pins or removals change (so the page redraws). */
    private var collectionLayoutTick by mutableStateOf(0)

    /** Shelves in your order: id, title, shown. New shelves join at the end, shown. */
    fun collectionShelfLayout(): List<Triple<String, String, Boolean>> {
        collectionLayoutTick
        val saved = try {
            val a = JSONArray(settings.collectionLayout.ifBlank { "[]" })
            (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map { it.optString("id") to it.optBoolean("on", true) }
        } catch (e: Exception) {
            emptyList()
        }
        val titles = COLLECTION_SHELVES.toMap()
        val out = saved.filter { it.first in titles }.map { Triple(it.first, titles[it.first]!!, it.second) }.toMutableList()
        // New shelves join where they belong by default (after the one before them), shown.
        COLLECTION_SHELVES.forEachIndexed { i, (id, t) ->
            if (out.none { it.first == id }) {
                val prev = COLLECTION_SHELVES.getOrNull(i - 1)?.first
                val at = out.indexOfFirst { it.first == prev }.let { if (it < 0) minOf(i, out.size) else it + 1 }
                out.add(at, Triple(id, t, true))
            }
        }
        return out
    }

    fun saveCollectionShelfLayout(list: List<Triple<String, String, Boolean>>) {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.first).put("on", it.third)) }
        settings.collectionLayout = a.toString()
        collectionLayoutTick++
    }

    fun moveCollectionShelf(id: String, by: Int) {
        val l = collectionShelfLayout().toMutableList()
        val i = l.indexOfFirst { it.first == id }
        val j = (i + by).coerceIn(0, l.size - 1)
        if (i < 0 || i == j) return
        val x = l.removeAt(i)
        l.add(j, x)
        saveCollectionShelfLayout(l)
    }

    fun setCollectionShelfShown(id: String, on: Boolean) =
        saveCollectionShelfLayout(collectionShelfLayout().map { if (it.first == id) it.copy(third = on) else it })

    private fun summariesFrom(json: String): List<CollectionSummary> = try {
        val a = JSONArray(json.ifBlank { "[]" })
        (0 until a.length()).mapNotNull { a.optJSONObject(it) }.map {
            CollectionSummary(it.getLong("id"), it.optString("name"), it.optString("poster").ifBlank { null }, it.optString("backdrop").ifBlank { null }, kind = it.optString("kind", "franchise"))
        }
    } catch (e: Exception) {
        emptyList()
    }

    private val pinned: List<CollectionSummary> get() { collectionLayoutTick; return summariesFrom(settings.pinnedCollections) }
    private val removedFromYours: Set<Long> get() {
        collectionLayoutTick
        return settings.removedCollections.split(',').mapNotNull { it.trim().toLongOrNull() }.toSet()
    }

    fun isPinned(id: Long) = pinned.any { it.id == id }
    fun isInYours(id: Long) = isPinned(id) || (collections.any { it.id == id } && id !in removedFromYours)

    /** Keep a collection at the front of Your collections (even before you've watched any of it). */
    fun pinCollection(c: CollectionSummary, pin: Boolean) {
        val list = pinned.filter { it.id != c.id }.toMutableList()
        if (pin) list.add(0, c)
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("poster", it.poster ?: "").put("backdrop", it.backdrop ?: "").put("kind", it.kind)) }
        settings.pinnedCollections = a.toString()
        if (pin) settings.removedCollections = (removedFromYours - c.id).joinToString(",")
        collectionLayoutTick++
    }

    fun removeFromYours(id: Long) {
        pinCollection(CollectionSummary(id, "", null, null), pin = false)
        settings.removedCollections = (removedFromYours + id).joinToString(",")
        collectionLayoutTick++
    }

    /** Puts a collection shelf on Home, switched on, near the top (just below Continue watching). */
    fun addShelfToHome(shelfId: String) {
        val rowId = if (shelfId == "yours") COLLECTIONS_ROW else "collections:$shelfId"
        val old = try { JSONArray(settings.homeRowsJson.ifBlank { "[]" }) } catch (e: Exception) { JSONArray() }
        var row: JSONObject? = null
        val rest = ArrayList<JSONObject>()
        for (i in 0 until old.length()) {
            val o = old.optJSONObject(i) ?: continue
            if (o.optString("id") == rowId) row = o else rest.add(o)
        }
        val r = (row ?: JSONObject().put("id", rowId).put("size", 1).put("landscape", true)).put("on", true)
        val at = rest.indexOfFirst { it.optString("id") == CONTINUE_ROW } + 1
        rest.add(at.coerceIn(0, rest.size), r)
        settings.homeRowsJson = JSONArray().apply { rest.forEach { put(it) } }.toString()
    }

    /** The shelves in your order, the hidden and empty ones left out. */
    val collectionShelves: List<CollectionShelf>
        get() {
            val yours = pinned + collections.filter { c -> c.id !in removedFromYours && pinned.none { it.id == c.id } }
            val built = HashMap<String, CollectionShelf>()
            built["yours"] = CollectionShelf("yours", "Your collections", yours)
            built["finish"] = CollectionShelf("finish", "Finish what you started", unfinished)
            COLLECTION_SHELVES.filter { it.first !in setOf("yours", "finish") }.forEach { (id, title) ->
                built[id] = CollectionShelf(id, title, (catalogue + special).filter { it.shelf == id })
            }
            val shelves = collectionShelfLayout().filter { it.third }.mapNotNull { built[it.first] }
            if (isKids) {
                // Kids: only family and animation franchises and the family studios and themes.
                val family = (catalogue + special).filter { it.shelf == "family" }.map { it.id }.toSet() + KIDS_COLLECTIONS
                return shelves.filter { it.id != "networks" }.map { s -> s.copy(items = s.items.filter { it.id in family }) }.filter { it.items.isNotEmpty() }
            }
            return shelves.filter { it.items.isNotEmpty() }
        }

    fun collectionShelf(id: String): CollectionShelf? = collectionShelves.firstOrNull { it.id == id }

    /** Works out your collections from the films in your library and the ones you've watched. */
    fun refreshCollections() {
        if (!tmdb.enabled) return
        loadCatalogue()
        loadSpecial()
        collectionsJob?.cancel()
        collectionsJob = viewModelScope.launch {
            delay(1_500)
            val watched = watchedTitles.value
            val films = (library.value.filter { it.type == "movie" }.map { it.metaId } + watched)
                .filter { it.startsWith("tt") }.distinct().take(160)
            val found = LinkedHashMap<Long, CollectionSummary>()
            val watchedTmdb = HashSet<Long>()
            val watchedIn = HashMap<Long, Int>()
            for (id in films) {
                val d = runCatching { tmdb.details(id, "movie") }.getOrNull() ?: continue
                if (id in watched) watchedTmdb.add(d.tmdbId)
                val c = d.collection ?: continue
                val prev = found[c.id]
                found[c.id] = CollectionSummary(c.id, c.name, c.poster, c.backdrop, (prev?.yours ?: 0) + 1)
                if (id in watched) watchedIn[c.id] = (watchedIn[c.id] ?: 0) + 1
            }
            collections = found.values.sortedByDescending { it.yours }
            // Started but not finished: some watched, more already out.
            val today = java.time.LocalDate.now().toString()
            unfinished = found.values.filter { (watchedIn[it.id] ?: 0) > 0 }.mapNotNull { s ->
                val c = collection(s.id) ?: return@mapNotNull null
                val out = c.parts.filter { (it.released ?: "9999") <= today }
                val seen = out.count { it.item.id in watchedTmdb }
                if (seen in 1 until out.size) s.copy(note = "$seen of ${out.size} watched") else null
            }
        }
    }

    /** The catalogue, from the copy on the box; looked for again on TMDB once a week. */
    private fun loadCatalogue() {
        if (catalogue.isEmpty()) catalogue = parseCatalogue(settings.collectionCatalogue)
        val stale = System.currentTimeMillis() - settings.collectionCatalogueAt > 7 * 24 * 3_600_000L
        if ((catalogue.isEmpty() || stale) && catalogueJob?.isActive != true) {
            catalogueJob = viewModelScope.launch { buildCatalogue() }
        }
    }

    private fun parseCatalogue(json: String): List<CollectionSummary> = try {
        val a = JSONArray(json.ifBlank { "[]" })
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            CollectionSummary(
                o.getLong("id"), o.getString("name"), o.optString("poster").ifBlank { null }, o.optString("backdrop").ifBlank { null },
                kind = o.optString("kind", "franchise"), shelf = o.optString("shelf"),
            )
        }
    } catch (e: Exception) {
        emptyList()
    }

    /** Which shelf a franchise goes on, from the genres of its best-known film. */
    private fun shelfFor(genres: List<Int>, superhero: Boolean): String = when {
        superhero -> "superheroes"
        16 in genres || 10751 in genres -> "family"
        27 in genres -> "horror"
        878 in genres -> "scifi"
        14 in genres -> "fantasy"
        28 in genres || 12 in genres -> "action"
        80 in genres || 53 in genres || 9648 in genres -> "crime"
        35 in genres -> "comedy"
        else -> "more"
    }

    private suspend fun buildCatalogue() = withContext(Dispatchers.IO) {
        // The most-watched films on TMDB (and today's popular ones), and the franchises they belong to.
        val heroes = tmdb.discoverFilms(mapOf("with_keywords" to "9715", "sort_by" to "vote_count.desc"), 3)
        val heroIds = heroes.map { it.first }.toSet()
        val films = (tmdb.discoverFilms(mapOf("sort_by" to "vote_count.desc"), 25) +
            tmdb.discoverFilms(mapOf("sort_by" to "popularity.desc", "vote_count.gte" to "400"), 5) + heroes).distinctBy { it.first }
        if (films.isEmpty()) return@withContext
        val gate = kotlinx.coroutines.sync.Semaphore(6)
        val refs = films.map { f -> async { gate.withPermit { f to runCatching { tmdb.filmCollection(f.first) }.getOrNull() } } }.awaitAll()
        val franchises = LinkedHashMap<Long, CollectionSummary>()
        for ((f, ref) in refs) {
            ref ?: continue
            val prev = franchises[ref.id]
            if (prev == null) {
                franchises[ref.id] = CollectionSummary(ref.id, ref.name, ref.poster, ref.backdrop, shelf = shelfFor(f.second, f.first in heroIds))
            } else if (f.first in heroIds && prev.shelf != "superheroes") {
                franchises[ref.id] = prev.copy(shelf = "superheroes")
            }
        }
        // Studios, decades and themes: their best-known film's artwork.
        val made = curated.map { d ->
            async {
                gate.withPermit {
                    tmdb.discoverCollection(d.id, d.name, d.blurb, d.params)?.let { c ->
                        CollectionSummary(d.id, d.name, c.poster, c.backdrop?.replace("/original/", "/w780/"), kind = d.kind, shelf = d.kind + "s")
                    }
                }
            }
        }.awaitAll().filterNotNull()
        val all = franchises.values.toList() + made
        if (franchises.size < 10) return@withContext // TMDB was having a bad moment; try again next time
        val arr = JSONArray()
        all.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("poster", it.poster ?: "").put("backdrop", it.backdrop ?: "").put("kind", it.kind).put("shelf", it.shelf)) }
        settings.collectionCatalogue = arr.toString()
        settings.collectionCatalogueAt = System.currentTimeMillis()
        withContext(Dispatchers.Main) { catalogue = all }
    }

    suspend fun collection(id: Long, series: Boolean = false): com.zapp.tv.data.TmdbCollection? = runCatching {
        if (id < 0) {
            curatedById(id)?.let { d ->
                val kw = d.keyword?.let { tmdb.keywordId(it) }
                if (d.keyword != null && kw == null) return@let null
                fun withKw(p: Map<String, String>) = if (kw != null) p + ("with_keywords" to kw.toString()) else p
                val tv = d.tvParams
                if (series && tv != null) tmdb.discoverCollection(d.id - 10_000_000L, d.name, d.blurb, withKw(tv), tv = true, byDate = !d.popularOrder)
                else tmdb.discoverCollection(d.id, d.name, d.blurb, withKw(d.params), byDate = !d.popularOrder && d.kind != "seasonal")
            }
        } else {
            tmdb.collection(id)
        }
    }.getOrNull()

    /** "COLLECTION", "STUDIO", "DECADE" or "THEME", for the showcase and cards. */
    fun collectionLabel(id: Long): String = when (curatedById(id)?.kind) {
        "network" -> "STREAMING"
        "seasonal" -> "IN SEASON"
        "studio" -> "STUDIO"
        "decade" -> "DECADE"
        "theme" -> "THEME"
        else -> "COLLECTION"
    }

    /** IMDb ids for a collection's films (to open them, and to tick the watched ones). */
    suspend fun collectionImdbIds(c: com.zapp.tv.data.TmdbCollection): Map<Long, String> = kotlinx.coroutines.coroutineScope {
        c.parts.map { p -> async { p.item.id to runCatching { tmdb.imdbId(p.item) }.getOrNull() } }
            .awaitAll().mapNotNull { (k, v) -> v?.let { k to it } }.toMap()
    }

    /** While a collection's card is focused: find its theme tune now, so it plays the moment it opens. */
    fun prefetchTheme(id: Long, name: String = "") {
        if (!settings.themeMusic || id <= 0) return
        viewModelScope.launch {
            if (name.isNotBlank() && themeCandidates(id, name).isNotEmpty()) return@launch
            val yt = collectionTheme(id) ?: return@launch
            zapp.youtube.prefetch(yt, 0, audioOnly = true)
        }
    }

    // ---- theme tunes: 30-second previews from Apple Music or Deezer, or the one you chose

    suspend fun themeCandidates(id: Long, name: String): List<com.zapp.tv.data.ThemeTrack> =
        if (id > 0) runCatching { zapp.themePreviews.search(id, name) }.getOrDefault(emptyList()) else emptyList()

    /** The tune you picked for a collection, if you picked one. */
    fun chosenTheme(id: Long): com.zapp.tv.data.ThemeTrack? = try {
        JSONObject(settings.themeChoices.ifBlank { "{}" }).optJSONObject(id.toString())?.let {
            com.zapp.tv.data.ThemeTrack(it.optString("t"), it.optString("a"), it.optString("u"), it.optString("s"))
        }
    } catch (e: Exception) {
        null
    }

    /** Remember [track] for this collection (null: back to automatic). */
    fun chooseTheme(id: Long, track: com.zapp.tv.data.ThemeTrack?) {
        val o = try { JSONObject(settings.themeChoices.ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
        if (track == null) o.remove(id.toString())
        else o.put(id.toString(), JSONObject().put("t", track.title).put("a", track.artist).put("u", track.url).put("s", track.source))
        settings.themeChoices = o.toString()
    }

    /** Only franchises have theme tunes. */
    suspend fun collectionTheme(id: Long): String? = if (settings.themeMusic && id > 0) runCatching { zapp.themes.collectionTheme(id) }.getOrNull() else null

    /** Episode ratings and pictures for one season (TMDB), by episode number. */
    suspend fun seasonInfo(seriesId: String, season: Int): com.zapp.tv.data.Tmdb.SeasonInfo {
        val none = com.zapp.tv.data.Tmdb.SeasonInfo()
        if (!tmdb.enabled || !seriesId.startsWith("tt")) return none
        val id = runCatching { tmdb.details(seriesId, "series")?.tmdbId }.getOrNull() ?: return none
        return runCatching { tmdb.season(id, season) }.getOrDefault(none)
    }

    /** Something to watch next, with why it's suggested. */
    data class Suggestion(val meta: MetaPreview, val reason: String, val trailer: String?, val runtime: String? = null, /** TMDB's best picture for it. */ val backdrop: String? = null)

    /**
     * After a film (or the latest episode of a series): the next film in its collection if you
     * haven't seen it, then titles people also watched, skipping anything you've watched.
     */
    suspend fun suggestionsAfter(finished: MetaPreview): List<Suggestion> {
        if (!tmdb.enabled || !finished.id.startsWith("tt")) return emptyList()
        val d = runCatching { tmdb.details(finished.id, finished.type) }.getOrNull() ?: return emptyList()
        val seen = watchedTitles.value + finished.id + ratings.all().filter { it.rating == com.zapp.tv.data.Rating.Dislike }.map { it.metaId }
        val out = ArrayList<Triple<String, String, String>>() // imdb id, reason, type
        d.collection?.let { ref ->
            val c = collection(ref.id)
            if (c != null) {
                val ids = collectionImdbIds(c)
                val idx = c.parts.indexOfFirst { ids[it.item.id] == finished.id }
                c.parts.drop(idx + 1).firstOrNull { p -> ids[p.item.id]?.let { it !in seen } == true }?.let { p ->
                    out.add(Triple(ids[p.item.id]!!, "Next in the ${c.name} collection", "movie"))
                }
            }
        }
        for (r in d.recommendations.take(10)) {
            if (out.size >= 5) break
            val id = runCatching { tmdb.imdbId(r) }.getOrNull() ?: continue
            if (id in seen || out.any { it.first == id }) continue
            out.add(Triple(id, "Because you watched ${finished.name}", r.type))
        }
        return kotlinx.coroutines.coroutineScope {
            out.map { (id, reason, type) ->
                async {
                    runCatching { meta(type, id) }.getOrNull()?.let { m ->
                        Suggestion(m.preview, reason, m.trailerYoutube, m.runtime, runCatching { tmdb.details(id, type) }.getOrNull()?.backdrop)
                    }
                }
            }.awaitAll().filterNotNull()
        }
    }

    // ---- your ratings (Dislike / Like / Love) and the taste they add up to

    /** Seek-bar pictures from Seekr. */
    val seekr get() = zapp.seekr

    val ratings get() = zapp.ratings
    fun ratingOf(id: String): com.zapp.tv.data.Rating? = ratings.get(id)

    /** Bumped when your taste changes, so rows built from it are worked out again. */
    var tasteVersion by mutableStateOf(0)
        private set
    private var tasteJob: kotlinx.coroutines.Job? = null

    fun rate(meta: MetaPreview, r: com.zapp.tv.data.Rating?) {
        ratings.set(meta.id, meta.type, meta.name, meta.poster, r)
        if (simkl.client.signedIn) viewModelScope.launch { simkl.rate(meta.id, meta.type, r?.simkl) }
        recomputeTaste()
    }

    // ---- Picks: Axon's own film and series curator, worked out on this box

    /** A title's make-up for taste (from TMDB, kept for the session). */
    private val featureCache = java.util.concurrent.ConcurrentHashMap<String, com.zapp.tv.data.TitleFeatures>()

    suspend fun titleFeatures(id: String, type: String): com.zapp.tv.data.TitleFeatures? {
        if (!id.startsWith("tt")) return null
        featureCache[id]?.let { return it }
        val d = runCatching { tmdb.details(id, type) }.getOrNull() ?: return null
        val f = com.zapp.tv.data.TitleFeatures(
            id, type, d.name, d.genres.map { it.first }, d.cast.take(4).map { it.name }, d.directors, d.createdBy,
            d.keywords, d.year, d.language, d.runtime, d.voteAverage, d.voteCount, d.certification,
        )
        featureCache[id] = f
        return f
    }

    private val tasteModels = java.util.concurrent.ConcurrentHashMap<Long, Pair<Int, com.zapp.tv.data.Taste.Model>>()
    /** Your taste's weights (genre ones are "g:<TMDB film genre id>"), for the older rows that use them. */
    private val taste: Map<String, Double> get() = tasteModels[settings.profileId]?.second?.weights.orEmpty()
    private val tasteMutex = kotlinx.coroutines.sync.Mutex()

    /** A profile's ratings (yours, or another profile's for "Who's watching"). */
    private fun ratingsOf(profileId: Long): List<com.zapp.tv.data.RatedTitle> =
        if (profileId == settings.profileId) ratings.all() else com.zapp.tv.data.Ratings.parse(settings.acctStrFor(profileId, "ratings"))

    /** A profile's taste, from what they rate and watch (worked out again when either changes). */
    suspend fun tasteModel(profileId: Long = settings.profileId): com.zapp.tv.data.Taste.Model = tasteMutex.withLock {
        tasteModels[profileId]?.takeIf { it.first == tasteVersion }?.let { return@withLock it.second }
        val progress = runCatching { zapp.mediaDao.allProgress(profileId) }.getOrDefault(emptyList())
        val signals = com.zapp.tv.data.Taste.signals(ratingsOf(profileId), progress).filter { it.id.startsWith("tt") }.take(120)
        val features = kotlinx.coroutines.coroutineScope {
            signals.map { s -> async { titleFeatures(s.id, s.type) } }.awaitAll().filterNotNull().associateBy { it.id }
        }
        val m = com.zapp.tv.data.Taste.build(signals, features)
        tasteModels[profileId] = tasteVersion to m
        m
    }

    /** Taste changed (a rating, or something finished): rows built from it are worked out again. */
    fun recomputeTaste() {
        tasteJob?.cancel()
        tasteJob = viewModelScope.launch {
            delay(400)
            picksCache.clear()
            tasteVersion++
        }
    }

    /** How well a title fits your taste, as a percentage (null until there's enough to go on). */
    suspend fun matchPercent(id: String, type: String): Int? {
        if (!tmdb.enabled) return null
        val m = tasteModel()
        if (m.signals.count { it.weight > 0 } < 3) return null
        val f = titleFeatures(id, type) ?: return null
        return com.zapp.tv.data.Taste.percent(m, f)
    }

    /** One suggestion: the card, why it's suggested, and how strongly. */
    data class Pick(val meta: MetaPreview, val reason: String, val score: Double)

    /** What the Picks page is asking for. [length]: 0 any, 1 under 90 minutes, 2 up to 2 hours, 3 series. [era]: 0 any, 1 new, 2 2000 on, 3 classics. */
    data class PicksQuery(val mood: String = "any", val length: Int = 0, val era: Int = 0, val who: Set<Long> = emptySet(), val cluster: List<Int>? = null, val ask: String? = null)

    private val picksCache = java.util.concurrent.ConcurrentHashMap<PicksQuery, List<Pick>>()

    /** Your separate tastes, for their own Home rows ("More sci-fi thrillers for you"). */
    suspend fun tasteClusters(): List<com.zapp.tv.data.Taste.Cluster> {
        if (!tmdb.enabled) return emptyList()
        val m = tasteModel()
        return com.zapp.tv.data.Taste.clusters(m, featureCache)
    }

    /** "You love sci-fi and thrillers, especially Denis Villeneuve." */
    suspend fun tasteSummary(): String? = if (tmdb.enabled) com.zapp.tv.data.Taste.summary(tasteModel()) else null

    /**
     * Picks for the query: titles found through what you loved and watched, your tastes and the
     * mood, scored against your taste (everyone's, when several people are watching), each with a
     * plain reason. Nothing is made up: every title comes from TMDB.
     */
    suspend fun picks(q: PicksQuery = PicksQuery(), limit: Int = 30): List<Pick> {
        if (!tmdb.enabled) return emptyList()
        picksCache[q]?.let { return it }
        if (q.ask != null) return askPicks(q.ask).also { if (it.isNotEmpty()) picksCache[q] = it }
        val me = settings.profileId
        val who = (q.who + me).toList()
        val models = who.associateWith { tasteModel(it) }
        val mine = models[me]!!
        val mood = com.zapp.tv.data.Taste.moods.firstOrNull { it.id == q.mood } ?: com.zapp.tv.data.Taste.moods.first()
        val profilesNow = profiles.value
        val kidsWatching = isKids || who.any { id -> profilesNow.firstOrNull { it.id == id }?.kids == true }
        val seen = watchedTitles.value + ratings.all().map { it.metaId } + mine.signals.map { it.id }
        val tvOnly = q.length == 3
        val filmsOnly = q.length == 1 || q.length == 2
        val thisYear = java.time.LocalDate.now().year

        // Where titles come from: what you loved and watched (TMDB's "people also watched"), the
        // taste or mood asked for, and the best-liked titles of the mood.
        data class Cand(val item: com.zapp.tv.data.TmdbItem, var seed: com.zapp.tv.data.TasteSignal?, var boost: Double)
        val cands = LinkedHashMap<Long, Cand>()
        fun add(item: com.zapp.tv.data.TmdbItem, seed: com.zapp.tv.data.TasteSignal?, boost: Double) {
            val c = cands[item.id]
            if (c == null) cands[item.id] = Cand(item, seed, boost) else {
                c.boost += boost
                if (seed != null && (c.seed == null || seed.weight > c.seed!!.weight)) c.seed = seed
            }
        }
        kotlinx.coroutines.coroutineScope {
            val seeds = mine.signals.filter { it.weight > 0.9 }.sortedByDescending { it.weight }.take(12)
            val fromSeeds = seeds.map { s -> async { s to runCatching { tmdb.details(s.id, s.type)?.recommendations }.getOrNull().orEmpty() } }
            val dateKey = { tv: Boolean -> if (tv) "first_air_date" else "primary_release_date" }
            fun params(tv: Boolean): MutableMap<String, String> = HashMap<String, String>().also { p ->
                val genres = q.cluster ?: mood.anyOf.toList()
                if (genres.isNotEmpty()) p["with_genres"] = genres.joinToString(if (q.cluster != null) "," else "|")
                if (mood.noneOf.isNotEmpty()) p["without_genres"] = mood.noneOf.joinToString("|")
                p["vote_count.gte"] = if (tv) "150" else "400"
                p["vote_average.gte"] = "6.6"
                p["sort_by"] = "popularity.desc"
                when (q.era) {
                    1 -> p["${dateKey(tv)}.gte"] = "${thisYear - 3}-01-01"
                    2 -> p["${dateKey(tv)}.gte"] = "2000-01-01"
                    3 -> p["${dateKey(tv)}.lte"] = "1999-12-31"
                }
                if (!tv) when (q.length) {
                    1 -> p["with_runtime.lte"] = "89"
                    2 -> p["with_runtime.lte"] = "120"
                }
                if (kidsWatching) kidsParams(tv, p)
            }
            val discovered = buildList {
                if (!tvOnly) add(async { (1..2).flatMap { pg -> runCatching { discoverTitles("discover/movie", params(false), "movie", pg) }.getOrDefault(emptyList()) } })
                if (!filmsOnly) add(async { runCatching { discoverTitles("discover/tv", params(true), "tv") }.getOrDefault(emptyList()) })
            }
            fromSeeds.awaitAll().forEach { (s, recs) -> recs.forEachIndexed { i, it -> add(it, s, s.weight * 0.35 * (1.0 - i / 25.0)) } }
            discovered.awaitAll().flatten().forEachIndexed { i, it -> add(it, null, 0.4 * (1.0 - i / 80.0)) }
        }

        // A quick sort on what's known without asking TMDB again (genres, rating), then a proper
        // look at the best few dozen.
        val day = java.time.LocalDate.now().toEpochDay()
        val shortlist = cands.values.asSequence()
            .filter { c -> !tvOnly || c.item.type == "series" }
            .filter { c -> !filmsOnly || c.item.type == "movie" }
            .filter { c -> com.zapp.tv.data.Taste.fitsMood(mood, c.item.genreIds) && (q.cluster == null || q.cluster.all { g -> g in c.item.genreIds.flatMap { com.zapp.tv.data.Taste.foldGenre(it) } }) }
            .filter { c ->
                val y = c.item.year?.toIntOrNull() ?: 0
                when (q.era) { 1 -> y >= thisYear - 3; 2 -> y >= 2000; 3 -> y in 1..1999; else -> true }
            }
            .filter { c -> !kidsWatching || kidsOk(c.item) }
            .map { c ->
                val quick = com.zapp.tv.data.TitleFeatures(c.item.id.toString(), c.item.type, c.item.name, c.item.genreIds, year = c.item.year?.toIntOrNull() ?: 0, vote = c.item.rating ?: 0.0, votes = 300)
                c to (com.zapp.tv.data.Taste.score(mine, quick) + c.boost)
            }
            .sortedByDescending { it.second }
            .take(limit * 2)
            .toList()
        val scored = kotlinx.coroutines.coroutineScope {
            shortlist.map { (c, quick) ->
                async {
                    val meta = runCatching { tmdbToPreview(c.item) }.getOrNull() ?: return@async null
                    if (meta.id in seen) return@async null
                    val f = titleFeatures(meta.id, meta.type)
                    if (f != null && filmsOnly && f.runtime > 0 && f.runtime > (if (q.length == 1) 89 else 120)) return@async null
                    val fits = if (f == null) listOf(quick) else models.values.map { com.zapp.tv.data.Taste.score(it, f) }
                    // Several people watching: it has to suit everyone, not just on average.
                    val together = if (fits.size > 1) fits.min() + 0.25 * fits.average() else fits.first()
                    // A little daily variety among near-equals, so Home has new picks each day.
                    val jitter = ((meta.id.hashCode() xor day.toInt()) and 0xff) / 255.0 * 0.3
                    val reason = when {
                        f == null -> c.seed?.let { "Because you watched ${it.name}" } ?: "New to you"
                        fits.size > 1 && fits.all { it > 0.3 } -> "Suits everyone watching · " + com.zapp.tv.data.Taste.reason(mine, f, c.seed)
                        else -> com.zapp.tv.data.Taste.reason(mine, f, c.seed)
                    }
                    Pick(meta, reason, together + c.boost * 0.6 + jitter)
                }
            }.awaitAll().filterNotNull()
        }
        // Not ten from the same place: at most three picks share a reason.
        val byReason = HashMap<String, Int>()
        val out = scored.sortedByDescending { it.score }.filter { p ->
            val n = byReason[p.reason] ?: 0
            byReason[p.reason] = n + 1
            n < 3
        }.distinctBy { it.meta.id }.take(limit)
        if (out.isNotEmpty()) picksCache[q] = out
        return out
    }

    val askAi get() = zapp.askAi

    /** Exactly what Ask sends for this question (shown before it goes). */
    suspend fun askPrompt(question: String): Pair<String, String> {
        val m = tasteModel()
        val seen = m.signals.filter { it.weight > 0 }.map { it.name }.distinct()
        return askAi.prompt(question, com.zapp.tv.data.Taste.summary(m), seen, isKids)
    }

    /**
     * Ask: the AI service names titles; each is looked up on TMDB and kept only if it's real (and
     * suitable, on a kids profile), so every card is a title that exists. Errors come back as an
     * exception with a message to show.
     */
    suspend fun askPicks(question: String): List<Pick> {
        val (system, user) = askPrompt(question)
        val answers = askAi.ask(system, user)
        val seen = watchedTitles.value + ratings.all().map { it.metaId }
        return kotlinx.coroutines.coroutineScope {
            answers.mapIndexed { i, a ->
                async {
                    val item = runCatching { tmdb.findTitle(a.title, a.year, a.series) ?: tmdb.findTitle(a.title, a.year, !a.series) }.getOrNull() ?: return@async null
                    if (isKids && !kidsOk(item)) return@async null
                    val meta = runCatching { tmdbToPreview(item) }.getOrNull() ?: return@async null
                    if (meta.id in seen) return@async null
                    Pick(meta, a.why.ifBlank { "Fits what you asked" }, 100.0 - i)
                }
            }.awaitAll().filterNotNull().distinctBy { it.meta.id }
        }
    }

    /** Home's "For you": today's picks. */
    suspend fun forYouPicks(): List<Pick> = picks(PicksQuery(), 20)

    private suspend fun previewsOf(items: List<com.zapp.tv.data.TmdbItem>, limit: Int): List<MetaPreview> {
        val seen = watchedTitles.value
        return kotlinx.coroutines.coroutineScope {
            items.take(limit * 2).map { async { tmdbToPreview(it) } }.awaitAll().filterNotNull()
                .filter { it.id !in seen && ratingOf(it.id) == null }
                .distinctBy { it.id }
                .take(limit)
        }
    }

    /** "For you": today's picks (the reasons are in [forYouPicks]). */
    suspend fun forYou(): List<MetaPreview> = forYouPicks().map { it.meta }

    /** "Because you loved …": the most recent love and what's like it. */
    suspend fun becauseYouLoved(): Pair<String, List<MetaPreview>>? {
        // Your latest love first; if it hasn't enough you haven't seen, the one before, and so on.
        for (loved in ratings.all().filter { it.rating == com.zapp.tv.data.Rating.Love }.take(5)) {
            val recs = runCatching { tmdb.details(loved.metaId, loved.type)?.recommendations }.getOrNull().orEmpty()
            val list = previewsOf(recs, 15)
            if (list.size >= 3) return loved.name to list
        }
        return null
    }

    /** A time of year with its own Home row: [key] picks its decorations. */
    data class Season(val key: String, val title: String, val params: Map<String, String>, val keyword: String? = null, val tv: Boolean = false)

    /** Christmas runs from mid-November into early January; Halloween all October; and so on. */
    fun currentSeason(today: java.time.LocalDate = java.time.LocalDate.now()): Season? {
        val m = today.monthValue
        val d = today.dayOfMonth
        return when {
            // Well-known Christmas films only (no horror), not obscure ones or series.
            (m == 11 && d >= 15) || m == 12 || (m == 1 && d <= 6) -> Season("christmas", "Christmas picks", mapOf("without_genres" to "27"), "christmas")
            m == 10 -> Season("halloween", "Halloween picks", emptyMap(), "halloween")
            m == 2 && d <= 14 -> Season("valentine", "Love stories", mapOf("with_genres" to "10749"))
            (m == 3 && d >= 20) || (m == 4 && d <= 25) -> Season("easter", "Easter holiday picks", mapOf("with_genres" to "10751"))
            (m == 6 && d >= 15) || m == 7 || m == 8 -> Season("summer", "Summer blockbusters", mapOf("with_genres" to "28|12", "vote_count.gte" to "2000"))
            else -> null
        }
    }

    private var seasonCache: Triple<Long, Long, List<MetaPreview>>? = null

    /**
     * The season's row: a fresh set every day from a large pool (classics and newer ones), a few of
     * the first places going to ones in genres you like, nothing you've watched, and none of
     * yesterday's first picks first again.
     */
    suspend fun seasonalPicks(): List<MetaPreview> {
        val season = currentSeason() ?: return emptyList()
        if (!tmdb.enabled) return emptyList()
        val day = System.currentTimeMillis() / 86_400_000L
        if (isKids) return kidsSeasonal(season, day)
        // Kept per profile: each one's list leaves out what they've already watched.
        seasonCache?.takeIf { it.first == day && it.second == settings.profileId }?.let { return it.third }
        val kw = season.keyword?.let { tmdb.keywordId(it) }
        if (season.keyword != null && kw == null) return emptyList()
        val p = season.params + (kw?.let { mapOf("with_keywords" to it.toString()) } ?: emptyMap())
        // Only titles plenty of people know: the most-voted, plus what's popular now among those.
        val known = if ("vote_count.gte" in p) p else p + ("vote_count.gte" to "1000")
        val pool = runCatching {
            tmdb.discoverItems(known + ("sort_by" to "vote_count.desc"), 4) +
                tmdb.discoverItems(known + ("sort_by" to "popularity.desc"), 1) +
                (if (season.tv) tmdb.discoverItems(mapOf("sort_by" to "popularity.desc") + (kw?.let { mapOf("with_keywords" to it.toString()) } ?: emptyMap()), 1, tv = true) else emptyList())
        }.getOrDefault(emptyList()).distinctBy { it.first.type + it.first.id }
        val liked = taste.filterKeys { it.startsWith("g:") }.filterValues { it > 0 }.keys.mapNotNull { it.removePrefix("g:").toIntOrNull() }.toSet()
        val rnd = java.util.Random(day * 7919L + season.key.hashCode())
        val mine = pool.filter { (_, g) -> g.any { it in liked } }.shuffled(rnd).take(4).map { it.first }
        val rest = pool.map { it.first }.filter { it !in mine }.shuffled(rnd)
        val list = previewsOf(mine + rest, 18)
        // Kept for the day only when it came out whole (a bad moment on TMDB is tried again).
        if (list.size >= 8) seasonCache = Triple(day, settings.profileId, list)
        return list
    }

    private var kidsSeasonCache: Triple<Long, String, List<MetaPreview>>? = null

    /** Kids profiles: the season's films, up to the profile's age limit. */
    private suspend fun kidsSeasonal(season: Season, day: Long): List<MetaPreview> {
        kidsSeasonCache?.takeIf { it.first == day && it.second == kidsCert }?.let { return it.third }
        val kw = season.keyword?.let { tmdb.keywordId(it) }
        if (season.keyword != null && kw == null) return emptyList()
        val p = HashMap(season.params + (kw?.let { mapOf("with_keywords" to it.toString()) } ?: emptyMap()) + mapOf("vote_count.gte" to "300", "sort_by" to "vote_count.desc"))
        kidsParams(false, p)
        val items = runCatching { discoverTitles("discover/movie", p, "movie") + discoverTitles("discover/movie", p, "movie", 2) }.getOrDefault(emptyList())
        val list = previewsOf(items.filter { kidsOk(it) }.shuffled(java.util.Random(day)), 18)
        if (list.size >= 8) kidsSeasonCache = Triple(day, kidsCert, list)
        return list
    }

    /**
     * A kids profile's Home: their own Continue watching and library, the season's films, what they
     * loved, and rows of family titles from TMDB (no add-on catalogues).
     */
    fun kidsLayout(): List<HomeRowSetting> = buildList {
        add(HomeRowSetting(CONTINUE_ROW, "Continue watching", true, landscape = true))
        KIDS_ROWS.forEach { (id, title) -> add(HomeRowSetting(id, title, true)) }
        add(3.coerceAtMost(size), HomeRowSetting(SEASON_ROW, currentSeason()?.title ?: "In season", true))
        add(HomeRowSetting(LOVED_ROW, "Because you loved…", true))
        add(HomeRowSetting(LIBRARY_ROW, "Watch later", true))
    }

    /** A kids row's titles, and its name when that depends on what's in it ("Because they watched …"). */
    data class KidsRow(val title: String?, val items: List<MetaPreview>)

    /** One place a kids row takes titles from. [relaxed]: kids' channels, where every series is for children. */
    private class KidsSource(val kind: String, val path: String, val params: Map<String, String>, val relaxed: Boolean = false)

    /** The same film query for the US ratings too (many films only have a US rating on TMDB). */
    private fun withUsRating(p: Map<String, String>): Map<String, String>? {
        if (p["certification_country"] != "GB") return null
        val us = when (p["certification.lte"]) {
            "U" -> "G"
            "PG" -> "PG"
            "12" -> "PG-13"
            else -> return null
        }
        return p + mapOf("certification_country" to "US", "certification.lte" to us)
    }

    /**
     * Titles for Discover and the kids rows. On a kids profile a film query is asked twice, by UK
     * and by US rating, and the two put together.
     */
    suspend fun discoverTitles(path: String, params: Map<String, String>, kind: String, page: Int = 1): List<com.zapp.tv.data.TmdbItem> {
        val us = if (kind == "movie") withUsRating(params) else null
        if (us == null) return tmdb.titles(path, params, kind, page)
        return kotlinx.coroutines.coroutineScope {
            val a = async { runCatching { tmdb.titles(path, params, kind, page) }.getOrDefault(emptyList()) }
            val b = async { runCatching { tmdb.titles(path, us, kind, page) }.getOrDefault(emptyList()) }
            (a.await() + b.await()).distinctBy { it.id }
        }
    }

    /** What a kids row is made of (null: not one of this profile's rows, or nothing to base it on). */
    private suspend fun kidsSources(id: String): List<KidsSource>? {
        val today = java.time.LocalDate.now()
        val services = mapOf("with_watch_providers" to ALL_SERVICES, "watch_region" to "GB", "with_watch_monetization_types" to "flatrate|free|ads")
        fun provider(p: Int) = mapOf("with_watch_providers" to p.toString(), "watch_region" to "GB", "with_watch_monetization_types" to "flatrate|free|ads")
        fun film(p: Map<String, String>) = KidsSource("movie", "discover/movie", HashMap(p).also { kidsParams(false, it) })
        fun show(p: Map<String, String>, relaxed: Boolean = false) = KidsSource("tv", "discover/tv", HashMap(p).also { if (!relaxed) kidsParams(true, it) }, relaxed)
        suspend fun keywords(vararg words: String): String? =
            words.mapNotNull { runCatching { tmdb.keywordId(it) }.getOrNull() }.takeIf { it.isNotEmpty() }?.joinToString("|")
        // Kids' channels on TMDB: Nickelodeon and Cartoon Network.
        val channels = mapOf("with_networks" to "13|56", "without_genres" to "80|10768|10764|10767")
        return when (id) {
            "kids:popular" -> listOf(
                film(mapOf("with_genres" to "10751|16", "sort_by" to "popularity.desc", "vote_count.gte" to "40")),
                show(mapOf("sort_by" to "popularity.desc", "vote_count.gte" to "5")),
            )
            "kids:new" -> listOf(
                film(services + mapOf("with_genres" to "10751|16", "sort_by" to "primary_release_date.desc", "primary_release_date.lte" to today.toString(), "vote_count.gte" to "5")),
                show(services + mapOf("sort_by" to "first_air_date.desc", "first_air_date.lte" to today.toString())),
            )
            "kids:studios" -> listOf(film(mapOf("with_companies" to "2|3|521|6704|6125|10342", "sort_by" to "popularity.desc", "vote_count.gte" to "50")))
            "kids:disney" -> listOf(
                film(provider(337) + mapOf("with_genres" to "10751|16", "sort_by" to "popularity.desc")),
                show(provider(337) + mapOf("sort_by" to "popularity.desc")),
            )
            "kids:netflix" -> listOf(
                film(provider(8) + mapOf("with_genres" to "10751|16", "sort_by" to "popularity.desc")),
                show(provider(8) + mapOf("sort_by" to "popularity.desc")),
            )
            "kids:animated" -> listOf(
                film(mapOf("with_genres" to "16", "sort_by" to "vote_average.desc", "vote_count.gte" to "800")),
                show(mapOf("with_genres" to "16", "sort_by" to "vote_average.desc", "vote_count.gte" to "40")),
            )
            "kids:series" -> listOf(
                show(mapOf("with_genres" to "10762", "sort_by" to "popularity.desc")),
                show(mapOf("with_genres" to "16,10751", "sort_by" to "popularity.desc", "vote_count.gte" to "5")),
                show(channels + mapOf("sort_by" to "popularity.desc", "vote_count.gte" to "10"), relaxed = true),
            )
            "kids:preschool" -> listOfNotNull(
                show(mapOf("with_genres" to "10762", "sort_by" to "popularity.desc")),
                keywords("preschool", "toddler")?.let { show(mapOf("with_keywords" to it, "sort_by" to "popularity.desc")) },
            )
            "kids:family" -> listOf(film(mapOf("with_genres" to "10751", "sort_by" to "vote_average.desc", "vote_count.gte" to "1000")))
            "kids:princess" -> keywords("princess", "fairy tale")?.let { k ->
                listOf(
                    film(mapOf("with_keywords" to k, "with_genres" to "10751|16|14", "sort_by" to "popularity.desc", "vote_count.gte" to "50")),
                    show(mapOf("with_keywords" to k, "sort_by" to "popularity.desc")),
                )
            }
            "kids:animals" -> keywords("talking animal", "animal")?.let { k ->
                listOf(
                    film(mapOf("with_keywords" to k, "with_genres" to "10751|16", "sort_by" to "popularity.desc", "vote_count.gte" to "50")),
                    show(mapOf("with_keywords" to k, "sort_by" to "popularity.desc")),
                )
            }
            "kids:dinos" -> keywords("dinosaur", "dragon")?.let { k ->
                listOf(
                    film(mapOf("with_keywords" to k, "with_genres" to "10751|16|12", "sort_by" to "popularity.desc", "vote_count.gte" to "50")),
                    show(mapOf("with_keywords" to k, "sort_by" to "popularity.desc")),
                )
            }
            "kids:sing" -> listOf(film(mapOf("with_genres" to "10402", "sort_by" to "popularity.desc", "vote_count.gte" to "50")))
                .plus(listOfNotNull(keywords("musical")?.let { film(mapOf("with_keywords" to it, "with_genres" to "10751|16", "sort_by" to "popularity.desc", "vote_count.gte" to "50")) }))
            "kids:classic" -> listOf(
                film(mapOf("with_genres" to "16", "primary_release_date.lte" to "1999-12-31", "sort_by" to "vote_count.desc", "vote_count.gte" to "100")),
                show(mapOf("with_genres" to "16", "first_air_date.lte" to "1999-12-31", "sort_by" to "popularity.desc")),
            )
            "kids:heroes" -> if (kidsCert != "12") null else keywords("superhero")?.let { k ->
                listOf(
                    film(mapOf("with_keywords" to k, "sort_by" to "popularity.desc", "vote_count.gte" to "500")),
                    show(mapOf("with_keywords" to k, "sort_by" to "popularity.desc")),
                )
            }
            "kids:little" -> listOf(
                KidsSource(
                    "movie", "discover/movie",
                    mapOf("with_genres" to "16|10751", "with_runtime.lte" to "89", "certification_country" to "GB", "certification.lte" to "U", "without_genres" to "27|53|80|10752", "sort_by" to "popularity.desc", "vote_count.gte" to "30"),
                ),
            )
            else -> null
        }
    }

    /** "Because they watched …": what TMDB suggests after the last thing this profile watched. */
    private suspend fun kidsBecause(): KidsRow? {
        val last = withContext(Dispatchers.IO) { zapp.mediaDao.allProgress(settings.profileId) }
            .filter { it.metaId.startsWith("tt") }.maxByOrNull { it.updatedAt } ?: return null
        val d = runCatching { tmdb.details(last.metaId, last.type) }.getOrNull() ?: return null
        val items = d.recommendations.filter { kidsOk(it) }
        val list = kotlinx.coroutines.coroutineScope { items.take(20).map { async { runCatching { tmdbToPreview(it) }.getOrNull() } }.awaitAll().filterNotNull() }
        val name = last.name.takeIf { it.isNotBlank() && !it.startsWith("tt") } ?: runCatching { repo.meta(last.type, last.metaId)?.preview?.name }.getOrNull() ?: return null
        return KidsRow("Because they watched $name", list)
    }

    /**
     * One of the kids rows (TMDB), up to this profile's age limit. [page] 0: the row on Home (a
     * couple of pages, some of them fresh each day); 1 and on: page by page, for See all.
     */
    suspend fun kidsRow(id: String, page: Int = 0): KidsRow {
        if (id == "kids:because") return if (page <= 1) kidsBecause() ?: KidsRow(null, emptyList()) else KidsRow(null, emptyList())
        val sources = kidsSources(id) ?: return KidsRow(null, emptyList())
        val daily = (java.time.LocalDate.now().toEpochDay() % 2).toInt() + 1
        val pages = if (page > 0) listOf(page) else listOf(daily, daily + 1)
        val lists = kotlinx.coroutines.coroutineScope {
            sources.map { src ->
                async {
                    pages.flatMap { pg -> runCatching { discoverTitles(src.path, src.params, src.kind, pg) }.getOrDefault(emptyList()) }
                        .filter { if (src.relaxed) it.genreIds.none { g -> g == 80 || g == 10768 || g == 27 } else kidsOk(it) }
                }
            }.awaitAll()
        }
        // Each source taking turns, so films and series mix.
        val mixed = ArrayList<com.zapp.tv.data.TmdbItem>()
        for (i in 0 until (lists.maxOfOrNull { it.size } ?: 0)) lists.forEach { l -> l.getOrNull(i)?.let { mixed += it } }
        val items = mixed.distinctBy { it.type + it.id }.take(if (page > 0) 40 else 30)
        val previews = kotlinx.coroutines.coroutineScope { items.map { async { runCatching { tmdbToPreview(it) }.getOrNull() } }.awaitAll().filterNotNull() }
        return KidsRow(null, previews.distinctBy { it.id })
    }

    /** "Hidden gems for you": well-rated, less famous titles in your favourite genres. */
    /** A series in the New series row, and the line about it over the picture ("New series  ·  Started yesterday"). */
    data class JustStarted(val meta: MetaPreview, val line: String)

    private var newSeriesKept: Pair<Long, List<JustStarted>>? = null

    /** Nothing was left out of the New series row for want of an answer. */
    var newSeriesWhole = true
        private set

    /**
     * Series that started in the last six weeks, today's most talked about first. Ones you've begun stay in it: it's what's new,
     * not what's left to see. Fails when TMDB doesn't answer, so the row keeps what it has. [seeAll]: everything on [page] of the full list, for See all.
     */
    suspend fun newSeries(page: Int = 1, seeAll: Boolean = false): List<JustStarted> {
        if (!tmdb.enabled) return emptyList()
        val now = System.currentTimeMillis() / NEW_SERIES_MS
        if (!seeAll) newSeriesKept?.takeIf { it.first == now }?.let { return it.second }
        val today = java.time.LocalDate.now()
        val found = tmdb.newSeries(today.minusWeeks(6), today, ALL_SERVICES, page) ?: error("TMDB didn't answer")
        val picked = found.take(if (seeAll) 40 else 30)
        val list = kotlinx.coroutines.coroutineScope {
            picked.map { s -> async { runCatching { tmdbToPreview(s.item) }.getOrNull()?.let { JustStarted(it, "New series  ·  " + startedLine(s.started, today)) } } }.awaitAll()
        }.filterNotNull().distinctBy { it.meta.id }.take(if (seeAll) 40 else 20)
        if (!seeAll) {
            newSeriesWhole = picked.all { tmdb.imdbAnswered(it.item) }
            if (list.size >= 8 && newSeriesWhole) newSeriesKept = now to list
        }
        return list
    }

    suspend fun hiddenGems(): List<MetaPreview> {
        val genres = taste.filterKeys { it.startsWith("g:") }.filterValues { it > 0 }.entries.sortedByDescending { it.value }
            .mapNotNull { it.key.removePrefix("g:").toIntOrNull() }.take(2)
        if (genres.isEmpty()) return emptyList()
        val items = runCatching { tmdb.gems(genres) }.getOrDefault(emptyList())
        return previewsOf(items.shuffled(java.util.Random(System.currentTimeMillis() / 86_400_000L)), 15)
    }

    // ---- Rate films and series: a random mix, a batch at a time

    /** Hides a title from "Rate films and series" for good ("Haven't seen it"). It isn't a rating. */
    fun hideFromRating(id: String) {
        settings.rateHiddenIds = settings.rateHiddenIds + id
    }

    /** A title that could be rated, before its name and picture are known. */
    class RateCand(val id: String, val type: String, val name: String?, val poster: String?, val background: String?)

    /** A fresh mix for one visit to "Rate films and series". */
    fun newRateMix(): RateMix = RateMix()

    /**
     * The mix on "Rate films and series": what's in your library, what you've started or watched
     * (marked or not), what's like the things you've liked, and what's popular now, films and
     * series, shuffled and handed out a batch at a time. Rated and hidden titles never come back,
     * and nothing shows twice in a visit.
     */
    inner class RateMix {
        private val lock = kotlinx.coroutines.sync.Mutex()
        private val shown = HashSet<String>()
        private var local: ArrayList<RateCand>? = null
        private var localIds: Set<String> = emptySet()
        private val related = kotlin.collections.ArrayDeque<com.zapp.tv.data.TmdbItem>()
        private val trending = kotlin.collections.ArrayDeque<com.zapp.tv.data.TmdbItem>()
        private var seeded = false
        private var trendingPage = 0
        private var trendingDone = false

        private fun fresh(id: String, hidden: Set<String>): Boolean = id !in shown && id !in hidden && ratingOf(id) == null

        /** Library, then anything started or watched, in a random order. */
        private suspend fun localPool(): ArrayList<RateCand> = withContext(Dispatchers.IO) {
            val pid = settings.profileId
            val dao = zapp.mediaDao
            val skip = ratings.all().map { it.metaId }.toSet() + settings.rateHiddenIds
            val out = LinkedHashMap<String, RateCand>()
            fun usable(id: String, type: String) = id.startsWith("tt") && id !in skip && (type == "movie" || type == "series")
            fun clean(name: String?) = name?.takeIf { it.isNotBlank() && !it.startsWith("tt") }
            dao.allLibrary(pid).forEach { l ->
                if (usable(l.metaId, l.type)) out[l.metaId] = RateCand(l.metaId, l.type, clean(l.name), l.poster, null)
            }
            dao.allProgress(pid).forEach { r ->
                val started = r.watched || r.position > 5 * 60_000L || (r.percent ?: 0.0) >= 5.0
                if (started && usable(r.metaId, r.type)) {
                    val before = out[r.metaId]
                    out[r.metaId] = RateCand(r.metaId, r.type, before?.name ?: clean(r.name), before?.poster ?: r.poster, before?.background ?: r.background)
                }
            }
            ArrayList(out.values.shuffled())
        }

        private suspend fun resolve(c: RateCand): MetaPreview? {
            var name = c.name
            var poster = c.poster
            if (name == null || poster == null) {
                val m = runCatching { meta(c.type, c.id) }.getOrNull()
                name = name ?: m?.preview?.name
                poster = poster ?: m?.preview?.poster
            }
            val n = name ?: return null
            return MetaPreview(c.id, c.type, n, poster ?: fallbackPoster(c.id), "poster", c.background, null, null, null, null, emptyList())
        }

        /** Tops up what's like your likes (once) and what's trending (a page of films and of series at a time). */
        private suspend fun fillRemote() {
            if (!seeded) {
                seeded = true
                val liked = ratings.all().filter { it.rating != com.zapp.tv.data.Rating.Dislike }.shuffled().take(4).map { it.metaId to it.type }
                val started = local.orEmpty().shuffled().take(3).map { it.id to it.type }
                val seeds = (liked + started).distinctBy { it.first }
                val recs = kotlinx.coroutines.coroutineScope {
                    seeds.map { (id, type) -> async { runCatching { tmdb.details(id, type)?.recommendations }.getOrNull().orEmpty() } }.awaitAll()
                }
                related.addAll(recs.flatten().distinctBy { it.id }.shuffled())
            }
            if (trending.size < 12 && !trendingDone) {
                trendingPage++
                if (trendingPage > 15) {
                    trendingDone = true
                } else {
                    val page = trendingPage
                    val both = kotlinx.coroutines.coroutineScope {
                        val films = async { runCatching { tmdb.titles("trending/movie/week", emptyMap(), "movie", page) }.getOrDefault(emptyList()) }
                        val shows = async { runCatching { tmdb.titles("trending/tv/week", emptyMap(), "tv", page) }.getOrDefault(emptyList()) }
                        films.await() + shows.await()
                    }
                    if (both.isEmpty()) trendingDone = true else trending.addAll(both.shuffled())
                }
            }
        }

        /** [need] titles from TMDB: one that's like what you've liked, then one that's trending, and so on. */
        private suspend fun remote(need: Int, hidden: Set<String>): List<MetaPreview> {
            val out = ArrayList<MetaPreview>()
            var turn = 0
            var rounds = 0
            while (out.size < need && rounds < 4) {
                rounds++
                fillRemote()
                val items = ArrayList<com.zapp.tv.data.TmdbItem>()
                val want = (need - out.size) + 2
                while (items.size < want) {
                    val next = (if (turn++ % 2 == 0) related.removeFirstOrNull() ?: trending.removeFirstOrNull() else trending.removeFirstOrNull() ?: related.removeFirstOrNull()) ?: break
                    if (!isKids || kidsOk(next)) items.add(next)
                }
                if (items.isEmpty()) {
                    if (trendingDone) break else continue
                }
                val previews = kotlinx.coroutines.coroutineScope {
                    items.map { item -> async { runCatching { tmdbToPreview(item) }.getOrNull() } }.awaitAll()
                }.filterNotNull()
                for (p in previews) {
                    if (out.size >= need) break
                    if (p.id !in localIds && fresh(p.id, hidden) && out.none { it.id == p.id }) out.add(p)
                }
            }
            return out
        }

        /** The next [count] titles, shuffled. Empty when there's nothing more to offer right now. */
        suspend fun next(count: Int = 30): List<MetaPreview> = lock.withLock {
            val pool = local ?: localPool().also { found ->
                local = found
                localIds = found.map { it.id }.toSet()
            }
            val hidden = settings.rateHiddenIds
            val remoteOn = tmdb.enabled
            val wantLocal = if (remoteOn) minOf(pool.size, count * 2 / 3) else minOf(pool.size, count)
            val mine = ArrayList<MetaPreview>()
            while (mine.size < wantLocal && pool.isNotEmpty()) {
                val chunk = ArrayList<RateCand>()
                while (chunk.size < wantLocal - mine.size && pool.isNotEmpty()) chunk.add(pool.removeAt(0))
                val got = kotlinx.coroutines.coroutineScope { chunk.map { c -> async { resolve(c) } }.awaitAll() }
                got.filterNotNull().filter { fresh(it.id, hidden) }.forEach { mine.add(it) }
            }
            val others = if (remoteOn) remote(count - mine.size, hidden) else emptyList()
            val batch = (mine + others).shuffled()
            batch.forEach { shown.add(it.id) }
            batch
        }
    }

    // ---- public lists on Home (MDBList, Trakt)
    val publicLists get() = zapp.publicLists

    /** What's in each list row on Home, filled as they load. */
    val listRowItems = androidx.compose.runtime.mutableStateMapOf<String, List<MetaPreview>>()

    fun loadListRows(ids: List<String>) {
        ids.filter { it !in listRowItems }.forEach { id ->
            viewModelScope.launch {
                val l = runCatching { publicLists.items(id) }.getOrDefault(emptyList())
                if (l.isNotEmpty()) listRowItems[id] = l
            }
        }
    }

    /** Adds a public list as a row at the bottom of Home. */
    fun addPublicList(l: com.zapp.tv.data.PublicList, catalogs: List<CatalogRef>) {
        publicLists.add(l)
        val rows = homeLayout(catalogs)
        // homeLayout puts a new list at the end, switched on; make sure it's after the last row shown.
        moveShownRowTo(rows, l.rowId, top = false)
    }

    fun removePublicList(rowId: String, rows: List<HomeRowSetting>) {
        publicLists.remove(rowId)
        listRowItems.remove(rowId)
        saveLayout(rows.filter { it.id != rowId })
    }

    // ---- MDBList ratings (optional, with your own key)
    val mdblist get() = zapp.mdblist
    suspend fun ratings(id: String, type: String): List<com.zapp.tv.data.RatingBadge> = runCatching { mdblist.ratings(id, type) }.getOrDefault(emptyList())

    // ---- TMDB (optional, with your own key)
    val tmdb get() = zapp.tmdb
    suspend fun tmdbDetails(id: String, type: String): com.zapp.tv.data.TmdbDetails? = if (tmdb.enabled && !com.zapp.tv.data.VodLibrary.isOwn(id)) tmdb.details(id, type) else null
    suspend fun tmdbPersonWork(personId: Long, except: Long) = tmdb.personWork(personId, except)
    suspend fun tmdbPerson(personId: Long): com.zapp.tv.data.TmdbPersonPage? = if (tmdb.enabled) tmdb.person(personId) else null
    suspend fun tmdbCompanyTitles(company: com.zapp.tv.data.TmdbCompany, series: Boolean, sort: String, page: Int): com.zapp.tv.data.TmdbCompanyPage? =
        if (tmdb.enabled) tmdb.companyTitles(company, series, sort, page) else null

    /** Opens a TMDB title in Zapp (finding its IMDb id first). */
    suspend fun tmdbToPreview(item: com.zapp.tv.data.TmdbItem): MetaPreview? {
        val imdb = tmdb.imdbId(item) ?: return null
        return MetaPreview(
            imdb, item.type, item.name, item.poster, "poster", item.backdrop, null, item.overview, item.year,
            item.rating?.let { String.format(java.util.Locale.UK, "%.1f", it) },
            item.genreIds.mapNotNull { com.zapp.tv.data.TMDB_GENRES[it] },
        )
    }

    fun hideFromContinue(metaId: String) = viewModelScope.launch {
        val pid = settings.profileId
        if (nuvioReady()) nuvio.queueContinueRemoval(pid, metaId)
        if (axon.ready(pid)) axon.queueContinueRemoval(pid, metaId)
        repo.hideFromContinue(metaId)
        flushNuvio()
        flushAxon()
    }

    fun inLibrary(metaId: String): Flow<Boolean> = repo.inLibrary(metaId)

    /** Films and series you've marked (or finished) as watched, for the little tick on cards. */
    val watchedTitles: StateFlow<Set<String>> =
        repo.watchedTitles.stateIn(viewModelScope, SharingStarted.Eagerly, emptySet())

    // ---- marks on posters: series you've seen every aired episode of (a tick), and what you're
    // part-way through (a ring, with the next episode for series).

    private val airedPrefs = zapp.getSharedPreferences("aired_episodes", android.content.Context.MODE_PRIVATE)
    private val aired = java.util.concurrent.ConcurrentHashMap<String, com.zapp.tv.data.AiredEpisodes>().apply {
        val fresh = System.currentTimeMillis() - 3L * 24 * 3600_000
        airedPrefs.all.forEach { (id, v) ->
            val parts = (v as? String)?.split('|') ?: return@forEach
            if (parts.size < 3 || (parts[2].toLongOrNull() ?: 0) < fresh) return@forEach
            val seasons = parts[1].split(',').filter { ':' in it }.associate { it.substringBefore(':').toInt() to it.substringAfter(':').toInt() }
            put(id, com.zapp.tv.data.AiredEpisodes(parts[0].toIntOrNull() ?: 0, seasons))
        }
    }
    private val airedAsked = java.util.Collections.synchronizedSet(HashSet<String>())
    private val airedTick = MutableStateFlow(0)

    /** (Series finished, what's part-watched.) */
    val posterMarks: StateFlow<Pair<Set<String>, Map<String, ProgressMark>>> =
        kotlinx.coroutines.flow.combine(repo.allProgress, airedTick) { rows, _ -> computeMarks(rows) }
            .flowOn(kotlinx.coroutines.Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.Eagerly, emptySet<String>() to emptyMap())

    private fun computeMarks(rows: List<com.zapp.tv.data.WatchProgress>): Pair<Set<String>, Map<String, ProgressMark>> {
        val done = HashSet<String>()
        val marks = HashMap<String, ProgressMark>()
        val need = ArrayList<String>()
        fun frac(r: com.zapp.tv.data.WatchProgress): Float? =
            r.percent?.let { (it / 100.0).toFloat() } ?: if (r.duration > 0) r.position.toFloat() / r.duration else null
        fun episode(videoId: String): Pair<Int, Int>? {
            val p = videoId.split(':')
            if (p.size < 3) return null
            val s = p[p.size - 2].toIntOrNull() ?: return null
            val e = p.last().toIntOrNull() ?: return null
            return s to e
        }
        rows.filter { !it.videoId.startsWith("catchup:") }.groupBy { it.metaId }.forEach { (id, list) ->
            // Marked watched as a whole: the tick comes from watchedTitles.
            if (list.any { it.videoId == id && it.watched }) return@forEach
            val eps = list.mapNotNull { r -> episode(r.videoId)?.let { it to r } }
            if (eps.isEmpty()) {
                val r = list.firstOrNull { it.videoId == id } ?: return@forEach
                if (r.hidden || r.watched) return@forEach
                val f = frac(r) ?: return@forEach
                if (f in 0.02f..0.95f) marks[id] = ProgressMark(f)
                return@forEach
            }
            val seen = eps.filter { it.second.watched && it.first.first > 0 }.map { it.first }.toSet()
            val info = aired[id]
            if (info == null && id.startsWith("tt")) need += id
            if (info != null && info.total > 0 && seen.size >= info.total) {
                done += id
                return@forEach
            }
            val latest = eps.maxByOrNull { it.second.updatedAt } ?: return@forEach
            val (s, e) = latest.first
            val next = when {
                !latest.second.watched -> s to e
                info?.seasons?.get(s)?.let { e >= it } == true -> (s + 1) to 1
                else -> s to (e + 1)
            }
            val fraction = if (info != null && info.total > 0) seen.size.toFloat() / info.total else 0.3f
            marks[id] = ProgressMark(fraction.coerceIn(0.06f, 0.97f), "S${next.first} E${next.second}")
        }
        if (need.isNotEmpty()) fetchAired(need)
        return done to marks
    }

    /** Asks TMDB how many episodes have aired, a few series at a time, then updates the marks. */
    private fun fetchAired(ids: List<String>) {
        if (!tmdb.enabled) return
        val todo = ids.filter { airedAsked.add(it) }
        if (todo.isEmpty()) return
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            var changed = false
            todo.forEach { id ->
                val a = runCatching { tmdb.airedEpisodes(id) }.getOrNull() ?: return@forEach
                aired[id] = a
                airedPrefs.edit().putString(id, "${a.total}|${a.seasons.entries.joinToString(",") { "${it.key}:${it.value}" }}|${System.currentTimeMillis()}").apply()
                changed = true
            }
            if (changed) airedTick.value++
        }
    }

    // (After watchedTitles, which it needs.) Collections follow your library and what you've watched.
    init {
        recomputeTaste()
        // Finishing something teaches Picks too (not every few seconds of progress, just new finishes).
        viewModelScope.launch {
            watchedTitles.map { it.size }.distinctUntilChanged().drop(1).collect { recomputeTaste() }
        }
        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(library, watchedTitles) { l, w -> l.size to w.size }
                .distinctUntilChanged()
                .collect { refreshCollections() }
        }
    }


    private fun watchedRow(meta: MetaPreview, videoId: String, label: String?, existing: WatchProgress?, now: Long) = WatchProgress(
        id = existing?.id ?: 0,
        profileId = settings.profileId,
        videoId = videoId,
        metaId = meta.id,
        type = meta.type,
        name = meta.name,
        episodeLabel = label,
        poster = meta.poster,
        background = existing?.background ?: meta.background,
        position = existing?.duration?.takeIf { it > 0 } ?: 0,
        duration = existing?.duration ?: 0,
        watched = true,
        hidden = false,
        updatedAt = now,
        percent = 100.0,
    )

    /**
     * Marks a film or a whole series as watched (every episode out so far), or clears it again.
     * Goes to Nuvio and, for films, Simkl.
     */
    fun setWatched(meta: MetaPreview, watched: Boolean) = viewModelScope.launch {
        val pid = settings.profileId
        val now = System.currentTimeMillis()
        val dao = zapp.mediaDao
        if (!watched) {
            val rows = dao.progressOfMeta(pid, meta.id).filter { it.watched }
            rows.forEach {
                nuvio.queueWatched(pid, meta.id, meta.type, it.videoId, meta.name, false)
                axon.queueWatched(pid, meta.id, meta.type, it.videoId, meta.name, false)
            }
            dao.deleteWatched(pid, meta.id)
            flushNuvio()
            flushAxon()
            return@launch
        }
        val rows = ArrayList<WatchProgress>()
        if (meta.type == "series") {
            val d = runCatching { repo.meta("series", meta.id) }.getOrNull()
            d?.videos?.filter { (it.season ?: 0) > 0 && (releasedAt(it.released) ?: 0) <= now }?.forEach { v ->
                rows.add(watchedRow(meta, v.id, episodeLabel(v), dao.progress(pid, v.id), now))
                nuvio.queueWatched(pid, meta.id, "series", v.id, meta.name, true)
                axon.queueWatched(pid, meta.id, "series", v.id, meta.name, true)
            }
        } else {
            nuvio.queueWatched(pid, meta.id, meta.type, meta.id, meta.name, true)
            axon.queueWatched(pid, meta.id, meta.type, meta.id, meta.name, true)
            if (simkl.client.signedIn) launch { runCatching { simkl.scrobble("stop", meta.id, meta.type, meta.name, 100.0) } }
        }
        // The title itself (for series, a marker meaning "all of it").
        rows.add(watchedRow(meta, meta.id, null, dao.progress(pid, meta.id), now))
        dao.saveProgressList(rows)
        flushNuvio()
        flushAxon()
    }

    /** Marks some episodes watched or unwatched (from the details page or Continue watching). */
    fun setEpisodesWatched(meta: MetaPreview, episodes: List<Video>, watched: Boolean) = viewModelScope.launch {
        val pid = settings.profileId
        val now = System.currentTimeMillis()
        val dao = zapp.mediaDao
        if (watched) {
            dao.saveProgressList(episodes.map { v -> watchedRow(meta, v.id, episodeLabel(v), dao.progress(pid, v.id), now) })
            episodes.forEach { v ->
                nuvio.queueWatched(pid, meta.id, "series", v.id, meta.name, true)
                axon.queueWatched(pid, meta.id, "series", v.id, meta.name, true)
                if (simkl.client.signedIn) launch { runCatching { simkl.scrobble("stop", v.id, "series", meta.name, 100.0) } }
            }
        } else {
            episodes.forEach { v ->
                val p = dao.progress(pid, v.id) ?: return@forEach
                if (!p.watched) return@forEach
                dao.deleteProgressRow(p.id)
                nuvio.queueWatched(pid, meta.id, "series", v.id, meta.name, false)
                axon.queueWatched(pid, meta.id, "series", v.id, meta.name, false)
            }
            // Not all of it any more.
            dao.progress(pid, meta.id)?.takeIf { it.watched }?.let { dao.deleteProgressRow(it.id) }
        }
        flushNuvio()
        flushAxon()
    }

    /**
     * From Continue watching: marks that episode (or film) watched. For a series, the next episode
     * then takes its place as Up next.
     */
    fun markContinueWatched(p: WatchProgress) = viewModelScope.launch {
        val preview = p.asPreview()
        if (p.type != "series") {
            setWatched(preview, true)
            return@launch
        }
        val d = runCatching { repo.meta("series", p.metaId) }.getOrNull()
        val videos = d?.videos.orEmpty()
        val v = videos.firstOrNull { it.id == p.videoId }
        if (v == null) {
            setEpisodesWatched(preview, listOf(Video(p.videoId, "", null, null, null, null, null)), true)
            return@launch
        }
        setEpisodesWatched(d!!.preview, listOf(v), true).join()
        nextEpisode(videos, v.id)?.takeIf { (it.season ?: 0) > 0 }?.let { next ->
            markUpNext(MediaInfo(p.videoId, p.metaId, p.type, d.preview.name, null, d.preview.poster, d.preview.background, "", emptyMap()), next, v)
        }
    }

    fun toggleLibrary(meta: MetaPreview, currentlyIn: Boolean) = viewModelScope.launch {
        repo.toggleLibrary(meta, currentlyIn)
        if (com.zapp.tv.data.VodLibrary.isOwn(meta.id)) return@launch
        if (!currentlyIn && simkl.client.signedIn) simkl.addToWatchlist(meta.id, meta.type)
        nuvio.queueLibrary(settings.profileId, meta.id, meta.type, meta.name, meta.poster, !currentlyIn)
        flushNuvio()
        axon.queueLibrary(settings.profileId, meta.id, meta.type, meta.name, meta.poster, !currentlyIn)
        flushAxon()
        if (stremio.signedIn) runCatching { stremio.pushLibrary(meta.id, meta.type, meta.name, meta.poster, !currentlyIn) }
    }

    // ------------------------------------------------------------ Home layout

    /**
     * Every row Home can show, in the user's order. Rows the user hasn't arranged yet are added
     * after the arranged ones (new add-on catalogues show up switched on).
     */
    fun homeLayout(catalogs: List<CatalogRef>): List<HomeRowSetting> {
        val available = LinkedHashMap<String, String>()
        available[CONTINUE_ROW] = "Continue watching"
        available[BECAUSE_ROW] = "Because you watched…"
        available[NEW_EPISODES_ROW] = "Up next"
        available[FOR_YOU_ROW] = "For you"
        available[LOVED_ROW] = "Because you loved…"
        available[GEMS_ROW] = "Hidden gems for you"
        (0..2).forEach { available["$TASTE_ROW$it"] = "Your tastes: " + listOf("first", "second", "third")[it] }
        available[SEASON_ROW] = currentSeason()?.title ?: "In season (Christmas and other times of year)"
        available[NEW_SERIES_ROW] = "New series"
        catalogs.forEach { available[it.key] = it.title }
        available[LIBRARY_ROW] = "Watch later"
        available[COLLECTIONS_ROW] = "Your collections"
        COLLECTION_SHELVES.drop(1).forEach { (id, title) -> available["collections:$id"] = "Collections: $title" }
        available[SPORTS_ROW] = "Your teams"
        available[FIGHTS_ROW] = "Fights"
        val lists = publicLists.saved()
        lists.forEach { available[it.rowId] = it.name }

        val sources = HashMap<String, String>()
        listOf(CONTINUE_ROW, BECAUSE_ROW, NEW_EPISODES_ROW, FOR_YOU_ROW, LOVED_ROW, GEMS_ROW, SEASON_ROW, NEW_SERIES_ROW).forEach { sources[it] = "Smart rows" }
        catalogs.forEach { sources[it.key] = it.addon.manifest.name }
        sources[LIBRARY_ROW] = "Library"
        available.keys.filter { it == COLLECTIONS_ROW || it.startsWith("collections:") }.forEach { sources[it] = "Collections" }
        sources[SPORTS_ROW] = "Sports"
        sources[FIGHTS_ROW] = "Sports"
        lists.forEach { sources[it.rowId] = it.sourceName + " list" }

        val saved = parseLayout(settings.homeRowsJson)
        val result = ArrayList<HomeRowSetting>()
        for (r in saved) {
            val title = available[r.id] ?: continue
            result.add(r.copy(title = title, source = sources[r.id].orEmpty()))
        }
        for ((id, title0) in available) {
            val title = title0
            if (result.none { it.id == id }) {
                // Collections start switched off on Home (they live in Library); turn them on in Home layout.
                val shelfRow = id == COLLECTIONS_ROW || id.startsWith("collections:")
                val row = HomeRowSetting(id, title, !shelfRow, landscape = id == CONTINUE_ROW || shelfRow, source = sources[id].orEmpty())
                // New smart rows go just below Continue watching; everything else at the end.
                if (id == FIGHTS_ROW) {
                    // Fights go just below Your teams.
                    val at = result.indexOfFirst { it.id == SPORTS_ROW }
                    result.add(if (at < 0) result.indexOfFirst { it.id == CONTINUE_ROW } + 1 else at + 1, row)
                } else if (id.startsWith(TASTE_ROW)) {
                    // Your tastes go just after For you (in order).
                    val at = result.indexOfLast { it.id == FOR_YOU_ROW || it.id.startsWith(TASTE_ROW) }
                    result.add(if (at < 0) result.size else at + 1, row)
                } else if (id == BECAUSE_ROW || id == NEW_EPISODES_ROW || id == SPORTS_ROW || id == FOR_YOU_ROW || id == LOVED_ROW || id == GEMS_ROW || id == SEASON_ROW || id == NEW_SERIES_ROW) {
                    result.add(result.indexOfFirst { it.id == CONTINUE_ROW } + 1, row)
                } else {
                    result.add(row)
                }
            }
        }
        // A first "top" or "trending" catalogue becomes a Top 10 until you choose otherwise.
        val firstTop = result.firstOrNull { it.id != CONTINUE_ROW && Regex("\\b(top|trending)\\b", RegexOption.IGNORE_CASE).containsMatchIn(it.title) }?.id
        for (i in result.indices) if (result[i].top10 == null) result[i] = result[i].copy(top10 = result[i].id == firstTop || result[i].id.startsWith(com.zapp.tv.data.Top10.ROW_PREFIX))
        // Continue watching is always the first row, and Up next always just below it.
        val cont = result.first { it.id == CONTINUE_ROW }
        result.remove(cont)
        result.add(0, cont)
        result.firstOrNull { it.id == NEW_EPISODES_ROW }?.let { up ->
            result.remove(up)
            result.add(1, up.copy(size = cont.size, landscape = true))
        }
        return result
    }

    fun saveLayout(rows: List<HomeRowSetting>) {
        // Kids profiles have their own fixed Home; they never change everyone else's.
        if (isKids) return
        val arr = JSONArray()
        rows.forEach {
            arr.put(JSONObject().put("id", it.id).put("on", it.on).put("size", it.size).put("landscape", it.landscape).apply {
                it.top10?.let { t -> put("top10", t) }
                it.name?.let { n -> put("name", n) }
            })
        }
        settings.homeRowsJson = arr.toString()
        pushLayoutSoon()
    }

    /** Change one row and save. */
    fun updateRow(all: List<HomeRowSetting>, id: String, change: (HomeRowSetting) -> HomeRowSetting) =
        saveLayout(all.map { if (it.id == id) change(it) else it })

    /** Moves a row among the ones on Home (past any hidden ones in between). */
    fun moveShownRow(all: List<HomeRowSetting>, id: String, by: Int) {
        val shown = all.filter { it.on }
        val i = shown.indexOfFirst { it.id == id }
        val j = i + by
        if (i < 1 || j < 1 || j >= shown.size) return
        val other = shown[j].id
        val m = all.toMutableList()
        val a = m.indexOfFirst { it.id == id }
        val b = m.indexOfFirst { it.id == other }
        val x = m[a]; m[a] = m[b]; m[b] = x
        saveLayout(m)
    }

    /** Moves a row on Home straight to the top (just under Continue watching) or to the bottom of the rows shown. */
    fun moveShownRowTo(all: List<HomeRowSetting>, id: String, top: Boolean) {
        if (id == CONTINUE_ROW) return
        val m = all.toMutableList()
        val i = m.indexOfFirst { it.id == id }
        if (i < 0) return
        val r = m.removeAt(i)
        val at = if (top) (m.indexOfFirst { it.id == CONTINUE_ROW } + 1).coerceAtLeast(0) else m.indexOfLast { it.on } + 1
        m.add(at.coerceIn(0, m.size), r)
        saveLayout(m)
    }

    /** Puts a hidden row on Home: just after Continue watching, or after the last row shown. */
    fun showRow(all: List<HomeRowSetting>, id: String, atTop: Boolean) {
        val m = all.toMutableList()
        val i = m.indexOfFirst { it.id == id }
        if (i < 0) return
        val r = m.removeAt(i).copy(on = true)
        val at = if (atTop) 1 else (m.indexOfLast { it.on } + 1).coerceAtLeast(1)
        m.add(at.coerceAtMost(m.size), r)
        saveLayout(m)
    }

    fun resetLayout() {
        settings.homeRowsJson = ""
        pushLayoutSoon()
    }

    /** Move a row up (-1) or down (+1) among the catalogue rows; Continue watching stays first. */
    fun moveRow(all: List<HomeRowSetting>, id: String, by: Int) {
        val i = all.indexOfFirst { it.id == id }
        val j = i + by
        if (i < 1 || j < 1 || j >= all.size) return
        val m = all.toMutableList()
        m.add(j, m.removeAt(i))
        saveLayout(m)
    }

    private fun parseLayout(json: String): List<HomeRowSetting> = try {
        if (json.isBlank()) {
            emptyList()
        } else {
            val arr = JSONArray(json)
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let {
                    val id = it.optString("id")
                    HomeRowSetting(
                        id = id,
                        title = "",
                        on = it.optBoolean("on", true),
                        size = it.optInt("size", 1).coerceIn(0, 2),
                        landscape = it.optBoolean("landscape", id == CONTINUE_ROW),
                        top10 = if (it.has("top10")) it.optBoolean("top10") else null,
                        name = it.optString("name").takeIf { n -> n.isNotBlank() },
                    )
                }
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    /** The episode after [current] in [videos], if any. */
    fun nextEpisode(videos: List<Video>, currentId: String): Video? {
        // In season and episode order, whatever order the add-on lists them in.
        val eps = inEpisodeOrder(videos)
        val i = eps.indexOfFirst { it.id == currentId }
        if (i < 0) return null
        return eps.drop(i + 1).firstOrNull { (it.season ?: 1) > 0 }
    }
}
