package com.adrielmusic.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

data class Achievement(val name: String, val detail: String, val value: Long, val target: Long) {
    val unlocked get() = value >= target
    val progress get() = (value / target.toFloat()).coerceIn(0f, 1f)
}

data class Goals(
    /** Dias seguidos até hoje; continua valendo se hoje ainda não teve música. */
    val streak: Int, val bestStreak: Int, val listenedToday: Boolean,
    val monthMinutes: Long, val weekMinutes: Long, val weekArtist: TopArtist?, val achievements: List<Achievement>, val listens: Int,
)

/** Calcula tudo a partir do histórico de audições; nada precisa ser guardado à parte. */
fun goals(listens: List<Listen>, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): Goals {
    val times = listens.map { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.startedAt), zone) }
    val days = times.mapTo(sortedSetOf()) { it.toLocalDate() }
    var best = 0
    var run = 0
    var previous: LocalDate? = null
    for (day in days) {
        run = if (previous?.plusDays(1) == day) run + 1 else 1
        best = maxOf(best, run)
        previous = day
    }
    var day = if (today in days) today else today.minusDays(1)
    var streak = 0
    while (day in days) { streak++; day = day.minusDays(1) }

    fun minutes(items: List<Listen>) = items.sumOf { it.listenedMs } / 60_000
    val dated = listens.zip(times)
    val month = dated.filter { YearMonth.from(it.second) == YearMonth.from(today) }.map { it.first }
    val week = dated.filter { it.second.toLocalDate().let { d -> d > today.minusDays(7) && d <= today } }.map { it.first }
    val songs = listens.groupingBy { it.fileKey }.eachCount()
    val artists = listens.filter { it.artist.isNotBlank() }.distinctBy { it.artist.lowercase() }.size
    val bestDay = dated.groupBy({ it.second.toLocalDate() }, { it.first }).values.maxOfOrNull(::minutes) ?: 0
    return Goals(
        streak, best, today in days, minutes(month), minutes(week), topArtists(week).firstOrNull(),
        listOf(
            Achievement("Primeiro play", "Ouça a primeira música", listens.size.toLong(), 1),
            Achievement("No embalo", "Ouça 7 dias seguidos", best.toLong(), 7),
            Achievement("Todo santo dia", "Ouça 30 dias seguidos", best.toLong(), 30),
            Achievement("Maratona", "Ouça 180 minutos em um só dia", bestDay, 180),
            Achievement("Cem plays", "Ouça 100 vezes", listens.size.toLong(), 100),
            Achievement("Mil plays", "Ouça 1.000 vezes", listens.size.toLong(), 1_000),
            Achievement("Cem horas", "Some 100 horas de música", listens.sumOf { it.listenedMs } / 3_600_000, 100),
            Achievement("Explorador", "Ouça 50 músicas diferentes", songs.size.toLong(), 50),
            Achievement("Eclético", "Ouça 20 artistas diferentes", artists.toLong(), 20),
            Achievement("Fã de verdade", "Ouça a mesma música 50 vezes", (songs.values.maxOrNull() ?: 0).toLong(), 50),
            Achievement("Coruja", "Ouça 10 vezes entre meia-noite e 5 da manhã", times.count { it.hour < 5 }.toLong(), 10),
        ),
        listens.size,
    )
}
