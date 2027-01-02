package com.zapp.tv.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb

/** The parts of the app you can choose a colour for. Ids are saved, so never change one. */
enum class ThemePart(val id: String, val label: String, val group: String, val about: String, /** Words sit on it, so it's kept dark enough to read them. */ val page: Boolean = false) {
    First("first", "First colour", "Main colours", "The logo's first colour. Everything below that's on Automatic is made from these two."),
    Second("second", "Second colour", "Main colours", "The logo's second colour. Everything below that's on Automatic is made from these two."),
    Background("background", "Background", "Pages", "Behind Home, Live TV, Settings and every other page, with a darker shade of it on details pages. Kept dark enough to read on.", page = true),
    Panels("panels", "Menus and panels", "Pages", "Lists, boxes and panels that open over a page. Kept dark enough to read on.", page = true),
    Glow1("glow1", "Glow, top left", "Pages", "The soft light in the top left of every page. Choosing one keeps the glow to your colours instead of the artwork's."),
    Glow2("glow2", "Glow, bottom right", "Pages", "The soft light in the bottom right of every page."),
    Bar1("bar1", "Seek bar", "Player and progress", "Seek bars in films, live TV and music, the player's buttons, Continue watching lines, and how far along a programme is."),
    Bar2("bar2", "Seek bar, far end", "Player and progress", "For a seek bar that blends from one colour into another."),
    Highlight("highlight", "Highlight", "Where the remote is", "The button, row or menu item you're on."),
    Outline("outline", "Card outline", "Where the remote is", "The outline and glow around the poster you're on."),
    Details("details", "Small details", "Details", "Small headings, icons, switches, badges and markers.");

    companion object {
        fun byId(id: String?): ThemePart? = entries.firstOrNull { it.id == id }
    }
}

/** A colour as the editor moves it: [hue] 0 to 360, and [strength] and [light] 0 to 1 (of what the part allows). */
data class Shade(val hue: Float, val strength: Float, val light: Float)

/** A theme of your own: its two main colours, and any part you've given a colour of its own. */
object OwnTheme {
    const val ID = "custom"

    /** How light a page can be (luminance): about ten to one for the words on it. */
    private const val PAGE_LIGHT = 0.04f
    private val Page = Color(0xFF07070A)
    private val Panel = Color(0xFF131318)

    fun of(parts: Map<ThemePart, Color>, first0: Color, second0: Color): ZappPalette {
        val first = parts[ThemePart.First] ?: first0
        val second = parts[ThemePart.Second] ?: second0
        val bg = parts[ThemePart.Background]?.let { darkEnough(it) } ?: Page
        val panel = parts[ThemePart.Panels]?.let { darkEnough(it) } ?: if (ThemePart.Background in parts) lerp(bg, Color.White, 0.05f) else Panel
        // The lighter of the two is the harder one to read on.
        val under = if (panel.luminance() > bg.luminance()) panel else bg
        val bar = if (ThemePart.Bar1 in parts || ThemePart.Bar2 in parts) {
            listOf(parts[ThemePart.Bar1] ?: first, parts[ThemePart.Bar2] ?: parts[ThemePart.Bar1] ?: second)
        } else {
            null
        }
        val highlight = parts[ThemePart.Highlight]
        val accent = parts[ThemePart.Details]?.let { readable(it, under, 3f) }
        return ZappPalette(
            ID, "Custom", bg, panel, first, second,
            signal = accent ?: lerp(first, Color.White, 0.2f),
            focus = highlight,
            glow1 = parts[ThemePart.Glow1],
            glow2 = parts[ThemePart.Glow2] ?: parts[ThemePart.Glow1],
            bar = bar,
            ring = parts[ThemePart.Outline] ?: highlight,
            accent = accent,
            onFocus = highlight?.let { h -> listOf(Color(0xFF0B0C10), Color.White).maxBy { contrast(it, h) } },
            dim = readable(Color(0xFFA3A7B4), under, 4.5f),
            faint = readable(Color(0xFF6B7080), under, 3f),
            ownPanel = ThemePart.Panels in parts,
        )
    }

    /** The colour [part] has in [p]. */
    fun now(part: ThemePart, p: ZappPalette): Color = when (part) {
        ThemePart.First -> p.brand1
        ThemePart.Second -> p.brand2
        ThemePart.Background -> p.bg
        ThemePart.Panels -> p.panel
        ThemePart.Glow1 -> p.glow1 ?: p.brand1
        ThemePart.Glow2 -> p.glow2 ?: p.brand2
        ThemePart.Bar1 -> p.bar?.first() ?: p.brand1
        ThemePart.Bar2 -> p.bar?.last() ?: p.brand2
        ThemePart.Highlight -> p.focus ?: lerp(p.brand1, Color.White, 0.8f)
        ThemePart.Outline -> p.ring ?: p.focus ?: lerp(p.brand1, Color.White, 0.8f)
        ThemePart.Details -> p.accent ?: p.brand2
    }

    /** What [part] follows while it's on Automatic. */
    fun follows(part: ThemePart, parts: Map<ThemePart, Color>): String = when {
        part == ThemePart.Glow2 && ThemePart.Glow1 in parts -> "Same as top left"
        part == ThemePart.Bar2 && ThemePart.Bar1 in parts -> "Same as the start"
        part == ThemePart.Outline && ThemePart.Highlight in parts -> "Same as highlight"
        else -> "Automatic"
    }

    /** A theme of your own that starts out just like [p]. */
    fun from(p: ZappPalette): Map<ThemePart, Color> = buildMap {
        put(ThemePart.First, p.brand1)
        put(ThemePart.Second, p.brand2)
        put(ThemePart.Background, p.bg)
        put(ThemePart.Panels, p.panel)
        // Monochrome's bars are lighter than its colours.
        if (p.id == "mono") {
            put(ThemePart.Bar1, Color(0xFFC8C8C8))
            put(ThemePart.Bar2, Color.White)
        }
    }

    // ---- keeping words readable

    fun contrast(a: Color, b: Color): Float {
        val x = a.luminance() + 0.05f
        val y = b.luminance() + 0.05f
        return if (x > y) x / y else y / x
    }

    /** [c], lightened as little as it takes to stand out from [on] by [ratio]. */
    fun readable(c: Color, on: Color, ratio: Float): Color {
        if (contrast(c, on) >= ratio) return c
        for (i in 1..20) {
            val lighter = lerp(c, Color.White, i / 20f)
            if (lighter.luminance() > on.luminance() && contrast(lighter, on) >= ratio) return lighter
        }
        return Color.White
    }

    /** The lightest a page can be in this hue and strength. */
    private fun most(hue: Float, strength: Float): Float {
        var low = 0f
        var high = 1f
        repeat(12) {
            val mid = (low + high) / 2f
            if (Color.hsv(hue, strength, mid).luminance() <= PAGE_LIGHT) low = mid else high = mid
        }
        return low
    }

    /** [c] as [part] can have it: a page's no lighter than its words can be read on. */
    fun fit(part: ThemePart, c: Color): Color = if (part.page) darkEnough(c) else c

    private fun darkEnough(c: Color): Color {
        if (c.luminance() <= PAGE_LIGHT + 0.002f) return c
        val (h, s, _) = hsv(c)
        return Color(Color.hsv(h, s, most(h, s)).toArgb())
    }

    // ---- as the editor moves them

    private fun hsv(c: Color): FloatArray = FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }

    fun colour(part: ThemePart, x: Shade): Color {
        val h = ((x.hue % 360f) + 360f) % 360f
        val s = x.strength.coerceIn(0f, 1f)
        val l = x.light.coerceIn(0f, 1f)
        return Color(Color.hsv(h, s, if (part.page) l * most(h, s) else l).toArgb())
    }

    fun shade(part: ThemePart, c: Color): Shade {
        val (h, s, v) = hsv(c)
        return Shade(h, s, if (part.page) (v / most(h, s).coerceAtLeast(0.01f)).coerceIn(0f, 1f) else v)
    }

    fun code(c: Color): String = "#%06X".format(c.toArgb() and 0xFFFFFF)

    /** A colour typed as a code, with or without its #. */
    fun decode(text: String): Color? = text.trim().removePrefix("#").takeIf { Regex("[0-9a-fA-F]{6}").matches(it) }?.let { Color(0xFF000000L or it.toLong(16)) }

    // ---- kept as text

    fun write(parts: Map<ThemePart, Color>): String = org.json.JSONObject().apply { parts.forEach { (p, c) -> put(p.id, code(c)) } }.toString()

    fun read(text: String?): Map<ThemePart, Color> {
        val o = try { org.json.JSONObject(text.orEmpty().ifBlank { "{}" }) } catch (e: Exception) { return emptyMap() }
        return buildMap { ThemePart.entries.forEach { p -> decode(o.optString(p.id))?.let { put(p, it) } } }
    }

    /** Ready-made choices: bright ones, and dark ones for pages and panels. */
    val Bright = listOf(0xFF4D7CFF, 0xFF2E9BF0, 0xFF2FD3F0, 0xFF1FC7B6, 0xFF22C58B, 0xFF8BD44A, 0xFFFFC94A, 0xFFFF8A3D, 0xFFFF4F4F, 0xFFE0162B, 0xFFFF5FA2, 0xFFD94FD0, 0xFFB45CFF, 0xFF7A5CFF, 0xFFFFFFFF, 0xFFB8BDC9).map { Color(it) }
    val Dark = listOf(0xFF000000, 0xFF07070A, 0xFF121218, 0xFF1C1F26, 0xFF2A2A2E, 0xFF0A0A14, 0xFF0B1630, 0xFF0E2A4A, 0xFF06262B, 0xFF0B2A1C, 0xFF1E2410, 0xFF2A1A0C, 0xFF300C0E, 0xFF2B0A1E, 0xFF24103A, 0xFF170F33).map { Color(it) }
}
