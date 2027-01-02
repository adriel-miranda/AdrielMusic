package com.adrielmusic.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.random.Random

/** Uma playlist que o app monta sozinho, só com o que está na biblioteca e no histórico. */
data class Mix(val id: String, val name: String, val detail: String, val songs: List<Song>) {
    val artworkPath get() = songs.firstNotNullOfOrNull { it.artworkPath }
}

private const val FEW = 5
private const val MANY = 50
private const val FORGOTTEN_DAYS = 60L
private const val SAME_ARTIST = 8

/** "nu metal", mas "MPB" e "K-pop" como são. */
private fun String.inSentence() = if (length > 1 && this[1].isLowerCase()) replaceFirstChar { it.lowercase() } else this

/** Os mixes do dia: os mesmos até a meia-noite, para a lista não mudar enquanto toca. Só aparecem os que têm músicas suficientes. */
fun mixes(songs: List<Song>, listens: List<Listen>, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<Mix> {
    val byKey = songs.associateBy { it.fileKey }
    fun start(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val before = listens.filter { it.startedAt < start(today) }
    val known = before.filter { it.fileKey in byKey }
    val plays = known.groupingBy { it.fileKey }.eachCount()
    val lately = known.filter { it.startedAt >= start(today.minusDays(90)) }.groupingBy { it.fileKey }.eachCount()
    fun random(id: String) = Random(today.toEpochDay() * 31 + id.hashCode())

    /** As mais ouvidas e as favoritas têm mais chance, mas todas podem entrar. */
    fun pick(id: String, from: List<Song>): List<Song> {
        val dice = random(id)
        return from.sortedBy { it.id }.map { it to dice.nextDouble() * (2 + minOf(lately[it.fileKey] ?: 0, 10) + if (it.isFavorite) 3 else 0) }
            .sortedByDescending { it.second }.take(MANY).map { it.first }.shuffled(dice)
    }

    return buildList {
        val month = today.withDayOfMonth(1)
        val top = listens.filter { it.startedAt >= start(month) }.groupBy { it.fileKey }
            .entries.sortedWith(compareByDescending<Map.Entry<String, List<Listen>>> { it.value.size }.thenByDescending { it.value.sumOf(Listen::listenedMs) })
            .mapNotNull { byKey[it.key] }.take(MANY)
        add(Mix("mes", "Mais ouvidas do mês", "O que você mais tocou em ${monthName(month)}", top))

        // Parte da música mais ouvida nas últimas duas semanas.
        known.filter { it.startedAt >= start(today.minusDays(14)) }.groupingBy { it.fileKey }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).firstNotNullOfOrNull { byKey[it.key] }
            ?.let { add(Mix("parecidas", "Parecidas com “${it.title}”", "Pelo gênero, artista, idioma e o que você ouve junto", similarTo(it, songs, before, random("parecidas")))) }

        songs.filter { it.genre.isNotEmpty() }.groupBy { it.genre }.entries.filter { it.value.size >= FEW }
            .sortedWith(compareByDescending<Map.Entry<String, List<Song>>> { e -> e.value.sumOf { lately[it.fileKey] ?: 0 } }.thenByDescending { it.value.size }.thenBy { it.key })
            .take(5).forEach { (genre, list) -> add(Mix("genero:$genre", "Mix ${genre.inSentence()}", "Com mais peso para as que você ouve", pick("genero:$genre", list))) }

        val tongues = songs.filter { it.language.isNotEmpty() }.groupBy { it.language }.entries.filter { it.value.size >= FEW }
        if (tongues.size > 1) {
            tongues.sortedWith(compareByDescending<Map.Entry<String, List<Song>>> { e -> e.value.sumOf { lately[it.fileKey] ?: 0 } }.thenByDescending { it.value.size }.thenBy { it.key })
                .take(3).forEach { (tag, list) ->
                    add(Mix("idioma:$tag", if (tag == INSTRUMENTAL) "Mix instrumental" else "Mix em ${languageName(tag).lowercase()}", "Com mais peso para as que você ouve", pick("idioma:$tag", list)))
                }
        }

        val long = start(today.minusDays(FORGOTTEN_DAYS))
        val forgotten = songs.filter { it.lastPlayedAt < long && it.addedAt < long }
            .sortedWith(compareByDescending<Song> { plays[it.fileKey] ?: 0 }.thenByDescending { it.isFavorite }.thenByDescending { it.lastPlayedAt }.thenBy { it.id })
        add(Mix("esquecidas", "Esquecidas há meses", "Faz dois meses ou mais que você não ouve", forgotten.take(MANY)))
    }.filter { it.songs.size >= FEW }
}

private fun monthName(day: LocalDate) = day.month.getDisplayName(java.time.format.TextStyle.FULL, Locale("pt", "BR"))

/**
 * As mais parecidas com [song], começando por ela: o gênero e o artista pesam mais, depois o que se ouve perto dela e o idioma.
 * Só o idioma igual não basta.
 */
fun similarTo(song: Song, songs: List<Song>, listens: List<Listen>, random: Random = Random(song.id), limit: Int = 40): List<Song> {
    val near = HashMap<String, Int>()
    val ordered = listens.sortedBy { it.startedAt }
    ordered.forEachIndexed { i, listen ->
        if (listen.fileKey != song.fileKey) return@forEachIndexed
        for (j in maxOf(0, i - 3)..minOf(ordered.lastIndex, i + 3)) {
            val other = ordered[j]
            if (other.fileKey != song.fileKey && kotlin.math.abs(other.startedAt - listen.startedAt) < 30 * 60_000) near.merge(other.fileKey, 1, Int::plus)
        }
    }
    val family = soundFamily(song.genre, song.title)
    val artist = comparable(song.artist)
    val scored = songs.filter { it.id != song.id }.mapNotNull { other ->
        val kin = when {
            song.genre.isNotEmpty() && other.genre == song.genre -> 5.0
            family != null && soundFamily(other.genre, other.title) == family -> 2.0
            else -> 0.0
        } + (if (sameArtist(artist, comparable(other.artist))) 3.0 else 0.0) + minOf(near[other.fileKey] ?: 0, 4) * 0.75
        if (kin == 0.0) return@mapNotNull null
        other to kin + (if (song.language.isNotEmpty() && other.language == song.language) 1.5 else 0.0) + random.nextDouble()
    }.sortedByDescending { it.second }
    val byArtist = HashMap<String, Int>()
    val (chosen, extra) = scored.map { it.first }.partition { byArtist.merge(it.artist.lowercase(), 1, Int::plus)!! <= SAME_ARTIST }
    return listOf(song) + (chosen + extra).take(limit - 1).shuffled(random)
}

/**
 * O que toca quando a fila acaba: parecidas com a última que ainda não estavam na fila e, se faltarem, outras da biblioteca, com
 * mais chance para as favoritas e as do mesmo idioma. Com a biblioteca toda na fila, voltam as que tocaram há mais tempo.
 */
fun continuation(last: Song, queue: List<Long>, songs: List<Song>, listens: List<Listen>, random: Random = Random.Default, count: Int = 20): List<Song> {
    val used = queue.toHashSet() + last.id
    var fresh = songs.filter { it.id !in used }
    if (fresh.isEmpty()) {
        val recent = queue.takeLast(songs.size / 2).toHashSet() + last.id
        fresh = songs.filter { it.id !in recent }
    }
    val alike = similarTo(last, fresh, listens, random, count + 1).drop(1)
    val chosen = alike.mapTo(HashSet()) { it.id }
    val others = fresh.filter { it.id !in chosen }.map { it to random.nextDouble() * ((if (it.isFavorite) 2 else 1) + if (last.language.isNotEmpty() && it.language == last.language) 2 else 0) }
    return alike + others.sortedByDescending { it.second }.take(count - alike.size).map { it.first }
}
