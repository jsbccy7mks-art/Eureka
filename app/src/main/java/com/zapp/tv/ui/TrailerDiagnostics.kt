@file:OptIn(UnstableApi::class)

package com.zapp.tv.ui

import android.content.Context
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.zapp.tv.data.YtSource
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * The trailer diagnostics panel (Settings, Appearance, Motion and sound): what the trailer player is
 * really doing, read from the player itself, so a lag can be told apart (a slow download, a software
 * decoder, a picture bigger than the box can show, dropped frames). Off unless switched on.
 */
object TrailerDiagnostics {
    private val on = mutableStateOf(false)

    /** Set from Settings. */
    var enabled: Boolean
        get() = on.value
        set(value) {
            on.value = value
            if (!value) rows = emptyList()
        }

    /** The trailer the panel is about: whichever started last. */
    @Volatile private var owner: Any? = null

    var rows by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set

    fun claim(who: Any) {
        owner = who
    }

    fun publish(who: Any, list: List<Pair<String, String>>) {
        if (owner === who) rows = list
    }

    fun release(who: Any) {
        if (owner === who) {
            owner = null
            rows = emptyList()
        }
    }
}

/** What one trailer player has been through (read by the panel). */
internal class TrailerStats(val source: YtSource) {
    private val startedAt = SystemClock.elapsedRealtime()
    @Volatile var firstFrameMs = -1L
    @Volatile var rebuffers = 0
    @Volatile var decoder: String? = null
    @Volatile var downloadBps = 0L
    private var wasReady = false
    private var refilling = false

    fun renderedFirstFrame() {
        if (firstFrameMs < 0) firstFrameMs = SystemClock.elapsedRealtime() - startedAt
    }

    /** A jump (the start point, or a loop) makes the player refill: that isn't running dry. */
    fun jumped() {
        refilling = true
    }

    fun state(state: Int) {
        when (state) {
            Player.STATE_READY -> {
                wasReady = true
                refilling = false
            }
            Player.STATE_BUFFERING -> if (wasReady && !refilling) rebuffers++
        }
    }

    fun analytics(): AnalyticsListener = object : AnalyticsListener {
        override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
            decoder = decoderName
        }

        override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
            downloadBps = bitrateEstimate
        }
    }
}

/** Reads the player twice a second for the panel, while this trailer is the one it follows. */
internal suspend fun diagnoseTrailer(context: Context, player: ExoPlayer, stats: TrailerStats) {
    TrailerDiagnostics.claim(player)
    try {
        while (true) {
            if (TrailerDiagnostics.enabled) {
                runCatching { trailerRows(context, player, stats) }.getOrNull()?.let { TrailerDiagnostics.publish(player, it) }
            }
            delay(500)
        }
    } finally {
        TrailerDiagnostics.release(player)
    }
}

private fun mbps(bps: Long) = String.format(Locale.UK, "%.1f Mbps", bps / 1_000_000.0)

private fun codecLabel(mime: String?, codecs: String?): String {
    val name = when {
        mime == null -> "unknown"
        mime.contains("avc") -> "H.264"
        mime.contains("vp9") -> "VP9"
        mime.contains("av01") -> "AV1"
        mime.contains("hevc") -> "HEVC"
        else -> mime.removePrefix("video/")
    }
    return if (codecs.isNullOrBlank()) name else "$name ($codecs)"
}

private fun trailerRows(context: Context, player: ExoPlayer, stats: TrailerStats): List<Pair<String, String>> {
    val s = stats.source
    val rows = ArrayList<Pair<String, String>>()
    rows.add("Provider" to if (s.via == "IMDb") "IMDb" else if (s.via.isBlank()) "A video file, as it is" else "YouTube (${s.via})")
    rows.add(
        "Method" to when {
            s.hls -> "HLS (the player picks a variant)"
            s.via == "IMDb" -> "IMDb's own file"
            s.audio != null -> "Native: separate video and audio"
            else -> "Native: one file"
        },
    )
    rows.add("Limit" to "up to ${trailerHeightCap()}p (Settings)" + if (TrailerDevice.small) ", small box" else "")
    val v = player.videoFormat
    if (v != null && v.width > 0 && v.height > 0) {
        rows.add("Resolution" to "${v.width} × ${v.height}")
        rows.add("Stream bitrate" to if (v.bitrate > 0) mbps(v.bitrate.toLong()) else "not stated")
        rows.add("Codec" to codecLabel(v.sampleMimeType, v.codecs))
        rows.add("Frame rate" to if (v.frameRate > 0) String.format(Locale.UK, "%.2f fps", v.frameRate) else "not stated")
    } else {
        rows.add("Resolution" to "waiting for the picture")
    }
    val decoder = stats.decoder
    rows.add(
        "Decoder" to when {
            decoder == null -> "not started"
            decoder.startsWith("OMX.google.") || decoder.startsWith("c2.android.") -> "$decoder (software)"
            else -> decoder
        },
    )
    val refresh = runCatching {
        (context.getSystemService(Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager)
            .getDisplay(android.view.Display.DEFAULT_DISPLAY)?.refreshRate
    }.getOrNull()
    rows.add("Display" to if (refresh != null) String.format(Locale.UK, "%.2f Hz", refresh) else "unknown")
    player.videoDecoderCounters?.let {
        it.ensureUpdated()
        rows.add("Dropped frames" to "${it.droppedBufferCount} (of ${it.renderedOutputBufferCount + it.droppedBufferCount})")
    }
    rows.add("Buffered" to String.format(Locale.UK, "%.1f s", player.totalBufferedDuration / 1000.0))
    rows.add("Download speed" to if (stats.downloadBps > 0) mbps(stats.downloadBps) else "not measured yet")
    rows.add("Rebuffers" to stats.rebuffers.toString())
    rows.add("First frame" to if (stats.firstFrameMs >= 0) String.format(Locale.UK, "%.1f s after start", stats.firstFrameMs / 1000.0) else "not yet")
    return rows
}

/** The web player has no numbers to read; the panel says so (and why it can look soft). */
@Composable
internal fun WebTrailerDiagnostics() {
    val token = remember { Any() }
    DisposableEffect(token) {
        TrailerDiagnostics.claim(token)
        TrailerDiagnostics.publish(
            token,
            listOf(
                "Provider" to "YouTube (web player)",
                "Method" to "WebView",
                "Picture" to "chosen by YouTube; the app can't force HD or 4K here",
            ),
        )
        onDispose { TrailerDiagnostics.release(token) }
    }
}

/** Android's own count of the frames the screen drew in the last second, and how many were late. */
@Composable
private fun screenFrames(): String {
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity ?: return "unknown"
    var line by remember { mutableStateOf("measuring") }
    DisposableEffect(activity) {
        val thread = android.os.HandlerThread("trailer-frames").apply { start() }
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        @Suppress("DEPRECATION")
        val hz = activity.windowManager.defaultDisplay.refreshRate.takeIf { it > 1f } ?: 60f
        val budget = (1_000_000_000L / hz).toLong()
        var frames = 0
        var late = 0
        var worst = 0L
        var since = 0L
        val listener = android.view.Window.OnFrameMetricsAvailableListener { _, m, _ ->
            val took = m.getMetric(android.view.FrameMetrics.TOTAL_DURATION)
            val now = System.nanoTime()
            if (since == 0L) since = now
            frames++
            if (took > budget * 3 / 2) late++
            if (took > worst) worst = took
            if (now - since >= 1_000_000_000L) {
                val text = "$frames a second, $late late (slowest ${worst / 1_000_000} ms)"
                main.post { line = text }
                frames = 0
                late = 0
                worst = 0L
                since = 0L
            }
        }
        activity.window.addOnFrameMetricsAvailableListener(listener, android.os.Handler(thread.looper))
        onDispose {
            runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) }
            thread.quitSafely()
        }
    }
    return line
}

/** The panel itself: small, over everything, never takes focus. */
@Composable
fun TrailerDiagnosticsOverlay(modifier: Modifier = Modifier) {
    val rows = TrailerDiagnostics.rows
    if (!TrailerDiagnostics.enabled || rows.isEmpty()) return
    val frames = screenFrames()
    Column(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xD9000000))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text("Trailer", color = Color(0xFF8FB4FF), fontSize = 12.sp)
        (rows + ("Screen frames" to frames)).forEach { (label, value) ->
            Row {
                Text(label, color = Color(0xFF9AA4B2), fontSize = 12.sp, modifier = Modifier.width(112.dp))
                Text(value, color = Color.White, fontSize = 12.sp)
            }
        }
    }
}
