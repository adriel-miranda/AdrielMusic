package com.adrielmusic.app.playback

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.adrielmusic.app.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Suaviza o começo e o fim do trecho, para o toque não entrar nem terminar com um estalo. */
@OptIn(UnstableApi::class)
class FadeProcessor(private val lengthMs: Long, private val fadeMs: Long) : BaseAudioProcessor() {
    private var frame = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush() { frame = 0 }

    override fun queueInput(input: ByteBuffer) {
        if (!input.hasRemaining()) return
        val output = replaceOutputBuffer(input.remaining())
        val fade = (fadeMs * inputAudioFormat.sampleRate / 1000f).coerceAtLeast(1f)
        val total = lengthMs * inputAudioFormat.sampleRate / 1000
        while (input.remaining() >= inputAudioFormat.bytesPerFrame) {
            val gain = minOf(1f, frame / fade, (total - frame) / fade).coerceAtLeast(0f)
            repeat(inputAudioFormat.channelCount) { output.putShort((input.short * gain).toInt().toShort()) }
            frame++
        }
        output.flip()
    }
}

/** Grava um trecho da música na pasta de toques do celular. */
@OptIn(UnstableApi::class)
class RingtoneMaker(private val context: Context) {
    @RequiresApi(29)
    suspend fun create(song: Song, startMs: Long, endMs: Long) {
        val file = File(context.cacheDir, "toque-${System.nanoTime()}.m4a")
        try {
            withContext(Dispatchers.Main) { export(song, startMs, endMs, file) }
            withContext(Dispatchers.IO) { publish(song, file) }
        } finally {
            file.delete()
        }
    }

    private suspend fun export(song: Song, startMs: Long, endMs: Long, target: File) = suspendCancellableCoroutine { done ->
        val item = MediaItem.Builder().setUri(song.uri).setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build(),
        ).build()
        val edited = EditedMediaItem.Builder(item).setRemoveVideo(true).setEffects(Effects(listOf(FadeProcessor(endMs - startMs, 400)), emptyList())).build()
        val transformer = Transformer.Builder(context).setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setAssetLoaderFactory(androidx.media3.transformer.DefaultAssetLoaderFactory(
                context, androidx.media3.transformer.DefaultDecoderFactory.Builder(context).build(), androidx.media3.common.util.Clock.DEFAULT,
                DefaultMediaSourceFactory(context, seekableExtractors()), androidx.media3.datasource.DataSourceBitmapLoader(context),
            ))
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) = done.resume(Unit)
                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) =
                    done.resumeWithException(IOException(exportException))
            }).build()
        done.invokeOnCancellation { android.os.Handler(context.mainLooper).post { transformer.cancel() } }
        transformer.start(edited, target.path)
    }

    @RequiresApi(29)
    private fun publish(song: Song, file: File) {
        val resolver = context.contentResolver
        val name = "${song.title} (toque)".replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ").take(80).trim()
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, "$name.m4a")
            put(MediaStore.Audio.Media.TITLE, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, Environment.DIRECTORY_RINGTONES)
            put(MediaStore.Audio.Media.IS_RINGTONE, true)
            put(MediaStore.Audio.Media.IS_MUSIC, false)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri: Uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: throw IOException()
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }
}
