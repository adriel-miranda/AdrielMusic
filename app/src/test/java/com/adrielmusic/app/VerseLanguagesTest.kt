package com.adrielmusic.app

import com.adrielmusic.app.online.LanguageGuess
import com.adrielmusic.app.online.VerseLanguages
import com.adrielmusic.app.online.isOldTranslation
import com.adrielmusic.app.online.packed
import com.adrielmusic.app.online.unpackVerses
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class VerseLanguagesTest {
    private val words = mapOf(
        "en" to setOf("the", "you", "my", "love", "want", "is", "and", "tonight"), "es" to setOf("el", "quiero", "corazón", "mi", "yo", "esta", "noche"),
        "pt" to setOf("o", "você", "meu", "coração", "não", "hoje", "quero"), "ja-Latn" to setOf("kimi", "wa", "boku"),
    )

    /** Um reconhecedor de mentira: a parte das palavras que é de cada idioma. */
    private fun of(vararg verses: String): Map<String, String> = runBlocking {
        VerseLanguages({ text ->
            if (text.any { it in 'а'..'я' }) listOf(LanguageGuess("uk", 0.9f))
            else text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }.let { all ->
                val hits = words.mapValues { (_, known) -> all.count { it in known } }.filterValues { it > 0 }
                hits.map { (tag, n) -> LanguageGuess(tag, n / hits.values.sum().toFloat()) }.ifEmpty { listOf(LanguageGuess("und", 1f)) }
            }
        }, { tag -> tag.takeIf { it != "und" } }).of(verses.toList())
    }

    @Test fun `coreano com ingles no meio e traduzido do coreano`() {
        val got = of("Ooh-ooh, 무표정한 얼굴도 재밌네", "완전 Bom (Whoa), 다 알랑가 몰라 (OH)", "서로 눈이 말이야", "I want you and my love", "Ooh-ooh")
        assertEquals("ko", got["Ooh-ooh, 무표정한 얼굴도 재밌네"]); assertEquals("ko", got["완전 Bom (Whoa), 다 알랑가 몰라 (OH)"]); assertEquals("ko", got["서로 눈이 말이야"])
        assertEquals("en", got["I want you and my love"])
    }

    @Test fun `outras escritas`() {
        val got = of("夜に駆ける", "群青", "사랑해 너를", "Обійми мене")
        assertEquals("ja", got["夜に駆ける"]); assertEquals("só kanji, em letra com kana", "ja", got["群青"]); assertEquals("ko", got["사랑해 너를"]); assertEquals("uk", got["Обійми мене"])
        assertEquals("zh", of("月亮代表我的心")["月亮代表我的心"])
        assertNull("um caractere perdido", of("você não quero 愛")["você não quero 愛"])
    }

    @Test fun `espanhol com ingles e portugues com ingles`() {
        val spanish = of("yo quiero mi corazón", "quiero el corazón esta noche", "esta noche yo quiero", "I want you and my love", "you and the love tonight", "corazón")
        assertEquals("es", spanish["yo quiero mi corazón"]); assertEquals("en", spanish["I want you and my love"]); assertEquals("es", spanish["corazón"])
        val portuguese = of("você não quero meu coração", "hoje meu coração não quero", "meu coração hoje", "I want you and my love", "you and the love tonight")
        assertEquals("pt", portuguese["meu coração hoje"]); assertEquals("en", portuguese["you and the love tonight"])
    }

    @Test fun `um palpite isolado nao muda o idioma da letra`() {
        val got = of("você não quero meu coração", "hoje meu coração não quero", "o meu coração hoje", "yo quiero mi corazón esta noche")
        assertEquals(setOf("pt"), got.values.toSet())
    }

    @Test fun `japones escrito com o alfabeto latino nao vira ingles nem japones`() = assertTrue(of("kimi wa boku").isEmpty())

    @Test fun `traducao antiga pela metade e refeita uma vez`() {
        assertTrue(isOldTranslation("Ooh-ooh, 찌릿해\tOoh-ooh, 찌릿 해"))
        assertTrue(isOldTranslation("yo quiero mi\tyo quiero mi\nel corazón de\tel corazón de"))
        assertFalse(isOldTranslation("Hello\tOlá"))
        val new = mapOf("찌릿해" to "찌릿 é", "Hello" to "Olá").packed()
        assertFalse(isOldTranslation(new)); assertEquals(mapOf("찌릿해" to "찌릿 é", "Hello" to "Olá"), unpackVerses(new))
    }
}
