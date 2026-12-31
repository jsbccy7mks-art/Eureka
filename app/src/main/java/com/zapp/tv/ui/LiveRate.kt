package com.zapp.tv.ui

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Settings, Live TV, Match frame rate: UK channels are 25 or 50 pictures a second, which a TV at 60 Hz can't show evenly.
 * A full-screen channel puts the TV on a rate that suits it, when the one it's on doesn't. It stays there from channel to
 * channel and back in the list, so the screen doesn't blank each time, and goes back once you've left Live TV.
 */
@Composable
internal fun LiveRateMatch(vm: AppViewModel, playback: Playback, playerOpen: Boolean, inLive: Boolean, filmOn: Boolean) {
    val activity = LocalContext.current as? Activity ?: return
    val on = vm.settings.liveMatchRate
    val channel = playback.channel
    LaunchedEffect(on, playerOpen, filmOn, channel?.streamUrl) {
        if (!on || !playerOpen || filmOn || channel == null) return@LaunchedEffect
        // Not for a channel you're only passing.
        delay(500)
        // Seen before: straight away, while it's still loading.
        vm.rateOf(channel)?.let { DisplayMatch.matchLive(activity, it) }
        val fps = withTimeoutOrNull(30_000) {
            while (playback.measuredFps == null) delay(200)
            playback.measuredFps
        } ?: return@LaunchedEffect
        // An HDR picture and a new refresh rate together have left a TV on a blank screen: those channels stay as they are.
        if (playback.showsHdr) return@LaunchedEffect
        vm.sawRate(channel, fps)
        DisplayMatch.matchLive(activity, fps)
    }
    val stay = on && (playerOpen || (inLive && channel != null))
    LaunchedEffect(stay, filmOn) {
        if (stay || filmOn || !DisplayMatch.live) return@LaunchedEffect
        val sinceHdr = System.currentTimeMillis() - playback.letGoOfHdrAt
        delay(if (sinceHdr in 0..3_000) (2_000 - sinceHdr).coerceAtLeast(600) else 600)
        if (DisplayMatch.live) DisplayMatch.reset(activity)
    }
}
