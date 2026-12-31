package com.adrielmusic.app.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** O passeio lento do fundo: quanto ampliar e quanto andar, em metades da tela. */
data class Drift(val scale: Float, val x: Float, val y: Float)

/** Duração de uma volta completa: o fim emenda com o começo, como em um GIF. */
const val DRIFT_MS = 8_000

/** [turn] vai de 0 a 1. A imagem sempre cobre a tela inteira. */
fun drift(turn: Float): Drift {
    val a = 2 * PI.toFloat() * turn
    return Drift(1.2f - 0.07f * cos(a), 0.1f * sin(a), 0.09f * sin(2 * a))
}

/** Transforma o cartão em um vídeo curto, no próprio celular. O vídeo não tem som. */
@OptIn(UnstableApi::class)
class ShareVideo(private val context: Context) {
    /** [background] é uma imagem no tamanho do cartão, que passeia, ou, com [isVideo], um vídeo da pessoa, até 15 segundos. */
    suspend fun make(background: Uri, isVideo: Boolean, front: Bitmap, target: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.Main) {
        val media = MediaItem.Builder().setUri(background).apply {
            if (isVideo) setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setEndPositionMs(LONGEST_MS).build())
            else setMimeType(MimeTypes.IMAGE_JPEG).setImageDurationMs(DRIFT_MS.toLong())
        }.build()
        val screen = Presentation.createForWidthAndHeight(CARD_WIDTH, CARD_HEIGHT, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        val move = MatrixTransformation { timeUs ->
            val d = drift(timeUs / 1000f / DRIFT_MS)
            Matrix().apply { setScale(d.scale, d.scale); postTranslate(d.x, d.y) }
        }
        val length = if (isVideo) lengthOf(background) else DRIFT_MS.toLong()
        // O progresso que o Transformer informa é o da leitura, que termina bem antes; aqui contam os quadros já desenhados.
        val drawn = AtomicLong()
        val card = OverlayEffect(listOf(object : BitmapOverlay() {
            override fun getBitmap(presentationTimeUs: Long) = front.also { drawn.set(presentationTimeUs / 1000) }
        }))
        val effects = if (isVideo) listOf(FrameDropEffect.createDefaultFrameDropEffect(FPS.toFloat()), screen, card) else listOf(move, screen, card)
        val item = EditedMediaItem.Builder(media).setRemoveAudio(true).setEffects(Effects(emptyList(), effects)).apply { if (!isVideo) setFrameRate(FPS) }.build()
        val composition = Composition.Builder(EditedMediaItemSequence.Builder(item).build()).setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
        try {
            export(composition, target) { onProgress((drawn.get() / length.toFloat()).coerceIn(0f, 0.99f)) }
        } catch (e: Throwable) {
            target.delete()
            throw e
        }
    }

    /** Quanto do vídeo da pessoa será usado. */
    private suspend fun lengthOf(video: Uri): Long = withContext(Dispatchers.IO) {
        val reader = MediaMetadataRetriever()
        try {
            reader.setDataSource(context, video)
            reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.coerceIn(1, LONGEST_MS)
        } catch (_: RuntimeException) {
            null
        } finally {
            reader.release()
        } ?: LONGEST_MS
    }

    private suspend fun export(composition: Composition, target: File, tick: () -> Unit) = kotlinx.coroutines.coroutineScope {
        lateinit var transformer: Transformer
        val watch = CoroutineScope(coroutineContext).launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            while (true) {
                tick()
                delay(200)
            }
        }
        try {
            suspendCancellableCoroutine { done ->
                transformer = Transformer.Builder(context).setVideoMimeType(MimeTypes.VIDEO_H264)
                    // Celulares mais lentos podem demorar entre um quadro e outro.
                    .setMaxDelayBetweenMuxerSamplesMs(C.TIME_UNSET)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) = done.resume(Unit)
                        override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) = done.resumeWithException(IOException(exportException))
                    }).build()
                done.invokeOnCancellation { Handler(Looper.getMainLooper()).post { runCatching { transformer.cancel() } } }
                transformer.start(composition, target.path)
                watch.start()
            }
        } finally {
            watch.cancel()
        }
    }

    companion object {
        const val LONGEST_MS = 15_000L
        private const val FPS = 30
    }
}
