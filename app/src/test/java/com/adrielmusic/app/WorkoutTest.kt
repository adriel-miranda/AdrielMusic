package com.adrielmusic.app

import android.content.ComponentName
import android.content.Intent
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.KeptOffline
import com.adrielmusic.app.data.MIGRATION_13_14
import com.adrielmusic.app.data.SongRhythmInfo
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.Pace
import com.adrielmusic.app.data.Rhythm
import com.adrielmusic.app.data.RhythmFinder
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.continuation
import com.adrielmusic.app.data.workout
import com.adrielmusic.app.playback.PlaybackService
import com.adrielmusic.app.playback.RhythmMeter
import com.adrielmusic.app.playback.toMediaItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class WorkoutTest {
    private fun song(id: Long, genre: String = "", artist: String = "Artista ${id % 6}") = Song(id = id, uri = "file:///$id", fileKey = "k$id", title = "Música $id", artist = artist, genre = genre, durationMs = 180_000)

    /** Bumbo e caixa em [bpm], com um chiado de [hats] por batida; com [hats] zero, só uma nota que se apaga. */
    private fun measure(bpm: Int, hats: Int, level: Float = 0.5f): Rhythm {
        val meter = RhythmMeter()
        val noise = Random(1)
        val beat = RhythmMeter.RATE * 60.0 / bpm
        for (i in 0 until RhythmMeter.RATE * 20) {
            val n = (i / beat).toInt(); val t = (i % beat) / RhythmMeter.RATE
            val kick = sin(2 * PI * 55 * t) * exp(-t / 0.08)
            val snare = if (n % 2 == 1) noise.nextDouble(-1.0, 1.0) * exp(-t / 0.05) else 0.0
            val hat = if (hats == 0) 0.0 else ((i % (beat / hats)) / RhythmMeter.RATE).let { noise.nextDouble(-0.3, 0.3) * exp(-it / 0.012) }
            val note = sin(2 * PI * 220 * t) * exp(-t / 0.5) * minOf(1.0, t / 0.03)
            meter.add(((if (hats == 0) note else kick + snare + hat) * level).toFloat())
        }
        return meter.result()
    }

    @Test fun `mede as batidas e a agitacao, no volume que for`() {
        for (bpm in listOf(104, 128, 150)) assertEquals(bpm.toDouble(), measure(bpm, 2).bpm.toDouble(), 1.5)
        // Nas lentas, quem ouve pode contar a batida ou a metade dela.
        assertEquals(0, measure(76, 2).bpm % 76)
        val calm = measure(70, 0); val fast = measure(150, 4)
        assertTrue("calma ${calm.energy}, agitada ${fast.energy}", fast.energy > calm.energy * 2)
        assertEquals(fast.energy, measure(150, 4, 0.05f).energy, fast.energy * 0.05f)
        assertEquals("silêncio", Rhythm(0, 0f), RhythmMeter().apply { repeat(RhythmMeter.RATE * 10) { add(0f) } }.result())
        val hum = RhythmMeter().apply { repeat(RhythmMeter.RATE * 20) { add((sin(2 * PI * 300 * it / RhythmMeter.RATE) * 0.5).toFloat()) } }.result()
        assertEquals("um som contínuo não tem batida", 0, hum.bpm)
    }

    @Test fun `o treino segue o ritmo e o tempo pedidos`() {
        val songs = (1L..120).map { song(it) }
        val rhythms = songs.associate { it.fileKey to Rhythm(100, it.id / 1000f) }
        fun level(list: List<Song>) = list.map { it.id }.average()
        for (pace in Pace.entries) for (minutes in listOf(15, 60)) {
            val list = workout(songs, rhythms, pace, minutes, random = Random(3))
            assertEquals("sem repetir", list.size, list.distinct().size)
            assertTrue("$pace $minutes: ${list.size * 3}", list.size * 3 in minutes - 2..minutes + 2)
            assertTrue("artistas variados", list.zipWithNext().count { (a, b) -> a.artist == b.artist } <= list.size / 5)
        }
        val (light, medium, strong) = listOf(Pace.LIGHT, Pace.MEDIUM, Pace.STRONG).map { level(workout(songs, rhythms, it, 60, random = Random(3))) }
        assertTrue("$light $medium $strong", light < 40 && medium in 45.0..75.0 && strong > 80)
        val rising = workout(songs, rhythms, Pace.RISING, 60, random = Random(3))
        assertTrue(level(rising.take(3)) < level(rising.subList(10, 14)) && level(rising.takeLast(2)) < level(rising.subList(10, 14)))
        assertEquals("sem medição, sem treino", emptyList<Song>(), workout(songs, emptyMap(), Pace.LIGHT, 30))
        assertEquals("poucas músicas: usa todas uma vez", 12, workout(songs.takeLast(12), rhythms, Pace.STRONG, 90).size)
    }

    @Test fun `quando a fila acaba, continua com as parecidas`() {
        val samba = (1L..12).map { song(it, "Samba") }; val metal = (21L..32).map { song(it, "Metal", "Banda $it") }
        val more = continuation(samba[0], listOf(1, 2), samba + metal, emptyList(), Random(1), 8)
        assertEquals(8, more.size)
        assertTrue(more.all { it.genre == "Samba" && it.id !in listOf(1L, 2L) })
        assertEquals("faltou parecida: completa com as outras", 15, continuation(samba[0], listOf(1, 2), samba + metal, emptyList(), Random(1), 15).distinct().size)
        val all = samba + metal
        val again = continuation(samba[11], all.map { it.id }.reversed(), all, emptyList(), Random(1), 5)
        assertTrue("com tudo na fila, voltam as mais antigas", again.size == 5 && again.none { it.id in 1L..12 })
        assertEquals(emptyList<Song>(), continuation(samba[0], listOf(1), samba.take(1), emptyList()))
    }

    @Test fun `o tocador poe mais musicas na ultima, se estiver ligado`() {
        val app = ApplicationProvider.getApplicationContext<AdrielMusicApp>()
        app.settings.update { it.copy(findGenres = false, findLanguages = false, keepPlaying = false) }
        val songs = runBlocking { (1L..30).map { song(it, "Samba").copy(id = 0) }.forEach { app.repository.dao.insertSong(it) }; app.repository.dao.allSongs() }
        val service = Robolectric.buildService(PlaybackService::class.java).create()
        val name = ComponentName(app, PlaybackService::class.java)
        shadowOf(app).setComponentNameAndServiceForBindService(name, service.get().onBind(Intent("androidx.media3.session.MediaLibraryService").setComponent(name)))
        val looper = shadowOf(android.os.Looper.getMainLooper())
        val future = MediaController.Builder(app, SessionToken(app, name)).buildAsync()
        fun until(what: String, seconds: Int = 12, check: () -> Boolean): Boolean { repeat(seconds * 50) { if (check()) return true; looper.idleFor(20, TimeUnit.MILLISECONDS); Thread.sleep(2) }; if (what.isEmpty()) return false; throw AssertionError(what) }
        until("conexão") { future.isDone }
        val player = future.get()
        player.setMediaItems(songs.take(2).map { it.toMediaItem() }, 1, 0)
        until("fila") { player.mediaItemCount == 2 }
        assertEquals("desligado, a fila acaba", false, until("", 6) { player.mediaItemCount > 2 })
        app.settings.update { it.copy(keepPlaying = true) }
        player.setMediaItems(songs.take(2).map { it.toMediaItem() }, 0, 0)
        assertEquals("ainda há próxima", false, until("", 6) { player.mediaItemCount > 2 })
        player.seekTo(1, 0)
        until("mais músicas: ${player.mediaItemCount}") { player.mediaItemCount == 22 }
        val ids = (0 until 22).map { player.getMediaItemAt(it).mediaId }
        assertEquals(22, ids.toSet().size)
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.release(); service.destroy()
    }

    @Test fun `mede uma vez cada musica e respeita a economia de bateria`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<AdrielMusicApp>()
        val db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
        val dao = db.dao()
        (1L..4).forEach { dao.insertSong(song(it)) }
        val heard = mutableListOf<String>(); var rested = false
        val finder = RhythmFinder(dao, { if (it.fileKey == "k3") throw java.io.IOException(); heard += it.fileKey; Rhythm(120, 0.1f) }, { rested }, {})
        finder.run()
        assertEquals(emptyList<String>(), heard)
        rested = true
        finder.run(); finder.run()
        assertEquals(setOf("k1", "k2", "k4"), heard.toSet()); assertEquals(3, heard.size)
        assertEquals(3, dao.rhythms().size)
        // A cópia que fica herda a marca de offline da que sai.
        dao.keepOffline(KeptOffline(KeptOffline.song("k1")))
        val all = dao.allSongs()
        dao.mergeInto(all.first { it.fileKey == "k2" }, listOf(all.first { it.fileKey == "k1" }))
        assertEquals(listOf("k2"), dao.keptSongs().map { it.fileKey })
        db.close()
    }

    @Test fun `quem atualiza nao perde nada`() {
        val context = ApplicationProvider.getApplicationContext<AdrielMusicApp>()
        fun open() = Room.databaseBuilder(context, MusicDatabase::class.java, "antigo.db").addMigrations(MIGRATION_13_14).build()
        open().run { runBlocking { dao().insertSong(song(1)) }; openHelper.writableDatabase.apply { execSQL("DROP TABLE kept_offline"); execSQL("DROP TABLE rhythms"); version = 13 }; close() }
        open().run { runBlocking { assertEquals("Música 1", dao().allSongs().single().title); dao().saveRhythm(SongRhythmInfo("k1", 99, 0.1f)); dao().keepOffline(KeptOffline("m:k1")); assertEquals(1, dao().keptSongs().size) }; close() }
    }
}
