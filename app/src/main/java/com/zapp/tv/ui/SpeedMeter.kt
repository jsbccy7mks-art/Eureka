package com.zapp.tv.ui

import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * The speed meter (Settings, Appearance): frames the TV drew in the last second of movement, how many
 * took too long (each one a small stutter), and the slowest. Measured by Android as each frame is
 * drawn, so it's the real thing, not an estimate. Only counts while something is moving.
 */
@Composable
fun SpeedMeter(modifier: Modifier = Modifier) {
    val activity = LocalContext.current as? Activity ?: return
    var line by remember { mutableStateOf("Move around to measure") }
    DisposableEffect(activity) {
        val thread = HandlerThread("speed-meter").apply { start() }
        val main = Handler(Looper.getMainLooper())
        @Suppress("DEPRECATION")
        val hz = activity.windowManager.defaultDisplay.refreshRate.takeIf { it > 1f } ?: 60f
        val budget = (1_000_000_000L / hz).toLong()
        var frames = 0
        var slow = 0
        var worst = 0L
        var since = 0L
        val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
            val d = m.getMetric(FrameMetrics.TOTAL_DURATION)
            val now = System.nanoTime()
            if (since == 0L) since = now
            frames++
            if (d > budget * 3 / 2) slow++
            if (d > worst) worst = d
            if (now - since >= 1_000_000_000L) {
                val text = "$frames frames  ·  $slow slow  ·  slowest ${worst / 1_000_000} ms  (${hz.toInt()} Hz)"
                main.post { line = text }
                frames = 0
                slow = 0
                worst = 0L
                since = 0L
            }
        }
        activity.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
        onDispose {
            runCatching { activity.window.removeOnFrameMetricsAvailableListener(listener) }
            thread.quitSafely()
        }
    }
    Text(
        line,
        color = Color.White,
        fontSize = 11.sp,
        modifier = modifier
            .padding(10.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xCC000000))
            .padding(horizontal = 10.dp, vertical = 5.dp),
    )
}
