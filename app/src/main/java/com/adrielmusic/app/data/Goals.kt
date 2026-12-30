package com.adrielmusic.app.data

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

data class Achievement(val group: String, val name: String, val detail: String, val value: Long, val target: Long) {
    val unlocked get() = value >= target
    val progress get() = (value / target.toFloat()).coerceIn(0f, 1f)
}

data class Goals(
    /** Dias seguidos até hoje; continua valendo se hoje ainda não teve música. */
    val streak: Int, val bestStreak: Int, val listenedToday: Boolean,
    val monthMinutes: Long, val weekMinutes: Long, val weekArtist: TopArtist?, val weekGenre: TopGenre?, val achievements: List<Achievement>, val listens: Int,
) {
    val unlocked = achievements.count { it.unlocked }
    /** A posição do personagem em [AVATAR_STAGES]. */
    val level = AVATAR_STAGES.indexOfLast { it.at <= unlocked }
}

/** Um estágio do personagem das conquistas, que evolui ao chegar a [at] conquistas. */
data class AvatarStage(val name: String, val at: Int)

/** Os desenhos, na mesma ordem, estão em assets/personagem.json. */
val AVATAR_STAGES = listOf(
    AvatarStage("Semente Sonora", 0), AvatarStage("Broto de Ritmo", 1), AvatarStage("Faísca Musical", 3), AvatarStage("Chama do Refrão", 6),
    AvatarStage("Guardião dos Acordes", 10), AvatarStage("Cavaleiro do Groove", 15), AvatarStage("Mestre da Harmonia", 21), AvatarStage("Titã do Som", 28),
    AvatarStage("Rei das Batidas", 36), AvatarStage("Imperador das Ondas", 44), AvatarStage("Divindade da Música", 50),
)

/** Calcula tudo a partir do histórico de audições; nada precisa ser guardado à parte. */
fun goals(listens: List<Listen>, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault(), genres: Map<String, String> = emptyMap()): Goals {
    val times = listens.map { LocalDateTime.ofInstant(Instant.ofEpochMilli(it.startedAt), zone) }
    val days = times.mapTo(sortedSetOf()) { it.toLocalDate() }
    val best = longestRun(days)
    var day = if (today in days) today else today.minusDays(1)
    var streak = 0
    while (day in days) { streak++; day = day.minusDays(1) }

    fun minutes(items: List<Listen>) = items.sumOf { it.listenedMs } / 60_000
    val dated = listens.zip(times)
    val month = dated.filter { YearMonth.from(it.second) == YearMonth.from(today) }.map { it.first }
    val week = dated.filter { it.second.toLocalDate().let { d -> d > today.minusDays(7) && d <= today } }.map { it.first }
    return Goals(streak, best, today in days, minutes(month), minutes(week), topArtists(week).firstOrNull(), topGenres(week, genres).firstOrNull(), achievements(dated, best, genres), listens.size)
}

private class Step(val name: String, val detail: String, val target: Long)

private fun <T, K> Iterable<T>.mostOf(key: (T) -> K): Int = groupingBy(key).eachCount().values.maxOrNull() ?: 0

/** As conquistas, por assunto e da mais fácil à mais difícil. As mesmas estão em listening.js, do Windows. */
private fun achievements(listens: List<Pair<Listen, LocalDateTime>>, best: Int, genreOf: Map<String, String>): List<Achievement> {
    val list = mutableListOf<Achievement>()
    fun group(title: String, value: Number, vararg steps: Step) = steps.forEach { list += Achievement(title, it.name, it.detail, value.toLong(), it.target) }
    fun <K> mostMinutes(key: (LocalDateTime) -> K) = listens.groupBy({ key(it.second) }, { it.first.listenedMs }).values.maxOfOrNull { it.sum() / 60_000 } ?: 0
    fun between(from: Int, to: Int) = listens.count { it.second.hour in from until to }
    fun artist(listen: Listen) = listen.artist.lowercase()

    val plays = listens.size
    val hours = listens.sumOf { it.first.listenedMs } / 3_600_000
    val dayMinutes = mostMinutes { it.toLocalDate() }
    val dayPlays = listens.mostOf { it.second.toLocalDate() }
    val daySong = listens.mostOf { it.second.toLocalDate() to it.first.fileKey }
    val weekMost = mostMinutes { Span.WEEK.start(it.toLocalDate()) }
    val monthMost = mostMinutes { YearMonth.from(it) }
    val songs = listens.distinctBy { it.first.fileKey }.size
    val named = listens.filter { it.first.artist.isNotBlank() }
    val artists = named.distinctBy { artist(it.first) }.size
    val favorite = listens.mostOf { it.first.fileKey }
    val idol = named.mostOf { artist(it.first) }
    val styled = listens.mapNotNull { genreOf[it.first.fileKey] }
    val genres = styled.distinct().size
    val style = styled.mostOf { it }
    val night = between(0, 5)
    val dawn = between(5, 9)
    val lunch = between(12, 14)
    val sunset = between(17, 19)
    val parts = listens.groupBy({ it.second.toLocalDate() }, { it.second.hour / 6 }).values.maxOfOrNull { it.distinct().size } ?: 0
    val weekends = listens.map { it.second.toLocalDate() }.filter { it.dayOfWeek >= DayOfWeek.SATURDAY }.distinctBy(Span.WEEK::start).size
    val months = listens.distinctBy { YearMonth.from(it.second) }.size

    group("Dias seguidos", best,
        Step("Pegando o ritmo", "Ouça 3 dias seguidos", 3),
        Step("No embalo", "Ouça 7 dias seguidos", 7),
        Step("Duas semanas no tom", "Ouça 14 dias seguidos", 14),
        Step("Todo santo dia", "Ouça 30 dias seguidos", 30),
        Step("Cem dias de som", "Ouça 100 dias seguidos", 100),
        Step("Um ano inteiro", "Ouça 365 dias seguidos", 365),
    )
    group("Vezes que você ouviu", plays,
        Step("Primeiro play", "Ouça a primeira música", 1),
        Step("Aquecendo", "Ouça 10 vezes", 10),
        Step("Cem plays", "Ouça 100 vezes", 100),
        Step("Quinhentos plays", "Ouça 500 vezes", 500),
        Step("Mil plays", "Ouça 1.000 vezes", 1_000),
        Step("Cinco mil plays", "Ouça 5.000 vezes", 5_000),
    )
    group("Horas de música", hours,
        Step("Primeira hora", "Some 1 hora de música", 1),
        Step("Dez horas", "Some 10 horas de música", 10),
        Step("Cinquenta horas", "Some 50 horas de música", 50),
        Step("Cem horas", "Some 100 horas de música", 100),
        Step("Quinhentas horas", "Some 500 horas de música", 500),
        Step("Mil horas", "Some 1.000 horas de música", 1_000),
    )
    group("Grandes dias", dayMinutes,
        Step("Hora do som", "Ouça 60 minutos em um só dia", 60),
        Step("Maratona", "Ouça 180 minutos em um só dia", 180),
        Step("Dia de festival", "Ouça 300 minutos em um só dia", 300),
    )
    group("Grandes dias", dayPlays, Step("Sem parar", "Ouça 50 vezes em um só dia", 50))
    group("Grandes dias", daySong, Step("Só mais uma vez", "Ouça a mesma música 5 vezes no mesmo dia", 5))
    group("Grandes dias", weekMost, Step("Semana cheia", "Ouça 600 minutos em uma semana, de segunda a domingo", 600))
    group("Grandes dias", monthMost, Step("Mês de ouro", "Ouça 2.000 minutos em um mês", 2_000))
    group("Descobertas", songs,
        Step("Primeiras descobertas", "Ouça 10 músicas diferentes", 10),
        Step("Explorador", "Ouça 50 músicas diferentes", 50),
        Step("Cem descobertas", "Ouça 100 músicas diferentes", 100),
        Step("Coleção viva", "Ouça 250 músicas diferentes", 250),
    )
    group("Descobertas", artists,
        Step("Boa companhia", "Ouça 5 artistas diferentes", 5),
        Step("Eclético", "Ouça 20 artistas diferentes", 20),
        Step("Palco aberto", "Ouça 50 artistas diferentes", 50),
        Step("Cem vozes", "Ouça 100 artistas diferentes", 100),
    )
    group("Descobertas", genres,
        Step("De tudo um pouco", "Ouça 5 gêneros diferentes", 5),
        Step("Sem fronteiras", "Ouça 10 gêneros diferentes", 10),
    )
    group("Do coração", favorite,
        Step("Queridinha", "Ouça a mesma música 10 vezes", 10),
        Step("No repeat", "Ouça a mesma música 25 vezes", 25),
        Step("Fã de verdade", "Ouça a mesma música 50 vezes", 50),
        Step("Hino pessoal", "Ouça a mesma música 100 vezes", 100),
    )
    group("Do coração", idol,
        Step("Fã-clube", "Ouça o mesmo artista 50 vezes", 50),
        Step("Primeira fila", "Ouça o mesmo artista 200 vezes", 200),
    )
    group("Do coração", style,
        Step("Meu estilo", "Ouça o mesmo gênero 100 vezes", 100),
        Step("Sangue musical", "Ouça o mesmo gênero 500 vezes", 500),
    )
    group("A qualquer hora", night, Step("Coruja", "Ouça 10 vezes entre meia-noite e 5 da manhã", 10))
    group("A qualquer hora", dawn, Step("Bom dia com música", "Ouça 25 vezes entre 5 e 9 da manhã", 25))
    group("A qualquer hora", lunch, Step("Trilha do almoço", "Ouça 25 vezes entre meio-dia e 14h", 25))
    group("A qualquer hora", sunset, Step("Pôr do sol", "Ouça 25 vezes entre 17h e 19h", 25))
    group("A qualquer hora", parts, Step("Dia completo", "Ouça de madrugada, de manhã, à tarde e à noite no mesmo dia", 4))
    group("A qualquer hora", weekends, Step("Fim de semana animado", "Ouça em 10 fins de semana diferentes", 10))
    group("A qualquer hora", months, Step("Doze meses de som", "Ouça em 12 meses diferentes", 12))
    return list
}
