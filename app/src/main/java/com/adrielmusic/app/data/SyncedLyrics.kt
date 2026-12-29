package com.adrielmusic.app.data

/** Um verso e o momento em que ele começa. */
data class LyricLine(val timeMs: Long, val text: String)

private val timeTag = Regex("\\[(\\d{1,3}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
private val offsetTag = Regex("\\[offset:\\s*([+-]?\\d{1,6})\\s*]", RegexOption.IGNORE_CASE)
private val wordTag = Regex("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>")

/** Lê o formato LRC: "[01:23.45] verso". Um verso repetido pode ter vários tempos na mesma linha. */
fun parseLrc(lrc: String): List<LyricLine> {
    // Correção escrita no próprio arquivo: positiva adianta a letra.
    val shift = offsetTag.find(lrc)?.groupValues?.get(1)?.toLongOrNull() ?: 0
    return lrc.lines().flatMap { line ->
        val times = mutableListOf<Long>()
        var rest = line.trim()
        while (true) {
            val tag = timeTag.matchAt(rest, 0) ?: break
            val (min, sec, fraction) = tag.destructured
            times += min.toLong() * 60_000 + sec.toLong() * 1000 + fraction.padEnd(3, '0').toLong()
            rest = rest.substring(tag.range.last + 1).trimStart()
        }
        val text = rest.replace(wordTag, "").replace(Regex("\\s+"), " ").trim()
        times.map { LyricLine((it - shift).coerceAtLeast(0), text) }
    }.sortedBy { it.timeMs }
}

/** Índice do verso em andamento, ou -1 antes do primeiro. */
fun List<LyricLine>.lineAt(positionMs: Long): Int {
    val i = binarySearchBy(positionMs) { it.timeMs }
    if (i < 0) return -i - 2
    var last = i
    while (last + 1 < size && this[last + 1].timeMs == positionMs) last++
    return last
}
