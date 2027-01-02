package com.zapp.tv.data

import android.content.Context
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf

/** Small persisted preferences, readable as Compose state. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("zapp", Context.MODE_PRIVATE)

    // A brand-new install (nothing saved yet) starts in Cinema, lit in Brass. Anyone who has used the
    // app keeps what they have, and so do the screen tests.
    private val freshInstall = prefs.all.isEmpty() && android.os.Build.FINGERPRINT != "robolectric"

    private val previewState = mutableStateOf(prefs.getBoolean("preview", true))
    var preview: Boolean
        get() = previewState.value
        set(value) {
            previewState.value = value
            prefs.edit().putBoolean("preview", value).apply()
        }

    /** Hours between automatic guide updates; 0 turns them off. Defaults from the 0.2 on/off switch. */
    private val guideHoursState = mutableIntStateOf(
        if (prefs.contains("guideHours")) prefs.getInt("guideHours", 12)
        else if (prefs.getBoolean("autoGuide", true)) 12 else 0,
    )
    var guideHours: Int
        get() = guideHoursState.intValue
        set(value) {
            guideHoursState.intValue = value
            prefs.edit().putInt("guideHours", value).apply()
        }

    /** Countries whose backup guide fills in channels the playlist's own guide leaves empty. */
    private val guideCountriesState = mutableStateOf<Set<String>>(prefs.getStringSet("guideCountries", null)?.toSet() ?: setOf("UK"))
    var guideCountries: Set<String>
        get() = guideCountriesState.value
        set(value) {
            guideCountriesState.value = value
            prefs.edit().putStringSet("guideCountries", value).apply()
        }

    /** Your own backup guide links (kept encrypted: some have a key in them). */
    private val guideLinksState = mutableStateOf(secret("guideLinks").lines().filter { it.isNotBlank() })
    var guideLinks: List<String>
        get() = guideLinksState.value
        set(value) {
            guideLinksState.value = value
            setSecret("guideLinks", value.joinToString("\n"))
        }

    /** Which way of putting the guide together the stored one was made with (a new one is fetched when it changes). */
    var guideRules: Int
        get() = prefs.getInt("guideRules", 0)
        set(value) = prefs.edit().putInt("guideRules", value).apply()

    /** Live TV: the TV goes to a refresh rate that suits the channel (50 Hz for UK ones). */
    private val liveMatchRateState = mutableStateOf(prefs.getBoolean("liveMatchRate", true))
    var liveMatchRate: Boolean
        get() = liveMatchRateState.value
        set(value) {
            liveMatchRateState.value = value
            prefs.edit().putBoolean("liveMatchRate", value).apply()
        }

    /** Recently watched at the top of the channel lists. (What you last watched is remembered either way, to open on it.) */
    private val recentListState = mutableStateOf(prefs.getBoolean("recentList", true))
    var recentList: Boolean
        get() = recentListState.value
        set(value) {
            recentListState.value = value
            prefs.edit().putBoolean("recentList", value).apply()
        }

    /** Channel lists are loaded again once a day by themselves (event channels change their names daily). */
    private val dailyPlaylistsState = mutableStateOf(prefs.getBoolean("dailyPlaylists", true))
    var dailyPlaylists: Boolean
        get() = dailyPlaylistsState.value
        set(value) {
            dailyPlaylistsState.value = value
            prefs.edit().putBoolean("dailyPlaylists", value).apply()
        }

    /** Guide grid: show only programmes on right now (used from Stage 2). */
    private val showLiveNowOnlyState = mutableStateOf(prefs.getBoolean("guideLiveOnly", false))
    var guideLiveOnly: Boolean
        get() = showLiveNowOnlyState.value
        set(value) {
            showLiveNowOnlyState.value = value
            prefs.edit().putBoolean("guideLiveOnly", value).apply()
        }

    // ---------------------------------------------------------------- playback

    private fun stringState(key: String, default: String) = mutableStateOf(prefs.getString(key, default) ?: default)
    private fun intState(key: String, default: Int) = mutableIntStateOf(prefs.getInt(key, default))

    init {
        // 0.9.1: English became the preferred audio and subtitle language (unless one was chosen).
        if (!prefs.getBoolean("englishDefault091", false)) {
            val e = prefs.edit().putBoolean("englishDefault091", true)
            if (prefs.getString("audioLanguage", "").isNullOrEmpty()) e.putString("audioLanguage", "en")
            if (prefs.getString("subtitleLanguage", "").isNullOrEmpty()) e.putString("subtitleLanguage", "en")
            e.commit()
        }
    }

    private val audioLanguageState = stringState("audioLanguage", "en")
    /** Preferred audio language code, or "" for the TV's own language. */
    var audioLanguage: String
        get() = audioLanguageState.value
        set(value) {
            audioLanguageState.value = value
            prefs.edit().putString("audioLanguage", value).apply()
        }

    private val largeBufferState = mutableStateOf(prefs.getBoolean("largeBuffer", false))
    /** Bigger buffer for unsteady connections; takes effect the next time Zapp starts. */
    var largeBuffer: Boolean
        get() = largeBufferState.value
        set(value) {
            largeBufferState.value = value
            prefs.edit().putBoolean("largeBuffer", value).apply()
        }

    // ---------------------------------------------------------------- subtitles

    private val subtitlesOnState = mutableStateOf(prefs.getBoolean("subtitlesOn", false))
    /** Turn subtitles on automatically when a stream has them. */
    var subtitlesOn: Boolean
        get() = subtitlesOnState.value
        set(value) {
            subtitlesOnState.value = value
            prefs.edit().putBoolean("subtitlesOn", value).apply()
        }

    private val subtitleLanguageState = stringState("subtitleLanguage", "en")
    var subtitleLanguage: String
        get() = subtitleLanguageState.value
        set(value) {
            subtitleLanguageState.value = value
            prefs.edit().putString("subtitleLanguage", value).apply()
        }

    private val subtitleSizeState = intState("subtitleSize", 1)
    /** 0 small, 1 medium, 2 large, 3 extra large. */
    var subtitleSize: Int
        get() = subtitleSizeState.intValue
        set(value) {
            subtitleSizeState.intValue = value
            prefs.edit().putInt("subtitleSize", value).apply()
        }

    private val subtitleStyleState = intState("subtitleStyle", 0)
    /** 0 white with shadow, 1 white on dark box, 2 yellow with shadow. */
    var subtitleStyle: Int
        get() = subtitleStyleState.intValue
        set(value) {
            subtitleStyleState.intValue = value
            prefs.edit().putInt("subtitleStyle", value).apply()
        }

    private val subtitleRaisedState = mutableStateOf(prefs.getBoolean("subtitleRaised", false))
    var subtitleRaised: Boolean
        get() = subtitleRaisedState.value
        set(value) {
            subtitleRaisedState.value = value
            prefs.edit().putBoolean("subtitleRaised", value).apply()
        }

    // ---- subtitles for films and series (their own, separate from live TV)
    private val vodSubtitlesOnState = mutableStateOf(prefs.getBoolean("vodSubtitlesOn", true))
    /** Films and series: subtitles on when there are some in your language. */
    var vodSubtitlesOn: Boolean
        get() = vodSubtitlesOnState.value
        set(value) {
            vodSubtitlesOnState.value = value
            prefs.edit().putBoolean("vodSubtitlesOn", value).apply()
        }
    private val vodSubFontState = intState("vodSubFont", 0)
    /** 0 Default, 1 Sans, 2 Serif, 3 Condensed, 4 Typewriter. */
    var vodSubFont: Int
        get() = vodSubFontState.intValue
        set(value) { vodSubFontState.intValue = value; prefs.edit().putInt("vodSubFont", value).apply() }
    private val vodSubBoldState = mutableStateOf(prefs.getBoolean("vodSubBold", false))
    var vodSubBold: Boolean
        get() = vodSubBoldState.value
        set(value) { vodSubBoldState.value = value; prefs.edit().putBoolean("vodSubBold", value).apply() }
    private val vodSubStyleState = intState("vodSubStyle", 0)
    /** 0 drop shadow, 1 outline, 2 outline and shadow, 3 dark box, 4 plain. */
    var vodSubStyle: Int
        get() = vodSubStyleState.intValue
        set(value) { vodSubStyleState.intValue = value; prefs.edit().putInt("vodSubStyle", value).apply() }
    private val vodSubSizeState = intState("vodSubSize", prefs.getInt("subtitleSize", 1))
    /** 0 small, 1 medium, 2 large, 3 extra large. */
    var vodSubSize: Int
        get() = vodSubSizeState.intValue
        set(value) { vodSubSizeState.intValue = value; prefs.edit().putInt("vodSubSize", value).apply() }
    private val vodSubRaisedState = mutableStateOf(prefs.getBoolean("vodSubRaised", false))
    var vodSubRaised: Boolean
        get() = vodSubRaisedState.value
        set(value) { vodSubRaisedState.value = value; prefs.edit().putBoolean("vodSubRaised", value).apply() }

    /**
     * Incognito (this profile): while on, nothing is kept from what you watch, search or play. No Continue watching or
     * resume points, no watched marks from playing, no Your year totals, nothing sent to Simkl, Stremio, Nuvio or
     * your Axon account, no recent searches, channels, songs, remembered sources or subtitle timing.
     */
    var incognito: Boolean
        get() {
            accountTick.intValue
            return prefs.getBoolean(acct("incognito"), false)
        }
        set(value) {
            prefs.edit().putBoolean(acct("incognito"), value).apply()
            accountTick.intValue++
        }

    /** Subtitle timing per film or episode, in ms (positive: later). */
    fun subtitleOffset(videoId: String): Long =
        runCatching { org.json.JSONObject(prefs.getString("subOffsets", "{}") ?: "{}").optLong(videoId, 0) }.getOrDefault(0)
    fun setSubtitleOffset(videoId: String, ms: Long) {
        if (incognito) return
        val o = runCatching { org.json.JSONObject(prefs.getString("subOffsets", "{}") ?: "{}") }.getOrDefault(org.json.JSONObject())
        if (ms == 0L) o.remove(videoId) else o.put(videoId, ms)
        // Keep the last 200 titles.
        while (o.length() > 200) o.remove(o.keys().next())
        prefs.edit().putString("subOffsets", o.toString()).apply()
    }

    /** Subtitle speed per film or episode: 1.0 unless Auto sync found the subtitles run at another speed than the film. */
    fun subtitleRate(videoId: String): Double =
        runCatching { org.json.JSONObject(prefs.getString("subRates", "{}") ?: "{}").optDouble(videoId, 1.0) }.getOrDefault(1.0)
    fun setSubtitleRate(videoId: String, rate: Double) {
        if (incognito) return
        val o = runCatching { org.json.JSONObject(prefs.getString("subRates", "{}") ?: "{}") }.getOrDefault(org.json.JSONObject())
        if (rate == 1.0) o.remove(videoId) else o.put(videoId, rate)
        while (o.length() > 200) o.remove(o.keys().next())
        prefs.edit().putString("subRates", o.toString()).apply()
    }

    // ---------------------------------------------------------------- films and series

    private val autoPlayFirstState = mutableStateOf(
        // 0.9.0 turned autoplay on for everyone once; after that it's your choice.
        if (!prefs.getBoolean("autoplayOn090", false)) {
            prefs.edit().putBoolean("autoplayOn090", true).putBoolean("autoPlayFirst", true).apply()
            true
        } else {
            prefs.getBoolean("autoPlayFirst", true)
        },
    )
    /** Start the first suitable source straight away instead of showing the list. */
    private val trustedGroupsState = mutableStateOf(prefs.getBoolean("trustedGroups", true))
    /** Prefer releases from trusted groups and put known low-quality ones last. */
    var trustedGroups: Boolean
        get() = trustedGroupsState.value
        set(value) {
            trustedGroupsState.value = value
            prefs.edit().putBoolean("trustedGroups", value).apply()
        }

    private val formatAwareState = mutableStateOf(prefs.getBoolean("formatAware", true))
    /** Put sources in formats this box can't play (from the format check) at the bottom. */
    var formatAware: Boolean
        get() = formatAwareState.value
        set(value) {
            formatAwareState.value = value
            prefs.edit().putBoolean("formatAware", value).apply()
        }

    private val autoRetryState = mutableStateOf(prefs.getBoolean("autoRetry", true))
    /** When a version doesn't start (or stops), try the next one by itself. */
    var autoRetry: Boolean
        get() = autoRetryState.value
        set(value) {
            autoRetryState.value = value
            prefs.edit().putBoolean("autoRetry", value).apply()
        }

    var autoPlayFirst: Boolean
        get() = autoPlayFirstState.value
        set(value) {
            autoPlayFirstState.value = value
            prefs.edit().putBoolean("autoPlayFirst", value).apply()
        }

    private val welcomeSkippedState = mutableStateOf(prefs.getBoolean("welcomeSkipped", false))
    /** Chose "Only films and series" on the welcome screen (no playlist needed). */
    var welcomeSkipped: Boolean
        get() = welcomeSkippedState.value
        set(value) {
            welcomeSkippedState.value = value
            prefs.edit().putBoolean("welcomeSkipped", value).apply()
        }

    private val themeState = mutableStateOf(prefs.getString("theme", "aurora") ?: "aurora")
    /** Colour theme id (see Palettes). Applying it recolours the whole app at once. */
    var theme: String
        get() = themeState.value
        set(value) {
            themeState.value = value
            prefs.edit().putString("theme", value).apply()
            applyLook()
        }

    /** Your own theme's two main colours as they used to be kept: swatch numbers (see Palettes.Swatches). [themeParts] comes first. */
    var customColors: Pair<Int, Int>
        get() = customState.value
        set(value) {
            customState.value = value
            prefs.edit().putInt("custom1", value.first).putInt("custom2", value.second).apply()
            applyLook()
        }
    private val customState = mutableStateOf(prefs.getInt("custom1", 0) to prefs.getInt("custom2", 7))

    private val themePartsState = mutableStateOf(com.zapp.tv.ui.OwnTheme.read(prefs.getString("themeParts", null)))
    /** Your own theme: the parts you've chosen a colour for. The rest follow its two main colours (see OwnTheme). */
    var themeParts: Map<com.zapp.tv.ui.ThemePart, androidx.compose.ui.graphics.Color>
        get() = themePartsState.value
        set(value) {
            themePartsState.value = value
            prefs.edit().putString("themeParts", com.zapp.tv.ui.OwnTheme.write(value)).apply()
            applyLook()
        }

    /** You've made a theme of your own before. */
    val hasOwnTheme: Boolean get() = themeParts.isNotEmpty() || prefs.contains("custom1")

    /** Your own theme, whether or not it's the one in use. */
    fun ownPalette(): com.zapp.tv.ui.ZappPalette {
        val s = com.zapp.tv.ui.Palettes.Swatches
        return com.zapp.tv.ui.OwnTheme.of(themeParts, s[customColors.first.mod(s.size)], s[customColors.second.mod(s.size)])
    }

    private fun applyTheme() {
        val id = prefs.getString("theme", "aurora")
        com.zapp.tv.ui.ZappColors.palette = if (id == com.zapp.tv.ui.OwnTheme.ID) {
            ownPalette()
        } else {
            com.zapp.tv.ui.Palettes.byId(id)
        }
    }

    init {
        applyTheme()
    }

    /** Focus ring on cards: 0 thin, 1 medium, 2 thick. Each Look keeps its own (see [lookInt]). */
    var focusRing: Int
        get() = lookInt("focusRing")
        set(value) = setLook("focusRing", value)

    /** A soft pulsing glow around the focused card. Each Look keeps its own. */
    var focusGlow: Boolean
        get() = lookBool("focusGlow")
        set(value) = setLook("focusGlow", value)

    // ---- accounts belong to the profile in use (the first profile keeps the original keys)
    private val accountTick = mutableIntStateOf(0)

    /** The storage key for an account setting of the profile in use. */
    fun acct(key: String): String = if (profileId == 1L) key else "${key}_p$profileId"
    private fun acctString(key: String): String {
        accountTick.intValue
        return prefs.getString(acct(key), "") ?: ""
    }
    private fun setAcctString(key: String, value: String) {
        prefs.edit().putString(acct(key), value).apply()
        accountTick.intValue++
    }

    /** Email of this profile's Stremio account (blank when signed out). */
    var stremioUser: String
        get() = acctString("stremioUser")
        set(value) = setAcctString("stremioUser", value)

    var stremioLastSync: Long
        get() = prefs.getLong(acct("stremioLastSync"), 0)
        set(value) = prefs.edit().putLong(acct("stremioLastSync"), value).apply()

    /** Library: "all", "movie" or "series", and the sort ("added", "title", "year", "watched"). */
    var libraryTab: String
        get() = prefs.getString(acct("libraryTab"), "all") ?: "all"
        set(value) = prefs.edit().putString(acct("libraryTab"), value).apply()
    var librarySort: String
        get() = prefs.getString(acct("librarySort"), "added") ?: "added"
        set(value) = prefs.edit().putString(acct("librarySort"), value).apply()

    /** Music searches, newest first. */
    var musicSearches: List<String>
        get() = (prefs.getString(acct("musicSearches"), "") ?: "").split('\n').filter { it.isNotBlank() }
        set(value) = prefs.edit().putString(acct("musicSearches"), value.joinToString("\n")).apply()

    var recentSearches: List<String>
        get() = (prefs.getString(acct("recentSearches"), "") ?: "").split('\n').filter { it.isNotBlank() }
        set(value) = prefs.edit().putString(acct("recentSearches"), value.joinToString("\n")).apply()

    /** This profile's encrypted account secret (Stremio sign-in key and so on). */
    fun acctSecret(key: String): String {
        accountTick.intValue
        return secret(acct(key))
    }
    fun setAcctSecret(key: String, value: String) {
        setSecret(acct(key), value)
        accountTick.intValue++
    }

    // ---- account settings of a given profile (for work that must not follow a profile switch midway)
    private fun acctFor(profile: Long, key: String): String = if (profile == 1L) key else "${key}_p$profile"
    fun acctStrFor(profile: Long, key: String): String {
        accountTick.intValue
        return prefs.getString(acctFor(profile, key), "") ?: ""
    }
    fun setAcctStrFor(profile: Long, key: String, value: String) {
        prefs.edit().putString(acctFor(profile, key), value).apply()
        accountTick.intValue++
    }
    fun acctLongFor(profile: Long, key: String): Long {
        accountTick.intValue
        return prefs.getLong(acctFor(profile, key), 0)
    }
    fun setAcctLongFor(profile: Long, key: String, value: Long) {
        prefs.edit().putLong(acctFor(profile, key), value).apply()
        accountTick.intValue++
    }
    fun acctSecretFor(profile: Long, key: String): String {
        accountTick.intValue
        return secret(acctFor(profile, key))
    }

    /** Whether something is stored under [key], whether or not it can be read back. */
    fun acctStoredFor(profile: Long, key: String): Boolean = !prefs.getString(acctFor(profile, key), "").isNullOrEmpty()

    /**
     * Saves a renewed Axon sign-in to disk before returning. The renewal key works only once, so the new one has to be
     * safe before anything can close the app (an update does); apply() would write it a moment later in the background.
     */
    fun saveAxonSession(profile: Long, access: String, refresh: String, expiresAt: Long) {
        prefs.edit()
            .putString(acctFor(profile, "axonAccess"), Secrets.encrypt(access) ?: "")
            .putString(acctFor(profile, "axonRefresh"), Secrets.encrypt(refresh) ?: "")
            .putLong(acctFor(profile, "axonExpires"), expiresAt)
            .commit()
        accountTick.intValue++
    }
    fun setAcctSecretFor(profile: Long, key: String, value: String) {
        setSecret(acctFor(profile, key), value)
        accountTick.intValue++
    }

    /** A random id for this install, sent with Nuvio sync changes so they can be told apart from other devices'. */
    val installId: String
        get() = prefs.getString("installId", null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString("installId", it).apply()
        }

    private val artGlowState = mutableStateOf(prefs.getBoolean("artGlow", true))
    /** Tint the background glow with the colour of the title you're on. */
    var artGlow: Boolean
        get() = artGlowState.value
        set(value) {
            artGlowState.value = value
            prefs.edit().putBoolean("artGlow", value).apply()
            com.zapp.tv.ui.FocusStyle.artGlow = value
        }

    private val speedMeterState = mutableStateOf(prefs.getBoolean("speedMeter", false))
    /** A small readout of how smoothly the screen is drawing (frames, slow frames, the slowest). */
    var speedMeter: Boolean
        get() = speedMeterState.value
        set(value) {
            speedMeterState.value = value
            prefs.edit().putBoolean("speedMeter", value).apply()
        }

    private val performanceModeState = mutableStateOf(prefs.getBoolean("performanceMode", false))
    /**
     * Performance mode: the always-moving effects off (glows, blurs, drifting artwork, snow, colour
     * washes, image fades), for slower TV boxes. Takes effect at once; image fades after a restart.
     */
    var performanceMode: Boolean
        get() = performanceModeState.value
        set(value) {
            performanceModeState.value = value
            prefs.edit().putBoolean("performanceMode", value).apply()
            com.zapp.tv.ui.FocusStyle.lite = value
        }

    private val driftState = mutableStateOf(prefs.getBoolean("drift", true))
    /** Slow zoom and pan on artwork. */
    var drift: Boolean
        get() = driftState.value
        set(value) {
            driftState.value = value
            prefs.edit().putBoolean("drift", value).apply()
            com.zapp.tv.ui.FocusStyle.drift = value
        }

    private val screensaverState = mutableIntStateOf(prefs.getInt("screensaverMinutes", 5))
    /** Minutes with nothing pressed before the screensaver shows (0: never). */
    var screensaverMinutes: Int
        get() = screensaverState.intValue
        set(value) {
            screensaverState.intValue = value
            prefs.edit().putInt("screensaverMinutes", value).apply()
        }

    private val trailerDelayState = mutableIntStateOf(prefs.getInt("trailerDelay", 4))
    /** Seconds before a trailer starts: 2, 4, 8 or 15. */
    var trailerDelay: Int
        get() = trailerDelayState.intValue
        set(value) {
            trailerDelayState.intValue = value
            prefs.edit().putInt("trailerDelay", value).apply()
            com.zapp.tv.ui.FocusStyle.trailerDelay = value
        }

    private val detailTrailerDelayState = mutableIntStateOf(prefs.getInt("detailTrailerDelay", prefs.getInt("trailerDelay", 4)))
    /** Seconds before a trailer starts on a details page. */
    var detailTrailerDelay: Int
        get() = detailTrailerDelayState.intValue
        set(value) {
            detailTrailerDelayState.intValue = value
            prefs.edit().putInt("detailTrailerDelay", value).apply()
            com.zapp.tv.ui.FocusStyle.detailTrailerDelay = value
        }

    private val trailerSoundState = mutableStateOf(prefs.getBoolean("trailerSound", false))
    var trailerSound: Boolean
        get() = trailerSoundState.value
        set(value) {
            trailerSoundState.value = value
            prefs.edit().putBoolean("trailerSound", value).apply()
            com.zapp.tv.ui.FocusStyle.trailerSound = value
        }

    private val kidsLimitTick = mutableIntStateOf(0)

    /** A kids profile's age limit: 0 up to U, 1 up to PG, 2 up to 12. */
    fun kidsLimit(profileId: Long): Int {
        kidsLimitTick.intValue
        return prefs.getInt("kidsLimit:$profileId", 1)
    }

    fun setKidsLimit(profileId: Long, value: Int) {
        prefs.edit().putInt("kidsLimit:$profileId", value.coerceIn(0, 2)).apply()
        kidsLimitTick.intValue++
    }

    /** Discover: films (0), series (1) or both (2). */
    var discoverKind: Int
        get() = prefs.getInt("discoverKind", 0)
        set(value) = prefs.edit().putInt("discoverKind", value).apply()

    private val seekrOnState = mutableStateOf(prefs.getBoolean("seekrOn", true))

    /** Seek-bar pictures from Seekr (when there's a key). */
    var seekrOn: Boolean
        get() = seekrOnState.value
        set(value) { seekrOnState.value = value; prefs.edit().putBoolean("seekrOn", value).apply() }

    private val searchCinemetaState = mutableStateOf(prefs.getBoolean("searchCinemetaOnly", true))
    /** Search asks only Cinemeta for films and series (quickest), not every add-on. */
    var searchCinemetaOnly: Boolean
        get() = searchCinemetaState.value
        set(value) { searchCinemetaState.value = value; prefs.edit().putBoolean("searchCinemetaOnly", value).apply() }

    private val hideSidebarState = mutableStateOf(prefs.getBoolean("hideSidebar", false))
    /** The sidebar rests off screen until Left is pressed (so the pages have its room too). */
    var hideSidebar: Boolean
        get() = hideSidebarState.value
        set(value) { hideSidebarState.value = value; prefs.edit().putBoolean("hideSidebar", value).apply() }

    /** Shows what the trailer player is doing in the corner (picture size, decoder, dropped frames, buffering). */
    var trailerDiagnostics: Boolean
        get() = com.zapp.tv.ui.TrailerDiagnostics.enabled
        set(value) {
            com.zapp.tv.ui.TrailerDiagnostics.enabled = value
            prefs.edit().putBoolean("trailerDiagnostics", value).apply()
        }

    private val trailerQualityState = mutableIntStateOf(prefs.getInt("trailerQuality", if (prefs.getBoolean("trailerBest", true)) 2 else 0))
    /** Trailer picture: 0 up to 1080p, 1 up to 1440p, 2 up to 4K (each only where this TV can play it). */
    var trailerQuality: Int
        get() = trailerQualityState.intValue
        set(value) {
            trailerQualityState.intValue = value
            prefs.edit().putInt("trailerQuality", value).putBoolean("trailerBest", value > 0).apply()
            com.zapp.tv.ui.FocusStyle.trailerQuality = value
            com.zapp.tv.ui.FocusStyle.trailerBest = value > 0
        }

    private val trailerBestState = mutableStateOf(prefs.getBoolean("trailerBest", true))
    /** Trailers in the best quality YouTube has (up to 4K); off lets YouTube choose for the screen. */
    var trailerBest: Boolean
        get() = trailerBestState.value
        set(value) {
            trailerBestState.value = value
            prefs.edit().putBoolean("trailerBest", value).apply()
            com.zapp.tv.ui.FocusStyle.trailerBest = value
        }

    private val prepareLinksState = mutableStateOf(prefs.getBoolean("prepareLinks", true))
    /** From a details page, get the autoplay source's debrid link ready in advance. */
    var prepareLinks: Boolean
        get() = prepareLinksState.value
        set(value) {
            prepareLinksState.value = value
            prefs.edit().putBoolean("prepareLinks", value).apply()
        }

    private val ytMusicOnState = mutableStateOf(prefs.getBoolean("ytMusicOn", true))
    /** YouTube Music built into Music (search and play). */
    var ytMusicOn: Boolean
        get() = ytMusicOnState.value
        set(value) {
            ytMusicOnState.value = value
            prefs.edit().putBoolean("ytMusicOn", value).apply()
        }

    private val musicVideosState = mutableIntStateOf(prefs.getInt("musicVideos", 2))
    /** Music videos behind Music: 0 off, 1 the song's own video behind Now Playing, 2 that and artist clips too. */
    var musicVideos: Int
        get() = musicVideosState.intValue
        set(value) {
            musicVideosState.intValue = value
            prefs.edit().putInt("musicVideos", value).apply()
        }

    /** The button on Now Playing: off hides every background video there, whatever "Music videos" is set to. */
    private val musicVideoOnState = mutableStateOf(prefs.getBoolean("musicVideoOn", true))
    var musicVideoOn: Boolean
        get() = musicVideoOnState.value
        set(value) {
            musicVideoOnState.value = value
            prefs.edit().putBoolean("musicVideoOn", value).apply()
        }

    private val musicVideoQualityState = mutableIntStateOf(prefs.getInt("musicVideoQuality", 0))
    /** Picture quality of music videos behind Music: 0 light (Apple previews, small YouTube), 1 sharp (YouTube 720p), 2 sharpest (YouTube 1080p). */
    var musicVideoQuality: Int
        get() = musicVideoQualityState.intValue
        set(value) {
            musicVideoQualityState.intValue = value
            prefs.edit().putInt("musicVideoQuality", value).apply()
        }

    private val musicCrossfadeState = mutableIntStateOf(prefs.getInt("musicCrossfade", 0))
    /** Seconds the end of one song in Music overlaps the start of the next; 0 is off. */
    var musicCrossfade: Int
        get() = musicCrossfadeState.intValue
        set(value) {
            musicCrossfadeState.intValue = value
            prefs.edit().putInt("musicCrossfade", value).apply()
        }

    /** Music Home rows this profile has hidden (their ids, with commas between). */
    var musicHiddenRows: String
        get() = prefs.getString(acct("musicHiddenRows"), "") ?: ""
        set(value) { prefs.edit().putString(acct("musicHiddenRows"), value).apply() }

    /** The songs played in one month ([ym] is like 2026-12), this profile, as JSON (for Music Wrapped). */
    fun musicPlays(ym: String): String = prefs.getString(acct("musicPlays_$ym"), "") ?: ""
    fun setMusicPlays(ym: String, json: String) { prefs.edit().putString(acct("musicPlays_$ym"), json).apply() }

    private val warmStreamState = mutableStateOf(prefs.getBoolean("warmStream", true))
    /** With a link prepared, load the first few seconds of the video too, so Play shows the picture at once. */
    var warmStream: Boolean
        get() = warmStreamState.value
        set(value) {
            warmStreamState.value = value
            prefs.edit().putBoolean("warmStream", value).apply()
        }

    private val debridFirstState = mutableStateOf(prefs.getString("debridFirst", "") ?: "")
    /** The debrid service tried first ("rd", "ad", "pm", "tb"); blank: the usual order. */
    var debridFirst: String
        get() = debridFirstState.value
        set(value) {
            debridFirstState.value = value
            prefs.edit().putString("debridFirst", value).apply()
        }

    private val libraryCollectionsState = mutableStateOf(prefs.getBoolean("libraryCollections", true))
    /** Library shows a Collections tab (franchises of films you've saved or watched). */
    var libraryCollections: Boolean
        get() = libraryCollectionsState.value
        set(value) { libraryCollectionsState.value = value; prefs.edit().putBoolean("libraryCollections", value).apply() }

    private val themeMusicState = mutableStateOf(prefs.getBoolean("themeMusic", true))
    /** Collections play their theme tune quietly. */
    var themeMusic: Boolean
        get() = themeMusicState.value
        set(value) { themeMusicState.value = value; prefs.edit().putBoolean("themeMusic", value).apply() }
    private val themeVolumeState = mutableIntStateOf(prefs.getInt("themeVolume", 30))
    /** 10 to 60 (percent). */
    var themeVolume: Int
        get() = themeVolumeState.intValue
        set(value) { themeVolumeState.intValue = value; prefs.edit().putInt("themeVolume", value).apply() }

    /** The version that last ran here (to show "What's new" once after an update). */
    var lastVersionSeen: String
        get() = prefs.getString("lastVersionSeen", "") ?: ""
        set(value) { prefs.edit().putString("lastVersionSeen", value).apply() }

    /** Theme tunes you chose for collections (JSON: id → title, artist, url, source). */
    var themeChoices: String
        get() = prefs.getString("themeChoices", "") ?: ""
        set(value) { prefs.edit().putString("themeChoices", value).apply() }
    /** Collections page: shelf order and which are hidden (JSON), pinned and removed collections. */
    var collectionLayout: String
        get() = prefs.getString(acct("collectionLayout"), "") ?: ""
        set(value) { prefs.edit().putString(acct("collectionLayout"), value).apply() }
    var pinnedCollections: String
        get() = prefs.getString(acct("pinnedCollections"), "") ?: ""
        set(value) { prefs.edit().putString(acct("pinnedCollections"), value).apply() }
    var removedCollections: String
        get() = prefs.getString(acct("removedCollections"), "") ?: ""
        set(value) { prefs.edit().putString(acct("removedCollections"), value).apply() }

    private val showFpsState = mutableStateOf(prefs.getBoolean("showFps", false))
    /** A small frames-per-second counter at the top of the screen. */
    var showFps: Boolean
        get() = showFpsState.value
        set(value) { showFpsState.value = value; prefs.edit().putBoolean("showFps", value).apply() }

    /** New settings you've already looked at (titles, one per line). */
    var seenSettings: String
        get() = prefs.getString("seenSettings", "") ?: ""
        set(value) { prefs.edit().putString("seenSettings", value).apply() }

    /** The catalogue of collections found on TMDB (JSON, shared by all profiles), and when it was made. */
    var collectionCatalogue: String
        get() = prefs.getString("collectionCatalogue", "") ?: ""
        set(value) { prefs.edit().putString("collectionCatalogue", value).apply() }
    var collectionCatalogueAt: Long
        get() = prefs.getLong("collectionCatalogueAt", 0L)
        set(value) { prefs.edit().putLong("collectionCatalogueAt", value).apply() }

    /** Your Dislike / Like / Love ratings, this profile (JSON). */
    var ratingsJson: String
        get() = prefs.getString(acct("ratings"), "") ?: ""
        set(value) { prefs.edit().putString(acct("ratings"), value).apply() }

    /** Titles this profile hasn't seen, hidden from "Rate films and series" for good (ids). */
    var rateHiddenIds: Set<String>
        get() = (prefs.getString(acct("rateHidden"), "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()
        set(value) { prefs.edit().putString(acct("rateHidden"), value.joinToString("\n")).apply() }

    /** Films and series seasons already asked "How was it?" at the end, this profile (a film's id, or "id:sN"). */
    var rateAskedKeys: Set<String>
        get() = (prefs.getString(acct("rateAsked"), "") ?: "").split('\n').filter { it.isNotBlank() }.toSet()
        set(value) { prefs.edit().putString(acct("rateAsked"), value.joinToString("\n")).apply() }

    /** Teams this profile follows (JSON). */
    /** Public lists (MDBList, Trakt) added to Home, this profile. */
    var homeListsJson: String
        get() = prefs.getString(acct("homeLists"), "") ?: ""
        set(value) { prefs.edit().putString(acct("homeLists"), value).apply(); accountTick.intValue++ }

    /** Songs played lately in Music, this profile (newest first). */
    var musicHistoryJson: String
        get() = prefs.getString(acct("musicHistory"), "") ?: ""
        // Saved quietly: it changes every time a song starts, and must not redraw (and unfocus) the page.
        set(value) { prefs.edit().putString(acct("musicHistory"), value).apply() }

    /** Your music library in Axon (liked songs, saved albums and so on), this profile. */
    var musicLibraryJson: String
        get() = prefs.getString(acct("musicLibrary"), "") ?: ""
        set(value) { prefs.edit().putString(acct("musicLibrary"), value).apply() }

    var sportsLeagues: String
        get() = prefs.getString(acct("sportsLeagues"), "") ?: ""
        set(value) { prefs.edit().putString(acct("sportsLeagues"), value).apply(); accountTick.intValue++ }

    /** Fight sports this profile follows (ids from [Sports.FIGHT_SPORTS], comma separated). */
    var sportsFights: String
        get() = prefs.getString(acct("sportsFights"), "") ?: ""
        set(value) { prefs.edit().putString(acct("sportsFights"), value).apply(); accountTick.intValue++ }

    /** The sports services this profile has (names from [UkServices.ALL], comma separated). */
    var sportsServices: String
        get() = prefs.getString(acct("sportsServices"), "") ?: ""
        set(value) { prefs.edit().putString(acct("sportsServices"), value).apply(); accountTick.intValue++ }

    var sportsTeamsJson: String
        get() = prefs.getString(acct("sportsTeams"), "") ?: ""
        set(value) { prefs.edit().putString(acct("sportsTeams"), value).apply(); accountTick.intValue++ }

    private val postPlaySuggestState = mutableStateOf(prefs.getBoolean("postPlaySuggest", true))
    /** When a film (or the latest episode) ends: shrink it and suggest something to watch next. */
    var postPlaySuggest: Boolean
        get() = postPlaySuggestState.value
        set(value) { postPlaySuggestState.value = value; prefs.edit().putBoolean("postPlaySuggest", value).apply() }

    private val catchupEarlyState = androidx.compose.runtime.mutableIntStateOf(prefs.getInt("catchupEarly", 2))
    /** Minutes a replay starts before the guide says the programme does (guides are often a little out). */
    var catchupEarly: Int
        get() = catchupEarlyState.intValue
        set(value) { catchupEarlyState.intValue = value; prefs.edit().putInt("catchupEarly", value).apply() }

    private val catchupLateState = androidx.compose.runtime.mutableIntStateOf(prefs.getInt("catchupLate", 5))
    /** Minutes a replay carries on after the guide says the programme ends (programmes often overrun). */
    var catchupLate: Int
        get() = catchupLateState.intValue
        set(value) { catchupLateState.intValue = value; prefs.edit().putInt("catchupLate", value).apply() }

    private val liveRewindState = mutableStateOf(prefs.getBoolean("liveRewind", true))
    /** Keep the last five minutes of the channel you're watching, to pause and rewind. */
    var liveRewind: Boolean
        get() = liveRewindState.value
        set(value) { liveRewindState.value = value; prefs.edit().putBoolean("liveRewind", value).apply() }

    private val frameRateModeState = mutableIntStateOf(prefs.getInt("frameRateMode", if (prefs.getBoolean("matchFrameRate", true)) 2 else 0))
    /** Frame rate matching: 0 off, 1 at the start, 2 at the start and back when you stop. */
    var frameRateMode: Int
        get() = frameRateModeState.intValue
        set(value) {
            frameRateModeState.intValue = value
            prefs.edit().putInt("frameRateMode", value).putBoolean("matchFrameRate", value != 0).apply()
        }
    /** Switch the TV to the video's frame rate (no judder). */
    var matchFrameRate: Boolean
        get() = frameRateMode != 0
        set(value) { frameRateMode = if (value) 2 else 0 }

    private val convertProfile7State = mutableStateOf(prefs.getBoolean("convertProfile7", true))
    /** Dolby Vision profile 7 (Blu-ray remuxes) played as profile 8.1, which boxes can decode. */
    var convertProfile7: Boolean
        get() = convertProfile7State.value
        set(value) {
            convertProfile7State.value = value
            prefs.edit().putBoolean("convertProfile7", value).apply()
        }

    private val doubleRatesState = mutableStateOf(prefs.getBoolean("doubleRates", true))
    /** Frame rate matching: 25 and 30 fps films on 50 and 60 Hz (each frame twice), 24 on 48 where offered. */
    var doubleRates: Boolean
        get() = doubleRatesState.value
        set(value) {
            doubleRatesState.value = value
            prefs.edit().putBoolean("doubleRates", value).apply()
        }

    private val matchResolutionState = mutableStateOf(prefs.getBoolean("matchResolution", false))
    /** Switch the TV to the video's resolution while playing. */
    var matchResolution: Boolean
        get() = matchResolutionState.value
        set(value) {
            matchResolutionState.value = value
            prefs.edit().putBoolean("matchResolution", value).apply()
        }

    // ---- Settings, Playback, Advanced: experimental (all off, except the frame rate hint, which follows Match frame rate)

    // Until it's switched by hand it follows Match frame rate: that already measures the film's rate before it starts, so
    // telling the decoder costs nothing. (With matching off it would add a wait of its own, so it stays off.)
    private val frameRateHintState = mutableStateOf<Boolean?>(if (prefs.contains("frameRateHint")) prefs.getBoolean("frameRateHint", false) else null)
    /** Tell the video decoder the measured frame rate when the file itself states none. */
    var frameRateHint: Boolean
        get() = frameRateHintState.value ?: (frameRateMode != 0)
        set(value) {
            frameRateHintState.value = value
            prefs.edit().putBoolean("frameRateHint", value).apply()
        }

    private val syncCodecState = mutableStateOf(prefs.getBoolean("syncCodec", false))
    /** Feed the video decoder one frame at a time (synchronous MediaCodec) instead of in the background. */
    var syncCodec: Boolean
        get() = syncCodecState.value
        set(value) {
            syncCodecState.value = value
            prefs.edit().putBoolean("syncCodec", value).apply()
        }

    private val tunneledPlaybackState = mutableStateOf(prefs.getBoolean("tunneledPlayback", false))
    /** Tunneled playback for films: the box times the video and sound together. */
    var tunneledPlayback: Boolean
        get() = tunneledPlaybackState.value
        set(value) {
            tunneledPlaybackState.value = value
            prefs.edit().putBoolean("tunneledPlayback", value).apply()
        }

    private val handsOffRefreshState = mutableStateOf(prefs.getBoolean("handsOffRefresh", false))
    /** Stop Android asking for its own refresh rate during a film (only Match frame rate decides). */
    var handsOffRefresh: Boolean
        get() = handsOffRefreshState.value
        set(value) {
            handsOffRefreshState.value = value
            prefs.edit().putBoolean("handsOffRefresh", value).apply()
        }

    private val dvAsHdr10State = mutableStateOf(prefs.getBoolean("dvAsHdr10", false))
    /** Play Dolby Vision profile 8.1 as the HDR10 picture underneath (the decoder for plain HEVC, not Dolby Vision). */
    var dvAsHdr10: Boolean
        get() = dvAsHdr10State.value
        set(value) {
            dvAsHdr10State.value = value
            prefs.edit().putBoolean("dvAsHdr10", value).apply()
        }

    private val dvKeepRefreshState = mutableStateOf(prefs.getBoolean("dvKeepRefresh", false))
    /** Dolby Vision films play at the TV's normal refresh rate (no switching for them). */
    var dvKeepRefresh: Boolean
        get() = dvKeepRefreshState.value
        set(value) {
            dvKeepRefreshState.value = value
            prefs.edit().putBoolean("dvKeepRefresh", value).apply()
        }

    private val upNextSoonDaysState = mutableIntStateOf(prefs.getInt("upNextSoonDays", 30))
    /** Up next: how far ahead episodes not out yet are shown (with their date). 0: none. */
    var upNextSoonDays: Int
        get() = upNextSoonDaysState.intValue
        set(value) {
            upNextSoonDaysState.intValue = value
            prefs.edit().putInt("upNextSoonDays", value).apply()
        }

    private val trueBlackBarsState = mutableStateOf(prefs.getBoolean("trueBlackBars", true))
    /** Films and episodes: leave the bars around the picture unpainted, so Dolby Vision and HDR keep them truly black. */
    var trueBlackBars: Boolean
        get() = trueBlackBarsState.value
        set(value) {
            trueBlackBarsState.value = value
            prefs.edit().putBoolean("trueBlackBars", value).apply()
        }

    private val startupSoundState = mutableStateOf(prefs.getBoolean("startupSound", true))
    /** A short chime when Zapp opens. */
    var startupSound: Boolean
        get() = startupSoundState.value
        set(value) {
            startupSoundState.value = value
            prefs.edit().putBoolean("startupSound", value).apply()
        }

    private val sameSourceState = mutableStateOf(prefs.getBoolean("sameSource", true))
    /** Resuming (or the next episode) tries the source you used last time first. */
    var sameSource: Boolean
        get() = sameSourceState.value
        set(value) {
            sameSourceState.value = value
            prefs.edit().putBoolean("sameSource", value).apply()
        }

    /** The last source per title, as JSON (per profile). */
    var lastSourcesJson: String
        get() = prefs.getString(acct("lastSources"), "") ?: ""
        set(value) = prefs.edit().putString(acct("lastSources"), value).apply()

    private val skipIntroState = mutableIntStateOf(prefs.getInt("skipIntro", 1))
    /** Intros: 0 leave, 1 show a Skip button, 2 skip by themselves. */
    var skipIntro: Int
        get() = skipIntroState.intValue
        set(value) {
            skipIntroState.intValue = value
            prefs.edit().putInt("skipIntro", value).apply()
        }

    private val skipRecapState = mutableIntStateOf(prefs.getInt("skipRecap", 1))
    /** Recaps: 0 leave, 1 show a Skip button, 2 skip by themselves. */
    var skipRecap: Int
        get() = skipRecapState.intValue
        set(value) {
            skipRecapState.intValue = value
            prefs.edit().putInt("skipRecap", value).apply()
        }

    private val trailersState = mutableStateOf(prefs.getBoolean("trailers", true))
    /** Muted trailers behind the header on Home and details. */
    var trailers: Boolean
        get() = trailersState.value
        set(value) {
            trailersState.value = value
            prefs.edit().putBoolean("trailers", value).apply()
            com.zapp.tv.ui.FocusStyle.trailers = value
        }

    private fun ringWidthFor(v: Int) = when (v) { 0 -> 1.5f; 2 -> 3.5f; else -> 2.5f }

    // ---- the look (Appearance)
    private val trueBlackState = mutableStateOf(prefs.getBoolean("trueBlack", false))
    var trueBlack: Boolean
        get() = trueBlackState.value
        set(value) { trueBlackState.value = value; prefs.edit().putBoolean("trueBlack", value).apply(); com.zapp.tv.ui.FocusStyle.trueBlack = value }
    private val titleFontState = mutableIntStateOf(prefs.getInt("titleFont", 0))
    var titleFont: Int
        get() = titleFontState.intValue
        set(value) { titleFontState.intValue = value; prefs.edit().putInt("titleFont", value).apply(); com.zapp.tv.ui.FocusStyle.titleFont = value }
    /** Card corners: 0 rounded, 1 square, 2 rounded with a border. Each Look keeps its own. */
    var cardStyle: Int
        get() = lookInt("cardStyle")
        set(value) = setLook("cardStyle", value)
    /** Names under posters. Each Look keeps its own. */
    var cardTitles: Boolean
        get() = lookBool("cardTitles")
        set(value) = setLook("cardTitles", value)
    private val cardGapState = mutableIntStateOf(prefs.getInt("cardGap", 1))
    /** Space between posters in rows: 0 tight, 1 normal, 2 roomy, 3 wide. */
    var cardGap: Int
        get() = cardGapState.intValue
        set(value) { cardGapState.intValue = value; prefs.edit().putInt("cardGap", value).apply(); com.zapp.tv.ui.FocusStyle.cardGap = value }
    /** Glossy cards. Each Look keeps its own (Cinema's is on, Bold's and Adaptive art's off to start). */
    var gloss: Boolean
        get() = lookBool("gloss")
        set(value) = setLook("gloss", value)
    /** Gloss style: 0 soft, 1 glass edge, 2 sheen (a streak of light across the card you land on). */
    var glossStyle: Int
        get() = lookInt("glossStyle")
        set(value) = setLook("glossStyle", value)
    /** Gloss strength: 0 subtle, 1 normal, 2 strong. */
    var glossStrength: Int
        get() = lookInt("glossStrength")
        set(value) = setLook("glossStrength", value)
    /** The card you're on rises with a soft shadow under it. */
    var cardLift: Boolean
        get() = lookBool("cardLift")
        set(value) = setLook("cardLift", value)
    /** The other cards dim a little while you're on one. */
    var spotlight: Boolean
        get() = lookBool("spotlight")
        set(value) = setLook("spotlight", value)
    /** How much the card you're on grows: 0 none, 1 small, 2 large. */
    var focusZoom: Int
        get() = lookInt("focusZoom")
        set(value) = setLook("focusZoom", value)
    /** A faint film grain over posters and cards. */
    var filmGrain: Boolean
        get() = lookBool("filmGrain")
        set(value) = setLook("filmGrain", value)

    private val cleanPostersState = mutableStateOf(prefs.getBoolean("cleanPosters", true))
    /** Every film and series with an IMDb id shows its plain poster, not an add-on's (some print ratings or labels on theirs). */
    var cleanPosters: Boolean
        get() = cleanPostersState.value
        set(value) { cleanPostersState.value = value; prefs.edit().putBoolean("cleanPosters", value).apply(); com.zapp.tv.ui.FocusStyle.cleanPosters = value }
    private val posterPatternOnState = mutableStateOf(prefs.getBoolean("posterPatternOn", true))
    /** Posters come from [posterPattern] (Better Posters by default) for every title with an IMDb number. */
    var posterPatternOn: Boolean
        get() = posterPatternOnState.value
        set(value) {
            posterPatternOnState.value = value
            prefs.edit().putBoolean("posterPatternOn", value).apply()
            com.zapp.tv.ui.FocusStyle.posterPattern = if (value) posterPattern else ""
        }
    private val posterPatternState = mutableStateOf(PosterPattern.orDefault(prefs.getString("posterPattern", null)))
    /** The poster link, with {imdb_id} where the number goes. Empty or unusable means the default. */
    var posterPattern: String
        get() = posterPatternState.value
        set(value) {
            val v = PosterPattern.orDefault(value)
            posterPatternState.value = v
            prefs.edit().putString("posterPattern", v).apply()
            com.zapp.tv.ui.FocusStyle.posterPattern = if (posterPatternOn) v else ""
        }
    private val seasonalTouchesState = mutableStateOf(prefs.getBoolean("seasonalTouches", true))
    /** Snow, a warm glow and gold edges on the seasonal row (Christmas and other times of year). */
    var seasonalTouches: Boolean
        get() = seasonalTouchesState.value
        set(value) { seasonalTouchesState.value = value; prefs.edit().putBoolean("seasonalTouches", value).apply() }
    private val spoilerShieldState = mutableStateOf(prefs.getBoolean("spoilerShield", false))
    /** Blurs the pictures and hides the stories of episodes you haven't watched yet. */
    var spoilerShield: Boolean
        get() = spoilerShieldState.value
        set(value) { spoilerShieldState.value = value; prefs.edit().putBoolean("spoilerShield", value).apply() }
    private val glowLevelState = mutableIntStateOf(prefs.getInt("glowLevel", 1))
    var glowLevel: Int
        get() = glowLevelState.intValue
        set(value) { glowLevelState.intValue = value; prefs.edit().putInt("glowLevel", value).apply(); com.zapp.tv.ui.FocusStyle.glowLevel = value }

    /** Puts every saved appearance setting into effect (the Look is laid over them afterwards). */
    private fun loadAppearance() {
        com.zapp.tv.ui.FocusStyle.artGlow = prefs.getBoolean("artGlow", true)
        com.zapp.tv.ui.FocusStyle.trailers = prefs.getBoolean("trailers", true)
        com.zapp.tv.ui.FocusStyle.drift = prefs.getBoolean("drift", true)
        com.zapp.tv.ui.FocusStyle.lite = prefs.getBoolean("performanceMode", false)
        com.zapp.tv.ui.FocusStyle.trailerDelay = prefs.getInt("trailerDelay", 4)
        com.zapp.tv.ui.FocusStyle.detailTrailerDelay = prefs.getInt("detailTrailerDelay", prefs.getInt("trailerDelay", 4))
        com.zapp.tv.ui.FocusStyle.trailerSound = prefs.getBoolean("trailerSound", false)
        com.zapp.tv.ui.TrailerDiagnostics.enabled = prefs.getBoolean("trailerDiagnostics", false)
        com.zapp.tv.ui.FocusStyle.trailerBest = prefs.getBoolean("trailerBest", true)
        com.zapp.tv.ui.FocusStyle.trailerQuality = trailerQuality
        com.zapp.tv.ui.FocusStyle.trueBlack = prefs.getBoolean("trueBlack", false)
        com.zapp.tv.ui.FocusStyle.titleFont = prefs.getInt("titleFont", 0)
        com.zapp.tv.ui.FocusStyle.cardGap = prefs.getInt("cardGap", 1)
        com.zapp.tv.ui.FocusStyle.glowLevel = prefs.getInt("glowLevel", 1)
        com.zapp.tv.ui.FocusStyle.cleanPosters = prefs.getBoolean("cleanPosters", true)
        com.zapp.tv.ui.FocusStyle.posterPattern =
            if (prefs.getBoolean("posterPatternOn", true)) PosterPattern.orDefault(prefs.getString("posterPattern", null)) else ""
    }

    private val lookIdState = mutableStateOf(prefs.getString("look", null) ?: if (freshInstall) "cinema" else "axon")
    private val heroStyleState = mutableStateOf(prefs.getString("heroStyle", "auto") ?: "auto")
    private val detailStyleState = mutableStateOf(prefs.getString("detailStyle", "auto") ?: "auto")
    private val gradientState = mutableStateOf(prefs.getString("lookGradient", "aurora") ?: "aurora")
    private val brightnessState = mutableIntStateOf(prefs.getInt("pageBrightness", 100))
    private val cinemaToneState = mutableStateOf(prefs.getString("cinemaTone", null) ?: if (freshInstall) "brass" else "gold")

    private val cinemaDeepState = mutableStateOf(prefs.getBoolean("cinemaDeep", false))

    init {
        // Saved at once, so later launches and updates keep it.
        if (freshInstall) prefs.edit().putString("look", "cinema").putString("cinemaTone", "brass").apply()
    }

    /** The Look: "axon" (today's style) or "cinema", "bold", "adaptive" (see ui/Look.kt). */
    var look: String
        get() = lookIdState.value
        set(value) {
            lookIdState.value = value
            prefs.edit().putString("look", value).apply()
            applyLook()
        }

    /** The Home header: "auto" (the Look's own) or a HeroStyle id. */
    var heroStyle: String
        get() = heroStyleState.value
        set(value) {
            heroStyleState.value = value
            prefs.edit().putString("heroStyle", value).apply()
            applyLook()
        }

    /** Adaptive art's background gradient: "aurora", "fade" or "wash" (see GradientStyle). */
    var lookGradient: String
        get() = gradientState.value
        set(value) {
            gradientState.value = value
            prefs.edit().putString("lookGradient", value).apply()
            applyLook()
        }

    /** The colour Cinema is lit in: "gold", "silver", "rose", "crimson", "emerald" or "sapphire" (see CinemaTone). */
    var cinemaTone: String
        get() = cinemaToneState.value
        set(value) {
            cinemaToneState.value = value
            prefs.edit().putString("cinemaTone", value).apply()
            applyLook()
        }

    /** Cinema's colour in its deep shade (richer and darker), instead of normal. */
    var cinemaDeep: Boolean
        get() = cinemaDeepState.value
        set(value) {
            cinemaDeepState.value = value
            prefs.edit().putBoolean("cinemaDeep", value).apply()
            applyLook()
        }

    /** Page brightness in percent, 40 to 100 in steps of 10: dims glows, artwork and Now Playing's colour. */
    var pageBrightness: Int
        get() = brightnessState.intValue
        set(value) {
            brightnessState.intValue = value.coerceIn(40, 100)
            prefs.edit().putInt("pageBrightness", brightnessState.intValue).apply()
            applyLook()
        }

    /** The details page layout: "auto" (the Look's own) or a DetailStyle id. */
    var detailStyle: String
        get() = detailStyleState.value
        set(value) {
            detailStyleState.value = value
            prefs.edit().putString("detailStyle", value).apply()
            applyLook()
        }

    // ---- card and focus settings: each Look keeps its own. Axon's are the original keys; the
    // others are "cinema.gloss" and so on, starting from that Look's own style until you change them.
    private val lookValues = androidx.compose.runtime.mutableStateMapOf<String, Any>()

    private fun lookKey(key: String): String = if (look == "axon") key else "$look.$key"

    /** Where each Look starts (Axon: how Axon has always been). */
    private fun lookDefault(key: String): Any {
        val l = look
        return when (key) {
            "focusRing" -> if (l == "bold") 2 else 1
            "focusGlow" -> l == "axon"
            "cardStyle" -> if (l == "cinema" || l == "bold") 1 else 0
            // Names under posters follow the setting you already had.
            "cardTitles" -> l != "axon" && prefs.getBoolean("cardTitles", false)
            "gloss" -> l == "axon" || l == "cinema"
            "glossStyle" -> 0
            "glossStrength" -> 1
            "cardLift" -> true
            "spotlight" -> false
            "focusZoom" -> 0
            "filmGrain" -> false
            else -> error(key)
        }
    }

    private fun lookInt(key: String): Int {
        val k = lookKey(key)
        return (lookValues[k] as? Int) ?: prefs.getInt(k, lookDefault(key) as Int)
    }

    private fun lookBool(key: String): Boolean {
        val k = lookKey(key)
        return (lookValues[k] as? Boolean) ?: prefs.getBoolean(k, lookDefault(key) as Boolean)
    }

    private fun setLook(key: String, value: Any) {
        val k = lookKey(key)
        lookValues[k] = value
        prefs.edit().apply { if (value is Int) putInt(k, value) else putBoolean(k, value as Boolean) }.apply()
        applyCards()
    }

    /** The Look's own card and focus settings into effect. */
    private fun applyCards() {
        val f = com.zapp.tv.ui.FocusStyle
        f.ringWidth = ringWidthFor(focusRing)
        f.glow = focusGlow
        f.cardStyle = cardStyle
        f.cardTitles = cardTitles
        f.gloss = gloss
        f.glossStyle = glossStyle
        f.glossStrength = glossStrength
        f.lift = cardLift
        f.spotlight = spotlight
        f.zoom = focusZoom
        f.grain = filmGrain
    }

    /**
     * The Look on top of your own colour theme and appearance settings. Those are put back first, so
     * choosing Axon again brings back every one of them exactly as you had them. Card and focus
     * settings are the Look's own.
     */
    private fun applyLook() {
        applyTheme()
        loadAppearance()
        com.zapp.tv.ui.LookState.apply(com.zapp.tv.ui.Look.byId(look), com.zapp.tv.ui.HeroStyle.byId(heroStyle), com.zapp.tv.ui.DetailStyle.byId(detailStyle), com.zapp.tv.ui.GradientStyle.byId(lookGradient), pageBrightness / 100f, com.zapp.tv.ui.CinemaTone.byId(cinemaTone), cinemaDeep)
        applyCards()
    }

    init {
        loadAppearance()
        applyLook()
    }

    private val cachedOnlyState = mutableStateOf(prefs.getBoolean("cachedOnly", false))
    /** Only list sources that can play straight away (ready on your debrid service or add-on). */
    var cachedOnly: Boolean
        get() = cachedOnlyState.value
        set(value) {
            cachedOnlyState.value = value
            prefs.edit().putBoolean("cachedOnly", value).apply()
        }

    private val hdrModeState = intState("hdrMode", 0)
    /**
     * HDR sources: 0 Auto (by what the TV and box can show), 1 Prefer SDR (normal versions first),
     * 2 SDR only (HDR and Dolby Vision hidden), 3 No Dolby Vision (hidden; HDR10 kept),
     * 4 Prefer Dolby Vision (then HDR), 5 Prefer HDR (then Dolby Vision); 4 and 5 hide as Auto does.
     */
    var hdrMode: Int
        get() = hdrModeState.intValue
        set(value) {
            hdrModeState.intValue = value
            prefs.edit().putInt("hdrMode", value).apply()
        }

    private val maxQualityState = intState("maxQuality", 0)
    /** 0 any, 1 up to 1080p, 2 up to 720p. */
    var maxQuality: Int
        get() = maxQualityState.intValue
        set(value) {
            maxQualityState.intValue = value
            prefs.edit().putInt("maxQuality", value).apply()
        }

    private val bestFirstState = mutableStateOf(prefs.getBoolean("bestFirst", true))
    /** List the best quality first instead of keeping each add-on's own order. */
    var bestFirst: Boolean
        get() = bestFirstState.value
        set(value) {
            bestFirstState.value = value
            prefs.edit().putBoolean("bestFirst", value).apply()
        }

    private val autoNextEpisodeState = mutableStateOf(prefs.getBoolean("autoNextEpisode", true))
    var autoNextEpisode: Boolean
        get() = autoNextEpisodeState.value
        set(value) {
            autoNextEpisodeState.value = value
            prefs.edit().putBoolean("autoNextEpisode", value).apply()
        }

    private val nextAtState = mutableIntStateOf(prefs.getInt("nextAt", 3))
    /**
     * When Next episode appears on episodes with no known credits: 0 when it ends, 1-3 at 97, 98
     * or 99%, 4-6 one, two or three minutes before the end.
     */
    var nextAt: Int
        get() = nextAtState.intValue
        set(value) { nextAtState.intValue = value; prefs.edit().putInt("nextAt", value).apply() }

    private val profileState = mutableLongStateOf(prefs.getLong("profileId", 1L))
    /** The profile in use. Progress, library and Home rows follow it. */
    var profileId: Long
        get() = profileState.longValue
        set(value) {
            profileState.longValue = value
            prefs.edit().putLong("profileId", value).apply()
            accountTick.intValue++
            homeRowsState.value = prefs.getString(homeRowsKey(value), "") ?: ""
        }

    private fun homeRowsKey(profile: Long) = if (profile == 1L) "homeRows" else "homeRows_$profile"

    private val homeRowsState = mutableStateOf(prefs.getString(homeRowsKey(prefs.getLong("profileId", 1L)), "") ?: "")
    /** This profile's Home rows as a JSON list of {"id": ..., "on": ...}, in display order. Empty means defaults. */
    var homeRowsJson: String
        get() = homeRowsState.value
        set(value) {
            homeRowsState.value = value
            prefs.edit().putString(homeRowsKey(profileId), value).apply()
        }

    /** Ask "Who's watching?" when the app opens (when there's more than one profile). */
    var askProfileOnStart: Boolean
        get() = askProfileState.value
        set(value) {
            askProfileState.value = value
            prefs.edit().putBoolean("askProfile", value).apply()
        }
    private val askProfileState = mutableStateOf(prefs.getBoolean("askProfile", true))

    // ---------------------------------------------------------------- Simkl

    private val simklClientIdState = stringState("simklClientId", "")
    /** The Simkl app ID; from the phone page, or built in when the SIMKL_CLIENT_ID secret is set. */
    var simklClientId: String
        get() = simklClientIdState.value.ifBlank { com.zapp.tv.BuildConfig.SIMKL_CLIENT_ID }
        set(value) {
            simklClientIdState.value = value.trim()
            prefs.edit().putString("simklClientId", value.trim()).apply()
        }

    /** This profile's Simkl account. */
    var simklUser: String
        get() = acctString("simklUser")
        set(value) = setAcctString("simklUser", value)

    /** Access and refresh tokens, encrypted (per profile). */
    var simklAccess: String
        get() = acctSecret("simklAccess")
        set(value) = setAcctSecret("simklAccess", value)
    var simklRefresh: String
        get() = acctSecret("simklRefresh")
        set(value) = setAcctSecret("simklRefresh", value)

    var simklActivities: String
        get() = acctString("simklActivities")
        set(value) = setAcctString("simklActivities", value)

    var simklLastSync: Long
        get() {
            accountTick.intValue
            return prefs.getLong(acct("simklLastSync"), 0L)
        }
        set(value) {
            prefs.edit().putLong(acct("simklLastSync"), value).apply()
            accountTick.intValue++
        }

    // ---------------------------------------------------------------- debrid services (all stored encrypted)

    private val debridTick = mutableIntStateOf(0)

    /** Changes whenever a debrid sign-in changes, so screens can refresh. */
    val debridVersion: Int get() = debridTick.intValue

    fun secret(key: String): String = Secrets.decrypt(prefs.getString(key, "")).orEmpty()

    fun setSecret(key: String, value: String) {
        prefs.edit().putString(key, if (value.isEmpty()) "" else Secrets.encrypt(value) ?: "").apply()
        debridTick.intValue++
    }

    /** Reads a one-off flag and clears it. */
    fun takeFlag(key: String): Boolean {
        if (!prefs.getBoolean(key, false)) return false
        prefs.edit().remove(key).apply()
        return true
    }

    var lastUpdateCheck: Long
        get() = prefs.getLong("lastUpdateCheck", 0L)
        set(value) {
            prefs.edit().putLong("lastUpdateCheck", value).apply()
        }

    // ---------------------------------------------------------------- live TV lists

    private val channelSortState = intState("channelSort", 0)
    /** How channel lists are ordered: 0 by number, 1 by name, 2 your own order. */
    var channelSort: Int
        get() = channelSortState.intValue
        set(value) {
            channelSortState.intValue = value
            prefs.edit().putInt("channelSort", value).apply()
        }

    private val startLastChannelState = mutableStateOf(prefs.getBoolean("startLastChannel", false))
    /** Opening Axon plays the last channel you watched, full screen. */
    var startLastChannel: Boolean
        get() = startLastChannelState.value
        set(value) {
            startLastChannelState.value = value
            prefs.edit().putBoolean("startLastChannel", value).apply()
        }

    /** Programme reminders, as JSON (channel ids and names only, never stream links). */
    var remindersJson: String
        get() = prefs.getString("reminders", "") ?: ""
        set(value) {
            prefs.edit().putString("reminders", value).apply()
        }

    /** Live TV shows the Tidy list (each channel once, by country and subject) rather than the provider's own. */
    private val liveTidyState = mutableStateOf(prefs.getBoolean("liveTidy", true))
    var liveTidy: Boolean
        get() = liveTidyState.value
        set(value) {
            liveTidyState.value = value
            prefs.edit().putBoolean("liveTidy", value).apply()
        }

    /** Which part of the UK BBC One, ITV1 and the like are shown for. */
    private val liveRegionState = mutableStateOf(prefs.getString("liveRegion", null) ?: "London")
    var liveRegion: String
        get() = liveRegionState.value
        set(value) {
            liveRegionState.value = value
            prefs.edit().putString("liveRegion", value).apply()
        }

    /** Where you last were in the Tidy list: a country, and a subject in it (empty: all of it). */
    var tidyCountry: String
        get() = prefs.getString("tidyCountry", null) ?: "UK"
        set(value) = prefs.edit().putString("tidyCountry", value).apply()
    var tidyGenre: String
        get() = prefs.getString("tidyGenre", null) ?: "Entertainment"
        set(value) = prefs.edit().putString("tidyGenre", value).apply()

    /** The rules the Tidy list was last made with (0: it has to be made again). */
    var tidyMade: Int
        get() = prefs.getInt("tidyMade", 0)
        set(value) = prefs.edit().putInt("tidyMade", value).apply()

    /** Live TV's Country filter ("UK"), or null to show every country. */
    private val liveCountryState = mutableStateOf(prefs.getString("liveCountry", null))
    var liveCountry: String?
        get() = liveCountryState.value
        set(value) {
            liveCountryState.value = value
            prefs.edit().apply { if (value == null) remove("liveCountry") else putString("liveCountry", value) }.apply()
        }

    private val currentPlaylistState = mutableLongStateOf(prefs.getLong("currentPlaylist", -1L))
    var currentPlaylistId: Long
        get() = currentPlaylistState.longValue
        set(value) {
            currentPlaylistState.longValue = value
            prefs.edit().putLong("currentPlaylist", value).apply()
        }
}
