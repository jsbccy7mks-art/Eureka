package com.zapp.tv.ui

import coil3.request.crossfade
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.text.NumberFormat

// ---------------------------------------------------------------------------- helpers

fun FocusRequester.tryRequest() {
    try {
        requestFocus()
    } catch (e: Exception) {
        // Target isn't on screen (yet); nothing to focus.
    }
}

fun formatCount(n: Int): String = NumberFormat.getIntegerInstance().format(n)

/** Current time, refreshed every [periodMs]. */
@Composable
fun rememberNow(periodMs: Long = 30_000L): Long {
    val state = produceState(System.currentTimeMillis()) {
        while (true) {
            delay(periodMs)
            value = System.currentTimeMillis()
        }
    }
    return state.value
}

/** Time format that follows the TV's 12/24-hour setting. */
@Composable
fun rememberTimeFormat(): DateFormat {
    val context = LocalContext.current
    return remember { android.text.format.DateFormat.getTimeFormat(context) }
}

fun progressOf(start: Long?, stop: Long?, now: Long): Float {
    if (start == null || stop == null || stop <= start) return 0f
    return ((now - start).toFloat() / (stop - start)).coerceIn(0f, 1f)
}

// ---------------------------------------------------------------------------- focus memory

/**
 * Remembers which item of a list had focus, so moving back into the list lands on it again.
 * Used instead of Compose's focusRestorer, which can crash inside scrolling lists in this
 * Compose version ("Release should only be called once").
 */
class FocusMemory(
    /**
     * Going into a list you haven't been in yet lands on its first item. Compose's own choice is the
     * item nearest the middle of the card you left, so after a wide card (an episode, or a title that
     * opens wide) it picked the second one.
     */
    private val startAtFirst: Boolean = false,
) {
    // In the order the items came on screen, which for a list that hasn't moved is first to last.
    private val requesters = LinkedHashMap<Any, FocusRequester>()
    var last: Any? = null

    fun attach(key: Any, requester: FocusRequester) {
        requesters[key] = requester
    }

    fun detach(key: Any, requester: FocusRequester) {
        if (requesters[key] === requester) requesters.remove(key)
    }

    /** The remembered item if it is on screen; otherwise Compose's normal choice. */
    fun target(): FocusRequester {
        val key = last
        if (key != null) return requesters[key]?.orDefault() ?: FocusRequester.Default
        if (startAtFirst) requesters.values.firstOrNull { AttachedRequesters.isAttached(it) }?.let { return it }
        return FocusRequester.Default
    }

    /** The item under [key], if it's on screen. */
    fun requester(key: Any): FocusRequester? = requesters[key]
}

@Composable
fun rememberFocusMemory(startAtFirst: Boolean = false): FocusMemory = remember { FocusMemory(startAtFirst) }

/**
 * Which focus requesters are on screen right now. A requester handed to focusProperties (up =,
 * enter = …) that isn't on screen crashes the app on the next key press, which can happen while a
 * row is being scrolled away or the player's controls are closing; [orDefault] guards against it.
 */
object AttachedRequesters {
    private val counts = java.util.WeakHashMap<FocusRequester, Int>()
    fun add(r: FocusRequester) { counts[r] = (counts[r] ?: 0) + 1 }
    fun remove(r: FocusRequester) {
        val c = (counts[r] ?: 0) - 1
        if (c <= 0) counts.remove(r) else counts[r] = c
    }
    fun isAttached(r: FocusRequester): Boolean = (counts[r] ?: 0) > 0
}

/** This requester if it's on screen, otherwise Compose's normal choice. */
fun FocusRequester.orDefault(): FocusRequester = if (AttachedRequesters.isAttached(this)) this else FocusRequester.Default

private class TrackRequesterNode(var requester: FocusRequester) : Modifier.Node() {
    override fun onAttach() = AttachedRequesters.add(requester)
    override fun onDetach() = AttachedRequesters.remove(requester)
}

private data class TrackRequesterElement(val requester: FocusRequester) : androidx.compose.ui.node.ModifierNodeElement<TrackRequesterNode>() {
    override fun create() = TrackRequesterNode(requester)
    override fun update(node: TrackRequesterNode) {
        if (node.requester !== requester) {
            if (node.isAttached) {
                AttachedRequesters.remove(node.requester)
                AttachedRequesters.add(requester)
            }
            node.requester = requester
        }
    }
}

/** Modifier.focusRequester that also notes when it's on screen (see [orDefault]). */
fun Modifier.trackedFocusRequester(requester: FocusRequester): Modifier =
    this.focusRequester(requester).then(TrackRequesterElement(requester))

/** Put on a list: entering it goes to the remembered item. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.restoreFocus(memory: FocusMemory): Modifier = focusProperties { enter = { memory.target() } }

/** While [on], the arrows can't move into this group (it's there, but not showing). */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.noEntry(on: Boolean): Modifier = focusProperties { if (on) enter = { FocusRequester.Cancel } }

fun Modifier.focusRequesterSafe(requester: FocusRequester): Modifier = this.trackedFocusRequester(requester)


/** Put on an item inside a list using [restoreFocus]. */
@Composable
fun Modifier.rememberFocus(memory: FocusMemory, key: Any): Modifier {
    val requester = remember { FocusRequester() }
    DisposableEffect(key, requester) {
        memory.attach(key, requester)
        onDispose { memory.detach(key, requester) }
    }
    return this
        .trackedFocusRequester(requester)
        .onFocusChanged { if (it.hasFocus) memory.last = key }
}

// ---------------------------------------------------------------------------- focus surface

private val SelectKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter)

private class PressState {
    var down = false
    var longFired = false
}

/**
 * Base for everything the remote can land on. Handles OK (on key-up, so a press that
 * opens a new screen never "clicks" the item that appears under it) and hold-OK.
 */
@Composable
fun FocusSurface(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    selected: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocusChange: (Boolean) -> Unit = {},
    shape: Shape = RoundedCornerShape(10.dp),
    focusScale: Float = 1.02f,
    restColor: Color = Color.Transparent,
    selectedColor: Color = ZappColors.Glass,
    focusColor: Color = ZappColors.Focus,
    /** Cards: draw the theme's focus ring (and glow, if switched on) instead of filling with colour. */
    ring: Boolean = false,
    ringCorner: Dp = 10.dp,
    /** How quickly it grows on focus (the player's buttons use a quicker one). */
    scaleMs: Int = 140,
    /** A card that opens wide on focus: how wide. */
    opensTo: Dp? = null,
    content: @Composable BoxScope.(focused: Boolean) -> Unit,
) {
    val pulse = LocalFocusPulse.current
    val ownRequester = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val press = remember { PressState() }
    val clickState by rememberUpdatedState(onClick)
    val longState by rememberUpdatedState(onLongClick)
    val focusState by rememberUpdatedState(onFocusChange)
    // Card style (Appearance): square corners, or a thin border at rest.
    val isCard = ring && ringCorner <= 14.dp // cards, not round swatches
    // Cards grow by the Focus zoom setting (never less than they asked for).
    val grow = if (isCard) maxOf(focusScale, FocusStyle.zoomScale) else focusScale
    val ringTint = LocalRingTint.current
    val sheenOn = isCard && FocusStyle.gloss && FocusStyle.glossStyle == 2 && !FocusStyle.lite
    // Spotlight: the other cards dim while one has focus. Only read when on, so it costs nothing otherwise.
    val spotOn = isCard && FocusStyle.spotlight && !FocusStyle.lite
    val dimmed = if (spotOn) animateFloatAsState(if (!focused && CardSpot.any.value) 1f else 0f, tween(200), label = "spot") else null
    val token = remember { Any() }
    if (isCard) {
        androidx.compose.runtime.DisposableEffect(Unit) {
            onDispose { if (CardSpot.owner === token) CardSpot.owner = null }
        }
    }
    val rises = isCard && !FocusStyle.lite && FocusStyle.lift
    val corner = if (isCard && FocusStyle.cardStyle == 1) 3.dp else ringCorner
    // The Look's corners for buttons and rows (cards keep their own).
    val looked = remember(shape, LookState.look) { lookShape(shape) }
    val cardShape = if (isCard) RoundedCornerShape(corner) else looked
    // Its fill, outline, lift and size, and where they're drawn while the list is still on its way (see StillHighlight).
    val still = remember { Highlight() }
    still.ring = ring
    still.corner = with(androidx.compose.ui.platform.LocalDensity.current) { corner.toPx() }
    still.tint = ringTint
    still.rises = rises
    still.grow = grow
    still.scaleMs = scaleMs
    still.sheens = sheenOn
    still.opensTo = opensTo?.let { with(androidx.compose.ui.platform.LocalDensity.current) { it.toPx() } }
    still.rest = if (selected) selectedColor else restColor
    still.focusFill = focusColor
    remember {
        still.pulse = { pulse.value }
        still.focused = { focused }
        true
    }

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = still.scale.floatValue
                scaleY = still.scale.floatValue
            }
            // Always one focusRequester node (ours if none given): adding or removing it would rebuild
            // the focus node below and drop focus.
            .trackedFocusRequester(focusRequester ?: ownRequester)
            .onFocusChanged {
                if (it.isFocused != focused) {
                    focused = it.isFocused
                    still.focus(it.isFocused)
                    if (isCard) {
                        if (it.isFocused) CardSpot.owner = token else if (CardSpot.owner === token) CardSpot.owner = null
                    }
                    focusState(it.isFocused)
                }
                if (!it.isFocused) {
                    still.press(false)
                    press.down = false
                    press.longFired = false
                }
            }
            .onKeyEvent { e ->
                if (e.key !in SelectKeys) return@onKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> {
                        if (e.nativeKeyEvent.repeatCount == 0) {
                            press.down = true
                            press.longFired = false
                            still.press(true)
                        } else if (press.down && !press.longFired && longState != null) {
                            press.longFired = true
                            longState?.invoke()
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        still.press(false)
                        val fire = press.down && !press.longFired
                        press.down = false
                        press.longFired = false
                        if (fire) clickState()
                        true
                    }
                    else -> false
                }
            }
            .focusable()
            .drawWithContent {
                // The lift is drawn, not laid out: the card looks raised, but where it is (which the
                // remote's Up and Down go by) stays put.
                val lit = still.lit.floatValue
                val sheen = still.sheen.floatValue
                val dim = dimmed?.value ?: 0f
                val raise = if (rises) 4.dp.toPx() * lit else 0f
                if (raise > 0f) {
                    drawContext.canvas.save()
                    drawContext.canvas.translate(0f, -raise)
                }
                // The glow sits behind the card; the ring on top of it.
                if (ring && (!isCard || FocusStyle.lift)) drawLiftShadow(corner.toPx(), lit)
                if (ring && !still.framed && lit > 0.01f) drawFocusGlow(corner.toPx(), pulse.value, lit)
                drawContent()
                if (isCard && FocusStyle.grain && !FocusStyle.lite) drawGrain(corner.toPx())
                if (isCard && FocusStyle.gloss) drawGloss(corner.toPx(), (1f + 0.4f * lit) * FocusStyle.glossAmount, FocusStyle.glossStyle)
                if (sheen > 0f) drawSheen(corner.toPx(), sheen, FocusStyle.glossAmount)
                if (dim > 0.01f) drawRoundRect(Color.Black.copy(alpha = 0.42f * dim), cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx()))
                if (ring && !still.framed && lit > 0.01f) drawFocusRing(corner.toPx(), pulse.value, lit, ringTint)
                if (isCard && FocusStyle.cardStyle == 2 && lit < 0.99f) {
                    drawRoundRect(
                        Color.White.copy(alpha = 0.16f * (1f - lit)),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner.toPx()),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
                    )
                }
                if (raise > 0f) drawContext.canvas.restore()
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { clickState() },
                    onLongPress = { longState?.invoke() },
                )
            }
            .highlight(still, cardShape)
            .clip(cardShape),
    ) {
        content(focused)
    }
}

/** How focus looks on cards, from Settings, Appearance. */
object FocusStyle {
    /** Ring thickness in dp. */
    var ringWidth by mutableStateOf(2.5f)
    var glow by mutableStateOf(true)
    /** Tint the page glow with the colour of the title you're on. */
    var artGlow by mutableStateOf(true)
    /** Play muted trailers behind the header on Home and details. */
    var trailers by mutableStateOf(true)
    /** Slow zoom and pan on artwork. */
    var drift by mutableStateOf(true)
    /** Performance mode: every always-moving effect off, whatever the switches above say. */
    var lite by mutableStateOf(false)
    /** Seconds on a title before its trailer starts. */
    var trailerDelay by mutableStateOf(4)
    var detailTrailerDelay by mutableStateOf(4)
    /** Trailers with sound. */
    var trailerSound by mutableStateOf(false)
    /** Trailers in up to 4K. */
    var trailerBest by mutableStateOf(true)
    var trailerQuality by mutableStateOf(2)
    /** Pure black pages (OLED TVs). */
    var trueBlack by mutableStateOf(false)
    /** Title lettering: 0 cinematic (Cinzel), 1 clean modern, 2 bold condensed. */
    var titleFont by mutableStateOf(0)
    /** Cards: 0 rounded, 1 square, 2 rounded with a thin border. */
    var cardStyle by mutableStateOf(0)
    /** Names under posters in rows. */
    var cardTitles by mutableStateOf(false)
    /** Space between posters in rows: 0 tight, 1 normal, 2 roomy, 3 wide (Settings, Home). */
    var cardGap by mutableStateOf(1)
    /** That space for a row of [size] cards (small cards get a little less). */
    fun rowGap(size: Int): androidx.compose.ui.unit.Dp =
        (listOf(7, 12, 18, 26)[cardGap.coerceIn(0, 3)] - if (size == 0) 2 else 0).dp
    /** The page's colour glow: 0 subtle, 1 normal, 2 vivid. */
    var glowLevel by mutableStateOf(1)
    /** A soft, still gloss over the top half of cards, like light on glass. */
    var gloss by mutableStateOf(true)
    /** Gloss style: 0 soft, 1 glass edge, 2 sheen (a streak of light sweeps across the card you land on). */
    var glossStyle by mutableStateOf(0)
    /** Gloss strength: 0 subtle, 1 normal, 2 strong. */
    var glossStrength by mutableStateOf(1)
    /** The focused card rises with a soft shadow under it. */
    var lift by mutableStateOf(true)
    /** The other cards dim a little while you're on one. */
    var spotlight by mutableStateOf(false)
    /** How much the focused card grows: 0 none, 1 small, 2 large. */
    var zoom by mutableStateOf(0)
    /** A faint, still film grain over cards. */
    var grain by mutableStateOf(false)
    /** Plain posters for every IMDb title (not add-ons' own, which can carry ratings or labels). */
    var cleanPosters by mutableStateOf(true)
    /** Poster link with {imdb_id} in it (see PosterPattern), or empty when off. Wins over [cleanPosters]. */
    var posterPattern by mutableStateOf("")

    /** The gloss multiplier for [glossStrength]. */
    val glossAmount: Float get() = when (glossStrength) { 0 -> 0.55f; 2 -> 1.65f; else -> 1f }

    /** How big the focused card grows, from [zoom]. */
    val zoomScale: Float get() = when (zoom) { 1 -> 1.04f; 2 -> 1.08f; else -> 1f }
}

/** Which card has focus (any token), for Spotlight: the others dim while one is focused. */
object CardSpot {
    var owner by mutableStateOf<Any?>(null)

    /** True while some card has focus (changes only when going to or from cards, not between them). */
    val any = androidx.compose.runtime.derivedStateOf { owner != null }
}

/**
 * Gloss: a faint light from the top left, strongest at the top edge and gone by the middle, plus
 * a hairline of light along the top edge. Still (no animation), so it costs nothing to scroll.
 * [style] 1 (glass edge): a brighter rim along the top and a thin band of light under it instead;
 * 2 (sheen): a lighter soft gloss, the sweep itself is [drawSheen].
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGloss(corner: Float, strength: Float, style: Int = 0) {
    val w = size.width
    val h = size.height
    val r = androidx.compose.ui.geometry.CornerRadius(corner)
    if (style == 1) {
        // Glass edge: a thin bright band at the very top, a faint one down the left, and a crisp rim.
        drawRoundRect(
            Brush.verticalGradient(0f to Color.White.copy(alpha = 0.16f * strength), 0.07f to Color.White.copy(alpha = 0.05f * strength), 0.16f to Color.Transparent, endY = h),
            cornerRadius = r,
        )
        drawRoundRect(
            Brush.horizontalGradient(0f to Color.White.copy(alpha = 0.07f * strength), 0.06f to Color.Transparent, endX = w),
            cornerRadius = r,
        )
        drawRoundRect(
            Brush.verticalGradient(0f to Color.White.copy(alpha = 0.42f * strength), 0.1f to Color.White.copy(alpha = 0.06f * strength), 1f to Color.Transparent, endY = h),
            cornerRadius = r,
            style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
        )
        return
    }
    if (style == 2) {
        drawGloss(corner, strength * 0.6f, 0)
        return
    }
    drawRoundRect(
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.11f * strength),
            0.45f to Color.White.copy(alpha = 0.035f * strength),
            1f to Color.Transparent,
            start = Offset(0f, 0f),
            end = Offset(w * 0.55f, h * 0.55f),
        ),
        size = androidx.compose.ui.geometry.Size(w, h * 0.55f),
        cornerRadius = r,
    )
    drawRoundRect(
        Brush.verticalGradient(0f to Color.White.copy(alpha = 0.22f * strength), 0.12f to Color.Transparent, endY = h),
        cornerRadius = r,
        style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
    )
}

/**
 * Sheen: a soft diagonal streak of light crossing the card once as you land on it ([t] 0 to 1).
 * Drawn only while it moves.
 */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSheen(corner: Float, t: Float, strength: Float) {
    if (t <= 0.001f || t >= 0.999f) return
    val w = size.width
    val h = size.height
    val at = -0.35f + 1.7f * t
    val band = 0.16f
    drawRoundRect(
        Brush.linearGradient(
            0f to Color.Transparent,
            0.5f to Color.White.copy(alpha = (0.26f * strength).coerceAtMost(0.5f)),
            1f to Color.Transparent,
            start = Offset(w * (at - band), h * (at - band)),
            end = Offset(w * (at + band), h * (at + band)),
        ),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner),
    )
}

/** One small tile of still grain, repeated over every card (made once). */
private val grainBrush: Brush by lazy {
    val n = 96
    val rnd = java.util.Random(7)
    val px = IntArray(n * n) {
        val v = rnd.nextInt(256)
        val a = 10 + rnd.nextInt(26)
        android.graphics.Color.argb(a, v, v, v)
    }
    val bmp = android.graphics.Bitmap.createBitmap(px, n, n, android.graphics.Bitmap.Config.ARGB_8888)
    androidx.compose.ui.graphics.ShaderBrush(
        androidx.compose.ui.graphics.ImageShader(bmp.asImageBitmap(), androidx.compose.ui.graphics.TileMode.Repeated, androidx.compose.ui.graphics.TileMode.Repeated),
    )
}

/** Film grain: a faint, still speckle over the picture, like a print. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawGrain(corner: Float) {
    drawRoundRect(grainBrush, cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner))
}

/** How much the page glow shows, from the Glow setting. */
val glowFactor: Float get() = when (FocusStyle.glowLevel) { 0 -> 0.55f; 2 -> 1.7f; 3 -> 0f; 4 -> 2.8f; else -> 1f }

private val liftPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
private var liftBlur: android.graphics.BlurMaskFilter? = null

/** A soft shadow under a lifted card. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawLiftShadow(corner: Float, alpha: Float) {
    if (alpha <= 0.01f) return
    // Drops further as the card rises (the card itself moves up 4dp), so it reads as lifting off.
    val drop = (6f + 8f * alpha).dp.toPx()
    if (android.os.Build.VERSION.SDK_INT >= 28) {
        if (liftBlur == null) liftBlur = android.graphics.BlurMaskFilter(16.dp.toPx(), android.graphics.BlurMaskFilter.Blur.NORMAL)
        liftPaint.maskFilter = liftBlur
        liftPaint.color = Color.Black.copy(alpha = 0.55f * alpha).toArgb()
        drawIntoCanvas { c ->
            c.nativeCanvas.drawRoundRect(size.width * 0.06f, drop, size.width * 0.94f, size.height + drop, corner, corner, liftPaint)
        }
    } else {
        drawRoundRect(Color.Black.copy(alpha = 0.3f * alpha), topLeft = Offset(size.width * 0.05f, drop), size = androidx.compose.ui.geometry.Size(size.width * 0.9f, size.height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner))
    }
}

/** One shared, slow pulse (0..1) for the focus glow, so cards don't each run an animation. */
val LocalFocusPulse = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.State<Float>> {
    androidx.compose.runtime.mutableFloatStateOf(0.5f)
}

/** The theme-coloured ring around a focused card, with an optional soft pulsing glow outside it. */
private val glowPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
private var glowBlur: android.graphics.BlurMaskFilter? = null
private var glowBlurRadius = 0f
private data class GlowKey(val corner: Int, val color: Int, val radius: Int)
private val glowCache = LinkedHashMap<GlowKey, android.graphics.Bitmap>()
private val glowDrawPaint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)

/** A soft, smooth halo in the theme colour behind the focused card, gently pulsing. */
fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFocusGlow(corner: Float, pulse: Float, alpha: Float = 1f) {
    if (!FocusStyle.glow || FocusStyle.lite) return
    val a = alpha * (0.42f + 0.30f * pulse)
    if (android.os.Build.VERSION.SDK_INT >= 28) {
        // One blurred shape: no steps or bands.
        val r = 13.dp.toPx()
        if (glowBlur == null || glowBlurRadius != r) {
            glowBlur = android.graphics.BlurMaskFilter(r, android.graphics.BlurMaskFilter.Blur.NORMAL)
            glowBlurRadius = r
        }
        val g = 1.dp.toPx()
        // The blurred halo is drawn once (per corner size and colour) as a small stretchable picture:
        // its corners are copied as they are and its edges stretched to fit any card, so no blur is
        // worked out while you move around; only its strength changes as it pulses.
        // Cinema's glow is its outline's colour (the one you picked).
        val color = (if (LookState.look == Look.Cinema) LookState.Gold else ZappColors.palette.ring ?: androidx.compose.ui.graphics.lerp(ZappColors.Brand1, ZappColors.Brand2, 0.35f)).toArgb()
        val pad = (r * 3f + g).toInt()
        val cut = pad + corner.toInt() + 2
        if (size.width + 2 * pad < 2 * cut + 2 || size.height + 2 * pad < 2 * cut + 2) {
            // Too small to stretch: drawn directly, as before.
            glowPaint.maskFilter = glowBlur
            glowPaint.color = androidx.compose.ui.graphics.Color(color).copy(alpha = a).toArgb()
            drawIntoCanvas { c -> c.nativeCanvas.drawRoundRect(-g, -g, size.width + g, size.height + g, corner + g, corner + g, glowPaint) }
            return
        }
        val key = GlowKey(corner.toInt(), color, r.toInt())
        val bmp = glowCache.getOrPut(key) {
            if (glowCache.size > 12) glowCache.remove(glowCache.keys.first())?.recycle()
            val side = cut * 2 + 2
            android.graphics.Bitmap.createBitmap(side, side, android.graphics.Bitmap.Config.ARGB_8888).also { bm ->
                glowPaint.maskFilter = glowBlur
                glowPaint.color = color
                android.graphics.Canvas(bm).drawRoundRect(pad - g, pad - g, side - pad + g, side - pad + g, corner + g, corner + g, glowPaint)
            }
        }
        glowDrawPaint.alpha = (a.coerceIn(0f, 1f) * 255).toInt()
        val side = bmp.width
        val sx = intArrayOf(0, cut, side - cut, side)
        val dl = -pad.toFloat()
        val dr = size.width + pad
        val dt = -pad.toFloat()
        val db = size.height + pad
        val dx = floatArrayOf(dl, dl + cut, dr - cut, dr)
        val dy = floatArrayOf(dt, dt + cut, db - cut, db)
        val src = android.graphics.Rect()
        val dst = android.graphics.RectF()
        drawIntoCanvas { c ->
            for (i in 0..2) for (j in 0..2) {
                src.set(sx[i], sx[j], sx[i + 1], sx[j + 1])
                dst.set(dx[i], dy[j], dx[i + 1], dy[j + 1])
                c.nativeCanvas.drawBitmap(bmp, src, dst, glowDrawPaint)
            }
        }
    } else {
        // Older Android: many fine steps, which read as smooth.
        val spread = 12.dp.toPx()
        val steps = 16
        for (i in 1..steps) {
            val grow = spread * i / steps
            drawRoundRect(
                color = (if (LookState.look == Look.Cinema) LookState.Gold else ZappColors.palette.ring ?: ZappColors.Brand1).copy(alpha = a * 0.22f * (1f - i / (steps + 1f))),
                topLeft = Offset(-grow, -grow),
                size = androidx.compose.ui.geometry.Size(size.width + grow * 2, size.height + grow * 2),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner + grow),
                style = androidx.compose.ui.graphics.drawscope.Stroke(spread / steps + 0.6f),
            )
        }
    }
}

/** A different colour for the focus ring inside one part of a page (the seasonal row's gold). */
val LocalRingTint = androidx.compose.runtime.compositionLocalOf<Color?> { null }

fun androidx.compose.ui.graphics.drawscope.DrawScope.drawFocusRing(corner: Float, pulse: Float, alpha: Float = 1f, tint: Color? = null) {
    val stroke = FocusStyle.ringWidth.dp.toPx()
    // The Look's own outline colour (gold, white, the title's colour), unless something else asked for one.
    val t = tint ?: LookState.ringColor()
    drawRoundRect(
        brush = Brush.linearGradient(if (t != null) listOf(t.compositeOverWhite(), t) else ZappColors.palette.ring?.let { listOf(it, it) } ?: listOf(ZappColors.Focus, ZappColors.Brand2.copy(alpha = 0.9f).compositeOverWhite())),
        topLeft = Offset(stroke / 2, stroke / 2),
        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius((corner - stroke / 2).coerceAtLeast(0f)),
        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke),
        alpha = alpha,
    )
}

private fun Color.compositeOverWhite(): Color = androidx.compose.ui.graphics.lerp(this, Color.White, 0.35f)

enum class ButtonStyle { Primary, Secondary, Quiet, Danger }

@Composable
fun ZButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: ButtonStyle = ButtonStyle.Secondary,
    focusRequester: FocusRequester? = null,
    onFocusChange: (Boolean) -> Unit = {},
    onLongClick: (() -> Unit)? = null,
) {
    // Minimal: primary is a soft filled pill, others a hairline outline; focus turns any of them white.
    // Cinema outlines in gold with spaced capitals, Bold streaming fills (red for the main one).
    val look = LookState.look
    val pill = remember(look) { lookShape(RoundedCornerShape(50)) }
    var isFocused by remember { mutableStateOf(false) }
    FocusSurface(
        onClick = onClick,
        onLongClick = onLongClick,
        // Always the same modifiers (only the colour changes), so focus is never lost by rebuilding them.
        modifier = modifier.border(
            1.dp,
            if (!isFocused && style != ButtonStyle.Primary && style != ButtonStyle.Quiet) (if (look == Look.Cinema) LookState.Gold.copy(alpha = 0.5f) else Color(0x2EFFFFFF)) else Color.Transparent,
            pill,
        ),
        focusRequester = focusRequester,
        onFocusChange = {
            isFocused = it
            onFocusChange(it)
        },
        shape = RoundedCornerShape(50),
        focusScale = 1.03f,
        restColor = when (style) {
            ButtonStyle.Primary -> when (look) { Look.Bold -> ZappColors.Brand1; Look.Cinema -> LookState.Gold.copy(alpha = 0.2f); else -> Color(0x2EFFFFFF) }
            ButtonStyle.Secondary -> if (look == Look.Bold) Color(0x2EFFFFFF) else Color.Transparent
            else -> Color.Transparent
        },
    ) { focused ->
        val color = when {
            focused && style == ButtonStyle.Danger -> Color(0xFFD6243F)
            focused -> ZappColors.OnFocus
            style == ButtonStyle.Quiet -> ZappColors.Dim
            else -> ZappColors.Text
        }
        // A symbol at the start ("▶  Play") is drawn as an icon in front of the words.
        val lead = text.substringBefore("  ", "").takeIf { it.isNotEmpty() }?.let { actFor(it) }
        val words = if (lead != null) text.substringAfter("  ").trimStart() else text
        Row(
            if (look == Look.Cinema) Modifier.padding(horizontal = 13.dp, vertical = 6.dp) else Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (lead != null) {
                ActIcon(lead, color, 13.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = if (look == Look.Cinema) words.uppercase() else words,
                color = color,
                fontSize = if (look == Look.Cinema) TextSize.Label else TextSize.Small,
                fontWeight = if (look == Look.Bold) FontWeight.Bold else FontWeight.Medium,
                letterSpacing = if (look == Look.Cinema) 1.0.sp else 0.1.sp,
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------------------- brand + glyphs

@Composable
fun StarGlyph(color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2f
        val cx = this.size.width / 2f
        val cy = this.size.height / 2f
        val path = Path()
        for (i in 0 until 10) {
            val radius = if (i % 2 == 0) r else r * 0.45f
            val angle = Math.toRadians(-90.0 + i * 36.0)
            val x = cx + (radius * Math.cos(angle)).toFloat()
            val y = cy + (radius * Math.sin(angle)).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        drawPath(path, color)
    }
}

@Composable
fun ChevronGlyph(color: Color, size: Dp, down: Boolean = true) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            if (down) {
                moveTo(w * 0.2f, h * 0.35f)
                lineTo(w * 0.5f, h * 0.65f)
                lineTo(w * 0.8f, h * 0.35f)
            } else {
                moveTo(w * 0.35f, h * 0.2f)
                lineTo(w * 0.65f, h * 0.5f)
                lineTo(w * 0.35f, h * 0.8f)
            }
        }
        drawPath(
            path,
            color,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = w * 0.12f),
        )
    }
}

@Composable
fun LiveDot(size: Dp = 6.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(ZappColors.Live),
    )
}

@Composable
fun LivePill() {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(ZappColors.Live)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Live", color = Color.White, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold)
    }
}

/** Rounded logo tile; shows the first letter until (or unless) the logo loads. */
@Composable
fun LogoTile(
    url: String?,
    fallback: String,
    size: Dp,
    modifier: Modifier = Modifier,
    onLight: Boolean = false,
    /** Long lists: the logo is simply there once it's loaded, without fading in. */
    quick: Boolean = false,
) {
    // In a long list the letter is only for channels whose logo isn't there or won't load: showing it until each one
    // had, every new list wrote and then wiped a dozen letters.
    var loaded by remember(url) { mutableStateOf(quick && !url.isNullOrBlank()) }
    val context = LocalContext.current
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(size * 0.24f))
            .background(if (onLight) Color(0xFFE2E7F2) else ZappColors.Glass),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Text(
                text = fallback.trim().take(1).uppercase(),
                color = if (onLight) ZappColors.OnFocusDim else ZappColors.Faint,
                fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * 0.4f).sp,
            )
        }
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = if (quick) remember(url) { coil3.request.ImageRequest.Builder(context).data(url).crossfade(false).build() } else url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                onSuccess = { if (!loaded) loaded = true },
                onError = { if (quick) loaded = false },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(size * 0.14f),
            )
        }
    }
}

/** Progress colours: the theme's gradient, or near-white for Monochrome so it stands out on video. */
fun barColors(): List<Color> =
    ZappColors.palette.bar ?: if (ZappColors.palette.id == "mono") listOf(Color(0xFFC8C8C8), Color.White) else listOf(ZappColors.Bar1, ZappColors.Bar2)

@Composable
fun ProgressLine(fraction: Float, modifier: Modifier = Modifier, track: Color = ZappColors.Line, fill: Color = Color.Unspecified, thickness: androidx.compose.ui.unit.Dp = LookState.lineThickness) {
    // No colour given: the theme's gradient, like the focus ring.
    // Drawn in one go (there's one in every row of the long lists).
    val colors = if (fill == Color.Unspecified) barColors() else null
    val part = fraction.coerceIn(0f, 1f)
    Box(
        modifier
            .height(thickness)
            .drawBehind {
                val round = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
                drawRoundRect(track, cornerRadius = round)
                val w = size.width * part
                if (w <= 0f) return@drawBehind
                val done = androidx.compose.ui.geometry.Size(w, size.height)
                if (colors != null) drawRoundRect(Brush.horizontalGradient(colors, 0f, w), size = done, cornerRadius = round)
                else drawRoundRect(fill, size = done, cornerRadius = round)
            },
    )
}

/** Remote button hint, e.g. [OK] Watch. */
@Composable
fun KeyHint(key: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .clip(RoundedCornerShape(5.dp))
                .border(1.dp, ZappColors.Line, RoundedCornerShape(5.dp))
                .padding(horizontal = 6.dp, vertical = 1.dp),
        ) {
            Text(key, color = ZappColors.Dim, fontSize = TextSize.Label, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(6.dp))
        Text(label, color = ZappColors.Faint, fontSize = TextSize.Small)
    }
}

@Composable
fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .clip(Shapes.Panel)
            .background(ZappColors.Glass)
            .border(1.dp, Color(0x0FFFFFFF), Shapes.Panel),
    ) {
        content()
    }
}

/** The page colour with the theme's glow: its first colour top left, melting into the second bottom right. */
@Composable
fun AmbientBackground() {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(ZappColors.Bg)
    }
    AmbientGlow(tint = if (FocusStyle.artGlow) ArtTint.color else null)
}

/**
 * How long the glow takes to change colour. Every frame of it draws the whole page again, so it's over with the picture's
 * own fade instead of going on for most of a second after it.
 */
internal const val GLOW_MS = 300

/** Just the glow, to lay over artwork so every screen shares the same light. */
@Composable
fun AmbientGlow(strengthIn: Float = 1f, modifier: Modifier = Modifier, tint: Color? = null) {
    if (FocusStyle.lite || (LookState.look == Look.Axon && glowFactor == 0f)) return
    // Glow colours you've chosen yourself are kept to, whatever title you're on.
    @Suppress("NAME_SHADOWING") val tint = if (ZappColors.palette.glow1 != null || ZappColors.palette.glow2 != null) null else tint
    val strength = strengthIn * glowFactor * LookState.brightness
    val c1 by animateColorAsState(tint ?: ZappColors.Glow1, tween(GLOW_MS), label = "glow1")
    val c2 by animateColorAsState(if (tint != null) androidx.compose.ui.graphics.lerp(tint, ZappColors.Brand2, 0.45f) else ZappColors.Glow2, tween(GLOW_MS), label = "glow2")
    Canvas(modifier.fillMaxSize()) {
        // Each Look has its own light; Axon keeps the two corner glows below.
        if (LookState.look != Look.Axon) {
            drawLookGlow(LookState.look, strengthIn * LookState.brightness, c1, c2)
            return@Canvas
        }
        val w = size.width
        val h = size.height
        drawRect(
            Brush.radialGradient(
                listOf(c1.copy(alpha = (if (tint != null) 0.22f else 0.16f) * strength), Color.Transparent),
                center = Offset(w * 0.05f, h * 0.02f),
                radius = w * 0.6f,
            ),
            // (Only where it shines.)
            size = Size(w * 0.65f, h),
        )
        drawRect(
            Brush.radialGradient(
                listOf(c2.copy(alpha = 0.12f * strength), Color.Transparent),
                center = Offset(w * 0.95f, h * 1.02f),
                radius = w * 0.6f,
            ),
            topLeft = Offset(w * 0.35f, 0f),
            size = Size(w * 0.65f, h),
        )
    }
}

// ---------------------------------------------------------------------------- QR code

@Composable
fun QrCode(content: String, size: Dp, modifier: Modifier = Modifier) {
    val matrix = remember(content) {
        try {
            QRCodeWriter().encode(
                content,
                BarcodeFormat.QR_CODE,
                0,
                0,
                mapOf(
                    EncodeHintType.MARGIN to 0,
                    EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                ),
            )
        } catch (e: Exception) {
            null
        }
    }
    Box(
        modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .padding(10.dp),
    ) {
        Canvas(Modifier.size(size)) {
            val m = matrix ?: return@Canvas
            val n = m.width
            val cell = this.size.minDimension / n
            for (y in 0 until n) {
                for (x in 0 until n) {
                    if (m[x, y]) {
                        drawRect(
                            color = Color(0xFF0A0E1A),
                            topLeft = Offset(x * cell, y * cell),
                            size = Size(cell + 0.6f, cell + 0.6f),
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------- text input

/**
 * Text field that works with a remote: moving onto it does NOT open the keyboard.
 * Press OK to type; Up/Down, Next or Back leave the field again.
 */
@Composable
fun TvTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    password: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    last: Boolean = false,
    focusRequester: FocusRequester? = null,
) {
    var editing by remember { mutableStateOf(false) }
    var restoreTick by remember { mutableIntStateOf(0) }
    var moveAfter by remember { mutableStateOf<FocusDirection?>(null) }
    val surfaceFocus = focusRequester ?: remember { FocusRequester() }
    val editFocus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    fun finish(direction: FocusDirection?) {
        editing = false
        moveAfter = direction
        restoreTick++
    }

    LaunchedEffect(editing) {
        if (editing) {
            editFocus.tryRequest()
            keyboard?.show()
        }
    }
    LaunchedEffect(restoreTick) {
        if (restoreTick == 0) return@LaunchedEffect
        keyboard?.hide()
        surfaceFocus.tryRequest()
        moveAfter?.let { focusManager.moveFocus(it) }
        moveAfter = null
    }
    BackHandler(enabled = editing) { finish(null) }

    Column(modifier.fillMaxWidth()) {
        Text(label, color = ZappColors.Dim, fontSize = TextSize.Small, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        if (!editing) {
            FocusSurface(
                onClick = { editing = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp),
                focusRequester = surfaceFocus,
                shape = RoundedCornerShape(11.dp),
                focusScale = 1.01f,
                restColor = ZappColors.Glass,
            ) { focused ->
                val shown = when {
                    value.isEmpty() -> placeholder
                    password -> "•".repeat(value.length.coerceAtMost(16))
                    else -> value
                }
                Text(
                    text = shown,
                    color = when {
                        focused && value.isEmpty() -> ZappColors.OnFocusDim
                        focused -> ZappColors.OnFocus
                        value.isEmpty() -> ZappColors.Faint
                        else -> ZappColors.Text
                    },
                    fontSize = TextSize.Body,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(horizontal = 14.dp),
                )
            }
        } else {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(ZappColors.PanelHigh)
                    .border(1.5.dp, ZappColors.Accent, RoundedCornerShape(11.dp))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = TextStyle(fontFamily = Inter, fontSize = TextSize.Body, color = ZappColors.Text),
                    cursorBrush = SolidColor(ZappColors.Accent),
                    visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = keyboardType,
                        imeAction = if (last) ImeAction.Done else ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { finish(FocusDirection.Down) },
                        onDone = { finish(null) },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .trackedFocusRequester(editFocus)
                        .onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionDown -> {
                                    finish(FocusDirection.Down)
                                    true
                                }
                                Key.DirectionUp -> {
                                    finish(FocusDirection.Up)
                                    true
                                }
                                else -> false
                            }
                        },
                )
            }
        }
    }
}

/**
 * Two-or-more option switch, e.g. Channels / TV guide / Sports. One highlight glides to whichever
 * tab has focus (and rests on the chosen one when focus is elsewhere), filling the tab edge to
 * edge in the Look's own corners, so the track and the highlight always match.
 */
@Composable
fun Segmented(
    options: List<Pair<String, String>>,
    value: String,
    /** Room at each side of a label; less where there are many. */
    side: androidx.compose.ui.unit.Dp = 20.dp,
    /** The chosen one, for going up to it. */
    chosenFocus: FocusRequester? = null,
    onChange: (String) -> Unit,
) {
    val shape = remember(LookState.look) { lookShape(RoundedCornerShape(50)) }
    val rects = remember { androidx.compose.runtime.mutableStateMapOf<String, androidx.compose.ui.geometry.Rect>() }
    // Focus anywhere in the row (steady while it moves between tabs), and the tab it was last on.
    var inside by remember { mutableStateOf(false) }
    var lastFocused by remember { mutableStateOf(value) }
    val target = rects[if (inside) lastFocused else value]
    // The first time it appears it just sits there; only later moves glide.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(target != null) {
        if (target != null) {
            delay(80)
            settled = true
        }
    }
    val glide: androidx.compose.animation.core.AnimationSpec<Float> =
        if (settled) tween(190, easing = androidx.compose.animation.core.FastOutSlowInEasing) else androidx.compose.animation.core.snap()
    val left by animateFloatAsState(target?.left ?: 0f, glide, label = "tabL")
    val right by animateFloatAsState(target?.right ?: 0f, glide, label = "tabR")
    val fill by animateColorAsState(if (inside) ZappColors.Focus else ZappColors.GlassHigh, tween(130), label = "tabFill")
    Box(
        Modifier
            .clip(shape)
            .background(ZappColors.Glass)
            .padding(4.dp),
    ) {
        Row(
            Modifier
                .onFocusChanged { inside = it.hasFocus }
                .drawBehind {
                    val t = target ?: return@drawBehind
                    val w = right - left
                    if (w <= 0f) return@drawBehind
                    // The Look's corners: a full pill, or squarer as the Look asks.
                    val r = (minOf(w, t.height) / 2f * LookState.corners).coerceAtMost(minOf(w, t.height) / 2f)
                    drawRoundRect(fill, Offset(left, t.top), Size(w, t.height), CornerRadius(r))
                },
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            options.forEach { (key, label) ->
                val here = inside && lastFocused == key
                val textColor by animateColorAsState(
                    when {
                        here -> ZappColors.OnFocus
                        key == value -> ZappColors.Text
                        else -> ZappColors.Dim
                    },
                    tween(150),
                    label = "tabText",
                )
                FocusSurface(
                    onClick = { onChange(key) },
                    modifier = Modifier.onGloballyPositioned { c ->
                        val p = c.positionInParent()
                        val r = androidx.compose.ui.geometry.Rect(p.x, p.y, p.x + c.size.width, p.y + c.size.height)
                        if (rects[key] != r) rects[key] = r
                    },
                    selected = key == value,
                    focusRequester = if (key == value) chosenFocus else null,
                    onFocusChange = { if (it) lastFocused = key },
                    shape = shape,
                    // The glide is the highlight, so the tab itself neither fills nor grows.
                    focusScale = 1f,
                    selectedColor = Color.Transparent,
                    focusColor = Color.Transparent,
                ) {
                    Text(
                        text = label,
                        color = textColor,
                        fontSize = TextSize.Body,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = side, vertical = 9.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun ErrorBanner(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x24FF4F6A))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(text, color = ZappColors.Error, fontSize = TextSize.Body)
    }
}

// ---------------------------------------------------------------------------- overlays

/** Blocks the remote while something is downloading. */
@Composable
fun BusyOverlay(message: String) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.tryRequest() }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ZappColors.Scrim)
            .onKeyEvent { it.key != Key.Back }
            .trackedFocusRequester(focusRequester)
            .focusable(),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .clip(Shapes.Panel)
                .background(ZappColors.Panel)
                .padding(horizontal = 26.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(color = ZappColors.Accent, strokeWidth = 3.dp, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
            Text(message, color = ZappColors.Text, fontSize = TextSize.Heading)
        }
    }
}

data class ToastMessage(val text: String, val id: Long, val durationMs: Long = 2600)

@Composable
fun ToastHost(message: ToastMessage?, modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf<ToastMessage?>(null) }
    var visibleId by remember { mutableLongStateOf(-1L) }
    LaunchedEffect(message?.id) {
        val m = message
        if (m == null) {
            // Taken back before its time was up.
            visibleId = -1L
            return@LaunchedEffect
        }
        shown = m
        visibleId = m.id
        delay(m.durationMs)
        if (visibleId == m.id) visibleId = -1L
    }
    AnimatedVisibility(
        visible = shown != null && visibleId == shown?.id,
        modifier = modifier,
        enter = fadeIn(tween(130)) + slideInVertically(tween(130)) { it / 2 },
        exit = fadeOut(tween(100)),
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(ZappColors.Focus)
                .padding(horizontal = 18.dp, vertical = 9.dp),
        ) {
            Text(shown?.text.orEmpty(), color = ZappColors.OnFocus, fontSize = TextSize.Body, fontWeight = FontWeight.Medium)
        }
    }
}
