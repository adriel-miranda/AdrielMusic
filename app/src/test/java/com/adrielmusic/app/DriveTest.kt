package com.adrielmusic.app

import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.Backup
import com.adrielmusic.app.data.DriveFile
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.drive.DriveApi
import com.adrielmusic.app.drive.DriveCache
import com.adrielmusic.app.drive.DriveException
import com.adrielmusic.app.drive.DriveProblem
import com.adrielmusic.app.drive.DriveSongs
import com.adrielmusic.app.drive.Link
import com.adrielmusic.app.drive.isAway
import com.adrielmusic.app.drive.isInDrive
import com.adrielmusic.app.drive.uri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest

/** Um Google Drive de mentira, com as mesmas perguntas e respostas do verdadeiro. */
@RunWith(RobolectricTestRunner::class)
class DriveTest {
    private class Stored(val id: String, val about: JSONObject, val bytes: ByteArray)

    private val context = ApplicationProvider.getApplicationContext<AdrielMusicApp>()
    private val db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
    private val repository = MusicRepository(context, db.dao(), CoroutineScope(Dispatchers.Default))
    private val dao = db.dao()
    private val server = MockWebServer()
    private val stored = LinkedHashMap<String, Stored>()
    private val pending = HashMap<String, JSONObject>()
    private var folders = 0
    private var full = false
    private var damage = false
    private var downloads = 0
    private var settings = Settings(driveAccount = "eu@exemplo.com", driveUpload = true)
    private var link = Link.FREE
    private var keys = mutableListOf("velha", "nova")
    private val api by lazy { DriveApi({ refused -> if (refused != null) keys.removeAt(0); keys[0] }, server.url("").toString().trimEnd('/')) }
    private val drive by lazy { DriveSongs(context, repository, api, { settings }, { link }) }

    @Before fun start() {
        DriveCache.dir = File(context.noBackupFilesDir, "drive").apply { deleteRecursively() }
        server.dispatcher = object : Dispatcher() {
            private fun json(o: JSONObject) = MockResponse().setHeader("Content-Type", "application/json").setBody(o.toString())
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.getHeader("Authorization") != "Bearer nova") return MockResponse().setResponseCode(401)
                val url = request.requestUrl!!
                return when {
                    url.encodedPath == "/drive/v3/about" -> json(JSONObject().put("user", JSONObject().put("emailAddress", "eu@exemplo.com")).put("storageQuota", JSONObject().put("limit", "1000").put("usage", "400")))
                    url.encodedPath.startsWith("/upload/") && request.method == "POST" -> if (full) MockResponse().setResponseCode(403).setBody("""{"error":{"errors":[{"reason":"storageQuotaExceeded"}]}}""") else {
                        val id = "arquivo-${stored.size + pending.size}"
                        pending[id] = JSONObject(request.body.readUtf8())
                        MockResponse().setHeader("Location", server.url("/enviar/$id").toString())
                    }
                    url.encodedPath.startsWith("/enviar/") -> {
                        val id = url.pathSegments.last(); val bytes = request.body.readByteArray()
                        stored[id] = Stored(id, pending.remove(id)!!, bytes)
                        json(JSONObject().put("id", id).put("md5Checksum", if (damage) "0" else MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }))
                    }
                    request.method == "DELETE" -> { stored.remove(url.pathSegments.last()); MockResponse().setResponseCode(204) }
                    url.queryParameter("alt") == "media" -> stored[url.pathSegments.last()]?.let { downloads++; MockResponse().setBody(Buffer().write(it.bytes)) } ?: MockResponse().setResponseCode(404)
                    request.method == "POST" -> { folders++; json(JSONObject().put("id", "pasta")) }
                    url.queryParameter("q")!!.startsWith("mimeType = ") -> json(JSONObject().put("files", JSONArray().apply { if (folders > 0) put(JSONObject().put("id", "pasta")) }))
                    else -> {
                        // Uma por página, para conferir que a lista inteira é lida.
                        val at = url.queryParameter("pageToken")?.toInt() ?: 0
                        val all = stored.values.toList()
                        json(JSONObject().put("files", JSONArray().apply { all.getOrNull(at)?.let { put(JSONObject().put("id", it.id).put("name", it.about.getString("name")).put("size", "${it.bytes.size}").put("description", it.about.getString("description"))) } })
                            .apply { if (at + 1 < all.size) put("nextPageToken", "${at + 1}") })
                    }
                }
            }
        }
        server.start()
    }

    @After fun stop() { server.shutdown(); db.close() }

    private fun add(name: String, size: Int = 3_000): Song = runBlocking {
        val file = File(File(context.filesDir, "music").apply { mkdirs() }, "$name.mp3").apply { writeBytes(ByteArray(size) { (it + name.hashCode()).toByte() }) }
        val id = dao.insertSong(Song(uri = Uri.fromFile(file).toString(), fileKey = "download|$name", title = name, artist = "Lia", durationMs = 60_000))
        dao.allSongs().first { it.id == id }
    }
    private fun now(song: Song) = runBlocking { dao.allSongs().first { it.id == song.id } }

    @Test fun `manda, libera espaco, toca do Drive e traz de volta`() = runBlocking {
        val sea = add("Maré"); val light = add("Farol")
        val original = File(Uri.parse(sea.uri).path!!).readBytes()
        drive.upload()
        assertEquals(null, drive.state.value.problem)
        assertEquals(2, stored.size)
        assertEquals("uma pasta só", 1, folders)
        assertEquals(setOf("Lia - Maré.mp3", "Lia - Farol.mp3"), stored.values.map { it.about.getString("name") }.toSet())
        drive.upload()
        assertEquals("nada vai duas vezes", 2, stored.size)

        val plan = drive.planToFree()!!
        assertEquals(2, plan.songs.size); assertEquals(6_000L, plan.bytes); assertEquals(0, plan.byHand)
        drive.free(plan.songs)
        assertTrue(now(sea).isInDrive && now(sea).isAway)
        assertFalse(File(Uri.parse(sea.uri).path!!).exists())
        assertEquals("continua na biblioteca", emptySet<Long>(), repository.missing.value)

        // Tocar baixa uma vez só.
        repeat(2) { assertArrayEquals(original, drive.fetch(DriveCache.idOf(now(sea).uri)).readBytes()) }
        assertEquals(1, downloads)
        assertFalse(now(sea).isAway)

        assertTrue(drive.bringBack())
        assertFalse(now(sea).isInDrive)
        assertArrayEquals(original, File(Uri.parse(now(sea).uri).path!!).readBytes())
        assertEquals(light.title, now(light).title)
    }

    @Test fun `com uma conta certa, outra nao entra`() = runBlocking {
        assertEquals("eu@exemplo.com", drive.connected())
        assertEquals("eu@exemplo.com", drive.connected("Eu@exemplo.com"))
        assertEquals(null, drive.connected("outra@exemplo.com"))
        assertEquals(DriveProblem.WRONG_ACCOUNT, drive.state.value.problem)
        assertEquals("https://console.cloud.google.com/auth/clients?authuser=eu%40exemplo.com", com.adrielmusic.app.ui.screens.googlePage("https://console.cloud.google.com/auth/clients", "eu@exemplo.com"))
    }

    @Test fun `celular novo recebe as do Drive, menos as retiradas`() = runBlocking {
        val sea = add("Maré"); add("Farol")
        drive.upload()
        drive.free(drive.planToFree()!!.songs)
        repository.removeSongs(listOf(now(sea)))
        assertEquals("retirar não apaga do Drive", 2, stored.size)
        assertEquals("a retirada continua fora", 0, drive.sync())
        dao.allSongs().forEach { dao.deleteSong(it.id) }
        assertEquals(1, drive.sync())
        assertEquals("Farol" to "Lia", dao.allSongs().single().let { it.title to it.artist })
        assertTrue(dao.allSongs().single().isInDrive)
    }

    @Test fun `celular novo com a copia e o Drive fica com uma de cada`() = runBlocking {
        val sea = add("Maré"); add("Farol")
        dao.setFavoritedAt(sea.id, 5)
        drive.upload()
        drive.free(drive.planToFree()!!.songs)
        val zip = ByteArrayOutputStream().also { Backup(context).write(it, Backup(context).collect(dao), JSONObject(), emptyMap()) {} }.toByteArray()
        // Tanto faz entrar primeiro no Drive ou restaurar primeiro a cópia.
        for (driveFirst in listOf(true, false)) {
            val other = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
            val newDrive = DriveSongs(context, MusicRepository(context, other.dao(), CoroutineScope(Dispatchers.Default)), api, { settings }, { link })
            if (driveFirst) newDrive.sync()
            other.dao().restore(Backup(context).read(ByteArrayInputStream(zip), zip.size.toLong(), File(context.filesDir, "music"), emptySet()) {}.data)
            newDrive.sync()
            val songs = other.dao().allSongs()
            assertEquals("Drive primeiro: $driveFirst", listOf("Farol", "Maré"), songs.map { it.title }.sorted())
            assertTrue(songs.all { it.isInDrive })
            assertTrue(songs.first { it.title == "Maré" }.isFavorite)
            other.close()
        }
    }

    @Test fun `arquivo apagado do celular passa a tocar do Drive`() = runBlocking {
        val sea = add("Maré")
        drive.upload()
        File(Uri.parse(sea.uri).path!!).delete()
        repository.refreshAvailability()
        assertTrue(now(sea).isInDrive)
    }

    @Test fun `so com Wi-Fi, e respeita o limite e os dados moveis`() = runBlocking {
        val songs = listOf(add("a"), add("b"), add("c"))
        link = Link.METERED
        drive.upload()
        assertEquals(0, stored.size)
        link = Link.FREE
        drive.upload()
        drive.free(drive.planToFree()!!.songs)
        settings = settings.copy(driveOnMobile = false)
        link = Link.METERED
        val first = DriveCache.idOf(now(songs[0]).uri)
        assertEquals(DriveProblem.WIFI_ONLY, assertThrows(DriveException::class.java) { drive.fetch(first) }.problem)
        link = Link.NONE
        assertEquals(DriveProblem.OFFLINE, assertThrows(DriveException::class.java) { drive.fetch(first) }.problem)
        link = Link.FREE
        drive.fetch(first)
        link = Link.NONE
        assertEquals("guardada, toca sem internet", 3_000L, drive.fetch(first).length())
        DriveCache.file(first).setLastModified(1_000)
        link = Link.FREE
        drive.fetch(DriveCache.idOf(now(songs[1]).uri))
        DriveCache.trim(4_000)
        assertFalse("sai a que há mais tempo não toca", DriveCache.file(first).exists())
        assertEquals(3_000L, DriveCache.bytes)
    }

    @Test fun `Drive cheio ou arquivo com defeito nao perde a musica`() = runBlocking {
        val sea = add("Maré")
        full = true
        drive.upload()
        assertEquals(DriveProblem.FULL, drive.state.value.problem)
        full = false; damage = true
        drive.upload()
        assertEquals("o que chegou com defeito é apagado", 0, stored.size)
        assertEquals(1, drive.state.value.failed)
        assertEquals(0, drive.planToFree()!!.songs.size)
        assertTrue(File(Uri.parse(now(sea).uri).path!!).exists())
    }

    @Test fun `o player le pelo endereco do Drive`() {
        val file = DriveFile("k", "abc_-9", 4, "mp3", "T", "A", "", 1)
        DriveCache.file("abc_-9").writeBytes(byteArrayOf(1, 2, 3, 4))
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), context.contentResolver.openInputStream(Uri.parse(file.uri))!!.use { it.readBytes() })
        assertEquals("audio/mpeg", context.contentResolver.getType(Uri.parse(file.uri)))
        assertThrows(Exception::class.java) { DriveCache.file("../banco") }
        assertThrows(FileNotFoundException::class.java) { context.contentResolver.openInputStream(Uri.parse("content://${BuildConfig.APPLICATION_ID}.capas/shared_prefs/x.xml")) }
    }
}
