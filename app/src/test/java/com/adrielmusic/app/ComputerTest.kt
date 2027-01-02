package com.adrielmusic.app

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.pickGenre
import com.adrielmusic.app.data.BandMember
import com.adrielmusic.app.data.ArtistOrigin
import com.adrielmusic.app.data.Listen
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.KeptOffline
import com.adrielmusic.app.data.SongRhythmInfo
import com.adrielmusic.app.data.Playlist
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.pc.ComputerApi
import com.adrielmusic.app.pc.Computers
import com.adrielmusic.app.pc.HttpServer
import com.adrielmusic.app.pc.PairResult
import com.adrielmusic.app.pc.PairingCode
import com.adrielmusic.app.pc.isLocal
import com.adrielmusic.app.pc.parseRange
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Socket
import java.net.URL

/** O celular atendendo o computador, por uma conexão de verdade. */
@RunWith(RobolectricTestRunner::class)
class ComputerTest {
    private val app = ApplicationProvider.getApplicationContext<AdrielMusicApp>()
    private var uses = 0
    private val server = HttpServer(ComputerApi(app) { uses++ }::handle)
    private var port = 0
    private var key: String? = null

    private class Answer(val status: Int, val bytes: ByteArray, val headers: Map<String, String>) { val json get() = JSONObject(bytes.decodeToString()) }

    private fun ask(path: String, body: JSONObject? = null, vararg headers: Pair<String, String>): Answer {
        val c = URL("http://127.0.0.1:$port$path").openConnection() as HttpURLConnection
        key?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        headers.forEach { (n, v) -> c.setRequestProperty(n, v) }
        if (body != null) { c.requestMethod = "POST"; c.doOutput = true; c.outputStream.use { it.write(body.toString().toByteArray()) } }
        val status = c.responseCode
        val bytes = (if (status >= 400) c.errorStream else c.inputStream)?.use { it.readBytes() } ?: ByteArray(0)
        return Answer(status, bytes, c.headerFields.filterKeys { it != null }.entries.associate { it.key.lowercase() to it.value.first() })
    }

    private fun connect() {
        app.computers.openPairing()
        key = ask("/pair", JSONObject().put("code", app.computers.pairing.value!!.code).put("name", "PC da sala")).json.getString("key")
    }

    private fun addSong(title: String, bytes: ByteArray = ByteArray(0), extension: String = "mp3", artwork: String? = null) = runBlocking {
        val file = File(app.filesDir, "music/$title.$extension").apply { parentFile!!.mkdirs(); writeBytes(bytes) }
        val song = Song(uri = Uri.fromFile(file).toString(), fileKey = "$title|1", title = title, artist = "Banda", durationMs = 180_000, artworkPath = artwork)
        song.copy(id = app.repository.dao.insertSong(song))
    }

    @Before fun start() { port = server.start(0) }
    @After fun stop() = server.close()

    @Test fun `sem autorização, só se apresenta`() {
        addSong("Segredo", ByteArray(10))
        val hello = ask("/hello")
        assertEquals("AdrielMusic", hello.json.getString("app"))
        assertFalse(hello.json.getBoolean("pairing"))
        for (path in listOf("/library", "/song/1", "/listens", "/cover/artwork-a.jpg", "/lyrics/1", "/world", "/mixes", "/workout?pace=LIGHT&minutes=15", "/artist?name=Banda", "/nada")) assertEquals(path, 401, ask(path).status)
        key = "inventada"
        assertEquals(401, ask("/library").status)
        assertEquals(0, uses)
        // Com a tela fechada, nem o código certo serviria.
        assertEquals(409, ask("/pair", JSONObject().put("code", "000000")).status)
    }

    @Test fun `o código para de valer depois de cinco erros`() {
        val computers = app.computers
        computers.openPairing()
        val code = computers.pairing.value!!.code
        val wrong = if (code == "111111") "222222" else "111111"
        repeat(PairingCode.MAX_WRONG - 1) { assertEquals(PairResult.Wrong, computers.pair(wrong, "PC")) }
        assertEquals(PairResult.Blocked, computers.pair(wrong, "PC"))
        assertEquals(PairResult.Blocked, computers.pair(code, "PC"))
        assertTrue(computers.all.value.isEmpty())
        computers.openPairing()
        // Espaço no meio, como aparece na tela, também vale.
        val done = computers.pair(computers.pairing.value!!.code.chunked(3).joinToString(" "), "  PC\n ") as PairResult.Done
        assertEquals("PC", computers.find(done.key)!!.name)
        // O código usado já não serve, e a chave continua valendo depois de fechar o app.
        val again = Computers(app as Context)
        assertEquals("PC", again.find(done.key)!!.name)
        assertFalse(app.getSharedPreferences("computers", 0).all.values.any { done.key in it.toString() })
        computers.remove(computers.all.value.single().id)
        assertNull(computers.find(done.key))
    }

    @Test fun `manda a biblioteca e só repete quando muda`() {
        val song = addSong("Primeira")
        runBlocking {
            app.repository.dao.saveListen(Listen(1_000, song.fileKey, "Primeira", "Banda", null, 60_000))
            app.repository.dao.saveListen(Listen(2_000, "sumiu|1", "Antiga", "Outra", null, 45_000))
        }
        connect()
        val first = ask("/library")
        val sent = first.json.getJSONArray("songs").getJSONObject(0)
        assertEquals("Primeira", sent.getString("title"))
        assertTrue(sent.isNull("cover") && sent.isNull("loud"))
        assertEquals(304, ask("/library", null, "If-None-Match" to first.headers.getValue("etag")).status)
        assertEquals(200, ask("/favorite/${song.id}", JSONObject().put("on", true)).status)
        val second = ask("/library", null, "If-None-Match" to first.headers.getValue("etag"))
        assertTrue(second.json.getJSONArray("songs").getJSONObject(0).getLong("favorite") > 0)

        assertEquals("", sent.getString("genre"))
        assertEquals("", sent.getString("language"))
        assertEquals(200, ask("/language", JSONObject().put("language", "pt").put("songs", org.json.JSONArray(listOf(song.id, 999)))).status)
        assertEquals("pt", ask("/library").json.getJSONArray("songs").getJSONObject(0).getString("language"))
        assertEquals(200, ask("/genre", JSONObject().put("genre", "sertanejo").put("songs", org.json.JSONArray(listOf(song.id, 999)))).status)
        assertEquals("Sertanejo", ask("/library").json.getJSONArray("songs").getJSONObject(0).getString("genre"))

        val made = ask("/playlists", JSONObject().put("name", " Festa ").put("songs", org.json.JSONArray(listOf(song.id, 999)))).json.getLong("id")
        val list = ask("/library").json.getJSONArray("playlists").getJSONObject(0)
        assertEquals("Festa", list.getString("name")); assertEquals("[${song.id}]", list.getJSONArray("songs").toString())
        ask("/playlist/$made/remove", JSONObject().put("songs", org.json.JSONArray(listOf(song.id))))
        assertEquals(0, ask("/library").json.getJSONArray("playlists").getJSONObject(0).getJSONArray("songs").length())

        val history = ask("/listens").json
        assertEquals("[[1000,0,60000],[2000,1,45000]]", history.getJSONArray("listens").toString())
        assertEquals(song.id, history.getJSONArray("songs").getJSONObject(0).getLong("id")); assertTrue(history.getJSONArray("songs").getJSONObject(1).isNull("id"))
    }

    @Test fun `monta o treino, continua a fila e marca o que fica offline`() = runBlocking {
        connect()
        val dao = app.repository.dao
        val songs = List(12) { addSong("Som $it", ByteArray(10)) }
        fun numbers(answer: Answer) = answer.json.getJSONArray("songs").let { a -> List(a.length()) { a.getLong(it) } }
        assertFalse("nada medido ainda", ask("/workout?pace=LIGHT&minutes=15").json.getBoolean("ready"))
        songs.forEachIndexed { i, s -> dao.saveRhythm(SongRhythmInfo(s.fileKey, 80 + i * 10, 0.05f + i * 0.02f)) }
        val calm = ask("/workout?pace=LIGHT&minutes=15")
        assertTrue(calm.json.getBoolean("ready"))
        assertEquals(12, calm.json.getInt("checked"))
        assertEquals(5, numbers(calm).size)
        val beats = songs.withIndex().filter { it.value.id in numbers(calm) }.map { 80 + it.index * 10 }
        assertEquals(beats.min(), calm.json.getInt("slowest"))
        assertEquals(beats.max(), calm.json.getInt("fastest"))
        assertEquals(400, ask("/workout?pace=VOANDO&minutes=15").status)

        val queue = songs.take(9).map { it.id }
        assertEquals("só as que não estavam na fila", songs.drop(9).map { it.id }.toSet(), numbers(ask("/song/${queue.last()}/more", JSONObject().put("songs", org.json.JSONArray(queue)))).toSet())
        assertEquals(404, ask("/song/999/more", JSONObject()).status)

        // Sem o Google Drive ligado, não há o que marcar.
        assertTrue(ask("/library").json.isNull("offline"))
        fun mark(item: String, on: Boolean) = ask("/offline", JSONObject().put("item", item).put("on", on)).status
        assertEquals(409, mark("favoritas", true))
        app.settings.update { it.copy(driveAccount = "teste") }
        val list = dao.insertPlaylist(Playlist(name = "Viagem", createdAt = 1))
        listOf("favoritas", "p:$list", "s:${songs[3].id}").forEach { assertEquals(it, 200, mark(it, true)) }
        fun marked() = ask("/library").json.getJSONArray("offline").let { a -> List(a.length()) { a.getString(it) } }.toSet()
        assertEquals(setOf("favoritas", "p:$list", "s:${songs[3].id}"), marked())
        assertTrue(KeptOffline.song(songs[3].fileKey) in dao.kept())
        assertEquals(200, mark("p:$list", false))
        assertEquals(setOf("favoritas", "s:${songs[3].id}"), marked())
        listOf("p:999", "s:999", "outra", "").forEach { assertEquals(it, 404, mark(it, true)) }
    }

    @Test fun `manda mixes, parecidas, versos e o mapa`() = runBlocking {
        connect()
        val dao = app.repository.dao
        val songs = List(6) { addSong("Som $it", ByteArray(10)) }
        songs.forEach { dao.pickGenre(listOf(it.id), "Rock") }
        dao.saveLyrics(Lyrics(songs[2].fileKey, "O mar me leva\npara longe daqui", ""))
        assertEquals(2, ask("/library").json.getInt("news"))
        val mix = ask("/mixes").json.getJSONArray("mixes").let { a -> List(a.length()) { a.getJSONObject(it) } }.first { it.getString("id") == "genero:Rock" }
        assertEquals("Mix rock", mix.getString("name"))
        assertEquals(6, mix.getJSONArray("songs").length())
        val similar = ask("/song/${songs[1].id}/similar").json.getJSONArray("songs")
        assertEquals(6, similar.length())
        assertTrue((0 until 6).any { similar.getLong(it) == songs[1].id })
        val verse = ask("/verses?q=leva%20para%20longe").json.getJSONArray("found").getJSONObject(0)
        assertEquals(songs[2].id, verse.getLong("id"))
        assertEquals("O mar me leva / para longe daqui", verse.getString("verse"))

        assertEquals(1, ask("/world").json.getInt("waiting"))
        dao.foundOrigin(ArtistOrigin("banda", "GB", "Londres", ArtistOrigin.FORMED, 1), listOf(BandMember("banda", "Rui", "BR", "Recife", ArtistOrigin.BORN, "baixo")))
        val country = ask("/world").json.getJSONArray("countries").getJSONObject(0)
        assertEquals("GB", country.getString("code"))
        val band = country.getJSONArray("artists").getJSONObject(0)
        assertEquals("Grupo formado em Londres", band.getString("detail"))
        assertEquals("Brasil, nasceu em Recife", band.getJSONArray("members").getJSONObject(0).getString("origin"))
        assertEquals(400, ask("/country", JSONObject().put("artist", "Banda").put("country", "??")).status)
        assertEquals(200, ask("/country", JSONObject().put("artist", "Banda").put("country", "PT")).status)
        assertEquals("PT", ask("/world").json.getJSONArray("countries").getJSONObject(0).getString("code"))
        assertFalse("nome que não está na biblioteca não é pesquisado", ask("/artist?name=Estranho").json.getBoolean("found"))
        assertEquals(404, ask("/photo?name=Estranho").status)
    }

    @Test fun `toca a partir de qualquer ponto`() {
        val bytes = ByteArray(300_000) { (it * 7).toByte() }
        val song = addSong("Longa", bytes)
        connect()
        val whole = ask("/song/${song.id}")
        assertArrayEquals(bytes, whole.bytes); assertEquals("bytes", whole.headers["accept-ranges"]); assertEquals("audio/mpeg", whole.headers["content-type"])
        val middle = ask("/song/${song.id}", null, "Range" to "bytes=200000-")
        assertEquals(206, middle.status); assertEquals("bytes 200000-299999/300000", middle.headers["content-range"])
        assertArrayEquals(bytes.copyOfRange(200_000, 300_000), middle.bytes)
        assertArrayEquals(bytes.copyOfRange(5, 10), ask("/song/${song.id}", null, "Range" to "bytes=5-9").bytes)
        assertEquals(416, ask("/song/${song.id}", null, "Range" to "bytes=300000-").status)
        assertEquals(404, ask("/song/${song.id}?voice=OFF").status)
        File(app.filesDir, "music/Longa.mp3").delete()
        assertEquals(404, ask("/song/${song.id}").status)
        assertEquals(404, ask("/song/777").status)
    }

    @Test fun `entende os trechos pedidos`() {
        assertEquals(0L..99L, parseRange("bytes=0-", 100)); assertEquals(90L..99L, parseRange("bytes=-10", 100)); assertEquals(0L..99L, parseRange("bytes=-500", 100))
        assertEquals(10L..99L, parseRange("bytes=10-5000", 100)); assertTrue(parseRange("bytes=100-", 100)!!.isEmpty()); assertTrue(parseRange("bytes=9-3", 100)!!.isEmpty())
        assertNull(parseRange("bytes=0-1,5-6", 100)); assertNull(parseRange("linhas=1-2", 100)); assertNull(parseRange("bytes=-", 100))
    }

    @Test fun `a capa sai só das pastas de capas`() {
        val cover = File(app.filesDir, "artwork/abc123.jpg").apply { parentFile!!.mkdirs(); writeBytes(byteArrayOf(1, 2, 3)) }
        addSong("Com capa", artwork = cover.path)
        File(app.filesDir, "segredo.jpg").writeBytes(byteArrayOf(9))
        connect()
        val name = ask("/library").json.getJSONArray("songs").getJSONObject(0).getString("cover")
        assertArrayEquals(byteArrayOf(1, 2, 3), ask("/cover/$name").bytes)
        for (bad in listOf("artwork-..%2F..%2Fsegredo.jpg", "..-segredo.jpg", "files-segredo.jpg", "artwork-nada.jpg", "music-x.mp3")) assertEquals(bad, 404, ask("/cover/$bad").status)
    }

    @Test fun `guarda a audição, o tempo da letra e devolve a tradução`() {
        val song = addSong("Cantada")
        runBlocking { app.repository.dao.saveLyrics(Lyrics(song.fileKey, "Hello", "[00:01.00]Hello", translation = "Hello\tOlá", rule = Lyrics.RULE)) }
        connect()
        val at = System.currentTimeMillis() - 60_000
        assertEquals(200, ask("/listen/${song.id}", JSONObject().put("startedAt", at).put("listenedMs", 40_000)).status)
        assertEquals(200, ask("/listen/${song.id}", JSONObject().put("startedAt", at).put("listenedMs", 55_000)).status)
        assertEquals(400, ask("/listen/${song.id}", JSONObject().put("startedAt", at + 10_000_000).put("listenedMs", 5_000)).status)
        assertEquals(listOf(55_000L), runBlocking { app.repository.dao.allListens() }.map { it.listenedMs })
        ask("/lyrics/${song.id}/offset", JSONObject().put("offset", 500))
        val lyrics = ask("/lyrics/${song.id}").json
        assertEquals(500, lyrics.getInt("offset")); assertEquals("Olá", lyrics.getJSONObject("translation").getString("Hello"))
        assertEquals("Olá", ask("/lyrics/${song.id}/translate", JSONObject()).json.getJSONObject("verses").getString("Hello"))
        assertFalse(ask("/karaoke/${song.id}").json.getBoolean("ready"))
    }

    @Test fun `recusa pedidos estranhos sem cair`() {
        for (junk in listOf("oi\r\n\r\n", "GET / HTTP/1.1\r\nA: ${"x".repeat(20_000)}\r\n\r\n", "POST /pair HTTP/1.1\r\nContent-Length: 999999999\r\n\r\n", "POST /pair HTTP/1.1\r\nContent-Length: -5\r\n\r\n")) {
            Socket("127.0.0.1", port).use { s -> s.soTimeout = 5_000; runCatching { s.getOutputStream().write(junk.toByteArray()) }; assertTrue(runCatching { s.getInputStream().read() }.getOrDefault(-1) == -1) }
        }
        assertEquals(200, ask("/hello").status)
        assertEquals(409, ask("/pair", JSONObject()).status)
    }

    @Test fun `atende só a rede de casa`() {
        for (home in listOf("192.168.0.5", "10.1.2.3", "172.16.4.4", "127.0.0.1", "fe80::1", "fd12::9")) assertTrue(home, isLocal(InetAddress.getByName(home)))
        for (internet in listOf("8.8.8.8", "172.32.0.1", "2804:14c::1", "100.70.1.1")) assertFalse(internet, isLocal(InetAddress.getByName(internet)))
    }
}
