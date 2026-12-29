package com.adrielmusic.app.ui

import com.adrielmusic.app.data.Song
import com.adrielmusic.app.playback.Karaoke

/** O que o botão de preparo faz com esta música agora: título e explicação. */
fun Karaoke.describe(song: Song): Pair<String, String> {
    val mine = work.value.firstOrNull { it.songId == song.id }
    return when {
        mine != null -> (mine.progress?.let { "Preparando o karaokê: ${(it * 100).toInt()}%" } ?: "Karaokê na fila de preparo") to "Toque para cancelar"
        isReady(song) -> "Apagar karaokê preparado" to "Libera ${megabytes(size(song))} e volta à redução rápida da voz"
        else -> "Preparar karaokê" to "Separa melhor a voz com inteligência artificial, no próprio celular. Leva alguns minutos e ocupa cerca de ${megabytes(song.durationMs * Karaoke.BYTES_PER_SECOND / 1000)}"
    }
}

fun Karaoke.act(song: Song, say: (String) -> Unit) {
    when {
        work.value.any { it.songId == song.id } -> { cancel(song.id); say("Preparo cancelado.") }
        isReady(song) -> { delete(listOf(song.fileKey)); say("Karaokê apagado. A música continua na biblioteca.") }
        else -> { prepare(song, say); say("Preparando o karaokê. Deixe o app aberto até terminar.") }
    }
}

fun megabytes(bytes: Long) = "${(bytes / 1_000_000).coerceAtLeast(1)} MB"
