package com.adrielmusic.app.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Os pesos para mudar a taxa de um som, cortando antes o que a nova não alcança. */
internal class SincWeights(private val from: Int, private val to: Int) {
    private val cut = min(1.0, to.toDouble() / from) * 0.97
    /** Quantas amostras de cada lado entram na conta. */
    val reach = (16 / cut).toInt()
    // Os pesos se repetem: 44,1 kHz para 16 kHz tem só 160 posições diferentes.
    private val turns = to / gcd(from, to)
    private val weights = Array(turns) { p ->
        val ratio = from.toDouble() / to
        val shift = p * ratio - (p * ratio).toInt()
        DoubleArray(2 * reach + 1) { k ->
            val t = k - reach - shift
            val sinc = if (t == 0.0) 1.0 else sin(PI * cut * t) / (PI * cut * t)
            cut * sinc * (0.5 + 0.5 * cos(PI * (t / (reach + 1)).coerceIn(-1.0, 1.0)))
        }
    }

    /** Os pesos da amostra nova número [i]. */
    operator fun get(i: Long) = weights[(i % turns).toInt()]
    /** A amostra original no centro dela. */
    fun center(i: Long) = i * from / to

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
}

/** Muda a taxa de um som que chega aos poucos; [emit] recebe cada amostra nova. */
internal class Resampler(private val from: Int, private val to: Int, private val emit: (Float) -> Unit) {
    private val weights = SincWeights(from, to)
    private val reach = weights.reach
    private var kept = FloatArray(1 shl 14)
    // Antes do começo há silêncio.
    private var size = reach
    /** Posição, na música, de kept[0]. */
    private var first = -reach.toLong()
    private var made = 0L

    fun add(x: Float) {
        if (from == to) return emit(x)
        if (size == kept.size) {
            val drop = (weights.center(made) - reach - first).toInt().coerceIn(0, size)
            kept.copyInto(kept, 0, drop, size)
            size -= drop
            first += drop
        }
        kept[size++] = x
        while (weights.center(made) + reach < first + size) {
            val at = (weights.center(made) - reach - first).toInt()
            val w = weights[made]
            var sum = 0.0
            for (k in w.indices) sum += w[k] * kept[at + k]
            made++
            emit(sum.toFloat())
        }
    }

    fun finish() { if (from != to) repeat(reach) { add(0f) } }
}
