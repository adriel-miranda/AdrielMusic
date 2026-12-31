package com.adrielmusic.app.playback

import java.nio.FloatBuffer
import kotlin.math.min

/** Tira os instrumentos da música e entrega a voz que sobrou, em um canal, a 16 mil amostras por segundo. */
internal class VoiceOnly(mask: (FloatBuffer, FloatArray) -> Unit, onVoice: (Float) -> Unit) {
    private val separator = VoiceSeparator(mask)
    private var rate = 0
    private lateinit var toLeft: Resampler
    private lateinit var toRight: Resampler
    private val lefts = Samples()
    private val rights = Samples()
    /** A música original, em um canal, esperando o instrumental correspondente. */
    private val music = Samples()
    private val toSpeech = Resampler(VoiceSeparator.SAMPLE_RATE, RATE, onVoice)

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

    /** Falso quando não havia som nenhum. */
    fun finish(): Boolean {
        if (rate == 0) return false
        toLeft.finish()
        toRight.finish()
        separate()
        separator.finish()
        takeVoice()
        toSpeech.finish()
        return true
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
    }
}
