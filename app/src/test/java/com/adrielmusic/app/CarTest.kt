package com.adrielmusic.app

import android.content.ComponentName
import android.content.Intent
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.Playlist
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.playback.PlaybackService
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit

/** Faz o papel da tela do carro: abre as pastas, escolhe e pede pela voz. */
@RunWith(RobolectricTestRunner::class)
class CarTest {
    private val app = ApplicationProvider.getApplicationContext<AdrielMusicApp>()
    private val dao get() = app.repository.dao

    private fun <T> ListenableFuture<T>.wait(): T {
        val end = System.currentTimeMillis() + 15_000
        while (!isDone && System.currentTimeMillis() < end) { shadowOf(android.os.Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS); Thread.sleep(5) }
        return get(1, TimeUnit.SECONDS)
    }

    @Before fun library() = runBlocking {
        app.settings.update { it.copy(findGenres = false, findLanguages = false) }
        val ids = listOf("Numb" to "Linkin Park", "Faint" to "Linkin Park", "Maré Alta" to "Lia").map { (title, artist) ->
            dao.insertSong(Song(uri = "file:///$title", fileKey = title, title = title, artist = artist, durationMs = 60_000, addedAt = 1))
        }
        val list = dao.insertPlaylist(Playlist(name = "Treino", createdAt = 1))
        dao.addToPlaylist(list, listOf(ids[1], ids[2]))
        Unit
    }

    @Test fun `navega, escolhe e pede pela voz`() {
        val service = Robolectric.buildService(PlaybackService::class.java).create()
        val name = ComponentName(app, PlaybackService::class.java)
        shadowOf(app).setComponentNameAndServiceForBindService(name, service.get().onBind(Intent("androidx.media3.session.MediaLibraryService").setComponent(name)))
        val browser = MediaBrowser.Builder(app, SessionToken(app, name)).buildAsync().wait()

        val root = browser.getLibraryRoot(null).wait().value!!
        fun open(id: String) = browser.getChildren(id, 0, 100, null).wait().value!!
        fun names(items: List<MediaItem>) = items.map { it.mediaMetadata.title.toString() }
        val tabs = open(root.mediaId)
        assertEquals(listOf("Para você", "Playlists", "Artistas", "Músicas"), names(tabs))
        assertEquals(listOf("Lia", "Linkin Park"), names(open(tabs[2].mediaId)))
        val training = open(tabs[1].mediaId).single { it.mediaMetadata.title == "Treino" }
        val songs = open(training.mediaId)
        assertEquals(listOf("Tocar no aleatório", "Faint", "Maré Alta"), names(songs))
        assertNull("o endereço do arquivo não sai", songs[1].localConfiguration)
        assertEquals("em páginas", listOf("Faint"), names(browser.getChildren(training.mediaId, 1, 1, null).wait().value!!))

        // Escolher uma música leva a lista inteira.
        browser.setMediaItem(songs[2]); browser.prepare()
        fun until(what: String, check: () -> Boolean) { repeat(600) { if (check()) return; shadowOf(android.os.Looper.getMainLooper()).idleFor(20, TimeUnit.MILLISECONDS); Thread.sleep(5) }; throw AssertionError("$what: ${browser.mediaItemCount} ${browser.mediaMetadata.title}") }
        until("lista") { browser.mediaItemCount == 2 && browser.currentMediaItemIndex == 1 }
        assertEquals("Maré Alta", browser.mediaMetadata.title)

        browser.setMediaItem(MediaItem.Builder().setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery("toque numb do linkin park").build()).build())
        until("voz") { browser.mediaMetadata.title == "Numb" }
        assertEquals(2, browser.mediaItemCount)

        assertEquals(0, browser.search("linkin park", null).wait().resultCode)
        assertEquals(setOf("Numb", "Faint"), names(browser.getSearchResult("linkin park", 0, 10, null).wait().value!!).toSet())
        assertTrue(browser.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT))
        browser.release(); service.destroy()
    }
}
