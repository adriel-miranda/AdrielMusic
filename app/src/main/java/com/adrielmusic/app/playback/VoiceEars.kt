package com.adrielmusic.app.playback

import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * Tira os instrumentos da música e descreve a voz que sobrou do jeito que os modelos de fala entendem: 80 faixas de
 * frequência a cada 10 milésimos de segundo.
 */
internal class VoiceEars(
    /** O SenseVoice aprendeu com a descrição do Kaldi; o FastConformer, com a do NeMo. */
    private val kaldi: Boolean = false,
    private val bands: Int = MELS,
    /** Nulo para ouvir a música inteira, com os instrumentos. */
    mask: ((FloatBuffer, FloatArray) -> Unit)?,
) {
    val frames = ArrayList<FloatArray>()
    private val voice = mask?.let { VoiceOnly(it, ::speech) }
    private var music: Resampler? = null

    fun add(rate: Int, left: Float, right: Float) {
        if (voice != null) voice.add(rate, left, right) else (music ?: Resampler(rate, RATE, ::speech).also { music = it }).add((left + right) / 2)
    }

    fun finish() {
        if (voice != null) { if (!voice.finish()) return } else (music ?: return).finish()
        if (!kaldi) repeat(WINDOW / 2) { speech(0f) }
    }

    // ---- Descrição da voz ----

    private val fft = Fft(WINDOW)
    private val part = FloatArray(WINDOW)
    // No NeMo, o primeiro quadro é centrado no começo da música; no Kaldi, ele começa ali.
    private var filled = if (kaldi) 0 else WINDOW / 2
    private var before = 0f
    private val re = FloatArray(WINDOW)
    private val im = FloatArray(WINDOW)

    private fun speech(x: Float) {
        if (kaldi) return speechKaldi(x)
        part[filled++] = x - 0.97f * before
        before = x
        if (filled < WINDOW) return
        for (i in 0 until WINDOW) { re[i] = part[i] * shape[i]; im[i] = 0f }
        fft.forward(re, im)
        frames += mels(if (bands == MELS) filters else wideFilters) { it + FLOOR }
        part.copyInto(part, 0, HOP, WINDOW)
        filled -= HOP
    }

    private fun speechKaldi(x: Float) {
        part[filled++] = x * 32_768
        if (filled < SPOKEN) return
        var mean = 0f
        for (i in 0 until SPOKEN) mean += part[i]
        mean /= SPOKEN
        re.fill(0f)
        im.fill(0f)
        for (i in 0 until SPOKEN) re[i] = ((part[i] - mean) - 0.97f * (part[max(0, i - 1)] - mean)) * hamming[i]
        fft.forward(re, im)
        frames += mels(kaldiFilters) { max(it, 1.1920929e-7f) }
        part.copyInto(part, 0, HOP, SPOKEN)
        filled -= HOP
    }

    private inline fun mels(filters: List<Pair<Int, FloatArray>>, floor: (Float) -> Float) = FloatArray(filters.size) { m ->
        val (first, weights) = filters[m]
        var sum = 0f
        for (k in weights.indices) { val at = first + k; sum += weights[k] * (re[at] * re[at] + im[at] * im[at]) }
        ln(floor(sum))
    }

    companion object {
        const val RATE = VoiceOnly.RATE
        const val MELS = 80
        /** O Parakeet ouve com mais detalhe. */
        const val WIDE = 128
        private const val WINDOW = 512
        private const val HOP = 160
        /** A janela de 25 milésimos fica no meio das 512 amostras. */
        private const val SPOKEN = 400
        private const val FLOOR = 5.9604645e-8f

        private val shape = FloatArray(WINDOW) { i ->
            val at = i - (WINDOW - SPOKEN) / 2
            if (at in 0 until SPOKEN) (0.5 - 0.5 * cos(2 * PI * at / (SPOKEN - 1))).toFloat() else 0f
        }

        /** Triângulos na escala mel de Slaney, de 0 a 8 kHz, com área igual. */
        private val filters by lazy { slaney(MELS) }
        private val wideFilters by lazy { slaney(WIDE) }

        private fun slaney(bands: Int): List<Pair<Int, FloatArray>> {
            val top = 15 + ln(8.0) / ln(6.4) * 27
            val edges = DoubleArray(bands + 2) { val mel = top * it / (bands + 1); if (mel < 15) mel * 200 / 3 else 1000 * exp((mel - 15) * ln(6.4) / 27) }
            return triangles(edges, { it }) { a, c -> 2 / (c - a) }
        }

        private val hamming = FloatArray(SPOKEN) { (0.54 - 0.46 * cos(2 * PI * it / (SPOKEN - 1))).toFloat() }

        /** Triângulos na escala mel do HTK, de 20 Hz a 8 kHz, com a mesma altura. */
        private val kaldiFilters: List<Pair<Int, FloatArray>> by lazy {
            fun mel(f: Double) = 1127 * ln(1 + f / 700)
            val low = mel(20.0)
            val step = (mel(RATE / 2.0) - low) / (MELS + 1)
            triangles(DoubleArray(MELS + 2) { low + step * it }, ::mel) { _, _ -> 1.0 }
        }

        private fun triangles(edges: DoubleArray, scale: (Double) -> Double, height: (Double, Double) -> Double) = List(edges.size - 2) { m ->
            val a = edges[m]; val b = edges[m + 1]; val c = edges[m + 2]
            val all = FloatArray(WINDOW / 2 + 1) { k -> val f = scale(k * RATE.toDouble() / WINDOW); (max(0.0, min((f - a) / (b - a), (c - f) / (c - b))) * height(a, c)).toFloat() }
            val first = all.indexOfFirst { it > 0 }.coerceAtLeast(0)
            first to all.copyOfRange(first, all.indexOfLast { it > 0 }.coerceAtLeast(first) + 1)
        }
    }
}
