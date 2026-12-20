package com.zapp.tv.ui

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.zapp.tv.data.SpeechEnvelope
import java.nio.ByteBuffer

/**
 * The player's usual sound output, with a listener on the side: every buffer of decoded sound is
 * also read into [speech] (how loud the speech band is, each tenth of a second, by the film's own
 * clock) for Auto sync to line the subtitles up with the voices. The sound itself goes on unchanged.
 * Sound passed on to a TV or amplifier as it is never gets here as plain sound, and isn't heard.
 */
@UnstableApi
class ListeningAudioSink(sink: AudioSink, private val speech: SpeechEnvelope) : ForwardingAudioSink(sink) {
    private var lastBuffer: ByteBuffer? = null
    private var lastUs = Long.MIN_VALUE

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
        lastBuffer = null
        val kind: SpeechEnvelope.Kind? = if (inputFormat.sampleMimeType == MimeTypes.AUDIO_RAW) {
            when (inputFormat.pcmEncoding) {
                C.ENCODING_PCM_16BIT -> SpeechEnvelope.Kind.INT16
                C.ENCODING_PCM_FLOAT -> SpeechEnvelope.Kind.FLOAT
                C.ENCODING_PCM_24BIT -> SpeechEnvelope.Kind.INT24
                C.ENCODING_PCM_32BIT -> SpeechEnvelope.Kind.INT32
                else -> null
            }
        } else {
            null
        }
        speech.setFormat(kind, inputFormat.channelCount, inputFormat.sampleRate)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        // A buffer the output couldn't take all of comes back again: it is only listened to once.
        if (speech.enabled && (buffer !== lastBuffer || presentationTimeUs != lastUs)) {
            lastBuffer = buffer
            lastUs = presentationTimeUs
            runCatching { speech.onBuffer(buffer, presentationTimeUs) }
        }
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun flush() {
        super.flush()
        lastBuffer = null
        speech.discontinuity()
    }
}

/** The usual renderers, with the sound output wrapped in a [ListeningAudioSink]. */
@UnstableApi
class ListeningRenderersFactory(context: Context, private val speech: SpeechEnvelope) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? {
        val sink = super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams) ?: return null
        return ListeningAudioSink(sink, speech)
    }
}
