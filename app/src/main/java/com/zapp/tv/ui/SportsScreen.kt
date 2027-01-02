package com.zapp.tv.ui

import coil3.toBitmap

import coil3.request.allowHardware

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.zapp.tv.data.Channel
import com.zapp.tv.data.ProgrammeHit
import com.zapp.tv.data.WhereOn
import com.zapp.tv.data.SportEvent
import com.zapp.tv.data.SportReplay
import com.zapp.tv.data.SportTeam
import kotlinx.coroutines.launch

/**
 * Sports: the teams you follow, their matches live now, coming up and just played. Each match is
 * found in your TV guide; OK plays the channel it's on.
 */
@Composable
fun SportsScreen(vm: AppViewModel, focusTick: Int, showHeader: Boolean = true, onReplay: (Channel, com.zapp.tv.data.Programme) -> Unit = { _, _ -> }, onPlay: (Channel) -> Unit) {
    LaunchedEffect(Unit) {
        vm.refreshSports()
        vm.refreshHighlights()
    }
    val scope = rememberCoroutineScope()
    val now = rememberNow(30_000)
    val timeFormat = rememberTimeFormat()
    var managing by remember { mutableStateOf(false) }
    var choose by remember { mutableStateOf<Pair<SportEvent, List<ProgrammeHit>>?>(null) }
    var again by remember { mutableStateOf<Pair<SportEvent, List<SportReplay>>?>(null) }
    val first = remember { FocusRequester() }
    var handled by remember { mutableIntStateOf(focusTick) }
    LaunchedEffect(focusTick, vm.fixtures.isEmpty(), vm.fights.isEmpty()) {
        if (focusTick != handled || true) {
            handled = focusTick
            kotlinx.coroutines.delay(120)
            first.tryRequest()
        }
    }

    var leagues by remember { mutableStateOf(false) }
    var services by remember { mutableStateOf(false) }
    // Which sport's tab is picked (kept while you look at Leagues or Your teams and come back).
    var sport by remember { mutableStateOf("all") }
    var fullTable by remember { mutableStateOf<com.zapp.tv.data.LeagueTable?>(null) }

    // Live scores: while this page is open and something is on, refresh once a minute (not while
    // a channel or film covers it).
    val hiddenNow by androidx.compose.runtime.rememberUpdatedState(LocalOutOfSight.current)
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000)
            if (hiddenNow) continue
            val n = System.currentTimeMillis()
            if (vm.fixtures.any { it.liveAt(n) || (it.start in n..(n + 5 * 60_000L)) }) vm.refreshLiveScores()
            if (vm.fights.any { it.liveAt(n) }) vm.refreshLiveFights()
        }
    }

    fun replay(r: SportReplay) = scope.launch {
        val c = vm.replayChannel(r)
        if (c == null) vm.showToast("${r.show.channelName} doesn't have that any more") else onReplay(c, r.programme())
    }

    fun watch(e: SportEvent) = scope.launch {
        // Over: its highlights or the whole of it, from catch-up.
        if (e.finished && !e.liveAt(now)) {
            val found = vm.replaysOf(e)
            when (found.size) {
                0 -> vm.showToast(vm.noReplay(e))
                1 -> {
                    vm.showToast(if (found[0].highlights) "Highlights, from ${found[0].show.channelName}" else "The whole ${if (e.fight) "event" else "match"}, from ${found[0].show.channelName}")
                    replay(found[0])
                }
                else -> again = e to found
            }
            return@launch
        }
        val hits = vm.channelsFor(e)
        when {
            hits.isEmpty() -> vm.showToast(whereToast(e, vm.whereOn(e), now, timeFormat) ?: if (e.start > now) "${e.title} isn't in your TV guide yet" else "Couldn't find ${e.title} in your TV guide")
            hits.size == 1 -> playHit(vm, hits[0], now, onPlay)
            else -> choose = e to hits
        }
    }

    if (managing) {
        ManageTeams(vm) { managing = false }
        return
    }
    if (leagues) {
        ManageLeagues(vm) { leagues = false }
        return
    }
    if (services) {
        ManageServices(vm) { services = false }
        return
    }
    fullTable?.let { t ->
        FullTable(t) { fullTable = null }
        return
    }

    val teams = vm.followedTeams
    val followedLeagues = vm.followedLeagues
    val allFixtures = vm.fixtures
    val allFights = vm.fights
    // The sports you follow, as tabs along the top (only worth having when it's more than one).
    val hasFootball = teams.isNotEmpty() || followedLeagues.isNotEmpty()
    val tabs = remember(hasFootball, vm.followedFights) {
        buildList {
            if (hasFootball) add("football" to "Football")
            com.zapp.tv.data.Sports.FIGHT_SPORTS.filter { it.id in vm.followedFights }.forEach { add(it.id to it.name) }
        }
    }
    val sportNow = if (tabs.size > 1 && tabs.any { it.first == sport }) sport else "all"
    val all: List<SportEvent> = if (sportNow == "all" || sportNow == "football") allFixtures else emptyList()
    val fights: List<SportEvent> = when (sportNow) {
        "all" -> allFights
        "football" -> emptyList()
        else -> {
            val name = com.zapp.tv.data.Sports.FIGHT_SPORTS.firstOrNull { it.id == sportNow }?.name
            allFights.filter { it.league.equals(name, ignoreCase = true) }
        }
    }
    // Everything on now is a slide in the big panel (Left and Right move between them); with nothing
    // on, it shows the next big match. Fight nights are only there when they're on one of your channels
    // (there are often several boxing cards on at once); the rest stay in the Fights rows.
    val liveFights = remember(fights, now / 60_000) { fights.filter { it.liveAt(now) && !it.off } }
    val fightsOnAir by produceState<List<SportEvent>>(emptyList(), liveFights.map { it.id }) {
        value = liveFights.sortedBy { if (it.league == "UFC") 0 else 1 }.filter { vm.channelsFor(it).isNotEmpty() }
    }
    val slides = remember(all, now / 60_000, teams, fightsOnAir, liveFights) {
        heroSlides(all.filterNot { it.off }, teams, now, fightsOnAir.filter { f -> liveFights.any { it.id == f.id } })
    }
    val replays = remember(vm.highlights, sportNow) { vm.highlights.filter { sportNow == "all" || it.sport == sportNow } }
    val replayable = remember(vm.highlights) { vm.highlights.mapNotNullTo(HashSet()) { it.event?.id } }
    val slideIds = remember(slides) { slides.map { it.id }.toSet() }
    val groups = remember(all, now / 60_000) { dayGroups(all.filterNot { it.off }, now) }
    val fightRows = remember(fights, now / 60_000, slideIds) { fightGroups(fights.filterNot { it.off }, now, slideIds) }
    val firstId = if (slides.isNotEmpty()) null else (groups.firstOrNull() ?: fightRows.firstOrNull())?.second?.firstOrNull()?.id
    val tables = if (sportNow == "all" || sportNow == "football") vm.leagueTables else emptyList()
    val nothingFollowed = teams.isEmpty() && followedLeagues.isEmpty() && vm.followedFights.isEmpty()
    val leagueNames = followedLeagues.mapNotNull { c -> com.zapp.tv.data.FootballData.COMPETITIONS.firstOrNull { it.code == c }?.name } +
        com.zapp.tv.data.Sports.FIGHT_SPORTS.filter { it.id in vm.followedFights }.map { it.name }

    // Under what's on today, above the days to come.
    fun androidx.compose.foundation.lazy.LazyListScope.highlightsRow() {
        if (replays.isEmpty()) return
        item(key = "highlights") {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionLabel("HIGHLIGHTS")
                    Spacer(Modifier.width(10.dp))
                    Text("from your catch-up channels", color = ZappColors.Faint, fontSize = TextSize.Tag, modifier = Modifier.padding(bottom = 10.dp))
                }
                val memory = rememberFocusMemory(startAtFirst = true)
                TvRow(Modifier.restoreFocus(memory), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(replays, key = { it.key }) { r ->
                        ReplayCard(r, now, SportsCardWidth, Modifier.rememberFocus(memory, r.key)) { replay(r) }
                    }
                }
            }
        }
    }
    val today = groups.firstOrNull()?.first == "Today"

    TvColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        contentPadding = PaddingValues(start = if (showHeader) 40.dp else 28.dp, end = 40.dp, top = if (showHeader) 28.dp else 8.dp, bottom = 40.dp),
    ) {
        item(key = "head") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (showHeader) Text("Sports", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold)
                    if (tabs.size > 1) {
                        // Pick a sport: everything below (the big panel, the days, the fights, the tables) follows it.
                        Segmented(listOf("all" to "All") + tabs, sportNow) { sport = it }
                    } else {
                        Text(
                            if (nothingFollowed) "Follow leagues, teams, UFC or boxing to see what's on, and play it on the channel it's on." else (leagueNames + teams.map { it.name }).joinToString("  ·  "),
                            color = ZappColors.Dim,
                            fontSize = TextSize.Small,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (vm.fixturesLoading) {
                    ZappLoader(14.dp)
                    Spacer(Modifier.width(12.dp))
                }
                ZButton("Leagues", { leagues = true }, style = if (nothingFollowed) ButtonStyle.Primary else ButtonStyle.Secondary, focusRequester = if (firstId == null && slides.isEmpty()) first else null)
                Spacer(Modifier.width(10.dp))
                ZButton(if (teams.isEmpty()) "Follow a team" else "Your teams", { managing = true }, style = ButtonStyle.Secondary)
                if (!nothingFollowed) {
                    Spacer(Modifier.width(10.dp))
                    ZButton("Your services", { services = true }, style = ButtonStyle.Secondary)
                }
            }
        }
        val problem = when {
            followedLeagues.isNotEmpty() && !vm.football.hasKey -> "To see the leagues you follow, add your free football-data.org token: Settings, System, Phone setup, then on your phone Accounts, Football."
            followedLeagues.isNotEmpty() -> vm.leagueProblem
            else -> null
        }
        if (problem != null && !vm.fixturesLoading) {
            item(key = "problem") {
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(ZappColors.Glass).padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ActIcon(Act.Warning, ZappColors.Star, 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(problem, color = ZappColors.Dim, fontSize = TextSize.Small)
                }
            }
        }
        if (slides.isNotEmpty()) {
            item(key = "hero") {
                HeroSlider(vm, slides, now, timeFormat, first) { watch(it) }
            }
        }
        if (!today) highlightsRow()
        groups.forEach { (label, events) ->
            item(key = "g:$label") {
                Column {
                    SectionLabel(label.uppercase())
                    // Moving down into a row lands on its first card (or the one you were on), not the one
                    // nearest the middle of where you came from.
                    val memory = rememberFocusMemory(startAtFirst = true)
                    TvRow(Modifier.restoreFocus(memory), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(events, key = { it.id }) { e ->
                            HomeMatchCard(
                                e, now, timeFormat, SportsCardWidth,
                                live = e.liveAt(now),
                                hit = rememberGuideHit(vm, e),
                                where = vm.whereOn(e),
                                services = vm.sportsServices,
                                modifier = Modifier.rememberFocus(memory, e.id),
                                requester = if (e.id == firstId) first else null,
                                replay = e.id in replayable,
                            ) { watch(e) }
                        }
                    }
                }
            }
            if (label == "Today") highlightsRow()
        }
        if (sportNow != "football" && vm.followedFights.isNotEmpty() && (fightRows.isNotEmpty() || !vm.sports.hasOwnKey)) {
            item(key = "fights") {
                Column {
                    Text("Fights", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
                    if (!vm.sports.hasOwnKey) {
                        Text(
                            "The free TheSportsDB key only shows the next and last event. To see every fight, add your own key: Settings, System, Phone setup, then on your phone Accounts, TheSportsDB.",
                            color = ZappColors.Dim,
                            fontSize = TextSize.Small,
                        )
                    }
                }
            }
        }
        fightRows.forEach { (label, events) ->
            item(key = "f:$label") {
                Column {
                    SectionLabel(label.uppercase())
                    val memory = rememberFocusMemory(startAtFirst = true)
                    TvRow(Modifier.restoreFocus(memory), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(events, key = { it.id }) { e ->
                            HomeFightCard(
                                e, now, timeFormat, SportsCardWidth,
                                hit = rememberGuideHit(vm, e),
                                where = vm.whereOn(e),
                                services = vm.sportsServices,
                                modifier = Modifier.rememberFocus(memory, e.id),
                                requester = if (e.id == firstId) first else null,
                            ) { watch(e) }
                        }
                    }
                }
            }
        }
        tables.forEach { t ->
            item(key = "t:${t.code}") {
                Column {
                    SectionLabel("${t.name.uppercase()} TABLE")
                    TablePeek(t) { fullTable = t }
                }
            }
        }
        if (!nothingFollowed && groups.isEmpty() && fightRows.isEmpty() && replays.isEmpty() && !vm.fixturesLoading) {
            item(key = "none") {
                Text(
                    "No matches found for what you follow right now.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Body,
                )
            }
        }
    }

    again?.let { (e, found) ->
        ReplayChooser(e, found, onDismiss = { again = null }) { r ->
            again = null
            replay(r)
        }
    }

    choose?.let { (e, hits) ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { choose = null }) {
            DialogBlurBehind()
            val f = remember { FocusRequester() }
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(60)
                f.tryRequest()
            }
            Column(
                Modifier.wrapFocus()
                    .width(440.dp)
                    .clip(Shapes.Panel)
                    .background(ZappColors.Panel)
                    .padding(horizontal = 14.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(e.title, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp))
                Text(if (e.start > now + 15 * 60_000L) "Showing on (OK sets a reminder)" else "Showing on", color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(horizontal = 10.dp))
                Spacer(Modifier.height(8.dp))
                hits.forEachIndexed { i, h ->
                    val later = h.start > now + 15 * 60_000L
                    MenuItem(if (later) "⏰" else "▶", "${h.channelName}  ·  ${timeFormat.format(h.start)}" + if (later) (if (vm.hasReminder(h)) "  ·  Reminder set" else "  ·  Remind me") else "", if (i == 0) f else null) {
                        choose = null
                        scope.launch { playHit(vm, h, now, onPlay) }
                    }
                }
            }
        }
    }
}

/** A match that's over: its highlights or the whole of it. */
@Composable
private fun ReplayChooser(e: SportEvent, found: List<SportReplay>, onDismiss: () -> Unit, onPick: (SportReplay) -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        DialogBlurBehind()
        val f = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(60)
            f.tryRequest()
        }
        Column(
            Modifier.wrapFocus().width(440.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(horizontal = 14.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(e.title, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp))
            Text("Watch again with catch-up", color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(horizontal = 10.dp))
            Spacer(Modifier.height(8.dp))
            found.forEachIndexed { i, r ->
                MenuItem("▶", (if (r.highlights) "Highlights" else if (e.fight) "Full event" else "Full match") + "  ·  ${r.show.channelName}  ·  ${lengthLabel(r.minutes)}", if (i == 0) f else null) { onPick(r) }
            }
        }
    }
}

private fun lengthLabel(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes % 60 == 0 -> "${minutes / 60} h"
    else -> "${minutes / 60} h ${minutes % 60} min"
}

/**
 * Something to watch again, as a match card without a score: the two clubs when it's of one match, otherwise the
 * show's name on the sport's side of the card.
 */
@Composable
internal fun ReplayCard(r: SportReplay, now: Long, width: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val height = width / WideAspect
    val k = width / 208.dp
    val e = r.event?.takeIf { it.home != null && it.away != null }
    val clubs = e != null && !e.fight
    val base = when (r.sport) {
        "ufc" -> Color(0xFF5E1A26)
        "boxing" -> Color(0xFF5C4614)
        else -> androidx.compose.ui.graphics.lerp(ZappColors.AccentFrom, Color.Black, 0.55f)
    }
    val left = if (clubs) sideColor(rememberCrestColor(e!!.homeBadge), Color(0xFF262A34)) else base
    val right = if (clubs) sideColor(rememberCrestColor(e!!.awayBadge), Color(0xFF1D2029)) else HomeCardBase
    FocusSurface(
        onClick = onClick,
        modifier = modifier.width(width).height(height),
        shape = RoundedCornerShape(10.dp),
        focusScale = 1f,
        restColor = HomeCardBase,
        focusColor = HomeCardBase,
        ring = true,
        ringCorner = 10.dp,
    ) {
        Box(Modifier.fillMaxSize().clip(LeftHalf).background(left))
        Box(Modifier.fillMaxSize().clip(RightHalf).background(right))
        if (clubs) {
            CrestMark(e!!.homeBadge, height * 1.05f, Alignment.TopStart, x = -(height * 0.22f), y = -(height * 0.18f))
            CrestMark(e.awayBadge, height * 1.05f, Alignment.BottomEnd, x = height * 0.22f, y = height * 0.22f)
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp * k, vertical = 7.dp * k)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.label.uppercase(), color = Color.White.copy(alpha = 0.72f), fontSize = TextSize.Tag, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(lengthLabel(r.minutes), color = Color.White.copy(alpha = 0.72f), fontSize = TextSize.Tag, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            if (e != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (clubs) HomeSide(e.homeBadge, e.home!!, 30.dp * k, Modifier.weight(1f)) else HomeFighter(e.home!!, k, Modifier.weight(1f))
                    Box(Modifier.width(44.dp * k), contentAlignment = Alignment.Center) { ActIcon(Act.Play, Color.White, 20.dp * k) }
                    if (clubs) HomeSide(e.awayBadge, e.away!!, 30.dp * k, Modifier.weight(1f)) else HomeFighter(e.away!!, k, Modifier.weight(1f))
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ActIcon(Act.Play, Color.White, 18.dp * k)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.title, color = Color.White, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = if (r.detail == null) 2 else 1, overflow = TextOverflow.Ellipsis)
                        if (r.detail != null) Text(r.detail, color = Color.White.copy(alpha = 0.8f), fontSize = TextSize.Tag, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(
                "${r.show.channelName}  ·  ${dayLabel(r.show.start, now)}",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = TextSize.Tag,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Plays the channel when the match is on (or about to be); otherwise sets a reminder for it. */
private suspend fun playHit(vm: AppViewModel, h: ProgrammeHit, now: Long, onPlay: (Channel) -> Unit) {
    if (h.start > now + 15 * 60_000L) {
        vm.remindHit(h)
        return
    }
    vm.channelById(h.channelId)?.let(onPlay)
}

/** Each day ahead (Today, Tomorrow, then by name), then results from the last few days. What's on now is in the big panel. */
private fun dayGroups(events: List<SportEvent>, now: Long): List<Pair<String, List<SportEvent>>> {
    val cal = java.util.Calendar.getInstance()
    fun dayIndex(t: Long): Int {
        cal.timeInMillis = now
        val y0 = cal.get(java.util.Calendar.YEAR); val d0 = cal.get(java.util.Calendar.DAY_OF_YEAR)
        cal.timeInMillis = t
        return (cal.get(java.util.Calendar.YEAR) - y0) * 365 + cal.get(java.util.Calendar.DAY_OF_YEAR) - d0
    }
    val ahead = events.filter { it.ahead(now) }
    val results = events.filter { it.finished && !it.liveAt(now) }.sortedByDescending { it.start }.take(20)
    val out = mutableListOf<Pair<String, List<SportEvent>>>()
    val nameFmt = java.text.SimpleDateFormat("EEEE d MMM", java.util.Locale.getDefault())
    ahead.groupBy { dayIndex(it.start) }.toSortedMap().forEach { (d, list) ->
        if (d > 7) return@forEach
        val label = when (d) { 0 -> "Today"; 1 -> "Tomorrow"; else -> nameFmt.format(list.first().start) }
        out += label to list.take(30)
    }
    if (results.isNotEmpty()) out += "Results" to results
    return out
}

/** Fights: live now (the ones not already in the big panel), each of the next seven days, everything after that ("Later"), then the last week's results. */
private fun fightGroups(events: List<SportEvent>, now: Long, inPanel: Set<String> = emptySet()): List<Pair<String, List<SportEvent>>> {
    val cal = java.util.Calendar.getInstance()
    fun dayIndex(t: Long): Int {
        cal.timeInMillis = now
        val y0 = cal.get(java.util.Calendar.YEAR); val d0 = cal.get(java.util.Calendar.DAY_OF_YEAR)
        cal.timeInMillis = t
        return (cal.get(java.util.Calendar.YEAR) - y0) * 365 + cal.get(java.util.Calendar.DAY_OF_YEAR) - d0
    }
    val live = events.filter { it.liveAt(now) && it.id !in inPanel }
    val ahead = events.filter { it.ahead(now) }.sortedBy { it.start }
    val results = events.filter { it.finished && it.start > now - 7 * 86_400_000L }.sortedByDescending { it.start }.take(20)
    val out = mutableListOf<Pair<String, List<SportEvent>>>()
    if (live.isNotEmpty()) out += "Live now" to live
    val nameFmt = java.text.SimpleDateFormat("EEEE d MMM", java.util.Locale.getDefault())
    val byDay = ahead.groupBy { dayIndex(it.start) }.toSortedMap()
    byDay.filterKeys { it <= 7 }.forEach { (d, list) ->
        val label = when (d) { 0 -> "Today"; 1 -> "Tomorrow"; else -> nameFmt.format(list.first().start) }
        out += label to list
    }
    val later = byDay.filterKeys { it > 7 }.values.flatten()
    if (later.isNotEmpty()) out += "Later" to later
    if (results.isNotEmpty()) out += "Fight results" to results
    return out
}

/** Leagues and cups to follow from football-data.org, and fight sports from TheSportsDB. */
@Composable
private fun ManageLeagues(vm: AppViewModel, onDone: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onDone)
    val done = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150)
        done.tryRequest()
    }
    val followed = vm.followedLeagues
    val fights = vm.followedFights
    val hasKey = vm.football.hasKey
    Column(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Leagues", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold)
                Text(
                    "Fight sports show every upcoming fight. Football leagues show every match, with live scores.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                )
            }
            ZButton("Done", onDone, style = ButtonStyle.Primary, focusRequester = done)
        }
        Spacer(Modifier.height(14.dp))
        TvColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            item(key = "fight-head") { SectionLabel("FIGHT SPORTS") }
            items(com.zapp.tv.data.Sports.FIGHT_SPORTS, key = { "fight:" + it.id }) { f ->
                val on = f.id in fights
                SettingRow(
                    title = f.name,
                    body = if (f.id == "ufc") "Every UFC event, from TheSportsDB" else "Every boxing fight, from TheSportsDB",
                    value = SettingValue.Choice(if (on) "Following" else "Follow"),
                    onClick = { vm.followFight(f.id, !on) },
                )
            }
            item(key = "football-head") {
                Column(Modifier.padding(top = 16.dp)) {
                    SectionLabel("FOOTBALL")
                    Text(
                        if (hasKey) "From football-data.org."
                        else "Needs a free football-data.org token. Add it from your phone: Accounts, Football.",
                        color = ZappColors.Dim,
                        fontSize = TextSize.Small,
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
            }
            items(com.zapp.tv.data.FootballData.COMPETITIONS, key = { it.code }) { c ->
                val on = c.code in followed
                SettingRow(
                    title = c.name,
                    body = c.country,
                    value = SettingValue.Choice(if (on) "Following" else "Follow"),
                    onClick = { vm.followLeague(c.code, !on) },
                )
            }
        }
    }
}

/** The sports services you have: the ones that show a match or fight are then named first, with a tick. */
@Composable
private fun ManageServices(vm: AppViewModel, onDone: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onDone)
    val done = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150)
        done.tryRequest()
    }
    Column(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Your services", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold)
                Text(
                    "Turn on the ones you have. Matches and fights they show get a tick. This is who shows what in the UK.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                )
            }
            ZButton("Done", onDone, style = ButtonStyle.Primary, focusRequester = done)
        }
        Spacer(Modifier.height(14.dp))
        TvColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            items(com.zapp.tv.data.UkServices.ALL, key = { it.first }) { (name, about) ->
                val on = name in vm.sportsServices
                SettingRow(
                    title = name,
                    body = about,
                    value = SettingValue.Toggle(on),
                    onClick = { vm.setSportsService(name, !on) },
                )
            }
        }
    }
}

/** When it starts, or "TBC" when only the day is known. */
private fun startText(e: SportEvent, timeFormat: java.text.DateFormat): String = if (e.timed) timeFormat.format(e.start) else "TBC"

/** What OK says when a match isn't in your guide but who shows it is known: "Paul v X: on DAZN, today at 7:00 pm". */
internal fun whereToast(e: SportEvent, where: WhereOn?, now: Long, timeFormat: java.text.DateFormat): String? {
    if (where == null) return null
    val at = if (e.liveAt(now)) "on now" else "${dayLabel(e.start, now)}, " + if (e.timed) timeFormat.format(e.start) else "time to be confirmed"
    return "${e.title}  ·  ${where.text}  ·  $at"
}

/** The last line of a card: your guide's channel, with the service in front when a listing names another one. */
private fun cardWhere(hit: ProgrammeHit?, where: WhereOn?, services: Set<String>): String {
    val tick = if (where?.onYours(services) == true) "✓ " else ""
    if (hit == null) return tick + where?.text.orEmpty()
    if (where == null) return (if (com.zapp.tv.data.UkServices.of(hit.channelName) in services) "✓ " else "") + hit.channelName
    val same = !where.confirmed || com.zapp.tv.data.UkServices.of(hit.channelName) in where.services
    if (same) return (if (com.zapp.tv.data.UkServices.of(hit.channelName) in services) "✓ " else "") + hit.channelName
    return "$tick${where.names.first()}  ·  ${hit.channelName}"
}

/** Who shows it, at the bottom of the big panel, after the channel in your guide if there is one. */
@Composable
private fun HeroWhere(e: SportEvent, hit: ProgrammeHit?, where: WhereOn?, services: Set<String>) {
    if (e.finished) return
    if (where == null) {
        if (hit == null) Text("Not in your TV guide yet", color = ZappColors.Faint, fontSize = TextSize.Small)
        return
    }
    // The guide's channel already says it: no need to repeat who usually has it.
    if (hit != null && (!where.confirmed || com.zapp.tv.data.UkServices.of(hit.channelName) in where.services)) return
    val yours = where.onYours(services)
    Text(
        (if (hit != null) "   ·   " else "") + (if (yours) "✓ " else "") + where.text,
        color = if (yours || (where.confirmed && hit == null)) ZappColors.Text else ZappColors.Dim,
        fontSize = if (hit == null) TextSize.Body else TextSize.Small,
        fontWeight = if (yours) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = ZappColors.Accent, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, modifier = Modifier.padding(bottom = 10.dp))
}

// ---------------------------------------------------------------------------- match look

private val crestColors = java.util.concurrent.ConcurrentHashMap<String, Int>()

/** A club's colour, taken from the most vivid colour in its crest. Null until worked out. */
@Composable
fun rememberCrestColor(url: String?): Color? {
    val context = androidx.compose.ui.platform.LocalContext.current
    var color by remember(url) { mutableStateOf(url?.let { crestColors[it] }?.let { Color(it) }) }
    LaunchedEffect(url) {
        if (url == null || color != null) return@LaunchedEffect
        val argb = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            try {
                val req = coil3.request.ImageRequest.Builder(context).data(url).size(64).allowHardware(false).build()
                val result = coil3.SingletonImageLoader.get(context).execute(req) as? coil3.request.SuccessResult ?: return@withContext null
                val bmp = result.image.toBitmap() ?: return@withContext null
                val p = androidx.palette.graphics.Palette.from(bmp).maximumColorCount(12).generate()
                (p.vibrantSwatch ?: p.darkVibrantSwatch ?: p.lightVibrantSwatch ?: p.dominantSwatch)?.rgb
            } catch (e: Exception) {
                null
            }
        }
        if (argb != null) {
            crestColors[url] = argb
            color = Color(argb)
        }
    }
    return color
}

/** Where a match is on in your TV guide, for showing the channel on its card. */
@Composable
fun rememberGuideHit(vm: AppViewModel, e: SportEvent): ProgrammeHit? {
    if (e.finished) return null
    val saved = vm.savedHits(e)
    // Only when it hasn't been found ahead of time (just followed, or the guide is new).
    LaunchedEffect(e.id, saved == null) { if (saved == null) vm.channelsFor(e) }
    return saved?.firstOrNull()
}

/** A softly pulsing red dot for matches in play. */
@Composable
private fun PulseDot(size: androidx.compose.ui.unit.Dp = 8.dp) {
    // (Read only when drawing, so nothing is rebuilt as it pulses; still under a film or channel.)
    val alphaState: androidx.compose.runtime.State<Float> = if (LocalOutOfSight.current) {
        remember { androidx.compose.runtime.mutableFloatStateOf(1f) }
    } else {
        androidx.compose.animation.core.rememberInfiniteTransition(label = "live").animateFloat(
            1f, 0.25f,
            androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(900), androidx.compose.animation.core.RepeatMode.Reverse),
            label = "a",
        )
    }
    val a by alphaState
    Box(Modifier.size(size).graphicsLayer { alpha = a }.clip(CircleShape).background(ZappColors.Live))
}

/** "LIVE" with a pulsing dot, or "HT" at half-time. */
@Composable
private fun LiveChip(e: SportEvent) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PulseDot()
        Spacer(Modifier.width(6.dp))
        Text(if (e.status == "PAUSED") "HT" else "LIVE", color = ZappColors.Live, fontSize = TextSize.Label, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
    }
}

private fun scores(e: SportEvent): Pair<Int, Int>? {
    val h = e.homeScore?.toIntOrNull() ?: return null
    val a = e.awayScore?.toIntOrNull() ?: return null
    return h to a
}

private fun dayLabel(t: Long, now: Long): String {
    val c = java.util.Calendar.getInstance()
    c.timeInMillis = now
    val y = c.get(java.util.Calendar.YEAR); val d = c.get(java.util.Calendar.DAY_OF_YEAR)
    c.timeInMillis = t
    val diff = (c.get(java.util.Calendar.YEAR) - y) * 365 + c.get(java.util.Calendar.DAY_OF_YEAR) - d
    return when (diff) {
        0 -> "Today"
        1 -> "Tomorrow"
        -1 -> "Yesterday"
        else -> java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.getDefault()).format(t)
    }
}

/**
 * What the big panel at the top shows, as slides: everything on right now (your teams first, then fight
 * nights on your channels, then the rest). With nothing on, the next big match: one of your teams
 * within two days, or anything within two days.
 */
private fun heroSlides(events: List<SportEvent>, teams: List<SportTeam>, now: Long, fights: List<SportEvent>): List<SportEvent> {
    val pairs = events.filter { it.home != null && it.away != null }
    fun mine(e: SportEvent) = teams.any { t -> com.zapp.tv.data.FootballData.sameClub(t.name, e.home!!) || com.zapp.tv.data.FootballData.sameClub(t.name, e.away!!) }
    val live = pairs.filter { it.liveAt(now) }
    val on = (live.filter(::mine) + fights + live.filterNot(::mine)).distinctBy { it.id }
    if (on.isNotEmpty()) return on
    val next = pairs.filter { it.timed && it.start > now && !it.finished }.sortedBy { it.start }
    return listOfNotNull(next.firstOrNull { mine(it) && it.start < now + 2 * 86_400_000L } ?: next.firstOrNull { it.start < now + 2 * 86_400_000L })
}

/**
 * The big panel at the top of Sports. With more than one thing on, Left and Right slide between them
 * (dots and "2 of 3" in the corner); at the first one, Left goes on to the menu as usual. The panel
 * itself stays put (so focus does) and only what's inside it changes.
 */
@Composable
private fun HeroSlider(vm: AppViewModel, slides: List<SportEvent>, now: Long, timeFormat: java.text.DateFormat, requester: FocusRequester, onWatch: (SportEvent) -> Unit) {
    var shownId by remember { mutableStateOf<String?>(null) }
    val index = slides.indexOfFirst { it.id == shownId }.takeIf { it >= 0 } ?: 0
    val e = slides[index]
    // One height for every slide, so the rows below don't jump as you move: taller when a match has scorers to list.
    val tall = slides.any { s -> !s.fight && (s.liveAt(now) || s.finished) && scores(s) != null && vm.matchGoals[s.id].orEmpty().isNotEmpty() }
    FocusSurface(
        onClick = { onWatch(e) },
        modifier = Modifier
            .fillMaxWidth()
            .height(if (tall) 232.dp else 184.dp)
            .onPreviewKeyEvent { k ->
                if (slides.size < 2 || k.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (k.key) {
                    Key.DirectionLeft -> if (index > 0) { shownId = slides[index - 1].id; true } else false
                    Key.DirectionRight -> if (index < slides.lastIndex) { shownId = slides[index + 1].id; true } else false
                    else -> false
                }
            },
        focusRequester = requester,
        shape = RoundedCornerShape(18.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
        focusColor = ZappColors.Glass,
        ring = true,
        ringCorner = 18.dp,
    ) {
        androidx.compose.animation.Crossfade(targetState = e.id, animationSpec = androidx.compose.animation.core.tween(220), label = "slide") { id ->
            val shown = slides.firstOrNull { it.id == id } ?: e
            Box(Modifier.fillMaxSize()) {
                if (shown.fight) FightHeroBody(shown, now, timeFormat, rememberGuideHit(vm, shown), vm.whereOn(shown), vm.sportsServices)
                else MatchHeroBody(vm, shown, now, timeFormat, vm.matchGoals[shown.id].orEmpty())
            }
        }
        if (slides.size > 1) {
            Row(Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1} of ${slides.size}", color = ZappColors.Dim, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                if (slides.size <= 8) {
                    Spacer(Modifier.width(8.dp))
                    slides.forEachIndexed { i, _ ->
                        Box(
                            Modifier
                                .padding(horizontal = 2.dp)
                                .size(if (i == index) 7.dp else 5.dp)
                                .clip(CircleShape)
                                .background(if (i == index) ZappColors.Text else ZappColors.Faint),
                        )
                    }
                }
            }
            // Which way there's more: a quiet arrow at the edge.
            if (index > 0) Text("‹", color = ZappColors.Dim, fontSize = 30.sp, modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp))
            if (index < slides.lastIndex) Text("›", color = ZappColors.Dim, fontSize = 30.sp, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 10.dp))
        }
    }
}

/** A match's panel in the Sports hero: crests, score or kick-off, and where it's on. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.MatchHeroBody(vm: AppViewModel, e: SportEvent, now: Long, timeFormat: java.text.DateFormat, goals: List<com.zapp.tv.data.MatchGoal> = emptyList()) {
    val hc = rememberCrestColor(e.homeBadge) ?: ZappColors.Accent
    val ac = rememberCrestColor(e.awayBadge) ?: ZappColors.Accent
    val hit = rememberGuideHit(vm, e)
    val live = e.liveAt(now)
    val sc = scores(e)
    val scorers = if ((live || e.finished) && sc != null) goals else emptyList()
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(hc.copy(alpha = 0.38f), Color(0x22000000), ac.copy(alpha = 0.38f)))))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x88000000)))))
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (e.id.startsWith("fd:") && e.thumb != null) {
                AsyncImage(model = e.thumb, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text((e.league ?: e.sport).uppercase(), color = ZappColors.Dim, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp)
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeroSide(e.homeBadge, e.home.orEmpty(), Modifier.weight(1f))
            Column(Modifier.width(170.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                if ((live || e.finished) && sc != null) {
                    Text("${sc.first}  –  ${sc.second}", fontSize = 34.sp, fontWeight = FontWeight.Bold)
                } else {
                    Text(startText(e, timeFormat), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(4.dp))
                when {
                    live -> LiveChip(e)
                    e.finished -> Text("FULL TIME", color = ZappColors.Faint, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                    else -> Text(dayLabel(e.start, now).uppercase(), color = ZappColors.Dim, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                }
            }
            HeroSide(e.awayBadge, e.away.orEmpty(), Modifier.weight(1f))
        }
        if (scorers.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth()) {
                ScorerLines(scorers.filter { it.home }, 3, Modifier.weight(1f), androidx.compose.ui.text.style.TextAlign.Center, big = true)
                Spacer(Modifier.width(170.dp))
                ScorerLines(scorers.filter { !it.home }, 3, Modifier.weight(1f), androidx.compose.ui.text.style.TextAlign.Center, big = true)
            }
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (hit != null) {
                if (hit.channelLogo != null) {
                    AsyncImage(model = hit.channelLogo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.height(20.dp).widthIn(max = 48.dp))
                    Spacer(Modifier.width(10.dp))
                }
                val later = hit.start > now + 15 * 60_000L
                Text(
                    if (later) "On ${hit.channelName}  ·  OK to set a reminder" else "OK to watch on ${hit.channelName}",
                    color = ZappColors.Text,
                    fontSize = TextSize.Body,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            HeroWhere(e, hit, vm.whereOn(e), vm.sportsServices)
        }
    }
    ColourStrip(hc, ac, Modifier.align(Alignment.BottomCenter))
}

/** One side's goals: "Saka 23′, 67′", "Rice 45+2′ (pen)", "Gabriel 80′ (og)". Several goals by one player share a line. */
private fun scorerText(goals: List<com.zapp.tv.data.MatchGoal>): List<String> =
    goals.groupBy { it.player to it.ownGoal }.map { (k, gs) ->
        k.first + " " + gs.joinToString(", ") { g -> g.minute + when { g.ownGoal -> " (og)"; g.penalty -> " (pen)"; else -> "" } }
    }

@Composable
private fun ScorerLines(goals: List<com.zapp.tv.data.MatchGoal>, max: Int, modifier: Modifier, align: androidx.compose.ui.text.style.TextAlign, big: Boolean = false) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val lines = scorerText(goals)
        val shown = if (lines.size > max) lines.take(max - 1) + "+${lines.size - max + 1} more" else lines
        shown.forEach { l ->
            Text(
                "⚽ $l",
                color = ZappColors.Dim,
                fontSize = if (big) TextSize.Small else TextSize.Tag,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = align,
            )
        }
    }
}

@Composable
private fun HeroSide(badge: String?, name: String, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            if (badge != null) AsyncImage(model = badge, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(6.dp))
        Text(name, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A thin bar along the bottom in the two clubs' colours. */
@Composable
private fun ColourStrip(home: Color, away: Color, modifier: Modifier) {
    Row(modifier.fillMaxWidth().height(3.dp)) {
        Box(Modifier.weight(1f).fillMaxSize().background(home.copy(alpha = 0.9f)))
        Box(Modifier.weight(1f).fillMaxSize().background(away.copy(alpha = 0.9f)))
    }
}

// ---------------------------------------------------------------------------- fight look

/** "UFC  ·  UFC 335", "BOXING  ·  ZUFFA BOXING 7", or just "BOXING". */
private fun fightLabel(e: SportEvent): String {
    val event = com.zapp.tv.data.Sports.fightEventName(e.title)?.takeIf { e.home != null && !it.equals(e.league, ignoreCase = true) }
    return listOfNotNull(e.league ?: "Fight", event).joinToString("  ·  ").uppercase()
}

/** The big panel for a fight night that's on: the fighters, and where to watch it. */
@Composable
fun FightHero(e: SportEvent, now: Long, timeFormat: java.text.DateFormat, requester: FocusRequester, hit: ProgrammeHit?, where: WhereOn? = null, services: Set<String> = emptySet(), onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(184.dp),
        focusRequester = requester,
        shape = RoundedCornerShape(18.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
        focusColor = ZappColors.Glass,
        ring = true,
        ringCorner = 18.dp,
    ) {
        FightHeroBody(e, now, timeFormat, hit, where, services)
    }
}

/** A fight night's panel in the Sports hero. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.FightHeroBody(e: SportEvent, now: Long, timeFormat: java.text.DateFormat, hit: ProgrammeHit?, where: WhereOn? = null, services: Set<String> = emptySet()) {
    val live = e.liveAt(now)
    if (e.thumb != null) {
        AsyncImage(model = e.thumb, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.45f, modifier = Modifier.fillMaxSize())
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x44000000), Color(0xCC000000)))))
    Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(fightLabel(e), color = ZappColors.Dim, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp)
        Spacer(Modifier.weight(1f))
        if (e.home != null && e.away != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(e.home, modifier = Modifier.weight(1f), fontSize = TextSize.Title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Column(Modifier.width(170.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (live) {
                        Text("vs", fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text(startText(e, timeFormat), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(4.dp))
                    if (live) LiveChip(e) else Text(dayLabel(e.start, now).uppercase(), color = ZappColors.Dim, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                }
                Text(e.away, modifier = Modifier.weight(1f), fontSize = TextSize.Title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } else {
            Text(e.title, fontSize = TextSize.Title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            if (live) LiveChip(e) else Text("${dayLabel(e.start, now)}  ·  ${startText(e, timeFormat)}", color = ZappColors.Dim, fontSize = TextSize.Small)
        }
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (hit != null) {
                if (hit.channelLogo != null) {
                    AsyncImage(model = hit.channelLogo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.height(20.dp).widthIn(max = 48.dp))
                    Spacer(Modifier.width(10.dp))
                }
                val later = hit.start > now + 15 * 60_000L
                Text(
                    if (later) "On ${hit.channelName} at ${timeFormat.format(hit.start)}  ·  OK to set a reminder" else "OK to watch on ${hit.channelName}",
                    color = ZappColors.Text,
                    fontSize = TextSize.Body,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            HeroWhere(e, hit, where, services)
        }
    }
}

// ---------------------------------------------------------------------------- Home row cards

/** The two diagonal halves of a Home sports card: the home side's (left) and the away side's. */
private val LeftHalf = androidx.compose.foundation.shape.GenericShape { size, _ ->
    moveTo(0f, 0f)
    lineTo(size.width * 0.58f, 0f)
    lineTo(size.width * 0.42f, size.height)
    lineTo(0f, size.height)
    close()
}
private val RightHalf = androidx.compose.foundation.shape.GenericShape { size, _ ->
    moveTo(size.width * 0.58f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, size.height)
    lineTo(size.width * 0.42f, size.height)
    close()
}

private val HomeCardBase = Color(0xFF14161C)

/** The match and fight cards on the Sports page: Home's cards, a little bigger. */
private val SportsCardWidth = 224.dp

/** A side's colour, deepened so white text stays readable on it; fades in once it's worked out. */
@Composable
private fun sideColor(c: Color?, fallback: Color): Color {
    val target = c?.let { androidx.compose.ui.graphics.lerp(it, Color.Black, 0.45f) } ?: fallback
    val shown by androidx.compose.animation.animateColorAsState(target, androidx.compose.animation.core.tween(450), label = "side")
    return shown
}

/** A crest drawn big and faint as a white shape, half off the card's edge. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.CrestMark(badge: String?, size: androidx.compose.ui.unit.Dp, alignment: Alignment, x: androidx.compose.ui.unit.Dp, y: androidx.compose.ui.unit.Dp) {
    if (badge == null) return
    AsyncImage(
        model = badge,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color.White),
        alpha = 0.13f,
        modifier = Modifier.align(alignment).offset(x = x, y = y).size(size),
    )
}

/**
 * A match on Home, the size of the row's other landscape cards: the card is split diagonally in the
 * two clubs' colours (taken from their crests) with each crest drawn big and faint in its corner,
 * the crests and names either side of the score or kick-off time, and the channel along the bottom.
 */
@Composable
fun HomeMatchCard(
    e: SportEvent,
    now: Long,
    timeFormat: java.text.DateFormat,
    width: androidx.compose.ui.unit.Dp,
    live: Boolean = false,
    hit: ProgrammeHit? = null,
    where: WhereOn? = null,
    services: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
    requester: FocusRequester? = null,
    /** Over, and catch-up has its highlights. */
    replay: Boolean = false,
    onClick: () -> Unit,
) {
    val k = width / 208.dp
    val height = width / WideAspect
    val home = sideColor(rememberCrestColor(e.homeBadge), Color(0xFF262A34))
    val away = sideColor(rememberCrestColor(e.awayBadge), Color(0xFF1D2029))
    val sc = scores(e)
    val showScore = (live || e.finished) && sc != null
    FocusSurface(
        onClick = onClick,
        modifier = modifier.width(width).height(height),
        focusRequester = requester,
        shape = RoundedCornerShape(10.dp),
        focusScale = 1f,
        restColor = HomeCardBase,
        focusColor = HomeCardBase,
        ring = true,
        ringCorner = 10.dp,
    ) {
        Box(Modifier.fillMaxSize().clip(LeftHalf).background(home))
        Box(Modifier.fillMaxSize().clip(RightHalf).background(away))
        CrestMark(e.homeBadge, height * 1.05f, Alignment.TopStart, x = -(height * 0.22f), y = -(height * 0.18f))
        CrestMark(e.awayBadge, height * 1.05f, Alignment.BottomEnd, x = height * 0.22f, y = height * 0.22f)
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp * k, vertical = 7.dp * k)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (e.league ?: e.sport).uppercase(),
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = TextSize.Tag,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                when {
                    live -> LiveChip(e)
                    e.finished -> Text("FT", color = Color.White.copy(alpha = 0.72f), fontSize = TextSize.Tag, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                HomeSide(e.homeBadge, e.home ?: e.title, 30.dp * k, Modifier.weight(1f))
                Column(Modifier.width(64.dp * k), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (showScore) {
                        Text("${sc!!.first} – ${sc.second}", color = Color.White, fontSize = 20.sp * k, fontWeight = FontWeight.Bold, maxLines = 1)
                    } else {
                        Text(startText(e, timeFormat), color = Color.White, fontSize = 17.sp * k, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(dayLabel(e.start, now), color = Color.White.copy(alpha = 0.7f), fontSize = TextSize.Tag, maxLines = 1)
                    }
                }
                HomeSide(e.awayBadge, e.away.orEmpty(), 30.dp * k, Modifier.weight(1f))
            }
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    !e.finished && (hit != null || where != null) -> cardWhere(hit, where, services)
                    e.finished && replay -> "Highlights  ·  ${dayLabel(e.start, now)}"
                    e.finished -> "Full time  ·  ${dayLabel(e.start, now)}"
                    else -> "Not in your guide yet"
                },
                color = Color.White.copy(alpha = if (replay || !e.finished && (hit != null || where?.confirmed == true || where?.onYours(services) == true)) 0.85f else 0.55f),
                fontSize = TextSize.Tag,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun HomeSide(badge: String?, name: String, crest: androidx.compose.ui.unit.Dp, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(crest), contentAlignment = Alignment.Center) {
            if (badge != null) AsyncImage(model = badge, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(3.dp))
        Text(name, color = Color.White, fontSize = TextSize.Tag, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A fight on Home, in the same split style: deep red for UFC, deep gold for boxing, over the event's
 * picture, with the two fighters either side of the start time and the channel along the bottom.
 */
@Composable
fun HomeFightCard(
    e: SportEvent,
    now: Long,
    timeFormat: java.text.DateFormat,
    width: androidx.compose.ui.unit.Dp,
    hit: ProgrammeHit? = null,
    where: WhereOn? = null,
    services: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
    requester: FocusRequester? = null,
    onClick: () -> Unit,
) {
    val k = width / 208.dp
    val height = width / WideAspect
    val live = e.liveAt(now)
    val accent = if (e.league == "Boxing") Color(0xFF5C4614) else Color(0xFF5E1A26)
    FocusSurface(
        onClick = onClick,
        modifier = modifier.width(width).height(height),
        focusRequester = requester,
        shape = RoundedCornerShape(10.dp),
        focusScale = 1f,
        restColor = HomeCardBase,
        focusColor = HomeCardBase,
        ring = true,
        ringCorner = 10.dp,
    ) {
        if (e.thumb != null) {
            AsyncImage(model = e.thumb, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.4f, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().clip(LeftHalf).background(accent.copy(alpha = 0.82f)))
        Box(Modifier.fillMaxSize().clip(RightHalf).background(HomeCardBase.copy(alpha = 0.78f)))
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp * k, vertical = 7.dp * k)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fightLabel(e), color = Color.White.copy(alpha = 0.72f), fontSize = TextSize.Tag, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                when {
                    live -> LiveChip(e)
                    e.finished -> Text("RESULT", color = Color.White.copy(alpha = 0.72f), fontSize = TextSize.Tag, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            if (e.home != null && e.away != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HomeFighter(e.home, k, Modifier.weight(1f))
                    Column(Modifier.width(64.dp * k), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (live || e.finished) {
                            Text("vs", color = Color.White, fontSize = 17.sp * k, fontWeight = FontWeight.Bold)
                        } else {
                            Text(startText(e, timeFormat), color = Color.White, fontSize = 17.sp * k, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(dayLabel(e.start, now), color = Color.White.copy(alpha = 0.7f), fontSize = TextSize.Tag, maxLines = 1)
                        }
                    }
                    HomeFighter(e.away, k, Modifier.weight(1f))
                }
            } else {
                Text(e.title, color = Color.White, fontSize = TextSize.Small * k, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!live && !e.finished) Text("${dayLabel(e.start, now)}  ·  ${startText(e, timeFormat)}", color = Color.White.copy(alpha = 0.7f), fontSize = TextSize.Tag)
            }
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    e.finished -> e.result?.takeIf { it.isNotBlank() } ?: "Result to follow  ·  ${dayLabel(e.start, now)}"
                    hit != null || where != null -> cardWhere(hit, where, services)
                    live -> "On now  ·  not in your guide"
                    else -> "Not in your guide yet"
                },
                color = Color.White.copy(alpha = if (!e.finished && (hit != null || where?.confirmed == true || where?.onYours(services) == true)) 0.85f else 0.55f),
                fontSize = TextSize.Tag,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun HomeFighter(name: String, k: Float, modifier: Modifier) {
    Text(
        name,
        modifier = modifier,
        color = Color.White,
        fontSize = TextSize.Small * k,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

// ---------------------------------------------------------------------------- league tables

@Composable
private fun TableHeader() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("#", color = ZappColors.Faint, fontSize = TextSize.Tag, modifier = Modifier.width(28.dp))
        Text("CLUB", color = ZappColors.Faint, fontSize = TextSize.Tag, letterSpacing = 1.sp, modifier = Modifier.weight(1f).padding(start = 26.dp))
        listOf("P", "W", "D", "L", "GD", "PTS").forEach {
            Text(it, color = ZappColors.Faint, fontSize = TextSize.Tag, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(38.dp))
        }
    }
}

@Composable
private fun TableLine(r: com.zapp.tv.data.TableRow, mine: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (mine) ZappColors.Accent.copy(alpha = 0.22f) else Color.Transparent)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val w = if (mine) FontWeight.Bold else FontWeight.Normal
        Text("${r.position}", color = if (mine) ZappColors.Text else ZappColors.Dim, fontSize = TextSize.Body, fontWeight = w, modifier = Modifier.width(28.dp))
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (r.crest != null) AsyncImage(model = r.crest, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.width(8.dp))
        Text(r.team, fontSize = TextSize.Body, fontWeight = if (mine) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        listOf(r.played, r.won, r.draw, r.lost).forEach {
            Text("$it", color = ZappColors.Dim, fontSize = TextSize.Body, fontWeight = w, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(38.dp))
        }
        Text(if (r.goalDiff > 0) "+${r.goalDiff}" else "${r.goalDiff}", color = ZappColors.Dim, fontSize = TextSize.Body, fontWeight = w, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(38.dp))
        Text("${r.points}", fontSize = TextSize.Body, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.width(38.dp))
    }
}

/** Seven lines of a table around your team; OK opens the whole table. */
@Composable
private fun TablePeek(t: com.zapp.tv.data.LeagueTable, onClick: () -> Unit) {
    val idx = t.rows.indexOfFirst { it.position in t.mine }.coerceAtLeast(0)
    val from = (idx - 3).coerceIn(0, (t.rows.size - 7).coerceAtLeast(0))
    val window = t.rows.drop(from).take(7)
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
        focusColor = ZappColors.Glass,
        ring = true,
        ringCorner = 14.dp,
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            TableHeader()
            window.forEach { TableLine(it, it.position in t.mine) }
            Spacer(Modifier.height(4.dp))
            Text("OK for the full table", color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(horizontal = 10.dp))
        }
    }
}

/** The whole table, opened on your team. */
@Composable
private fun FullTable(t: com.zapp.tv.data.LeagueTable, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onBack)
    val idx = t.rows.indexOfFirst { it.position in t.mine }.coerceAtLeast(0)
    val state = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (idx - 4).coerceAtLeast(0))
    val mineFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150)
        mineFocus.tryRequest()
    }
    Column(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (t.emblem != null) {
                AsyncImage(model = t.emblem, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(12.dp))
            }
            Text(t.name, fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.widthIn(max = 720.dp)) { TableHeader() }
        Spacer(Modifier.height(4.dp))
        TvColumn(state = state, verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 40.dp), modifier = Modifier.widthIn(max = 720.dp)) {
            items(t.rows.size) { i ->
                val r = t.rows[i]
                FocusSurface(
                    onClick = {},
                    focusRequester = if (i == idx) mineFocus else null,
                    shape = RoundedCornerShape(8.dp),
                    focusScale = 1f,
                    focusColor = ZappColors.GlassHigh,
                ) {
                    TableLine(r, r.position in t.mine)
                }
            }
        }
    }
}

/** Find and follow teams (any sport), or stop following them. */
@Composable
private fun ManageTeams(vm: AppViewModel, onDone: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onDone)
    var query by remember { mutableStateOf("") }
    val results by produceState(emptyList<SportTeam>(), query) {
        if (query.trim().length < 2) {
            value = emptyList()
            return@produceState
        }
        kotlinx.coroutines.delay(500)
        value = vm.sports.searchTeams(query)
    }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150)
        field.tryRequest()
    }
    val followed = vm.followedTeams
    Column(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 28.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Your teams", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            ZButton("Done", onDone, style = ButtonStyle.Primary)
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.widthIn(max = 520.dp)) {
            TvTextField(label = "Find a team", value = query, onValueChange = { query = it }, placeholder = "Arsenal, Lakers, Ferrari…", last = true, focusRequester = field)
        }
        Spacer(Modifier.height(14.dp))
        TvColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
            val list = if (query.trim().length >= 2) results else followed
            if (list.isEmpty()) {
                item { Text(if (query.isBlank()) "Search for a team to follow it." else "No teams found.", color = ZappColors.Dim, fontSize = TextSize.Body) }
            }
            items(list, key = { it.id }) { t ->
                val on = followed.any { it.id == t.id }
                SettingRow(
                    title = t.name,
                    body = listOfNotNull(t.sport, t.league).joinToString("  ·  "),
                    value = SettingValue.Choice(if (on) "Following" else "Follow"),
                    onClick = { vm.follow(t, !on) },
                )
            }
        }
    }
}
