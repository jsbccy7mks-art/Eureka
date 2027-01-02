package com.zapp.tv.ui

import androidx.compose.foundation.layout.requiredSize
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.blur
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Player
import com.zapp.tv.addons.Video
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class VodPanel { None, Controls, Audio, Subtitles, SubStyle, Details, Episodes, Scene }

/**
 * Player for films and episodes.
 * Left/Right: back 10 s / forward 10 s (hold to go faster). OK: controls. Play/Pause works anywhere.
 * Progress is saved as you watch, so you can resume later.
 */
@Composable
fun VodPlayer(
    vm: AppViewModel,
    mvm: MediaViewModel,
    playback: Playback,
    request: PlayRequest,
    onChooseSource: () -> Unit,
    onFirstFrame: () -> Unit = {},
    onPlayNext: (Video) -> Unit,
    /** Another episode picked from the list, with how far you'd got in it (null: not started). */
    onPlayEpisode: (Video, com.zapp.tv.data.WatchProgress?) -> Unit = { v, _ -> onPlayNext(v) },
    /** From the end screen: play a suggestion, or open its details. */
    onPlaySuggestion: (com.zapp.tv.addons.MetaPreview) -> Unit = {},
    onSuggestionDetails: (com.zapp.tv.addons.MetaPreview) -> Unit = {},
    onClose: () -> Unit,
    onSourceFailed: () -> Unit = {},
    /** The version playing is only in Dolby Vision, and Settings says not to play that. */
    onDolbyVisionOnly: () -> Unit = {},
    /** Switch to a lighter version, from where you are (this one keeps stopping to load). */
    onLighter: (() -> Unit)? = null,
) {
    val info = playback.media ?: return
    val player = playback.player
    val view = LocalView.current
    val focus = remember { FocusRequester() }
    var panel by remember { mutableStateOf(VodPanel.None) }
    var barTick by remember { mutableIntStateOf(0) }
    var barVisible by remember { mutableStateOf(false) }
    // When a key was last pressed (not state: a press shouldn't rebuild the whole player).
    val lastKey = remember { longArrayOf(System.currentTimeMillis()) }
    // The controls' first button, and whether the player itself (not a control) holds focus.
    val controlsEntry = remember { FocusRequester() }
    var rootFocused by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var nextCard by remember(info.videoId) { mutableStateOf(false) }
    val currentInfo by rememberUpdatedState(info)
    val next = remember(request.videoId) { request.video?.let { mvm.nextEpisode(request.videos, it.id) } }
    // Until the first picture appears, the Zapp starting screen stays up (it carries on from the
    // sources screen, so starting a film looks like one smooth step).
    var started by remember(info.videoId) { mutableStateOf(false) }
    LaunchedEffect(started) { if (started) onFirstFrame() }
    LaunchedEffect(info.videoId) {
        var playingFor = 0
        while (!started) {
            delay(250)
            playingFor = if (player.isPlaying) playingFor + 1 else 0
            if (playingFor >= 6) started = true // fallback if no first-frame signal arrives
        }
    }

    fun save() {
        val d = player.duration
        if (d > 0 && d != C.TIME_UNSET) {
            mvm.saveProgress(currentInfo, player.currentPosition, d)
            if (player.currentPosition >= d * 0.9) next?.let { mvm.markUpNext(currentInfo, it, request.video) }
        }
    }

    fun percentNow(): Double {
        val d = player.duration
        return if (d > 0 && d != C.TIME_UNSET) player.currentPosition * 100.0 / d else 0.0
    }

    // Save before leaving: the player stops right after these, so the position must be read first.
    fun close() {
        save()
        mvm.scrobble("stop", currentInfo, percentNow(), player.duration.coerceAtLeast(0))
        onClose()
    }

    fun playNext(v: Video) {
        save()
        mvm.scrobble("stop", currentInfo, percentNow(), player.duration.coerceAtLeast(0))
        onPlayNext(v)
    }

    fun playEpisode(v: Video, p: com.zapp.tv.data.WatchProgress?) {
        save()
        mvm.scrobble("stop", currentInfo, percentNow(), player.duration.coerceAtLeast(0))
        onPlayEpisode(v, p)
    }

    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val matchScope = androidx.compose.runtime.rememberCoroutineScope()
    DisposableEffect(Unit) {
        playback.fullscreen = true
        view.keepScreenOn = true
        // Frame rate / resolution matching: once per video, from its first known format.
        var matchedFor: String? = null
        fun matchDisplay() {
            val a = activity ?: return
            val f = player.videoFormat ?: return
            if (matchedFor == currentInfo.videoId) return
            // Already matched before it started (the usual way now): leave the TV alone.
            if (DisplayMatch.matchedVideo == currentInfo.videoId) {
                matchedFor = currentInfo.videoId
                return
            }
            if (f.frameRate <= 0f && f.height <= 0) return
            matchedFor = currentInfo.videoId
            if (f.frameRate > 0f) {
                DisplayMatch.videoFps = com.zapp.tv.data.FrameRateProbe.snap(f.frameRate, 1_000_000f / f.frameRate)
                DisplayMatch.videoFpsMeasured = false
            }
            // Couldn't be matched before it started: hold it while the TV switches, then carry on.
            // Settings, Playback, Advanced: Dolby Vision films may keep the TV's own refresh rate.
            val dolbyVision = f.sampleMimeType == androidx.media3.common.MimeTypes.VIDEO_DOLBY_VISION || f.codecs?.startsWith("dvh") == true ||
                f.codecs?.startsWith("dva") == true
            val matchRate = mvm.settings.matchFrameRate && !(mvm.settings.dvKeepRefresh && dolbyVision)
            matchScope.launch {
                playback.holdForDisplay()
                DisplayMatch.switchAndWait(a, DisplayMatch.videoFps ?: f.frameRate, f.height, matchRate, mvm.settings.matchResolution, mvm.settings.doubleRates)
                playback.letGoAfterDisplay()
            }
        }
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                started = true
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                matchDisplay()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    save()
                    mvm.scrobble("stop", currentInfo, 100.0, player.duration.coerceAtLeast(0))
                    ended = true
                }
            }

            // Tell Simkl when watching starts and pauses, so Nuvio and other apps see it.
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                paused = !isPlaying && player.playbackState == Player.STATE_READY && !player.playWhenReady
                if (isPlaying) {
                    mvm.scrobble("start", currentInfo, percentNow(), player.duration.coerceAtLeast(0))
                } else if (player.playbackState == Player.STATE_READY && !player.playWhenReady) {
                    mvm.scrobble("pause", currentInfo, percentNow(), player.duration.coerceAtLeast(0))
                }
            }
        }
        player.addListener(listener)
        matchDisplay()
        onDispose {
            save()
            // The TV stays in this mode for now: "back when you stop" (and resolution matching) puts it
            // back once you've left for the menus (ZappRoot), not when going straight on to the next
            // episode or film, which switches from here (or not at all, at the same frame rate).
            DisplayMatch.matchedVideo = null
            DisplayMatch.videoFps = null
            player.removeListener(listener)
            playback.fullscreen = false
            view.keepScreenOn = false
        }
    }

    // Save progress every 15 seconds while playing.
    LaunchedEffect(info.videoId) {
        ended = false
        while (true) {
            delay(15_000)
            if (player.isPlaying) save()
        }
    }

    // ---- the end screen: when a film (or the latest episode) reaches its credits, it shrinks to a
    // small window and something to watch next fills the screen.
    var endScreen by remember(info.videoId) { mutableStateOf(false) }
    var endDismissed by remember(info.videoId) { mutableStateOf(false) }
    val endPlayFocus = remember { FocusRequester() }
    val endMiniFocus = remember { FocusRequester() }
    val endRateFocus = remember { FocusRequester() }

    BackHandler {
        if (endScreen) {
            endScreen = false
            endDismissed = true
            focus.tryRequest()
            return@BackHandler
        }
        panel = when (panel) {
            VodPanel.SubStyle -> VodPanel.Subtitles
            VodPanel.Audio, VodPanel.Subtitles, VodPanel.Details, VodPanel.Episodes -> VodPanel.Controls
            VodPanel.Controls, VodPanel.Scene -> VodPanel.None
            VodPanel.None -> {
                close()
                VodPanel.None
            }
        }
    }

    LaunchedEffect(panel) { if (panel == VodPanel.None) focus.tryRequest() }
    LaunchedEffect(playback.dolbyVisionOnly) { if (playback.dolbyVisionOnly) onDolbyVisionOnly() }
    LaunchedEffect(playback.error) {
        if (playback.error == null) return@LaunchedEffect
        // With autoplay on, a source that stops working is swapped for the next one by itself.
        if (mvm.settings.autoRetry && !info.videoId.startsWith("catchup:")) {
            delay(1_200)
            save()
            onSourceFailed()
        } else {
            panel = VodPanel.Controls
        }
    }
    // The quick strip: for 4 seconds once the picture appears (where you are), then after each skip
    // or pause. Never while it's loading.
    LaunchedEffect(barTick, started) {
        if (!started) return@LaunchedEffect
        barVisible = true
        delay(4_000)
        barVisible = false
    }
    LaunchedEffect(panel) {
        if (panel == VodPanel.Controls && playback.error == null) {
            // Playing: controls go 5 s after the last key press. Paused: after 7 s, and the paused view takes over.
            lastKey[0] = System.currentTimeMillis()
            while (true) {
                val left = (if (player.isPlaying) 5_000 else 7_000) - (System.currentTimeMillis() - lastKey[0])
                if (left <= 0) break
                delay(left)
            }
            panel = VodPanel.None
        }
    }

    // ---- IntroDB: skip intros and recaps, and offer the next episode when the credits start.
    val segments by produceState<com.zapp.tv.data.Segments?>(null, info.videoId) { value = mvm.segments(info.videoId, info.type) }
    // Read only where needed (and through derived states below), so the player isn't rebuilt every 0.4 s.
    val position = produceState(0L, info.videoId) {
        while (true) {
            value = playback.positionMs()
            delay(400)
        }
    }
    // Pictures for the seek bar, and the names of the parts it passes through.
    val thumbs = rememberSeekThumbs(playback, mvm)
    val chapterAt: (Long) -> String? = { p ->
        when {
            segments?.recap?.let { p in it } == true -> "Recap"
            segments?.intro?.let { p in it } == true -> "Intro"
            segments?.outro?.let { p in it } == true -> "Credits"
            else -> null
        }
    }
    val inIntro by remember(segments) { derivedStateOf { segments?.intro?.let { position.value in it } == true } }
    val inRecap by remember(segments) { derivedStateOf { segments?.recap?.let { position.value in it } == true } }
    val skipTarget = when {
        inIntro && mvm.settings.skipIntro > 0 -> segments?.intro
        inRecap && mvm.settings.skipRecap > 0 -> segments?.recap
        else -> null
    }
    // "Skip intro" / "Skip recap" is offered (rather than done by itself) while inside one.
    val skipAsked = skipTarget != null && !((skipTarget == segments?.intro && mvm.settings.skipIntro == 2) || (skipTarget == segments?.recap && mvm.settings.skipRecap == 2))
    // The same button shown with the controls (Up from the seek bar reaches it).
    val skipInControls = remember { FocusRequester() }
    var autoSkipped by remember(info.videoId) { mutableStateOf(setOf<Long>()) }
    LaunchedEffect(skipTarget) {
        val t = skipTarget ?: return@LaunchedEffect
        val auto = (t == segments?.intro && mvm.settings.skipIntro == 2) || (t == segments?.recap && mvm.settings.skipRecap == 2)
        if (auto && t.startMs !in autoSkipped) {
            autoSkipped = autoSkipped + t.startMs
            player.seekTo(t.endMs)
            vm.showToast(if (t == segments?.intro) "Skipped the intro" else "Skipped the recap")
        }
    }
    // End credits (and no scene after them): count down to the next episode early.
    var creditsDismissed by remember(info.videoId) { mutableStateOf(false) }
    val inOutro by remember(segments) {
        derivedStateOf { segments?.outro?.let { position.value >= it.startMs && player.duration > 0 && it.startMs > player.duration / 2 } == true }
    }
    // No credits known for this episode: Settings, Playback decides (a percentage, or minutes before the end).
    val nextAt = mvm.settings.nextAt
    val pastFallback by remember(segments, nextAt) {
        derivedStateOf {
            val d = player.duration
            segments?.outro == null && d > 0 && nextAt > 0 && position.value >= when (nextAt) {
                1 -> (d * 0.97).toLong()
                2 -> (d * 0.98).toLong()
                3 -> (d * 0.99).toLong()
                else -> d - (nextAt - 3) * 60_000L
            }.coerceAtLeast(d / 2)
        }
    }
    val credits = next != null && !creditsDismissed && segments?.postCredits == null && (inOutro || pastFallback)
    // The next episode, got ready three minutes before the credits (or the end): its sources, its
    // link, its first seconds and its frame rate, as the details page does for a film. So Play now
    // on Up next goes straight to the picture (and the TV can switch before it starts).
    val prepNext by remember(segments) {
        derivedStateOf {
            val d = player.duration
            val creditsAt = segments?.outro?.startMs?.takeIf { it > d / 2 } ?: d
            next != null && d > 0 && position.value >= maxOf(d / 2, creditsAt - 180_000L)
        }
    }
    LaunchedEffect(prepNext) {
        val n = next ?: return@LaunchedEffect
        if (!prepNext) return@LaunchedEffect
        mvm.prefetchStreams(request.meta.type, n.id)
        mvm.prepareLink(request.meta.type, n.id, request.meta.id, request.meta.name, nextEpisode = true)
    }

    val suggestHere = mvm.settings.postPlaySuggest && (request.video == null || next == null) && !info.videoId.startsWith("catchup:") && request.meta.id.startsWith("tt")
    val suggestions by produceState<List<MediaViewModel.Suggestion>?>(null, info.videoId, suggestHere) {
        if (suggestHere) {
            // Fetched ahead (in the last quarter), so they're ready when the credits start.
            while (player.duration <= 0 || player.currentPosition < player.duration * 0.75) delay(5_000)
            value = runCatching { mvm.suggestionsAfter(request.meta) }.getOrDefault(emptyList())
        }
    }
    LaunchedEffect(suggestions) {
        snapshotFlow { position.value }.collect { positionNow ->
        if (!suggestHere || endDismissed || !started || suggestions.isNullOrEmpty()) return@collect
        // Choosing an episode: the end screen waits till the list is closed.
        if (panel == VodPanel.Episodes) return@collect
        val d = player.duration
        if (d <= 0) return@collect
        val creditsAt = segments?.outro?.startMs?.takeIf { it > d / 2 } ?: (d * 0.97).toLong()
        val after = segments?.postCredits
        if (!endScreen && positionNow >= creditsAt && (after == null || positionNow < after.startMs - 2_000)) {
            panel = VodPanel.None
            save()
            endScreen = true
        }
        // A scene after the credits: back to full screen just before it.
        if (endScreen && after != null && positionNow >= after.startMs - 2_000) {
            endScreen = false
            endDismissed = true
            focus.tryRequest()
        }
        }
    }

    // ---- "How was it?" at the end: once per film, once per season (RateAsk.kt).
    val ratedFilm = request.video == null && request.meta.type == "movie"
    val askSeason: Int? = remember(request.videoId) {
        val v = request.video
        val season = v?.season
        val episode = v?.episode
        // A season's last episode: nothing later in the same season (episodes still to come count, so
        // a season that's airing waits for its real finale). Specials (season 0) aren't asked about.
        if (season == null || season <= 0 || episode == null) null
        else season.takeIf { request.videos.none { it.season == season && (it.episode ?: 0) > episode } }
    }
    val askKey: String? = when {
        ratedFilm -> RatePrompt.key(request.meta, null)
        askSeason != null -> RatePrompt.key(request.meta, askSeason)
        else -> null
    }
    var askDone by remember(info.videoId) {
        mutableStateOf(askKey == null || RatePrompt.asked(mvm, askKey) || (ratedFilm && mvm.ratingOf(request.meta.id) != null))
    }
    var rateOnEndScreen by remember(info.videoId) { mutableStateOf(false) }
    var seasonCardOn by remember(info.videoId) { mutableStateOf(false) }
    // Where it counts as finished: the credits (or the last 3%), or the very end.
    val reachedEnd by remember(segments) {
        derivedStateOf {
            val d = player.duration
            ended || (d > 0 && position.value >= (segments?.outro?.startMs?.takeIf { it > d / 2 } ?: (d * 0.97).toLong()))
        }
    }
    // The "what to watch next" screen asks it, with the remote starting there.
    LaunchedEffect(endScreen) {
        if (endScreen && !askDone && askKey != null) {
            rateOnEndScreen = true
            askDone = true
            RatePrompt.markAsked(mvm, askKey)
        }
    }
    // A season's last episode without that screen: the card, as the credits start (with Up next).
    val endScreenComing = suggestHere && !suggestions.isNullOrEmpty() && !endDismissed
    val seasonEndNow = askSeason != null && (inOutro || pastFallback || reachedEnd)
    LaunchedEffect(seasonEndNow, endScreenComing) {
        if (seasonEndNow && !endScreenComing && !askDone && askKey != null) {
            seasonCardOn = true
            askDone = true
            RatePrompt.markAsked(mvm, askKey)
        }
    }
    // A film finished without that screen: asked over the details page once the player has closed.
    val filmFinished by rememberUpdatedState(ratedFilm && reachedEnd)
    val askDoneNow by rememberUpdatedState(askDone)
    DisposableEffect(Unit) {
        onDispose {
            if (filmFinished && !askDoneNow && askKey != null && mvm.ratingOf(request.meta.id) == null) {
                RatePrompt.markAsked(mvm, askKey)
                RatePrompt.pending = request.meta
            }
        }
    }

    // Next episode: a 10-second count when the credits start (only playing time counts, so pausing
    // or buffering holds it) or when the episode ends (plain seconds). If it ends part-way through the
    // count, the count carries on from where it was instead of starting again. Seeking back out of the
    // credits takes the card away (it comes back when they start again).
    val countLeft = remember(info.videoId) { androidx.compose.runtime.mutableLongStateOf(-1L) }
    // Whole seconds, so the player is only rebuilt when the number changes.
    val countdown by remember(info.videoId) { derivedStateOf { countLeft.longValue.let { if (it > 0) ((it + 999) / 1_000).toInt() else -1 } } }
    val wantsNext = next != null && (credits || ended)
    LaunchedEffect(wantsNext) {
        if (!wantsNext) {
            countLeft.longValue = -1L
            nextCard = false
            return@LaunchedEffect
        }
        nextCard = true
        if (!mvm.settings.autoNextEpisode) return@LaunchedEffect
        countLeft.longValue = 10_000L
        while (countLeft.longValue > 0) {
            delay(100)
            if (countLeft.longValue > 0 && panel != VodPanel.Episodes && (ended || player.isPlaying)) countLeft.longValue = (countLeft.longValue - 100).coerceAtLeast(0)
        }
        // Stopped part-way ("Keep watching" sets it to -1): don't play on.
        if (countLeft.longValue != 0L) return@LaunchedEffect
        countLeft.longValue = -1L
        next?.let { playNext(it) }
    }
    // The last episode (or a film) has ended: close. Not from under someone choosing what to watch next, though: that
    // stays until they've chosen or gone Back, or have been away for five minutes.
    LaunchedEffect(ended, panel == VodPanel.Episodes, endScreen) {
        if (!ended || next != null || panel == VodPanel.Episodes) return@LaunchedEffect
        if (endScreen) {
            val since = System.currentTimeMillis()
            while (System.currentTimeMillis() - maxOf(since, lastKey[0]) < 5 * 60_000L) delay(15_000)
        }
        close()
    }
    // The end-of-season card done with (rated, or Back): the remote on to Up next, or the player.
    val upNextFocus = remember { FocusRequester() }
    fun seasonCardDone() {
        seasonCardOn = false
        if ((countdown > 0 || nextCard) && next != null) upNextFocus.tryRequest() else focus.tryRequest()
    }
    val cardFocusManager = androidx.compose.ui.platform.LocalFocusManager.current

    // Holding Left or Right (see the key handling below).
    var scrubbing by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (scrubbing || player.isScrubbingModeEnabled) player.setScrubbingModeEnabled(false) } }
    // Scrubbing switches the sound off, so it must never be left on: a key release that went astray
    // (or a pause that turned it off underneath) ends it here, whatever else happened.
    LaunchedEffect(scrubbing) {
        while (scrubbing) {
            delay(500)
            if (!player.isScrubbingModeEnabled || System.currentTimeMillis() - lastKey[0] > 1_500) {
                scrubbing = false
                player.setScrubbingModeEnabled(false)
            }
        }
    }

    fun seekBy(ms: Long) {
        // (On a Dolby Vision film the jumps are gathered into one: see Playback.skipBy.)
        playback.skipBy(ms)
        barTick++
    }

    // While the player is open, focus never stays outside it (something underneath, say Home's
    // Continue watching updating as you pause, could otherwise take it, and the remote would then
    // work the page underneath instead).
    var holdsFocus by remember { mutableStateOf(true) }
    LaunchedEffect(holdsFocus) {
        if (holdsFocus) return@LaunchedEffect
        delay(60)
        if (!holdsFocus) (if (endScreen) endPlayFocus else focus).tryRequest()
    }
    // True black bars: while the film fills the screen, nothing is painted around the picture (not
    // even the window), so under Dolby Vision and HDR the bars stay truly black instead of the
    // lifted dark grey that painted black turns into.
    val trueBlack = mvm.settings.trueBlackBars && !endScreen
    DisposableEffect(trueBlack, activity) {
        val window = activity?.window
        if (trueBlack) window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
        onDispose { if (trueBlack) window?.setBackgroundDrawableResource(com.zapp.tv.R.color.zapp_bg) }
    }
    Box(
        Modifier
            .fillMaxSize()
            .then(if (trueBlack) Modifier else Modifier.background(Color.Black))
            .onFocusChanged { holdsFocus = it.hasFocus }
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) lastKey[0] = System.currentTimeMillis()
                // Still loading: only Back (to leave). Nothing to pause, skip or open controls on yet.
                if (!started && playback.error == null && it.key != Key.Back && it.key != Key.Escape) return@onPreviewKeyEvent true
                // Play/pause works whatever is on screen: with the controls or a panel open it used to go on to
                // the box, which did as it liked with it (the sound could stop with the picture still going).
                if (it.key == Key.MediaPlayPause || it.key == Key.MediaPlay || it.key == Key.MediaPause) {
                    if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) {
                        playback.mediaKey()
                        barTick++
                    }
                    return@onPreviewKeyEvent true
                }
                // Back with the end-of-season card up: just the card goes.
                if (it.key == Key.Back && seasonCardOn && panel == VodPanel.None && !endScreen) {
                    if (it.type == KeyEventType.KeyUp) seasonCardDone()
                    return@onPreviewKeyEvent true
                }
                // Back with nothing open leaves the player, straight away, whatever else is on screen.
                if (it.key == Key.Back && panel == VodPanel.None && !endScreen) {
                    if (it.type == KeyEventType.KeyUp) close()
                    return@onPreviewKeyEvent true
                }
                false
            }
            .onKeyEvent { e ->
                // The controls are up but focus slipped out of them (a panel closed under it, say):
                // an arrow or OK puts it back on the controls instead of doing nothing. (Never Back.)
                if (rootFocused && panel == VodPanel.Controls && e.type == KeyEventType.KeyDown && e.key in NavKeys) {
                    controlsEntry.tryRequest()
                    return@onKeyEvent true
                }
                // The same on the end screen.
                if (rootFocused && endScreen && e.type == KeyEventType.KeyDown && e.key in NavKeys) {
                    endPlayFocus.tryRequest()
                    return@onKeyEvent true
                }
                // Letting go after holding Left or Right: back to normal playback from scrubbing.
                if (e.type == KeyEventType.KeyUp && scrubbing && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight || e.key == Key.MediaRewind || e.key == Key.MediaFastForward)) {
                    scrubbing = false
                    player.setScrubbingModeEnabled(false)
                    return@onKeyEvent true
                }
                // Any other key coming up while it's on: the held key's release was lost, so end it.
                if (e.type == KeyEventType.KeyUp && scrubbing) {
                    scrubbing = false
                    player.setScrubbingModeEnabled(false)
                }
                if (endScreen || panel != VodPanel.None || e.type != KeyEventType.KeyDown) return@onKeyEvent false
                // On the Up next or end-of-season card: arrows move between their buttons first (and
                // only seek or open the controls when there's nowhere to move to).
                if (!rootFocused && (seasonCardOn || nextCard || countdown > 0)) {
                    val dir = when (e.key) {
                        Key.DirectionLeft -> androidx.compose.ui.focus.FocusDirection.Left
                        Key.DirectionRight -> androidx.compose.ui.focus.FocusDirection.Right
                        Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
                        Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
                        else -> null
                    }
                    if (dir != null && cardFocusManager.moveFocus(dir)) return@onKeyEvent true
                }
                val fast = e.nativeKeyEvent.repeatCount > 4
                // Holding Left or Right: the player's scrubbing mode, which shows each new spot
                // straight away instead of loading properly at every step.
                // (Not on Dolby Vision films: there the jumps are gathered into one instead, see Playback.skipBy.)
                if (e.nativeKeyEvent.repeatCount > 0 && !scrubbing && !playback.playingDolbyVision() && (e.key == Key.DirectionLeft || e.key == Key.DirectionRight || e.key == Key.MediaRewind || e.key == Key.MediaFastForward)) {
                    scrubbing = true
                    player.setScrubbingModeEnabled(true)
                }
                when (e.key) {
                    Key.DirectionLeft, Key.MediaRewind -> {
                        seekBy(if (fast) -60_000 else -10_000)
                        true
                    }
                    Key.DirectionRight, Key.MediaFastForward -> {
                        seekBy(if (fast) 60_000 else 10_000)
                        true
                    }
                    // Paused, Down opens what's in it: the cast, its parts, sound and subtitles.
                    Key.DirectionDown -> {
                        panel = if (paused) VodPanel.Scene else VodPanel.Controls
                        true
                    }
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionUp, Key.Menu -> {
                        panel = VodPanel.Controls
                        true
                    }
                    else -> false
                }
            }
            .trackedFocusRequester(focus)
            .onFocusChanged { rootFocused = it.isFocused }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        val screen = androidx.compose.ui.platform.LocalConfiguration.current
        val sw = screen.screenWidthDp.toFloat()
        val sh = screen.screenHeightDp.toFloat()
        androidx.compose.animation.AnimatedVisibility(
            visible = endScreen,
            enter = fadeIn(androidx.compose.animation.core.tween(600)),
            exit = fadeOut(androidx.compose.animation.core.tween(250)),
        ) {
            PostPlayPage(
                mvm = mvm,
                suggestions = suggestions.orEmpty(),
                finished = request.meta,
                rateFirst = rateOnEndScreen,
                over = ended,
                playFocus = endPlayFocus,
                miniFocus = endMiniFocus,
                rateFocus = endRateFocus,
                onPlay = { m ->
                    save()
                    onPlaySuggestion(m)
                },
                onDetails = { m ->
                    save()
                    onSuggestionDetails(m)
                },
            )
        }
        // (Once the credits are over there's nothing left to show in the small window.)
        if (!(endScreen && ended)) FullscreenVideo(
            playback = playback,
            modifier = if (endScreen) {
                // Top right, with "How was it?" under it (see PostPlayPage).
                Modifier.align(Alignment.TopEnd).padding(end = EndMiniEnd, top = EndMiniTop).size(EndMiniWidth, EndMiniHeight)
            } else when (playback.pictureMode) {
                // Fill: cover the screen, cropping the edges (the parts off-screen are simply not seen).
                1 -> if (playback.aspect > sw / sh) {
                    Modifier.requiredSize((sh * playback.aspect).dp, sh.dp)
                } else {
                    Modifier.requiredSize(sw.dp, (sw / playback.aspect).dp)
                }
                2 -> Modifier.fillMaxSize()
                else -> Modifier.aspectRatio(playback.aspect, matchHeightConstraintsFirst = playback.aspect < 16f / 9f + 0.01f)
            },
        )
        if (!endScreen) VodSubtitleLayer(playback, mvm.settings, raisedForPanel = panel == VodPanel.Controls)
        // The small window: OK (or Back) makes it full screen again.
        if (endScreen && !ended) {
            EndMini(
                label = if (segments?.postCredits != null) "Credits  ·  a scene after them" else "Credits",
                focus = endMiniFocus,
                playFocus = endPlayFocus,
                rateFocus = endRateFocus,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = EndMiniEnd, top = EndMiniTop).size(EndMiniWidth, EndMiniHeight),
            ) {
                endScreen = false
                endDismissed = true
                focus.tryRequest()
            }
        }

        if (started && playback.buffering && playback.error == null) {
            ZappLoader(36.dp)
        }

        // Stops to load three times within ten minutes (not counting jumps): offer a lighter version
        // from the same place, carrying on from here. Offered once per film or episode.
        var stalls by remember(info.videoId) { mutableStateOf(listOf<Long>()) }
        var lighterOffer by remember(info.videoId) { mutableStateOf(false) }
        var lighterOffered by remember(info.videoId) { mutableStateOf(false) }
        val lastJump = remember { longArrayOf(0L) }
        DisposableEffect(player) {
            val l = object : androidx.media3.common.Player.Listener {
                override fun onPositionDiscontinuity(
                    oldPosition: androidx.media3.common.Player.PositionInfo,
                    newPosition: androidx.media3.common.Player.PositionInfo,
                    reason: Int,
                ) {
                    if (reason == androidx.media3.common.Player.DISCONTINUITY_REASON_SEEK) lastJump[0] = System.currentTimeMillis()
                }
            }
            player.addListener(l)
            onDispose { player.removeListener(l) }
        }
        LaunchedEffect(info.videoId) {
            snapshotFlow { started && playback.buffering && playback.error == null }.collect { stalled ->
                val now = System.currentTimeMillis()
                if (!stalled || scrubbing || now - lastJump[0] < 4_000) return@collect
                stalls = stalls.filter { now - it < 10 * 60_000L } + now
                if (stalls.size >= 3 && !lighterOffered && onLighter != null && !info.videoId.startsWith("catchup:")) {
                    lighterOffered = true
                    lighterOffer = true
                }
            }
        }
        LaunchedEffect(lighterOffer) {
            if (lighterOffer) {
                delay(15_000)
                lighterOffer = false
            }
        }
        AnimatedVisibility(
            visible = lighterOffer && panel == VodPanel.None && !endScreen,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 48.dp),
            enter = fadeIn(androidx.compose.animation.core.tween(130)) + slideInVertically(androidx.compose.animation.core.tween(130)) { it / 2 },
            exit = fadeOut(androidx.compose.animation.core.tween(100)),
        ) {
            val lighterFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                delay(80)
                lighterFocus.tryRequest()
            }
            DisposableEffect(Unit) { onDispose { if (panel == VodPanel.None) focus.tryRequest() } }
            var left by remember { mutableStateOf(1f) }
            LaunchedEffect(Unit) {
                val start = System.currentTimeMillis()
                while (left > 0f) {
                    delay(250)
                    left = 1f - (System.currentTimeMillis() - start) / 15_000f
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "This version keeps stopping to load",
                    color = Color.White,
                    fontSize = TextSize.Small,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 5.dp),
                )
                Spacer(Modifier.height(8.dp))
                SkipPill("Switch to a lighter version", remaining = left.coerceIn(0f, 1f), requester = lighterFocus) {
                    lighterOffer = false
                    save()
                    onLighter?.invoke()
                }
            }
        }

        // The paused view (below) steps aside while you move along, so its title and story never
        // sit over the seek picture and there's only ever one bar.
        val pausedView = paused && started && panel == VodPanel.None && !nextCard && !endScreen && !barVisible
        // Quick progress strip when seeking with the controls hidden. Above everything else in the
        // player (Skip intro, Up next), so the seek picture is never under anything.
        AnimatedVisibility(
            visible = barVisible && panel == VodPanel.None && !endScreen,
            modifier = Modifier.align(Alignment.BottomCenter).zIndex(2f),
            enter = fadeIn(androidx.compose.animation.core.tween(130)),
            exit = fadeOut(androidx.compose.animation.core.tween(100)),
        ) {
            BottomScrim(bottom = 10.dp) {
                Column {
                    PlayerInfoBlock(playback, request, info, synopsis = false, compact = true)
                    Spacer(Modifier.height(6.dp))
                    SeekBar(playback, active = false, markers = listOfNotNull(segments?.intro, segments?.recap, segments?.outro), chapterAt = chapterAt, thumbs = thumbs, inline = true)
                }
            }
        }

        AnimatedVisibility(
            visible = panel != VodPanel.None && panel != VodPanel.Scene,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(androidx.compose.animation.core.tween(130)),
            exit = fadeOut(androidx.compose.animation.core.tween(100)),
        ) {
            VodTopBar(playback)
        }

        // Where the controls begin: the side panels end just above them. (Away for the subtitle look
        // panel, which needs the whole height and shows its changes on the subtitles themselves.)
        var controlsTop by remember { mutableIntStateOf(0) }
        // Built once, soon after the picture starts, and kept ready out of sight, so a press shows them
        // at once instead of building them first.
        val controlsUp = panel != VodPanel.None && panel != VodPanel.Scene && panel != VodPanel.SubStyle
        val controlsAlpha by androidx.compose.animation.core.animateFloatAsState(if (controlsUp) 1f else 0f, androidx.compose.animation.core.tween(if (controlsUp) 110 else 160), label = "controls")
        var controlsBuilt by remember(info.videoId) { mutableStateOf(false) }
        LaunchedEffect(started) {
            if (started) {
                delay(1_500)
                controlsBuilt = true
            }
        }
        if (controlsUp || controlsBuilt) Box(
            Modifier
                .align(Alignment.BottomCenter)
                .zIndex(2f)
                .graphicsLayer { alpha = controlsAlpha }
                .noEntry(!controlsUp)
                .focusGroup(),
        ) { androidx.compose.runtime.CompositionLocalProvider(LocalControlsAway provides !controlsUp) {
            BottomScrim(bottom = 10.dp, onTop = { controlsTop = it }) {
                Column {
                // Skip intro / recap, still offered with the controls up (it may have been missed).
                AnimatedVisibility(visible = skipAsked && countdown <= 0 && !endScreen) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp)
                            .onPreviewKeyEvent { e ->
                                // Up from the button puts the controls away, like Up from the seek bar.
                                if (e.key == Key.DirectionUp) {
                                    if (e.type == KeyEventType.KeyDown) panel = VodPanel.None
                                    true
                                } else {
                                    false
                                }
                            },
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        val seg = skipTarget
                        SkipPill(
                            if (seg == segments?.recap && !inIntro) "Skip recap" else "Skip intro",
                            remaining = seg?.let { ((it.endMs - position.value).toFloat() / (it.endMs - it.startMs).coerceAtLeast(1)).coerceIn(0f, 1f) } ?: 0f,
                            requester = skipInControls,
                        ) {
                            skipTarget?.let { player.seekTo(it.endMs) }
                            panel = VodPanel.None
                            focus.tryRequest()
                        }
                    }
                }
                PlayerInfoBlock(playback, request, info, synopsis = false)
                Spacer(Modifier.height(8.dp))
                VodControls(
                    playback = playback,
                    info = info,
                    next = next,
                    focusable = panel == VodPanel.Controls,
                    onAudio = { panel = VodPanel.Audio },
                    onSubtitles = { panel = VodPanel.Subtitles },
                    onDetails = { panel = VodPanel.Details },
                    onSources = {
                        save()
                        onChooseSource()
                    },
                    markers = listOfNotNull(segments?.intro, segments?.recap, segments?.outro),
                    onNext = { next?.let { playNext(it) } },
                    onEpisodes = if (request.video != null && request.videos.size > 1) ({ panel = VodPanel.Episodes }) else null,
                    chapterAt = chapterAt,
                    thumbs = thumbs,
                    // Up from the top of the controls puts them away, like Back.
                    onUpFromTop = { if (skipAsked && countdown <= 0) { skipInControls.tryRequest() } else { panel = VodPanel.None } },
                    entry = controlsEntry,
                    closed = panel == VodPanel.None || panel == VodPanel.Scene,
                )
                }
            }
        } }

        // Paused for a while with nothing open: the picture dims and the title, its story and
        // what's playing appear above the seek bar. Any button brings the controls back.
        AnimatedVisibility(
            visible = pausedView,
            enter = fadeIn(androidx.compose.animation.core.tween(600)),
            exit = fadeOut(androidx.compose.animation.core.tween(250)),
        ) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f))) {
                Box(Modifier.align(Alignment.TopCenter)) { VodTopBar(playback) }
                Box(Modifier.align(Alignment.BottomCenter)) {
                    BottomScrim(bottom = 10.dp) {
                        Column {
                            PlayerInfoBlock(playback, request, info, synopsis = true)
                            Spacer(Modifier.height(8.dp))
                            SeekBar(playback, active = false, markers = listOfNotNull(segments?.intro, segments?.recap, segments?.outro), inline = true)
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = panel == VodPanel.Scene,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(androidx.compose.animation.core.tween(130)) + slideInVertically(androidx.compose.animation.core.tween(130)) { it / 3 },
            exit = fadeOut(androidx.compose.animation.core.tween(100)),
        ) {
            ScenePanel(
                mvm = mvm,
                request = request,
                playback = playback,
                segments = segments,
                onSeek = { ms ->
                    playback.seekToMs(ms)
                    panel = VodPanel.None
                },
                onAudio = { panel = VodPanel.Audio },
                onSubtitles = { panel = VodPanel.Subtitles },
            )
        }

        // The side panel keeps showing the one that was open while it slides out: with the open panel
        // gone (a subtitle or sound picked, so the controls are back), it used to fall through to the
        // last case and flash Stream info for the length of the exit.
        val sidePanelOpen = panel == VodPanel.Audio || panel == VodPanel.Subtitles || panel == VodPanel.SubStyle || panel == VodPanel.Details || panel == VodPanel.Episodes
        val lastSidePanel = remember { arrayOf(VodPanel.Details) }
        if (sidePanelOpen) lastSidePanel[0] = panel
        val sidePanel = lastSidePanel[0]
        AnimatedVisibility(
            visible = sidePanelOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = fadeIn(androidx.compose.animation.core.tween(130)) + slideInHorizontally(androidx.compose.animation.core.tween(130)) { it / 3 },
            exit = fadeOut(androidx.compose.animation.core.tween(100)) + slideOutHorizontally(androidx.compose.animation.core.tween(100)) { it / 3 },
        ) {
            androidx.compose.runtime.CompositionLocalProvider(LocalControlsTop provides controlsTop) { when (sidePanel) {
                VodPanel.Audio -> TrackPanel(
                    title = "Audio",
                    choices = playback.choices(C.TRACK_TYPE_AUDIO),
                    offOption = null,
                    onPick = {
                        playback.select(it)
                        panel = VodPanel.Controls
                    },
                )
                VodPanel.Subtitles -> TrackPanel(
                    title = "Subtitles",
                    choices = playback.choices(C.TRACK_TYPE_TEXT),
                    offOption = !playback.subtitlesShowing,
                    late = playback.lateSubtitleLabels().map { it to "Arrived after the start" },
                    onLate = { i ->
                        playback.lateSubtitles.getOrNull(i)?.let { playback.useLateSubtitle(it) }
                        panel = VodPanel.Controls
                    },
                    onOff = {
                        playback.subtitlesOff()
                        panel = VodPanel.Controls
                    },
                    onPick = {
                        playback.select(it)
                        panel = VodPanel.Controls
                    },
                    onStyle = { panel = VodPanel.SubStyle },
                )
                VodPanel.SubStyle -> SubtitleStylePanel(playback, mvm.settings)
                VodPanel.Episodes -> EpisodesPanel(
                    mvm = mvm,
                    request = request,
                    onCurrent = { panel = VodPanel.Controls },
                    onPick = { v, p -> playEpisode(v, p) },
                )
                else -> DetailsPanel(playback)
            } }
        }

        // Over everything in the player until the first picture (the controls and seek strip sit above
        // the rest, so this has to sit above them).
        AnimatedVisibility(
            visible = !started && playback.error == null,
            modifier = Modifier.zIndex(3f),
            enter = fadeIn(androidx.compose.animation.core.tween(130)),
            exit = fadeOut(androidx.compose.animation.core.tween(450)),
        ) {
            StartingScreen(request.meta.background ?: info.background ?: info.poster, info.title, info.episodeLabel, attemptNote(request.copy(autoPlay = true)))
        }

        // A brief note in the corner when the TV was switched for this film.
        val note = DisplayMatch.note
        var noteShown by remember { mutableStateOf(false) }
        LaunchedEffect(note, started) {
            if (note != null && started) {
                noteShown = true
                delay(3_500)
                noteShown = false
                DisplayMatch.note = null
            }
        }
        AnimatedVisibility(
            visible = noteShown && note != null,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 30.dp, end = 40.dp),
            enter = fadeIn(androidx.compose.animation.core.tween(130)),
            exit = fadeOut(androidx.compose.animation.core.tween(100)),
        ) {
            Text(
                "TV  ·  " + (note ?: ""),
                color = Color.White,
                fontSize = TextSize.Small,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }

        // A brief note in the corner when Auto sync has lined the subtitles up.
        val syncNote = playback.syncNote
        LaunchedEffect(syncNote) {
            if (syncNote != null) {
                delay(5_000)
                playback.syncNote = null
            }
        }
        AnimatedVisibility(
            visible = syncNote != null && panel == VodPanel.None,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 30.dp, end = 40.dp),
            enter = fadeIn(androidx.compose.animation.core.tween(130)),
            exit = fadeOut(androidx.compose.animation.core.tween(100)),
        ) {
            Text(
                syncNote ?: "",
                color = Color.White,
                fontSize = TextSize.Small,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 12.dp, vertical = 5.dp),
            )
        }

        // "Skip intro" / "Skip recap": already selected, so one press of OK skips. It goes once 10
        // seconds have played (or the intro ends first), and comes back whenever the player is brought
        // up again (a button that opens the controls, or seeks or pauses) while still inside the intro.
        // Its ring empties over exactly that time, so it's gone just as the ring runs out; pausing holds both.
        val skipFrom = remember(skipTarget?.startMs) { androidx.compose.runtime.mutableLongStateOf(-1L) }
        LaunchedEffect(skipTarget?.startMs, panel, barTick) {
            if (skipTarget == null) return@LaunchedEffect
            skipFrom.longValue = playback.positionMs()
        }
        val skipUntil = skipTarget?.let { t -> if (skipFrom.longValue < 0) -1L else minOf(skipFrom.longValue + 10_000L, t.endMs) } ?: -1L
        val skipTimedOut by remember(skipUntil) { derivedStateOf { skipUntil < 0 || position.value >= skipUntil } }
        val showSkip = skipAsked && !skipTimedOut && panel == VodPanel.None && countdown <= 0 && !endScreen
        AnimatedVisibility(
            visible = showSkip,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = 40.dp),
            enter = fadeIn(androidx.compose.animation.core.tween(130)) + slideInVertically(androidx.compose.animation.core.tween(130)) { it / 2 },
            exit = fadeOut(androidx.compose.animation.core.tween(100)),
        ) {
            val skipFocus = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                delay(80)
                skipFocus.tryRequest()
            }
            DisposableEffect(Unit) { onDispose { if (panel == VodPanel.None) focus.tryRequest() } }
            val seg = skipTarget
            SkipPill(
                if (seg == segments?.recap && !inIntro) "Skip recap" else "Skip intro",
                // The ring empties as the button's time runs out.
                remaining = if (seg == null || skipUntil < 0) 0f else ((skipUntil - position.value).toFloat() / (skipUntil - skipFrom.longValue).coerceAtLeast(1)).coerceIn(0f, 1f),
                requester = skipFocus,
            ) {
                skipTarget?.let { player.seekTo(it.endMs) }
                focus.tryRequest()
            }
        }

        val upNextShowing = (countdown > 0 || nextCard) && next != null && panel == VodPanel.None
        var upNextHeight by remember { mutableIntStateOf(0) }
        if (upNextShowing && next != null) {
            val playNow = upNextFocus
            LaunchedEffect(Unit) { playNow.tryRequest() }
            UpNextCard(
                thumbnail = next.thumbnail ?: request.meta.background,
                backup = request.meta.background,
                fallback = shortLabel(next),
                title = episodeLabel(next),
                countdown = countdown,
                progress = { countLeft.longValue / 10_000f },
                ended = ended,
                playNow = playNow,
                onPlay = { playNext(next) },
                onKeep = {
                    if (ended) {
                        close()
                    } else {
                        creditsDismissed = true
                        nextCard = false
                        countLeft.longValue = -1L
                        focus.tryRequest()
                    }
                },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = 40.dp).onGloballyPositioned { upNextHeight = it.size.height },
            )
        }
        // End of a season: how's the series so far? Above Up next when that's showing.
        if (seasonCardOn && askSeason != null && panel == VodPanel.None && !endScreen) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val above = if (upNextShowing && upNextHeight > 0) with(density) { upNextHeight.toDp() } + 12.dp else 0.dp
            SeasonRateCard(
                title = request.meta.name,
                season = askSeason,
                current = mvm.ratingOf(request.meta.id),
                onRate = { r -> mvm.rate(request.meta, r) },
                onDone = { seasonCardDone() },
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = 40.dp + above),
            )
        }
    }
}

/**
 * Up next at the credits, in the player's style: see-through dark with a fine outline in the theme's
 * colours, the episode's picture with the countdown along it, and pill buttons.
 */
@Composable
internal fun UpNextCard(
    thumbnail: String?,
    fallback: String,
    title: String,
    /** The show's own picture, for when the episode's won't load. */
    backup: String? = null,
    countdown: Int,
    /** How much of the count is left (1 to 0), read as it runs so the line moves smoothly. */
    progress: () -> Float = { countdown / 10f },
    ended: Boolean,
    playNow: FocusRequester,
    onPlay: () -> Unit,
    onKeep: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cardShape = lookShape(RoundedCornerShape(18.dp))
    Row(
        modifier
            .clip(cardShape)
            .background(Color.Black.copy(alpha = 0.68f))
            .border(1.dp, Brush.horizontalGradient(barColors().map { it.copy(alpha = it.alpha * 0.8f) }), cardShape)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(168.dp)
                .aspectRatio(16f / 9f)
                .clip(lookShape(RoundedCornerShape(10.dp)))
                .background(ZappColors.Glass),
        ) {
            Artwork(thumbnail, fallback, fallback = backup)
            if (countdown > 0) {
                ProgressLine(
                    progress().coerceIn(0f, 1f),
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = 8.dp, vertical = 6.dp).fillMaxWidth(),
                    track = Color(0x55FFFFFF),
                    thickness = 3.dp,
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.width(250.dp)) {
            Text(
                if (countdown > 0) "Next episode in $countdown" else "Up next",
                color = ZappColors.Dim,
                fontSize = TextSize.Small,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.height(3.dp))
            Text(title, color = Color.White, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PlayerPill(playNow, onPlay, contentPadding = PaddingValues(start = 12.dp, end = 16.dp, top = 7.dp, bottom = 7.dp)) { _, fg ->
                    PlayerGlyph(PlayerIcon.Play, fg, 11.dp)
                    Spacer(Modifier.width(7.dp))
                    Text("Play now", color = fg, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                PlayerPill(null, onKeep, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 7.dp)) { _, fg ->
                    Text(if (ended) "Close" else "Keep watching", color = fg, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
}

private val NavKeys = setOf(
    androidx.compose.ui.input.key.Key.DirectionUp, androidx.compose.ui.input.key.Key.DirectionDown,
    androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.DirectionRight,
    androidx.compose.ui.input.key.Key.DirectionCenter, androidx.compose.ui.input.key.Key.Enter, androidx.compose.ui.input.key.Key.NumPadEnter,
)

@Composable
private fun VodTopBar(playback: Playback) {
    val now = rememberNow(15_000)
    val timeFormat = rememberTimeFormat()
    val remaining by produceState(0L) {
        while (true) {
            val d = playback.lengthMs()
            value = if (d > 0 && d != C.TIME_UNSET) (d - playback.positionMs()).coerceAtLeast(0) else 0
            delay(1_000)
        }
    }
    // Only the time, top right: the title lives bottom left, above the seek bar.
    Row(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent)))
            .padding(start = 56.dp, end = 56.dp, top = 30.dp, bottom = 50.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        Column(horizontalAlignment = Alignment.End) {
            Text(timeFormat.format(now), fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            if (remaining > 0) {
                Text("Ends at ${timeFormat.format(now + remaining)}", color = ZappColors.Dim, fontSize = TextSize.Small)
            }
        }
    }
}

/**
 * Bottom left, above the seek bar: the title in poster lettering, badges for what's actually playing
 * (4K, Dolby Vision, Dolby Atmos, 5.1) and a quiet line after them: the year, length and genre, or
 * the episode. [synopsis]: the paused view also shows the story.
 */
@Composable
private fun PlayerInfoBlock(playback: Playback, request: PlayRequest, info: MediaInfo, synopsis: Boolean, compact: Boolean = false) {
    val badges by produceState(emptyList<String>(), info.videoId) {
        while (true) {
            value = playback.techBadges()
            delay(2_000)
        }
    }
    val length by produceState(0L, info.videoId) {
        while (true) {
            val d = playback.lengthMs()
            value = if (d > 0 && d != C.TIME_UNSET) d else 0L
            delay(if (value > 0) 30_000 else 2_000)
        }
    }
    val ep = request.video
    val meta = if (ep != null) {
        listOfNotNull(
            listOfNotNull(ep.season?.let { "S$it" }, ep.episode?.let { "E$it" }).joinToString(" ").ifBlank { null },
            ep.title.takeIf { it.isNotBlank() },
        ).joinToString("  ·  ").ifBlank { null }
    } else {
        listOfNotNull(
            request.meta.releaseInfo?.let { Regex("\\d{4}").find(it)?.value },
            length.takeIf { it > 0 }?.let { lengthLabel(it) },
            request.meta.genres.firstOrNull(),
        ).joinToString("  ·  ").ifBlank { null }
    }
    Column {
        PlayerTitleRow(info.title, badges, meta, compact)
        if (synopsis) {
            (ep?.overview ?: request.meta.description)?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, fontSize = TextSize.Body, lineHeight = 19.sp, color = Color.White.copy(alpha = 0.78f), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 620.dp))
            }
        }
    }
}

/** "2h 17m", or "47m" under an hour. */
internal fun lengthLabel(ms: Long): String {
    val mins = ((ms + 30_000) / 60_000).toInt()
    return if (mins >= 60) "${mins / 60}h ${mins % 60}m" else "${mins}m"
}

private fun String.isResolution(): Boolean = this == "4K" || this == "SD" || (endsWith("p") && dropLast(1).all { it.isDigit() })

/**
 * The title with its badges and facts beside it, after a thin line. When a long title leaves no
 * room, the badges go on a line of their own under it.
 */
@Composable
internal fun PlayerTitleRow(title: String, badges: List<String>, meta: String?, compact: Boolean = false) {
    val extras = badges.isNotEmpty() || meta != null
    Layout(
        content = {
            MovieTitle(title, if (compact) 18.sp else 22.sp, maxLines = 1)
            if (extras) {
                Box(Modifier.padding(horizontal = 12.dp).width(1.dp).height(if (compact) 14.dp else 16.dp).background(Color.White.copy(alpha = 0.28f)))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    badges.forEachIndexed { i, b ->
                        if (i > 0) Spacer(Modifier.width(5.dp))
                        QualityBadge(b, primary = i == 0 && b.isResolution(), video = b == "Dolby Vision" || b == "HDR10" || b == "HLG")
                    }
                    if (meta != null) {
                        if (badges.isNotEmpty()) Spacer(Modifier.width(10.dp))
                        Text(meta, fontSize = TextSize.Small, fontWeight = FontWeight.Medium, color = ZappColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
    ) { parts, c ->
        val loose = c.copy(minWidth = 0, minHeight = 0)
        val t = parts[0].measure(loose)
        if (parts.size < 3) return@Layout layout(t.width, t.height) { t.place(0, 0) }
        val line = parts[1].measure(loose)
        val rest = parts[2].measure(loose)
        if (!c.hasBoundedWidth || t.width + line.width + rest.width <= c.maxWidth) {
            val h = maxOf(t.height, rest.height)
            layout(t.width + line.width + rest.width, h) {
                t.place(0, (h - t.height) / 2)
                line.place(t.width, (h - line.height) / 2)
                rest.place(t.width + line.width, (h - rest.height) / 2)
            }
        } else {
            val gap = 6.dp.roundToPx()
            layout(maxOf(t.width, rest.width), t.height + gap + rest.height) {
                t.place(0, 0)
                rest.place(0, t.height + gap)
            }
        }
    }
}

/** A small badge: the resolution filled with the theme's colours, the rest outlined. */
@Composable
internal fun QualityBadge(text: String, primary: Boolean, video: Boolean = false) {
    val shape = RoundedCornerShape(4.dp)
    val mono = ZappColors.palette.id == "mono"
    Box(
        Modifier
            .height(16.dp)
            .clip(shape)
            .then(
                if (primary) Modifier.background(Brush.horizontalGradient(barColors()))
                // The picture's format (Dolby Vision, HDR) outlined in the theme's colours; sound in white.
                else if (video) Modifier.background(Color.White.copy(alpha = 0.05f)).border(1.dp, Brush.horizontalGradient(barColors()), shape)
                else Modifier.background(Color.White.copy(alpha = 0.05f)).border(1.dp, Color.White.copy(alpha = 0.5f), shape),
            )
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (primary) text else text.uppercase(java.util.Locale.UK),
            color = if (primary && mono) Color(0xFF101218) else if (primary) ZappColors.wordsOn(ZappColors.Bar1) else Color.White,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
            maxLines = 1,
        )
    }
}

internal enum class PlayerIcon { Play, Pause, Back10, Forward10, Audio, Subtitles, Sources, Picture, Boost, Info, Next, Episodes, Channels, Favourite, FavouriteOn, Restart, LastChannel }

@Composable
internal fun PlayerGlyph(icon: PlayerIcon, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = this.size.width
            when (icon) {
                PlayerIcon.Play -> drawPath(
                    Path().apply {
                        moveTo(w * 0.3f, w * 0.18f)
                        lineTo(w * 0.84f, w * 0.5f)
                        lineTo(w * 0.3f, w * 0.82f)
                        close()
                    },
                    color,
                )
                PlayerIcon.Pause -> {
                    drawRoundRect(color, Offset(w * 0.24f, w * 0.18f), androidx.compose.ui.geometry.Size(w * 0.17f, w * 0.64f), androidx.compose.ui.geometry.CornerRadius(w * 0.04f))
                    drawRoundRect(color, Offset(w * 0.59f, w * 0.18f), androidx.compose.ui.geometry.Size(w * 0.17f, w * 0.64f), androidx.compose.ui.geometry.CornerRadius(w * 0.04f))
                }
                PlayerIcon.Boost -> {
                    // Night mode: a crescent moon.
                    val moon = Path().apply {
                        addOval(androidx.compose.ui.geometry.Rect(Offset(w * 0.5f, w * 0.5f), w * 0.34f))
                    }
                    val bite = Path().apply {
                        addOval(androidx.compose.ui.geometry.Rect(Offset(w * 0.66f, w * 0.38f), w * 0.29f))
                    }
                    drawPath(Path.combine(androidx.compose.ui.graphics.PathOperation.Difference, moon, bite), color)
                }
                PlayerIcon.Audio -> {
                    // A speaker with sound waves.
                    val sw = w * 0.075f
                    drawPath(
                        Path().apply {
                            moveTo(w * 0.14f, w * 0.38f)
                            lineTo(w * 0.3f, w * 0.38f)
                            lineTo(w * 0.5f, w * 0.2f)
                            lineTo(w * 0.5f, w * 0.8f)
                            lineTo(w * 0.3f, w * 0.62f)
                            lineTo(w * 0.14f, w * 0.62f)
                            close()
                        },
                        color,
                    )
                    if (icon == PlayerIcon.Audio) {
                        for (r in listOf(w * 0.16f, w * 0.3f)) {
                            drawArc(color, -45f, 90f, false, Offset(w * 0.5f - r, w * 0.5f - r), androidx.compose.ui.geometry.Size(r * 2, r * 2), style = Stroke(sw, cap = StrokeCap.Round))
                        }
                    } else {
                        drawLine(color, Offset(w * 0.62f, w * 0.5f), Offset(w * 0.9f, w * 0.5f), sw, StrokeCap.Round)
                        drawLine(color, Offset(w * 0.76f, w * 0.36f), Offset(w * 0.76f, w * 0.64f), sw, StrokeCap.Round)
                    }
                }
                PlayerIcon.Subtitles -> {
                    val sw = w * 0.07f
                    drawRoundRect(color, Offset(w * 0.1f, w * 0.2f), androidx.compose.ui.geometry.Size(w * 0.8f, w * 0.6f), androidx.compose.ui.geometry.CornerRadius(w * 0.1f), style = Stroke(sw))
                    drawLine(color, Offset(w * 0.24f, w * 0.5f), Offset(w * 0.44f, w * 0.5f), sw, StrokeCap.Round)
                    drawLine(color, Offset(w * 0.52f, w * 0.5f), Offset(w * 0.76f, w * 0.5f), sw, StrokeCap.Round)
                    drawLine(color, Offset(w * 0.24f, w * 0.64f), Offset(w * 0.6f, w * 0.64f), sw, StrokeCap.Round)
                }
                PlayerIcon.Sources -> {
                    val sw = w * 0.075f
                    for (i in 0..2) {
                        val y = w * (0.28f + i * 0.22f)
                        drawCircle(color, w * 0.055f, Offset(w * 0.18f, y))
                        drawLine(color, Offset(w * 0.32f, y), Offset(w * 0.86f, y), sw, StrokeCap.Round)
                    }
                }
                PlayerIcon.Picture -> {
                    // Four corners of a frame.
                    val sw = w * 0.075f
                    val a = w * 0.14f
                    val b = w * 0.86f
                    val l = w * 0.22f
                    listOf(Offset(a, w * 0.22f) to Pair(1f, 1f), Offset(b, w * 0.22f) to Pair(-1f, 1f), Offset(a, w * 0.78f) to Pair(1f, -1f), Offset(b, w * 0.78f) to Pair(-1f, -1f)).forEach { (p, d) ->
                        drawLine(color, p, Offset(p.x + l * d.first, p.y), sw, StrokeCap.Round)
                        drawLine(color, p, Offset(p.x, p.y + l * d.second * 0.8f), sw, StrokeCap.Round)
                    }
                }
                PlayerIcon.Info -> {
                    val sw = w * 0.07f
                    drawCircle(color, w * 0.38f, Offset(w / 2, w / 2), style = Stroke(sw))
                    drawCircle(color, w * 0.05f, Offset(w / 2, w * 0.32f))
                    drawLine(color, Offset(w / 2, w * 0.46f), Offset(w / 2, w * 0.7f), sw * 1.1f, StrokeCap.Round)
                }
                PlayerIcon.Next -> {
                    drawPath(
                        Path().apply {
                            moveTo(w * 0.2f, w * 0.2f)
                            lineTo(w * 0.66f, w * 0.5f)
                            lineTo(w * 0.2f, w * 0.8f)
                            close()
                        },
                        color,
                    )
                    drawRoundRect(color, Offset(w * 0.7f, w * 0.2f), androidx.compose.ui.geometry.Size(w * 0.11f, w * 0.6f), androidx.compose.ui.geometry.CornerRadius(w * 0.04f))
                }
                PlayerIcon.Episodes -> {
                    // A card with two more stacked behind it, and a play mark.
                    val sw = w * 0.07f
                    drawLine(color, Offset(w * 0.32f, w * 0.12f), Offset(w * 0.68f, w * 0.12f), sw, StrokeCap.Round)
                    drawLine(color, Offset(w * 0.22f, w * 0.25f), Offset(w * 0.78f, w * 0.25f), sw, StrokeCap.Round)
                    drawRoundRect(color, Offset(w * 0.1f, w * 0.38f), androidx.compose.ui.geometry.Size(w * 0.8f, w * 0.5f), androidx.compose.ui.geometry.CornerRadius(w * 0.09f), style = Stroke(sw))
                    drawPath(
                        Path().apply {
                            moveTo(w * 0.43f, w * 0.51f)
                            lineTo(w * 0.62f, w * 0.63f)
                            lineTo(w * 0.43f, w * 0.75f)
                            close()
                        },
                        color,
                    )
                }
                PlayerIcon.Channels -> {
                    val sw = w * 0.07f
                    drawRoundRect(color, Offset(w * 0.1f, w * 0.18f), androidx.compose.ui.geometry.Size(w * 0.8f, w * 0.52f), androidx.compose.ui.geometry.CornerRadius(w * 0.08f), style = Stroke(sw))
                    drawLine(color, Offset(w * 0.34f, w * 0.84f), Offset(w * 0.66f, w * 0.84f), sw, StrokeCap.Round)
                    drawLine(color, Offset(w * 0.5f, w * 0.7f), Offset(w * 0.5f, w * 0.84f), sw, StrokeCap.Round)
                }
                PlayerIcon.Favourite, PlayerIcon.FavouriteOn -> {
                    val star = Path()
                    for (i in 0 until 10) {
                        val rr = if (i % 2 == 0) w * 0.4f else w * 0.17f
                        val ang = Math.toRadians(-90.0 + i * 36.0)
                        val x = w / 2 + (rr * Math.cos(ang)).toFloat()
                        val y = w * 0.53f + (rr * Math.sin(ang)).toFloat()
                        if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
                    }
                    star.close()
                    if (icon == PlayerIcon.FavouriteOn) drawPath(star, ZappColors.Star) else drawPath(star, color, style = Stroke(w * 0.065f, join = StrokeJoin.Round))
                }
                PlayerIcon.Restart -> {
                    val r = w * 0.32f
                    drawArc(color, -60f, 300f, false, Offset(w / 2 - r, w / 2 - r), androidx.compose.ui.geometry.Size(r * 2, r * 2), style = Stroke(w * 0.075f, cap = StrokeCap.Round))
                    drawPath(
                        Path().apply {
                            moveTo(w * 0.62f, w * 0.1f)
                            lineTo(w * 0.8f, w * 0.24f)
                            lineTo(w * 0.6f, w * 0.34f)
                            close()
                        },
                        color,
                    )
                    drawPath(
                        Path().apply {
                            moveTo(w * 0.44f, w * 0.38f)
                            lineTo(w * 0.62f, w * 0.5f)
                            lineTo(w * 0.44f, w * 0.62f)
                            close()
                        },
                        color,
                    )
                }
                PlayerIcon.LastChannel -> {
                    val sw = w * 0.075f
                    drawLine(color, Offset(w * 0.18f, w * 0.36f), Offset(w * 0.82f, w * 0.36f), sw, StrokeCap.Round)
                    drawLine(color, Offset(w * 0.66f, w * 0.22f), Offset(w * 0.82f, w * 0.36f), sw, StrokeCap.Round)
                    drawLine(color, Offset(w * 0.66f, w * 0.5f), Offset(w * 0.82f, w * 0.36f), sw, StrokeCap.Round)
                    drawLine(color, Offset(w * 0.18f, w * 0.66f), Offset(w * 0.82f, w * 0.66f), sw, StrokeCap.Round)
                    drawLine(color, Offset(w * 0.34f, w * 0.52f), Offset(w * 0.18f, w * 0.66f), sw, StrokeCap.Round)
                    drawLine(color, Offset(w * 0.34f, w * 0.8f), Offset(w * 0.18f, w * 0.66f), sw, StrokeCap.Round)
                }
                PlayerIcon.Back10, PlayerIcon.Forward10 -> {
                    val back = icon == PlayerIcon.Back10
                    val r = w * 0.38f
                    drawArc(
                        color,
                        startAngle = if (back) -60f else -120f,
                        sweepAngle = if (back) 300f else -300f,
                        useCenter = false,
                        topLeft = Offset(w / 2 - r, w / 2 - r),
                        size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                        style = Stroke(w * 0.07f, cap = StrokeCap.Round),
                    )
                    // Arrow head at the top of the circle.
                    val tipX = if (back) w * 0.5f - r * 0.5f else w * 0.5f + r * 0.5f
                    val dir = if (back) -1f else 1f
                    drawPath(
                        Path().apply {
                            moveTo(tipX + dir * w * 0.12f, w * 0.12f - w * 0.02f)
                            lineTo(tipX - dir * w * 0.02f, w * 0.12f + w * 0.06f)
                            lineTo(tipX + dir * w * 0.08f, w * 0.12f + w * 0.16f)
                            close()
                        },
                        color,
                    )
                }
            }
        }
        if (icon == PlayerIcon.Back10 || icon == PlayerIcon.Forward10) {
            Text("10", color = color, fontSize = (size.value * 0.27f).sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/**
 * The player's buttons: just an icon. On focus a white disc appears behind it and the icon turns
 * dark. Nothing animates, grows or re-lays out, so moving along the row costs almost nothing while
 * a film is decoding (the shared FocusSurface, with its scale, colour and glow animations, was what
 * made the controls feel slow on a busy box).
 */
@Composable
internal fun PlayerIconButton(
    icon: PlayerIcon,
    size: Dp,
    glyph: Dp,
    requester: FocusRequester?,
    tint: Color = Color.White.copy(alpha = 0.85f),
    /** The film player's look: on focus a ring in the theme's colours with a soft glow, instead of a white disc. */
    ring: Boolean = false,
    /** With [ring]: a faint ring even at rest, for the main button (play/pause). */
    restRing: Boolean = false,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val own = remember { FocusRequester() }
    val colors = if (ring) barColors() else emptyList()
    val click by androidx.compose.runtime.rememberUpdatedState(onClick)
    val down = remember { booleanArrayOf(false) }
    Box(
        Modifier
            .size(size)
            .trackedFocusRequester(requester ?: own)
            .onFocusChanged {
                focused = it.isFocused
                if (!it.isFocused) down[0] = false
            }
            .onKeyEvent { e ->
                if (e.key != Key.DirectionCenter && e.key != Key.Enter && e.key != Key.NumPadEnter) return@onKeyEvent false
                // Clicks on release (like everywhere else), so a press that opens something never
                // clicks whatever appears under it.
                if (e.type == KeyEventType.KeyDown) {
                    if (e.nativeKeyEvent.repeatCount == 0) down[0] = true
                } else if (e.type == KeyEventType.KeyUp && down[0]) {
                    down[0] = false
                    click()
                }
                true
            }
            .focusable()
            .drawBehind {
                if (!ring) {
                    if (focused) drawCircle(Color.White)
                    return@drawBehind
                }
                // Plain circles and gradients, no blur or animation: cheap while a film decodes.
                val r = this.size.minDimension / 2f
                val diagonal = Offset(this.size.width, this.size.height)
                if (focused) {
                    drawCircle(Brush.radialGradient(0.62f to colors.last().copy(alpha = 0.34f), 1f to Color.Transparent, center = center, radius = r * 1.55f), radius = r * 1.55f)
                    drawCircle(Color.White.copy(alpha = 0.14f), r)
                    val sw = 2.5.dp.toPx()
                    drawCircle(Brush.linearGradient(colors, start = Offset.Zero, end = diagonal), r - sw / 2f, style = Stroke(sw))
                } else if (restRing) {
                    drawCircle(Color.White.copy(alpha = 0.08f), r)
                    val sw = 2.dp.toPx()
                    drawCircle(Brush.linearGradient(colors.map { it.copy(alpha = it.alpha * 0.5f) }, start = Offset.Zero, end = diagonal), r - sw / 2f, style = Stroke(sw))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (!focused || ring) GlyphShadow(icon, glyph)
        PlayerGlyph(icon, if (focused) (if (ring) Color.White else Color(0xFF101218)) else tint, glyph)
    }
}

/** One soft shadow under a player icon, so it reads over a bright picture (no blur: cheap to draw). */
@Composable
internal fun GlyphShadow(icon: PlayerIcon, size: Dp) {
    PlayerGlyph(icon, Color.Black.copy(alpha = 0.35f), size, Modifier.offset(y = 1.5.dp))
}

/** Up (while something inside has focus) runs [onUp] instead of moving focus, whenever [now] says so. */
internal fun Modifier.upCloses(onUp: (() -> Unit)?, now: () -> Boolean = { true }): Modifier =
    if (onUp == null) this else this.onPreviewKeyEvent { e ->
        if (e.key == Key.DirectionUp && now()) {
            if (e.type == KeyEventType.KeyDown) onUp()
            true
        } else {
            false
        }
    }

/** Whether the seek bar is showing (it hides for streams that can't be moved through). */
internal fun Playback.hasSeekBar(): Boolean {
    if (replay != null) return true
    val d = player.duration
    return player.isCurrentMediaItemSeekable && d > 0 && d != C.TIME_UNSET
}

/**
 * A player option as a small icon. While it has focus, its name and current value appear above it,
 * so the row itself stays clean.
 */
@Composable
internal fun IconOption(icon: PlayerIcon, label: String, value: String?, onClick: () -> Unit, requester: FocusRequester? = null, accent: Boolean = false, main: Boolean = false) =
    // Live TV's buttons wear the film player's look: a ring in the theme's colours on focus, and the
    // main button (play/pause) a little bigger with a faint ring at rest.
    PlayerIconButton(
        icon,
        if (main) 46.dp else 38.dp,
        if (main) 21.dp else 19.dp,
        requester,
        tint = if (accent) ZappColors.Accent else Color.White.copy(alpha = 0.8f),
        ring = true,
        restRing = main,
        onClick = onClick,
    )

/** A player option as quiet text; its current value appears beneath it while it has focus. */
@Composable
private fun ChipButton(label: String, value: String?, onClick: () -> Unit, requester: FocusRequester? = null, accent: Boolean = false) {
    FocusSurface(
        onClick = onClick,
        focusRequester = requester,
        shape = RoundedCornerShape(10.dp),
        focusScale = 1.04f,
        restColor = Color.Transparent,
        focusColor = Color.Transparent,
    ) { focused ->
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp).widthIn(max = 200.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                label,
                fontSize = TextSize.Body,
                fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Medium,
                color = when {
                    focused -> Color.White
                    accent -> ZappColors.Accent
                    else -> Color.White.copy(alpha = 0.72f)
                },
                maxLines = 1,
                style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0x99000000), Offset(0f, 1.5f), 6f)),
            )
            Spacer(Modifier.height(4.dp))
            Box(Modifier.height(16.dp)) {
                if (focused && value != null) {
                    Text(value, fontSize = TextSize.Label, color = ZappColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}

@Composable
internal fun VodControls(
    playback: Playback,
    info: MediaInfo,
    next: Video?,
    focusable: Boolean,
    onAudio: () -> Unit,
    onSubtitles: () -> Unit,
    onDetails: () -> Unit,
    onSources: () -> Unit,
    onNext: () -> Unit,
    markers: List<com.zapp.tv.data.Segment> = emptyList(),
    chapterAt: (Long) -> String? = { null },
    thumbs: SeekThumbs? = null,
    onUpFromTop: (() -> Unit)? = null,
    entry: FocusRequester? = null,
    /** Opens the episode list (null: a film, or nothing to choose from). */
    onEpisodes: (() -> Unit)? = null,
    /** Put away: opening them again starts at play/pause, not the last button used. */
    closed: Boolean = false,
) {
    val first = entry ?: remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    // Back from Audio or Subtitles: to the button you opened it from (or play/pause), and again a
    // moment later if the closing panel still had it.
    val optionFocus = remember { HashMap<String, FocusRequester>() }
    var lastOption by remember { mutableStateOf<String?>(null) }
    var inside by remember { mutableStateOf(false) }
    LaunchedEffect(closed) { if (closed) lastOption = null }
    LaunchedEffect(focusable) {
        if (!focusable) return@LaunchedEffect
        repeat(6) { attempt ->
            val back = if (attempt < 2) lastOption?.let { optionFocus[it] } else null
            (back ?: first).tryRequest()
            delay(90)
            if (inside) return@LaunchedEffect
        }
    }
    val away = LocalControlsAway.current
    val playing by produceState(playback.player.playWhenReady, away) {
        while (true) {
            value = playback.player.playWhenReady
            delay(if (away) 5_000 else 300)
        }
    }
    val audio = playback.choices(C.TRACK_TYPE_AUDIO)
    val subtitles = playback.choices(C.TRACK_TYPE_TEXT)
    val audioNow = audio.firstOrNull { it.selected }?.let { listOf(it.label, it.detail).filter { s -> s.isNotBlank() }.joinToString(", ") }
    val subsNow = when {
        subtitles.isEmpty() -> "None available"
        else -> subtitles.firstOrNull { it.selected }?.label ?: "Off"
    }

    fun seekBy(ms: Long) {
        playback.skipBy(ms)
    }

    // The button you're on is named under it: which one (by key), each one's name and setting, and
    // where each sits across the screen. State, so the caption alone redraws as you move.
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val names = remember { androidx.compose.runtime.mutableStateMapOf<String, Pair<String, String?>>() }
    val centres = remember { androidx.compose.runtime.mutableStateMapOf<String, Float>() }

    @Composable
    fun named(key: String, label: String, value: String?, option: Boolean, content: @Composable () -> Unit) {
        val name = label to value
        if (androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation { names[key] } != name) names[key] = name
        Box(
            Modifier
                .onGloballyPositioned { c ->
                    val x = c.positionInRoot().x + c.size.width / 2f
                    if (centres[key] != x) centres[key] = x
                }
                .onFocusChanged {
                    if (it.hasFocus) {
                        focusedKey = key
                        lastOption = if (option) key else null
                    } else if (focusedKey == key) {
                        focusedKey = null
                    }
                },
        ) { content() }
    }

    @Composable
    fun opt(icon: PlayerIcon, label: String, value: String?, accent: Boolean = false, onClick: () -> Unit) =
        named(label, label, value, option = true) {
            PlayerIconButton(
                icon, 36.dp, 18.dp, optionFocus.getOrPut(label) { FocusRequester() },
                tint = if (accent) ZappColors.Accent else Color.White.copy(alpha = 0.82f),
                ring = true,
                onClick = onClick,
            )
        }

    Column(Modifier.onFocusChanged { inside = it.hasFocus }) {
        playback.error?.let {
            ErrorBanner("This source isn't playing. Try again, or choose another source.")
        }
        // Down from the bar goes to play/pause, in the middle of the row below.
        Box(Modifier.upCloses(onUpFromTop).focusProperties { down = first.orDefault() }) {
            SeekBar(playback, active = focusable, markers = markers, chapterAt = chapterAt, thumbs = thumbs, requester = seekFocus, inline = true)
        }
        Spacer(Modifier.height(6.dp))
        // One centred row: back 10, play/pause and forward 10, then the options.
        // The buttons are the top row when there's no seek bar (or the source failed).
        Box(
            Modifier
                .fillMaxWidth()
                .upCloses(onUpFromTop) { playback.error != null || !playback.hasSeekBar() }
                .focusGroup()
                // Up from any button goes to the seek bar.
                .focusProperties { if (playback.error == null && playback.hasSeekBar()) up = seekFocus.orDefault() },
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (playback.error != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ChipButton("Choose another source", null, onSources, requester = first, accent = true)
                        ChipButton("Try again", null, { playback.retry() })
                    }
                } else {
                    named("back", "Back 10 seconds", null, option = false) {
                        PlayerIconButton(PlayerIcon.Back10, 36.dp, 20.dp, null, ring = true) { seekBy(-10_000) }
                    }
                    Spacer(Modifier.width(12.dp))
                    named("play", if (playing) "Pause" else "Play", null, option = false) {
                        PlayerIconButton(if (playing) PlayerIcon.Pause else PlayerIcon.Play, 46.dp, 21.dp, first, ring = true, restRing = true) { playback.togglePause() }
                    }
                    Spacer(Modifier.width(12.dp))
                    named("forward", "Forward 10 seconds", null, option = false) {
                        PlayerIconButton(PlayerIcon.Forward10, 36.dp, 20.dp, null, ring = true) { seekBy(10_000) }
                    }
                }
                Box(Modifier.padding(horizontal = 14.dp).width(1.dp).height(20.dp).background(Color.White.copy(alpha = 0.2f)))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    opt(PlayerIcon.Audio, "Audio", audioNow ?: "Default", onClick = onAudio)
                    opt(PlayerIcon.Subtitles, "Subtitles", subsNow, onClick = onSubtitles)
                    opt(PlayerIcon.Sources, "Sources", null, onClick = onSources)
                    opt(PlayerIcon.Picture, "Picture", listOf("Fit", "Fill", "Stretch")[playback.pictureMode]) { playback.pictureMode = (playback.pictureMode + 1) % 3 }
                    opt(PlayerIcon.Boost, "Night mode", if (playback.boost) "On: loud parts quieter, speech clearer" else "Off") { playback.toggleBoost(!playback.boost) }
                    opt(PlayerIcon.Info, "Stream info", null, onClick = onDetails)
                    onEpisodes?.let { opt(PlayerIcon.Episodes, "Episodes", info.episodeLabel, onClick = it) }
                    if (next != null) opt(PlayerIcon.Next, "Next episode", next.episode?.let { e -> "S${next.season ?: 1} E$e" }, accent = true, onClick = onNext)
                }
            }
        }
        ButtonCaption({ focusedKey }, names, centres)
    }
}

/**
 * The name (and setting) of the button you're on, centred under it and kept on screen at the ends.
 * Its own small part of the screen: moving along the row redraws only this.
 */
@Composable
private fun ButtonCaption(focused: () -> String?, names: Map<String, Pair<String, String?>>, centres: Map<String, Float>) {
    val key = focused()
    val name = key?.let { names[it] }
    val left = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    Layout(
        content = {
            if (name != null) {
                Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold))
                        append(name.first)
                        pop()
                        name.second?.let {
                            pushStyle(androidx.compose.ui.text.SpanStyle(color = ZappColors.Dim, fontWeight = FontWeight.Medium))
                            append("  ·  $it")
                            pop()
                        }
                    },
                    fontSize = TextSize.Small,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0x99000000), Offset(0f, 1.5f), 6f)),
                )
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .height(18.dp)
            .onGloballyPositioned { c ->
                val x = c.positionInRoot().x
                if (left.floatValue != x) left.floatValue = x
            },
    ) { parts, c ->
        val p = parts.firstOrNull()?.measure(c.copy(minWidth = 0, minHeight = 0))
        layout(c.maxWidth, c.maxHeight) {
            if (p != null) {
                val centre = key?.let { centres[it] } ?: (left.floatValue + c.maxWidth / 2f)
                val x = (centre - left.floatValue - p.width / 2f).toInt().coerceIn(0, (c.maxWidth - p.width).coerceAtLeast(0))
                p.place(x, (c.maxHeight - p.height) / 2)
            }
        }
    }
}


/** "Skip intro": a slim pill that slides up, with a ring that empties as the intro runs out. */
@Composable
internal fun SkipPill(label: String, remaining: Float, requester: FocusRequester, onClick: () -> Unit) {
    val ring by androidx.compose.animation.core.animateFloatAsState(remaining, androidx.compose.animation.core.tween(450), label = "skipRing")
    val colors = barColors()
    PlayerPill(requester, onClick, contentPadding = PaddingValues(start = 8.dp, end = 18.dp, top = 7.dp, bottom = 7.dp)) { _, fg ->
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val stroke = 2.5.dp.toPx()
                drawCircle(fg.copy(alpha = 0.22f), radius = size.minDimension / 2 - stroke / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
                // The ring empties as the intro runs out, in the theme's colours.
                drawArc(
                    Brush.linearGradient(colors, start = Offset.Zero, end = Offset(size.width, size.height)),
                    startAngle = -90f,
                    sweepAngle = 360f * ring,
                    useCenter = false,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                )
            }
            PlayerGlyph(PlayerIcon.Next, fg, 11.dp)
        }
        Spacer(Modifier.width(10.dp))
        Text(label, color = fg, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * The film player's pill button (Skip intro, Play now, Keep watching): see-through dark with a thin
 * outline in the theme's colours at rest. With focus, like the round player buttons: a thicker ring
 * in the theme's gradient, a light see-through fill and a soft glow, and the text stays white.
 */
@Composable
internal fun PlayerPill(
    requester: FocusRequester?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    content: @Composable RowScope.(focused: Boolean, fg: Color) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = barColors()
    val shape = lookShape(RoundedCornerShape(50))
    Box(
        modifier.drawBehind {
            if (!focused) return@drawBehind
            // A soft glow around the pill, in the theme's colour (plain layers: cheap during a film).
            val r = size.height / 2f
            for ((grow, alpha) in listOf(10.dp.toPx() to 0.08f, 6.dp.toPx() to 0.14f, 3.dp.toPx() to 0.20f)) {
                drawRoundRect(
                    colors.last().copy(alpha = alpha),
                    topLeft = Offset(-grow, -grow),
                    size = androidx.compose.ui.geometry.Size(size.width + grow * 2, size.height + grow * 2),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(r + grow),
                )
            }
        },
    ) {
        FocusSurface(
            onClick = onClick,
            focusRequester = requester,
            onFocusChange = { focused = it },
            shape = RoundedCornerShape(50),
            focusScale = 1.04f,
            scaleMs = 90,
            restColor = Color.Black.copy(alpha = 0.5f),
            focusColor = Color.Black.copy(alpha = 0.45f),
        ) { f ->
            val fg = Color.White
            Row(
                Modifier
                    .then(
                        if (f) Modifier.background(Color.White.copy(alpha = 0.14f)).border(2.5.dp, Brush.horizontalGradient(colors), shape)
                        else Modifier.border(1.5.dp, Brush.horizontalGradient(colors.map { it.copy(alpha = it.alpha * 0.6f) }), shape),
                    )
                    .padding(contentPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) { content(f, fg) }
        }
    }
}


/**
 * Down while paused: who's in it (round photos), the parts of it to jump to (start, recap, intro,
 * credits), and the sound and subtitles in use, in one panel over the paused picture.
 */
@Composable
private fun ScenePanel(
    mvm: MediaViewModel,
    request: PlayRequest,
    playback: Playback,
    segments: com.zapp.tv.data.Segments?,
    onSeek: (Long) -> Unit,
    onAudio: () -> Unit,
    onSubtitles: () -> Unit,
) {
    val tmdb by produceState<com.zapp.tv.data.TmdbDetails?>(null, request.meta.id) { value = runCatching { mvm.tmdbDetails(request.meta.id, request.meta.type) }.getOrNull() }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(120)
        first.tryRequest()
    }
    val audio = playback.choices(C.TRACK_TYPE_AUDIO).firstOrNull { it.selected }?.label ?: "Default"
    val subs = playback.choices(C.TRACK_TYPE_TEXT).firstOrNull { it.selected }?.label ?: "Off"
    val parts = buildList {
        add("Start" to 0L)
        segments?.recap?.let { add("Recap" to it.startMs) }
        segments?.intro?.let { add("Intro" to it.startMs); add("After the intro" to it.endMs) }
        segments?.outro?.let { add("Credits" to it.startMs) }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.8f), Color.Black.copy(alpha = 0.92f))))
            .padding(start = 56.dp, end = 56.dp, top = 80.dp, bottom = 30.dp),
    ) {
        Column(Modifier.focusGroup()) {
            Text("PARTS", color = ZappColors.Accent, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                parts.forEachIndexed { i, (label, at) ->
                    ZButton("$label  ${formatClock(at)}", { onSeek(at) }, style = ButtonStyle.Quiet, focusRequester = if (i == 0) first else null)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("SOUND AND SUBTITLES", color = ZappColors.Accent, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZButton("Audio: $audio", onAudio, style = ButtonStyle.Quiet)
                ZButton("Subtitles: $subs", onSubtitles, style = ButtonStyle.Quiet)
            }
            val cast = tmdb?.cast.orEmpty().take(10)
            if (cast.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Text("IN IT", color = ZappColors.Accent, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    cast.forEach { p ->
                        Column(Modifier.width(76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                Modifier.size(60.dp).clip(androidx.compose.foundation.shape.CircleShape).background(ZappColors.Glass),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (p.photo != null) {
                                    coil3.compose.AsyncImage(model = p.photo, contentDescription = p.name, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            Text(p.name, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            p.role?.let { Text(it, fontSize = TextSize.Tag, color = ZappColors.Dim, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Back to close", color = ZappColors.Faint, fontSize = TextSize.Small)
        }
    }
}
