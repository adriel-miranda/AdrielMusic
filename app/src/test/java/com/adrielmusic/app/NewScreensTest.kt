package com.adrielmusic.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.adrielmusic.app.data.Accent
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.ThemeMode
import com.adrielmusic.app.data.TidySuggestion
import com.adrielmusic.app.drive.DriveProblem
import com.adrielmusic.app.drive.DriveState
import com.adrielmusic.app.drive.DriveWork
import com.adrielmusic.app.floating.CapsuleVerse
import com.adrielmusic.app.floating.FloatingCapsule
import com.adrielmusic.app.floating.FloatingCard
import com.adrielmusic.app.floating.FloatingSong
import com.adrielmusic.app.floating.capsuleSpot
import com.adrielmusic.app.ui.AdrielMusicTheme
import com.adrielmusic.app.ui.MusicViewModel
import com.adrielmusic.app.ui.screens.BackupScreen
import com.adrielmusic.app.ui.screens.DriveActions
import com.adrielmusic.app.ui.screens.DriveContent
import com.adrielmusic.app.ui.screens.DriveSummary
import com.adrielmusic.app.ui.screens.TidyScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import com.adrielmusic.app.data.Rhythm
import com.adrielmusic.app.data.workout
import com.adrielmusic.app.ui.Library
import com.adrielmusic.app.ui.screens.SongActions
import com.adrielmusic.app.ui.screens.WorkoutScreen
import com.adrielmusic.app.playback.PlayerState
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h851dp-xhdpi")
class NewScreensTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private var view: View? = null

    private fun show(content: @Composable () -> Unit) = rule.setContent { view = LocalView.current; AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) { Surface { content() } } }
    private fun photo(name: String, width: Int = 786, height: Int = 1702) {
        val dir = System.getenv("TELA_LETRA") ?: return
        rule.runOnIdle {
            val b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            view!!.draw(Canvas(b).apply { drawColor(Color.GRAY) })
            File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test fun `arrumar nomes muda so as marcadas`() {
        val found = listOf("Lia - Farol (Clipe Oficial)", "Lia - Maré [Letra]").mapIndexed { i, old ->
            TidySuggestion(Song(id = i + 1L, uri = "", fileKey = "$i", title = old, artist = "Canal das Letras"), listOf("Farol", "Maré")[i], "Lia", "Litoral", null)
        } + TidySuggestion(Song(id = 9, uri = "", fileKey = "9", title = "Areia", artist = "Lia"), "Areia", "Lia", "", "https://exemplo/capa.jpg")
        var state by mutableStateOf(MusicViewModel.Tidying(1, 3, found.take(1)))
        var applied = emptyList<TidySuggestion>()
        show { TidyScreen(state, {}) { applied = it } }
        rule.onNodeWithText("Arrumar as marcadas (1)").assertIsNotEnabled()
        state = MusicViewModel.Tidying(3, 3, found)
        rule.onNodeWithText("Maré").performClick()
        photo("arrumar")
        rule.onNodeWithText("Arrumar as marcadas (2)").assertIsEnabled().performClick()
        assertEquals(listOf("Farol", "Areia"), applied.map { it.title })
        state = MusicViewModel.Tidying()
        rule.onNodeWithText("Tudo em ordem").assertExists()
    }

    @Test fun `tela do Google Drive`() {
        val asked = mutableListOf<String>()
        val actions = DriveActions({ asked += "conectar" }, { asked += "mandar $it" }, { asked += "liberar" }, { asked += "trazer" }, { asked += "sair" }, { asked += "dados $it" }, { asked += "espaço $it" }, { asked += "menores $it" }, { asked += "sozinho $it" }, { asked += "permitir" })
        var settings by mutableStateOf(Settings())
        var denied by mutableStateOf<DriveProblem?>(null)
        var summary by mutableStateOf(DriveSummary(300, 0, 0, 0, 0))
        var state by mutableStateOf(DriveState())
        show { DriveContent(settings, state, summary, denied, false, {}, actions, asks = true) }
        rule.onNodeWithText("Conectar ao Google Drive").performClick()
        denied = DriveProblem.NOT_READY
        rule.waitForIdle()
        rule.onNodeWithText("SHA-1").performScrollTo().assertExists()
        rule.onNodeWithText("com.adrielmusic.app", substring = true).assertExists()
        photo("drive-passos")
        settings = Settings(driveAccount = "voce@gmail.com", driveUpload = true)
        summary = DriveSummary(300, 210, 120, 90, 640_000_000, 0, 780_000_000, 24, 20)
        state = DriveState(DriveWork("Mandando para o Drive", 30, 120), null, 9_300_000_000)
        rule.waitForIdle()
        photo("drive")
        rule.onNodeWithText("Liberar espaço no celular").performScrollTo().assertIsNotEnabled()
        state = DriveState(freeBytes = 9_300_000_000)
        rule.onNodeWithText("2 GB").performScrollTo().performClick()
        rule.onNodeWithText("Liberar espaço no celular").performScrollTo().performClick()
        rule.onNodeWithText("Trazer todas de volta").performScrollTo().performClick()
        rule.onNodeWithText("Trazer").performClick()
        rule.onNodeWithText("Versões menores para ouvir offline").performScrollTo().performClick()
        settings = settings.copy(driveSmall = true); summary = summary.copy(small = 40)
        state = DriveState(freeBytes = 9_300_000_000, shrinking = DriveWork("Fazendo as versões menores", 40, 210))
        rule.waitForIdle()
        photo("drive-menores")
        rule.onNodeWithText("Versões menores para ouvir offline").performScrollTo().performClick()
        rule.onNodeWithText("Apagar").performClick()
        rule.onNodeWithText("Permitir").assertDoesNotExist()
        rule.onNodeWithText("Cuidar das músicas sozinho").performScrollTo().performClick()
        rule.onNodeWithText("Ligar").performClick()
        settings = settings.copy(driveAuto = true)
        rule.waitForIdle()
        photo("drive-sozinho")
        rule.onNodeWithText("Permitir").performScrollTo().performClick()
        assertEquals(listOf("conectar", "espaço 2000", "liberar", "trazer", "menores true", "menores false", "sozinho true", "permitir"), asked)
    }

    @Test fun `tela do modo treino`() {
        val songs = (1L..40).map { Song(id = it, uri = "file:///$it", fileKey = "k$it", title = "Música $it", artist = "Artista ${it % 7}", durationMs = 200_000) }
        var rhythms by mutableStateOf(emptyMap<String, Rhythm>())
        var measures by mutableStateOf(false)
        val played = mutableListOf<Int>(); val saved = mutableListOf<String>()
        val library = Library(songs = songs, byId = songs.associateBy { it.id }, loaded = true)
        val actions = SongActions(PlayerState(), emptySet(), { _, _ -> }, { list, _ -> played += list.size }, {})
        show { WorkoutScreen(library, rhythms, measures, actions, { pace, minutes -> workout(songs, rhythms, pace, minutes, random = kotlin.random.Random(1)) }, {}, { measures = it }) { name, _ -> saved += name } }
        rule.onNodeWithText("Medir agora").performClick()
        rule.onNodeWithText("Medindo o ritmo").assertExists()
        rhythms = songs.associate { it.fileKey to Rhythm(70 + it.id.toInt() * 2, it.id / 300f) }
        rule.waitForIdle()
        photo("treino")
        rule.onNodeWithText("Forte").performClick()
        rule.onNodeWithText("15 min").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Começar").performClick()
        rule.onNodeWithText("Salvar como playlist").performClick()
        assertTrue(played.single() in 4..5)
        assertEquals(listOf("Treino forte"), saved)
    }

    @Test fun `tela da copia automatica`() {
        var stopped = false
        show { BackupScreen(0, { 0 to 0L }, {}, {}, { _, _ -> }, {}, Settings(autoBackupFolder = "content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FCopias", autoBackupAt = 1_790_000_000_000), {}, { stopped = true }, {}) }
        rule.onNodeWithText("Pasta: ", substring = true).assertExists()
        photo("copia")
        rule.onNodeWithText("Cópia automática").performScrollTo().performClick()
        assertEquals(true, stopped)
    }

    @Test fun `letra e traducao so nos controles abertos`() {
        val player = androidx.media3.exoplayer.ExoPlayer.Builder(rule.activity).build()
        var closed = 0
        var verse by mutableStateOf<CapsuleVerse?>(CapsuleVerse("I've become so numb", "Eu me tornei tão insensível"))
        var open by mutableStateOf(false)
        val song = FloatingSong("Numb", "Linkin Park", null, true)
        rule.mainClock.autoAdvance = false
        rule.setContent {
            view = LocalView.current
            AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) {
                if (open) FloatingCard(song, player, 361, { closed++ }, verse) {} else FloatingCapsule(song, capsuleSpot(72, 2f, Rect(370, 14, 416, 60)), false, { open = true }, {})
            }
        }
        rule.onNodeWithText("I've become so numb", useUnmergedTree = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("Tocando Numb. Toque para abrir os controles").performClick()
        repeat(3) { rule.mainClock.advanceTimeBy(300); rule.waitForIdle() }
        rule.onNodeWithText("I've become so numb").assertExists()
        rule.onNodeWithText("Eu me tornei tão insensível").assertExists()
        photo("cartao-letra", 786, 480)
        rule.mainClock.advanceTimeBy(20_000)
        assertEquals("com letra, não fecha sozinho", 0, closed)
        val before = rule.onNodeWithContentDescription("Próxima").fetchSemanticsNode().positionInRoot.y
        verse = null
        repeat(3) { rule.mainClock.advanceTimeBy(300); rule.waitForIdle() }
        rule.onNodeWithText("I've become so numb").assertDoesNotExist()
        assertEquals("o cartão não muda de tamanho entre os versos", before, rule.onNodeWithContentDescription("Próxima").fetchSemanticsNode().positionInRoot.y)
        player.release()
    }
}
