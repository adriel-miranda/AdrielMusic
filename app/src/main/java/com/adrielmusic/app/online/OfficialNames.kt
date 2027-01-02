package com.adrielmusic.app.online

import android.net.Uri
import com.adrielmusic.app.data.TitleKey
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.sameArtist
import com.adrielmusic.app.data.searchNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import kotlin.math.abs

/** Como a música se chama nas lojas, que é como os acervos de letras a guardam. */
data class OfficialName(val title: String, val artist: String, val album: String = "", val coverUrl: String = "")

/**
 * Arquivos baixados de vídeos trazem nomes como "Rap do Gojo (Jujutsu Kaisen) | Mundo Infinito". A Deezer diz como a
 * música se chama de verdade. Só o título e o artista são enviados.
 */
internal class OfficialNames(private val get: (String) -> String = ::deezerAnswer) {
    /** Os nomes mais prováveis primeiro; vazio quando nenhum parece ser a mesma gravação. Lança [IOException] sem resposta. */
    suspend fun of(title: String, artist: String, durationMs: Long): List<OfficialName> = withContext(Dispatchers.IO) {
        if (durationMs <= 0) return@withContext emptyList()
        val name = TitleKey(title).display
        val by = searchNames(artist).lastOrNull().orEmpty()
        val asked = (listOf("$by $name") + titleParts(title, artist).map { "$by $it" } + name).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        for (words in asked) {
            val answer = try { JSONObject(get("https://api.deezer.com/search?limit=25&q=" + Uri.encode(words))) } catch (e: JSONException) { throw IOException(e) }
            answer.optJSONObject("error")?.let { throw IOException(it.optString("message")) }
            pickOfficial(deezerData(answer), title, artist, durationMs).let { if (it.isNotEmpty()) return@withContext it }
        }
        emptyList()
    }
}

/** Palavras que aparecem em muitos títulos e não dizem qual é a música. */
private val common = "rap do da de dos das the and of in on my me you to um uma com para por que no na nos nas feat ft part prod official oficial video clipe lyrics lyric letra legendado audio music musica mv hd hq 4k full ver version versao ao vivo live remix tipo estilo nerd hits anime opening ending ost amv geek beat original".split(" ").toSet()

private fun tellingWords(text: String, without: Set<String>) = comparable(text).split(' ').filterTo(LinkedHashSet()) { it.length >= 2 && it !in common && it !in without }

/** A mesma gravação dura o mesmo; além do tempo, o artista e alguma palavra do título precisam bater. */
internal fun pickOfficial(rows: List<JSONObject>, title: String, artist: String, durationMs: Long): List<OfficialName> {
    val wanted = TitleKey(title)
    val whole = " ${comparable(title)} "
    val by = comparable(artist)
    class Row(val name: OfficialName, val same: Boolean, val shared: Int, val gap: Long, val known: Boolean)
    val found = rows.mapNotNull { row ->
        val album = row.optJSONObject("album")
        val name = OfficialName(row.optString("title"), row.optJSONObject("artist")?.optString("name").orEmpty(), album?.optString("title").orEmpty(), album?.optString("cover_xl").orEmpty())
        val singer = comparable(name.artist)
        if (singer.isEmpty() || name.title.isBlank()) return@mapNotNull null
        val gap = abs(row.optLong("duration") * 1000 - durationMs)
        val known = sameArtist(by, singer) || " $singer " in whole
        val same = TitleKey(name.title).name == wanted.name
        val singers = (singer.split(' ') + by.split(' ')).toSet()
        val shared = (tellingWords(title, singers) intersect tellingWords(name.title, singers)).size
        val fits = if (known) (same && gap <= 10_000) || (shared > 0 && gap <= 2_000)
        // Quem publicou o vídeo pode não ser quem canta: aí o título precisa ser inteiro igual, e não um comum.
        else same && gap <= 1_500 && tellingWords(title, emptySet()).size >= 3
        if (fits) Row(name, same, shared, gap, known) else null
    }
    val sure = found.filter { it.known }.ifEmpty { found.takeIf { list -> list.map { comparable(it.name.artist) }.distinct().size == 1 }.orEmpty() }
    return sure.sortedWith(compareBy({ !it.same }, { -it.shared }, { it.gap })).map { it.name }.distinctBy { comparable(it.title) to comparable(it.artist) }.take(3)
}
