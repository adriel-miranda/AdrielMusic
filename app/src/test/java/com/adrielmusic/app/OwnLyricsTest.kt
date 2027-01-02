package com.adrielmusic.app

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.Accent
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.OwnLyrics
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.ThemeMode
import com.adrielmusic.app.data.parseLrc
import com.adrielmusic.app.online.LyricsTranslation
import com.adrielmusic.app.online.LyricsTranslator
import com.adrielmusic.app.online.SongLyrics
import com.adrielmusic.app.online.SpeechPack
import com.adrielmusic.app.online.SpeechPacks
import com.adrielmusic.app.online.almostSame
import com.adrielmusic.app.online.pickLyrics
import com.adrielmusic.app.playback.PlayerConnection
import com.adrielmusic.app.playback.PlayerState
import com.adrielmusic.app.playback.VerseTiming
import com.adrielmusic.app.ui.AdrielMusicTheme
import com.adrielmusic.app.ui.ArtistPage
import com.adrielmusic.app.ui.Library
import com.adrielmusic.app.ui.PhotoState
import com.adrielmusic.app.ui.screens.PlayerLinks
import com.adrielmusic.app.ui.screens.PlayerScreen
import com.adrielmusic.app.ui.screens.lyricsSearchAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w360dp-h780dp-xhdpi")
class OwnLyricsTest {
    @get:Rule val rule = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<AdrielMusicApp>()
    private val db = Room.inMemoryDatabaseBuilder(app, MusicDatabase::class.java).allowMainThreadQueries().build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val packs = SpeechPacks(app)
    private val lyrics = SongLyrics(db.dao(), LyricsTranslator(app))
    private val song = Song(id = 1, uri = "file:///1", fileKey = "1", title = "Farol & Mar", artist = "Lia", album = "", durationMs = 60_000)

    @After fun end() { scope.cancel(); packs.delete(); db.close() }

    @Test fun `texto copiado de um site fica limpo`() {
        val new = OwnLyrics.from("1", "  Verso\u00A0um \r\nVerso   dois\r\n\r\n\r\n\r\nVerso três\u200B\n\n", null)!!
        assertEquals("Verso um\nVerso dois\n\nVerso três", new.text)
        assertEquals("", new.synced)
        assertEquals(Lyrics.OWN, new.rule)
        assertNull(OwnLyrics.from("1", " \n 12 \n♪", null))
    }

    @Test fun `corrigir uma palavra mantem os tempos, mudar os versos nao`() {
        val old = Lyrics("1", "Verso hum\nVerso dois", Lyrics.HEARD + "\n[00:01.50]Verso hum\n[00:05.00]\n[00:09.25]Verso dois", 300, "x", Lyrics.RULE)
        assertEquals("Verso hum\nVerso dois", OwnLyrics.editable(old))
        val fixed = OwnLyrics.from("1", "Verso um\n\nVerso dois", old)!!
        assertEquals(listOf(1_500L to "Verso um", 5_000L to "", 9_250L to "Verso dois"), parseLrc(fixed.synced!!).map { it.timeMs to it.text })
        assertTrue(fixed.synced!!.startsWith(Lyrics.HEARD))
        assertEquals(300L, fixed.offsetMs)
        assertNull(fixed.translation)
        val other = OwnLyrics.from("1", "Verso um\nMais um\nVerso dois", old)!!
        assertEquals("" to 0L, other.synced to other.offsetMs)
        assertEquals("x", OwnLyrics.from("1", OwnLyrics.editable(old), old)!!.translation)
    }

    @Test fun `letra colada ja com os tempos nao precisa ser ouvida`() {
        val new = OwnLyrics.from("1", "[ar:Lia]\n[00:01.00]Verso um\n[00:02.00]Verso dois", null)!!
        assertEquals("Verso um\nVerso dois", new.text)
        assertEquals(2, parseLrc(new.synced!!).size)
    }

    @Test fun `nome de artista quase igual serve, com a mesma duracao`() {
        assertTrue(almostSame("nouz", "nous")); assertTrue(almostSame("matue", "matuee"))
        assertFalse(almostSame("lia", "lea")); assertFalse(almostSame("skank", "slank dois")); assertFalse(almostSame("drake", "blake"))
        fun json(by: String, seconds: Int) = """[{"trackName":"Quando Eu Crescer","artistName":"$by","duration":$seconds,"plainLyrics":"Um\\nDois","syncedLyrics":null}]"""
        fun find(by: String, seconds: Int, near: Boolean) = pickLyrics(json(by, seconds), "Quando Eu Crescer", "nOuz", 175_000, near)
        assertNull(find("nOus", 175, false))
        assertNotNull(find("nOus", 175, true))
        assertNull(find("nOus", 185, true))
        assertNull(find("Aline Barros", 175, true))
    }

    @Test fun `a busca leva titulo e artista`() = assertEquals("https://www.google.com/search?q=letra%20Farol%20%26%20Mar%20Lia", lyricsSearchAddress(song))

    private var view: View? = null
    private fun shot(name: String) {
        val dir = System.getenv("TELA_LETRA") ?: return
        repeat(12) { Thread.sleep(50); rule.waitForIdle() }
        rule.runOnIdle {
            val b = Bitmap.createBitmap(view!!.width, view!!.height, Bitmap.Config.ARGB_8888)
            view!!.draw(Canvas(b))
            File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
    private fun wait(text: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun `sem letra, a pessoa cola, o celular ouve e ela acompanha`() {
        listOf(packs.model(SpeechPack.PORTUGUESE), packs.tokens(SpeechPack.PORTUGUESE)).forEach { it.parentFile!!.mkdirs(); it.writeText("x") }
        app.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("", "Verso um\nVerso dois\n\nVerso trez"))
        var heard = 0
        val timing = VerseTiming(db.dao(), packs, { "pt" }, scope) { _, _, _, verses, _ -> heard++; verses.withIndex().joinToString("\n") { (i, v) -> "[00:0${i + 1}.00]$v" } }
        val links = PlayerLinks(Library(listOf(song), byId = mapOf(1L to song), loaded = true), { ArtistPage.NotFound }, { PhotoState.NotFound }, {}, {}, {}, {}, {}, timing, lyrics::write, lyrics::delete)
        rule.setContent {
            view = LocalView.current
            AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) {
                PlayerScreen(
                    song, mapOf(1L to song), PlayerState(), PlayerConnection(app) {}, false, {}, {}, {}, {}, {}, { Result.success(db.dao().lyrics("1")) }, { _, _ -> }, true,
                    false, {}, { _, _, _ -> LyricsTranslation.Failed }, {}, {}, app.karaoke, {}, links,
                )
            }
        }
        wait("Mostrar letra")
        rule.onNodeWithText("Mostrar letra").performScrollTo().performClick()
        wait("Procurar em outros sites")
        shot("sem-letra")
        rule.onNodeWithText("Colar letra").performClick()
        wait("Um verso por linha")
        rule.onNodeWithText("Apagar letra").assertDoesNotExist()
        shot("colar")
        rule.onNodeWithText("Salvar").performClick()
        wait("Letra colocada por você. O tempo dos versos")
        rule.onNodeWithText("Karaokê").assertExists()
        shot("colada")
        assertEquals(1, heard)

        rule.onNodeWithText("Corrigir ou trocar a letra").performScrollTo().performClick()
        rule.onNode(hasSetTextAction()).performTextReplacement("Verso um\nVerso dois\nVerso três")
        rule.onNodeWithText("Salvar").performClick()
        wait("Verso três")
        val saved = runBlocking { db.dao().lyrics("1") }!!
        assertEquals(listOf(1_000L, 2_000L, 3_000L), parseLrc(saved.synced!!).map { it.timeMs })
        assertEquals("os tempos foram aproveitados", 1, heard)
        // Uma busca no acervo não troca a letra da pessoa.
        assertEquals(saved, runBlocking { lyrics.of(song) }.getOrThrow())

        rule.onNodeWithText("Corrigir ou trocar a letra").performScrollTo().performClick()
        rule.onNodeWithText("Apagar letra").performClick()
        wait("Procurar em outros sites")
        assertNull(runBlocking { db.dao().lyrics("1") })
    }
}
