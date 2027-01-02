@file:OptIn(ExperimentalComposeUiApi::class)

package com.zapp.tv.ui

import androidx.compose.ui.draw.blur
import androidx.compose.animation.togetherWith
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.app.Activity
import kotlinx.coroutines.async
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.paging.compose.collectAsLazyPagingItems
import com.zapp.tv.data.ChannelRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first

enum class Dest(val label: String, val glyph: Glyph) {
    Home("Home", Glyph.Home),
    Search("Search", Glyph.Search),
    // Films and series to find, from TMDB (in place of Movies and Series).
    Discover("Discover", Glyph.Discover),
    // Axon's own picks for you: moods, time, who's watching, each with a reason.
    Picks("Picks", Glyph.Picks),
    Library("Library", Glyph.Library),
    Collections("Collections", Glyph.Collections),
    Music("Music", Glyph.Music),
    // Channels, TV guide and Sports, as tabs.
    Live("Live TV", Glyph.Live),
    Settings("Settings", Glyph.Settings),
}

private val RailWidth = 72.dp

/** Live TV's line of tabs. */
internal val LiveTabsHeight = 64.dp
private val RailOpenWidth = 220.dp

@Composable
fun ZappRoot(vm: AppViewModel) {
    val mvm: MediaViewModel = androidx.lifecycle.viewmodel.compose.viewModel()
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val playback = remember { Playback(context.applicationContext, coroutineScope, vm.settings) { vm.resolveUrl(it) } }
    // Music has its own player, so it can carry on while you look around; films and live TV pause it.
    // The player belongs to the app, so a second screen (the app opened again after Home) uses the
    // same one, with its queue, instead of an empty one.
    val musicOwner = remember { Any() }
    val music = remember {
        (context.applicationContext as com.zapp.tv.ZappApp).musicPlayer.also { m ->
            m.owner = musicOwner
            m.onStart = { playback.stop() }
            m.onPlayed = { t ->
                vm.musicHistory.add(t)
                vm.musicPlays.add(t)
            }
            m.crossfadeSec = { vm.settings.musicCrossfade }
            m.moreLike = { t -> if (t.artist.isBlank()) emptyList() else vm.musicDiscovery.similarSongs(t.artist) }
            m.radioOf = { name -> if (name.isBlank()) emptyList() else vm.musicDiscovery.radio(name).ifEmpty { vm.ytMusic.songsBy(name) } }
            m.radioFor = { t -> vm.ytMusic.radioFor(t) }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            // Only the screen that has the player lets go of it (a newer one may have taken over).
            if (music.owner === musicOwner) {
                music.owner = null
                music.onStart = {}
                music.onPlayed = {}
                music.crossfadeSec = { 0 }
                music.moreLike = { emptyList() }
                music.radioOf = { emptyList() }
                music.radioFor = { emptyList() }
                // Leaving with Back ends the music; Home, or the system closing the screen in the
                // background, leaves it playing for the next screen to pick up.
                if ((context as? android.app.Activity)?.isFinishing == true) {
                    if (music.watching != null) music.closeVideo()
                    music.fullScreen = false
                    music.stop()
                }
            }
        }
    }
    val playlists by vm.playlists.collectAsState()
    val installedAddons by mvm.addons.collectAsState()

    var dest by rememberSaveable { mutableStateOf(Dest.Home) }
    var playerOpen by remember { mutableStateOf(false) }
    var form by remember { mutableStateOf<Boolean?>(null) } // true = Xtream, false = M3U
    var focusTick by remember { mutableIntStateOf(0) }
    var exitArmed by remember { mutableStateOf(false) }
    // The sidebar opens only when you go to it (Left from the page, or Back). If focus lands on it any
    // other way (something on the page closed under the remote), it's sent straight back to the page.
    var railFocused by remember { mutableStateOf(false) }
    var railIntentAt by remember { mutableStateOf(0L) }
    var rootHasFocus by remember { mutableStateOf(true) }
    var settingsSection by remember { mutableStateOf<String?>(null) }

    // Films and series: detail page, then source list, then player.
    var detail by remember { mutableStateOf<DetailRequest?>(null) }
    // Titles opened from a details page (More like this…), so Back returns to the one before.
    val detailBack = remember { androidx.compose.runtime.mutableStateListOf<DetailRequest>() }
    LaunchedEffect(detail == null) { if (detail == null) detailBack.clear() }
    // A franchise showcase (Library, Collections), under any details page opened from it.
    var collectionOpen by remember { mutableStateOf<Long?>(null) }
    var collectionTick by remember { mutableIntStateOf(0) }
    var rateAFew by remember { mutableStateOf(false) }
    var playRequest by remember { mutableStateOf<PlayRequest?>(null) }
    var vodOpen by remember { mutableStateOf(false) }
    val railFocus = remember { FocusRequester() }
    var launching by rememberSaveable { mutableStateOf(true) }
    // Home waits for the opening logo to finish moving, so the animation stays smooth.
    var introHold by remember { mutableStateOf(true) }
    // The profile being switched to, while its Home gets ready.
    var switchingTo by remember { mutableStateOf<com.zapp.tv.data.Profile?>(null) }
    // Just closed a title, the sources or the player: the sidebar can't take focus for a moment, so
    // focus goes back to the card you were on instead of falling onto the sidebar.
    var railLockUntil by remember { mutableStateOf(0L) }
    fun lockRail() {
        railLockUntil = System.currentTimeMillis() + 900
    }

    // A details page has its own focus requests, so the page underneath never takes focus while
    // it's showing (that left the remote "stuck" on a page you couldn't see).
    var detailTick by remember { mutableIntStateOf(0) }

    // "An update is ready" waits until nothing is playing full screen (and the profile screen or
    // opening logo is gone), then shows for about eight seconds.
    val quiet = !playerOpen && !vodOpen && switchingTo == null && !launching
    LaunchedEffect(vm.updateNotice, quiet) {
        if (vm.updateNotice && quiet) {
            delay(2_000)
            vm.showUpdateNotice()
        }
    }

    /** Ask the visible screen (or the open details page) to take focus once it has been drawn. */
    fun requestContentFocus(waitMs: Long = 120) {
        coroutineScope.launch {
            delay(waitMs)
            when {
                // These look after their own focus.
                rateAFew || WhatsNewState.notes != null -> {}
                // Who's watching (or a PIN pad) is up: it keeps focus; the page waits.
                ProfileGate.open -> {}
                detail != null -> detailTick++
                collectionOpen != null -> collectionTick++
                else -> focusTick++
            }
        }
    }

    LaunchedEffect(Unit) { vm.onStremioSignedIn = { mvm.stremioSignedInFromPhone() } }
    LaunchedEffect(Unit) { vm.onNuvioSignedIn = { mvm.nuvioSignedInFromPhone() } }
    LaunchedEffect(Unit) {
        vm.onAxonSignedIn = { mvm.axonSignedInFromPhone() }
        vm.onAxonSetupChanged = { mvm.syncAxon(quiet = true) }
    }
    // The screensaver is on (it fades in over the pages) or has covered them.
    var saverOn by remember { mutableStateOf(false) }
    // Once it has faded in, the pages underneath stop being drawn.
    var saverCover by remember { mutableStateOf(false) }
    // Trailers stop whenever something covers them, the screensaver included.
    TrailerGate.playing = playRequest != null || vodOpen || playerOpen || music.playing || music.preparing != null || saverOn || saverCover
    TrailerGate.filmOpen = playRequest != null || vodOpen || playerOpen || saverOn || saverCover
    // A film or episode starting or on: the background jobs wait till it's over (Backstage).
    val filmOn = playRequest != null || vodOpen
    androidx.compose.runtime.SideEffect { Backstage.film = filmOn }
    // (Not the small preview on Home: that can stay on all evening.)
    val somethingOn = filmOn || playerOpen || (dest == Dest.Live && playback.channel != null)
    androidx.compose.runtime.SideEffect { Backstage.playing = somethingOn }
    // "Back when you stop" (and resolution matching): the TV goes back to how it was once you've
    // left the player for the menus. Not between episodes or films (a moment's gap there doesn't
    // count), so going straight on never blanks the screen twice.
    LaunchedEffect(filmOn) {
        if (filmOn) return@LaunchedEffect
        // Leaving Dolby Vision or HDR: the TV first drops back to its normal picture, and only a
        // couple of seconds later is the refresh rate put back, so it never gets both at once (one
        // TV was left on a blank screen, needing a restart, when the two came together).
        val sinceHdr = System.currentTimeMillis() - playback.letGoOfHdrAt
        kotlinx.coroutines.delay(if (sinceHdr in 0..3_000) (2_000 - sinceHdr).coerceAtLeast(300) else 300)
        // (From a replay back to its channel, the channel says what it needs.)
        if (playerOpen && mvm.settings.liveMatchRate && !mvm.settings.matchResolution) DisplayMatch.handToLive()
        else (context as? Activity)?.let { if (!DisplayMatch.live && (mvm.settings.frameRateMode == 2 || mvm.settings.matchResolution)) DisplayMatch.reset(it) }
    }
    LiveRateMatch(vm, playback, playerOpen, inLive = dest == Dest.Live, filmOn = filmOn)
    // Belt and braces: the moment a film or channel opens, every trailer and tune behind it is silenced.
    LaunchedEffect(TrailerGate.filmOpen) { if (TrailerGate.filmOpen) TrailerPlayers.hush() }
    LaunchedEffect(vodOpen, playerOpen, playback.channel) { if (vodOpen || playerOpen || playback.channel != null) music.pause() }
    TrailerGate.detailOpen = detail != null || collectionOpen != null
    CollectionArtSource.load = { id -> mvm.collectionArt(id) }
    val marks = mvm.posterMarks.collectAsState().value
    WatchedMarks.ids = mvm.watchedTitles.collectAsState().value + marks.first
    ProgressMarks.marks = marks.second
    LovedMarks.ids = mvm.ratings.loved()

    // ---- profiles
    val profiles by mvm.profiles.collectAsState()
    var choosingProfile by remember { mutableStateOf(false) }
    var askedAtStart by rememberSaveable { mutableStateOf(false) }
    var pinFor by remember { mutableStateOf<com.zapp.tv.data.Profile?>(null) }
    var settingsPin by remember { mutableStateOf(false) }
    // Profile picker and PIN pads count as overlays: the page behind doesn't take focus or play trailers.
    OverlayFocus.open = rateAFew || WhatsNewState.notes != null || WrappedState.open != null || choosingProfile || pinFor != null || settingsPin
    ProfileGate.open = choosingProfile || pinFor != null || settingsPin
    val kids = mvm.isKids
    LaunchedEffect(profiles.isNotEmpty()) {
        if (profiles.isEmpty() || askedAtStart) return@LaunchedEffect
        askedAtStart = true
        if (profiles.size > 1 && mvm.settings.askProfileOnStart) choosingProfile = true
    }

    fun open(d: Dest) {
        // Kids profiles: no live TV; Settings needs the main profile's PIN when it has one.
        if (kids && d == Dest.Live) return
        if (kids && d == Dest.Settings && profiles.firstOrNull { it.id == 1L }?.pin != null) {
            settingsPin = true
            return
        }
        dest = d
        requestContentFocus()
    }

    LaunchedEffect(kids) { if (kids && dest == Dest.Live) dest = Dest.Home }

    fun useProfile(p: com.zapp.tv.data.Profile) {
        val changing = p.id != mvm.settings.profileId
        // A switching screen covers Home while it gets ready for this profile.
        if (changing) {
            HomeReady.ready = false
            switchingTo = p
        }
        mvm.switchProfile(p.id)
        choosingProfile = false
        pinFor = null
        playback.stop()
        detail = null
        collectionOpen = null
        dest = Dest.Home
        StartFocus.fresh = true
        requestContentFocus(250)
    }

    NavShortcuts.search = { open(Dest.Search) }
    NavShortcuts.settings = { open(Dest.Settings) }
    NavShortcuts.rate = { rateAFew = true }
    NavShortcuts.down = {
        if (dest == Dest.Home) StartFocus.fresh = true
        requestContentFocus(0)
    }

    fun pickProfile(p: com.zapp.tv.data.Profile) {
        if (p.pin != null && p.id != mvm.settings.profileId) pinFor = p else useProfile(p)
    }

    fun watch(row: ChannelRow) {
        vm.lastChannelUrl = row.channel.streamUrl
        playback.play(row.channel)
        playerOpen = true
    }

    fun openTitle(meta: com.zapp.tv.addons.MetaPreview) {
        mvm.openedFrom(meta.id, provider = false)
        detail = DetailRequest(meta.type, meta.id, meta)
    }

    /** From Live TV's Movies or Series: the same page as any title, but it plays from your provider. */
    fun openFromProvider(card: com.zapp.tv.addons.MetaPreview) {
        if (detail != null) return
        coroutineScope.launch {
            val m = mvm.openFromProvider(card)
            if (dest == Dest.Live && detail == null) detail = DetailRequest(m.type, m.id, m)
        }
    }

    var starting by remember { mutableStateOf(false) }
    /** The source now playing (its link or torrent), so a failing one can be skipped. */
    var currentSourceKey by remember { mutableStateOf<String?>(null) }
    // For "sources that learn": the source now starting or playing, and when Play was pressed.
    var currentStream by remember { mutableStateOf<com.zapp.tv.addons.StreamItem?>(null) }
    var streamPickedAt by remember { mutableStateOf(0L) }
    /** You chose it from the list yourself, so it plays whatever it is. */
    var pickedByHand by remember { mutableStateOf(false) }
    var streamStartedAt by remember { mutableStateOf(0L) }

    // Each start of a film gets a number; backing out moves it on, so anything still on its way for an
    // older start (a debrid link, the TV switching frame rate, subtitles) is dropped instead of
    // opening the player after you've left.
    val startGen = remember { intArrayOf(0) }
    var startJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    /** Counts the starts, so one that has given way to another doesn't tidy up after itself on top of the new one. */
    val startTurn = remember { intArrayOf(0) }

    /** Backing out while a film is starting: everything about that start stops. */
    fun cancelStart() {
        val wasStarting = starting
        startGen[0]++
        startJob?.cancel()
        startJob = null
        starting = false
        mvm.cancelResolve()
        mvm.showStarting(null)
        // The TV may have been switched to the film's frame rate already: back to how it was. Only
        // straight away while it's still starting (no picture yet). A film already on screen is put
        // back once you're in the menus, a couple of seconds after its Dolby Vision or HDR picture
        // is let go of (see filmOn): both at once once left a TV on a blank screen.
        if (DisplayMatch.matchedVideo != null) {
            if (wasStarting) (context as? Activity)?.let { if (mvm.settings.frameRateMode == 2 || mvm.settings.matchResolution) DisplayMatch.reset(it) }
            DisplayMatch.matchedVideo = null
        }
    }

    /**
     * The version being started (or playing) didn't work: count it against that source and move on to
     * the next best one by itself, from the same place, up to [MAX_TRIES] tries. After that, or with
     * retries off, the sources list comes back with a note saying so.
     */
    fun versionFailed(req: PlayRequest, why: String, at: Long, fault: Boolean = true) {
        if (fault) currentStream?.let { mvm.sourceStats.failed(it) }
        val failed = req.failed + listOfNotNull(currentSourceKey)
        val tries = req.attempt + 1
        startGen[0]++
        startJob?.cancel()
        starting = false
        mvm.showStarting(null)
        vodOpen = false
        // Back to the sources list: a Dolby Vision or HDR picture is let go of, not left on.
        playback.stopAndLetGoOfPicture()
        currentStream = null
        if (!mvm.settings.autoRetry || tries >= MAX_TRIES) {
            playRequest = req.copy(resumeMs = at, autoPlay = false, failed = failed, attempt = tries, playingKey = null,
                notice = if (mvm.settings.autoRetry) "None of the $tries versions Axon tried would start. Choose one below." else "$why Choose another version.")
            vm.showToast(why)
            return
        }
        vm.showToast("$why Trying another version…")
        playRequest = req.copy(resumeMs = at, autoPlay = true, failed = failed, attempt = tries, notice = null, playingKey = null)
    }

    fun startStream(req: PlayRequest, stream: com.zapp.tv.addons.StreamItem, resolvedUrl: String? = null, gen: Int = startGen[0]) {
        if (gen != startGen[0]) return // backed out of this start already
        if (resolvedUrl == null) {
            currentStream = stream
            streamPickedAt = System.currentTimeMillis()
            streamStartedAt = 0L
        }
        if (resolvedUrl == null && stream.url.isNullOrBlank() && stream.infoHash != null) {
            // Torrent source: ask the debrid service for a link first.
            mvm.resolveTorrent(
                stream = stream,
                title = req.meta.name,
                onReady = { url -> startStream(req, stream, url, gen) },
                onError = { msg ->
                    if (gen == startGen[0]) {
                        currentSourceKey = stream.url ?: stream.infoHash
                        versionFailed(req, msg.trimEnd('.') + ".", req.resumeMs)
                    }
                },
            )
            return
        }
        currentSourceKey = stream.url ?: stream.infoHash
        if (!req.videoId.startsWith("catchup:")) mvm.rememberSource(req.meta.id, req.videoId, stream)
        val info = MediaInfo(
            videoId = req.videoId,
            metaId = req.meta.id,
            type = req.meta.type,
            title = req.meta.name,
            episodeLabel = req.episodeLabel,
            poster = req.meta.poster,
            background = req.video?.thumbnail ?: req.meta.background,
            url = resolvedUrl ?: mvm.playable(stream.url.orEmpty()),
            headers = stream.headers,
        )
        // Add-on subtitles were fetched while the sources loaded; wait a moment for them if needed.
        // A start still under way (it may have got stuck) gives way to this one.
        startJob?.cancel()
        starting = true
        val turn = ++startTurn[0]
        startJob = coroutineScope.launch {
          try {
            // The file's own details (hash, size, name) go to the subtitle add-ons, so they can put the
            // subtitles made for this very release first (others start right and drift). Read from the
            // link's start and end alongside the rest of the start-up.
            // (Not your provider's files: many providers allow one connection at a time, and the film needs it.)
            val ownFile = stream.url?.startsWith(com.zapp.tv.data.VOD_LINK) == true
            val fileJob = async {
                if (ownFile) null else try {
                    com.zapp.tv.data.FileFingerprints.read((context.applicationContext as com.zapp.tv.ZappApp).sharedHttp, info.url, info.headers, stream.filename)
                } catch (e: Exception) {
                    null
                }
            }
            val subsJob = async {
                try {
                    val file = kotlinx.coroutines.withTimeoutOrNull(4_000) { fileJob.await() }
                    val exact: List<com.zapp.tv.addons.ExternalSubtitle> = if (file != null && file.any) mvm.subtitlesForFile(req.meta.type, req.videoId, file.extra) else emptyList()
                    exact.ifEmpty { mvm.subtitlesFor(req.meta.type, req.videoId, 2_000) }
                } catch (e: Exception) {
                    emptyList()
                }
            }
            // Frame rate matching first: the rate (usually found already on the details page), the
            // TV switched and settled, and only then the film.
            val activity = context as? Activity
            DisplayMatch.switchResult = null
            val matching = mvm.settings.frameRateMode != 0
            // The rate is also found for the decoder when "Tell the decoder the frame rate" is on (Settings, Playback, Advanced).
            if (activity != null && (matching || mvm.settings.frameRateHint) && info.url.startsWith("http")) {
                val known = com.zapp.tv.data.FrameRateProbe.cached(info.url)
                // No words of its own on the starting screen (just held there while the TV switches).
                if (known == null) mvm.showStarting("")
                val shape = known ?: com.zapp.tv.data.FrameRateProbe.probe(info.url, info.headers, timeoutMs = 8_000)
                if (shape != null) {
                    DisplayMatch.videoFps = shape.fps
                    DisplayMatch.videoFpsMeasured = shape.measured
                    if (matching) {
                        mvm.showStarting("")
                        if (mvm.settings.dvKeepRefresh && stream.pictureKind >= 2) {
                            // A Dolby Vision film stays on the TV's own refresh rate (Settings, Playback, Advanced);
                            // only its size is matched, if that is on.
                            if (mvm.settings.matchResolution) {
                                DisplayMatch.switchAndWait(activity, shape.fps, shape.height, false, true, mvm.settings.doubleRates)
                            } else {
                                DisplayMatch.backToOriginal(activity)
                            }
                        } else {
                            DisplayMatch.switchAndWait(activity, shape.fps, shape.height, true, mvm.settings.matchResolution, mvm.settings.doubleRates)
                        }
                        DisplayMatch.matchedVideo = info.videoId
                    }
                }
                mvm.showStarting(null)
            }
            val subs = subsJob.await()
            if (gen != startGen[0]) return@launch // backed out while it was getting ready
            playback.subtitlesOverride = req.subtitles
            playback.playMedia(info.copy(subtitles = subs), req.resumeMs, req.resumePercent)
            // Add-on subtitles that weren't back in time (OpenSubtitles can be slow) are added as
            // soon as they arrive, from the same place.
            if (subs.isEmpty()) {
                coroutineScope.launch {
                    val file = runCatching { kotlinx.coroutines.withTimeoutOrNull(10_000) { fileJob.await() } }.getOrNull()
                    var late: List<com.zapp.tv.addons.ExternalSubtitle> = if (file != null && file.any) {
                        runCatching { mvm.subtitlesForFile(req.meta.type, req.videoId, file.extra, 25_000) }.getOrDefault(emptyList())
                    } else {
                        emptyList()
                    }
                    if (late.isEmpty()) late = runCatching { mvm.subtitlesFor(req.meta.type, req.videoId, 25_000) }.getOrDefault(emptyList())
                    if (late.isNotEmpty() && gen == startGen[0] && playback.media?.videoId == info.videoId) playback.addSubtitles(late)
                }
            }
            playRequest = req.copy(preferBingeGroup = stream.bingeGroup, autoPlay = false, playingKey = null)
            vodOpen = true
          } finally {
            // Always cleared, however the start ended (before, one that failed half way blocked every
            // film after it until the app was restarted).
            if (turn == startTurn[0]) {
                starting = false
                if (gen != startGen[0] || mvm.resolving == "") mvm.showStarting(null)
            }
          }
        }
    }

    fun watchChannel(channel: com.zapp.tv.data.Channel) {
        vm.lastChannelUrl = channel.streamUrl
        playback.play(channel)
        playerOpen = true
    }

    // What follows a replay (set just below; the two call each other).
    var afterReplayFn: ((com.zapp.tv.data.Channel, com.zapp.tv.data.Programme, Boolean) -> Unit)? = null

    /**
     * Replays a programme on [channel] from the provider's archive (catch-up), from [at] (wall-clock)
     * or its start. Starts a little early and runs a little late (Settings), as guides are often out.
     */
    fun playCatchUpOn(channel: com.zapp.tv.data.Channel, p: com.zapp.tv.data.Programme, at: Long? = null) {
        val early = vm.settings.catchupEarly * 60_000L
        val late = vm.settings.catchupLate * 60_000L
        val fmt = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT)
        val day = java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(p.start)
        val info = MediaInfo(
            videoId = "catchup:${channel.id}:${p.start}",
            metaId = "catchup",
            type = "tv",
            title = p.title,
            episodeLabel = "${channel.name}, $day ${fmt.format(p.start)}",
            poster = p.icon ?: channel.logo,
            background = p.icon,
            url = "",
            headers = emptyMap(),
        )
        val replay = Playback.Replay(channel, p.start - early, p.stop + late) { a, b -> vm.catchupLinks(channel, a, b) }
        playback.stop()
        playback.onReplayEnd = { reachedLive -> afterReplayFn?.invoke(channel, p, reachedLive) }
        playback.playReplay(info, replay, at ?: replay.from)
        playRequest = PlayRequest(
            meta = com.zapp.tv.addons.MetaPreview("catchup", "tv", p.title, p.icon, "landscape", p.icon, null, p.description, null, null, emptyList()),
            video = null,
            videos = emptyList(),
            resumeMs = 0,
            autoPlay = false,
        )
        vodOpen = true
    }

    /**
     * A replay ended: the next programme on the channel follows on (from where this one stopped), until
     * it catches up with live TV, which is where it ends up (and where moving to the present goes).
     */
    fun afterReplay(channel: com.zapp.tv.data.Channel, p: com.zapp.tv.data.Programme, reachedLive: Boolean) {
        coroutineScope.launch {
            val now = System.currentTimeMillis()
            val next = if (reachedLive) null else vm.programmeAfter(channel, p)
            if (next != null && next.start < now - 2 * 60_000 && vm.canCatchUp(channel, next.start, next.stop)) {
                val carryOn = (p.stop + vm.settings.catchupLate * 60_000L).coerceAtLeast(next.start - vm.settings.catchupEarly * 60_000L)
                playCatchUpOn(channel, next, at = carryOn.coerceAtMost(now - 60_000))
                vm.showToast("Next: ${next.title}")
                return@launch
            }
            vodOpen = false
            playRequest = null
            playback.stop()
            watchChannel(channel)
            vm.showToast("Back to live on ${channel.name}")
        }
    }
    afterReplayFn = ::afterReplay

    // Rewinding live TV past what Axon has kept: the provider's catch-up takes over where the channel
    // has it; otherwise a word on why it stops (now and then, not at every press).
    var noCatchupSaidAt by remember { mutableStateOf(0L) }
    playback.onRewindPast = { channel, wall ->
        val now = System.currentTimeMillis()
        if (channel.catchupDays > 0 && wall > now - channel.catchupDays * 86_400_000L && (channel.streamUrl.startsWith("xt:") || channel.catchupSource != null)) {
            coroutineScope.launch {
                val p = vm.programmeAt(channel, wall)
                    ?: com.zapp.tv.data.Programme(playlistId = channel.playlistId, channelEpgId = channel.epgId.orEmpty(), start = wall - 30 * 60_000L, stop = now, title = channel.name, description = null)
                // Straight to the moment you rewound to (not the programme's early start).
                playCatchUpOn(channel, p, at = wall)
                vm.showToast("Rewinding with catch-up")
            }
            true
        } else {
            if (now - noCatchupSaidAt > 8_000) {
                noCatchupSaidAt = now
                vm.showToast(playback.noRewindReason() ?: "That's as far back as this channel goes. You can rewind what you've watched full screen, up to five minutes.", 4_000)
            }
            false
        }
    }

    // A channel that won't start: the next version of it (Tidy list), without asking.
    playback.onWontStart = { channel ->
        if (!vm.settings.liveTidy) false
        else {
            coroutineScope.launch {
                val next = vm.nextVersion(channel)
                if (playback.channel?.streamUrl != channel.streamUrl) return@launch
                if (next == null) {
                    playback.keepTrying()
                } else {
                    vm.showToast("Trying another version of ${next.name}")
                    vm.lastChannelUrl = next.streamUrl
                    playback.play(next, preview = !playback.fullscreen)
                }
            }
            true
        }
    }

    fun playCatchUp(row: ChannelRow, p: com.zapp.tv.data.Programme) = playCatchUpOn(row.channel, p)


    DisposableEffect(Unit) { onDispose { playback.release() } }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                TrailerGate.appVisible = true
                mvm.onAppResumed()
                vm.onShown()
            }
            if (event == Lifecycle.Event.ON_STOP) {
                TrailerGate.appVisible = false
                playback.media?.let { m ->
                    val d = playback.player.duration
                    if (d > 0) mvm.saveProgress(m, playback.player.currentPosition, d)
                }
                playback.stopAndLetGoOfPicture()
                playerOpen = false
                vodOpen = false
                playRequest = null
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(vm.loaded, playlists.isEmpty()) {
        if (vm.loaded && playlists.isNotEmpty()) requestContentFocus(300)
    }

    // Home and Live TV keep a preview running; elsewhere the player stops.
    LaunchedEffect(dest, playerOpen) {
        if (!playerOpen && !vodOpen && dest != Dest.Live && dest != Dest.Home) playback.stop()
    }

    LaunchedEffect(Unit) { Motion.settle() }

    LaunchedEffect(exitArmed) {
        if (exitArmed) {
            delay(2_500)
            exitArmed = false
        }
    }

    // Safety net: if nothing has focus (the remote would do nothing), give it back to the page.
    LaunchedEffect(rootHasFocus) {
        if (!rootHasFocus) {
            delay(450)
            // (Not while a dialog has the remote: then this window doesn't have focus on purpose.)
            if (!rootHasFocus && (context as? Activity)?.hasWindowFocus() != false) requestContentFocus(0)
        }
    }

    // The screensaver: after a while with nothing pressed, over the pages (never over a film, a
    // channel, Now Playing, a question on screen, or a menu that has the remote).
    // (saverOn and saverCover are declared further up, where the trailers' gate reads them.)
    val saverSwallow = remember { booleanArrayOf(false) }
    val appStart = remember { System.currentTimeMillis() }
    val saverMinutes = mvm.settings.screensaverMinutes
    val canSave = saverMinutes > 0 && quiet && vm.loaded && playRequest == null && playback.channel == null &&
        !(music.fullScreen && music.current != null) && !OverlayFocus.open && form == null
    LaunchedEffect(canSave) { if (!canSave) saverOn = false }
    LaunchedEffect(saverOn) {
        if (saverOn) {
            delay(1_400)
            saverCover = true
        } else {
            saverCover = false
        }
    }
    LaunchedEffect(canSave, saverMinutes, saverOn) {
        if (!canSave || saverOn) return@LaunchedEffect
        var from = appStart
        while (true) {
            val now = System.currentTimeMillis()
            // A menu or dialog has the remote: the wait starts again once it's gone.
            if ((context as? Activity)?.hasWindowFocus() == false) {
                from = now
                delay(5_000)
                continue
            }
            val left = saverMinutes * 60_000L - (now - maxOf(MiniPlayerState.lastKey, from))
            if (left <= 0) {
                saverOn = true
                return@LaunchedEffect
            }
            delay(left.coerceIn(1_000L, 30_000L))
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onFocusChanged { rootHasFocus = it.hasFocus }
            .onPreviewKeyEvent { e ->
                // The screensaver: any button closes it, and that press goes no further (its release
                // too, so it doesn't "click" whatever is underneath).
                if (saverOn || saverSwallow[0]) {
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                        if (saverOn) {
                            saverOn = false
                            MiniPlayerState.lastKey = System.currentTimeMillis()
                        }
                        saverSwallow[0] = true
                    } else if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) {
                        saverSwallow[0] = false
                    }
                    return@onPreviewKeyEvent true
                }
                // Switching profile: the remote waits until the new Home is ready.
                if (switchingTo != null) return@onPreviewKeyEvent true
                // (With the top bar in place of the sidebar, it's Up that heads for it.)
                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown &&
                    (e.key == androidx.compose.ui.input.key.Key.DirectionLeft || (LookState.look == Look.Showcase && e.key == androidx.compose.ui.input.key.Key.DirectionUp))
                ) {
                    railIntentAt = System.currentTimeMillis()
                }
                if (e.key == androidx.compose.ui.input.key.Key.DirectionLeft || e.key == androidx.compose.ui.input.key.Key.DirectionRight ||
                    e.key == androidx.compose.ui.input.key.Key.DirectionUp || e.key == androidx.compose.ui.input.key.Key.DirectionDown
                ) {
                    Motion.onArrow(e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown, e.nativeKeyEvent.repeatCount)
                }
                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) MiniPlayerState.lastKey = System.currentTimeMillis()
                // Play/Pause on the remote, with music on and no film or channel playing: opens Now
                // Playing (and in Now Playing, plays or pauses).
                val mediaKey = e.key == androidx.compose.ui.input.key.Key.MediaPlayPause || e.key == androidx.compose.ui.input.key.Key.MediaPlay || e.key == androidx.compose.ui.input.key.Key.MediaPause
                if (mediaKey && music.current != null && !vodOpen && !playerOpen && playRequest == null) {
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                        if (music.fullScreen) music.toggle() else music.fullScreen = true
                    }
                    return@onPreviewKeyEvent true
                }
                false
            },
    ) {
        // While a film or channel fills the screen, nothing underneath is drawn at all (the pages,
        // their artwork and glows were being redrawn under the picture on every change, which is
        // what made the player's buttons slow on a busy box).
        val covered = (vodOpen && playRequest != null && playback.media != null) || (playerOpen && playback.channel != null) ||
            (playRequest != null && !vodOpen) || saverCover
        // (The sources screen covers the pages too, but its buttons keep their glow.)
        val pictureUp = covered && !(playRequest != null && !vodOpen)
        androidx.compose.runtime.SideEffect { Backstage.covered = pictureUp }
        // The sources screen is on top: nothing behind it can take focus (the remote was left on a button
        // you couldn't see). Added only while it is up: a "canFocus = true" here would override the
        // sidebar's and every other group's own "no" and break them (0.99.101 did).
        val sourcesUp = playRequest != null && !vodOpen
        val noFocusBehind = if (sourcesUp) Modifier.focusProperties { canFocus = false } else Modifier
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (covered) 0f else 1f }.then(noFocusBehind)) {
        // Covered, the pages' moving effects rest too (not drawn, but they'd still be worked out every frame).
        androidx.compose.runtime.CompositionLocalProvider(LocalOutOfSight provides covered) {
        AmbientBackground()

        when {
            !vm.loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ZappLogo(34.dp)
            }

            // Add-on-only setups skip the playlist welcome.
            playlists.isEmpty() && installedAddons.isEmpty() && !mvm.settings.welcomeSkipped ->
                WelcomeScreen(vm, onForm = { form = it }, onSkip = {
                    mvm.settings.welcomeSkipped = true
                    settingsSection = "Addons"
                    dest = Dest.Settings
                    requestContentFocus(300)
                })

            else -> {
                // Back from a screen goes to the sidebar; Back on the sidebar twice exits.
                BackHandler(enabled = !playerOpen && form == null && detail == null && playRequest == null && collectionOpen == null && !rateAFew) {
                    if (!railFocused) {
                        railIntentAt = System.currentTimeMillis()
                        railFocused = true
                        railFocus.tryRequest()
                    } else if (exitArmed) {
                        (context as? Activity)?.finish()
                    } else {
                        exitArmed = true
                        vm.showToast("Press back again to exit")
                    }
                }

                Box(
                    Modifier
                        .fillMaxSize()
                        // Showcase: the bar is across the top, so the pages sit under it, not beside a rail.
                        // (Hide sidebar until Left: the pages take the rail's room too.)
                        .padding(start = if (LookState.look == Look.Showcase || mvm.settings.hideSidebar) 0.dp else RailWidth, top = if (LookState.look == Look.Showcase) TopBarHeight else 0.dp),
                ) {
                    Column(Modifier.fillMaxSize()) {
                    // What's playing in Music: a small bar, with play/pause, next and stop. In the other looks it
                    // sits in the top right of Home and of the Music page's header; Showcase (whose Home has no
                    // header of its own) keeps it as a slim bar above the page. It never takes focus by itself.
                    androidx.compose.animation.AnimatedVisibility(
                        visible = dest == Dest.Home && LookState.look == Look.Showcase && music.current != null && !music.fullScreen && detail == null && playRequest == null,
                        enter = fadeIn() + androidx.compose.animation.expandVertically(),
                        exit = fadeOut() + androidx.compose.animation.shrinkVertically(),
                    ) {
                        MusicMiniBar(music, Modifier.padding(start = if (dest == Dest.Music) 40.dp else RowInset, top = 10.dp, bottom = 4.dp)) { requestContentFocus(0) }
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                    // Each profile gets its pages built fresh (nothing carried over from the last one).
                    androidx.compose.runtime.key(mvm.settings.profileId) {
                    androidx.compose.animation.AnimatedContent(
                        targetState = dest,
                        transitionSpec = {
                            // A soft crossfade with a slight slide, the way the sidebar points (down the list: up).
                            val down = targetState.ordinal > initialState.ordinal
                            (fadeIn(tween(120)) + androidx.compose.animation.slideInVertically(tween(120)) { h -> if (down) h / 28 else -h / 28 }) togetherWith
                                (fadeOut(tween(80)) + androidx.compose.animation.slideOutVertically(tween(80)) { h -> if (down) -h / 40 else h / 40 })
                        },
                        label = "page",
                    ) { shown ->
                    // A page on its way out never takes focus back: it would pull the remote off the page
                    // you've just opened, and then vanish, leaving nothing focused.
                    val frozenTick = remember { IntArray(1) }
                    if (shown == dest) frozenTick[0] = focusTick
                    val pageTick = frozenTick[0]
                    if (launching && introHold) return@AnimatedContent
                    when (shown) {
                        Dest.Home -> HomeScreen(
                            vm = vm,
                            playback = playback,
                            focusTick = pageTick,
                            mvm = mvm,
                            onOpenTitle = { openTitle(it) },
                            onResume = { p ->
                                mvm.openedFrom(p.metaId, provider = false)
                                // Straight to the episode on the card, not whatever the page would guess.
                                detail = DetailRequest(p.type, p.metaId, null, p.videoId.takeIf { p.type == "series" && it != p.metaId })
                            },
                            onOpenAddons = {
                                settingsSection = "Addons"
                                open(Dest.Settings)
                            },
                            onOpenCollection = { collectionOpen = it },
                            onOpenCollections = { open(Dest.Collections) },
                            onPlayChannel = { c -> watchChannel(c) },
                            onRateAFew = { rateAFew = true },
                            music = music,
                        )
                        Dest.Discover -> DiscoverScreen(mvm, pageTick, { openTitle(it) }) {
                            settingsSection = "Accounts"
                            open(Dest.Settings)
                        }
                        Dest.Picks -> PicksScreen(mvm, pageTick, onOpen = { openTitle(it) }, onRateAFew = { rateAFew = true }) {
                            settingsSection = "Accounts"
                            open(Dest.Settings)
                        }
                        Dest.Library -> LibraryScreen(mvm, pageTick, onOpenCollection = { collectionOpen = it }, onRateAFew = { rateAFew = true }) { openTitle(it) }
                        Dest.Collections -> CollectionsHome(mvm, pageTick) { collectionOpen = it }
                        Dest.Music -> MusicScreen(vm, music, pageTick)
                        Dest.Live -> {
                            // Always opens on Channels.
                            var liveTab by remember { mutableStateOf("channels") }
                            var liveTick by remember { mutableIntStateOf(0) }
                            LaunchedEffect(liveTab) { if (liveTab != "channels" && liveTab != "guide") playback.stop() }
                            // Movies and Series come with Xtream playlists.
                            val lists by vm.playlists.collectAsState()
                            val films = lists.any { it.playlist.type == com.zapp.tv.data.TYPE_XTREAM }
                            val onDemand = liveTab == "movies" || liveTab == "series"
                            LaunchedEffect(films) { if (!films && onDemand) liveTab = "channels" }
                            val tabFocus = remember { FocusRequester() }
                            Box(Modifier.fillMaxSize()) {
                                // Focus goes into the tab's content on arrival and when you switch.
                                val tick = pageTick + liveTick
                                // (Movies and Series run their artwork up behind the tabs, as Home does.)
                                Box(Modifier.fillMaxSize().padding(top = if (onDemand) 0.dp else LiveTabsHeight)) {
                                    when (liveTab) {
                                        "guide" -> GuideScreen(vm, tick, playback, onCatchUp = { row, p -> playCatchUp(row, p) }) { watch(it) }
                                        "movies", "series" -> androidx.compose.runtime.key(liveTab) {
                                            VodScreen(
                                                mvm = mvm,
                                                series = liveTab == "series",
                                                focusTick = tick,
                                                tabFocus = tabFocus,
                                                onResume = { p ->
                                                    mvm.openedFrom(p.metaId, provider = true)
                                                    detail = DetailRequest(p.type, p.metaId, null, p.videoId.takeIf { p.type == "series" && it != p.metaId })
                                                },
                                                onOpen = { openFromProvider(it) },
                                            )
                                        }
                                        "sports" -> SportsScreen(vm, tick, showHeader = false, onReplay = { c, p -> playCatchUpOn(c, p) }) { c -> watchChannel(c) }
                                        "playlists" -> LivePlaylists(
                                            vm = vm,
                                            onForm = { form = it },
                                            onWatch = { id ->
                                                vm.selectPlaylist(id)
                                                liveTab = "channels"
                                                liveTick++
                                            },
                                        )
                                        else -> LiveScreen(vm, playback, tick, onWatchChannel = { watchChannel(it) }) { watch(it) }
                                    }
                                }
                                LiveTabsHeader(liveTab, vm.guideStatus, films, tabFocus) { liveTab = it; liveTick++ }
                            }
                        }
                        Dest.Search -> SearchScreen(vm, playback, pageTick, mvm, { openTitle(it) }) { watchChannel(it) }
                        Dest.Settings -> SettingsScreen(
                            mvm = mvm,
                            initialSection = settingsSection,
                            vm = vm,
                            playback = playback,
                            focusTick = pageTick,
                        )
                    }
                    }
                    }
                    }
                    }
                }

                // What's playing in Music, floating at the bottom (focusable on the Music page).
                // (Now Playing is reached from the sidebar and the Music page's header; nothing pops up.)
                // Now Playing's artist name: over to their page in Music.
                LaunchedEffect(music.openArtist) {
                    if (music.openArtist != null) {
                        music.fullScreen = false
                        dest = Dest.Music
                    }
                }
                var railTick by remember { mutableIntStateOf(0) }
                LaunchedEffect(railLockUntil) {
                    val wait = railLockUntil - System.currentTimeMillis()
                    if (wait > 0) {
                        delay(wait)
                        railTick++
                    }
                }
                val navLocked = (railTick >= 0 && System.currentTimeMillis() < railLockUntil) || detail != null || playRequest != null || collectionOpen != null || rateAFew || WhatsNewState.notes != null
                val navDests = Dest.entries.filter { (!kids || (it != Dest.Live && it != Dest.Music)) && (it != Dest.Collections || (mvm.tmdb.enabled && mvm.settings.libraryCollections)) }
                val navProfile = mvm.currentProfile?.takeIf { profiles.size > 1 || it.kids }
                if (LookState.look == Look.Showcase) {
                    TopNav(
                        locked = navLocked,
                        dests = navDests,
                        profile = navProfile,
                        onProfiles = { choosingProfile = true },
                        current = dest,
                        updateReady = vm.update is UpdateState.Available,
                        railFocus = railFocus,
                        onOpenChange = { railFocused = it },
                        intended = { System.currentTimeMillis() - railIntentAt < 700 },
                        onStray = { requestContentFocus(0) },
                        onDown = { NavShortcuts.down() },
                        onSelect = { open(it) },
                    )
                } else {
                Sidebar(
                    locked = navLocked,
                    onRight = { requestContentFocus(0) },
                    dests = navDests,
                    profile = navProfile,
                    onProfiles = { choosingProfile = true },
                    current = dest,
                    updateReady = vm.update is UpdateState.Available,
                    railFocus = railFocus,
                    open = railFocused,
                    hidden = mvm.settings.hideSidebar,
                    onOpenChange = { railFocused = it },
                    intended = { System.currentTimeMillis() - railIntentAt < 700 },
                    onStray = { requestContentFocus(0) },
                    onSelect = { open(it) },
                    nowPlaying = music.current,
                    playing = music.playing,
                    onNowPlaying = {
                        railFocused = false
                        music.fullScreen = true
                    },
                )
                }
            }
        }

        // Now Playing, over everything (opened from the music bar).
        if (music.fullScreen && music.current != null) {
            NowPlayingScreen(music, lyricsOf = { t, d -> vm.musicDiscovery.lyrics(t, d) }, library = vm.musicLibrary) {
                music.fullScreen = false
                requestContentFocus()
            }
        }
        // A music video watched full screen, with its sound (from an artist page or Now Playing).
        music.watching?.let { v ->
            // An Apple preview is a plain file; a YouTube video falls back to the preview if it won't play,
            // and is never handed to YouTube's web player (it refuses most music videos).
            val apple = v.addonId == com.zapp.tv.data.MusicDiscovery.CLIP
            val lookup: suspend () -> String? = {
                vm.musicDiscovery.videoPreview(v.title, v.artist)
                    ?: vm.musicDiscovery.artistPreviews(v.artist).firstOrNull()?.url
            }
            FullTrailer(
                v.id, label = "Music video", maxHeight = 1080,
                directUrl = if (apple) v.streamUrl else null,
                fallbackUrl = if (apple) null else v.streamUrl,
                // YouTube refusing (a bot check) leaves Apple's preview of this video, or else of the artist's.
                fallbackLookup = if (apple) null else lookup,
                webFallback = false, stallMs = 20_000L,
            ) { music.closeVideo() }
        }
        if (choosingProfile && profiles.isNotEmpty()) {
            WhoIsWatching(
                ready = !launching,
                profiles = profiles,
                currentId = mvm.settings.profileId,
                canClose = true,
                onPick = { pickProfile(it) },
                onClose = {
                    choosingProfile = false
                    requestContentFocus()
                },
            )
        }
        pinFor?.let { p ->
            PinPad(
                title = "PIN for ${p.name}",
                subtitle = null,
                check = { mvm.pinMatches(p, it) },
                onDone = { useProfile(p) },
                onCancel = { pinFor = null },
            )
        }
        if (settingsPin) {
            val main = profiles.firstOrNull { it.id == 1L }
            PinPad(
                title = "Settings are locked",
                subtitle = "Enter ${main?.name ?: "the main profile"}'s PIN",
                check = { pin -> main != null && mvm.pinMatches(main, pin) },
                onDone = {
                    settingsPin = false
                    dest = Dest.Settings
                    requestContentFocus()
                },
                onCancel = { settingsPin = false },
            )
        }
        if (mvm.settings.showFps) FrameCounter(Modifier.align(Alignment.TopCenter).padding(top = 8.dp))

        WrappedState.open?.let { period ->
            WrappedScreen(period) {
                WrappedState.open = null
                requestContentFocus()
            }
        }
        WhatsNewState.notes?.let { notes ->
            WhatsNewScreen(notes) {
                WhatsNewState.notes = null
                mvm.settings.lastVersionSeen = com.zapp.tv.BuildConfig.VERSION_NAME
                requestContentFocus()
            }
        }
        // Switching profile: their avatar while their Home gets ready behind it.
        switchingTo?.let { p ->
            SwitchingScreen(p, ready = { HomeReady.ready }) {
                switchingTo = null
                StartFocus.fresh = true
                requestContentFocus(0)
            }
        }

        // Opening animation (once per launch) while Home loads behind it.
        if (launching) {
            LaunchScreen(
                sound = mvm.settings.startupSound,
                ready = { HomeReady.ready || dest != Dest.Home },
                onSettled = { introHold = false },
                onDone = {
                    launching = false
                    StartFocus.fresh = true
                    requestContentFocus(0)
                },
            )
        }

        form?.let { xtream ->
            PlaylistForm(
                xtream = xtream,
                vm = vm,
                onDone = {
                    form = null
                    dest = Dest.Live
                    requestContentFocus(400)
                },
                onCancel = {
                    form = null
                    requestContentFocus()
                },
            )
        }

        // After an update: what changed, once, as soon as the opening animation is done.
        val pendingNotes = rememberPendingNotes(mvm.settings)
        LaunchedEffect(launching) {
            if (!launching && pendingNotes.isNotEmpty() && WhatsNewState.notes == null) {
                delay(400)
                WhatsNewState.notes = pendingNotes
            }
        }

        // "Start on the last channel": once the opening animation (and profile choice) is done,
        // the last channel plays full screen. Not after an update (What's new shows instead), nor for kids.
        var autoStarted by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(launching, choosingProfile, pinFor, switchingTo) {
            if (autoStarted || launching || choosingProfile || pinFor != null || switchingTo != null) return@LaunchedEffect
            autoStarted = true
            if (!vm.settings.startLastChannel || kids || pendingNotes.isNotEmpty()) return@LaunchedEffect
            val channel = withTimeoutOrNull(5_000) {
                vm.scope.first { it != null }
                vm.lastWatchedChannel()
            } ?: return@LaunchedEffect
            dest = Dest.Live
            watchChannel(channel)
        }

        if (rateAFew) {
            RateAFewScreen(mvm) {
                rateAFew = false
                lockRail()
                requestContentFocus()
            }
        }

        // A franchise showcase, with its theme tune (silent while a title, sources or player is on top).
        collectionOpen?.let { cid ->
            CollectionScreen(
                mvm = mvm,
                collectionId = cid,
                focusTick = collectionTick,
                musicAllowed = detail == null && playRequest == null && !vodOpen && !playerOpen && TrailerGate.appVisible,
                onOpen = { m -> openTitle(m) },
                onClose = {
                    lockRail()
                    collectionOpen = null
                    requestContentFocus()
                },
            )
        }

        // Details fade in over the page and fade away again (a plain fade, no zoom).
        var shownDetail by remember { mutableStateOf<DetailRequest?>(null) }
        if (detail != null) shownDetail = detail
        AnimatedVisibility(
            visible = detail != null,
            modifier = noFocusBehind,
            enter = fadeIn(tween(140)),
            // Gone from sight in a tenth of a second, but only taken away once the page underneath has
            // focus back on the title you opened. (Taken away first, focus fell on whichever card the
            // system picked, and the page then took that for the one you were on.)
            exit = fadeOut(androidx.compose.animation.core.keyframes { durationMillis = 320; 0f at 100 }),
        ) {
            shownDetail?.let { d -> androidx.compose.runtime.key(d.type, d.id) {
                fun back() {
                    if (detailBack.isNotEmpty()) {
                        detail = detailBack.removeAt(detailBack.lastIndex)
                    } else {
                        lockRail()
                        detail = null
                        requestContentFocus(40)
                    }
                }
                val openFromPage: (com.zapp.tv.addons.MetaPreview) -> Unit = { m ->
                    detail?.let { cur -> if (cur.id != m.id) detailBack.add(cur.copy(returnTo = null)) }
                    detail = DetailRequest(m.type, m.id, m)
                }
                val credits = d.credits
                if (credits != null) {
                    // Someone's page, or a network's or studio's: under any title opened from it.
                    CreditsScreen(
                        mvm = mvm,
                        ref = credits,
                        place = d.place ?: remember { CreditsPlace() },
                        focusTick = detailTick,
                        onOpen = openFromPage,
                        onClose = { back() },
                    )
                } else {
                    DetailScreen(
                        mvm = mvm,
                        request = d,
                        focusTick = detailTick,
                        onPlay = { playRequest = it },
                        onOpenTitle = openFromPage,
                        onSearchPerson = { name ->
                            detail = null
                            collectionOpen = null
                            vm.setSearch(name)
                            open(Dest.Search)
                        },
                        onCredits = { ref, from ->
                            detail?.let { cur -> detailBack.add(cur.copy(returnTo = from)) }
                            val id = ref.personId?.let { "person:$it" } ?: "company:${ref.company?.id}:${ref.company?.network}"
                            detail = DetailRequest("credits", id, null, credits = ref, place = CreditsPlace())
                        },
                        onClose = { back() },
                    )
                }
            } }
        }

        // Gentle dark corners over the pages (not over a film).
        if (!FocusStyle.lite) Vignette()
        }
        }

        val pr = playRequest
        if (pr != null && !vodOpen) androidx.compose.runtime.key(pr.attempt) {
            SourcesOverlay(
                mvm = mvm,
                request = pr,
                onPick = { stream, byHand ->
                    pickedByHand = byHand
                    startStream(pr, stream)
                },
                onClose = {
                    cancelStart()
                    lockRail()
                    playRequest = null
                    requestContentFocus()
                },
                starting = starting,
            )
        }

        // A version that never shows a picture: after a while, the next one.
        if (vodOpen && pr != null && playback.media != null && !pr.videoId.startsWith("catchup:")) {
            val stuckFor = currentStream
            LaunchedEffect(stuckFor, vodOpen) {
                if (stuckFor == null) return@LaunchedEffect
                delay(STUCK_AFTER_MS)
                if (vodOpen && currentStream === stuckFor && streamStartedAt == 0L && playback.media != null) {
                    versionFailed(pr, "That version took too long to start.", pr.resumeMs)
                }
            }
        }
        if (vodOpen && pr != null && playback.media != null) {
            VodPlayer(
                vm = vm,
                mvm = mvm,
                playback = playback,
                request = pr,
                onFirstFrame = {
                    currentStream?.let { s ->
                        if (streamStartedAt == 0L) {
                            streamStartedAt = System.currentTimeMillis()
                            mvm.sourceStats.started(s, streamStartedAt - streamPickedAt)
                        }
                    }
                },
                onChooseSource = {
                    // Switching away within two minutes of it starting counts against that source.
                    currentStream?.let { s -> if (streamStartedAt > 0 && System.currentTimeMillis() - streamStartedAt < 120_000) mvm.sourceStats.switchedAway(s) }
                    val at = playback.player.currentPosition
                    vodOpen = false
                    playback.stopAndLetGoOfPicture()
                    // The list names the version you were watching "Now playing".
                    playRequest = pr.copy(resumeMs = at, autoPlay = false, playingKey = currentSourceKey)
                },
                onLighter = {
                    // This version keeps stopping to load: a lighter one, from where you are.
                    val s = currentStream
                    val at = playback.player.currentPosition.takeIf { it > 0 } ?: pr.resumeMs
                    cancelStart()
                    vodOpen = false
                    playback.stopAndLetGoOfPicture()
                    currentStream = null
                    playRequest = pr.copy(
                        resumeMs = at, autoPlay = true, attempt = 0, notice = null, playingKey = null,
                        failed = pr.failed + listOfNotNull(currentSourceKey),
                        lighter = s?.let { LighterThan(it.addonName, it.sizeBytes, it.qualityRank) } ?: LighterThan("", 0L, Int.MAX_VALUE),
                    )
                },
                onDolbyVisionOnly = {
                    val others = !pickedByHand && mvm.settings.autoRetry && pr.attempt + 1 < MAX_TRIES &&
                        mvm.hasPlainVersion(pr.meta.type, pr.videoId, pr.failed + listOfNotNull(currentSourceKey))
                    if (others) versionFailed(pr, "That version is only in Dolby Vision.", pr.resumeMs, fault = false)
                    else vm.showToast("This version is only in Dolby Vision.")
                },
                onSourceFailed = {
                    val at = playback.player.currentPosition.takeIf { streamStartedAt > 0 && it > 0 } ?: pr.resumeMs
                    versionFailed(pr, if (streamStartedAt > 0) "That version stopped working." else "That version wouldn't play.", at)
                },
                onPlaySuggestion = { m ->
                    vodOpen = false
                    // A film plays straight away; a series opens its page first, so the picture is let go of.
                    if (m.type == "movie") playback.stop() else playback.stopAndLetGoOfPicture()
                    if (m.type == "movie") {
                        playRequest = PlayRequest(m, null, emptyList(), 0, mvm.settings.autoPlayFirst)
                    } else {
                        playRequest = null
                        detail = DetailRequest(m.type, m.id, m)
                    }
                },
                onSuggestionDetails = { m ->
                    vodOpen = false
                    playRequest = null
                    playback.stopAndLetGoOfPicture()
                    detail = DetailRequest(m.type, m.id, m)
                },
                onPlayNext = { next ->
                    vodOpen = false
                    playback.stop()
                    // A new episode starts at the beginning: nothing that belonged to the last one carries over
                    // (its synced "start at 45%", sources that failed for it, retry count, lighter-version search).
                    playRequest = pr.copy(
                        video = next, resumeMs = 0, resumePercent = null, failed = emptySet(),
                        attempt = 0, notice = null, lighter = null, autoPlay = true, playingKey = null,
                    )
                },
                onPlayEpisode = { v, p ->
                    vodOpen = false
                    playback.stop()
                    // As for the next episode, but one you'd already started carries on from where you left it.
                    val begun = p?.takeIf { !it.watched }
                    playRequest = pr.copy(
                        video = v, resumeMs = begun?.position ?: 0L, resumePercent = begun?.percent?.takeIf { it > 0 }, failed = emptySet(),
                        attempt = 0, notice = null, lighter = null, autoPlay = true, playingKey = null,
                    )
                },
                onClose = {
                    cancelStart()
                    vodOpen = false
                    playRequest = null
                    playback.stopAndLetGoOfPicture()
                    requestContentFocus(60)
                },
            )
        }

        mvm.busy?.let { BusyOverlay(it) }
        // While a film is starting, the sources screen shows this itself.
        mvm.resolving?.let {
            if (playRequest == null || vodOpen) {
                // Back always gets you out (a slow debrid service used to leave this on screen until it answered).
                BackHandler { cancelStart() }
                BusyOverlay(it)
            }
        }

        if (playerOpen && playback.channel != null) {
            val rows = vm.channels.collectAsLazyPagingItems()
            PlayerOverlay(
                vm = vm,
                playback = playback,
                rows = rows,
                onClose = {
                    playerOpen = false
                    requestContentFocus(60)
                },
                onRestart = { c, p ->
                    playerOpen = false
                    playCatchUpOn(c, p)
                },
            )
        }

        vm.busy?.let { BusyOverlay(it) }

        // A reminder's programme is starting: offer to switch to it, whatever's on.
        vm.dueReminder?.let { r ->
            if (kids) {
                LaunchedEffect(r) { vm.dismissReminder() }
            } else {
                ReminderPopup(
                    reminder = r,
                    onWatch = {
                        vm.dismissReminder()
                        coroutineScope.launch {
                            val channel = vm.channelFor(r)
                            if (channel == null) {
                                vm.showToast("${r.channelName} isn't in your playlist any more")
                                return@launch
                            }
                            // A film or episode keeps your place, as when you close it.
                            if (vodOpen) {
                                playback.media?.let { m ->
                                    val d = playback.player.duration
                                    if (d > 0) mvm.saveProgress(m, playback.player.currentPosition, d)
                                }
                                vodOpen = false
                                playRequest = null
                                playback.stop()
                            }
                            // (Browsing every playlist together already includes it.)
                            if (vm.scope.value?.let { it.all || it.playlistId == r.playlistId } != true) vm.selectPlaylist(r.playlistId)
                            dest = Dest.Live
                            watchChannel(channel)
                        }
                    },
                    onDismiss = { vm.dismissReminder() },
                )
            }
        }

        ToastHost(
            message = vm.toast,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp),
        )
        // The screensaver, over everything.
        AnimatedVisibility(visible = saverOn, enter = fadeIn(tween(1_200)), exit = fadeOut(tween(300))) {
            val progress by mvm.continueWatching.collectAsState()
            val library by mvm.library.collectAsState()
            val slides = remember { saverSlides(progress, library) }
            Screensaver(slides)
        }
        // A film finished without being asked how it was: asked now, over the details page, once the player has gone.
        val askAfter = RatePrompt.pending
        if (askAfter != null && !vodOpen && playRequest == null) {
            RateAskDialog(mvm, askAfter) { RatePrompt.pending = null }
        }
        // The speed meter (Settings, Appearance), over everything.
        if (mvm.settings.speedMeter) SpeedMeter(Modifier.align(Alignment.TopEnd))
        // The trailer diagnostics panel (Settings, Appearance), over everything; never takes focus.
        TrailerDiagnosticsOverlay(Modifier.align(Alignment.TopStart).padding(start = 24.dp, top = 24.dp))
    }
}

/** Live TV's title row: the Channels, TV guide, Sports and Playlists tabs, the guide status and a clock. */
@Composable
internal fun LiveTabsHeader(tab: String, guideStatus: String?, films: Boolean, tabFocus: FocusRequester, onTab: (String) -> Unit) {
    val now = rememberNow(15_000)
    val timeFormat = rememberTimeFormat()
    Row(
        Modifier
            .fillMaxWidth()
            .height(LiveTabsHeight)
            .padding(start = 28.dp, end = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Live TV", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
        Spacer(Modifier.width(if (films) 16.dp else 20.dp))
        Segmented(
            listOf("channels" to "Channels", "guide" to (if (films) "Guide" else "TV guide")) + (if (films) listOf("movies" to "Movies", "series" to "Series") else emptyList()) +
                listOf("sports" to "Sports", "playlists" to "Playlists"),
            tab,
            side = if (films) 15.dp else 20.dp,
            chosenFocus = tabFocus,
            onChange = onTab,
        )
        Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterEnd) {
            if (guideStatus != null) Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = ZappColors.Dim, strokeWidth = 1.5.dp, modifier = Modifier.size(12.dp))
                // (With Movies and Series there's no room for the words.)
                if (!films) {
                    Spacer(Modifier.width(8.dp))
                    Text(guideStatus, color = ZappColors.Dim, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
                Spacer(Modifier.width(14.dp))
            }
        }
        HeaderShortcuts()
        Spacer(Modifier.width(14.dp))
        Text(timeFormat.format(now), fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold)
    }
}

/** Icon rail that opens into a labelled menu while the remote is on it. */
@Composable
private fun Sidebar(
    locked: Boolean,
    onRight: () -> Unit,
    dests: List<Dest>,
    profile: com.zapp.tv.data.Profile?,
    onProfiles: () -> Unit,
    current: Dest,
    updateReady: Boolean,
    railFocus: FocusRequester,
    open: Boolean,
    /** "Hide sidebar until Left" (Settings, Appearance): shut, the rail rests just off the left edge. */
    hidden: Boolean = false,
    onOpenChange: (Boolean) -> Unit,
    intended: () -> Boolean,
    onStray: () -> Unit,
    onSelect: (Dest) -> Unit,
    nowPlaying: com.zapp.tv.data.MusicTrack? = null,
    playing: Boolean = false,
    onNowPlaying: () -> Unit = {},
) {
    var hasFocus by remember { mutableStateOf(false) }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = rememberCoroutineScope()
    // Picking a page shuts the sidebar at once (the new page can be busy for its first frames,
    // which made the slide look slow); moving off it still slides.
    var snapShut by remember { mutableStateOf(false) }
    LaunchedEffect(open) { if (open) snapShut = false }
    // Cinema's small capitals need less room, so its open sidebar is narrower.
    val openWidth = if (LookState.look == Look.Cinema) 184.dp else RailOpenWidth
    val width by animateDpAsState(if (open) openWidth else RailWidth, if (snapShut) androidx.compose.animation.core.snap() else tween(140), label = "rail")
    // Hidden: shut, the whole rail sits just off the left edge. It is still there (not drawn, not
    // removed), so the remote's Left finds it as it always did, and it slides in as it opens.
    val shift by animateDpAsState(if (hidden && !open) RailWidth else 0.dp, if (snapShut) androidx.compose.animation.core.snap() else tween(140), label = "railShift")
    // The selection bar follows the title's colour too, so the sidebar matches the page.
    val sideTint by androidx.compose.animation.animateColorAsState(
        (if (FocusStyle.artGlow && !FocusStyle.lite && ZappColors.palette.accent == null) ArtTint.color else null) ?: ZappColors.AccentFrom,
        tween(GLOW_MS),
        label = "sideTint",
    )
    val scrim by androidx.compose.animation.core.animateFloatAsState(if (open) 1f else 0f, if (snapShut) androidx.compose.animation.core.snap() else tween(140), label = "scrim")
    // Each Look has its own sidebar: Cinema sharp corners, a gold marker and credit-style labels;
    // Bold streaming a solid panel, a thick red marker and heavier type; Adaptive art a panel and
    // marker in the colour of the title you're on, with rounder items. Axon is as it was.
    val look = LookState.look
    // (The corners themselves follow the Look inside FocusSurface.)
    val itemShape = RoundedCornerShape(12.dp)
    val scrimBase = if (look == Look.Adaptive) androidx.compose.ui.graphics.lerp(ZappColors.Bg, sideTint, 0.16f) else ZappColors.Bg
    // (Asked for only while drawing: the colour is on the move for a second after every title you rest on.)
    val markBrush: () -> Brush = {
        when (look) {
            Look.Cinema -> androidx.compose.ui.graphics.SolidColor(LookState.Gold)
            Look.Bold -> androidx.compose.ui.graphics.SolidColor(ZappColors.AccentFrom)
            else -> Brush.verticalGradient(listOf(sideTint, ZappColors.Accent))
        }
    }
    // Adaptive art: where each item is, so the edge line can glow beside the page you're on.
    val mids = remember { androidx.compose.runtime.mutableStateMapOf<Dest, Float>() }
    var lineTop by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val selectedIcon = when (look) {
        Look.Cinema -> LookState.Gold
        Look.Bold -> Color.White
        Look.Adaptive -> androidx.compose.ui.graphics.lerp(sideTint, Color.White, 0.35f)
        Look.Axon, Look.Showcase -> ZappColors.Text
    }
    // One highlight that glides from item to item (instead of each item lighting up on its own).
    // Each item says where it is; the one with focus is where the highlight heads.
    val glideBounds = remember { androidx.compose.runtime.mutableStateMapOf<Any, androidx.compose.ui.geometry.Rect>() }
    var glideOn by remember { mutableStateOf<Any?>(null) }
    var colOrigin by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val glideY = remember { androidx.compose.animation.core.Animatable(0f) }
    val glideH = remember { androidx.compose.animation.core.Animatable(0f) }
    var glideShown by remember { mutableStateOf(false) }
    val glideTarget = glideOn?.let { glideBounds[it] }
    LaunchedEffect(glideTarget?.top, glideTarget?.height) {
        val t = glideTarget ?: return@LaunchedEffect
        if (!glideShown || FocusStyle.lite) {
            // Arriving from the page: it appears where you land, no glide.
            glideY.snapTo(t.top)
            glideH.snapTo(t.height)
            glideShown = true
        } else {
            launch { glideY.animateTo(t.top, tween(170, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
            launch { glideH.animateTo(t.height, tween(170, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
        }
    }
    val glideAlpha by androidx.compose.animation.core.animateFloatAsState(if (glideOn != null) 1f else 0f, tween(110), label = "glide")
    LaunchedEffect(glideOn) { if (glideOn == null) { delay(120); if (glideOn == null) glideShown = false } }
    val glideShape = remember(LookState.look) { lookShape(itemShape) }
    fun Modifier.glides(key: Any): Modifier = this
        .onGloballyPositioned { c ->
            val p = c.positionInRoot()
            val r = androidx.compose.ui.geometry.Rect(p.x, p.y, p.x + c.size.width, p.y + c.size.height)
            if (glideBounds[key] != r) glideBounds[key] = r
        }
        .onFocusChanged { if (it.isFocused) glideOn = key else if (glideOn == key) glideOn = null }

    // Closed: a slim column of icons floating over the page. Open: labels slide out over a soft fade.
    androidx.compose.foundation.layout.BoxWithConstraints(
        Modifier
            .width(openWidth + 120.dp)
            .fillMaxHeight()
            .graphicsLayer { translationX = -shift.toPx() },
    ) {
        // Everything keeps its size unless the column wouldn't fit (the Now Playing cover is one more
        // item): then the gaps and rows shrink evenly, to four fifths at the least, so Settings at the
        // bottom is never squashed.
        val itemH = when (look) { Look.Cinema -> 38.dp; Look.Bold -> 36.dp; else -> 42.dp }
        val others = dests.count { it != Dest.Settings }
        val needed = 52.dp + 24.dp + (if (profile != null) 62.dp else 0.dp) + (if (nowPlaying != null) 54.dp else 0.dp) +
            itemH * others + 4.dp * (others - 1).coerceAtLeast(0) + (if (Dest.Settings in dests) itemH + 6.dp else 0.dp)
        val fit = (maxHeight.value / needed.value).coerceIn(0.8f, 1f)
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = scrim }
                .background(
                    Brush.horizontalGradient(
                        0f to scrimBase.copy(alpha = 0.97f),
                        0.55f to scrimBase.copy(alpha = if (look == Look.Bold) 0.95f else 0.85f),
                        1f to Color.Transparent,
                    ),
                ),
        )
        if (look == Look.Cinema) {
            // A fine gold line down the edge of the open panel.
            Box(
                Modifier
                    .padding(start = width)
                    .width(1.dp)
                    .fillMaxHeight()
                    .graphicsLayer { alpha = scrim }
                    .background(Brush.verticalGradient(0f to Color.Transparent, 0.5f to LookState.Gold.copy(alpha = 0.35f), 1f to Color.Transparent)),
            )
        }
        if (look == Look.Adaptive) {
            // A line in the title's colour down the panel's edge, brightest beside the page you're on.
            Box(
                Modifier
                    .padding(start = width)
                    .width(2.dp)
                    .fillMaxHeight()
                    .graphicsLayer { alpha = scrim }
                    .onGloballyPositioned { lineTop = it.positionInRoot().y }
                    .drawBehind {
                        val h = size.height
                        val m = (((mids[current] ?: (lineTop + h / 2f)) - lineTop) / h).coerceIn(0f, 1f)
                        val a = (m - 0.28f).coerceIn(0.01f, 0.98f)
                        val b = m.coerceIn(a + 0.001f, 0.99f)
                        val c = (m + 0.28f).coerceIn(b + 0.001f, 0.999f)
                        drawRect(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                a to sideTint.copy(alpha = 0.12f),
                                b to sideTint.copy(alpha = 0.95f),
                                c to sideTint.copy(alpha = 0.12f),
                                1f to Color.Transparent,
                            ),
                        )
                    },
            )
        }
        Column(
            Modifier
                .movingWidth { width }
                .fillMaxHeight()
                // The whole sidebar (destinations, Settings and the profile) opens while the remote
                // is anywhere on it, and closes the moment focus leaves it.
                .onFocusChanged {
                    if (it.hasFocus == hasFocus) return@onFocusChanged
                    hasFocus = it.hasFocus
                    when {
                        !it.hasFocus -> onOpenChange(false)
                        intended() -> onOpenChange(true)
                        else -> onStray() // landed here by accident: back to the page, closed
                    }
                }
                .focusProperties { enter = { if (current in dests) railFocus else FocusRequester.Default } }
                .onPreviewKeyEvent { e ->
                    // Right goes back to where you were on the page. If the page can't take focus
                    // (still loading), focus moves right anyway, so the sidebar always closes.
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.DirectionRight) {
                        onOpenChange(false)
                        onRight()
                        scope.launch {
                            delay(220)
                            if (hasFocus) focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right)
                        }
                        true
                    } else {
                        false
                    }
                }
                .focusGroup()
                .wrapFocus()
                .onGloballyPositioned { colOrigin = it.positionInRoot() }
                .drawBehind {
                    val t = glideTarget ?: return@drawBehind
                    if (glideAlpha <= 0.01f) return@drawBehind
                    val outline = glideShape.createOutline(androidx.compose.ui.geometry.Size(t.width, glideH.value), layoutDirection, this)
                    drawContext.canvas.save()
                    drawContext.canvas.translate(t.left - colOrigin.x, glideY.value - colOrigin.y)
                    drawOutline(outline, ZappColors.Focus.copy(alpha = ZappColors.Focus.alpha * glideAlpha))
                    drawContext.canvas.restore()
                }
                .padding(start = 16.dp, end = 12.dp, top = 26.dp * fit, bottom = 26.dp * fit),
        ) {
            Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                LogoMark(24.dp)
                AnimatedVisibility(visible = open, enter = fadeIn(tween(120)), exit = fadeOut(tween(70))) {
                    WordMark(17.dp, Modifier.padding(start = 11.dp))
                }
            }
            // Who's watching, at the top: tap to switch profile.
            if (profile != null) {
                Spacer(Modifier.height(18.dp * fit))
                FocusSurface(
                    onClick = onProfiles,
                    modifier = Modifier
                        .focusProperties { canFocus = !locked }
                        .width(if (open) openWidth - 28.dp else 44.dp)
                        .glides("profile"),
                    shape = itemShape,
                    focusScale = 1f,
                    focusColor = Color.Transparent,
                ) { focused ->
                    Row(Modifier.height(44.dp * fit).padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(profile, 28.dp)
                        AnimatedVisibility(visible = open, enter = fadeIn(tween(120)), exit = fadeOut(tween(70))) {
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(profile.name, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, color = if (focused) ZappColors.OnFocus else ZappColors.Text, maxLines = 1)
                                Text("Switch profile", fontSize = TextSize.Label, color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, maxLines = 1)
                            }
                        }
                    }
                }
            }
            // What's playing in Music: its cover, and OK opens Now Playing (from any page).
            if (nowPlaying != null) {
                Spacer(Modifier.height(10.dp * fit))
                FocusSurface(
                    onClick = onNowPlaying,
                    modifier = Modifier
                        .focusProperties { canFocus = !locked }
                        .width(if (open) openWidth - 28.dp else 44.dp)
                        .glides("now"),
                    shape = itemShape,
                    focusScale = 1f,
                    focusColor = Color.Transparent,
                ) { focused ->
                    Row(Modifier.height(44.dp * fit).padding(start = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(32.dp).clip(RoundedCornerShape(7.dp)).background(Color(0x22FFFFFF))) {
                            nowPlaying.artwork?.let { coil3.compose.AsyncImage(model = it, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                        }
                        AnimatedVisibility(visible = open, enter = fadeIn(tween(120)), exit = fadeOut(tween(70))) {
                            Column(Modifier.padding(start = 12.dp)) {
                                Text(nowPlaying.title, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, color = if (focused) ZappColors.OnFocus else ZappColors.Text, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(if (playing) "Now playing" else "Paused", fontSize = TextSize.Label, color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            @Composable
            fun Item(d: Dest) {
                    val selected = d == current
                    FocusSurface(
                        onClick = {
                            snapShut = true
                            onOpenChange(false)
                            onSelect(d)
                        },
                        modifier = Modifier
                            .focusProperties { canFocus = !locked }
                            .width(if (open) openWidth - 28.dp else 44.dp)
                            .onGloballyPositioned { mids[d] = it.positionInRoot().y + it.size.height / 2f }
                            .glides(d),
                        focusRequester = if (selected) railFocus else null,
                        shape = itemShape,
                        focusScale = 1f,
                        focusColor = Color.Transparent,
                    ) { focused ->
                        // Colours ease across with the highlight, so nothing flashes as it passes.
                        val iconColor by androidx.compose.animation.animateColorAsState(
                            when {
                                focused -> ZappColors.OnFocus
                                selected -> selectedIcon
                                else -> ZappColors.Faint
                            },
                            tween(if (FocusStyle.lite) 0 else 150),
                            label = "railIcon",
                        )
                        val labelColor by androidx.compose.animation.animateColorAsState(
                            when {
                                focused -> ZappColors.OnFocus
                                selected -> if (look == Look.Axon) ZappColors.Text else selectedIcon
                                else -> ZappColors.Dim
                            },
                            tween(if (FocusStyle.lite) 0 else 150),
                            label = "railLabel",
                        )
                        Row(
                            // Cinema and Bold are a little more compact.
                            Modifier.height(itemH * fit),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            // The current page: a short gradient bar beside its icon.
                            Box(
                                Modifier
                                    .padding(start = 3.dp)
                                    .width(when (look) { Look.Cinema -> 2.dp; Look.Bold -> 3.dp; else -> 3.dp })
                                    .height(when (look) { Look.Cinema -> 16.dp; Look.Bold -> 18.dp; Look.Adaptive -> 18.dp; Look.Axon, Look.Showcase -> 16.dp })
                                    .clip(RoundedCornerShape(50))
                                    .drawBehind { if (selected && !focused) drawRect(markBrush()) },
                            )
                            Box(Modifier.padding(start = 8.dp)) {
                                GlyphIcon(
                                    d.glyph,
                                    iconColor,
                                    if (look == Look.Cinema || look == Look.Bold) 18.dp else 20.dp,
                                )
                                if (d == Dest.Settings && updateReady) {
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .size(6.dp)
                                            .background(ZappColors.Accent, RoundedCornerShape(50)),
                                    )
                                }
                            }
                            AnimatedVisibility(visible = open, enter = fadeIn(tween(120)), exit = fadeOut(tween(70))) {
                                Text(
                                    if (look == Look.Cinema) d.label.uppercase() else d.label,
                                    color = labelColor,
                                    fontSize = when (look) { Look.Cinema -> TextSize.Label; Look.Bold -> TextSize.Body * 0.92f; else -> TextSize.Body },
                                    letterSpacing = if (look == Look.Cinema) 1.2.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                                    fontWeight = if (look == Look.Bold) (if (selected) FontWeight.Bold else FontWeight.Medium)
                                    else if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    modifier = Modifier.padding(start = 14.dp),
                                )
                            }
                        }
                    }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp * fit)) {
                dests.filter { it != Dest.Settings }.forEach { Item(it) }
            }
            Spacer(Modifier.weight(1.3f))
            // Settings stays at the bottom.
            if (Dest.Settings in dests) {
                Item(Dest.Settings)
                Spacer(Modifier.height(6.dp * fit))
            }
        }
    }
}

/** How long a version may take to show its first picture before the next one is tried. */
const val STUCK_AFTER_MS = 45_000L
