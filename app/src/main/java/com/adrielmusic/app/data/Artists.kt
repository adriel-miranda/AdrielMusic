package com.adrielmusic.app.data

/** O que anuncia um convidado ou outro artista: "Linkin Park feat. Jay-Z", "Lia, Rui". */
private const val GUEST = """\s*[,;/]\s*|\s*\(?\s*\b(?:feat|ft|featuring|part)\b\.?\s*"""
/** O que também pode fazer parte do nome de uma dupla: "Lia & Caetê". */
private const val PAIR = """\s*[&+]\s*|\s+(?:e|x|com|with|vs\.?)\s+"""
private val guest = Regex(GUEST, RegexOption.IGNORE_CASE)

/** Todas as músicas em que o artista aparece, sozinho ou com outros. */
fun songsWithArtist(songs: List<Song>, name: String): List<Song> {
    if (name.isBlank()) return songs.filter { it.artist.isBlank() }
    val named = Regex("(?:^|$GUEST|$PAIR)${Regex.escape(name)}(?:$|\\)|$GUEST|$PAIR)", RegexOption.IGNORE_CASE)
    return songs.filter { it.artist.equals(name, ignoreCase = true) || (it.artist.contains(name, ignoreCase = true) && named.containsMatchIn(it.artist)) }
}

/**
 * O artista principal: "Linkin Park" em "Linkin Park feat. Jay-Z". Só vale se ele existe sozinho na
 * biblioteca, para "Tyler, The Creator" continuar sendo um nome só.
 */
fun mainArtist(artist: String, exists: (String) -> Boolean): String =
    guest.findAll(artist).map { artist.substring(0, it.range.first) }.firstOrNull { it.isNotBlank() && exists(it) } ?: artist

private val pair = Regex(PAIR, RegexOption.IGNORE_CASE)

/** Os nomes com que procurar um artista, em ordem: "Gotye, Kimbra" e "Gotye"; "Lia & Caetê" e "Lia". */
fun searchNames(artist: String): List<String> {
    fun String.before(sign: Regex) = sign.find(this)?.let { substring(0, it.range.first).trim() }.orEmpty()
    val first = artist.before(guest).ifEmpty { artist }
    return listOf(artist, first, first.before(pair)).filter { it.isNotBlank() }.distinct()
}
