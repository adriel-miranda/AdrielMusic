package com.adrielmusic.app.playback

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import com.adrielmusic.app.online.SpeechPack
import com.adrielmusic.app.online.SpeechPacks
import java.io.Closeable
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.IntBuffer
import java.nio.LongBuffer
import java.util.Locale
import kotlin.math.exp

/** Um pedaço de palavra que se ouviu: em que resposta do modelo, qual é e a certeza dele, de 0 a 1. */
internal data class HeardPiece(val at: Int, val piece: Int, val chance: Float)

/**
 * O Parakeet, da NVIDIA, que entende 25 idiomas europeus e escreve o que ouve sem ser preciso dizer qual é. Entende o canto
 * com os instrumentos juntos, então a voz não precisa ser separada.
 */
internal class SongWriter(packs: SpeechPacks, threads: Int) : Closeable {
    val tokens = packs.tokens(SpeechPack.WRITER).readLines().filter { it.isNotBlank() }.map { it.substringBeforeLast(' ') }
    private val blank = tokens.lastIndex
    private val environment = OrtEnvironment.getEnvironment()
    private val sessions = ArrayList<OrtSession>()
    private val encoder: OrtSession
    private val memory: OrtSession
    private val joiner: OrtSession

    init {
        try {
            OrtSession.SessionOptions().use { options ->
                options.setIntraOpNumThreads(threads)
                options.addConfigEntry("session.intra_op.allow_spinning", "0")
                // Sem uma segunda cópia dos pesos: eles ficam no arquivo e o sistema os traz quando precisa.
                options.addConfigEntry("session.disable_prepacking", "1")
                fun open(name: String) = environment.createSession(packs.file(SpeechPack.WRITER, name).path, options).also { sessions += it }
                encoder = open("encoder.int8.onnx")
                memory = open("decoder.int8.onnx")
                joiner = open("joiner.int8.onnx")
            }
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    private fun floats(size: Int): FloatBuffer = ByteBuffer.allocateDirect(size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private fun tensor(values: FloatBuffer, vararg shape: Long) = OnnxTensor.createTensor(environment, values.apply { rewind() }, shape)

    /** O que o modelo já escreveu, que ajuda a entender o que vem depois. */
    private inner class Written {
        val said = floats(STATE)
        private val short = floats(2 * STATE)
        private val long = floats(2 * STATE)

        fun add(piece: Int) {
            OnnxTensor.createTensor(environment, IntBuffer.wrap(intArrayOf(piece)), longArrayOf(1, 1)).use { target ->
                OnnxTensor.createTensor(environment, IntBuffer.wrap(intArrayOf(1)), longArrayOf(1)).use { one ->
                    tensor(short, 2, 1, STATE.toLong()).use { h ->
                        tensor(long, 2, 1, STATE.toLong()).use { c ->
                            memory.run(mapOf("targets" to target, "target_length" to one, "states.1" to h, "onnx::Slice_3" to c)).use { answer ->
                                // floatBuffer já é uma cópia: dá para escrever por cima do que entrou.
                                fun keep(i: Int, to: FloatBuffer) { to.rewind(); to.put((answer.get(i) as OnnxTensor).floatBuffer) }
                                keep(0, said); keep(2, short); keep(3, long)
                            }
                        }
                    }
                }
            }
        }
    }

    /** O que se ouve em um trecho, com o começo dele valendo zero. */
    fun hear(input: FloatArray, length: Int): List<HeardPiece> {
        val sound = floats(input.size).apply { put(input) }
        val (heard, count) = tensor(sound, 1, (input.size / length).toLong(), length.toLong()).use { x ->
            OnnxTensor.createTensor(environment, LongBuffer.wrap(longArrayOf(length.toLong())), longArrayOf(1)).use { size ->
                encoder.run(mapOf("audio_signal" to x, "length" to size)).use { (it.get(0) as OnnxTensor).floatBuffer to (it.get(1) as OnnxTensor).longBuffer.get(0).toInt() }
            }
        }
        val each = heard.remaining() / HEARD
        val out = ArrayList<HeardPiece>()
        val written = Written().apply { add(blank) }
        val moment = floats(HEARD)
        val row = FloatArray(tokens.size + STEPS)
        var at = 0
        var here = 0
        while (at < minOf(count, each)) {
            for (i in 0 until HEARD) moment.put(i, heard.get(i * each + at))
            tensor(moment, 1, HEARD.toLong(), 1).use { now -> tensor(written.said, 1, STATE.toLong(), 1).use { before -> joiner.run(mapOf("encoder_outputs" to now, "decoder_outputs" to before)).use { (it.get(0) as OnnxTensor).floatBuffer.get(row) } } }
            var best = 0
            for (i in 1..blank) if (row[i] > row[best]) best = i
            var step = 0
            for (i in 1 until STEPS) if (row[tokens.size + i] > row[tokens.size + step]) step = i
            if (best != blank) {
                var all = 0.0
                for (i in 0..blank) all += exp((row[i] - row[best]).toDouble())
                out += HeardPiece(at, best, (1 / all).toFloat())
                written.add(best)
                here++
            }
            if (step == 0 && (best == blank || here >= 10)) step = 1
            if (step > 0) here = 0
            at += step
        }
        return out
    }

    override fun close() = sessions.forEach { it.close() }

    private companion object {
        const val HEARD = 1024
        const val STATE = 640
        /** Quantas respostas o modelo pula de uma vez: de 0 a 4. */
        const val STEPS = 5
    }
}

/**
 * Ouve a música em partes de 20 segundos com 2 de sobra de cada lado. Uma palavra cortada no meio fica com a parte em que ela
 * começa. [starts] diz se um pedaço começa uma palavra; [ask] recebe as faixas do trecho e o número de quadros.
 */
internal fun hearWords(frames: List<FloatArray>, starts: (Int) -> Boolean, ask: (FloatArray, Int) -> List<HeardPiece>, onProgress: (Float) -> Unit = {}): List<HeardPiece> {
    val out = ArrayList<HeardPiece>()
    for (start in frames.indices step PART) {
        onProgress(start / frames.size.toFloat())
        val from = maxOf(0, start - EXTRA)
        val to = minOf(frames.size, start + PART + EXTRA)
        // Menos de meio segundo no fim não tem palavra nenhuma.
        if (to - from < 50) break
        val own = (start - from) / PER_ANSWER until (start - from + PART) / PER_ANSWER
        var keep = false
        ask(evened(frames, from, to), to - from).forEachIndexed { i, heard ->
            if (i == 0 || starts(heard.piece)) keep = heard.at in own
            if (keep) out += heard.copy(at = heard.at + from / PER_ANSWER)
        }
    }
    return out
}

/**
 * Junta os pedaços em versos com o tempo de cada um, no formato LRC. Nulo quando quase nada foi entendido: em música
 * instrumental, e quando o canto é em um idioma que o modelo não conhece e a certeza dele cai.
 */
internal fun versesFrom(heard: List<HeardPiece>, tokens: List<String>): String? {
    class Word(val startMs: Long) { var endMs = startMs; val text = StringBuilder() }
    val words = ArrayList<Word>()
    val spoken = heard.filter { !(tokens[it.piece].startsWith("<") && tokens[it.piece].endsWith(">")) }
    for (piece in spoken) {
        val text = tokens[piece.piece]
        val ms = piece.at * ANSWER_MS
        if (text.startsWith(START) || words.isEmpty()) words += Word(ms)
        words.last().apply { this.text.append(text.replace(START, "")); endMs = ms }
    }
    words.removeAll { w -> w.text.none { it.isLetterOrDigit() } }
    if (words.size < FEWEST || words.distinctBy { it.text.toString().lowercase() }.size < FEWEST / 2) return null
    if (spoken.sumOf { it.chance.toDouble() } / spoken.size < SURE) return null
    val phrases = ArrayList<MutableList<Word>>()
    for (word in words) {
        val line = phrases.lastOrNull()
        val before = line?.lastOrNull()
        val new = before == null || word.startMs - before.endMs >= BREATH_MS || before.text.last() in ".!?…" ||
            // O modelo começa frases com maiúscula; depois de uma palavra curta, como "de", costuma ser um nome.
            (line.size >= 3 && word.text[0].isUpperCase() && word.text.length > 1 && word.text[1] !in "'’" && before.text.length > 3)
        if (new) phrases += mutableListOf(word) else line!! += word
    }
    // Uma frase comprida é dividida onde a voz demora mais, de preferência perto do meio.
    fun split(line: List<Word>): List<List<Word>> {
        if (line.size <= LONGEST) return listOf(line)
        val at = (3..line.size - 3).maxBy { i -> (line[i].startMs - line[i - 1].startMs) + (if (line[i - 1].text.last() == ',') 400 else 0) - 60L * kotlin.math.abs(2 * i - line.size) }
        return split(line.subList(0, at)) + split(line.subList(at, line.size))
    }
    val lines = phrases.flatMap(::split)
    fun tag(ms: Long) = "[%02d:%02d.%02d]".format(Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms / 10 % 100)
    val out = StringBuilder()
    lines.forEachIndexed { i, line ->
        val text = line.joinToString(" ") { it.text }.trimEnd(',', '.', ';', ':', ' ').replaceFirstChar { it.titlecase(Locale.ROOT) }
        out.append(tag((line[0].startMs - EARLY_MS).coerceAtLeast(0))).append(text).append('\n')
        val end = line.last().endMs + 1_500
        if (i < lines.lastIndex && lines[i + 1][0].startMs - end > PAUSE_MS) out.append(tag(end)).append('\n')
    }
    return out.toString().trimEnd('\n')
}

private const val START = "▁"
/** Quadros de 10 milésimos por resposta do modelo. */
private const val PER_ANSWER = 8
private const val ANSWER_MS = PER_ANSWER * 10L
private const val PART = 2000
private const val EXTRA = 200
/** Menos palavras do que isso em uma música inteira é engano, ou não vale como letra. */
private const val FEWEST = 15
/** Medido: canto em idioma conhecido fica quase sempre de 0,82 para cima; coreano e catalão, que ele não conhece, em 0,65 e 0,78. */
private const val SURE = 0.8
private const val BREATH_MS = 1_200L
private const val LONGEST = 9
private const val EARLY_MS = 200L
private const val PAUSE_MS = 7_000L
