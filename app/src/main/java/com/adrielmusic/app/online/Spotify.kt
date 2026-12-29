package com.adrielmusic.app.online

import com.adrielmusic.app.data.ListedSong
import com.adrielmusic.app.data.SongList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class SpotifyRef(val kind: String, val id: String) {
    val url get() = "https://open.spotify.com/$kind/$id"
}

/** Mensagem pronta para mostrar. */
class SpotifyException(message: String) : IOException(message)

private val spotifyRef = Regex("(?:open\\.spotify\\.com/(?:intl-[a-z]{2,3}(?:-[a-z]+)?/)?(?:embed/)?|spotify:)(track|album|playlist)[/:]([A-Za-z0-9]{22})", RegexOption.IGNORE_CASE)
private val shortLink = Regex("https://(?:spotify\\.link|spotify\\.app\\.link)/[A-Za-z0-9_-]+", RegexOption.IGNORE_CASE)

internal fun spotifyRef(text: String): SpotifyRef? = spotifyRef.find(text)?.let { SpotifyRef(it.groupValues[1].lowercase(), it.groupValues[2]) }

/** O link do Spotify contido no texto, ou nulo. */
fun spotifyLink(text: String): String? = spotifyRef(text)?.url ?: shortLink.find(text)?.value

/**
 * Lê nomes, artistas, capa e prévia oficial de 30 segundos da página pública de incorporação do
 * Spotify. Nenhuma música é baixada: a lista serve para organizar o que já está no celular.
 */
object Spotify {
    /** A página pública mostra no máximo esta quantidade de músicas de uma playlist. */
    const val MAX_SONGS = 100

    suspend fun read(link: String): SongList = withContext(Dispatchers.IO) {
        val ref = spotifyRef(link) ?: shortLink.find(link)?.value?.let(::resolve)
            ?: throw SpotifyException("Esse link não é de uma música, álbum ou playlist do Spotify.")
        val html = open("https://open.spotify.com/embed/${ref.kind}/${ref.id}") { it.inputStream.bufferedReader().use { r -> r.readText() } }
        parseSpotifyPage(html, ref)
    }

    suspend fun cover(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching { open(url) { c -> c.inputStream.use { it.readBytes() } } }.getOrNull()
    }

    private fun resolve(short: String): SpotifyRef? = open(short) { c ->
        val body = c.inputStream.bufferedReader().use { it.readText() }
        spotifyRef(c.url.toString()) ?: spotifyRef(body)
    }

    private fun <T> open(url: String, read: (HttpURLConnection) -> T): T {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (compatible; AdrielMusic; Android)")
            c.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.8")
            when (c.responseCode) {
                200 -> Unit
                404 -> throw SpotifyException("O Spotify não encontrou esse link. Se a playlist for privada, deixe-a pública e tente de novo.")
                else -> throw SpotifyException("O Spotify não respondeu (código ${c.responseCode}). Tente de novo mais tarde.")
            }
            return read(c)
        } finally {
            c.disconnect()
        }
    }
}

private fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }
private fun JSONObject.string(key: String) = if (isNull(key)) "" else optString(key).replace('\u00a0', ' ').trim()
private fun JSONObject.preview() = optJSONObject("audioPreview")?.string("url")?.takeIf { it.startsWith("https://") }

internal fun parseSpotifyPage(html: String, ref: SpotifyRef): SongList {
    val json = Regex("<script id=\"__NEXT_DATA__\" type=\"application/json\">(.*?)</script>", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)
    val entity = json?.let { runCatching { JSONObject(it) }.getOrNull() }
        ?.optJSONObject("props")?.optJSONObject("pageProps")?.optJSONObject("state")?.optJSONObject("data")?.optJSONObject("entity")
        ?: throw SpotifyException("O Spotify não mostrou essa lista. Se a playlist for privada, deixe-a pública e tente de novo.")
    val name = entity.string("name").ifEmpty { entity.string("title") }
    val songs = if (ref.kind == "track") {
        listOf(
            ListedSong(
                name, entity.optJSONArray("artists").objects().joinToString(", ") { it.string("name") }.ifEmpty { entity.string("subtitle") },
                entity.optLong("duration"), ref.id, entity.preview(),
            ),
        )
    } else {
        entity.optJSONArray("trackList").objects().map {
            ListedSong(
                it.string("title"), it.string("subtitle"), it.optLong("duration"),
                it.string("uri").takeIf { uri -> uri.startsWith("spotify:track:") }?.substringAfterLast(':'), it.preview(),
            )
        }
    }.filter { it.title.isNotEmpty() }
    if (songs.isEmpty()) throw SpotifyException("Esse link não tem músicas para trazer.")
    val images = entity.optJSONObject("visualIdentity")?.optJSONArray("image").objects().ifEmpty { entity.optJSONObject("coverArt")?.optJSONArray("sources").objects() }
    val cover = images.maxByOrNull { maxOf(it.optInt("maxWidth"), it.optInt("width")) }?.string("url")?.takeIf { it.startsWith("https://") }
    return SongList(name.take(60).ifEmpty { "Lista do Spotify" }, songs, cover, ref.kind == "playlist" && songs.size >= Spotify.MAX_SONGS)
}
