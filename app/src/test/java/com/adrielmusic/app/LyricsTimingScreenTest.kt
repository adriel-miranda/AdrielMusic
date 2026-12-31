package com.adrielmusic.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.Accent
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.ThemeMode
import com.adrielmusic.app.online.LyricsTranslation
import com.adrielmusic.app.online.SpeechPack
import com.adrielmusic.app.online.SpeechPacks
import com.adrielmusic.app.playback.PlayerConnection
import com.adrielmusic.app.playback.PlayerState
import com.adrielmusic.app.playback.TimingState
import com.adrielmusic.app.playback.VerseTiming
import com.adrielmusic.app.ui.AdrielMusicTheme
import com.adrielmusic.app.ui.ArtistPage
import com.adrielmusic.app.ui.Library
import com.adrielmusic.app.ui.PhotoState
import com.adrielmusic.app.ui.screens.PlayerLinks
import com.adrielmusic.app.ui.screens.PlayerScreen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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
class LyricsTimingScreenTest {
    @get:Rule val rule = createComposeRule()
    private val app = ApplicationProvider.getApplicationContext<AdrielMusicApp>()
    private val db = Room.inMemoryDatabaseBuilder(app, MusicDatabase::class.java).allowMainThreadQueries().build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val packs = SpeechPacks(app)
    private val song = Song(id = 1, uri = "file:///1", fileKey = "1", title = "Farol", artist = "Lia", album = "", durationMs = 60_000)
    private val plain = Lyrics("1", "Verso um\nVerso dois\n\nVerso três", "", rule = Lyrics.RULE)

    @After fun end() { scope.cancel(); packs.delete(); db.close() }

    private fun install() = listOf(packs.model(SpeechPack.PORTUGUESE), packs.tokens(SpeechPack.PORTUGUESE)).forEach { it.parentFile!!.mkdirs(); it.writeText("x") }
    private fun wait(text: String) = rule.waitUntil(5_000) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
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

    private fun open(timing: VerseTiming) {
        val links = PlayerLinks(Library(listOf(song), byId = mapOf(1L to song), loaded = true), { ArtistPage.NotFound }, { PhotoState.NotFound }, {}, {}, {}, {}, {}, timing)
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
    }

    @Test fun `sem o modelo, so pergunta se quer baixar`() {
        runBlocking { db.dao().saveLyrics(plain) }
        open(VerseTiming(db.dao(), packs, { "pt" }, scope) { _, _, _, _, _ -> error("não devia ouvir") })
        wait("Baixe uma vez (103 MB)")
        rule.onNodeWithText("Baixar").assertExists()
        shot("baixar")
    }

    @Test fun `com o modelo, a letra parada passa a acompanhar e fica guardada`() {
        install()
        runBlocking { db.dao().saveLyrics(plain) }
        val go = CompletableDeferred<Unit>()
        var asked = emptyList<String>()
        open(VerseTiming(db.dao(), packs, { "pt" }, scope) { _, pack, language, verses, progress ->
            asked = listOf(pack.name, language) + verses
            progress(0.42f)
            go.await()
            "[00:01.00]Verso um\n[00:02.00]Verso dois\n[00:03.00]Verso três"
        })
        wait("42%")
        rule.onNodeWithText("Karaokê").assertDoesNotExist()
        shot("ouvindo")
        go.complete(Unit)
        wait("encontrado pelo celular")
        rule.onNodeWithText("Karaokê").assertExists()
        shot("pronta")
        assertEquals(listOf("PORTUGUESE", "pt", "Verso um", "Verso dois", "Verso três"), asked)
        assertTrue(runBlocking { db.dao().lyrics("1") }!!.synced!!.startsWith(Lyrics.HEARD))
    }

    @Test fun `quando nao da para ouvir, avisa e nao tenta de novo`() {
        install()
        runBlocking { db.dao().saveLyrics(plain) }
        var times = 0
        val timing = VerseTiming(db.dao(), packs, { "pt" }, scope) { _, _, _, _, _ -> times++; null }
        open(timing)
        wait("Não consegui entender bem o canto")
        val saved = runBlocking { db.dao().lyrics("1") }!!
        assertEquals(Lyrics.NOT_HEARD, saved.synced)
        timing.start(song, saved, allowDownload = false)
        Thread.sleep(200)
        assertEquals(1, times)
    }

    @Test fun `cancelar para, e so recomeca se a pessoa pedir`() {
        install()
        runBlocking { db.dao().saveLyrics(plain) }
        var times = 0
        val timing = VerseTiming(db.dao(), packs, { "pt" }, scope) { _, _, _, _, _ -> times++; CompletableDeferred<String>().await() }
        open(timing)
        wait("Ouvindo a música")
        rule.onNodeWithText("Cancelar").performClick()
        wait("está sem o tempo dos versos")
        timing.start(song, plain, allowDownload = false)
        assertEquals(TimingState.Cancelled, timing.states.value["1"])
        rule.onNodeWithText("Acompanhar").performClick()
        rule.waitUntil(5_000) { times == 2 }
        // Tempos do acervo nunca são trocados pelos encontrados no celular.
        runBlocking {
            db.dao().saveLyrics(plain.copy(synced = "[00:09.00]certo"))
            db.dao().saveVerseTimes("1", plain.text, "[00:01.00]outro")
            assertEquals("[00:09.00]certo", db.dao().lyrics("1")!!.synced)
        }
    }

    @Test fun `letra colada ganha os tempos do acervo sem baixar nada`() {
        runBlocking { db.dao().saveLyrics(plain.copy(rule = Lyrics.OWN)) }
        open(VerseTiming(db.dao(), packs, { "ja" }, scope, { "[00:01.00]Verso um\n[00:02.00]Verso dois\n[00:03.00]Verso três" }) { _, _, _, _, _ -> error("não devia ouvir") })
        wait("Letra colocada por você")
        rule.onNodeWithText("Karaokê").assertExists()
        val saved = runBlocking { db.dao().lyrics("1") }!!
        assertEquals(plain.text, saved.text)
        assertEquals(Lyrics.OWN, saved.rule)
        assertTrue(saved.synced!!.contains("Verso dois"))
    }
}
