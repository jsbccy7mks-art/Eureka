package com.zapp.tv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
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

/**
 * A whole way for Axon to look. [Axon] is today's style, with the colour theme and appearance
 * settings you chose; the others bring their own colours, lettering, cards, focus outline and
 * header, laid over your settings (switching back to Axon puts every one of yours back).
 */
enum class Look(val id: String, val label: String, val blurb: String, val defaultHero: HeroStyle) {
    Axon("axon", "Axon (today's style)", "Your colour theme and appearance settings, as they are.", HeroStyle.Classic),
    Cinema("cinema", "Cinema", "True black with gold, film-poster lettering and a cinema-screen header.", HeroStyle.Letterbox),
    Bold("bold", "Bold streaming", "Pure black, big bold type, one red accent and a billboard header.", HeroStyle.Billboard),
    Adaptive("adaptive", "Adaptive art", "The page glows in the colours of the title you're on, with a poster stage header.", HeroStyle.PosterStage);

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

    val Gold = Color(0xFFE3C07A)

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
    fun apply(look: Look, hero: HeroStyle?) {
        this.look = look
        heroChoice = hero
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
