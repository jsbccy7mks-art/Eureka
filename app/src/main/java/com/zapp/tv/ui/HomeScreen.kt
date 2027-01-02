@file:OptIn(ExperimentalComposeUiApi::class)

package com.zapp.tv.ui

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.zapp.tv.addons.CatalogRef
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.data.ChannelRow
import com.zapp.tv.data.WatchProgress
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.sync.withPermit
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed

private data class HomeFocus(val rowKey: String, val itemKey: String)


/** A long press on a card: options for its row (and for that title, in Continue watching). */
/** Set when Zapp has just opened (or the profile changed): Home then starts on Continue watching. */
/** Home has loaded enough to show (the opening animation ends then). */
object HomeReady {
    var ready = false
}

object StartFocus {
    var fresh = true
}

/** Little dots on the sidebar: new episodes of series in your library. */
object SideBadges {
    var newEpisodes by androidx.compose.runtime.mutableIntStateOf(0)
}

/** True while something full screen is on top of the page (Rate films, What's new…), so the page underneath never takes focus. */
object OverlayFocus {
    var open by androidx.compose.runtime.mutableStateOf(false)
}

private data class RowOptions(val rowId: String, val progress: WatchProgress? = null, val meta: MetaPreview? = null)

fun WatchProgress.asPreview() =
    MetaPreview(metaId, type, name, poster, "poster", background, null, null, null, null, emptyList())

/**
 * Home: a large header for whatever you're resting on, with your chosen add-on catalogues below
 * it. Continue watching always sits first. Hold OK on any card to resize, reshape, move or
 * hide its row.
 */
@Composable
fun HomeScreen(
    vm: AppViewModel,
    playback: Playback,
    focusTick: Int,
    mvm: MediaViewModel,
    onOpenTitle: (MetaPreview) -> Unit,
    onResume: (WatchProgress) -> Unit,
    onOpenAddons: () -> Unit,
    onOpenCollection: (Long) -> Unit = {},
    /** The Collections page (Showcase's "Explore all" on a collections row). */
    onOpenCollections: () -> Unit = {},
    onPlayChannel: (com.zapp.tv.data.Channel) -> Unit = {},
    onRateAFew: () -> Unit = {},
    /** What's playing in Music: a small bar beside the clock while something is. */
    music: MusicPlayer? = null,
) {
    val addons by mvm.addons.collectAsState()
    val continueAll by mvm.continueWatching.collectAsState()
    // Continue watching is only what you've started; next episodes you haven't are in Up next.
    val continueItems = remember(continueAll) { continueAll.filter { (it.percent ?: 0.0) >= 0 } }
    // Kids profiles: no add-on catalogues on Home, just family titles from TMDB (their sources still
    // come from the same add-ons as everyone's).
    val kids = mvm.isKids
    val catalogs by produceState(emptyList<CatalogRef>(), addons, kids, mvm.top10Version) { value = if (kids) emptyList() else mvm.catalogs(null) }

    val layout = remember(catalogs, mvm.settings.homeRowsJson, kids) { if (kids) mvm.kidsLayout() else mvm.homeLayout(catalogs) }
    val kidsCert = if (kids) mvm.kidsCert else ""
    // The kids rows, each filled in as it arrives.
    val kidsRows by produceState(emptyMap<String, MediaViewModel.KidsRow>(), kids, kidsCert) {
        value = emptyMap()
        if (!kids || !mvm.tmdb.enabled) return@produceState
        // Top rows first: a few at a time, in order, so the first ones are ready soonest.
        val gate = kotlinx.coroutines.sync.Semaphore(3)
        kotlinx.coroutines.coroutineScope {
            KIDS_ROWS.forEach { (id, _) ->
                launch {
                    for (wait in listOf(0L, 20_000L, 60_000L)) {
                        delay(wait)
                        val got = gate.withPermit { runCatching { mvm.kidsRow(id) }.getOrNull() }
                        if (got != null && got.items.isNotEmpty()) value = value + (id to got)
                        if ((got?.items?.size ?: 0) >= 3) break
                    }
                }
            }
        }
    }
    // See all, for a kids row: its id and name.
    var seeAll by remember { mutableStateOf<Pair<String, String>?>(null) }
    var gridTick by remember { mutableIntStateOf(0) }
    // Rows further down are got ready now, so they're already there when you scroll to them.
    LaunchedEffect(layout) { mvm.warmRows(catalogs.filter { c -> layout.any { it.id == c.key && it.on } }, layout.filter { it.landscape }.mapTo(HashSet()) { it.id }) }
    // Smart rows: what to suggest from what you've watched and saved.
    val libraryItems by mvm.library.collectAsState()
    val seed = continueItems.firstOrNull()?.asPreview() ?: libraryItems.firstOrNull()?.let { MetaPreview(it.metaId, it.type, it.name, it.poster, "poster", null, null, null, null, null, emptyList()) }
    // Smart rows that come back short (a bad moment online) are tried again a few times.
    val because by retrying<Pair<String, List<MetaPreview>>?>(null, mvm.watchedTitles.collectAsState().value.size, java.time.LocalDate.now().toEpochDay(), enough = { it != null }) { mvm.becauseYouWatched() }
    // Rows from your ratings.
    // Picks: today's suggestions, each with its reason (shown over the picture as you move along).
    val forYouPicks by retrying(emptyList<MediaViewModel.Pick>(), mvm.tasteVersion, enough = { it.isNotEmpty() || !mvm.tmdb.enabled }) { mvm.forYouPicks() }
    val forYou = forYouPicks.map { it.meta }
    val hasTaste by produceState<Boolean?>(null, mvm.tasteVersion) { value = runCatching { !mvm.tasteModel().empty }.getOrNull() }
    // Your separate tastes, each its own row.
    val clusters by retrying(emptyList<com.zapp.tv.data.Taste.Cluster>(), mvm.tasteVersion, enough = { true }) { if (kids) emptyList() else mvm.tasteClusters() }
    val tasteRows by retrying(emptyMap<String, List<MediaViewModel.Pick>>(), clusters, enough = { m -> m.values.all { it.size >= 3 } }) {
        clusters.mapIndexed { i, c -> "$TASTE_ROW$i" to mvm.picks(MediaViewModel.PicksQuery(cluster = c.genres), 15) }.toMap()
    }
    val reasons = remember(forYouPicks, tasteRows) { (forYouPicks + tasteRows.values.flatten()).associate { it.meta.id to it.reason } }
    val loved by retrying<Pair<String, List<MetaPreview>>?>(null, mvm.tasteVersion, enough = { it != null || mvm.ratings.all().none { r -> r.rating == com.zapp.tv.data.Rating.Love } }) { mvm.becauseYouLoved() }
    val gems by retrying(emptyList<MetaPreview>(), mvm.tasteVersion, enough = { it.size >= 3 }) { mvm.hiddenGems() }
    // The time of year's row (Christmas from mid-November), a fresh set each day.
    val season = remember { mvm.currentSeason() }
    val seasonPicks by retrying(emptyList<MetaPreview>(), mvm.tasteVersion, season?.key, enough = { it.size >= 3 || season == null }) { mvm.seasonalPicks() }
    // Series that have just started: looked up again every three hours, so a big one is here the day it comes out.
    val sinceNewSeries by produceState(System.currentTimeMillis() / NEW_SERIES_MS) {
        while (true) {
            delay(60_000L)
            value = System.currentTimeMillis() / NEW_SERIES_MS
        }
    }
    val newSeriesOn = !kids && layout.any { it.id == NEW_SERIES_ROW && it.on }
    val justStarted by retrying(emptyList<MediaViewModel.JustStarted>(), newSeriesOn, sinceNewSeries, enough = { (it.size >= 8 && mvm.newSeriesWhole) || !newSeriesOn || !mvm.tmdb.enabled }) {
        if (newSeriesOn) mvm.newSeries() else emptyList()
    }
    val newSeries = remember(justStarted) { justStarted.map { it.meta } }
    // What these rows show goes to the account with the Home layout, so the Mac app and the website can show them too.
    LaunchedEffect(forYou, loved, gems, seasonPicks, tasteRows, clusters, newSeries) {
        if (kids) return@LaunchedEffect
        delay(3_000)
        mvm.homeShows(
            buildMap {
                if (forYou.isNotEmpty()) put(FOR_YOU_ROW, "For you" to forYou)
                loved?.let { put(LOVED_ROW, "Because you loved ${it.first}" to it.second) }
                if (gems.size >= 3) put(GEMS_ROW, "Hidden gems for you" to gems)
                if (season != null && seasonPicks.size >= 3) put(SEASON_ROW, season.title to seasonPicks)
                if (newSeries.size >= 3) put(NEW_SERIES_ROW, "New series" to newSeries)
                clusters.forEachIndexed { i, c ->
                    val picks = tasteRows["$TASTE_ROW$i"].orEmpty().map { it.meta }
                    if (picks.size >= 3) put("$TASTE_ROW$i", "More ${c.name} for you" to picks)
                }
            },
        )
    }
    // "For you" starts once there are a few ratings to go on; until then, the nudge to rate.
    val ratedCount = mvm.ratings.all().size
    // No taste yet (nothing rated or watched through): the nudge to rate a few instead.
    val noRatings = hasTaste == false && ratedCount < 5
    val queued = continueAll.filter { (it.percent ?: 0.0) < 0 }
    val finishedEpisodes by mvm.finishedEpisodes.collectAsState()
    // Worked out again every half hour too, so "Tomorrow" becomes "New" with Home left open.
    val halfHour by produceState(System.currentTimeMillis() / 1_800_000L) {
        while (true) {
            delay(60_000L)
            value = System.currentTimeMillis() / 1_800_000L
        }
    }
    val upNext by retrying(emptyList<MediaViewModel.UpNextItem>(), libraryItems.map { it.metaId }, queued.map { it.videoId }, finishedEpisodes, halfHour, mvm.upNextVersion, mvm.settings.upNextSoonDays, enough = { true }) { mvm.upNext(libraryItems, queued) }
    // Watch later: what you saved and haven't played in Axon yet, the one waiting longest first.
    val playedBefore by mvm.lastWatched.collectAsState()
    val libraryPreviews = libraryItems.filter { it.metaId !in playedBefore }.sortedBy { it.addedAt }
        .map { MetaPreview(it.metaId, it.type, it.name, it.poster, "poster", null, null, null, null, null, emptyList()) }

    // Your teams: what's on now or in the next 24 hours.
    LaunchedEffect(Unit) { vm.refreshSports() }
    val sportsSoon = vm.fixtures.filter { val n = System.currentTimeMillis(); it.liveAt(n) || (it.ahead(n) && it.start < n + 24 * 3_600_000L) }.take(10)
    // Fights: on now, then the week ahead.
    val fightsSoon = vm.fights.filter { val n = System.currentTimeMillis(); !it.off && (it.liveAt(n) || (it.ahead(n) && it.start < n + 7 * 86_400_000L)) }
        .sortedWith(compareBy({ !it.liveAt(System.currentTimeMillis()) }, { it.start })).take(20)
    val sportsScope = rememberCoroutineScope()
    // Public lists you've added (MDBList, Trakt): fetched once, then kept.
    LaunchedEffect(layout) { mvm.loadListRows(layout.filter { it.on && it.id.startsWith("list:") }.map { it.id }) }
    val rows = layout.filter { r ->
        r.on && when (r.id) {
            CONTINUE_ROW -> continueItems.isNotEmpty()
            BECAUSE_ROW -> because != null
            FOR_YOU_ROW -> hasTaste != null && ((forYou.isNotEmpty() && !noRatings) || (noRatings && mvm.tmdb.enabled))
            LOVED_ROW -> loved != null && (!kids || loved?.second.orEmpty().count { mvm.kidsOk(it) } >= 3)
            GEMS_ROW -> gems.size >= 3
            SEASON_ROW -> season != null && seasonPicks.size >= 3
            NEW_SERIES_ROW -> newSeries.size >= 3
            NEW_EPISODES_ROW -> upNext.isNotEmpty()
            LIBRARY_ROW -> libraryPreviews.isNotEmpty()
            COLLECTIONS_ROW -> mvm.collections.isNotEmpty()
            SPORTS_ROW -> !mvm.isKids && sportsSoon.isNotEmpty()
            FIGHTS_ROW -> !mvm.isKids && fightsSoon.isNotEmpty()
            else -> when {
                r.id.startsWith(TASTE_ROW) -> (tasteRows[r.id]?.size ?: 0) >= 3 && clusters.size > r.id.removePrefix(TASTE_ROW).toInt()
                r.id.startsWith("kids:") -> (kidsRows[r.id]?.items?.size ?: 0) >= 3
                r.id.startsWith("collections:") -> mvm.collectionShelf(r.id.removePrefix("collections:")) != null
                r.id.startsWith("list:") -> mvm.listRowItems[r.id].orEmpty().isNotEmpty()
                else -> catalogs.any { it.key == r.id }
            }
        }
    }

    // The Showcase look puts a featured title across the top of Home: today's pick from the first
    // catalogue (a different one each day), or the first of a kids profile's rows.
    val showcase = LookState.look == Look.Showcase
    val heroFocus = remember { FocusRequester() }
    val firstCatalogRef = if (showcase && !kids) rows.firstNotNullOfOrNull { r -> catalogs.firstOrNull { it.key == r.id } } else null
    val catalogPick by produceState<MetaPreview?>(null, firstCatalogRef?.key) {
        val ref = firstCatalogRef ?: return@produceState
        val list = mvm.cachedPage(ref) ?: runCatching { mvm.page(ref, 0) }.getOrNull().orEmpty()
        val pool = list.filter { it.background != null }.ifEmpty { list }.take(6)
        value = if (pool.isEmpty()) null else pool[(java.time.LocalDate.now().toEpochDay() % pool.size).toInt()]
    }
    val kidsPick = if (showcase && kids) kidsRows.values.firstNotNullOfOrNull { it.items.firstOrNull() } else null
    var heroMeta by remember { mutableStateOf<MetaPreview?>(null) }
    // Once chosen it stays, so the header doesn't change under you as the rest of Home fills in.
    val heroCandidate = kidsPick ?: catalogPick
    LaunchedEffect(heroCandidate?.id) { if (heroMeta == null && heroCandidate != null) heroMeta = heroCandidate }
    val hasHero = showcase && heroMeta != null

    // Focus moves are kept out of this screen's own drawing (read only where they're used), so moving
    // one card along doesn't rebuild every row on Home.
    val focusedState = remember { mutableStateOf<HeroItem?>(null) }
    var focused by focusedState
    val lastFocusState = remember { mutableStateOf<HomeFocus?>(null) }
    var lastFocus by lastFocusState
    // The posters of the next two rows are ready to be drawn before you come to them.
    val layoutNow by androidx.compose.runtime.rememberUpdatedState(layout.filter { it.on })
    val catalogsNow by androidx.compose.runtime.rememberUpdatedState(catalogs)
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { lastFocusState.value?.rowKey }.collectLatest { key ->
            delay(200)
            while (Motion.held) delay(80)
            val i = layoutNow.indexOfFirst { it.id == key }
            for (r in layoutNow.drop(i + 1).take(2)) {
                val ref = catalogsNow.firstOrNull { it.key == r.id } ?: continue
                mvm.cachedPage(ref)?.let { mvm.postersAhead(listOf(it), r.landscape, r.size) }
            }
        }
    }
    // (A card that isn't a title, like a match, clears the header: then only [lastFocus] says something has focus.)
    val hasFocused by remember { androidx.compose.runtime.derivedStateOf { focusedState.value != null || lastFocusState.value != null } }
    // The opening animation (and the profile switching screen) waits for this: the first few rows
    // are filled and something on Home has focus.
    val settled = rows.size >= minOf(3, layout.count { it.on })
    LaunchedEffect(hasFocused, settled) {
        if (hasFocused && settled) {
            delay(500)
            HomeReady.ready = true
        }
    }
    var pending by remember { mutableStateOf<HomeFocus?>(null) }
    val focusScope = rememberCoroutineScope()

    /** After a row is hidden: the row that was below it (or above, at the bottom) takes focus. */
    fun focusNeighbourRow(rowId: String) {
        val i = rows.indexOfFirst { it.id == rowId }
        val target = rows.getOrNull(i + 1) ?: rows.getOrNull(i - 1) ?: return
        focusScope.launch {
            delay(250)
            pending = HomeFocus(target.id, if (target.id == CONTINUE_ROW) continueItems.firstOrNull()?.videoId.orEmpty() else "")
        }
    }

    /**
     * Puts focus on [target] shortly (once the row has changed). If no card takes it (the card has gone), the top of
     * Home does, so focus is never left stranded, for instance on the buttons beside the clock.
     */
    fun focusSoon(target: HomeFocus?, wait: Long = 300) {
        focusScope.launch {
            delay(wait)
            val first = rows.firstOrNull()
            val top = first?.let { HomeFocus(it.id, if (it.id == CONTINUE_ROW) continueItems.firstOrNull()?.videoId.orEmpty() else "") }
            val set = target ?: top
            pending = set
            delay(900)
            if (set != null && pending == set) pending = top // nothing picked it up
        }
    }

    /** After a Continue watching card goes (removed, or watched): the card beside it takes focus. */
    fun focusNeighbourCard(videoId: String) {
        // What the row shows: in the Showcase look a title appears once, however many of its episodes are in the list.
        val shown = if (showcase) continueItems.distinctBy { it.metaId } else continueItems
        val metaId = continueItems.firstOrNull { it.videoId == videoId }?.metaId
        val i = shown.indexOfFirst { it.videoId == videoId || (metaId != null && it.metaId == metaId) }
        val next = shown.getOrNull(i + 1) ?: shown.getOrNull(i - 1)
        focusSoon(
            if (next != null) HomeFocus(CONTINUE_ROW, next.videoId) else {
                val r = rows.indexOfFirst { it.id == CONTINUE_ROW }
                rows.getOrNull(r + 1)?.let { HomeFocus(it.id, "") }
            },
        )
    }
    var handledTick by remember { mutableIntStateOf(focusTick) }
    var options by remember { mutableStateOf<RowOptions?>(null) }
    val emptyFocus = remember { FocusRequester() }

    // Home never plays live TV in the background.
    LaunchedEffect(Unit) { if (playback.channel != null) playback.stop() }

    // Where focus goes:
    // - first start, and whenever Continue watching shows up before you've moved: its first card,
    //   so the row is always in view at the top (it may load after the catalogues);
    // - back from a title or the player: the card you were on.
    val movesState = remember { mutableIntStateOf(0) }
    var moves by movesState
    val fresh by remember { androidx.compose.runtime.derivedStateOf { movesState.intValue <= 1 } }
    val firstRowId = rows.firstOrNull()?.id
    LaunchedEffect(focusTick, firstRowId, OverlayFocus.open, hasHero) {
        val tickChanged = focusTick != handledTick
        handledTick = focusTick
        // A See all grid is open: it looks after its own focus.
        if (seeAll != null) {
            if (tickChanged) gridTick++
            return@LaunchedEffect
        }
        val first = rows.firstOrNull()
        val start = when {
            // Showcase: the header's Play button.
            hasHero -> HomeFocus(HERO_ROW, "")
            first == null -> null
            first.id == CONTINUE_ROW -> HomeFocus(first.id, continueItems.firstOrNull()?.videoId.orEmpty())
            else -> HomeFocus(first.id, "")
        }
        val target = when {
            StartFocus.fresh && start != null -> start.also { StartFocus.fresh = false }
            tickChanged && lastFocus != null && moves > 1 -> lastFocus
            moves <= 1 -> start
            else -> null
        }
        if (OverlayFocus.open) return@LaunchedEffect
        if (target != null && target.rowKey == HERO_ROW) {
            // The header isn't a row: it takes focus itself (once it has been drawn).
            pending = null
            delay(80)
            heroFocus.tryRequest()
        } else if (target != null) pending = target else if (rows.isEmpty()) emptyFocus.tryRequest()
    }

    // Back from further down first returns to the top row; Back again goes to the sidebar.
    var topTick by remember { mutableIntStateOf(0) }
    val firstRowKey = rows.firstOrNull()?.id
    // (With the Showcase header, the header is the top.)
    val topKey = if (hasHero) HERO_ROW else firstRowKey
    val atTop by remember(topKey) { androidx.compose.runtime.derivedStateOf { lastFocusState.value == null || lastFocusState.value?.rowKey == topKey } }
    androidx.activity.compose.BackHandler(enabled = !atTop && rows.isNotEmpty()) {
        val first = rows.firstOrNull() ?: return@BackHandler
        topTick++
        // (With the Showcase header, the layout scrolls to the top and the header takes focus: topTick.)
        if (!hasHero) {
            pending = if (first.id == CONTINUE_ROW) HomeFocus(first.id, continueItems.firstOrNull()?.videoId.orEmpty()) else HomeFocus(first.id, "")
        }
    }

    // Showcase: a row of mood tiles after the first few rows (it needs the film database, for the picks).
    val moodsAt = if (showcase && !kids && mvm.tmdb.enabled && rows.size >= 3) 3 else -1
    val moodList = remember { com.zapp.tv.data.Taste.moods.filter { it.id != "any" }.map { it.id to it.label } }
    val homeItems: androidx.compose.foundation.lazy.LazyListScope.(List<HomeRowSetting>) -> Unit = { list ->
        items(list, key = { it.id }) { row ->
            if (row.id == CONTINUE_ROW) {
                ContinueRow(
                    title = row.name ?: "Continue watching",
                    art = mvm.showArt,
                    items = continueItems,
                    size = row.size,
                    pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey,
                    onPendingDone = { pending = null },
                    onFocusItem = { p ->
                        val a = mvm.showArt[p.metaId]
                        focused = HeroItem(p.asPreview().copy(name = a?.name?.takeIf { p.name.startsWith("tt") || p.name.isBlank() } ?: p.name, logo = a?.logo, background = a?.background ?: p.background), "Continue watching", p)
                        lastFocus = HomeFocus(row.id, p.videoId)
                        moves++
                    },
                    onClick = onResume,
                    onLongPress = { p ->
                        val a = mvm.showArt[p.metaId]
                        options = RowOptions(row.id, p, p.asPreview().copy(name = a?.name?.takeIf { p.name.startsWith("tt") || p.name.isBlank() } ?: p.name))
                    },
                )
            } else if (row.id == SPORTS_ROW) {
                Column {
                    RowHeader(row.name ?: "Your teams", "live and the next 24 hours")
                    val now = System.currentTimeMillis()
                    val tf = rememberTimeFormat()
                    TvRow(
                        modifier = Modifier.fillMaxWidth().softRightEdge(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(start = RowInset, end = RowInset),
                    ) {
                        items(sportsSoon, key = { it.id }) { e ->
                            // A match isn't a title: the header lets go of the last title (and its trailer).
                            Box(Modifier.onFocusChanged { if (it.hasFocus) { lastFocus = HomeFocus(row.id, e.id); focused = null; moves++ } }) {
                                HomeMatchCard(e, now, tf, cardWidth(row.size, true), live = e.liveAt(now), hit = rememberGuideHit(vm, e), where = vm.whereOn(e), services = vm.sportsServices) {
                                    sportsScope.launch {
                                        val hits = vm.channelsFor(e)
                                        val h = hits.firstOrNull()
                                        when {
                                            h == null -> vm.showToast(whereToast(e, vm.whereOn(e), now, tf) ?: "Couldn't find ${e.title} in your TV guide")
                                            h.start > now + 15 * 60_000L -> vm.showToast("${e.title} starts at ${tf.format(h.start)} on ${h.channelName}")
                                            else -> vm.channelById(h.channelId)?.let(onPlayChannel)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (row.id == FIGHTS_ROW) {
                Column {
                    RowHeader(row.name ?: "Fights", "on now and the week ahead")
                    val now = System.currentTimeMillis()
                    val tf = rememberTimeFormat()
                    TvRow(
                        modifier = Modifier.fillMaxWidth().softRightEdge(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(start = RowInset, end = RowInset),
                    ) {
                        items(fightsSoon, key = { it.id }) { e ->
                            Box(Modifier.onFocusChanged { if (it.hasFocus) { lastFocus = HomeFocus(row.id, e.id); focused = null; moves++ } }) {
                                HomeFightCard(e, now, tf, cardWidth(row.size, true), hit = rememberGuideHit(vm, e), where = vm.whereOn(e), services = vm.sportsServices) {
                                    sportsScope.launch {
                                        val h = vm.channelsFor(e).firstOrNull()
                                        when {
                                            h == null -> vm.showToast(whereToast(e, vm.whereOn(e), now, tf) ?: "Couldn't find ${e.title} in your TV guide")
                                            h.start > now + 15 * 60_000L -> vm.showToast("${e.title} starts at ${tf.format(h.start)} on ${h.channelName}")
                                            else -> vm.channelById(h.channelId)?.let(onPlayChannel)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (row.id == COLLECTIONS_ROW || row.id.startsWith("collections:")) {
                val shelf = mvm.collectionShelf(if (row.id == COLLECTIONS_ROW) "yours" else row.id.removePrefix("collections:"))
                val shelfItems = shelf?.items.orEmpty()
                val shelfTitle = row.name ?: shelf?.title ?: "Your collections"
                if (showcase) {
                    // Showcase: the shelf's title and a line about it on the left, its collections beside it.
                    val previews = remember(shelfItems) {
                        shelfItems.map { c ->
                            MetaPreview(
                                "collection:${c.id}", "collection", c.name, c.poster, "poster", c.backdrop, null,
                                c.note ?: if (c.yours > 0) "${c.yours} of yours in this collection" else null,
                                null, null, emptyList(),
                            )
                        }
                    }
                    ShowcaseRow(
                        mvm = mvm,
                        title = shelfTitle,
                        subtitle = null,
                        items = previews,
                        posterWidth = showcasePosterWidth(row.size),
                        gap = FocusStyle.rowGap(row.size),
                        pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey?.let { if (it.isEmpty()) it else "collection:$it" },
                        onPendingDone = { pending = null },
                        onFocusItem = { m ->
                            val id = m.id.removePrefix("collection:")
                            id.toLongOrNull()?.let { mvm.prefetchTheme(it, m.name) }
                            focused = HeroItem(m, shelfTitle)
                            lastFocus = HomeFocus(row.id, id)
                            moves++
                        },
                        onOpen = { m -> m.id.removePrefix("collection:").toLongOrNull()?.let(onOpenCollection) },
                        onLongPress = { _ -> options = RowOptions(row.id) },
                        panel = {
                            SpotlightPanel(
                                title = shelfTitle,
                                blurb = "Sagas and film series, gathered in one place.",
                                onFocus = { lastFocus = HomeFocus(row.id, ""); moves++ },
                                onExplore = onOpenCollections,
                            )
                        },
                        panelWidth = 300.dp,
                    )
                } else Column {
                    RowHeader(shelfTitle)
                    val w = cardWidth(row.size, true)
                    val extra = w + 24.dp
                    RowScrolling(RowInset + extra, further = w + 12.dp) {
                        TvRow(
                            modifier = Modifier.extendLeft(extra).fadeLeftOf(extra + RowInset),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(start = RowInset + extra, end = RowInset),
                        ) {
                            items(shelfItems, key = { it.id }) { c ->
                                // Hold OK: the row's own settings, like every other row.
                                CollectionCard(c, w, onLongClick = { options = RowOptions(row.id) }, onFocus = {
                                    mvm.prefetchTheme(c.id, c.name)
                                    val line = c.note ?: if (c.yours > 0) "${c.yours} of yours in this collection" else null
                                    focused = HeroItem(MetaPreview("collection:${c.id}", "collection", c.name, c.poster, "poster", c.backdrop, null, line, null, null, emptyList()), shelfTitle)
                                    lastFocus = HomeFocus(row.id, c.id.toString())
                                    moves++
                                }) { onOpenCollection(c.id) }
                            }
                        }
                    }
                }
            } else if (row.id == FOR_YOU_ROW && (forYou.isEmpty() || noRatings)) {
                // No ratings yet: a nudge to rate a few, so "For you" can start.
                Column {
                    RowHeader(row.name ?: "For you")
                    Box(Modifier.padding(start = RowInset)) {
                        FocusSurface(
                            onClick = onRateAFew,
                            modifier = Modifier.width(cardWidth(1, true) * 1.6f).aspectRatio(WideAspect * 1.6f),
                            onFocusChange = { if (it) { lastFocus = HomeFocus(row.id, ""); focused = null; moves++ } },
                            shape = RoundedCornerShape(12.dp),
                            focusScale = 1f,
                            restColor = ZappColors.Glass,
                            focusColor = ZappColors.Glass,
                            ring = true,
                            ringCorner = 12.dp,
                        ) {
                            Row(Modifier.fillMaxSize().padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                                RatingGlyph(com.zapp.tv.data.Rating.Love, filled = true, color = Color(0xFFFF5F8F), size = 34.dp)
                                Spacer(Modifier.width(16.dp))
                                Column {
                                    Text(if (ratedCount == 0) "Rate a few films" else "Rate a few more", fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        if (ratedCount == 0) "Like, love or dislike a few things you've watched and this row fills with picks for you."
                                        else "$ratedCount of 5 rated. A few more and this row fills with picks for you.",
                                        color = ZappColors.Dim, fontSize = TextSize.Small,
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (row.id == SEASON_ROW && season != null) {
                val look = seasonLook(season.key)
                val title = (if (mvm.settings.seasonalTouches) look.mark + "  " else "") + (row.name ?: season.title)
                if (showcase) {
                    // Showcase: the season's title and a line about it on the left, the picks beside it.
                    ShowcaseRow(
                        mvm = mvm,
                        title = title,
                        subtitle = null,
                        items = seasonPicks,
                        posterWidth = showcasePosterWidth(row.size),
                        gap = FocusStyle.rowGap(row.size),
                        pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey,
                        onPendingDone = { pending = null },
                        onFocusItem = { meta ->
                            focused = HeroItem(meta, season.title)
                            lastFocus = HomeFocus(row.id, meta.id)
                            moves++
                        },
                        onOpen = onOpenTitle,
                        onLongPress = { m -> options = RowOptions(row.id, meta = m) },
                        panel = {
                            SpotlightPanel(
                                title = title,
                                blurb = "Films and shows that fit the time of year, picked from what's out there.",
                                onFocus = { lastFocus = HomeFocus(row.id, ""); moves++ },
                                onExplore = { seeAll = row.id to title },
                            )
                        },
                        panelWidth = 300.dp,
                    )
                } else SeasonalRow(season.key, mvm.settings.seasonalTouches) {
                    MetaRow(
                        title = title,
                        items = seasonPicks,
                        badges = emptyMap(),
                        size = row.size,
                        landscape = row.landscape,
                        pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey,
                        onPendingDone = { pending = null },
                        onFocusItem = { meta ->
                            focused = HeroItem(meta, season.title)
                            lastFocus = HomeFocus(row.id, meta.id)
                            moves++
                        },
                        onOpen = onOpenTitle,
                        onLongPress = { m -> options = RowOptions(row.id, meta = m) },
                    )
                }
            } else if (row.id.startsWith(TASTE_ROW)) {
                val c = clusters.getOrNull(row.id.removePrefix(TASTE_ROW).toInt())
                val title = row.name ?: "More ${c?.name.orEmpty()} for you"
                MetaRow(
                    title = title,
                    items = tasteRows[row.id].orEmpty().map { it.meta },
                    badges = emptyMap(),
                    size = row.size,
                    landscape = row.landscape,
                    pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey,
                    onPendingDone = { pending = null },
                    onFocusItem = { meta ->
                        focused = HeroItem(meta, reasons[meta.id] ?: title)
                        lastFocus = HomeFocus(row.id, meta.id)
                        moves++
                    },
                    onOpen = onOpenTitle,
                    onLongPress = { m -> options = RowOptions(row.id, meta = m) },
                )
            } else if (row.id == FOR_YOU_ROW || row.id == LOVED_ROW || row.id == GEMS_ROW) {
                val title = row.name ?: when (row.id) {
                    FOR_YOU_ROW -> "For you"
                    LOVED_ROW -> "Because you loved ${loved?.first.orEmpty()}"
                    else -> "Hidden gems for you"
                }
                val items = when (row.id) {
                    FOR_YOU_ROW -> forYou
                    LOVED_ROW -> loved?.second.orEmpty().let { l -> if (kids) l.filter { mvm.kidsOk(it) } else l }
                    else -> gems
                }
                MetaRow(
                    title = title,
                    items = items,
                    badges = emptyMap(),
                    size = row.size,
                    landscape = row.landscape,
                    pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey,
                    onPendingDone = { pending = null },
                    onFocusItem = { meta ->
                        focused = HeroItem(meta, if (row.id == FOR_YOU_ROW) reasons[meta.id] ?: title else title)
                        lastFocus = HomeFocus(row.id, meta.id)
                        moves++
                    },
                    onOpen = onOpenTitle,
                    onLongPress = { m -> options = RowOptions(row.id, meta = m) },
                )
            } else if (row.id == NEW_EPISODES_ROW) {
                // Up next: the Continue watching row itself (same cards, size and spacing), with each
                // show's next episode and its badge in place of the time left.
                val byCard = upNext.associateBy { "upnext:${it.meta.id}" }
                val title = row.name ?: "Up next"
                ContinueRow(
                    title = title,
                    art = mvm.showArt,
                    items = upNext.map { it.asCard() },
                    size = layout.firstOrNull { it.id == CONTINUE_ROW }?.size ?: row.size,
                    pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey,
                    onPendingDone = { pending = null },
                    onFocusItem = { p ->
                        byCard[p.videoId]?.let { u ->
                            val a = mvm.showArt[u.meta.id]
                            focused = HeroItem(u.meta.copy(logo = a?.logo ?: u.meta.logo, background = a?.background ?: u.meta.background), "${u.episode}  ·  ${u.badge}")
                        }
                        lastFocus = HomeFocus(row.id, p.videoId)
                        moves++
                    },
                    // Opens the show on the card's episode.
                    onClick = { p ->
                        byCard[p.videoId]?.let { u ->
                            val ep = u.videoId
                            if (ep != null) onResume(p.copy(videoId = ep)) else onOpenTitle(u.meta)
                        }
                    },
                    onLongPress = { p -> byCard[p.videoId]?.let { options = RowOptions(row.id, meta = it.meta) } },
                    notes = byCard.mapValues { it.value.badge },
                )
            } else if (row.id == BECAUSE_ROW || row.id == LIBRARY_ROW) {
                val title = row.name ?: when (row.id) {
                    BECAUSE_ROW -> "Because you watched ${because?.first.orEmpty()}"
                    NEW_EPISODES_ROW -> "Up next"
                    else -> "Watch later"
                }
                val items = when (row.id) {
                    BECAUSE_ROW -> because?.second.orEmpty()
                    NEW_EPISODES_ROW -> upNext.map { it.meta }
                    else -> libraryPreviews
                }
                MetaRow(
                    title = title,
                    items = items,
                    badges = emptyMap(),
                    upNext = if (row.id == NEW_EPISODES_ROW) upNext.associateBy { it.meta.id } else null,
                    size = row.size,
                    // New episodes is always wide, like Continue watching.
                    landscape = row.landscape || row.id == NEW_EPISODES_ROW,
                    pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey,
                    onPendingDone = { pending = null },
                    onFocusItem = { meta ->
                        focused = HeroItem(meta, title)
                        lastFocus = HomeFocus(row.id, meta.id)
                        moves++
                    },
                    onOpen = onOpenTitle,
                    onLongPress = { m -> options = RowOptions(row.id, meta = m) },
                )
            } else if (row.id == NEW_SERIES_ROW) {
                MetaRow(
                    title = row.label,
                    items = newSeries,
                    badges = emptyMap(),
                    size = row.size,
                    landscape = row.landscape,
                    pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey,
                    onPendingDone = { pending = null },
                    onFocusItem = { meta ->
                        focused = HeroItem(meta, justStarted.firstOrNull { it.meta.id == meta.id }?.line ?: row.label)
                        lastFocus = HomeFocus(row.id, meta.id)
                        moves++
                    },
                    onOpen = onOpenTitle,
                    onLongPress = { m -> options = RowOptions(row.id, meta = m) },
                    onSeeAll = { seeAll = row.id to row.label },
                )
            } else if (row.id.startsWith("list:")) {
                MetaRow(
                    title = row.label,
                    items = mvm.listRowItems[row.id].orEmpty(),
                    badges = emptyMap(),
                    size = row.size,
                    landscape = row.landscape,
                    pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey,
                    onPendingDone = { pending = null },
                    onFocusItem = { meta ->
                        focused = HeroItem(meta, row.label)
                        lastFocus = HomeFocus(row.id, meta.id)
                        moves++
                    },
                    onOpen = onOpenTitle,
                    onLongPress = { m -> options = RowOptions(row.id, meta = m) },
                )
            } else if (row.id.startsWith("kids:")) {
                val kidsTitle = kidsRows[row.id]?.title ?: row.label
                MetaRow(
                    title = kidsTitle,
                    items = kidsRows[row.id]?.items.orEmpty(),
                    onSeeAll = if (row.id == "kids:because") null else ({ seeAll = row.id to kidsTitle }),
                    badges = emptyMap(),
                    size = 1,
                    landscape = false,
                    pendingId = pending?.takeIf { it.rowKey == row.id }?.itemKey,
                    onPendingDone = { pending = null },
                    onFocusItem = { meta ->
                        focused = HeroItem(meta, row.label)
                        lastFocus = HomeFocus(row.id, meta.id)
                        moves++
                    },
                    onOpen = onOpenTitle,
                    onLongPress = { m -> options = RowOptions(row.id, meta = m) },
                )
            } else {
                val ref = catalogs.first { it.key == row.id }
                val p = pending?.takeIf { it.rowKey == row.id }
                CatalogRow(
                    mvm = mvm,
                    ref = ref,
                    title = row.label,
                    onFocusItem = { meta ->
                        focused = HeroItem(meta, row.label)
                        lastFocus = HomeFocus(row.id, meta.id)
                        moves++
                    },
                    onOpen = onOpenTitle,
                    pendingId = p?.itemKey,
                    onPendingDone = { pending = null },
                    size = row.size,
                    landscape = row.landscape,
                    top10 = row.top10 == true,
                    showTitles = false,
                    onSeeAll = { seeAll = row.id to row.label },
                    onLongPress = { m -> options = RowOptions(row.id, meta = m) },
                )
            }
        }
    }
    val homeRows: androidx.compose.foundation.lazy.LazyListScope.() -> Unit = {
        if (moodsAt > 0) {
            homeItems(rows.take(moodsAt))
            item(key = MOODS_ROW) {
                MoodTiles(
                    moods = moodList,
                    pendingId = pending?.takeIf { it.rowKey == MOODS_ROW }?.itemKey,
                    onPendingDone = { pending = null },
                    onFocusTile = { id -> lastFocus = HomeFocus(MOODS_ROW, id); focused = null; moves++ },
                    onPick = { id, label -> seeAll = "mood:$id" to label },
                )
            }
            homeItems(rows.drop(moodsAt))
        } else {
            homeItems(rows)
        }
    }
    val emptyHeader: (@androidx.compose.runtime.Composable androidx.compose.foundation.layout.BoxScope.() -> Unit)? = when {
        rows.isNotEmpty() -> null
        kids -> ({ KidsEmptyHero(mvm.tmdb.enabled) })
        else -> ({ EmptyHero(emptyFocus, onOpenAddons) })
    }
    if (showcase) {
        ShowcaseLayout(
            mvm = mvm,
            featured = heroMeta,
            heroFocus = heroFocus,
            focusRow = { lastFocusState.value?.rowKey },
            rowKeys = rows.map { it.id }.let { k -> if (moodsAt > 0) k.take(moodsAt) + MOODS_ROW + k.drop(moodsAt) else k },
            topTick = topTick,
            onHeroFocus = { m ->
                focused = HeroItem(m, "Featured")
                lastFocus = HomeFocus(HERO_ROW, "")
                moves++
            },
            onOpen = onOpenTitle,
            header = emptyHeader,
            rows = homeRows,
        )
    } else {
        ImmersiveLayout(
            mvm = mvm,
            focused = { focusedState.value },
            header = emptyHeader,
            scrollToTop = if (fresh) firstRowId else null,
            topTick = topTick,
            topRight = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val m = music
                    if (m != null && m.current != null && !m.fullScreen) {
                        MusicMiniBar(m, onDown = { NavShortcuts.down() }, playFocus = NavShortcuts.requester) { NavShortcuts.down() }
                        Spacer(Modifier.width(18.dp))
                    }
                    ClockAndAvatar(mvm)
                }
            },
            rows = homeRows,
        )
    }

    // See all, for a kids row: everything in it, in a grid that keeps loading as you go down.
    seeAll?.let { (id, title) ->
        val ref = catalogs.firstOrNull { it.key == id }
        KidsGrid(
            mvm, id, title, gridTick, onOpen = onOpenTitle,
            load = when {
                // A mood tile: everything that fits it (one go, no further pages).
                id.startsWith("mood:") -> ({ _, skip ->
                    if (skip > 0) emptyList() else mvm.picks(MediaViewModel.PicksQuery(mood = id.removePrefix("mood:")), 60).map { it.meta }
                })
                // (Six weeks' worth: after a few pages it's down to titles nobody has heard of.)
                id == NEW_SERIES_ROW -> ({ page, _ -> if (page > 5) emptyList() else mvm.newSeries(page, seeAll = true).map { it.meta } })
                id == SEASON_ROW -> ({ _, skip -> if (skip > 0) emptyList() else seasonPicks })
                ref != null -> ({ _, skip -> mvm.page(ref, skip) })
                else -> ({ page, _ -> mvm.kidsRow(id, page).items })
            },
        ) {
            seeAll = null
            pending = if (id.startsWith("mood:")) HomeFocus(MOODS_ROW, id.removePrefix("mood:")) else HomeFocus(id, "")
        }
    }

    options?.let { o ->
        val row = layout.firstOrNull { it.id == o.rowId }
        if (row == null) {
            options = null
        } else {
            RowOptionsDialog(
                mvm = mvm,
                meta = o.meta,
                // Kids profiles' rows are fixed: just the title's own options.
                row = row.takeIf { !kids },
                progress = o.progress,
                canMoveUp = row.id != CONTINUE_ROW && row.id != NEW_EPISODES_ROW && layout.indexOf(row) > 2,
                canMoveDown = row.id != CONTINUE_ROW && row.id != NEW_EPISODES_ROW && layout.indexOf(row) < layout.size - 1,
                onChange = { change ->
                    mvm.updateRow(layout, row.id, change)
                    // Hiding the row you're on: focus goes to the row below it (or above), never off
                    // to the sidebar.
                    if (!change(row).on) focusNeighbourRow(row.id)
                },
                onMove = { by -> mvm.moveRow(layout, row.id, by) },
                onMoveEnd = { top -> mvm.moveShownRowTo(layout, row.id, top) },
                onRemoveTitle = { p ->
                    mvm.hideFromContinue(p.metaId)
                    vm.showToast("Removed ${p.name} from Continue watching")
                    focusNeighbourCard(p.videoId)
                    options = null
                },
                onMarkedWatched = { p ->
                    if (p != null) {
                        focusNeighbourCard(p.videoId)
                    } else {
                        // Any other card: focus goes back onto it once the menu has closed.
                        o.meta?.let { m -> focusSoon(HomeFocus(o.rowId, if (o.rowId == NEW_EPISODES_ROW) "upnext:${m.id}" else m.id)) }
                    }
                },
                onRemoveUpNext = o.meta?.takeIf { row.id == NEW_EPISODES_ROW && o.progress == null }?.let { m ->
                    val remove: () -> Unit = {
                        // Focus to the card beside it (or the row below), then it goes.
                        val i = upNext.indexOfFirst { it.meta.id == m.id }
                        val near = upNext.getOrNull(i + 1) ?: upNext.getOrNull(i - 1)
                        mvm.hideFromUpNext(m)
                        vm.showToast("Removed ${m.name} from Up next")
                        options = null
                        focusScope.launch {
                            delay(300)
                            pending = if (near != null) HomeFocus(NEW_EPISODES_ROW, "upnext:${near.meta.id}") else {
                                val r = rows.indexOfFirst { it.id == NEW_EPISODES_ROW }
                                rows.getOrNull(r + 1)?.let { HomeFocus(it.id, "") }
                            }
                        }
                    }
                    remove
                },
                onClose = { options = null },
            )
        }
    }
}

/** A kids profile's Home before its rows arrive (or without a TMDB key to find them). */
@Composable
private fun KidsEmptyHero(tmdb: Boolean) {
    Column(Modifier.padding(start = RowInset, top = 44.dp).widthIn(max = 460.dp)) {
        ZappLogo(26.dp)
        Spacer(Modifier.height(24.dp))
        Text(if (tmdb) "Finding films and series for you…" else "Nothing here yet", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
        if (!tmdb) {
            Spacer(Modifier.height(8.dp))
            Text(
                "A kids Home is filled with family films and series from TMDB. Ask a grown-up to add a TMDB key (Settings, Accounts, on the main profile).",
                color = ZappColors.Dim,
                fontSize = TextSize.Body,
                lineHeight = 19.sp,
            )
        }
    }
}

@Composable
private fun EmptyHero(focus: FocusRequester, onOpenAddons: () -> Unit) {
    Column(
        Modifier
            .padding(start = RowInset, top = 44.dp)
            .widthIn(max = 440.dp),
    ) {
        ZappLogo(26.dp)
        Spacer(Modifier.height(24.dp))
        Text("Nothing on Home yet", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.4).sp)
        Spacer(Modifier.height(8.dp))
        Text(
            "Install an add-on with catalogues and they'll show up here. Films and series you start appear in Continue watching.",
            color = ZappColors.Dim,
            fontSize = TextSize.Body,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(20.dp))
        ZButton("Add-ons", onOpenAddons, style = ButtonStyle.Primary, focusRequester = focus)
    }
}

@Composable
internal fun ContinueRow(
    title: String,
    art: Map<String, MediaViewModel.ShowArt>,
    items: List<WatchProgress>,
    size: Int,
    pendingId: String?,
    onPendingDone: () -> Unit,
    onFocusItem: (WatchProgress) -> Unit,
    onClick: (WatchProgress) -> Unit,
    onLongPress: (WatchProgress) -> Unit,
    /** Up next: each card's badge, by its id. */
    notes: Map<String, String>? = null,
) {
    // Home in the Showcase look: the same cards as every row there, with a progress bar and
    // "S1 E6 · Title" with the time left (or the badge, for Up next) under the row.
    val showcase = LocalShowcase.current
    if (showcase != null) {
        val cards = remember(items) { items.distinctBy { it.metaId } }
        val previews = remember(cards, art.size) {
            cards.map { p ->
                val a = art[p.metaId]
                p.asPreview().copy(
                    name = a?.name?.takeIf { p.name.isBlank() || p.name.startsWith("tt") } ?: p.name,
                    logo = a?.logo,
                    background = a?.background ?: p.background,
                )
            }
        }
        val extras = remember(cards, notes) {
            ShowcaseExtras(
                progress = if (notes != null) emptyMap() else cards.associate { p ->
                    val frac = when {
                        (p.percent ?: 0.0) < 0 -> 0f
                        p.duration > 1 -> p.position.toFloat() / p.duration
                        else -> ((p.percent ?: 0.0) / 100.0).toFloat()
                    }
                    p.metaId to frac.coerceIn(0f, 1f)
                },
                caption = cards.mapNotNull { p ->
                    p.episodeLabel?.substringBefore(",")?.takeIf { it.isNotBlank() }?.let { p.metaId to it }
                }.toMap(),
                note = cards.associate { p -> p.metaId to (notes?.get(p.videoId) ?: minutesLeft(p)) },
                tags = if (notes == null) emptyMap() else cards.mapNotNull { p -> notes[p.videoId]?.let { p.metaId to it } }.toMap(),
            )
        }
        val byMeta = remember(cards) { cards.associateBy { it.metaId } }
        ShowcaseRow(
            mvm = showcase,
            title = title,
            subtitle = null,
            items = previews,
            posterWidth = showcasePosterWidth(size),
            gap = FocusStyle.rowGap(size),
            pendingId = if (pendingId.isNullOrEmpty()) pendingId else cards.firstOrNull { it.videoId == pendingId }?.metaId,
            onPendingDone = onPendingDone,
            onFocusItem = { m -> byMeta[m.id]?.let(onFocusItem) },
            onOpen = { m -> byMeta[m.id]?.let(onClick) },
            onLongPress = { m -> byMeta[m.id]?.let(onLongPress) },
            extras = extras,
        )
        return
    }
    val memory = rememberFocusMemory()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val rowStart = rememberRowStart()
    Column {
        RowHeader(title)
        val extra = cardWidth(size, true) + 24.dp
        RowScrolling(RowInset + extra, further = cardWidth(size, true) + 12.dp) {
            TvRow(
                state = listState,
                modifier = Modifier
                    .extendLeft(extra)
                    .fadeLeftOf(extra + RowInset)
                    .backToStart(rowStart, listState)
                    .restoreFocus(memory),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(start = RowInset + extra, end = RowInset),
            ) {
                itemsIndexed(items, key = { _, it -> it.videoId }) { index, p ->
                    val requester = if (index == 0) rowStart.first else remember { FocusRequester() }
                    // Always the same effect (never added or removed around the card, which can rebuild it as it takes focus).
                    val wantsFocus = pendingId == p.videoId || (pendingId == "" && index == 0)
                    LaunchedEffect(wantsFocus) {
                        if (wantsFocus) {
                                requester.tryRequest()
                                onPendingDone()
                        }
                    }
                    ContinueCard(
                        art = art[p.metaId],
                        progress = p,
                        modifier = Modifier
                            .rememberFocus(memory, p.videoId)
                            .focusRequesterSafe(requester),
                        onFocus = { rowStart.index = index; onFocusItem(p) },
                        onClick = { onClick(p) },
                        onLongClick = { onLongPress(p) },
                        width = cardWidth(size, true),
                        note = notes?.get(p.videoId),
                    )
                }
            }
        }
    }
}

@Composable
fun ChannelCard(
    row: ChannelRow,
    modifier: Modifier = Modifier,
    now: Long,
    playing: Boolean,
    requester: FocusRequester,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Column(Modifier.width(168.dp)) {
        FocusSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f),
            focusRequester = requester,
            onFocusChange = { if (it) onFocus() },
            shape = RoundedCornerShape(14.dp),
            focusScale = 1.07f,
            restColor = ZappColors.Glass,
        ) { focused ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LogoTile(row.channel.logo, row.channel.name, 52.dp, onLight = focused)
            }
            if (row.isFavorite) {
                Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) { StarGlyph(ZappColors.Star, 11.dp) }
            }
            if (playing) {
                Box(Modifier.align(Alignment.TopStart).padding(9.dp)) { LiveDot(7.dp) }
            }
            if (row.nowTitle != null) {
                ProgressLine(
                    progressOf(row.nowStart, row.nowStop, now),
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 12.dp, vertical = 9.dp)
                        .fillMaxWidth(),
                    track = if (focused) Color(0xFFD5DBE8) else ZappColors.Line,
                    fill = if (focused) ZappColors.OnFocus else ZappColors.Progress,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(row.channel.name, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            row.nowTitle ?: "No guide information",
            color = if (row.nowTitle != null) ZappColors.Dim else ZappColors.Faint,
            fontSize = TextSize.Small,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** A row of titles Zapp put together itself (suggestions, new episodes, your library, Discover). */
@Composable
internal fun MetaRow(
    title: String,
    items: List<MetaPreview>,
    badges: Map<String, String>,
    size: Int,
    landscape: Boolean,
    pendingId: String?,
    onPendingDone: () -> Unit,
    onFocusItem: (MetaPreview) -> Unit,
    onOpen: (MetaPreview) -> Unit,
    onLongPress: (MetaPreview) -> Unit,
    /** New episodes: cards like Continue watching, each with its "New · S2 E5". */
    upNext: Map<String, MediaViewModel.UpNextItem>? = null,
    /** A "See all" card at the end of the row. */
    onSeeAll: (() -> Unit)? = null,
    /** Home's rows go one card further before they slide; Discover's slide at the middle. */
    slideLater: Boolean = true,
) {
    // Home in the Showcase look: the card you're on opens up (poster rows; the wide ones stay as they are).
    val showcase = LocalShowcase.current
    if (showcase != null && !landscape && upNext == null) {
        ShowcaseRow(
            mvm = showcase,
            title = title,
            subtitle = null,
            items = items,
            posterWidth = showcasePosterWidth(size),
            gap = FocusStyle.rowGap(size),
            pendingId = pendingId,
            onPendingDone = onPendingDone,
            onFocusItem = onFocusItem,
            onOpen = onOpen,
            onLongPress = onLongPress,
            onSeeAll = if (items.size >= 3) onSeeAll else null,
            badges = badges,
        )
        return
    }
    val memory = rememberFocusMemory()
    val width = cardWidth(size, landscape)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val rowStart = rememberRowStart()
    Column {
        RowHeader(title)
        val extra = width + 24.dp
        RowScrolling(RowInset + extra, further = if (slideLater) width + FocusStyle.rowGap(size) else 0.dp) {
            TvRow(
                state = listState,
                modifier = Modifier
                    .extendLeft(extra)
                    .fadeLeftOf(extra + RowInset)
                    .backToStart(rowStart, listState)
                    .restoreFocus(memory),
                horizontalArrangement = Arrangement.spacedBy(FocusStyle.rowGap(size)),
                contentPadding = PaddingValues(start = RowInset + extra, end = RowInset),
            ) {
                itemsIndexed(items, key = { _, m -> m.id }) { index, meta ->
                    val requester = if (index == 0) rowStart.first else remember { FocusRequester() }
                    // Always the same effect (never added or removed around the card, which can rebuild it as it takes focus).
                    val wantsFocus = pendingId == meta.id || (pendingId == "" && index == 0)
                    LaunchedEffect(wantsFocus) {
                        if (wantsFocus) {
                                requester.tryRequest()
                                onPendingDone()
                        }
                    }
                    if (upNext != null) {
                        NewEpisodeCard(
                            meta = meta,
                            label = upNext[meta.id]?.episode.orEmpty(),
                            badge = upNext[meta.id]?.badge,
                            upcoming = upNext[meta.id]?.upcoming == true,
                            modifier = Modifier
                                .rememberFocus(memory, meta.id)
                                .focusRequesterSafe(requester),
                            onFocus = { rowStart.index = index; onFocusItem(meta) },
                            onClick = { onOpen(meta) },
                            onLongClick = { onLongPress(meta) },
                            width = width,
                        )
                    } else Box {
                        PosterCard(
                            meta = meta,
                            modifier = Modifier
                                .rememberFocus(memory, meta.id)
                                .focusRequesterSafe(requester),
                            onFocus = { rowStart.index = index; onFocusItem(meta) },
                            onClick = { onOpen(meta) },
                            onLongClick = { onLongPress(meta) },
                            width = width,
                            landscape = landscape,
                            showTitle = false,
                        )
                        // Minimal: a small line of text over a soft shade at the bottom of the card.
                        badges[meta.id]?.let { b ->
                            // Bottom right, like the time left on Continue watching (the logo is bottom left).
                            Text(
                                b,
                                fontSize = TextSize.Small,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                                style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0x99000000), androidx.compose.ui.geometry.Offset(0f, 1f), 4f)),
                                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 12.dp),
                            )
                        }
                    }
                }
                if (onSeeAll != null && items.size >= 3) {
                    item(key = "seeAll") { SeeAllCard(width, landscape, onSeeAll) }
                }
            }
        }
    }
}

/**
 * Loads a smart row, and if it comes back short (or fails), tries again after 15 seconds, then 45,
 * then 2 minutes, so a moment of trouble online doesn't leave the row missing until a restart.
 */
@Composable
private fun <T> retrying(initial: T, vararg keys: Any?, enough: (T) -> Boolean, load: suspend () -> T): androidx.compose.runtime.State<T> =
    produceState(initial, *keys) {
        for (wait in listOf(0L, 15_000L, 45_000L, 120_000L)) {
            delay(wait)
            val r = runCatching { load() }
            if (r.isFailure) continue
            val v = r.getOrThrow()
            value = v
            if (enough(v)) break
        }
    }

/**
 * A kids row in full: a grid of everything in it (up to the profile's age limit), loading more as
 * you go down. Back returns to Home; back from a title returns to the card you opened.
 */
@Composable
private fun KidsGrid(
    mvm: MediaViewModel,
    id: String,
    title: String,
    focusTick: Int,
    onOpen: (MetaPreview) -> Unit,
    /** A page of titles: by page number (kids rows) or by how many are already there (catalogues). */
    load: suspend (page: Int, skip: Int) -> List<MetaPreview>,
    onClose: () -> Unit,
) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    val items = remember(id) { androidx.compose.runtime.mutableStateListOf<MetaPreview>() }
    var page by remember(id) { mutableIntStateOf(1) }
    var loadedPage by remember(id) { mutableIntStateOf(0) }
    var finished by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id, page) {
        val got = runCatching { load(page, items.size) }.getOrDefault(emptyList())
        val more = got.filter { m -> items.none { it.id == m.id } }.distinctBy { it.id }
        if (more.isEmpty() || page >= 40) finished = true
        items.addAll(more)
        loadedPage = page
    }
    val first = remember { FocusRequester() }
    val cardFocus = remember(id) { HashMap<String, FocusRequester>() }
    var lastId by remember(id) { mutableStateOf<String?>(null) }
    LaunchedEffect(items.isNotEmpty()) {
        if (items.isNotEmpty() && lastId == null) {
            delay(80)
            first.tryRequest()
        }
    }
    var handled by remember { mutableIntStateOf(focusTick) }
    LaunchedEffect(focusTick) {
        if (focusTick == handled) return@LaunchedEffect
        handled = focusTick
        delay(120)
        (lastId?.let { cardFocus[it] } ?: first).tryRequest()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(ZappColors.Bg)
            .trapFocus(),
    ) {
        AmbientGlow(0.5f)
        Column(Modifier.fillMaxSize().padding(start = RowInset, top = 30.dp)) {
            Text(title, fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp)
            Spacer(Modifier.height(14.dp))
            if (items.isEmpty()) {
                Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                    if (finished) Text("Nothing here right now.", color = ZappColors.Dim, fontSize = TextSize.Body) else ZappLoader(36.dp)
                }
            }
            TvGrid(
                columns = androidx.compose.foundation.lazy.grid.GridCells.Adaptive(PosterWidth + 10.dp),
                contentPadding = PaddingValues(end = RowInset, bottom = 40.dp, top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                gridItemsIndexed(items, key = { _, m -> m.id }) { i, m ->
                    // Near the end: the next page.
                    if (i >= items.size - 8 && !finished && page == loadedPage) {
                        LaunchedEffect(items.size) { if (page == loadedPage) page = loadedPage + 1 }
                    }
                    PosterCard(
                        meta = m,
                        modifier = Modifier
                            .trackedFocusRequester(cardFocus.getOrPut(m.id) { FocusRequester() })
                            .then(if (i == 0) Modifier.trackedFocusRequester(first) else Modifier),
                        onFocus = { lastId = m.id },
                        onClick = { onOpen(m) },
                    )
                }
            }
        }
    }
}
