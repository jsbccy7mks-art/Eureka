@file:OptIn(ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.zapp.tv.ui

import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.heightIn
import androidx.compose.animation.togetherWith
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/** Axon's code in the Downloader app: it always fetches the newest version. */
const val DOWNLOADER_CODE = "6896690"

private enum class SettingsSection(val label: String, val listed: Boolean = true) {
    Phone("Phone setup", listed = false),
    Addons("Add-ons"),
    Accounts("Accounts"),
    HomeLayout("Home"),
    Appearance("Appearance"),
    Trailers("Trailers and sound"),
    Playback("Playback"),
    Live("Live TV"),
    Music("Music"),
    Profiles("Profiles"),
    Backup("Backup"),
    About("System"),
}

@Composable
fun SettingsScreen(
    mvm: MediaViewModel,
    initialSection: String?,
    vm: AppViewModel,
    playback: Playback,
    focusTick: Int,
) {
    var section by rememberSaveable {
        mutableStateOf(SettingsSection.entries.firstOrNull { it.name == initialSection } ?: SettingsSection.Addons)
    }
    var focusedSection by remember { mutableStateOf<SettingsSection?>(null) }
    NewSettings.init(vm.settings)
    // The phone page is in one place only (Phone setup); other sections send you there, on the right tab.
    var phoneTab by remember { mutableStateOf<String?>(null) }
    fun openPhone(tab: String) {
        phoneTab = tab
        section = SettingsSection.Phone
    }
    val firstFocus = remember { FocusRequester() }
    val sectionMemory = rememberFocusMemory()
    var handledTick by remember { mutableIntStateOf(focusTick) }

    var hasFocusInside by remember { mutableStateOf(false) }
    var sectionsHaveFocus by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(enabled = hasFocusInside && !sectionsHaveFocus) { firstFocus.tryRequest() }
    val firstItem = remember { FocusRequester() }
    LaunchedEffect(focusTick) {
        if (focusTick == handledTick) return@LaunchedEffect
        handledTick = focusTick
        // The list may still be settling in; keep trying briefly so focus leaves the sidebar.
        repeat(8) {
            if (hasFocusInside) return@LaunchedEffect
            firstFocus.tryRequest()
            delay(60)
            if (!hasFocusInside) firstItem.tryRequest()
            delay(60)
        }
    }
    LaunchedEffect(focusedSection) {
        val s = focusedSection ?: return@LaunchedEffect
        delay(200)
        if (s != section) phoneTab = null
        section = s
    }

    val paneTop = remember { FocusRequester() }
    // The pane's landing spot only takes focus when sent there (Right or OK on a section), so Up
    // from the top of a list doesn't stop on it and can go round to the bottom.
    val paneArmed = remember { booleanArrayOf(false) }
    val paneFocus = androidx.compose.ui.platform.LocalFocusManager.current
    val paneScope = rememberCoroutineScope()
    Row(
        Modifier
            .fillMaxSize()
            .onFocusChanged { hasFocusInside = it.hasFocus }
            .padding(start = 28.dp, end = 36.dp, top = 28.dp, bottom = 20.dp),
    ) {
        Column(Modifier.width(220.dp)) {
            Text("Settings", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp, modifier = Modifier.padding(start = 14.dp))
            Spacer(Modifier.height(22.dp))
            TvColumn(
                modifier = Modifier
                    .onFocusChanged { sectionsHaveFocus = it.hasFocus }
                    .wrapFocus()
                    .restoreFocus(sectionMemory),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                items(SettingsSection.entries.filter { it.listed }, key = { it.name }) { s ->
                    FocusSurface(
                        // OK opens the section, like Right: straight onto the top of its list.
                        onClick = {
                            val changed = s != section
                            section = s
                            paneScope.launch {
                                if (changed) delay(250)
                                paneArmed[0] = true
                                paneTop.tryRequest()
                            }
                        },
                        modifier = Modifier
                            .rememberFocus(sectionMemory, s.name)
                            // Right always goes to the top of the section's list.
                            .onPreviewKeyEvent { e ->
                                if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && e.key == androidx.compose.ui.input.key.Key.DirectionRight) paneArmed[0] = true
                                false
                            }
                            .focusProperties { right = paneTop.orDefault() }
                            .fillMaxWidth(),
                        selected = s == section || (section == SettingsSection.Phone && s == SettingsSection.About),
                        focusRequester = if (s == section) firstFocus else if (s == SettingsSection.entries.first()) firstItem else null,
                        onFocusChange = { if (it) focusedSection = s },
                        shape = RoundedCornerShape(10.dp),
                        focusScale = 1f,
                    ) { focused ->
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            SectionIcon(
                                s,
                                when {
                                    focused -> ZappColors.OnFocus
                                    s == section -> ZappColors.Text
                                    else -> ZappColors.Faint
                                },
                            )
                            Spacer(Modifier.width(13.dp))
                            Text(
                                s.label,
                                color = when {
                                    focused -> ZappColors.OnFocus
                                    s == section -> ZappColors.Text
                                    else -> ZappColors.Dim
                                },
                                fontSize = TextSize.Body,
                                fontWeight = FontWeight.Medium,
                            )
                            if (NewSettings.sectionHasNew(s.name)) {
                                Spacer(Modifier.width(8.dp))
                                NewDot()
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.width(32.dp))

        LaunchedEffect(section) { SettingsHelp.clear() }
        LaunchedEffect(sectionsHaveFocus) { if (sectionsHaveFocus) SettingsHelp.clear() }
        androidx.compose.runtime.CompositionLocalProvider(LocalHelpAtFoot provides true) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                // Left off the edge of a section's list goes back to that section, never past the
                // section list to the sidebar (which happened on rows lower than the list's end).
                .focusProperties {
                    exit = { d ->
                        when {
                            d == androidx.compose.ui.focus.FocusDirection.Left && section.listed -> firstFocus.orDefault()
                            // Up and Down stay in the pane (and go round at the ends, see wrapFocus).
                            d == androidx.compose.ui.focus.FocusDirection.Up || d == androidx.compose.ui.focus.FocusDirection.Down -> FocusRequester.Cancel
                            else -> FocusRequester.Default
                        }
                    }
                }
                .focusGroup()
                .wrapFocus(),
        ) {
            // Right from the sections lands here (top left of the list) and moves straight down onto
            // its first item, so it's always the top of the list rather than whatever is level with
            // the section you were on.
            Box(
                Modifier
                    .size(1.dp)
                    .trackedFocusRequester(paneTop)
                    .focusProperties { canFocus = paneArmed[0] }
                    .onFocusChanged {
                        if (it.isFocused) {
                            paneArmed[0] = false
                            paneScope.launch {
                                // On to the list's first item, in order (looking "down" from here could
                                // miss it and bounce back to the sections, so Right seemed to do nothing).
                                if (!paneFocus.moveFocus(androidx.compose.ui.focus.FocusDirection.Next) &&
                                    !paneFocus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)
                                ) {
                                    paneFocus.moveFocus(androidx.compose.ui.focus.FocusDirection.Left)
                                }
                            }
                        }
                    }
                    .focusable(),
            )
            // Changing section: the new page eases in from a little below as the old one fades.
            androidx.compose.animation.AnimatedContent(
                targetState = section,
                transitionSpec = {
                    (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(130)) +
                        androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(130, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { 24 }) togetherWith
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120))
                },
                label = "section",
            ) { shown ->
                when (shown) {
                    SettingsSection.Phone -> PhoneSetupPane(vm, phoneTab)
                    SettingsSection.Addons -> AddonsPane(vm, mvm) { openPhone("addon") }
                    SettingsSection.Appearance -> AppearancePane(vm) { openPhone(it) }
                    SettingsSection.Trailers -> TrailersPane(vm)
                    SettingsSection.Music -> MusicPane(vm) { openPhone("addon") }
                    SettingsSection.Profiles -> ProfilesPane(mvm)
                    SettingsSection.Backup -> BackupPane(vm) { openPhone("backup") }
                    SettingsSection.HomeLayout -> HomeLayoutPane(mvm)
                    SettingsSection.Live -> LiveSettingsPane(vm, playback)
                    SettingsSection.Playback -> PlaybackSettingsPane(vm)
                    SettingsSection.Accounts -> AccountsPane(vm, mvm) { openPhone(it) }
                    SettingsSection.About -> AboutPane(vm, onPhoneSetup = { openPhone("xtream") }) { openPhone("help") }
                }
            }
        }
        HelpFoot()
        }
        }
    }
}

@Composable
private fun LiveSettingsPane(vm: AppViewModel, playback: Playback) {
    val intervals = listOf(0, 6, 12, 24)
    val sort by vm.channelSort.collectAsState()
    val playlists by vm.playlists.collectAsState()
    // (Every playlist at once isn't one of them: these settings are for one playlist.)
    val current = vm.scope.collectAsState().value?.playlistId?.takeIf { it != com.zapp.tv.data.ALL_PLAYLISTS }
    // Categories and hidden channels are kept per playlist: the one you're watching, unless you pick another.
    var pid by remember { mutableStateOf(current ?: playlists.firstOrNull()?.playlist?.id) }
    LaunchedEffect(playlists) {
        if (pid == null || playlists.none { it.playlist.id == pid }) pid = current ?: playlists.firstOrNull()?.playlist?.id
    }
    val cats by remember(pid) { pid?.let { vm.categoryViews(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList<com.zapp.tv.data.CategoryView>()) }.collectAsState(emptyList())
    val hiddenChannels by remember(pid) { pid?.let { vm.hiddenChannels(it) } ?: kotlinx.coroutines.flow.flowOf(emptyList<com.zapp.tv.data.Channel>()) }.collectAsState(emptyList())
    Column(
        Modifier
            .fillMaxSize()
            .tvScroll(),
    ) {
        SettingsGroup("Watching", listOfNotNull(if (vm.settings.liveRewind) "Pause live TV on" else "Pause live TV off", if (vm.settings.preview) "previews on" else null, if (vm.settings.startLastChannel) "starts on last channel" else null).joinToString(", ")) {
            SettingRow(
                title = "Pause live TV",
                body = "Keeps the last 5 minutes of the channel you're watching full screen, so you can pause, rewind and catch up. Cleared when you change channel. Uses about 100–400 MB while watching, more on 4K channels.",
                value = SettingValue.Toggle(vm.settings.liveRewind),
                onClick = { vm.settings.liveRewind = !vm.settings.liveRewind },
            )
            val system = (androidx.compose.ui.platform.LocalContext.current as? android.app.Activity)?.let { DisplayMatch.systemPreference(it) }
            SettingRow(
                title = "Match frame rate",
                body = "Puts your TV on 50 Hz for channels that need it (most UK ones), so football and slow pans move evenly, and back when you leave Live TV." +
                    when (system) {
                        0 -> " Your box blocks this: set Display & Sound, Advanced display settings, Match content frame rate to Always."
                        1 -> " Your box only allows seamless switches: set Match content frame rate to Always in its settings."
                        else -> " The screen may go black for a moment when it changes."
                    },
                value = SettingValue.Toggle(vm.settings.liveMatchRate),
                onClick = { vm.settings.liveMatchRate = !vm.settings.liveMatchRate },
            )
            SettingRow(
                title = "Channel previews",
                body = "Plays a channel in the corner of Live TV (OK to preview it, OK again for full screen; it keeps playing while you look through the list) and the channel you rest on in the Home header.",
                value = SettingValue.Toggle(vm.settings.preview),
                onClick = {
                    vm.settings.preview = !vm.settings.preview
                    if (!vm.settings.preview) playback.stop()
                },
            )
            SettingRow(
                title = "Start on the last channel",
                body = "Opening Axon plays the channel you watched last, full screen.",
                value = SettingValue.Toggle(vm.settings.startLastChannel),
                onClick = { vm.settings.startLastChannel = !vm.settings.startLastChannel },
            )
        }
        SettingsGroup("Channel lists", if (vm.settings.liveTidy) "Tidy, ${vm.settings.liveRegion}" else "Provider's list") {
            SettingRow(
                title = "Channel list",
                body = "Tidy shows each channel once, by country and then subject, and plays the best version of it (trying the next if one won't play). The provider's list is everything, as it comes.",
                value = SettingValue.Choice(if (vm.settings.liveTidy) "Tidy" else "Provider's list"),
                options = listOf("Tidy", "Provider's list"),
                onSelect = { vm.setTidy(it == 0) },
            )
            if (vm.settings.liveTidy) {
                SettingRow(
                    title = "Your region",
                    body = "Which BBC One, ITV1 and so on the Tidy list shows. The others are under Versions in the player.",
                    value = SettingValue.Choice(vm.settings.liveRegion),
                    options = com.zapp.tv.data.Tidy.regions,
                    onSelect = { vm.setRegion(com.zapp.tv.data.Tidy.regions[it]) },
                )
            }
            SettingRow(
                title = "Recently watched",
                body = "The channels you watched lately, above your categories in Live TV and the guide.",
                value = SettingValue.Toggle(vm.settings.recentList),
                onClick = { vm.setRecentList(!vm.settings.recentList) },
            )
            SettingRow(
                title = "Sort channels",
                body = "How channels are listed in Live TV and the guide, and the order you zap through. For your own order, hold OK on a channel and choose Move up or down (or Move to top or bottom).",
                value = SettingValue.Choice(
                    when (sort) {
                        com.zapp.tv.data.ChannelSort.NAME -> "By name"
                        com.zapp.tv.data.ChannelSort.OWN -> "Your own order"
                        else -> "By number"
                    },
                ),
                options = listOf("By number", "By name", "Your own order"),
                onSelect = { vm.setChannelSort(it) },
            )
        }
        val playlistId = pid
        if (playlistId != null) {
            val shown = cats.filter { !it.hidden }
            SettingsGroup(
                "Categories",
                "${shown.size} of ${cats.size} shown",
                collapsible = true,
                help = "Show or hide categories, and put them in your own order. Hidden ones are left out of All channels, the guide, search and zapping.",
            ) {
                if (playlists.size > 1) {
                    SettingRow(
                        title = "Playlist",
                        body = "Categories and hidden channels are kept for each playlist.",
                        value = SettingValue.Choice(playlists.firstOrNull { it.playlist.id == playlistId }?.playlist?.name ?: ""),
                        options = playlists.map { it.playlist.name },
                        onSelect = { pid = playlists[it].playlist.id },
                    )
                }
                if (cats.isEmpty()) {
                    Text("This playlist has no categories.", color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(start = 16.dp, top = 6.dp))
                } else {
                    // Long lists are common (some providers have hundreds), so only what's on screen is built.
                    TvColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 400.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(cats, key = { it.category.id }) { v ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.weight(1f)) {
                                    SettingRow(
                                        title = v.category.name,
                                        body = if (v.hidden) "Hidden" else "Shown",
                                        value = SettingValue.Toggle(!v.hidden),
                                        onClick = { vm.setCategoryHidden(playlistId, v.category.remoteId, v.category.name, !v.hidden, quiet = true) },
                                    )
                                }
                                // Always there (doing nothing at the ends), so focus never drops off a vanished button.
                                if (!v.hidden) {
                                    var ends by remember { mutableStateOf(false) }
                                    ZButton("Up", { vm.moveCategory(playlistId, v.category.remoteId, -1) }, onLongClick = { ends = true })
                                    ZButton("Down", { vm.moveCategory(playlistId, v.category.remoteId, 1) }, onLongClick = { ends = true })
                                    if (ends) MoveEndsDialog(v.category.name, { vm.moveCategoryToEnd(playlistId, v.category.remoteId, true) }, { vm.moveCategoryToEnd(playlistId, v.category.remoteId, false) }) { ends = false }
                                }
                            }
                        }
                    }
                    Box(Modifier.padding(top = 8.dp, start = 4.dp)) {
                        ZButton("Back to the playlist's order", { vm.resetCategoryOrder(playlistId) }, style = ButtonStyle.Quiet)
                    }
                }
            }
            SettingsGroup(
                "Hidden channels",
                if (hiddenChannels.isEmpty()) "None" else formatCount(hiddenChannels.size),
                collapsible = true,
                help = "Channels you've hidden (hold OK on a channel in Live TV). OK on one shows it again.",
            ) {
                // Showing one again takes it off this list, so focus moves to its neighbour.
                var refocus by remember { mutableStateOf<Long?>(null) }
                val none = remember { FocusRequester() }
                if (hiddenChannels.isEmpty()) {
                    SettingRow(
                        title = "No hidden channels",
                        body = "Hold OK on a channel in Live TV and choose Hide channel.",
                        value = SettingValue.Action,
                        onClick = {},
                        focusRequester = none,
                    )
                    if (refocus == -1L) {
                        LaunchedEffect(Unit) {
                            delay(150)
                            none.tryRequest()
                            refocus = null
                        }
                    }
                }
                hiddenChannels.forEachIndexed { i, ch ->
                    androidx.compose.runtime.key(ch.id) {
                        val requester = remember { FocusRequester() }
                        if (refocus == ch.id) {
                            LaunchedEffect(Unit) {
                                delay(150)
                                requester.tryRequest()
                                refocus = null
                            }
                        }
                        SettingRow(
                            title = ch.name,
                            body = "Hidden. OK to show it again.",
                            value = SettingValue.Choice("Show"),
                            onClick = {
                                refocus = (hiddenChannels.getOrNull(i + 1) ?: hiddenChannels.getOrNull(i - 1))?.id ?: -1L
                                vm.setChannelHidden(ch, false)
                            },
                            focusRequester = requester,
                        )
                    }
                }
            }
        }
        SettingsGroup("Guide and playlists", if (vm.settings.guideHours == 0) "Guide updates off" else "Guide updates every ${vm.settings.guideHours} hours") {
            SettingRow(
                title = "Guide updates",
                body = "How old the TV guide can get before it's downloaded again. Checked when you open Axon and while it's open; it loads in the background.",
                value = SettingValue.Choice(if (vm.settings.guideHours == 0) "Off" else "Every ${vm.settings.guideHours} hours"),
                options = intervals.map { if (it == 0) "Off" else "Every $it hours" },
                onSelect = { vm.settings.guideHours = intervals[it] },
            )
            SettingRow(
                title = "Update guide now",
                body = "Downloads the latest guide for every playlist, then fills the gaps in each from the others and the backup guides.",
                value = SettingValue.Action,
                onClick = { vm.refreshGuideAll() },
            )
            SettingRow(
                title = "Refresh playlists every day",
                body = "Loads your channel lists again once a day while Axon is open and nothing is playing, so PPV and event channels have the latest names.",
                value = SettingValue.Toggle(vm.settings.dailyPlaylists),
                onClick = { vm.settings.dailyPlaylists = !vm.settings.dailyPlaylists },
            )
            SettingRow(
                title = "Refresh playlists",
                body = "Reloads channel lists from your providers. Favourites, history, hidden channels and your order are kept.",
                value = SettingValue.Action,
                onClick = { vm.refreshAll() },
            )
        }
        SettingsGroup("Advanced", "When replays start and end", id = "Live advanced") {
            SettingRow(
                title = "Catch-up: start early",
                body = "Replays of past programmes (on channels with catch-up) start this much before the guide's time, as guides are often a little out.",
                value = SettingValue.Choice(if (vm.settings.catchupEarly == 0) "On time" else "${vm.settings.catchupEarly} min early"),
                options = listOf(0, 1, 2, 5, 10).map { if (it == 0) "On time" else "$it min early" },
                onSelect = { vm.settings.catchupEarly = listOf(0, 1, 2, 5, 10)[it] },
            )
            SettingRow(
                title = "Catch-up: run late",
                body = "Replays carry on this long after the guide says the programme ends, in case it overran.",
                value = SettingValue.Choice(if (vm.settings.catchupLate == 0) "No" else "${vm.settings.catchupLate} min"),
                options = listOf(0, 2, 5, 10, 15).map { if (it == 0) "No" else "$it min" },
                onSelect = { vm.settings.catchupLate = listOf(0, 2, 5, 10, 15)[it] },
            )
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** Languages offered for audio and subtitles; "" follows the TV's own language. */
private val Languages = listOf("", "en", "fr", "de", "es", "it", "pt", "nl", "pl", "tr", "ar", "sv", "da", "no", "el", "ro", "hi")

private fun languageLabel(code: String): String =
    if (code.isEmpty()) "Same as the TV" else Playback.languageName(code) ?: code


@Composable
private fun PlaybackSettingsPane(vm: AppViewModel) {
    val s = vm.settings
    Column(
        Modifier
            .fillMaxSize()
            .tvScroll(),
    ) {
        SettingsGroup("Starting", listOf(if (s.autoPlayFirst) "Plays automatically" else "Shows sources first", if (s.autoRetry) "retries on" else "retries off", if (s.prepareLinks) "prepares in the background" else "").filter { it.isNotEmpty() }.joinToString(", ")) {
            SettingRow(
                title = "Play automatically",
                body = "Starts the best source straight away instead of showing the list. You can still pick one with \"Let me choose\".",
                value = SettingValue.Toggle(s.autoPlayFirst),
                onClick = { s.autoPlayFirst = !s.autoPlayFirst },
            )
            SettingRow(
                title = "Try another version if one fails",
                body = "When a version won't start, gets stuck loading or stops working, Axon moves on to the next best one by itself (up to ${MAX_TRIES} tries), carrying on from the same place.",
                value = SettingValue.Toggle(s.autoRetry),
                onClick = { s.autoRetry = !s.autoRetry },
            )
            SettingRow(
                title = "Prepare in the background",
                body = "While you're on a details page, fetches sources and gets a cached debrid link ready, so Play starts almost at once.",
                value = SettingValue.Toggle(s.prepareLinks),
                onClick = { s.prepareLinks = !s.prepareLinks },
            )
        }
        SettingsGroup("Choosing sources", listOfNotNull(when (s.maxQuality) { 1 -> "Up to 1080p"; 2 -> "Up to 720p"; else -> "Any quality" }, if (s.cachedOnly) "instant only" else null, if (s.bestFirst) "best first" else null, if (s.trustedGroups) "trusted groups first" else null).joinToString(", ")) {
            SettingRow(
                title = "Instant sources only",
                body = "Only lists sources that play straight away: direct links and torrents your debrid service already has.",
                value = SettingValue.Toggle(s.cachedOnly),
                onClick = { s.cachedOnly = !s.cachedOnly },
            )
            SettingRow(
                title = "Best quality first",
                body = "Within each add-on, ready sources first, then by quality. Off keeps the add-on's own order.",
                value = SettingValue.Toggle(s.bestFirst),
                onClick = { s.bestFirst = !s.bestFirst },
            )
            SettingRow(
                title = "Prefer trusted release groups",
                body = "Within the same quality, releases from groups known for good encodes come first, and known low-quality groups go last. Group lists from TRaSH Guides.",
                value = SettingValue.Toggle(s.trustedGroups),
                onClick = { s.trustedGroups = !s.trustedGroups },
            )
            SettingRow(
                title = "Put formats this box can't play last",
                body = "Uses the format check below: sources this box has no decoder for go to the bottom, so auto-play never starts with them.",
                value = SettingValue.Toggle(s.formatAware),
                onClick = { s.formatAware = !s.formatAware },
            )
            SettingRow(
                title = "Quality limit",
                body = "Skips sources above this quality, for slower connections or TVs that struggle with 4K.",
                value = SettingValue.Choice(listOf("None", "1080p", "720p")[s.maxQuality.coerceIn(0, 2)]),
                options = listOf("None", "1080p", "720p"),
                onSelect = { s.maxQuality = it },
            )
            SettingRow(
                title = "HDR",
                body = "Auto hides Dolby Vision your TV can't show and puts HDR last if your TV has none. Prefer Dolby Vision or Prefer HDR puts those versions above normal ones of the same quality. Prefer SDR lists normal versions first. SDR only hides HDR and Dolby Vision. No Dolby Vision hides those versions, and any file that turns out to be Dolby Vision plays as ordinary HDR10.",
                value = SettingValue.Choice(com.zapp.tv.data.PictureFilter.label(s.hdrMode)),
                options = com.zapp.tv.data.PictureFilter.choices.map { com.zapp.tv.data.PictureFilter.label(it) },
                onSelect = { s.hdrMode = com.zapp.tv.data.PictureFilter.choices[it] },
            )
            SettingRow(
                title = "Remember source",
                body = "Tries the source you used last time first; for series, the same release for the next episode.",
                value = SettingValue.Toggle(s.sameSource),
                onClick = { s.sameSource = !s.sameSource },
            )
            var learnReset by remember { mutableStateOf(false) }
            SettingRow(
                title = "Smart source order",
                body = (if (learnReset) "Cleared. " else "") + "Learns how each add-on and release plays on this TV and lists reliable ones higher. OK starts over.",
                value = SettingValue.Choice(if (learnReset) "Cleared" else "Learning"),
                onClick = {
                    (vm.getApplication<com.zapp.tv.ZappApp>()).sourceStats.reset()
                    learnReset = true
                },
            )
        }
        SettingsGroup("Episodes and endings", listOf("Intros: " + listOf("off", "button", "skipped")[s.skipIntro.coerceIn(0, 2)], if (s.autoNextEpisode) "next episode plays" else "next episode waits").joinToString(", ")) {
            SettingRow(
                title = "Skip intros",
                body = "Uses IntroDB's community timings, where an episode has them.",
                value = SettingValue.Choice(listOf("Off", "Show button", "Automatically")[s.skipIntro.coerceIn(0, 2)]),
                options = listOf("Off", "Show button", "Automatically"),
                onSelect = { s.skipIntro = it },
            )
            SettingRow(
                title = "Skip recaps",
                body = "\"Previously on…\" at the start of episodes.",
                value = SettingValue.Choice(listOf("Off", "Show button", "Automatically")[s.skipRecap.coerceIn(0, 2)]),
                options = listOf("Off", "Show button", "Automatically"),
                onSelect = { s.skipRecap = it },
            )
            SettingRow(
                title = "Spoiler shield",
                body = "Blurs the pictures of episodes you haven't watched yet and hides their stories until you press OK on them.",
                value = SettingValue.Toggle(s.spoilerShield),
                onClick = { s.spoilerShield = !s.spoilerShield },
            )
            SettingRow(
                title = "Autoplay next episode",
                body = "Up next appears at the credits. On: it counts down from 10 (pausing holds it), then plays. Off: it waits for you.",
                value = SettingValue.Toggle(s.autoNextEpisode),
                onClick = { s.autoNextEpisode = !s.autoNextEpisode },
            )
            SettingRow(
                title = "Next episode without known credits",
                body = "Most episodes have their credits marked, and Next episode appears when they start. For ones that don't, this is when it appears.",
                value = SettingValue.Choice(NEXT_AT_LABELS[s.nextAt.coerceIn(0, NEXT_AT_LABELS.size - 1)]),
                options = NEXT_AT_LABELS,
                onSelect = { s.nextAt = it },
            )
            SettingRow(
                title = "Suggestions at the end",
                body = "At a film's credits it shrinks to a corner and something to watch next fills the screen. Needs your TMDB key.",
                value = SettingValue.Toggle(s.postPlaySuggest),
                onClick = { s.postPlaySuggest = !s.postPlaySuggest },
            )
        }
        SettingsGroup("Picture", "Frame rate: " + listOf("off", "on", "on, switches back")[s.frameRateMode.coerceIn(0, 2)] + ", HDR: " + com.zapp.tv.data.PictureFilter.label(s.hdrMode)) {
            val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
            val system = activity?.let { DisplayMatch.systemPreference(it) }
            SettingRow(
                title = "Match frame rate",
                body = "Switches your TV to the film's frame rate before it starts, so motion is smooth." +
                    when (system) {
                        0 -> " Your box blocks this: set Display & Sound, Advanced display settings, Match content frame rate to Always."
                        1 -> " Your box only allows seamless switches: set Match content frame rate to Always in its settings."
                        else -> " The screen may go black for a moment."
                    },
                value = SettingValue.Choice(listOf("Off", "On", "On, switch back after")[s.frameRateMode.coerceIn(0, 2)]),
                options = listOf("Off", "On", "On, switch back after"),
                onSelect = { s.frameRateMode = it },
            )
        }
        FormatCheckSettings(vm)
        SettingsGroup("Sound", languageLabel(s.audioLanguage)) {
            SettingRow(
                title = "Audio language",
                body = "Used when there's more than one language. You can still switch in the player.",
                value = SettingValue.Choice(languageLabel(s.audioLanguage)),
                options = Languages.map(::languageLabel),
                onSelect = { s.audioLanguage = Languages[it] },
            )
        }
        SubtitleSettings(vm)
        AdvancedPlaybackSettings(vm)
        Text(
            "In the player: OK for controls, Left for channels, Right for what's on, Up and Down to change channel.",
            color = ZappColors.Faint,
            fontSize = TextSize.Small,
            modifier = Modifier.padding(start = 16.dp, top = 18.dp, bottom = 20.dp),
        )
    }
}

/**
 * Experimental options for tracking down a film that stutters. All off, each on its own; the numbers
 * they affect are in the player's Stream info. Most apply from the next film.
 */
@Composable
private fun AdvancedPlaybackSettings(vm: AppViewModel) {
    val s = vm.settings
    val on = listOf(s.frameRateHint, s.syncCodec, s.tunneledPlayback, s.handsOffRefresh, s.dvAsHdr10, s.dvKeepRefresh).count { it }
    SettingsGroup("Advanced", "Buffering, resolution and Dolby Vision" + if (on == 0) "" else ", $on experimental on", id = "Playback advanced") {
        if (s.prepareLinks) {
            SettingRow(
                title = "Warm up the video",
                body = "With a link ready, also loads the first few seconds of the video (about 24 MB), so Play shows the picture straight away. Uses that bit of data even if you don't play.",
                value = SettingValue.Toggle(s.warmStream),
                onClick = { s.warmStream = !s.warmStream },
            )
        }
        SettingRow(
            title = "Bigger buffer",
            body = "Holds more video in reserve for unsteady connections; channels change a little slower. Applies next time Axon starts.",
            value = SettingValue.Toggle(s.largeBuffer),
            onClick = { s.largeBuffer = !s.largeBuffer },
        )
        if (s.frameRateMode != 0) {
            SettingRow(
                title = "Double rates",
                body = "Films at 25 or 30 frames a second go on 50 or 60 Hz, showing each frame twice: just as smooth, and many TVs handle it better. Films at 24 use 48 Hz if your TV has it. Turn off for the exact rate.",
                value = SettingValue.Toggle(s.doubleRates),
                onClick = { s.doubleRates = !s.doubleRates },
            )
        }
        SettingRow(
            title = "Match resolution",
            body = "Also switches to the video's resolution. Off lets your TV upscale, which is often better and quicker.",
            value = SettingValue.Toggle(s.matchResolution),
            onClick = { s.matchResolution = !s.matchResolution },
        )
        SettingRow(
            title = "Convert Dolby Vision profile 7",
            body = "Blu-ray remuxes with Dolby Vision profile 7 are turned into profile 8.1 as they play, so this box can show them in Dolby Vision. Turn off to play them as they are. Applies to the next film.",
            value = SettingValue.Toggle(s.convertProfile7),
            onClick = { s.convertProfile7 = !s.convertProfile7 },
        )
        SettingRow(
            title = "True black bars",
            body = "Films and episodes: the bars around the picture are left unpainted, so Dolby Vision and HDR keep them truly black. Turn off if a thin bright line shows at the picture's edge.",
            value = SettingValue.Toggle(s.trueBlackBars),
            onClick = { s.trueBlackBars = !s.trueBlackBars },
        )
        SettingsCaption("Experimental")
        SettingRow(
            title = "Tell the decoder the frame rate",
            body = "Many MKV files don't state their frame rate, so the video decoder guesses it. This finds it before the film starts and tells the decoder. On unless you switch it off, as long as Match frame rate is on. Applies to the next film.",
            value = SettingValue.Toggle(s.frameRateHint),
            onClick = { s.frameRateHint = !s.frameRateHint },
        )
        SettingRow(
            title = "Decoder fed one frame at a time",
            body = "Feeds the video decoder in step with playback instead of in the background. Some boxes keep time better this way; others get slower. Applies to the next film started from the menus.",
            value = SettingValue.Toggle(s.syncCodec),
            onClick = { s.syncCodec = !s.syncCodec },
        )
        SettingRow(
            title = "Tunneled playback",
            body = "Films only: the box times the picture and sound together itself. Smoother on some boxes; on others it freezes the picture when you change the audio track, or darkens the first Dolby Vision start. Stream info shows whether it's in use. Applies to the next film.",
            value = SettingValue.Toggle(s.tunneledPlayback),
            onClick = { s.tunneledPlayback = !s.tunneledPlayback },
        )
        SettingRow(
            title = "Only Axon sets the refresh rate",
            body = "Films only: Android stops asking your TV for a refresh rate of its own while a film plays, so Match frame rate is the only one deciding. Applies to the next film.",
            value = SettingValue.Toggle(s.handsOffRefresh),
            onClick = { s.handsOffRefresh = !s.handsOffRefresh },
        )
        SettingRow(
            title = "Dolby Vision 8.1 as HDR10",
            body = "Plays Dolby Vision profile 8 films as the HDR10 picture underneath, with the box's ordinary HEVC decoder instead of its Dolby Vision one. You lose the Dolby Vision extras, nothing else. Applies to the next film.",
            value = SettingValue.Toggle(s.dvAsHdr10),
            onClick = { s.dvAsHdr10 = !s.dvAsHdr10 },
        )
        SettingRow(
            title = "Dolby Vision keeps the TV's refresh rate",
            body = "Dolby Vision films play at the rate your TV is on (59.94 Hz, say) instead of switching to 23.976. Other films still switch. Needs Match frame rate on. Applies to the next film.",
            value = SettingValue.Toggle(s.dvKeepRefresh),
            onClick = { s.dvKeepRefresh = !s.dvKeepRefresh },
        )
    }
}

@Composable
private fun SubtitleSettings(vm: AppViewModel) {
    val s = vm.settings
    val sizes = listOf("Small", "Medium", "Large", "Extra large")
    val styles = listOf("Shadow", "Dark box", "Yellow")
    SettingsGroup("Subtitles", listOf(if (s.vodSubtitlesOn) "On for films" else "Off for films", languageLabel(s.subtitleLanguage), sizes[s.subtitleSize.coerceIn(0, 3)], styles[s.subtitleStyle.coerceIn(0, 2)]).joinToString(", ")) {
        // How they'll look.
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp)
                .height(84.dp)
                .clip(Shapes.Row)
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        listOf(Color(0xFF2E3B55), Color(0xFF55482E), Color(0xFF223030)),
                    ),
                ),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Box(Modifier.padding(bottom = 10.dp)) {
                SubtitleText(
                    "This is how subtitles will look.",
                    when (s.subtitleSize) {
                        0 -> 14.sp
                        2 -> 21.sp
                        3 -> 25.sp
                        else -> 17.sp
                    },
                    s.subtitleStyle,
                )
            }
        }
        SettingRow(
            title = "Films and series",
            body = "Turns subtitles on by themselves for films and series. Font, size and timing are also in the player's Subtitles menu.",
            value = SettingValue.Choice(if (s.vodSubtitlesOn) "On" else "Off"),
            options = listOf("On", "Off"),
            onSelect = { s.vodSubtitlesOn = it == 0 },
        )
        SettingRow(
            title = "Live TV",
            body = "Turns subtitles on by themselves when a channel has them.",
            value = SettingValue.Choice(if (s.subtitlesOn) "On" else "Off"),
            options = listOf("On", "Off"),
            onSelect = { s.subtitlesOn = it == 0 },
        )
        SettingRow(
            title = "Language",
            body = "Preferred language when subtitles turn on by themselves.",
            value = SettingValue.Choice(languageLabel(s.subtitleLanguage)),
            options = Languages.map(::languageLabel),
            onSelect = { s.subtitleLanguage = Languages[it] },
        )
        SettingRow(
            title = "Size",
            body = "For text subtitles and captions. Picture-based (DVB) subtitles keep the broadcaster's look.",
            value = SettingValue.Choice(sizes[s.subtitleSize.coerceIn(0, 3)]),
            options = sizes,
            onSelect = { s.subtitleSize = it },
        )
        SettingRow(
            title = "Style",
            body = "How the text stands out from the picture.",
            value = SettingValue.Choice(styles[s.subtitleStyle.coerceIn(0, 2)]),
            options = styles,
            onSelect = { s.subtitleStyle = it },
        )
        SettingRow(
            title = "Position",
            body = "Raise subtitles if the edge of your TV hides them.",
            value = SettingValue.Choice(if (s.subtitleRaised) "Raised" else "Bottom"),
            options = listOf("Bottom", "Raised"),
            onSelect = { s.subtitleRaised = it == 1 },
        )
    }
}

@Composable
private fun AboutPane(vm: AppViewModel, onPhoneSetup: () -> Unit, onPhone: () -> Unit) {
    val context = LocalContext.current
    val version = remember {
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        } catch (e: Exception) {
            null
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .tvScroll(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            LogoMark(40.dp)
            Spacer(Modifier.width(14.dp))
            Column {
                Text("Axon", fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold)
                Text("Version ${version ?: "unknown"} · build ${vm.currentBuild}", color = ZappColors.Dim, fontSize = TextSize.Small)
            }
        }
        val u = vm.update
        SettingsGroup("Updates", "Build ${vm.currentBuild}" + if (u is UpdateState.Available) ", a new version is ready" else "") {
            SettingRow(
                title = "Check for updates",
                body = when (u) {
                    UpdateState.Idle -> "Looks for a newer version of Axon."
                    UpdateState.Checking -> "Checking…"
                    UpdateState.UpToDate -> "You have the latest version."
                    is UpdateState.Available -> "Build ${u.release.build} is ready to install."
                    is UpdateState.Downloading -> "Downloading build ${u.release.build}…"
                    is UpdateState.Installing -> "Installing build ${u.release.build}…"
                    is UpdateState.Failed -> u.message
                },
                value = when (u) {
                    UpdateState.Checking -> SettingValue.Choice("Checking…")
                    UpdateState.UpToDate -> SettingValue.Choice("Up to date")
                    is UpdateState.Available -> SettingValue.Choice("Build ${u.release.build} ready")
                    is UpdateState.Failed -> SettingValue.Choice("Didn't work")
                    else -> SettingValue.Action
                },
                onClick = { vm.checkForUpdates(manual = true) },
            )
            val release = when (u) {
                is UpdateState.Available -> u.release
                is UpdateState.Downloading -> u.release
                is UpdateState.Installing -> u.release
                is UpdateState.Failed -> u.release
                else -> null
            }
            if (release != null) {
                SettingRow(
                    title = when (u) {
                        is UpdateState.Downloading -> "Downloading ${(u.progress * 100).toInt()}%"
                        is UpdateState.Installing -> "Installing…"
                        else -> "Install build ${release.build}"
                    },
                    body = "Downloads and installs the update. Axon closes when it's done, so open it again afterwards. Your playlists and settings are kept.",
                    value = SettingValue.Action,
                    onClick = { vm.installUpdate() },
                )
                if (u is UpdateState.Downloading) {
                    ProgressLine(u.progress, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp))
                }
            }
            SettingRow(
                title = "What's new",
                body = "What changed in this version and the few before it.",
                value = SettingValue.Action,
                onClick = { WhatsNewState.notes = Changelog.read(context).take(3).ifEmpty { null } },
            )
        }
        SettingRow(
            title = "Phone setup",
            body = "Add playlists, add-ons, keys and accounts by typing on your phone instead of the remote.",
            value = SettingValue.Action,
            onClick = onPhoneSetup,
        )
        SettingsGroup("Diagnostics", "Speed meter, frame rate and tests") {
            val s = vm.settings
            val ready by androidx.compose.runtime.produceState<com.zapp.tv.data.SpeedReady?>(null) { value = com.zapp.tv.data.SpeedReady.check() }
            SettingRow(
                title = "Prepared for full speed",
                body = when (ready) {
                    null -> "Asking Android…"
                    com.zapp.tv.data.SpeedReady.Yes -> "Android has prepared this version of Axon, so it runs at full speed."
                    com.zapp.tv.data.SpeedReady.NotYet -> "Android hasn't prepared this version yet, so it can be less smooth. It does it by itself once the box has been left idle for a while."
                    com.zapp.tv.data.SpeedReady.Unknown -> "This version of Android doesn't say."
                } + ((context.applicationContext as com.zapp.tv.ZappApp).updater.fault?.let { " The last update used the usual installer instead ($it)." } ?: ""),
                value = SettingValue.Choice(
                    when (ready) {
                        null -> "…"
                        com.zapp.tv.data.SpeedReady.Yes -> "Yes"
                        com.zapp.tv.data.SpeedReady.NotYet -> "Not yet"
                        com.zapp.tv.data.SpeedReady.Unknown -> "Unknown"
                    },
                ),
                onClick = {},
            )
            SettingRow(
                title = "Speed meter",
                body = "A small readout in the corner while you move around: frames drawn in the last second, how many were slow (a stutter you might see), and the slowest one. Handy for comparing settings.",
                value = SettingValue.Toggle(s.speedMeter),
                onClick = { s.speedMeter = !s.speedMeter },
            )
            SettingRow(
                title = "Trailer diagnostics",
                body = "Shows what the trailer player is doing in the corner: picture size, decoder, dropped frames, buffering. For finding why a trailer lags.",
                value = SettingValue.Toggle(s.trailerDiagnostics),
                onClick = { s.trailerDiagnostics = !s.trailerDiagnostics },
            )
            SettingRow(
                title = "Show frame rate",
                body = "A small counter at the top of the screen: frames per second and how many were slow.",
                value = SettingValue.Toggle(vm.settings.showFps),
                onClick = { vm.settings.showFps = !vm.settings.showFps },
            )
            var trailerTest by remember { mutableStateOf<String?>(null) }
            var testShown by remember { mutableStateOf(false) }
            val testScope = androidx.compose.runtime.rememberCoroutineScope()
            SettingRow(
                title = "Test trailers",
                body = when (trailerTest) {
                    null -> "Checks trailers at 1080p and 4K, the IMDb backup and theme tunes, and says what went wrong if not."
                    "Testing…" -> "Testing…"
                    else -> "Done. Press OK to test again."
                },
                value = if (trailerTest == "Testing…") SettingValue.Choice("Testing…") else SettingValue.Action,
                onClick = {
                    if (trailerTest != "Testing…") {
                        trailerTest = "Testing…"
                        testScope.launch {
                            trailerTest = (context.applicationContext as com.zapp.tv.ZappApp).youtube.test()
                            testShown = true
                        }
                    }
                },
            )
            if (testShown && trailerTest != null) TextResultDialog("Trailer test", trailerTest.orEmpty()) { testShown = false }
            var videoTest by remember { mutableStateOf<String?>(null) }
            var videoTestShown by remember { mutableStateOf(false) }
            SettingRow(
                title = "Test music videos",
                body = when (videoTest) {
                    null -> "Looks a well-known song up on YouTube Music and on Apple, finds its video and its artist's videos, tries the pictures, and says where it stops if something fails."
                    "Testing…" -> "Testing…"
                    else -> "Done. Press OK to test again."
                },
                value = if (videoTest == "Testing…") SettingValue.Choice("Testing…") else SettingValue.Action,
                onClick = {
                    if (videoTest != "Testing…") {
                        videoTest = "Testing…"
                        testScope.launch {
                            val app = context.applicationContext as com.zapp.tv.ZappApp
                            val yt = runCatching { app.ytMusic.testVideos() }.getOrElse { "The YouTube part of the test failed: ${it.message}" }
                            val apple = runCatching { app.musicDiscovery.testPreviews() }.getOrElse { "5. The Apple part of the test failed: ${it.message}" }
                            videoTest = yt + "\n" + apple
                            videoTestShown = true
                        }
                    }
                },
            )
            if (videoTestShown && videoTest != null) TextResultDialog("Music video test", videoTest.orEmpty()) { videoTestShown = false }
        }
        val crash = vm.lastCrash
        if (crash != null) {
            Spacer(Modifier.height(18.dp))
            Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Axon closed unexpectedly", fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            crash.lineSequence().drop(5).firstOrNull { it.isNotBlank() }?.take(160) ?: "",
                            color = ZappColors.Dim,
                            fontSize = TextSize.Small,
                            maxLines = 3,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ZButton("Open on my phone", onPhone, style = ButtonStyle.Primary)
                            ZButton("Clear report", { vm.clearCrash() }, style = ButtonStyle.Quiet)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text("Updating another way", fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "If the built-in updater can't install on this TV, open the Downloader app and type this code. " +
                        "It always gets the newest version.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(10.dp))
                Text(DOWNLOADER_CODE, fontSize = TextSize.Body * 1.6f, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp, color = ZappColors.Signal)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Axon doesn't include any channels, playlists or accounts. Add your own from Live TV, Playlists. " +
                "Intro, recap and credits timings come from IntroDB (introdb.app), a community project.",
            color = ZappColors.Faint,
            fontSize = TextSize.Small,
        )
    }
}

@Composable
private fun AddonsPane(vm: AppViewModel, mvm: MediaViewModel, onPhone: () -> Unit) {
    val addons by mvm.addons.collectAsState()
    var adding by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<Long?>(null) }

    if (adding) AddAddonDialog(mvm) { adding = false }

    TvColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        item(key = "searchWith") {
            val st = mvm.settings
            SettingRow(
                title = "Search with",
                body = "Where Search looks for films and series. Cinemeta only is the quickest. All add-ons finds more, but some answer slowly; each one's results show as they arrive. Channels, the TV guide and people are always searched.",
                value = SettingValue.Choice(if (st.searchCinemetaOnly) "Cinemeta only" else "All add-ons"),
                options = listOf("Cinemeta only", "All add-ons"),
                onSelect = { st.searchCinemetaOnly = it == 0 },
            )
        }
        item(key = "add") {
            Column {
                Text(
                    "Paste an add-on's install link (it ends in manifest.json). Axon doesn't include any add-ons; you choose your own.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZButton("Paste on my phone", onPhone, style = ButtonStyle.Primary)
                    ZButton("Type a link", { adding = true })
                    if (addons.isNotEmpty()) ZButton("Refresh add-ons", { mvm.refreshAddons() }, style = ButtonStyle.Quiet)
                }
            }
        }
        mvm.message?.let { m -> item(key = "msg") { ErrorBanner(m) } }
        if (addons.none { it.manifest.id == "com.linvo.cinemeta" }) {
            item(key = "cinemeta") {
                SettingRow(
                    title = "Suggested: Cinemeta",
                    body = "Stremio's own film and series information (posters, descriptions, episodes). It has no video sources.",
                    value = SettingValue.Choice("Install"),
                    onClick = { mvm.addAddon(CINEMETA_URL) },
                )
            }
        }
        items(addons.size) { i ->
            val a = addons[i]
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ZappColors.GlassHigh),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (a.manifest.logo != null) {
                                coil3.compose.AsyncImage(model = a.manifest.logo, contentDescription = null, modifier = Modifier.size(30.dp))
                            } else {
                                Text(a.manifest.name.take(1).uppercase(), fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                a.manifest.name + if (!a.addon.enabled) " (off)" else "",
                                fontSize = TextSize.Heading,
                                fontWeight = FontWeight.SemiBold,
                                color = if (a.addon.enabled) ZappColors.Text else ZappColors.Faint,
                            )
                            val offers = a.manifest.resources.map { it.name }.mapNotNull {
                                when (it) {
                                    "catalog" -> "catalogues"
                                    "meta" -> "details"
                                    "stream" -> "sources"
                                    "subtitles" -> "subtitles"
                                    else -> null
                                }
                            }
                            Text(
                                "Version ${a.manifest.version}" + if (offers.isNotEmpty()) ", offers " + offers.joinToString(", ") else "",
                                color = ZappColors.Dim,
                                fontSize = TextSize.Small,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ZButton(if (a.addon.enabled) "Turn off" else "Turn on", { mvm.setEnabled(a.addon.id, !a.addon.enabled) })
                        var ends by remember { mutableStateOf(false) }
                        if (i > 0) ZButton("Move up", { mvm.move(a.addon.id, up = true) }, onLongClick = { ends = true })
                        if (i < addons.size - 1) ZButton("Move down", { mvm.move(a.addon.id, up = false) }, onLongClick = { ends = true })
                        if (ends) MoveEndsDialog(a.manifest.name, { mvm.moveToEnd(a.addon.id, true) }, { mvm.moveToEnd(a.addon.id, false) }) { ends = false }
                        ZButton(
                            if (confirmRemove == a.addon.id) "Press again to remove" else "Remove",
                            {
                                if (confirmRemove == a.addon.id) {
                                    mvm.removeAddon(a.addon.id)
                                    confirmRemove = null
                                } else {
                                    confirmRemove = a.addon.id
                                }
                            },
                            style = ButtonStyle.Danger,
                            onFocusChange = { if (!it && confirmRemove == a.addon.id) confirmRemove = null },
                        )
                    }
                }
            }
        }
        if (addons.size > 1) {
            item(key = "order-note") {
                Text(
                    "Order matters: details come from the first add-on that has them, and sources are listed in this order.",
                    color = ZappColors.Faint,
                    fontSize = TextSize.Small,
                )
            }
        }
    }
}

/** YouTube Music and music add-ons. */
@Composable
private fun MusicPane(vm: AppViewModel, onPhone: () -> Unit) {
    TvColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        // Music: YouTube Music (built in), then music add-ons (Eclipse Music format) from the phone page.
        val musicAddons = vm.musicTick.let { vm.musicAddons.installed() }
        item(key = "ytHead") { SettingsCaption("YouTube Music", Modifier.padding(top = 0.dp)) }
        item(key = "ytMusic") { YouTubeMusicRows(vm) { onPhone() } }
        if (musicAddons.isNotEmpty()) {
            item(key = "musicHead") { SettingsCaption("Music add-ons") }
            items(musicAddons, key = { "musictest:" + it.id }) { m ->
                var result by remember { mutableStateOf<String?>(null) }
                val testScope = androidx.compose.runtime.rememberCoroutineScope()
                SettingRow(
                    title = "Test ${m.name}",
                    body = result ?: "Tries it with a well-known song and shows what came back (answer codes and field names only).",
                    value = SettingValue.Choice(if (result == "Testing…") "…" else "Test"),
                    onClick = {
                        result = "Testing…"
                        testScope.launch { result = runCatching { vm.musicAddons.test(m) }.getOrElse { it.message ?: "Test failed." } }
                    },
                )
            }
            items(musicAddons, key = { "music:" + it.id }) { m ->
                var confirm by remember { mutableStateOf(false) }
                SettingRow(
                    title = m.name,
                    body = if (confirm) "Press OK again to remove it from Axon." else "Plays in Music. Add more from your phone: Phone setup, Add-on, Music add-on.",
                    value = SettingValue.Choice(if (confirm) "Remove?" else "Remove"),
                    onClick = {
                        if (confirm) {
                            vm.musicAddons.remove(m.id)
                            vm.musicTick++
                        } else {
                            confirm = true
                        }
                    },
                )
            }
        }
    }
}

/** YouTube Music, built in: on or off, and signing in with your Google account (optional). */
@Composable
private fun YouTubeMusicRows(vm: AppViewModel, onPhone: () -> Unit) {
    val y = vm.ytMusic
    val s = vm.settings
    vm.musicTick
    var signIn by remember { mutableStateOf<com.zapp.tv.data.YouTubeMusic.SignIn?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingRow(
            title = "YouTube Music",
            body = "Built in: search songs, albums, artists and playlists, and play them. Works without signing in. Songs found elsewhere (charts, other add-ons) can play from it too.",
            value = SettingValue.Toggle(s.ytMusicOn),
            onClick = {
                s.ytMusicOn = !s.ytMusicOn
                vm.musicTick++
            },
        )
        val fades = listOf("Off", "3 seconds", "6 seconds", "10 seconds")
        val fadeSecs = listOf(0, 3, 6, 10)
        SettingRow(
            title = "Crossfade",
            body = "The end of one song fades into the start of the next. It plays two songs at once for a moment, so a weak box may stutter: Off if it does. It only blends songs whose next link is ready, so the odd gap can still happen.",
            value = SettingValue.Choice(fades[fadeSecs.indexOf(s.musicCrossfade).coerceAtLeast(0)]),
            options = fades,
            onSelect = { s.musicCrossfade = fadeSecs[it] },
        )
        if (s.ytMusicOn) {
            val modes = listOf("Off", "Song videos", "Song videos and artist clips")
            SettingRow(
                title = "Music videos",
                body = "Plays a short silent clip of a song's official music video (Apple's preview) behind Now Playing, dimmed, or its full video from YouTube when Apple has none, and clips of the artist behind artist pages (and behind songs with no video). Light enough for a weak box; Off if Music ever feels slow. Watching a video yourself (Videos on an artist page, the video button on Now Playing) plays it full screen with sound.",
                value = SettingValue.Choice(modes[s.musicVideos.coerceIn(0, 2)]),
                options = modes,
                onSelect = { s.musicVideos = it },
            )
            val qualities = listOf("Light (Apple previews)", "Sharp (YouTube, 720p)", "Sharpest (YouTube, 1080p)")
            SettingRow(
                title = "Music video quality",
                body = (if (vm.youtube.blocked) "YouTube is refusing Axon's video requests from this network right now (a \"confirm you're not a bot\" check), so Apple's previews are used whatever this says. " else "") +
                    "Light plays Apple's small preview clips, which are easy on a weak box but soft on a big screen. Sharp and Sharpest play the song's real video from YouTube behind the page at 720p or 1080p (Apple's clip is used when YouTube has none). If Music stutters or the box gets hot, go back to Light.",
                value = SettingValue.Choice(qualities[s.musicVideoQuality.coerceIn(0, 2)]),
                options = qualities,
                onSelect = { s.musicVideoQuality = it },
            )
            when {
                y.signedIn -> SettingRow(
                    title = "Signed in to YouTube",
                    body = "Your YouTube playlists and liked songs are on Music's Home. OK to sign out.",
                    value = SettingValue.Choice("Sign out"),
                    onClick = {
                        y.signOut()
                        vm.musicTick++
                    },
                )
                !y.hasClient -> SettingRow(
                    title = "Sign in to YouTube (optional)",
                    body = "Shows your YouTube playlists and liked songs. Needs your own free Google app's Client ID and secret, added from your phone (Accounts, YouTube); the phone page explains how.",
                    value = SettingValue.Choice("On your phone"),
                    onClick = onPhone,
                )
                else -> SettingRow(
                    title = "Sign in to YouTube",
                    body = problem ?: "Shows a code to enter at google.com/device on your phone. Axon never sees your password.",
                    value = SettingValue.Choice("Sign in"),
                    onClick = {
                        problem = null
                        scope.launch {
                            try {
                                val si = y.startSignIn()
                                signIn = si
                                if (y.finishSignIn(si)) vm.musicTick++
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException) throw e
                                problem = e.message
                            } finally {
                                signIn = null
                            }
                        }
                    },
                )
            }
        }
    }
    signIn?.let { si ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { signIn = null }) {
            Column(
                Modifier.width(520.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Sign in to YouTube", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QrCode(si.url, 130.dp)
                    Spacer(Modifier.width(22.dp))
                    Column {
                        Text("On your phone, go to", color = ZappColors.Dim, fontSize = TextSize.Small)
                        Text(si.url.removePrefix("https://"), fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(8.dp))
                        Text("and enter", color = ZappColors.Dim, fontSize = TextSize.Small)
                        Text(si.userCode, fontSize = TextSize.Hero, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    }
                }
                Text("Waiting for you to approve…", color = ZappColors.Faint, fontSize = TextSize.Small)
            }
        }
    }
}

@Composable
private fun AccountsPane(vm: AppViewModel, mvm: MediaViewModel, onPhone: (String) -> Unit) {
    LaunchedEffect(Unit) { mvm.refreshSimklState() }
    val state = mvm.simklState
    val focus = remember { FocusRequester() }
    Column(
        Modifier
            .fillMaxSize()
            .tvScroll(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        SettingsCaption("Sync", Modifier.padding(top = 0.dp))
        SettingsGroup(
            "Simkl",
            when (state) {
                is MediaViewModel.SimklState.SignedIn -> if (state.user.isNotBlank()) state.user else "Connected"
                else -> "Not connected"
            },
            collapsible = true,
            help = "Keeps watched, progress and your library in step with Simkl (and Nuvio through it).",
        ) {
        Text(
            "Keeps what you've watched, where you got to, and your library in step with Simkl, and with Nuvio " +
                "when Nuvio uses Simkl for watch progress and library. Films and series only; live channels aren't sent.",
            color = ZappColors.Dim,
            fontSize = TextSize.Small,
            lineHeight = 17.sp,
        )
        Spacer(Modifier.height(4.dp))
        when (state) {
            MediaViewModel.SimklState.NeedsAppId -> Column {
                Text("First, a Simkl app ID", fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Create an app at simkl.com/settings/developer (choose a device or TV app), then paste its Client ID on your phone. You only do this once.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    lineHeight = 17.sp,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZButton("Paste it on my phone", { onPhone("simkl") }, style = ButtonStyle.Primary, focusRequester = focus)
                    ZButton("I've added it", { mvm.refreshSimklState() })
                }
            }

            MediaViewModel.SimklState.SignedOut, is MediaViewModel.SimklState.Failed -> {
                if (state is MediaViewModel.SimklState.Failed) ErrorBanner(state.message)
                SettingRow(
                    title = "Connect Simkl",
                    body = "Shows a code here; approve it on your phone. Axon never sees your password.",
                    value = SettingValue.Action,
                    onClick = { mvm.connectSimkl() },
                    focusRequester = focus,
                )
            }

            is MediaViewModel.SimklState.WaitingForPhone -> Panel(Modifier.fillMaxWidth()) {
                Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                    QrCode(state.link, 140.dp)
                    Spacer(Modifier.width(24.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Scan with your phone and approve Axon", fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Text("Or go to ${state.shortLink.removePrefix("https://")} and enter", color = ZappColors.Dim, fontSize = TextSize.Small)
                        Spacer(Modifier.height(6.dp))
                        Text(state.code, fontSize = TextSize.Hero, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                        Spacer(Modifier.height(10.dp))
                        Text("Waiting for you to approve…", color = ZappColors.Faint, fontSize = TextSize.Small)
                        Spacer(Modifier.height(10.dp))
                        ZButton("Cancel", { mvm.cancelSimklSignIn() }, style = ButtonStyle.Quiet, focusRequester = focus)
                    }
                }
            }

            is MediaViewModel.SimklState.SignedIn -> {
                SettingRow(
                    title = if (state.user.isNotBlank()) "Connected as ${state.user}" else "Connected",
                    body = if (mvm.settings.simklLastSync > 0) {
                        "Last synced ${java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(mvm.settings.simklLastSync)}"
                    } else {
                        "Not synced yet"
                    },
                    value = SettingValue.Choice(if (mvm.simklSyncing) "Syncing…" else "Sync now"),
                    onClick = { mvm.syncSimkl(force = true) },
                    focusRequester = focus,
                )
                mvm.simklMessage?.let { Text(it, color = ZappColors.Dim, fontSize = TextSize.Small) }
                SettingRow(
                    title = "Disconnect Simkl",
                    body = "Axon stops syncing and forgets the sign-in. What's already here stays.",
                    value = SettingValue.Action,
                    onClick = { mvm.disconnectSimkl() },
                )
                Text(
                    "In Nuvio, connect the same Simkl account and choose Simkl for watch progress and library.",
                    color = ZappColors.Faint,
                    fontSize = TextSize.Small,
                )
            }
        }

        }
        SettingsGroup("Axon account", axonSummary(mvm), collapsible = true, help = "Optional. Keeps Continue watching, watched, your Watchlist, add-ons, keys and profiles the same on the Axon website, the Mac app and this TV.") {
            AxonAccountSection(mvm) { onPhone("axon") }
        }
        SettingsGroup("Stremio", if (mvm.stremio.signedIn) mvm.settings.stremioUser.ifBlank { "Signed in" } else "Not connected", collapsible = true, help = "Brings over your Stremio library and Continue watching.") {
            StremioSection(vm, mvm) { onPhone("stremio") }
        }
        SettingsGroup("Nuvio", nuvioSummary(mvm), collapsible = true, help = "Syncs Continue watching, watched and library with Nuvio, and imports its add-ons.") {
            NuvioSyncSection(mvm) { onPhone("nuvio") }
            Spacer(Modifier.height(6.dp))
            NuvioSection(mvm)
        }
        SettingsCaption("Extras")
        SettingsGroup("TMDB", if (mvm.tmdb.enabled) "Connected" else "Not set up", collapsible = true, help = "Your free TMDB key: cast photos, reviews, recommendations and the Collections page.") {
            Text(
                "With your own free TMDB key, details pages show cast photos, age ratings, reviews, \"More with…\" and \"People also watched\".",
                color = ZappColors.Dim,
                fontSize = TextSize.Small,
                lineHeight = 17.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZButton(if (mvm.tmdb.enabled) "Change key on my phone" else "Add key on my phone", { onPhone("tmdb") }, style = ButtonStyle.Primary)
                if (mvm.tmdb.enabled) ZButton("Remove key", { mvm.settings.setSecret("tmdbKey", "") }, style = ButtonStyle.Quiet)
            }
        }
        SettingsGroup("MDBList", if (mvm.mdblist.enabled) "Connected" else "Not set up", collapsible = true, help = "Your free MDBList key: IMDb, Rotten Tomatoes, Metacritic and Letterboxd scores.") {
            Text(
                "With your own free MDBList key (and TMDB above), details pages show IMDb, Rotten Tomatoes critics and audience, Metacritic and Letterboxd scores, and Home shows Rotten Tomatoes beside the year.",
                color = ZappColors.Dim,
                fontSize = TextSize.Small,
                lineHeight = 17.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZButton(if (mvm.mdblist.enabled) "Change key on my phone" else "Add key on my phone", { onPhone("mdblist") }, style = ButtonStyle.Primary)
                if (mvm.mdblist.enabled) ZButton("Remove key", { mvm.settings.setSecret("mdblistKey", "") }, style = ButtonStyle.Quiet)
            }
        }
        run {
            var aiOn by remember { mutableStateOf(mvm.askAi.enabled) }
            SettingsGroup("AI for Picks", if (aiOn) "Connected: " + mvm.askAi.provider.label else "Not set up", collapsible = true, help = "Your own AI key, for asking Picks for anything in your own words.") {
                Text(
                    "Ask Picks for anything in your own words, like \"films like Inception, but without the dreaming\". Uses your own key with Claude, OpenAI, Gemini, Groq or any OpenAI-style service. Only real titles show: every answer is checked on TMDB.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    lineHeight = 17.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZButton(if (aiOn) "Change on my phone" else "Add on my phone", { onPhone("ai") }, style = ButtonStyle.Primary)
                    if (aiOn) ZButton("Remove key", { mvm.askAi.disconnect(); aiOn = false }, style = ButtonStyle.Quiet)
                }
            }
        }
        SettingsGroup(
            "Seekr",
            when {
                // (Reading the key version redraws this when a key is added or removed.)
                mvm.settings.debridVersion < 0 || !mvm.seekr.hasKey -> "Not set up"
                mvm.settings.seekrOn -> "Connected"
                else -> "Switched off"
            },
            collapsible = true,
            help = "Your Seekr key: pictures on the seek bar while you skip through films and episodes.",
        ) {
            Text(
                "With your own Seekr key, the seek bar shows a picture of where you're skipping to in films and episodes. The pictures are ready-made by Seekr, so nothing slows the player down. Titles Seekr doesn't have show just the time.",
                color = ZappColors.Dim,
                fontSize = TextSize.Small,
                lineHeight = 17.sp,
            )
            if (mvm.seekr.hasKey) {
                SettingRow(
                    title = "Use Seekr",
                    body = "Pictures on the seek bar.",
                    value = SettingValue.Toggle(mvm.settings.seekrOn),
                    onClick = { mvm.settings.seekrOn = !mvm.settings.seekrOn },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZButton(if (mvm.seekr.hasKey) "Change key on my phone" else "Add key on my phone", { onPhone("seekr") }, style = ButtonStyle.Primary)
                if (mvm.seekr.hasKey) ZButton("Remove key", { mvm.settings.setSecret(com.zapp.tv.data.SeekrPreviews.KEY, "") }, style = ButtonStyle.Quiet)
            }
        }
        SettingsCaption("Streaming")
        SettingsGroup("Debrid", mvm.debridNames().takeIf { it.isNotEmpty() }?.joinToString(", ") ?: "Not connected", collapsible = true, help = "Real-Debrid, AllDebrid, Premiumize or TorBox, so torrent sources can play.") {
            DebridSection(vm, mvm) { onPhone("debrid") }
        }
    }
}

@Composable
private fun StremioSection(vm: AppViewModel, mvm: MediaViewModel, onPhone: () -> Unit) {
    mvm.stremioVersion
    val s = mvm.settings
    if (mvm.stremio.signedIn) {
        SettingRow(
            title = "Signed in as ${s.stremioUser.ifBlank { "your Stremio account" }}",
            body = mvm.stremioStatus ?: "Your Stremio library and Continue watching come into this profile when Axon opens and every 30 minutes, and what you watch here goes back to Stremio.",
            value = SettingValue.Choice(if (mvm.stremioWorking) "Syncing…" else "Sync now"),
            onClick = { mvm.syncStremio() },
        )
        SettingRow(
            title = "Sign out of Stremio",
            body = "Stops syncing. What's already here stays.",
            value = SettingValue.Action,
            onClick = { mvm.signOutStremio() },
        )
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Bring over your Stremio library and Continue watching. Scan the code and sign in to Stremio on your phone; " +
                        "Axon keeps only Stremio's sign-in key, never your password.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    lineHeight = 17.sp,
                )
                mvm.stremioStatus?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = ZappColors.Faint, fontSize = TextSize.Small)
                }
            }
            Spacer(Modifier.width(16.dp))
            ZButton("Sign in on my phone", onPhone, style = ButtonStyle.Primary)
        }
    }
}

private fun axonSummary(mvm: MediaViewModel): String {
    mvm.axonVersion
    val pid = mvm.settings.profileId
    return when {
        !mvm.axon.signedIn() -> "Not signed in"
        mvm.axon.linkedProfile(pid).isBlank() -> "Choose a profile"
        else -> mvm.axon.linkedProfileName(pid).ifBlank { "Signed in" }
    }
}

@Composable
private fun AxonAccountSection(mvm: MediaViewModel, onPhone: () -> Unit) {
    mvm.axonVersion
    val pid = mvm.settings.profileId
    val axon = mvm.axon
    if (!axon.signedIn()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Optional; Axon works fully without it. Sign in to the account you use on the Axon website and Mac app, and where you got to, " +
                        "what you've watched, your Watchlist, add-ons, TorBox, TMDB and MDBList keys and profiles stay the same on every screen. Sign in " +
                        "on your phone; Axon keeps only the account session and a key made from your password, encrypted, never the password itself.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    lineHeight = 17.sp,
                )
                axon.whySignedOut().takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.height(6.dp))
                    Text("Signed out: $it.", color = ZappColors.Dim, fontSize = TextSize.Small, lineHeight = 17.sp)
                }
                mvm.axonSyncStatus?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = ZappColors.Faint, fontSize = TextSize.Small)
                }
            }
            Spacer(Modifier.width(16.dp))
            ZButton("Sign in on my phone", onPhone, style = ButtonStyle.Primary)
        }
        return
    }
    LaunchedEffect(pid, mvm.axonVersion) { if (mvm.axonProfiles.isEmpty()) mvm.loadAxonProfiles() }
    val linked = axon.linkedProfile(pid)
    if (linked.isNotBlank()) {
        val last = axon.lastSync(pid)
        val pending = axon.pending(pid)
        SettingRow(
            title = "Signed in as ${axon.user().ifBlank { "your Axon account" }}",
            body = buildString {
                append(
                    mvm.axonSyncStatus ?: if (last > 0) {
                        "Last synced " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(last)
                    } else {
                        "Not synced yet"
                    },
                )
                if (pending > 0) append(" · $pending waiting to send")
            },
            value = SettingValue.Choice(if (mvm.axonSyncing) "Syncing…" else "Sync now"),
            onClick = { mvm.syncAxon() },
        )
        SettingRow(
            title = "Pull everything again",
            body = "Brings your whole account history, watched marks and Watchlist across again, including anything an earlier sync missed. " +
                (mvm.axonSyncStatus ?: ""),
            value = if (mvm.axonSyncing) SettingValue.Choice("Working…") else SettingValue.Action,
            onClick = { mvm.syncAxon(everything = true) },
        )
    } else {
        Text(
            "Signed in as ${axon.user().ifBlank { "your Axon account" }}. Choose which profile of the account this Axon profile syncs with.",
            color = ZappColors.Dim,
            fontSize = TextSize.Small,
            lineHeight = 17.sp,
        )
        mvm.axonSyncStatus?.let { Text(it, color = ZappColors.Faint, fontSize = TextSize.Small) }
        SettingRow(
            title = "Sync add-ons, keys and profiles",
            body = "Brings across what the account has and sends what this TV has.",
            value = SettingValue.Choice(if (mvm.axonSyncing) "Syncing…" else "Sync now"),
            onClick = { mvm.syncAxon() },
        )
    }
    if (mvm.axonProfiles.size > 1 || linked.isBlank()) {
        Text("Account profile", color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(top = 4.dp))
        mvm.axonProfiles.forEach { p ->
            SettingRow(
                title = p.name,
                body = if (p.id == linked) "Linked to this Axon profile" else "Sync this Axon profile with ${p.name}",
                value = SettingValue.Choice(if (p.id == linked) "Linked" else "Link"),
                onClick = { if (p.id != linked) mvm.linkAxonProfile(p) },
            )
        }
    }
    SettingRow(
        title = "Sign out of your Axon account",
        body = "Stops syncing and signs this TV out. What's already here stays.",
        value = SettingValue.Action,
        onClick = { mvm.disconnectAxon() },
    )
    Text(
        "Syncs when Axon opens, when you switch profile, when you come back to Axon and every 30 minutes; " +
            "what you watch is sent while you watch and when you pause or stop. Films and episodes only, never live TV. " +
            "Add-ons, your TorBox, TMDB and MDBList keys and profiles are kept the same too: profiles are matched by name, a PIN goes up " +
            "from this TV but not down, and looks and playback settings aren't carried (use a backup for those).",
        color = ZappColors.Faint,
        fontSize = TextSize.Small,
        lineHeight = 17.sp,
    )
}

private fun nuvioSummary(mvm: MediaViewModel): String {
    mvm.nuvioVersion
    val pid = mvm.settings.profileId
    return when {
        !mvm.nuvio.signedIn(pid) -> "Not connected"
        mvm.nuvio.linkedProfile(pid) == 0 -> "Choose a profile"
        else -> mvm.nuvio.linkedProfileName(pid).ifBlank { "Connected" }
    }
}

@Composable
private fun NuvioSyncSection(mvm: MediaViewModel, onPhone: () -> Unit) {
    mvm.nuvioVersion
    val pid = mvm.settings.profileId
    val nuvio = mvm.nuvio
    if (!nuvio.signedIn(pid)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Two-way sync with your Nuvio account: where you got to, what you've watched and your library. " +
                        "Sign in on your phone; Axon keeps only the Nuvio session, encrypted, never your password.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    lineHeight = 17.sp,
                )
                mvm.nuvioSyncStatus?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, color = ZappColors.Faint, fontSize = TextSize.Small)
                }
            }
            Spacer(Modifier.width(16.dp))
            ZButton("Connect on my phone", onPhone, style = ButtonStyle.Primary)
        }
        return
    }
    LaunchedEffect(pid, mvm.nuvioVersion) { if (mvm.nuvioProfiles.isEmpty()) mvm.loadNuvioProfiles() }
    val linked = nuvio.linkedProfile(pid)
    if (linked != 0) {
        val last = nuvio.lastSync(pid)
        val pending = nuvio.pending(pid)
        SettingRow(
            title = "Connected as ${nuvio.user(pid).ifBlank { "your Nuvio account" }}",
            body = buildString {
                append(
                    mvm.nuvioSyncStatus ?: if (last > 0) {
                        "Last synced " + java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(last)
                    } else {
                        "Not synced yet"
                    },
                )
                if (pending > 0) append(" · $pending waiting to send")
            },
            value = SettingValue.Choice(if (mvm.nuvioSyncing) "Syncing…" else "Sync now"),
            onClick = { mvm.syncNuvio() },
        )
        SettingRow(
            title = "Pull everything again",
            body = "Brings your whole Nuvio history, watched marks and library across again, including anything an earlier sync missed. " +
                (mvm.nuvioSyncStatus ?: ""),
            value = if (mvm.nuvioSyncing) SettingValue.Choice("Working…") else SettingValue.Action,
            onClick = { mvm.syncNuvio(everything = true) },
        )
    } else {
        Text(
            "Connected as ${nuvio.user(pid).ifBlank { "your Nuvio account" }}. Choose which Nuvio profile this Axon profile syncs with.",
            color = ZappColors.Dim,
            fontSize = TextSize.Small,
            lineHeight = 17.sp,
        )
        mvm.nuvioSyncStatus?.let { Text(it, color = ZappColors.Faint, fontSize = TextSize.Small) }
    }
    if (mvm.nuvioProfiles.size > 1 || linked == 0) {
        Text("Nuvio profile", color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(top = 4.dp))
        mvm.nuvioProfiles.forEach { p ->
            SettingRow(
                title = p.name,
                body = if (p.index == linked) "Linked to this Axon profile" else "Sync this Axon profile with ${p.name}",
                value = SettingValue.Choice(if (p.index == linked) "Linked" else "Link"),
                onClick = { if (p.index != linked) mvm.linkNuvioProfile(p) },
            )
        }
    }
    if (linked != 0) {
        SettingRow(
            title = "Nuvio is the source for Continue watching",
            body = "On: Continue watching shows exactly what Nuvio's does, in the same order. Titles only in Axon are hidden from the row, not deleted.",
            value = SettingValue.Toggle(nuvio.mirror(pid)),
            onClick = {
                nuvio.setMirror(pid, !nuvio.mirror(pid))
                mvm.syncNuvio()
            },
        )
    }
    SettingRow(
        title = "Disconnect Nuvio",
        body = "Stops syncing and signs Axon out of Nuvio. What's already here stays.",
        value = SettingValue.Action,
        onClick = { mvm.disconnectNuvio() },
    )
    Text(
        "Syncs when Axon opens, when you switch profile, when you come back to Axon and every 30 minutes; " +
            "what you watch is sent while you watch and when you pause or stop. Films and episodes only, never live TV.",
        color = ZappColors.Faint,
        fontSize = TextSize.Small,
        lineHeight = 17.sp,
    )
}

@Composable
private fun NuvioSection(mvm: MediaViewModel) {
    var otherDevice by remember { mutableStateOf("") }
    Text(
        "Add-ons: in Nuvio TV open Add-ons, choose Manage from phone, then press Home (leave it open), " +
            "come back here and press Import.",
        color = ZappColors.Dim,
        fontSize = TextSize.Small,
        lineHeight = 17.sp,
    )
    SettingRow(
        title = "Import add-ons from Nuvio",
        body = mvm.nuvioStatus ?: "Copies your Nuvio add-ons, with their settings, into Axon.",
        value = SettingValue.Choice(if (mvm.nuvioWorking) "Working…" else "Import"),
        onClick = { mvm.importFromNuvio(otherDevice.ifBlank { null }) },
    )
    TvTextField(
        label = "Nuvio on another device? Its address (optional)",
        value = otherDevice,
        onValueChange = { otherDevice = it },
        placeholder = "The address shown under Nuvio's QR code, like 192.168.1.20:8080",
        keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
        last = true,
    )
}

@Composable
private fun DebridSection(vm: AppViewModel, mvm: MediaViewModel, onPhone: () -> Unit) {
    val version = mvm.settings.debridVersion
    Text(
        "Lets torrent sources from your add-ons play: Axon asks your own debrid account for a normal link. " +
            "If you connect more than one, they're tried in this order, or with the one you choose first.",
        color = ZappColors.Dim,
        fontSize = TextSize.Small,
        lineHeight = 17.sp,
    )
    val connectedNow = mvm.debrid.connected
    if (connectedNow.size > 1) {
        val first = mvm.settings.debridFirst
        val options = listOf("") + connectedNow.map { it.id }
        SettingRow(
            title = "Try first",
            body = "Which service a torrent source goes to first. If it doesn't have it, the others are tried. A source from an add-on that names a service goes there first.",
            value = SettingValue.Choice(connectedNow.firstOrNull { it.id == first }?.name ?: "In the order above"),
            options = listOf("In the order above") + connectedNow.map { it.name },
            onSelect = { mvm.settings.debridFirst = options[it] },
        )
    }
    mvm.message?.let { Text(it, color = ZappColors.Signal, fontSize = TextSize.Small) }

    when (val s = mvm.debridSignIn) {
        is MediaViewModel.DebridSignIn.Waiting -> Panel(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                QrCode(s.link, 140.dp)
                Spacer(Modifier.width(24.dp))
                Column(Modifier.weight(1f)) {
                    Text("Scan with your phone and approve Axon on ${s.service}", fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text("Or go to ${s.shortLink.removePrefix("https://")} and enter", color = ZappColors.Dim, fontSize = TextSize.Small)
                    Spacer(Modifier.height(6.dp))
                    Text(s.code, fontSize = TextSize.Hero, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
                    Spacer(Modifier.height(10.dp))
                    val cancel = remember { FocusRequester() }
                    LaunchedEffect(Unit) { cancel.tryRequest() }
                    ZButton("Cancel", { mvm.cancelDebridSignIn() }, style = ButtonStyle.Quiet, focusRequester = cancel)
                }
            }
        }
        is MediaViewModel.DebridSignIn.Failed -> ErrorBanner(s.message)
        MediaViewModel.DebridSignIn.None -> Unit
    }

    val d = mvm.debrid
    listOf<Triple<com.zapp.tv.data.DebridService, String, (() -> Unit)?>>(
        Triple(d.realDebrid, "Sign in with a code on your phone.", { mvm.connectRealDebrid() }),
        Triple(d.allDebrid, "Sign in with a PIN on your phone.", { mvm.connectAllDebrid() }),
        Triple(d.premiumize, "Paste your API key (premiumize.me, Account) on the phone page, Debrid tab.", null),
        Triple(d.torBox, "Paste your API key (torbox.app, Settings) on the phone page, Debrid tab.", null),
    ).forEach { (service, how, connect) ->
        val on = version >= 0 && service.connected
        SettingRow(
            title = service.name,
            body = if (on) "Connected" else how,
            value = SettingValue.Choice(if (on) "Disconnect" else if (connect != null) "Connect" else "From phone"),
            onClick = {
                when {
                    on -> mvm.disconnectDebrid(service.id)
                    connect != null -> connect()
                    // Premiumize and TorBox take a key: straight to the phone page, on Debrid.
                    else -> onPhone()
                }
            },
        )
    }
}

@Composable
private fun AddAddonDialog(mvm: MediaViewModel, onClose: () -> Unit) {
    var link by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { field.tryRequest() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus()
                .width(500.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Add-on link", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            TvTextField(
                "Install link",
                link,
                { link = it },
                placeholder = "https://example.com/manifest.json",
                keyboardType = androidx.compose.ui.text.input.KeyboardType.Uri,
                last = true,
                focusRequester = field,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZButton("Install", { if (link.isNotBlank()) mvm.addAddon(link, onClose) }, style = ButtonStyle.Primary)
                ZButton("Cancel", onClose, style = ButtonStyle.Quiet)
            }
        }
    }
}

@Composable
private fun AppearancePane(vm: AppViewModel, onPhone: (String) -> Unit) {
    val s = vm.settings
    Column(Modifier.tvScroll()) {
        val look = Look.byId(s.look)
        val detailNow = DetailStyle.byId(s.detailStyle)
        val gradientNow = GradientStyle.byId(s.lookGradient) ?: GradientStyle.Aurora
        val brightnessSteps = listOf(100, 90, 80, 70, 60, 50, 40)
        SettingsGroup("Style", look.label + if (look == Look.Axon) ", colours: " + (Palettes.all.firstOrNull { it.id == s.theme }?.name ?: "Custom") else "", startOpen = true) {
        SettingRow(
            title = "Look",
            body = look.blurb + " Axon keeps the colours below; the other looks bring their own colours, lettering and highlights.",
            value = SettingValue.Choice(look.label),
            options = Look.values().map { it.label },
            onSelect = { s.look = Look.values()[it].id },
        )
        SettingRow(
            title = "Details layout",
            body = "How a film or series page is laid out: its picture, title and buttons. Each look has its own; pick one here to mix.",
            value = SettingValue.Choice(detailNow?.label ?: ("Look's own (" + look.defaultDetail.label + ")")),
            options = listOf("Look's own (" + look.defaultDetail.label + ")") + DetailStyle.values().map { it.label },
            onSelect = { s.detailStyle = if (it == 0) "auto" else DetailStyle.values()[it - 1].id },
        )
        if (look == Look.Cinema) {
        SettingRow(
            title = "Colour",
            body = "The colour Cinema is lit in: its headings, lines, labels and highlights. Focus stays a warm white with every colour.",
            value = SettingValue.Choice(CinemaTone.byId(s.cinemaTone)?.label ?: CinemaTone.Gold.label),
            options = CinemaTone.values().map { it.label },
            onSelect = { s.cinemaTone = CinemaTone.values()[it].id },
            swatches = CinemaTone.values().map { it.main(s.cinemaDeep) },
        )
        SettingRow(
            title = "Shade",
            body = "Normal, or Deep: the same colour, richer and darker (Cobalt in Deep is a deep navy). Deep is a little dimmer on the black page.",
            value = SettingValue.Choice(if (s.cinemaDeep) "Deep" else "Normal"),
            options = listOf("Normal", "Deep"),
            onSelect = { s.cinemaDeep = it == 1 },
        )
        }
        if (look == Look.Adaptive) {
        SettingRow(
            title = "Gradient",
            body = "The colour behind every page in Adaptive art: Aurora (the title's colour and its neighbours), Fade down (its colour fading to black) or Soft wash. Very bright titles are toned down.",
            value = SettingValue.Choice(gradientNow.label),
            options = GradientStyle.values().map { it.label },
            onSelect = { s.lookGradient = GradientStyle.values()[it].id },
        )
        SettingRow(
            title = "Page brightness",
            body = "Dims the glows, the colour behind pages, the artwork and Music's colour, for when some screens are too bright. 100% is as normal.",
            value = SettingValue.Choice(s.pageBrightness.toString() + "%"),
            options = brightnessSteps.map { it.toString() + "%" },
            onSelect = { s.pageBrightness = brightnessSteps[it] },
        )
        }
        // Colour themes, black, lettering and page glow are Axon's own: the other looks bring theirs.
        if (look == Look.Axon) {
        SettingsCaption("Colours: " + (Palettes.all.firstOrNull { it.id == s.theme }?.name ?: "Custom"))
        Row(Modifier.padding(start = 12.dp, top = 6.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            (Palettes.all + Palettes.custom(s.customColors.first, s.customColors.second)).forEach { p ->
                val chosen = s.theme == p.id
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    FocusSurface(
                        onClick = { s.theme = p.id },
                        modifier = Modifier
                            .width(84.dp)
                            .height(54.dp)
                            .border(2.dp, if (chosen) Color.White else Color.Transparent, RoundedCornerShape(14.dp)),
                        shape = RoundedCornerShape(14.dp),
                        focusScale = 1.05f,
                        focusColor = Color.White,
                    ) { focused ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .padding(if (focused) 3.dp else 0.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(p.bg)
                                .background(
                                    Brush.linearGradient(
                                        listOf(p.brand1.copy(alpha = 0.85f), Color.Transparent, p.brand2.copy(alpha = 0.85f)),
                                    ),
                                ),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(p.name, fontSize = TextSize.Small, color = if (chosen) ZappColors.Text else ZappColors.Dim, fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        if (s.theme == "custom") {
            Spacer(Modifier.height(16.dp))
            listOf("First colour" to true, "Second colour" to false).forEach { (label, firstColour) ->
                Text(label, color = ZappColors.Dim, fontSize = TextSize.Small)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Palettes.Swatches.forEachIndexed { i, c ->
                        val chosen = if (firstColour) s.customColors.first == i else s.customColors.second == i
                        FocusSurface(
                            onClick = { s.customColors = if (firstColour) i to s.customColors.second else s.customColors.first to i },
                            modifier = Modifier
                                .size(32.dp)
                                .border(
                                    if (chosen) 2.dp else 1.dp,
                                    // Black needs an edge to be seen on the dark page.
                                    if (chosen) Color.White else if (c.luminance() < 0.05f) Color(0x55FFFFFF) else Color.Transparent,
                                    androidx.compose.foundation.shape.CircleShape,
                                ),
                            shape = androidx.compose.foundation.shape.CircleShape,
                            focusScale = 1.15f,
                            focusColor = Color.Transparent,
                            ring = true,
                            ringCorner = 16.dp,
                        ) {
                            Box(Modifier.fillMaxSize().padding(4.dp).clip(androidx.compose.foundation.shape.CircleShape).background(c))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
        SettingRow(
            title = "True black",
            body = "Pure black pages, best on OLED TVs. The colour glow stays.",
            value = SettingValue.Toggle(s.trueBlack),
            onClick = { s.trueBlack = !s.trueBlack },
        )
        SettingRow(
            title = "Title lettering",
            body = "How film and series names are written when there's no logo.",
            value = SettingValue.Choice(listOf("Cinematic", "Clean modern", "Bold condensed")[s.titleFont.coerceIn(0, 2)]),
            options = listOf("Cinematic", "Clean modern", "Bold condensed"),
                onSelect = { s.titleFont = it },
        )
        SettingRow(
            title = "Glow strength",
            body = "How strongly the theme's colour glows across the page.",
            value = SettingValue.Choice(listOf("Subtle", "Normal", "Vivid")[s.glowLevel.coerceIn(0, 2)]),
            options = listOf("Subtle", "Normal", "Vivid"),
                onSelect = { s.glowLevel = it },
        )
        SettingRow(
            title = "Colour from artwork",
            body = "The background glow takes its colour from the title you're on.",
            value = SettingValue.Toggle(s.artGlow),
            onClick = { s.artGlow = !s.artGlow },
        )
        }
        SettingRow(
            title = "Seasonal touches",
            body = "Snow, a warm glow and gold edges on Home's seasonal row (Christmas from mid-November, Halloween, and other times of year).",
            value = SettingValue.Toggle(s.seasonalTouches),
            onClick = { s.seasonalTouches = !s.seasonalTouches },
        )
        }
        // Card style and Focus belong to each look: what you choose here is kept for this look only.
        val ownLook = if (look == Look.Axon) "" else look.label + "'s own: "
        SettingsGroup("Card style", ownLook + "corners, gloss, names and posters") {
        SettingRow(
            title = "Corners",
            body = "The corners of posters and cards, and an optional thin border.",
            value = SettingValue.Choice(listOf("Rounded", "Square", "Rounded with border")[s.cardStyle.coerceIn(0, 2)]),
            options = listOf("Rounded", "Square", "Rounded with border"),
                onSelect = { s.cardStyle = it },
        )
        SettingRow(
            title = "Glossy cards",
            body = "Light on each poster, like glass (a little brighter on the one you're on).",
            value = SettingValue.Toggle(s.gloss),
            onClick = { s.gloss = !s.gloss },
        )
        SettingRow(
            title = "Names under posters",
            body = "Show each title's name beneath its poster in rows.",
            value = SettingValue.Toggle(s.cardTitles),
            onClick = { s.cardTitles = !s.cardTitles },
        )
        SettingRow(
            title = "Clean posters",
            body = "Every film and series uses its plain poster, so they all match. Some add-ons print ratings or labels on theirs; turn off to show those. (Every look.)",
            value = SettingValue.Toggle(s.cleanPosters),
            onClick = { s.cleanPosters = !s.cleanPosters },
        )
        }
        SettingsGroup("Focus", ownLook + "outline, glow, zoom and spotlight on the card you're on") {
        SettingRow(
            title = "Focus outline",
            body = "How thick the outline is around the card you're on.",
            value = SettingValue.Choice(listOf("Thin", "Medium", "Thick")[s.focusRing.coerceIn(0, 2)]),
            options = listOf("Thin", "Medium", "Thick"),
                onSelect = { s.focusRing = it },
        )
        SettingRow(
            title = "Pulsing glow",
            body = "A soft glow in the theme's colour that gently pulses around the card you're on.",
            value = SettingValue.Toggle(s.focusGlow),
            onClick = { s.focusGlow = !s.focusGlow },
        )
        val zooms = listOf("None", "Small", "Large")
        SettingRow(
            title = "Focus zoom",
            body = "How much the card you're on grows.",
            value = SettingValue.Choice(zooms[s.focusZoom.coerceIn(0, 2)]),
            options = zooms,
            onSelect = { s.focusZoom = it },
        )
        SettingRow(
            title = "Lift and shadow",
            body = "The card you're on rises a touch with a soft shadow under it.",
            value = SettingValue.Toggle(s.cardLift),
            onClick = { s.cardLift = !s.cardLift },
        )
        SettingRow(
            title = "Spotlight",
            body = "The other cards dim a little, so the one you're on stands out. Off in Performance mode.",
            value = SettingValue.Toggle(s.spotlight),
            onClick = { s.spotlight = !s.spotlight },
        )
        }
        SettingsGroup("Motion", listOfNotNull(if (s.performanceMode) "Performance mode" else null, if (s.drift) "moving artwork" else null, if (s.screensaverMinutes > 0) "screensaver" else null).ifEmpty { listOf("All off") }.joinToString(", ").replaceFirstChar { it.uppercase() }) {
        SettingRow(
            title = "Performance mode",
            body = "For slower TV boxes: turns off everything that keeps moving or glowing (glows, blurs, moving artwork, snow, colour washes and picture fades), so scrolling stays smooth.",
            value = SettingValue.Toggle(s.performanceMode),
            onClick = { s.performanceMode = !s.performanceMode },
        )
        SettingRow(
            title = "Moving artwork",
            body = "A slow zoom and pan on the pictures behind Home and details. Turn off if your TV feels slow.",
            value = SettingValue.Toggle(s.drift),
            onClick = { s.drift = !s.drift },
        )
        SettingRow(
            title = "Screensaver",
            body = "After a while with nothing pressed, the artwork from your library and Continue watching, one after another, with the time. Any button closes it.",
            value = SettingValue.Choice(if (s.screensaverMinutes == 0) "Off" else "After ${s.screensaverMinutes} minutes"),
            options = listOf(0, 2, 5, 10, 15, 30).map { if (it == 0) "Off" else "After $it minutes" },
            onSelect = { s.screensaverMinutes = listOf(0, 2, 5, 10, 15, 30)[it] },
        )
        }
        SettingsGroup("Advanced", "Gloss, film grain and where posters come from", id = "Appearance advanced") {
        if (s.gloss) {
            val styles = listOf("Soft", "Glass edge", "Sheen")
            SettingRow(
                title = "Gloss style",
                body = "Soft: a gentle light from the top. Glass edge: a bright rim along the top. Sheen: a streak of light sweeps across the card you land on.",
                value = SettingValue.Choice(styles[s.glossStyle.coerceIn(0, 2)]),
                options = styles,
                onSelect = { s.glossStyle = it },
            )
            val strengths = listOf("Subtle", "Normal", "Strong")
            SettingRow(
                title = "Gloss strength",
                body = "How bright the gloss is.",
                value = SettingValue.Choice(strengths[s.glossStrength.coerceIn(0, 2)]),
                options = strengths,
                onSelect = { s.glossStrength = it },
            )
        }
        SettingRow(
            title = "Film grain",
            body = "A faint, still grain over posters and cards, like a film print. Off in Performance mode.",
            value = SettingValue.Toggle(s.filmGrain),
            onClick = { s.filmGrain = !s.filmGrain },
        )
        SettingRow(
            title = "Poster URL",
            body = "Every film and series with an IMDb number gets its poster from a link, Better Posters (btttr.cc) unless you change it. Anything without an IMDb number, or a poster that won't load, uses the normal one. (Every look.)",
            value = SettingValue.Toggle(s.posterPatternOn),
            onClick = { s.posterPatternOn = !s.posterPatternOn },
        )
        if (s.posterPatternOn) {
            SettingRow(
                title = "Poster URL link",
                body = "Now from " + com.zapp.tv.data.PosterPattern.site(s.posterPattern) +
                    (if (s.posterPattern == com.zapp.tv.data.PosterPattern.DEFAULT) " (the default)" else "") +
                    ". Change it on your phone: paste a link with {imdb_id} where the number goes, or leave it empty to go back to the default.",
                value = SettingValue.Action,
                onClick = { onPhone("posters") },
            )
        }
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** Trailers behind the pages, and the sounds Axon makes. */
@Composable
private fun TrailersPane(vm: AppViewModel) {
    val s = vm.settings
    Column(Modifier.fillMaxSize().tvScroll(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingsCaption("Trailers", Modifier.padding(top = 0.dp))
        SettingRow(
            title = "Trailers",
            body = "After a moment on a title, its trailer plays silently behind the header on Home and the details page.",
            value = SettingValue.Toggle(s.trailers),
            onClick = { s.trailers = !s.trailers },
        )
        if (s.trailers) {
            SettingRow(
                title = "Start after",
                body = "How long you rest on a title on Home before its trailer begins.",
                value = SettingValue.Choice(if (s.trailerDelay == 0) "Straight away" else "${s.trailerDelay} seconds"),
                options = listOf(0, 2, 4, 8, 15).map { if (it == 0) "Straight away" else "$it seconds" },
                onSelect = { s.trailerDelay = listOf(0, 2, 4, 8, 15)[it] },
            )
            SettingRow(
                title = "Start after, on details pages",
                body = "How long a details page waits before its trailer begins.",
                value = SettingValue.Choice(if (s.detailTrailerDelay == 0) "Straight away" else "${s.detailTrailerDelay} seconds"),
                options = listOf(0, 2, 4, 6, 8, 15).map { if (it == 0) "Straight away" else "$it seconds" },
                onSelect = { s.detailTrailerDelay = listOf(0, 2, 4, 6, 8, 15)[it] },
            )
            SettingRow(
                title = "Trailer sound",
                body = "Off keeps trailers silent behind the page.",
                value = SettingValue.Toggle(s.trailerSound),
                onClick = { s.trailerSound = !s.trailerSound },
            )
            SettingRow(
                title = "Trailer quality",
                body = "The sharpest picture trailers may use, where this TV can play it smoothly." +
                    if (TrailerDevice.small) " This box has 2 GB of memory or less: if 4K trailers stall, choose 1440p." else "",
                value = SettingValue.Choice(listOf("1080p", "1440p", "4K")[s.trailerQuality.coerceIn(0, 2)]),
                options = listOf("1080p", "1440p", "4K"),
                onSelect = { s.trailerQuality = it },
            )
        }
        SettingsCaption("Sound")
        SettingRow(
            title = "Collection theme music",
            body = "Opening a collection (Harry Potter, Bond…) plays its theme tune softly, when ThemerrDB has one.",
            value = SettingValue.Toggle(s.themeMusic),
            onClick = { s.themeMusic = !s.themeMusic },
        )
        if (s.themeMusic) {
            SettingRow(
                title = "Theme music volume",
                body = "How loud the theme plays behind a collection.",
                value = SettingValue.Choice("${s.themeVolume}%"),
                options = listOf(15, 30, 45, 60).map { "$it%" },
                onSelect = { s.themeVolume = listOf(15, 30, 45, 60)[it] },
            )
        }
        SettingRow(
            title = "Startup sound",
            body = "A short chime as Axon opens.",
            value = SettingValue.Toggle(s.startupSound),
            onClick = { s.startupSound = !s.startupSound },
        )
        Spacer(Modifier.height(20.dp))
    }
}

/** The top of Home and the sidebar. */
@Composable
private fun HeaderAndSidebarRows(s: com.zapp.tv.data.Settings) {
    val look = Look.byId(s.look)
    val heroNow = HeroStyle.byId(s.heroStyle)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingRow(
            title = "Home header",
            body = "How the top of Home looks: the big picture, title and details. Each look has its own; pick one here to mix.",
            value = SettingValue.Choice(heroNow?.label ?: ("Look's own (" + look.defaultHero.label + ")")),
            options = listOf("Look's own (" + look.defaultHero.label + ")") + HeroStyle.values().map { it.label },
            onSelect = { s.heroStyle = if (it == 0) "auto" else HeroStyle.values()[it - 1].id },
        )
        SettingRow(
            title = "Hide sidebar until Left",
            body = "The sidebar stays out of sight and the pages use its room. Press Left at the edge of a page to slide it out. Not used by the Showcase look.",
            value = SettingValue.Toggle(s.hideSidebar),
            onClick = { s.hideSidebar = !s.hideSidebar },
        )
    }
}

/** What's been taken off Continue watching (by you or a Nuvio sync) and Up next, to bring back. */
@Composable
private fun HiddenTitlesGroup(mvm: MediaViewModel) {
    val continueAll by mvm.continueWatching.collectAsState()
    val hidden by androidx.compose.runtime.produceState(emptyList<MediaViewModel.HiddenTitle>(), mvm.upNextVersion, continueAll) { value = mvm.hiddenTitles() }
    SettingsGroup(
        "Hidden from Continue watching and Up next",
        if (hidden.isEmpty()) "Nothing hidden" else "${hidden.size} hidden",
        collapsible = true,
        help = "Titles taken off Continue watching (by you, or by a Nuvio sync) and shows removed from Up next. Choose one to bring it back.",
    ) {
        if (hidden.isEmpty()) {
            Text("Nothing hidden.", color = ZappColors.Dim, fontSize = TextSize.Body, modifier = Modifier.padding(start = 6.dp))
        }
        hidden.forEach { t ->
            SettingRow(title = t.name, body = t.where, value = SettingValue.Choice("Bring back"), onClick = { mvm.restoreHidden(t) })
        }
    }
}

@Composable
private fun HomeLayoutPane(mvm: MediaViewModel) {
    if (mvm.isKids) {
        Column(Modifier.padding(top = 4.dp).widthIn(max = 560.dp)) {
            SettingsCaption("Home")
            Text(
                "A kids profile has its own Home: family films and series up to its age limit, its own Continue watching and library. " +
                    "It can't be rearranged, and it never changes anyone else's Home. Switch to a grown-up profile to change theirs.",
                color = ZappColors.Dim,
                fontSize = TextSize.Body,
                lineHeight = 19.sp,
                modifier = Modifier.padding(start = 6.dp),
            )
            SettingsCaption("Header and sidebar")
            HeaderAndSidebarRows(mvm.settings)
        }
        return
    }
    val addons by mvm.addons.collectAsState()
    val catalogs by androidx.compose.runtime.produceState(emptyList<com.zapp.tv.addons.CatalogRef>(), addons, mvm.top10Version) { value = mvm.catalogs(null) }
    val rows = remember(catalogs, mvm.settings.homeRowsJson) { mvm.homeLayout(catalogs) }
    val continueCount = mvm.continueWatching.collectAsState().value.size

    fun update(newRows: List<HomeRowSetting>) = mvm.saveLayout(newRows)
    var moving by remember { mutableStateOf<String?>(null) }
    var menuFor by remember { mutableStateOf<HomeRowSetting?>(null) }
    var endsFor by remember { mutableStateOf<HomeRowSetting?>(null) }
    var addingList by remember { mutableStateOf(false) }
    if (addingList) {
        AddListPane(mvm, catalogs, rows) { addingList = false }
        return
    }
    var addingTop10 by remember { mutableStateOf(false) }
    if (addingTop10) {
        Top10Pane(mvm) { addingTop10 = false }
        return
    }
    var refocus by remember { mutableStateOf<Pair<String, Int>?>(null) }
    var confirmReset by remember { mutableStateOf(false) }

    TvColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
    ) {
        item(key = "headHead") { SettingsCaption("Header and sidebar", Modifier.padding(top = 0.dp)) }
        item(key = "headRows") { HeaderAndSidebarRows(mvm.settings) }
        item(key = "collections") {
            SettingRow(
                title = "Collections in the sidebar",
                body = if (mvm.tmdb.enabled) "Franchises, studios, decades and themes, on a page of their own."
                else "Needs your TMDB key (Settings, Accounts, TMDB). Then franchises, studios, decades and themes get a page of their own.",
                value = SettingValue.Toggle(mvm.settings.libraryCollections && mvm.tmdb.enabled),
                onClick = { if (mvm.tmdb.enabled) mvm.settings.libraryCollections = !mvm.settings.libraryCollections },
            )
        }
        item(key = "intro") { SettingsCaption("Personal") }
        item(key = "rate") {
            SettingRow(
                title = "Rate films and series",
                body = "Like, love or dislike films and series, from a mix of your library, what you've watched and what's popular. For you, Because you loved and the % match on details pages all come from these.",
                value = SettingValue.Choice("${mvm.ratings.all().size} rated"),
                onClick = { NavShortcuts.rate() },
            )
        }
        item(key = "upNextSoon") {
            val s = mvm.settings
            val labels = listOf("Next 30 days", "Next 6 months", "Off")
            val days = listOf(30, 180, 0)
            SettingRow(
                title = "Coming soon in Up next",
                body = "Episodes that aren't out yet show in Up next, with their date, once they're this close. Anything further away waits until then.",
                value = SettingValue.Choice(labels[days.indexOf(s.upNextSoonDays).coerceAtLeast(0)]),
                options = labels,
                onSelect = { s.upNextSoonDays = days[it] },
            )
        }
        item(key = "hiddenTitles") { HiddenTitlesGroup(mvm) }
        if (mvm.tmdb.enabled && mvm.settings.libraryCollections) {
            item(key = "colShelves") {
                val shelves = mvm.collectionShelfLayout()
                SettingsGroup("Collections layout", "${shelves.count { it.third }} of ${shelves.size} shown", collapsible = true) {
                    shelves.forEachIndexed { i, (id, title, on) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(Modifier.weight(1f)) {
                                SettingRow(title = title, body = if (on) "Shown" else "Hidden", value = SettingValue.Toggle(on), onClick = { mvm.setCollectionShelfShown(id, !on) })
                            }
                            var ends by remember { mutableStateOf(false) }
                            if (i > 0) ZButton("Up", { mvm.moveCollectionShelf(id, -1) }, onLongClick = { ends = true })
                            if (i < shelves.size - 1) ZButton("Down", { mvm.moveCollectionShelf(id, 1) }, onLongClick = { ends = true })
                            if (ends) MoveEndsDialog(title, { mvm.moveCollectionShelf(id, -1000) }, { mvm.moveCollectionShelf(id, 1000) }) { ends = false }
                        }
                    }
                }
            }
        }
        // ---- On Home, in order
        val shown = rows.filter { it.on }
        item(key = "allSizes") {
            val sizes = listOf("Small", "Medium", "Large")
            val posterRows = rows.filter { it.id != CONTINUE_ROW }
            val same = posterRows.map { it.size }.distinct().singleOrNull()
            SettingRow(
                title = "Size of every row",
                body = "Sets the poster size of all your rows at once (Continue watching keeps its own). You can still change one row on its own afterwards.",
                value = SettingValue.Choice(same?.let { sizes[it.coerceIn(0, 2)] } ?: "Mixed"),
                options = sizes,
                onSelect = { next -> update(rows.map { if (it.id == CONTINUE_ROW) it else it.copy(size = next) }) },
            )
        }
        item(key = "gap") {
            val s = mvm.settings
            SettingRow(
                title = "Poster spacing",
                body = "How much space there is between posters in every row.",
                value = SettingValue.Choice(listOf("Tight", "Normal", "Roomy", "Wide")[s.cardGap.coerceIn(0, 3)]),
                options = listOf("Tight", "Normal", "Roomy", "Wide"),
                onSelect = { s.cardGap = it },
            )
        }
        item(key = "top10") {
            val n = mvm.top10Version.let { mvm.top10.rows().size }
            SettingRow(
                title = "Top 10 rows",
                body = "What's most watched on Netflix, Prime Video, Disney+ and others, in your country or any other, as rows on Home. Updated daily.",
                value = SettingValue.Choice(if (n == 0) "Add" else "$n on Home"),
                onClick = { addingTop10 = true },
            )
        }
        item(key = "addList") {
            SettingRow(
                title = "Add a list",
                body = "Search public lists on MDBList and Trakt (and your add-ons' catalogues) and add them to Home as rows.",
                value = SettingValue.Choice("Search"),
                onClick = { addingList = true },
            )
        }
        item(key = "onHead") { LayoutHeading("On Home", "${shown.size} rows  ·  OK for options  ·  hold to move to the top or bottom") }
        items(shown.size, key = { "on:" + shown[it].id }) { i ->
            val r = shown[i]
            // While a row is being moved, the list follows it (with a row or two of room around it).
            val follow = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
            var rowHeight by remember { mutableStateOf(0f) }
            LaunchedEffect(i, moving == r.id) {
                if (moving == r.id && rowHeight > 0f) {
                    follow.bringIntoView(androidx.compose.ui.geometry.Rect(0f, -rowHeight * 1.6f, 1f, rowHeight * 2.6f))
                }
            }
            val reqs = remember { Array(3) { FocusRequester() } }
            // After ↑, ↓ or Hide, focus stays on the same button (of this row, or the next one after Hide).
            LaunchedEffect(refocus) {
                val f = refocus ?: return@LaunchedEffect
                if (f.first != r.id) return@LaunchedEffect
                delay(40)
                reqs[f.second].tryRequest()
                refocus = null
            }
            Row(
                modifier = Modifier
                    .bringIntoViewRequester(follow)
                    .onGloballyPositioned { rowHeight = it.size.height.toFloat() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LayoutRow(
                    r,
                    moving = moving == r.id,
                    pinned = r.id == CONTINUE_ROW,
                    onClick = { if (moving == r.id) moving = null else menuFor = r },
                    onLongClick = if (r.id == CONTINUE_ROW) null else ({ endsFor = r }),
                    onMove = { by -> mvm.moveShownRow(rows, r.id, by) },
                    onDrop = { moving = null },
                    modifier = Modifier.weight(1f),
                )
                if (r.id != CONTINUE_ROW) {
                    MiniButton("↑", reqs[0], onLongClick = { endsFor = r }) {
                        mvm.moveShownRow(rows, r.id, -1)
                        refocus = r.id to 0
                    }
                    MiniButton("↓", reqs[1], onLongClick = { endsFor = r }) {
                        mvm.moveShownRow(rows, r.id, 1)
                        refocus = r.id to 1
                    }
                    MiniButton("Hide", reqs[2], wide = true) {
                        val next = shown.getOrNull(i + 1) ?: shown.getOrNull(i - 1)?.takeIf { it.id != CONTINUE_ROW }
                        mvm.updateRow(rows, r.id) { it.copy(on = false) }
                        refocus = next?.let { it.id to 2 }
                    }
                } else {
                    Spacer(Modifier.width(40.dp * 2 + 64.dp + 12.dp))
                }
            }
        }
        // ---- Not on Home, grouped by where they come from
        val hidden = rows.filter { !it.on }
        if (hidden.isNotEmpty()) {
            item(key = "offHead") { LayoutHeading("Not on Home", "OK to add") }
            hidden.groupBy { it.source.ifBlank { "Other" } }.forEach { (group, list) ->
                item(key = "group:$group") {
                    Text(group.uppercase(), color = ZappColors.Faint, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp, modifier = Modifier.padding(start = 6.dp, top = 6.dp))
                }
                items(list.size, key = { "off:" + list[it].id }) { i ->
                    val r = list[i]
                    LayoutRow(r, moving = false, pinned = false, onClick = { menuFor = r }, onMove = {}, onDrop = {})
                }
            }
        }
        item(key = "reset") {
            Box(Modifier.padding(top = 12.dp)) {
                ZButton("Reset Home to the default", { confirmReset = true }, style = ButtonStyle.Quiet)
            }
        }
    }

    menuFor?.let { r -> LayoutMenu(mvm, rows, r, onMove = { moving = r.id }) { menuFor = null } }
    endsFor?.let { r ->
        MoveEndsDialog(
            r.label,
            onTop = { mvm.moveShownRowTo(rows, r.id, top = true); refocus = r.id to 0 },
            onBottom = { mvm.moveShownRowTo(rows, r.id, top = false); refocus = r.id to 1 },
        ) { endsFor = null }
    }
    if (confirmReset) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { confirmReset = false }) {
            Column(Modifier.wrapFocus().width(420.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Reset Home?", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
                Text("Every row goes back to its usual place, size and name.", color = ZappColors.Dim, fontSize = TextSize.Body)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ZButton("Reset", { mvm.resetLayout(); confirmReset = false }, style = ButtonStyle.Danger)
                    ZButton("Cancel", { confirmReset = false }, style = ButtonStyle.Quiet)
                }
            }
        }
    }
}

@Composable
private fun LayoutHeading(title: String, hint: String) {
    Row(Modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title.uppercase(), fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.3.sp, color = ZappColors.Faint)
        Spacer(Modifier.width(10.dp))
        Text(hint, color = ZappColors.Faint, fontSize = TextSize.Label)
    }
}

/** One slim line per row: its name, where it's from, and its size and shape. Moving: Up/Down move it, OK drops it. */
@Composable
private fun LayoutRow(r: HomeRowSetting, moving: Boolean, pinned: Boolean, onClick: () -> Unit, onMove: (Int) -> Unit, onDrop: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null) {
    val tags = if (!r.on) emptyList() else listOfNotNull(
        listOf("S", "M", "L")[r.size.coerceIn(0, 2)],
        if (r.landscape) "Wide" else "Poster",
        if (r.top10 == true) "Top 10" else null,
    )
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .fillMaxWidth()
            .onPreviewKeyEvent { e ->
                if (!moving || e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    androidx.compose.ui.input.key.Key.DirectionUp -> { onMove(-1); true }
                    androidx.compose.ui.input.key.Key.DirectionDown -> { onMove(1); true }
                    androidx.compose.ui.input.key.Key.Back, androidx.compose.ui.input.key.Key.DirectionLeft, androidx.compose.ui.input.key.Key.DirectionRight -> { onDrop(); true }
                    else -> false
                }
            },
        shape = Shapes.Row,
        focusScale = 1f,
        restColor = if (moving) ZappColors.GlassHigh else Color.Transparent,
    ) { focused ->
        Row(Modifier.heightIn(min = 42.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (moving) {
                ActIcon(Act.UpDown, if (focused) ZappColors.OnFocus else ZappColors.Brand2, 18.dp)
                Spacer(Modifier.width(10.dp))
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(r.label, color = if (focused) ZappColors.OnFocus else ZappColors.Text, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (r.name != null) {
                    Spacer(Modifier.width(6.dp))
                    Text("(${r.title})", color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, fontSize = TextSize.Small, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                if (moving) "Up/Down to move, OK to drop" else if (pinned) "Always first" else r.source,
                color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint,
                fontSize = TextSize.Small,
                maxLines = 1,
            )
            tags.forEach { t ->
                Spacer(Modifier.width(6.dp))
                Text(
                    t,
                    fontSize = TextSize.Label,
                    fontWeight = FontWeight.SemiBold,
                    color = if (focused) ZappColors.OnFocus else ZappColors.Dim,
                    modifier = Modifier
                        .border(1.dp, if (focused) Color(0x55000000) else Color(0x33FFFFFF), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}

/** Search public lists (MDBList, Trakt) and your add-ons' catalogues, and add them to Home. */
@Composable
private fun AddListPane(mvm: MediaViewModel, catalogs: List<com.zapp.tv.addons.CatalogRef>, rows: List<HomeRowSetting>, onDone: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onDone)
    val lists = mvm.publicLists
    var query by remember { mutableStateOf("") }
    // Which sources to search. All of them to start with.
    var picked by remember { mutableStateOf(setOf(com.zapp.tv.data.PublicList.MDBLIST, com.zapp.tv.data.PublicList.TRAKT, "addons")) }
    val all = setOf(com.zapp.tv.data.PublicList.MDBLIST, com.zapp.tv.data.PublicList.TRAKT, "addons")
    var searching by remember { mutableStateOf(false) }
    val found by androidx.compose.runtime.produceState(emptyList<com.zapp.tv.data.PublicList>(), query, picked) {
        if (query.trim().length < 2) {
            value = emptyList()
            return@produceState
        }
        delay(500)
        searching = true
        value = try { lists.search(query, picked) } finally { searching = false }
    }
    val catalogHits = if ("addons" in picked && query.trim().length >= 2) {
        rows.filter { it.id.startsWith("catalog:") && (it.title.contains(query.trim(), ignoreCase = true) || it.source.contains(query.trim(), ignoreCase = true)) }
    } else emptyList()
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(150)
        field.tryRequest()
    }
    val added = rows.filter { it.on }.map { it.id }.toSet()
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Add a list", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (searching) {
                ZappLoader(14.dp)
                Spacer(Modifier.width(12.dp))
            }
            ZButton("Done", onDone, style = ButtonStyle.Primary)
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.widthIn(max = 560.dp)) {
            TvTextField(label = "Search lists", value = query, onValueChange = { query = it }, placeholder = "A24, Christmas, best horror…", last = true, focusRequester = field)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ZButton("All", { picked = all }, style = if (picked == all) ButtonStyle.Primary else ButtonStyle.Secondary)
            listOf(com.zapp.tv.data.PublicList.MDBLIST to "MDBList", com.zapp.tv.data.PublicList.TRAKT to "Trakt", "addons" to "Add-ons").forEach { (k, label) ->
                val on = k in picked && picked != all
                ZButton(label, {
                    // From All, picking one source shows just that; otherwise it adds or removes it.
                    picked = when {
                        picked == all -> setOf(k)
                        k in picked && picked.size > 1 -> picked - k
                        k in picked -> all
                        else -> picked + k
                    }
                }, style = if (on) ButtonStyle.Primary else ButtonStyle.Secondary)
            }
        }
        val notes = buildList {
            if (com.zapp.tv.data.PublicList.MDBLIST in picked && !lists.hasMdbList) add("MDBList needs your MDBList key (Settings, Accounts, MDBList).")
            if (com.zapp.tv.data.PublicList.TRAKT in picked && !lists.hasTrakt) add("Trakt needs a free Trakt Client ID, added from your phone (Accounts, Trakt).")
        }
        notes.forEach { Text(it, color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(start = 6.dp, top = 8.dp)) }
        Spacer(Modifier.height(10.dp))
        TvColumn(Modifier.weight(1f).wrapFocus(), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            if (query.trim().length >= 2 && found.isEmpty() && catalogHits.isEmpty() && !searching) {
                item { Text("No lists found.", color = ZappColors.Dim, fontSize = TextSize.Body, modifier = Modifier.padding(start = 6.dp)) }
            }
            items(catalogHits, key = { "c:" + it.id }) { r ->
                val on = r.id in added
                SettingRow(
                    title = r.title,
                    body = "Add-on  ·  ${r.source}",
                    value = SettingValue.Choice(if (on) "On Home" else "Add"),
                    onClick = { if (!on) mvm.showRow(rows, r.id, atTop = false) },
                )
            }
            items(found, key = { "l:" + it.rowId }) { l ->
                val on = l.rowId in added
                val likes = if (l.likes >= 1000) "%.1fk".format(l.likes / 1000f) else "${l.likes}"
                SettingRow(
                    title = l.name,
                    body = listOfNotNull(l.sourceName, l.owner?.let { "by $it" }, "${l.count} titles", if (l.likes > 0) "$likes likes" else null).joinToString("  ·  "),
                    value = SettingValue.Choice(if (on) "On Home" else "Add"),
                    onClick = {
                        if (!on) mvm.addPublicList(l, catalogs)
                    },
                )
            }
        }
    }
}

/** A small square button beside a row (↑, ↓, Hide). */
@Composable
fun MiniButton(label: String, requester: FocusRequester?, wide: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.height(36.dp).width(if (wide) 64.dp else 40.dp),
        focusRequester = requester,
        shape = RoundedCornerShape(8.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
    ) { focused ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            SymbolIcon(label, if (focused) ZappColors.OnFocus else ZappColors.Text, 18.dp, TextSize.Body, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** OK on a row in Home layout. */
@Composable
private fun LayoutMenu(mvm: MediaViewModel, rows: List<HomeRowSetting>, r: HomeRowSetting, onMove: () -> Unit, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    var renaming by remember { mutableStateOf(false) }
    if (renaming) {
        RenameRowDialog(r, onRename = { n -> mvm.updateRow(rows, r.id, { it.copy(name = n) }) }) {
            renaming = false
            onClose()
        }
        return
    }
    fun change(f: (HomeRowSetting) -> HomeRowSetting) = mvm.updateRow(rows, r.id, f)
    val fixedShape = r.id == CONTINUE_ROW || r.id == NEW_EPISODES_ROW
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.wrapFocus().width(420.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(r.label, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp))
            Text(r.source, color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(start = 10.dp, bottom = 8.dp))
            if (!r.on) {
                MenuItem("↓", "Add to the bottom of Home", first) { mvm.showRow(rows, r.id, atTop = false); onClose() }
                MenuItem("↑", "Add to the top (under Continue watching)", null) { mvm.showRow(rows, r.id, atTop = true); onClose() }
                MenuItem("✎", "Rename", null) { renaming = true }
            } else {
                if (r.id != CONTINUE_ROW) MenuItem("↕", "Move", first) { onMove(); onClose() }
                MenuItem("✎", "Rename", if (r.id == CONTINUE_ROW) first else null) { renaming = true }
                MenuItem("▣", "Size", null, trailing = listOf("Small", "Medium", "Large")[r.size.coerceIn(0, 2)]) { change { it.copy(size = (it.size + 1) % 3) } }
                if (!fixedShape) {
                    MenuItem("▭", "Shape", null, trailing = if (r.landscape) "Wide" else "Poster") { change { it.copy(landscape = !it.landscape) } }
                    MenuItem("#", "Top 10", null, trailing = if (r.top10 == true) "On" else "Off") { change { it.copy(top10 = it.top10 != true) } }
                }
                if (r.id != CONTINUE_ROW) MenuItem("✕", "Remove from Home", null) { change { it.copy(on = false) }; onClose() }
            }
            if (r.id.startsWith("list:")) MenuItem("⌫", "Delete this list", null) { mvm.removePublicList(r.id, rows); onClose() }
        }
    }
}

sealed interface SettingValue {
    data class Toggle(val on: Boolean) : SettingValue
    data class Choice(val label: String) : SettingValue
    data object Action : SettingValue
}

/** What the setting you're on does: shown in one line at the foot of Settings, rather than under every row. */
object SettingsHelp {
    var title by mutableStateOf<String?>(null)
    var body by mutableStateOf("")

    fun show(t: String, b: String) {
        if (title != t) title = t
        if (body != b) body = b
    }

    fun clear() {
        title = null
        body = ""
    }
}

/** True inside Settings, where descriptions go to the foot of the page; elsewhere they sit under the row. */
val LocalHelpAtFoot = androidx.compose.runtime.compositionLocalOf { false }

@Composable
fun SettingRow(
    title: String,
    body: String,
    value: SettingValue,
    onClick: () -> Unit = {},
    focusRequester: FocusRequester? = null,
    /** Every choice there is: OK opens them in a list under the row to pick from. */
    options: List<String>? = null,
    onSelect: ((Int) -> Unit)? = null,
    /** A little box of colour beside each choice (and beside the value): the Cinema colours. */
    swatches: List<Color>? = null,
) {
    val isNew = NewSettings.isNew(title)
    val atFoot = LocalHelpAtFoot.current
    var picking by remember { mutableStateOf(false) }
    val hasList = options != null && onSelect != null && options.size > 1
    if (picking && hasList) {
        ChoiceDropdown(
            options = options!!,
            selected = options.indexOf((value as? SettingValue.Choice)?.label),
            onSelect = { i ->
                picking = false
                onSelect!!(i)
            },
            onClose = { picking = false },
            swatches = swatches,
        )
    }
    FocusSurface(
        onClick = { if (hasList) picking = true else onClick() },
        modifier = Modifier
            .fillMaxWidth()
            .drawBehind {
                // A hairline between rows.
                val y = size.height + 1.dp.toPx()
                drawLine(Color(0x12FFFFFF), androidx.compose.ui.geometry.Offset(14.dp.toPx(), y), androidx.compose.ui.geometry.Offset(size.width - 14.dp.toPx(), y), 1f)
            },
        focusRequester = focusRequester,
        // Seen once you move off it (so the dot is there while you read it).
        onFocusChange = { if (!it && isNew) NewSettings.markSeen(title) },
        shape = Shapes.Row,
        focusScale = 1f,
    ) { focused ->
        if (focused && atFoot) androidx.compose.runtime.SideEffect { SettingsHelp.show(title, body) }
        Row(
            Modifier
                .heightIn(min = 46.dp)
                .padding(horizontal = 16.dp, vertical = if (atFoot) 10.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, color = if (focused) ZappColors.OnFocus else ZappColors.Text, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    if (isNew) {
                        Spacer(Modifier.width(8.dp))
                        NewDot()
                    }
                }
                if (!atFoot && body.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(body, color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim, fontSize = TextSize.Small, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.width(16.dp))
            when (value) {
                is SettingValue.Toggle -> Switch(value.on, focused)
                is SettingValue.Choice -> Row(verticalAlignment = Alignment.CenterVertically) {
                    // A changed value slides in from below as the old one goes.
                    androidx.compose.animation.AnimatedContent(
                        targetState = value.label,
                        transitionSpec = {
                            (androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(130)) { it / 2 } + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(130))) togetherWith
                                (androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(130)) { -it / 2 } + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)))
                        },
                        label = "choice",
                    ) { label ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val swatch = swatches?.getOrNull(options?.indexOf(label) ?: -1)
                            if (swatch != null) {
                                Swatch(swatch, focused)
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(
                                label,
                                color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim,
                                fontSize = TextSize.Body,
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    ChevronGlyph(if (focused) ZappColors.OnFocusDim else ZappColors.Faint, 9.dp, down = false)
                }
                SettingValue.Action -> ChevronGlyph(if (focused) ZappColors.OnFocusDim else ZappColors.Faint, 10.dp, down = false)
            }
        }
    }
}

/** A little rounded box of one colour, with a hairline edge so light colours show on a light row. */
@Composable
private fun Swatch(color: Color, focused: Boolean) {
    Box(
        Modifier
            .size(width = 22.dp, height = 16.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(color)
            .border(1.dp, if (focused) Color(0x33000000) else Color(0x26FFFFFF), RoundedCornerShape(4.dp)),
    )
}

@Composable
private fun Switch(checked: Boolean, focused: Boolean) {
    // Small and quiet: a coloured track with a white knob when on, a faint empty track when off.
    val knobX by androidx.compose.animation.core.animateDpAsState(if (checked) 13.dp else 0.dp, androidx.compose.animation.core.tween(160), label = "knob")
    Box(
        Modifier
            .width(30.dp)
            .height(17.dp)
            .clip(Shapes.Pill)
            .background(
                if (checked) Brush.horizontalGradient(listOf(ZappColors.Brand1, ZappColors.Brand2))
                else Brush.horizontalGradient(listOf(if (focused) Color(0x26000000) else Color(0x24FFFFFF), if (focused) Color(0x26000000) else Color(0x24FFFFFF))),
            )
            .padding(3.dp),
    ) {
        Box(
            Modifier
                .graphicsLayer { translationX = knobX.toPx() }
                .size(11.dp)
                .clip(Shapes.Pill)
                .background(
                    when {
                        checked -> Color.White
                        focused -> Color(0x80000000)
                        else -> Color(0xFF9CA0B2)
                    },
                ),
        )
    }
}

/**
 * A set of settings under a heading. [collapsible] makes the heading a row that opens and closes
 * them (for long blocks such as accounts); otherwise it's a small capitals caption, always open.
 */
@Composable
fun SettingsGroup(title: String, summary: String, startOpen: Boolean = false, collapsible: Boolean = true, help: String = summary, /** Told apart from another section's group of the same name. */ id: String = title, content: @Composable () -> Unit) {
    // Every group folds away, and starts folded. Which ones you opened is kept while Axon runs, so
    // Settings looks the same when you come back to it.
    val open = SettingsFolds.isOpen(id)
    val turn by androidx.compose.animation.core.animateFloatAsState(if (open) 90f else 0f, androidx.compose.animation.core.tween(130, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "chevron")
    val atFoot = LocalHelpAtFoot.current
    // Opened: once it has slid open, scroll so as much of it as fits is in view.
    val bring = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    var opened by remember { mutableIntStateOf(0) }
    LaunchedEffect(opened) {
        if (opened == 0) return@LaunchedEffect
        delay(280)
        runCatching { bring.bringIntoView() }
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 2.dp)
            .bringIntoViewRequester(bring),
    ) {
        FocusSurface(
            onClick = {
                SettingsFolds.toggle(id)
                if (!open) opened++
            },
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    val y = size.height + 1.dp.toPx()
                    drawLine(Color(0x12FFFFFF), androidx.compose.ui.geometry.Offset(14.dp.toPx(), y), androidx.compose.ui.geometry.Offset(size.width - 14.dp.toPx(), y), 1f)
                },
            onFocusChange = { if (!it) NewSettings.markSeen("group:$id") },
            shape = Shapes.Row,
            focusScale = 1f,
        ) { focused ->
            if (focused && atFoot) androidx.compose.runtime.SideEffect { SettingsHelp.show(title, help.ifBlank { summary }) }
            Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                val cinema = LookState.look == Look.Cinema
                Text(
                    if (cinema) title.uppercase() else title,
                    fontSize = if (cinema) TextSize.Label else TextSize.Body,
                    fontWeight = if (LookState.look == Look.Bold) FontWeight.Bold else FontWeight.SemiBold,
                    letterSpacing = if (cinema) 1.2.sp else androidx.compose.ui.unit.TextUnit.Unspecified,
                    color = if (focused) ZappColors.OnFocus else ZappColors.Text,
                )
                val dot by androidx.compose.animation.core.animateFloatAsState(if (NewSettings.groupHasNew(id)) 1f else 0f, androidx.compose.animation.core.tween(300), label = "newDot")
                if (dot > 0f) {
                    Spacer(Modifier.width(8.dp))
                    NewDot(Modifier.graphicsLayer { alpha = dot; scaleX = dot; scaleY = dot })
                }
                Spacer(Modifier.width(16.dp))
                // The summary fades out while open (the rows say it all) and back when folded.
                val summaryAlpha by androidx.compose.animation.core.animateFloatAsState(if (open) 0f else 1f, androidx.compose.animation.core.tween(130), label = "summary")
                androidx.compose.animation.AnimatedContent(
                    targetState = summary,
                    transitionSpec = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(130)) togetherWith androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(160)) },
                    modifier = Modifier.weight(1f).graphicsLayer { alpha = summaryAlpha },
                    label = "summaryText",
                ) { text ->
                    Text(
                        text,
                        fontSize = TextSize.Small,
                        color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Box(Modifier.graphicsLayer { rotationZ = turn }) {
                    ChevronGlyph(if (focused) ZappColors.OnFocusDim else ZappColors.Faint, 10.dp, down = false)
                }
            }
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = open,
            enter = androidx.compose.animation.expandVertically(androidx.compose.animation.core.tween(130, easing = androidx.compose.animation.core.FastOutSlowInEasing), expandFrom = Alignment.Top) +
                androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(130)),
            exit = androidx.compose.animation.shrinkVertically(androidx.compose.animation.core.tween(130, easing = androidx.compose.animation.core.FastOutSlowInEasing), shrinkTowards = Alignment.Top) +
                androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(140)),
        ) {
            Column(
                Modifier.padding(start = 12.dp, top = 4.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) { content() }
        }
    }
}

/** Which Settings groups are open (all folded to start with), kept while Axon runs. */
object SettingsFolds {
    private val open = androidx.compose.runtime.mutableStateMapOf<String, Boolean>()
    fun isOpen(title: String) = open[title] == true
    fun toggle(title: String) { open[title] = !isOpen(title) }
    /** Everything folded again (screen tests). */
    fun closeAll() = open.clear()
}

/** Small capitals over a set of rows. */
@Composable
fun SettingsCaption(title: String, modifier: Modifier = Modifier) {
    Text(
        title.uppercase(),
        fontSize = TextSize.Label,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.3.sp,
        color = ZappColors.Faint,
        modifier = modifier.padding(start = 16.dp, top = 20.dp, bottom = 6.dp),
    )
}

/** The foot of Settings: what the setting you're on does. */
@Composable
private fun HelpFoot() {
    val t = SettingsHelp.title
    Box(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .drawBehind { drawLine(Color(0x14FFFFFF), androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), 1f) }
            .padding(top = 12.dp),
    ) {
        androidx.compose.animation.AnimatedContent(
            targetState = t to SettingsHelp.body,
            transitionSpec = { androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(130)) togetherWith androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120)) },
            label = "help",
        ) { (title, body) ->
            if (title != null && body.isNotBlank()) {
                Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        pushStyle(androidx.compose.ui.text.SpanStyle(color = ZappColors.Text, fontWeight = FontWeight.Medium))
                        append(title)
                        pop()
                        append("   ")
                        append(body)
                    },
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                    lineHeight = 17.sp,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A small line icon for each Settings section. */
@Composable
private fun SectionIcon(section: SettingsSection, color: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
        val u = size.width / 24f
        val st = androidx.compose.ui.graphics.drawscope.Stroke(1.7f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        fun o(x: Float, y: Float) = androidx.compose.ui.geometry.Offset(x * u, y * u)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, o(x1, y1), o(x2, y2), st.width, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) = drawRoundRect(color, o(x, y), androidx.compose.ui.geometry.Size(w * u, h * u), androidx.compose.ui.geometry.CornerRadius(r * u), style = st)
        fun circle(x: Float, y: Float, r: Float) = drawCircle(color, r * u, o(x, y), style = st)
        fun path(vararg p: Pair<Float, Float>, close: Boolean = false) = drawPath(
            androidx.compose.ui.graphics.Path().apply {
                moveTo(p[0].first * u, p[0].second * u)
                p.drop(1).forEach { lineTo(it.first * u, it.second * u) }
                if (close) close()
            },
            color, style = st,
        )
        when (section) {
            SettingsSection.Addons -> { rect(4f, 4f, 7f, 7f, 1.5f); rect(13f, 4f, 7f, 7f, 1.5f); rect(4f, 13f, 7f, 7f, 1.5f); line(16.5f, 13.5f, 16.5f, 19.5f); line(13.5f, 16.5f, 19.5f, 16.5f) }
            SettingsSection.Accounts -> { circle(12f, 8f, 4f); path(4f to 21f, 7f to 16.5f, 12f to 15f, 17f to 16.5f, 20f to 21f) }
            SettingsSection.HomeLayout -> { rect(3f, 4f, 18f, 6f, 2f); rect(3f, 14f, 18f, 6f, 2f) }
            SettingsSection.Appearance -> { circle(12f, 12f, 9f); drawArc(color, 90f, 180f, true, o(3f, 3f), androidx.compose.ui.geometry.Size(18f * u, 18f * u)) }
            SettingsSection.Trailers -> { rect(3f, 5f, 18f, 14f, 2f); path(10f to 9f, 15f to 12f, 10f to 15f, close = true) }
            SettingsSection.Music -> { circle(7f, 18f, 3f); circle(17f, 16f, 3f); path(10f to 18f, 10f to 6f, 20f to 4f, 20f to 16f) }
            SettingsSection.Playback -> path(7f to 5f, 19f to 12f, 7f to 19f, close = true)
            SettingsSection.Live -> { rect(3f, 7f, 18f, 13f, 2f); path(8f to 3f, 12f to 7f, 16f to 3f) }
            SettingsSection.Profiles -> { circle(9f, 9f, 3.5f); circle(17f, 10f, 2.5f); path(3f to 20f, 5.5f to 16f, 9f to 15f, 12.5f to 16f, 15f to 20f); path(15.5f to 15.2f, 17f to 15f, 19.5f to 16f, 21f to 19f) }
            SettingsSection.Backup -> { path(4f to 13f, 4f to 19f, 20f to 19f, 20f to 13f); line(12f, 4f, 12f, 14f); path(8f to 10f, 12f to 14f, 16f to 10f) }
            SettingsSection.About -> { circle(12f, 12f, 9f); line(12f, 11f, 12f, 17f); drawCircle(color, 1.1f * u, o(12f, 7.6f)) }
            SettingsSection.Phone -> { rect(7f, 3f, 10f, 18f, 2.5f); line(11f, 18f, 13f, 18f) }
        }
    }
}

/** The one place with the phone code: everything you can type on your phone instead of the remote. */
@Composable
internal fun PhoneSetupPane(vm: AppViewModel, tab: String?) {
    Row(Modifier.fillMaxSize().tvScroll()) {
        Panel {
            PhoneSetupCard(vm, qrSize = 200, modifier = Modifier.padding(24.dp).width(230.dp), tab = tab)
        }
        Spacer(Modifier.width(28.dp))
        Column(Modifier.weight(1f).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Set up from your phone", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            Text(
                "Scan the code with your phone's camera (same Wi-Fi as the TV). Typing there is much quicker than the remote, and everything appears here straight away.",
                color = ZappColors.Dim,
                fontSize = TextSize.Small,
                lineHeight = 18.sp,
            )
            listOf(
                "Playlist" to "Xtream logins and M3U links, with a TV guide link",
                "Add-on" to "Stremio add-ons by their install link",
                "Accounts" to "Stremio and Nuvio sign-in, the Simkl app ID, TMDB, MDBList, Premiumize and TorBox keys",
                "Backup" to "Download a backup of this TV to your phone, or restore one from it",
                "Help" to "The crash report, to copy into your chat about the app",
            ).forEach { (t, b) ->
                Row {
                    Box(
                        Modifier
                            .padding(top = 6.dp)
                            .size(6.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(Brush.linearGradient(listOf(ZappColors.Brand1, ZappColors.Brand2))),
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(t, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                        Text(b, color = ZappColors.Dim, fontSize = TextSize.Small)
                    }
                }
            }
        }
    }
}

/** Settings, Playback: the format check, what it suggests, and what this box plays. */
@Composable
private fun FormatCheckSettings(vm: AppViewModel) {
    val s = vm.settings
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val result = com.zapp.tv.data.FormatCheck.last.value
    val fc0 = com.zapp.tv.data.FormatCheck
    var checking by remember { mutableStateOf(false) }
    val check = {
        if (!checking) {
            checking = true
            scope.launch {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    runCatching { com.zapp.tv.data.FormatCheck.run(context.applicationContext, full = true) }
                }
                checking = false
            }
        }
    }
    SettingsGroup("Format check", result?.let { r -> "${fc0.probes.count { r.plays(it.id) }} of ${fc0.probes.size} video formats play" + com.zapp.tv.data.FormatCheck.suggestions(r, s).size.let { n -> if (n > 0) ", $n suggested change" + (if (n > 1) "s" else "") else "" } } ?: "Not checked yet") {
        SettingRow(
            title = "Check this box",
            body = "Tests which picture and sound formats this box and your TV really play, by opening the box's own decoders with each one. Takes a few seconds." +
                (result?.let { " Last checked " + java.text.SimpleDateFormat("d MMM", java.util.Locale.UK).format(java.util.Date(it.at)) + if (it.full) "." else " (quick check)." } ?: ""),
            value = if (checking) SettingValue.Choice("Checking…") else if (result?.full == true) SettingValue.Choice("Check again") else SettingValue.Action,
            onClick = check,
        )
        if (result != null) {
            val tips = com.zapp.tv.data.FormatCheck.suggestions(result, s)
            if (tips.isEmpty()) {
                SettingRow(
                    title = "Your settings suit this box",
                    body = "Quality limit, HDR and frame rate matching are already right for what this box and screen can do.",
                    value = SettingValue.Choice("✓"),
                    onClick = {},
                )
            } else {
                tips.forEach { t ->
                    SettingRow(
                        title = "Suggested: ${t.title}",
                        body = "${t.why} Now ${t.now}. Press OK to change it.",
                        value = SettingValue.Choice(t.to),
                        onClick = { t.apply(s) },
                    )
                }
                if (tips.size > 1) {
                    SettingRow(
                        title = "Use all suggestions",
                        body = tips.joinToString("; ") { "${it.title}: ${it.to}" } + ".",
                        value = SettingValue.Action,
                        onClick = { tips.forEach { it.apply(s) } },
                    )
                }
            }
        }
    }
    if (result != null) {
        val fc = com.zapp.tv.data.FormatCheck
        val playing = fc.probes.count { result.plays(it.id) }
        SettingsGroup("What this box plays", "$playing of ${fc.probes.size} video formats", collapsible = true) {
            val screen = buildList {
                if (result.screenHeight > 0) add(if (result.screen4k) "4K" else "${result.screenHeight}p")
                add(if (result.hdr.isEmpty()) "No HDR" else result.hdr.joinToString(" · "))
                if (result.refreshRates.isNotEmpty()) add(result.refreshRates.map { fc.formatRate(it) }.distinct().joinToString("/") + " Hz")
            }
            SettingRow(
                title = "Your screen",
                body = "What the TV reports over HDMI: its biggest picture, HDR types and refresh rates.",
                value = SettingValue.Choice(screen.joinToString(", ")),
                onClick = {},
            )
            fc.probes.forEach { p ->
                val level = result.level(p.id)
                SettingRow(
                    title = p.label,
                    body = when (level) {
                        com.zapp.tv.data.FormatCheck.Level.Yes -> "This box's hardware decoder plays it" + (result.hardware[p.id]?.let { " ($it)." } ?: ".")
                        com.zapp.tv.data.FormatCheck.Level.Software -> "Only a software decoder: smaller files are fine, big ones may stutter."
                        com.zapp.tv.data.FormatCheck.Level.Listed -> "The box lists a decoder for it, but it wouldn't open just now. Check again with nothing else playing."
                        com.zapp.tv.data.FormatCheck.Level.No -> "No decoder on this box takes it. Sources in this format go last."
                    },
                    value = SettingValue.Choice(level.label),
                    onClick = {},
                )
            }
            fc.sounds.forEach { a ->
                val pass = result.passthrough[a.id] == true
                SettingRow(
                    title = a.label,
                    body = if (pass) "Sent to your TV or receiver as it is, for full surround." else "Your TV or receiver doesn't take it as it is, so Axon decodes it on the box instead.",
                    value = SettingValue.Choice(if (pass) "Sent as is" else "Decoded by Axon"),
                    onClick = {},
                )
            }
        }
    }
}

/**
 * Settings, Home, Top 10 rows: pick a country, then a service's films or series (or both), and
 * each becomes a Home row with Axon's own Top 10 look. Move them in Home's list like any row.
 */
@Composable
internal fun Top10Pane(mvm: MediaViewModel, onDone: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onDone)
    val t = mvm.top10
    var country by remember { mutableStateOf(t.rows().lastOrNull()?.country ?: "united-kingdom") }
    var kinds by remember { mutableIntStateOf(0) } // 0 films and series, 1 films, 2 series
    var choosingCountry by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    LaunchedEffect(choosingCountry) {
        delay(150)
        first.tryRequest()
    }
    val version = mvm.top10Version
    val mine = remember(version) { t.rowsInOrder() }
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (choosingCountry) "Choose a country" else "Top 10 rows", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            ZButton(if (choosingCountry) "Back" else "Done", { if (choosingCountry) choosingCountry = false else onDone() }, style = ButtonStyle.Primary)
        }
        Spacer(Modifier.height(10.dp))
        if (choosingCountry) {
            TvColumn(Modifier.weight(1f).wrapFocus(), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
                items(t.countries, key = { it.id }) { c ->
                    SettingRow(
                        title = c.name,
                        body = "${t.services(c.id).size} services with Top 10s",
                        value = SettingValue.Choice(if (c.id == country) "✓" else ""),
                        onClick = { country = c.id; choosingCountry = false },
                        focusRequester = if (c.id == country) first else null,
                    )
                }
            }
            return@Column
        }
        TvColumn(Modifier.weight(1f).wrapFocus(), verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
            item(key = "country") {
                SettingRow(
                    title = "Country",
                    body = "Whose charts to show. Each service's Top 10 is for that country.",
                    value = SettingValue.Choice(t.country(country)?.name ?: country),
                    onClick = { choosingCountry = true },
                    focusRequester = first,
                )
            }
            item(key = "kinds") {
                SettingRow(
                    title = "Add",
                    body = "Films and series are separate rows. Choosing both adds two rows.",
                    value = SettingValue.Choice(listOf("Films and series", "Films", "Series")[kinds]),
                    options = listOf("Films and series", "Films", "Series"),
                    onSelect = { kinds = it },
                )
            }
            item(key = "svcHead") { SettingsCaption("Services in ${t.country(country)?.name ?: country}") }
            items(t.services(country), key = { "s:" + it.first.id }) { (svc, has) ->
                val wanted = buildList {
                    if (kinds != 2 && 'm' in has) add(com.zapp.tv.data.Top10.Row(country, svc.id, "movie"))
                    if (kinds != 1 && 's' in has) add(com.zapp.tv.data.Top10.Row(country, svc.id, "series"))
                }
                val already = wanted.isNotEmpty() && wanted.all { it in mine }
                SettingRow(
                    title = svc.name,
                    body = when (has) { "m" -> "Films only"; "s" -> "Series only"; else -> "Films and series" },
                    value = SettingValue.Choice(if (already) "On Home" else if (wanted.isEmpty()) "Not available" else "Add"),
                    onClick = { if (!already && wanted.isNotEmpty()) mvm.addTop10(wanted) },
                )
            }
            if (mine.isNotEmpty()) {
                item(key = "mineHead") { SettingsCaption("Your Top 10 rows") }
                items(mine, key = { "r:" + it.id }) { r ->
                    SettingRow(
                        title = t.title(r),
                        body = "OK removes it from Home. Move it among your other rows in Home's list.",
                        value = SettingValue.Choice("Remove"),
                        onClick = { mvm.removeTop10(r) },
                    )
                }
            }
            item(key = "credit") {
                Text(
                    "Charts from FlixPatrol's daily Top 10s (copied by the fp-crawler project) and JustWatch, in the way Ranked Poster finds them. A row shows what's charting there, not what you can watch in your country.",
                    color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(start = 6.dp, top = 14.dp, end = 20.dp),
                )
            }
        }
    }
}

/** Settings, Playback: when Next episode appears on episodes with no known credits. */
val NEXT_AT_LABELS = listOf("When it ends", "At 97%", "At 98%", "At 99%", "1 min before the end", "2 min before the end", "3 min before the end")


/** A result too long for the help line (the trailer test): all of it, each part on its own line. */
@Composable
internal fun TextResultDialog(title: String, text: String, onClose: () -> Unit) {
    val close = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        close.tryRequest()
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus().width(760.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(horizontal = 28.dp, vertical = 24.dp),
        ) {
            Text(title, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))
            text.split("\n").forEach { part ->
                val label = part.substringBefore(": ", "")
                val rest = if (label.isEmpty()) part else part.substringAfter(": ")
                if (label.isNotEmpty()) Text(label, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                Text(rest, color = ZappColors.Dim, fontSize = TextSize.Small)
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(6.dp))
            ZButton("Close", onClose, style = ButtonStyle.Primary, focusRequester = close)
        }
    }
}


/**
 * A setting's choices in a list just under (or, near the bottom of the screen, just over) its row,
 * on the right where its value is. The current one is ticked and focused; OK picks, Back closes.
 */
@Composable
internal fun ChoiceDropdown(options: List<String>, selected: Int, onSelect: (Int) -> Unit, onClose: () -> Unit, swatches: List<Color>? = null, alignStart: Boolean = false) {
    val requesters = remember(options) { options.map { FocusRequester() } }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (selected - 2).coerceAtLeast(0))
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        requesters.getOrNull(selected.coerceAtLeast(0))?.tryRequest()
    }
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 6.dp.roundToPx() }
    val position = remember(gap, alignStart) {
        object : androidx.compose.ui.window.PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: androidx.compose.ui.unit.IntRect,
                windowSize: androidx.compose.ui.unit.IntSize,
                layoutDirection: androidx.compose.ui.unit.LayoutDirection,
                popupContentSize: androidx.compose.ui.unit.IntSize,
            ): androidx.compose.ui.unit.IntOffset {
                val x = (if (alignStart) anchorBounds.left else anchorBounds.right - popupContentSize.width).coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
                val below = anchorBounds.bottom + gap
                val y = if (below + popupContentSize.height <= windowSize.height) below
                else (anchorBounds.top - gap - popupContentSize.height).coerceAtLeast(0)
                return androidx.compose.ui.unit.IntOffset(x, y)
            }
        }
    }
    androidx.compose.ui.window.Popup(
        popupPositionProvider = position,
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
    ) {
        TvColumn(
            state = listState,
            modifier = Modifier
                .wrapFocus()
                .width(300.dp)
                .heightIn(max = 340.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            items(options.size) { i ->
                FocusSurface(
                    onClick = { onSelect(i) },
                    modifier = Modifier.fillMaxWidth(),
                    focusRequester = requesters[i],
                    shape = RoundedCornerShape(10.dp),
                    focusScale = 1f,
                ) { focused ->
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        swatches?.getOrNull(i)?.let {
                            Swatch(it, focused)
                            Spacer(Modifier.width(12.dp))
                        }
                        Text(
                            options[i],
                            fontSize = TextSize.Body,
                            fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (focused) ZappColors.OnFocus else ZappColors.Text,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        Box(Modifier.size(18.dp)) { if (i == selected) ActIcon(Act.Check, if (focused) ZappColors.OnFocusDim else ZappColors.Brand1, 18.dp) }
                    }
                }
            }
        }
    }
}
