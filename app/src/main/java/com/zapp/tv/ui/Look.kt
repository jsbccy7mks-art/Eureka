package com.zapp.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.toArgb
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
 * The colour Cinema is lit in: its headings, lines, labels, highlights and the outline around the
 * card you're on. Focused boxes (rows, buttons, lists) are always [CinemaFocus], Gold's warm white.
 * Grouped: metals, reds and pinks, warm, greens, blues, purples. Ids are saved, so never change one.
 */
enum class CinemaTone(val id: String, val label: String, val brand1: Color, val brand2: Color, val signal: Color) {
    Gold("gold", "Gold", Color(0xFFD9B26A), Color(0xFF8F6B2E), Color(0xFFE3C07A)),
    Champagne("champagne", "Champagne", Color(0xFFE6D2A8), Color(0xFF7F745C), Color(0xFFEAD9B5)),
    Brass("brass", "Brass", Color(0xFFC9A24A), Color(0xFF6F5929), Color(0xFFD1B065)),
    Bronze("bronze", "Bronze", Color(0xFFC08A4E), Color(0xFF6A4C2B), Color(0xFFC99C69)),
    Copper("copper", "Copper", Color(0xFFD08458), Color(0xFF724930), Color(0xFFD79671)),
    RoseGold("rose", "Rose gold", Color(0xFFE3A898), Color(0xFF9C5E52), Color(0xFFEDB9AB)),
    Silver("silver", "Silver", Color(0xFFC9CED8), Color(0xFF7A8190), Color(0xFFDDE1E8)),
    Platinum("platinum", "Platinum", Color(0xFFE2E4E8), Color(0xFF7C7D80), Color(0xFFE6E8EB)),
    Crimson("crimson", "Crimson", Color(0xFFE5535F), Color(0xFF8F1D2A), Color(0xFFF06A75)),
    Ruby("ruby", "Ruby", Color(0xFFD43A6A), Color(0xFF75203A), Color(0xFFDA5880)),
    Scarlet("scarlet", "Scarlet", Color(0xFFF0483E), Color(0xFF842822), Color(0xFFF2635B)),
    Coral("coral", "Coral", Color(0xFFF27E6B), Color(0xFF85453B), Color(0xFFF49181)),
    Blush("blush", "Blush", Color(0xFFF0A3B5), Color(0xFF845A64), Color(0xFFF2B1C0)),
    Magenta("magenta", "Magenta", Color(0xFFE04FC0), Color(0xFF7B2B6A), Color(0xFFE569C9)),
    Amber("amber", "Amber", Color(0xFFF2A93B), Color(0xFF855D20), Color(0xFFF4B658)),
    Tangerine("tangerine", "Tangerine", Color(0xFFF5813A), Color(0xFF874720), Color(0xFFF79458)),
    Saffron("saffron", "Saffron", Color(0xFFF4C430), Color(0xFF866C1A), Color(0xFFF6CD4F)),
    Honey("honey", "Honey", Color(0xFFEBC67C), Color(0xFF816D44), Color(0xFFEECF90)),
    Emerald("emerald", "Emerald", Color(0xFF4FC79A), Color(0xFF1F7A5A), Color(0xFF6EDDB2)),
    Jade("jade", "Jade", Color(0xFF2FAE8F), Color(0xFF1A604F), Color(0xFF3ECBA8)),
    Mint("mint", "Mint", Color(0xFF8FE3C0), Color(0xFF4F7D6A), Color(0xFFA0E7C9)),
    Sage("sage", "Sage", Color(0xFFA3B68C), Color(0xFF5A644D), Color(0xFFB1C19D)),
    Olive("olive", "Olive", Color(0xFFA8A54C), Color(0xFF5C5B2A), Color(0xFFB9B663)),
    Sapphire("sapphire", "Sapphire", Color(0xFF6BA6FF), Color(0xFF2E5FB8), Color(0xFF8DBBFF)),
    Cobalt("cobalt", "Cobalt", Color(0xFF4F6FF0), Color(0xFF2B3D84), Color(0xFF6985F2)),
    Ice("ice", "Ice", Color(0xFFA8D8F0), Color(0xFF5C7784), Color(0xFFB5DEF2)),
    Teal("teal", "Teal", Color(0xFF2EB5B5), Color(0xFF196464), Color(0xFF3FCECE)),
    Turquoise("turquoise", "Turquoise", Color(0xFF40D6D0), Color(0xFF237672), Color(0xFF5DDCD7)),
    Amethyst("amethyst", "Amethyst", Color(0xFFA77BE0), Color(0xFF5C447B), Color(0xFFB48FE5)),
    Violet("violet", "Violet", Color(0xFF8C5CF5), Color(0xFF4D3387), Color(0xFF9D74F7)),
    Lavender("lavender", "Lavender", Color(0xFFC3B1F0), Color(0xFF6B6184), Color(0xFFCCBDF2)),
    Plum("plum", "Plum", Color(0xFFB05A9E), Color(0xFF613257), Color(0xFFBC73AD));

    /** The three colours of the tone, as they are in Normal or Deep shade. */
    fun main(deep: Boolean) = if (deep) deepen(brand1, 0.62f) else brand1
    fun dim(deep: Boolean) = if (deep) deepen(brand2, 0.70f) else brand2
    fun light(deep: Boolean) = if (deep) deepen(signal, 0.74f) else signal

    companion object {
        fun byId(id: String?): CinemaTone? = entries.firstOrNull { it.id == id }
    }
}

/**
 * A deeper version of a colour: the same hue, a touch richer and darker (to [value] of its brightness).
 * It stays light enough to read on Cinema's near-black page; Cobalt in the deep shade is a deep navy.
 */
fun deepen(c: Color, value: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    hsv[1] = (hsv[1] * 1.15f).coerceAtMost(1f)
    hsv[2] = (hsv[2] * value).coerceIn(0f, 1f)
    return Color(android.graphics.Color.HSVToColor(hsv))
}

/** How Adaptive art's background colour is laid across the page. */
enum class GradientStyle(val id: String, val label: String) {
    /** Two more colours from the title's artwork drifting across the page. */
    Aurora("aurora", "Aurora"),
    /** The title's colour at the top, fading smoothly to black. */
    FadeDown("fade", "Fade down"),
    /** The first version: colour pooling in the corners. */
    SoftWash("wash", "Soft wash");

    companion object {
        fun byId(id: String?): GradientStyle? = entries.firstOrNull { it.id == id }
    }
}

/**
 * A whole way for Axon to look. [Axon] is today's style, with the colour theme and appearance
 * settings you chose; the others bring their own colours, lettering, cards, focus outline and
 * header, laid over your settings (switching back to Axon puts every one of yours back).
 */
enum class Look(val id: String, val label: String, val blurb: String, val defaultHero: HeroStyle, val defaultDetail: DetailStyle) {
    Axon("axon", "Axon (today's style)", "Your colour theme and appearance settings, as they are.", HeroStyle.Classic, DetailStyle.Classic),
    Cinema("cinema", "Cinema", "True black with a colour of your choice, film-poster lettering and a billboard header.", HeroStyle.Billboard, DetailStyle.Billboard),
    Bold("bold", "Bold streaming", "Pure black, big bold type, one red accent and a billboard header.", HeroStyle.Billboard, DetailStyle.Billboard),
    Adaptive("adaptive", "Adaptive art", "The page glows in the colours of the title you're on, with a poster stage header.", HeroStyle.PosterStage, DetailStyle.Poster),
    Showcase("showcase", "Showcase", "A bar across the top instead of the sidebar, a wide header, and cards that open up to show the title's synopsis and trailer.", HeroStyle.Billboard, DetailStyle.Billboard);

    companion object {
        fun byId(id: String?): Look = entries.firstOrNull { it.id == id } ?: Axon
    }
}

/** Cinema's focused boxes for every tone: the warm white Gold has always had (its gold lightened to near white). */
val CinemaFocus: Color = lerp(Color(0xFFD9B26A), Color.White, 0.8f)

/** The colours of the Looks that bring their own. */
object LookPalettes {
    fun cinema(tone: CinemaTone, deep: Boolean = false) =
        ZappPalette("cinema", "Cinema", Color(0xFF050505), Color(0xFF111111), tone.main(deep), tone.dim(deep), tone.light(deep), focus = CinemaFocus)
    val Bold = ZappPalette("bold", "Bold streaming", Color(0xFF000000), Color(0xFF141414), Color(0xFFFF3B47), Color(0xFFB3121F), Color(0xFFFF5A64))
    val Adaptive = ZappPalette("adaptive", "Adaptive art", Color(0xFF08080D), Color(0xFF14141C), Color(0xFF6E8BFF), Color(0xFFC265FF), Color(0xFF8FA4FF))
}

/** The Look in use, and the header it shows. Set from Settings (see Settings.applyLook). */
object LookState {
    var look by mutableStateOf(Look.Axon)

    /** The header chosen in Settings; null follows the Look's own. */
    var heroChoice by mutableStateOf<HeroStyle?>(null)

    val hero: HeroStyle get() = heroChoice ?: look.defaultHero

    /** Adaptive art's background gradient (Settings, Appearance, Style). */
    var gradient by mutableStateOf(GradientStyle.Aurora)

    /** Page brightness, 0.4 to 1: dims the glows, the blurred wash, the artwork and Now Playing's colour. */
    var brightness by mutableStateOf(1f)

    /** How much of the artwork shows at the current brightness (it dims less than the glows do). */
    val artAlpha: Float get() = 0.2f + 0.8f * brightness

    /** A colour toned down so a bright title (white, yellow) doesn't make the page glare. */
    fun tame(c: Color): Color {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(c.toArgb(), hsv)
        hsv[2] = hsv[2].coerceAtMost(0.62f)
        return Color(android.graphics.Color.HSVToColor(hsv))
    }

    /** The details layout chosen in Settings; null follows the Look's own. */
    var detailChoice by mutableStateOf<DetailStyle?>(null)

    val detail: DetailStyle get() = detailChoice ?: look.defaultDetail

    /** The colour Cinema is lit in (Settings, Appearance, Style); gold unless you pick another. */
    var cinemaTone by mutableStateOf(CinemaTone.Gold)

    /** Cinema's colour in its deep shade (Settings, Appearance, Style). */
    var cinemaDeep by mutableStateOf(false)

    /** Cinema's highlight colour. */
    val Gold: Color get() = cinemaTone.light(cinemaDeep)

    /** How round corners are: 1 is Axon's; Cinema is sharp, Bold tighter, Adaptive art softer. */
    val corners: Float get() = when (look) { Look.Axon -> 1f; Look.Cinema -> 0.3f; Look.Bold -> 0.55f; Look.Adaptive -> 1.3f; Look.Showcase -> 1.2f }

    /** Thickness of progress lines: Cinema fine, Bold heavy. */
    val lineThickness: Dp get() = when (look) { Look.Cinema -> 2.dp; Look.Bold -> 4.dp; else -> 3.dp }

    /** Colour of the label above a title in the header. */
    val accent: Color get() = if (look == Look.Adaptive) ZappColors.Dim else ZappColors.AccentFrom

    /** The focus outline's colour for this Look (null: the theme's own). */
    fun ringColor(): Color? = when (look) {
        // Cinema's outline is the colour you picked (its focused boxes stay warm white); Bold's is its red.
        Look.Cinema -> Gold
        Look.Bold -> ZappColors.AccentFrom
        Look.Adaptive -> ArtTint.color?.let { lerp(it, Color.White, 0.3f) }
        // Showcase's outline is plain white, like the cards you're on in the big streaming apps.
        Look.Showcase -> Color.White
        Look.Axon -> null
    }

    /**
     * Puts [look] on top of the saved appearance (Settings has just put your own settings back,
     * so Axon needs nothing more). Performance mode, trailers and sound are never touched.
     */
    fun apply(look: Look, hero: HeroStyle?, detail: DetailStyle? = null, gradient: GradientStyle? = null, brightness: Float = 1f, cinemaTone: CinemaTone? = null, cinemaDeep: Boolean = false) {
        this.look = look
        this.cinemaDeep = cinemaDeep
        heroChoice = hero
        detailChoice = detail
        this.gradient = gradient ?: GradientStyle.Aurora
        // Page brightness belongs to Adaptive art: in the other looks it isn't offered, so it isn't applied.
        this.brightness = if (look == Look.Adaptive) brightness.coerceIn(0.4f, 1f) else 1f
        this.cinemaTone = cinemaTone ?: CinemaTone.Gold
        when (look) {
            Look.Axon -> Unit
            Look.Cinema -> {
                ZappColors.palette = LookPalettes.cinema(this.cinemaTone, cinemaDeep)
                FocusStyle.trueBlack = true
                FocusStyle.artGlow = false
                FocusStyle.titleFont = 0
                FocusStyle.glowLevel = 0
            }
            Look.Bold -> {
                ZappColors.palette = LookPalettes.Bold
                FocusStyle.trueBlack = true
                FocusStyle.artGlow = false
                FocusStyle.titleFont = 2
                FocusStyle.glowLevel = 0
            }
            Look.Adaptive -> {
                ZappColors.palette = LookPalettes.Adaptive
                FocusStyle.trueBlack = false
                FocusStyle.artGlow = true
                FocusStyle.titleFont = 1
                FocusStyle.glowLevel = 2
            }
            Look.Showcase -> {
                // Your own colour theme stays; the page is black with the title's colour washing down from the top.
                // Black, with no colour washed over it.
                FocusStyle.trueBlack = true
                FocusStyle.artGlow = false
                FocusStyle.titleFont = 1
                FocusStyle.glowLevel = 1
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
                    listOf(LookState.cinemaTone.dim(LookState.cinemaDeep).copy(alpha = 0.07f * s), Color.Transparent),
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
        // Showcase is plain black: no light behind the page.
        Look.Showcase -> Unit
        Look.Adaptive -> {
            val a = LookState.tame(c1)
            when (LookState.gradient) {
                GradientStyle.SoftWash -> {
                    val b = LookState.tame(c2)
                    drawRect(Brush.radialGradient(listOf(a.copy(alpha = 0.34f * s), Color.Transparent), center = Offset(w * 0.12f, h * 0.05f), radius = w * 0.95f))
                    drawRect(Brush.radialGradient(listOf(b.copy(alpha = 0.24f * s), Color.Transparent), center = Offset(w * 0.95f, h * 1.0f), radius = w * 0.85f))
                    drawRect(Brush.radialGradient(listOf(a.copy(alpha = 0.10f * s), Color.Transparent), center = Offset(w * 0.8f, h * 0.15f), radius = w * 0.5f))
                }
                GradientStyle.Aurora -> {
                    // Three soft ribbons of the title's colour and its neighbours on the colour wheel,
                    // with the lower half kept calm for the rows.
                    val b = hueShifted(a, 40f)
                    val c = hueShifted(a, -40f)
                    drawRect(Brush.radialGradient(listOf(a.copy(alpha = 0.36f * s), Color.Transparent), center = Offset(w * 0.12f, h * 0.08f), radius = w * 0.95f))
                    drawRect(Brush.radialGradient(listOf(b.copy(alpha = 0.26f * s), Color.Transparent), center = Offset(w * 0.88f, h * 0.38f), radius = w * 0.7f))
                    drawRect(Brush.radialGradient(listOf(c.copy(alpha = 0.22f * s), Color.Transparent), center = Offset(w * 0.45f, h * 1.08f), radius = w * 0.85f))
                    drawRect(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.35f)))
                }
                GradientStyle.FadeDown -> {
                    // The title's colour at the top, smoothly down to black, with a little of its
                    // companion colour in the top right corner.
                    val b = LookState.tame(c2)
                    drawRect(Brush.verticalGradient(0f to a.copy(alpha = 0.50f * s), 0.35f to a.copy(alpha = 0.20f * s), 0.75f to Color.Transparent))
                    drawRect(Brush.radialGradient(listOf(b.copy(alpha = 0.16f * s), Color.Transparent), center = Offset(w * 0.9f, 0f), radius = w * 0.5f))
                }
            }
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

/** [c] with its hue turned by [degrees] on the colour wheel. */
private fun hueShifted(c: Color, degrees: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    hsv[0] = (hsv[0] + degrees + 360f) % 360f
    return Color(android.graphics.Color.HSVToColor(hsv))
}
