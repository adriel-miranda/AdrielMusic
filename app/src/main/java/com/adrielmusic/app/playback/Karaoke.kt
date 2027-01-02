package com.adrielmusic.app.playback

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import com.adrielmusic.app.data.SettingsStore
import com.adrielmusic.app.data.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.android.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Como a voz do cantor soa no karaokê. [cut]: quanto a redução na hora tira. */
enum class VoiceMode(val label: String, val cut: Float, internal val suffix: String?) {
    NORMAL("Com a voz", 0f, null),
    LOW("Voz baixinha", 0.7f, "baixa"),
    OFF("Sem a voz", 1f, "sem"),
}

/** [progress] de 0 a 1, ou nulo enquanto espera a vez. */
data class KaraokeWork(val songId: Long, val title: String, val progress: Float?)

/**
 * O som do karaokê. Sem preparo, a voz é reduzida na hora; as músicas preparadas têm duas versões
 * guardadas no app, uma sem a voz e outra com ela baixinha. O arquivo original nunca muda.
 */
class Karaoke(private val context: Context, private val settings: SettingsStore, private val scope: CoroutineScope, private val maker: KaraokeMaker = KaraokeMaker(context)) {
    val voice = VoiceState()

    /** O que vale agora: fora da tela do karaokê, a voz está sempre normal. */
    private val _mode = MutableStateFlow(VoiceMode.NORMAL)
    val mode = _mode.asStateFlow()

    // Fora da cópia de segurança: dá para preparar de novo.
    private val folder = File(context.noBackupFilesDir, "karaoke")
    private val _ready = MutableStateFlow(emptyMap<String, Long>())
    /** Músicas preparadas, com o espaço que cada uma ocupa. */
    val ready = _ready.asStateFlow()

    private val _work = MutableStateFlow(emptyList<KaraokeWork>())
    /** Na ordem em que serão feitas. */
    val work = _work.asStateFlow()
    private val jobs = java.util.concurrent.ConcurrentHashMap<Long, Job>()
    private val turn = Mutex()

    init {
        scope.launch(Dispatchers.IO) {
            folder.listFiles { f -> f.name.startsWith(TEMPORARY) }?.forEach(File::delete)
            _ready.value = scan()
        }
    }

    private fun scan() = folder.listFiles().orEmpty().filter { it.name.endsWith(".m4a") && !it.name.startsWith(TEMPORARY) }
        .groupBy { it.name.substringBefore('-') }.filterValues { it.size == 2 }.mapValues { (_, files) -> files.sumOf(File::length) }

    private fun target(fileKey: String, mode: VoiceMode) = File(folder, "${name(fileKey)}-${mode.suffix}.m4a")

    fun isReady(song: Song) = name(song.fileKey) in _ready.value
    fun size(song: Song) = _ready.value[name(song.fileKey)] ?: 0

    /** A versão preparada que deve tocar agora no lugar da original. */
    fun file(fileKey: String): File? =
        _mode.value.takeIf { it != VoiceMode.NORMAL && name(fileKey) in _ready.value }?.let { target(fileKey, it) }

    /** A versão preparada de uma música, qualquer que seja o modo em uso. */
    fun file(fileKey: String, mode: VoiceMode): File? = if (mode != VoiceMode.NORMAL && name(fileKey) in _ready.value) target(fileKey, mode) else null

    fun owns(path: String?) = path != null && File(path).parentFile == folder

    fun open() { _mode.value = settings.settings.value.karaokeVoice }
    fun close() { _mode.value = VoiceMode.NORMAL }

    fun choose(mode: VoiceMode) {
        settings.update { it.copy(karaokeVoice = mode) }
        _mode.value = mode
    }

    fun prepare(song: Song, say: (String) -> Unit) {
        if (jobs.containsKey(song.id) || isReady(song)) return
        _work.update { it + KaraokeWork(song.id, song.title, null) }
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val message = try {
                turn.withLock { make(song) }
                "Karaokê de “${song.title}” pronto."
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Inclui falta de memória e aparelho sem suporte à rede neural.
                if (context.noBackupFilesDir.usableSpace < NEEDED_SPACE) "Falta espaço no celular para preparar o karaokê."
                else "Não foi possível preparar o karaokê de “${song.title}”."
            } finally {
                // Se foi cancelada, já saiu da lista e pode até ter sido pedida de novo.
                if (jobs[song.id] === coroutineContext[Job]) forget(song.id)
            }
            say(message)
        }
        jobs[song.id] = job
        job.start()
    }

    private suspend fun make(song: Song) {
        if (context.noBackupFilesDir.usableSpace < NEEDED_SPACE) throw IOException("Sem espaço")
        fun show(progress: Float) = _work.update { all -> all.map { if (it.songId == song.id) it.copy(progress = progress) else it } }
        show(0f)
        val made = listOf(VoiceMode.OFF, VoiceMode.LOW).associateWith { File(folder, "$TEMPORARY${name(song.fileKey)}-${it.suffix}.m4a") }
        try {
            withContext(Dispatchers.IO) { if (!folder.isDirectory && !folder.mkdirs()) throw IOException() }
            maker.make(song, made.getValue(VoiceMode.OFF), made.getValue(VoiceMode.LOW)) { p -> scope.launch { show(p) } }
            withContext(Dispatchers.IO) {
                made.forEach { (mode, file) -> if (!file.renameTo(target(song.fileKey, mode))) throw IOException() }
                _ready.value = scan()
            }
        } finally {
            made.values.forEach(File::delete)
        }
    }

    fun cancel(songId: Long) { forget(songId)?.cancel() }

    private fun forget(songId: Long): Job? {
        _work.update { all -> all.filter { it.songId != songId } }
        return jobs.remove(songId)
    }

    fun delete(fileKeys: Collection<String>) = remove(fileKeys.map(::name).filter { it in _ready.value })
    fun deleteAll() = remove(_ready.value.keys.toList())

    private fun remove(names: List<String>) {
        if (names.isEmpty()) return
        // Primeiro o tocador volta à original; os arquivos somem em seguida.
        _ready.update { it - names.toSet() }
        scope.launch(Dispatchers.IO) { names.forEach { name -> VoiceMode.entries.forEach { File(folder, "$name-${it.suffix}.m4a").delete() } } }
    }

    /** Resumo do arquivo original, usado como nome. */
    fun name(fileKey: String) = names.getOrPut(fileKey) {
        MessageDigest.getInstance("SHA-1").digest(fileKey.toByteArray()).joinToString("") { "%02x".format(it) }
    }
    private val names = java.util.concurrent.ConcurrentHashMap<String, String>()

    companion object {
        /** As duas versões somadas. */
        const val BYTES_PER_SECOND = 40_000L
        private const val TEMPORARY = "tmp-"
        private const val NEEDED_SPACE = 150L * 1024 * 1024
    }
}

/** Cria as duas versões de uma música com a rede neural, no próprio aparelho. */
@OptIn(UnstableApi::class)
open class KaraokeMaker(private val context: Context) {
    open suspend fun make(song: Song, withoutVoice: File, lowVoice: File, onProgress: (Float) -> Unit) {
        val total = (song.durationMs * VoiceSeparator.SAMPLE_RATE / 1000).coerceAtLeast(1)
        val guide = File(withoutVoice.path + ".wav")
        val thread = HandlerThread("karaoke").apply { start() }
        try {
            withContext(Handler(thread.looper).asCoroutineDispatcher()) {
                SeparationModel(context).use { model ->
                    WavWriter(guide, VoiceSeparator.SAMPLE_RATE).use { wav ->
                        val resample = SonicAudioProcessor().apply { setOutputSampleRateHz(VoiceSeparator.SAMPLE_RATE) }
                        val separate = SeparationProcessor(model::mask, wav::write) { onProgress((it.toFloat() / total).coerceAtMost(1f) * 0.95f) }
                        exportAudio(context, song.uri, listOf(resample, separate), withoutVoice, thread, BITRATE)
                    }
                }
                exportAudio(context, guide.toUri().toString(), emptyList(), lowVoice, thread, BITRATE)
                onProgress(1f)
            }
        } finally {
            guide.delete()
            thread.quitSafely()
        }
    }

    private companion object {
        const val BITRATE = 160_000
    }
}

/** Grava o som de [uri] em AAC, passando pelos [processors]. Precisa rodar na [thread]. */
@OptIn(UnstableApi::class)
internal suspend fun exportAudio(context: Context, uri: String, processors: List<AudioProcessor>, target: File, thread: HandlerThread, bitrate: Int) = suspendCancellableCoroutine { done ->
    val item = EditedMediaItem.Builder(MediaItem.fromUri(uri)).setRemoveVideo(true).setEffects(Effects(processors, emptyList())).build()
    val transformer = Transformer.Builder(context).setLooper(thread.looper).setAudioMimeType(MimeTypes.AUDIO_AAC)
        // Cada bloco leva o tempo que a rede precisar.
        .setMaxDelayBetweenMuxerSamplesMs(C.TIME_UNSET)
        .setEncoderFactory(DefaultEncoderFactory.Builder(context).setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(bitrate).build()).build())
        .setAssetLoaderFactory(DefaultAssetLoaderFactory(
            context, DefaultDecoderFactory.Builder(context).build(), Clock.DEFAULT,
            DefaultMediaSourceFactory(context, seekableExtractors()), DataSourceBitmapLoader(context),
        ))
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, exportResult: ExportResult) = done.resume(Unit)
            override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) = done.resumeWithException(IOException(exportException))
        }).build()
    done.invokeOnCancellation { Handler(thread.looper).post { runCatching { transformer.cancel() } } }
    transformer.start(item, target.path)
}

/** Áudio sem compressão, estéreo de 16 bits, gravado aos poucos. */
internal class WavWriter(file: File, private val sampleRate: Int) : Closeable {
    private val out = RandomAccessFile(file, "rw").apply { setLength(0); write(ByteArray(HEADER)) }
    private var bytes = ByteBuffer.allocate(0)

    fun write(samples: ShortArray, size: Int) {
        if (bytes.capacity() < size * 2) bytes = ByteBuffer.allocate(size * 2).order(ByteOrder.LITTLE_ENDIAN)
        bytes.clear()
        bytes.asShortBuffer().put(samples, 0, size)
        out.write(bytes.array(), 0, size * 2)
    }

    override fun close() {
        val length = (out.length() - HEADER).toInt()
        val header = ByteBuffer.allocate(HEADER).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(length + 36).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(2).putInt(sampleRate).putInt(sampleRate * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(length)
        out.seek(0)
        out.write(header.array())
        out.close()
    }

    private companion object { const val HEADER = 44 }
}
