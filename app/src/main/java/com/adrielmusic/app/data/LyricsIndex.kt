package com.adrielmusic.app.data

/** Uma música cuja letra tem o trecho procurado, e o verso em que ele está. */
data class LyricsHit(val fileKey: String, val verse: String)

/** As letras guardadas no celular, prontas para procurar um trecho lembrado. Nada é enviado. */
class LyricsIndex(lyrics: List<Lyrics>) {
    private class Entry(val fileKey: String, val verses: List<String>) {
        val plain = verses.map(::comparable)
        /** Onde cada verso começa no texto corrido. */
        val starts = IntArray(plain.size).also { at -> var n = 0; plain.forEachIndexed { i, v -> at[i] = n; n += v.length + 1 } }
        val whole = plain.joinToString(" ")
        val words = plain.map { it.split(' ').toHashSet() }
    }

    private val entries = lyrics.mapNotNull { l ->
        val verses = (if (l.text.isNotBlank()) l.text.lines() else parseLrc(l.synced.orEmpty()).map { it.text }).map(String::trim).filter { comparable(it).isNotEmpty() }
        if (verses.isEmpty()) null else Entry(l.fileKey, verses)
    }

    /**
     * Primeiro as que têm o trecho exato, mesmo partido entre dois versos; depois, as que têm quase todas as palavras em versos
     * vizinhos, porque quem lembra de ouvido costuma trocar alguma.
     */
    fun find(text: String): List<LyricsHit> {
        val query = comparable(text)
        val latin = query.all { it < '\u0250' }
        if (query.length < if (latin) 4 else 2) return emptyList()
        val words = query.split(' ').toSet()
        return entries.mapNotNull { entry ->
            val at = entry.phrase(query, latin)
            if (at >= 0) {
                val verse = entry.starts.indexOfLast { it <= at }
                val spans = at + query.length > entry.starts[verse] + entry.plain[verse].length && verse < entry.verses.lastIndex
                LyricsHit(entry.fileKey, entry.verses[verse] + if (spans) " / " + entry.verses[verse + 1] else "") to 2.0
            } else if (words.size >= 3) entry.near(words) else null
        }.sortedByDescending { it.second }.map { it.first }
    }

    /** Só vale no começo de uma palavra: "mar" não está em "amar". A última pode estar pela metade. */
    private fun Entry.phrase(query: String, latin: Boolean): Int {
        var at = whole.indexOf(query)
        while (latin && at > 0 && whole[at - 1] != ' ') at = whole.indexOf(query, at + 1)
        return at
    }

    private fun Entry.near(wanted: Set<String>): Pair<LyricsHit, Double>? {
        var best: Pair<LyricsHit, Double>? = null
        for (i in verses.indices) {
            val window = i..minOf(i + 2, verses.lastIndex)
            val share = wanted.count { w -> window.any { w in words[it] } } / wanted.size.toDouble()
            if (share < 0.75 || share <= (best?.second ?: 0.0)) continue
            best = LyricsHit(fileKey, verses[window.maxBy { v -> wanted.count { it in words[v] } }]) to share
        }
        return best
    }
}
