package com.zapp.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.lerp

/** The big header at the top of Home, Movies and Series. */
enum class HeroStyle(val id: String, val label: String) {
    /** Today's: artwork and trailer top right, the details on the left. */
    Classic("classic", "Classic"),
    /** A cinema screen in the middle with a soft vignette, the title centred under it. */
    Letterbox("letterbox", "Letterbox"),
    /** Artwork and trailer right across the top, a big title on the left. */
    Billboard("billboard", "Billboard"),
    /** A large poster beside the details, the page glowing in its colours. */
    PosterStage("poster", "Poster stage"),
    /** No picture: the title and a line of facts, and the rows sit higher. */
    Minimal("minimal", "Minimal");

    companion object {
        fun byId(id: String?): HeroStyle? = entries.firstOrNull { it.id == id }
    }
}

/** The page for a film or series: how its picture, title and buttons are laid out. */
enum class DetailStyle(val id: String, val label: String) {
    /** Today's: the picture fading in from the right, the title and buttons bottom left. */
    Classic("classic", "Classic"),
    /** A cinema screen at the top centre, the title and buttons centred beneath it. */
    Centred("centred", "Centred screen"),
    /** The picture right across the page, a bigger title and a darker left side. */
    Billboard("billboard", "Billboard"),
    /** A large poster on the right, the picture dimmed behind it. */
    Poster("poster", "Poster stage");

    companion object {
        fun byId(id: String?): DetailStyle? = entries.firstOrNull { it.id == id }
    }
}

/**
 * A whole way for Axon to look. [Axon] is today's style, with the colour theme and appearance
 * settings you chose; the others bring their own colours, lettering, cards, focus outline and
 * header, laid over your settings (switching back to Axon puts every one of yours back).
 */
enum class Look(val id: String, val label: String, val blurb: String, val defaultHero: HeroStyle, val defaultDetail: DetailStyle) {
    Axon("axon", "Axon (today's style)", "Your colour theme and appearance settings, as they are.", HeroStyle.Classic, DetailStyle.Classic),
    Cinema("cinema", "Cinema", "True black with gold, film-poster lettering and a cinema-screen header.", HeroStyle.Letterbox, DetailStyle.Centred),
    Bold("bold", "Bold streaming", "Pure black, big bold type, one red accent and a billboard header.", HeroStyle.Billboard, DetailStyle.Billboard),
    Adaptive("adaptive", "Adaptive art", "The page glows in the colours of the title you're on, with a poster stage header.", HeroStyle.PosterStage, DetailStyle.Poster);

    companion object {
        fun byId(id: String?): Look = entries.firstOrNull { it.id == id } ?: Axon
    }
}

/** The colours of the Looks that bring their own. */
object LookPalettes {
    val Cinema = ZappPalette("cinema", "Cinema", Color(0xFF050505), Color(0xFF111111), Color(0xFFD9B26A), Color(0xFF8F6B2E), Color(0xFFE3C07A))
    val Bold = ZappPalette("bold", "Bold streaming", Color(0xFF000000), Color(0xFF141414), Color(0xFFFF3B47), Color(0xFFB3121F), Color(0xFFFF5A64))
    val Adaptive = ZappPalette("adaptive", "Adaptive art", Color(0xFF08080D), Color(0xFF14141C), Color(0xFF6E8BFF), Color(0xFFC265FF), Color(0xFF8FA4FF))
}

/** The Look in use, and the header it shows. Set from Settings (see Settings.applyLook). */
object LookState {
    var look by mutableStateOf(Look.Axon)

    /** The header chosen in Settings; null follows the Look's own. */
    var heroChoice by mutableStateOf<HeroStyle?>(null)

    val hero: HeroStyle get() = heroChoice ?: look.defaultHero

    /** The details layout chosen in Settings; null follows the Look's own. */
    var detailChoice by mutableStateOf<DetailStyle?>(null)

    val detail: DetailStyle get() = detailChoice ?: look.defaultDetail

    val Gold = Color(0xFFE3C07A)

    /** How round corners are: 1 is Axon's; Cinema is sharp, Bold tighter, Adaptive art softer. */
    val corners: Float get() = when (look) { Look.Axon -> 1f; Look.Cinema -> 0.3f; Look.Bold -> 0.55f; Look.Adaptive -> 1.3f }

    /** Thickness of progress lines: Cinema fine, Bold heavy. */
    val lineThickness: Dp get() = when (look) { Look.Cinema -> 2.dp; Look.Bold -> 4.dp; else -> 3.dp }

    /** Colour of the label above a title in the header. */
    val accent: Color get() = if (look == Look.Adaptive) ZappColors.Dim else ZappColors.Brand1

    /** The focus outline's colour for this Look (null: the theme's own). */
    fun ringColor(): Color? = when (look) {
        Look.Cinema -> Gold
        Look.Bold -> Color.White
        Look.Adaptive -> ArtTint.color?.let { lerp(it, Color.White, 0.3f) }
        Look.Axon -> null
    }

    /**
     * Puts [look] on top of the saved appearance (Settings has just put your own settings back,
     * so Axon needs nothing more). Performance mode, trailers and sound are never touched.
     */
    fun apply(look: Look, hero: HeroStyle?, detail: DetailStyle? = null) {
        this.look = look
        heroChoice = hero
        detailChoice = detail
        when (look) {
            Look.Axon -> Unit
            Look.Cinema -> {
                ZappColors.palette = LookPalettes.Cinema
                FocusStyle.trueBlack = true
                FocusStyle.glow = false
                FocusStyle.ringWidth = 2f
                FocusStyle.artGlow = false
                FocusStyle.gloss = false
                FocusStyle.cardStyle = 1
                FocusStyle.titleFont = 0
                FocusStyle.glowLevel = 0
            }
            Look.Bold -> {
                ZappColors.palette = LookPalettes.Bold
                FocusStyle.trueBlack = true
                FocusStyle.glow = false
                FocusStyle.ringWidth = 3f
                FocusStyle.artGlow = false
                FocusStyle.gloss = false
                FocusStyle.cardStyle = 1
                FocusStyle.titleFont = 2
                FocusStyle.glowLevel = 0
            }
            Look.Adaptive -> {
                ZappColors.palette = LookPalettes.Adaptive
                FocusStyle.trueBlack = false
                FocusStyle.glow = false
                FocusStyle.ringWidth = 2.5f
                FocusStyle.artGlow = true
                FocusStyle.gloss = false
                FocusStyle.cardStyle = 0
                FocusStyle.titleFont = 1
                FocusStyle.glowLevel = 2
            }
        }
    }
}

/**
 * The light behind every page, different for each Look (Axon keeps its two corner glows, in
 * AmbientGlow): Cinema is a gold projector beam from the top centre, Bold streaming a flat black
 * with a red glow rising from the floor, and Adaptive art a big wash of the colours of the title
 * you're on. [s] is how strongly it shows; [c1] and [c2] are the colours Adaptive art washes with.
 */
fun DrawScope.drawLookGlow(look: Look, s: Float, c1: Color, c2: Color) {
    val w = size.width
    val h = size.height
    when (look) {
        Look.Axon -> Unit
        Look.Cinema -> {
            drawRect(
                Brush.radialGradient(
                    listOf(LookState.Gold.copy(alpha = 0.20f * s), Color.Transparent),
                    center = Offset(w * 0.5f, -h * 0.15f),
                    radius = w * 0.8f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    listOf(Color(0xFF8F6B2E).copy(alpha = 0.07f * s), Color.Transparent),
                    center = Offset(w * 0.5f, h * 1.1f),
                    radius = w * 0.7f,
                ),
            )
        }
        Look.Bold -> {
            drawRect(Brush.verticalGradient(0f to Color.White.copy(alpha = 0.05f * s), 0.4f to Color.Transparent))
            drawRect(
                Brush.radialGradient(
                    listOf(Color(0xFFFF3B47).copy(alpha = 0.17f * s), Color.Transparent),
                    center = Offset(w * 0.5f, h * 1.15f),
                    radius = w * 0.75f,
                ),
            )
        }
        Look.Adaptive -> {
            drawRect(
                Brush.radialGradient(
                    listOf(c1.copy(alpha = 0.34f * s), Color.Transparent),
                    center = Offset(w * 0.12f, h * 0.05f),
                    radius = w * 0.95f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    listOf(c2.copy(alpha = 0.24f * s), Color.Transparent),
                    center = Offset(w * 0.95f, h * 1.0f),
                    radius = w * 0.85f,
                ),
            )
            drawRect(
                Brush.radialGradient(
                    listOf(c1.copy(alpha = 0.10f * s), Color.Transparent),
                    center = Offset(w * 0.8f, h * 0.15f),
                    radius = w * 0.5f,
                ),
            )
        }
    }
}

/**
 * [shape] with the Look's corners: Cinema's buttons and rows are sharp, Bold streaming's tight,
 * Adaptive art's a little softer. Axon keeps every shape as it was, and round avatars stay round.
 */
fun lookShape(shape: androidx.compose.ui.graphics.Shape): androidx.compose.ui.graphics.Shape {
    val f = LookState.corners
    if (f == 1f || shape === androidx.compose.foundation.shape.CircleShape || shape !is androidx.compose.foundation.shape.CornerBasedShape) return shape
    fun scaled(c: androidx.compose.foundation.shape.CornerSize): androidx.compose.foundation.shape.CornerSize =
        object : androidx.compose.foundation.shape.CornerSize {
            override fun toPx(shapeSize: androidx.compose.ui.geometry.Size, density: androidx.compose.ui.unit.Density): Float =
                c.toPx(shapeSize, density) * f
        }
    return shape.copy(scaled(shape.topStart), scaled(shape.topEnd), scaled(shape.bottomEnd), scaled(shape.bottomStart))
}
