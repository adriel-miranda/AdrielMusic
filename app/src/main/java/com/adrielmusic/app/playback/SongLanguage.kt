package com.adrielmusic.app.playback

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.Process
import com.adrielmusic.app.data.INSTRUMENTAL
import com.adrielmusic.app.data.LanguageListener
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.languageTag
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Baixa, para o som e a tela virem antes, mas um degrau acima da que prende o trabalho aos núcleos mais lentos do aparelho. */
internal const val LOW_PRIORITY = Process.THREAD_PRIORITY_BACKGROUND + Process.THREAD_PRIORITY_MORE_FAVORABLE

/**
 * Ouve trechos da música, no próprio celular, e diz em que idioma ela é cantada. Usa a parte do Whisper "base" (OpenAI, licença MIT)
 * que reconhece idiomas: do modelo inteiro ficaram o ouvido e só as notas dos 99 idiomas e a de "ninguém está falando".
 */
class SongLanguage(private val context: Context) : LanguageListener {
    // Uma linha só, com prioridade baixa, que as da rede herdam: o som e a tela vêm antes.
    private val worker = Executors.newSingleThreadExecutor { work -> Thread({ Process.setThreadPriority(LOW_PRIORITY); work.run() }, "idioma") }.asCoroutineDispatcher()
    private val environment = OrtEnvironment.getEnvironment()
    private var session: OrtSession? = null
    private var separation: SeparationModel? = null

    override suspend fun languageOf(song: Song, expected: String): String = withContext(worker) {
        val network = session ?: open().also { session = it }
        val short = song.durationMs < SHORT_MS
        fun windowsOf(round: List<Double>) = if (short) listOf(0L to PART_US) else round.map { at -> (song.durationMs * 1000 * at).toLong().let { it to it + PART_US } }
        // Separar a voz é o que mais demora. Quando a música inteira já diz o idioma com folga, não é preciso.
        if (!short) {
            val whole = ArrayList<FloatArray>()
            for (window in windowsOf(ROUNDS[0])) {
                ensureActive()
                var part: Part? = null
                readPcm(context, song, listOf(window), onPart = { part = Part(null) }) { rate, channels, next, samples -> part!!.add(rate, channels, next, samples) }
                part?.finish()?.let { (music, _) -> whole += scores(network, music) }
            }
            quick(whole).let { if (it.isNotEmpty()) return@withContext it }
        }
        val separator = separation ?: SeparationModel(context).also { separation = it }
        val heard = ArrayList<Excerpt>()
        for (round in ROUNDS) {
            val windows = windowsOf(round)
            var part: Part? = null
            fun close() { part?.let { p -> p.finish()?.let { (music, voice) -> heard += Excerpt(scores(network, music), scores(network, voice), loudness(voice) / (loudness(music) + 1e-6f)) } } }
            for (window in windows) {
                ensureActive()
                readPcm(context, song, listOf(window), onPart = { part = Part(separator) }) { rate, channels, next, samples -> part!!.add(rate, channels, next, samples) }
                close()
            }
            val last = round === ROUNDS.last() || short
            decide(heard, last, expected).let { if (it.isNotEmpty() || last) return@withContext it }
        }
        ""
    }

    /** O modelo vem comprimido no app. Aberto a partir de um arquivo, ele não passa pela memória limitada do Java. */
    private fun open(): OrtSession {
        val file = File.createTempFile("idioma", ".onnx", context.cacheDir)
        try {
            context.assets.open("idioma.onnx").use { input -> file.outputStream().use { input.copyTo(it) } }
            return OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
                options.addConfigEntry("session.intra_op.allow_spinning", "0")
                environment.createSession(file.path, options)
            }
        } finally {
            file.delete()
        }
    }

    private fun scores(network: OrtSession, sound: FloatArray): FloatArray {
        val input = ByteBuffer.allocateDirect(MELS * FRAMES * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        input.put(whisperMel(sound)).rewind()
        OnnxTensor.createTensor(environment, input, longArrayOf(1, MELS.toLong(), FRAMES.toLong())).use { mel ->
            return network.run(mapOf("e_mel" to mel)).use { (it.get(0) as OnnxTensor).floatBuffer.let { out -> FloatArray(out.remaining()).also(out::get) } }
        }
    }

    override fun close() {
        worker.executor.execute { session?.close(); separation?.close() }
        worker.close()
    }

    /** Um trecho de 30 segundos: a música em um canal e só a voz. */
    private class Part(separator: SeparationModel?) {
        private val music = Sound()
        private val voice = Sound()
        private val voiceOnly = separator?.let { VoiceOnly(it::mask, voice::add) }
        private var toSpeech: Resampler? = null
        private var taken = 0

        fun add(rate: Int, channels: Int, next: () -> Double, samples: Int) {
            val to = toSpeech ?: Resampler(rate, VoiceOnly.RATE, music::add).also { toSpeech = it }
            repeat(samples / channels) {
                val left = next().toFloat()
                val right = if (channels > 1) next().toFloat() else left
                repeat(channels - 2) { next() }
                if (taken++ < rate * SECONDS) { to.add((left + right) / 2); voiceOnly?.add(rate, left, right) }
            }
        }

        fun finish(): Pair<FloatArray, FloatArray>? {
            val to = toSpeech ?: return null
            voiceOnly?.finish()
            to.finish()
            return music.data to voice.data
        }
    }

    private class Sound {
        val data = FloatArray(VoiceOnly.RATE * SECONDS)
        private var size = 0
        fun add(x: Float) { if (size < data.size) data[size++] = x }
    }

    /** As notas da rede para a música inteira e só para a voz, e o quanto a voz aparece. */
    internal class Excerpt(val music: FloatArray, val voice: FloatArray, val presence: Float)

    internal companion object {
        const val SECONDS = 30
        /** Trechos da primeira rodada. */
        private const val EARLY = 2
        const val MELS = 80
        const val FRAMES = 3000
        private const val WINDOW = 400
        private const val HOP = 160
        private const val BINS = WINDOW / 2 + 1
        private const val PART_US = SECONDS * 1_000_000L
        private const val SHORT_MS = 45_000L
        /** Onde ouvir. Os trechos seguintes só entram quando os anteriores não bastam. */
        private val ROUNDS = listOf(listOf(0.12, 0.52), listOf(0.32, 0.72), listOf(0.22, 0.42, 0.62, 0.82))

        /** Na ordem das respostas da rede; a última, à parte, diz que ninguém está falando. */
        val LANGUAGES = ("en zh de es ru ko fr ja pt tr pl ca nl ar sv it id hi fi vi he uk el ms cs ro da hu ta no th ur hr bg lt la mi ml cy sk te fa lv bn sr az sl kn et mk br eu is hy ne mn bs kk sq sw gl mr pa " +
            "si km sn yo so af oc ka be tg sd gu am yi lo uz fo ht ps tk nn mt sa lb my bo tl mg as tt haw ln ha ba jw su").split(' ')
        /** Idiomas em que a rede despeja os sons que não entende: nas medições, quase nunca eram eles. */
        private val DOUBTFUL = "la jw nn haw sn km br cy yo mi ln si sa bo tk ba tt mt fo oc eu gl su mg".split(' ').mapTo(HashSet(), LANGUAGES::indexOf)
        private const val PRESENT = 0.12f
        private const val SURE = 0.5f
        /** Com só dois trechos ouvidos, é preciso mais folga; sem separar a voz, mais ainda. */
        private const val SURE_EARLY = 0.7f
        private const val SURE_QUICK = 0.8f
        /** Basta quando é o idioma do título. */
        private const val EXPECTED = 0.3f
        private const val EXPECTED_LAST = 0.12f
        /** Basta quando tudo já foi ouvido e nenhum outro idioma chega perto. */
        private const val LIKELY = 0.38f
        private const val SILENT = 0.7f

        fun loudness(x: FloatArray): Float { var sum = 0.0; for (v in x) sum += v * v; return sqrt(sum / x.size).toFloat() }

        private fun shares(scores: FloatArray, count: Int): FloatArray {
            var top = Float.NEGATIVE_INFINITY
            for (i in 0 until count) top = max(top, scores[i])
            val out = FloatArray(count) { exp(scores[it] - top) }
            val sum = out.sum()
            return FloatArray(count) { out[it] / sum }
        }

        /** O idioma, "zxx" para as instrumentais ou vazio quando não há certeza. Só quem ouviu tudo, no [last], pode dizer que não há voz. */
        fun decide(heard: List<Excerpt>, last: Boolean, expected: String = ""): String {
            val sung = heard.filter { it.presence >= PRESENT }
            val total = FloatArray(LANGUAGES.size)
            for (e in sung) for (part in listOf(e.music, e.voice)) shares(part, LANGUAGES.size).forEachIndexed { i, share -> total[i] += share / (2 * sung.size) }
            val (best, second) = total.indices.sortedByDescending { total[it] }
            // O inglês é o que a rede responde quando não entende, e os títulos em inglês são de todos: essa pista não conta.
            if (expected.isNotEmpty() && expected != "en" && heard.size > EARLY && best !in DOUBTFUL && languageTag(LANGUAGES[best]) == expected && total[best] >= if (last) EXPECTED_LAST else EXPECTED) return expected
            val clear = total[best] >= (if (last || heard.size > EARLY) SURE else SURE_EARLY) || last && total[best] >= LIKELY && total[best] >= 3 * total[second]
            if (clear) return if (best in DOUBTFUL) "" else languageTag(LANGUAGES[best])
            val silent = last && heard.isNotEmpty() && heard.map { it.presence }.average() < PRESENT && heard.map { shares(it.voice, LANGUAGES.size + 1).last() }.average() > SILENT
            return if (silent) INSTRUMENTAL else ""
        }

        /** O idioma que a música inteira, com os instrumentos, já mostra com folga; vazio se é preciso ouvir melhor. */
        fun quick(parts: List<FloatArray>): String {
            if (parts.size < EARLY) return ""
            val total = FloatArray(LANGUAGES.size)
            for (part in parts) shares(part, LANGUAGES.size).forEachIndexed { i, share -> total[i] += share / parts.size }
            val best = total.indices.maxBy { total[it] }
            return if (total[best] >= SURE_QUICK && best !in DOUBTFUL) languageTag(LANGUAGES[best]) else ""
        }

        /** Triângulos na escala mel de Slaney, de 0 a 8 kHz, com área igual. */
        private val filters: List<Pair<Int, FloatArray>> by lazy {
            val top = 15 + ln(8.0) / ln(6.4) * 27
            val edges = DoubleArray(MELS + 2) { val mel = top * it / (MELS + 1); if (mel < 15) mel * 200 / 3 else 1000 * exp((mel - 15) * ln(6.4) / 27) }
            List(MELS) { m ->
                val a = edges[m]; val b = edges[m + 1]; val c = edges[m + 2]
                val all = FloatArray(BINS) { k -> val f = k * VoiceOnly.RATE.toDouble() / WINDOW; (max(0.0, min((f - a) / (b - a), (c - f) / (c - b))) * 2 / (c - a)).toFloat() }
                val first = all.indexOfFirst { it > 0 }.coerceAtLeast(0)
                first to all.copyOfRange(first, all.indexOfLast { it > 0 }.coerceAtLeast(first) + 1)
            }
        }

        /** O som de 30 segundos como o Whisper aprendeu: 80 faixas, uma depois da outra, com um quadro a cada 10 milésimos. */
        fun whisperMel(sound: FloatArray): FloatArray {
            val out = FloatArray(MELS * FRAMES)
            val spectrum = Spectrum400()
            val frame = FloatArray(WINDOW)
            val window = FloatArray(WINDOW) { (0.5 - 0.5 * cos(2 * PI * it / WINDOW)).toFloat() }
            var top = Float.NEGATIVE_INFINITY
            for (t in 0 until FRAMES) {
                // Antes do começo, o som é espelhado.
                for (i in 0 until WINDOW) frame[i] = (sound.getOrElse(abs(t * HOP + i - WINDOW / 2)) { 0f }) * window[i]
                val power = spectrum.power(frame)
                for (m in 0 until MELS) {
                    val (first, weights) = filters[m]
                    var sum = 0f
                    for (k in weights.indices) sum += weights[k] * power[first + k]
                    val value = log10(max(sum, 1e-10f))
                    out[m * FRAMES + t] = value
                    top = max(top, value)
                }
            }
            for (i in out.indices) out[i] = (max(out[i], top - 8) + 4) / 4
            return out
        }
    }

    /** O espectro de 400 amostras: 25 transformadas de 16, juntadas no fim. */
    private class Spectrum400 {
        private val fft = Fft(16)
        private val re = Array(25) { FloatArray(16) }
        private val im = Array(25) { FloatArray(16) }
        private val cosines = FloatArray(WINDOW) { cos(2 * PI * it / WINDOW).toFloat() }
        private val sines = FloatArray(WINDOW) { -sin(2 * PI * it / WINDOW).toFloat() }
        private val out = FloatArray(BINS)

        fun power(x: FloatArray): FloatArray {
            for (r in 0 until 25) {
                for (n in 0 until 16) { re[r][n] = x[r + 25 * n]; im[r][n] = 0f }
                fft.forward(re[r], im[r])
            }
            for (k in 0 until BINS) {
                var a = 0f
                var b = 0f
                for (r in 0 until 25) {
                    val c = cosines[r * k % WINDOW]; val s = sines[r * k % WINDOW]
                    val x1 = re[r][k and 15]; val y1 = im[r][k and 15]
                    a += x1 * c - y1 * s
                    b += x1 * s + y1 * c
                }
                out[k] = a * a + b * b
            }
            return out
        }
    }
}
