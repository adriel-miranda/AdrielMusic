package com.adrielmusic.app.playback

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.os.Process
import com.adrielmusic.app.data.GenreListener
import com.adrielmusic.app.data.Song
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Ouve quatro trechos da música, no próprio celular, com a rede neural Discogs-EffNet (Music Technology Group, UPF,
 * CC BY-NC-SA 4.0). A rede conhece mais gêneros, mas só vale o palpite nos seis em que ela acertou bem nos testes, e com folga.
 */
class SongGenre(private val context: Context) : GenreListener {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(2)
        // Entre uma música e outra as threads dormem, em vez de girar à toa gastando bateria.
        options.addConfigEntry("session.intra_op.allow_spinning", "0")
        environment.createSession(context.assets.open("genero.onnx").use { it.readBytes() }, options)
    }

    override suspend fun genreOf(song: Song): String {
        val durationUs = song.durationMs * 1000
        val windows = if (durationUs < 60_000_000) listOf(0L to Long.MAX_VALUE) else listOf(0.2, 0.38, 0.56, 0.74).map { at -> (durationUs * at).toLong().let { it to it + PART_US } }
        val parts = mutableListOf<MonoPart>()
        readPcm(context, song, windows, onPart = { parts += MonoPart() }) { rate, channels, next, samples -> parts.last().add(rate, channels, next, samples) }
        val patches = parts.flatMap { patches(logMel(resample(it.samples(), it.rate, RATE))) }
        return if (patches.isEmpty()) "" else guess(scores(patches))
    }

    private fun scores(patches: List<FloatArray>): FloatArray {
        val before = Process.getThreadPriority(Process.myTid())
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        try {
            val input = ByteBuffer.allocateDirect(patches.size * PATCH * MELS * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
            patches.forEach(input::put)
            input.rewind()
            OnnxTensor.createTensor(environment, input, longArrayOf(patches.size.toLong(), PATCH.toLong(), MELS.toLong())).use { x ->
                return session.run(mapOf("melspectrogram" to x)).use { (it.get(0) as OnnxTensor).floatBuffer.let { out -> FloatArray(out.remaining()).also(out::get) } }
            }
        } finally {
            Process.setThreadPriority(before)
        }
    }

    override fun close() = session.close()

    /** Um trecho em um só canal. */
    private class MonoPart {
        var rate = RATE
            private set
        private var data = FloatArray(500_000)
        private var size = 0

        fun add(rate: Int, channels: Int, next: () -> Double, samples: Int) {
            this.rate = rate
            repeat(samples / channels) {
                var sum = 0.0
                repeat(channels) { sum += next() }
                // Uma música curta é lida inteira, mas um minuto basta.
                if (size < rate * 60) {
                    if (size == data.size) data = data.copyOf(size * 2)
                    data[size++] = (sum / channels).toFloat()
                }
            }
        }

        fun samples(): FloatArray = data.copyOf(size)
    }

    internal companion object {
        const val RATE = 16_000
        const val MELS = 96
        /** Quadros que a rede ouve de cada vez, cerca de 2 segundos. */
        const val PATCH = 128
        private const val WINDOW = 512
        private const val HOP = 256
        private const val PART_US = 10_400_000L

        /** Na ordem das respostas da rede. */
        val NAMES = listOf(
            "Blues", "Bossa nova", "Clássica", "Country", "Eletrônica", "Folk", "Forró", "Funk", "Gospel", "Indie", "Jazz", "K-pop", "Latina", "MPB", "Metal", "Pop", "Punk", "R&B", "Rap",
            "Reggae", "Reggaeton", "Rock", "Samba", "Soul", "Trap", "Trilha sonora",
        )
        /** Os que ela reconheceu melhor. Em 232 músicas separadas para a medição, 75% destes palpites estavam certos. */
        private val TRUSTED = setOf("Metal", "Punk", "Rap", "Jazz", "Reggae", "Clássica")
        private const val MARGIN = 0.5f

        fun guess(scores: FloatArray): String {
            val best = scores.indices.maxBy { scores[it] }
            val second = scores.indices.filter { it != best }.maxOf { scores[it] }
            return NAMES[best].takeIf { it in TRUSTED && scores[best] - second >= MARGIN }.orEmpty()
        }

        fun patches(mel: List<FloatArray>): List<FloatArray> = mel.chunked(PATCH).filter { it.size == PATCH }.map { frames -> FloatArray(PATCH * MELS) { frames[it / MELS][it % MELS] } }

        fun resample(x: FloatArray, from: Int, to: Int): FloatArray {
            if (from == to) return x
            val weights = SincWeights(from, to)
            return FloatArray((x.size.toLong() * to / from).toInt()) { i ->
                val w = weights[i.toLong()]
                val first = weights.center(i.toLong()).toInt() - weights.reach
                var sum = 0.0
                for (k in max(0, -first)..min(w.size - 1, x.size - 1 - first)) sum += w[k] * x[first + k]
                sum.toFloat()
            }
        }

        private fun hz(mel: Double) = if (mel < 15) mel * 200 / 3 else 1000 * exp((mel - 15) * ln(6.4) / 27)

        /** Triângulos na escala mel de Slaney, de 0 a 8 kHz, com área igual. */
        private val filters: List<Pair<Int, FloatArray>> by lazy {
            val top = 15 + ln(8.0) / ln(6.4) * 27
            val edges = DoubleArray(MELS + 2) { hz(top * it / (MELS + 1)) }
            List(MELS) { m ->
                val (a, b, c) = Triple(edges[m], edges[m + 1], edges[m + 2])
                val all = FloatArray(WINDOW / 2 + 1) { k -> val f = k * RATE.toDouble() / WINDOW; (max(0.0, min((f - a) / (b - a), (c - f) / (c - b))) * 2 / (c - a)).toFloat() }
                val first = all.indexOfFirst { it > 0 }.coerceAtLeast(0)
                first to all.copyOfRange(first, all.indexOfLast { it > 0 }.coerceAtLeast(first) + 1)
            }
        }

        /** O som em 96 faixas de frequência, em decibéis, como a rede aprendeu. */
        fun logMel(x: FloatArray): List<FloatArray> {
            val fft = Fft(WINDOW)
            val window = hann(WINDOW)
            val re = FloatArray(WINDOW)
            val im = FloatArray(WINDOW)
            val power = FloatArray(WINDOW / 2 + 1)
            return List(((x.size - WINDOW) / HOP + 1).coerceAtLeast(0)) { frame ->
                for (i in 0 until WINDOW) { re[i] = x[frame * HOP + i] * window[i]; im[i] = 0f }
                fft.forward(re, im)
                for (k in power.indices) power[k] = re[k] * re[k] + im[k] * im[k]
                FloatArray(MELS) { m ->
                    val (first, weights) = filters[m]
                    var sum = 0f
                    for (k in weights.indices) sum += weights[k] * power[first + k]
                    log10(1 + 10_000 * sum)
                }
            }
        }
    }
}
