package com.zapp.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Line icons for buttons and menus, drawn in code in the same thin stroke as the sidebar, so they
 * sit at the same weight and size on every TV (typed symbols came out in whatever the TV's fonts had).
 */
enum class Act {
    Add, Check, Restart, More, Star, StarOutline, Up, Down, ToTop, ToBottom, UpDown, Close, Minus,
    Watched, Unwatched, Picture, List, Play, Subtitles, Size, Hash, Edit, Delete, Home, Note, Bell,
    Forward, Warning, ChevronDown, ChevronUp, Mic, Backspace,
}

/** The drawn icon for a symbol that used to be typed, or null to keep it as text. */
fun actFor(symbol: String): Act? = when (symbol) {
    "+" -> Act.Add
    "✓" -> Act.Check
    "↺" -> Act.Restart
    "⋯" -> Act.More
    "★" -> Act.Star
    "☆" -> Act.StarOutline
    "↑" -> Act.Up
    "↓" -> Act.Down
    "⤒" -> Act.ToTop
    "⤓" -> Act.ToBottom
    "↕" -> Act.UpDown
    "✕" -> Act.Close
    "−", "-" -> Act.Minus
    "◉" -> Act.Watched
    "○" -> Act.Unwatched
    "◐" -> Act.Picture
    "☰" -> Act.List
    "▶" -> Act.Play
    "▭" -> Act.Subtitles
    "▣" -> Act.Size
    "#" -> Act.Hash
    "✎" -> Act.Edit
    "⌫" -> Act.Delete
    "⌂" -> Act.Home
    "♪" -> Act.Note
    "⏰" -> Act.Bell
    "→" -> Act.Forward
    "⚠" -> Act.Warning
    "▾" -> Act.ChevronDown
    "▴" -> Act.ChevronUp
    else -> null
}

/** A symbol as its drawn icon, or as text when there's no drawing for it. */
@Composable
fun SymbolIcon(symbol: String, color: Color, size: Dp, fontSize: TextUnit, modifier: Modifier = Modifier, fontWeight: FontWeight? = null) {
    val act = actFor(symbol)
    if (act != null) {
        ActIcon(act, color, size, modifier)
    } else if (symbol.isNotEmpty()) {
        Box(modifier.size(size), contentAlignment = Alignment.Center) {
            Text(symbol, fontSize = fontSize, color = color, fontWeight = fontWeight, maxLines = 1)
        }
    }
}

@Composable
fun ActIcon(act: Act, color: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val w = this.size.width
        val sw = w * 0.09f
        val st = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun l(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(color, Offset(w * x1, w * y1), Offset(w * x2, w * y2), strokeWidth = sw, cap = StrokeCap.Round)
        fun poly(vararg pts: Float, close: Boolean = false, fill: Boolean = false) {
            val p = Path().apply {
                moveTo(w * pts[0], w * pts[1])
                var i = 2
                while (i < pts.size) { lineTo(w * pts[i], w * pts[i + 1]); i += 2 }
                if (close) close()
            }
            drawPath(p, color, style = if (fill) Fill else st)
        }
        when (act) {
            Act.Add -> { l(0.5f, 0.2f, 0.5f, 0.8f); l(0.2f, 0.5f, 0.8f, 0.5f) }
            Act.Minus -> l(0.22f, 0.5f, 0.78f, 0.5f)
            Act.Check -> poly(0.2f, 0.53f, 0.41f, 0.73f, 0.8f, 0.28f)
            Act.Close -> { l(0.27f, 0.27f, 0.73f, 0.73f); l(0.73f, 0.27f, 0.27f, 0.73f) }
            Act.More -> listOf(0.26f, 0.5f, 0.74f).forEach { drawCircle(color, w * 0.065f, Offset(w * it, w * 0.5f)) }
            Act.Restart -> {
                // Most of a circle running anticlockwise, the arrowhead at its open end (top right).
                drawArc(color, 240f, -290f, false, Offset(w * 0.2f, w * 0.2f), Size(w * 0.6f, w * 0.6f), style = st)
                val a = -50f * PI.toFloat() / 180f
                val ex = 0.5f + 0.3f * cos(a)
                val ey = 0.5f + 0.3f * sin(a)
                poly(ex + 0.15f, ey, ex, ey, ex + 0.026f, ey + 0.148f)
            }
            Act.Star, Act.StarOutline -> {
                val p = Path()
                for (i in 0 until 10) {
                    val r = if (i % 2 == 0) 0.36f else 0.15f
                    val a = (-90f + i * 36f) * PI.toFloat() / 180f
                    val x = w * (0.5f + r * cos(a))
                    val y = w * (0.54f + r * sin(a))
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                drawPath(p, color, style = if (act == Act.Star) Fill else Stroke(width = w * 0.075f, join = StrokeJoin.Round))
            }
            Act.Up -> { l(0.5f, 0.8f, 0.5f, 0.22f); poly(0.28f, 0.42f, 0.5f, 0.2f, 0.72f, 0.42f) }
            Act.Down -> { l(0.5f, 0.2f, 0.5f, 0.78f); poly(0.28f, 0.58f, 0.5f, 0.8f, 0.72f, 0.58f) }
            Act.ToTop -> { l(0.24f, 0.18f, 0.76f, 0.18f); l(0.5f, 0.84f, 0.5f, 0.36f); poly(0.3f, 0.54f, 0.5f, 0.34f, 0.7f, 0.54f) }
            Act.ToBottom -> { l(0.24f, 0.82f, 0.76f, 0.82f); l(0.5f, 0.16f, 0.5f, 0.64f); poly(0.3f, 0.46f, 0.5f, 0.66f, 0.7f, 0.46f) }
            Act.UpDown -> {
                l(0.5f, 0.18f, 0.5f, 0.82f)
                poly(0.32f, 0.34f, 0.5f, 0.16f, 0.68f, 0.34f)
                poly(0.32f, 0.66f, 0.5f, 0.84f, 0.68f, 0.66f)
            }
            Act.Watched -> {
                drawCircle(color, w * 0.33f, Offset(w * 0.5f, w * 0.5f), style = st)
                poly(0.35f, 0.51f, 0.46f, 0.62f, 0.66f, 0.4f)
            }
            Act.Unwatched -> drawCircle(color, w * 0.33f, Offset(w * 0.5f, w * 0.5f), style = st)
            Act.Picture -> {
                drawRoundRect(color, Offset(w * 0.14f, w * 0.22f), Size(w * 0.72f, w * 0.56f), CornerRadius(w * 0.08f), style = st)
                poly(0.22f, 0.7f, 0.4f, 0.5f, 0.52f, 0.62f, 0.6f, 0.54f, 0.78f, 0.7f)
                drawCircle(color, w * 0.055f, Offset(w * 0.64f, w * 0.38f))
            }
            Act.List -> { l(0.22f, 0.3f, 0.78f, 0.3f); l(0.22f, 0.5f, 0.78f, 0.5f); l(0.22f, 0.7f, 0.78f, 0.7f) }
            Act.Play -> {
                val p = Path().apply {
                    moveTo(w * 0.32f, w * 0.2f); lineTo(w * 0.8f, w * 0.5f); lineTo(w * 0.32f, w * 0.8f); close()
                }
                drawPath(p, color)
                drawPath(p, color, style = Stroke(width = w * 0.06f, join = StrokeJoin.Round))
            }
            Act.Subtitles -> {
                drawRoundRect(color, Offset(w * 0.12f, w * 0.22f), Size(w * 0.76f, w * 0.56f), CornerRadius(w * 0.1f), style = st)
                l(0.27f, 0.52f, 0.5f, 0.52f); l(0.61f, 0.52f, 0.73f, 0.52f)
                l(0.27f, 0.64f, 0.38f, 0.64f); l(0.49f, 0.64f, 0.73f, 0.64f)
            }
            Act.Size -> {
                drawRoundRect(color, Offset(w * 0.16f, w * 0.16f), Size(w * 0.68f, w * 0.68f), CornerRadius(w * 0.1f), style = st)
                drawRoundRect(color, Offset(w * 0.36f, w * 0.36f), Size(w * 0.28f, w * 0.28f), CornerRadius(w * 0.05f))
            }
            Act.Hash -> {
                l(0.42f, 0.18f, 0.34f, 0.82f); l(0.66f, 0.18f, 0.58f, 0.82f)
                l(0.2f, 0.38f, 0.82f, 0.38f); l(0.18f, 0.62f, 0.8f, 0.62f)
            }
            Act.Edit -> {
                // A pencil, leaning right.
                poly(0.22f, 0.78f, 0.25f, 0.62f, 0.64f, 0.23f, 0.77f, 0.36f, 0.38f, 0.75f, close = true)
                l(0.56f, 0.31f, 0.69f, 0.44f)
            }
            Act.Delete -> {
                l(0.2f, 0.28f, 0.8f, 0.28f)
                poly(0.4f, 0.28f, 0.42f, 0.18f, 0.58f, 0.18f, 0.6f, 0.28f)
                poly(0.27f, 0.28f, 0.31f, 0.82f, 0.69f, 0.82f, 0.73f, 0.28f)
                l(0.44f, 0.42f, 0.44f, 0.68f); l(0.56f, 0.42f, 0.56f, 0.68f)
            }
            Act.Home -> {
                poly(0.16f, 0.48f, 0.5f, 0.18f, 0.84f, 0.48f)
                poly(0.26f, 0.4f, 0.26f, 0.82f, 0.74f, 0.82f, 0.74f, 0.4f)
            }
            Act.Note -> {
                l(0.62f, 0.2f, 0.62f, 0.66f)
                poly(0.62f, 0.2f, 0.8f, 0.28f)
                drawOval(color, Offset(w * 0.3f, w * 0.58f), Size(w * 0.34f, w * 0.24f))
            }
            Act.Bell -> {
                poly(0.26f, 0.68f, 0.3f, 0.44f, 0.36f, 0.3f, 0.5f, 0.24f, 0.64f, 0.3f, 0.7f, 0.44f, 0.74f, 0.68f, close = true)
                l(0.2f, 0.68f, 0.8f, 0.68f)
                drawArc(color, 0f, 180f, false, Offset(w * 0.42f, w * 0.72f), Size(w * 0.16f, w * 0.12f), style = st)
                l(0.5f, 0.16f, 0.5f, 0.22f)
            }
            Act.Forward -> { l(0.2f, 0.5f, 0.78f, 0.5f); poly(0.58f, 0.3f, 0.8f, 0.5f, 0.58f, 0.7f) }
            Act.Warning -> {
                poly(0.5f, 0.16f, 0.86f, 0.8f, 0.14f, 0.8f, close = true)
                l(0.5f, 0.4f, 0.5f, 0.58f)
                drawCircle(color, w * 0.05f, Offset(w * 0.5f, w * 0.69f))
            }
            Act.ChevronDown -> poly(0.28f, 0.4f, 0.5f, 0.62f, 0.72f, 0.4f)
            Act.ChevronUp -> poly(0.28f, 0.6f, 0.5f, 0.38f, 0.72f, 0.6f)
            Act.Mic -> {
                // A microphone: the capsule, the cradle round it and the stand.
                drawRoundRect(color, Offset(w * 0.37f, w * 0.12f), Size(w * 0.26f, w * 0.44f), CornerRadius(w * 0.13f), style = st)
                drawArc(color, 0f, 180f, false, Offset(w * 0.24f, w * 0.26f), Size(w * 0.52f, w * 0.46f), style = st)
                l(0.5f, 0.72f, 0.5f, 0.86f); l(0.37f, 0.86f, 0.63f, 0.86f)
            }
            Act.Backspace -> {
                // The delete-one-letter key: a tag pointing left with a cross in it.
                poly(0.36f, 0.24f, 0.84f, 0.24f, 0.84f, 0.76f, 0.36f, 0.76f, 0.14f, 0.5f, close = true)
                l(0.5f, 0.4f, 0.7f, 0.6f); l(0.7f, 0.4f, 0.5f, 0.6f)
            }
        }
    }
}
