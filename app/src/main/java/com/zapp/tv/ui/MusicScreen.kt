package com.zapp.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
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

/** A page opened from search: an album, an artist or a playlist. */
private sealed interface MusicPage {
    data class Album(val album: MusicAlbum) : MusicPage
    data class Artist(val artist: MusicArtist) : MusicPage
    data class Playlist(val playlist: MusicPlaylist) : MusicPage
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
    fun playOrOpen(list: List<MusicTrack>, i: Int) = music.playOrOpen(list, i)
    fun startRadio(t: MusicTrack?, artistName: String) {
        scope.launch {
            vm.showToast("Starting $artistName radio…")
            val mix = runCatching { vm.musicDiscovery.radio(artistName) }.getOrDefault(emptyList())
            val first = t?.let { listOf(it) }.orEmpty()
            val list = first + mix.filterNot { m -> t != null && m.title.equals(t.title, true) && m.artist.equals(t.artist, true) }
            if (list.isEmpty()) vm.showToast("Couldn't find songs for $artistName radio") else music.play(list, 0)
        }
    }
    // Music Home: what you've played, the charts, new releases and more like what you play.
    val historyVersion = vm.settings.musicHistoryJson.hashCode()
    val homeRows by produceState(emptyList<com.zapp.tv.data.MusicRow>(), historyVersion) {
        val d = vm.musicDiscovery
        val recent = vm.musicHistory.recent()
        val rows = java.util.concurrent.ConcurrentHashMap<String, com.zapp.tv.data.MusicRow>()
        val order = listOf("recent", "ukSongs", "ukAlbums", "more", "world", "releases", "similar")
        fun publish() { value = order.mapNotNull { rows[it] }.filter { it.tracks.isNotEmpty() || it.albums.isNotEmpty() || it.artists.isNotEmpty() } }
        if (recent.isNotEmpty()) rows["recent"] = com.zapp.tv.data.MusicRow("recent", "Recently played", tracks = recent.take(20))
        publish()
        val lead = recent.firstOrNull { it.artist.isNotBlank() }?.artist
        kotlinx.coroutines.coroutineScope {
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
    LaunchedEffect(focusTick) {
        if (pages.isEmpty()) {
            delay(150)
            field.tryRequest()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val page = pages.lastOrNull()) {
                is MusicPage.Album -> AlbumPage(vm, music, page.album, onMenu) { pages += it }
                is MusicPage.Artist -> ArtistPage(vm, music, page.artist, onMenu) { pages += it }
                is MusicPage.Playlist -> PlaylistPage(vm, music, page.playlist, onMenu)
                null -> LazyColumn(
                    Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 28.dp, bottom = 24.dp),
                ) {
                    item(key = "head") {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Music", fontSize = TextSize.Page, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (searching) ZappLoader(16.dp)
                            }
                            Text(
                                if (addons.isEmpty()) "Add a music add-on from your phone: Settings, System, Phone setup, then Add-on, Music add-on."
                                else "From " + addons.joinToString(", ") { it.name },
                                color = ZappColors.Dim,
                                fontSize = TextSize.Small,
                            )
                            Spacer(Modifier.height(12.dp))
                            Box(Modifier.widthIn(max = 560.dp)) {
                                TvTextField(label = "Search music", value = query, onValueChange = { query = it }, placeholder = "Songs, albums, artists…", last = true, focusRequester = field)
                            }
                        }
                    }
                    val searchingNow = query.trim().length >= 2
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
                                TrackRow(t, i + 1, music.current?.id == t.id, onLongClick = { onMenu(t) }) { playOrOpen(results.tracks, i) }
                            }
                            "artists" -> items(results.artists.chunked(6), key = { "ar:" + it.first().addonId + it.first().id }) { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    row.forEach { a -> ArtistCard(a, onLongClick = { artistMenuFor = a }) { pages += MusicPage.Artist(a) } }
                                }
                            }
                            "albums" -> items(results.albums.chunked(5), key = { "al:" + it.first().addonId + it.first().id }) { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    row.forEach { a -> CoverCard(a.artwork, a.title, listOfNotNull(a.artist, a.year).joinToString("  ·  ")) { pages += MusicPage.Album(a) } }
                                }
                            }
                            else -> items(results.playlists.chunked(5), key = { "pl:" + it.first().addonId + it.first().id }) { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    row.forEach { p -> CoverCard(p.artwork, p.title, listOfNotNull(p.creator, p.trackCount?.let { "$it songs" }).joinToString("  ·  ")) { pages += MusicPage.Playlist(p) } }
                                }
                            }
                        }
                    }
                    if (!searchingNow) {
                        homeRows.forEach { row ->
                            item(key = "home:" + row.id) {
                                Column {
                                    MusicLabel(row.title.uppercase())
                                    MusicRow {
                                        when {
                                            row.tracks.isNotEmpty() -> itemsIndexed(row.tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
                                                CoverCard(t.artwork, t.title, t.artist, onLongClick = { onMenu(t) }) { playOrOpen(row.tracks, i) }
                                            }
                                            row.albums.isNotEmpty() -> itemsIndexed(row.albums, key = { i, a -> "$i:${a.id}" }) { _, a ->
                                                CoverCard(a.artwork, a.title, a.artist.orEmpty()) { pages += MusicPage.Album(a) }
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
                }
            }
        }
        NowPlayingBar(music)
    }
    artistMenuFor?.let { a ->
        ArtistMenu(a, onOpen = { pages += MusicPage.Artist(a) }, onRadio = { startRadio(null, a.name) }) { artistMenuFor = null }
    }
    menuFor?.let { t ->
        TrackMenu(t, music, onRadio = { startRadio(t, t.artist) }, onArtist = { pages += MusicPage.Artist(com.zapp.tv.data.MusicArtist("q:${t.artist}", t.artist, null, emptyList(), com.zapp.tv.data.MusicDiscovery.UNMATCHED)) }, onAlbum = t.album?.let { al ->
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
            MenuItem("◎", "Start radio", first) { onRadio(); onClose() }
            MenuItem("☺", "Open ${a.name}", null) { onOpen(); onClose() }
        }
    }
}

/** A row of cards: the focus ring is never cut at the edges, and the row glides without a bounce. */
@Composable
private fun MusicRow(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    RowScrolling(40.dp) {
        LazyRow(
            Modifier.extendLeft(40.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 8.dp, bottom = 8.dp),
            content = content,
        )
    }
}

/** Hold OK on a song: play it next, add it to the queue, or go to its artist or album. */
@Composable
private fun TrackMenu(t: MusicTrack, music: MusicPlayer, onRadio: () -> Unit, onArtist: () -> Unit, onAlbum: (() -> Unit)?, onClose: () -> Unit) {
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
            MenuItem("▶", "Play next", first) { music.playNext(t); onClose() }
            MenuItem("+", "Add to queue", null) { music.addToQueue(t); onClose() }
            if (t.artist.isNotBlank()) MenuItem("◎", "Start radio", null) { onRadio(); onClose() }
            if (t.artist.isNotBlank()) MenuItem("☺", "Go to ${t.artist}", null) { onArtist(); onClose() }
            onAlbum?.let { MenuItem("◉", "Go to the album", null) { it(); onClose() } }
        }
    }
}

@Composable
private fun MusicLabel(text: String) {
    Text(text, color = ZappColors.Brand2, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp, modifier = Modifier.padding(bottom = 8.dp))
}

private fun duration(sec: Int?): String = sec?.let { "%d:%02d".format(it / 60, it % 60) }.orEmpty()

@Composable
private fun TrackRow(t: MusicTrack, number: Int?, current: Boolean, requester: FocusRequester? = null, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = requester,
        shape = RoundedCornerShape(10.dp),
        focusScale = 1f,
        restColor = if (current) ZappColors.Glass else Color.Transparent,
    ) { focused ->
        Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (current) "▶" else number?.toString().orEmpty(), color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, fontSize = TextSize.Small, modifier = Modifier.width(28.dp))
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
    Column(Modifier.width(168.dp)) {
        FocusSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier.size(168.dp),
            shape = RoundedCornerShape(10.dp),
            focusScale = 1.04f,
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

@Composable
private fun ArtistCard(a: MusicArtist, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(Modifier.width(140.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        FocusSurface(
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = Modifier.size(132.dp),
            shape = CircleShape,
            focusScale = 1.04f,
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
private fun PageHeader(art: String?, round: Boolean, kicker: String, title: String, details: String, about: String?, playFocus: FocusRequester, onPlay: (() -> Unit)?, onShuffle: (() -> Unit)?) {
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
            }
        }
    }
}

@Composable
private fun AlbumPage(vm: AppViewModel, music: MusicPlayer, album: MusicAlbum, onMenu: (MusicTrack) -> Unit, open: (MusicPage) -> Unit) {
    Loaded<MusicAlbumPage>({ vm.musicAddons.album(album) }, album) { page ->
        TrackListPage(music, page.album.artwork, false, "ALBUM", page.album.title, listOfNotNull(page.album.artist, page.album.year, "${page.tracks.size} songs").joinToString("  ·  "), page.description, page.tracks, onMenu)
    }
}

@Composable
private fun PlaylistPage(vm: AppViewModel, music: MusicPlayer, playlist: MusicPlaylist, onMenu: (MusicTrack) -> Unit) {
    Loaded<MusicPlaylistPage>({ vm.musicAddons.playlist(playlist) }, playlist) { page ->
        TrackListPage(music, page.playlist.artwork, false, "PLAYLIST", page.playlist.title, listOfNotNull(page.playlist.creator, "${page.tracks.size} songs").joinToString("  ·  "), page.description, page.tracks, onMenu)
    }
}

@Composable
private fun TrackListPage(music: MusicPlayer, art: String?, round: Boolean, kicker: String, title: String, details: String, about: String?, tracks: List<MusicTrack>, onMenu: (MusicTrack) -> Unit) {
    val playFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(120)
        playFocus.tryRequest()
    }
    LazyColumn(
        Modifier.fillMaxSize().wrapFocus(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 28.dp, bottom = 24.dp),
    ) {
        item(key = "head") {
            Box(Modifier.padding(bottom = 18.dp)) {
                PageHeader(
                    art, round, kicker, title, details, about, playFocus,
                    onPlay = if (tracks.isNotEmpty()) ({ music.play(tracks, 0) }) else null,
                    onShuffle = if (tracks.size > 1) ({ music.play(tracks.shuffled(), 0) }) else null,
                )
            }
        }
        itemsIndexed(tracks, key = { i, t -> "$i:${t.id}" }) { i, t ->
            TrackRow(t, i + 1, music.current?.id == t.id, onLongClick = { onMenu(t) }) { music.playOrOpen(tracks, i) }
        }
    }
}

@Composable
private fun ArtistPage(vm: AppViewModel, music: MusicPlayer, artist: MusicArtist, onMenu: (MusicTrack) -> Unit, open: (MusicPage) -> Unit) {
    // Photo, banner and story from TheAudioDB, and artists like them.
    val info by produceState<com.zapp.tv.data.ArtistInfo?>(null, artist.name) { value = vm.musicDiscovery.artistInfo(artist.name) }
    val similar by produceState(emptyList<MusicArtist>(), artist.name) { value = vm.musicDiscovery.similarArtists(artist.name) }
    Box(Modifier.fillMaxSize()) {
    info?.banner?.let { banner ->
        AsyncImage(model = banner, contentDescription = null, contentScale = ContentScale.Crop, alpha = 0.35f, modifier = Modifier.fillMaxWidth().height(380.dp))
        Box(Modifier.fillMaxWidth().height(380.dp).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, ZappColors.Bg))))
    }
    Loaded<MusicArtistPage>({ vm.musicAddons.artist(artist) }, artist) { page ->
        val playFocus = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            delay(120)
            playFocus.tryRequest()
        }
        LazyColumn(
            Modifier.fillMaxSize().wrapFocus(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(start = 40.dp, end = 40.dp, top = 28.dp, bottom = 24.dp),
        ) {
            item(key = "head") {
                Box(Modifier.padding(bottom = 18.dp)) {
                    PageHeader(
                        info?.photo ?: page.artist.artwork, true, "ARTIST", page.artist.name, page.artist.genres.take(3).joinToString("  ·  "), page.bio ?: info?.bio, playFocus,
                        onPlay = if (page.topTracks.isNotEmpty()) ({ music.play(page.topTracks, 0) }) else null,
                        onShuffle = if (page.topTracks.size > 1) ({ music.play(page.topTracks.shuffled(), 0) }) else null,
                    )
                }
            }
            if (page.topTracks.isNotEmpty()) {
                item(key = "popular") { MusicLabel("POPULAR") }
                itemsIndexed(page.topTracks.take(10), key = { i, t -> "p$i:${t.id}" }) { i, t ->
                    TrackRow(t, i + 1, music.current?.id == t.id, onLongClick = { onMenu(t) }) { music.playOrOpen(page.topTracks, i) }
                }
            }
            if (page.albums.isNotEmpty()) {
                item(key = "albums") {
                    Column(Modifier.padding(top = 18.dp)) {
                        MusicLabel("ALBUMS")
                        MusicRow {
                            items(page.albums, key = { it.id }) { a -> CoverCard(a.artwork, a.title, a.year.orEmpty()) { open(MusicPage.Album(a)) } }
                        }
                    }
                }
            }
            if (similar.isNotEmpty()) {
                item(key = "similar") {
                    Column(Modifier.padding(top = 18.dp)) {
                        MusicLabel("ARTISTS LIKE ${page.artist.name.uppercase()}")
                        MusicRow {
                            items(similar, key = { it.id }) { a -> ArtistCard(a) { open(MusicPage.Artist(a)) } }
                        }
                    }
                }
            }
        }
    }
    }
}

/** What's playing: cover, title, progress and the buttons. */
@Composable
private fun NowPlayingBar(music: MusicPlayer) {
    val t = music.current ?: return
    var progress by remember { mutableFloatStateOf(0f) }
    var timeText by remember { mutableStateOf("") }
    LaunchedEffect(t.id) {
        while (true) {
            val d = music.player.duration.takeIf { it > 0 } ?: (t.durationSec?.times(1000L) ?: 0L)
            val p = music.player.currentPosition
            progress = if (d > 0) (p.toFloat() / d).coerceIn(0f, 1f) else 0f
            timeText = if (d > 0) "${duration((p / 1000).toInt())} / ${duration((d / 1000).toInt())}" else ""
            delay(500)
        }
    }
    Column(Modifier.fillMaxWidth().background(ZappColors.Panel)) {
        Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x22FFFFFF))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(ZappColors.Brand2))
        }
        Row(Modifier.padding(horizontal = 40.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            // The song itself: OK opens Now Playing, full screen.
            FocusSurface(
                onClick = { music.fullScreen = true },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(10.dp),
                focusScale = 1f,
            ) { focused ->
            Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(ZappColors.Glass)) {
                t.artwork?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(t.title, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (focused) ZappColors.OnFocus else ZappColors.Text)
                Text(
                    music.preparing ?: music.error ?: listOfNotNull(
                        t.artist.takeIf { it.isNotBlank() },
                        timeText.takeIf { it.isNotBlank() },
                        music.stream?.let { st -> listOfNotNull(st.via, st.quality, st.note?.let { "($it)" }).joinToString(" · ") },
                    ).joinToString("  ·  "),
                    color = if (music.error != null && music.preparing == null) ZappColors.Error else if (focused) ZappColors.OnFocusDim else ZappColors.Dim,
                    fontSize = TextSize.Small,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            }
            }
            Spacer(Modifier.width(14.dp))
            if (music.preparing != null) {
                ZappLoader(16.dp)
                Spacer(Modifier.width(14.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZButton("⏮", { music.previous() })
                ZButton(if (music.playing) "Pause" else "Play", { music.toggle() }, style = ButtonStyle.Primary)
                ZButton("⏭", { music.next() })
                ZButton("Stop", { music.stop() }, style = ButtonStyle.Quiet)
            }
        }
    }
}
