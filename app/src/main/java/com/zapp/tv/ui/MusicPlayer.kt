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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Plays music from music add-ons: a queue of tracks, each asked of its add-on for an audio link
 * just before it plays. Its own player, separate from films and live TV, so it can keep going
 * while you look around the app (films and live TV pause it).
 */
@OptIn(UnstableApi::class)
class MusicPlayer(private val context: Context, private val scope: CoroutineScope, private val addons: MusicAddons) {
    private fun buildPlayer(handleFocus: Boolean): ExoPlayer = ExoPlayer.Builder(
        context,
        // FFmpeg steps in for formats the box can't decode itself (ALAC and the like).
        DefaultRenderersFactory(context).setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON),
    )
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), handleFocus)
        .build()

    /** The player with the song you hear. With crossfade on, the songs take turns between two players. */
    var player: ExoPlayer = buildPlayer(true)
        private set

    /** The other player: idle, or fading out the song that has just handed over. (It doesn't ask for audio focus: two players asking would silence each other.) */
    private var other: ExoPlayer? = null

    /** Seconds the end of a song overlaps the start of the next (0: off), asked each time; the app sets it from Settings. */
    var crossfadeSec: () -> Int = { 0 }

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
    /** Where the song is playing from and in what quality ("Cloud", "FLAC 24-bit / 96 kHz"). */
    var stream by mutableStateOf<com.zapp.tv.data.MusicStream?>(null)
        private set
    /** Now Playing is open, full screen. */
    var fullScreen by mutableStateOf(false)

    /** Now Playing shows the lyrics (remembered while the app is open). */
    var showLyrics by mutableStateOf(false)

    /** This song has already been retried from its own add-on after the first source failed. */
    private var ownTried = false

    val current: MusicTrack? get() = queue.getOrNull(index)

    /** Which screen is using this player just now (it hands the player on when a new screen takes over). */
    var owner: Any? = null

    /** Called when music starts, so whatever else is playing (live TV) can stop. */
    var onStart: () -> Unit = {}

    /** A song started playing (for Recently played). */
    var onPlayed: (MusicTrack) -> Unit = {}

    /** Songs like this one, to carry on with when the queue runs out (empty: just stop). */
    var moreLike: suspend (MusicTrack) -> List<MusicTrack> = { emptyList() }

    /** Bumped when the queue changes in place (play next, add to queue). */
    var queueTick by mutableIntStateOf(0)
        private set

    /** A radio of songs like this artist's (set by the app). */
    var radioOf: suspend (String) -> List<MusicTrack> = { emptyList() }

    /** A radio made from one particular song (set by the app); tried before the artist's. */
    var radioFor: suspend (MusicTrack) -> List<MusicTrack> = { emptyList() }

    /** A music video being watched full screen with its own sound (the app shows it over everything). */
    var watching by mutableStateOf<MusicTrack?>(null)
        private set
    private var resumeAfterVideo = false

    /** Watch [video] full screen: the music pauses meanwhile, and carries on after if it was playing. */
    fun watch(video: MusicTrack) {
        resumeAfterVideo = playing
        pause()
        watching = video
    }

    /** The video has ended or been closed. */
    fun closeVideo() {
        watching = null
        if (resumeAfterVideo) {
            resumeAfterVideo = false
            toggle()
        }
    }

    /** An artist to open on the Music page (from Now Playing); the Music page clears it. */
    var openArtist by mutableStateOf<String?>(null)

    /**
     * Starts a radio from [t]: when it's the song playing, it carries on and everything after it
     * becomes the radio; otherwise it starts with [t].
     */
    fun startRadio(t: MusicTrack, onEmpty: () -> Unit = {}) {
        scope.launch {
            val notThis = { m: MusicTrack -> !(m.title.equals(t.title, true) && m.artist.equals(t.artist, true)) }
            var mix = runCatching { radioFor(t) }.getOrDefault(emptyList()).filter(notThis)
            if (mix.isEmpty()) mix = runCatching { radioOf(t.artist) }.getOrDefault(emptyList()).filter(notThis)
            if (mix.isEmpty()) return@launch onEmpty()
            val now = current
            if (now != null && now.id == t.id && now.title == t.title) {
                queue = queue.take(index + 1) + mix
                queueTick++
                prepareNext()
            } else {
                play(listOf(t) + mix, 0)
            }
        }
    }

    /** Jumps to a song further along the queue. */
    fun jumpTo(i: Int) {
        if (i !in queue.indices || i == index) return
        index = i
        load()
    }

    /** Takes a song out of what's coming up. */
    fun removeAt(i: Int) {
        if (i !in queue.indices || i == index) return
        queue = queue.toMutableList().also { it.removeAt(i) }
        if (i < index) index--
        queueTick++
    }

    /** Moves a song in the queue to straight after the current one. */
    fun moveNext(i: Int) {
        if (i !in queue.indices || i <= index + 1) return
        val m = queue.toMutableList()
        val t = m.removeAt(i)
        m.add(index + 1, t)
        queue = m
        queueTick++
        prepareNext()
    }

    /** Plays [t] straight after the current song. */
    fun playNext(t: MusicTrack) {
        if (current == null) return play(listOf(t), 0)
        queue = queue.take(index + 1) + t + queue.drop(index + 1)
        queueTick++
        prepareNext()
    }

    /** Adds [t] to the end of the queue. */
    fun addToQueue(t: MusicTrack) {
        if (current == null) return play(listOf(t), 0)
        queue = queue + t
        queueTick++
        if (index >= queue.size - 3) prepareNext()
    }

    private var job: Job? = null

    private val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) next()
            }

            override fun onPlayerError(e: PlaybackException) {
                val t = current
                // A song from another add-on (like Cloud) that won't play: try its own add-on once.
                if (t != null && !ownTried && stream?.via != null && addons.installed().firstOrNull { it.id == t.addonId }?.name != stream?.via) {
                    ownTried = true
                    load(ownOnly = true)
                    return
                }
                error = "Couldn't play ${current?.title ?: "this song"}."
                // On to the next one rather than stopping the music.
                if (index < queue.size - 1) next()
            }
    }

    init {
        player.addListener(listener)
    }

    /** OK on a song: plays it, or, when it's the one already playing, opens Now Playing. */
    fun playOrOpen(list: List<MusicTrack>, i: Int) {
        val t = list.getOrNull(i) ?: return
        val now = current
        if (now != null && now.id == t.id && now.title == t.title) fullScreen = true else play(list, i)
    }

    /**
     * OK on a single song (in search or a Home row): plays it, and similar songs follow (a radio
     * from it). If it's the one playing already, opens Now Playing.
     */
    fun playOrOpenRadio(t: MusicTrack) {
        val now = current
        if (now != null && now.id == t.id && now.title == t.title) {
            fullScreen = true
            return
        }
        play(listOf(t), 0)
        if (t.artist.isNotBlank()) startRadio(t)
    }

    /** Plays [list] from [start]. */
    fun play(list: List<MusicTrack>, start: Int = 0) {
        if (list.isEmpty()) return
        queue = list
        index = start.coerceIn(0, list.size - 1)
        load()
    }

    private fun load(ownOnly: Boolean = false) {
        val t = current ?: return
        job?.cancel()
        error = null
        if (!ownOnly) ownTried = false
        stream = null
        preparing = "Finding ${t.title}…"
        // Anything fading out or in stops here; this song starts at full volume.
        fadeGen++
        player.volume = 1f
        player.stop()
        onStart()
        job = scope.launch {
            try {
                val s = addons.stream(t, ownOnly) { msg -> preparing = msg }
                stream = s
                player.setMediaItem(item(s))
                player.prepare()
                player.play()
                onPlayed(t)
                prepareNext()
                topUp()
                watchForCrossfade()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: "Couldn't play this song."
            } finally {
                preparing = null
            }
        }
    }

    private fun item(s: com.zapp.tv.data.MusicStream): MediaItem {
        val b = MediaItem.Builder().setUri(s.url)
        when (s.manifest) {
            "hls" -> b.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
            "dash" -> b.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_MPD)
        }
        s.licenseUrl?.let { lic ->
            b.setDrmConfiguration(
                MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID).setLicenseUri(lic).setLicenseRequestHeaders(s.licenseHeaders).build(),
            )
        }
        return b.build()
    }

    private var fadeWatch: Job? = null
    private var fadeGen = 0
    private var fading = false

    /** Watches for the last seconds of the song, to start the next one under it (when crossfade is on). */
    private fun watchForCrossfade() {
        fadeWatch?.cancel()
        fadeWatch = scope.launch {
            while (true) {
                delay(400)
                val sec = crossfadeSec()
                if (sec <= 0 || fading || !playing || preparing != null || index >= queue.size - 1) continue
                val dur = player.duration
                if (dur == C.TIME_UNSET || dur < sec * 2_000L + 4_000L) continue
                val left = dur - player.currentPosition
                if (left <= sec * 1_000L + 300L && left > 600L) crossfadeToNext(sec)
            }
        }
    }

    /**
     * The next song starts on the other player while this one fades out and it fades in. Only when the
     * next song's audio link is ready already; otherwise the songs follow each other as they always did.
     */
    private fun crossfadeToNext(sec: Int) {
        val nextIndex = index + 1
        val nt = queue.getOrNull(nextIndex) ?: return
        val s = addons.cached(nt) ?: return
        val out = player
        val inn = other ?: buildPlayer(false)
        other = null
        fading = true
        val gen = ++fadeGen
        out.removeListener(listener)
        player = inn
        inn.addListener(listener)
        index = nextIndex
        error = null
        ownTried = false
        stream = s
        preparing = null
        inn.volume = 0f
        inn.setMediaItem(item(s))
        inn.prepare()
        inn.play()
        onPlayed(nt)
        prepareNext()
        topUp()
        scope.launch {
            val steps = (sec * 1_000L / 50L).toInt().coerceAtLeast(1)
            for (i in 1..steps) {
                if (gen != fadeGen) break
                val f = i / steps.toFloat()
                out.volume = kotlin.math.cos(f * kotlin.math.PI / 2).toFloat()
                inn.volume = kotlin.math.sin(f * kotlin.math.PI / 2).toFloat()
                delay(50)
            }
            out.stop()
            out.clearMediaItems()
            out.volume = 1f
            inn.volume = 1f
            other = out
            fading = false
        }
    }

    private var nextJob: Job? = null

    /** The next song (and the one after) got ready while this one plays, so it starts at once. */
    private fun prepareNext() {
        nextJob?.cancel()
        val upcoming = queue.drop(index + 1).take(2)
        if (upcoming.isEmpty()) return
        nextJob = scope.launch {
            for (n in upcoming) runCatching { if (addons.cached(n) == null) addons.stream(n) }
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

    private var topUpJob: Job? = null

    /** Near the end of the queue: more songs like these, so the music carries on. */
    private fun topUp() {
        val t = current ?: return
        if (index < queue.size - 2 || topUpJob?.isActive == true) return
        topUpJob = scope.launch {
            val more = runCatching { moreLike(t) }.getOrDefault(emptyList())
                .filterNot { m -> queue.any { it.title.equals(m.title, true) && it.artist.equals(m.artist, true) } }
                .take(15)
            if (more.isNotEmpty()) {
                queue = queue + more
                queueTick++
                prepareNext()
            }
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
        nextJob?.cancel()
        topUpJob?.cancel()
        fadeWatch?.cancel()
        fadeGen++
        other?.stop()
        player.volume = 1f
        player.stop()
        queue = emptyList()
        index = -1
        preparing = null
        error = null
    }

    fun release() {
        job?.cancel()
        fadeWatch?.cancel()
        other?.release()
        player.release()
    }
}
