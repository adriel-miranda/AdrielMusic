package com.adrielmusic.app.online

import android.net.Uri
import com.adrielmusic.app.data.comparable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Quem é o artista, em poucas linhas. [page] é o artigo de onde o texto veio. */
data class ArtistInfo(val name: String, val summary: String, val text: String, val page: String, val language: String, val translated: Boolean = false)

/**
 * A mini biografia vem da Wikipédia: em português e, se não houver, em inglês, traduzida quando o tradutor já está
 * no celular. Só o nome do artista é enviado, e só quando a página dele é aberta ou o player é rolado até ele. A resposta fica guardada.
 */
class ArtistInfoSearch(private val dir: File, private val translate: suspend (String) -> String?, private val get: (String) -> String = ::download) {
    /** Nulo quando não há artigo sobre o artista. Lança [IOException] sem resposta da internet. */
    suspend fun of(artist: String): ArtistInfo? = withContext(Dispatchers.IO) {
        val name = comparable(artist)
        if (name.isEmpty()) return@withContext null
        val id = MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        val saved = File(dir, "$id.json")
        read(saved)?.let { (info, at) -> if (System.currentTimeMillis() - at < if (info == null) 7 * DAY_MS else 90 * DAY_MS) return@withContext info }
        val info = try {
            find(artist)
        } catch (e: IOException) {
            // Sem internet, a que já está guardada continua servindo.
            return@withContext read(saved)?.first ?: throw e
        } catch (e: JSONException) {
            throw IOException(e)
        }
        dir.mkdirs()
        saved.writeText(
            JSONObject().put("at", System.currentTimeMillis()).apply {
                if (info != null) put("name", info.name).put("summary", info.summary).put("text", info.text).put("page", info.page).put("language", info.language).put("translated", info.translated)
            }.toString(),
        )
        info
    }

    private suspend fun find(artist: String): ArtistInfo? {
        for ((language, kinds) in KINDS) {
            // O artigo tem o nome do artista, às vezes com um complemento: "Queen", "Train (banda)".
            val names = (listOf(artist, artist.split(' ').joinToString(" ") { word -> word.lowercase().replaceFirstChar { it.uppercase() } }) + kinds.map { "$artist ($it)" }).distinct()
            val address = "https://$language.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&redirects=1&prop=extracts%7Cdescription%7Cinfo" +
                "&exintro=1&explaintext=1&exlimit=max&inprop=url&titles=" + Uri.encode(names.joinToString("|") { it.replace("|", " ") })
            val found = pickArtist(get(address), artist, language) ?: continue
            val portuguese = if (language == "pt") null else translate(listOf(found.summary, found.text).joinToString("\n"))?.split('\n', limit = 2)?.takeIf { it.size == 2 }
            return found.copy(summary = portuguese?.get(0) ?: found.summary, text = portuguese?.get(1) ?: found.text, translated = portuguese != null)
        }
        return null
    }

    private fun read(file: File): Pair<ArtistInfo?, Long>? = try {
        val j = JSONObject(file.readText())
        (if (j.has("name")) ArtistInfo(j.getString("name"), j.getString("summary"), j.getString("text"), j.getString("page"), j.getString("language"), j.optBoolean("translated")) else null) to j.getLong("at")
    } catch (_: IOException) { null } catch (_: JSONException) { null }

    private companion object {
        const val DAY_MS = 86_400_000L
        val KINDS = listOf(
            "pt" to listOf("banda", "cantor", "cantora", "rapper", "grupo", "grupo musical", "dupla", "músico", "DJ"),
            "en" to listOf("band", "singer", "rapper", "group", "duo", "musician", "DJ"),
        )
    }
}

private fun download(address: String): String {
    val c = URL(address).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 12_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "AdrielMusic (Android)")
        if (c.responseCode != 200) throw HttpException(c.responseCode)
        return c.inputStream.bufferedReader().use { it.readText() }
    } finally {
        c.disconnect()
    }
}

// Sem acentos, como em [comparable].
private val musical = Regex("\\b(bandas?|cantor(a|es|as)?|rappers?|music[oa]s?|musicista|musical|grupo|dupla|duo|trio|dj|compositora?|guitarrista|vocalista|pianista|orquestra|coral|bands?|singers?|musicians?|group|composer|songwriter|producer|orchestra|choir|idol)\\b")
private val otherThings = Regex("\\b(album|cancao|single|filme|serie|discografia|turne|videoclipe|song|film|series|discography|tour|desambiguacao|disambiguation)\\b")

/** O artigo sobre o artista com esse nome; nulo se nenhum serve. É melhor nada do que a pessoa errada. */
internal fun pickArtist(json: String, artist: String, language: String): ArtistInfo? {
    val answer = JSONObject(json)
    if (answer.has("error")) throw IOException(answer.getJSONObject("error").optString("code"))
    val pages = answer.optJSONObject("query")?.optJSONArray("pages") ?: return null
    val wanted = comparable(artist)
    return (0 until pages.length()).map(pages::getJSONObject).firstNotNullOfOrNull { page ->
        val title = page.optString("title")
        val description = page.optString("description")
        val text = page.optString("extract").trim()
        val first = text.substringBefore('\n').take(300)
        val kind = comparable("${title.substringAfter('(', "").substringBefore(')')} $description")
        fun musician(words: String) = musical.containsMatchIn(words) && !otherThings.containsMatchIn(words)
        // A descrição curta às vezes falta ou é vaga: aí vale a primeira frase.
        val about = musician(kind) || !otherThings.containsMatchIn(kind) && musician(comparable(first.take(160)))
        // Um redirecionamento serve quando o artigo diz esse nome logo no começo.
        val named = comparable(title.substringBefore(" (")) == wanted || " $wanted " in " ${comparable(first)} "
        if (!named || text.isEmpty() || !about) return@firstNotNullOfOrNull null
        ArtistInfo(title.substringBefore(" ("), description.replaceFirstChar { it.uppercase() }, shorten(text), page.optString("fullurl"), language)
    }
}

/** Os primeiros parágrafos, até um tamanho de mini biografia, sem cortar uma frase. */
private fun shorten(text: String): String {
    val all = text.lines().map { it.trim().replace(Regex("\\s+"), " ").replace("( ", "(").replace("()", "") }.filter { it.isNotEmpty() }.joinToString("\n")
    if (all.length <= 1_200) return all
    val cut = all.take(1_200)
    val end = maxOf(cut.lastIndexOf(". "), cut.lastIndexOf(".\n"))
    return if (end > 200) cut.take(end + 1) else "$cut…"
}
