package com.adrielmusic.app.online

import android.graphics.BitmapFactory
import android.net.Uri
import com.adrielmusic.app.data.TitleKey
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.leadArtists
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Uma foto guardada no celular e de quem ela é. */
data class ArtistPhoto(val file: File, val credit: String)

/**
 * A foto da pessoa ou da banda da biografia: a do artigo da Wikipédia e, se ele não tem, a da Deezer, que conhece muito mais
 * artistas. Só o nome do artista é enviado. A foto fica guardada e aparece também sem internet.
 */
class ArtistPhotoSearch(
    private val dir: File, private val about: suspend (String, List<String>, List<String>) -> ArtistInfo?,
    private val get: (String) -> ByteArray = ::downloadBytes,
) {
    private class Picture(val address: String, val credit: String)

    /** Nulo quando nenhum dos dois tem a foto. Lança [IOException] sem resposta da internet. Os [titles] só são comparados aqui. */
    suspend fun of(artist: String, clues: List<String> = emptyList(), titles: List<String> = emptyList()): ArtistPhoto? = withContext(Dispatchers.IO) {
        val name = comparable(artist)
        if (name.isEmpty()) return@withContext null
        val id = MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        val note = File(dir, "$id.json")
        val image = File(dir, "$id.jpg")
        val saved = try { JSONObject(note.readText()) } catch (_: IOException) { null } catch (_: JSONException) { null }
        val old = saved?.takeIf { it.has("credit") && image.length() > 0 }?.let { ArtistPhoto(image, it.getString("credit")) }
        if (saved != null && (old != null || !saved.has("credit")) && System.currentTimeMillis() < saved.optLong("until")) return@withContext old

        var failure: IOException? = null
        suspend fun <T> attempt(action: suspend () -> T?): T? =
            try { action() } catch (e: IOException) { failure = e; null } catch (e: JSONException) { failure = IOException(e); null }
        val info = attempt { about(artist, clues, titles) }
        suspend fun save(picture: Picture): ArtistPhoto? = attempt {
            val bytes = get(picture.address)
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, it) }
            if (size.outWidth < 200 || size.outHeight < 200) null
            else {
                dir.mkdirs()
                val part = File(dir, "$id.part")
                part.writeBytes(bytes)
                if (!part.renameTo(image)) throw IOException("Sem espaço para a foto")
                // Se alguma das buscas falhou, pode haver uma foto melhor: procura de novo em breve.
                write(note, if (failure == null) 90 * DAY_MS else HOUR_MS, picture.credit)
                ArtistPhoto(image, picture.credit)
            }
        }
        (info?.takeIf { it.work.isEmpty() && it.source == WIKIPEDIA }?.let { attempt { fromWikipedia(it) } }?.let { save(it) } ?: attempt { fromDeezer(artist, info, titles) }?.let { save(it) })?.let { return@withContext it }
        failure?.let { if (old != null) return@withContext old else throw it }
        write(note, 7 * DAY_MS, null)
        null
    }

    private fun write(note: File, wait: Long, credit: String?) {
        dir.mkdirs()
        note.writeText(JSONObject().put("until", System.currentTimeMillis() + wait).apply { if (credit != null) put("credit", credit) }.toString())
    }

    private fun json(address: String) = JSONObject(get(address).decodeToString())

    /** A foto do artigo da biografia ou, se ele não tem, a do mesmo artigo em inglês. */
    private fun fromWikipedia(info: ArtistInfo): Picture? {
        var language = info.language
        var title = Uri.decode(info.page.substringAfter("/wiki/")).replace('_', ' ')
        while (true) {
            val wiki = "https://$language.wikipedia.org/w/api.php?action=query&format=json&formatversion=2"
            val page = json("$wiki&redirects=1&prop=pageimages%7Clanglinks&lllang=en&piprop=thumbnail%7Cname&pithumbsize=960&titles=" + Uri.encode(title))
                .optJSONObject("query")?.optJSONArray("pages")?.optJSONObject(0) ?: return null
            val file = page.optString("pageimage")
            val address = page.optJSONObject("thumbnail")?.optString("source").orEmpty()
            if (Uri.parse(address).let { it.scheme == "https" && it.host.orEmpty().endsWith(".wikimedia.org") } && isPhoto(file)) return Picture(address, "Foto: " + author("$wiki&prop=imageinfo&iiprop=extmetadata&iiextmetadatafilter=Artist%7CLicenseShortName&titles=" + Uri.encode("File:$file")))
            title = page.optJSONArray("langlinks")?.optJSONObject(0)?.optString("title").orEmpty()
            if (language == "en" || title.isEmpty()) return null
            language = "en"
        }
    }

    /** As fotos da Wikipédia são livres, mas pedem o nome de quem as fez. */
    private fun author(address: String): String {
        val data = try {
            json(address).optJSONObject("query")?.optJSONArray("pages")?.optJSONObject(0)?.optJSONArray("imageinfo")?.optJSONObject(0)?.optJSONObject("extmetadata")
        } catch (_: IOException) { null } catch (_: JSONException) { null }
        fun value(key: String) = plainText(data?.optJSONObject(key)?.optString("value").orEmpty())
        return listOf(value("Artist").take(60), value("LicenseShortName").take(30), "Wikimedia Commons").filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun fromDeezer(artist: String, info: ArtistInfo?, titles: List<String>): Picture? {
        val groups = (if (info != null) listOf(listOf(info.name)) else emptyList()) + listOf(listOf(artist)) + leadArtists(artist, titles)
        return mainDeezerArtist(groups, titles, ::json, withPicture = true)?.let { Picture(it.picture, "Foto: Deezer") }
    }

    private companion object {
        const val HOUR_MS = 3_600_000L
        const val DAY_MS = 24 * HOUR_MS
    }
}

/** Sem [sure], há outros de mesmo nome quase tão conhecidos. */
internal class DeezerArtist(val id: Long, val name: String, val fans: Int, val picture: String, var sure: Boolean = true)

internal fun deezerData(json: JSONObject): List<JSONObject> {
    // A Deezer responde 200 também quando recusa.
    json.optJSONObject("error")?.let { throw IOException(it.optString("message")) }
    val data = json.optJSONArray("data") ?: JSONArray()
    return (0 until data.length()).mapNotNull(data::optJSONObject)
}

/** O artista principal: do primeiro grupo de nomes que a Deezer conhece, o que tem mais fãs. */
internal fun mainDeezerArtist(groups: List<List<String>>, titles: List<String>, json: (String) -> JSONObject, withPicture: Boolean = false): DeezerArtist? {
    val seen = HashSet<String>()
    val wanted = titles.mapTo(HashSet()) { TitleKey(it).name }
    for (names in groups) {
        val found = names.take(5).filter { seen.add(comparable(it)) }.mapNotNull { name ->
            val same = deezerArtists(json("https://api.deezer.com/search/artist?limit=25&q=" + Uri.encode(name)), name, withPicture)
            if (same.size < 2) return@mapNotNull same.firstOrNull()
            // De mesmo nome: vale o que canta alguma das músicas da biblioteca.
            same.take(4).firstOrNull { one ->
                deezerData(json("https://api.deezer.com/artist/${one.id}/top?limit=50")).any { TitleKey(it.optString("title")).name in wanted }
            } ?: same.first().apply { sure = fans >= 20 * same[1].fans }
        }
        found.maxByOrNull { it.fans }?.let { return it }
    }
    return null
}

/** Os que têm exatamente esse nome, com os mais conhecidos antes. */
internal fun deezerArtists(json: JSONObject, name: String, withPicture: Boolean = true): List<DeezerArtist> = deezerData(json)
    .filter { comparable(it.optString("name")) == comparable(name) }
    .map { DeezerArtist(it.optLong("id"), it.optString("name"), it.optInt("nb_fan"), it.optString("picture_xl")) }
    // Sem foto, o endereço vem sem o código da imagem ou com o do desenho de uma silhueta.
    .filter { !withPicture || it.picture.startsWith("https://") && "/images/artist/" in it.picture && "/artist//" !in it.picture && NO_PICTURE !in it.picture }
    .sortedByDescending { it.fans }

private const val NO_PICTURE = "d41d8cd98f00b204e9800998ecf8427e"

/** Logotipos, assinaturas e desenhos não servem. */
internal fun isPhoto(file: String): Boolean {
    val words = " ${comparable(file.replace('_', ' '))} "
    return file.substringAfterLast('.').lowercase() in setOf("jpg", "jpeg", "png", "webp", "tif", "tiff") && listOf(" logo ", " logotipo ", " wordmark ", " signature ", " assinatura ", " cover ", " album ").none { it in words }
}

internal fun plainText(html: String) = html.replace(Regex("<[^>]*>"), "").replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'").replace("&nbsp;", " ").replace(Regex("\\s+"), " ").trim()

internal fun downloadBytes(address: String): ByteArray {
    val c = URL(address).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 12_000
        c.readTimeout = 20_000
        c.setRequestProperty("User-Agent", "AdrielMusic (Android)")
        if (c.responseCode != 200) throw HttpException(c.responseCode)
        val out = java.io.ByteArrayOutputStream()
        c.inputStream.use { input ->
            val buffer = ByteArray(16_384)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > 8_000_000) throw IOException("Imagem grande demais")
            }
        }
        return out.toByteArray()
    } finally {
        c.disconnect()
    }
}
