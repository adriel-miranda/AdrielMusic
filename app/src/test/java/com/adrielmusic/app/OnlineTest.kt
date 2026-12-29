package com.adrielmusic.app

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.online.DownloadRequest
import com.adrielmusic.app.online.Downloader
import com.adrielmusic.app.online.OnlineAlbum
import com.adrielmusic.app.online.parseAlbumTracks
import com.adrielmusic.app.online.parseAlbums
import com.adrielmusic.app.online.parseLength
import com.adrielmusic.app.online.parseTracks
import com.adrielmusic.app.ui.screens.addressFor
import com.adrielmusic.app.ui.screens.isAudioFile
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File

/** Reconhece como áudio só o que começa com "ID3", como um MP3 com etiquetas. */
@Implements(MediaMetadataRetriever::class)
class FakeRetriever {
    private var audio = false
    @Implementation fun setDataSource(context: Context, uri: Uri) { audio = File(uri.path!!).readBytes().take(3) == "ID3".toByteArray().toList() }
    @Implementation fun extractMetadata(key: Int): String? =
        if (audio && key == MediaMetadataRetriever.METADATA_KEY_DURATION) "61000" else null
    @Implementation fun getEmbeddedPicture(): ByteArray? = null
    @Implementation fun release() = Unit
}

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [FakeRetriever::class])
class OnlineTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val downloader = Downloader(MusicRepository(context, db.dao(), scope), scope, allowedProtocol = "http")
    private val server = MockWebServer()
    private val base get() = server.url("").toString().trimEnd('/')
    private val files get() = File(context.filesDir, "music").list().orEmpty()

    @Before fun start() {
        fun body(type: String, bytes: ByteArray) = MockResponse().setHeader("Content-Type", type).setBody(Buffer().write(bytes))
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.path) {
                "/song.mp3" -> body("audio/mpeg", "ID3".toByteArray() + ByteArray(200_000))
                "/fake.mp3" -> body("audio/mpeg", "MZ programa".toByteArray())
                "/page.mp3" -> body("text/html", "<html>".toByteArray())
                "/go" -> MockResponse().setResponseCode(302).setHeader("Location", "/song.mp3")
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start()
    }

    @After fun stop() { server.shutdown(); scope.cancel(); db.close() }

    private fun download(path: String) = runBlocking {
        val done = CompletableDeferred<String>()
        downloader.start(DownloadRequest(base + path, "x.mp3", title = "Samba", artist = "Lia", album = "Mar")) { done.complete(it) }
        withTimeout(10_000) { done.await() }
    }

    @Test fun `baixa seguindo redirecionamento e nao repete`() = runBlocking {
        assertEquals("“Samba” foi baixada para a biblioteca.", download("/go"))
        val song = db.dao().allSongs().single()
        assertEquals(listOf("Samba", "Lia", "Mar", 61_000L), listOf(song.title, song.artist, song.album, song.durationMs))
        assertEquals(200_003L, File(Uri.parse(song.uri).path!!).length())
        assertEquals("“Samba” já está na biblioteca.", download("/go"))
        assertEquals(1, files.size)
        assertTrue(downloader.active.value.isEmpty())
    }

    @Test fun `recusa o que nao e audio e nao deixa sobras`() = runBlocking {
        listOf("/fake.mp3", "/page.mp3").forEach { assertTrue(download(it).contains("não é um áudio")) }
        assertTrue(download("/nada.mp3").contains("não existe mais"))
        assertEquals(0, files.size)
        assertEquals(0, db.dao().allSongs().size)
    }

    private fun resource(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    /** Respostas reais do Internet Archive. */
    @Test fun `le o Internet Archive`() {
        val albums = parseAlbums(resource("archive_search.json"))
        assertEquals("rest037-kay_grove_-_samba_440-night_walk", albums.first().id)
        val tracks = parseAlbumTracks(resource("archive_item.json"), OnlineAlbum(albums.first().id, "Disco", "Artista"))
        assertEquals(tracks.size, tracks.distinctBy { it.title }.size)
        val first = tracks.first()
        assertEquals("Samba 440", first.title)
        assertEquals("Kay Grove", first.artist)
        assertEquals(387_890L, first.durationMs)
        assertEquals("CC BY-NC-ND", first.license)
        assertEquals("https://archive.org/download/${albums.first().id}/rest037-01-kay_grove_-_samba440.mp3", first.url)
        assertEquals(387_000L, parseLength("06:27"))
    }

    /** Formato da documentação do Openverse. */
    @Test fun `le o Openverse e ignora itens incompletos`() {
        val tracks = parseTracks(
            """{"results":[{"title":"Mar","creator":"Lia","url":"https://a/b","license":"by-nc","duration":61000,"thumbnail":null,"audio_set":{"title":"Disco"}},
               {"title":"Sem link","url":null},{"title":"Inseguro","url":"http://a/b"}]}""",
        )
        assertEquals(1, tracks.size)
        assertEquals(listOf("Disco", "CC BY-NC", null), listOf(tracks[0].album, tracks[0].license, tracks[0].artworkUrl))
    }

    @Test fun `endereco ou pesquisa`() {
        assertEquals("https://site.com.br/x", addressFor("site.com.br/x"))
        assertEquals("https://site.com", addressFor("http://site.com"))
        assertEquals("https://www.google.com/search?q=samba%20raiz%20%26%20choro", addressFor(" samba raiz & choro "))
        assertTrue(isAudioFile("https://a.com/m/Faixa.MP3?x=1"))
        assertFalse(isAudioFile("https://a.com/mp3"))
    }
}
