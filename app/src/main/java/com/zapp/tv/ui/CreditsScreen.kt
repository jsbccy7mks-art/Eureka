package com.zapp.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.zapp.tv.addons.MetaPreview
import com.zapp.tv.data.TmdbCompany
import com.zapp.tv.data.TmdbCredit
import com.zapp.tv.data.TmdbPersonPage
import kotlinx.coroutines.launch

/** What a credits page is for: someone in the cast or crew ([personId]), or a network or studio. */
data class CreditsRef(
    val personId: Long? = null,
    val company: TmdbCompany? = null,
    val name: String,
    val photo: String? = null,
    /** A studio's page opens on its series (it was opened from a series). */
    val series: Boolean = false,
)

/** Where you were on a credits page (tab, order, the poster you opened), kept for Back. */
class CreditsPlace(
    var tab: String = "all",
    var sort: String = "popular",
    var key: String? = null,
    var index: Int = 0,
    var offset: Int = 0,
    /** A network's or studio's titles loaded so far (TMDB sends them a page at a time), and for which tab and order. */
    var loaded: List<TmdbCredit> = emptyList(),
    var loadedFor: String = "",
    var pages: Int = 0,
    var totalPages: Int = 1,
    var total: Int = 0,
)

/** For the screen tests: a made-up person, instead of asking TMDB. */
object CreditsTestHooks {
    var person: TmdbPersonPage? = null
    var company: com.zapp.tv.data.TmdbCompanyPage? = null
}

internal val CreditSorts = listOf("popular" to "Popular", "newest" to "Newest", "oldest" to "Oldest", "rated" to "Top rated", "az" to "A–Z")

/** A person's titles in the order chosen (TMDB already sorts a network's or studio's). */
internal fun sortCredits(list: List<TmdbCredit>, sort: String): List<TmdbCredit> = when (sort) {
    "newest" -> list.sortedWith(compareBy<TmdbCredit> { it.date.isBlank() }.thenByDescending { it.date })
    "oldest" -> list.sortedWith(compareBy<TmdbCredit> { it.date.isBlank() }.thenBy { it.date })
    // Well rated by enough people first, then the rest (a 10 from two votes doesn't top the list).
    "rated" -> list.sortedWith(compareBy<TmdbCredit> { it.votes < 50 }.thenByDescending { it.item.rating ?: 0.0 })
    "az" -> list.sortedBy { it.item.name.lowercase().removePrefix("the ").trim() }
    else -> list.sortedByDescending { it.fame }
}

/**
 * Everything someone has been in or made, or a network's or studio's titles: a header (photo or
 * logo, who they are), All / Films / Series and how to sort, then the posters. OK on one opens it.
 */
@Composable
fun CreditsScreen(
    mvm: MediaViewModel,
    ref: CreditsRef,
    place: CreditsPlace,
    focusTick: Int,
    onOpen: (MetaPreview) -> Unit,
    onClose: () -> Unit,
) {
    BackHandler(onBack = onClose)
    val company = ref.company
    val personId = ref.personId
    var tab by remember { mutableStateOf(if (company != null && place.loadedFor.isEmpty()) (if (ref.series || company.network) "series" else "movie") else place.tab) }
    var sort by remember { mutableStateOf(place.sort) }

    // A person: everything at once (sorted here). A network or studio: a page at a time, sorted by TMDB.
    var personFailed by remember { mutableStateOf(false) }
    val person by produceState(CreditsTestHooks.person, personId) {
        if (personId != null && value == null) {
            val got = runCatching { mvm.tmdbPerson(personId) }.getOrNull()
            value = got
            if (got == null) personFailed = true
        }
    }
    var loaded by remember { mutableStateOf(place.loaded) }
    var pages by remember { mutableIntStateOf(place.pages) }
    var totalPages by remember { mutableIntStateOf(place.totalPages) }
    var total by remember { mutableIntStateOf(place.total) }
    var loading by remember { mutableStateOf(false) }
    var companyFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    fun loadMore() {
        val c = company ?: return
        if (loading || pages >= totalPages) return
        loading = true
        val forKey = "$tab|$sort"
        scope.launch {
            val next = pages + 1
            val got = CreditsTestHooks.company ?: runCatching { mvm.tmdbCompanyTitles(c, tab == "series", sort, next) }.getOrNull()
            if ("$tab|$sort" == forKey) {
                if (got == null) {
                    companyFailed = loaded.isEmpty()
                } else {
                    loaded = (loaded + got.credits).distinctBy { it.item.type + it.item.id }
                    pages = next
                    totalPages = if (CreditsTestHooks.company != null) 1 else got.pages
                    total = got.total
                    place.loaded = loaded
                    place.loadedFor = forKey
                    place.pages = pages
                    place.totalPages = totalPages
                    place.total = total
                }
            }
            loading = false
        }
    }
    LaunchedEffect(tab, sort) {
        place.tab = tab
        place.sort = sort
        if (company == null || place.loadedFor == "$tab|$sort") return@LaunchedEffect
        loaded = emptyList()
        pages = 0
        totalPages = 1
        total = 0
        companyFailed = false
        loading = false
        loadMore()
    }

    val films = person?.credits?.count { it.item.type == "movie" } ?: 0
    val series = person?.credits?.count { it.item.type == "series" } ?: 0
    val shown = remember(person, loaded, tab, sort) {
        if (company != null) loaded
        else sortCredits(person?.credits.orEmpty().filter { tab == "all" || it.item.type == tab }, sort)
    }

    val grid = rememberLazyGridState(initialFirstVisibleItemIndex = place.index, initialFirstVisibleItemScrollOffset = place.offset)
    val requesters = remember { HashMap<String, FocusRequester>() }
    val firstChip = remember { FocusRequester() }
    var lastKey by remember { mutableStateOf(place.key) }
    var pressed by remember { mutableStateOf(false) }
    // Back from a title: to its poster. Opening: the first chip while the titles load, then the first
    // poster (unless you've already moved).
    var landed by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(60)
        if (place.key == null) firstChip.tryRequest()
    }
    LaunchedEffect(shown.isNotEmpty()) {
        if (shown.isEmpty() || landed) return@LaunchedEffect
        landed = true
        val back = place.key
        kotlinx.coroutines.delay(80)
        if (back != null) {
            val i = shown.indexOfFirst { it.item.type + it.item.id == back }
            if (i >= 0) {
                grid.scrollToItem(place.index, place.offset)
                kotlinx.coroutines.delay(30)
                if (grid.layoutInfo.visibleItemsInfo.none { it.key == back }) grid.scrollToItem(i + 1)
                kotlinx.coroutines.delay(60)
                requesters[back]?.tryRequest()
                return@LaunchedEffect
            }
        }
        if (!pressed) shown.firstOrNull()?.let { requesters[it.item.type + it.item.id]?.tryRequest() }
    }
    var handledTick by remember { mutableIntStateOf(focusTick) }
    LaunchedEffect(focusTick) {
        if (focusTick == handledTick) return@LaunchedEffect
        handledTick = focusTick
        val r = lastKey?.let { requesters[it] }
        if (r == null || runCatching { r.requestFocus() }.isFailure) firstChip.tryRequest()
    }
    // A network's or studio's next page, as you near the end of what's loaded.
    LaunchedEffect(company, tab, sort) {
        if (company == null) return@LaunchedEffect
        snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { last ->
            if (loaded.isNotEmpty() && last >= loaded.size - 14) loadMore()
        }
    }

    val context = androidx.compose.ui.platform.LocalContext.current
    fun open(c: TmdbCredit) {
        place.key = c.item.type + c.item.id
        place.index = grid.firstVisibleItemIndex
        place.offset = grid.firstVisibleItemScrollOffset
        scope.launch {
            val m = mvm.tmdbToPreview(c.item)
            if (m != null) onOpen(m) else android.widget.Toast.makeText(context, "Couldn't find ${c.item.name} in your add-ons", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(ZappColors.Bg)
            .onPreviewKeyEvent {
                if (it.type == KeyEventType.KeyDown) pressed = true
                false
            },
    ) {
        // A soft backdrop from their best-known title, fading into the page.
        val backdrop = (person?.credits?.firstOrNull { it.item.backdrop != null } ?: loaded.firstOrNull { it.item.backdrop != null })?.item?.backdrop
        if (backdrop != null) {
            AsyncImage(
                model = backdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = 0.22f,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            )
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to ZappColors.Bg.copy(alpha = 0.35f), 0.55f to ZappColors.Bg)))
        }
        PivotScrolling(28.dp, stillAtTop = { grid.firstVisibleItemIndex == 0 && grid.firstVisibleItemScrollOffset == 0 }) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(7),
                state = grid,
                contentPadding = PaddingValues(start = 56.dp, end = 56.dp, top = 40.dp, bottom = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item(key = "header", span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                        if (company != null) CompanyHeader(company, tab, total) else PersonHeader(ref, person, films, series)
                        Spacer(Modifier.height(18.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val chipFocus = Modifier.onFocusChanged { if (it.hasFocus) scope.launch { grid.animateScrollToItem(0) } }
                            val tabs = when {
                                company == null && films > 0 && series > 0 -> listOf("all" to "All", "movie" to "Films", "series" to "Series")
                                company != null && !company.network -> listOf("movie" to "Films", "series" to "Series")
                                else -> emptyList()
                            }
                            if (tabs.isNotEmpty()) {
                                CreditChips(tabs, tab, firstChip, chipFocus) { tab = it }
                                Spacer(Modifier.width(18.dp))
                            }
                            Text("Sort", color = ZappColors.Faint, fontSize = TextSize.Small)
                            Spacer(Modifier.width(8.dp))
                            CreditChips(CreditSorts, sort, if (tabs.isEmpty()) firstChip else null, chipFocus) { sort = it }
                        }
                        Spacer(Modifier.height(4.dp))
                        when {
                            shown.isEmpty() && (personFailed || companyFailed) -> Text("Couldn't load this from TMDB. Try again in a moment.", color = ZappColors.Dim, fontSize = TextSize.Body, modifier = Modifier.padding(top = 18.dp))
                            shown.isEmpty() && (person != null || company != null && !loading && pages > 0) -> Text("Nothing here on TMDB.", color = ZappColors.Dim, fontSize = TextSize.Body, modifier = Modifier.padding(top = 18.dp))
                            shown.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 30.dp), contentAlignment = Alignment.Center) { ZappLoader(44.dp) }
                        }
                    }
                }
                itemsIndexed(shown, key = { _, c -> c.item.type + c.item.id }) { _, c ->
                    val k = c.item.type + c.item.id
                    CreditPoster(
                        mvm = mvm,
                        credit = c,
                        showRole = company == null,
                        modifier = Modifier.trackedFocusRequester(requesters.getOrPut(k) { FocusRequester() }),
                        onFocus = { lastKey = k },
                        onClick = { open(c) },
                    )
                }
            }
        }
    }
}

/** A round photo, the name, what they're known for, when and where they were born, and a short bio. */
@Composable
private fun PersonHeader(ref: CreditsRef, p: TmdbPersonPage?, films: Int, series: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val colors = barColors()
        val photo = p?.photo ?: ref.photo
        Box(
            Modifier
                .size(112.dp)
                .border(2.dp, Brush.linearGradient(colors), CircleShape)
                .padding(4.dp)
                .clip(CircleShape)
                .background(ZappColors.Glass),
            contentAlignment = Alignment.Center,
        ) {
            if (photo != null) {
                AsyncImage(model = photo, contentDescription = ref.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text(initials(ref.name), fontFamily = TitleFont, fontSize = TextSize.Page, color = ZappColors.Dim)
            }
        }
        Spacer(Modifier.width(24.dp))
        Column(Modifier.widthIn(max = 640.dp)) {
            MovieTitle(p?.name ?: ref.name, 30.sp, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            val life = lifeLine(p)
            val counts = listOfNotNull(
                films.takeIf { it > 0 }?.let { if (it == 1) "1 film" else "$it films" },
                series.takeIf { it > 0 }?.let { "$it series" },
            ).joinToString("  ·  ")
            val line = listOfNotNull(p?.known?.let(::knownFor), life, counts.ifBlank { null }).joinToString("  ·  ")
            if (line.isNotBlank()) Text(line, color = ZappColors.Dim, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            p?.bio?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = ZappColors.Text.copy(alpha = 0.82f), fontSize = TextSize.Small, lineHeight = 18.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The network's or studio's logo, its name, and how many titles it has. */
@Composable
private fun CompanyHeader(c: TmdbCompany, tab: String, total: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CompanyLogo(c, Modifier.width(176.dp).height(96.dp).clip(RoundedCornerShape(14.dp)), big = true)
        Spacer(Modifier.width(24.dp))
        Column {
            MovieTitle(c.name, 30.sp, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            val what = if (tab == "series") "series" else if (total == 1) "film" else "films"
            Text(
                listOfNotNull(if (c.network) "Network" else "Studio", total.takeIf { it > 0 }?.let { "${formatCount(it)} $what" }).joinToString("  ·  "),
                color = ZappColors.Dim,
                fontSize = TextSize.Small,
            )
        }
    }
}

/** A network's or studio's logo in its own colours on white (as TMDB shows them), or its name if there's no logo. */
@Composable
internal fun CompanyLogo(c: TmdbCompany, modifier: Modifier, big: Boolean = false) {
    Box(modifier.background(Color.White), contentAlignment = Alignment.Center) {
        if (c.logo != null) {
            AsyncImage(
                model = c.logo,
                contentDescription = c.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(horizontal = if (big) 22.dp else 16.dp, vertical = if (big) 20.dp else 16.dp),
            )
        } else {
            Text(
                c.name,
                color = Color(0xFF15161C),
                fontSize = if (big) TextSize.Heading else TextSize.Small,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(horizontal = 10.dp),
            )
        }
    }
}

/** A poster with the watched tick (or how far you got), the title, and the year and what they did on it. */
@Composable
private fun CreditPoster(
    mvm: MediaViewModel,
    credit: TmdbCredit,
    showRole: Boolean,
    modifier: Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    val item = credit.item
    // Ticks are kept by IMDb id: look it up (remembered) only when there's something to mark.
    val anyMarks = WatchedMarks.ids.isNotEmpty() || ProgressMarks.marks.isNotEmpty() || LovedMarks.ids.isNotEmpty()
    val imdb by produceState<String?>(null, item.type, item.id, anyMarks) {
        if (anyMarks) value = runCatching { mvm.tmdb.imdbId(item) }.getOrNull()
    }
    val place = remember { CardPlace() }
    Column(Modifier.fillMaxWidth()) {
        FocusSurface(
            onClick = {
                // Its id is worked out after the press, so the next details page to open grows from here.
                CardLaunch.record(null, place, item.poster, item.backdrop)
                onClick()
            },
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .cardPlace(place),
            onFocusChange = { if (it) onFocus() },
            shape = RoundedCornerShape(10.dp),
            focusScale = 1f,
            restColor = ZappColors.Glass,
            focusColor = ZappColors.Glass,
            ring = true,
        ) {
            Artwork(item.poster, item.name)
            CardMarks(imdb)
        }
        Spacer(Modifier.height(7.dp))
        Text(item.name, fontSize = TextSize.Small, fontWeight = FontWeight.Medium, color = ZappColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val sub = listOfNotNull(
            credit.date.take(4).takeIf { it.length == 4 }?.let { y -> if (credit.date > java.time.LocalDate.now().toString()) "Coming $y" else y },
            credit.role.takeIf { showRole },
        ).joinToString("  ·  ")
        if (sub.isNotBlank()) Text(sub, fontSize = TextSize.Label, color = ZappColors.Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A row of choices in one capsule (like the Library's), the first able to take focus. */
@Composable
private fun CreditChips(
    options: List<Pair<String, String>>,
    value: String,
    firstRequester: FocusRequester?,
    itemModifier: Modifier,
    onChange: (String) -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(ZappColors.Glass)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEachIndexed { i, (key, label) ->
            FocusSurface(
                onClick = { onChange(key) },
                modifier = itemModifier,
                focusRequester = if (i == 0) firstRequester else null,
                selected = key == value,
                shape = RoundedCornerShape(50),
                selectedColor = ZappColors.GlassHigh,
            ) { focused ->
                Text(
                    text = label,
                    color = when {
                        focused -> ZappColors.OnFocus
                        key == value -> ZappColors.Text
                        else -> ZappColors.Dim
                    },
                    fontSize = TextSize.Body,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 15.dp, vertical = 7.dp),
                )
            }
        }
    }
}

internal fun initials(name: String): String = name.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("")

private fun knownFor(department: String): String = when (department) {
    "Acting" -> "Actor"
    "Directing" -> "Director"
    "Writing" -> "Writer"
    "Sound" -> "Composer"
    "Production" -> "Producer"
    "Creator" -> "Creator"
    else -> department
}

/** "Born 7 March 1956 (age 70)", or "7 March 1956 – 12 May 2020", with where they were born. */
private fun lifeLine(p: TmdbPersonPage?): String? {
    p ?: return null
    val fmt = java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.UK)
    fun parse(s: String?) = s?.let { runCatching { java.time.LocalDate.parse(it.take(10)) }.getOrNull() }
    val born = parse(p.born) ?: return p.place?.let { "From $it" }
    val died = parse(p.died)
    val place = p.place?.substringBefore(',')?.trim()?.takeIf { it.isNotBlank() }
    return if (died != null) {
        "${born.format(fmt)} – ${died.format(fmt)}"
    } else {
        val age = java.time.Period.between(born, java.time.LocalDate.now()).years
        "Born ${born.format(fmt)} (age $age)" + (place?.let { " in $it" } ?: "")
    }
}
