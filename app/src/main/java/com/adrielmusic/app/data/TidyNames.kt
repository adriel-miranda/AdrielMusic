package com.adrielmusic.app.data

import com.adrielmusic.app.online.OfficialName
import com.adrielmusic.app.online.OfficialNames
import java.io.IOException

/** Como a música pode passar a se chamar. [coverUrl] é nula quando a capa fica como está. */
data class TidySuggestion(val song: Song, val title: String, val artist: String, val album: String, val coverUrl: String?) {
    val renames get() = title != song.title || artist != song.artist
}

/** O que os canais de vídeo acrescentam ao nome. "Ao vivo", "remix" e "feat." dizem qual é a gravação e ficam. */
private const val CLUTTER =
    """official|oficial|ofc|v[ií]deo\s?clip[e]?|v[ií]deo|clip[e]?|lyrics?|letra|legendad[oa]|tradu[cç][aã]o|traduzid[oa]|visuali[sz]er|[aá]udio|\bm/?v\b|\bhd\b|\bhq\b|\b4k\b|\b1080p\b|\b720p\b|full\s?hd|download|baixar|\bmp3\b"""
private val clutter = Regex("""(?:\b|^)(?:$CLUTTER)(?:\b|$)""", RegexOption.IGNORE_CASE)
private val brackets = Regex("""\s*[(\[【「][^()\[\]【】「」]*[)\]】」]""")
private val tail = Regex("""(?:[\s|•·,–—-]+(?:$CLUTTER|hd|music|m[uú]sica|com|with|e|and|&))+\s*$""", RegexOption.IGNORE_CASE)
private val separator = Regex("""\s+[-–—]\s+|\s*[|｜]\s*""")
private val channel = Regex("""\s*(?:-\s*topic|vevo|\b(?:official|oficial|ofc)(?:\s+(?:channel|canal|music))?|\bcanal)\s*$""", RegexOption.IGNORE_CASE)
private val recordings = Regex("""\b(?:ao vivo|live|remix|ac[uú]stic[oa]|acoustic|feat|ft|cover|vers[aã]o|version|instrumental|demo)\b""", RegexOption.IGNORE_CASE)

internal fun cleanArtist(artist: String) = artist.replace(channel, "").trim().ifEmpty { artist }

/** Se o nome tem jeito de vídeo, ou falta alguma coisa nele. */
fun Song.looksMessy(): Boolean =
    clutter.containsMatchIn(title) || artist.isBlank() || cleanArtist(artist) != artist || separator.split(title).filter { it.isNotBlank() }.let { parts ->
        parts.size > 1 && parts.any { sameArtist(comparable(it), comparable(artist)) }
    } || '_' in title || Regex("""\.(mp3|m4a|opus|ogg|flac|wav|webm)$""", RegexOption.IGNORE_CASE).containsMatchIn(title)

/** "Clipe Oficial" ou "- Letra" no fim são enfeites; "Dirty Video" e "I Love Music" podem ser o nome. */
private fun isNoise(end: String): Boolean {
    val words = comparable(end).split(' ')
    return clutter.containsMatchIn(end) && (words.size > 1 || end.any { it in "|•·–—-" } || words[0] in setOf("official", "oficial", "ofc", "lyrics", "legendado", "legendada", "visualizer", "hd", "hq", "4k"))
}

/** Arruma só com o que está escrito, sem internet: tira os enfeites e separa "Artista - Música". */
fun cleanName(song: Song): OfficialNameGuess {
    var title = song.title.replace('_', ' ').replace(Regex("""\.(mp3|m4a|opus|ogg|flac|wav|webm)$""", RegexOption.IGNORE_CASE), "")
    title = brackets.replace(title) { if (clutter.containsMatchIn(it.value) && !recordings.containsMatchIn(it.value)) "" else it.value }
    title = tail.replace(title) { if (isNoise(it.value)) "" else it.value }
    var artist = cleanArtist(song.artist)
    val parts = separator.split(title).map(String::trim).filter { it.isNotEmpty() && (!clutter.containsMatchIn(it) || recordings.containsMatchIn(it)) }
    if (parts.size > 1) {
        val own = comparable(artist)
        val singer = if (own.isEmpty()) 0 else parts.indexOfFirst { sameArtist(comparable(it), own) }
        // Com outro nome no lugar do artista, só a internet sabe se a primeira parte é quem canta.
        if (singer >= 0) {
            if (own.isEmpty()) artist = parts[singer]
            title = parts.filterIndexed { i, _ -> i != singer }.joinToString(" - ")
        }
    }
    title = title.replace(Regex("\\s+"), " ").trim().trim('-', '–', '—', '|', '"', '“', '”').trim()
    return OfficialNameGuess(title.ifEmpty { song.title }, artist)
}

data class OfficialNameGuess(val title: String, val artist: String)

/** Diz como arrumar cada música. Só o título e o artista são enviados, à Deezer. */
internal class TidyNames(private val names: suspend (title: String, artist: String, durationMs: Long) -> List<OfficialName> = OfficialNames()::of) {
    fun needs(song: Song) = song.looksMessy() || song.artworkPath == null

    /** Nulo quando não há o que mudar. Lança [IOException] sem internet, e aí [offline] ainda arruma uma parte. */
    suspend fun suggest(song: Song): TidySuggestion? {
        val guess = cleanName(song)
        val messy = song.looksMessy()
        val split = separator.split(guess.title).map(String::trim).filter(String::isNotEmpty)
        // O canal pode não ser quem canta: "Canal das Letras" com o título "Artista - Música".
        val tries = listOf(guess) + (if (split.size == 2) listOf(OfficialNameGuess(split[1], split[0]), OfficialNameGuess(split[0], split[1])) else emptyList())
        val version = TitleKey(song.title).version
        val found = tries.firstNotNullOfOrNull { asked ->
            names(asked.title, asked.artist, song.durationMs).firstOrNull { TitleKey(it.title).version == version }
        } ?: return if (messy) offline(song) else null
        // O que já está certo continua como a pessoa o vê: "Coldplay, BTS" não vira só "Coldplay".
        val keepArtist = guess.artist.isNotBlank() && guess.artist == song.artist && sameArtist(comparable(song.artist), comparable(found.artist))
        val keepTitle = !messy || TitleKey(found.title).name == TitleKey(guess.title).name && guess.title == song.title
        val title = if (keepTitle) song.title else found.title
        val artist = if (!messy || keepArtist) song.artist else found.artist
        // A capa de um vídeo é a miniatura dele; a de quem já tinha o nome certo fica.
        val newCover = song.artworkPath == null || title != song.title || artist != song.artist
        return TidySuggestion(song, title, artist, song.album.ifBlank { found.album }, found.coverUrl.takeIf { newCover && it.startsWith("https://") }).takeIf { it.renames || it.coverUrl != null }
    }

    fun offline(song: Song): TidySuggestion? = cleanName(song).let { TidySuggestion(song, it.title, it.artist, song.album, null) }.takeIf { it.renames }
}
