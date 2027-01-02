package com.adrielmusic.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.adrielmusic.app.data.ArtistFound
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.suggestedCopy
import com.adrielmusic.app.ui.screens.DuplicatesScreen
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h800dp-xhdpi")
class DuplicatesScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private fun song(id: Long, artist: String, size: Int, favorite: Long = 0) = Song(id = id, uri = "u$id", fileKey = "$id.mp3|$size", title = "Farol", artist = artist, durationMs = 200_000, favoritedAt = favorite)
    // A primeira é favorita e maior, mas o nome é de um canal que ninguém conhece.
    private val songs = listOf(song(1, "Lia Oficial Canal", 9_000, 5), song(2, "Lia", 5_000))
    private val both = ArtistFound(photo = true, biography = true)

    @Test fun `fica a que tem foto e biografia`() {
        val one = ArtistFound(photo = true, biography = false)
        assertEquals(2L, suggestedCopy(songs, emptySet(), mapOf("Lia" to both, "Lia Oficial Canal" to one)).id)
        assertEquals("sem arquivo, não serve", 1L, suggestedCopy(songs, setOf(2L), mapOf("Lia" to both)).id)
        assertEquals("sem diferença, a de antes", 1L, suggestedCopy(songs, emptySet(), emptyMap()).id)
    }

    @Test fun `a tela espera saber antes de sugerir`() {
        val answer = CompletableDeferred<Unit>()
        var kept: Long? = null
        rule.setContent { DuplicatesScreen(songs, emptySet(), {}, {}, { groups -> kept = groups.single().first.id }) { name -> answer.await(); if (name == "Lia") both else ArtistFound(false, false) } }
        fun appears(text: String) = rule.waitUntil(5_000) { runCatching { rule.onNodeWithText(text, useUnmergedTree = true).assertExists() }.isSuccess }
        appears("Conferindo o artista…")
        rule.onNodeWithText("Conferindo o artista…").assertIsNotEnabled()
        answer.complete(Unit)
        appears("Com foto e biografia do artista")
        rule.onNodeWithText("Remover a outra").performClick()
        rule.onNodeWithText("Remover").performClick()
        assertEquals(2L, kept)
    }

    @Test fun `remove todas de uma vez, respeitando as escolhas`() {
        val more = songs + listOf(3L, 4L, 5L).map { song(it, "Zeca", it.toInt()).copy(title = "Trem") } + song(6, "Zeca", 1).copy(title = "Única")
        var kept: List<Pair<Long, Set<Long>>>? = null
        rule.setContent { DuplicatesScreen(more, emptySet(), {}, {}, { groups -> kept = groups.map { (keep, others) -> keep.id to others.map { it.id }.toSet() } }) { name -> if (name == "Lia") both else ArtistFound(false, false) } }
        val button = "Remover todas as repetidas (3)"
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithText(button).assertExists() }.isSuccess }
        rule.onNodeWithText("3.mp3").performClick()
        rule.onNodeWithText(button).performClick()
        rule.onNodeWithText("Remover 3 cópias?").assertExists()
        assertEquals("nada sai antes de confirmar", null, kept)
        rule.onNodeWithText("Remover").performClick()
        assertEquals(listOf(2L to setOf(1L), 3L to setOf(4L, 5L)), kept)
    }
}
