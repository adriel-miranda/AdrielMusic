package com.adrielmusic.app.data

import kotlin.math.abs

/** O que identifica uma gravação: o título sem enfeites, a versão (ao vivo, remix), o artista e a duração. */
internal class Recording(title: String, artist: String, private val durationMs: Long) {
    val key: Pair<String, Set<String>>
    private val artist: String

    init {
        val parts = title.split(" - ", limit = 2)
        val split = artist.isBlank() && parts.size == 2
        key = TitleKey(if (split) parts[1] else title).let { it.name to it.version }
        this.artist = comparable(if (split) parts[0] else artist)
    }

    /** Na dúvida, não são iguais: sem artista de um dos lados, só a duração quase idêntica confirma. */
    fun isSame(other: Recording): Boolean {
        val gap = abs(durationMs - other.durationMs)
        return key == other.key && if (artist.isEmpty() || other.artist.isEmpty()) gap <= 500 else sameArtist(artist, other.artist) && gap <= 3_000
    }
}

internal val Song.recording get() = Recording(title, artist, durationMs)

/** Cópias da mesma gravação; a primeira é a sugestão de qual manter. */
fun findDuplicates(songs: List<Song>, missing: Set<Long> = emptySet()): List<List<Song>> {
    class Entry(val song: Song, val recording: Recording)

    val byTitle = songs.map { Entry(it, it.recording) }.groupBy { it.recording.key }
    return byTitle.values.filter { it.size > 1 }.flatMap { entries ->
        val groups = mutableListOf<MutableList<Entry>>()
        entries.forEach { e -> (groups.firstOrNull { g -> g.all { it.recording.isSame(e.recording) } } ?: mutableListOf<Entry>().also { groups += it }) += e }
        groups.filter { it.size > 1 }.map { group ->
            group.map { it.song }.sortedWith(
                compareBy<Song> { it.id in missing }.thenByDescending { it.isFavorite }.thenByDescending { it.artist.isNotBlank() }
                    .thenByDescending { it.artworkPath != null }.thenByDescending { it.fileSize }.thenBy { it.id },
            )
        }
    }.sortedBy { it.first().title.lowercase() }
}

/** O que o app encontra sobre quem canta, pelo nome que está em uma cópia. */
data class ArtistFound(val photo: Boolean, val biography: Boolean) {
    val points get() = (if (photo) 1 else 0) + (if (biography) 1 else 0)
}

/** A cópia sugerida: a que mostra a foto e a biografia do artista. Entre iguais, vale a ordem de [findDuplicates]. */
fun suggestedCopy(group: List<Song>, missing: Set<Long>, found: Map<String, ArtistFound>): Song =
    group.filter { it.id !in missing }.ifEmpty { group }.maxBy { found[it.artist]?.points ?: 0 }

/** O nome e o tamanho do arquivo fazem parte da chave: "nome.mp3|12345". */
val Song.fileName get() = fileKey.substringBeforeLast('|')
val Song.fileSize get() = fileKey.substringAfterLast('|').toLongOrNull() ?: 0
