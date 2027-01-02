package com.adrielmusic.app.playback

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.abs

/** Faz a versão compactada de uma música: AAC de 96 kbps, cerca de 2,5 MB em três minutos e meio. */
@OptIn(UnstableApi::class)
class SongShrinker(private val context: Context) {
    suspend fun shrink(uri: String, target: File) {
        val thread = HandlerThread("compactar").apply { start() }
        try {
            // O AAC vai até 48 mil amostras por segundo; passar por um processador obriga a compactar também o que já é AAC.
            val sound = SonicAudioProcessor().apply { if (rateOf(uri) > 48_000) setOutputSampleRateHz(48_000) }
            withContext(Handler(thread.looper).asCoroutineDispatcher()) { exportAudio(context, uri, listOf(sound), target, thread, BITRATE) }
            // A original pode sair do celular por causa desta: ela precisa estar inteira.
            val before = lengthOf { setDataSource(context, uri.toUri()) }
            val after = lengthOf { setDataSource(target.path) }
            if (after <= 0 || (before > 0 && abs(before - after) > 2_000)) throw IOException("versão incompleta")
        } finally {
            thread.quitSafely()
        }
    }

    private fun lengthOf(open: MediaMetadataRetriever.() -> Unit): Long {
        val reader = MediaMetadataRetriever()
        return try { reader.open(); reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0 } catch (_: Exception) { 0 } finally { reader.release() }
    }

    private fun rateOf(uri: String): Int {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri.toUri(), null)
            (0 until extractor.trackCount).map(extractor::getTrackFormat).firstOrNull { it.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/") }?.getInteger(MediaFormat.KEY_SAMPLE_RATE) ?: 0
        } catch (_: Exception) {
            0
        } finally {
            extractor.release()
        }
    }

    companion object {
        const val BITRATE = 96_000
        /** O tamanho esperado da versão compactada. */
        fun bytesFor(durationMs: Long) = durationMs * BITRATE / 8_000 * 103 / 100
    }
}
