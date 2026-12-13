package com.arkiv.player.codec.contract

import android.os.Bundle

/**
 * Shared by Kino and any external codec app. Open protocol: nothing here checks who signed the other side.
 * Never references media3. Change => bump PROTOCOL_VERSION.
 */
object CodecWire {
    const val PROTOCOL_VERSION = 1

    /** The Intent action a codec app's Service declares in its manifest for Kino to find it. */
    const val ACTION_CODEC = "com.arkiv.player.action.CODEC"

    /** The Service <meta-data> name holding a comma-separated list of MIME types the codec decodes. */
    const val META_MIME_TYPES = "com.arkiv.player.meta.CODEC_MIME_TYPES"

    const val SUPPORT_NONE = 0
    const val SUPPORT_HANDLED = 1

    /** Same value as media3's C.BUFFER_FLAG_END_OF_STREAM, written as a literal so the contract has no media3 dependency. */
    const val FLAG_END_OF_STREAM = 4

    const val KEY_MIME = "mime"
    const val KEY_CODECS = "codecs"
    const val KEY_SAMPLE_RATE = "sampleRate"
    const val KEY_CHANNEL_COUNT = "channelCount"
    const val KEY_BITRATE = "bitrate"
    const val KEY_INIT_DATA_COUNT = "initDataCount"
    fun keyInitData(i: Int) = "initData$i"

    const val MAX_INIT_DATA = 8
    const val MAX_ACCESS_UNIT_BYTES = 256 * 1024
    const val MAX_PCM_BYTES = 512 * 1024

    const val MAX_MIME_TYPES = 32
    private val MIME = Regex("[a-z0-9.+-]+/[a-z0-9.+-]+")

    /** Parses [META_MIME_TYPES]: comma list, trimmed, lowercase, valid entries only, at most 32. */
    fun parseMimeTypesMeta(raw: String?): List<String> =
        raw.orEmpty().split(',').map { it.trim().lowercase() }.filter { MIME.matches(it) }.take(MAX_MIME_TYPES)
}

data class CodecFormat(
    val mime: String,
    val codecs: String?,
    val sampleRate: Int,
    val channelCount: Int,
    val bitrate: Int,
    val initData: List<ByteArray>,
) {
    fun toBundle(): Bundle = Bundle().apply {
        putString(CodecWire.KEY_MIME, mime)
        codecs?.let { putString(CodecWire.KEY_CODECS, it) }
        putInt(CodecWire.KEY_SAMPLE_RATE, sampleRate)
        putInt(CodecWire.KEY_CHANNEL_COUNT, channelCount)
        putInt(CodecWire.KEY_BITRATE, bitrate)
        putInt(CodecWire.KEY_INIT_DATA_COUNT, initData.size)
        initData.forEachIndexed { i, d -> putByteArray(CodecWire.keyInitData(i), d) }
    }

    companion object {
        fun fromBundle(b: Bundle): CodecFormat? {
            val mime = b.getString(CodecWire.KEY_MIME)?.takeIf { it.isNotEmpty() } ?: return null
            val count = b.getInt(CodecWire.KEY_INIT_DATA_COUNT, 0)
            if (count !in 0..CodecWire.MAX_INIT_DATA) return null
            val init = (0 until count).map { b.getByteArray(CodecWire.keyInitData(it)) ?: return null }
            return CodecFormat(
                mime, b.getString(CodecWire.KEY_CODECS),
                b.getInt(CodecWire.KEY_SAMPLE_RATE), b.getInt(CodecWire.KEY_CHANNEL_COUNT), b.getInt(CodecWire.KEY_BITRATE), init,
            )
        }
    }
}
