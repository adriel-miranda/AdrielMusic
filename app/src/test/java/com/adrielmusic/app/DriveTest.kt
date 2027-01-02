package com.adrielmusic.app

import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.Backup
import com.adrielmusic.app.data.DriveFile
import com.adrielmusic.app.data.KeptOffline
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.drive.DriveApi
import com.adrielmusic.app.drive.DriveCache
import com.adrielmusic.app.drive.DriveException
import com.adrielmusic.app.drive.DriveJob
import com.adrielmusic.app.drive.AUTHORITY
import com.adrielmusic.app.playback.DriveSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import com.adrielmusic.app.drive.DriveProblem
import com.adrielmusic.app.drive.DriveSongs
import com.adrielmusic.app.drive.Kept
import com.adrielmusic.app.drive.Link
import com.adrielmusic.app.drive.lacksOriginal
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
    private val compacted = java.util.Collections.synchronizedList(mutableListOf<String>())
    private var broken = false
    @Volatile private var delay = 0L
    private var size = 900
    private fun id(song: Song) = runBlocking { dao.driveFile(song.fileKey)!!.driveId }
    private var settings = Settings(driveAccount = "eu@exemplo.com", driveUpload = true)
    private var link = Link.FREE
    private var keys = mutableListOf("velha", "nova")
    private val api by lazy { DriveApi({ refused -> if (refused != null) keys.removeAt(0); keys[0] }, server.url("").toString().trimEnd('/')) }
    private val drive by lazy { DriveSongs(context, repository, api, { settings }, compact = { from, to -> compacted += from; if (broken) { to.writeBytes(ByteArray(2)); throw java.io.IOException() } else to.writeBytes(ByteArray(size) { 7 }) }, patience = 1_500, link = { link }) }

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
                    url.queryParameter("alt") == "media" -> stored[url.pathSegments.last()]?.let { downloads++; MockResponse().setBody(Buffer().write(it.bytes)).setBodyDelay(delay, java.util.concurrent.TimeUnit.MILLISECONDS) } ?: MockResponse().setResponseCode(404)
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

    private fun add(name: String, size: Int = 3_000, durationMs: Long = 60_000): Song = runBlocking {
        val file = File(File(context.filesDir, "music").apply { mkdirs() }, "$name.mp3").apply { writeBytes(ByteArray(size) { (it + name.hashCode()).toByte() }) }
        val id = dao.insertSong(Song(uri = Uri.fromFile(file).toString(), fileKey = "download|$name", title = name, artist = "Lia", durationMs = durationMs))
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
            val newDrive = DriveSongs(context, MusicRepository(context, other.dao(), CoroutineScope(Dispatchers.Default)), api, { settings }, compact = { from, to -> compacted += from; if (broken) { to.writeBytes(ByteArray(2)); throw java.io.IOException() } else to.writeBytes(ByteArray(size) { 7 }) }, patience = 1_500, link = { link })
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

    @Test fun `o que foi marcado fica no celular, mesmo sem espaco para as recentes`() = runBlocking {
        val (sea, light, sand) = listOf(add("Maré"), add("Farol"), add("Areia"))
        val list = dao.insertPlaylist(com.adrielmusic.app.data.Playlist(name = "Praia", createdAt = 1))
        dao.addToPlaylist(list, listOf(light.id))
        drive.upload()
        drive.free(drive.planToFree()!!.songs)
        dao.keepOffline(KeptOffline(KeptOffline.song(sea.fileKey)))
        dao.keepOffline(KeptOffline(KeptOffline.playlist(list)))
        link = Link.METERED
        drive.chores()
        assertTrue("só no Wi-Fi", now(sea).isAway)
        link = Link.FREE
        drive.chores()
        assertEquals(listOf(false, false, true), listOf(sea, light, sand).map { now(it).isAway })
        DriveCache.trim(0)
        link = Link.NONE
        assertEquals("o limite não vale para elas", 3_000L, drive.fetch(DriveCache.idOf(now(sea).uri)).length())
        // Entrou na playlist, entra no celular; desmarcada, volta a ser uma recente como as outras.
        link = Link.FREE
        dao.addToPlaylist(list, listOf(sand.id))
        dao.stopKeeping(KeptOffline.song(sea.fileKey))
        drive.chores()
        assertEquals(listOf(false, false, false), listOf(sea, light, sand).map { now(it).isAway })
        assertEquals(2, DriveCache.keptFiles.size)
        DriveCache.trim(0)
        assertTrue(now(sea).isAway)
        // As favoritas também podem ser marcadas, e a marcada não sai do celular.
        assertTrue(drive.bringBack())
        dao.setFavoritedAt(sea.id, 9)
        dao.keepOffline(KeptOffline(KeptOffline.FAVORITES))
        val plan = drive.planToFree()!!
        assertEquals(emptyList<Long>(), plan.songs.map { it.id })
        assertEquals(3, plan.kept)
    }

    @Test fun `a marcada que so estava no Drive volta na hora, com a original e nao a compactada`() = runBlocking {
        settings = settings.copy(driveSmall = true, driveOnMobile = false); size = 150_000
        val sea = add("Maré", 600_000, 30_000); val light = add("Farol", 600_000, 30_000)
        val original = File(Uri.parse(sea.uri).path!!).readBytes()
        assertEquals("ainda no celular", Kept.HERE, drive.keepNow(sea))
        drive.chores()
        drive.free(drive.planToFree()!!.songs)
        DriveCache.trim(0)
        assertFalse("toca sem internet...", now(sea).isAway)
        assertTrue("...mas só na versão compactada", now(sea).lacksOriginal)
        dao.keepOffline(KeptOffline(KeptOffline.song(sea.fileKey)))
        link = Link.NONE
        assertEquals(Kept.NO_INTERNET, drive.keepNow(now(sea)))
        link = Link.METERED
        assertEquals(Kept.WAITS_WIFI, drive.keepNow(now(sea)))
        settings = settings.copy(driveOnMobile = true)
        assertEquals("a pessoa liberou os dados móveis", Kept.DOWNLOADED, drive.keepNow(now(sea)))
        assertFalse(now(sea).lacksOriginal)
        assertArrayEquals(original, DriveCache.kept(id(sea)).readBytes())
        // Nem o limite de espaço nem a falta de internet tiram a original.
        DriveCache.trim(0)
        link = Link.NONE
        assertArrayEquals(original, drive.toPlay(id(sea)).readBytes())
        link = Link.FREE
        val before = downloads
        assertEquals(Kept.HERE, drive.keepNow(now(sea)))
        drive.chores()
        assertEquals("não baixa de novo", before, downloads)
        stored.remove(id(light))
        assertEquals(Kept.GONE, drive.keepNow(now(light)))
    }

    @Test fun `versoes menores tocam sem internet e a original volta inteira`() = runBlocking {
        settings = settings.copy(driveSmall = true)
        // Trinta segundos em 96 kbps dariam uns 370 mil bytes: estas precisam ser maiores.
        val sea = add("Maré", 600_000, 30_000); val tiny = add("Farol", 200_000, 30_000)
        val original = File(Uri.parse(sea.uri).path!!).readBytes()
        broken = true
        drive.upload()
        assertEquals("sem a versão menor, nada sai", 2, drive.planToFree()!!.unready)
        drive.chores()
        assertEquals("a pequena nem é compactada", 1, compacted.size)
        assertEquals("se não deu, fica a original", 600_000L, DriveCache.small(id(sea)).length())
        assertEquals(200_000L, DriveCache.small(id(tiny)).length())
        DriveCache.clearSmall()
        broken = false; size = 150_000
        drive.chores()
        assertEquals(150_000L, DriveCache.small(id(sea)).length())
        drive.free(drive.planToFree()!!.songs)
        link = Link.NONE
        assertFalse(now(sea).isAway)
        assertEquals(150_000L, drive.fetch(DriveCache.idOf(now(sea).uri)).length())
        assertEquals("tocar não baixou nada", 0, downloads)
        link = Link.FREE
        assertTrue(drive.bringBack())
        assertArrayEquals("nunca a compactada no lugar da original", original, File(Uri.parse(now(sea).uri).path!!).readBytes())
        assertEquals(null, DriveCache.best(id(sea)))
    }

    @Test fun `com internet toca a original, sem ela ou com ela lenta a menor`() = runBlocking {
        settings = settings.copy(driveSmall = true); size = 150_000
        val songs = listOf("Maré", "Farol", "Areia", "Ilha").map { add(it, 600_000, 30_000) }
        drive.upload(); drive.chores()
        drive.free(drive.planToFree()!!.songs)
        val (sea, light, sand, isle) = songs.map { id(it) }
        fun read(id: String, source: DataSource = DriveSource.Factory(context, drive).createDataSource(), at: Long = 0): Long {
            val left = source.open(DataSpec(Uri.parse("content://$AUTHORITY/$id.mp3"), at, -1L)); source.close(); return at + left
        }
        // Quem só analisa a música usa a menor e não baixa nada.
        assertEquals(150_000L, drive.fetch(sea).length()); assertEquals(0, downloads)
        link = Link.NONE
        val playing = DriveSource.Factory(context, drive).createDataSource()
        assertEquals("sem internet, a menor", 150_000L, read(sea, playing))
        link = Link.METERED; settings = settings.copy(driveOnMobile = false)
        assertEquals("nos dados móveis, só com licença", 150_000L, read(sea))
        assertEquals(0, downloads)
        link = Link.FREE
        assertEquals("no Wi-Fi, a original", 600_000L, read(sea))
        assertEquals(1, downloads)
        assertEquals("quem começou com a menor termina com ela", 150_000L, read(sea, playing, 90_000))
        // Lenta: começa com a menor; a seguinte nem espera, e a original fica pronta para a próxima vez.
        delay = 4_000
        assertEquals(150_000L, read(light))
        val start = System.nanoTime()
        assertEquals(150_000L, read(sand))
        assertTrue((System.nanoTime() - start) / 1_000_000 < 1_000)
        repeat(100) { if (DriveCache.original(light) == null) Thread.sleep(100) }
        assertEquals(600_000L, read(light))
        // Sumiu do Drive: continua tocando a menor.
        delay = 0; stored.remove(isle)
        assertEquals(150_000L, read(isle))
        drive.prepare("content://$AUTHORITY/$sand.mp3")
        assertEquals("a próxima da fila já espera pronta", 600_000L, DriveCache.original(sand)!!.length())
    }

    @Test fun `no automatico, a original so sai depois do Drive e da versao menor`() = runBlocking {
        size = 150_000
        val sea = add("Maré", 600_000, 30_000); val playing = add("Farol", 600_000, 30_000); val kept = add("Areia", 600_000, 30_000)
        dao.markPlayed(playing.id, System.currentTimeMillis())
        dao.keepOffline(KeptOffline(KeptOffline.song(kept.fileKey)))
        settings = settings.copy(driveSmall = true)
        drive.chores(); drive.autoFree()
        assertFalse("desligado, nada sai", now(sea).isInDrive)
        DriveCache.clearSmall()
        settings = settings.copy(driveAuto = true)
        drive.autoFree()
        assertFalse("ainda sem a versão menor", now(sea).isInDrive)
        drive.chores()
        stored.remove(id(sea)).let { gone ->
            drive.autoFree()
            assertFalse("sumiu do Drive: a do celular é a única", now(sea).isInDrive)
            assertTrue(File(Uri.parse(sea.uri).path!!).isFile)
            stored[gone!!.id] = gone
        }
        drive.autoFree()
        assertTrue(now(sea).isInDrive)
        assertFalse("a original ocupava espaço", File(Uri.parse(sea.uri).path!!).exists())
        assertFalse("e continua tocando sem internet", now(sea).isAway)
        assertFalse("a que está tocando espera", now(playing).isInDrive)
        assertFalse("a marcada para ficar offline não sai", now(kept).isInDrive)
    }

    @Test fun `a que ja saiu do celular e baixada, compactada e apagada`() = runBlocking {
        val sea = add("Maré", 600_000, 30_000)
        drive.upload(); drive.free(drive.planToFree()!!.songs)
        settings = settings.copy(driveSmall = true); size = 150_000
        drive.chores()
        assertEquals(1, downloads)
        assertEquals("só a menor ocupa o celular", 150_000L, DriveCache.allBytes)
        assertFalse(now(sea).isAway)
        repository.removeSongs(listOf(now(sea)))
        assertEquals(0L, DriveCache.allBytes)
    }

    @Test fun `com o app fechado, so no Wi-Fi e carregando`() {
        val jobs = context.getSystemService(android.app.job.JobScheduler::class.java)
        DriveJob.update(context, true)
        val job = jobs.getPendingJob(DriveJob.ID)!!
        assertTrue(job.isRequireCharging && job.isPeriodic)
        assertEquals(android.app.job.JobInfo.NETWORK_TYPE_UNMETERED, job.networkType)
        DriveJob.update(context, false)
        assertEquals(null, jobs.getPendingJob(DriveJob.ID))
    }
}
