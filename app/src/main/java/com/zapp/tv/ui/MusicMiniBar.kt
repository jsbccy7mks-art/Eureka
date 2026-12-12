package com.zapp.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage

/**
 * What's playing in Music, as a slim bar over Home and the Music page: the cover and the song (OK opens
 * Now Playing) and play/pause, next and stop. It never takes focus by itself; Up from the top of the
 * page reaches it. [onStopped] runs after Stop, when the bar has gone and the page needs the focus back.
 */
@Composable
fun MusicMiniBar(music: MusicPlayer, modifier: Modifier = Modifier, onStopped: () -> Unit) {
    val t = music.current ?: return
    val cinema = LookState.look == Look.Cinema
    val shape = RoundedCornerShape(if (cinema) 3.dp else 14.dp)
    Row(
        modifier
            .widthIn(max = 540.dp)
            .clip(shape)
            .background(ZappColors.Panel)
            .border(1.dp, if (cinema) LookState.Gold.copy(alpha = 0.35f) else Color(0x22FFFFFF), shape)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FocusSurface(
            onClick = { music.fullScreen = true },
            modifier = Modifier.weight(1f),
            shape = RoundedCornerShape(if (cinema) 3.dp else 10.dp),
            focusScale = 1f,
        ) { f ->
            Row(Modifier.padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(RoundedCornerShape(if (cinema) 2.dp else 6.dp)).background(ZappColors.Glass)) {
                    t.artwork?.let { AsyncImage(model = it, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(36.dp)) }
                }
                Spacer(Modifier.width(10.dp))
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
        Spacer(Modifier.width(6.dp))
        PlayerIconButton(if (music.playing) PlayerIcon.Pause else PlayerIcon.Play, 40.dp, 20.dp, null, tint = Color.White) { music.toggle() }
        PlayerIconButton(PlayerIcon.Next, 40.dp, 20.dp, null, tint = Color.White) { music.next() }
        MusicRoundButton(MusicIcon.Stop, 40.dp) {
            music.stop()
            music.fullScreen = false
            onStopped()
        }
    }
}
