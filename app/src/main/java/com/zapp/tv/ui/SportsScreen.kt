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
import com.zapp.tv.data.SportEvent
import com.zapp.tv.data.SportTeam
import kotlinx.coroutines.launch

/**
 * Sports: the teams you follow, their matches live now, coming up and just played. Each match is
 * found in your TV guide; OK plays the channel it's on.
 */
@Composable
fun SportsScreen(vm: AppViewModel, focusTick: Int, showHeader: Boolean = true, onPlay: (Channel) -> Unit) {
    LaunchedEffect(Unit) { vm.refreshSports() }
    val scope = rememberCoroutineScope()
    val now = rememberNow(30_000)
    val timeFormat = rememberTimeFormat()
    var managing by remember { mutableStateOf(false) }
    var choose by remember { mutableStateOf<Pair<SportEvent, List<ProgrammeHit>>?>(null) }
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

    fun watch(e: SportEvent) = scope.launch {
        val hits = vm.channelsFor(e)
        when {
            hits.isEmpty() -> vm.showToast(if (e.start > now) "${e.title} isn't in your TV guide yet" else "Couldn't find ${e.title} in your TV guide")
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
    fullTable?.let { t ->
        FullTable(t) { fullTable = null }
        return
    }

    val teams = vm.followedTeams
    val followedLeagues = vm.followedLeagues
    val all = vm.fixtures
    val fights = vm.fights
    val groups = remember(all, now / 60_000) { dayGroups(all.filterNot { it.off }, now) }
    val fightRows = remember(fights, now / 60_000) { fightGroups(fights.filterNot { it.off }, now) }
    // A fight night that's on takes the big panel (unless one of your teams is playing), but only
    // when it's on one of your channels: there are often several boxing cards on at once.
    val liveFights = remember(fights, now / 60_000) { fights.filter { it.liveAt(now) && !it.off } }
    val heroFight by produceState<SportEvent?>(null, liveFights.map { it.id }) {
        value = liveFights.sortedBy { if (it.league == "UFC") 0 else 1 }.firstOrNull { vm.channelsFor(it).isNotEmpty() }
    }
    val hero = remember(all, now / 60_000, teams, heroFight) { heroMatch(all.filterNot { it.off }, teams, now, heroFight) }
    val firstId = if (hero != null) null else (groups.firstOrNull() ?: fightRows.firstOrNull())?.second?.firstOrNull()?.id
    val tables = vm.leagueTables
    val nothingFollowed = teams.isEmpty() && followedLeagues.isEmpty() && vm.followedFights.isEmpty()
    val leagueNames = followedLeagues.mapNotNull { c -> com.zapp.tv.data.FootballData.COMPETITIONS.firstOrNull { it.code == c }?.name } +
        com.zapp.tv.data.Sports.FIGHT_SPORTS.filter { it.id in vm.followedFights }.map { it.name }

    LazyColumn(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(22.dp),
        contentPadding = PaddingValues(start = if (showHeader) 40.dp else 28.dp, end = 40.dp, top = if (showHeader) 28.dp else 8.dp, bottom = 40.dp),
    ) {
        item(key = "head") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (showHeader) Text("Sports", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (nothingFollowed) "Follow leagues, teams, UFC or boxing to see what's on, and play it on the channel it's on." else (leagueNames + teams.map { it.name }).joinToString("  ·  "),
                        color = ZappColors.Dim,
                        fontSize = TextSize.Small,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (vm.fixturesLoading) {
                    ZappLoader(14.dp)
                    Spacer(Modifier.width(12.dp))
                }
                ZButton("Leagues", { leagues = true }, style = if (nothingFollowed) ButtonStyle.Primary else ButtonStyle.Secondary, focusRequester = if (firstId == null && hero == null) first else null)
                Spacer(Modifier.width(10.dp))
                ZButton(if (teams.isEmpty()) "Follow a team" else "Your teams", { managing = true }, style = ButtonStyle.Secondary)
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
        hero?.let { e ->
            item(key = "hero") {
                if (e.fight) FightHero(e, now, timeFormat, first, rememberGuideHit(vm, e)) { watch(e) }
                else MatchHero(vm, e, now, timeFormat, first, vm.matchGoals[e.id].orEmpty()) { watch(e) }
            }
        }
        groups.forEach { (label, events) ->
            item(key = "g:$label") {
                Column {
                    SectionLabel(label.uppercase())
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(events, key = { it.id }) { e ->
                            val live = e.liveAt(now)
                            MatchCard(e, now, timeFormat, if (e.id == firstId) first else null, live = live, hit = rememberGuideHit(vm, e), goals = vm.matchGoals[e.id].orEmpty()) { watch(e) }
                        }
                    }
                }
            }
        }
        if (vm.followedFights.isNotEmpty() && (fightRows.isNotEmpty() || !vm.sports.hasOwnKey)) {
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
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(events, key = { it.id }) { e ->
                            FightCard(e, now, timeFormat, if (e.id == firstId) first else null, hit = rememberGuideHit(vm, e)) { watch(e) }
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
        if (!nothingFollowed && groups.isEmpty() && fightRows.isEmpty() && !vm.fixturesLoading) {
            item(key = "none") {
                Text(
                    "No matches found for what you follow right now.",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Body,
                )
            }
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

/** Plays the channel when the match is on (or about to be); otherwise sets a reminder for it. */
private suspend fun playHit(vm: AppViewModel, h: ProgrammeHit, now: Long, onPlay: (Channel) -> Unit) {
    if (h.start > now + 15 * 60_000L) {
        vm.remindHit(h)
        return
    }
    vm.channelById(h.channelId)?.let(onPlay)
}

/** Live now, then each day ahead (Today, Tomorrow, then by name), then results from the last few days. */
private fun dayGroups(events: List<SportEvent>, now: Long): List<Pair<String, List<SportEvent>>> {
    val cal = java.util.Calendar.getInstance()
    fun dayIndex(t: Long): Int {
        cal.timeInMillis = now
        val y0 = cal.get(java.util.Calendar.YEAR); val d0 = cal.get(java.util.Calendar.DAY_OF_YEAR)
        cal.timeInMillis = t
        return (cal.get(java.util.Calendar.YEAR) - y0) * 365 + cal.get(java.util.Calendar.DAY_OF_YEAR) - d0
    }
    val live = events.filter { it.liveAt(now) }
    val ahead = events.filter { it.start > now && !it.liveAt(now) && !it.finished }
    val results = events.filter { it.finished && !it.liveAt(now) }.sortedByDescending { it.start }.take(20)
    val out = mutableListOf<Pair<String, List<SportEvent>>>()
    if (live.isNotEmpty()) out += "Live now" to live
    val nameFmt = java.text.SimpleDateFormat("EEEE d MMM", java.util.Locale.getDefault())
    ahead.groupBy { dayIndex(it.start) }.toSortedMap().forEach { (d, list) ->
        if (d > 7) return@forEach
        val label = when (d) { 0 -> "Today"; 1 -> "Tomorrow"; else -> nameFmt.format(list.first().start) }
        out += label to list.take(30)
    }
    if (results.isNotEmpty()) out += "Results" to results
    return out
}

/** Fights: live now, each of the next seven days, everything after that ("Later"), then the last week's results. */
private fun fightGroups(events: List<SportEvent>, now: Long): List<Pair<String, List<SportEvent>>> {
    val cal = java.util.Calendar.getInstance()
    fun dayIndex(t: Long): Int {
        cal.timeInMillis = now
        val y0 = cal.get(java.util.Calendar.YEAR); val d0 = cal.get(java.util.Calendar.DAY_OF_YEAR)
        cal.timeInMillis = t
        return (cal.get(java.util.Calendar.YEAR) - y0) * 365 + cal.get(java.util.Calendar.DAY_OF_YEAR) - d0
    }
    val live = events.filter { it.liveAt(now) }
    val ahead = events.filter { it.start > now && !it.liveAt(now) && !it.finished }.sortedBy { it.start }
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
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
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

@Composable
private fun SectionLabel(text: String) {
    Text(text, color = ZappColors.Brand2, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, modifier = Modifier.padding(bottom = 10.dp))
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
    val hit by produceState<ProgrammeHit?>(null, e.id) {
        value = if (e.finished) null else vm.channelsFor(e).firstOrNull()
    }
    return hit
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
 * The match to show big at the top: one of your teams live, then a fight night on one of your
 * channels ([fight]), then one of your teams coming up, then anything live or next.
 */
private fun heroMatch(events: List<SportEvent>, teams: List<SportTeam>, now: Long, fight: SportEvent? = null): SportEvent? {
    val pairs = events.filter { it.home != null && it.away != null }
    fun mine(e: SportEvent) = teams.any { t -> com.zapp.tv.data.FootballData.sameClub(t.name, e.home!!) || com.zapp.tv.data.FootballData.sameClub(t.name, e.away!!) }
    val live = pairs.filter { it.liveAt(now) }
    val next = pairs.filter { it.start > now && !it.finished && !it.liveAt(now) }.sortedBy { it.start }
    return live.firstOrNull(::mine)
        ?: fight
        ?: next.firstOrNull { mine(it) && it.start < now + 2 * 86_400_000L }
        ?: live.firstOrNull()
        ?: next.firstOrNull { it.start < now + 2 * 86_400_000L }
}

/** The big panel at the top of Sports: crests, score or kick-off, and where it's on. */
@Composable
private fun MatchHero(vm: AppViewModel, e: SportEvent, now: Long, timeFormat: java.text.DateFormat, requester: FocusRequester, goals: List<com.zapp.tv.data.MatchGoal> = emptyList(), onClick: () -> Unit) {
    val hc = rememberCrestColor(e.homeBadge) ?: ZappColors.Brand2
    val ac = rememberCrestColor(e.awayBadge) ?: ZappColors.Brand2
    val hit = rememberGuideHit(vm, e)
    val live = e.liveAt(now)
    val sc = scores(e)
    val scorers = if ((live || e.finished) && sc != null) goals else emptyList()
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(if (scorers.isNotEmpty()) 286.dp else 236.dp),
        focusRequester = requester,
        shape = RoundedCornerShape(18.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
        focusColor = ZappColors.Glass,
        ring = true,
        ringCorner = 18.dp,
    ) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(hc.copy(alpha = 0.38f), Color(0x22000000), ac.copy(alpha = 0.38f)))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x88000000)))))
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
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
                Column(Modifier.width(220.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if ((live || e.finished) && sc != null) {
                        Text("${sc.first}  –  ${sc.second}", fontSize = 46.sp, fontWeight = FontWeight.Bold)
                    } else {
                        Text(timeFormat.format(e.start), fontSize = 40.sp, fontWeight = FontWeight.Bold)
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
                    Spacer(Modifier.width(220.dp))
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
                } else {
                    Text(if (e.finished) "" else "Not in your TV guide yet", color = ZappColors.Faint, fontSize = TextSize.Small)
                }
            }
        }
        ColourStrip(hc, ac, Modifier.align(Alignment.BottomCenter))
    }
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
        Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
            if (badge != null) AsyncImage(model = badge, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(10.dp))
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

/** A match: crests either side of the score (or kick-off time), the competition, and the channel it's on. */
@Composable
fun MatchCard(
    e: SportEvent,
    now: Long,
    timeFormat: java.text.DateFormat,
    requester: FocusRequester? = null,
    live: Boolean = false,
    hit: ProgrammeHit? = null,
    /** Who scored and when (live and finished matches). */
    goals: List<com.zapp.tv.data.MatchGoal> = emptyList(),
    onClick: () -> Unit,
) {
    val hc = rememberCrestColor(e.homeBadge)
    val ac = rememberCrestColor(e.awayBadge)
    val sc = scores(e)
    val showScore = (live || e.finished) && sc != null
    val scorers = if (showScore) goals else emptyList()
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.width(300.dp).height(if (scorers.isNotEmpty()) 196.dp else 170.dp),
        focusRequester = requester,
        shape = RoundedCornerShape(14.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
        focusColor = ZappColors.Glass,
        ring = true,
        ringCorner = 14.dp,
    ) {
        if (e.thumb != null && e.home == null) {
            AsyncImage(model = e.thumb, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.5f, modifier = Modifier.fillMaxSize())
        }
        if (hc != null || ac != null) {
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf((hc ?: Color.Transparent).copy(alpha = 0.20f), Color.Transparent, (ac ?: Color.Transparent).copy(alpha = 0.20f)))))
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))))
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (e.id.startsWith("fd:") && e.thumb != null) {
                    AsyncImage(model = e.thumb, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text((e.league ?: e.sport).uppercase(), color = ZappColors.Faint, fontSize = TextSize.Tag, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                when {
                    live -> LiveChip(e)
                    e.finished -> Text("FT", color = ZappColors.Faint, fontSize = TextSize.Label, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.weight(1f))
            if (e.home != null && e.away != null) {
                val homeLost = e.finished && sc != null && sc.first < sc.second
                val awayLost = e.finished && sc != null && sc.second < sc.first
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CardSide(e.homeBadge, e.home, homeLost, Modifier.weight(1f))
                    Column(Modifier.width(84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (showScore) {
                            Text("${sc!!.first} – ${sc.second}", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Text(timeFormat.format(e.start), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(dayLabel(e.start, now), color = ZappColors.Dim, fontSize = TextSize.Tag)
                        }
                    }
                    CardSide(e.awayBadge, e.away, awayLost, Modifier.weight(1f))
                }
                if (scorers.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth()) {
                        ScorerLines(scorers.filter { it.home }, 2, Modifier.weight(1f), androidx.compose.ui.text.style.TextAlign.Center)
                        Spacer(Modifier.width(84.dp))
                        ScorerLines(scorers.filter { !it.home }, 2, Modifier.weight(1f), androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            } else {
                Text(e.title, fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(18.dp)) {
                if (hit != null && !e.finished) {
                    if (hit.channelLogo != null) {
                        AsyncImage(model = hit.channelLogo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.height(16.dp).widthIn(max = 36.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(hit.channelName, color = ZappColors.Dim, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                } else {
                    Text(
                        when {
                            e.finished -> "Full time  ·  ${dayLabel(e.start, now)}"
                            live -> "On now  ·  OK to watch"
                            else -> "Not in your guide yet"
                        },
                        color = ZappColors.Faint,
                        fontSize = TextSize.Small,
                    )
                }
            }
        }
        if (hc != null && ac != null) ColourStrip(hc, ac, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun CardSide(badge: String?, name: String, lost: Boolean, modifier: Modifier) {
    Column(modifier.graphicsLayer { alpha = if (lost) 0.5f else 1f }, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            if (badge != null) AsyncImage(model = badge, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.height(6.dp))
        Text(name, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------------------- fight look

/** "UFC  ·  UFC 335", "BOXING  ·  ZUFFA BOXING 7", or just "BOXING". */
private fun fightLabel(e: SportEvent): String {
    val event = com.zapp.tv.data.Sports.fightEventName(e.title)?.takeIf { e.home != null && !it.equals(e.league, ignoreCase = true) }
    return listOfNotNull(e.league ?: "Fight", event).joinToString("  ·  ").uppercase()
}

/** The channel a fight is on, as a small tag. */
@Composable
private fun TvTag(hit: ProgrammeHit) {
    Row(
        Modifier.clip(RoundedCornerShape(6.dp)).background(ZappColors.GlassHigh).padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hit.channelLogo != null) {
            AsyncImage(model = hit.channelLogo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.height(14.dp).widthIn(max = 32.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(hit.channelName, color = ZappColors.Text, fontSize = TextSize.Tag, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * A fight: the two fighters either side of the start time over the event's picture, the channel
 * it's on when it's in your guide, and once it's over, how it ended.
 */
@Composable
fun FightCard(
    e: SportEvent,
    now: Long,
    timeFormat: java.text.DateFormat,
    requester: FocusRequester? = null,
    hit: ProgrammeHit? = null,
    onClick: () -> Unit,
) {
    val live = e.liveAt(now)
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.width(300.dp).height(170.dp),
        focusRequester = requester,
        shape = RoundedCornerShape(14.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
        focusColor = ZappColors.Glass,
        ring = true,
        ringCorner = 14.dp,
    ) {
        if (e.thumb != null) {
            AsyncImage(model = e.thumb, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.35f, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x33000000), Color(0xCC000000)))))
        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(fightLabel(e), color = ZappColors.Faint, fontSize = TextSize.Tag, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                when {
                    live -> LiveChip(e)
                    e.finished -> Text("RESULT", color = ZappColors.Faint, fontSize = TextSize.Label, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            if (e.home != null && e.away != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FighterName(e.home, Modifier.weight(1f))
                    Column(Modifier.width(84.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (e.finished) {
                            Text("vs", color = ZappColors.Dim, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold)
                        } else {
                            Text(timeFormat.format(e.start), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(dayLabel(e.start, now), color = ZappColors.Dim, fontSize = TextSize.Tag)
                        }
                    }
                    FighterName(e.away, Modifier.weight(1f))
                }
            } else {
                Text(e.title, fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!e.finished) Text("${dayLabel(e.start, now)}  ·  ${timeFormat.format(e.start)}", color = ZappColors.Dim, fontSize = TextSize.Small)
            }
            Spacer(Modifier.weight(1f))
            when {
                e.finished -> Text(
                    e.result?.takeIf { it.isNotBlank() } ?: "Result to follow  ·  ${dayLabel(e.start, now)}",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Tag,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                hit != null -> TvTag(hit)
                else -> Text(if (live) "On now  ·  not in your guide" else "Not in your guide yet", color = ZappColors.Faint, fontSize = TextSize.Small)
            }
        }
    }
}

@Composable
private fun FighterName(name: String, modifier: Modifier) {
    Text(
        name,
        modifier = modifier,
        fontSize = TextSize.Body,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
    )
}

/** The big panel at the top of Sports for a fight night that's on: the fighters, and where to watch it. */
@Composable
fun FightHero(e: SportEvent, now: Long, timeFormat: java.text.DateFormat, requester: FocusRequester, hit: ProgrammeHit?, onClick: () -> Unit) {
    val live = e.liveAt(now)
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(236.dp),
        focusRequester = requester,
        shape = RoundedCornerShape(18.dp),
        focusScale = 1f,
        restColor = ZappColors.Glass,
        focusColor = ZappColors.Glass,
        ring = true,
        ringCorner = 18.dp,
    ) {
        if (e.thumb != null) {
            AsyncImage(model = e.thumb, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.45f, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x44000000), Color(0xCC000000)))))
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(fightLabel(e), color = ZappColors.Dim, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp)
            Spacer(Modifier.weight(1f))
            if (e.home != null && e.away != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(e.home, modifier = Modifier.weight(1f), fontSize = TextSize.Title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Column(Modifier.width(220.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (live) {
                            Text("vs", fontSize = 40.sp, fontWeight = FontWeight.Bold)
                        } else {
                            Text(timeFormat.format(e.start), fontSize = 40.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(4.dp))
                        if (live) LiveChip(e) else Text(dayLabel(e.start, now).uppercase(), color = ZappColors.Dim, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp)
                    }
                    Text(e.away, modifier = Modifier.weight(1f), fontSize = TextSize.Title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            } else {
                Text(e.title, fontSize = TextSize.Title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(6.dp))
                if (live) LiveChip(e) else Text("${dayLabel(e.start, now)}  ·  ${timeFormat.format(e.start)}", color = ZappColors.Dim, fontSize = TextSize.Small)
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
                } else {
                    Text("Not in your TV guide yet", color = ZappColors.Faint, fontSize = TextSize.Small)
                }
            }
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
        modifier = Modifier.width(width).height(height),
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
                        Text(timeFormat.format(e.start), color = Color.White, fontSize = 17.sp * k, fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(dayLabel(e.start, now), color = Color.White.copy(alpha = 0.7f), fontSize = TextSize.Tag, maxLines = 1)
                    }
                }
                HomeSide(e.awayBadge, e.away.orEmpty(), 30.dp * k, Modifier.weight(1f))
            }
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    hit != null && !e.finished -> hit.channelName
                    e.finished -> "Full time  ·  ${dayLabel(e.start, now)}"
                    else -> "Not in your guide yet"
                },
                color = Color.White.copy(alpha = if (hit != null && !e.finished) 0.85f else 0.55f),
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
    onClick: () -> Unit,
) {
    val k = width / 208.dp
    val height = width / WideAspect
    val live = e.liveAt(now)
    val accent = if (e.league == "Boxing") Color(0xFF5C4614) else Color(0xFF5E1A26)
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.width(width).height(height),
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
                if (live) LiveChip(e)
            }
            Spacer(Modifier.weight(1f))
            if (e.home != null && e.away != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HomeFighter(e.home, k, Modifier.weight(1f))
                    Column(Modifier.width(64.dp * k), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (live) {
                            Text("vs", color = Color.White, fontSize = 17.sp * k, fontWeight = FontWeight.Bold)
                        } else {
                            Text(timeFormat.format(e.start), color = Color.White, fontSize = 17.sp * k, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(dayLabel(e.start, now), color = Color.White.copy(alpha = 0.7f), fontSize = TextSize.Tag, maxLines = 1)
                        }
                    }
                    HomeFighter(e.away, k, Modifier.weight(1f))
                }
            } else {
                Text(e.title, color = Color.White, fontSize = TextSize.Small * k, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (!live) Text("${dayLabel(e.start, now)}  ·  ${timeFormat.format(e.start)}", color = Color.White.copy(alpha = 0.7f), fontSize = TextSize.Tag)
            }
            Spacer(Modifier.weight(1f))
            Text(
                when {
                    hit != null -> hit.channelName
                    live -> "On now  ·  not in your guide"
                    else -> "Not in your guide yet"
                },
                color = Color.White.copy(alpha = if (hit != null) 0.85f else 0.55f),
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
            .background(if (mine) ZappColors.Brand2.copy(alpha = 0.22f) else Color.Transparent)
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
        LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 40.dp), modifier = Modifier.widthIn(max = 720.dp)) {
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
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 40.dp)) {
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
