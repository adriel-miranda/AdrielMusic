package com.adrielmusic.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/** Uma audição. Guarda os textos da música para as estatísticas valerem mesmo depois de ela sair da biblioteca. */
@Entity(tableName = "listens")
data class Listen(
    @PrimaryKey val startedAt: Long,
    val fileKey: String,
    val title: String,
    val artist: String,
    val artworkPath: String?,
    val listenedMs: Long,
)

data class TopSong(val fileKey: String, val title: String, val artist: String, val artworkPath: String?, val plays: Int, val listenedMs: Long)

data class TopArtist(val name: String, val artworkPath: String?, val plays: Int, val listenedMs: Long)

data class TopGenre(val name: String, val artworkPath: String?, val plays: Int, val listenedMs: Long)

/** O tamanho de um período das estatísticas. A semana vai de segunda a domingo. */
enum class Span {
    WEEK, MONTH, YEAR;

    fun start(day: LocalDate): LocalDate = when (this) {
        WEEK -> day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        MONTH -> day.withDayOfMonth(1)
        YEAR -> day.withDayOfYear(1)
    }

    /** O começo do período que fica [n] períodos depois do que começa em [start]. */
    fun move(start: LocalDate, n: Long): LocalDate = when (this) {
        WEEK -> start.plusWeeks(n)
        MONTH -> start.plusMonths(n)
        YEAR -> start.plusYears(n)
    }

    fun end(start: LocalDate): LocalDate = move(start, 1).minusDays(1)
}

/** O resumo de uma semana, de um mês ou de um ano. */
data class ListeningPeriod(
    val plays: Int, val listenedMs: Long, val songs: List<TopSong>, val artists: List<TopArtist>,
    /** Tempo ouvido em cada dia com música, em ordem. */
    val byDay: Map<LocalDate, Long>,
    /** Tempo ouvido de madrugada, de manhã, à tarde e à noite: de seis em seis horas. */
    val byDayPart: List<Long>,
    /** Só das músicas com gênero que ainda estão na biblioteca. */
    val genres: List<TopGenre> = emptyList(),
) {
    val minutes get() = listenedMs / 60_000
    val days get() = byDay.size
    val streak get() = longestRun(byDay.keys)

    /** O dia (nulo), a semana ou o mês com mais música: o começo dele e o tempo ouvido. */
    fun best(span: Span?): Pair<LocalDate, Long>? =
        byDay.entries.groupingBy { span?.start(it.key) ?: it.key }.fold(0L) { sum, day -> sum + day.value }.maxByOrNull { it.value }?.toPair()

    companion object {
        val EMPTY = ListeningPeriod(0, 0, emptyList(), emptyList(), emptyMap(), listOf(0, 0, 0, 0))
    }
}

/** Todas as audições, resumidas por semana, mês e ano. Cada período é achado pelo seu primeiro dia. */
class ListeningHistory(private val periods: Map<Span, Map<LocalDate, ListeningPeriod>>) {
    operator fun get(span: Span, start: LocalDate) = periods.getValue(span)[start] ?: ListeningPeriod.EMPTY

    /** Os períodos antes de [start], do mais recente ao primeiro com música. Os vazios entram no meio. */
    fun before(span: Span, start: LocalDate): List<LocalDate> {
        val first = periods.getValue(span).keys.minOrNull() ?: return emptyList()
        return generateSequence(span.move(start, -1)) { span.move(it, -1) }.takeWhile { it >= first }.toList()
    }
}

/** [genres] diz o gênero de cada música, pela sua identificação. */
fun listeningHistory(listens: List<Listen>, zone: ZoneId = ZoneId.systemDefault(), genres: Map<String, String> = emptyMap()): ListeningHistory {
    val dated = listens.map { it to Instant.ofEpochMilli(it.startedAt).atZone(zone).toLocalDateTime() }
    return ListeningHistory(
        Span.entries.associateWith { span -> dated.groupBy { span.start(it.second.toLocalDate()) }.mapValues { summarize(it.value, genres) } },
    )
}

private fun summarize(dated: List<Pair<Listen, LocalDateTime>>, genres: Map<String, String>): ListeningPeriod {
    val listens = dated.map { it.first }
    val songs = listens.groupBy { it.fileKey }.values.map { same ->
        val last = same.maxBy { it.startedAt }
        TopSong(last.fileKey, last.title, last.artist, last.artworkPath, same.size, same.sumOf { it.listenedMs })
    }.sortedWith(compareByDescending<TopSong> { it.plays }.thenByDescending { it.listenedMs })
    val byPart = LongArray(4)
    dated.forEach { (listen, at) -> byPart[at.hour / 6] += listen.listenedMs }
    return ListeningPeriod(
        listens.size, listens.sumOf { it.listenedMs }, songs, topArtists(listens),
        dated.groupingBy { it.second.toLocalDate() }.fold(0L) { sum, it -> sum + it.first.listenedMs }.toSortedMap(), byPart.toList(), topGenres(listens, genres),
    )
}

/** A maior quantidade de dias seguidos. */
internal fun longestRun(days: Collection<LocalDate>): Int {
    var best = 0
    var run = 0
    var previous: LocalDate? = null
    for (day in days.sorted()) {
        run = if (previous?.plusDays(1) == day) run + 1 else 1
        best = maxOf(best, run)
        previous = day
    }
    return best
}

internal fun topArtists(listens: List<Listen>): List<TopArtist> =
    listens.filter { it.artist.isNotBlank() }.groupBy { it.artist.lowercase() }.values.map { same ->
        TopArtist(same.last().artist, same.firstNotNullOfOrNull { it.artworkPath }, same.size, same.sumOf { it.listenedMs })
    }.sortedWith(compareByDescending<TopArtist> { it.plays }.thenByDescending { it.listenedMs })

internal fun topGenres(listens: List<Listen>, genres: Map<String, String>): List<TopGenre> =
    listens.filter { it.fileKey in genres }.groupBy { genres.getValue(it.fileKey) }.map { (name, same) ->
        val covers = same.filter { it.artworkPath != null }.groupingBy { it.artworkPath }.eachCount()
        TopGenre(name, covers.maxByOrNull { it.value }?.key, same.size, same.sumOf { it.listenedMs })
    }.sortedWith(compareByDescending<TopGenre> { it.plays }.thenByDescending { it.listenedMs })
