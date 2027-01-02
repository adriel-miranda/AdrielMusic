package com.adrielmusic.app.data

import kotlin.math.abs
import kotlin.random.Random

/** [target] diz, para cada momento do treino (de 0 a 1), o quanto a música deve ser agitada perto das outras da biblioteca. */
enum class Pace(val label: String, val detail: String, val target: (Float) -> Float) {
    LIGHT("Leve", "As mais calmas: caminhada e alongamento", { 0.17f }),
    MEDIUM("Médio", "As do meio: musculação e bicicleta", { 0.5f }),
    STRONG("Forte", "As mais agitadas: corrida e treino intenso", { 0.85f }),
    RISING("Crescente", "Começa calmo, acelera e desacelera no fim", { t -> if (t < 0.7f) 0.1f + t / 0.7f * 0.85f else 0.95f - (t - 0.7f) / 0.3f * 0.75f }),
}

/** Com menos do que isto já medido, as escolhas ficariam pobres. */
const val WORKOUT_MIN = 10

private val FITS = 45_000L..12 * 60_000L

private fun measured(songs: List<Song>, rhythms: Map<String, Rhythm>) = songs.filter { it.playMs in FITS && (rhythms[it.fileKey]?.energy ?: 0f) > 0.005f }

fun readyForWorkout(songs: List<Song>, rhythms: Map<String, Rhythm>) = measured(songs, rhythms).size

/** Uma fila que dura perto de [minutes], com as favoritas e as mais ouvidas aparecendo mais. Cada sorteio dá outra. */
fun workout(songs: List<Song>, rhythms: Map<String, Rhythm>, pace: Pace, minutes: Int, plays: Map<String, Int> = emptyMap(), random: Random = Random.Default): List<Song> {
    val calmFirst = measured(songs, rhythms).sortedWith(compareBy({ rhythms.getValue(it.fileKey).energy }, { it.id }))
    if (calmFirst.size < WORKOUT_MIN) return emptyList()
    val rank = calmFirst.withIndex().associate { (i, song) -> song.id to i / (calmFirst.size - 1f) }
    val left = calmFirst.toMutableList()
    val total = minutes * 60_000L
    val out = ArrayList<Song>()
    var time = 0L
    while (left.isNotEmpty() && time < total) {
        val target = pace.target((time.toFloat() / total).coerceIn(0f, 1f))
        val lately = out.takeLast(2).map { it.artist.lowercase() }
        // Entre as mais próximas do ritmo pedido, sorteia.
        val near = left.sortedBy { abs(rank.getValue(it.id) - target) }.take(maxOf(6, calmFirst.size / 5))
        val best = near.maxBy { song ->
            val liked = 3 + minOf(plays[song.fileKey] ?: 0, 10) * 0.3 + if (song.isFavorite) 2 else 0
            random.nextDouble() * liked * (if (song.artist.isNotBlank() && song.artist.lowercase() in lately) 0.2 else 1.0)
        }
        // A última só entra se aproximar do tempo pedido.
        if (out.isNotEmpty() && time + best.playMs - total > total - time) break
        out += best
        left -= best
        time += best.playMs
    }
    return out
}
