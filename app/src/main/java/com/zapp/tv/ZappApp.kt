package com.zapp.tv

import coil3.request.crossfade
import coil3.imageDecoderEnabled

import android.app.Application
import com.zapp.tv.addons.MediaRepository
import com.zapp.tv.data.AppDatabase
import com.zapp.tv.data.CrashReporter
import com.zapp.tv.data.PlaylistRepository
import com.zapp.tv.data.Settings
import com.zapp.tv.data.Updater
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class ZappApp : Application(), coil3.SingletonImageLoader.Factory {
    /** Artwork fades in softly (pictures already in memory just appear); none in Performance mode. */
    override fun newImageLoader(context: coil3.PlatformContext): coil3.ImageLoader = coil3.ImageLoader.Builder(context)
        .crossfade(if (settings.performanceMode) 0 else 220)
        // The screen tests' simulated Android can't run the newer image decoder (on a TV it's used).
        .imageDecoderEnabled(android.os.Build.FINGERPRINT != "robolectric")
        .components {
            add(coil3.svg.SvgDecoder.Factory())
            add(coil3.network.okhttp.OkHttpNetworkFetcherFactory(callFactory = { httpClient }))
        }
        .build()

    override fun onCreate() {
        super.onCreate()
        CrashReporter.install(this, "${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})")
        runCatching {
            val info = android.app.ActivityManager.MemoryInfo()
            (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).getMemoryInfo(info)
            com.zapp.tv.ui.TrailerDevice.totalMemory = info.totalMem
        }
        // Trusted release groups and what this box can play, for putting sources in order. The quick
        // format check (the decoder list only, nothing opened) runs once by itself; the full one is
        // in Settings, Playback.
        Thread {
            runCatching { com.zapp.tv.data.ReleaseGroups.load(this) }
            runCatching {
                com.zapp.tv.data.FormatCheck.load(this)
                if (com.zapp.tv.data.FormatCheck.last.value == null) com.zapp.tv.data.FormatCheck.run(this, full = false)
            }
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    /** The app's shared web client (for small extra fetches, like subtitle files). */
    val sharedHttp: OkHttpClient get() = httpClient

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS) // big playlists and guides take a while
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    private val database: AppDatabase by lazy { AppDatabase.build(this) }

    val mediaDao get() = database.mediaDao()
    val backup: com.zapp.tv.data.Backup by lazy { com.zapp.tv.data.Backup(this, database) }
    val backupLink: com.zapp.tv.data.BackupLink by lazy { com.zapp.tv.data.BackupLink(httpClient) }

    val repository: PlaylistRepository by lazy { PlaylistRepository(database, httpClient, java.io.File(cacheDir, "guides")) }

    /** The films and series that come with your playlists, sorted by Axon. */
    val vod: com.zapp.tv.data.VodLibrary by lazy { com.zapp.tv.data.VodLibrary(com.zapp.tv.data.VodStore.build(this), repository, tmdb, settings) }

    val media: MediaRepository by lazy { MediaRepository(database, httpClient, settings, cacheDir) }
    val stremio: com.zapp.tv.data.StremioSync by lazy { com.zapp.tv.data.StremioSync(database, httpClient, settings) }
    val nuvio: com.zapp.tv.data.NuvioSync by lazy { com.zapp.tv.data.NuvioSync(database, httpClient, settings, tmdb) }
    /** Optional Axon account sign-in: syncs Continue watching, watched and the Watchlist with the web version and the Mac app. */
    val axon: com.zapp.tv.data.AxonAccount by lazy { com.zapp.tv.data.AxonAccount(database, httpClient, settings) }
    /** With the Axon account signed in: add-ons, TorBox/TMDB/MDBList keys and profiles kept the same as on the website and the Mac app. */
    val axonSetup: com.zapp.tv.data.AxonSetup by lazy { com.zapp.tv.data.AxonSetup(axon, media, profiles, settings) }
    /** Top 10 rows: streaming charts by country and service. */
    val top10: com.zapp.tv.data.Top10 by lazy { com.zapp.tv.data.Top10(this, httpClient, settings, tmdb) }
    /** Picks' Ask, with your own AI key. */
    val askAi: com.zapp.tv.data.AskAi by lazy { com.zapp.tv.data.AskAi(httpClient, settings) }
    val mdblist: com.zapp.tv.data.MdbList by lazy { com.zapp.tv.data.MdbList(httpClient, settings, tmdb) }
    val ratings: com.zapp.tv.data.Ratings by lazy { com.zapp.tv.data.Ratings(settings) }
    val sports: com.zapp.tv.data.Sports by lazy { com.zapp.tv.data.Sports(httpClient, settings) }
    val musicDiscovery: com.zapp.tv.data.MusicDiscovery by lazy { com.zapp.tv.data.MusicDiscovery(httpClient) }
    val musicLibrary: com.zapp.tv.data.MusicLibrary by lazy { com.zapp.tv.data.MusicLibrary(settings) }
    val musicHistory: com.zapp.tv.data.MusicHistory by lazy { com.zapp.tv.data.MusicHistory(settings) }
    val musicPlays: com.zapp.tv.data.MusicPlays by lazy { com.zapp.tv.data.MusicPlays(settings) }
    val ytMusic: com.zapp.tv.data.YouTubeMusic by lazy { com.zapp.tv.data.YouTubeMusic(httpClient, settings, youtube) }
    /**
     * Music's player lives with the app, not with the screen: if the screen is closed or started again
     * while a song plays (Home, then back into the app), the new screen picks up the same player and
     * queue, instead of starting an empty one beside a player nothing can reach.
     */
    val musicPlayer: com.zapp.tv.ui.MusicPlayer by lazy {
        com.zapp.tv.ui.MusicPlayer(this, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main), music)
    }
    val music: com.zapp.tv.data.MusicAddons by lazy { com.zapp.tv.data.MusicAddons(httpClient, settings).also { it.ytm = ytMusic } }
    val publicLists: com.zapp.tv.data.PublicLists by lazy { com.zapp.tv.data.PublicLists(httpClient, settings) }
    val football: com.zapp.tv.data.FootballData by lazy { com.zapp.tv.data.FootballData(httpClient, settings) }
    val espnScores: com.zapp.tv.data.EspnScores by lazy { com.zapp.tv.data.EspnScores(httpClient) }
    val themes: com.zapp.tv.data.Themes by lazy { com.zapp.tv.data.Themes(httpClient) }
    val themePreviews: com.zapp.tv.data.ThemePreviews by lazy { com.zapp.tv.data.ThemePreviews(httpClient) }
    val sourceStats: com.zapp.tv.data.SourceStats by lazy { com.zapp.tv.data.SourceStats(this) }
    val tmdb: com.zapp.tv.data.Tmdb by lazy { com.zapp.tv.data.Tmdb(httpClient, settings) }
    val youtube: com.zapp.tv.data.YouTube by lazy { com.zapp.tv.data.YouTube(httpClient, this) }
    val introDb: com.zapp.tv.data.IntroDb by lazy { com.zapp.tv.data.IntroDb(httpClient) }
    val seekr: com.zapp.tv.data.SeekrPreviews by lazy { com.zapp.tv.data.SeekrPreviews(httpClient, settings) }
    val profiles: com.zapp.tv.data.ProfileStore by lazy { com.zapp.tv.data.ProfileStore(database.profileDao(), settings) }

    val settings: Settings by lazy { Settings(this) }

    val updater: Updater by lazy { Updater(this, httpClient) }

    val debrid: com.zapp.tv.data.Debrid by lazy { com.zapp.tv.data.Debrid(httpClient, settings) }

    val simkl: com.zapp.tv.data.SimklSync by lazy {
        com.zapp.tv.data.SimklSync(database, com.zapp.tv.data.SimklClient(httpClient, settings), settings)
    }
}
