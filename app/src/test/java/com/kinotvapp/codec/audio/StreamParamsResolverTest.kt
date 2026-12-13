package com.kinotvapp.codec.audio

import com.arkiv.player.codec.contract.CodecFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamParamsResolverTest {
    private fun fmt(mime: String, rate: Int = 0, ch: Int = 0, vararg init: ByteArray) =
        CodecFormat(mime, null, rate, ch, 0, init.toList())

    private val opusHead = "OpusHead".toByteArray() + byteArrayOf(1, 2, 0x38, 1, 0x80.toByte(), 0xBB.toByte(), 0, 0, 0, 0, 0)
    private val vorbisId = byteArrayOf(1) + "vorbis".toByteArray() + byteArrayOf(0, 0, 0, 0, 2, 0x44, 0xAC.toByte(), 0, 0, 0, 0, 0, 0)
    private val streamInfo = ByteArray(34).also { // 44100 Hz, 2 ch: 0x0AC44 << 12 | channels-1 = 1 << 1 in byte 12
        it[10] = 0x0A; it[11] = 0xC4.toByte(); it[12] = 0x42
    }
    private val alacCookie = ByteArray(24).also { it[9] = 2; it[20] = 0; it[21] = 0; it[22] = 0xAC.toByte(); it[23] = 0x44 }

    @Test fun opusIsAlways48k() = assertEquals(StreamParams(48000, 2), StreamParamsResolver.resolve(fmt("audio/opus", 44100, 0, opusHead)))
    @Test fun opusNeedsHead() = assertNull(StreamParamsResolver.resolve(fmt("audio/opus", 48000, 2)))
    @Test fun vorbisFromHeader() = assertEquals(StreamParams(44100, 2), StreamParamsResolver.resolve(fmt("audio/vorbis", 0, 0, vorbisId, byteArrayOf(5))))
    @Test fun vorbisNeedsBothHeaders() = assertNull(StreamParamsResolver.resolve(fmt("audio/vorbis", 44100, 2, vorbisId)))
    @Test fun flacBareStreamInfo() = assertEquals(StreamParams(44100, 2), StreamParamsResolver.resolve(fmt("audio/flac", 0, 0, streamInfo)))
    @Test fun flacWithMarkerAndBlockHeader() {
        val d = "fLaC".toByteArray() + byteArrayOf(0, 0, 0, 34) + streamInfo
        assertEquals(StreamParams(44100, 2), StreamParamsResolver.resolve(fmt("audio/flac", 0, 0, d)))
    }
    @Test fun flacWithoutStreamInfoRefused() = assertNull(StreamParamsResolver.resolve(fmt("audio/flac", 44100, 2, ByteArray(10))))
    @Test fun alacFromCookie() = assertEquals(StreamParams(44100, 2), StreamParamsResolver.resolve(fmt("audio/alac", 0, 0, alacCookie)))
    @Test fun containerValuesWin() = assertEquals(StreamParams(48000, 6), StreamParamsResolver.resolve(fmt("audio/alac", 48000, 6, alacCookie)))
    @Test fun tooManyChannelsRefused() = assertNull(StreamParamsResolver.resolve(fmt("audio/alac", 48000, 9, alacCookie)))
    @Test fun unknownMimeRefused() = assertNull(StreamParamsResolver.resolve(fmt("audio/ac3", 48000, 2)))
}
