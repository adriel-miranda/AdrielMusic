package com.adrielmusic.app.playback

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.net.toUri
import com.adrielmusic.app.data.Song
import kotlinx.coroutines.ensureActive
import java.nio.ByteOrder
import kotlin.coroutines.coroutineContext

/**
 * Lê o som de trechos da música, em microssegundos. [onPart] avisa que começa outro trecho; [onSamples] recebe a taxa,
 * os canais, uma função que entrega a próxima amostra (de -1 a 1, canais intercalados) e quantas há.
 */
suspend fun readPcm(context: Context, song: Song, windows: List<Pair<Long, Long>>, onPart: () -> Unit, onSamples: (Int, Int, () -> Double, Int) -> Unit) {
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
        windows.forEachIndexed { i, (from, to) ->
            if (i > 0) codec.flush()
            if (from > 0) extractor.seekTo(from, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            onPart()
            decode(extractor, codec, to, onSamples)
        }
    } finally {
        runCatching { codec?.stop() }
        codec?.release()
        extractor.release()
    }
}

private suspend fun decode(extractor: MediaExtractor, codec: MediaCodec, endUs: Long, onSamples: (Int, Int, () -> Double, Int) -> Unit) {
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
        val encoding = if (out.containsKey(MediaFormat.KEY_PCM_ENCODING)) out.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
        val pcm = codec.getOutputBuffer(o)!!.apply { position(info.offset); limit(info.offset + info.size) }.order(ByteOrder.nativeOrder())
        val rate = out.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = out.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        when (encoding) {
            AudioFormat.ENCODING_PCM_16BIT -> onSamples(rate, channels, { pcm.short / 32768.0 }, pcm.remaining() / 2)
            AudioFormat.ENCODING_PCM_FLOAT -> onSamples(rate, channels, { pcm.float.toDouble() }, pcm.remaining() / 4)
            else -> error("Formato $encoding")
        }
        codec.releaseOutputBuffer(o, false)
        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || info.presentationTimeUs >= endUs) break
    }
}
