package com.adrielmusic.app.data

import kotlin.math.abs

/** Cópias da mesma gravação; a primeira é a sugestão de qual manter. */
fun findDuplicates(songs: List<Song>, missing: Set<Long> = emptySet()): List<List<Song>> {
    class Entry(val song: Song, val artist: String)

    val byTitle = songs.groupBy({ song ->
        val parts = song.title.split(" - ", limit = 2)
        val key = TitleKey(if (song.artist.isBlank() && parts.size == 2) parts[1] else song.title)
        key.name to key.version
    }) { song ->
        val parts = song.title.split(" - ", limit = 2)
        Entry(song, comparable(if (song.artist.isBlank() && parts.size == 2) parts[0] else song.artist))
    }
    // Na dúvida, não são iguais: sem artista de um dos lados, só a duração quase idêntica confirma.
    fun same(a: Entry, b: Entry): Boolean {
        val gap = abs(a.song.durationMs - b.song.durationMs)
        return if (a.artist.isEmpty() || b.artist.isEmpty()) gap <= 500 else sameArtist(a.artist, b.artist) && gap <= 3_000
    }
    return byTitle.values.filter { it.size > 1 }.flatMap { entries ->
        val groups = mutableListOf<MutableList<Entry>>()
        entries.forEach { e -> (groups.firstOrNull { g -> g.all { same(it, e) } } ?: mutableListOf<Entry>().also { groups += it }) += e }
        groups.filter { it.size > 1 }.map { group ->
            group.map { it.song }.sortedWith(
                compareBy<Song> { it.id in missing }.thenByDescending { it.isFavorite }.thenByDescending { it.artist.isNotBlank() }
                    .thenByDescending { it.artworkPath != null }.thenByDescending { it.fileSize }.thenBy { it.id },
            )
        }
    }.sortedBy { it.first().title.lowercase() }
}

/** O nome e o tamanho do arquivo fazem parte da chave: "nome.mp3|12345". */
val Song.fileName get() = fileKey.substringBeforeLast('|')
val Song.fileSize get() = fileKey.substringAfterLast('|').toLongOrNull() ?: 0
