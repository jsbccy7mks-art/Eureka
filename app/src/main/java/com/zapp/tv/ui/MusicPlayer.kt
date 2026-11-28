package com.zapp.tv.ui

import android.content.Context
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import com.zapp.tv.data.MusicAddons
import com.zapp.tv.data.MusicTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Plays music from music add-ons: a queue of tracks, each asked of its add-on for an audio link
 * just before it plays. Its own player, separate from films and live TV, so it can keep going
 * while you look around the app (films and live TV pause it).
 */
@OptIn(UnstableApi::class)
class MusicPlayer(context: Context, private val scope: CoroutineScope, private val addons: MusicAddons) {
    val player: ExoPlayer = ExoPlayer.Builder(
        context,
        // FFmpeg steps in for formats the box can't decode itself (ALAC and the like).
        DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON),
    )
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
        .build()

    var queue by mutableStateOf<List<MusicTrack>>(emptyList())
        private set
    var index by mutableIntStateOf(-1)
        private set
    var playing by mutableStateOf(false)
        private set
    /** What's happening while a track is being got ready ("Finding a copy of this song…"). */
    var preparing by mutableStateOf<String?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    val current: MusicTrack? get() = queue.getOrNull(index)

    /** Called when music starts, so whatever else is playing (live TV) can stop. */
    var onStart: () -> Unit = {}

    private var job: Job? = null

    init {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) next()
            }

            override fun onPlayerError(e: PlaybackException) {
                error = "Couldn't play ${current?.title ?: "this song"}."
                // On to the next one rather than stopping the music.
                if (index < queue.size - 1) next()
            }
        })
    }

    /** Plays [list] from [start]. */
    fun play(list: List<MusicTrack>, start: Int = 0) {
        if (list.isEmpty()) return
        queue = list
        index = start.coerceIn(0, list.size - 1)
        load()
    }

    private fun load() {
        val t = current ?: return
        job?.cancel()
        error = null
        preparing = "Getting ${t.title} ready…"
        player.stop()
        onStart()
        job = scope.launch {
            try {
                val url = addons.stream(t) { msg -> preparing = msg }
                player.setMediaItem(MediaItem.fromUri(url))
                player.prepare()
                player.play()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Couldn't play this song."
            } finally {
                preparing = null
            }
        }
    }

    fun toggle() {
        if (current == null) return
        if (player.playbackState == Player.STATE_IDLE && preparing == null) {
            load()
            return
        }
        if (player.isPlaying) player.pause() else {
            onStart()
            player.play()
        }
    }

    fun pause() {
        if (player.isPlaying) player.pause()
    }

    fun next() {
        if (index < queue.size - 1) {
            index++
            load()
        } else {
            player.pause()
        }
    }

    /** Back to the start of the song, or the one before when it's only just begun. */
    fun previous() {
        if (player.currentPosition > 4_000 || index <= 0) {
            player.seekTo(0)
        } else {
            index--
            load()
        }
    }

    fun stop() {
        job?.cancel()
        player.stop()
        queue = emptyList()
        index = -1
        preparing = null
        error = null
    }

    fun release() {
        job?.cancel()
        player.release()
    }
}
