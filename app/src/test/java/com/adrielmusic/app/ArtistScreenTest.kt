package com.adrielmusic.app

import android.view.View
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onRoot
import com.adrielmusic.app.data.Accent
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.ThemeMode
import com.adrielmusic.app.online.ArtistInfo
import com.adrielmusic.app.online.ArtistPhoto
import com.adrielmusic.app.playback.PlayerState
import com.adrielmusic.app.ui.AdrielMusicTheme
import com.adrielmusic.app.ui.ArtistAbout
import com.adrielmusic.app.ui.ArtistPage
import com.adrielmusic.app.ui.ArtistPicture
import com.adrielmusic.app.ui.PhotoState
import com.adrielmusic.app.ui.screens.DetailScreen
import com.adrielmusic.app.ui.screens.SongActions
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
@Config(qualifiers = "w360dp-h800dp-xhdpi")
class ArtistScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test fun `a foto ocupa o alto da pagina, com o nome embaixo a esquerda`() {
        val songs = (1L..30L).map { Song(id = it, uri = "file:///$it", fileKey = "$it", title = "Música $it", artist = "Banda Exemplo", durationMs = 60_000) }
        var back = 0
        var view: View? = null
        // FOTO, no ambiente, mostra uma imagem de verdade e TELA guarda a tela.
        val image = File(System.getenv("FOTO") ?: "nao-existe.jpg")
        rule.setContent {
            view = LocalView.current
            AdrielMusicTheme(if (System.getenv("CLARO") != null) ThemeMode.LIGHT else ThemeMode.DARK, Accent.entries[0]) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    DetailScreen(
                        "Banda Exemplo", "30 músicas", null, Icons.Rounded.Person, songs, SongActions(PlayerState(), emptySet(), { _, _ -> }, { _, _ -> }, {}), { back++ },
                        about = { ArtistAbout("Banda Exemplo", ArtistPage.Found(ArtistInfo("Banda Exemplo", "Banda de rock", "A Banda Exemplo toca desde cedo.", "https://pt.wikipedia.org/wiki/X", "pt"))) {} },
                        photo = { ArtistPicture("Banda Exemplo", PhotoState.Found(ArtistPhoto(image, "")), true, null, it) }, photoCredit = "Foto: Rui · CC BY 4.0",
                    )
                }
            }
        }
        System.getenv("TELA")?.let { path ->
            repeat(20) { Thread.sleep(50); rule.waitForIdle() }
            rule.runOnIdle {
                val b = android.graphics.Bitmap.createBitmap(view!!.width, view!!.height, android.graphics.Bitmap.Config.ARGB_8888)
                view!!.draw(android.graphics.Canvas(b))
                File(path).outputStream().use { b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
        val photo = rule.onNodeWithContentDescription("Foto de Banda Exemplo").getUnclippedBoundsInRoot()
        val whole = rule.onRoot().getUnclippedBoundsInRoot()
        assertEquals(listOf(0.dp, 0.dp, whole.right), listOf(photo.left, photo.top, photo.right))
        val name = rule.onAllNodesWithText("Banda Exemplo")[0].getUnclippedBoundsInRoot()
        assertTrue("$name em $photo", name.left <= 24.dp && name.top > photo.bottom * 0.6f && name.bottom <= photo.bottom)
        rule.onNodeWithText("Foto: Rui · CC BY 4.0").assertIsDisplayed()
        rule.onNodeWithText("Banda de rock").assertIsDisplayed()
        // Rolando, o nome fica no alto e a volta continua à mão.
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(20)
        rule.onNodeWithText("Música 19").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("Banda Exemplo")[0].getUnclippedBoundsInRoot().let { it.top < 80.dp })
        rule.onNodeWithContentDescription("Voltar").performClick()
        assertEquals(1, back)
    }
}
