package com.zapp.tv.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/**
 * What's playing in Music, as a small bar in the top right of Home (beside the clock) and of the Music
 * page's header: the cover and the song (OK opens Now Playing) and play/pause, next and stop, on a flat
 * dark fill of the song's colour. It never takes focus by itself. [onDown], when given, is where Down
 * goes (Home's first row); [playFocus] is the play/pause button's focus requester (Home's Up lands there);
 * [onStopped] runs after Stop, when the bar has gone and the page needs the focus back.
 */
@Composable
fun MusicMiniBar(
    music: MusicPlayer,
    modifier: Modifier = Modifier,
    onDown: (() -> Unit)? = null,
    playFocus: androidx.compose.ui.focus.FocusRequester? = null,
    onStopped: () -> Unit,
) {
    val t = music.current ?: return
    // Home's Up from the top row lands on the play/pause button (it says so while this bar is up).
    if (playFocus != null && playFocus === NavShortcuts.requester) {
        androidx.compose.runtime.DisposableEffect(Unit) {
            NavShortcuts.barShown = true
            onDispose { NavShortcuts.barShown = false }
        }
    }
    val cinema = LookState.look == Look.Cinema
    val shape = RoundedCornerShape(if (cinema) 3.dp else 12.dp)
    val colors = rememberCoverColors(t.artwork)
    val fill by animateColorAsState(lerp(MusicPageDark, colors?.firstOrNull() ?: ZappColors.Brand1, 0.34f), tween(600), label = "miniFill")
    Row(
        modifier
            .widthIn(max = 260.dp)
            .clip(shape)
            .background(fill)
            .padding(horizontal = 4.dp, vertical = 3.dp)
            .onPreviewKeyEvent { e ->
                if (onDown != null && e.key == Key.DirectionDown) {
                    if (e.type == KeyEventType.KeyDown) onDown()
                    true
                } else {
                    false
                }
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FocusSurface(
            onClick = { music.fullScreen = true },
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(if (cinema) 3.dp else 10.dp),
            focusScale = 1f,
        ) { f ->
            Row(Modifier.padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(32.dp).clip(RoundedCornerShape(if (cinema) 2.dp else 6.dp)).background(ZappColors.Glass)) {
                    t.artwork?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(32.dp)) }
                }
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        t.title,
                        color = if (f) ZappColors.OnFocus else ZappColors.Text,
                        fontSize = TextSize.Small,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (t.artist.isNotBlank()) {
                        Text(
                            t.artist,
                            color = if (f) ZappColors.OnFocusDim else ZappColors.Dim,
                            fontSize = TextSize.Tag,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(2.dp))
        PlayerIconButton(if (music.playing) PlayerIcon.Pause else PlayerIcon.Play, 36.dp, 18.dp, playFocus, tint = Color.White) { music.toggle() }
        PlayerIconButton(PlayerIcon.Next, 36.dp, 18.dp, null, tint = Color.White) { music.next() }
        MusicRoundButton(MusicIcon.Stop, 36.dp) {
            music.stop()
            music.fullScreen = false
            onStopped()
        }
    }
}
