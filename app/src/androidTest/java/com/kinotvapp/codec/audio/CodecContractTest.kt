package com.kinotvapp.codec.audio

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import androidx.media3.common.C
import androidx.media3.common.DataReader
import androidx.media3.common.Format
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.test.platform.app.InstrumentationRegistry
import com.arkiv.player.codec.contract.CodecFormat
import com.arkiv.player.codec.contract.CodecWire
import com.arkiv.player.codec.contract.IExternalCodec
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Drives the pack's own service through the AIDL contract the way Kino does (protocolVersion, supports, openAudio,
 * outputFormat, decode per access unit, release). Access units and Format come from media3's own extractors, i.e. the
 * exact bytes and initializationData Kino would hand over. The binder is in-process, so Bundles are parcel round-tripped
 * to mimic the IPC copy.
 */
@UnstableApi
class CodecContractTest {
    private val ctx: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets
    private lateinit var codec: IExternalCodec
    private lateinit var conn: ServiceConnection

    @Before fun bind() {
        val latch = CountDownLatch(1)
        conn = object : ServiceConnection {
            override fun onServiceConnected(n: ComponentName, b: IBinder) { codec = IExternalCodec.Stub.asInterface(b); latch.countDown() }
            override fun onServiceDisconnected(n: ComponentName) {}
        }
        assertTrue(ctx.bindService(Intent(CodecWire.ACTION_CODEC).setPackage(ctx.packageName), conn, Context.BIND_AUTO_CREATE))
        assertTrue("bind timed out", latch.await(10, TimeUnit.SECONDS))
    }

    @After fun unbind() = ctx.unbindService(conn)

    @Test fun alacM4a() = check("t_alac.m4a", "audio/alac", 44100)
    @Test fun alacMkv() = check("t_alac.mkv", "audio/alac", 44100)
    @Test fun flac() = check("t_flac.flac", "audio/flac", 44100)
    @Test fun flacMkv() = check("t_flac.mkv", "audio/flac", 44100)
    @Test fun opusOgg() = check("t_opus.opus", "audio/opus", 48000)
    @Test fun opusMkv() = check("t_opus.mkv", "audio/opus", 48000)
    @Test fun vorbisOgg() = check("t_vorbis.ogg", "audio/vorbis", 44100)
    @Test fun vorbisMkv() = check("t_vorbis.mkv", "audio/vorbis", 44100)

    private fun check(asset: String, mime: String, rate: Int) {
        val (fmt, units) = extract(asset)
        assertEquals(mime, fmt.sampleMimeType)
        val initInfo = fmt.initializationData.map { it.size }
        val cf = CodecFormat(mime, fmt.codecs, fmt.sampleRate.coerceAtLeast(0), fmt.channelCount.coerceAtLeast(0), fmt.bitrate.coerceAtLeast(0), fmt.initializationData.take(CodecWire.MAX_INIT_DATA))
        val bundle = viaParcel(cf.toBundle())
        assertEquals(1, codec.protocolVersion())
        assertEquals("supports", CodecWire.SUPPORT_HANDLED, codec.supports(bundle))
        val dec = codec.openAudio(bundle) ?: error("openAudio refused $asset")
        val out = dec.outputFormat()
        val outRate = out.getInt(CodecWire.KEY_SAMPLE_RATE)
        val outCh = out.getInt(CodecWire.KEY_CHANNEL_COUNT)
        assertEquals("outputFormat rate", rate, outRate)
        assertEquals("outputFormat channels", 2, outCh)
        val pcm = ByteArrayOutputStream()
        var empty = 0
        val t0 = System.nanoTime()
        units.forEach { (u, t) -> val r = dec.decode(u, t, 0); if (r.isEmpty()) empty++ else pcm.write(r) }
        val ms = (System.nanoTime() - t0) / 1_000_000
        dec.release()
        val b = pcm.toByteArray()
        val frames = b.size / (2 * outCh)
        val seconds = frames.toDouble() / outRate
        // left channel, 16-bit LE interleaved
        var peak = 0; var crossings = 0; var prev = 0
        for (i in 0 until frames) {
            val s = ((b[i * 4 + 1].toInt() shl 8) or (b[i * 4].toInt() and 0xFF)).toShort().toInt()
            peak = maxOf(peak, kotlin.math.abs(s))
            if (i > 0 && ((prev < 0) != (s < 0)) && s != 0) crossings++
            if (s != 0) prev = s
        }
        val expectedCross = 2 * 440 * seconds
        android.util.Log.i("CODECTEST", "$asset mime=$mime format=${fmt.sampleRate}Hz/${fmt.channelCount}ch initData=$initInfo units=${units.size} empty=$empty out=${outRate}Hz/${outCh}ch frames=$frames (expected ${6 * outRate}) seconds=%.3f peak=$peak crossings=$crossings expected=%.0f decodeMs=$ms".format(seconds, expectedCross))
        assertTrue("frames $frames vs ${6 * outRate}", kotlin.math.abs(frames - 6 * outRate) <= 3000)
        assertTrue("silent, peak=$peak", peak > 500)
        assertTrue("crossings $crossings vs $expectedCross", kotlin.math.abs(crossings - expectedCross) <= expectedCross * 0.05)
    }

    private fun viaParcel(b: Bundle): Bundle {
        val p = Parcel.obtain()
        try { p.writeBundle(b); p.setDataPosition(0); return p.readBundle(CodecFormat::class.java.classLoader)!! } finally { p.recycle() }
    }

    private class Mem(val d: ByteArray, var pos: Int) : DataReader {
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (pos >= d.size) return C.RESULT_END_OF_INPUT
            val n = minOf(length, d.size - pos); System.arraycopy(d, pos, buffer, offset, n); pos += n; return n
        }
    }

    private fun extract(asset: String): Pair<Format, List<Pair<ByteArray, Long>>> {
        val bytes = assets.open(asset).readBytes()
        val extractor: Extractor = DefaultExtractorsFactory().createExtractors().first { e ->
            val inp = DefaultExtractorInput(Mem(bytes, 0), 0, bytes.size.toLong())
            try { e.sniff(inp) } catch (_: Exception) { false }
        }
        var format: Format? = null
        val data = ByteArrayOutputStream()
        val units = mutableListOf<Pair<ByteArray, Long>>()
        val track = object : TrackOutput {
            override fun format(f: Format) { format = f }
            override fun sampleData(input: DataReader, length: Int, allowEndOfInput: Boolean, sampleDataPart: Int): Int {
                val buf = ByteArray(length); val n = input.read(buf, 0, length)
                if (n == C.RESULT_END_OF_INPUT) { if (allowEndOfInput) return n; throw java.io.EOFException() }
                data.write(buf, 0, n); return n
            }
            override fun sampleData(d: ParsableByteArray, length: Int, sampleDataPart: Int) { data.write(d.data, d.position, length); d.skipBytes(length) }
            override fun sampleMetadata(timeUs: Long, flags: Int, size: Int, offset: Int, cryptoData: TrackOutput.CryptoData?) {
                val all = data.toByteArray(); val end = all.size - offset
                units += all.copyOfRange(end - size, end) to timeUs
            }
        }
        extractor.init(object : ExtractorOutput {
            override fun track(id: Int, type: Int): TrackOutput = track
            override fun endTracks() {}
            override fun seekMap(m: SeekMap) {}
        })
        val holder = PositionHolder()
        var inp = DefaultExtractorInput(Mem(bytes, 0), 0, bytes.size.toLong())
        while (true) {
            val r = extractor.read(inp, holder)
            if (r == Extractor.RESULT_END_OF_INPUT) break
            if (r == Extractor.RESULT_SEEK) inp = DefaultExtractorInput(Mem(bytes, holder.position.toInt()), holder.position, bytes.size.toLong())
        }
        return format!! to units
    }
}
