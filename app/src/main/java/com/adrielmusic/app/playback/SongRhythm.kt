package com.adrielmusic.app.playback

import android.content.Context
import com.adrielmusic.app.data.Rhythm
import com.adrielmusic.app.data.RhythmListener
import com.adrielmusic.app.data.Song
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Ouve três trechos da música, no próprio celular, e mede as batidas por minuto e a agitação. Só contas: nenhuma rede neural. */
class SongRhythm(private val context: Context) : RhythmListener {
    override suspend fun rhythmOf(song: Song): Rhythm {
        val durationUs = song.durationMs * 1000
        val windows = if (durationUs < 75_000_000) listOf(0L to 60_000_000L) else listOf(0.2, 0.45, 0.7).map { at -> (durationUs * at).toLong().let { it to it + 20_000_000 } }
        val meter = RhythmMeter()
        var resampler: Resampler? = null
        readPcm(context, song, windows, onPart = { resampler = null; meter.cut() }) { rate, channels, next, samples ->
            val to = resampler ?: Resampler(rate, RhythmMeter.RATE, meter::add).also { resampler = it }
            repeat(samples / channels) {
                var sum = 0.0
                repeat(channels) { sum += next() }
                to.add((sum / channels).toFloat())
            }
        }
        return meter.result()
    }
}

/**
 * Procura os ataques, os instantes em que algum instrumento começa, e de quanto em quanto tempo eles se repetem.
 * A agitação é o tanto de ataques fortes por segundo, que não muda com o volume da gravação.
 */
internal class RhythmMeter {
    private val parts = ArrayList<FloatArray>()
    private var data = FloatArray(1 shl 18)
    private var size = 0

    fun add(sample: Float) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = sample
    }

    /** Começa outro trecho da mesma música. */
    fun cut() {
        if (size >= RATE * 5) attacks(data.copyOf(size))?.let { parts += it }
        size = 0
    }

    fun result(): Rhythm {
        cut()
        if (parts.isEmpty()) return Rhythm(0, 0f)
        val energy = parts.sumOf { it.average() } / parts.size
        // A semelhança do som com ele mesmo, para cada espera possível entre uma batida e outra.
        val longest = (FRAMES * 60 / SLOWEST * HARMONICS).toInt() + 2
        val echo = DoubleArray(longest + 1)
        for (part in parts) {
            val sharp = sharpen(part)
            val whole = sharp.sumOf { it * it }
            if (whole <= 0) continue
            for (lag in 1..minOf(longest, sharp.size / 2)) {
                var sum = 0.0
                for (i in lag until sharp.size) sum += sharp[i] * sharp[i - lag]
                echo[lag] += sum / whole * sharp.size / (sharp.size - lag)
            }
        }
        fun at(lag: Double): Double { val i = lag.toInt(); return if (i + 1 > longest) 0.0 else echo[i] + (echo[i + 1] - echo[i]) * (lag - i) }
        var best = 0.0
        var beat = 0.0
        var clear = 0.0
        var bpm = SLOWEST
        while (bpm <= FASTEST) {
            val lag = FRAMES * 60 / bpm
            // Uma batida de verdade se repete também de duas em duas, de três em três…
            val comb = (1..HARMONICS).sumOf { at(lag * it) } / HARMONICS / parts.size
            // Quem ouve prefere marcar o pé perto de 120 por minuto.
            val score = comb * exp(-0.5 * (ln(bpm / 120) / ln(2.0) / 0.9).pow(2))
            if (score > best) { best = score; beat = bpm; clear = comb }
            bpm += 0.5
        }
        // Nos sons contínuos e no canto livre não há uma batida que valha.
        return Rhythm(if (clear < CLEAR || energy < 0.005) 0 else beat.roundToInt(), energy.toFloat())
    }

    /** Quanto o som cresce de um quadro para o outro, somando as faixas de frequência. Nulo no silêncio. */
    private fun attacks(x: FloatArray): FloatArray? {
        val level = sqrt(x.sumOf { (it * it).toDouble() } / x.size)
        if (level < 1e-4) return null
        val fft = Fft(WINDOW)
        val window = hann(WINDOW)
        val re = FloatArray(WINDOW)
        val im = FloatArray(WINDOW)
        var before = FloatArray(BANDS)
        val out = FloatArray((x.size - WINDOW) / HOP)
        for (frame in -1 until out.size) {
            val start = (frame + 1) * HOP
            for (i in 0 until WINDOW) { re[i] = (x[start + i] * window[i] / level).toFloat(); im[i] = 0f }
            fft.forward(re, im)
            val now = FloatArray(BANDS)
            for (band in 0 until BANDS) {
                var power = 0f
                for (k in edges[band] until edges[band + 1]) power += re[k] * re[k] + im[k] * im[k]
                now[band] = log10(1 + power)
            }
            if (frame >= 0) { var sum = 0f; for (band in 0 until BANDS) sum += max(0f, now[band] - before[band]); out[frame] = sum / BANDS }
            before = now
        }
        return out
    }

    /** Só o que passa da média dos quadros vizinhos. */
    private fun sharpen(x: FloatArray): DoubleArray {
        val sums = DoubleArray(x.size + 1)
        for (i in x.indices) sums[i + 1] = sums[i] + x[i]
        val out = DoubleArray(x.size) { i -> val a = max(0, i - AROUND); val b = minOf(x.size, i + AROUND + 1); max(0.0, x[i] - (sums[b] - sums[a]) / (b - a)) }
        val middle = out.average()
        return DoubleArray(out.size) { out[it] - middle }
    }

    companion object {
        const val RATE = 11_025
        private const val WINDOW = 512
        private const val HOP = 128
        private const val FRAMES = RATE / HOP.toDouble()
        private const val BANDS = 24
        private const val AROUND = 17
        private const val HARMONICS = 4
        /** Medido: com batida clara fica de 0,2 para cima; sem ela, abaixo de 0,07. */
        private const val CLEAR = 0.13
        private const val SLOWEST = 55.0
        private const val FASTEST = 200.0
        /** De 60 Hz a 5,5 kHz, faixas cada vez mais largas, como no ouvido. */
        private val edges = IntArray(BANDS + 1).also { e -> for (i in e.indices) { val hz = 60 * (5_500.0 / 60).pow(i / BANDS.toDouble()); e[i] = max(if (i == 0) 2 else e[i - 1] + 1, (hz * WINDOW / RATE).toInt()) } }
    }
}
