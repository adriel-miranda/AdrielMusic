package com.adrielmusic.app.online

import android.net.Uri
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.TitleKey
import com.adrielmusic.app.data.artistWide
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.knownGenre
import com.adrielmusic.app.data.mostVoted
import com.adrielmusic.app.data.sameArtist
import com.adrielmusic.app.data.searchNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import kotlin.math.abs

/**
 * O gênero de quem o MusicBrainz não conhece, pelo álbum da música na Deezer. Onde ela só diz a região ("Brazilian Music"),
 * vale o que a maioria dos artistas parecidos canta. Só o título e o artista são enviados.
 */
internal class DeezerGenres(
    /** As marcas de cada artista no MusicBrainz. */
    private val tagsOf: suspend (List<List<String>>) -> List<List<Pair<String, Int>>>, private val get: (String) -> String = ::deezerAnswer,
) {
    /** O gênero das músicas de um mesmo artista; vazio se a Deezer não as tem. Lança [IOException] sem resposta. */
    suspend fun of(songs: List<Song>): String = withContext(Dispatchers.IO) {
        try { search(songs) } catch (e: JSONException) { throw IOException(e) }
    }

    private suspend fun search(songs: List<Song>): String {
        // Títulos diferentes primeiro: se um não está lá, outro pode estar.
        for (song in songs.distinctBy { TitleKey(it.title).name }.take(TRIES)) {
            val parts = song.title.split(" - ", limit = 2)
            val split = song.artist.isBlank() && parts.size == 2
            val artist = if (split) parts[0] else song.artist
            val title = TitleKey(if (split) parts[1] else song.title)
            if (title.name.isEmpty()) continue
            val found = deezerData(json("search?limit=15&q=" + Uri.encode("${searchNames(artist).lastOrNull().orEmpty()} ${title.display}".trim()))).firstOrNull { row ->
                TitleKey(row.optString("title")).name == title.name && if (artist.isNotBlank()) sameArtist(comparable(artist), comparable(row.optJSONObject("artist")?.optString("name").orEmpty()))
                // Sem saber quem canta, só o título inteiro e o tempo juntos dizem que é a mesma.
                else ' ' in title.name && abs(row.optLong("duration") * 1000 - song.durationMs) <= 2_000
            } ?: continue
            val genre = ofAlbums(listOf(found.getJSONObject("album").getLong("id")), found.getJSONObject("artist").getLong("id"))
            if (genre.isNotEmpty()) return genre
        }
        val names = searchNames(songs.first().artist).ifEmpty { return "" }
        val artist = mainDeezerArtist(listOf(names), songs.map { it.title }, ::page)?.takeIf { it.sure } ?: return ""
        return ofAlbums(deezerData(json("artist/${artist.id}/albums?limit=2")).map { it.getLong("id") }, artist.id)
    }

    private suspend fun ofAlbums(albums: List<Long>, artist: Long): String {
        val names = albums.flatMap { id -> json("album/$id").optJSONObject("genres")?.let { deezerData(it) }.orEmpty().map { it.optString("name") } }.distinct()
        val said = names.firstNotNullOfOrNull { if (it in REGIONS) null else OWN_NAMES[it] ?: knownGenre(it) }.orEmpty()
        if (names.none { it in REGIONS }) return said
        val alike = deezerData(json("artist/$artist/related?limit=8")).map { it.optString("name") }.filter { it.isNotEmpty() }
        val votes = if (alike.isEmpty()) emptyList() else tagsOf(alike.map(::listOf)).map { artistWide(mostVoted(it)) }.filter { it.isNotEmpty() }
        val (genre, count) = votes.groupingBy { it }.eachCount().maxByOrNull { it.value } ?: return said.ifEmpty { fallback(names) }
        return if (count >= 2 && count * 5 >= votes.size * 2) genre else said.ifEmpty { fallback(names) }
    }

    private fun fallback(names: List<String>) = if ("Brazilian Music" in names) "Brasileira" else if ("Latin Music" in names) "Latina" else ""

    private fun json(path: String) = page("https://api.deezer.com/$path")
    private fun page(address: String) = JSONObject(get(address)).also { a -> a.optJSONObject("error")?.let { throw IOException(it.optString("message")) } }

    private companion object {
        const val TRIES = 3
        /** Dizem de onde é a música, e não como ela soa. */
        val REGIONS = setOf("Brazilian Music", "Latin Music", "Asian Music", "African Music", "Indian Music")
        val OWN_NAMES = mapOf("Films/Games" to "Trilha sonora", "Soul & Funk" to "Soul", "Traditional Mexicano" to "Latina", "Alternative" to "Rock alternativo")
    }
}

private val turns = Any()
private var nextTurn = 0L

/** Um pedido à Deezer, na vez dele: ela aceita 50 a cada 5 segundos, somando os de gêneros e os de letras. */
internal fun deezerAnswer(address: String): String {
    val wait = synchronized(turns) { val now = System.nanoTime() / 1_000_000; val at = maxOf(now, nextTurn); nextTurn = at + 110; at - now }
    if (wait > 0) Thread.sleep(wait)
    return downloadBytes(address).decodeToString()
}
