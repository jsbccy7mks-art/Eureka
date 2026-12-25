package com.zapp.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zapp.tv.addons.Video
import com.zapp.tv.data.WatchProgress
import kotlinx.coroutines.delay

/** The day an episode comes out, when that's still ahead (null: it's out, or the add-on doesn't say). */
internal fun airsOn(v: Video, today: String): String? =
    v.released?.take(10)?.takeIf { it.length == 10 && it[4] == '-' && it > today }

/**
 * The player's episode list: a season at a time (Left and Right change it), opening on the episode
 * that's playing. OK plays the one you're on, from where you left it if you'd started it.
 */
@Composable
internal fun EpisodesPanel(
    mvm: MediaViewModel,
    request: PlayRequest,
    /** The one that's playing was picked. */
    onCurrent: () -> Unit,
    onPick: (Video, WatchProgress?) -> Unit,
) {
    val progress by remember(request.meta.id) { mvm.progressFor(request.meta.id) }.collectAsState(initial = emptyList<WatchProgress>())
    val videos = remember(request.videos) { inEpisodeOrder(request.videos) }
    val seasons = remember(videos) { seasonsOf(videos) }
    val playing = request.video?.id
    var season by remember { mutableStateOf(request.video?.season ?: seasons.firstOrNull()) }
    val stills by androidx.compose.runtime.produceState(emptyMap<Int, String>(), season) {
        value = emptyMap()
        season?.let { value = mvm.seasonInfo(request.meta.id, it).stills }
    }
    val today = remember { runCatching { java.time.LocalDate.now().toString() }.getOrDefault("9999") }

    fun turn(by: Int) {
        seasons.getOrNull(seasons.indexOf(season) + by)?.let { season = it }
    }

    SidePanel("Episodes", width = 430.dp) {
        Column(
            Modifier.fillMaxSize().onPreviewKeyEvent { e ->
                if (e.key != Key.DirectionLeft && e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                // One season a press (holding doesn't race through them).
                if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) turn(if (e.key == Key.DirectionLeft) -1 else 1)
                true
            },
        ) {
            if (seasons.size > 1) {
                val at = seasons.indexOf(season)
                Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("‹", color = if (at > 0) Color.White else ZappColors.Faint.copy(alpha = 0.4f), fontSize = TextSize.Heading)
                    Text(
                        season?.let { seasonName(it) }.orEmpty(),
                        fontSize = TextSize.Body,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    Text("›", color = if (at < seasons.lastIndex) Color.White else ZappColors.Faint.copy(alpha = 0.4f), fontSize = TextSize.Heading)
                }
            }
            // Each season is a list of its own, so its place and its focus start fresh.
            androidx.compose.runtime.key(season) {
                val episodes = remember(videos) { if (seasons.isEmpty()) videos else videos.filter { it.season == season } }
                val start = remember(episodes) { episodes.indexOfFirst { it.id == playing }.coerceAtLeast(0) }
                val list = rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0))
                val first = remember { FocusRequester() }
                var inside by remember { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    // Again a moment later if the panel (or the last season's list) was still settling.
                    repeat(6) {
                        first.tryRequest()
                        delay(80)
                        if (inside) return@LaunchedEffect
                    }
                }
                LazyColumn(
                    state = list,
                    modifier = Modifier.fillMaxSize().onFocusChanged { inside = it.hasFocus },
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = PanelFade),
                ) {
                    items(episodes, key = { it.id }) { v ->
                        val p = progress.firstOrNull { it.videoId == v.id }
                        val airs = airsOn(v, today)
                        EpisodeRow(
                            v = v,
                            p = p,
                            playing = v.id == playing,
                            airs = airs,
                            still = v.episode?.let { stills[it] },
                            showArt = request.meta.background,
                            // Spoiler shield (Settings): as on the details page, the picture stays blurred until you've started it.
                            shield = mvm.settings.spoilerShield && v.id != playing && (p == null || (!p.watched && p.position < 60_000)),
                            requester = if (episodes.getOrNull(start)?.id == v.id) first else null,
                        ) {
                            when {
                                v.id == playing -> onCurrent()
                                airs == null -> onPick(v, p)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(
    v: Video,
    p: WatchProgress?,
    playing: Boolean,
    airs: String?,
    still: String?,
    showArt: String?,
    shield: Boolean,
    requester: FocusRequester?,
    onClick: () -> Unit,
) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = requester,
        selected = playing,
        shape = RoundedCornerShape(10.dp),
        focusScale = 1f,
    ) { focused ->
        Row(Modifier.padding(8.dp).alpha(if (airs != null) 0.55f else 1f), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(112.dp, 63.dp).clip(RoundedCornerShape(7.dp)).background(ZappColors.Glass)) {
                val blurs = android.os.Build.VERSION.SDK_INT >= 31
                Box(Modifier.fillMaxSize().then(if (shield && blurs) Modifier.blur(16.dp) else Modifier)) { Artwork(v.thumbnail, shortLabel(v), fallback = still, lastResort = showArt) }
                if (shield) Box(Modifier.fillMaxSize().background(if (blurs) Color(0x55000000) else Color(0xD9101018)))
                val fraction = p?.takeIf { !it.watched && it.duration > 0 && it.position > 30_000 }?.let { (it.position.toFloat() / it.duration).coerceIn(0.04f, 1f) }
                if (fraction != null) ProgressLine(fraction, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp), track = Color(0x55FFFFFF))
                if (p?.watched == true) WatchedTick(Modifier.align(Alignment.TopEnd).padding(5.dp), size = 14.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    (if (v.episode != null) "${v.episode}. " else "") + v.title.ifBlank { "Episode" },
                    color = if (focused) ZappColors.OnFocus else ZappColors.Text,
                    fontSize = TextSize.Body,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val note = when {
                    playing -> "Now playing"
                    airs != null -> "Airs $airs"
                    p?.watched == true -> "Watched"
                    p != null && p.position > 30_000 -> minutesLeft(p)
                    else -> v.released?.take(10).orEmpty()
                }
                if (note.isNotEmpty()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        note,
                        color = if (focused) ZappColors.OnFocusDim else if (playing) ZappColors.Brand2 else ZappColors.Dim,
                        fontSize = TextSize.Small,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
