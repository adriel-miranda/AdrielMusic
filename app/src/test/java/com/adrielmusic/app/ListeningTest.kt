package com.adrielmusic.app

import com.adrielmusic.app.data.Listen
import com.adrielmusic.app.data.listeningYears
import com.adrielmusic.app.playback.ListenTracker
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

class ListeningTest {
    private var now = 0L
    /** Última gravação de cada audição: início → (música, tempo ouvido). */
    private val saved = linkedMapOf<Long, Pair<Long, Long>>()
    private val tracker = ListenTracker({ now }, { 1_000_000 + now }) { song, at, ms -> saved[at] = song to ms }

    private fun play(seconds: Int, duration: Long) = repeat(seconds) { now += 1_000; if (it % 5 == 4) tracker.tick(duration) }

    @Test fun `conta so depois de 30 segundos, sem as pausas`() {
        tracker.onSongChanged(1)
        now += 60_000 // fila restaurada, parada
        tracker.onPlaying(true, 200_000)
        play(20, 200_000)
        tracker.onPlaying(false, 200_000)
        now += 600_000
        assertEquals(emptyMap<Long, Any>(), saved)
        tracker.onPlaying(true, 200_000)
        play(20, 200_000)
        tracker.onSongChanged(2) // pulou
        play(10, 200_000)
        tracker.onSongChanged(3)
        assertEquals(mapOf(1_060_000L to (1L to 40_000L)), saved)
    }

    @Test fun `musica curta conta na metade e repeticao conta de novo`() {
        tracker.onSongChanged(5)
        tracker.onPlaying(true, 40_000)
        play(40, 40_000)
        tracker.onSongChanged(5)
        play(40, 40_000)
        tracker.onPlaying(false, 40_000)
        assertEquals(listOf(5L to 40_000L, 5L to 40_000L), saved.values.toList())
    }

    @Test fun `ranking separa meses e anos no fuso do celular`() {
        val zone = ZoneId.of("America/Sao_Paulo")
        fun at(y: Int, m: Int, d: Int, h: Int, song: String, artist: String = "Lia") =
            Listen(LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli(), song, song, artist, null, 120_000)
        val years = listeningYears(
            listOf(
                at(2026, 12, 31, 23, "a"), at(2027, 1, 1, 0, "b"), at(2026, 11, 2, 9, "c", "Rui"),
                at(2026, 11, 2, 10, "a"), at(2026, 11, 3, 9, "c", "rui"),
            ), zone,
        )
        assertEquals(listOf(2027, 2026), years.map { it.year })
        val y = years[1]
        assertEquals(4, y.total.plays)
        assertEquals(8L, y.total.minutes)
        assertEquals(3, y.total.days)
        assertEquals("c" to 2, y.months.getValue(YearMonth.of(2026, 11)).songs.first().let { it.title to it.plays })
        assertEquals(listOf("a"), y.months.getValue(YearMonth.of(2026, 12)).songs.map { it.title })
        assertEquals(listOf(2, 2), y.total.artists.map { it.plays })
        assertEquals(YearMonth.of(2026, 11), y.bestMonth)
    }
}
