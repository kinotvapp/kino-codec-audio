package com.kinotvapp.codec.audio

import android.app.Service
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import android.os.SystemClock
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder
import com.arkiv.player.codec.contract.CodecFormat
import com.arkiv.player.codec.contract.CodecWire
import com.arkiv.player.codec.contract.IExternalAudioDecoder
import com.arkiv.player.codec.contract.IExternalCodec

/** Kino codec app: ALAC, FLAC, Opus and Vorbis through media3's FFmpeg extension, behind the Kino codec contract (v1, 16-bit PCM). */
@UnstableApi
class AudioCodecService : Service() {
    override fun onBind(intent: Intent?): IBinder = codec

    private val codec = object : IExternalCodec.Stub() {
        override fun protocolVersion(): Int = CodecWire.PROTOCOL_VERSION

        override fun supports(format: Bundle): Int =
            if (CodecFormat.fromBundle(format)?.let { StreamParamsResolver.resolve(it) } != null) CodecWire.SUPPORT_HANDLED
            else CodecWire.SUPPORT_NONE

        override fun openAudio(format: Bundle): IExternalAudioDecoder? {
            val f = CodecFormat.fromBundle(format) ?: return null
            val params = StreamParamsResolver.resolve(f) ?: return null
            val media3Format = Format.Builder()
                .setSampleMimeType(f.mime)
                .setSampleRate(params.sampleRate)
                .setChannelCount(params.channelCount)
                .setInitializationData(f.initData)
                .build()
            return try {
                // One input buffer on purpose: it coming back is the signal that the packet was fully decoded.
                Decoder(FfmpegAudioDecoder(media3Format, 1, 2, INPUT_BUFFER_BYTES, false), params)
            } catch (e: Exception) {
                null // refusing is the contract's way to say "cannot decode this"
            }
        }
    }

    private class Decoder(private val d: FfmpegAudioDecoder, private val params: StreamParams) : IExternalAudioDecoder.Stub() {
        private var held: DecoderInputBuffer? = null
        private var checkedFormat = false

        override fun outputFormat(): Bundle = Bundle().apply {
            putInt(CodecWire.KEY_SAMPLE_RATE, params.sampleRate)
            putInt(CodecWire.KEY_CHANNEL_COUNT, params.channelCount)
        }

        /**
         * Returns the PCM this access unit produced, possibly empty (Vorbis/Opus priming, skipped pre-roll samples).
         * SimpleDecoder frees the single input buffer in the same step that publishes the output, so once the buffer is
         * back the result is final: empty then really means "nothing for this unit", never "not ready yet".
         * A hang or decoder error throws, and Kino drops the codec.
         */
        @Synchronized
        override fun decode(accessUnit: ByteArray, timeUs: Long, flags: Int): ByteArray {
            require(accessUnit.size <= CodecWire.MAX_ACCESS_UNIT_BYTES) { "access unit too large" }
            val input = held ?: awaitInput()
            held = null
            input.timeUs = timeUs
            input.ensureSpaceForWrite(accessUnit.size) // direct buffer: FFmpeg's JNI reads it with GetDirectBufferAddress
            input.data!!.put(accessUnit)
            input.flip()
            d.queueInputBuffer(input)
            held = awaitInput()
            val o = d.dequeueOutputBuffer() ?: return EMPTY
            try {
                val b = o.data ?: return EMPTY
                val pcm = ByteArray(b.remaining()).also { b.get(it) }
                if (pcm.isEmpty()) return EMPTY
                if (!checkedFormat) {
                    // The decoder knows the truth only now; PCM at another rate/layout than announced would play as noise.
                    check(d.sampleRate == params.sampleRate && d.channelCount == params.channelCount) {
                        "decoder output ${d.sampleRate} Hz x${d.channelCount} differs from announced ${params.sampleRate} Hz x${params.channelCount}"
                    }
                    checkedFormat = true
                }
                check(pcm.size <= CodecWire.MAX_PCM_BYTES && pcm.size % 2 == 0) { "bad PCM size ${pcm.size}" }
                return pcm
            } finally {
                o.release()
            }
        }

        @Synchronized
        override fun flush() {
            d.flush() // also returns the buffer we hold; the next decode() picks a fresh one
            held = null
        }

        @Synchronized
        override fun release() = d.release()

        private fun awaitInput(): DecoderInputBuffer {
            val deadline = SystemClock.elapsedRealtime() + TIMEOUT_MS
            while (true) {
                d.dequeueInputBuffer()?.let { return it }
                check(SystemClock.elapsedRealtime() < deadline) { "decoder did not finish in ${TIMEOUT_MS} ms" }
                Thread.sleep(1)
            }
        }
    }

    private companion object {
        val EMPTY = ByteArray(0)
        const val INPUT_BUFFER_BYTES = 64 * 1024
        const val TIMEOUT_MS = 3000L
    }
}
