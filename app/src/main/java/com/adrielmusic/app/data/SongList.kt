package com.adrielmusic.app.data

import androidx.core.text.HtmlCompat
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import java.text.Normalizer
import kotlin.math.abs

/** Uma linha de uma lista importada. [songId] fica nulo enquanto a música não estiver na biblioteca. */
@Entity(
    tableName = "list_entries",
    primaryKeys = ["playlistId", "position"],
    foreignKeys = [
        ForeignKey(Playlist::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Song::class, ["id"], ["songId"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [Index("songId")],
)
data class ListEntry(
    val playlistId: Long, val position: Int, val title: String, val artist: String, val durationMs: Long, val songId: Long? = null,
    val spotifyId: String? = null,
    /** Trecho oficial de 30 segundos, quando a lista veio do Spotify. */
    val previewUrl: String? = null,
)

data class ListedSong(
    val title: String, val artist: String, val durationMs: Long = 0, val spotifyId: String? = null, val previewUrl: String? = null,
)

class SongList(
    val name: String, val songs: List<ListedSong>, val coverUrl: String? = null,
    /** A origem não mostrou a lista inteira. */
    val partial: Boolean = false,
)

/**
 * Lê uma lista de músicas: página com tabela (colunas Música e Artista), planilha CSV com esses
 * mesmos títulos, ou texto com "Artista - Música" em cada linha.
 */
fun parseSongList(text: String, fileName: String): SongList {
    val isHtml = Regex("<(html|table|tr)\\b", RegexOption.IGNORE_CASE).containsMatchIn(text)
    val rows = if (isHtml) htmlRows(text) else csvRows(text)
    val songs = songsFromTable(rows) ?: if (isHtml) emptyList() else songsFromLines(text)
    val title = if (isHtml) Regex("<title>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(text)?.groupValues?.get(1)?.let(::plain) else null
    val name = (title?.takeIf(String::isNotBlank) ?: fileName.substringBeforeLast('.').replace('_', ' ')).split(" - ").first().trim()
    return SongList(name.take(60).ifBlank { "Lista importada" }, songs.take(MAX_LIST))
}

private const val MAX_LIST = 5_000

private fun plain(html: String) =
    HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().replace(Regex("\\s+"), " ").trim()

/** Aceita também tabelas sem as marcas de fechamento, que são opcionais no HTML. */
private fun htmlRows(html: String): List<List<String>> = Regex("<tr\\b[^>]*>", RegexOption.IGNORE_CASE).split(html).drop(1).map { row ->
    val content = row.split(Regex("</(?:tr|table)>", RegexOption.IGNORE_CASE), limit = 2).first()
    Regex("<t[dh]\\b[^>]*>", RegexOption.IGNORE_CASE).split(content).drop(1).map(::plain)
}

private fun csvRows(text: String): List<List<String>> {
    val lines = text.removePrefix("\uFEFF").lines().filter(String::isNotBlank)
    val separator = lines.firstOrNull()?.let { first -> listOf('\t', ';', ',').maxBy { c -> first.count { it == c } } } ?: return emptyList()
    return lines.map { line ->
        val cells = mutableListOf(StringBuilder())
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i++]
            when {
                // Aspas dobradas dentro de um campo valem uma.
                c == '"' && quoted && line.getOrNull(i) == '"' -> { cells.last().append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == separator && !quoted -> cells += StringBuilder()
                else -> cells.last().append(c)
            }
        }
        cells.map { it.toString().trim() }
    }
}

private fun songsFromTable(rows: List<List<String>>): List<ListedSong>? {
    fun column(header: List<String>, vararg names: String) = header.indexOfFirst { comparable(it) in names }
    val start = rows.indexOfFirst { column(it, "musica", "titulo", "title", "track", "track name", "song", "faixa", "nome da faixa") >= 0 }
    if (start < 0) return null
    val header = rows[start]
    val title = column(header, "musica", "titulo", "title", "track", "track name", "song", "faixa", "nome da faixa")
    val artist = column(header, "artista", "artist", "artistas", "artists", "artist name s", "artist name", "nome do artista")
    val duration = column(header, "duracao", "duration", "tempo", "time")
    // As planilhas exportadas do Spotify trazem a duração em milissegundos.
    val millis = column(header, "duration ms", "track duration ms", "duracao ms", "duracao da faixa ms")
    val uri = column(header, "track uri", "spotify uri", "spotify id", "uri da faixa")
    return rows.drop(start + 1).mapNotNull { row ->
        val name = row.getOrNull(title).orEmpty()
        if (name.isBlank()) null else ListedSong(
            name, row.getOrNull(artist).orEmpty(),
            row.getOrNull(millis)?.trim()?.toLongOrNull() ?: parseTime(row.getOrNull(duration).orEmpty()),
            row.getOrNull(uri)?.trim()?.substringAfterLast(':')?.takeIf { it.matches(Regex("[A-Za-z0-9]{22}")) },
        )
    }
}

private fun songsFromLines(text: String): List<ListedSong> = text.lines().mapNotNull { line ->
    val parts = line.trim().replace(Regex("^\\d+[.)]\\s+"), "").split(Regex("\\s+[-–—]\\s+"), limit = 2)
    if (parts.size == 2 && parts.all(String::isNotBlank)) ListedSong(parts[1].trim(), parts[0].trim()) else null
}

/** "3:45" ou "1:02:03" em milissegundos; 0 quando não é um tempo. */
internal fun parseTime(text: String): Long {
    val parts = text.trim().split(':').map { it.toLongOrNull() ?: return 0 }
    return if (parts.size in 2..3) parts.fold(0L) { total, n -> total * 60 + n } * 1000 else 0
}

// ---- Comparação com a biblioteca ----------------------------------------------------------------

/** Só letras e números, sem acentos: "What I’ve Done" e "what ive done" ficam iguais. */
internal fun comparable(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).lowercase()
    .replace(Regex("[\\p{Mn}'’`´]"), "").replace("&", " and ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

private val versions = listOf(
    "ao vivo", "live", "remix", "acoustic", "acustico", "acustica", "instrumental", "karaoke", "cover", "demo", "sped up", "slowed", "nightcore", "mix",
)

/** Título sem enfeites ("(Official Video)", "feat. ...") e, à parte, a versão: ao vivo não vale como a de estúdio. */
internal class TitleKey(title: String) {
    /** O título como se escreve, só sem os enfeites. */
    val display: String
    val name: String
    val version: Set<String>

    init {
        val short = title.replace(Regex("[(\\[][^()\\[\\]]*[)\\]]"), " ")
            .replace(Regex("\\s[-–—]\\s.*\\b(remaster(ed)?|edit|version|versão|mono|stereo|live|ao vivo|remix|mix|acoustic|acústic[ao])\\b.*", RegexOption.IGNORE_CASE), " ")
            .replace(Regex("\\s(feat|ft|featuring)\\b.*", RegexOption.IGNORE_CASE), " ")
        display = short.replace(Regex("\\s+"), " ").trim().ifEmpty { title }
        name = comparable(short).ifBlank { comparable(title) }
        val extra = " " + comparable(title).removePrefix(name) + " "
        version = versions.filterTo(HashSet()) { " $it " in extra }
            .mapTo(HashSet()) { if (it == "ao vivo") "live" else if (it.startsWith("acust")) "acoustic" else if (it == "mix") "remix" else it }
    }
}

/** Procura músicas da lista na biblioteca. Na dúvida, prefere não achar a trocar por outra. */
class SongMatcher(songs: List<Song>) {
    private class Candidate(val song: Song, val artist: String, val version: Set<String>)

    private val byTitle: Map<String, List<Candidate>> = buildMap<String, MutableList<Candidate>> {
        fun add(song: Song, title: String, artist: String) {
            val key = TitleKey(title)
            getOrPut(key.name) { mutableListOf() } += Candidate(song, comparable(artist), key.version)
        }
        songs.forEach { song ->
            add(song, song.title, song.artist)
            // Arquivos sem as informações separadas costumam se chamar "Artista - Música".
            val parts = song.title.split(Regex("\\s+[-–—]\\s+"), limit = 2)
            if (parts.size == 2) {
                add(song, parts[1], parts[0])
                add(song, parts[0], parts[1])
            }
        }
    }

    fun find(title: String, artist: String, durationMs: Long): Song? {
        val key = TitleKey(title)
        val wanted = comparable(artist)
        return byTitle[key.name].orEmpty().mapNotNull { c ->
            val gap = if (durationMs > 0 && c.song.durationMs > 0) abs(durationMs - c.song.durationMs) else null
            val fits = when {
                c.version != key.version -> false
                sameArtist(wanted, c.artist) -> gap == null || gap <= 45_000
                // Sem artista de um dos lados, só o tempo quase igual confirma.
                wanted.isEmpty() || c.artist.isEmpty() -> gap != null && gap <= 4_000
                else -> false
            }
            if (fits) c.song to (gap ?: 45_000L) else null
        }.minByOrNull { it.second }?.first
    }
}

/** "Elton John, Dua Lipa" e "Dua Lipa & Elton John" valem; "Queen" e "Queensrÿche" não. */
internal fun sameArtist(a: String, b: String) = a.isNotEmpty() && b.isNotEmpty() && (" $a " in " $b " || " $b " in " $a " ||
    a.split(' ').filter { it != "and" }.toSet().let { x -> val y = b.split(' ').filter { it != "and" }.toSet(); x == y || (x.size > 1 && y.size > 1 && (y.containsAll(x) || x.containsAll(y))) })
