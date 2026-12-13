package com.kinotvapp.codec.audio

import com.arkiv.player.codec.contract.CodecFormat

/** What the PCM of a stream will look like, resolved before the first packet is decoded. No media3 here, so it is unit-testable. */
data class StreamParams(val sampleRate: Int, val channelCount: Int)

/**
 * Checks that [f] carries the codec-specific data FFmpeg needs and works out the output rate/channels (Kino reads
 * outputFormat() right after open, before any PCM exists, so the decoder cannot be asked yet). Null = cannot decode.
 * Container values win; init data fills in zeros; Opus always decodes at 48 kHz.
 */
object StreamParamsResolver {
    val MIME_TYPES = listOf("audio/alac", "audio/flac", "audio/opus", "audio/vorbis")

    fun resolve(f: CodecFormat): StreamParams? {
        val fromInit = when (f.mime) {
            "audio/alac" -> alac(f.initData)
            "audio/flac" -> flac(f.initData)
            "audio/opus" -> opus(f.initData)
            "audio/vorbis" -> vorbis(f.initData)
            else -> null
        } ?: return null
        val rate = if (f.mime == "audio/opus") 48000 else f.sampleRate.takeIf { it > 0 } ?: fromInit.sampleRate
        val channels = f.channelCount.takeIf { it > 0 } ?: fromInit.channelCount
        if (rate !in 8000..384000 || channels !in 1..8) return null
        return StreamParams(rate, channels)
    }

    // ALAC magic cookie (24 bytes): ... numChannels at 9, sampleRate (big-endian) in the last 4 bytes.
    private fun alac(init: List<ByteArray>): StreamParams? {
        val c = init.firstOrNull()?.takeIf { it.size >= 24 } ?: return null
        return StreamParams(be32(c, c.size - 4), c[9].toInt() and 0xFF)
    }

    // OpusHead: channels at 9. media3's extra data is only initData[0].
    private fun opus(init: List<ByteArray>): StreamParams? {
        val h = init.firstOrNull()?.takeIf { it.size >= 19 && String(it, 0, 8, Charsets.ISO_8859_1) == "OpusHead" } ?: return null
        return StreamParams(48000, h[9].toInt() and 0xFF)
    }

    // Identification header (initData[0]) then setup header (initData[1]); media3 needs both.
    private fun vorbis(init: List<ByteArray>): StreamParams? {
        if (init.size < 2) return null
        val h = init[0].takeIf { it.size >= 16 && it[0].toInt() == 1 && String(it, 1, 6, Charsets.ISO_8859_1) == "vorbis" } ?: return null
        val rate = (h[12].toInt() and 0xFF) or ((h[13].toInt() and 0xFF) shl 8) or ((h[14].toInt() and 0xFF) shl 16) or ((h[15].toInt() and 0xFF) shl 24)
        return StreamParams(rate, h[11].toInt() and 0xFF)
    }

    // media3 accepts a bare 34-byte STREAMINFO, "fLaC"+STREAMINFO, or a metadata block (type 0, length 34) in any init entry.
    private fun flac(init: List<ByteArray>): StreamParams? {
        for (d in init) {
            val off = if (d.size >= 4 && String(d, 0, 4, Charsets.ISO_8859_1) == "fLaC") 4 else 0
            val si = when {
                d.size - off == 34 -> off
                d.size >= off + 4 + 34 && (d[off].toInt() and 0x7F) == 0 &&
                    ((d[off + 1].toInt() and 0xFF) shl 16 or ((d[off + 2].toInt() and 0xFF) shl 8) or (d[off + 3].toInt() and 0xFF)) == 34 -> off + 4
                else -> continue
            }
            val b = { i: Int -> d[si + i].toInt() and 0xFF }
            return StreamParams((b(10) shl 12) or (b(11) shl 4) or (b(12) shr 4), ((b(12) shr 1) and 7) + 1)
        }
        return null
    }

    private fun be32(b: ByteArray, o: Int) =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)
}
