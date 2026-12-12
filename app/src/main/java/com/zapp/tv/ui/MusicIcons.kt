package com.zapp.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Line icons for Music, drawn in the same thin-stroke style as the rest of the app. */
enum class MusicIcon { PlayNext, AddToQueue, Radio, Artist, Album, Info, Lyrics, Heart, HeartOn, Playlist, Queue, Stop, Video }

@Composable
fun MusicGlyph(icon: MusicIcon, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val st = Stroke(width = w * 0.08f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(w * x1, w * y1), Offset(w * x2, w * y2), strokeWidth = w * 0.08f, cap = StrokeCap.Round)
        when (icon) {
            MusicIcon.PlayNext -> {
                // A small play arrow, and the list it goes to the top of.
                val p = Path().apply {
                    moveTo(w * 0.14f, w * 0.18f); lineTo(w * 0.42f, w * 0.34f); lineTo(w * 0.14f, w * 0.5f); close()
                }
                drawPath(p, color)
                line(0.56f, 0.34f, 0.88f, 0.34f)
                line(0.14f, 0.66f, 0.88f, 0.66f)
                line(0.14f, 0.84f, 0.7f, 0.84f)
            }
            MusicIcon.AddToQueue -> {
                line(0.14f, 0.24f, 0.7f, 0.24f)
                line(0.14f, 0.46f, 0.7f, 0.46f)
                line(0.14f, 0.68f, 0.48f, 0.68f)
                line(0.72f, 0.58f, 0.72f, 0.9f)
                line(0.56f, 0.74f, 0.88f, 0.74f)
            }
            MusicIcon.Radio -> {
                // A dot sending out waves either side.
                drawCircle(color, w * 0.07f, Offset(w * 0.5f, w * 0.5f))
                drawArc(color, 140f, 80f, false, Offset(w * 0.24f, w * 0.24f), Size(w * 0.52f, w * 0.52f), style = st)
                drawArc(color, -40f, 80f, false, Offset(w * 0.24f, w * 0.24f), Size(w * 0.52f, w * 0.52f), style = st)
                drawArc(color, 135f, 90f, false, Offset(w * 0.06f, w * 0.06f), Size(w * 0.88f, w * 0.88f), style = st)
                drawArc(color, -45f, 90f, false, Offset(w * 0.06f, w * 0.06f), Size(w * 0.88f, w * 0.88f), style = st)
            }
            MusicIcon.Artist -> {
                // A head and shoulders.
                drawCircle(color, w * 0.17f, Offset(w * 0.5f, w * 0.33f), style = st)
                drawArc(color, 180f, 180f, false, Offset(w * 0.18f, w * 0.62f), Size(w * 0.64f, w * 0.5f), style = st)
            }
            MusicIcon.Album -> {
                // A record.
                drawCircle(color, w * 0.38f, Offset(w * 0.5f, w * 0.5f), style = st)
                drawCircle(color, w * 0.11f, Offset(w * 0.5f, w * 0.5f), style = st)
            }
            MusicIcon.Info -> {
                drawCircle(color, w * 0.4f, Offset(w * 0.5f, w * 0.5f), style = st)
                drawCircle(color, w * 0.05f, Offset(w * 0.5f, w * 0.31f))
                line(0.5f, 0.46f, 0.5f, 0.72f)
            }
            MusicIcon.Heart, MusicIcon.HeartOn -> {
                val p = Path().apply {
                    moveTo(w * 0.5f, w * 0.84f)
                    cubicTo(w * 0.1f, w * 0.58f, w * 0.06f, w * 0.34f, w * 0.18f, w * 0.22f)
                    cubicTo(w * 0.3f, w * 0.1f, w * 0.46f, w * 0.16f, w * 0.5f, w * 0.3f)
                    cubicTo(w * 0.54f, w * 0.16f, w * 0.7f, w * 0.1f, w * 0.82f, w * 0.22f)
                    cubicTo(w * 0.94f, w * 0.34f, w * 0.9f, w * 0.58f, w * 0.5f, w * 0.84f)
                    close()
                }
                if (icon == MusicIcon.HeartOn) drawPath(p, color) else drawPath(p, color, style = st)
            }
            MusicIcon.Playlist -> {
                line(0.12f, 0.24f, 0.62f, 0.24f)
                line(0.12f, 0.44f, 0.62f, 0.44f)
                line(0.12f, 0.64f, 0.42f, 0.64f)
                drawCircle(color, w * 0.09f, Offset(w * 0.68f, w * 0.76f), style = st)
                line(0.77f, 0.76f, 0.77f, 0.3f)
                line(0.77f, 0.3f, 0.9f, 0.36f)
            }
            MusicIcon.Stop -> drawRoundRect(color, Offset(w * 0.24f, w * 0.24f), Size(w * 0.52f, w * 0.52f), androidx.compose.ui.geometry.CornerRadius(w * 0.08f))
            MusicIcon.Queue -> {
                line(0.14f, 0.26f, 0.86f, 0.26f)
                line(0.14f, 0.5f, 0.86f, 0.5f)
                line(0.14f, 0.74f, 0.86f, 0.74f)
            }
            MusicIcon.Video -> {
                // A screen with a play arrow in it.
                drawRoundRect(color, Offset(w * 0.1f, w * 0.2f), Size(w * 0.8f, w * 0.6f), androidx.compose.ui.geometry.CornerRadius(w * 0.1f), style = st)
                val p = Path().apply { moveTo(w * 0.43f, w * 0.36f); lineTo(w * 0.63f, w * 0.5f); lineTo(w * 0.43f, w * 0.64f); close() }
                drawPath(p, color)
            }
            MusicIcon.Lyrics -> {
                val p = Path().apply {
                    moveTo(w * 0.12f, w * 0.18f); lineTo(w * 0.88f, w * 0.18f); lineTo(w * 0.88f, w * 0.68f)
                    lineTo(w * 0.42f, w * 0.68f); lineTo(w * 0.22f, w * 0.88f); lineTo(w * 0.22f, w * 0.68f)
                    lineTo(w * 0.12f, w * 0.68f); close()
                }
                drawPath(p, color, style = st)
                line(0.3f, 0.36f, 0.7f, 0.36f)
                line(0.3f, 0.5f, 0.58f, 0.5f)
            }
        }
    }
}

/** A menu line with a drawn icon (long-press menus in Music). */
@Composable
fun IconMenuItem(icon: MusicIcon, label: String, requester: FocusRequester?, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = requester,
        shape = RoundedCornerShape(12.dp),
        focusScale = 1f,
    ) { focused ->
        Row(Modifier.padding(horizontal = 12.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(28.dp)) { MusicGlyph(icon, if (focused) ZappColors.OnFocus else ZappColors.Dim, 18.dp) }
            Text(label, fontSize = TextSize.Body, fontWeight = FontWeight.Medium, color = if (focused) ZappColors.OnFocus else ZappColors.Text)
        }
    }
}

/** A round icon button for Now Playing (white circle on focus, like the player's buttons). */
@Composable
fun MusicRoundButton(icon: MusicIcon, size: Dp, on: Boolean = false, focusRequester: FocusRequester? = null, onClick: () -> Unit) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.size(size),
        focusRequester = focusRequester,
        shape = androidx.compose.foundation.shape.CircleShape,
        focusScale = 1f,
        restColor = if (on) Color(0x33FFFFFF) else Color.Transparent,
        focusColor = Color.White,
    ) { focused ->
        Box(Modifier.size(size), contentAlignment = Alignment.Center) {
            MusicGlyph(icon, if (focused) Color(0xFF101218) else Color.White, size * 0.42f)
        }
    }
}
