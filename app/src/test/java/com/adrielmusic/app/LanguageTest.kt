package com.adrielmusic.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.*
import com.adrielmusic.app.online.ArtistInfoSearch
import com.adrielmusic.app.online.pickArtist
import com.adrielmusic.app.online.videoAddress
import com.adrielmusic.app.ui.buildLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
class LanguageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun song(key: String, artist: String = "") = Song(uri = "u$key", fileKey = key, title = key, artist = artist, genreState = GenreState.AUTO)
    private fun withDao(work: suspend (MusicDao) -> Unit) = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
        try { work(db.dao()) } finally { db.close() }
    }
    private suspend fun MusicDao.languages() = allSongs().associate { it.title to it.language }
    /** No teste, no lugar do reconhecedor do Google. */
    private val identify: suspend (String) -> String? = { if ("você" in it) "pt" else if ("you" in it) "en" else "und" }
    private val portuguese = "Quando você chegou eu já sabia\nque a noite ia ser nossa outra vez"
    private val english = "When you came around I knew it\nthe night was ours to keep again"

    @Test fun `nomes, códigos e escrita`() = runBlocking {
        assertEquals(listOf("Sem idioma", "Português", "Inglês", "Espanhol", "Japonês", "Coreano", "Instrumental"), listOf("", "pt", "en", "es", "ja", "ko", "zxx").map(::languageName))
        val names = LANGUAGES.map(::languageName)
        assertEquals(names, names.distinct())
        assertTrue(LANGUAGES.filter { languageName(it).equals(it, true) }.toString(), LANGUAGES.none { languageName(it).equals(it, true) })
        assertEquals(listOf("ja", "he", "", "", "pt"), listOf("ja-Latn", "iw", "und", null, "pt-BR").map(::languageTag))
        // Refrão em inglês não muda a música japonesa nem a coreana.
        assertEquals("ja", lyricsLanguage("We are fighting dreamers\n僕らは夢を追いかけていくんだ\nどこまでも走れ", { "en" }))
        assertEquals("ko", lyricsLanguage("Shining through the city\n오늘 밤 나는 별들 속에 있으니\n이 밤을 밝히는 걸 지켜봐", { "en" }))
        // Curta demais não dá para saber; a repetição não engorda a conta.
        assertEquals("", lyricsLanguage("Oh oh oh\n".repeat(30), { "en" }))
        assertEquals("en", lyricsLanguage(english, { "en" }))
    }

    @Test fun `separa as músicas pela letra e as sem letra pelo artista`() = withDao { dao ->
        listOf(song("um", "Lia"), song("dois", "Lia"), song("sem letra", "Lia"), song("one", "Joe"), song("sozinha", "Rui"), song("夜に駆ける", "Rui"), song("sem artista")).forEach { dao.insertSong(it) }
        dao.saveLyrics(Lyrics("um", portuguese))
        val asked = mutableListOf<String>()
        val finder = LanguageFinder(dao, { asked += it.title; mapOf("dois" to portuguese, "one" to english)[it.title].orEmpty() }, identify, { true }, {})
        assertEquals(0, finder.run())
        assertEquals(mapOf("um" to "pt", "dois" to "pt", "sem letra" to "pt", "one" to "en", "sozinha" to "", "夜に駆ける" to "ja", "sem artista" to ""), dao.languages())
        // A que já tinha letra não foi pedida, e nenhuma é pedida duas vezes.
        assertFalse("um" in asked); assertEquals(asked, asked.distinct())
        finder.run(); assertEquals(6, asked.size)
        // Escolher à mão vale mais, e as outras do artista sem idioma acompanham.
        val alone = dao.allSongs().first { it.title == "sozinha" }
        dao.pickLanguage(listOf(alone.id), "es")
        assertEquals("es", dao.languages()["sozinha"])
        dao.foundLanguage(alone.id, "en", LanguageState.AUTO)
        assertEquals("es", dao.languages()["sozinha"])
        val library = buildLibrary(dao.allSongs(), SongSort.TITLE)
        assertEquals(listOf("pt" to 3, "en" to 1, "es" to 1, "ja" to 1, "" to 1), library.languages.map { it.tag to it.songs.size }.sortedWith(compareBy({ it.first.isEmpty() }, { -it.second }, { it.first })))
        assertEquals("", library.languages.last().tag)
    }

    @Test fun `sem internet espera, e as novas entram sozinhas`() = withDao { dao ->
        listOf("a", "b", "c", "d", "e", "f").forEach { dao.insertSong(song(it)) }
        var online = false
        val finder = LanguageFinder(dao, { if (!online) throw IOException() else english }, identify, { true }, {})
        assertEquals(6, finder.run())
        online = true
        assertEquals(0, finder.run())
        assertEquals(setOf("en"), dao.languages().values.toSet())
        // Desligado nas configurações: nada sai do celular.
        dao.insertSong(song("g"))
        assertEquals(1, LanguageFinder(dao, { error("pediu") }, identify, { false }, {}).run())
        val scope = CoroutineScope(Dispatchers.Default)
        LanguageFinder(dao, { english }, identify, { true }) { delay(1) }.watch(scope)
        repeat(30) { dao.insertSong(song("nova$it")); delay(2) }
        withTimeout(10_000) { dao.observeWithoutLanguageCheck().first { it == 0 } }
        scope.cancel()
        assertEquals(setOf("en"), dao.languages().values.toSet())
    }

    @Test fun `clipe no YouTube`() {
        assertEquals("https://www.youtube.com/results?search_query=Lia%20S%C3%B3%20%26%20voc%C3%AA%20clipe", videoAddress(song("Só & você", "Lia")))
        assertEquals("https://www.youtube.com/watch?v=aqz-KE-bpKQ", videoAddress(song("x").copy(fileKey = "download|https://www.youtube.com/watch?v=aqz-KE-bpKQ")))
        assertTrue("results" in videoAddress(song("x").copy(fileKey = "download|https://archive.org/a.mp3")))
    }

    private fun page(index: Int, title: String, description: String, text: String) = JSONObject().put("index", index).put("title", title).put("description", description).put("extract", text).put("fullurl", "https://pt.wikipedia.org/wiki/x")
    private fun answer(vararg pages: JSONObject) = JSONObject().put("query", JSONObject().put("pages", JSONArray(pages.toList()))).toString()

    @Test fun `biografia do artista certo`() = runBlocking {
        val queen = answer(page(1, "Queen (álbum)", "álbum de estreia da banda Queen", "Queen é um álbum."), page(3, "Queen", "banda britânica de rock", "Queen foi uma banda britânica.\nFormada em Londres."), page(2, "Rainha", "monarca", "Rainha é um título."))
        val found = pickArtist(queen, "queen", "pt")!!
        assertEquals("Banda britânica de rock" to "Queen foi uma banda britânica.\nFormada em Londres.", found.summary to found.text)
        assertNull(pickArtist(answer(page(1, "Train", "meio de transporte", "O trem leva passageiros.")), "Train", "pt"))
        assertEquals("One Ok Rock", pickArtist(answer(page(1, "One Ok Rock", "rock japonês", "One Ok Rock é uma banda de rock japonesa.")), "ONE OK ROCK", "pt")!!.name)
        assertEquals("Train", pickArtist(answer(page(1, "Train (banda)", "", "Train é uma banda de rock dos Estados Unidos.")), "Train", "pt")!!.name)
        val long = pickArtist(answer(page(1, "Lia", "cantora brasileira", "Uma frase inteira sobre a cantora. ".repeat(80))), "Lia", "pt")!!.text
        assertTrue(long.length in 1_000..1_200 && long.endsWith("cantora."))

        val dir = File(context.cacheDir, "bio${System.nanoTime()}")
        var asked = 0
        val search = ArtistInfoSearch(dir, { it.replace("English", "Tradução") }) { asked++; if ("//pt." in it) answer() else answer(page(1, "Lia", "English singer", "English text.")) }
        val info = search.of("Lia")!!
        assertEquals("Tradução text.", info.text); assertTrue(info.translated)
        // Guardada: da segunda vez, funciona sem internet.
        assertEquals(info, search.of("LIA")); assertEquals(2, asked)
        assertTrue(runCatching { ArtistInfoSearch(dir, { null }) { throw IOException() }.of("Outra") }.exceptionOrNull() is IOException)
    }
}
