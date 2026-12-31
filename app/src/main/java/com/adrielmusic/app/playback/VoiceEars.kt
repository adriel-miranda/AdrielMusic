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
    mask: (FloatBuffer, FloatArray) -> Unit,
) {
    val frames = ArrayList<FloatArray>()
    private val separator = VoiceSeparator(mask)
    private var rate = 0
    private lateinit var toLeft: Resampler
    private lateinit var toRight: Resampler
    private val lefts = Samples()
    private val rights = Samples()
    /** A música original, em um canal, esperando o instrumental correspondente. */
    private val music = Samples()
    private val toSpeech = Resampler(VoiceSeparator.SAMPLE_RATE, RATE, ::speech)

    fun add(rate: Int, left: Float, right: Float) {
        if (this.rate == 0) {
            this.rate = rate
            toLeft = Resampler(rate, VoiceSeparator.SAMPLE_RATE, lefts::add)
            toRight = Resampler(rate, VoiceSeparator.SAMPLE_RATE, rights::add)
        }
        toLeft.add(left)
        toRight.add(right)
        separate()
    }

    fun finish() {
        if (rate == 0) return
        toLeft.finish()
        toRight.finish()
        separate()
        separator.finish()
        takeVoice()
        toSpeech.finish()
        if (!kaldi) repeat(WINDOW / 2) { speech(0f) }
    }

    private fun separate() {
        for (i in 0 until min(lefts.size, rights.size)) {
            music.add((lefts.data[i] + rights.data[i]) / 2)
            separator.add(lefts.data[i], rights.data[i])
        }
        // Os dois lados recebem sempre a mesma quantidade.
        lefts.size = 0
        rights.size = 0
        if (separator.ready > 0) takeVoice()
    }

    private fun takeVoice() {
        val count = min(separator.ready / 2, music.size)
        for (i in 0 until count) toSpeech.add(music.data[i] - (separator.output[2 * i] + separator.output[2 * i + 1]) / 2)
        music.drop(count)
        separator.ready = 0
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
        frames += mels(filters) { it + FLOOR }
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

    private inline fun mels(filters: List<Pair<Int, FloatArray>>, floor: (Float) -> Float) = FloatArray(MELS) { m ->
        val (first, weights) = filters[m]
        var sum = 0f
        for (k in weights.indices) { val at = first + k; sum += weights[k] * (re[at] * re[at] + im[at] * im[at]) }
        ln(floor(sum))
    }

    private class Samples {
        var data = FloatArray(1 shl 12)
        var size = 0
        fun add(x: Float) {
            if (size == data.size) data = data.copyOf(size * 2)
            data[size++] = x
        }
        fun drop(count: Int) { data.copyInto(data, 0, count, size); size -= count }
    }

    companion object {
        const val RATE = 16_000
        const val MELS = 80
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
        private val filters: List<Pair<Int, FloatArray>> by lazy {
            val top = 15 + ln(8.0) / ln(6.4) * 27
            val edges = DoubleArray(MELS + 2) { val mel = top * it / (MELS + 1); if (mel < 15) mel * 200 / 3 else 1000 * exp((mel - 15) * ln(6.4) / 27) }
            triangles(edges, { it }) { a, c -> 2 / (c - a) }
        }

        private val hamming = FloatArray(SPOKEN) { (0.54 - 0.46 * cos(2 * PI * it / (SPOKEN - 1))).toFloat() }

        /** Triângulos na escala mel do HTK, de 20 Hz a 8 kHz, com a mesma altura. */
        private val kaldiFilters: List<Pair<Int, FloatArray>> by lazy {
            fun mel(f: Double) = 1127 * ln(1 + f / 700)
            val low = mel(20.0)
            val step = (mel(RATE / 2.0) - low) / (MELS + 1)
            triangles(DoubleArray(MELS + 2) { low + step * it }, ::mel) { _, _ -> 1.0 }
        }

        private fun triangles(edges: DoubleArray, scale: (Double) -> Double, height: (Double, Double) -> Double) = List(MELS) { m ->
            val a = edges[m]; val b = edges[m + 1]; val c = edges[m + 2]
            val all = FloatArray(WINDOW / 2 + 1) { k -> val f = scale(k * RATE.toDouble() / WINDOW); (max(0.0, min((f - a) / (b - a), (c - f) / (c - b))) * height(a, c)).toFloat() }
            val first = all.indexOfFirst { it > 0 }.coerceAtLeast(0)
            first to all.copyOfRange(first, all.indexOfLast { it > 0 }.coerceAtLeast(first) + 1)
        }
    }
}
