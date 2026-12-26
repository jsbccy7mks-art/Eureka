package com.zapp.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.data.VodLibrary
import com.zapp.tv.data.VodNames
import com.zapp.tv.data.VodShelf
import com.zapp.tv.data.VodSort
import com.zapp.tv.data.WatchProgress
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil
import kotlin.math.roundToInt

// ---------------------------------------------------------------- the categories, as lines of Live TV's category list

internal object VodLines {
    const val FOR_YOU = 1L
    const val NEW = 2L
    const val TOP = 3L
    const val UHD = 4L
    private const val GENRES = 100L
    const val COLLECTIONS = 200L
    /** Languages: opens and closes, like a country in the channel list. */
    const val LANGUAGES = 300L
    private const val LANGUAGE = 1_000L
    /** Not looked up yet. */
    const val WAITING = 350L
    const val OTHER = 400L
    const val ADULT = 500L

    fun of(g: VodNames.Genre) = GENRES + g.ordinal
    fun ofLanguage(i: Int) = LANGUAGE + i

    /** What a line shows; null for For you and Collections (rows) and Languages (just opens). */
    fun shelf(id: Long): VodShelf? = when {
        id == NEW -> VodShelf.New
        id == TOP -> VodShelf.TopRated
        id == UHD -> VodShelf.Uhd
        id == WAITING -> VodShelf.Waiting
        id == OTHER -> VodShelf.Other
        id == ADULT -> VodShelf.Adult
        id >= LANGUAGE -> VodShelf.Language((id - LANGUAGE).toInt())
        id in GENRES until GENRES + VodNames.Genre.entries.size -> VodShelf.Of(VodNames.Genre.entries[(id - GENRES).toInt()])
        else -> null
    }

    fun sort(id: Long): VodSort = when (id) {
        NEW, ADULT, WAITING -> VodSort.New
        TOP -> VodSort.Rating
        else -> VodSort.Popular
    }

    /** The list, in order; categories with nothing in them are left out. */
    fun lines(c: VodLibrary.Counts?, collections: Int, languagesOpen: Boolean): List<CategoryItem> = buildList {
        add(CategoryItem(FOR_YOU, "For you", -1))
        if (c == null) return@buildList
        if (c.all > 0) add(CategoryItem(NEW, "New", -1))
        if (c.all > 0) add(CategoryItem(TOP, "Top rated", -1))
        if (c.uhd > 0) add(CategoryItem(UHD, "4K", c.uhd))
        for (g in VodNames.Genre.entries) c.genres[g]?.takeIf { it > 0 }?.let { add(CategoryItem(of(g), g.label, it)) }
        if (collections > 0) add(CategoryItem(COLLECTIONS, "Collections", collections))
        if (c.languages.isNotEmpty()) {
            add(CategoryItem(LANGUAGES, "Languages", c.languages.size, open = languagesOpen))
            if (languagesOpen) c.languages.forEach { (i, n) -> add(CategoryItem(ofLanguage(i), VodNames.LANGUAGES[i].second, n, inside = true)) }
        }
        if (c.waiting > 0) add(CategoryItem(WAITING, "Being sorted", c.waiting))
        if (c.other > 0) add(CategoryItem(OTHER, "Other", c.other))
        if (c.adult > 0) add(CategoryItem(ADULT, "Adult", c.adult))
    }
}

/** What's to the right of the categories: rows (For you, Collections), or one category as a wall of posters. */
internal class VodPage(
    val line: Long,
    val title: String,
    val sort: VodSort,
    val rows: List<VodRow> = emptyList(),
    val grid: List<MetaPreview>? = null,
    /** Nothing more to load at the end of [grid]. */
    val whole: Boolean = true,
) {
    val empty: Boolean get() = rows.isEmpty() && grid.isNullOrEmpty()
    /** The first card, and the row it's in. */
    val first: Pair<String, HeroItem>?
        get() = grid?.firstOrNull()?.let { GRID to HeroItem(it, title) } ?: rows.firstOrNull()?.let { r -> r.key to HeroItem(r.items.first(), r.title) }

    /** Where a card is now: it may have been given its IMDb id since you were on it. */
    fun find(row: String, card: MetaPreview): Pair<String, String>? {
        val list = (if (row == GRID) grid else rows.firstOrNull { it.key == row }?.items) ?: return null
        return (list.firstOrNull { it.id == card.id } ?: list.firstOrNull { it.name == card.name && it.releaseInfo == card.releaseInfo })?.let { row to it.id }
    }

    companion object {
        const val GRID = "grid"
        const val STARTED = "started"
    }
}

internal class VodRow(val key: String, val title: String, val items: List<MetaPreview>, /** The category See all opens. */ val all: Long? = null)

private const val PAGE = 60
private val RailShare = 200.dp

/** [some]: the top few rows, as soon as they're there. */
private suspend fun forYouRows(mvm: MediaViewModel, series: Boolean, some: (List<VodRow>) -> Unit): List<VodRow> {
    val vod = mvm.vod
    val rows = ArrayList<VodRow>()
    suspend fun add(key: String, title: String, all: Long?, load: suspend () -> List<com.zapp.tv.data.VodTitle>) {
        val list = load()
        if (list.size < 3) return
        rows += VodRow(key, title, vod.cards(list), all)
        if (rows.size == 3) some(rows.toList())
    }
    val week = System.currentTimeMillis() / 1000 - 7 * 86_400L
    val fresh = vod.titles(series, VodShelf.New, VodSort.Popular, 20, since = week)
    if (fresh.size >= 5) add("new", "New this week", VodLines.NEW) { fresh } else add("new", "Recently added", VodLines.NEW) { vod.titles(series, VodShelf.New, VodSort.New, 20) }
    if (mvm.tmdb.enabled) add("popular", "Popular now", null) { vod.titles(series, VodShelf.Popular, VodSort.Popular, 20) }
    // Rows for what you like, from the same tastes as Home's.
    val seen = mvm.watchedTitles.value
    runCatching { mvm.tasteClusters() }.getOrDefault(emptyList()).take(2).forEachIndexed { i, c ->
        add("taste$i", "More ${c.name} for you", null) { vod.inGenres(series, c.genres, 40).filter { it.imdbId == null || it.imdbId !in seen }.take(20) }
    }
    add("top", "Top rated", VodLines.TOP) { vod.titles(series, VodShelf.TopRated, VodSort.Rating, 20) }
    add("uhd", "In 4K", VodLines.UHD) { vod.titles(series, VodShelf.Uhd, VodSort.Popular, 20) }
    for (g in VodNames.Genre.entries) add("g${g.ordinal}", g.label, VodLines.of(g)) { vod.titles(series, VodShelf.Of(g), VodSort.Popular, 20) }
    return rows
}

private suspend fun loadPage(mvm: MediaViewModel, series: Boolean, line: Long, title: String, sort: VodSort, size: Int, some: (VodPage) -> Unit): VodPage {
    val vod = mvm.vod
    val shelf = VodLines.shelf(line)
    return when {
        shelf != null -> vod.titles(series, shelf, sort, size).let { l -> VodPage(line, title, sort, grid = vod.cards(l), whole = l.size < size) }
        line == VodLines.COLLECTIONS -> VodPage(line, title, sort, rows = vod.yourFranchises().map { f -> VodRow("c${f.id}", f.name, vod.cards(f.titles)) })
        else -> VodPage(line, title, sort, rows = forYouRows(mvm, series) { some(VodPage(line, title, sort, rows = it)) })
    }
}

/**
 * Live TV's Movies and Series: what comes with your playlists, sorted by Axon. Its categories are on the left, as in the
 * channel list; on the right are the same big picture, rows and posters as on Home and Discover.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun VodScreen(
    mvm: MediaViewModel,
    series: Boolean,
    focusTick: Int,
    /** The tab you're in, at the top. */
    tabFocus: FocusRequester,
    onResume: (WatchProgress) -> Unit,
    onOpen: (MetaPreview) -> Unit,
) {
    val vod = mvm.vod
    val reading by vod.reading.collectAsState()
    val version by vod.version.collectAsState()
    val coroutines = rememberCoroutineScope()

    var counts by remember { mutableStateOf<VodLibrary.Counts?>(null) }
    var collections by remember { mutableIntStateOf(0) }
    var languagesOpen by remember { mutableStateOf(false) }
    val lines = remember(counts, collections, languagesOpen) { VodLines.lines(counts, collections, languagesOpen) }
    var selected by remember { mutableStateOf(VodLines.FOR_YOU) }
    // How each category is sorted, where you've changed it.
    val sorts = remember { androidx.compose.runtime.mutableStateMapOf<Long, VodSort>() }
    val sort = sorts[selected] ?: VodLines.sort(selected)
    var page by remember { mutableStateOf<VodPage?>(null) }
    var picking by remember { mutableStateOf(false) }
    val settled by vod.settled.collectAsState()
    // What you've started from your provider: kept up to date by itself.
    val going by mvm.continueWatching.collectAsState()
    val started by androidx.compose.runtime.produceState(emptyList<WatchProgress>(), going) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { mvm.startedFromProvider(series, going) } }

    var inPosters by remember { mutableStateOf(false) }
    var inCategories by remember { mutableStateOf(false) }
    // The card you're on (its row, itself), kept for coming back to.
    val last = remember { mutableStateOf<Pair<String, MetaPreview>?>(null) }
    val loadingMore = remember { BooleanArray(1) }
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }
    // The card is the first in its line, so Left goes to the categories.
    val atStart = remember { BooleanArray(1) }
    val hero = remember { mutableStateOf<HeroItem?>(null) }
    val railState = rememberLazyListState()
    val railFocus = remember { FocusRequester() }
    val tryAgain = remember { FocusRequester() }

    LaunchedEffect(Unit) { mvm.wantVod() }

    // Read again when there's more to show, but never under the remote: while you're among the posters it waits.
    var shownVersion by remember { mutableIntStateOf(-1) }
    LaunchedEffect(version, inPosters) {
        if (version == shownVersion || (inPosters && page?.empty == false)) return@LaunchedEffect
        // (Several changes close together are one.)
        if (shownVersion >= 0) delay(600)
        counts = vod.counts(series)
        collections = if (series) 0 else vod.yourFranchises().size
        shownVersion = version
    }
    LaunchedEffect(selected, sort, shownVersion) {
        if (shownVersion < 0) return@LaunchedEffect
        val same = page?.let { it.line == selected && it.sort == sort } == true
        val title = lines.firstOrNull { it.id == selected }?.name.orEmpty()
        fun show(p: VodPage) {
            if (page?.line != p.line || page?.sort != p.sort) last.value = null
            page = p
            // The header shows where you are: the category's first title, until you're on a card.
            if (!inPosters && last.value == null) hero.value = p.first?.second
        }
        val got = try {
            loadPage(mvm, series, selected, title, sort, if (same) maxOf(PAGE, page?.grid?.size ?: 0) else PAGE) { if (!same) show(it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            VodPage(selected, title, sort)
        }
        show(got)
    }

    // The counts follow along as titles find their categories.
    val sorted by vod.sorted.collectAsState()
    LaunchedEffect(sorted) {
        if (sorted > 0 && shownVersion >= 0 && !Motion.held) counts = vod.counts(series)
    }

    fun toCategories() {
        coroutines.launch {
            val i = lines.indexOfFirst { it.id == selected }
            if (i >= 0 && railState.layoutInfo.visibleItemsInfo.none { it.index == i }) railState.scrollToItem((i - 3).coerceAtLeast(0))
            repeat(5) {
                railFocus.tryRequest()
                delay(40)
                if (inCategories) return@launch
            }
        }
    }

    /** The row and id of the card to land on in [p]: the one you were on, unless [fresh], or the first. */
    fun landing(p: VodPage, fresh: Boolean = false): Pair<String, String>? {
        val was = last.value?.takeIf { !fresh }
        if (was != null && was.first == VodPage.STARTED) started.firstOrNull { it.metaId == was.second.id }?.let { return VodPage.STARTED to it.videoId }
        if (was != null) p.find(was.first, was.second)?.let { return it }
        if (p.line == VodLines.FOR_YOU) started.firstOrNull()?.let { return VodPage.STARTED to it.videoId }
        return p.first?.let { (row, h) -> row to h.meta.id }
    }

    /** Into the posters: the card you were on, or the first. [line]: once this category's are there. */
    fun toPosters(line: Long) {
        // Nothing there at all: to the button under the words saying so.
        if (page?.empty != false && AttachedRequesters.isAttached(tryAgain)) return tryAgain.tryRequest()
        coroutines.launch {
            repeat(50) {
                val p = page
                if (p != null && p.line == line && p.sort == (sorts[line] ?: VodLines.sort(line))) {
                    pending = landing(p) ?: return@launch
                    delay(700)
                    // Gone meanwhile, or scrolled out of reach: the first card.
                    if (pending != null) pending = landing(p, fresh = true)
                    delay(500)
                    if (pending != null) {
                        pending = null
                        if (!inPosters) toCategories()
                    }
                    return@launch
                }
                delay(60)
            }
        }
    }

    // Opening the tab: on the categories. Back from a title: on its card.
    var handled by remember { mutableIntStateOf(-1) }
    LaunchedEffect(focusTick) {
        if (focusTick == handled) return@LaunchedEffect
        val opening = handled < 0
        handled = focusTick
        delay(80)
        if (!opening && last.value != null) toPosters(selected) else toCategories()
    }

    // Moving through the categories shows each after a short pause, as in the channel list.
    var focusedLine by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(focusedLine) {
        val f = focusedLine ?: return@LaunchedEffect
        delay(260)
        while (Motion.held) delay(60)
        selected = f
    }

    fun openLine(item: CategoryItem) {
        if (item.open != null) {
            languagesOpen = !languagesOpen
            return
        }
        selected = item.id ?: return
        toPosters(selected)
    }

    val nothing = counts?.let { it.all == 0 && it.adult == 0 && it.languages.isEmpty() } ?: true
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            // Down from the tabs lands on the categories, wherever along them you were.
            .focusProperties { enter = { d -> if (d == FocusDirection.Down && AttachedRequesters.isAttached(railFocus)) railFocus else FocusRequester.Default } }
            .focusGroup(),
    ) {
        val width = maxWidth - 28.dp - RailShare + 14.dp

        // ------------------------------------------------------------ posters
        if (!nothing) Box(
            Modifier
                .fillMaxHeight()
                .padding(start = 28.dp + RailShare - 14.dp)
                .onFocusChanged {
                    inPosters = it.hasFocus
                }
                .onPreviewKeyEvent { e ->
                    if (e.key != Key.DirectionLeft || !atStart[0]) return@onPreviewKeyEvent false
                    // Held along a row, it stops at the row's start.
                    if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) toCategories()
                    true
                }
                // (A row goes back to its own first card before this is reached.)
                .onKeyEvent { e ->
                    if (e.key != Key.Back) return@onKeyEvent false
                    if (e.type == KeyEventType.KeyUp) toCategories()
                    true
                },
        ) {
            val shown = page
            ImmersiveLayout(
                mvm = mvm,
                focused = { hero.value },
                extraTop = 40.dp,
                trailers = inPosters && selected != VodLines.ADULT,
                onUp = { tabFocus.takeIf { AttachedRequesters.isAttached(it) } },
                scrollToTop = shown?.let { "${it.line}|${it.sort}" },
                placeholder = {},
            ) {
                if (shown == null) return@ImmersiveLayout
                fun on(row: String, h: HeroItem, start: Boolean) {
                    hero.value = h
                    last.value = row to h.meta
                    atStart[0] = start
                }
                if (shown.grid != null) {
                    posterWall(
                        title = shown.title,
                        sort = shown.sort,
                        note = when {
                            shown.line == VodLines.WAITING -> "Axon is looking these up. They go to their own categories by themselves."
                            shown.line == VodLines.OTHER && !mvm.tmdb.enabled -> "Add your free TMDB key in Settings, Accounts, to have these sorted."
                            else -> null
                        },
                        items = shown.grid,
                        width = width,
                        pendingId = pending?.takeIf { it.first == VodPage.GRID }?.second,
                        onPendingDone = { pending = null },
                        onSort = { picking = true },
                        onSortFocused = { atStart[0] = true },
                        onFocus = { m, start, nearEnd ->
                            on(VodPage.GRID, HeroItem(m, shown.title), start)
                            val p = page
                            if (!Motion.held) shown.grid.let { all -> all.indexOf(m).let { at -> mvm.postersAhead(all.drop(at + 5).chunked(9).take(2)) } }
                            val had = p?.grid
                            val shelf = VodLines.shelf(shown.line)
                            if (nearEnd && had != null && shelf != null && p === shown && !p.whole && !loadingMore[0]) {
                                loadingMore[0] = true
                                coroutines.launch {
                                    try {
                                        val more = vod.titles(series, shelf, p.sort, PAGE, had.size)
                                        val ids = had.mapTo(HashSet()) { it.id }
                                        if (page === p) page = VodPage(p.line, p.title, p.sort, grid = had + vod.cards(more).filter { ids.add(it.id) }, whole = more.size < PAGE)
                                    } finally {
                                        loadingMore[0] = false
                                    }
                                }
                            }
                        },
                        onOpen = onOpen,
                    )
                }
                if (shown.line == VodLines.FOR_YOU && started.isNotEmpty()) item(key = VodPage.STARTED) {
                    ContinueRow(
                        title = "Continue watching",
                        art = mvm.showArt,
                        items = started,
                        size = 1,
                        pendingId = pending?.takeIf { it.first == VodPage.STARTED }?.second,
                        onPendingDone = { pending = null },
                        onFocusItem = { p ->
                            val a = mvm.showArt[p.metaId]
                            on(VodPage.STARTED, HeroItem(p.asPreview().copy(logo = a?.logo, background = a?.background ?: p.background), "Continue watching", p), p.videoId == started.first().videoId)
                        },
                        onClick = onResume,
                        onLongPress = {},
                    )
                }
                items(shown.rows, key = { it.key }) { row ->
                    val wanted = pending?.takeIf { it.first == row.key }?.second
                    MetaRow(
                        title = row.title,
                        items = row.items,
                        badges = emptyMap(),
                        size = 1,
                        landscape = false,
                        pendingId = wanted,
                        onPendingDone = { pending = null },
                        onFocusItem = { m ->
                                on(row.key, HeroItem(m, row.title), m.id == row.items.first().id)
                                if (!Motion.held) mvm.postersAhead(shown.rows.dropWhile { it !== row }.drop(1).take(2).map { it.items })
                            },
                        onOpen = onOpen,
                        onLongPress = {},
                        onSeeAll = row.all?.let { all ->
                            {
                                last.value = null
                                selected = all
                                toPosters(all)
                            }
                        },
                        slideLater = false,
                    )
                }
            }
            if (shown != null && shown.empty && !(shown.line == VodLines.FOR_YOU && started.isNotEmpty())) Text(
                if (selected == VodLines.TOP && !mvm.tmdb.enabled) "Ratings come from TMDB. Add your free key in Settings, Accounts." else "Nothing here yet.",
                color = ZappColors.Dim, fontSize = TextSize.Body, modifier = Modifier.align(Alignment.Center),
            )
        }

        // ------------------------------------------------------------ categories
        VodCategories(
            lines = lines,
            selected = selected,
            state = railState,
            selectedFocus = railFocus,
            modifier = Modifier
                .padding(start = 28.dp, top = LiveTabsHeight, bottom = 22.dp)
                .width(RailShare)
                .fillMaxHeight()
                .onFocusChanged { inCategories = it.hasFocus },
            onFocus = { focusedLine = if (it.open != null) null else it.id },
            onPick = { openLine(it) },
            onCloseLanguages = { languagesOpen = false },
        )

        // ------------------------------------------------------------ nothing yet
        if (nothing) Column(
            Modifier
                .align(Alignment.Center)
                .padding(start = RailShare)
                .width(420.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val what = if (series) "series" else "films"
            val n = reading
            when {
                n != null || !settled || counts == null -> {
                    ZappLoader(44.dp)
                    Spacer(Modifier.height(18.dp))
                    Text("Getting your $what", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (n != null && n > 0) "${formatCount(n)} titles so far. This is only slow the first time." else "Asking your provider. This is only slow the first time.",
                        color = ZappColors.Dim, fontSize = TextSize.Body, textAlign = TextAlign.Center,
                    )
                }
                else -> {
                    val why = vod.problem
                    Text(if (why != null) "Couldn't get your $what" else "No $what here", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(6.dp))
                    Text(why ?: "Your provider doesn't list any with this playlist.", color = ZappColors.Dim, fontSize = TextSize.Body, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    ZButton("Try again", { mvm.wantVod() }, focusRequester = tryAgain)
                }
            }
        }
    }

    if (picking) SortDialog(sort, onPick = {
        val line = selected
        sorts[line] = it
        picking = false
        last.value = null
        toPosters(line)
    }) {
        picking = false
        toPosters(selected)
    }
}

/** The categories: the same lines as the channel list's. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun VodCategories(
    lines: List<CategoryItem>,
    selected: Long,
    state: androidx.compose.foundation.lazy.LazyListState,
    selectedFocus: FocusRequester,
    modifier: Modifier,
    onFocus: (CategoryItem) -> Unit,
    onPick: (CategoryItem) -> Unit,
    onCloseLanguages: () -> Unit,
) {
    val memory = rememberFocusMemory()
    val on = remember { arrayOfNulls<CategoryItem>(1) }
    val heading = remember { FocusRequester() }
    TvColumn(
        state = state,
        modifier = modifier
            // Down from the last one stays there.
            .focusProperties { exit = { d -> if (d == FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default } }
            .restoreFocus(memory)
            .onPreviewKeyEvent { e ->
                val item = on[0] ?: return@onPreviewKeyEvent false
                when {
                    // Right opens a category, like OK.
                    e.key == Key.DirectionRight -> {
                        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 && item.open != true) onPick(item)
                        true
                    }
                    // Back among the languages closes them, on their heading.
                    e.key == Key.Back && item.inside -> {
                        if (e.type == KeyEventType.KeyUp) {
                            heading.tryRequest()
                            onCloseLanguages()
                        }
                        true
                    }
                    else -> false
                }
            },
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(vertical = 4.dp),
    ) {
        items(lines, key = { it.id ?: -1L }) { item ->
            val here = item.id == selected || (item.open == false && selected >= VodLines.ofLanguage(0))
            CategoryItemRow(
                modifier = Modifier.rememberFocus(memory, item.id ?: -1L).then(if (item.open != null) Modifier.trackedFocusRequester(heading) else Modifier),
                item = item,
                selected = item.id == selected,
                moving = false,
                open = false,
                focusRequester = if (here) selectedFocus else null,
                onFocus = {
                    on[0] = item
                    onFocus(item)
                },
                onClick = { onPick(item) },
                onLongClick = null,
            )
        }
    }
}

/** A category's titles: its name and how it's sorted, then rows of posters that fill the width. */
private fun LazyListScope.posterWall(
    title: String,
    sort: VodSort,
    /** A few words beside the sorting. */
    note: String?,
    items: List<MetaPreview>,
    width: Dp,
    pendingId: String?,
    onPendingDone: () -> Unit,
    onSort: () -> Unit,
    onSortFocused: () -> Unit,
    /** The title, whether it's the first in its line, and whether the end is near. */
    onFocus: (MetaPreview, Boolean, Boolean) -> Unit,
    onOpen: (MetaPreview) -> Unit,
) {
    val gap = FocusStyle.rowGap(1)
    val room = width - RowInset - 28.dp
    val across = ((room + gap) / (cardWidth(1, false) + gap)).roundToInt().coerceIn(3, 8)
    val card = (room - gap * (across - 1)) / across
    items(count = ceil(items.size / across.toFloat()).toInt(), key = { it }) { r ->
        Column {
            // The name and the sorting, as high as a row's title on Home, so the first posters sit where a row's do.
            if (r == 0) Row(Modifier.width(width - 28.dp).padding(start = RowInset).height(26.dp).padding(bottom = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(12.dp))
                FocusSurface(
                    onClick = onSort,
                    onFocusChange = { if (it) onSortFocused() },
                    shape = RoundedCornerShape(50),
                    focusScale = 1f,
                    restColor = ZappColors.Glass,
                ) { focused ->
                    Text(
                        sort.label + "  ▾",
                        color = if (focused) ZappColors.OnFocus else ZappColors.Dim,
                        fontSize = TextSize.Small,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 3.dp),
                    )
                }
                if (note != null) {
                    Spacer(Modifier.width(12.dp))
                    Text(note, color = ZappColors.Dim, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(Modifier.padding(start = RowInset, bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (i in r * across until minOf((r + 1) * across, items.size)) {
                    val m = items[i]
                    androidx.compose.runtime.key(m.id) {
                        val focus = remember { FocusRequester() }
                        val wanted = pendingId == m.id
                        LaunchedEffect(wanted) {
                            if (wanted) {
                                focus.tryRequest()
                                onPendingDone()
                            }
                        }
                        PosterCard(
                            meta = m,
                            modifier = Modifier.trackedFocusRequester(focus),
                            onFocus = { onFocus(m, i % across == 0, i >= items.size - across * 4) },
                            onClick = { onOpen(m) },
                            width = card,
                            showTitle = false,
                        )
                    }
                }
            }
        }
    }
}

/** How a category is sorted. */
@Composable
private fun SortDialog(now: VodSort, onPick: (VodSort) -> Unit, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier
                .width(320.dp)
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 12.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("Sort by", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 12.dp, bottom = 10.dp))
            VodSort.entries.forEach { s ->
                FocusSurface(
                    onClick = { onPick(s) },
                    modifier = Modifier.fillMaxWidth(),
                    focusRequester = if (s == now) first else null,
                    selected = s == now,
                    shape = Shapes.Row,
                    focusScale = 1f,
                ) { focused ->
                    Text(
                        s.label,
                        color = if (focused) ZappColors.OnFocus else ZappColors.Text,
                        fontSize = TextSize.Body,
                        fontWeight = if (s == now) FontWeight.SemiBold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}
