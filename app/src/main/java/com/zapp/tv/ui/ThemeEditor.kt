package com.zapp.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zapp.tv.data.Settings
import kotlinx.coroutines.delay

/** Glow strength, in the order it's offered, with the number each is saved as. */
internal val GlowLevels = listOf("Off" to 3, "Subtle" to 0, "Normal" to 1, "Vivid" to 2, "Strong" to 4)

/**
 * Settings, Appearance, Edit your colours: every part of your own theme down the left, and for the one you're on, a small
 * picture of Axon in your colours above the ways of choosing it. The whole app changes as you go.
 */
@Composable
internal fun ThemeEditor(s: Settings, onDone: () -> Unit) {
    var part by remember { mutableStateOf(ThemePart.First) }
    val rows = remember { ThemePart.entries.associateWith { FocusRequester() } }
    val choose = remember { FocusRequester() }
    var choosing by remember { mutableStateOf(false) }
    var listed by remember { mutableStateOf(false) }
    // Back: from the colours to the part they're for, and from there to Appearance.
    BackHandler(enabled = choosing || listed) { if (choosing) rows.getValue(part).tryRequest() else onDone() }
    LaunchedEffect(Unit) {
        repeat(8) {
            delay(60)
            if (listed || choosing) return@LaunchedEffect
            rows.getValue(ThemePart.First).tryRequest()
        }
    }
    val parts = s.themeParts
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(232.dp).fillMaxHeight().onFocusChanged { listed = it.hasFocus }.keepUpDown().wrapFocus().tvScroll()) {
            ThemePart.entries.groupBy { it.group }.forEach { (group, of) ->
                Text(
                    group.uppercase(), fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold, letterSpacing = 1.3.sp, color = ZappColors.Faint,
                    modifier = Modifier.padding(start = 12.dp, top = if (of.first() == ThemePart.First) 2.dp else 12.dp, bottom = 4.dp),
                )
                of.forEach { p ->
                    val colour = OwnTheme.now(p, ZappColors.palette)
                    FocusSurface(
                        onClick = { choose.tryRequest() },
                        modifier = Modifier.fillMaxWidth().height(34.dp).onPreviewKeyEvent { e ->
                            if (e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                            if (e.type == KeyEventType.KeyDown) choose.tryRequest()
                            true
                        },
                        selected = p == part,
                        focusRequester = rows.getValue(p),
                        onFocusChange = {
                            if (it) {
                                part = p
                                SettingsHelp.show(p.label, p.about)
                            }
                        },
                        shape = Shapes.Row,
                        focusScale = 1f,
                    ) { focused ->
                        Row(Modifier.fillMaxSize().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(20.dp, 15.dp).clip(RoundedCornerShape(4.dp)).background(colour).border(1.dp, if (focused) Color(0x40000000) else Color(0x40FFFFFF), RoundedCornerShape(4.dp)))
                            Spacer(Modifier.width(10.dp))
                            Text(p.label, color = if (focused) ZappColors.OnFocus else ZappColors.Text, fontSize = TextSize.Small, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
                            if (p !in parts && p.group != ThemePart.First.group) {
                                Text("Auto", color = if (focused) ZappColors.OnFocusDim else ZappColors.Faint, fontSize = TextSize.Label, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            SettingRow(
                title = "Start again from",
                body = "Sets every colour to one of the ready-made themes, for you to change from there.",
                value = SettingValue.Choice("Choose"),
                options = Palettes.all.map { it.name },
                onSelect = { s.themeParts = OwnTheme.from(Palettes.all[it]) },
                swatches = Palettes.all.map { it.brand1 },
            )
        }
        Spacer(Modifier.width(22.dp))
        Column(Modifier.weight(1f).fillMaxHeight().onFocusChanged { choosing = it.hasFocus }) {
            ThemePreview()
            Spacer(Modifier.height(10.dp))
            Column(Modifier.weight(1f).fillMaxWidth().keepUpDown().wrapFocus().tvScroll()) {
                androidx.compose.runtime.key(part) { Chooser(s, part, choose) { rows.getValue(part).tryRequest() } }
            }
        }
    }
}

/** The ways of choosing [part]'s colour: automatic, ready-made ones, three sliders and a code. */
@Composable
private fun Chooser(s: Settings, part: ThemePart, first: FocusRequester, onLeave: () -> Unit) {
    val parts = s.themeParts
    val chosen = parts[part]
    val colour = chosen ?: OwnTheme.now(part, ZappColors.palette)
    val main = part.group == ThemePart.First.group
    val swatch = if (main) first else remember { FocusRequester() }
    var x by remember { mutableStateOf(OwnTheme.shade(part, colour)) }
    // Changed some other way (Automatic, Start again from): the sliders follow.
    LaunchedEffect(colour) { if (OwnTheme.colour(part, x) != colour) x = OwnTheme.shade(part, colour) }

    fun set(c: Color) {
        // A page colour of your own takes over from True black.
        if (part == ThemePart.Background && s.trueBlack) s.trueBlack = false
        if (s.themeParts[part] != c) s.themeParts = s.themeParts + (part to c)
    }
    fun pick(c: Color) {
        val fits = OwnTheme.fit(part, c)
        x = OwnTheme.shade(part, fits)
        set(fits)
    }
    // The slider moves at once. The app is recoloured on the first press, every few while it's held, and as you let go.
    fun move(to: Shade, settle: Boolean) {
        x = to
        if (settle) set(OwnTheme.colour(part, to))
    }

    Row(Modifier.fillMaxWidth().padding(start = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(part.label, fontSize = TextSize.Heading, fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        if (!main) {
            val follows = OwnTheme.follows(part, parts - part)
            FocusSurface(
                onClick = { s.themeParts = s.themeParts - part },
                // Down is to the first of the ready-made colours, not whichever is under it.
                modifier = Modifier.leaveLeft(onLeave).onPreviewKeyEvent { e ->
                    if (e.key != Key.DirectionDown) return@onPreviewKeyEvent false
                    if (e.type == KeyEventType.KeyDown) swatch.tryRequest()
                    true
                },
                focusRequester = first,
                onFocusChange = { if (it) SettingsHelp.show(follows, "Lets this follow your other colours again.") },
                selected = chosen == null,
                shape = RoundedCornerShape(50),
                restColor = Color(0x14FFFFFF),
                selectedColor = Color(0x38FFFFFF),
                focusScale = 1.03f,
            ) { focused ->
                Text((if (chosen == null) "✓  " else "") + follows, color = if (focused) ZappColors.OnFocus else if (chosen == null) ZappColors.Text else ZappColors.Dim, fontSize = TextSize.Small, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    val ready = if (part.page) OwnTheme.Dark else OwnTheme.Bright
    ready.chunked(8).forEachIndexed { r, line ->
        Row(Modifier.padding(start = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            line.forEachIndexed { i, c ->
                val on = chosen?.toArgb() == c.toArgb()
                FocusSurface(
                    onClick = { pick(c) },
                    modifier = (if (i == 0) Modifier.leaveLeft(onLeave) else Modifier).size(27.dp),
                    focusRequester = if (r == 0 && i == 0) swatch else null,
                    onFocusChange = { if (it) SettingsHelp.show(part.label, part.about) },
                    shape = CircleShape,
                    focusScale = 1.15f,
                    focusColor = Color.Transparent,
                    ring = true,
                    ringCorner = 14.dp,
                ) {
                    Box(
                        Modifier.fillMaxSize().padding(3.5.dp).clip(CircleShape).background(c)
                            .border(if (on) 2.dp else 1.dp, if (on) (if (c.luminance() > 0.6f) Color(0xFF3A3D46) else Color.White) else if (c.luminance() < 0.06f) Color(0x55FFFFFF) else Color.Transparent, CircleShape),
                    )
                }
            }
        }
    }
    val full = OwnTheme.colour(part, x.copy(light = 1f))
    Slider("Colour", x.hue / 360f, List(13) { Color.hsv((it * 30f).coerceAtMost(359.9f), 0.85f, 1f) }, Color.hsv(x.hue.coerceIn(0f, 359.9f), 0.85f, 1f), "Left and right go round the colours. Hold to go faster.", onLeave) { by, settle ->
        // Round and round. A grey has no colour to turn, so it's given some.
        move(x.copy(hue = (x.hue + by * 360f / 72f + 360f) % 360f, strength = if (x.strength < 0.05f) 0.6f else x.strength), settle)
    }
    Slider("Strength", x.strength, listOf(OwnTheme.colour(part, x.copy(strength = 0f)), OwnTheme.colour(part, x.copy(strength = 1f))), OwnTheme.colour(part, x), "From grey to the full colour.", onLeave) { by, settle ->
        move(x.copy(strength = (x.strength + by * 0.04f).coerceIn(0f, 1f)), settle)
    }
    Slider("Brightness", x.light, listOf(Color.Black, full), OwnTheme.colour(part, x), if (part.page) "From black to the lightest that words can still be read on." else "From black to the brightest it goes.", onLeave) { by, settle ->
        move(x.copy(light = (x.light + by * 0.04f).coerceIn(0f, 1f)), settle)
    }
    if (part == ThemePart.Glow1 || part == ThemePart.Glow2) {
        Spacer(Modifier.height(4.dp))
        Box(Modifier.leaveLeft(onLeave)) {
            SettingRow(
                title = "Glow strength",
                body = "How strongly the glow shows on every page.",
                value = SettingValue.Choice(GlowLevels.first { it.second == s.glowLevel.coerceIn(0, 4) }.first),
                options = GlowLevels.map { it.first },
                onSelect = { s.glowLevel = GlowLevels[it].second },
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    val code = OwnTheme.code(colour)
    var typed by remember(code) { mutableStateOf(code) }
    TvTextField(
        label = "Colour code", value = typed, placeholder = "#E0162B", last = true, 
        // (Left moves through the code while it's being typed; otherwise it goes back to the list.)
        modifier = Modifier.width(190.dp).padding(start = 4.dp).onKeyEvent { e ->
            if (e.key != Key.DirectionLeft) return@onKeyEvent false
            if (e.type == KeyEventType.KeyDown) onLeave()
            true
        },
        onValueChange = {
            typed = it.take(7)
            OwnTheme.decode(typed)?.let(::pick)
        },
    )
    Spacer(Modifier.height(12.dp))
}

/** Up and Down stay in this column (the other one runs on below it, out of sight). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun Modifier.keepUpDown(): Modifier = focusProperties {
    exit = { d -> if (d == FocusDirection.Up || d == FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default }
}.focusGroup()

/** Left from here goes back to the list of parts. */
private fun Modifier.leaveLeft(onLeave: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    if (e.key != Key.DirectionLeft) return@onPreviewKeyEvent false
    if (e.type == KeyEventType.KeyDown) onLeave()
    true
}

/** One slider: Left and Right move it ([onMove]: how many steps, and whether to show it on the app now). Back leaves it. */
@Composable
private fun Slider(label: String, at: Float, track: List<Color>, knob: Color, about: String, onLeave: () -> Unit, onMove: (by: Int, settle: Boolean) -> Unit) {
    val move by rememberUpdatedState(onMove)
    FocusSurface(
        onClick = onLeave,
        modifier = Modifier.fillMaxWidth().height(32.dp).onPreviewKeyEvent { e ->
            val way = when (e.key) {
                Key.DirectionLeft -> -1
                Key.DirectionRight -> 1
                else -> return@onPreviewKeyEvent false
            }
            val n = e.nativeKeyEvent.repeatCount
            if (e.type == KeyEventType.KeyDown) move(way * (if (n > 24) 3 else if (n > 8) 2 else 1), n % 6 == 0) else move(0, true)
            true
        },
        onFocusChange = { if (it) SettingsHelp.show(label, about) },
        shape = Shapes.Row,
        focusScale = 1f,
    ) { focused ->
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = if (focused) ZappColors.OnFocus else ZappColors.Dim, fontSize = TextSize.Small, fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.width(74.dp))
            Canvas(Modifier.weight(1f).height(20.dp)) {
                val h = 8.dp.toPx()
                val y = size.height / 2f
                val r = 8.dp.toPx()
                val w = size.width - 2 * r
                val edge = if (focused) Color(0x40000000) else Color(0x33FFFFFF)
                drawRoundRect(edge, Offset(r - 1.dp.toPx(), y - h / 2 - 1.dp.toPx()), Size(w + 2.dp.toPx(), h + 2.dp.toPx()), CornerRadius(h))
                drawRoundRect(Brush.horizontalGradient(track, r, r + w), Offset(r, y - h / 2), Size(w, h), CornerRadius(h / 2))
                val c = Offset(r + w * at.coerceIn(0f, 1f), y)
                drawCircle(Color(0x59000000), r + 1.dp.toPx(), c)
                drawCircle(Color.White, r, c)
                drawCircle(knob, r - 2.5.dp.toPx(), c)
            }
        }
    }
}

/** Axon in a nutshell, in your colours: the page and its glow, a menu, a heading, cards, buttons and a seek bar. */
@Composable
private fun ThemePreview() {
    val shape = RoundedCornerShape(12.dp)
    Box(Modifier.testTag("themePreview").fillMaxWidth().height(132.dp).clip(shape).background(ZappColors.Bg).border(1.dp, Color(0x26FFFFFF), shape)) {
        AmbientGlow()
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(30.dp).fillMaxHeight().background(ZappColors.Panel).padding(top = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(11.dp)) {
                repeat(4) { i ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(2.5.dp, 11.dp).clip(CircleShape).background(if (i == 1) Brush.verticalGradient(listOf(ZappColors.AccentFrom, ZappColors.Accent)) else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))))
                        Spacer(Modifier.width(5.dp))
                        Box(Modifier.size(9.dp).clip(RoundedCornerShape(3.dp)).background(if (i == 1) ZappColors.Text else ZappColors.Faint))
                        Spacer(Modifier.width(5.dp))
                    }
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("SMALL HEADING", color = ZappColors.Accent, fontSize = 8.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.4.sp, maxLines = 1)
                    Spacer(Modifier.width(8.dp))
                    Text("4K", color = ZappColors.wordsOn(ZappColors.AccentFrom), fontSize = 7.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clip(RoundedCornerShape(3.dp)).background(ZappColors.AccentFrom).padding(horizontal = 4.dp))
                }
                Spacer(Modifier.height(7.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    repeat(4) { i ->
                        Box(
                            Modifier.weight(1f).height(36.dp)
                                .drawWithContent {
                                    drawContent()
                                    if (i == 0) drawFocusRing(6.dp.toPx(), 0.5f)
                                }
                                .clip(RoundedCornerShape(6.dp))
                                .background(Brush.linearGradient(listOf(lerp(ZappColors.Panel, Color.White, 0.20f - i * 0.03f), lerp(ZappColors.Panel, Color.White, 0.06f)))),
                        )
                    }
                }
                Spacer(Modifier.height(9.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Play", color = ZappColors.OnFocus, fontSize = 9.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(CircleShape).background(ZappColors.Focus).padding(horizontal = 12.dp, vertical = 2.dp))
                    Text("Details", color = ZappColors.Text, fontSize = 9.sp, modifier = Modifier.clip(CircleShape).background(Color(0x26FFFFFF)).padding(horizontal = 10.dp, vertical = 2.dp))
                    Text("Lesser words", color = ZappColors.Dim, fontSize = 9.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                Canvas(Modifier.fillMaxWidth().height(9.dp)) {
                    val h = 3.dp.toPx()
                    val y = size.height / 2
                    drawRoundRect(Color(0x33FFFFFF), Offset(0f, y - h / 2), Size(size.width, h), CornerRadius(h / 2))
                    drawRoundRect(Brush.horizontalGradient(barColors(), 0f, size.width), Offset(0f, y - h / 2), Size(size.width * 0.62f, h), CornerRadius(h / 2))
                    drawCircle(barColors().last().copy(alpha = 0.3f), 4.5.dp.toPx(), Offset(size.width * 0.62f, y))
                    drawCircle(Color.White, 3.dp.toPx(), Offset(size.width * 0.62f, y))
                }
            }
        }
    }
}
