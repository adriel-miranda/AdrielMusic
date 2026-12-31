package com.adrielmusic.app.online

import java.lang.Character.UnicodeScript

/** Um idioma possível para um texto, com a certeza de 0 a 1. */
data class LanguageGuess(val tag: String, val confidence: Float)

/** Em que idioma está cada verso. Muitas músicas misturam dois ou mais, até no mesmo verso. */
class VerseLanguages(private val guess: suspend (String) -> List<LanguageGuess>, private val supported: (String) -> String?) {
    /** Só os versos com idioma reconhecido. */
    suspend fun of(verses: List<String>): Map<String, String> {
        val own = verses.associateWith(::foreignScript)
        // Um verso só com ideogramas é do idioma dos outros versos: japonês, coreano ou, sem eles, chinês.
        val ideograms = listOf(UnicodeScript.HIRAGANA, UnicodeScript.HANGUL).firstOrNull { it in own.values } ?: UnicodeScript.HAN
        val scripts = own.mapValues { (_, script) -> if (script == UnicodeScript.HAN) ideograms else script }
        val result = HashMap<String, String>()
        // A escrita já diz o idioma ou, pelo menos, quais versos perguntar juntos. O tradutor aceita o inglês
        // que aparece no meio desses versos, então vale o idioma da outra escrita para o verso inteiro.
        for ((script, group) in scripts.entries.filter { it.value != null }.groupBy({ it.value!! }, { it.key })) {
            // Um caractere perdido não justifica baixar um tradutor.
            if (group.sumOf { verse -> verse.count { it.isLetter() && it.script() !in COMMON } } < MIN_FOREIGN_LETTERS) continue
            val language = when (script) {
                UnicodeScript.HANGUL -> "ko"
                UnicodeScript.HIRAGANA -> "ja"
                UnicodeScript.HAN -> "zh"
                else -> best(group.joinToString("\n")) ?: FALLBACK[script]
            }?.let(supported) ?: continue
            group.forEach { result[it] = language }
        }
        result += latin(verses.filter { scripts[it] == null })
        return result
    }

    /** No alfabeto latino, o idioma da letra vale para todos, menos para os versos claramente em outro. */
    private suspend fun latin(verses: List<String>): Map<String, String> {
        if (verses.isEmpty()) return emptyMap()
        val main = best(verses.joinToString("\n"))
        val guesses = verses.associateWith { verse -> guess(verse).mapNotNull { g -> known(g.tag)?.let { LanguageGuess(it, g.confidence) } } }
        val sure = guesses.mapNotNull { (verse, all) ->
            all.maxByOrNull { it.confidence }?.takeIf { it.confidence >= SURE && verse.split(' ').size >= 4 && verse.count(Char::isLetter) >= 15 }?.let { verse to it.tag }
        }.toMap()
        // Um idioma a mais precisa aparecer em alguns versos: um palpite isolado costuma ser engano. O inglês já vem com o tradutor.
        val others = sure.values.groupingBy { it }.eachCount().filter { (tag, count) -> tag != main && count >= if (tag == "en") 2 else 3 }.keys
        val here = others + listOfNotNull(main)
        return verses.mapNotNull { verse ->
            val own = sure[verse]?.takeIf { it in here }
                ?: guesses.getValue(verse).filter { it.tag in here && it.confidence >= 0.5f }.maxByOrNull { it.confidence }?.tag
                ?: main
            own?.let { verse to it }
        }.toMap()
    }

    private suspend fun best(text: String) = guess(text).filter { it.confidence >= 0.5f }.sortedByDescending { it.confidence }.firstNotNullOfOrNull { known(it.tag) }

    /** "ja-Latn" é japonês escrito com o alfabeto latino, que o tradutor não entende. */
    private fun known(tag: String) = if (tag.endsWith("-Latn")) null else supported(tag)

    private companion object {
        const val SURE = 0.9f
        const val MIN_FOREIGN_LETTERS = 3
        val FALLBACK = mapOf(
            UnicodeScript.CYRILLIC to "ru", UnicodeScript.ARABIC to "ar", UnicodeScript.THAI to "th", UnicodeScript.DEVANAGARI to "hi",
            UnicodeScript.GREEK to "el", UnicodeScript.HEBREW to "he",
        )
    }
}

private val COMMON = setOf(UnicodeScript.LATIN, UnicodeScript.COMMON, UnicodeScript.INHERITED)
private val KANA = setOf(UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA)
private fun Char.script(): UnicodeScript = UnicodeScript.of(code)

/** A escrita não latina mais usada no verso; nulo se ele só tem o alfabeto latino. O japonês mistura três e conta como uma. */
internal fun foreignScript(text: String): UnicodeScript? {
    val count = text.filter { it.isLetter() }.groupingBy { it.script() }.eachCount().filterKeys { it !in COMMON }
    val japanese = KANA.sumOf { count[it] ?: 0 }
    if (japanese > 0 && japanese + (count[UnicodeScript.HAN] ?: 0) >= (count[UnicodeScript.HANGUL] ?: 0)) return UnicodeScript.HIRAGANA
    return count.filterKeys { it !in KANA }.maxByOrNull { it.value }?.key
}

/** O idioma que a própria escrita da letra mostra; nulo quando ela não basta para saber. */
internal fun singingLanguage(verses: List<String>): String? {
    val scripts = verses.mapNotNull(::foreignScript)
    if (scripts.size < verses.size * 0.3) return null
    return when {
        UnicodeScript.HANGUL in scripts && scripts.count { it == UnicodeScript.HANGUL } >= scripts.count { it == UnicodeScript.HIRAGANA } -> "ko"
        UnicodeScript.HIRAGANA in scripts -> "ja"
        scripts.count { it == UnicodeScript.HAN } * 2 > scripts.size -> "zh"
        else -> null
    }
}

/** Traduções guardadas por versões antigas, que tratavam a letra inteira como um idioma só e deixavam versos sem traduzir. */
fun isOldTranslation(packed: String): Boolean = !packed.startsWith(TRANSLATION_MARK) && unpackVerses(packed).let { verses ->
    verses.values.any { foreignScript(it) != null } || verses.count { (from, to) -> from.equals(to, true) && from.split(' ').size >= 3 } >= 2
}

/** Sem tabulação, para quem lê os versos passar direto por esta linha. */
internal const val TRANSLATION_MARK = "#2\n"
