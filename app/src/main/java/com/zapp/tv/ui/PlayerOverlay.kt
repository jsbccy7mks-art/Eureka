@file:OptIn(ExperimentalComposeUiApi::class)

package com.zapp.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.foundation.border
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.zIndex
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.Image
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.paging.compose.LazyPagingItems
import com.zapp.tv.data.Channel
import com.zapp.tv.data.ChannelRow
import com.zapp.tv.data.Programme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val ZapUp = setOf(Key.DirectionUp, Key.ChannelDown)
private val ZapDown = setOf(Key.DirectionDown, Key.ChannelUp)
private val SelectKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)
private val LiveNavKeys = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight) + SelectKeys

private enum class PlayerPanel { None, Controls, Channels, Audio, Subtitles, Details, MiniGuide, Versions }

/**
 * Fullscreen player.
 * Up/Down: change channel. OK: controls (audio, subtitles, stream info...). Left: channel list.
 * Right: programme info. Hold OK or Menu: favourite. Back closes the open panel, then the player.
 */
@Composable
fun PlayerOverlay(
    vm: AppViewModel,
    playback: Playback,
    rows: LazyPagingItems<ChannelRow>,
    onClose: () -> Unit,
    onRestart: ((Channel, Programme) -> Unit)? = null,
) {
    val channel = playback.channel ?: return
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val now = rememberNow()
    val timeFormat = rememberTimeFormat()

    var panel by remember { mutableStateOf(PlayerPanel.None) }
    var infoVisible by remember { mutableStateOf(true) }
    var infoTick by remember { mutableIntStateOf(0) }
    // When a key was last pressed (not state: a press shouldn't rebuild the whole player).
    val lastKey = remember { longArrayOf(System.currentTimeMillis()) }
    // The controls' first button, and whether the player itself (not a control) holds focus.
    val controlsEntry = remember { FocusRequester() }
    var rootFocused by remember { mutableStateOf(false) }
    var zapJob by remember { mutableStateOf<Job?>(null) }
    var favTick by remember { mutableIntStateOf(0) }
    // The channel you were on before this one (for "Last channel").
    var previous by remember { mutableStateOf<Channel?>(null) }
    var lastSeen by remember { mutableStateOf<Channel?>(null) }
    LaunchedEffect(channel.streamUrl) {
        if (lastSeen != null && lastSeen?.streamUrl != channel.streamUrl) previous = lastSeen
        lastSeen = channel
    }
    val press = remember { BooleanArray(2) } // [0] OK down, [1] long press fired

    DisposableEffect(Unit) {
        playback.fullscreen = true
        view.keepScreenOn = true
        onDispose {
            playback.fullscreen = false
            view.keepScreenOn = false
            playback.backToPreview()
        }
    }

    BackHandler {
        panel = when (panel) {
            PlayerPanel.Audio, PlayerPanel.Subtitles, PlayerPanel.Details, PlayerPanel.Versions -> PlayerPanel.Controls
            PlayerPanel.Controls, PlayerPanel.Channels, PlayerPanel.MiniGuide -> PlayerPanel.None
            PlayerPanel.None -> {
                onClose()
                PlayerPanel.None
            }
        }
    }

    LaunchedEffect(panel) { if (panel == PlayerPanel.None) focus.tryRequest() }

    // Open the controls when a stream fails, so "Try again" is one press away.
    LaunchedEffect(playback.error) { if (playback.error != null) panel = PlayerPanel.Controls }

    // Controls tidy themselves away after a while without key presses.
    LaunchedEffect(panel) {
        if (panel == PlayerPanel.Controls && playback.error == null) {
            lastKey[0] = System.currentTimeMillis()
            while (true) {
                val left = 9_000 - (System.currentTimeMillis() - lastKey[0])
                if (left <= 0) break
                delay(left)
            }
            // Paused: the controls stay until you play again.
            while (!playback.player.playWhenReady) delay(500)
            panel = PlayerPanel.None
        }
    }

    LaunchedEffect(channel.streamUrl) {
        delay(10_000)
        vm.recordWatched(channel)
    }

    LaunchedEffect(infoTick) {
        infoVisible = true
        delay(5_000)
        infoVisible = false
    }

    val programmes by produceState(emptyList<Programme>(), channel.streamUrl, now / 60_000) {
        value = vm.nowNext(channel)
    }
    val favorite by produceState(false, channel.streamUrl, favTick) {
        value = vm.isFavorite(channel)
    }

    // The other versions of this channel (Tidy list), for the Versions button.
    val versions by produceState(emptyList<com.zapp.tv.data.TidyList.Version>(), channel.streamUrl) {
        value = emptyList()
        value = vm.versions(channel)
    }
    // What its picture really is, once it has settled: the Tidy list goes by that rather than the name.
    LaunchedEffect(channel.streamUrl) {
        delay(15_000)
        val h = playback.player.videoSize.height
        if (h > 0 && playback.error == null && playback.channel?.streamUrl == channel.streamUrl && playback.replay == null) vm.sawPicture(channel, h)
    }

    fun toggleFavorite(c: Channel) {
        vm.toggleFavorite(c) { favTick++ }
    }

    fun zap(forward: Boolean) {
        if (zapJob?.isActive == true) return
        zapJob = scope.launch {
            val current = playback.channel ?: return@launch
            val next = vm.neighbor(current, forward)
            if (next != null && next.streamUrl != current.streamUrl) {
                vm.lastChannelUrl = next.streamUrl
                playback.play(next)
                infoTick++
            }
            delay(300) // a held key doesn't hammer the provider
        }
    }

    // While the player is open, focus never stays outside it.
    var holdsFocus by remember { mutableStateOf(true) }
    LaunchedEffect(holdsFocus) {
        if (holdsFocus) return@LaunchedEffect
        delay(60)
        if (!holdsFocus) focus.tryRequest()
    }
    val back = remember { BackPress() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onFocusChanged { holdsFocus = it.hasFocus }
            .onPreviewKeyEvent {
                // Back with nothing open leaves the player, straight away, whatever else is on screen.
                // (Only a press that began here: Back held in the channel list opens this, and is still down as it does.)
                val pressed = back.onKey(it)
                if (it.key == Key.Back && panel == PlayerPanel.None) {
                    if (pressed) onClose()
                    return@onPreviewKeyEvent true
                }
                // Play/pause works whatever is on screen.
                if (it.key == Key.MediaPlayPause || it.key == Key.MediaPlay || it.key == Key.MediaPause) {
                    if (it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) {
                        lastKey[0] = System.currentTimeMillis()
                        playback.mediaKey()
                        if (panel == PlayerPanel.None) infoTick++
                    }
                    return@onPreviewKeyEvent true
                }
                // Any key while a panel is open keeps the controls from hiding; channel keys always zap.
                if (it.type == KeyEventType.KeyDown) {
                    lastKey[0] = System.currentTimeMillis()
                    if (panel != PlayerPanel.None && (it.key == Key.ChannelUp || it.key == Key.ChannelDown)) {
                        zap(it.key == Key.ChannelUp)
                        return@onPreviewKeyEvent true
                    }
                }
                false
            }
            .onKeyEvent { e ->
                // The controls are up but focus slipped out of them (a panel closed under it, say):
                // any key puts it back on the controls instead of doing nothing.
                if (rootFocused && panel == PlayerPanel.Controls && e.type == KeyEventType.KeyDown && e.key in LiveNavKeys) {
                    controlsEntry.tryRequest()
                    return@onKeyEvent true
                }
                if (panel != PlayerPanel.None) return@onKeyEvent false
                val key = e.key
                when (e.type) {
                    KeyEventType.KeyDown -> when {
                        key in ZapUp -> {
                            zap(false)
                            true
                        }
                        key in ZapDown -> {
                            zap(true)
                            true
                        }
                        key in SelectKeys -> {
                            if (e.nativeKeyEvent.repeatCount == 0) {
                                press[0] = true
                                press[1] = false
                            } else if (press[0] && !press[1]) {
                                press[1] = true
                                toggleFavorite(channel)
                            }
                            true
                        }
                        key == Key.DirectionLeft -> {
                            panel = PlayerPanel.Channels
                            true
                        }
                        // Right: now and next on the channels around this one, without leaving it.
                        key == Key.DirectionRight -> {
                            panel = PlayerPanel.MiniGuide
                            true
                        }
                        key == Key.Menu -> {
                            panel = PlayerPanel.Controls
                            true
                        }
                        key == Key.MediaRewind -> {
                            playback.seekLive(-10_000)
                            infoTick++
                            true
                        }
                        key == Key.MediaFastForward -> {
                            playback.seekLive(10_000)
                            infoTick++
                            true
                        }
                        else -> false
                    }
                    KeyEventType.KeyUp -> when {
                        key in SelectKeys -> {
                            val shortPress = press[0] && !press[1]
                            press[0] = false
                            press[1] = false
                            if (shortPress) panel = PlayerPanel.Controls
                            true
                        }
                        else -> false
                    }
                    else -> false
                }
            }
            .trackedFocusRequester(focus)
            .onFocusChanged { rootFocused = it.isFocused }
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        FullscreenVideo(
            playback = playback,
            modifier = Modifier.aspectRatio(playback.aspect, matchHeightConstraintsFirst = playback.aspect < 16f / 9f + 0.01f),
        )

        SubtitleLayer(playback.cues, vm.settings, raisedForPanel = panel == PlayerPanel.Controls || infoVisible)

        if (playback.buffering && playback.error == null) {
            ZappLoader(30.dp)
        }

        AnimatedVisibility(
            visible = infoVisible && panel == PlayerPanel.None,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut(),
        ) {
            BottomScrim(bottom = 16.dp) { InfoBar(channel, favorite, programmes, now, timeFormat, hints = true, playback = playback) }
        }

        var controlsTop by remember { mutableIntStateOf(0) }
        AnimatedVisibility(
            visible = panel == PlayerPanel.Controls || panel == PlayerPanel.Audio || panel == PlayerPanel.Subtitles || panel == PlayerPanel.Details || panel == PlayerPanel.Versions,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(androidx.compose.animation.core.tween(110)),
            exit = fadeOut(androidx.compose.animation.core.tween(160)),
        ) {
            BottomScrim(bottom = 16.dp, onTop = { controlsTop = it }) {
                Box {
                ControlsPanel(
                    playback = playback,
                    channel = channel,
                    favorite = favorite,
                    programmes = programmes,
                    now = now,
                    timeFormat = timeFormat,
                    focusable = panel == PlayerPanel.Controls,
                    // Up from the top of the controls puts them away, like Back.
                    onUpFromTop = { panel = PlayerPanel.None },
                    entry = controlsEntry,
                    onChannels = { panel = PlayerPanel.Channels },
                    onAudio = { panel = PlayerPanel.Audio },
                    onSubtitles = { panel = PlayerPanel.Subtitles },
                    onDetails = { panel = PlayerPanel.Details },
                    onVersions = if (versions.size > 1) ({ panel = PlayerPanel.Versions }) else null,
                    version = versions.firstOrNull { it.channel.streamUrl == channel.streamUrl }?.label,
                    onFavorite = { toggleFavorite(channel) },
                    onNextChannel = { zap(true) },
                    onLastChannel = previous?.let { p ->
                        {
                            vm.lastChannelUrl = p.streamUrl
                            playback.play(p)
                            panel = PlayerPanel.None
                            infoTick++
                        }
                    },
                    onRestart = onRestart?.let { restart ->
                        programmes.firstOrNull { it.start <= now && it.stop > now }
                            ?.takeIf { vm.canCatchUp(channel, it.start, it.stop) }
                            ?.let { p -> { restart(channel, p) } }
                    },
                )
                }
            }
        }

        AnimatedVisibility(
            visible = panel == PlayerPanel.MiniGuide,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = fadeIn() + slideInHorizontally { it / 3 },
            exit = fadeOut() + slideOutHorizontally { it / 3 },
        ) {
            MiniGuide(vm, channel, now, timeFormat) { c ->
                if (c.streamUrl != channel.streamUrl) {
                    vm.lastChannelUrl = c.streamUrl
                    playback.play(c)
                    infoTick++
                }
                panel = PlayerPanel.None
            }
        }

        AnimatedVisibility(
            visible = panel == PlayerPanel.Channels,
            modifier = Modifier.align(Alignment.CenterStart),
            enter = fadeIn() + slideInHorizontally { -it / 3 },
            exit = fadeOut() + slideOutHorizontally { -it / 3 },
        ) {
            ChannelListPanel(
                vm = vm,
                rows = rows,
                current = channel,
                now = now,
                onPick = { row ->
                    vm.lastChannelUrl = row.channel.streamUrl
                    playback.play(row.channel)
                    panel = PlayerPanel.None
                    infoTick++
                },
                onFavorite = { row -> toggleFavorite(row.channel) },
                onClose = { panel = PlayerPanel.None },
            )
        }

        // Keeps showing the panel that was open while it slides out (it used to flash Stream info).
        val sidePanelOpen = panel == PlayerPanel.Audio || panel == PlayerPanel.Subtitles || panel == PlayerPanel.Details || panel == PlayerPanel.Versions
        val lastSidePanel = remember { arrayOf(PlayerPanel.Details) }
        if (sidePanelOpen) lastSidePanel[0] = panel
        val sidePanel = lastSidePanel[0]
        AnimatedVisibility(
            visible = sidePanelOpen,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = fadeIn() + slideInHorizontally { it / 3 },
            exit = fadeOut() + slideOutHorizontally { it / 3 },
        ) {
            androidx.compose.runtime.CompositionLocalProvider(LocalControlsTop provides controlsTop) { when (sidePanel) {
                PlayerPanel.Audio -> TrackPanel(
                    title = "Audio",
                    choices = playback.choices(C.TRACK_TYPE_AUDIO),
                    offOption = null,
                    onPick = {
                        playback.select(it)
                        panel = PlayerPanel.Controls
                    },
                )
                PlayerPanel.Subtitles -> TrackPanel(
                    title = "Subtitles",
                    choices = playback.choices(C.TRACK_TYPE_TEXT),
                    offOption = !playback.subtitlesShowing,
                    onOff = {
                        playback.subtitlesOff()
                        panel = PlayerPanel.Controls
                    },
                    onPick = {
                        playback.select(it)
                        panel = PlayerPanel.Controls
                    },
                )
                PlayerPanel.Versions -> VersionsPanel(versions, channel.streamUrl) { v ->
                    vm.pickVersion(v.channel)
                    vm.lastChannelUrl = v.channel.streamUrl
                    playback.play(v.channel)
                    panel = PlayerPanel.None
                    infoTick++
                }
                else -> DetailsPanel(playback)
            } }
        }
    }
}

/** The versions of a channel ("4K · HEVC", "RAW"), each with the provider's own name for it. */
@Composable
private fun VersionsPanel(versions: List<com.zapp.tv.data.TidyList.Version>, current: String, onPick: (com.zapp.tv.data.TidyList.Version) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.tryRequest() }
    SidePanel("Versions") {
        Text("The one you choose is used from now on.", color = ZappColors.Dim, fontSize = TextSize.Small)
        Spacer(Modifier.height(8.dp))
        TvColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = PanelFade)) {
            items(versions.size) { i ->
                val v = versions[i]
                val on = v.channel.streamUrl == current
                TrackRow(v.label, v.detail, on, if (on || (i == 0 && versions.none { it.channel.streamUrl == current })) first else null) { onPick(v) }
            }
        }
    }
}

@Composable
internal fun BottomScrim(bottom: androidx.compose.ui.unit.Dp = 26.dp, onTop: ((Int) -> Unit)? = null, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            // A soft fade from the bottom, no panel: the picture stays visible behind the controls.
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.82f))))
            .padding(start = 56.dp, end = 56.dp, top = 90.dp, bottom = bottom),
    ) {
        Box(if (onTop == null) Modifier else Modifier.onGloballyPositioned { onTop(it.positionInRoot().y.toInt()) }) { content() }
    }
}

@Composable
private fun ControlsPanel(
    playback: Playback,
    channel: Channel,
    favorite: Boolean,
    programmes: List<Programme>,
    now: Long,
    timeFormat: java.text.DateFormat,
    focusable: Boolean,
    onUpFromTop: (() -> Unit)? = null,
    entry: FocusRequester? = null,
    onChannels: () -> Unit,
    onAudio: () -> Unit,
    onSubtitles: () -> Unit,
    onDetails: () -> Unit,
    onVersions: (() -> Unit)? = null,
    version: String? = null,
    onFavorite: () -> Unit,
    onNextChannel: () -> Unit,
    onLastChannel: (() -> Unit)? = null,
    onRestart: (() -> Unit)? = null,
) {
    val first = entry ?: remember { FocusRequester() }
    val barFocus = remember { FocusRequester() }
    // Back from Audio or Subtitles: to the button you opened it from (or play/pause), and again a
    // moment later if the closing panel still had it.
    val optionFocus = remember { HashMap<String, FocusRequester>() }
    var lastOption by remember { mutableStateOf<String?>(null) }
    var inside by remember { mutableStateOf(false) }
    LaunchedEffect(focusable) {
        if (!focusable) return@LaunchedEffect
        repeat(6) { attempt ->
            val back = if (attempt < 2) lastOption?.let { optionFocus[it] } else null
            (back ?: first).tryRequest()
            delay(90)
            if (inside) return@LaunchedEffect
        }
    }
    val audio = playback.choices(C.TRACK_TYPE_AUDIO)
    val subtitles = playback.choices(C.TRACK_TYPE_TEXT)
    val playing by produceState(playback.player.playWhenReady) {
        while (true) {
            value = playback.player.playWhenReady
            delay(300)
        }
    }

    /** Whether the picture is live, and whether it can be moved back from there. */
    val where by produceState(true to true, channel.streamUrl) {
        while (true) {
            value = (playback.behindLive() <= 1_000) to playback.canRewindLive()
            delay(400)
        }
    }

    Column(Modifier.onFocusChanged { inside = it.hasFocus }) {
        InfoBar(channel, favorite, programmes, now, timeFormat, hints = false, playback = playback, bar = true)
        playback.error?.let {
            Spacer(Modifier.height(12.dp))
            ErrorBanner("$it Try again, or move to another channel.")
        }
        // The bar with its times on the same line (like the film player), close under the programme
        // and close over the buttons: the programme, the bar and the buttons read as one block.
        Box(Modifier.upCloses(onUpFromTop)) {
            LiveTimeshiftBar(playback, focusable, requester = barFocus)
        }
        var caption by remember { mutableStateOf<String?>(null) }
        Box(Modifier.fillMaxWidth().height(16.dp), contentAlignment = Alignment.Center) {
            caption?.let {
                Text(it, fontSize = TextSize.Small, color = Color.White.copy(alpha = 0.85f), maxLines = 1, style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0x99000000), androidx.compose.ui.geometry.Offset(0f, 1.5f), 6f)))
            }
        }
        // Transport in the middle (always the same buttons, so nothing shifts as you press them);
        // channel choices on the left; tracks, favourite and info on the right.
        Box(
            Modifier
                .fillMaxWidth()
                .focusGroup()
                // Up from any button goes to the bar above.
                .focusProperties { up = barFocus.orDefault() },
        ) {
            @Composable
            fun opt(icon: PlayerIcon, label: String, value: String? = null, accent: Boolean = false, requester: FocusRequester? = null, main: Boolean = false, faded: Boolean = false, onClick: () -> Unit) {
                Box(
                    Modifier.graphicsLayer { alpha = if (faded) 0.4f else 1f }.onFocusChanged {
                        if (it.hasFocus) {
                            caption = listOfNotNull(label, value).joinToString("  ·  ")
                            lastOption = label.takeIf { requester == null }
                        } else if (caption?.startsWith(label) == true) {
                            caption = null
                        }
                    },
                ) {
                    IconOption(icon, label, value, onClick, requester = requester ?: optionFocus.getOrPut(label) { FocusRequester() }, accent = accent, main = main)
                }
            }
            Row(Modifier.align(Alignment.CenterStart), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                opt(PlayerIcon.Channels, "Channels", onClick = onChannels)
                onLastChannel?.let { opt(PlayerIcon.LastChannel, "Last channel", onClick = it) }
                onRestart?.let { opt(PlayerIcon.Restart, "Watch from the start", "Catch-up", onClick = it) }
            }
            Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (playback.error != null) {
                    opt(PlayerIcon.Restart, "Try again", requester = first) { playback.retry() }
                    opt(PlayerIcon.Next, "Next channel", onClick = onNextChannel)
                } else {
                    // Always the same buttons, on every channel; faded when there's nothing to move to.
                    val (live, can) = where
                    val back = can || channel.catchupDays > 0
                    opt(PlayerIcon.Back10, "Back 10 seconds", if (back) null else "Not on this channel", faded = !back) { playback.seekLive(-10_000) }
                    opt(if (playing) PlayerIcon.Pause else PlayerIcon.Play, if (playing) "Pause" else "Play", requester = first, main = true) { playback.togglePause() }
                    opt(PlayerIcon.Forward10, "Forward 10 seconds", if (live) "You're live" else null, faded = live) { if (!live) playback.seekLive(10_000) }
                    opt(PlayerIcon.Next, "Back to live", if (live) "You're live" else null, accent = !live, faded = live) { if (!live) playback.goLive() }
                }
            }
            Row(Modifier.align(Alignment.CenterEnd), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                onVersions?.let { opt(PlayerIcon.Sources, "Versions", version, onClick = it) }
                opt(PlayerIcon.Audio, "Audio", audio.firstOrNull { it.selected }?.label ?: if (audio.size > 1) "${audio.size} tracks" else null, onClick = onAudio)
                opt(PlayerIcon.Subtitles, "Subtitles", when {
                    subtitles.isEmpty() -> "None"
                    playback.subtitlesShowing -> "On"
                    else -> "Off"
                }, onClick = onSubtitles)
                opt(if (favorite) PlayerIcon.FavouriteOn else PlayerIcon.Favourite, if (favorite) "Remove from favourites" else "Add to favourites", onClick = onFavorite)
                opt(PlayerIcon.Info, "Stream info", playback.techParts().joinToString(" · ").ifBlank { null }, onClick = onDetails)
            }
        }
    }
}

/** What the seek bar shows: where you are, how long it is, whether it can be moved through, and how far it's buffered. */
private data class SeekState(val position: Long, val duration: Long, val seekable: Boolean, val buffered: Long)

/** The film player's controls are built but not showing: what they follow (time, play state) is only glanced at. */
internal val LocalControlsAway = androidx.compose.runtime.compositionLocalOf { false }

/** Progress and seeking, shown only when the stream can actually be moved through. */
@Composable
internal fun SeekBar(
    playback: Playback,
    active: Boolean,
    markers: List<com.zapp.tv.data.Segment> = emptyList(),
    /** The name of the part at a moment ("Intro", "Credits"), shown with the preview. */
    chapterAt: (Long) -> String? = { null },
    thumbs: SeekThumbs? = null,
    /** For Up from the buttons below to land here. */
    requester: FocusRequester? = null,
    /** The film player's look: the time so far left of the bar, the full length right, and a playhead always showing. */
    inline: Boolean = false,
) {
    val player = playback.player
    var barFocused by remember { mutableStateOf(false) }
    // While you seek: quicker updates, and a moment's memory that you're seeking.
    var seekingUntil by remember { mutableLongStateOf(0L) }
    val away = LocalControlsAway.current
    val state by produceState(SeekState(0L, 0L, false, 0L), active, away) {
        var last = playback.positionMs()
        while (true) {
            // On a Dolby Vision film a skip waits a moment to be joined by the next: the bar shows where it will land.
            val p = playback.skipAimMs ?: playback.positionMs()
            if (kotlin.math.abs(p - last) > 3_000) seekingUntil = System.currentTimeMillis() + 1_600
            last = p
            // A catch-up replay always has a bar: its whole programme, moved through by re-asking the provider.
            value = SeekState(p, playback.lengthMs(), playback.replay != null || player.isCurrentMediaItemSeekable, playback.bufferedMs())
            delay(if (away) 10_000 else if (barFocused || System.currentTimeMillis() < seekingUntil) 150 else 500)
        }
    }
    val (position, duration, seekable, buffered) = state
    if (!seekable || duration <= 0 || duration == C.TIME_UNSET) return

    val seeking = barFocused || System.currentTimeMillis() < seekingUntil
    LaunchedEffect(position / 10_000, seeking) { if (seeking) thumbs?.request(position) }
    val picture = thumbs?.shown?.takeIf { seeking && kotlin.math.abs(it.first - position) < 40_000 }

    Spacer(Modifier.height(2.dp))
    // The bar's weight follows the Look: Cinema fine, Bold streaming heavy (it doubles when you're on it).
    val barBase = when (LookState.look) { Look.Cinema -> 2.dp; Look.Bold -> 5.dp; else -> 3.dp }
    val thick by androidx.compose.animation.core.animateDpAsState(if (barFocused) barBase * 2 else barBase, androidx.compose.animation.core.tween(160), label = "bar")
    val fraction = (position.toFloat() / duration).coerceIn(0f, 1f)
    Column {
      Row(verticalAlignment = Alignment.Bottom) {
        if (inline) SeekTime(formatClock(position), Color.White, end = false)
        Column(Modifier.weight(1f)) {
        // While seeking: a picture from that moment, with the time and part, above the playhead.
        // In the film player it floats over the title and everything else, without moving them.
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(if (inline) 6.dp else if (thumbs != null && seeking) 128.dp else if (seeking) 24.dp else 6.dp)
                .zIndex(1f),
        ) {
            if (seeking) {
                val boxW = if (picture != null) 176.dp else 70.dp
                val x = if (inline) {
                    // Centred on the playhead (the track starts 10dp in), kept on the bar's width.
                    (10.dp + (maxWidth - 20.dp) * fraction - boxW / 2).coerceIn(0.dp, (maxWidth - boxW).coerceAtLeast(0.dp))
                } else {
                    (maxWidth - boxW) * fraction
                }
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .then(if (inline) Modifier.wrapContentHeight(Alignment.Bottom, unbounded = true) else Modifier)
                        .offset(x = x)
                        .width(boxW),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (picture != null) {
                        androidx.compose.foundation.Image(
                            picture.second,
                            contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier
                                .width(176.dp)
                                .height(99.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(8.dp)),
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        listOfNotNull(formatClock(position), chapterAt(position)).joinToString("  ·  "),
                        fontSize = TextSize.Small,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Color.Black.copy(alpha = 0.6f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }
        FocusSurface(
            onClick = { playback.togglePause() },
            focusRequester = requester,
            onFocusChange = { barFocused = it },
            modifier = Modifier
                .fillMaxWidth()
                .height(20.dp)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val step = if (e.nativeKeyEvent.repeatCount > 4) 60_000L else 10_000L
                    when (e.key) {
                        Key.DirectionRight -> {
                            // A second short of the end, so holding Right never finishes the film by accident.
                            playback.skipBy(step)
                            true
                        }
                        Key.DirectionLeft -> {
                            playback.skipBy(-step)
                            true
                        }
                        else -> false
                    }
                },
            shape = RoundedCornerShape(50),
            focusScale = 1f,
            restColor = Color.Transparent,
            focusColor = Color.Transparent,
        ) { focused ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().movingHeight { thick + 10.dp }) {
                    val h = thick.toPx()
                    val y = size.height / 2f
                    // Inline, the track sits a halo's width in from each end, so the playhead never gets cut off.
                    val x0 = if (inline) 10.dp.toPx() else 0f
                    val w = size.width - 2f * x0
                    val r = androidx.compose.ui.geometry.CornerRadius(h / 2f)
                    drawRoundRect(Color.White.copy(alpha = 0.2f), androidx.compose.ui.geometry.Offset(x0, y - h / 2f), androidx.compose.ui.geometry.Size(w, h), r)
                    // How much is ready ahead of the playhead: a lighter shade between the track and the progress.
                    val bufferedW = (buffered.toFloat() / duration).coerceIn(0f, 1f) * w
                    if (bufferedW > 0f) drawRoundRect(Color.White.copy(alpha = 0.4f), androidx.compose.ui.geometry.Offset(x0, y - h / 2f), androidx.compose.ui.geometry.Size(bufferedW, h), r)
                    // Intro, recap and credits marked on the bar.
                    for (m in markers) {
                        val a = (m.startMs.toFloat() / duration).coerceIn(0f, 1f) * w
                        val b = (m.endMs.toFloat() / duration).coerceIn(0f, 1f) * w
                        drawRect(Color.White.copy(alpha = 0.45f), androidx.compose.ui.geometry.Offset(x0 + a, y - h / 2f), androidx.compose.ui.geometry.Size((b - a).coerceAtLeast(2f), h))
                    }
                    drawRoundRect(
                        Brush.horizontalGradient(barColors(), startX = x0, endX = x0 + w),
                        androidx.compose.ui.geometry.Offset(x0, y - h / 2f),
                        androidx.compose.ui.geometry.Size(w * fraction, h),
                        r,
                    )
                    val head = androidx.compose.ui.geometry.Offset(x0 + w * fraction, y)
                    if (inline) {
                        // Always a playhead, with a soft halo in the theme's colour.
                        // Kept inside the bar's 20dp, whatever the Look's thickness.
                        val dot = (if (focused) h * 1.25f else maxOf(h * 1.7f, 4.5.dp.toPx())).coerceAtMost(7.dp.toPx())
                        drawCircle(barColors().last().copy(alpha = 0.3f), radius = (dot + 3.dp.toPx()).coerceAtMost(9.5.dp.toPx()), center = head)
                        drawCircle(Color.White, radius = dot, center = head)
                    } else if (focused) {
                        drawCircle(Color.White, radius = h * 1.25f, center = head)
                    }
                }
            }
        }
        }
        if (inline) SeekTime("−" + formatClock((duration - position).coerceAtLeast(0)), Color.White.copy(alpha = 0.6f), end = true)
      }
        if (!inline) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(formatClock(position), color = Color.White.copy(alpha = 0.75f), fontSize = TextSize.Small, fontWeight = FontWeight.Medium)
                Spacer(Modifier.weight(1f))
                Text("-" + formatClock(duration - position), color = Color.White.copy(alpha = 0.55f), fontSize = TextSize.Small, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** A time beside the seek bar, level with it; fixed-width digits so it doesn't jiggle as it counts. */
@Composable
private fun SeekTime(text: String, color: Color, end: Boolean, weight: FontWeight = FontWeight.Medium) {
    Box(
        Modifier.height(20.dp).widthIn(min = 64.dp).padding(start = if (end) 4.dp else 0.dp, end = if (end) 0.dp else 4.dp),
        contentAlignment = if (end) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Text(text, color = color, fontSize = TextSize.Small, fontWeight = weight, maxLines = 1, style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"))
    }
}

internal fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val sec = total % 60
    return if (h > 0) String.format(java.util.Locale.UK, "%d:%02d:%02d", h, m, sec)
    else String.format(java.util.Locale.UK, "%d:%02d", m, sec)
}

/**
 * Where the player's controls begin (pixels from the top of the screen; 0: not known yet). The panels
 * at the side end just above it, so a long list never runs behind the title, seek bar and buttons.
 */
internal val LocalControlsTop = androidx.compose.runtime.compositionLocalOf { 0 }

/** The soft fade at the foot of a side panel's list; lists leave this much room after their last item. */
internal val PanelFade = 18.dp

@Composable
internal fun SidePanel(
    title: String,
    width: androidx.compose.ui.unit.Dp = 360.dp,
    /** The whole height of the screen (the controls are away). */
    full: Boolean = false,
    content: @Composable () -> Unit,
) {
    val top = LocalControlsTop.current
    val height = if (full || top <= 0) null else with(androidx.compose.ui.platform.LocalDensity.current) { top.toDp() } - 6.dp
    val dst = androidx.compose.ui.graphics.BlendMode.DstIn
    Box(Modifier.width(width).fillMaxHeight()) {
        // The dark behind it: solid under the text, melting away on the left and just above the controls.
        Box(
            Modifier
                .fillMaxWidth()
                .then(if (height == null) Modifier.fillMaxHeight() else Modifier.height(height + 6.dp))
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawBehind {
                    drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.09f to ZappColors.Bg.copy(alpha = 0.9f), 0.3f to ZappColors.Bg.copy(alpha = 0.97f), 1f to ZappColors.Bg.copy(alpha = 0.97f)))
                    if (height != null) drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - 30.dp.toPx(), endY = size.height), blendMode = dst)
                },
        )
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (height == null) Modifier.fillMaxHeight() else Modifier.height(height))
                .padding(start = 36.dp, end = 32.dp, top = 32.dp, bottom = if (height == null) 24.dp else 0.dp)
                // Focus stays in the panel: pressing past the end of its list does nothing (Back closes it).
                .trapFocus(),
        ) {
            Text(title, fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            if (full) {
                content()
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = size.height - PanelFade.toPx(), endY = size.height), blendMode = dst)
                        },
                ) { MarginScrolling(PanelFade) { content() } }
            }
        }
    }
}

@Composable
internal fun TrackPanel(
    title: String,
    choices: List<TrackChoice>,
    offOption: Boolean?,
    onPick: (TrackChoice) -> Unit,
    onOff: () -> Unit = {},
    onStyle: (() -> Unit)? = null,
    /** Add-on subtitles that came after the start (name, detail): loaded only when picked. */
    late: List<Pair<String, String>> = emptyList(),
    onLate: (Int) -> Unit = {},
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { firstFocus.tryRequest() }
    SidePanel(title) {
        onStyle?.let {
            TrackRow("Timing and look", "Sync, font, bold, style, size", false, null, it)
            Spacer(Modifier.height(8.dp))
        }
        if (choices.isEmpty() && late.isEmpty()) {
            Text(
                if (offOption != null) "This channel has no subtitles." else "This channel has one audio track.",
                color = ZappColors.Dim,
                fontSize = TextSize.Body,
            )
        }
        TvColumn(verticalArrangement = Arrangement.spacedBy(4.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = PanelFade)) {
            if (offOption != null) {
                item(key = "off") {
                    TrackRow("Off", "", offOption, if (offOption || choices.none { it.selected }) firstFocus else null, onOff)
                }
            }
            items(choices.size) { i ->
                val c = choices[i]
                val takeFocus = c.selected || (offOption == null && i == 0 && choices.none { it.selected })
                TrackRow(c.label, c.detail, c.selected, if (takeFocus) firstFocus else null) { onPick(c) }
            }
            items(late.size) { i ->
                TrackRow(late[i].first, late[i].second, false, null) { onLate(i) }
            }
        }
    }
}

@Composable
private fun TrackRow(label: String, detail: String, selected: Boolean, requester: FocusRequester?, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = requester,
        selected = selected,
        shape = RoundedCornerShape(10.dp),
    ) { focused ->
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, color = if (focused) ZappColors.OnFocus else ZappColors.Text, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                if (detail.isNotEmpty()) {
                    Text(detail, color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim, fontSize = TextSize.Small)
                }
            }
            if (selected) {
                Box(
                    Modifier
                        .size(8.dp)
                        .clip(RoundedCornerShape(50))
                        .background(if (focused) ZappColors.OnFocus else ZappColors.Signal),
                )
            }
        }
    }
}

@Composable
internal fun DetailsPanel(playback: Playback) {
    val rows by produceState(playback.details()) {
        while (true) {
            value = playback.details()
            delay(1_000)
        }
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.tryRequest() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    SidePanel("Stream info") {
        // A focusable holder so Back and the remote keep working while this panel is open; Up and Down scroll
        // the list when it is taller than the screen (the frame timing rows make it long).
        Box(
            Modifier
                .fillMaxHeight()
                .trackedFocusRequester(focus)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (e.key) {
                        Key.DirectionDown -> {
                            if (scroll.canScrollForward) scope.launch { scroll.animateScrollBy(150f) }
                            true
                        }
                        Key.DirectionUp -> {
                            if (scroll.canScrollBackward) scope.launch { scroll.animateScrollBy(-150f) }
                            true
                        }
                        else -> false
                    }
                }
                .focusable(),
        ) {
            Column(Modifier.verticalScroll(scroll).padding(bottom = PanelFade), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                rows.forEach { (label, value) ->
                    if (value.length > 20) {
                        // A long value gets the whole width under its label instead of a thin column that wraps to many lines.
                        Column {
                            Text(label, color = ZappColors.Dim, fontSize = TextSize.Small)
                            Text(value, fontSize = TextSize.Small, fontWeight = FontWeight.Medium)
                        }
                    } else {
                        Row {
                            Text(label, color = ZappColors.Dim, fontSize = TextSize.Small, modifier = Modifier.width(120.dp))
                            Text(value, fontSize = TextSize.Small, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

/** Subtitles drawn by the app, so they follow the size and style chosen in Settings. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun SubtitleLayer(cues: List<Cue>, settings: com.zapp.tv.data.Settings, raisedForPanel: Boolean) {
    if (cues.isEmpty()) return
    val size = when (settings.subtitleSize) {
        0 -> 17.sp
        2 -> 27.sp
        3 -> 33.sp
        else -> 22.sp
    }
    val bottom = when {
        raisedForPanel -> 190.dp
        settings.subtitleRaised -> 96.dp
        else -> 40.dp
    }
    Box(
        Modifier
            .fillMaxSize()
            .padding(start = 72.dp, end = 72.dp, bottom = bottom),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            cues.forEach { cue ->
                val bitmap = cue.bitmap
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxWidth(if (cue.size > 0f && cue.size <= 1f) cue.size else 0.7f),
                    )
                }
                cue.text?.toString()?.takeIf { it.isNotBlank() }?.let { text -> SubtitleText(text, size, settings.subtitleStyle) }
            }
        }
    }
}

@Composable
fun SubtitleText(text: String, size: androidx.compose.ui.unit.TextUnit, style: Int) {
    val shadow = Shadow(Color.Black, Offset(0f, 2f), 8f)
    val modifier = if (style == 1) {
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xCC000000))
            .padding(horizontal = 10.dp, vertical = 3.dp)
    } else {
        Modifier
    }
    Text(
        text = text,
        modifier = modifier,
        style = TextStyle(
            fontFamily = Inter,
            fontSize = size,
            lineHeight = size * 1.25f,
            fontWeight = FontWeight.Medium,
            color = if (style == 2) Color(0xFFFFE14D) else Color.White,
            textAlign = TextAlign.Center,
            shadow = if (style == 1) null else shadow,
        ),
    )
}

@Composable
private fun InfoBar(
    channel: Channel,
    favorite: Boolean,
    programmes: List<Programme>,
    now: Long,
    timeFormat: java.text.DateFormat,
    hints: Boolean,
    playback: Playback? = null,
    /** A seek or timeshift bar sits right under this: it shows where you are, so the programme's own line is left out. */
    bar: Boolean = false,
) {
    val current = programmes.firstOrNull { it.start <= now && it.stop > now }
    // What's actually playing (refreshed every few seconds), and a quality badge from it.
    val tech by produceState(emptyList<String>(), channel.streamUrl) {
        while (playback != null) {
            value = playback.techParts()
            delay(2_000)
        }
    }
    val badge = playback?.videoHeight?.takeIf { it > 0 }?.let { heightBadge(it) } ?: qualityBadge(channel.name)
    val next = programmes.firstOrNull { it.start > now }

    Box(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val art = current?.icon
            if (art != null) {
                AsyncImage(
                    model = art,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .height(54.dp)
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(ZappColors.Glass),
                )
                Spacer(Modifier.width(12.dp))
            }
            LogoTile(channel.logo, channel.name, 50.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        channel.number.toString(),
                        color = ZappColors.Dim,
                        fontSize = TextSize.Body,
                        fontWeight = FontWeight.Medium,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        channel.name,
                        fontSize = TextSize.Heading,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (favorite) {
                        Spacer(Modifier.width(8.dp))
                        StarGlyph(ZappColors.Star, 13.dp)
                    }
                    if (channel.catchupDays > 0) {
                        Spacer(Modifier.width(8.dp))
                        CatchupMark(channel.catchupDays, false)
                    }
                    Spacer(Modifier.width(10.dp))
                    // The film player's badges: LIVE (or how far behind, after pausing or rewinding) in the
                    // theme's colours, then what's playing: FHD, HDR and the frame rate outlined, sound in white.
                    val behindMs = playback?.behindLive() ?: 0L
                    if (behindMs >= 1_000) QualityBadge("−" + formatClock(behindMs), primary = false) else QualityBadge("LIVE", primary = true)
                    badge?.let {
                        Spacer(Modifier.width(5.dp))
                        QualityBadge(it, primary = false, video = true)
                    }
                    // The rest of what's playing beside it: HDR, frame rate, sound.
                    tech.filter { it !in setOf("4K", "1080p", "720p", "SD") }.take(3).forEach {
                        Spacer(Modifier.width(5.dp))
                        QualityBadge(it, primary = false, video = it == "Dolby Vision" || it == "HDR10" || it == "HLG" || it.endsWith(" fps"))
                    }
                }
                Spacer(Modifier.height(4.dp))
                if (current != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            current.title,
                            fontSize = TextSize.Body,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "${timeFormat.format(current.start)} – ${timeFormat.format(current.stop)}",
                            color = ZappColors.Dim,
                            fontSize = TextSize.Small,
                        )
                    }
                    if (!bar) {
                        Spacer(Modifier.height(6.dp))
                        ProgressLine(progressOf(current.start, current.stop, now), Modifier.width(420.dp))
                    }
                } else {
                    Text("No guide information", color = ZappColors.Dim, fontSize = TextSize.Body)
                }
                if (next != null) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "Next at ${timeFormat.format(next.start)}: ${next.title}",
                        color = ZappColors.Faint,
                        fontSize = TextSize.Small,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (hints) {
                Spacer(Modifier.width(24.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp), horizontalAlignment = Alignment.Start) {
                    KeyHint("OK", "Controls")
                    KeyHint("Left", "Channels")
                    KeyHint("Up / Down", "Change channel")
                }
            }
        }
    }
}

@Composable
private fun ChannelListPanel(
    vm: AppViewModel,
    rows: LazyPagingItems<ChannelRow>,
    current: Channel,
    now: Long,
    onPick: (ChannelRow) -> Unit,
    onFavorite: (ChannelRow) -> Unit,
    onClose: () -> Unit,
) {
    val listState = rememberLazyListState()
    var pendingUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val index = vm.indexInScope(current.streamUrl)
        if (index >= 0) listState.scrollToItem((index - 3).coerceAtLeast(0))
        pendingUrl = if (index >= 0) current.streamUrl else rows.peekOrNull(0)?.channel?.streamUrl
    }

    Column(
        Modifier
            .width(360.dp)
            .fillMaxHeight()
            .background(Brush.horizontalGradient(listOf(ZappColors.Bg.copy(alpha = 0.95f), ZappColors.Bg.copy(alpha = 0.90f), ZappColors.Bg.copy(alpha = 0.00f))))
            .padding(start = 28.dp, end = 24.dp, top = 28.dp, bottom = 20.dp)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight) {
                    onClose()
                    true
                } else {
                    false
                }
            },
    ) {
        Text("Channels", fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        TvColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            contentPadding = PaddingValues(vertical = 4.dp),
        ) {
            items(count = rows.itemCount, key = { it }) { index ->
                val row = rows[index]
                if (row == null) {
                    Spacer(
                        Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                    )
                } else {
                    val requester = remember { FocusRequester() }
                    if (row.channel.streamUrl == pendingUrl) {
                        LaunchedEffect(Unit) {
                            requester.tryRequest()
                            pendingUrl = null
                        }
                    }
                    val isCurrent = row.channel.streamUrl == current.streamUrl
                    FocusSurface(
                        onClick = { onPick(row) },
                        onLongClick = { onFavorite(row) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(46.dp),
                        focusRequester = requester,
                        selected = isCurrent,
                        shape = RoundedCornerShape(10.dp),
                        focusScale = 1f,
                    ) { focused ->
                        Row(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                row.channel.number.toString(),
                                color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint,
                                fontSize = TextSize.Small,
                                modifier = Modifier.width(32.dp),
                                maxLines = 1,
                            )
                            LogoTile(row.channel.logo, row.channel.name, 30.dp, onLight = focused)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    row.channel.name,
                                    color = if (focused) ZappColors.OnFocus else ZappColors.Text,
                                    fontSize = TextSize.Body,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                row.nowTitle?.let {
                                    Text(
                                        it,
                                        color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim,
                                        fontSize = TextSize.Small,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (row.channel.catchupDays > 0) {
                                Spacer(Modifier.width(6.dp))
                                CatchupMark(row.channel.catchupDays, focused)
                            }
                            if (row.isFavorite) {
                                Spacer(Modifier.width(6.dp))
                                StarGlyph(ZappColors.Star, 10.dp)
                            }
                            if (isCurrent) {
                                Spacer(Modifier.width(7.dp))
                                LiveDot()
                            }
                        }
                        if (row.nowTitle != null && !focused) {
                            ProgressLine(
                                progressOf(row.nowStart, row.nowStop, now),
                                Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(start = 84.dp, bottom = 4.dp)
                                    .width(70.dp),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            KeyHint("OK", "Watch")
            KeyHint("Back", "Close")
        }
    }
}

/** Font for film and series subtitles (Settings: 0 Default, 1 Sans, 2 Serif, 3 Condensed, 4 Typewriter). */
fun subtitleFont(i: Int): androidx.compose.ui.text.font.FontFamily = when (i) {
    1 -> androidx.compose.ui.text.font.FontFamily.SansSerif
    2 -> androidx.compose.ui.text.font.FontFamily.Serif
    3 -> androidx.compose.ui.text.font.FontFamily(
        androidx.compose.ui.text.font.Typeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.NORMAL)),
    )
    4 -> androidx.compose.ui.text.font.FontFamily.Monospace
    else -> Inter
}

val SubtitleFontNames = listOf("Default", "Sans", "Serif", "Condensed", "Typewriter")
val SubtitleStyleNames = listOf("Drop shadow", "Outline", "Outline and shadow", "Dark box", "Plain")
val SubtitleSizeNames = listOf("Small", "Medium", "Large", "Extra large")

fun vodSubtitleSize(i: Int) = when (i) {
    0 -> 18.sp
    2 -> 28.sp
    3 -> 34.sp
    else -> 23.sp
}

/** Film and series subtitles, in your chosen font, weight and style. */
@Composable
fun VodSubtitleText(text: String, size: androidx.compose.ui.unit.TextUnit, font: Int, bold: Boolean, style: Int) {
    val base = TextStyle(
        fontFamily = subtitleFont(font),
        fontSize = size,
        lineHeight = size * 1.25f,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Medium,
        textAlign = TextAlign.Center,
    )
    val shadow = Shadow(Color.Black.copy(alpha = 0.85f), Offset(0f, 2f), 8f)
    val box = style == 3
    Box(
        if (box) Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xCC000000)).padding(horizontal = 10.dp, vertical = 3.dp) else Modifier,
        contentAlignment = Alignment.Center,
    ) {
        if (style == 1 || style == 2) {
            // Outline: the same text drawn as a black stroke underneath.
            Text(
                text,
                style = base.copy(
                    color = Color.Black,
                    drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = size.value * 0.22f, join = androidx.compose.ui.graphics.StrokeJoin.Round),
                    shadow = if (style == 2) shadow else null,
                ),
            )
        }
        Text(text, style = base.copy(color = Color.White, shadow = if (style == 0) shadow else null))
    }
}

/**
 * Subtitles for films and series: your own look, and moved by the timing offset when there is one.
 */
@Composable
internal fun VodSubtitleLayer(playback: Playback, settings: com.zapp.tv.data.Settings, raisedForPanel: Boolean) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val http = remember { (context.applicationContext as com.zapp.tv.ZappApp).sharedHttp }
    // With an offset, the text is worked out from the playback position several times a second.
    val shifted by produceState<List<String>?>(null, playback.subtitleOffsetMs, playback.subtitleRate, playback.media?.videoId) {
        while (playback.subtitleOffsetMs != 0L || playback.subtitleRate != 1.0) {
            value = playback.subtitleTextNow(http, scope)
            delay(100)
        }
        value = null
    }
    val texts = shifted ?: playback.cues.mapNotNull { it.text?.toString()?.takeIf { t -> t.isNotBlank() } }
    val bitmaps = if (shifted == null) playback.cues.mapNotNull { c -> c.bitmap?.let { it to c.size } } else emptyList()
    if (texts.isEmpty() && bitmaps.isEmpty()) return
    val bottom = when {
        raisedForPanel -> 200.dp
        settings.vodSubRaised -> 96.dp
        else -> 40.dp
    }
    Box(
        Modifier
            .fillMaxSize()
            .padding(start = 72.dp, end = 72.dp, bottom = bottom),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            bitmaps.forEach { (b, w) ->
                Image(bitmap = b.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxWidth(if (w > 0f && w <= 1f) w else 0.7f))
            }
            texts.forEach { VodSubtitleText(it, vodSubtitleSize(settings.vodSubSize), settings.vodSubFont, settings.vodSubBold, settings.vodSubStyle) }
        }
    }
}


/** Films and series: subtitle timing and look, changed live over the picture. Left/Right adjust. */
@Composable
internal fun SubtitleStylePanel(playback: Playback, settings: com.zapp.tv.data.Settings) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.tryRequest() }
    SidePanel("Subtitles: timing and look", full = true) {
        @Composable
        fun row(label: String, value: String, requester: FocusRequester? = null, change: (Int) -> Unit) {
            FocusSurface(
                onClick = { change(1) },
                modifier = Modifier
                    .fillMaxWidth()
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionLeft -> { change(-1); true }
                            Key.DirectionRight -> { change(1); true }
                            else -> false
                        }
                    },
                focusRequester = requester,
                shape = RoundedCornerShape(10.dp),
            ) { focused ->
                Row(Modifier.padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, color = if (focused) ZappColors.OnFocus else ZappColors.Text, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    Text(if (focused) "‹  $value  ›" else value, color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim, fontSize = TextSize.Body)
                }
            }
        }
        val o = playback.subtitleOffsetMs
        val speed = playback.subtitleRate
        val timing = when {
            o == 0L && speed == 1.0 -> "In time"
            o == 0L -> "0.0 s"
            o > 0 -> "+%.1f s later".format(java.util.Locale.UK, o / 1000f)
            else -> "%.1f s earlier".format(java.util.Locale.UK, -o / 1000f)
        }
        row(
            "Sync",
            // (A speed difference comes from Auto sync: the subtitles are stretched or tightened to the film.)
            if (speed == 1.0) timing else timing + ", speed %+.1f%%".format(java.util.Locale.UK, (speed - 1.0) * 100),
            first,
        ) { d -> playback.setSubtitleOffset(o + d * 100L) }
        row(
            "Auto sync",
            when {
                playback.syncBusy -> "Listening… OK stops"
                else -> "Match to the sound"
            },
        ) { d -> if (d > 0) playback.autoSync() }
        playback.syncStatus?.let { say ->
            Text(say, color = ZappColors.Dim, fontSize = TextSize.Small, lineHeight = 16.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
        }
        row("Font", SubtitleFontNames[settings.vodSubFont.coerceIn(0, 4)]) { d -> settings.vodSubFont = (settings.vodSubFont + d).mod(SubtitleFontNames.size) }
        row("Bold", if (settings.vodSubBold) "On" else "Off") { settings.vodSubBold = !settings.vodSubBold }
        row("Style", SubtitleStyleNames[settings.vodSubStyle.coerceIn(0, 4)]) { d -> settings.vodSubStyle = (settings.vodSubStyle + d).mod(SubtitleStyleNames.size) }
        row("Size", SubtitleSizeNames[settings.vodSubSize.coerceIn(0, 3)]) { d -> settings.vodSubSize = (settings.vodSubSize + d).mod(SubtitleSizeNames.size) }
        row("Position", if (settings.vodSubRaised) "Raised" else "Bottom") { settings.vodSubRaised = !settings.vodSubRaised }
        Spacer(Modifier.height(10.dp))
        Text(
            "Sync is kept for this title; the look is for all films and series (live TV keeps its own). " +
                "Subtitles inside the video can only move later; add-on subtitles can move either way. " +
                "Auto sync listens to the film for a few minutes and lines an add-on subtitle up with the voices.",
            color = ZappColors.Faint,
            fontSize = TextSize.Small,
            lineHeight = 16.sp,
        )
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            VodSubtitleText("This is how they look.", vodSubtitleSize(settings.vodSubSize) * 0.75f, settings.vodSubFont, settings.vodSubBold, settings.vodSubStyle)
        }
    }
}

/**
 * Live TV with rewind: the last five minutes as a bar, with where you are on it. Left and Right
 * move back and forward (hold for bigger steps); OK pauses. Like the film player's bar: how far back
 * it reaches on the left, "LIVE" (in the theme's colour) or how far behind on the right, level with it.
 */
@Composable
internal fun LiveTimeshiftBar(playback: Playback, active: Boolean, requester: FocusRequester? = null) {
    val state by produceState(Triple(0L, 0L, 0L), active) {
        while (true) {
            val now = System.currentTimeMillis()
            value = Triple(playback.liveOldest(), playback.liveWatching(), now)
            delay(500)
        }
    }
    val (oldest, watching, now) = state
    val span = (now - oldest).coerceAtLeast(1)
    val behind = playback.behindLive()
    val atLive = behind < 1_000
    // Live is the end of the bar, whatever the few seconds a channel always takes to arrive.
    val fraction = if (atLive) 1f else ((watching - oldest).toFloat() / span).coerceIn(0f, 1f)
    var barFocused by remember { mutableStateOf(false) }
    // The bar's weight follows the Look, like the film player's (it doubles when you're on it).
    val barBase = when (LookState.look) { Look.Cinema -> 2.dp; Look.Bold -> 5.dp; else -> 3.dp }
    val thick by androidx.compose.animation.core.animateDpAsState(if (barFocused) barBase * 2 else barBase, androidx.compose.animation.core.tween(160), label = "lbar")
    Row(verticalAlignment = Alignment.CenterVertically) {
        SeekTime("−" + formatClock(now - oldest), Color.White.copy(alpha = 0.6f), end = false)
        FocusSurface(
            onClick = { playback.togglePause() },
            focusRequester = requester,
            onFocusChange = { barFocused = it },
            modifier = Modifier
                .weight(1f)
                .height(20.dp)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val step = if (e.nativeKeyEvent.repeatCount > 4) 30_000L else 10_000L
                    when (e.key) {
                        Key.DirectionRight -> { playback.seekLive(step); true }
                        Key.DirectionLeft -> { playback.seekLive(-step); true }
                        else -> false
                    }
                },
            shape = RoundedCornerShape(50),
            focusScale = 1f,
            restColor = Color.Transparent,
            focusColor = Color.Transparent,
        ) { focused ->
            androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().movingHeight { thick + 10.dp }.align(Alignment.Center)) {
                val h = thick.toPx()
                val y = size.height / 2f
                // The track sits a halo's width in from each end, so the playhead is never cut off.
                val x0 = 10.dp.toPx()
                val w = size.width - 2f * x0
                val r = androidx.compose.ui.geometry.CornerRadius(h / 2f)
                drawRoundRect(Color.White.copy(alpha = 0.2f), androidx.compose.ui.geometry.Offset(x0, y - h / 2f), androidx.compose.ui.geometry.Size(w, h), r)
                drawRoundRect(Brush.horizontalGradient(barColors(), startX = x0, endX = x0 + w), androidx.compose.ui.geometry.Offset(x0, y - h / 2f), androidx.compose.ui.geometry.Size(w * fraction, h), r)
                // Always a playhead, with a soft halo in the theme's colour.
                val head = androidx.compose.ui.geometry.Offset(x0 + w * fraction, y)
                val dot = (if (focused) h * 1.25f else maxOf(h * 1.7f, 4.5.dp.toPx())).coerceAtMost(7.dp.toPx())
                drawCircle(barColors().last().copy(alpha = 0.3f), radius = (dot + 3.dp.toPx()).coerceAtMost(9.5.dp.toPx()), center = head)
                drawCircle(Color.White, radius = dot, center = head)
            }
        }
        SeekTime(
            if (atLive) "LIVE" else "−" + formatClock(behind),
            if (atLive) barColors().last() else Color.White.copy(alpha = 0.8f),
            end = true,
            weight = if (atLive) FontWeight.Bold else FontWeight.Medium,
        )
    }
}


/**
 * Now and next on the channels either side of this one, over the picture. Up and Down move,
 * OK switches, Back (or Left) closes. It tidies itself away after a while.
 */
@Composable
private fun MiniGuide(vm: AppViewModel, channel: Channel, now: Long, timeFormat: java.text.DateFormat, onPick: (Channel) -> Unit) {
    val rows by produceState<List<Pair<Channel, List<Programme>>>?>(null, channel.streamUrl) {
        val before = ArrayList<Channel>()
        var c: Channel? = channel
        repeat(3) { c = c?.let { vm.neighbor(it, false) }; c?.takeIf { x -> x.streamUrl != channel.streamUrl && before.none { it.streamUrl == x.streamUrl } }?.let { before.add(0, it) } }
        val after = ArrayList<Channel>()
        c = channel
        repeat(3) { c = c?.let { vm.neighbor(it, true) }; c?.takeIf { x -> x.streamUrl != channel.streamUrl && after.none { it.streamUrl == x.streamUrl } && before.none { it.streamUrl == x.streamUrl } }?.let { after.add(it) } }
        value = (before + channel + after).map { it to runCatching { vm.nowNext(it) }.getOrDefault(emptyList()) }
    }
    val currentFocus = remember { FocusRequester() }
    var poke by remember { mutableIntStateOf(0) }
    LaunchedEffect(rows) {
        if (rows != null) {
            delay(80)
            currentFocus.tryRequest()
        }
    }
    LaunchedEffect(poke) {
        delay(10_000)
        onPick(channel) // nothing chosen: close
    }
    Column(
        Modifier
            .padding(end = 40.dp)
            .width(460.dp)
            .clip(Shapes.Panel)
            .background(ZappColors.Panel.copy(alpha = 0.92f))
            .padding(10.dp)
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown) poke++
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionLeft) { onPick(channel); true } else false
            },
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("NOW AND NEXT", color = ZappColors.Accent, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp))
        val list = rows
        if (list == null) {
            ZappLoader(24.dp, Modifier.align(Alignment.CenterHorizontally).padding(20.dp))
            return@Column
        }
        list.forEach { (c, progs) ->
            val cur = progs.firstOrNull { it.start <= now && it.stop > now }
            val nxt = progs.firstOrNull { it.start > now }
            val here = c.streamUrl == channel.streamUrl
            FocusSurface(
                onClick = { onPick(c) },
                modifier = Modifier.fillMaxWidth(),
                focusRequester = if (here) currentFocus else null,
                shape = RoundedCornerShape(12.dp),
                focusScale = 1f,
                restColor = if (here) ZappColors.Glass else Color.Transparent,
            ) { focused ->
                Row(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LogoTile(c.logo, c.name, 40.dp, onLight = focused)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(cur?.title ?: c.name, color = if (focused) ZappColors.OnFocus else ZappColors.Text, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Text(
                            listOfNotNull(c.name.takeIf { cur != null }, nxt?.let { "Next " + timeFormat.format(it.start) + "  " + it.title }).joinToString("  ·  "),
                            color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim,
                            fontSize = TextSize.Small,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        if (cur != null) {
                            Spacer(Modifier.height(5.dp))
                            ProgressLine(((now - cur.start).toFloat() / (cur.stop - cur.start).coerceAtLeast(1)).coerceIn(0f, 1f), Modifier.fillMaxWidth(), track = if (focused) Color(0x33000000) else ZappColors.Line)
                        }
                    }
                }
            }
        }
    }
}

/** Back, pressed and let go in the same place: letting go of a press that began on the page before counts for nothing. */
internal class BackPress {
    private var began = false

    /** True as a press that began here is let go. */
    fun onKey(e: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (e.key != Key.Back) return false
        if (e.type == KeyEventType.KeyDown) {
            if (e.nativeKeyEvent.repeatCount == 0) began = true
            return false
        }
        return began.also { began = false }
    }
}
