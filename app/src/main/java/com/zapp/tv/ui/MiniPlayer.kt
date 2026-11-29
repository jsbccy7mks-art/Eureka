package com.zapp.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** When a key was last pressed anywhere, so the mini player can step aside while you move around. */
object MiniPlayerState {
    var lastKey by mutableLongStateOf(0L)
}

/**
 * The song that's playing, as a small floating card at the bottom of the screen. It slides away
 * while you're moving around and comes back once you stop (or the moment it has focus). On the
 * Music page it can take focus: OK on it opens Now Playing, and it has play/pause and next.
 * Elsewhere it's just a reminder of what's on (Play/Pause on the remote opens Now Playing).
 */
@Composable
fun MiniPlayer(music: MusicPlayer, interactive: Boolean, modifier: Modifier = Modifier) {
    val t = music.current ?: return
    var focused by remember { mutableStateOf(false) }
    var idle by remember { mutableStateOf(true) }
    val last = MiniPlayerState.lastKey
    LaunchedEffect(last) {
        idle = false
        delay(if (interactive) 1_800 else 2_500)
        idle = true
    }
    val show = focused || idle
    val shown by animateFloatAsState(if (show) 1f else 0f, tween(if (show) 320 else 220), label = "mini")

    var progress by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(t.id) {
        while (true) {
            val d = music.player.duration.takeIf { it > 0 } ?: (t.durationSec?.times(1000L) ?: 0L)
            progress = if (d > 0) (music.player.currentPosition.toFloat() / d).coerceIn(0f, 1f) else 0f
            delay(500)
        }
    }

    Box(
        modifier
            .padding(bottom = 22.dp)
            .widthIn(max = 620.dp)
            .fillMaxWidth(0.56f)
            .graphicsLayer {
                alpha = shown
                translationY = (1f - shown) * 60.dp.toPx()
            }
            .onFocusChanged { focused = it.hasFocus },
    ) {
        Column(
            Modifier
                .shadow(18.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black, spotColor = Color.Black)
                .clip(RoundedCornerShape(16.dp))
                .background(ZappColors.Panel),
        ) {
            Row(Modifier.padding(start = 8.dp, end = 10.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                // The song: OK opens Now Playing.
                Box(Modifier.weight(1f)) {
                    if (interactive) {
                        FocusSurface(onClick = { music.fullScreen = true }, shape = RoundedCornerShape(12.dp), focusScale = 1f) { f -> SongLine(music, t, f) }
                    } else {
                        SongLine(music, t, false)
                    }
                }
                if (interactive) {
                    Spacer(Modifier.width(6.dp))
                    PlayerIconButton(if (music.playing) PlayerIcon.Pause else PlayerIcon.Play, 44.dp, 20.dp, null, tint = Color.White) { music.toggle() }
                    PlayerIconButton(PlayerIcon.Next, 44.dp, 20.dp, null, tint = Color.White) { music.next() }
                } else {
                    Text("▶❚❚ for Now Playing", fontSize = TextSize.Tag, color = ZappColors.Faint, modifier = Modifier.padding(horizontal = 8.dp))
                }
            }
            Box(Modifier.fillMaxWidth().height(2.dp).background(Color(0x1FFFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Color.White.copy(alpha = 0.85f)))
            }
        }
    }
}

@Composable
private fun SongLine(music: MusicPlayer, t: com.zapp.tv.data.MusicTrack, focused: Boolean) {
    Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Color(0x22FFFFFF))) {
            t.artwork?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.title, fontSize = TextSize.Body, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (focused) ZappColors.OnFocus else ZappColors.Text, modifier = Modifier.weight(1f, fill = false))
                music.stream?.quality?.let { q ->
                    Spacer(Modifier.width(8.dp))
                    Text(
                        q.uppercase(),
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp,
                        maxLines = 1,
                        color = if (focused) ZappColors.OnFocus else ZappColors.Dim,
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (focused) Color(0x22000000) else Color(0x1FFFFFFF))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                music.preparing ?: music.error ?: t.artist,
                fontSize = TextSize.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = when {
                    music.error != null && music.preparing == null -> ZappColors.Error
                    focused -> ZappColors.OnFocusDim
                    else -> ZappColors.Dim
                },
            )
        }
    }
}
