package com.adrielmusic.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Quanto da voz tirar agora, compartilhado pelos tocadores. */
class VoiceState {
    /** 0 = música como ela é; 1 = o máximo que dá para tirar. */
    @Volatile var amount = 0f

    /** Gravação igual nos dois lados: não dá para achar a voz pelo centro, então nada é tirado. */
    private val _mono = MutableStateFlow(false)
    val mono = _mono.asStateFlow()
    @Volatile private var decided = false

    fun songChanged() { decided = false; _mono.value = false }

    internal val undecided get() = !decided
    internal fun decide(mono: Boolean) { decided = true; _mono.value = mono }
}

/**
 * Reduz na hora a voz de uma música estéreo. A voz costuma ser gravada igual nos dois lados: em cada
 * frequência, tira o que os lados têm em comum, deixando os graves (baixo e bumbo) como estão.
 */
class CenterCut(sampleRate: Int) {
    private val fft = Fft(SIZE)
    private val window = hann(SIZE)
    private val band = FloatArray(SIZE / 2 + 1) { k ->
        val f = k * sampleRate.toFloat() / SIZE
        ((f - 136) / 68).coerceIn(0f, 1f) * ((14_300 - f) / 3_300).coerceIn(0f, 1f)
    }
    private val left = FloatArray(SIZE)
    private val right = FloatArray(SIZE)
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private val sumLeft = FloatArray(SIZE)
    private val sumRight = FloatArray(SIZE)
    private var filled = 0
    /** Amostras do começo da soma que já saíram antes de a redução ligar. */
    private var skip = 0
    private var amount = 0f
    private var idle = 0
    private var active = false

    /** Amostras que entraram e ainda não saíram. */
    var pending = 0
        private set

    /** Amostras prontas, intercaladas. Quem lê zera [ready]. */
    var output = FloatArray(4 * SIZE)
        private set
    var ready = 0

    fun reset(target: Float) {
        for (a in arrayOf(left, right, sumLeft, sumRight)) a.fill(0f)
        filled = 0; skip = 0; pending = 0; ready = 0; idle = 0
        active = false
        // No começo da música ou depois de um salto não há troca a suavizar.
        amount = target
    }

    fun add(l: Float, r: Float, target: Float) {
        if (!active) {
            if (target == 0f) { remember(l, r); emit(l, r); return }
            start()
        }
        left[KEEP + filled] = l
        right[KEEP + filled] = r
        pending++
        if (++filled == HOP) frame(target)
    }

    /** No fim da música, solta o que falta. */
    fun finish() {
        if (!active) return
        val end = ready / 2 + pending
        idle = Int.MIN_VALUE // As janelas a seguir são completadas com silêncio: não vale voltar ao som direto.
        while (ready / 2 < end) { left.fill(0f, KEEP + filled); right.fill(0f, KEEP + filled); frame(amount) }
        ready = end * 2
        pending = 0
        active = false
    }

    private fun remember(l: Float, r: Float) {
        // Desligado, o vetor funciona em círculo; só é posto em ordem quando a redução começa.
        left[filled] = l
        right[filled] = r
        filled = (filled + 1) % KEEP
    }

    private fun start() {
        for (a in arrayOf(left, right)) {
            val ordered = FloatArray(KEEP) { a[(filled + it) % KEEP] }
            ordered.copyInto(a)
        }
        sumLeft.fill(0f); sumRight.fill(0f)
        filled = 0; idle = 0; pending = 0
        skip = KEEP
        active = true
    }

    private fun frame(target: Float) {
        val step = 1f / 16
        amount = if (target > amount) minOf(target, amount + step) else maxOf(target, amount - step)
        for (i in 0 until SIZE) { re[i] = left[i] * window[i]; im[i] = right[i] * window[i] }
        if (amount > 0f) cut() else for (i in 0 until SIZE) { re[i] *= SIZE.toFloat(); im[i] *= SIZE.toFloat() }
        val scale = 1f / (SIZE * HANN_SUM)
        for (i in 0 until SIZE) { sumLeft[i] += re[i] * window[i] * scale; sumRight[i] += im[i] * window[i] * scale }
        for (i in 0 until HOP) if (skip > 0) skip-- else { emit(sumLeft[i], sumRight[i]); pending-- }
        for (a in arrayOf(sumLeft, sumRight, left, right)) { a.copyInto(a, 0, HOP, SIZE); a.fill(0f, KEEP) }
        filled = 0
        idle = if (amount == 0f && target == 0f) idle + 1 else 0
        if (idle >= SIZE / HOP) stop()
    }

    /** As últimas janelas já saíram sem mudança: o que falta sai como entrou. */
    private fun stop() {
        for (i in KEEP - pending until KEEP) emit(left[i], right[i])
        pending = 0
        filled = 0
        active = false
    }

    private fun cut() {
        fft.forward(re, im)
        // Os dois lados foram juntos na mesma conta: um como parte real, outro como imaginária.
        for (k in 1 until SIZE / 2) {
            val gain = band[k] * amount
            if (gain == 0f) continue
            val m = SIZE - k
            val lr = (re[k] + re[m]) / 2; val li = (im[k] - im[m]) / 2
            val rr = (im[k] + im[m]) / 2; val ri = (re[m] - re[k]) / 2
            val common = 2 * (lr * rr + li * ri) / (lr * lr + li * li + rr * rr + ri * ri + 1e-9f)
            val g = (common * 1.2f).coerceIn(0f, 1f) * gain / 2
            val cr = (lr + rr) * g; val ci = (li + ri) * g
            // Tirar o mesmo de um lado e do outro.
            re[k] -= cr - ci; im[k] -= ci + cr
            re[m] -= cr + ci; im[m] -= cr - ci
        }
        fft.inverse(re, im)
    }

    private fun emit(l: Float, r: Float) {
        if (ready + 2 > output.size) output = output.copyOf(output.size * 2)
        output[ready++] = l
        output[ready++] = r
    }

    companion object {
        const val SIZE = 2048
        const val HOP = SIZE / 4
        const val KEEP = SIZE - HOP
    }
}

/** Aplica a redução de voz enquanto a música toca. [reports]: só o tocador principal diz se a gravação é mono. */
@OptIn(UnstableApi::class)
class VoiceProcessor(private val state: VoiceState, private val reports: Boolean) : BaseAudioProcessor() {
    private var cut: CenterCut? = null
    private var frames = 0L
    private var side = 0.0
    private var total = 0.0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    private val target get() = if (state.mono.value) 0f else state.amount

    override fun onFlush() {
        cut = if (inputAudioFormat.channelCount == 2) CenterCut(inputAudioFormat.sampleRate).apply { reset(target) } else null
        frames = 0; side = 0.0; total = 0.0
    }

    override fun onReset() { cut = null }

    override fun queueInput(input: ByteBuffer) {
        if (!input.hasRemaining()) return
        val c = cut
        if (c == null) {
            if (reports && inputAudioFormat.channelCount == 1 && state.undecided) state.decide(mono = true)
            replaceOutputBuffer(input.remaining()).put(input).flip()
            return
        }
        val wanted = target
        val listening = reports && state.undecided
        while (input.remaining() >= 4) {
            val l = input.short / 32768f
            val r = input.short / 32768f
            if (listening) { side += (l - r) * (l - r); total += (l + r) * (l + r) + (l - r) * (l - r); frames++ }
            c.add(l, r, wanted)
        }
        if (listening) judge()
        release(c)
    }

    override fun onQueueEndOfStream() {
        val c = cut ?: return
        c.finish()
        if (c.ready > 0) release(c)
    }

    private fun judge() {
        when {
            total > 1.0 && side > total * STEREO -> state.decide(mono = false)
            // Alguns segundos de som de verdade antes de concluir que os lados são iguais.
            frames > 4L * inputAudioFormat.sampleRate && total > frames * 1e-4 -> state.decide(mono = true)
        }
    }

    private fun release(c: CenterCut) {
        val out = replaceOutputBuffer(c.ready * 2)
        for (i in 0 until c.ready) out.putShort((c.output[i] * 32768f).coerceIn(-32768f, 32767f).roundToInt().toShort())
        c.ready = 0
        out.flip()
    }

    private companion object {
        /** Diferença entre os lados abaixo de 0,1% da energia é só ruído da compressão. */
        const val STEREO = 1e-3
    }
}
