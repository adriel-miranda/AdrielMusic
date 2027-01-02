package com.adrielmusic.app.playback

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.MusicDao
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.online.SpeechPack
import com.adrielmusic.app.online.SpeechPacks
import com.adrielmusic.app.online.singingLanguage
import com.adrielmusic.app.online.timesFrom
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer

/** Em que pé está a busca pelo tempo de cada verso de uma música. */
sealed interface TimingState {
    data class NeedsDownload(val bytes: Long) : TimingState
    data class Downloading(val progress: Float) : TimingState
    data object Waiting : TimingState
    data class Listening(val progress: Float) : TimingState
    /** A letra guardada já tem os tempos. */
    data object Done : TimingState
    data object NotHeard : TimingState
    data object UnknownLanguage : TimingState
    data object DownloadFailed : TimingState
    data object Failed : TimingState
    data object Cancelled : TimingState
}

/**
 * Para as letras que o acervo só tem sem os tempos: o celular ouve a música e descobre quando cada verso é cantado. O
 * resultado fica guardado com a letra, então cada música é ouvida uma única vez.
 */
class VerseTiming(
    private val dao: MusicDao, private val packs: SpeechPacks, private val languageOf: suspend (String) -> String, private val scope: CoroutineScope,
    /** A letra com tempos que o acervo tem para esta música, no formato LRC; nulo se não houver. */
    private val archived: suspend (Song) -> String? = { null },
    /** Um modelo de fala por vez na memória. */
    private val turn: Mutex = Mutex(),
    /** Devolve a letra no formato LRC, ou nulo quando não deu para ouvir bem. */
    private val listen: suspend (Song, SpeechPack, String, List<String>, (Float) -> Unit) -> String?,
) {
    private val _states = MutableStateFlow(emptyMap<String, TimingState>())
    /** Pelo arquivo de cada música. */
    val states = _states.asStateFlow()
    private val _bytes = MutableStateFlow(0L)
    /** Espaço ocupado pelos modelos. */
    val bytes = _bytes.asStateFlow()
    private val jobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    init { scope.launch(Dispatchers.IO) { _bytes.value = packs.bytes() } }

    /** O andamento de quem já foi cancelado não aparece mais. */
    private fun progress(fileKey: String, state: TimingState) { if (jobs.containsKey(fileKey)) show(fileKey, state) }

    /** De um em um por cento, para a tela não ser refeita à toa. */
    private fun percent(progress: Float) = (progress * 100).toInt() / 100f

    private fun show(fileKey: String, state: TimingState) = _states.update { it + (fileKey to state) }

    /** Começa a ouvir, se a letra precisar. Sem [allowDownload], nenhum modelo é baixado: só avisa que falta. */
    fun start(song: Song, lyrics: Lyrics, allowDownload: Boolean) {
        val key = song.fileKey
        if (lyrics.synced == Lyrics.NOT_HEARD) return show(key, TimingState.NotHeard)
        if (!lyrics.synced.isNullOrEmpty() || jobs.containsKey(key)) return
        // Quem cancelou ou viu falhar decide se quer tentar de novo.
        if (!allowDownload && _states.value[key].let { it is TimingState.Cancelled || it is TimingState.Failed || it is TimingState.DownloadFailed }) return
        // Quem só passou pela música não quer que ela espere na fila.
        jobs.filterKeys { _states.value[it] is TimingState.Waiting }.keys.forEach(::drop)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            val end = try {
                time(song, lyrics, allowDownload)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Inclui falta de memória e arquivo que não abre.
                TimingState.Failed
            } finally {
                if (jobs[key] === coroutineContext[Job]) jobs.remove(key)
            }
            show(key, end)
        }
        jobs[key] = job
        job.start()
    }

    private suspend fun time(song: Song, lyrics: Lyrics, allowDownload: Boolean): TimingState {
        val key = song.fileKey
        val verses = VerseAligner.versesOf(lyrics.text)
        // A letra colada pela pessoa pode existir no acervo já com os tempos: são melhores do que os ouvidos.
        if (lyrics.rule == Lyrics.OWN) {
            val timed = try { archived(song) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            timed?.let { timesFrom(it, verses) }?.let {
                dao.saveVerseTimes(key, lyrics.text, it)
                return TimingState.Done
            }
        }
        val language = singingLanguage(verses) ?: languageOf(verses.joinToString("\n")).takeIf { !it.endsWith("-Latn") }.orEmpty().substringBefore('-')
        val pack = SpeechPack.of(language) ?: return TimingState.UnknownLanguage
        if (!allowDownload && !packs.has(pack)) return TimingState.NeedsDownload(pack.bytes)
        show(key, TimingState.Waiting)
        return turn.withLock {
            if (!packs.has(pack)) {
                show(key, TimingState.Downloading(0f))
                try {
                    packs.download(pack) { progress(key, TimingState.Downloading(percent(it))) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    return@withLock TimingState.DownloadFailed
                } finally {
                    _bytes.value = packs.bytes()
                }
            }
            show(key, TimingState.Listening(0f))
            val heard = listen(song, pack, language, verses) { progress(key, TimingState.Listening(percent(it))) }
            dao.saveVerseTimes(key, lyrics.text, heard?.let { Lyrics.HEARD + "\n" + it } ?: Lyrics.NOT_HEARD)
            if (heard == null) TimingState.NotHeard else TimingState.Done
        }
    }

    fun cancel(fileKey: String) { drop(fileKey); show(fileKey, TimingState.Cancelled) }

    /** A letra mudou: o que se ouviu para a outra não serve. */
    fun forget(fileKey: String) = drop(fileKey)

    private fun drop(fileKey: String) { _states.update { it - fileKey }; jobs.remove(fileKey)?.cancel() }

    fun deletePacks() {
        jobs.keys.toList().forEach(::cancel)
        scope.launch(Dispatchers.IO) { turn.withLock { packs.delete(); _bytes.value = packs.bytes() } }
    }

    /** Outro modelo foi baixado. */
    fun countBytes() { scope.launch(Dispatchers.IO) { _bytes.value = packs.bytes() }
    }
}

/** Ouve uma música inteira com os dois modelos: o que separa a voz e o que entende a fala. Tudo no próprio aparelho. */
class VerseListener(private val context: Context, private val packs: SpeechPacks) {
    suspend fun times(song: Song, pack: SpeechPack, language: String, verses: List<String>, onProgress: (Float) -> Unit): String? = withContext(Dispatchers.Default) {
        if (song.durationMs > LONGEST_MS) return@withContext null
        val asian = pack == SpeechPack.ASIAN
        val voice = SeparationModel(context).use { model ->
            val ears = VoiceEars(asian, mask = model::mask)
            var heardMs = 0.0
            readPcm(context, song, listOf(0L to Long.MAX_VALUE), {}) { rate, channels, next, samples ->
                repeat(samples / channels) {
                    val left = next().toFloat()
                    val right = if (channels > 1) next().toFloat() else left
                    repeat(channels - 2) { next() }
                    ears.add(rate, left, right)
                }
                heardMs += samples / channels * 1000.0 / rate
                onProgress((heardMs / song.durationMs.coerceAtLeast(1)).toFloat().coerceAtMost(1f) * SEPARATING)
            }
            ears.finish()
            ears.frames
        }
        ensureActive()
        val tokens = packs.tokens(pack).readLines().filter { it.isNotBlank() }.map { it.substringBeforeLast(' ') }
        val (from, count) = pack.piecesOf(language, tokens.size)
        val originals = if (asian) originalsOf(verses) else verses.map { null }
        val aligner = VerseAligner(SpeechPieces(tokens, from, count), verses.mapIndexed { i, verse -> if (originals[i] == null) verse else "" })
        val environment = OrtEnvironment.getEnvironment()
        OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            options.addConfigEntry("session.intra_op.allow_spinning", "0")
            environment.createSession(packs.model(pack).path, options).use { session ->
                val progress = { done: Float -> onProgress(SEPARATING + (0.97f - SEPARATING) * done) }
                if (asian) {
                    val about = session.metadata.customMetadata
                    fun numbers(name: String) = about.getValue(name).split(',').map { it.toFloat() }.toFloatArray()
                    val code = about.getValue("lang_$language").toInt()
                    val plain = about.getValue("without_itn").toInt()
                    hearAsianVoice(voice, tokens.size, numbers("neg_mean"), numbers("inv_stddev"), aligner, { input, length, take -> ensureActive(); session.askAsian(environment, input, length, code, plain, tokens.size, take) }, progress)
                } else {
                    hearVoice(voice, tokens.size, aligner, { input, length -> ensureActive(); session.ask(environment, input, length) }, progress)
                }
            }
        }
        onProgress(0.97f)
        val heard = aligner.align { ensureActive() }
        if (!VerseAligner.trusted(heard, pack.enough)) return@withContext null
        // A pronúncia de um verso aparece junto com ele.
        VerseAligner.toLrc(verses, heard.mapIndexed { i, own -> originals[i]?.let(heard::get) ?: own }, if (asian) ASIAN_FRAME_MS else VerseAligner.FRAME_MS)
    }

    private companion object {
        /** Quanto do trabalho é separar a voz. */
        const val SEPARATING = 0.5f
        /** Acima disso, a conta não cabe na memória de qualquer celular. */
        const val LONGEST_MS = 15 * 60_000L
    }
}

/** Uma pergunta ao modelo de fala: a chance de cada pedaço de palavra, em logaritmo, a cada 80 milésimos de segundo. */
internal fun OrtSession.ask(environment: OrtEnvironment, input: FloatArray, length: Int): FloatArray =
    OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), longArrayOf(1, VoiceEars.MELS.toLong(), length.toLong())).use { sound ->
        OnnxTensor.createTensor(environment, LongBuffer.wrap(longArrayOf(length.toLong())), longArrayOf(1)).use { size ->
            run(mapOf("audio_signal" to sound, "length" to size)).use { answer ->
                val out = (answer.get(0) as OnnxTensor).floatBuffer
                FloatArray(out.remaining()).also { out.get(it) }
            }
        }
    }

/** A mesma pergunta ao SenseVoice. As respostas são lidas direto da memória dele: são 25 mil notas a cada 60 milésimos. */
internal fun OrtSession.askAsian(environment: OrtEnvironment, input: FloatArray, length: Int, language: Int, plain: Int, answers: Int, take: (FloatBuffer) -> Unit) {
    fun number(value: Int) = OnnxTensor.createTensor(environment, IntBuffer.wrap(intArrayOf(value)), longArrayOf(1))
    OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), longArrayOf(1, length.toLong(), (input.size / length).toLong())).use { sound ->
        number(length).use { size ->
            number(language).use { spoken ->
                number(plain).use { style ->
                    run(mapOf("x" to sound, "x_length" to size, "language" to spoken, "text_norm" to style)).use { answer ->
                        // As quatro primeiras respostas são o idioma, a emoção, o tipo de som e o estilo do texto.
                        take((answer.get(0) as OnnxTensor).byteBuffer.asFloatBuffer().apply { position(4 * answers) }.slice())
                    }
                }
            }
        }
    }
}
