package com.adrielmusic.app.playback

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * A rede neural (Spleeter, da Deezer, licença MIT) que diz, em cada instante e frequência, quanto do
 * som é instrumento. Recebe e devolve [VoiceSeparator.MODEL_SIZE] valores.
 */
class SeparationModel(context: Context) : Closeable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    init {
        val bytes = context.assets.open("karaoke.onnx").use { it.readBytes() }
        session = OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4))
            // Entre um bloco e outro as threads dormem, em vez de girar à toa gastando bateria.
            options.addConfigEntry("session.intra_op.allow_spinning", "0")
            environment.createSession(bytes, options)
        }
    }

    fun mask(input: FloatBuffer, output: FloatArray) {
        OnnxTensor.createTensor(environment, input, longArrayOf(2, 1, VoiceSeparator.FRAMES.toLong(), VoiceSeparator.BINS.toLong())).use { x ->
            session.run(mapOf("x" to x)).use { (it.get(0) as OnnxTensor).floatBuffer.get(output) }
        }
    }

    override fun close() = session.close()
}

/**
 * Separa a voz de uma música a 44,1 kHz, em blocos de 12 segundos, sem guardar a música inteira na
 * memória. A saída tem exatamente as mesmas amostras da entrada, no mesmo lugar.
 */
class VoiceSeparator(private val mask: (FloatBuffer, FloatArray) -> Unit) {
    private val fft = Fft(SIZE)
    private val window = hann(SIZE)
    private val left = FloatArray(SIZE)
    private val right = FloatArray(SIZE)
    private val re = FloatArray(SIZE)
    private val im = FloatArray(SIZE)
    private val sumLeft = FloatArray(SIZE)
    private val sumRight = FloatArray(SIZE)
    /** Os dois lados juntos (um real, outro imaginário), um quadro depois do outro. */
    private val spectrumRe = FloatArray(FRAMES * SIZE)
    private val spectrumIm = FloatArray(FRAMES * SIZE)
    private val input: FloatBuffer = ByteBuffer.allocateDirect(MODEL_SIZE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val gains = FloatArray(MODEL_SIZE)
    private var filled = 0
    private var frames = 0
    private var skip = KEEP
    private var pending = 0L

    /** Instrumental pronto, intercalado. Quem lê zera [ready]. */
    var output = FloatArray((FRAMES + 8) * HOP * 2)
        private set
    var ready = 0

    fun add(l: Float, r: Float) {
        left[KEEP + filled] = l
        right[KEEP + filled] = r
        pending++
        if (++filled == HOP) frame()
    }

    /** Fim da música: completa com silêncio e entrega o que falta. */
    fun finish() {
        val end = ready / 2 + pending
        var padding = pending + skip - frames * HOP
        while (padding > 0) {
            left.fill(0f, KEEP + filled); right.fill(0f, KEEP + filled)
            frame()
            padding -= HOP
        }
        if (frames > 0) separate()
        ready = minOf(ready.toLong(), end * 2).toInt()
        pending = 0
    }

    private fun frame() {
        for (i in 0 until SIZE) { re[i] = left[i] * window[i]; im[i] = right[i] * window[i] }
        fft.forward(re, im)
        re.copyInto(spectrumRe, frames * SIZE)
        im.copyInto(spectrumIm, frames * SIZE)
        for (k in 0 until BINS) {
            val m = (SIZE - k) % SIZE
            val lr = (re[k] + re[m]) / 2; val li = (im[k] - im[m]) / 2
            val rr = (im[k] + im[m]) / 2; val ri = (re[m] - re[k]) / 2
            input.put(frames * BINS + k, sqrt(lr * lr + li * li))
            input.put((FRAMES + frames) * BINS + k, sqrt(rr * rr + ri * ri))
        }
        for (a in arrayOf(left, right)) { a.copyInto(a, 0, HOP, SIZE); a.fill(0f, KEEP) }
        filled = 0
        if (++frames == FRAMES) separate()
    }

    private fun separate() {
        for (i in frames * BINS until FRAMES * BINS) { input.put(i, 0f); input.put(FRAMES * BINS + i, 0f) }
        input.rewind()
        mask(input, gains)
        val scale = 1f / (SIZE * HANN_SUM)
        for (f in 0 until frames) {
            spectrumRe.copyInto(re, 0, f * SIZE, (f + 1) * SIZE)
            spectrumIm.copyInto(im, 0, f * SIZE, (f + 1) * SIZE)
            apply(f * BINS, (FRAMES + f) * BINS)
            fft.inverse(re, im)
            for (i in 0 until SIZE) { sumLeft[i] += re[i] * window[i] * scale; sumRight[i] += im[i] * window[i] * scale }
            for (i in 0 until HOP) if (skip > 0) skip-- else { emit(sumLeft[i], sumRight[i]); pending-- }
            for (a in arrayOf(sumLeft, sumRight)) { a.copyInto(a, 0, HOP, SIZE); a.fill(0f, KEEP) }
        }
        frames = 0
    }

    private fun apply(atLeft: Int, atRight: Int) {
        // A rede só enxerga até 11 kHz; acima disso vale a média do topo.
        val topLeft = average(atLeft); val topRight = average(atRight)
        for (k in 0..SIZE / 2) {
            val gl = if (k < BINS) gains[atLeft + k] else topLeft
            val gr = if (k < BINS) gains[atRight + k] else topRight
            val m = (SIZE - k) % SIZE
            val lr = (re[k] + re[m]) / 2 * gl; val li = (im[k] - im[m]) / 2 * gl
            val rr = (im[k] + im[m]) / 2 * gr; val ri = (re[m] - re[k]) / 2 * gr
            re[k] = lr - ri; im[k] = li + rr
            re[m] = lr + ri; im[m] = rr - li
        }
    }

    private fun average(at: Int): Float {
        var sum = 0f
        for (k in BINS - TOP until BINS) sum += gains[at + k]
        return sum / TOP
    }

    private fun emit(l: Float, r: Float) {
        if (ready + 2 > output.size) output = output.copyOf(output.size * 2)
        output[ready++] = l
        output[ready++] = r
    }

    companion object {
        const val SAMPLE_RATE = 44_100
        const val FRAMES = 512
        const val BINS = 1024
        const val MODEL_SIZE = 2 * FRAMES * BINS
        private const val SIZE = 4096
        private const val HOP = SIZE / 4
        private const val KEEP = SIZE - HOP
        private const val TOP = 32
    }
}

/**
 * Troca a música pelo instrumental durante a conversão. [onGuide] recebe a mesma música com a voz
 * baixinha; [onFrames], quantas amostras já foram feitas.
 */
@OptIn(UnstableApi::class)
class SeparationProcessor(
    private val mask: (FloatBuffer, FloatArray) -> Unit, private val onGuide: (ShortArray, Int) -> Unit, private val onFrames: (Long) -> Unit,
) : BaseAudioProcessor() {
    private var separator: VoiceSeparator? = null
    /** A música original que ainda espera o instrumental correspondente. */
    private var waiting = ShortArray(0)
    private var waitingSize = 0
    private var guide = ShortArray(0)
    private var done = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.sampleRate != VoiceSeparator.SAMPLE_RATE) {
            throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        }
        return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
    }

    override fun onFlush() { separator = VoiceSeparator(mask); waitingSize = 0; done = 0 }

    override fun onReset() { separator = null; waiting = ShortArray(0); guide = ShortArray(0) }

    override fun queueInput(input: ByteBuffer) {
        val s = separator ?: return
        val channels = inputAudioFormat.channelCount
        while (input.remaining() >= 2 * channels) {
            val l = input.short
            val r = if (channels > 1) input.short else l
            repeat(channels - 2) { input.short }
            if (waitingSize + 2 > waiting.size) waiting = waiting.copyOf(maxOf(1 shl 16, waiting.size * 2))
            waiting[waitingSize++] = l
            waiting[waitingSize++] = r
            s.add(l / 32768f, r / 32768f)
        }
        release(s)
    }

    override fun onQueueEndOfStream() {
        val s = separator ?: return
        s.finish()
        release(s)
    }

    private fun release(s: VoiceSeparator) {
        val size = s.ready
        if (size == 0) return
        if (guide.size < size) guide = ShortArray(size)
        val out = replaceOutputBuffer(size * 2)
        for (i in 0 until size) {
            val music = s.output[i] * 32768f
            out.putShort(music.toPcm())
            guide[i] = (music + (waiting[i] - music) * GUIDE).toPcm()
        }
        out.flip()
        s.ready = 0
        waiting.copyInto(waiting, 0, size, waitingSize)
        waitingSize -= size
        onGuide(guide, size)
        done += size / 2
        onFrames(done)
    }

    private fun Float.toPcm() = coerceIn(-32768f, 32767f).roundToInt().toShort()

    private companion object {
        /** Volume da voz que serve de guia: uns 12 dB abaixo. */
        const val GUIDE = 0.25f
    }
}
