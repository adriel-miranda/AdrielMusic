package com.adrielmusic.app

import com.adrielmusic.app.data.Listen
import com.adrielmusic.app.data.Span
import com.adrielmusic.app.data.listeningHistory
import com.adrielmusic.app.playback.ListenTracker
import com.adrielmusic.app.ui.screens.comparison
import com.adrielmusic.app.ui.screens.shareName
import com.adrielmusic.app.ui.screens.title
import com.adrielmusic.app.ui.screens.weekRange
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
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

    private val zone = ZoneId.of("America/Sao_Paulo")
    private fun at(y: Int, m: Int, d: Int, h: Int, song: String, artist: String = "Lia") =
        Listen(LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli(), song, song, artist, null, 120_000)
    private val history = listeningHistory(
        listOf(
            at(2026, 12, 31, 23, "a"), at(2027, 1, 1, 0, "b"), at(2026, 11, 2, 9, "c", "Rui"),
            at(2026, 11, 2, 10, "a"), at(2026, 11, 3, 9, "c", "rui"),
        ), zone,
    )

    @Test fun `separa semanas, meses e anos no fuso do celular`() {
        val year = history[Span.YEAR, LocalDate.of(2026, 1, 1)]
        assertEquals(listOf(4L, 8L, 3L, 2L), listOf(year.plays.toLong(), year.minutes, year.days.toLong(), year.streak.toLong()))
        assertEquals(listOf(2, 2), year.artists.map { it.plays })
        assertEquals(LocalDate.of(2026, 11, 1) to 360_000L, year.best(Span.MONTH))
        assertEquals(LocalDate.of(2026, 11, 2) to 240_000L, year.best(null))
        assertEquals(listOf(0L, 360_000L, 0L, 120_000L), year.byDayPart)
        assertEquals("c" to 2, history[Span.MONTH, LocalDate.of(2026, 11, 1)].songs.first().let { it.title to it.plays })
        assertEquals(listOf("a"), history[Span.MONTH, LocalDate.of(2026, 12, 1)].songs.map { it.title })
        // A semana de segunda a domingo junta o fim de um ano com o começo do outro.
        assertEquals(LocalDate.of(2026, 12, 28), Span.WEEK.start(LocalDate.of(2027, 1, 3)))
        assertEquals(listOf("b", "a"), history[Span.WEEK, LocalDate.of(2026, 12, 28)].songs.map { it.title }.sortedDescending())
        assertEquals(1, history[Span.YEAR, LocalDate.of(2027, 1, 1)].plays)
        assertEquals(0, history[Span.WEEK, LocalDate.of(2026, 12, 21)].plays)
    }

    @Test fun `os periodos anteriores vao ate a primeira audicao, com os vazios no meio`() {
        val weeks = history.before(Span.WEEK, LocalDate.of(2026, 12, 28))
        assertEquals(LocalDate.of(2026, 12, 21) to LocalDate.of(2026, 11, 2), weeks.first() to weeks.last())
        assertEquals(8, weeks.size)
        assertEquals(listOf(LocalDate.of(2026, 11, 1)), history.before(Span.MONTH, LocalDate.of(2026, 12, 1)))
        assertEquals(emptyList<LocalDate>(), listeningHistory(emptyList(), zone).before(Span.YEAR, LocalDate.of(2026, 1, 1)))
    }

    @Test fun `nomes dos periodos e comparacao`() {
        val today = LocalDate.of(2026, 12, 29)
        assertEquals("28 de dez. de 2026 – 3 de jan. de 2027", weekRange(LocalDate.of(2026, 12, 28), today))
        assertEquals("30 de nov. – 6 de dez.", weekRange(LocalDate.of(2026, 11, 30), today))
        assertEquals("14 – 20 de dez.", weekRange(LocalDate.of(2026, 12, 14), today))
        assertEquals("15 – 21 de dez. de 2025", weekRange(LocalDate.of(2025, 12, 15), today))
        assertEquals("21 a 27 de dezembro", Span.WEEK.shareName(LocalDate.of(2026, 12, 21)))
        assertEquals("Este mês", Span.MONTH.title(LocalDate.of(2026, 12, 1), today))
        assertEquals("Novembro de 2026", Span.MONTH.title(LocalDate.of(2026, 11, 1), today))
        // O mês atual ainda não terminou: não diz que ouviu menos.
        assertEquals("No mês anterior: 6 minutos", history.comparison(Span.MONTH, LocalDate.of(2026, 12, 1), today))
        assertEquals("4 minutos a menos que no mês anterior", history.comparison(Span.MONTH, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 5)))
        assertEquals(null, history.comparison(Span.WEEK, LocalDate.of(2026, 12, 28), today))
    }
}
