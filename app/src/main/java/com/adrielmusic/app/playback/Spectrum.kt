package com.adrielmusic.app.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Transformada rápida de Fourier de tamanho [n] (potência de 2), feita no próprio vetor. */
class Fft(private val n: Int) {
    private val cosines = FloatArray(n / 2) { cos(2 * PI * it / n).toFloat() }
    private val sines = FloatArray(n / 2) { -sin(2 * PI * it / n).toFloat() }
    private val reversed = IntArray(n).also { r -> for (i in 1 until n) r[i] = (r[i shr 1] shr 1) or (if (i and 1 == 1) n shr 1 else 0) }

    fun forward(re: FloatArray, im: FloatArray) {
        for (i in 0 until n) {
            val j = reversed[i]
            if (j > i) {
                val a = re[i]; re[i] = re[j]; re[j] = a
                val b = im[i]; im[i] = im[j]; im[j] = b
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            for (start in 0 until n step size) {
                var k = 0
                for (a in start until start + half) {
                    val b = a + half
                    val x = re[b] * cosines[k] - im[b] * sines[k]
                    val y = re[b] * sines[k] + im[b] * cosines[k]
                    re[b] = re[a] - x; im[b] = im[a] - y
                    re[a] += x; im[a] += y
                    k += step
                }
            }
            size *= 2
        }
    }

    /** Sem dividir por [n]. */
    fun inverse(re: FloatArray, im: FloatArray) = forward(im, re)
}

/** Janela de Hann. Com passo de um quarto, os quadrados somam sempre [HANN_SUM]. */
fun hann(n: Int) = FloatArray(n) { (0.5 - 0.5 * cos(2 * PI * it / n)).toFloat() }

const val HANN_SUM = 1.5f
