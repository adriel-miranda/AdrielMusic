package com.adrielmusic.app

import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.parseLrc
import com.adrielmusic.app.online.SpeechPack
import com.adrielmusic.app.online.SpeechPacks
import com.adrielmusic.app.online.pickRetitled
import com.adrielmusic.app.online.titleParts
import com.adrielmusic.app.playback.HeardVerse
import com.adrielmusic.app.playback.Resampler
import com.adrielmusic.app.playback.SongGenre
import com.adrielmusic.app.playback.SpeechPieces
import com.adrielmusic.app.playback.VerseAligner
import com.adrielmusic.app.playback.VoiceEars
import com.adrielmusic.app.playback.hearVoice
import com.adrielmusic.app.online.singingLanguage
import com.adrielmusic.app.online.timesFrom
import com.adrielmusic.app.playback.hearAsianVoice
import com.adrielmusic.app.playback.originalsOf
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.math.ln
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
class VerseTimingTest {
    private val tokens = listOf("<unk>", "lu", "▁lu", "a", "l", "u", "m", "r", "▁", "s", "o", "▁m", "e", ".", "<blk>")
    private val pieces = SpeechPieces(tokens, 0, tokens.size)

    /** Um quadro em que o modelo tem quase certeza do pedaço. */
    private fun frame(token: String) = FloatArray(tokens.size) { ln(if (tokens[it] == token) 0.9f else 0.1f / (tokens.size - 1)) }

    @Test fun `palavras viram os pedacos que o modelo conhece`() {
        val named = { word: String -> pieces.split(word).map { id -> tokens[pieces.kind.indexOf(id)] } }
        assertEquals(listOf("▁lu", "a"), named("lua"))
        assertEquals(listOf("▁m", "a", "r"), named("már"))
        assertEquals(listOf("s", "o", "l"), named("sol"))
    }

    @Test fun `cada verso comeca quando e cantado, mesmo com fala que nao esta na letra`() {
        val verses = listOf("Lua", "Mar", "123", "Sol!")
        val aligner = VerseAligner(pieces, verses)
        val heard = List(5) { "<blk>" } + listOf("▁lu", "a") + List(10) { "<blk>" } + listOf("e", "e", "o") + List(4) { "." } + listOf("▁m", "a", "r") + List(120) { "<blk>" } + listOf("s", "o", "l", "<blk>")
        heard.forEach { aligner.add(frame(it), 0) }
        val found = aligner.align()
        assertEquals(listOf(5, 24, null, 147), found.map { it?.start })
        assertTrue(VerseAligner.trusted(found))
        val lines = parseLrc(Lyrics.HEARD + "\n" + VerseAligner.toLrc(verses, found))
        // O verso sem palavras acompanha o anterior, e a pausa longa ganha um respiro.
        assertEquals(listOf("Lua", "Mar", "", "123", "Sol!").sorted(), lines.map { it.text }.sorted())
        assertEquals(300L, lines.first().timeMs)
        assertEquals(147 * 80L - 100, lines.last().timeMs)
        assertEquals(lines.map { it.timeMs }.sorted(), lines.map { it.timeMs })
        assertTrue(parseLrc(Lyrics.NOT_HEARD).isEmpty())
    }

    @Test fun `letra de outra musica nao e aceita`() {
        val aligner = VerseAligner(pieces, listOf("Sol sol", "Mar mar", "Sol mar"))
        repeat(60) { aligner.add(frame(if (it % 2 == 0) "e" else "u"), 0) }
        assertFalse(VerseAligner.trusted(aligner.align()))
        // Sem som bastante para tantas palavras.
        assertEquals(listOf(null, null), VerseAligner(pieces, listOf("lua", "mar")).align())
        assertFalse(VerseAligner.trusted(listOf(HeardVerse(0, 1, 0.0))))
    }

    @Test fun `avisos e linhas em branco nao sao versos`() =
        assertEquals(listOf("Oi, lua", "Tchau"), VerseAligner.versesOf("[Refrão]\n Oi,  lua \n\n\nTchau\n"))

    @Test fun `mudar a taxa aos poucos da o mesmo que de uma vez`() {
        val x = FloatArray(30_000) { sin(it * 0.05).toFloat() }
        val out = ArrayList<Float>()
        val r = Resampler(44_100, 16_000) { out += it }
        x.forEach(r::add)
        r.finish()
        val whole = SongGenre.resample(x, 44_100, 16_000)
        assertArrayEquals(whole, out.take(whole.size).toFloatArray(), 1e-5f)
    }

    @Test fun `a voz e descrita a cada centesimo de segundo e lida em partes sem sobra`() {
        val ears = VoiceEars { _, gains -> gains.fill(0f) }
        repeat(48_000 * 30) { val v = sin(it * 0.1).toFloat() / 4; ears.add(48_000, v, v) }
        ears.finish()
        assertEquals(3001, ears.frames.size, 2)
        val aligner = VerseAligner(pieces, listOf("lua"))
        val lengths = ArrayList<Int>()
        var given = 0
        hearVoice(ears.frames, tokens.size, aligner, { input, length ->
            assertEquals(80 * length, input.size)
            lengths += length
            FloatArray((length / 8 + 1) * tokens.size) { -3f }.also { given++ }
        })
        assertEquals(listOf(2696, 897), lengths)
    }

    private fun assertEquals(expected: Int, actual: Int, slack: Int = 2) = assertTrue("$expected, veio $actual", kotlin.math.abs(expected - actual) <= slack)

    private fun pack(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { bytes ->
        TarArchiveOutputStream(BZip2CompressorOutputStream(bytes)).use { tar ->
            files.forEach { (name, text) -> tar.putArchiveEntry(TarArchiveEntry(name).apply { size = text.length.toLong() }); tar.write(text.toByteArray()); tar.closeArchiveEntry() }
        }
    }.toByteArray()

    @Test fun `modelo so e guardado se for o verdadeiro`() = runBlocking {
        val body = pack("x/model.int8.onnx" to "modelo", "x/tokens.txt" to "a 0", "../fora.txt" to "nao")
        val sha = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
        MockWebServer().use { server ->
            repeat(2) { server.enqueue(MockResponse().setBody(Buffer().write(body))) }
            val packs = SpeechPacks(RuntimeEnvironment.getApplication(), server.url("/m").toString())
            assertTrue(runCatching { packs.download(SpeechPack.PORTUGUESE, "0", body.size.toLong()) {} }.isFailure)
            assertFalse(packs.has(SpeechPack.PORTUGUESE))
            assertEquals(0L, packs.bytes())
            packs.download(SpeechPack.PORTUGUESE, sha, body.size.toLong()) {}
            assertTrue(packs.has(SpeechPack.PORTUGUESE))
            assertEquals("modelo", packs.model(SpeechPack.PORTUGUESE).readText())
            assertEquals(9L, packs.bytes())
            assertTrue(server.takeRequest().path!!.endsWith("-int8.tar.bz2"))
            packs.delete()
            assertFalse(packs.has(SpeechPack.PORTUGUESE))
        }
    }

    @Test fun `idiomas e seus pedacos`() {
        assertEquals(SpeechPack.PORTUGUESE, SpeechPack.of("pt"))
        assertEquals(512 to 256, SpeechPack.of("en")!!.piecesOf("en", 2561))
        assertEquals(1792 to 256, SpeechPack.of("fr")!!.piecesOf("fr", 2561))
        assertEquals(SpeechPack.ASIAN, SpeechPack.of("ja"))
        assertEquals(0 to 25_055, SpeechPack.of("ko")!!.piecesOf("ko", 25_055))
        assertNull(SpeechPack.of("ar"))
        assertNull(SpeechPack.of("und"))
    }

    private fun row(title: String, artist: String, seconds: Int, verses: List<String>, timed: Boolean) = org.json.JSONObject()
        .put("trackName", title).put("artistName", artist).put("duration", seconds).put("plainLyrics", verses.joinToString("\n"))
        .put("syncedLyrics", if (timed) verses.mapIndexed { i, v -> "[00:%02d.00] $v".format(i + 1) }.joinToString("\n") else org.json.JSONObject.NULL)

    @Test fun `versao com tempo aparece mesmo com outro titulo`() {
        assertEquals(listOf("DO PARAÍSO AO INFERNO", "Rudo Surebrec"), titleParts("Rudo Surebrec: DO PARAÍSO AO INFERNO"))
        assertEquals(emptyList<String>(), titleParts("Farol"))
        val verses = (1..10).map { "verso numero $it" }
        val title = "Rap do Fulano: Fogo no Mar"
        fun pick(text: String?, vararg rows: org.json.JSONObject) = pickRetitled(org.json.JSONArray(rows.toList()).toString(), "Fogo no Mar", title, "Lia", 200_000, text)
        val good = row("FOGO NO MAR | Lia", "Lia", 201, verses, true)
        assertTrue(pick(verses.joinToString("\n"), row("Fogo no Mar", "Lia", 200, listOf("outra", "letra"), true), good)!!.synced!!.contains("verso numero 7"))
        assertTrue(pick(null, good)!!.synced != null)
        // Outra letra, outro artista, outra duração ou ao vivo: não serve.
        assertNull(pick(verses.joinToString("\n"), row("Fogo no Mar", "Lia", 200, listOf("outra", "letra"), true)))
        assertNull(pick(null, row("Fogo no Mar", "Zeca", 200, verses, true)))
        assertNull(pick(null, row("Fogo no Mar", "Lia", 230, verses, true)))
        assertNull(pick(null, row("Fogo no Mar (Ao Vivo)", "Lia", 200, verses, true)))
        assertNull(pick(null, row("Água", "Lia", 200, verses, true)))
    }

    private val japanese = listOf("未熟 無ジョウ されど", "mijuku mujou saredo", "美しくあれ", "utsukushiku are", "No destiny ふさわしく無い", "no destiny fusawashiku nai", "こんなんじゃきっと", "konnan ja kitto")

    @Test fun `titulo de video traz a musica entre aspas e o artista em outra escrita`() {
        assertEquals("カワキヲアメク", titleParts("美波「カワキヲアメク」MV", "Minami").first())
        assertEquals("Monster", titleParts("Skillet - Monster (Official Video)", "Skillet").first())
        fun pick(artist: String, vararg rows: org.json.JSONObject) = pickRetitled(org.json.JSONArray(rows.toList()).toString(), "カワキヲアメク", "美波「カワキヲアメク」MV", artist, 253_000, null)
        assertTrue(pick("Minami", row("カワキヲアメク", "美波", 252, japanese, true))!!.synced != null)
        assertTrue(pick("Minami", row("カワキヲアメク", "Minami (美波)", 252, japanese, true)) != null)
        // Regravação de outra pessoa, outra duração e outra música do mesmo nome no meio do título.
        assertNull(pick("Minami", row("カワキヲアメク", "Zeca", 252, japanese, true)))
        assertNull(pick("Minami", row("カワキヲアメク", "美波", 248, japanese, true)))
        assertNull(pick("Minami", row("カワキヲアメク 続き", "美波", 253, japanese, true)))
    }

    @Test fun `letra colada recebe os tempos do acervo sem mudar o texto`() {
        val archive = "[00:01.00]未熟 無ジョウ されど\n[00:03.00]美しくあれ\n[00:05.00]\n[00:09.00]No destiny ふさわしく無い\n[00:12.00]こんなんじゃきっと"
        val lines = parseLrc(timesFrom(archive, japanese)!!)
        assertEquals(japanese, lines.map { it.text }.filter { it.isNotEmpty() })
        // A pronúncia aparece junto com o verso.
        assertEquals(listOf(1_000L, 1_000L, 3_000L, 3_000L, 5_000L, 9_000L, 9_000L, 12_000L, 12_000L), lines.map { it.timeMs })
        // Um verso dividido fica entre os vizinhos; outra letra não recebe tempo nenhum.
        val split = parseLrc(timesFrom("[00:10.00]primeiro verso\n[00:20.00]segundo verso\n[00:30.00]terceiro verso", listOf("Primeiro verso", "extra", "Segundo verso", "Terceiro verso"))!!)
        assertEquals(listOf(10_000L, 15_000L, 20_000L, 30_000L), split.map { it.timeMs })
        assertNull(timesFrom(archive, listOf("outra letra", "sem relação", "com a música", "do acervo")))
    }

    @Test fun `pronuncia no alfabeto latino nao e cantada de novo`() {
        assertEquals(listOf(null, 0, null, 2, null, 4, null, 6), originalsOf(japanese))
        assertEquals(listOf(1, null, 3, null), originalsOf(listOf("mijuku", "未熟", "are", "あれ")))
        // Um refrão em inglês no meio da letra é cantado.
        assertEquals(listOf<Int?>(null, null, null, null, null), originalsOf(listOf("未熟", "されど", "あれ", "Baby come back", "きっと")))
        assertEquals("ja", singingLanguage(japanese))
        assertEquals("ko", singingLanguage(listOf("보고 싶다", "이렇게", "I miss you")))
        assertEquals("zh", singingLanguage(listOf("好一朵", "茉莉花")))
        assertNull(singingLanguage(listOf("Eu fui a 東京", "ontem", "à noite", "de trem")))
    }

    @Test fun `o modelo asiatico recebe os quadros juntos e devolve um tempo por verso`() {
        val ears = VoiceEars(kaldi = true) { _, gains -> gains.fill(0f) }
        repeat(48_000 * 30) { val v = sin(it * 0.1).toFloat() / 4; ears.add(48_000, v, v) }
        ears.finish()
        assertEquals(2998, ears.frames.size, 3)
        val aligner = VerseAligner(pieces, listOf("lua"))
        val counts = ArrayList<Int>()
        hearAsianVoice(ears.frames, tokens.size, FloatArray(560), FloatArray(560) { 1f }, aligner, { input, count, take ->
            assertEquals(560 * count, input.size, 0)
            counts += count
            // Notas de qualquer tamanho viram chances.
            take(java.nio.FloatBuffer.wrap(FloatArray(count * tokens.size) { val t = it / tokens.size; if (tokens[it % tokens.size] == (if (counts.size == 1 && t == 100) "▁lu" else if (counts.size == 1 && t == 101) "a" else "<blk>")) 60f else 40f }))
        })
        assertEquals(listOf(350, 250), counts)
        assertEquals(100, aligner.align().single()!!.start, 0)
    }
}
