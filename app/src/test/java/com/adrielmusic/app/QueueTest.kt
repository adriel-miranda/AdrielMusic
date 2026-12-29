package com.adrielmusic.app

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.playback.addToQueue
import com.adrielmusic.app.playback.clearQueue
import com.adrielmusic.app.playback.moveInQueue
import com.adrielmusic.app.playback.playOrder
import com.adrielmusic.app.playback.playQueue
import com.adrielmusic.app.playback.refreshQueue
import com.adrielmusic.app.playback.setPlayOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class QueueTest {
    private val player = ExoPlayer.Builder(ApplicationProvider.getApplicationContext<Context>()).build()

    @After fun release() = player.release()

    private fun items(vararg ids: String) = ids.map { MediaItem.Builder().setMediaId(it).setUri("file:///$it").build() }
    private fun order() = player.playOrder().map { player.getMediaItemAt(it).mediaId }

    @Test fun `em ordem, toca a seguir, move e limpa`() {
        player.playQueue(items("a", "b", "c"), 1, shuffle = false)
        player.addToQueue(items("x"), next = true)
        player.addToQueue(items("y"), next = false)
        assertEquals(listOf("a", "b", "x", "c", "y"), order())
        player.moveInQueue(4, 2)
        assertEquals(listOf("a", "b", "y", "x", "c"), order())
        player.clearQueue()
        assertEquals(listOf("b"), order())
        assertEquals("b", player.currentMediaItem?.mediaId)
    }

    @Test fun `aleatorio toca todas, comecando pela escolhida`() = repeat(20) {
        player.playQueue(items("a", "b", "c", "d", "e"), 3, shuffle = true)
        assertEquals("d", order().first())
        assertEquals(setOf("a", "b", "c", "d", "e"), order().toSet())
    }

    @Test fun `aleatorio respeita tocar a seguir, fim da fila e reordenacao`() {
        player.playQueue(items("a", "b", "c", "d"), 2, shuffle = true)
        player.addToQueue(items("x1", "x2"), next = true)
        player.addToQueue(items("y"), next = false)
        assertEquals(listOf("c", "x1", "x2"), order().take(3))
        assertEquals("y", order().last())
        player.moveInQueue(6, 1)
        assertEquals(listOf("c", "y", "x1", "x2"), order().take(4))
        assertEquals("c", player.currentMediaItem?.mediaId)
        val saved = player.playOrder()
        player.setPlayOrder(null)
        player.setPlayOrder(saved)
        assertEquals(saved, player.playOrder())
    }

    @Test fun `cortar a musica atual troca o item e mantem o ponto`() {
        fun cut(id: String, from: Long, to: Long) = items(id).single().buildUpon().setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from).setEndPositionMs(to).build(),
        ).build()
        for (shuffle in listOf(false, true)) {
            player.playQueue(items("a", "b", "c"), 1, shuffle)
            player.seekTo(20_000)
            val before = order()
            val periods = List(3) { player.currentTimeline.getUidOfPeriod(it) }
            player.refreshQueue(listOf(cut("b", 5_000, 60_000)))
            assertEquals(before, order())
            assertEquals("b", player.currentMediaItem?.mediaId)
            assertEquals(15_000, player.currentPosition)
            // Item novo de verdade: o player não aplica o corte a um item já carregado.
            assertEquals(listOf(true, false, true), List(3) { player.currentTimeline.getUidOfPeriod(it) == periods[it] })
            // Fora do trecho, recomeça.
            player.refreshQueue(listOf(cut("b", 30_000, 60_000)))
            assertEquals(0, player.currentPosition)
            player.refreshQueue(items("b"))
            assertEquals(30_000, player.currentPosition)
            assertEquals(before, order())
        }
    }
}
