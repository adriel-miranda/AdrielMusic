package com.adrielmusic.app.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.net.toUri
import com.adrielmusic.app.data.MusicDao
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.SongLoudness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan

/** Volume percebido segundo a norma ITU-R BS.1770, a mesma do rádio e dos serviços de música. */
class LoudnessMeter(sampleRate: Int, private val channels: Int) {
    private class Biquad(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double, channels: Int) {
        val s1 = DoubleArray(channels)
        val s2 = DoubleArray(channels)
        fun process(x: Double, c: Int): Double {
            val y = b0 * x + s1[c]
            s1[c] = b1 * x - a1 * y + s2[c]
            s2[c] = b2 * x - a2 * y
            return y
        }
    }

    private val shelf: Biquad
    private val highPass: Biquad
    private val hop = sampleRate / 10
    private var frames = 0
    private var energy = 0.0
    private var channel = 0
    private val hops = ArrayList<Double>()
    private val blocks = ArrayList<Double>()

    init {
        var k = tan(PI * 1681.974450955533 / sampleRate)
        var q = 0.7071752369554196
        val vh = 10.0.pow(3.999843853973347 / 20)
        val vb = vh.pow(0.4996667741545416)
        var a0 = 1 + k / q + k * k
        shelf = Biquad((vh + vb * k / q + k * k) / a0, 2 * (k * k - vh) / a0, (vh - vb * k / q + k * k) / a0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0, channels)
        k = tan(PI * 38.13547087602444 / sampleRate)
        q = 0.5003270373238773
        a0 = 1 + k / q + k * k
        highPass = Biquad(1.0, -2.0, 1.0, 2 * (k * k - 1) / a0, (1 - k / q + k * k) / a0, channels)
    }

    /** Amostras intercaladas por canal, de -1 a 1. */
    fun add(sample: Double) {
        val y = highPass.process(shelf.process(sample, channel), channel)
        energy += y * y
        if (++channel < channels) return
        channel = 0
        if (++frames < hop) return
        hops += energy / hop
        energy = 0.0
        frames = 0
        // Blocos de 400 ms, um a cada 100 ms.
        if (hops.size >= 4) blocks += hops.takeLast(4).average()
    }

    /** Começa um trecho novo da mesma música: blocos não atravessam o corte. */
    fun cut() {
        hops.clear()
        energy = 0.0
        frames = 0
        channel = 0
    }

    /** Em LUFS; nulo quando é silêncio ou curto demais. */
    fun result(): Float? {
        fun loudness(e: Double) = -0.691 + 10 * log10(e)
        val audible = blocks.filter { it > 0 && loudness(it) > -70 }
        if (audible.isEmpty()) return null
        val limit = loudness(audible.average()) - 10
        return loudness(audible.filter { loudness(it) > limit }.average()).toFloat()
    }
}

/** Mede cada música uma única vez e guarda o resultado. */
class Loudness(private val context: Context, private val dao: MusicDao) {
    private val known = HashMap<String, Float>()
    private val mutex = Mutex()

    fun cached(fileKey: String): Float? = known[fileKey]

    suspend fun of(song: Song): Float = known[song.fileKey] ?: mutex.withLock {
        known[song.fileKey] ?: (dao.loudness(song.fileKey) ?: measureAndSave(song)).also { known[song.fileKey] = it }
    }

    private suspend fun measureAndSave(song: Song): Float {
        val measured = withContext(Dispatchers.Default) {
            try {
                Result.success(measure(song))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        // Silêncio ou arquivo ilegível: o volume fica como está.
        val value = measured.getOrNull() ?: TARGET
        if (measured.isSuccess) dao.saveLoudness(SongLoudness(song.fileKey, value))
        return value
    }

    /** Em músicas longas, oito trechos espalhados bastam e gastam bem menos bateria. */
    private suspend fun measure(song: Song): Float? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, song.uri.toUri(), null)
            val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/") }
            extractor.selectTrack(track)
            val format = extractor.getTrackFormat(track)
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec.configure(format, null, null, 0)
            codec.start()
            val durationUs = song.durationMs * 1000
            val windows = if (durationUs < 90_000_000) listOf(0L to Long.MAX_VALUE)
                else (0 until 8).map { i -> (durationUs * (0.06 + 0.12 * i)).toLong().let { it to it + 6_000_000 } }
            var meter: LoudnessMeter? = null
            windows.forEachIndexed { i, (from, to) ->
                if (i > 0) codec.flush()
                if (from > 0) extractor.seekTo(from, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                meter?.cut()
                meter = decode(extractor, codec, to, meter)
            }
            return meter?.result()
        } finally {
            runCatching { codec?.stop() }
            codec?.release()
            extractor.release()
        }
    }

    private suspend fun decode(extractor: MediaExtractor, codec: MediaCodec, endUs: Long, previous: LoudnessMeter?): LoudnessMeter? {
        var meter = previous
        var inputDone = false
        var idle = 0
        val info = MediaCodec.BufferInfo()
        while (idle < 200) {
            coroutineContext.ensureActive()
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(5_000)
                if (i >= 0) {
                    val size = extractor.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, size, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 5_000)
            if (o < 0) { idle++; continue }
            idle = 0
            val out = codec.outputFormat
            val channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val m = meter ?: LoudnessMeter(out.getInteger(MediaFormat.KEY_SAMPLE_RATE), channels).also { meter = it }
            val encoding = if (out.containsKey(MediaFormat.KEY_PCM_ENCODING)) out.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
            m.addPcm(codec.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }, encoding)
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || info.presentationTimeUs >= endUs) break
        }
        return meter
    }

    private fun LoudnessMeter.addPcm(buffer: ByteBuffer, encoding: Int) {
        buffer.order(ByteOrder.nativeOrder())
        when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> while (buffer.remaining() >= 2) add(buffer.short / 32768.0)
            AudioFormat.ENCODING_PCM_FLOAT -> while (buffer.remaining() >= 4) add(buffer.float.toDouble())
            else -> error("Formato $encoding")
        }
    }

    companion object {
        /** Referência: a maioria das gravações é mais alta do que isto, então basta abaixar as mais fortes. */
        const val TARGET = -16f

        /** Só abaixa, nunca aumenta: assim não há distorção. */
        fun gain(lufs: Float) = 10f.pow((TARGET - lufs) / 20).coerceIn(0.05f, 1f)
    }
}
