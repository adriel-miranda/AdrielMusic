package com.adrielmusic.app

import com.adrielmusic.app.data.Accent
import com.adrielmusic.app.data.ThemeMode
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Config
import com.adrielmusic.app.ui.screens.PlayerScreen
import com.adrielmusic.app.ui.AdrielMusicTheme
import com.adrielmusic.app.playback.PlayerState
import com.adrielmusic.app.playback.PlayerConnection
import com.adrielmusic.app.online.LyricsTranslation
import com.adrielmusic.app.data.Lyrics
import android.graphics.Rect
import android.app.Application
import android.app.Service
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.Album
import com.adrielmusic.app.data.Artist
import com.adrielmusic.app.data.Genre
import com.adrielmusic.app.data.Language
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.parseLrc
import com.adrielmusic.app.floating.FloatingCapsule
import com.adrielmusic.app.floating.FloatingCard
import com.adrielmusic.app.floating.FloatingPlayer
import com.adrielmusic.app.floating.FloatingSong
import com.adrielmusic.app.floating.capsuleSpot
import com.adrielmusic.app.online.ArtistInfo
import com.adrielmusic.app.ui.ArtistPage
import com.adrielmusic.app.ui.Library
import com.adrielmusic.app.ui.screens.LyricsCard
import com.adrielmusic.app.ui.screens.PlayerLinks
import com.adrielmusic.app.ui.screens.SongCards
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.time.Duration

/** Os cartões abaixo dos controles e o mini player que fica sobre os outros apps. */
@androidx.annotation.OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class PlayerPageTest {
    @get:Rule val rule = createComposeRule()

    private fun song(id: Long, title: String, artist: String, album: String = "", genre: String = "", language: String = "") =
        Song(id = id, uri = "file:///$id", fileKey = "$id", title = title, artist = artist, album = album, genre = genre, language = language, durationMs = 60_000)

    @Test fun `cartoes mostram letra, artista e creditos, e levam ao lugar certo`() {
        val now = song(1, "Farol", "Lia feat. Caetê", "Litoral", "MPB", "pt")
        val songs = listOf(now, song(2, "Maré", "Lia", "Litoral", "MPB", "pt"), song(3, "Trem", "Zeca", "", "Samba", "pt"))
        val library = Library(
            songs, listOf(Artist("Lia", listOf(songs[1])), Artist("Zeca", listOf(songs[2]))), listOf(Album("k", "Litoral", "Lia", songs.take(2))),
            genres = listOf(Genre("MPB", songs.take(2))), languages = listOf(Language("pt", songs)), byId = songs.associateBy { it.id }, loaded = true,
        )
        val opened = mutableListOf<String>()
        val links = PlayerLinks(
            library, { ArtistPage.Found(ArtistInfo(it, "cantora", "$it canta desde cedo.", "https://pt.wikipedia.org/wiki/Lia", "pt")) },
            { com.adrielmusic.app.ui.PhotoState.Found(com.adrielmusic.app.online.ArtistPhoto(java.io.File("foto.jpg"), "Foto: Rui · CC BY 4.0")) },
            { opened += "artista $it" }, { opened += "álbum" }, { opened += "gênero $it" }, { opened += "idioma $it" }, {},
        )
        val lines = parseLrc((1..30).joinToString("\n") { "[00:%02d.00]verso $it".format(it) })
        rule.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                LyricsCard(null, true, lines, 5, emptyMap()) { opened += "letra" }
                SongCards(now, links, visible = true)
            }
        }
        // Só os versos em volta do atual.
        for (i in 5..9) rule.onNodeWithText("verso $i").assertExists()
        rule.onNodeWithText("verso 2").assertDoesNotExist()
        rule.onNodeWithText("Mostrar letra").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Lia canta desde cedo.") == 1 }
        rule.onNodeWithText("2 músicas na sua biblioteca").assertExists()
        rule.onNodeWithText("Participação").assertExists()
        rule.onNodeWithText("Ver músicas").performScrollTo().performClick()
        rule.onNodeWithText("Ver álbum").performScrollTo().performClick()
        rule.onNodeWithText("Mais MPB").performSemanticsAction(SemanticsActions.OnClick)
        rule.onNodeWithText("Cantadas em português").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(listOf("letra", "artista Lia", "álbum", "gênero MPB", "idioma pt"), opened)
    }

    private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onAllNodesWithTextCount(text: String) =
        onAllNodes(androidx.compose.ui.test.hasText(text)).fetchSemanticsNodes().size

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w393dp-h851dp-xhdpi")
    @Test fun `a letra abre pelo cartao, com o karaoke e as outras opcoes`() {
        val app = ApplicationProvider.getApplicationContext<AdrielMusicApp>()
        val now = song(1, "Farol", "Lia", "Litoral", "MPB", "pt")
        val lyrics = Lyrics(now.fileKey, "verso", (1..9).joinToString("\n") { "[00:0$it.00]verso $it" })
        val links = PlayerLinks(Library(listOf(now), byId = mapOf(1L to now), loaded = true), { ArtistPage.NotFound }, { com.adrielmusic.app.ui.PhotoState.NotFound }, {}, {}, {}, {}, {})
        rule.setContent {
            AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) {
                PlayerScreen(
                    now, mapOf(1L to now), PlayerState(), PlayerConnection(app) {}, false, {}, {}, {}, {}, {}, { Result.success(lyrics) }, { _, _ -> }, true,
                    false, {}, { _, _, _ -> LyricsTranslation.Failed }, {}, {}, app.karaoke, {}, links,
                )
            }
        }
        rule.waitUntil(5_000) { rule.onAllNodesWithTextCount("Mostrar letra") == 1 }
        rule.onNodeWithContentDescription("Letra da música").assertDoesNotExist()
        for (button in listOf("Ver na televisão", "Volume", "Compartilhar música", "Fila de reprodução")) rule.onNodeWithContentDescription(button).assertExists()
        rule.onNodeWithText("Karaokê").assertDoesNotExist()
        rule.onNodeWithText("Mostrar letra").performScrollTo().performClick()
        rule.onNodeWithText("Karaokê").assertExists()
        rule.onNodeWithContentDescription("Traduzir para o português").assertExists()
    }

    /** Um tocador que só finge: guarda o que foi pedido. */
    private class Fake(context: Application) : ForwardingPlayer(ExoPlayer.Builder(context).build()) {
        val asked = mutableListOf<String>()
        val listeners = mutableListOf<Player.Listener>()
        var ready = true
        var items = 1
        override fun addListener(listener: Player.Listener) { listeners += listener }
        override fun removeListener(listener: Player.Listener) { listeners -= listener }
        override fun getPlayWhenReady() = ready
        override fun getPlaybackState() = Player.STATE_READY
        override fun getMediaItemCount() = items
        override fun getMediaMetadata() = MediaMetadata.Builder().setTitle("Farol").setArtist("Lia").build()
        override fun getDuration() = 164_000L
        override fun getCurrentPosition() = 114_000L
        override fun isCommandAvailable(command: Int) = true
        override fun play() { asked += "tocar"; ready = true }
        override fun pause() { asked += "pausar"; ready = false }
        override fun seekToNext() { asked += "próxima" }
        override fun seekToPrevious() { asked += "anterior" }
        fun changed() = listeners.toList().forEach {
            it.onEvents(this, Player.Events(androidx.media3.common.FlagSet.Builder().add(Player.EVENT_PLAY_WHEN_READY_CHANGED).build()))
        }
    }

    @Test fun `cartao flutuante tem tempo e controles`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val player = Fake(app)
        var opened = false
        rule.setContent { FloatingCard(FloatingSong("Farol", "Lia", null, true), player, 340, {}) { opened = true } }
        rule.onNodeWithText("1:54").assertExists()
        rule.onNodeWithText("2:44").assertExists()
        for (button in listOf("Anterior", "Pausar", "Próxima")) rule.onNodeWithContentDescription(button).performClick()
        assertEquals(listOf("anterior", "pausar", "próxima"), player.asked)
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText("Farol").performClick()
        assertEquals(true, opened)
        player.release()
    }

    @Test fun `capsula aceita toque torto, e so sai com um arrasto claro para cima`() {
        val done = mutableListOf<String>()
        val spot = capsuleSpot(40, 1f, null)
        rule.setContent { FloatingCapsule(FloatingSong("Farol", "Lia", null, true), spot, false, { done += "abriu" }, { done += "saiu" }) }
        val capsule = rule.onNodeWithContentDescription("Tocando Farol. Toque para abrir os controles")
        fun touch(x: Float, y: Float, dx: Float, dy: Float, hold: Long = 50): String {
            done.clear()
            capsule.performTouchInput { down(androidx.compose.ui.geometry.Offset(x, y)); advanceEventTime(hold); moveBy(androidx.compose.ui.geometry.Offset(dx / 2, dy / 2)); moveBy(androidx.compose.ui.geometry.Offset(dx / 2, dy / 2)); up() }
            return done.joinToString()
        }
        // Só o que fica abaixo da barra (40) recebe toque de verdade: vale até nos cantos.
        assertEquals("abriu", touch(4f, 72f, 0f, 0f))
        assertEquals("abriu", touch(148f, 42f, 0f, 0f))
        assertEquals("dedo escorregou", "abriu", touch(76f, 60f, 14f, -22f))
        assertEquals("puxou para baixo", "abriu", touch(76f, 50f, 0f, 60f))
        assertEquals("segurou", "abriu", touch(76f, 50f, 0f, 0f, hold = 1_500))
        assertEquals("saiu", touch(76f, 60f, 5f, -50f))
        rule.onNodeWithTag("tracinho", useUnmergedTree = true).assertExists()
    }

    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    @Config(qualifiers = "w393dp-h851dp-xhdpi")
    @Test fun `tela da capsula`() {
        val dir = System.getenv("TELA_LETRA") ?: return
        var view: View? = null
        rule.setContent {
            view = androidx.compose.ui.platform.LocalView.current
            AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) { FloatingCapsule(FloatingSong("Farol", "Lia", null, true), capsuleSpot(72, 2f, Rect(370, 14, 416, 60)), false, {}, {}) }
        }
        rule.runOnIdle {
            val b = android.graphics.Bitmap.createBitmap(320, 160, android.graphics.Bitmap.Config.ARGB_8888)
            view!!.draw(android.graphics.Canvas(b).apply { drawColor(android.graphics.Color.GRAY) })
            java.io.File(dir, "capsula.png").outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun `capsula abre com um toque`() {
        var opened = false
        rule.setContent { FloatingCapsule(FloatingSong("Farol", "Lia", null, true), capsuleSpot(80, 2f, null), false, { opened = true }, {}) }
        rule.onNodeWithContentDescription("Tocando Farol. Toque para abrir os controles").performClick()
        assertEquals(true, opened)
    }

    @Test fun `capsula cabe na barra de status, em volta da camera`() {
        // Barra de 40 dp, sem recorte: inteira dentro da barra e só a faixa de toque passa dela.
        val plain = capsuleSpot(80, 2f, null)
        assertEquals(0, plain.top)
        assertTrue(plain.center - plain.height / 2 >= 0 && plain.center + plain.height / 2 <= 80 && plain.reach > 0)
        // Câmera no meio: sobra lugar para a capa e as barrinhas dos dois lados.
        val hole = capsuleSpot(110, 2.75f, Rect(500, 20, 580, 100))
        assertEquals(60, hole.center)
        assertTrue(hole.width - 80 >= 2 * 26 * 2.75f)
        // Barra baixa ainda serve; recorte largo ou sem barra, fica logo abaixo.
        assertEquals(0, capsuleSpot(72, 3f, null).top)
        assertEquals(96, capsuleSpot(96, 3f, Rect(240, 0, 840, 90)).top)
        assertEquals(0, capsuleSpot(0, 3f, null).top)
        assertTrue("cabe um dedo", plain.touch >= 2 * 150 && plain.reach >= 2 * 36)
    }

    class Host : Service() { override fun onBind(intent: Intent?) = null }

    @Test fun `mini player so aparece fora do app, ligado, autorizado e com musica`() {
        val app = ApplicationProvider.getApplicationContext<AdrielMusicApp>()
        val service = Robolectric.buildService(Host::class.java).create().get()
        val windows = Shadow.extract<ShadowWindowManagerImpl>(service.getSystemService(WindowManager::class.java))
        val player = Fake(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        fun shown(): Int { shadowOf(Looper.getMainLooper()).idle(); return windows.views.count { v: View -> (v.layoutParams as WindowManager.LayoutParams).type == WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY } }
        ShadowSettings.setCanDrawOverlays(true)
        app.settings.update { it.copy(floatingPlayer = false) }
        app.onScreen.value = false
        val floating = FloatingPlayer(service, player, scope)
        assertEquals("desligado", 0, shown())
        app.settings.update { it.copy(floatingPlayer = true) }
        assertEquals("ligado", 1, shown())
        app.onScreen.value = true
        assertEquals("com o app aberto", 0, shown())
        ShadowSettings.setCanDrawOverlays(false)
        app.onScreen.value = false
        assertEquals("sem autorização", 0, shown())
        ShadowSettings.setCanDrawOverlays(true)
        player.changed()
        assertEquals("autorizado", 1, shown())
        player.ready = false
        player.changed()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        assertEquals("pausada há pouco", 1, shown())
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(31))
        assertEquals("pausada há um minuto", 0, shown())
        player.ready = true
        player.changed()
        assertEquals("voltou a tocar", 1, shown())
        // O cartão pede a própria largura; fechado, a janela volta ao tamanho da cápsula.
        val window = Class.forName("com.adrielmusic.app.floating.FloatingPlayer").getDeclaredField("window").run { isAccessible = true; get(floating) } as com.adrielmusic.app.floating.FloatingWindow
        fun width() = (windows.views.last().layoutParams as WindowManager.LayoutParams).width
        window.resize(700)
        assertEquals(700, width())
        assertEquals("o cartão fica abaixo da barra", window.spot.bar, (windows.views.last().layoutParams as WindowManager.LayoutParams).y)
        window.resize(WindowManager.LayoutParams.WRAP_CONTENT)
        assertEquals(WindowManager.LayoutParams.WRAP_CONTENT, width())
        assertEquals("a cápsula volta para o alto", window.spot.top, (windows.views.last().layoutParams as WindowManager.LayoutParams).y)
        player.items = 0
        player.changed()
        assertEquals("fila vazia", 0, shown())
        floating.release()
        assertEquals(0, player.listeners.size)
        scope.cancel()
        player.release()
    }
}
