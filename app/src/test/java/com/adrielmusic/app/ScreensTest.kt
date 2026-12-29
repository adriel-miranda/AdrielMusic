package com.adrielmusic.app

import android.app.Application
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.filterToOne
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onParent
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.adrielmusic.app.data.Listen
import kotlinx.coroutines.flow.first
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.printToString
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.Song
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** Percorre as telas principais com uma biblioteca de exemplo. */
@RunWith(RobolectricTestRunner::class)
class ScreensTest {
    /** O Robolectric não simula a conexão com o serviço de reprodução. */
    @get:Rule(order = 0) val noPlaybackService = object : ExternalResource() {
        override fun before() = shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .declareActionUnbindable("androidx.media3.session.MediaSessionService")
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private fun waitFor(text: String) =
        try {
            rule.waitUntil(8_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("“$text” não apareceu. Na tela:\n" + rule.onAllNodes(isRoot()).printToString(maxDepth = 50), e)
        }

    @Test fun `navega, pesquisa sem acento e cria playlist`() {
        val app = rule.activity.application as AdrielMusicApp
        runBlocking {
            listOf("Coração Elétrico", "Maré Alta").forEachIndexed { i, title ->
                app.repository.dao.insertSong(
                    Song(uri = "file:///x$i", fileKey = title, title = title, artist = "Lia", album = "Litoral", durationMs = 60_000, addedAt = 1L + i),
                )
            }
        }
        waitFor("Adicionadas recentemente")

        rule.onNodeWithContentDescription("Pesquisar").performClick()
        waitFor("Música, artista ou álbum")
        rule.onNodeWithText("Música, artista ou álbum").performTextInput("coracao")
        waitFor("Coração Elétrico")
        rule.onNodeWithText("Maré Alta").assertDoesNotExist()
        // A pesquisa também leva ao catálogo gratuito e ao Google.
        waitFor("Na internet")
        rule.onNodeWithText("Músicas gratuitas").assertExists()
        rule.onNodeWithText("Pesquisar na web").assertExists()
        rule.onNodeWithText("Link do Spotify").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        rule.onNodeWithText("Playlist, álbum ou música").performTextInput("https://exemplo.com/a")
        waitFor("Este não é um link de música, álbum ou playlist do Spotify.")
        rule.onNodeWithText("Ler lista").assertIsNotEnabled()
        rule.onNodeWithText("Playlist, álbum ou música").performTextReplacement("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=x")
        rule.onNodeWithText("Ler lista").assertIsEnabled()
        rule.onNodeWithText("Cancelar").performClick()

        rule.onNodeWithText("Biblioteca").performClick()
        waitFor("Recentes")
        rule.onAllNodesWithText("Artistas").onFirst().performClick()
        waitFor("2 músicas")

        rule.onAllNodesWithText("Playlists").onLast().performClick()
        waitFor("Crie sua primeira playlist")
        rule.onNodeWithContentDescription("Nova playlist").performClick()
        rule.onNodeWithText("Nome da playlist").performTextInput("Treino")
        rule.onNodeWithText("Criar").performClick()
        waitFor("Esta playlist ainda está vazia.")
        rule.onNodeWithText("Adicionar músicas").performClick()
        waitFor("Escolha as músicas")
        rule.onNodeWithText("Maré Alta").performClick()
        rule.onNodeWithText("Coração Elétrico").performClick()
        rule.onNodeWithText("Adicionar 2 músicas").performClick()
        waitFor("2 músicas · 2 min")
        rule.onNodeWithContentDescription("Arrastar Maré Alta").assertExists()

        rule.onNodeWithContentDescription("Opções").performClick()
        rule.onNodeWithText("Editar nome e capa").performClick()
        rule.onNodeWithText("Nome da playlist").performTextReplacement("Viagem")
        rule.onNodeWithText("Salvar").performClick()
        waitFor("Viagem")

        rule.onNodeWithText("Início").performClick()
        waitFor("Suas playlists")
        rule.onNodeWithText("Mais ouvidas de", substring = true).assertExists()
        val now = System.currentTimeMillis()
        runBlocking {
            repeat(3) { app.repository.dao.saveListen(Listen(now - it, "Maré Alta", "Maré Alta", "Lia", null, 60_000)) }
            app.repository.dao.saveListen(Listen(now - 9, "Coração Elétrico", "Coração Elétrico", "Lia", null, 60_000))
        }
        waitFor("3 vezes")
        rule.onNodeWithText("Mais ouvidas de", substring = true).onParent().onChildren().filterToOne(hasText("Ver tudo")).performClick()
        waitFor("4 minutos")
        waitFor("Lia · 3 vezes")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Retrospectiva ${java.time.LocalDate.now().year}"))
        rule.onNodeWithText("Retrospectiva ${java.time.LocalDate.now().year}").performClick()
        waitFor("Deslize para ver o que marcou o seu ano.")
        for (text in listOf("4 minutos", "A sua música do ano", "Suas mais ouvidas", "Quem mais tocou para você", "Mês a mês", "Criar uma playlist com elas")) {
            rule.onNode(hasScrollToIndexAction()).performTouchInput { swipeLeft() }
            waitFor(text)
        }
        rule.onNodeWithText("Criar uma playlist com elas").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        val lists = { rule.waitForIdle(); runBlocking { app.repository.dao.observePlaylists().first() } }
        try {
            rule.waitUntil(8_000) { lists().any { it.name.startsWith("Mais ouvidas de") && it.songCount == 2 } }
        } catch (e: ComposeTimeoutException) {
            throw AssertionError("${lists()}\n" + rule.onAllNodes(isRoot()).printToString(maxDepth = 50), e)
        }
        rule.onNodeWithContentDescription("Fechar retrospectiva").performClick()
        waitFor("Artistas mais ouvidos")
        rule.onNodeWithText("Início").performClick()
        waitFor("Favoritas")

        rule.onNodeWithContentDescription("Configurações").performClick()
        waitFor("Aparência")
        rule.onNodeWithText("Claro").performClick()
        rule.onNodeWithText("Aparência").assertIsDisplayed()
    }
}
