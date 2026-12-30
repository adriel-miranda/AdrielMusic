package com.adrielmusic.app.data

import java.util.Locale

/** Letras que a pessoa colou ou corrigiu. Nenhuma busca entra no lugar delas. */
object OwnLyrics {
    const val LONGEST = 20_000

    /** O texto para corrigir: um verso por linha, como aparece na tela. */
    fun editable(lyrics: Lyrics): String = verses(lyrics.synced).ifEmpty { null }?.joinToString("\n") { it.text } ?: lyrics.text

    /** Nulo quando não sobra nenhum verso. */
    fun from(fileKey: String, pasted: String, old: Lyrics?): Lyrics? {
        val text = clean(pasted)
        if (text.none { it.isLetter() }) return null
        // Quem cola uma letra que já vem com os tempos não precisa que o celular ouça a música.
        val timed = verses(text)
        if (timed.size > 1) return Lyrics(fileKey, timed.joinToString("\n") { it.text }, text, rule = Lyrics.OWN)
        val kept = old?.let { retime(it, text) }
        val same = old != null && editable(old).lines().filter { it.isNotBlank() } == text.lines().filter { it.isNotBlank() }
        return Lyrics(fileKey, text, kept.orEmpty(), if (kept != null) old!!.offsetMs else 0, if (same) old!!.translation else null, Lyrics.OWN)
    }

    /** Corrigir palavras não muda quando cada verso é cantado: com o mesmo número de versos, os tempos continuam. */
    private fun retime(old: Lyrics, text: String): String? {
        val lines = parseLrc(old.synced.orEmpty())
        val new = text.lines().filter { it.isNotBlank() }
        if (lines.isEmpty() || lines.count { it.text.isNotEmpty() } != new.size) return null
        val next = new.iterator()
        val mark = if (old.synced.orEmpty().startsWith(Lyrics.HEARD)) Lyrics.HEARD + "\n" else ""
        return mark + lines.joinToString("\n") { tag(it.timeMs) + if (it.text.isEmpty()) "" else next.next() }
    }

    private fun verses(lrc: String?) = parseLrc(lrc.orEmpty()).filter { it.text.isNotEmpty() }

    /** Sem espaços sobrando, e com no máximo uma linha em branco entre as estrofes. */
    private fun clean(text: String) = text.take(LONGEST).replace("\r\n", "\n").replace('\r', '\n').replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "")
        .lines().joinToString("\n") { it.replace(Regex("[\\s\\u00A0]+"), " ").trim() }.replace(Regex("\n{3,}"), "\n\n").trim()

    private fun tag(ms: Long) = "[%02d:%02d.%03d]".format(Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms % 1000)
}
