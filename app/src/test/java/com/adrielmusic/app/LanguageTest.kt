package com.adrielmusic.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.*
import com.adrielmusic.app.data.artistClues
import com.adrielmusic.app.data.leadArtists
import com.adrielmusic.app.online.ArtistInfoSearch
import com.adrielmusic.app.ui.aboutWhom
import com.adrielmusic.app.online.pickArtist
import com.adrielmusic.app.online.videoAddress
import com.adrielmusic.app.playback.SongLanguage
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
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val finder = LanguageFinder(dao, { asked += it.title; mapOf("dois" to portuguese, "one" to english)[it.title].orEmpty() }, identify, { true }, pause = {})
        assertEquals(0, finder.run())
        assertEquals(mapOf("um" to "pt", "dois" to "pt", "sem letra" to "pt", "one" to "en", "sozinha" to "", "夜に駆ける" to "ja", "sem artista" to ""), dao.languages())
        // A que já tinha letra não foi pedida, e nenhuma é pedida duas vezes.
        assertFalse("um" in asked); assertEquals(asked, asked.distinct())
        finder.run(); assertEquals(5, asked.size)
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
        val finder = LanguageFinder(dao, { if (!online) throw IOException() else english }, identify, { true }, pause = {})
        assertEquals(6, finder.run())
        online = true
        assertEquals(0, finder.run())
        assertEquals(setOf("en"), dao.languages().values.toSet())
        // Desligado nas configurações: nada sai do celular.
        dao.insertSong(song("g"))
        assertEquals(1, LanguageFinder(dao, { error("pediu") }, identify, { false }, pause = {}).run())
        val scope = CoroutineScope(Dispatchers.Default)
        LanguageFinder(dao, { english }, identify, { true }) { delay(1) }.watch(scope)
        repeat(30) { dao.insertSong(song("nova$it")); delay(2) }
        withTimeout(10_000) { dao.observeWithoutLanguageCheck().first { it == 0 } }
        scope.cancel()
        assertEquals(setOf("en"), dao.languages().values.toSet())
    }

    @Test fun `as que ficam sem letra são ouvidas uma vez`() = withDao { dao ->
        listOf("um", "dois", "ruído", "quebrada", "escolhida", "com letra").forEach { dao.insertSong(song(it)) }
        val heard = mutableListOf<String>()
        var closed = 0
        val listener = object : LanguageListener {
            override suspend fun languageOf(song: Song, expected: String): String { heard += song.title; if (song.title == "quebrada") error("arquivo"); return mapOf("um" to "vi", "dois" to "zxx")[song.title].orEmpty() }
            override fun close() { closed++ }
        }
        var on = false
        val finder = LanguageFinder(dao, { if (it.title == "com letra") english else "" }, identify, { true }, { on }, { listener }, {})
        finder.run()
        dao.pickLanguage(dao.allSongs().filter { it.title == "escolhida" }.map { it.id }, "es")
        // Desligado: ninguém é ouvido.
        finder.listen(); assertEquals(emptyList<String>(), heard)
        on = true
        finder.listen()
        assertEquals(setOf("um", "dois", "ruído", "quebrada"), heard.toSet())
        assertEquals(mapOf("um" to "vi", "dois" to "zxx", "ruído" to "", "quebrada" to "", "escolhida" to "es", "com letra" to "en"), dao.languages())
        assertEquals(1, closed)
        assertEquals(LanguageState.GUESS, dao.allSongs().first { it.title == "um" }.languageState)
        // Nenhuma é ouvida de novo, nem volta a ser procurada.
        finder.run(); finder.listen()
        assertEquals(4, heard.size)
    }

    @Test fun `deduz pelo gênero, pelo título e pelas ouvidas do mesmo artista`() = withDao { dao ->
        fun s(key: String, artist: String, genre: String = "") = song(key, artist).copy(genre = genre)
        listOf(s("moda", "Dupla", "Sertanejo"), s("g1", "Grupo"), s("g2", "Grupo"), s("g3", "Grupo"), s("g4", "Grupo"), s("g5", "Grupo"), s("カワキヲアメク", "Minami"), s("Rap do Naruto (ナルト)", "Alguém"), s("Canção de você", "Outra")).forEach { dao.insertSong(it) }
        val heard = java.util.Collections.synchronizedList(mutableListOf<Pair<String, String>>())
        val listener = object : LanguageListener {
            override suspend fun languageOf(song: Song, expected: String): String { heard += song.title to expected; return if (song.artist == "Grupo") "es" else expected }
            override fun close() {}
        }
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val finder = LanguageFinder(dao, { asked += it.title; "" }, identify, { true }, { true }, { listener }, {})
        finder.run(); finder.listen()
        assertFalse("カワキヲアメク" in asked); assertTrue("Rap do Naruto (ナルト)" in asked)
        // Três ouvidas bastam para as outras duas do grupo, e a sertaneja nem precisa ser ouvida.
        assertEquals(3, heard.count { it.first.startsWith("g") }); assertFalse(heard.any { it.first == "moda" })
        assertEquals("pt", heard.first { it.first == "Canção de você" }.second)
        assertEquals(mapOf("moda" to "pt", "g1" to "es", "g2" to "es", "g3" to "es", "g4" to "es", "g5" to "es", "カワキヲアメク" to "ja", "Canção de você" to "pt"), dao.languages() - "Rap do Naruto (ナルト)")
    }

    @Test fun `letras procuradas ao mesmo tempo`() = withDao { dao ->
        repeat(40) { dao.insertSong(song("m$it", "a$it")) }
        val now = java.util.concurrent.atomic.AtomicInteger(); val most = java.util.concurrent.atomic.AtomicInteger()
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val finder = LanguageFinder(dao, { asked += it.title; most.accumulateAndGet(now.incrementAndGet(), ::maxOf); delay(20); now.decrementAndGet(); english }, identify, { true }, pause = {})
        assertEquals(0, finder.run())
        assertEquals(40 to 40, asked.size to asked.distinct().size)
        assertEquals(4, most.get())
    }

    @Test fun `letra só pelo título exige a mesma duração e um artista só`() {
        fun row(name: String, artist: String, seconds: Int) = """{"trackName":"$name","artistName":"$artist","duration":$seconds,"plainLyrics":"um verso","syncedLyrics":"[00:01.00] um verso\n[00:05.00] outro"}"""
        fun pick(title: String, vararg rows: String) = com.adrielmusic.app.online.pickByTitle("[" + rows.joinToString(",") + "]", title, 200_000)?.text
        assertEquals("um verso", pick("Mar de Dentro", row("Mar de dentro", "Lia", 201), row("Mar de Dentro", "Lia", 240)))
        assertEquals(null, pick("Mar de Dentro", row("Mar de dentro", "Lia", 201), row("Mar de Dentro", "Rui", 200)))
        assertEquals(null, pick("Mar de Dentro", row("Mar de dentro (ao vivo)", "Lia", 200)))
        assertEquals(null, pick("Hello", row("Hello", "Lia", 200)))
        assertEquals("a \"b\"\nc", com.adrielmusic.app.ui.screens.textFromPage("\"a \\\"b\\\"\\nc\"")); assertEquals("", com.adrielmusic.app.ui.screens.textFromPage("null"))
    }

    @Test fun `idioma pelo som só com certeza`() {
        fun notes(vararg shares: Pair<String, Float>) = FloatArray(100) { -9f }.also { n -> shares.forEach { (tag, share) -> n[SongLanguage.LANGUAGES.indexOf(tag).let { if (it < 0) 99 else it }] = kotlin.math.ln(share) } }
        fun part(voice: FloatArray, presence: Float = 0.5f) = SongLanguage.Excerpt(voice, voice, presence)
        fun decide(vararg parts: SongLanguage.Excerpt, last: Boolean = true) = SongLanguage.decide(parts.toList(), last)
        assertEquals(99, SongLanguage.LANGUAGES.distinct().size)
        assertEquals("vi", decide(part(notes("vi" to 0.8f, "en" to 0.2f)), part(notes("vi" to 0.6f, "th" to 0.4f))))
        // Um refrão em inglês não muda a música, e trecho sem voz não conta.
        assertEquals("ko", decide(part(notes("ko" to 0.9f)), part(notes("ko" to 0.9f)), part(notes("en" to 0.9f)), part(notes("km" to 0.9f), 0.02f)))
        assertEquals("", decide(part(notes("es" to 0.4f, "pt" to 0.4f, "it" to 0.2f))))
        assertEquals("", decide(part(notes("km" to 0.95f, "en" to 0.05f))))
        val silent = part(notes("en" to 0.05f, "ninguém" to 0.95f), 0.01f)
        assertEquals("zxx", decide(silent, silent))
        assertEquals("", decide(silent, silent, last = false))
        assertEquals("", decide(part(notes("en" to 0.9f, "ninguém" to 0.1f), 0.01f)))
        // Menos da metade só basta no fim, e bem à frente dos outros.
        val leading = part(notes("pl" to 0.42f, "en" to 0.1f, "de" to 0.1f, "ru" to 0.1f, "cs" to 0.1f, "sk" to 0.1f, "fi" to 0.08f))
        assertEquals(listOf("pl", ""), listOf(decide(leading), decide(leading, last = false)))
        assertEquals("fil", decide(part(notes("tl" to 0.9f))))
        // O título desempata, mas só quando a rede também ouviu esse idioma, e nunca para o inglês.
        fun hinted(tag: String, hint: String) = SongLanguage.decide(List(8) { part(notes(tag to 0.25f, "la" to 0.2f, "de" to 0.2f, "fr" to 0.2f, "ru" to 0.15f)) }, true, hint)
        assertEquals(listOf("it", "", ""), listOf(hinted("it", "it"), hinted("it", "pt"), hinted("en", "en")))
        // No começo, com dois trechos, é preciso mais folga; sem separar a voz, mais ainda.
        val two = part(notes("es" to 0.6f, "pt" to 0.4f))
        assertEquals(listOf("", "es"), listOf(decide(two, two, last = false), decide(two, two, two, two, last = false)))
        assertEquals(listOf("es", "", "", ""), listOf(SongLanguage.quick(List(2) { notes("es" to 0.85f, "pt" to 0.15f) }), SongLanguage.quick(List(2) { notes("es" to 0.75f, "pt" to 0.25f) }), SongLanguage.quick(List(2) { notes("km" to 0.95f, "pt" to 0.05f) }), SongLanguage.quick(listOf(notes("es" to 1f)))))
    }

    @Test fun `som descrito como o Whisper aprendeu`() {
        // Valores calculados à parte, em Python, para o mesmo som.
        val sound = FloatArray(480_000) { i -> if (i < 160_000) (0.5 * kotlin.math.sin(2 * Math.PI * 440 * i / 16_000) + 0.1 * kotlin.math.sin(2 * Math.PI * 3_000 * i / 16_000)).toFloat() else 0f }
        val mel = SongLanguage.whisperMel(sound)
        GOLDEN.forEach { (m, t, value) -> assertEquals("$m $t", value.toFloat(), mel[m.toInt() * 3000 + t.toInt()], 0.002f) }
    }

    @Test fun `clipe no YouTube`() {
        assertEquals("https://www.youtube.com/results?search_query=Lia%20S%C3%B3%20%26%20voc%C3%AA%20clipe", videoAddress(song("Só & você", "Lia")))
        assertEquals("https://www.youtube.com/watch?v=aqz-KE-bpKQ", videoAddress(song("x").copy(fileKey = "download|https://www.youtube.com/watch?v=aqz-KE-bpKQ")))
        assertTrue("results" in videoAddress(song("x").copy(fileKey = "download|https://archive.org/a.mp3")))
    }

    private fun page(index: Int, title: String, description: String, text: String) = JSONObject().put("index", index).put("title", title).put("description", description).put("extract", text).put("fullurl", "https://pt.wikipedia.org/wiki/x")
    private fun answer(vararg pages: JSONObject) = JSONObject().put("query", JSONObject().put("pages", JSONArray(pages.toList()))).toString()

    @Test fun `com varios artistas, a biografia e a do principal`() = runBlocking {
        // A resposta de verdade da Wikipédia: há um baterista de mesmo nome, e o DJ só aparece no artigo da música.
        val drummer = page(1, "Aaron Smith (musician)", "American drummer (born 1950)", "Aaron \"The A-Train\" Smith (born 1950) is a Nashville-based drummer who has played as a member of multiple bands. Aaron Smith played with Romeo Void.")
        val dancin = page(2, "Dancin' (Aaron Smith song)", "2004 single by Aaron Smith featuring Luvli", "\"Dancin' \" is a song by the American DJ Aaron Smith featuring American singer Luvli. A remix by the French duo Krono was released in 2013.")
        val english = JSONObject(answer(page(3, "Aaron Smith", "Topics referred to by the same term", "Aaron Smith may refer to:"), drummer, dancin))
        english.getJSONObject("query").put("redirects", JSONArray(listOf(JSONObject().put("from", "Aaron Smith (DJ)").put("to", "Dancin' (Aaron Smith song)"))))
        val name = "Aaron Smith, Krono, Luvli"
        val title = "Dancin (feat. Luvli) - Krono Remix"
        val clues = artistClues(listOf(song(title).copy(artist = name)), name)
        assertEquals(listOf("krono", "luvli", "dancin"), clues)
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val dir = File(context.cacheDir, "bio${System.nanoTime()}")
        fun search() = ArtistInfoSearch(dir, { null }) { asked += it; if ("//en." in it && "Krono" !in it) english.toString() else answer() }
        val info = search().of(name, clues, listOf(title))!!
        assertEquals("Aaron Smith" to "Dancin'", info.name to info.work)
        assertEquals("Aaron Smith aparece no artigo de “Dancin'”", aboutWhom(name, info))
        assertEquals(4, asked.size); assertTrue(asked.none { "Dancin" in it })
        assertEquals(info, search().of(name, clues, listOf(title))); assertEquals(4, asked.size)

        // O principal é o mais procurado, e não o primeiro nome.
        fun views(title: String, visits: Int, size: Int) = JSONObject().put("title", title).put("length", size).put("pageviews", if (visits == 0) JSONObject() else JSONObject().put("2026-12-01", visits).put("2026-12-02", JSONObject.NULL))
        fun two(first: Int, second: Int) = ArtistInfoSearch(File(context.cacheDir, "bio${System.nanoTime()}"), { null }) { url ->
            val asks = android.net.Uri.decode(url)
            fun band(name: String, address: String) = page(1, name, "banda", "$name é uma banda.").put("fullurl", "https://pt.wikipedia.org/wiki/$address")
            when {
                "pvipcontinue=Coldplay" in asks -> answer(views("Coldplay", second, 90))
                "pageviews" in asks -> JSONObject(answer(views("The Chainsmokers", first, 20), views("Coldplay", 0, 90))).put("continue", JSONObject().put("pvipcontinue", "Coldplay").put("continue", "||info")).toString()
                "titles=The Chainsmokers|" in asks -> answer(band("The Chainsmokers", "The_Chainsmokers"))
                "titles=Coldplay|" in asks -> answer(band("Coldplay", "Coldplay"))
                else -> answer()
            }
        }
        val both = "The Chainsmokers, Coldplay"
        assertEquals("Coldplay", two(700, 2_900).of(both)!!.name)
        assertEquals("The Chainsmokers", two(2_900, 700).of(both)!!.name)
        assertEquals("Coldplay", two(0, 0).of(both)!!.name)
        assertEquals("The Chainsmokers", two(700, 2_900).of(both, titles = listOf("Música (feat. Coldplay)"))!!.name)
        assertEquals("The Chainsmokers", two(700, 2_900).of("The Chainsmokers feat. Coldplay")!!.name)
        assertEquals(listOf(listOf("Aaron Smith"), listOf("Krono", "Luvli")), leadArtists(name, listOf(title)))

        // Um só artista conhecido; nome inteiro com vírgula; dupla que não dá para confirmar.
        fun only(title: String, text: String) = ArtistInfoSearch(File(context.cacheDir, "bio${System.nanoTime()}"), { null }) { url ->
            if (android.net.Uri.decode(url).substringAfter("titles=").split('|').any { it == title }) answer(page(1, title, "", text)) else answer()
        }
        val gotye = only("Gotye", "Gotye é um cantor belga.").of("Gotye, Kimbra")!!
        assertEquals("Sobre Gotye", aboutWhom("Gotye, Kimbra", gotye))
        val tyler = only("Tyler, The Creator", "Tyler, The Creator é um rapper.").of("Tyler, The Creator")!!
        assertNull(aboutWhom("Tyler, The Creator", tyler))
        val pedro = only("Pedro (cantor)", "Pedro é um cantor de Recife.")
        assertNull(pedro.of("Pedro & Paulo"))
        assertEquals("Pedro", pedro.of("Pedro, Paulo")!!.name)

        // Um "não achei" guardado pela versão anterior é procurado de novo.
        val old = File(context.cacheDir, "bio${System.nanoTime()}").apply { mkdirs() }
        val again = ArtistInfoSearch(old, { null }) { answer() }
        assertNull(again.of("Lia, Rui"))
        old.listFiles()!!.single().writeText(JSONObject().put("at", System.currentTimeMillis()).toString())
        assertEquals("Lia", ArtistInfoSearch(old, { null }) { answer(page(1, "Lia", "cantora", "Lia é uma cantora.")) }.of("Lia, Rui")!!.name)
    }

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

    private companion object {
        val GOLDEN = listOf(Triple(0, 0, 0.9887), Triple(10, 5, 1.3487), Triple(11, 500, 1.4382), Triple(12, 500, 1.2935), Triple(13, 700, -0.5618), Triple(40, 500, -0.5618), Triple(55, 500, 0.9410), Triple(56, 500, -0.5618), Triple(57, 500, -0.5618), Triple(79, 500, -0.5618), Triple(12, 999, 1.2956), Triple(56, 1001, -0.0170), Triple(20, 2000, -0.5618))
    }
}
