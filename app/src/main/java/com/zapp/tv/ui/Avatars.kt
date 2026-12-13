package com.zapp.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.Dp

/** The groups the profile picture picker shows. */
enum class AvatarSet(val title: String) {
    Futuristic("Futuristic"),
    Creatures("Creatures"),
    SpaceCinema("Space and cinema"),
}

/**
 * Profile pictures drawn in code (sharp at any size, nothing to download). A profile stores the
 * picture's number; 0 means no picture (a letter on a colour). Each picture is drawn on a square
 * 68 wide with its middle at 0,0, and the app clips it to a circle.
 */
object Avatars {
    class Art(val name: String, val set: AvatarSet, val bg: Long, val draw: DrawScope.() -> Unit)

    /** The number stored for a picture is its place in this list plus one: never reorder, only add at the end. */
    val all: List<Art> = listOf(
        // ---- Futuristic (1-8)
        Art("Mech", AvatarSet.Futuristic, 0x14171F) {
            path("M-18 -14 L-10 -26 L10 -26 L18 -14 L18 8 L10 22 L-10 22 L-18 8Z", 0xC7CDD8)
            path("M-3 -26 L0 -34 L3 -26Z", 0xFF4D4D)
            path("M-15 -8 L15 -8 L12 2 L4 6 L-4 6 L-12 2Z", 0x0B0E14)
            path("M-11 -5 L-3 -3 L-3 0 L-9 -1Z", 0xFF4D4D)
            path("M11 -5 L3 -3 L3 0 L9 -1Z", 0xFF4D4D)
            path("M-6 13 L6 13 M-5 17 L5 17", null, 0x7B8496, 1.6)
            path("M-18 -14 L-18 8 M18 -14 L18 8", null, 0x8A93A6, 2)
        },
        Art("Hologram", AvatarSet.Futuristic, 0x07202B) {
            path("M-34 -20 L34 -20 M-34 -12 L34 -12 M-34 -4 L34 -4 M-34 4 L34 4 M-34 12 L34 12 M-34 20 L34 20", null, 0x2EF2E0, 0.8, a = 0.18f)
            oval(0, -3, 16, 21, null, 0x2EF2E0, 1.3)
            oval(0, -3, 16, 6, null, 0x2EF2E0, 0.9)
            oval(0, -3, 7, 21, null, 0x2EF2E0, 0.9)
            path("M-16 -3 L16 -3 M0 -24 L0 18", null, 0x2EF2E0, 0.9)
            path("M-26 36 Q0 16 26 36", null, 0x2EF2E0, 1.3)
        },
        Art("Drone eye", AvatarSet.Futuristic, 0x1A1030) {
            circ(0, 0, 24, 0x2A2250, 0x7C5CFF, 2)
            circ(0, 0, 17, 0x0E0A20, 0x7C5CFF, 1)
            circ(0, 0, 10, 0x26D9FF)
            circ(0, 0, 4.5, 0x0B0720)
            circ(4, -4, 2, 0xFFFFFF)
            path("M0 -24 L0 -30 M0 24 L0 30 M-24 0 L-30 0 M24 0 L30 0", null, 0x7C5CFF, 2)
        },
        Art("Neon mask", AvatarSet.Futuristic, 0x1C0F2E) {
            path("M-18 -14 Q0 -22 18 -14 L16 6 Q10 20 0 22 Q-10 20 -16 6Z", 0x121226, 0xFF3DCB, 1.6)
            path("M-13 -4 L-4 -1 L-5 3 L-13 1Z", 0x26F0FF)
            path("M13 -4 L4 -1 L5 3 L13 1Z", 0x26F0FF)
            path("M-6 12 L6 12 M-4 15.5 L4 15.5", null, 0xFF3DCB, 1.4)
            path("M-16 6 L-9 8 M16 6 L9 8", null, 0x26F0FF, 1.2)
        },
        Art("Chip", AvatarSet.Futuristic, 0x0B1F1A) {
            path("M-10 -22 L-10 -17 M0 -22 L0 -17 M10 -22 L10 -17 M-10 22 L-10 17 M0 22 L0 17 M10 22 L10 17 M-22 -10 L-17 -10 M-22 0 L-17 0 M-22 10 L-17 10 M22 -10 L17 -10 M22 0 L17 0 M22 10 L17 10", null, 0x3DFFA0, 2)
            box(-17, -17, 34, 34, 5, 0x13322A, 0x3DFFA0, 1.5)
            box(-8, -8, 16, 16, 3, 0x3DFFA0)
            box(-3.5, -3.5, 7, 7, 1.5, 0x0B1F1A)
        },
        Art("Hex core", AvatarSet.Futuristic, 0x1B1038) {
            path("M0 -22 L19 -11 L19 11 L0 22 L-19 11 L-19 -11Z", 0x2A1A5A, 0xA66BFF, 2)
            path("M0 -12 L10 -6 L10 6 L0 12 L-10 6 L-10 -6Z", null, 0xFF6BD6, 1.6)
            circ(0, 0, 4.5, 0xFFFFFF)
        },
        Art("Equaliser", AvatarSet.Futuristic, 0x10142E) {
            box(-22, -2, 7, 18, 3, 0x26F0FF)
            box(-12, -14, 7, 30, 3, 0x7C5CFF)
            box(-2, -22, 7, 38, 3, 0xFF3DCB)
            box(8, -10, 7, 26, 3, 0x7C5CFF)
            box(18, 2, 7, 14, 3, 0x26F0FF)
        },
        Art("Cube", AvatarSet.Futuristic, 0x0F1226) {
            path("M0 -20 L17 -10 L17 10 L0 20 L-17 10 L-17 -10Z", 0x17204A, 0x26F0FF, 1.6)
            path("M0 -20 L0 0 L17 10 M0 0 L-17 10", null, 0xFF3DCB, 1.6)
            path("M0 -20 L17 -10 L0 0 L-17 -10Z", 0x26F0FF, null, 1, a = 0.25f)
        },
        // ---- Creatures (9-16)
        Art("Wolf", AvatarSet.Creatures, 0x22344A) {
            path("M-20 -6 L-15 -28 L-3 -14Z", 0x6E7F95)
            path("M20 -6 L15 -28 L3 -14Z", 0x7C8DA3)
            path("M-20 -6 L-3 -14 L3 -14 L20 -6 L14 14 L0 26 L-14 14Z", 0x8FA0B6)
            path("M-20 -6 L-3 -14 L0 4 L-14 14Z", 0x788AA1)
            path("M20 -6 L3 -14 L0 4 L14 14Z", 0xA5B4C8)
            path("M-8 10 L8 10 L0 26Z", 0xDDE4EE)
            path("M-3 22 L3 22 L0 26Z", 0x111111)
            path("M-12 -2 L-5 0 L-8 3Z", 0xFFD54F)
            path("M12 -2 L5 0 L8 3Z", 0xFFD54F)
        },
        Art("Owl", AvatarSet.Creatures, 0xC77C3B) {
            path("M-17 -14 L-14 -27 L-6 -17Z", 0x6B4A2E)
            path("M17 -14 L14 -27 L6 -17Z", 0x6B4A2E)
            oval(0, 4, 19, 22, 0x6B4A2E)
            path("M-10 12 Q0 8 10 12 Q8 24 0 26 Q-8 24 -10 12Z", 0xC9A77C)
            circ(-8, -4, 9, 0xF3E3C3)
            circ(8, -4, 9, 0xF3E3C3)
            circ(-8, -4, 5, 0xF5B83D)
            circ(8, -4, 5, 0xF5B83D)
            circ(-8, -4, 2.3, 0x222222)
            circ(8, -4, 2.3, 0x222222)
            path("M-3 4 L3 4 L0 10Z", 0xE8772E)
        },
        Art("Cat", AvatarSet.Creatures, 0x2A1B3D) {
            path("M-19 -4 L-16 -26 L-3 -15Z", 0x2B2B35)
            path("M19 -4 L16 -26 L3 -15Z", 0x2B2B35)
            path("M-16 -10 L-15 -20 L-8 -15Z", 0xFF7AA8)
            path("M16 -10 L15 -20 L8 -15Z", 0xFF7AA8)
            oval(0, 4, 20, 18, 0x2B2B35)
            oval(-8, 0, 4, 5, 0xB6FF3D)
            oval(8, 0, 4, 5, 0xB6FF3D)
            oval(-8, 0, 1.2, 4.5, 0x111111)
            oval(8, 0, 1.2, 4.5, 0x111111)
            path("M-2.5 8 L2.5 8 L0 11Z", 0xFF7AA8)
            path("M0 11 Q-3 14 -6 12 M0 11 Q3 14 6 12", null, 0xFF7AA8, 1.2)
            path("M-12 9 L-24 7 M-12 12 L-24 13 M12 9 L24 7 M12 12 L24 13", null, 0xB9B9C8, 1)
        },
        Art("Panda", AvatarSet.Creatures, 0x5BAE8B) {
            circ(-15, -14, 7, 0x1E1E24)
            circ(15, -14, 7, 0x1E1E24)
            circ(0, 2, 19, 0xF4F4F4)
            oval(-8, 0, 5, 6.5, 0x1E1E24, rot = 20)
            oval(8, 0, 5, 6.5, 0x1E1E24, rot = -20)
            circ(-8, 0, 1.8, 0xFFFFFF)
            circ(8, 0, 1.8, 0xFFFFFF)
            oval(0, 8, 3.5, 2.5, 0x1E1E24)
            path("M-3 12 Q0 14.5 3 12", null, 0x1E1E24, 1.2)
        },
        Art("Fox", AvatarSet.Creatures, 0x5CC0C9) {
            path("M-21 -6 L-18 -27 L-5 -15Z", 0xE8772E)
            path("M21 -6 L18 -27 L5 -15Z", 0xE8772E)
            path("M-18 -12 L-17 -21 L-11 -15Z", 0x3A2A20)
            path("M18 -12 L17 -21 L11 -15Z", 0x3A2A20)
            path("M-21 -6 L-5 -15 L5 -15 L21 -6 Q21 14 0 24 Q-21 14 -21 -6Z", 0xE8772E)
            path("M-15 8 Q-6 2 0 10 Q6 2 15 8 Q10 21 0 24 Q-10 21 -15 8Z", 0xFFF3E3)
            circ(0, 15, 2.6, 0x222222)
            circ(-8, 0, 2.2, 0x222222)
            circ(8, 0, 2.2, 0x222222)
        },
        Art("Bear", AvatarSet.Creatures, 0x9AD27A) {
            circ(-15, -13, 7, 0x5A3B26)
            circ(15, -13, 7, 0x5A3B26)
            circ(-15, -13, 3.5, 0xC48A5E)
            circ(15, -13, 3.5, 0xC48A5E)
            circ(0, 2, 19, 0x8B5E3C)
            oval(0, 9, 9, 7, 0xE9CDA9)
            oval(0, 6, 3.2, 2.2, 0x222222)
            circ(-7, -2, 2, 0x222222)
            circ(7, -2, 2, 0x222222)
            path("M0 8 L0 11 M-3 12 Q0 14 3 12", null, 0x222222, 1.2)
        },
        Art("Bunny", AvatarSet.Creatures, 0xF2A6C0) {
            oval(-9, -18, 5.5, 14, 0xF4F4F4)
            oval(9, -18, 5.5, 14, 0xF4F4F4)
            oval(-9, -17, 2.6, 10, 0xF5A3B8)
            oval(9, -17, 2.6, 10, 0xF5A3B8)
            circ(0, 6, 17, 0xF4F4F4)
            circ(-6, 3, 1.9, 0x222222)
            circ(6, 3, 1.9, 0x222222)
            path("M-2 8 L2 8 L0 10.5Z", 0xF5779E)
            path("M0 10.5 Q-2.5 13.5 -5 12 M0 10.5 Q2.5 13.5 5 12", null, 0xB9707F, 1.1)
            circ(-10, 9, 2.4, 0xF7B6C6)
            circ(10, 9, 2.4, 0xF7B6C6)
        },
        Art("Dino", AvatarSet.Creatures, 0xF0B75A) {
            path("M-11 -12 L-7 -24 L-2 -13Z", 0x3F8F4A)
            path("M-3 -14 L1 -27 L5 -14Z", 0x3F8F4A)
            path("M4 -13 L9 -24 L12 -11Z", 0x3F8F4A)
            oval(0, 3, 20, 18, 0x5FB760)
            circ(-8, -3, 5, 0xFFFFFF)
            circ(8, -3, 5, 0xFFFFFF)
            circ(-8, -3, 2.4, 0x222222)
            circ(8, -3, 2.4, 0x222222)
            circ(-2.5, 6, 1, 0x3F8F4A)
            circ(2.5, 6, 1, 0x3F8F4A)
            path("M-8 12 Q0 18 8 12", null, 0x2F6A38, 1.5)
        },
        // ---- Space and cinema (17-24)
        Art("Planet", AvatarSet.SpaceCinema, 0x0E1330) {
            circ(-24, -22, 1, 0xFFFFFF)
            circ(22, -24, 1, 0xFFFFFF)
            circ(26, 18, 1, 0xFFFFFF)
            circ(-26, 20, 1, 0xFFFFFF)
            circ(-6, -28, 1, 0xFFFFFF)
            rotate(-18f, Offset.Zero) {
                // The back of the ring, then the planet, then the front of the ring over it.
                drawArc(k(0xFFD7A8), 180f, 180f, false, Offset(-28f, -8f), Size(56f, 16f), style = Stroke(3f))
                circ(0, 0, 15, 0xF28B50)
                path("M-13 -6 Q0 -2 13 -6 M-14 4 Q0 8 14 4", null, 0xD96A33, 2)
                drawArc(k(0xFFD7A8), 0f, 180f, false, Offset(-28f, -8f), Size(56f, 16f), style = Stroke(3f))
            }
        },
        Art("Portal", AvatarSet.SpaceCinema, 0x0A0A18) {
            circ(0, 0, 27, null, 0xFF3DCB, 2.5)
            circ(0, 0, 19, null, 0x7C5CFF, 2.5)
            circ(0, 0, 11, null, 0x26F0FF, 2.5)
            circ(0, 0, 4, 0xFFFFFF)
        },
        Art("Popcorn", AvatarSet.SpaceCinema, 0x2E3A59) {
            circ(-10, -8, 7, 0xFFE9A6, 0xF3CF75, 0.8)
            circ(10, -8, 7, 0xFFE9A6, 0xF3CF75, 0.8)
            circ(0, -13, 8, 0xFFE9A6, 0xF3CF75, 0.8)
            circ(-5, -3, 6, 0xFFE9A6, 0xF3CF75, 0.8)
            circ(5, -3, 6, 0xFFE9A6, 0xF3CF75, 0.8)
            path("M-14 -2 L14 -2 L10 26 L-10 26Z", 0xFFFFFF)
            path("M-12 -2 L-7 -2 L-5.5 26 L-8.5 26Z M-2.5 -2 L2.5 -2 L2 26 L-2 26Z M7 -2 L12 -2 L8.5 26 L5.5 26Z", 0xE03C3C)
        },
        Art("Film reel", AvatarSet.SpaceCinema, 0x1F3B4D) {
            circ(0, 0, 24, 0x2B2B33, 0xD9B44A, 2)
            circ(13, 0, 5, 0x1F3B4D)
            circ(4, 12.4, 5, 0x1F3B4D)
            circ(-10.5, 7.6, 5, 0x1F3B4D)
            circ(-10.5, -7.6, 5, 0x1F3B4D)
            circ(4, -12.4, 5, 0x1F3B4D)
            circ(0, 0, 4, 0xD9B44A)
        },
        Art("Rocket", AvatarSet.SpaceCinema, 0x1B2250) {
            circ(-22, -18, 1, 0xFFFFFF)
            circ(22, -22, 1, 0xFFFFFF)
            circ(24, 10, 1, 0xFFFFFF)
            circ(-24, 14, 1, 0xFFFFFF)
            path("M-8 4 L-17 17 L-8 13Z", 0xE85D5D)
            path("M8 4 L17 17 L8 13Z", 0xE85D5D)
            path("M-4 13 L0 26 L4 13Z", 0xFFB43D)
            path("M0 -26 Q10 -12 8 13 L-8 13 Q-10 -12 0 -26Z", 0xE8ECF4)
            circ(0, -5, 4.5, 0x4FC3F7, 0x5A6B8C, 1.2)
        },
        Art("Constellation", AvatarSet.SpaceCinema, 0x0D1530) {
            path("M-18 10 L-6 -4 L8 4 L18 -12 M-6 -4 L2 -20", null, 0x7FA8FF, 1)
            circ(-18, 10, 2.5, 0xFFFFFF)
            circ(-6, -4, 3, 0xFFFFFF)
            circ(8, 4, 2.5, 0xFFFFFF)
            circ(18, -12, 3, 0xFFFFFF)
            circ(2, -20, 2.5, 0xFFFFFF)
            circ(-24, -14, 1, 0xFFFFFF)
            circ(24, 14, 1, 0xFFFFFF)
            circ(-10, 22, 1, 0xFFFFFF)
        },
        Art("Clapperboard", AvatarSet.SpaceCinema, 0x2F3B52) {
            box(-18, -4, 36, 26, 2, 0x26262E, 0xD9B44A, 1.5)
            path("M-12 6 L12 6 M-12 12 L8 12 M-12 18 L4 18", null, 0xD9B44A, 1.4)
            box(-18, -16, 36, 10, 2, 0xF2F2F2)
            path("M-18 -16 L-10 -16 L-14 -6 L-18 -6Z M-4 -16 L4 -16 L0 -6 L-4 -6Z M10 -16 L18 -16 L14 -6 L10 -6Z", 0x1B1B22)
        },
        Art("3D glasses", AvatarSet.SpaceCinema, 0x2B2E4A) {
            path("M-26 -4 L-34 -8 M26 -4 L34 -8", null, 0x1C1C22, 3)
            box(-26, -9, 52, 18, 7, 0x1C1C22)
            box(-23, -6.5, 21, 13, 4.5, 0xFF3B3B)
            box(2, -6.5, 21, 13, 4.5, 0x26C6F0)
        },
    )

    /** The picture with this stored number, or null for 0 (a letter) or an unknown number. */
    fun get(id: Int): Art? = all.getOrNull(id - 1)

    /** The stored numbers of the pictures in a group, in order. */
    fun ids(set: AvatarSet): List<Int> = all.indices.filter { all[it].set == set }.map { it + 1 }

    /** Kids profiles can only use the creatures (and the letter). */
    fun allowed(id: Int, kids: Boolean): Boolean = id == 0 || (get(id)?.let { !kids || it.set == AvatarSet.Creatures } ?: false)

    /** A picture for a new profile. */
    fun random(kids: Boolean): Int = all.indices.map { it + 1 }.filter { allowed(it, kids) }.random()
}

/** A picture, round, at this size. */
@Composable
fun AvatarArt(art: Avatars.Art, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val unit = this.size.minDimension / 68f
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        withTransform({
            translate(cx, cy)
            scale(unit, unit, Offset.Zero)
        }) {
            drawRect(k(art.bg), Offset(-34f, -34f), Size(68f, 68f))
            art.draw(this)
        }
    }
}

// ---------------------------------------------------------------------------- drawing helpers

private fun k(rgb: Long, a: Float = 1f): Color = Color((0xFF000000L or rgb).toInt()).copy(alpha = a)

private fun DrawScope.circ(x: Number, y: Number, r: Number, fill: Long?, line: Long? = null, w: Number = 1, a: Float = 1f) {
    val c = Offset(x.toFloat(), y.toFloat())
    if (fill != null) drawCircle(k(fill, a), r.toFloat(), c)
    if (line != null) drawCircle(k(line, a), r.toFloat(), c, style = Stroke(w.toFloat()))
}

private fun DrawScope.oval(x: Number, y: Number, rx: Number, ry: Number, fill: Long?, line: Long? = null, w: Number = 1, rot: Number = 0) {
    val tl = Offset(x.toFloat() - rx.toFloat(), y.toFloat() - ry.toFloat())
    val sz = Size(rx.toFloat() * 2f, ry.toFloat() * 2f)
    rotate(rot.toFloat(), Offset(x.toFloat(), y.toFloat())) {
        if (fill != null) drawOval(k(fill), tl, sz)
        if (line != null) drawOval(k(line), tl, sz, style = Stroke(w.toFloat()))
    }
}

private fun DrawScope.box(x: Number, y: Number, w: Number, h: Number, rx: Number, fill: Long?, line: Long? = null, sw: Number = 1) {
    val tl = Offset(x.toFloat(), y.toFloat())
    val sz = Size(w.toFloat(), h.toFloat())
    val corner = CornerRadius(rx.toFloat())
    if (fill != null) drawRoundRect(k(fill), tl, sz, corner)
    if (line != null) drawRoundRect(k(line), tl, sz, corner, style = Stroke(sw.toFloat()))
}

private fun DrawScope.path(d: String, fill: Long?, line: Long? = null, w: Number = 1, a: Float = 1f) {
    val p = parsed(d)
    if (fill != null) drawPath(p, k(fill, a))
    if (line != null) drawPath(p, k(line, a), style = Stroke(w.toFloat(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

private val parsedPaths = HashMap<String, Path>()
private val pathToken = Regex("[MLQZ]|-?[0-9]*\\.?[0-9]+")

/** A path written like SVG data, with only M, L, Q and Z (all capital). Read once, then kept. */
private fun parsed(d: String): Path = parsedPaths.getOrPut(d) {
    val p = Path()
    val t = pathToken.findAll(d).map { it.value }.toList()
    var i = 0
    var cmd = 'M'
    fun num(): Float = t[i++].toFloat()
    while (i < t.size) {
        val s = t[i]
        if (s[0].isLetter()) {
            cmd = s[0]
            i++
            if (cmd == 'Z') {
                p.close()
                continue
            }
        }
        when (cmd) {
            'M' -> {
                p.moveTo(num(), num())
                cmd = 'L'
            }
            'L' -> p.lineTo(num(), num())
            'Q' -> p.quadraticTo(num(), num(), num(), num())
        }
    }
    p
}
