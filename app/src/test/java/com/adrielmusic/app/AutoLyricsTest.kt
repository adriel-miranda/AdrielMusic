package com.adrielmusic.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.room.Room
import com.adrielmusic.app.data.*
import com.adrielmusic.app.online.*
import com.adrielmusic.app.playback.HeardPiece
import com.adrielmusic.app.playback.hearWords
import com.adrielmusic.app.playback.versesFrom
import com.adrielmusic.app.ui.screens.LyricsCard
import com.adrielmusic.app.ui.AdrielMusicTheme
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class AutoLyricsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val app = RuntimeEnvironment.getApplication() as AdrielMusicApp
    private val db = Room.inMemoryDatabaseBuilder(app, MusicDatabase::class.java).allowMainThreadQueries().build()
    private val dao = db.dao()
    @After fun close() = db.close()

    private fun song(key: String, title: String = "Música $key", language: String = "") = Song(uri = "u$key", fileKey = key, title = title, artist = "Lia", durationMs = 200_000, language = language, languageState = LanguageState.UNKNOWN)
    private fun row(title: String, artist: String, seconds: Int) = JSONObject().put("title", title).put("duration", seconds).put("artist", JSONObject().put("name", artist))

    @Test fun `nome oficial so quando parece a mesma gravacao`() {
        fun pick(title: String, artist: String, vararg rows: JSONObject) = pickOfficial(rows.toList(), title, artist, 200_000).map { it.title }
        assertEquals(listOf("Rap do Satoru Gojo Mundo Infinito"), pick("Rap do Gojo (Jujutsu Kaisen)", "Enygma Rapper", row("Rap do Satoru Gojo Mundo Infinito", "Enygma", 201)))
        assertEquals(listOf("Propaganda (Ao Vivo)"), pick("Propaganda", "Jorge e Mateus", row("Propaganda (Ao Vivo)", "Jorge & Mateus", 204)))
        // Só "rap do" em comum, outra duração, ou outro artista com um título comum: não serve.
        assertEquals(emptyList<String>(), pick("Rap do Luffy", "Enygma", row("Rap do Zoro", "Enygma", 200)))
        assertEquals(emptyList<String>(), pick("Rap do Gojo", "Enygma", row("Rap do Satoru Gojo", "Enygma", 215)))
        assertEquals(emptyList<String>(), pick("Meu Amor", "Canal X", row("Meu Amor", "Zeca", 200)))
    }

    @Test fun `letra ao vivo serve para a de estudio, sem os tempos`() {
        fun lrc(title: String, artist: String, seconds: Int) = JSONObject().put("trackName", title).put("artistName", artist).put("duration", seconds).put("plainLyrics", "a\nb").put("syncedLyrics", "[00:01.00] a\n[00:02.00] b")
        fun pick(row: JSONObject) = pickOtherTake(JSONArray(listOf(row)).toString(), "Farol (Ao Vivo)", "Lia", 200_000)
        assertEquals(FoundLyrics("a\nb", null), pick(lrc("Farol", "Lia", 230)))
        assertNotNull(pick(lrc("Farol", "Lia", 201))!!.synced)
        assertNull(pick(lrc("Farol", "Zeca", 200)))
        assertNull(pick(lrc("Farol (Remix)", "Lia", 200)))
    }

    private val tokens = listOf("<unk>", "▁o", "▁mar", "▁lua", "▁de", "▁Vem", "s", ".", "▁céu", "▁sol", "▁voz", "▁luz", "▁paz", "▁cor", "▁flor", "<blk>")

    @Test fun `palavras ouvidas viram versos com tempo`() {
        // Uma frase de 11 palavras, sem ponto, com um respiro depois da quinta; depois uma frase curta e uma pausa longa.
        val first = listOf(1, 2, 4, 3, 8, 9, 10, 11, 12, 13, 14).mapIndexed { i, piece -> HeardPiece(100 + i * 5 + if (i >= 5) 8 else 0, piece, 0.95f) }
        val second = listOf(HeardPiece(200, 5, 0.9f), HeardPiece(204, 2, 0.9f), HeardPiece(206, 6, 0.9f), HeardPiece(207, 7, 0.9f)) + listOf(HeardPiece(400, 9, 0.9f), HeardPiece(404, 10, 0.9f))
        assertEquals("[00:07.80]O mar de lua céu\n[00:10.44]Sol voz luz paz cor flor\n[00:15.80]Vem mars\n[00:18.06]\n[00:31.80]Sol voz", versesFrom(first + second, tokens))
        assertNull("incerto demais", versesFrom((first + second).map { it.copy(chance = 0.6f) }, tokens))
        assertNull("quase nada", versesFrom(second, tokens))
        assertNull(versesFrom(emptyList(), tokens))
    }

    @Test fun `palavra na divisa de dois trechos entra uma vez so`() {
        val frames = List(4_000) { FloatArray(2) { i -> (it % 7 + i).toFloat() } }
        val asked = ArrayList<Int>()
        // "lua" começa em 249 (fim do primeiro trecho, de 250 respostas) e termina em 251.
        val heard = hearWords(frames, { it == 3 }, { _, length ->
            asked += length
            if (asked.size == 1) listOf(HeardPiece(249, 3, 1f), HeardPiece(251, 6, 1f), HeardPiece(260, 3, 1f)) else listOf(HeardPiece(24, 3, 1f), HeardPiece(26, 6, 1f), HeardPiece(35, 3, 1f))
        })
        assertEquals(listOf(2_200, 2_200), asked)
        assertEquals(listOf(249, 251, 260), heard.map { it.at })
    }

    private inner class Writer(var need: WriterNeed = WriterNeed.DOWNLOAD) : LyricsWriter {
        val asked = ArrayList<String>()
        override fun need() = need
        override suspend fun download(onProgress: (Float) -> Unit) { onProgress(1f); need = WriterNeed.READY }
        override suspend fun write(song: Song, onProgress: (Float) -> Unit): String? { asked += song.fileKey; return if (song.fileKey == "3") null else "[00:01.00]Escrita\n[00:03.00]pela IA" }
    }

    @Test fun `procura primeiro, a IA escreve o que falta, e a verdadeira entra no lugar`() = runBlocking {
        listOf(song("1"), song("2"), song("3"), song("4", "カワキヲアメク"), song("5", language = "ko"), song("6", language = INSTRUMENTAL), song("7")).forEach { dao.insertSong(it) }
        dao.saveLyrics(Lyrics("7", "minha", "", rule = Lyrics.OWN))
        var time = 1_000_000_000_000
        var online = false
        val real = hashMapOf("1" to FoundLyrics("de verdade", "[00:01.00]de verdade\n[00:02.00]mesmo"))
        val searched = ArrayList<String>()
        val lyrics = SongLyrics(dao, LyricsTranslator(app), { if (!online) throw IOException(); synchronized(searched) { searched += it.fileKey }; real[it.fileKey] }, { time })
        val writer = Writer()
        val finder = LyricsFinder(dao, { s -> lyrics.of(s).getOrThrow().let { it != null && it.rule != Lyrics.AI } }, { true }, writer, now = { time }, pause = {})

        // Sem internet, nada é escrito antes de saber se existe a de verdade.
        finder.run(); finder.write()
        assertEquals(emptyList<String>(), writer.asked)
        online = true
        finder.run()
        assertEquals(setOf("1", "2", "3", "4", "5", "6"), searched.toSet())
        finder.want(song("3"))
        finder.write()
        assertEquals("a aberta primeiro; outro alfabeto e instrumental, não", listOf("3", "2"), writer.asked)
        assertEquals("de verdade", dao.lyrics("1")!!.text)
        assertEquals(Lyrics.AI, dao.lyrics("2")!!.rule)
        assertEquals(listOf(1_000L, 3_000L), parseLrc(dao.lyrics("2")!!.synced!!).map { it.timeMs })
        assertNull(dao.lyrics("3"))
        assertEquals("minha", dao.lyrics("7")!!.text)

        // Não pergunta nem ouve de novo à toa.
        searched.clear()
        finder.run(); finder.write()
        assertEquals(0, searched.size)
        assertEquals(2, writer.asked.size)
        assertEquals("Escrita\npela IA", lyrics.of(song("2")).getOrThrow()!!.text)

        // Uma semana depois, a letra de verdade apareceu, mesmo sem os tempos.
        time += 8L * 24 * 60 * 60 * 1000
        real["2"] = FoundLyrics("agora sim", null)
        finder.run()
        assertEquals("agora sim", dao.lyrics("2")!!.text)
        assertEquals(Lyrics.RULE, dao.lyrics("2")!!.rule)
        // Com outro título, procura na hora.
        searched.clear()
        lyrics.of(song("3", "Outro nome"))
        assertEquals(listOf("3"), searched)
    }

    @Test fun `o download continua de onde parou e recusa arquivo trocado`() = runBlocking {
        val body = ByteArray(300_000) { (it % 251).toByte() }
        MockWebServer().use { server ->
            val packs = SpeechPacks(app, server.url("/m").toString())
            server.enqueue(MockResponse().setBody(Buffer().write(body)).setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
            assertTrue(runCatching { packs.download(SpeechPack.PORTUGUESE, "0", 300_000) {} }.exceptionOrNull() is IOException)
            val have = packs.bytes()
            assertTrue("guardou $have", have in 1 until 300_000)
            server.enqueue(MockResponse().setResponseCode(206).setBody(Buffer().write(body, have.toInt(), body.size - have.toInt())))
            assertTrue("chegou inteiro, e a assinatura não bate", runCatching { packs.download(SpeechPack.PORTUGUESE, "0", 300_000) {} }.exceptionOrNull() is WrongPackException)
            server.takeRequest()
            assertEquals("bytes=$have-", server.takeRequest().getHeader("Range"))
            assertEquals(0L, packs.bytes())
            // De outro tamanho: nem baixa.
            server.enqueue(MockResponse().setBody(Buffer().write(body)))
            assertTrue(runCatching { packs.download(SpeechPack.PORTUGUESE, "0", 299_999) {} }.exceptionOrNull() is WrongPackException)
        }
    }

    @Test fun `a previa da letra sobe e a caixa nao muda de tamanho`() {
        val lines = (0 until 30).map { i -> LyricLine(i * 1_000L, if (i % 5 == 2) "" else if (i % 2 == 0) "Curto $i" else "Um verso bem mais comprido, que ocupa duas linhas na tela $i") }
        val verses = lines.filterIndexed { i, _ -> i % 3 == 0 }.associate { it.text to "Tradução que também pode ocupar mais de uma linha inteira aqui" }
        val current = mutableIntStateOf(0)
        var view: View? = null
        rule.setContent { view = LocalView.current; AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) { LyricsCard(Result.success(Lyrics("1", "x", "y")), true, lines, current.intValue, verses) {} } }
        val button = HashSet<Float>()
        for (i in listOf(0, 1, 2, 3, 7, 8, 15, 16, 27, 29)) {
            rule.runOnIdle { current.intValue = i }
            rule.waitForIdle()
            button += rule.onNodeWithText("Mostrar letra").getUnclippedBoundsInRoot().top.value
            if (lines[i].text.isNotEmpty()) rule.onNodeWithText(lines[i].text).assertIsDisplayed()
            System.getenv("TELA_LETRA")?.let { dir -> if (i in listOf(3, 8)) rule.runOnIdle {
                val b = Bitmap.createBitmap(view!!.width, view!!.height, Bitmap.Config.ARGB_8888); view!!.draw(Canvas(b)); File(dir, "previa$i.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } }
        }
        assertEquals("o botão embaixo dos versos nunca sai do lugar", 1, button.size)
        rule.onNodeWithTag("previa", useUnmergedTree = true).assertExists()
    }
}
