package com.adrielmusic.app.online

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Uma música que o autor liberou para baixar. */
data class OnlineTrack(
    val url: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUrl: String?,
    val license: String,
)

/** Um disco do Internet Archive; as faixas são carregadas ao abrir. */
data class OnlineAlbum(val id: String, val title: String, val artist: String) {
    val artworkUrl get() = "https://archive.org/services/img/$id"
}

/**
 * Catálogos de música livre, sem cadastro:
 * o Openverse reúne faixas do Jamendo com licença Creative Commons, e a coleção "netlabels" do
 * Internet Archive tem discos publicados pelos próprios selos para distribuição gratuita.
 */
object Catalog {
    suspend fun searchTracks(query: String): List<OnlineTrack> = parseTracks(
        get("https://api.openverse.org/v1/audio/?source=jamendo&page_size=20&q=" + Uri.encode(query)),
    )

    suspend fun searchAlbums(query: String): List<OnlineAlbum> {
        // Só letras, números e espaços: os demais símbolos têm significado na busca do Archive.
        val words = query.replace(Regex("[^\\p{L}\\p{N} ]"), " ").trim()
        if (words.isEmpty()) return emptyList()
        val q = Uri.encode("collection:netlabels AND mediatype:audio AND ($words)")
        return parseAlbums(
            get("https://archive.org/advancedsearch.php?q=$q&fl[]=identifier&fl[]=title&fl[]=creator&sort[]=downloads+desc&rows=20&page=1&output=json"),
        )
    }

    suspend fun albumTracks(album: OnlineAlbum): List<OnlineTrack> =
        parseAlbumTracks(get("https://archive.org/metadata/" + Uri.encode(album.id)), album)

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "AdrielMusic (Android)")
            if (c.responseCode != 200) throw HttpException(c.responseCode)
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

class HttpException(val code: Int) : java.io.IOException("HTTP $code")

private fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }

/** O Archive devolve ora um texto, ora uma lista. */
private fun JSONObject.text(key: String): String = when (val v = opt(key)) {
    null, JSONObject.NULL -> ""
    is JSONArray -> (0 until v.length()).joinToString(", ") { v.optString(it) }
    else -> v.toString()
}.trim()

internal fun parseTracks(json: String): List<OnlineTrack> =
    JSONObject(json).getJSONArray("results").objects().mapNotNull {
        val url = it.text("url")
        val title = it.text("title")
        if (!url.startsWith("https://") || title.isEmpty()) return@mapNotNull null
        OnlineTrack(
            url = url, title = title, artist = it.text("creator"),
            album = it.optJSONObject("audio_set")?.text("title").orEmpty(),
            durationMs = it.optLong("duration"), artworkUrl = it.text("thumbnail").ifEmpty { null },
            license = "CC " + it.text("license").uppercase(),
        )
    }

internal fun parseAlbums(json: String): List<OnlineAlbum> =
    JSONObject(json).getJSONObject("response").getJSONArray("docs").objects().map {
        OnlineAlbum(it.getString("identifier"), it.text("title").ifEmpty { it.getString("identifier") }, it.text("creator"))
    }

internal fun parseAlbumTracks(json: String, album: OnlineAlbum): List<OnlineTrack> {
    val root = JSONObject(json)
    val files = root.optJSONArray("files")?.objects().orEmpty().filter { it.text("name").endsWith(".mp3", ignoreCase = true) }
    val license = root.optJSONObject("metadata")?.text("licenseurl").orEmpty()
        .substringAfter("/licenses/", "").substringBefore('/')
    return files
        // Cada faixa costuma ter várias versões em MP3; fica a de maior tamanho.
        .groupBy { it.text("title").ifEmpty { it.text("original").ifEmpty { it.text("name") } } }
        .map { (_, versions) -> versions.maxBy { it.text("size").toLongOrNull() ?: 0 } }
        .sortedWith(compareBy({ it.text("track").substringBefore('/').toIntOrNull() ?: Int.MAX_VALUE }, { it.text("name") }))
        .map {
            val name = it.text("name")
            OnlineTrack(
                url = "https://archive.org/download/${Uri.encode(album.id)}/${Uri.encode(name, "/")}",
                title = it.text("title").ifEmpty { name.substringAfterLast('/').substringBeforeLast('.') },
                artist = it.text("artist").ifEmpty { it.text("creator") }.ifEmpty { album.artist },
                album = it.text("album").ifEmpty { album.title },
                durationMs = parseLength(it.text("length")), artworkUrl = album.artworkUrl,
                license = if (license.isEmpty()) "Distribuição gratuita" else "CC " + license.uppercase(),
            )
        }
}

/** "215.3" (segundos) ou "03:35". */
internal fun parseLength(text: String): Long =
    if (':' in text) text.split(':').fold(0L) { total, part -> total * 60 + (part.toDoubleOrNull()?.toLong() ?: 0) } * 1000
    else ((text.toDoubleOrNull() ?: 0.0) * 1000).toLong()
