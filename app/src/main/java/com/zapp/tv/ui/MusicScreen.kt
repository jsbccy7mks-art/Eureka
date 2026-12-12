package com.zapp.tv.ui

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.zapp.tv.data.MusicAlbum
import com.zapp.tv.data.MusicAlbumPage
import com.zapp.tv.data.MusicArtist
import com.zapp.tv.data.MusicArtistPage
import com.zapp.tv.data.MusicPlaylist
import com.zapp.tv.data.MusicPlaylistPage
import com.zapp.tv.data.MusicResults
import com.zapp.tv.data.MusicTrack
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Tells the Music page which cover has focus, so the page can take on its colours. */
private val LocalArtFocus = androidx.compose.runtime.staticCompositionLocalOf<(String?) -> Unit> { {} }

/** A page opened from search: an album, an artist or a playlist. */
private sealed interface MusicPage {
    data class Album(val album: MusicAlbum) : MusicPage
    data class Artist(val artist: MusicArtist) : MusicPage
    data class Playlist(val playlist: MusicPlaylist) : MusicPage
    data object Liked : MusicPage
    data class Own(val id: String) : MusicPage
}

/**
 * Music: charts, new releases and more like what you play, search across your music add-ons,
 * album, artist and playlist pages, and play.
 * A bar along the bottom shows what's playing.
 */
@Composable
fun MusicScreen(vm: AppViewModel, music: MusicPlayer, focusTick: Int) {
    val addons = remember(vm.musicTick) { vm.musicAddons.installed() }
    var query by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    val results by produceState(MusicResults(), query, vm.musicTick) {
        if (query.trim().length < 2) {
            value = MusicResults()
            return@produceState
        }
        delay(600)
        searching = true
        value = try { vm.musicAddons.search(query) } finally { searching = false }
    }
    val pages = remember { mutableStateListOf<MusicPage>() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // Home, Search or Library.
    var section by remember { mutableStateOf("home") }
    val lib = vm.musicLibrary
    val libVersion = lib.version.intValue
    var addToFor by remember { mutableStateOf<MusicTrack?>(null) }
    // The first button of whichever page is open (an album, an artist…), to put focus back on.
    val pageFocus = remember { FocusRequester() }
    val tabsFocus = remember { FocusRequester() }
    var menuFor by remember { mutableStateOf<MusicTrack?>(null) }
    var artistMenuFor by remember { mutableStateOf<MusicArtist?>(null) }
    val onMenu: (MusicTrack) -> Unit = { menuFor = it }
    var tab by remember { mutableStateOf("songs") }
    // A new search opens on the first tab that has something.
    LaunchedEffect(results) {
        tab = when {
            results.tracks.isNotEmpty() -> "songs"
            results.artists.isNotEmpty() -> "artists"
            results.albums.isNotEmpty() -> "albums"
            results.playlists.isNotEmpty() -> "playlists"
            else -> tab
        }
    }
    LaunchedEffect(results) {
        if (results.isEmpty || query.trim().length < 3) return@LaunchedEffect
        delay(4_000)
        vm.musicRecent(query)
    }
    // Picking a suggestion: focus goes to the keyboard straight away (the suggestion you were on is
    // about to be replaced, and focus left on nothing falls to the sidebar), then on to the first song
    // once the new results arrive.
    val firstResult = remember { FocusRequester() }
    var wantResult by remember { mutableStateOf(false) }
    var resultsAtPick by remember { mutableStateOf<MusicResults?>(null) }
    LaunchedEffect(wantResult) {
        if (!wantResult) return@LaunchedEffect
        delay(6_000)
        wantResult = false
    }
    LaunchedEffect(wantResult, results, searching) {
        if (!wantResult || searching || results === resultsAtPick || results.tracks.isEmpty()) return@LaunchedEffect
        delay(200)
        if (tab == "songs") firstResult.tryRequest()
        wantResult = false
    }
    fun playOrOpen(list: List<MusicTrack>, i: Int) = music.playOrOpen(list, i)
    fun startRadio(t: MusicTrack?, artistName: String) {
        scope.launch {
            vm.showToast("Starting $artistName radio…")
            val mix = runCatching { vm.musicDiscovery.radio(artistName).ifEmpty { vm.ytMusic.songsBy(artistName) } }.getOrDefault(emptyList())
            val first = t?.let { listOf(it) }.orEmpty()
            val list = first + mix.filterNot { m -> t != null && m.title.equals(t.title, true) && m.artist.equals(t.artist, true) }
            if (list.isEmpty()) vm.showToast("Couldn't find songs for $artistName radio") else music.play(list, 0)
        }
    }
    // Music Home: what you've played, the charts, new releases and more like what you play.
    // Loaded once per visit (and when add-ons or sign-in change). Rows already showing stay put while
    // the rest arrive, so nothing moves out from under the remote.
    val homeRows by produceState(emptyList<com.zapp.tv.data.MusicRow>(), vm.musicTick) {
        MusicTestHooks.rows?.let {
            value = it
            return@produceState
        }
        val d = vm.musicDiscovery
        val recent = vm.musicHistory.recent()
        val rows = java.util.concurrent.ConcurrentHashMap<String, com.zapp.tv.data.MusicRow>()
        value.forEach { rows[it.id] = it }
        val order = listOf("mixes", "recent", "ytLiked", "ytPlaylists", "ukSongs", "ukAlbums", "more", "world", "releases", "similar")
        fun publish() { value = order.mapNotNull { rows[it] }.filter { it.tracks.isNotEmpty() || it.albums.isNotEmpty() || it.artists.isNotEmpty() || it.playlists.isNotEmpty() } }
        if (recent.isNotEmpty()) rows["recent"] = com.zapp.tv.data.MusicRow("recent", "Recently played", tracks = recent.take(20))
        d.mixes(recent).takeIf { it.isNotEmpty() }?.let { rows["mixes"] = com.zapp.tv.data.MusicRow("mixes", "Made for you", playlists = it) }
        publish()
        val lead = recent.firstOrNull { it.artist.isNotBlank() }?.artist
        kotlinx.coroutines.coroutineScope {
            vm.ytMusic.takeIf { it.enabled && it.signedIn }?.let { y ->
                launch { rows["ytLiked"] = com.zapp.tv.data.MusicRow("ytLiked", "Liked on YouTube", tracks = runCatching { y.liked() }.getOrDefault(emptyList()).take(40)); publish() }
                launch { rows["ytPlaylists"] = com.zapp.tv.data.MusicRow("ytPlaylists", "Your YouTube playlists", playlists = runCatching { y.myPlaylists() }.getOrDefault(emptyList())); publish() }
            }
            launch { rows["ukSongs"] = com.zapp.tv.data.MusicRow("ukSongs", "Top songs in the UK", tracks = d.ukSongs()); publish() }
            launch { rows["ukAlbums"] = com.zapp.tv.data.MusicRow("ukAlbums", "Top albums in the UK", albums = d.ukAlbums()); publish() }
            launch { rows["world"] = com.zapp.tv.data.MusicRow("world", "Worldwide chart", tracks = d.worldChart()); publish() }
            launch { rows["releases"] = com.zapp.tv.data.MusicRow("releases", "New releases", albums = d.newReleases()); publish() }
            if (lead != null) {
                launch { rows["more"] = com.zapp.tv.data.MusicRow("more", "More like $lead", tracks = d.similarSongs(lead)); publish() }
                launch { rows["similar"] = com.zapp.tv.data.MusicRow("similar", "Artists like $lead", artists = d.similarArtists(lead)); publish() }
            }
        }
    }
    BackHandler(enabled = pages.isNotEmpty()) { pages.removeAt(pages.size - 1) }
    val field = remember { FocusRequester() }
    var sectionSeen by remember { mutableStateOf(section) }
    LaunchedEffect(section) {
        if (section == sectionSeen) return@LaunchedEffect
        sectionSeen = section
        androidx.compose.runtime.withFrameNanos { }
        tabsFocus.tryRequest()
    }
    LaunchedEffect(focusTick) {
        delay(150)
        when {
            pages.isNotEmpty() -> pageFocus.tryRequest()
            section == "search" -> field.tryRequest()
            else -> tabsFocus.tryRequest()
        }
    }

    var focusArt by remember { mutableStateOf<String?>(null) }
    val homeState = androidx.compose.foundation.lazy.rememberLazyListState()
    // Suggestions as you type: artists, songs and albums that match, then your recent searches.
    val searchSuggestions = remember(query, results) {
        val q = query.trim().lowercase()
        val recent = vm.musicRecentSearches()
        if (q.isEmpty()) recent.take(6) else {
            (recent.filter { it.lowercase().startsWith(q) } +
                results.artists.map { it.name } + results.tracks.map { it.title } + results.albums.map { it.title })
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.equals(query.trim(), true) }
                .sortedByDescending { it.lowercase().startsWith(q) }
                .distinctBy { it.lowercase() }
                .take(6)
        }
    }
    val musicHead: @Composable () -> Unit = {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Music", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(28.dp))
                Box(Modifier.trackedFocusRequester(tabsFocus).focusGroup()) {
                    // Now playing (while something is) opens the player full screen; the others change the page.
                    Segmented(
                        listOf("home" to "Home", "search" to "Search", "library" to "Library") +
                            (if (music.current != null) listOf("now" to "Now playing") else emptyList()),
                        section,
                    ) { if (it == "now") music.fullScreen = true else section = it }
                }
                Spacer(Modifier.weight(1f))
                if (searching) ZappLoader(16.dp)
            }
            Text(
                (listOfNotNull(com.zapp.tv.data.YouTubeMusic.NAME.takeIf { vm.ytMusic.enabled }) + addons.map { it.name }).let { from ->
                    if (from.isEmpty()) "Switch on YouTube Music (Settings, Add-ons), or add a music add-on from your phone (Phone setup, Add-on, Music add-on)."
                    else "From " + from.joinToString(", ")
                },
                color = ZappColors.Dim,
                fontSize = TextSize.Small,
            )
        }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // The cover you're on tints the whole page, softly.
            Box(Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f }) { ColourWash(rememberCoverColors(focusArt), playing = false) }
            androidx.compose.runtime.CompositionLocalProvider(LocalArtFocus provides { a -> if (a != null) focusArt = a }) {
            val top = pages.lastOrNull()
            androidx.compose.runtime.key(pages.size, top) { when (val page = top) {
                is MusicPage.Album -> AlbumPage(vm, music, page.album, onMenu, pageFocus) { pages += it }
                is MusicPage.Artist -> ArtistPage(vm, music, page.artist, onMenu, pageFocus) { pages += it }
                is MusicPage.Playlist -> PlaylistPage(vm, music, page.playlist, onMenu, pageFocus)
                MusicPage.Liked -> {
                    val liked = remember(libVersion) { lib.likedSongs() }
                    TrackListPage(music, liked.firstOrNull()?.artwork, false, "YOUR LIBRARY", "Liked songs", "${liked.size} songs", null, liked, onMenu, pageFocus)
                }
                is MusicPage.Own -> {
                    val pl = remember(libVersion, page.id) { lib.own().firstOrNull { it.id == page.id } }
                    if (pl == null) {
                        LaunchedEffect(Unit) { pages.removeAt(pages.size - 1) }
                    } else {
                        TrackListPage(
                            music, pl.tracks.firstOrNull()?.artwork, false, "YOUR PLAYLIST", pl.name, "${pl.tracks.size} songs", null, pl.tracks, onMenu, pageFocus,
                            extra = {
                                var sure by remember { mutableStateOf(false) }
                                ZButton(if (sure) "Press again to delete" else "Delete playlist", {
                                    if (sure) lib.delete(pl.id) else sure = true
                                }, style = ButtonStyle.Quiet)
                            },
                        )
                    }
                }
                null -> if (section == "search") {
                    // Search: our own keyboard and suggestions on the left, results on the right.
                    Column(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 28.dp)) {
                        musicHead()
                        Spacer(Modifier.height(14.dp))
                        Row(Modifier.weight(1f).fillMaxWidth()) {
                            MusicKeys(query, { wantResult = false; query = it }, field)
                            Spacer(Modifier.width(28.dp))
                            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                            val artistCols = ((maxWidth + 14.dp) / (140.dp + 14.dp)).toInt().coerceAtLeast(1)
                            val coverCols = ((maxWidth + 14.dp) / (176.dp + 14.dp)).toInt().coerceAtLeast(1)
                            MinimalScrolling { LazyColumn(
                                Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                                contentPadding = PaddingValues(top = 4.dp, bottom = 60.dp),
                            ) {
                                if (searchSuggestions.isNotEmpty()) item(key = "suggest") {
                                    Column {
                                        Text(if (query.isBlank()) "RECENT" else "SUGGESTIONS", color = ZappColors.Faint, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp)
                                        Spacer(Modifier.height(8.dp))
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            itemsIndexed(searchSuggestions, key = { i, x -> "$i:$x" }) { _, sug ->
                                                FocusSurface(
                                                    onClick = {
                                                        field.tryRequest()
                                                        resultsAtPick = results
                                                        wantResult = true
                                                        query = sug
                                                        vm.musicRecent(sug)
                                                    },
                                                    shape = RoundedCornerShape(50),
                                                    focusScale = 1f,
                                                    restColor = ZappColors.Glass,
                                                ) { focused ->
                                                    Text(sug, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, color = if (focused) ZappColors.OnFocus else ZappColors.Text, maxLines = 1, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                                if (query.trim().length < 2) item(key = "hint") { Text("Type with the keyboard: songs, artists, albums and playlists show here as you go.", color = ZappColors.Dim, fontSize = TextSize.Body) }
                                val searchingNow = section == "search" && query.trim().length >= 2
                                if (searchingNow && results.isEmpty && !searching) {
                                    item(key = "none") { Text("Nothing found.", color = ZappColors.Dim, fontSize = TextSize.Body) }
                                }
                                if (searchingNow && !results.isEmpty) {
                                    // Four tabs: songs, artists, albums and playlists.
                                    item(key = "tabs") {
                                        Segmented(
                                            listOf(
                                                "songs" to "Songs  ${results.tracks.size}",
                                                "artists" to "Artists  ${results.artists.size}",
                                                "albums" to "Albums  ${results.albums.size}",
                                                "playlists" to "Playlists  ${results.playlists.size}",
                                            ),
                                            tab,
                                        ) { tab = it }
                                    }
                                    when (tab) {
                                        "songs" -> itemsIndexed(results.tracks, key = { i, t -> "t$i:${t.id}" }) { i, t ->
                                            TrackRow(t, i + 1, music.current?.id == t.id, requester = if (i == 0) firstResult else null, onLongClick = { onMenu(t) }) { music.playOrOpenRadio(t) }
                                        }
                                        "artists" -> itemsIndexed(results.artists.chunked(artistCols), key = { i, r -> "ar$i:" + r.first().addonId + r.first().id }) { _, row ->
                                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                                row.forEach { a -> ArtistCard(a, onLongClick = { artistMenuFor = a }) { pages += MusicPage.Artist(a) } }
                                            }
                                        }
                                        "albums" -> itemsIndexed(results.albums.chunked(coverCols), key = { i, r -> "al$i:" + r.first().addonId + r.first().id }) { _, row ->
                                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                                row.forEach { a -> CoverCard(a.artwork, a.title, listOfNotNull(a.artist, a.year).joinToString("  ·  ")) { pages += MusicPage.Album(a) } }
                                            }
                                        }
                                        else -> itemsIndexed(results.playlists.chunked(coverCols), key = { i, r -> "pl$i:" + r.first().addonId + r.first().id }) { _, row ->
                                            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                                row.forEach { p -> CoverCard(p.artwork, p.title, listOfNotNull(p.creator, p.trackCount?.let { "$it songs" }).joinToString("  ·  ")) { pages += MusicPage.Playlist(p) } }
                                            }
                                        }
                                    }
                                }
                            } }
                            }
                        }
                    }
                } else PivotScrolling(110.dp, stillAtTop = { homeState.firstVisibleItemIndex == 0 && homeState.firstVisibleItemScrollOffset == 0 }) { LazyColumn(
                    state = homeState.also { MusicTestHooks.page = it },
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 28.dp, bottom = 110.dp),
                ) {
                    item(key = "head") { musicHead() }
                    if (section == "library") libraryRows(this, vm, lib, libVersion, music, onMenu, { artistMenuFor = it }) { pages += it }
                    if (section == "home") {
                        // The banner: your mix, or the UK's number one.
                        val mix = homeRows.firstOrNull { it.id == "mixes" }?.playlists?.firstOrNull()
                        val top = homeRows.firstOrNull { it.id == "ukSongs" }?.tracks
                        if (mix != null || !top.isNullOrEmpty()) item(key = "hero") {
                            if (mix != null) {
                                Featured(
                                    kicker = "MADE FOR YOU", title = mix.title, sub = mix.creator.orEmpty(), art = mix.artwork,
                                    onPlay = {
                                        scope.launch {
                                            val t = runCatching { vm.musicDiscovery.mixTracks(mix.id, vm.musicHistory.recent()) }.getOrDefault(emptyList())
                                            if (t.isNotEmpty()) music.play(t, 0) else vm.showToast("Couldn't make your mix just now")
                                        }
                                    },
                                    onOpen = { pages += MusicPage.Playlist(mix) },
                                )
                            } else if (top != null) {
                                val t = top.first()
                                Featured(kicker = "NUMBER 1 IN THE UK", title = t.title, sub = t.artist, art = t.artwork, onPlay = { music.play(top, 0) }, onOpen = null)
                            }
                        }
                        // Jump back in: albums and playlists you opened lately.
                        val places = lib.recentPlaces().also { libVersion }
                        if (places.isNotEmpty()) item(key = "jump") {
                            Column {
                                MusicLabel("Jump back in")
                                MusicRow {
                                    itemsIndexed(places, key = { i, _ -> "jump$i" }) { _, place ->
                                        when (place) {
                                            is com.zapp.tv.data.MusicAlbum -> CoverCard(place.artwork, place.title, place.artist.orEmpty()) { pages += MusicPage.Album(place) }
                                            is com.zapp.tv.data.MusicPlaylist -> CoverCard(place.artwork, place.title, place.creator.orEmpty()) { pages += MusicPage.Playlist(place) }
                                        }
                                    }
                                }
                            }
                        }
                        homeRows.forEach { row ->
                            item(key = "home:" + row.id) {
                                Column {
                                    MusicLabel(row.title)
                                    MusicRow {
                                        when {
                                            row.id == "mixes" -> itemsIndexed(row.playlists, key = { i, p -> "mix$i:${p.id}" }) { _, p ->
                                                MixCard(p) { pages += MusicPage.Playlist(p) }
                                            }
                                            row.tracks.isNotEmpty() -> itemsIndexed(row.tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                                                CoverCard(t.artwork, t.title, t.artist, onLongClick = { onMenu(t) }) { music.playOrOpenRadio(t) }
                                            }
                                            row.albums.isNotEmpty() -> itemsIndexed(row.albums, key = { i, a -> "$i:${a.id}" }) { _, a ->
                                                CoverCard(a.artwork, a.title, a.artist.orEmpty()) { pages += MusicPage.Album(a) }
                                            }
                                            row.playlists.isNotEmpty() -> itemsIndexed(row.playlists, key = { i, p -> "$i:${p.id}" }) { _, p ->
                                                CoverCard(p.artwork, p.title, p.trackCount?.let { "$it songs" }.orEmpty()) { pages += MusicPage.Playlist(p) }
                                            }
                                            else -> itemsIndexed(row.artists, key = { i, a -> "$i:${a.id}" }) { _, a ->
                                                ArtistCard(a, onLongClick = { artistMenuFor = a }) { pages += MusicPage.Artist(a) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } }
            } }
            }
        }
    }
    LaunchedEffect(music.openArtist) {
        val name = music.openArtist ?: return@LaunchedEffect
        music.openArtist = null
        pages += MusicPage.Artist(com.zapp.tv.data.MusicArtist("q:$name", name, null, emptyList(), com.zapp.tv.data.MusicDiscovery.UNMATCHED))
    }
    artistMenuFor?.let { a ->
        ArtistMenu(a, onOpen = { pages += MusicPage.Artist(a) }, onRadio = { startRadio(null, a.name) }) { artistMenuFor = null }
    }
    addToFor?.let { t -> AddToPlaylist(t, lib) { addToFor = null } }
    menuFor?.let { t ->
        TrackMenu(t, music, lib, onAddTo = { addToFor = t }, onRadio = {
            vm.showToast("Starting radio from ${t.title}…")
            music.startRadio(t) { vm.showToast("Couldn't find songs for a radio from ${t.title}") }
        }, onArtist = { pages += MusicPage.Artist(com.zapp.tv.data.MusicArtist("q:${t.artist}", t.artist, null, emptyList(), com.zapp.tv.data.MusicDiscovery.UNMATCHED)) }, onAlbum = t.album?.let { al ->
            { pages += MusicPage.Album(com.zapp.tv.data.MusicAlbum("q:$al|${t.artist}", al, t.artist, t.artwork, null, null, com.zapp.tv.data.MusicDiscovery.UNMATCHED)) }
        }) { menuFor = null }
    }
}

/** Hold OK on an artist: open them, or start a radio of them and artists like them. */
@Composable
private fun ArtistMenu(a: MusicArtist, onOpen: () -> Unit, onRadio: () -> Unit, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus().width(420.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(a.name, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            Spacer(Modifier.height(6.dp))
            IconMenuItem(MusicIcon.Radio, "Start radio", first) { onRadio(); onClose() }
            IconMenuItem(MusicIcon.Artist, "Open ${a.name}", null) { onOpen(); onClose() }
        }
    }
}

/** A row of cards: the focus ring is never cut at the edges, and the row glides without a bounce. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun MusicRow(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val rowFocus = remember { RowFocus() }
    val margin = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.toPx() }
    RowScrolling(40.dp, middle = 0f) {
        androidx.compose.runtime.CompositionLocalProvider(LocalRowFocus provides rowFocus) {
        LazyRow(
            Modifier
                .extendLeft(40.dp)
                .softRightEdge()
                // Cards are measured on screen; the first one in view starts a margin in from the row's edge.
                .onPlaced { rowFocus.start = it.positionInRoot().x + margin }
                .focusProperties { enter = { rowFocus.target() } },
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 8.dp, bottom = 8.dp),
            content = content,
        )
        }
    }
}

/** Music's search keyboard: what's typed, the app's own keys, then suggestions (or recent searches). */
@Composable
private fun MusicKeys(query: String, onQuery: (String) -> Unit, firstKey: FocusRequester) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { res ->
        val text = res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!text.isNullOrBlank()) onQuery(text.take(60))
    }
    Column(Modifier.width(276.dp)) {
        Box(
            Modifier
                .width(271.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(ZappColors.Glass)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                if (query.isEmpty()) "Songs, artists, albums…" else "$query▏",
                color = if (query.isEmpty()) ZappColors.Faint else ZappColors.Text,
                fontSize = TextSize.Body,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(12.dp))
        Keyboard(
            firstKey = firstKey,
            onType = { onQuery((query + it).take(60)) },
            onSpace = { if (query.isNotEmpty() && !query.endsWith(" ")) onQuery("$query ") },
            onDelete = { onQuery(query.dropLast(1)) },
            onClear = { onQuery("") },
            onVoice = {
                val intent = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Say a song, artist or album")
                try {
                    voice.launch(intent)
                } catch (e: Exception) {
                    android.widget.Toast.makeText(context, "Voice search isn't available on this TV", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
}

/** A row on a page: moving into it shows all of it (names under the covers too), not just the card. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun Modifier.showWholeOnFocus(): Modifier {
    val r = remember { androidx.compose.foundation.relocation.BringIntoViewRequester() }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    return this
        .then(Modifier.bringIntoViewRequester(r))
        .onFocusChanged {
            if (it.hasFocus) scope.launch {
                androidx.compose.runtime.withFrameNanos { }
                r.bringIntoView()
            }
        }
}

/**
 * Down at the very end of a page goes back to its top (the page's Play button), scrolling there
 * first: the songs above aren't all laid out, so stepping up through them one by one can't work.
 * Holding Down stops at the end.
 */
@Composable
private fun Modifier.downAtEndToTop(state: androidx.compose.foundation.lazy.LazyListState, scope: kotlinx.coroutines.CoroutineScope, top: FocusRequester): Modifier {
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    return onKeyEvent { e ->
        if (e.type != androidx.compose.ui.input.key.KeyEventType.KeyDown || e.key != androidx.compose.ui.input.key.Key.DirectionDown) return@onKeyEvent false
        if (fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Down)) return@onKeyEvent true
        if (e.nativeKeyEvent.repeatCount > 0) return@onKeyEvent true
        scope.launch {
            state.scrollToItem(0)
            androidx.compose.runtime.withFrameNanos { }
            top.tryRequest()
        }
        true
    }
}

/** A page's header: coming up to it shows the whole page top, not just its buttons. */
private fun Modifier.toTopOnFocus(state: androidx.compose.foundation.lazy.LazyListState, scope: kotlinx.coroutines.CoroutineScope): Modifier =
    onFocusChanged { if (it.hasFocus && (state.firstVisibleItemIndex != 0 || state.firstVisibleItemScrollOffset != 0)) scope.launch { state.animateScrollToItem(0) } }

/** For the screen tests: made-up Home rows (no network), and where focus is. */
internal object MusicTestHooks {
    var rows: List<com.zapp.tv.data.MusicRow>? = null
    var artist: MusicArtistPage? = null
    var similar: List<MusicArtist>? = null
    /** The card with focus, and the page's scroll position. */
    var focused: androidx.compose.ui.layout.LayoutCoordinates? = null
    var focusedRow: Int = -1
    /** The song with focus, and the open page's list. */
    var label: String? = null
    var list: androidx.compose.foundation.lazy.LazyListState? = null
    var page: androidx.compose.foundation.lazy.LazyListState? = null
}

/** The cards laid out in one row, so coming into the row always lands on its first card. */
private class RowFocus {
    val cards = HashMap<FocusRequester, Float>()
    var last: FocusRequester? = null
    /**
     * Coming into the row: its first card (a row you haven't moved along is always at its start), or,
     * when you've moved this row along yourself, the first card in view. The row itself never moves
     * when you come into it.
     */
    /** Where the row's visible part starts on screen (px), set by the row. */
    var start = 0f

    fun target(): FocusRequester =
        cards.entries.filter { it.value > start - 10f }.minByOrNull { it.value }?.key?.orDefault()
            ?: FocusRequester.Default
}

private val LocalRowFocus = androidx.compose.runtime.staticCompositionLocalOf<RowFocus?> { null }

/** Put on a card in a row: notes where it is and when it has focus. */
@Composable
private fun Modifier.inRow(): Modifier {
    val rf = LocalRowFocus.current ?: return this
    val r = remember { FocusRequester() }
    androidx.compose.runtime.DisposableEffect(r) {
        onDispose {
            rf.cards.remove(r)
            if (rf.last === r) rf.last = null
        }
    }
    var coords by remember { mutableStateOf<androidx.compose.ui.layout.LayoutCoordinates?>(null) }
    return this
        .trackedFocusRequester(r)
        .onPlaced {
            coords = it
            // On screen, not within the card's own box (every card would read 0 there).
            rf.cards[r] = it.positionInRoot().x
        }
        .onFocusChanged {
            if (it.hasFocus) {
                rf.last = r
                MusicTestHooks.focused = coords
            }
        }
}

/** Hold OK on a song: play it next, add it to the queue, or go to its artist or album. */
@Composable
private fun TrackMenu(t: MusicTrack, music: MusicPlayer, lib: com.zapp.tv.data.MusicLibrary, onAddTo: () -> Unit, onRadio: () -> Unit, onArtist: () -> Unit, onAlbum: (() -> Unit)?, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus().width(420.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(t.title, fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 10.dp))
            if (t.artist.isNotBlank()) Text(t.artist, color = ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.padding(start = 10.dp, bottom = 8.dp))
            IconMenuItem(MusicIcon.PlayNext, "Play next", first) { music.playNext(t); onClose() }
            IconMenuItem(MusicIcon.AddToQueue, "Add to queue", null) { music.addToQueue(t); onClose() }
            val liked = lib.isLiked(t)
            IconMenuItem(if (liked) MusicIcon.HeartOn else MusicIcon.Heart, if (liked) "Remove from Liked songs" else "Add to Liked songs", null) { lib.setLiked(t, !liked); onClose() }
            IconMenuItem(MusicIcon.Playlist, "Add to a playlist…", null) { onAddTo(); onClose() }
            if (t.artist.isNotBlank()) IconMenuItem(MusicIcon.Radio, "Start radio", null) { onRadio(); onClose() }
            if (t.artist.isNotBlank()) IconMenuItem(MusicIcon.Artist, "Go to ${t.artist}", null) { onArtist(); onClose() }
            onAlbum?.let { IconMenuItem(MusicIcon.Album, "Go to the album", null) { it(); onClose() } }
        }
    }
}

@Composable
private fun MusicLabel(text: String) {
    Text(text, color = ZappColors.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, modifier = Modifier.padding(bottom = 6.dp))
}

/** The big banner at the top of Music Home. */
@Composable
private fun Featured(kicker: String, title: String, sub: String, art: String?, onPlay: () -> Unit, onOpen: (() -> Unit)?) {
    val colors = rememberCoverColors(art)
    val c0 = colors?.getOrNull(0) ?: ZappColors.Brand1
    val c1 = colors?.getOrNull(1) ?: ZappColors.Brand2
    Box(
        Modifier
            .fillMaxWidth()
            .height(250.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(c0.copy(alpha = 0.55f), c1.copy(alpha = 0.32f), Color(0x22000000)))),
    ) {
        Row(Modifier.fillMaxSize().padding(26.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(198.dp).clip(RoundedCornerShape(14.dp)).background(Color(0x33000000))) {
                art?.let { AsyncImage(model = it, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(30.dp))
            Column(Modifier.weight(1f)) {
                Text(kicker, color = Color.White.copy(alpha = 0.75f), fontSize = TextSize.Label, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.height(6.dp))
                Text(title, fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 38.sp)
                if (sub.isNotBlank()) Text(sub, fontSize = 17.sp, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ZButton("▶  Play", onPlay, style = ButtonStyle.Primary)
                    onOpen?.let { ZButton("See songs", it) }
                }
            }
        }
    }
}

/** A mix: its name written large over the cover, on the cover's own colour. */
@Composable
private fun MixCard(p: MusicPlaylist, onClick: () -> Unit) {
    val setFocus = LocalArtFocus.current
    val colors = rememberCoverColors(p.artwork)
    val c = colors?.getOrNull(0) ?: ZappColors.Brand1
    Column(Modifier.width(184.dp)) {
        FocusSurface(
            onClick = onClick,
            onFocusChange = { if (it) setFocus(p.artwork) },
            modifier = Modifier.inRow().size(184.dp),
            shape = RoundedCornerShape(14.dp),
            focusScale = 1f,
            restColor = c.copy(alpha = 0.35f),
            focusColor = c.copy(alpha = 0.35f),
            ring = true,
            ringCorner = 14.dp,
        ) {
            p.artwork?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.85f, modifier = Modifier.fillMaxSize()) }
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, c.copy(alpha = 0.55f), Color(0xDD000000)))))
            Text(
                p.title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                lineHeight = 22.sp,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(p.creator.orEmpty(), color = ZappColors.Dim, fontSize = TextSize.Tag, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun duration(sec: Int?): String = sec?.let { "%d:%02d".format(it / 60, it % 60) }.orEmpty()

@Composable
private fun TrackRow(t: MusicTrack, number: Int?, current: Boolean, requester: FocusRequester? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        onFocusChange = { if (it) MusicTestHooks.label = t.title },
        modifier = Modifier.fillMaxWidth(),
        focusRequester = requester,
        shape = RoundedCornerShape(10.dp),
        focusScale = 1f,
        restColor = if (current) ZappColors.Glass else Color.Transparent,
    ) { focused ->
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (current) Box(Modifier.width(28.dp)) { ActIcon(Act.Play, if (focused) ZappColors.OnFocusDim else ZappColors.Faint, 12.dp) }
            else Text(number?.toString().orEmpty(), color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.width(28.dp))
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)).background(ZappColors.Glass)) {
                t.artwork?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, color = if (focused) ZappColors.OnFocus else ZappColors.Text, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(listOfNotNull(t.artist.takeIf { it.isNotBlank() }, t.album).joinToString("  ·  "), color = if (focused) ZappColors.OnFocusDim else ZappColors.Dim, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(duration(t.durationSec), color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, fontSize = TextSize.Small)
        }
    }
}

@Composable
private fun CoverCard(art: String?, title: String, sub: String, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val setFocus = LocalArtFocus.current
    Column(Modifier.width(176.dp)) {
        FocusSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            onFocusChange = { if (it) setFocus(art) },
            modifier = Modifier.inRow().size(176.dp),
            shape = RoundedCornerShape(10.dp),
            focusScale = 1f,
            restColor = ZappColors.Glass,
            focusColor = ZappColors.Glass,
            ring = true,
        ) {
            art?.let { AsyncImage(model = it, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotBlank()) Text(sub, color = ZappColors.Dim, fontSize = TextSize.Tag, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A music video in a row: its picture (16:9), and its title underneath. OK watches it full screen. */
@Composable
private fun VideoCard(art: String?, title: String, onClick: () -> Unit) {
    Column(Modifier.width(256.dp)) {
        FocusSurface(
            onClick = onClick,
            modifier = Modifier.inRow().fillMaxWidth().aspectRatio(16f / 9f),
            shape = RoundedCornerShape(10.dp),
            focusScale = 1f,
            restColor = ZappColors.Glass,
            focusColor = ZappColors.Glass,
            ring = true,
        ) {
            art?.let { AsyncImage(model = it, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ArtistCard(a: MusicArtist, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val setFocus = LocalArtFocus.current
    Column(Modifier.width(140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FocusSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            onFocusChange = { if (it) setFocus(a.artwork) },
            modifier = Modifier.inRow().size(132.dp),
            shape = CircleShape,
            focusScale = 1f,
            restColor = ZappColors.Glass,
            focusColor = ZappColors.Glass,
            ring = true,
            ringCorner = 66.dp,
        ) {
            if (a.artwork != null) {
                AsyncImage(model = a.artwork, contentDescription = a.name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(CircleShape))
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(a.name.take(1), fontSize = TextSize.Hero, color = ZappColors.Dim) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(a.name, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Loading, a problem, or the page itself. */
@Composable
private fun <T> Loaded(load: suspend () -> T, key: Any, content: @Composable (T) -> Unit) {
    val state by produceState<Result<T>?>(null, key) { value = runCatching { load() } }
    when (val s = state) {
        null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { ZappLoader(40.dp) }
        else -> s.fold(
            onSuccess = { content(it) },
            onFailure = { e -> Box(Modifier.fillMaxSize().padding(40.dp)) { Text(e.message ?: "Couldn't open this.", color = ZappColors.Dim, fontSize = TextSize.Body) } },
        )
    }
}

/** Big cover (or photo) on the left, title, details and Play on the right. */
@Composable
private fun PageHeader(art: String?, round: Boolean, kicker: String, title: String, details: String, about: String?, playFocus: FocusRequester, onPlay: (() -> Unit)?, onShuffle: (() -> Unit)?, extra: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.Bottom) {
        Box(Modifier.size(200.dp).clip(if (round) CircleShape else RoundedCornerShape(12.dp)).background(ZappColors.Glass)) {
            art?.let { AsyncImage(model = it, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.width(28.dp))
        Column(Modifier.weight(1f)) {
            Text(kicker, color = ZappColors.Brand2, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            Spacer(Modifier.height(6.dp))
            Text(title, fontSize = TextSize.Hero, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (details.isNotBlank()) Text(details, color = ZappColors.Dim, fontSize = TextSize.Body)
            about?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = ZappColors.Dim, fontSize = TextSize.Small, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 680.dp))
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                onPlay?.let { ZButton("▶  Play", it, style = ButtonStyle.Primary, focusRequester = playFocus) }
                onShuffle?.let { ZButton("Shuffle", it) }
                extra?.invoke()
            }
        }
    }
}

@Composable
private fun AlbumPage(vm: AppViewModel, music: MusicPlayer, album: MusicAlbum, onMenu: (MusicTrack) -> Unit, playFocus: FocusRequester, open: (MusicPage) -> Unit) {
    Loaded<MusicAlbumPage>({ vm.musicAddons.album(album).also { vm.musicLibrary.opened(it.album) } }, album) { page ->
        val lib = vm.musicLibrary
        TrackListPage(
            music, page.album.artwork, false, "ALBUM", page.album.title, listOfNotNull(page.album.artist, page.album.year, "${page.tracks.size} songs").joinToString("  ·  "), page.description, page.tracks, onMenu, playFocus,
            extra = {
                lib.version.intValue
                val saved = lib.isSaved(page.album)
                ZButton(if (saved) "✓ In your library" else "+ Save album", { lib.setSaved(page.album, !saved) })
            },
        )
    }
}

@Composable
private fun PlaylistPage(vm: AppViewModel, music: MusicPlayer, playlist: MusicPlaylist, onMenu: (MusicTrack) -> Unit, playFocus: FocusRequester) {
    val isMix = playlist.addonId == com.zapp.tv.data.MusicDiscovery.MIX
    Loaded<MusicPlaylistPage>({
        if (isMix) {
            com.zapp.tv.data.MusicPlaylistPage(playlist, playlist.creator, vm.musicDiscovery.mixTracks(playlist.id, vm.musicHistory.recent()))
        } else {
            vm.musicAddons.playlist(playlist).also { vm.musicLibrary.opened(it.playlist) }
        }
    }, playlist) { page ->
        val lib = vm.musicLibrary
        TrackListPage(
            music, page.playlist.artwork, false, if (isMix) "MIX" else "PLAYLIST", page.playlist.title,
            listOfNotNull(page.playlist.creator.takeIf { !isMix }, "${page.tracks.size} songs").joinToString("  ·  "), page.description, page.tracks, onMenu, playFocus,
            extra = if (isMix) null else ({
                lib.version.intValue
                val saved = lib.isSaved(page.playlist)
                ZButton(if (saved) "✓ In your library" else "+ Save playlist", { lib.setSaved(page.playlist, !saved) })
            }),
        )
    }
}

@Composable
private fun TrackListPage(music: MusicPlayer, art: String?, round: Boolean, kicker: String, title: String, details: String, about: String?, tracks: List<MusicTrack>, onMenu: (MusicTrack) -> Unit, playFocus: FocusRequester, extra: (@Composable () -> Unit)? = null) {
    LaunchedEffect(Unit) {
        delay(120)
        playFocus.tryRequest()
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    MinimalScrolling { LazyColumn(
        Modifier.fillMaxSize().downAtEndToTop(listState, scope, playFocus),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 28.dp, bottom = 24.dp),
    ) {
        item(key = "head") {
            Box(Modifier.padding(bottom = 18.dp).toTopOnFocus(listState, scope)) {
                PageHeader(
                    art, round, kicker, title, details, about, playFocus,
                    onPlay = if (tracks.isNotEmpty()) ({ music.play(tracks, 0) }) else null,
                    onShuffle = if (tracks.size > 1) ({ music.play(tracks.shuffled(), 0) }) else null,
                    extra = extra,
                )
            }
        }
        itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
            TrackRow(t, i + 1, music.current?.id == t.id, onLongClick = { onMenu(t) }) { music.playOrOpen(tracks, i) }
        }
    } }
}

@Composable
private fun ArtistPage(vm: AppViewModel, music: MusicPlayer, artist: MusicArtist, onMenu: (MusicTrack) -> Unit, playFocus: FocusRequester, open: (MusicPage) -> Unit) {
    // Photo, banner and story from TheAudioDB, and artists like them.
    val info by produceState<com.zapp.tv.data.ArtistInfo?>(null, artist.name) { value = vm.musicDiscovery.artistInfo(artist.name) }
    val similar by produceState(emptyList<MusicArtist>(), artist.name) { value = MusicTestHooks.similar ?: vm.musicDiscovery.similarArtists(artist.name) }
    // After a music video watched from here closes, focus comes back to the page.
    var wasWatching by remember { mutableStateOf(false) }
    LaunchedEffect(music.watching) {
        if (music.watching != null) {
            wasWatching = true
        } else if (wasWatching) {
            wasWatching = false
            delay(150)
            if (!music.fullScreen) playFocus.tryRequest()
        }
    }
    // The artist's videos, found on YouTube by name (an artist opened through another add-on, such
    // as Nebula, has no videos of its own).
    val found by produceState(emptyList<MusicTrack>(), artist.name) {
        value = emptyList()
        if (MusicTestHooks.artist != null) return@produceState
        value = runCatching { vm.ytMusic.artistClips(artist.name) }.getOrDefault(emptyList())
    }
    // Apple's short previews of the artist's music videos: a light loop for behind the page, and
    // videos to watch when YouTube has none.
    val previews by produceState(emptyList<com.zapp.tv.data.MusicClip>(), artist.name) {
        value = emptyList()
        if (MusicTestHooks.artist != null) return@produceState
        value = runCatching { vm.musicDiscovery.artistPreviews(artist.name) }.getOrDefault(emptyList())
    }
    // A silent clip of the artist, looping behind the page (Settings, Music videos: "and artist clips"),
    // a moment after the page opens.
    var settled by remember(artist.name) { mutableStateOf(false) }
    LaunchedEffect(artist.name) {
        delay(1_500)
        settled = true
    }
    val clipOn = vm.settings.musicVideos >= 2 && settled
    // Light: Apple's preview, else YouTube's clip. Sharp and Sharpest (Settings): the other way round.
    val sharp = vm.settings.musicVideoQuality >= 1
    val apple0 = if (clipOn) previews.firstOrNull() else null
    val yt0 = if (clipOn) found.firstOrNull() else null
    val useYt = if (sharp) yt0 != null else apple0 == null
    val appleClip = if (useYt) null else apple0
    val clip = if (useYt) yt0 else null
    Box(Modifier.fillMaxSize()) {
    info?.banner?.let { banner ->
        // Faded out at every edge, so it melts into the page rather than stopping in a line.
        AsyncImage(
            model = banner,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = 0.4f,
            modifier = Modifier
                .fillMaxWidth()
                .height(400.dp)
                .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Color.Transparent, 0.18f to Color.Black, 0.82f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Black, 0.45f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                },
        )
    }
    appleClip?.let { c ->
        androidx.compose.runtime.key(c.url) {
            ClipBackdrop(
                c.url, Modifier.fillMaxSize(), paused = music.watching != null,
                shade = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xD6000000), Color(0xEB000000))),
                edge = ZappColors.Bg,
            )
        }
    }
    clip?.let { c ->
        MusicVideoBackdrop(
            c.id, Modifier.fillMaxSize(), startMs = 25_000L, paused = music.watching != null,
            shade = androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color(0xD6000000), Color(0xEB000000))),
            edge = ZappColors.Bg,
        )
    }
    Loaded<MusicArtistPage>({ MusicTestHooks.artist?.let { it.copy(artist = artist) } ?: vm.musicAddons.artist(artist) }, artist) { page ->
        LaunchedEffect(Unit) {
            delay(120)
            playFocus.tryRequest()
        }
        val lib = vm.musicLibrary
        val listState = androidx.compose.foundation.lazy.rememberLazyListState().also { MusicTestHooks.list = it }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        MinimalScrolling { LazyColumn(
            Modifier.fillMaxSize().downAtEndToTop(listState, scope, playFocus),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 28.dp, bottom = 48.dp),
        ) {
            item(key = "head") {
                Box(Modifier.padding(bottom = 18.dp).toTopOnFocus(listState, scope)) {
                    PageHeader(
                        info?.photo ?: page.artist.artwork, true, "ARTIST", page.artist.name, page.artist.genres.take(3).joinToString("  ·  "), page.bio ?: info?.bio, playFocus,
                        onPlay = if (page.topTracks.isNotEmpty()) ({ music.play(page.topTracks, 0) }) else null,
                        onShuffle = if (page.topTracks.size > 1) ({ music.play(page.topTracks.shuffled(), 0) }) else null,
                        extra = {
                            lib.version.intValue
                            val on = lib.isFollowed(page.artist)
                            ZButton(if (on) "✓ Following" else "+ Follow", { lib.setFollowed(page.artist.copy(artwork = info?.photo ?: page.artist.artwork), !on) })
                        },
                    )
                }
            }
            if (page.topTracks.isNotEmpty()) {
                item(key = "popular") { MusicLabel("Popular") }
                itemsIndexed(page.topTracks.take(10), key = { i, t -> "p$i:${t.id}" }) { i, t ->
                    TrackRow(t, i + 1, music.current?.id == t.id, onLongClick = { onMenu(t) }) { music.playOrOpen(page.topTracks, i) }
                }
            }
            val appleVideos = previews.map { c ->
                MusicTrack("clip:" + c.url, c.title, c.artist, null, null, c.art, null, c.url, com.zapp.tv.data.MusicDiscovery.CLIP)
            }
            // While YouTube is refusing Axon (a bot check), its videos can't play, so Apple's come first.
            val videos = if (vm.youtube.blocked && appleVideos.isNotEmpty()) appleVideos else page.videos.ifEmpty { found }.ifEmpty { appleVideos }
            if (videos.isNotEmpty()) {
                item(key = "videos") {
                    Column(Modifier.showWholeOnFocus().padding(top = 18.dp)) {
                        MusicLabel("Videos")
                        MusicRow {
                            itemsIndexed(videos, key = { i, v -> "$i:${v.id}" }) { _, v -> VideoCard(v.artwork, v.title) { music.watch(v) } }
                        }
                    }
                }
            }
            if (page.albums.isNotEmpty()) {
                item(key = "albums") {
                    Column(Modifier.showWholeOnFocus().padding(top = 18.dp)) {
                        MusicLabel("Albums")
                        MusicRow {
                            itemsIndexed(page.albums, key = { i, a -> "$i:${a.id}" }) { _, a -> CoverCard(a.artwork, a.title, a.year.orEmpty()) { open(MusicPage.Album(a)) } }
                        }
                    }
                }
            }
            if (similar.isNotEmpty()) {
                item(key = "similar") {
                    Column(Modifier.showWholeOnFocus().padding(top = 18.dp)) {
                        MusicLabel("Artists like ${page.artist.name}")
                        MusicRow {
                            itemsIndexed(similar, key = { i, a -> "$i:${a.id}" }) { _, a -> ArtistCard(a) { open(MusicPage.Artist(a)) } }
                        }
                    }
                }
            }
        } }
    }
    }
}



/** Library: liked songs, your playlists, and what you've saved. */
private fun libraryRows(
    scope: androidx.compose.foundation.lazy.LazyListScope,
    vm: AppViewModel,
    lib: com.zapp.tv.data.MusicLibrary,
    version: Int,
    music: MusicPlayer,
    onMenu: (MusicTrack) -> Unit,
    onArtistMenu: (MusicArtist) -> Unit,
    open: (MusicPage) -> Unit,
) = with(scope) {
    item(key = "lib:mine") {
        version
        val liked = lib.likedSongs()
        val own = lib.own()
        var naming by remember { mutableStateOf(false) }
        Column {
            MusicLabel("Your playlists")
            MusicRow {
                item(key = "liked") { CoverCard(liked.firstOrNull()?.artwork, "Liked songs", "${liked.size} songs") { open(MusicPage.Liked) } }
                itemsIndexed(own, key = { i, p -> "$i:${p.id}" }) { _, p -> CoverCard(p.tracks.firstOrNull()?.artwork, p.name, "${p.tracks.size} songs") { open(MusicPage.Own(p.id)) } }
                item(key = "new") { CoverCard(null, "+ New playlist", "Make your own") { naming = true } }
            }
        }
        if (naming) NamePlaylist(onDone = { n -> if (n.isNotBlank()) lib.create(n); naming = false })
    }
    val albums = lib.albums().also { version }
    if (albums.isNotEmpty()) item(key = "lib:albums") {
        Column {
            MusicLabel("Saved albums")
            MusicRow { itemsIndexed(albums, key = { i, a -> "$i:" + a.addonId + a.id }) { _, a -> CoverCard(a.artwork, a.title, a.artist.orEmpty()) { open(MusicPage.Album(a)) } } }
        }
    }
    val playlists = lib.playlists().also { version }
    if (playlists.isNotEmpty()) item(key = "lib:playlists") {
        Column {
            MusicLabel("Saved playlists")
            MusicRow { itemsIndexed(playlists, key = { i, p -> "$i:" + p.addonId + p.id }) { _, p -> CoverCard(p.artwork, p.title, p.creator.orEmpty()) { open(MusicPage.Playlist(p)) } } }
        }
    }
    val artists = lib.artists().also { version }
    if (artists.isNotEmpty()) item(key = "lib:artists") {
        Column {
            MusicLabel("Artists you follow")
            MusicRow { itemsIndexed(artists, key = { i, a -> "$i:" + a.name }) { _, a -> ArtistCard(a, onLongClick = { onArtistMenu(a) }) { open(MusicPage.Artist(a)) } } }
        }
    }
    item(key = "lib:yt") {
        val y = vm.ytMusic
        if (y.enabled && y.signedIn) {
            val yt by produceState(emptyList<MusicPlaylist>(), vm.musicTick) { value = runCatching { y.myPlaylists() }.getOrDefault(emptyList()) }
            if (yt.isNotEmpty()) Column {
                MusicLabel("Your YouTube playlists")
                MusicRow { itemsIndexed(yt, key = { i, p -> "$i:${p.id}" }) { _, p -> CoverCard(p.artwork, p.title, p.trackCount?.let { "$it songs" }.orEmpty()) { open(MusicPage.Playlist(p)) } } }
            }
        }
    }
}

/** Naming a new playlist. */
@Composable
private fun NamePlaylist(onDone: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        field.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = { onDone("") }) {
        DialogBlurBehind()
        Column(Modifier.width(460.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("New playlist", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold)
            TvTextField(label = "Name", value = name, onValueChange = { name = it }, placeholder = "Sunday morning", last = true, focusRequester = field)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZButton("Make it", { onDone(name) }, style = ButtonStyle.Primary)
                ZButton("Cancel", { onDone("") }, style = ButtonStyle.Quiet)
            }
        }
    }
}

/** Add a song to one of your playlists (or a new one). */
@Composable
private fun AddToPlaylist(t: MusicTrack, lib: com.zapp.tv.data.MusicLibrary, onClose: () -> Unit) {
    var naming by remember { mutableStateOf(false) }
    if (naming) {
        NamePlaylist { n ->
            if (n.isNotBlank()) lib.create(n, t)
            onClose()
        }
        return
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    val own = lib.own()
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        DialogBlurBehind()
        Column(
            Modifier.wrapFocus().width(440.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(horizontal = 14.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text("Add to a playlist", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
            Text(t.title, color = ZappColors.Faint, fontSize = TextSize.Small, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 10.dp, bottom = 8.dp))
            IconMenuItem(MusicIcon.AddToQueue, "New playlist…", first) { naming = true }
            own.forEach { p -> IconMenuItem(MusicIcon.Playlist, p.name, null) { lib.addTo(p.id, t); onClose() } }
        }
    }
}
