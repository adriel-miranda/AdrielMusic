package com.adrielmusic.app.online

import android.net.Uri
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.leadArtists
import com.adrielmusic.app.data.searchNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Quem é o artista, em poucas linhas. [page] é o artigo de onde o texto veio. Com [work], ele só é citado
 * no artigo dessa obra. [source] é o acervo que tem a página.
 */
data class ArtistInfo(val name: String, val summary: String, val text: String, val page: String, val language: String, val translated: Boolean = false, val work: String = "", val source: String = WIKIPEDIA)

const val WIKIPEDIA = "Wikipédia"

/**
 * A mini biografia vem da Wikipédia: em português e, se não houver, em inglês, traduzida quando o tradutor já está
 * no celular. Em "The Chainsmokers, Coldplay", se não há artigo para o nome inteiro, vale o do artista
 * principal: o que tem o artigo mais visitado. Quem não está lá é procurado em outros acervos ([ArtistElsewhere]). Só o nome do artista é enviado, e só quando a página dele é aberta ou o player é rolado até ele. A resposta fica guardada.
 */
class ArtistInfoSearch(private val dir: File, private val translate: suspend (String) -> String?, private val get: (String) -> String = ::download) {
    /**
     * Nulo quando nenhum acervo conhece o artista. Lança [IOException] sem resposta da internet. As pistas de [clues]
     * decidem entre artistas de mesmo nome e os [titles] das músicas mostram quem é convidado; não são enviados.
     */
    suspend fun of(artist: String, clues: List<String> = emptyList(), titles: List<String> = emptyList()): ArtistInfo? = withContext(Dispatchers.IO) {
        val name = comparable(artist)
        if (name.isEmpty()) return@withContext null
        val id = MessageDigest.getInstance("SHA-256").digest(name.toByteArray()).take(12).joinToString("") { "%02x".format(it) }
        val saved = File(dir, "$id.json")
        val before = read(saved)
        before?.let { (info, until) -> if (System.currentTimeMillis() < until) return@withContext info }
        var failure: IOException? = null
        val article = try {
            val names = searchNames(artist)
            find(artist, clues, false)
                ?: leadArtists(artist, titles).takeIf { groups -> groups.sumOf { it.size } > 1 }?.firstNotNullOfOrNull { findLead(it, clues) }
                // "Lia & Rui" pode ser uma dupla: "Lia (cantora)" só serve se der para confirmar que é a mesma.
                ?: names.last().takeIf { it != artist.trim() }?.let { find(it, clues, true) }
        } catch (e: IOException) {
            failure = e
            null
        } catch (e: JSONException) {
            failure = IOException(e)
            null
        }
        // Sem internet, a que já está guardada continua servindo.
        if (failure != null) before?.first?.let { return@withContext it }
        val info = article ?: ArtistElsewhere(translate, get).run { of(artist, clues, titles).also { failure = failure ?: this.failure } }
        if (info == null) failure?.let { throw it }
        dir.mkdirs()
        saved.writeText(
            JSONObject().put("at", System.currentTimeMillis()).put("rule", RULE).apply {
                // Um acervo não respondeu: amanhã pode haver um texto melhor.
                if (failure != null) put("days", 1)
                if (info != null) put("name", info.name).put("summary", info.summary).put("text", info.text).put("page", info.page).put("language", info.language).put("translated", info.translated).put("work", info.work).put("source", info.source)
            }.toString(),
        )
        info
    }

    private suspend fun find(artist: String, clues: List<String>, onlySure: Boolean): ArtistInfo? {
        for (language in KINDS.keys) return find(artist, language, clues, onlySure) ?: continue
        return null
    }

    /** O artista principal entre os de [names]: o artigo em português vem antes, e um artigo só dele antes do de uma música. */
    private suspend fun findLead(names: List<String>, clues: List<String>): ArtistInfo? {
        val works = mutableListOf<ArtistInfo>()
        for (language in KINDS.keys) {
            val found = names.take(MOST).mapNotNull { find(it, language, clues, false) }
            works += found.filter { it.work.isNotEmpty() }
            val own = found.filter { it.work.isEmpty() }.distinctBy { it.page }
            if (own.isNotEmpty()) return if (own.size == 1) own[0] else mostVisited(own, language)
        }
        return works.firstOrNull()
    }

    private suspend fun mostVisited(artists: List<ArtistInfo>, language: String): ArtistInfo {
        fun title(info: ArtistInfo) = Uri.decode(info.page.substringAfter("/wiki/")).replace('_', ' ')
        val address = "https://$language.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&prop=info%7Cpageviews&pvipdays=30&titles=" + Uri.encode(artists.joinToString("|", transform = ::title))
        val visits = HashMap<String, Int>()
        val sizes = HashMap<String, Int>()
        var next = ""
        // A Wikipédia pode entregar as visitas em partes.
        for (part in 1..3) {
            val answer = JSONObject(try { get(address + next) } catch (_: IOException) { break })
            val pages = answer.optJSONObject("query")?.optJSONArray("pages")
            for (i in 0 until (pages?.length() ?: 0)) {
                val page = pages!!.getJSONObject(i)
                val name = page.optString("title")
                if (page.has("length")) sizes[name] = page.getInt("length")
                page.optJSONObject("pageviews")?.let { days -> if (days.length() > 0) visits[name] = days.keys().asSequence().sumOf { days.optInt(it) } }
            }
            val more = answer.optJSONObject("continue") ?: break
            next = more.keys().asSequence().joinToString("") { "&$it=" + Uri.encode(more.getString(it)) }
        }
        // Sem as visitas de todos, vale o tamanho do artigo; sem nada, a ordem dos nomes.
        val scale = if (artists.all { title(it) in visits }) visits else sizes
        return artists.maxBy { scale[title(it)] ?: 0 }
    }

    private suspend fun find(artist: String, language: String, clues: List<String>, onlySure: Boolean): ArtistInfo? {
        val kinds = KINDS.getValue(language)
        // O artigo tem o nome do artista, às vezes com um complemento: "Queen", "Train (banda)".
        val names = (listOf(artist, artist.split(' ').joinToString(" ") { word -> word.lowercase().replaceFirstChar { it.uppercase() } }) + kinds.map { "$artist ($it)" }).distinct()
        val address = "https://$language.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&redirects=1&prop=extracts%7Cdescription%7Cinfo" +
            "&exintro=1&explaintext=1&exlimit=max&inprop=url&titles=" + Uri.encode(names.joinToString("|") { it.replace("|", " ") })
        val found = pickArtist(get(address), artist, language, clues, onlySure) ?: return null
        val portuguese = if (language == "pt") null else translate(listOf(found.summary, found.text).joinToString("\n"))?.split('\n', limit = 2)?.takeIf { it.size == 2 }
        return found.copy(summary = portuguese?.get(0) ?: found.summary, text = portuguese?.get(1) ?: found.text, translated = portuguese != null)
    }

    /** O que está guardado e até quando vale. */
    private fun read(file: File): Pair<ArtistInfo?, Long>? = try {
        val j = JSONObject(file.readText())
        // Um "não achei" de uma regra antiga é procurado de novo.
        if (!j.has("name") && j.optInt("rule") < RULE) null
        else (if (j.has("name")) ArtistInfo(j.getString("name"), j.getString("summary"), j.getString("text"), j.getString("page"), j.getString("language"), j.optBoolean("translated"), j.optString("work"), j.optString("source", WIKIPEDIA)) else null).let { it to j.getLong("at") + j.optInt("days", days(it)) * DAY_MS }
    } catch (_: IOException) { null } catch (_: JSONException) { null }

    /** Por quanto tempo o que foi achado vale. */
    private fun days(info: ArtistInfo?) = if (info == null) 7 else if (info.onlyFacts) 30 else 90

    private companion object {
        const val DAY_MS = 86_400_000L
        const val RULE = 3
        /** Quantos dos artistas de uma música são procurados. */
        const val MOST = 5
        val KINDS = mapOf(
            "pt" to listOf("banda", "cantor", "cantora", "rapper", "grupo", "grupo musical", "dupla", "músico", "DJ"),
            "en" to listOf("band", "singer", "rapper", "group", "duo", "musician", "DJ"),
        )
    }
}

internal fun download(address: String): String {
    if (Uri.parse(address).host != "musicbrainz.org") return fetch(address)
    // Este acervo pede calma e às vezes está ocupado.
    for (turn in 1..2) {
        GenreSearch.waitTurn()
        try { return fetch(address) } catch (e: HttpException) { if (e.code != 503 || turn == 2) throw e }
        Thread.sleep(1_500)
    }
    throw IOException()
}

private fun fetch(address: String): String {
    val c = URL(address).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 12_000
        c.readTimeout = 15_000
        c.setRequestProperty("User-Agent", "AdrielMusic (Android)")
        c.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.5")
        if (c.responseCode != 200) throw HttpException(c.responseCode)
        return c.inputStream.bufferedReader().use { it.readText() }
    } finally {
        c.disconnect()
    }
}

// Sem acentos, como em [comparable].
private val musical = Regex("\\b(bandas?|cantor(a|es|as)?|rappers?|music[oa]s?|musicista|musical|grupo|dupla|duo|trio|dj|compositora?|guitarrista|vocalista|pianista|orquestra|coral|bands?|singers?|musicians?|group|composer|songwriter|producer|orchestra|choir|idol)\\b")
private val otherThings = Regex("\\b(album|cancao|single|filme|serie|discografia|turne|videoclipe|song|film|series|discography|tour|desambiguacao|disambiguation)\\b")

/**
 * O artigo sobre o artista com esse nome; nulo se nenhum serve. É melhor nada do que a pessoa errada: entre vários de
 * mesmo nome, fica o que cita mais [clues]. Com [onlySure], um nome com complemento, "Lia (cantora)", precisa citar alguma.
 */
internal fun pickArtist(json: String, artist: String, language: String, clues: List<String> = emptyList(), onlySure: Boolean = false): ArtistInfo? {
    val answer = JSONObject(json)
    if (answer.has("error")) throw IOException(answer.getJSONObject("error").optString("code"))
    val pages = answer.optJSONObject("query")?.optJSONArray("pages") ?: return null
    val wanted = comparable(artist)
    val redirects = answer.optJSONObject("query")?.optJSONArray("redirects")
    // "Aaron Smith (DJ)" leva ao artigo da música dele.
    val works = (0 until (redirects?.length() ?: 0)).mapNotNull { redirects?.optJSONObject(it) }
        .filter { comparable(it.optString("from").substringBefore(" (")) == wanted }.mapTo(HashSet()) { it.optString("to") }
    return (0 until pages.length()).map(pages::getJSONObject).mapNotNull { page ->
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
        val work = if (!about && title in works) title.substringBefore(" (") else ""
        if (!named || text.isEmpty() || !about && work.isEmpty()) return@mapNotNull null
        val whole = " ${comparable(text)} "
        val points = clues.count { " $it " in whole }
        if (points == 0 && (work.isNotEmpty() || onlySure && '(' in title)) return@mapNotNull null
        points to ArtistInfo(if (work.isEmpty()) title.substringBefore(" (") else artist, description.replaceFirstChar { it.uppercase() }, shorten(text), page.optString("fullurl"), language, work = work)
    }.maxByOrNull { it.first }?.second
}

/** Os primeiros parágrafos, até um tamanho de mini biografia, sem cortar uma frase. */
internal fun shorten(text: String): String {
    val all = text.lines().map { it.trim().replace(Regex("\\s+"), " ").replace("( ", "(").replace("()", "") }.filter { it.isNotEmpty() }.joinToString("\n")
    if (all.length <= 1_200) return all
    val cut = all.take(1_200)
    val end = maxOf(cut.lastIndexOf(". "), cut.lastIndexOf(".\n"))
    return if (end > 200) cut.take(end + 1) else "$cut…"
}
