package com.zapp.tv.ui

import android.view.Choreographer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Whether you're moving around right now. While you are, the things that animate on their own
 * (the slow zoom on artwork, the glow's pulse) hold still, so the box spends every frame on
 * scrolling; they carry on once you rest. Holding a direction also scrolls with a quicker,
 * even glide.
 */
object Motion {
    var moving by mutableStateOf(false)
        private set
    var held by mutableStateOf(false)
        private set
    @Volatile private var lastKey = 0L

    fun onArrow(down: Boolean, repeat: Int) {
        if (down) {
            lastKey = System.currentTimeMillis()
            if (!moving) moving = true
            val h = repeat > 0
            if (held != h) held = h
        } else if (held) {
            held = false
        }
    }

    /** Run once (from the root): settles back to "resting" a moment after the last press. */
    suspend fun settle() {
        while (true) {
            delay(150)
            if (moving && !held && System.currentTimeMillis() - lastKey > 900) moving = false
        }
    }
}

/**
 * Where the time goes, from Android's own timings of each frame: Axon's part (working out what's on the page), handing it
 * over, and the graphics chip's part. Averages of the last second's frames, in milliseconds.
 */
private class FrameTimes(private val window: android.view.Window) : android.view.Window.OnFrameMetricsAvailableListener {
    private val thread = android.os.HandlerThread("frame times").apply { start() }
    private val sums = LongArray(3)
    private var n = 0

    init {
        runCatching { window.addOnFrameMetricsAvailableListener(this, android.os.Handler(thread.looper)) }
    }

    override fun onFrameMetricsAvailable(w: android.view.Window, m: android.view.FrameMetrics, dropped: Int) {
        fun of(vararg ids: Int) = ids.sumOf { m.getMetric(it).coerceAtLeast(0L) }
        synchronized(sums) {
            sums[0] += of(android.view.FrameMetrics.INPUT_HANDLING_DURATION, android.view.FrameMetrics.ANIMATION_DURATION, android.view.FrameMetrics.LAYOUT_MEASURE_DURATION, android.view.FrameMetrics.DRAW_DURATION)
            sums[1] += of(android.view.FrameMetrics.SYNC_DURATION, android.view.FrameMetrics.COMMAND_ISSUE_DURATION, android.view.FrameMetrics.SWAP_BUFFERS_DURATION)
            if (android.os.Build.VERSION.SDK_INT >= 31) sums[2] += of(android.view.FrameMetrics.GPU_DURATION)
            n++
        }
    }

    /** What the frames since last time took, or null when there were hardly any. */
    fun take(): String? = synchronized(sums) {
        val text = if (n < 3) null else sums.map { (it / n + 500_000L) / 1_000_000L }.let { (app, hand, gpu) -> "app $app  ·  draw $hand  ·  chip $gpu ms" }
        sums.fill(0L)
        n = 0
        text
    }

    fun stop() {
        runCatching { window.removeOnFrameMetricsAvailableListener(this) }
        thread.quitSafely()
    }
}

/** A small counter in the corner (Settings, System): frames per second, slow frames, and what the time went on. */
@Composable
fun FrameCounter(modifier: Modifier = Modifier) {
    val window = (androidx.compose.ui.platform.LocalContext.current as? android.app.Activity)?.window
    var times by remember { mutableStateOf<String?>(null) }
    var fps by remember { mutableIntStateOf(0) }
    var slow by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val measured = window?.let { FrameTimes(it) }
        val ch = Choreographer.getInstance()
        var frames = 0
        var slowNow = 0
        var windowStart = 0L
        var last = 0L
        var active = true
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(t: Long) {
                if (!active) return
                if (last != 0L && t - last > 34_000_000L) slowNow++
                last = t
                if (windowStart == 0L) windowStart = t
                frames++
                if (t - windowStart >= 1_000_000_000L) {
                    fps = frames
                    slow = slowNow
                    measured?.take()?.let { times = it }
                    frames = 0
                    slowNow = 0
                    windowStart = t
                }
                ch.postFrameCallback(this)
            }
        }
        ch.postFrameCallback(cb)
        onDispose {
            active = false
            measured?.stop()
        }
    }
    Text(
        "$fps fps  ·  $slow slow" + (times?.let { "  ·  $it" } ?: ""),
        color = when {
            slow == 0 -> Color(0xFF7EE2A8)
            slow < 4 -> Color(0xFFFFC94A)
            else -> Color(0xFFFF8A8A)
        },
        fontSize = TextSize.Small,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

/**
 * A trailer is on screen. The decorations that redraw the page many times a second (artwork's slow
 * zoom, the pulsing highlight, snow) hold still meanwhile: together with a video they were more than a
 * TV box could draw in time, and the trailer stuttered though not one frame was late from the decoder.
 */
object TrailerMotion {
    private var count by mutableIntStateOf(0)
    val on: Boolean get() = count > 0

    /** Call while a trailer is showing; it lets go by itself when this leaves the page. */
    @Composable
    fun Hold() {
        DisposableEffect(Unit) {
            count++
            onDispose { count-- }
        }
    }
}

/**
 * Set by the page to learn when a trailer completely covers the artwork behind it (faded right in),
 * so the artwork needn't be drawn. Cleared the moment that player goes away.
 */
val LocalTrailerCover = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.runtime.MutableState<Boolean>?> { null }
