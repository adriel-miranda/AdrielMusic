package com.adrielmusic.app.playback

import kotlin.math.hypot
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.SoundFamily
import com.adrielmusic.app.data.soundFamily
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/** Faixas do equalizador: frequência central e nome. */
val EQ_BANDS = listOf(60 to "Graves", 230 to "Médio-graves", 910 to "Médios", 3_600 to "Médio-agudos", 14_000 to "Agudos")
const val EQ_MAX_DB = 12

enum class EqPreset(val label: String, val gains: List<Int>) {
    FLAT("Normal", listOf(0, 0, 0, 0, 0)),
    BASS("Mais graves", listOf(7, 4, 0, 0, 0)),
    TREBLE("Mais agudos", listOf(0, 0, 0, 4, 7)),
    VOICE("Voz", listOf(-4, -1, 4, 4, 0)),
    ROCK("Rock", listOf(5, 2, -2, 3, 5)),
    POP("Pop", listOf(-1, 2, 4, 2, -1)),
    ELECTRONIC("Eletrônica", listOf(6, 3, -1, 2, 5)),
    ACOUSTIC("Acústico", listOf(3, 1, 1, 3, 3));

    companion object {
        /** O estilo que combina com o gênero da música; normal quando nenhum combina ou o gênero não é conhecido. */
        fun of(song: Song?): EqPreset = when (song?.let { soundFamily(it.genre, it.title) }) {
            SoundFamily.ROCK -> ROCK
            SoundFamily.POP -> POP
            SoundFamily.ELECTRONIC -> ELECTRONIC
            SoundFamily.ACOUSTIC -> ACOUSTIC
            null -> FLAT
        }
    }
}

/** Os ganhos para esta música: os do gênero dela, no automático, ou os escolhidos pela pessoa. Nulo: som original. */
fun Settings.gainsFor(song: Song?): List<Int>? = (if (eqAuto) EqPreset.of(song).gains else eqGains).takeIf { gains -> equalizer && gains.any { it != 0 } }

/** Ganhos em uso, compartilhados pelos tocadores. Nulo: som original, sem nenhuma alteração. */
class EqState {
    @Volatile var gains: List<Int>? = null
}

/** Filtro de segunda ordem (RBJ, tipo sino) com um estado por canal. */
internal class PeakFilter(sampleRate: Int, frequency: Int, gainDb: Int, channels: Int) {
    private val b0: Double
    private val b1: Double
    private val b2: Double
    private val a1: Double
    private val a2: Double
    private val s1 = DoubleArray(channels)
    private val s2 = DoubleArray(channels)

    init {
        val a = 10.0.pow(gainDb / 40.0)
        val w = 2 * PI * frequency / sampleRate
        val alpha = sin(w) / (2 * 0.8)
        val a0 = 1 + alpha / a
        b0 = (1 + alpha * a) / a0
        b1 = -2 * cos(w) / a0
        b2 = (1 - alpha * a) / a0
        a1 = b1
        a2 = (1 - alpha / a) / a0
    }

    /** Quanto a frequência é multiplicada. */
    fun response(frequency: Double, sampleRate: Int): Double {
        val w = 2 * PI * frequency / sampleRate
        val re = cos(w); val im = -sin(w); val re2 = cos(2 * w); val im2 = -sin(2 * w)
        return hypot(b0 + b1 * re + b2 * re2, b1 * im + b2 * im2) / hypot(1 + a1 * re + a2 * re2, a1 * im + a2 * im2)
    }

    fun process(x: Double, channel: Int): Double {
        val y = b0 * x + s1[channel]
        s1[channel] = b1 * x - a1 * y + s2[channel]
        s2[channel] = b2 * x - a2 * y
        return y
    }
}

/** Aplica o equalizador no próprio app, igual em qualquer aparelho. */
@OptIn(UnstableApi::class)
class EqualizerProcessor(private val state: EqState) : BaseAudioProcessor() {
    private var applied: List<Int>? = null
    private var filters = emptyList<PeakFilter>()
    private var preamp = 1.0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush() = build(state.gains)

    private fun build(gains: List<Int>?) {
        applied = gains
        val format = inputAudioFormat
        filters = gains.orEmpty().zip(EQ_BANDS).filter { (gain, band) -> gain != 0 && band.first < format.sampleRate * 0.45 }
            .map { (gain, band) -> PeakFilter(format.sampleRate, band.first, gain, format.channelCount) }
        // Abaixa o conjunto na medida do maior reforço (as faixas se somam), para o som não distorcer.
        val peak = (0..60).maxOf { i -> filters.fold(1.0) { total, f -> total * f.response(20 * 1000.0.pow(i / 60.0), format.sampleRate) } }
        preamp = 1 / maxOf(1.0, peak)
    }

    override fun queueInput(input: ByteBuffer) {
        val size = input.remaining()
        if (size == 0) return
        val wanted = state.gains
        if (wanted != applied) build(wanted)
        val output = replaceOutputBuffer(size)
        if (filters.isEmpty()) {
            output.put(input)
        } else {
            val channels = inputAudioFormat.channelCount
            var channel = 0
            while (input.remaining() >= 2) {
                var x = input.short * preamp
                for (f in filters) x = f.process(x, channel)
                output.putShort(x.coerceIn(-32768.0, 32767.0).roundToInt().toShort())
                if (++channel == channels) channel = 0
            }
        }
        output.flip()
    }
}

@OptIn(UnstableApi::class)
fun equalizedRenderers(context: Context, state: EqState, voice: VoiceState, main: Boolean) = object : DefaultRenderersFactory(context) {
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
        DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(VoiceProcessor(voice, reports = main), EqualizerProcessor(state))).build()
}
