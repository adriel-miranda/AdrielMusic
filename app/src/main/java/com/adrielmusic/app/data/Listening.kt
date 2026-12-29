package com.adrielmusic.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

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

/** O resumo de um mês ou de um ano. */
data class ListeningPeriod(
    val plays: Int, val listenedMs: Long, val days: Int, val songs: List<TopSong>, val artists: List<TopArtist>,
) {
    val minutes get() = listenedMs / 60_000
}

data class ListeningYear(val year: Int, val total: ListeningPeriod, val months: Map<YearMonth, ListeningPeriod>) {
    val bestMonth get() = months.maxByOrNull { it.value.listenedMs }?.key
}

/** Anos com alguma audição, do mais recente ao mais antigo. */
fun listeningYears(listens: List<Listen>, zone: ZoneId = ZoneId.systemDefault()): List<ListeningYear> {
    fun date(l: Listen): LocalDate = Instant.ofEpochMilli(l.startedAt).atZone(zone).toLocalDate()
    return listens.groupBy { date(it).year }.toSortedMap(reverseOrder()).map { (year, all) ->
        ListeningYear(
            year, summarize(all, ::date),
            all.groupBy { YearMonth.from(date(it)) }.toSortedMap(reverseOrder()).mapValues { summarize(it.value, ::date) },
        )
    }
}

private fun summarize(listens: List<Listen>, date: (Listen) -> LocalDate): ListeningPeriod {
    val songs = listens.groupBy { it.fileKey }.values.map { same ->
        val last = same.maxBy { it.startedAt }
        TopSong(last.fileKey, last.title, last.artist, last.artworkPath, same.size, same.sumOf { it.listenedMs })
    }.sortedWith(compareByDescending<TopSong> { it.plays }.thenByDescending { it.listenedMs })
    return ListeningPeriod(listens.size, listens.sumOf { it.listenedMs }, listens.map(date).distinct().size, songs, topArtists(listens))
}

internal fun topArtists(listens: List<Listen>): List<TopArtist> =
    listens.filter { it.artist.isNotBlank() }.groupBy { it.artist.lowercase() }.values.map { same ->
        TopArtist(same.last().artist, same.firstNotNullOfOrNull { it.artworkPath }, same.size, same.sumOf { it.listenedMs })
    }.sortedWith(compareByDescending<TopArtist> { it.plays }.thenByDescending { it.listenedMs })
