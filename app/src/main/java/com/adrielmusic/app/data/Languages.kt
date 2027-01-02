package com.adrielmusic.app.data

import java.util.Locale

/** De onde veio o idioma da música. */
object LanguageState {
    /** Procurado e também ouvido pela IA, sem certeza. */
    const val UNSURE = -1
    /** Ainda não procurado. */
    const val NEW = 0
    /** Procurado, sem resposta: o acervo não tem a letra ou ela é curta demais. */
    const val UNKNOWN = 1
    /** Deduzido do título ou das outras músicas do artista, ou reconhecido pela IA que ouve a música. */
    const val GUESS = 2
    /** Reconhecido pela letra. */
    const val AUTO = 3
    const val CHOSEN = 4
}

/** As músicas de um idioma, pelo código dele ("pt"); sem código, reúne as que ainda não têm idioma. */
data class Language(val tag: String, val songs: List<Song>) {
    val name get() = languageName(tag)
    val artworkPath get() = songs.firstNotNullOfOrNull { it.artworkPath }
}

const val NO_LANGUAGE = "Sem idioma"
/** O código internacional para "sem palavras". */
const val INSTRUMENTAL = "zxx"

private val portuguese = Locale("pt", "BR")

fun languageName(tag: String) = when (tag) {
    "" -> NO_LANGUAGE
    INSTRUMENTAL -> "Instrumental"
    else -> Locale.forLanguageTag(tag).getDisplayLanguage(portuguese).replaceFirstChar { it.titlecase(portuguese) }
}

/** Para a escolha: os mais cantados e, depois, os outros. */
val LANGUAGES = "pt en es ja ko it fr de zxx".split(' ') + (
    "af sq am ar hy az eu be bn bs bg my ca ceb zh co hr cs da nl eo et fil fi gl cy ka el gn gu ht ha haw he hi hmn hu is ig id ga jv kn kk km ku ky lo la lv lt lb " +
        "mk ms ml mg mt mi mr mn ne no ny ps fa pl pa ro ru sm gd sr st sn sd si sk sl so su sw sv tg ta te th tr uk ur uz vi fy xh yi yo zu"
    ).split(' ').sortedBy { java.text.Normalizer.normalize(languageName(it), java.text.Normalizer.Form.NFD) }

/** "ja-Latn", o japonês escrito em letras latinas, é japonês; alguns códigos antigos mudaram. */
fun languageTag(tag: String?): String = when (val base = tag.orEmpty().substringBefore('-').lowercase()) {
    "und" -> ""
    "iw" -> "he"
    "in" -> "id"
    "jw" -> "jv"
    "nb", "nn" -> "no"
    "tl" -> "fil"
    else -> base
}

/** Gêneros cantados em português: sem letra e sem outra pista, já dizem o idioma. */
private val sungInPortuguese = setOf("Sertanejo", "Forró", "Piseiro", "Pagode", "Samba", "MPB", "Axé", "Rock nacional", "Brasileira", ANIME_RAP)
internal fun languageByGenre(genre: String) = if (genre in sungInPortuguese) "pt" else ""

/** Um título quase todo em japonês ou coreano dispensa a letra. "Rap do Naruto (ナルト)" não. */
internal fun languageOfTitle(title: String): String {
    val own = title.count { it in '\u3041'..'\u30FA' || it in '\u4E00'..'\u9FFF' || it in '\uAC00'..'\uD7A3' }
    return if (own >= 2 && own * 3 >= title.count { it.isLetter() } * 2) languageByScript(title) else ""
}

/** Japonês e coreano têm escrita própria: dá para saber mesmo quando o refrão é em inglês. */
fun languageByScript(text: String): String {
    val letters = text.count { it.isLetter() }
    if (letters == 0) return ""
    val kana = text.count { it in '\u3041'..'\u3096' || it in '\u30A1'..'\u30FA' }
    val hangul = text.count { it in '\uAC00'..'\uD7A3' }
    return if (hangul * 5 >= letters && hangul >= kana) "ko" else if (kana * 7 >= letters) "ja" else ""
}

/** O idioma principal da letra. O refrão repetido conta uma vez; letra curta demais fica sem resposta. */
suspend fun lyricsLanguage(lyrics: String, identify: suspend (String) -> String?): String {
    val verses = lyrics.lines().map { it.trim() }.filter { line -> line.any { it.isLetter() } }.distinct().joinToString("\n")
    return languageByScript(verses).ifEmpty { if (verses.count { it.isLetter() } < 40) "" else languageTag(identify(verses)) }
}
