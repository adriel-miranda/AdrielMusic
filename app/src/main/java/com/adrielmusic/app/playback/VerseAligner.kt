package com.adrielmusic.app.playback

import com.adrielmusic.app.online.foreignScript
import java.nio.FloatBuffer
import java.text.Normalizer
import java.util.Locale
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Os pedaços de palavra que o modelo de fala reconhece. [from] é onde começam os do idioma da letra, quando o modelo
 * conhece vários; as chances de pedaços iguais em idiomas diferentes são somadas.
 */
internal class SpeechPieces(tokens: List<String>, from: Int, count: Int) {
    /** Para cada resposta do modelo, o pedaço a que ela corresponde; 0 é o silêncio. */
    val kind = IntArray(tokens.size)
    private val index = HashMap<String, Int>()
    /** Quanto menor, antes o pedaço é formado. */
    private val order = HashMap<String, Int>()

    init {
        tokens.forEachIndexed { i, token ->
            val key = token.lowercase(Locale.ROOT)
            val silent = i == tokens.lastIndex || (token.startsWith("<") && token.endsWith(">")) || token == START || token.none { it.isLetter() }
            kind[i] = if (silent) SILENCE else index.getOrPut(key) { index.size + 1 }
            if (i in from until from + count && i != tokens.lastIndex) order.putIfAbsent(key, i)
        }
    }

    val size get() = index.size + 1

    fun split(word: String): List<Int> {
        val parts = (listOf(START) + word.map { it.toString() }).toMutableList()
        while (true) {
            val best = (0 until parts.size - 1).filter { parts[it] + parts[it + 1] in order }.minByOrNull { order.getValue(parts[it] + parts[it + 1]) } ?: break
            parts[best] += parts.removeAt(best + 1)
        }
        // Letra que o modelo não conhece vale pela mesma sem acento.
        return parts.mapNotNull { index[it] ?: index[Normalizer.normalize(it, Normalizer.Form.NFD).take(1)] }
    }

    companion object {
        const val SILENCE = 0
        private const val START = "▁"
    }
}

/** Quando um verso começa e termina, em quadros, e o quanto o que se ouviu parece com ele (0 é o máximo). */
internal data class HeardVerse(val start: Int, val end: Int, val score: Double)

/**
 * Descobre quando cada verso é cantado. A letra já é conhecida: o modelo de fala só dá a chance de cada pedaço de
 * palavra em cada momento, e aqui se procura o caminho mais provável que passa por todos os versos, na ordem.
 */
internal class VerseAligner(private val pieces: SpeechPieces, private val verses: List<String>) {
    private val ids: IntArray
    private val verseOf: IntArray
    /** O silêncio antes do pedaço: dentro de uma palavra, entre palavras ou entre versos. */
    private val gapCost: FloatArray
    private val between: BooleanArray
    /** Só as colunas usadas por esta letra são guardadas; as duas últimas são o silêncio e qualquer outra fala. */
    private val columns: IntArray
    private val rows = ArrayList<FloatArray>()

    init {
        val all = ArrayList<Triple<Int, Int, Int>>()
        verses.forEachIndexed { v, verse ->
            words(verse).map(pieces::split).filter { it.isNotEmpty() }.forEachIndexed { w, word ->
                word.forEachIndexed { p, id -> all += Triple(id, v, if (p > 0) 0 else if (w > 0) 1 else 2) }
            }
        }
        columns = all.map { it.first }.distinct().toIntArray()
        val column = columns.withIndex().associate { it.value to it.index }
        ids = IntArray(all.size) { column.getValue(all[it].first) }
        verseOf = IntArray(all.size) { all[it].second }
        gapCost = FloatArray(all.size + 1) { when (all.getOrNull(it)?.third) { 0 -> 0.3f; 1 -> 0.2f; else -> 0f } }
        between = BooleanArray(all.size + 1) { all.getOrNull(it)?.third != 0 }
    }

    private val sums = DoubleArray(pieces.size)

    /** As respostas do modelo para um quadro, a partir de [at]. */
    fun add(answers: FloatArray, at: Int) {
        sums.fill(0.0)
        for (i in pieces.kind.indices) sums[pieces.kind[i]] += exp(answers[at + i].toDouble())
        var other = 0.0
        for (i in 1 until sums.size) if (sums[i] > other) other = sums[i]
        rows += FloatArray(columns.size + 2) { c ->
            when (c) {
                columns.size -> ln(sums[SpeechPieces.SILENCE] + TINY)
                columns.size + 1 -> ln(sums[SpeechPieces.SILENCE] + TINY + (other + TINY) * OTHER)
                else -> ln(sums[columns[c]] + TINY)
            }.toFloat()
        }
    }

    /** Um resultado por verso; nulo nos que não têm palavras. */
    fun align(checkpoint: () -> Unit = {}): List<HeardVerse?> {
        val n = ids.size
        if (n == 0 || rows.size < n) return verses.map { null }
        val silence = columns.size
        val gap = silence + 1
        var quiet = DoubleArray(n + 1) { if (it == 0) 0.0 else NEVER }
        var sung = DoubleArray(n) { NEVER }
        var nextQuiet = DoubleArray(n + 1)
        var nextSung = DoubleArray(n)
        // De onde veio cada passo: dois bits para o pedaço, um para o silêncio.
        val back = Array(rows.size) { ByteArray(n + 1) }
        rows.forEachIndexed { t, row ->
            if (t % 64 == 0) checkpoint()
            val from = back[t]
            for (i in 0..n) {
                val arrived = i > 0 && sung[i - 1] > quiet[i]
                nextQuiet[i] = (if (arrived) sung[i - 1] else quiet[i]) + row[if (between[i]) gap else silence] - gapCost[i]
                var way = if (arrived) 4 else 0
                if (i < n) {
                    var best = sung[i]
                    if (quiet[i] > best) { best = quiet[i]; way += 1 }
                    // Dois pedaços iguais seguidos precisam de um silêncio no meio.
                    if (i > 0 && ids[i] != ids[i - 1] && sung[i - 1] > best) { best = sung[i - 1]; way = (way and 4) + 2 }
                    nextSung[i] = best + row[ids[i]]
                }
                from[i] = way.toByte()
            }
            quiet = nextQuiet.also { nextQuiet = quiet }
            sung = nextSung.also { nextSung = sung }
        }
        val first = IntArray(verses.size) { -1 }
        val last = IntArray(verses.size)
        val total = DoubleArray(verses.size)
        val count = IntArray(verses.size)
        var inside = sung[n - 1] >= quiet[n]
        var i = if (inside) n - 1 else n
        for (t in rows.indices.reversed()) {
            val way = back[t][i].toInt()
            if (inside) {
                val v = verseOf[i]
                if (first[v] < 0) last[v] = t
                first[v] = t
                total[v] += rows[t][ids[i]].toDouble()
                count[v]++
                when (way and 3) { 1 -> inside = false; 2 -> i-- }
            } else if (way and 4 != 0) { inside = true; i-- }
        }
        return verses.indices.map { if (count[it] == 0) null else HeardVerse(first[it], last[it], total[it] / count[it]) }
    }

    companion object {
        /** Milésimos de segundo por quadro de resposta. */
        const val FRAME_MS = 80L
        private const val NEVER = -1e18
        private const val TINY = 1e-9
        /** Fala que não está na letra, como um refrão repetido que ela não mostra, é aceita entre as palavras. */
        private const val OTHER = 0.0498
        /**
         * Com a letra certa, em 10 músicas medidas, ao menos 26% dos versos soam assim; com a de outra música, no máximo 18%.
         * Entre 26% e 35%, metade dos tempos ficou errada.
         */
        private const val CLEAR = -4.0

        fun words(verse: String) = Normalizer.normalize(verse, Normalizer.Form.NFKC).lowercase(Locale.ROOT).replace(Regex("['’]"), "").split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }

        fun trusted(heard: List<HeardVerse?>, enough: Double = 0.35): Boolean {
            val all = heard.filterNotNull()
            return all.size >= 2 && all.count { it.score > CLEAR } >= all.size * enough
        }

        /** Os versos de uma letra simples, sem as linhas em branco nem avisos como "[Refrão]". */
        fun versesOf(text: String) = text.lines().map { it.replace(Regex("\\s+"), " ").trim() }.filter { it.isNotEmpty() && !it.matches(Regex("\\[[^\\]]*]")) }

        /** A letra no formato LRC, com um respiro quando a voz para por muito tempo. */
        fun toLrc(verses: List<String>, heard: List<HeardVerse?>, frameMs: Long = FRAME_MS): String {
            val out = StringBuilder()
            var at = 0L
            verses.forEachIndexed { i, verse ->
                // Um verso só com números ou símbolos aparece junto com o anterior.
                heard[i]?.let { h ->
                    at = maxOf(at, h.start * frameMs - EARLY_MS)
                }
                out.append(tag(at)).append(verse).append('\n')
                val next = heard.drop(i + 1).firstOrNull { it != null }
                val end = heard[i]?.let { it.end * frameMs + 1_000 }
                if (end != null && next != null && next.start * frameMs - end > PAUSE_MS) { at = end; out.append(tag(at)).append('\n') }
            }
            return out.toString().trimEnd('\n')
        }

        private const val EARLY_MS = 100L
        private const val PAUSE_MS = 7_000L
        private fun tag(ms: Long) = "[%02d:%02d.%02d]".format(Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms / 10 % 100)
    }
}

/**
 * Passa a voz inteira pelo modelo de fala, em partes de 24 segundos com 3 de sobra de cada lado, e entrega cada resposta a
 * [aligner]. [ask] recebe as 80 faixas, uma depois da outra, e o número de quadros.
 */
internal fun hearVoice(frames: List<FloatArray>, answers: Int, aligner: VerseAligner, ask: (FloatArray, Int) -> FloatArray, onProgress: (Float) -> Unit = {}) {
    for (start in frames.indices step STEP) {
        onProgress(start / frames.size.toFloat())
        val end = minOf(frames.size, start + STEP)
        val from = maxOf(0, start - MARGIN)
        val to = minOf(frames.size, end + MARGIN)
        val length = to - from
        val out = ask(evened(frames, from, to), length)
        val first = (start - from) / EACH
        for (i in first until minOf(first + (end - start + EACH - 1) / EACH, out.size / answers)) aligner.add(out, i * answers)
    }
}

/** As faixas de um trecho, uma depois da outra, cada uma com média zero e a mesma variação. */
internal fun evened(frames: List<FloatArray>, from: Int, to: Int): FloatArray {
    val length = to - from
    val bands = frames[from].size
    val input = FloatArray(bands * length)
    for (m in 0 until bands) {
        var sum = 0.0
        for (t in from until to) sum += frames[t][m]
        val mean = sum / length
        var spread = 0.0
        for (t in from until to) { val d = frames[t][m] - mean; spread += d * d }
        val scale = sqrt(spread / maxOf(1, length - 1)) + 1e-5
        for (t in from until to) input[m * length + t - from] = ((frames[t][m] - mean) / scale).toFloat()
    }
    return input
}

/** Quadros de voz para cada resposta do modelo. */
private const val EACH = 8
private const val STEP = 2400
private const val MARGIN = 296

/**
 * O mesmo para o SenseVoice, que ouve sete quadros por vez, de seis em seis, em partes de 18 segundos com 3 de sobra.
 * [shift] e [scale] são os ajustes que vêm no próprio modelo. [ask] recebe os quadros já juntos e quantos são, e devolve as
 * notas sem as quatro primeiras respostas, que não são fala.
 */
internal fun hearAsianVoice(
    frames: List<FloatArray>, answers: Int, shift: FloatArray, scale: FloatArray, aligner: VerseAligner, ask: (FloatArray, Int, (FloatBuffer) -> Unit) -> Unit, onProgress: (Float) -> Unit = {},
) {
    val row = FloatArray(answers)
    for (start in frames.indices step ASIAN_STEP) {
        onProgress(start / frames.size.toFloat())
        val end = minOf(frames.size, start + ASIAN_STEP)
        val from = maxOf(0, start - ASIAN_MARGIN)
        val to = minOf(frames.size, end + ASIAN_MARGIN)
        val count = (to - from + ASIAN_EACH - 1) / ASIAN_EACH
        val input = FloatArray(count * shift.size)
        for (i in 0 until count) for (k in 0 until JOINED) {
            val frame = frames[(from + i * ASIAN_EACH + k - JOINED / 2).coerceIn(from, to - 1)]
            for (m in frame.indices) { val at = k * frame.size + m; input[i * shift.size + at] = (frame[m] + shift[at]) * scale[at] }
        }
        val first = (start - from) / ASIAN_EACH
        ask(input, count) { out ->
            for (i in first until minOf(first + (end - start + ASIAN_EACH - 1) / ASIAN_EACH, out.remaining() / answers)) {
                out.duplicate().apply { position(out.position() + i * answers) }.get(row)
                val top = row.max()
                var sum = 0.0
                for (x in row) sum += exp((x - top).toDouble())
                val all = top + ln(sum).toFloat()
                for (j in row.indices) row[j] -= all
                aligner.add(row, 0)
            }
        }
    }
}

/** Milésimos de segundo por resposta do SenseVoice. */
internal const val ASIAN_FRAME_MS = 60L
private const val JOINED = 7
private const val ASIAN_EACH = 6
private const val ASIAN_STEP = 1800
private const val ASIAN_MARGIN = 300

/**
 * Muitas letras japonesas, coreanas e chinesas trazem, depois de cada verso, a pronúncia dele no alfabeto latino. Para cada
 * verso assim, o verso original; nulo para os que são mesmo cantados.
 */
internal fun originalsOf(verses: List<String>): List<Int?> {
    val foreign = verses.map { foreignScript(it) != null }
    val total = foreign.count { it }
    val none = verses.map<String, Int?> { null }
    if (total < 2) return none
    // A pronúncia vem sempre do mesmo lado: depois do verso ou, mais raramente, antes.
    val after = verses.indices.count { it > 0 && !foreign[it] && foreign[it - 1] }
    val before = verses.indices.count { it < verses.lastIndex && !foreign[it] && foreign[it + 1] }
    if (maxOf(after, before) < total * 0.6) return none
    val side = if (!foreign.first() && before >= after) 1 else -1
    return verses.indices.map { i -> (i + side).takeIf { !foreign[i] && it in verses.indices && foreign[it] } }
}
