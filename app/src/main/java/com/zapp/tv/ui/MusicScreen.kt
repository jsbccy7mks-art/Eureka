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
import androidx.compose.foundation.layout.heightIn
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
/** Cards on Music pages: a cover and a round artist. */
private val CoverSize = 144.dp
private val ArtistSize = 112.dp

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
    // Rows of Music Home this profile has hidden ("Customise this page", at the bottom of Home).
    var hiddenRows by remember { mutableStateOf(vm.settings.musicHiddenRows.split(',').filter { it.isNotBlank() }.toSet()) }
    var customising by remember { mutableStateOf(false) }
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
        // Yours first (mixes, what you play, what you like), then moods, then what's on in the charts.
        val order = listOf("mixes", "daily", "wrapped", "recent", "because", "likes", "artists", "newYours", "rediscover", "moods", "ytLiked", "ytPlaylists", "more", "similar", "ukSongs", "releases", "ukAlbums", "world")
        fun publish() { value = order.mapNotNull { rows[it] }.filter { it.tracks.isNotEmpty() || it.albums.isNotEmpty() || it.artists.isNotEmpty() || it.playlists.isNotEmpty() } }
        val liked = vm.musicLibrary.likedSongs()
        fun trackKey(t: MusicTrack) = t.title.lowercase() + "|" + t.artist.lowercase()
        if (recent.isNotEmpty()) rows["recent"] = com.zapp.tv.data.MusicRow("recent", "Recently played", tracks = recent.take(20))
        d.mixes(recent, liked).takeIf { it.isNotEmpty() }?.let { rows["mixes"] = com.zapp.tv.data.MusicRow("mixes", "Made for you", playlists = it) }
        // Three Daily Mixes, and your month (or year) in music once you've played enough.
        d.dailyMixes(recent, liked).takeIf { it.isNotEmpty() }?.let { rows["daily"] = com.zapp.tv.data.MusicRow("daily", "Daily Mixes", playlists = it) }
        vm.musicPlays.cards().takeIf { it.isNotEmpty() }?.let { rows["wrapped"] = com.zapp.tv.data.MusicRow("wrapped", "Your music", playlists = it) }
        if (liked.isNotEmpty()) rows["likes"] = com.zapp.tv.data.MusicRow("likes", "Your liked songs", tracks = liked.take(30))
        // Liked songs you haven't played lately, for finding them again.
        val played = recent.map(::trackKey).toSet()
        liked.filterNot { trackKey(it) in played }.shuffled().take(20).takeIf { it.size >= 4 }
            ?.let { rows["rediscover"] = com.zapp.tv.data.MusicRow("rediscover", "Rediscover your likes", tracks = it) }
        // The artists you like most (plays and likes together), with a picture from one of their songs.
        d.topArtists(recent, 12, liked).takeIf { it.size >= 3 }?.let { names ->
            val pool = liked + recent
            rows["artists"] = com.zapp.tv.data.MusicRow(
                "artists", "Your artists",
                artists = names.map { n -> com.zapp.tv.data.MusicArtist("q:$n", n, pool.firstOrNull { it.artist.contains(n, true) && it.artwork != null }?.artwork, emptyList(), com.zapp.tv.data.MusicDiscovery.UNMATCHED) },
            )
        }
        rows["moods"] = com.zapp.tv.data.MusicRow("moods", "Moods", playlists = d.moodMixes())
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
            // New albums from the artists you like most.
            d.topArtists(recent, 8, liked).takeIf { it.size >= 3 }?.let { names ->
                launch { rows["newYours"] = com.zapp.tv.data.MusicRow("newYours", "New from artists you like", albums = d.newFromArtists(names)); publish() }
            }
            // Songs like one you liked (a different one each day).
            liked.takeIf { it.isNotEmpty() }?.let { l ->
                val pick = l[((System.currentTimeMillis() / 86_400_000L) % l.size).toInt()]
                launch { rows["because"] = com.zapp.tv.data.MusicRow("because", "Because you liked ${pick.title}", tracks = d.similarSongs(pick.artist)); publish() }
            }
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
                Text("Music", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold, fontFamily = if (LookState.look == Look.Cinema) CinemaFont else null)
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
                if (searching) {
                    ZappLoader(16.dp)
                    Spacer(Modifier.width(12.dp))
                }
                // What's playing, in the top right: cover, song, play/pause, next, stop.
                if (music.current != null && !music.fullScreen) MusicMiniBar(music) { tabsFocus.tryRequest() }
            }
            // With no music source on, the way to add one; otherwise nothing here (it used to list the sources).
            if (!vm.ytMusic.enabled && addons.isEmpty()) {
                Text(
                    "Switch on YouTube Music (Settings, Add-ons), or add a music add-on from your phone (Phone setup, Add-on, Music add-on).",
                    color = ZappColors.Dim,
                    fontSize = TextSize.Small,
                )
            }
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
                    val all = remember(libVersion) { lib.likedSongs() }
                    // Newest likes first; A to Z by title; or grouped by artist.
                    var sort by remember { mutableStateOf(0) }
                    val liked = remember(all, sort) {
                        when (sort) {
                            1 -> all.sortedBy { it.title.lowercase() }
                            2 -> all.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
                            else -> all
                        }
                    }
                    TrackListPage(
                        music, all.firstOrNull()?.artwork, false, "YOUR LIBRARY", "Liked songs", "${liked.size} songs", null, liked, onMenu, pageFocus,
                        extra = {
                            if (all.size >= 3) {
                                ZButton("Liked Mix", {
                                    pages += MusicPage.Playlist(
                                        MusicPlaylist(com.zapp.tv.data.MusicDiscovery.LIKED_MIX, "Liked Mix", "Your likes, and more like them", all.firstOrNull { it.artwork != null }?.artwork, null, com.zapp.tv.data.MusicDiscovery.MIX),
                                    )
                                })
                            }
                            ZButton("Sort: " + listOf("Newest", "A to Z", "Artist")[sort], { sort = (sort + 1) % 3 })
                            if (all.isNotEmpty()) {
                                ZButton("Save as playlist", {
                                    lib.createWith("Liked songs", all)
                                    vm.showToast("Saved ${all.size} songs as a playlist")
                                }, style = ButtonStyle.Quiet)
                            }
                        },
                    )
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
                            val artistCols = ((maxWidth + 14.dp) / (ArtistSize + 14.dp)).toInt().coerceAtLeast(1)
                            val coverCols = ((maxWidth + 14.dp) / (CoverSize + 14.dp)).toInt().coerceAtLeast(1)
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
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 28.dp, bottom = 110.dp),
                ) {
                    item(key = "head") { musicHead() }
                    if (section == "library") libraryRows(this, vm, lib, libVersion, music, onMenu, { artistMenuFor = it }) { pages += it }
                    if (section == "home") {
                        // The banner: the song you were last on (with your mix beside it), or your mix, or the UK's number one.
                        val mix = homeRows.firstOrNull { it.id == "mixes" }?.playlists?.firstOrNull()
                        val last = homeRows.firstOrNull { it.id == "recent" }?.tracks?.firstOrNull()
                        val top = homeRows.firstOrNull { it.id == "ukSongs" }?.tracks
                        fun playMix(m: MusicPlaylist) {
                            scope.launch {
                                val t = runCatching { vm.musicDiscovery.mixTracks(m.id, vm.musicHistory.recent(), lib.likedSongs()) }.getOrDefault(emptyList())
                                if (t.isNotEmpty()) music.play(t, 0) else vm.showToast("Couldn't make your mix just now")
                            }
                        }
                        if ("hero" !in hiddenRows && (last != null || mix != null || !top.isNullOrEmpty())) item(key = "hero") {
                            if (last != null) {
                                Featured(
                                    kicker = "PICK UP WHERE YOU LEFT OFF", title = last.title, sub = last.artist, art = last.artwork,
                                    onPlay = { music.playOrOpenRadio(last) },
                                    onOpen = if (mix != null) ({ pages += MusicPage.Playlist(mix) }) else null,
                                    openLabel = "Your Mix",
                                )
                            } else if (mix != null) {
                                Featured(
                                    kicker = "MADE FOR YOU", title = mix.title, sub = mix.creator.orEmpty(), art = mix.artwork,
                                    onPlay = { playMix(mix) },
                                    onOpen = { pages += MusicPage.Playlist(mix) },
                                )
                            } else if (top != null) {
                                val t = top.first()
                                Featured(kicker = "NUMBER 1 IN THE UK", title = t.title, sub = t.artist, art = t.artwork, onPlay = { music.play(top, 0) }, onOpen = null)
                            }
                        }
                        // Jump back in: albums and playlists you opened lately.
                        val places = lib.recentPlaces().also { libVersion }
                        if (places.isNotEmpty() && "jump" !in hiddenRows) item(key = "jump") {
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
                        homeRows.filter { it.id !in hiddenRows }.forEach { row ->
                            item(key = "home:" + row.id) {
                                Column {
                                    MusicLabel(row.title)
                                    MusicRow {
                                        when {
                                            row.id == "mixes" || row.id == "moods" || row.id == "daily" || row.id == "wrapped" -> itemsIndexed(row.playlists, key = { i, p -> "mix$i:${p.id}" }) { _, p ->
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
                        item(key = "customise") {
                            Row(Modifier.padding(start = 40.dp, top = 8.dp)) {
                                ZButton("Customise this page", { customising = true }, style = ButtonStyle.Quiet)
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
    if (customising) {
        CustomiseRows(
            rows = listOf("hero" to "Top banner", "jump" to "Jump back in") + homeRows.map { it.id to it.title },
            hidden = hiddenRows,
            onToggle = { id ->
                hiddenRows = if (id in hiddenRows) hiddenRows - id else hiddenRows + id
                vm.settings.musicHiddenRows = hiddenRows.joinToString(",")
            },
        ) { customising = false }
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
    var latest: List<com.zapp.tv.data.MusicRelease>? = null
    var features: List<MusicTrack>? = null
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
    // Cinema: small gold capitals with wide spacing, like the other pages; the other looks keep a plain heading.
    if (LookState.look == Look.Cinema) {
        Text(text.uppercase(), color = LookState.Gold.copy(alpha = 0.9f), fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.6.sp, modifier = Modifier.padding(bottom = 4.dp))
    } else {
        Text(text, color = ZappColors.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp, modifier = Modifier.padding(bottom = 6.dp))
    }
}

/**
 * The big banner at the top of Music Home: the picture on the right, melting into the page, with the
 * title and buttons over the dark on the left (the billboard of the other pages).
 */
@Composable
private fun Featured(kicker: String, title: String, sub: String, art: String?, onPlay: () -> Unit, onOpen: (() -> Unit)?, openLabel: String = "See songs") {
    val colors = rememberCoverColors(art)
    val c0 = colors?.getOrNull(0) ?: ZappColors.Brand1
    val cinema = LookState.look == Look.Cinema
    val accent = if (cinema) LookState.Gold else ZappColors.Brand2
    // No box of its own: the picture fades out at every edge into the page behind it (which is tinted
    // by the covers you move over), so there's no black rectangle on the page.
    Box(
        Modifier
            .fillMaxWidth()
            .height(232.dp),
    ) {
        art?.let {
            AsyncImage(
                model = it,
                contentDescription = title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .aspectRatio(1.4f, matchHeightConstraintsFirst = true)
                    .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Color.Transparent, 0.5f to Color.Black, 0.9f to Color.Black, 1f to Color.Transparent),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                        )
                        drawRect(
                            androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 0.2f to Color.Black, 0.8f to Color.Black, 1f to Color.Transparent),
                            blendMode = androidx.compose.ui.graphics.BlendMode.DstIn,
                        )
                    },
            )
        }
        Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(0.58f).padding(start = 30.dp)) {
            Text(kicker, color = accent.copy(alpha = 0.95f), fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, maxLines = 1)
            Spacer(Modifier.height(6.dp))
            Text(
                title,
                fontSize = if (cinema) 30.sp else 34.sp,
                fontWeight = if (cinema) FontWeight.SemiBold else FontWeight.Bold,
                fontFamily = if (cinema) CinemaFont else null,
                letterSpacing = if (cinema) 0.sp else (-0.6).sp,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                lineHeight = if (cinema) 36.sp else 38.sp,
            )
            if (sub.isNotBlank()) Text(sub, fontSize = 16.sp, color = Color.White.copy(alpha = 0.72f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ZButton("▶  Play", onPlay, style = ButtonStyle.Primary)
                onOpen?.let { ZButton(openLabel, it) }
            }
        }
    }
}

/** The colour of a mood tile, which has no picture of its own. */
private fun moodColor(id: String): Color? = when (id.removePrefix("mix:mood:")) {
    "chill" -> Color(0xFF3F7CAC)
    "workout" -> Color(0xFFD64545)
    "party" -> Color(0xFFB04FD6)
    "focus" -> Color(0xFF3FA37A)
    else -> null
}

/** Customise Music Home: each row (and the top banner) shown or hidden; OK flips it. Kept for this profile. */
@Composable
private fun CustomiseRows(rows: List<Pair<String, String>>, hidden: Set<String>, onToggle: (String) -> Unit, onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        first.tryRequest()
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.wrapFocus().width(460.dp).heightIn(max = 560.dp).clip(Shapes.Panel).background(ZappColors.Panel).padding(18.dp)) {
            Text("Music Home", fontSize = TextSize.Title, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
            Text("OK shows or hides a row.", color = ZappColors.Dim, fontSize = TextSize.Small, modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 10.dp))
            LazyColumn(Modifier.weight(1f, fill = false).wrapFocus(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(rows, key = { _, r -> r.first }) { i, r ->
                    val off = r.first in hidden
                    FocusSurface(
                        onClick = { onToggle(r.first) },
                        modifier = Modifier.fillMaxWidth(),
                        focusRequester = if (i == 0) first else null,
                        shape = RoundedCornerShape(10.dp),
                        focusScale = 1f,
                    ) { f ->
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(r.second, modifier = Modifier.weight(1f), color = if (f) ZappColors.OnFocus else if (off) ZappColors.Faint else ZappColors.Text, fontSize = TextSize.Body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (off) "Hidden" else "Shown", color = if (f) ZappColors.OnFocusDim else ZappColors.Dim, fontSize = TextSize.Small)
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            ZButton("Done", onClose, style = ButtonStyle.Primary)
        }
    }
}

/** A mix: its name written over the cover, on the cover's own colour (a mood, on its own colour). */
@Composable
private fun MixCard(p: MusicPlaylist, onClick: () -> Unit) {
    val setFocus = LocalArtFocus.current
    val colors = rememberCoverColors(p.artwork)
    val c = colors?.getOrNull(0) ?: moodColor(p.id) ?: ZappColors.Brand1
    val cinema = LookState.look == Look.Cinema
    Column(Modifier.width(CoverSize)) {
        FocusSurface(
            onClick = onClick,
            onFocusChange = { if (it) setFocus(p.artwork) },
            modifier = Modifier.inRow().size(CoverSize),
            shape = RoundedCornerShape(10.dp),
            focusScale = 1f,
            restColor = c.copy(alpha = 0.35f),
            focusColor = c.copy(alpha = 0.35f),
            ring = true,
        ) {
            p.artwork?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.85f, modifier = Modifier.fillMaxSize()) }
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, c.copy(alpha = 0.55f), Color(0xDD000000)))))
            Text(
                p.title,
                fontSize = if (cinema) 14.sp else 17.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = if (cinema) CinemaFont else null,
                lineHeight = if (cinema) 18.sp else 20.sp,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        if (!p.creator.isNullOrBlank()) Text(p.creator.orEmpty(), color = ZappColors.Dim, fontSize = TextSize.Tag, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/** "Single · 12 Nov" for this year's releases, "Album · Mar 2023" for earlier ones. */
private fun releaseLine(r: com.zapp.tv.data.MusicRelease): String {
    val d = runCatching { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(r.date) }.getOrNull() ?: return r.type
    val thisYear = r.date.take(4) == java.text.SimpleDateFormat("yyyy", java.util.Locale.US).format(java.util.Date())
    return r.type + " · " + java.text.SimpleDateFormat(if (thisYear) "d MMM" else "MMM yyyy", java.util.Locale.UK).format(d)
}

/** Out in the last month. */
private fun isNewRelease(date: String): Boolean {
    val d = runCatching { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(date) }.getOrNull() ?: return false
    return System.currentTimeMillis() - d.time in 0..(30L * 86_400_000L)
}

/** A cover with its title and a line under it; [badge] (say "New") sits in the cover's top left corner. */
@Composable
private fun CoverCard(art: String?, title: String, sub: String, onLongClick: (() -> Unit)? = null, badge: String? = null, onClick: () -> Unit) {
    val setFocus = LocalArtFocus.current
    Column(Modifier.width(CoverSize)) {
        FocusSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            onFocusChange = { if (it) setFocus(art) },
            modifier = Modifier.inRow().size(CoverSize),
            shape = RoundedCornerShape(10.dp),
            focusScale = 1f,
            restColor = ZappColors.Glass,
            focusColor = ZappColors.Glass,
            ring = true,
        ) {
            Box(Modifier.fillMaxSize()) {
                art?.let { AsyncImage(model = it, contentDescription = title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                badge?.let {
                    Text(
                        it,
                        fontSize = TextSize.Tag,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF101218),
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Color.White).padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = TextSize.Small, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotBlank()) Text(sub, color = ZappColors.Dim, fontSize = TextSize.Tag, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ArtistCard(a: MusicArtist, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val setFocus = LocalArtFocus.current
    Column(Modifier.width(ArtistSize), horizontalAlignment = Alignment.CenterHorizontally) {
        FocusSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            onFocusChange = { if (it) setFocus(a.artwork) },
            modifier = Modifier.inRow().size(ArtistSize - 8.dp),
            shape = CircleShape,
            focusScale = 1f,
            restColor = ZappColors.Glass,
            focusColor = ZappColors.Glass,
            ring = true,
            ringCorner = (ArtistSize - 8.dp) / 2,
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
    val wrapped = playlist.id.startsWith("wrapped:")
    Loaded<MusicPlaylistPage>({
        if (wrapped) {
            // Your month or year in music: your most played songs, and what the listening adds up to.
            val plays = vm.musicPlays
            val stats = plays.stats(plays.listFor(playlist.id))
            com.zapp.tv.data.MusicPlaylistPage(playlist, plays.about(stats), stats.topSongs)
        } else if (isMix) {
            com.zapp.tv.data.MusicPlaylistPage(playlist, playlist.creator, vm.musicDiscovery.mixTracks(playlist.id, vm.musicHistory.recent(), vm.musicLibrary.likedSongs()))
        } else {
            vm.musicAddons.playlist(playlist).also { vm.musicLibrary.opened(it.playlist) }
        }
    }, playlist) { page ->
        val lib = vm.musicLibrary
        TrackListPage(
            music, page.playlist.artwork, false, if (wrapped) "YOUR MUSIC" else if (isMix) "MIX" else "PLAYLIST", page.playlist.title,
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
    // Their newest releases (albums, singles and EPs, with dates), and the songs they're a guest on.
    val latest by produceState(emptyList<com.zapp.tv.data.MusicRelease>(), artist.name) {
        value = emptyList()
        if (MusicTestHooks.artist != null) {
            value = MusicTestHooks.latest.orEmpty()
            return@produceState
        }
        value = runCatching { vm.musicDiscovery.latestReleases(artist.name) }.getOrDefault(emptyList())
    }
    val features by produceState(emptyList<MusicTrack>(), artist.name) {
        value = emptyList()
        if (MusicTestHooks.artist != null) {
            value = MusicTestHooks.features.orEmpty()
            return@produceState
        }
        value = runCatching { vm.ytMusic.features(artist.name) }.getOrDefault(emptyList())
    }
    // A clip of the artist for behind the page, found on YouTube by name (an artist opened through
    // another add-on, such as Nebula, has no videos of its own).
    val found by produceState(emptyList<MusicTrack>(), artist.name) {
        value = emptyList()
        if (MusicTestHooks.artist != null) return@produceState
        value = runCatching { vm.ytMusic.artistClips(artist.name) }.getOrDefault(emptyList())
    }
    // Apple's short previews of the artist's music videos: a light loop for behind the page, when
    // YouTube has none.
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
            val popular = page.topTracks.take(10)
            val newest = latest.take(6)
            if (popular.isNotEmpty() && newest.isNotEmpty()) {
                // The songs on the left, the newest releases beside them (Right goes across, Left comes back).
                item(key = "popular") {
                    Row(Modifier.fillMaxWidth()) {
                        Column(Modifier.weight(1f)) {
                            MusicLabel("Popular")
                            popular.forEachIndexed { i, t ->
                                TrackRow(t, i + 1, music.current?.id == t.id, onLongClick = { onMenu(t) }) { music.playOrOpen(page.topTracks, i) }
                            }
                        }
                        Spacer(Modifier.width(28.dp))
                        Column(Modifier.width(CoverSize * 2 + 14.dp)) {
                            MusicLabel("Latest releases")
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                newest.chunked(2).forEach { pair ->
                                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        pair.forEach { r ->
                                            CoverCard(r.album.artwork, r.album.title, releaseLine(r), badge = if (isNewRelease(r.date)) "New" else null) { open(MusicPage.Album(r.album)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (popular.isNotEmpty()) {
                item(key = "popular") { MusicLabel("Popular") }
                itemsIndexed(popular, key = { i, t -> "p$i:${t.id}" }) { i, t ->
                    TrackRow(t, i + 1, music.current?.id == t.id, onLongClick = { onMenu(t) }) { music.playOrOpen(page.topTracks, i) }
                }
            } else if (newest.isNotEmpty()) {
                item(key = "latest") {
                    Column(Modifier.showWholeOnFocus()) {
                        MusicLabel("Latest releases")
                        MusicRow {
                            itemsIndexed(newest, key = { i, r -> "$i:${r.album.id}" }) { _, r ->
                                CoverCard(r.album.artwork, r.album.title, releaseLine(r), badge = if (isNewRelease(r.date)) "New" else null) { open(MusicPage.Album(r.album)) }
                            }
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
            if (page.singles.isNotEmpty()) {
                item(key = "singles") {
                    Column(Modifier.showWholeOnFocus().padding(top = 18.dp)) {
                        MusicLabel("Singles & EPs")
                        MusicRow {
                            itemsIndexed(page.singles, key = { i, a -> "$i:${a.id}" }) { _, a -> CoverCard(a.artwork, a.title, a.year.orEmpty()) { open(MusicPage.Album(a)) } }
                        }
                    }
                }
            }
            if (features.isNotEmpty()) {
                item(key = "features") {
                    Column(Modifier.showWholeOnFocus().padding(top = 18.dp)) {
                        MusicLabel("Features")
                        MusicRow {
                            itemsIndexed(features, key = { i, t -> "$i:${t.id}" }) { i, t ->
                                CoverCard(t.artwork, t.title, t.artist, onLongClick = { onMenu(t) }) { music.playOrOpen(features, i) }
                            }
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
