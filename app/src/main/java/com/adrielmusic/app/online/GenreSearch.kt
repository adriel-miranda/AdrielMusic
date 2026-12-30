package com.adrielmusic.app.online

import android.net.Uri
import android.os.SystemClock
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.knownGenre
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Gêneros do MusicBrainz, um acervo aberto e sem cadastro. Só o nome do artista é enviado. */
object GenreSearch {
    /** O acervo pede no máximo um pedido por segundo. */
    private const val PAUSE_MS = 1_200L
    @Volatile private var last = 0L

    /** Espera a vez de fazer um pedido; quem busca a biografia também usa o acervo. */
    @Synchronized internal fun waitTurn() {
        Thread.sleep((last + PAUSE_MS - SystemClock.elapsedRealtime()).coerceIn(0, PAUSE_MS))
        last = SystemClock.elapsedRealtime()
    }

    suspend fun ofArtists(artists: List<List<String>>): List<List<Pair<String, Int>>> = withContext(Dispatchers.IO) {
        waitTurn()
        val query = artists.flatten().distinct().joinToString(" OR ") { name -> "artist:\"" + name.replace("\\", " ").replace("\"", " ") + "\"" }
        val c = URL("https://musicbrainz.org/ws/2/artist?fmt=json&limit=${(15 * artists.size).coerceAtMost(100)}&query=" + Uri.encode(query)).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "AdrielMusic (Android)")
            if (c.responseCode != 200) throw HttpException(c.responseCode)
            val answer = c.inputStream.bufferedReader().use { it.readText() }
            try { artists.map { artistTags(answer, it) } } catch (e: org.json.JSONException) { throw IOException(e) }
        } finally {
            last = SystemClock.elapsedRealtime()
            c.disconnect()
        }
    }
}

/** Os gêneros marcados no primeiro destes nomes que existe no acervo; vazio se nenhum serve. */
internal fun artistTags(json: String, names: List<String>): List<Pair<String, Int>> = names.firstNotNullOfOrNull { artistTags(json, it) }.orEmpty()

/**
 * Os gêneros marcados no artista com esse nome, com quantas pessoas marcaram cada um; nulo se ele não está na resposta e vazio se nenhum serve. As marcas são livres
 * ("american", "nu metal"): só contam as que dizem um gênero conhecido.
 */
internal fun artistTags(json: String, name: String): List<Pair<String, Int>>? {
    val artists = JSONObject(json).optJSONArray("artists") ?: JSONArray()
    val wanted = comparable(name)
    fun JSONArray?.objects() = this?.let { a -> (0 until a.length()).mapNotNull(a::optJSONObject) }.orEmpty()
    return artists.objects()
        .filter { a -> (listOf(a.optString("name")) + a.optJSONArray("aliases").objects().map { it.optString("name") }).any { comparable(it) == wanted } }
        .map { a -> a.optJSONArray("tags").objects().filter { it.optInt("count") > 0 }.mapNotNull { tag -> knownGenre(tag.optString("name"))?.let { it to tag.optInt("count") } } }
        // Entre artistas de mesmo nome, o mais marcado é o mais conhecido.
        .maxByOrNull { tags -> tags.sumOf { it.second } }
}
