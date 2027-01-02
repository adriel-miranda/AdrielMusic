package com.adrielmusic.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.ArtistOrigin
import com.adrielmusic.app.data.BandMember
import com.adrielmusic.app.data.Goals
import com.adrielmusic.app.data.AvatarStage
import com.adrielmusic.app.data.Achievement
import com.adrielmusic.app.data.AVATAR_STAGES
import com.adrielmusic.app.data.*
import com.adrielmusic.app.online.pickLyrics
import com.adrielmusic.app.playback.FadeProcessor
import com.adrielmusic.app.playback.toMediaItem
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class BackupTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun database() = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
    private fun song(key: String, title: String = key, artist: String = "Lia") = Song(uri = "content://media/$key", fileKey = key, title = title, artist = artist, durationMs = 200_000, addedAt = 5)
    private val sound = kotlin.random.Random(1).nextBytes(5000)
    private val copies get() = File(context.filesDir, "music").apply { mkdirs() }

    private fun filled(): Pair<MusicDatabase, File> = runBlocking {
        val db = database()
        val art = File(context.filesDir, "artwork").apply { mkdirs() }.resolve("0123456789abcdef0123456789abcdef.jpg").apply { writeText("capa") }
        val inside = copies.resolve("1.mp3").apply { writeBytes(sound) }
        val a = db.dao().insertSong(song("a|1", "Maré").copy(favoritedAt = 9, editedAt = 50, trimStartMs = 12_000, artworkPath = art.path))
        val b = db.dao().insertSong(song("download|b").copy(uri = "file://${inside.path}"))
        val p = db.dao().insertPlaylist(Playlist(name = "Treino", createdAt = 77))
        db.dao().addToPlaylist(p, listOf(b, a))
        db.dao().insertListEntries(listOf(ListEntry(p, 0, "b", "Lia", 0, songId = b), ListEntry(p, 1, "Falta", "Beto", 0)))
        db.dao().saveListen(Listen(1000, "a|1", "Maré", "Lia", art.path, 40_000))
        db.dao().saveLyrics(Lyrics("a|1", "oi", "[00:01.00]oi", 500, "hi"))
        db.dao().ignore(listOf(IgnoredFile("x|9", "X", "Lia", 9, 5)))
        db.dao().foundOrigin(ArtistOrigin("lia", "PT", "Porto", ArtistOrigin.FORMED, 7), listOf(BandMember("lia", "Rui", "BR", "Recife", ArtistOrigin.BORN, "baixo", true, 1)))
        db to inside
    }

    private fun written(db: MusicDatabase, inside: File?): ByteArray = runBlocking {
        val out = ByteArrayOutputStream()
        Backup(context).write(out, Backup(context).collect(db.dao()), JSONObject().put("monthGoal", 600), if (inside != null) mapOf("download|b" to inside) else emptyMap()) {}
        out.toByteArray()
    }

    private fun read(bytes: ByteArray, skip: Set<String> = emptySet()) = Backup(context).read(ByteArrayInputStream(bytes), bytes.size.toLong(), copies, skip) {}

    @Test fun `copia restaura tudo em um celular novo`() = runBlocking {
        val (old, inside) = filled()
        old.dao().saveLyrics(com.adrielmusic.app.data.Lyrics("own|1", "colada", "", rule = com.adrielmusic.app.data.Lyrics.OWN))
        val bytes = written(old, inside)
        File(context.filesDir, "artwork").deleteRecursively(); inside.delete()
        val new = database()
        val read = read(bytes)
        new.dao().restore(read.data)
        assertEquals(old.dao().origins(), new.dao().origins())
        assertEquals(old.dao().bandMembers(), new.dao().bandMembers())
        val songs = new.dao().allSongs().associateBy { it.fileKey }
        assertEquals("Maré", songs["a|1"]!!.title)
        assertTrue(songs["a|1"]!!.isFavorite)
        assertEquals(12_000L, songs["a|1"]!!.trimStartMs)
        assertEquals("capa", File(songs["a|1"]!!.artworkPath!!).readText())
        // Endereço de outro celular não pode apontar para outra música deste.
        assertEquals("ausente:", songs["a|1"]!!.uri)
        assertArrayEquals(sound, File(java.net.URI(songs["download|b"]!!.uri)).readBytes())
        val p = new.dao().allPlaylists().single()
        assertEquals(listOf(songs["download|b"]!!.id, songs["a|1"]!!.id), new.dao().playlistSongIds(p.id))
        assertEquals(listOf(songs["download|b"]!!.id, null), new.dao().listEntries(p.id).map { it.songId })
        assertEquals("hi", new.dao().lyrics("a|1")!!.translation)
        assertEquals(com.adrielmusic.app.data.Lyrics.OWN, new.dao().lyrics("own|1")!!.rule)
        assertEquals(1, new.dao().allListens().size)
        assertEquals(listOf("x|9"), new.dao().ignoredKeys())
        assertEquals(listOf(IgnoredFile("x|9", "X", "Lia", 9, 5)), new.dao().ignoredFiles())
        assertEquals(600, read.settings.getInt("monthGoal"))
        // Restaurar de novo não duplica nada.
        new.dao().restore(read(bytes, skip = setOf("download|b")).data)
        assertEquals(2, new.dao().allSongs().size)
        assertEquals(2, new.dao().playlistSongIds(p.id).size)
        assertEquals(1, new.dao().allPlaylists().size)
        assertEquals(1, new.dao().allListens().size)
        old.close(); new.close()
    }

    @Test fun `capas de verdade voltam iguais e copia corrompida e percebida`() = runBlocking {
        val dir = File(context.filesDir, "artwork").apply { mkdirs() }
        val images = List(6) { i -> File(dir, "%032x.jpg".format(i + 1)).apply { writeBytes(kotlin.random.Random(i).nextBytes(6_000 + i * 90_000)) } }
        val saved = images.associate { it.name to it.readBytes() }
        val old = database()
        images.forEachIndexed { i, image -> old.dao().insertSong(song("m$i|1").copy(id = i + 1L, artworkPath = image.path)) }
        val bytes = written(old, null)
        Backup(context).check(ByteArrayInputStream(bytes))
        images.forEach { it.delete() }
        read(bytes)
        saved.forEach { (name, content) -> assertArrayEquals(content, File(dir, name).readBytes()) }
        val broken = bytes.copyOf().also { for (k in it.size / 2 until it.size / 2 + 200) it[k] = 0 }
        assertTrue(runCatching { Backup(context).check(ByteArrayInputStream(broken)) }.isFailure)
        assertTrue(runCatching { Backup(context).check(ByteArrayInputStream(ByteArray(0))) }.isFailure)
        old.close()
    }

    @Test fun `restaurar junta sem perder o que ja existe`() = runBlocking {
        val (old, _) = filled()
        val bytes = written(old, null)
        val here = database()
        here.dao().insertSong(song("a|1", "Nome novo").copy(id = 40, editedAt = 99, artworkPath = null))
        here.dao().insertSong(song("c|3").copy(id = 41))
        here.dao().restore(read(bytes).data)
        val a = here.dao().songByFileKey("a|1")!!
        assertEquals("Nome novo" to "content://media/a|1", a.title to a.uri)
        assertTrue(a.isFavorite)
        assertEquals(0L, a.trimStartMs)
        assertEquals(3, here.dao().allSongs().size)
        old.close(); here.close()
    }

    @Test fun `copia com defeito e recusada sem deixar sobras`() {
        val (old, inside) = filled()
        val bytes = written(old, inside)
        inside.delete()
        for (bad in listOf(bytes.copyOf(bytes.size - 4000), "nada".toByteArray(), ByteArray(0), bytes.copyOf(60))) {
            assertThrows(Exception::class.java) { read(bad) }
            assertEquals(0, copies.list()!!.size)
        }
        old.close()
    }

    @Test fun `ajustes voltam e valores estranhos sao ignorados`() {
        val store = SettingsStore(context)
        store.update { it.copy(monthGoal = 600, crossfade = 6, lastBackupAt = 5) }
        val saved = store.export()
        store.update { it.copy(monthGoal = 0, crossfade = 0, lastBackupAt = 8) }
        store.import(saved.put("speed", 900).put("theme", "NADA").put("lixo", 1))
        val s = store.settings.value
        assertEquals(listOf<Any>(600, 6, 1f, ThemeMode.DARK, 8L), listOf(s.monthGoal, s.crossfade, s.speed, s.theme, s.lastBackupAt))
    }

    @Test fun `editar agrupa no album certo`() {
        val library = listOf(song("1").copy(id = 1, album = "Hits", albumArtist = "Vários"), song("2").copy(id = 2, artist = "lia", album = "Velho", albumArtist = "lia"))
        assertEquals("Vários", library[1].edited("t", "Lia", "Hits", library).albumArtist)
        assertEquals("Ana", library[1].edited("t", "Ana", "Velho", library).albumArtist)
        assertEquals("2", library[1].edited("  ", "Ana", "Velho", library).title)
    }

    @Test fun `corte vai para o player`() {
        val item = song("1").copy(id = 1, trimStartMs = 3_000, trimEndMs = 90_000)
        assertEquals(87_000L, item.playMs)
        assertEquals(3_000L to 90_000L, item.toMediaItem().clippingConfiguration.let { it.startPositionMs to it.endPositionMs })
        assertEquals(C.TIME_END_OF_SOURCE, song("1").toMediaItem().clippingConfiguration.endPositionMs)
    }

    @Test fun `toque entra e sai suave`() {
        val fade = FadeProcessor(1_000, 100)
        fade.configure(AudioProcessor.AudioFormat(1000, 1, C.ENCODING_PCM_16BIT)); fade.flush()
        fade.queueInput(ByteBuffer.allocateDirect(2000).order(ByteOrder.nativeOrder()).apply { repeat(1000) { putShort(10_000) }; flip() })
        val out = fade.output.order(ByteOrder.nativeOrder()).asShortBuffer()
        assertEquals(listOf<Short>(0, 5000, 10_000, 5000), listOf(out[0], out[50], out[500], out[950]))
        assertTrue(out[999] <= 100)
    }

    @Test fun `metas contam sequencia, mes e semana`() {
        val today = LocalDate.of(2026, 3, 10)
        fun at(day: LocalDate, hour: Int = 12, artist: String = "Lia", minutes: Long = 10) =
            Listen(LocalDateTime.of(day, java.time.LocalTime.of(hour, artist.length)).toEpochSecond(ZoneOffset.UTC) * 1000, "k", "t", artist, null, minutes * 60_000)
        val history = listOf(at(today.minusDays(1)), at(today.minusDays(2), artist = "Beto"), at(today.minusDays(3), artist = "Beto"), at(LocalDate.of(2026, 2, 1), 2)) +
            (20L..27).map { at(LocalDate.of(2026, 1, 1).plusDays(it - 20)) }
        val g = goals(history, today, ZoneOffset.UTC)
        assertEquals(listOf<Any>(3, 8, false, 30L, 30L, "Beto"), listOf(g.streak, g.bestStreak, g.listenedToday, g.monthMinutes, g.weekMinutes, g.weekArtist!!.name))
        assertTrue(g.achievements.first { it.name == "No embalo" }.unlocked)
        assertEquals(50, g.achievements.distinctBy { it.name }.size)
        val values = listOf("Coruja", "Primeiro play", "Dez horas", "Hora do som", "Sem parar", "Semana cheia", "Mês de ouro", "Boa companhia", "Queridinha", "Fã-clube", "Dia completo", "Fim de semana animado", "Doze meses de som")
        assertEquals(listOf<Long>(1, 12, 2, 10, 1, 40, 80, 2, 12, 10, 1, 3, 3), values.map { name -> g.achievements.first { it.name == name }.value })
        assertEquals(0, goals(history, today.plusDays(2), ZoneOffset.UTC).streak)
        assertEquals(0, goals(emptyList(), today, ZoneOffset.UTC).streak)
    }

    @Test fun `personagem evolui com as conquistas`() {
        fun goalsWith(unlocked: Int) = Goals(0, 0, false, 0, 0, null, null, List(50) { Achievement("", "$it", "", if (it < unlocked) 1 else 0, 1) }, 0)
        assertEquals(listOf(0, 1, 1, 2, 3, 9, 10), listOf(0, 1, 2, 3, 6, 49, 50).map { goalsWith(it).level })
        val drawn = org.json.JSONArray(ApplicationProvider.getApplicationContext<Context>().assets.open("personagem.json").bufferedReader().readText())
        assertEquals(AVATAR_STAGES, List(drawn.length()) { drawn.getJSONObject(it).let { d -> AvatarStage(d.getString("name"), d.getInt("at")) } })
    }

    private fun row(duration: Int, vararg starts: Int, head: String = "") = JSONObject().put("trackName", "Maré").put("artistName", "Lia").put("duration", duration)
        .put("plainLyrics", "um\ndois\ntres").put("syncedLyrics", head + starts.zip(listOf("um", "dois", "tres")) { s, v -> "[%02d:%02d.00] $v".format(s / 60, s % 60) }.joinToString("\n"))

    private fun first(vararg rows: JSONObject, ms: Long = 200_000) = pickLyrics(JSONArray(rows.toList()).toString(), "Maré", "Lia", ms)?.synced?.let(::parseLrc)?.first()?.timeMs

    @Test fun `letra que comeca durante a introducao perde para a maioria`() {
        assertEquals(52_000L, first(row(200, 16, 20, 25), row(200, 52, 60, 70), row(201, 52, 60, 70), row(200, 53, 61, 71)))
        // Mesmo tendo a duração mais próxima.
        assertEquals(20_000L, first(row(200, 2, 6, 11), row(204, 20, 24, 29), row(206, 20, 24, 29)))
        assertEquals(16_000L, first(row(200, 16, 20, 25)))
        assertEquals(null, first(row(220, 16, 20, 25)))
    }

    @Test fun `creditos nao aparecem como verso e o ajuste do arquivo vale`() {
        assertEquals(20_000L, first(row(200, 20, 24, 29, head = "[00:00.00] Lia - Maré\n[00:03.00] Composição: Fulano\n")))
        assertEquals(19_500L, parseLrc("[offset:+500]\n[00:20.00] um").single().timeMs)
    }

    /** Dados reais, quando estão à mão: não vão no projeto porque trazem as letras. */
    @Test fun `acervo real`() {
        val dir = File(System.getenv("LRC_DIR") ?: return)
        fun start(file: String, title: String, artist: String, ms: Long) = parseLrc(pickLyrics(File(dir, file).readText(), title, artist, ms)!!.synced!!).first { it.text.isNotEmpty() }.timeMs
        assertEquals(52_700.0, start("hotel.json", "Hotel California", "Eagles", 391_000).toDouble(), 400.0)
        assertEquals(20_300.0, start("tempo.json", "Tempo Perdido", "Legião Urbana", 302_000).toDouble(), 400.0)
        assertEquals(20_300.0, start("tempo.json", "Tempo Perdido", "Legião Urbana", 297_000).toDouble(), 400.0)
    }
}
