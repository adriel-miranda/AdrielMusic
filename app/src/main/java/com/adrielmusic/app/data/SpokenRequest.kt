package com.adrielmusic.app.data

/** O que tocar para um pedido falado, e por qual começar. */
data class SpokenAnswer(val name: String, val songs: List<Song>)

private val filler = "toque toca tocar coloque coloca colocar por favor play ouvir quero a o as os um uma musica musicas som cancao song songs the de do da dos das by from e and no na in on playlist lista mix artista banda cantor cantora genero album".split(" ").toSet()

/**
 * Entende "numb do linkin park", "favoritas", "playlist treino" ou "nu metal". A ordem vai do pedido mais exato ao mais vago.
 * Para uma música, as parecidas vêm em seguida. Vazio quando nada combina.
 */
fun answerRequest(text: String, songs: List<Song>, playlists: List<Pair<String, List<Song>>> = emptyList(), mixes: List<Mix> = emptyList(), listens: List<Listen> = emptyList()): SpokenAnswer? {
    val said = comparable(text).removeSuffix(" no adrielmusic").removeSuffix(" no adriel music").trim()
    val words = said.split(' ').filter { it.isNotEmpty() && it !in filler }.ifEmpty { said.split(' ').filter { it.isNotEmpty() } }
    if (words.isEmpty()) return null
    val core = words.joinToString(" ")
    fun matches(name: String) = comparable(name).let { it == said || it == core || it.split(' ').filter { w -> w !in filler }.joinToString(" ") == core }

    if (core in setOf("favoritas", "favoritos", "favorites", "curtidas")) {
        songs.filter { it.isFavorite }.sortedByDescending { it.favoritedAt }.let { if (it.isNotEmpty()) return SpokenAnswer("Favoritas", it) }
    }
    playlists.firstOrNull { matches(it.first) && it.second.isNotEmpty() }?.let { return SpokenAnswer(it.first, it.second) }
    mixes.firstOrNull { matches(it.name) }?.let { return SpokenAnswer(it.name, it.songs) }

    fun exact(song: Song) = TitleKey(song.title).name.let { it == said || it == core || it.split(' ').filter { w -> w !in filler }.joinToString(" ") == core }
    val byArtist = songs.filter { matches(it.artist) }.ifEmpty { songsWithArtist(songs, songs.firstOrNull { s -> s.artist.split(',', '&').any { matches(it) } }?.artist?.split(',', '&')?.firstOrNull { matches(it) }?.trim() ?: "\u0000") }
    if (byArtist.isNotEmpty() && songs.none(::exact)) return SpokenAnswer(byArtist[0].displayArtist, songsWithArtist(songs, byArtist[0].artist).ifEmpty { byArtist })

    val rank = compareByDescending<Song> { exact(it) }.thenByDescending { it.lastPlayedAt }
    val found = songs.filter { s -> comparable("${s.title} ${s.artist} ${s.album}").split(' ').let { own -> words.all { w -> own.any { it == w || w.length >= 4 && it.startsWith(w) } } } }.sortedWith(rank)
    val song = found.firstOrNull { s -> comparable(s.title).split(' ').any { it in words } }
    if (song != null) return SpokenAnswer(song.title, (listOf(song) + found.filter(::exact) + similarTo(song, songs, listens)).distinctBy { it.id })

    val genre = songs.filter { it.genre.isNotEmpty() && (matches(it.genre) || it.genre == knownGenre(core)) }
    if (genre.isNotEmpty()) return SpokenAnswer(genre[0].genre, genre)
    songs.filter { it.language.isNotEmpty() && matches(languageName(it.language)) }.let { if (it.isNotEmpty()) return SpokenAnswer(languageName(it[0].language), it) }
    return found.takeIf { it.isNotEmpty() }?.let { SpokenAnswer(it[0].displayAlbum, it) }
}
