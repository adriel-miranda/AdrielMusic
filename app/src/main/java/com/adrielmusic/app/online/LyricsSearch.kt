package com.adrielmusic.app.online

import android.net.Uri
import com.adrielmusic.app.data.LyricLine
import com.adrielmusic.app.data.TitleKey
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.parseLrc
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.abs

/** Letras do LRCLIB, um acervo aberto e sem cadastro. Só o título e o artista são enviados. */
object LyricsSearch {
    /** Nulo quando o acervo não tem a letra. */
    suspend fun find(title: String, artist: String, durationMs: Long): FoundLyrics? = withContext(Dispatchers.IO) {
        val exact = pickLyrics(ask(TitleKey(title).display, artist), title, artist, durationMs)
        if (exact?.synced != null) return@withContext exact
        // A mesma música costuma estar no acervo com o título escrito de outro jeito.
        for (part in titleParts(title)) {
            val other = try { ask(part, artist) } catch (e: Exception) { if (exact == null) throw e else break }
            pickRetitled(other, part, title, artist, durationMs, exact?.text)?.let { return@withContext it }
        }
        // O nome do artista pode estar escrito com uma letra diferente no arquivo ou no acervo.
        exact ?: pickLyrics(ask(TitleKey(title).display, null), title, artist, durationMs, nearArtist = true)
    }

    private fun ask(title: String, artist: String?): String {
        val c = URL("https://lrclib.net/api/search?track_name=${Uri.encode(title)}${artist?.let { "&artist_name=" + Uri.encode(it) }.orEmpty()}").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "AdrielMusic (Android)")
            if (c.responseCode != 200) throw HttpException(c.responseCode)
            return c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }
}

/** Letra simples e, quando existe, a versão com o tempo de cada verso (formato LRC). */
data class FoundLyrics(val text: String, val synced: String?)

/** "Rap do Fulano: O Título | Canal" tem três partes; valem as que ainda dizem alguma coisa sozinhas, as maiores primeiro. */
internal fun titleParts(title: String): List<String> {
    val whole = comparable(TitleKey(title).display)
    return title.split(Regex("[|:()\\[\\]\"“”]|\\s[-–—]\\s")).map { it.trim() }.filter { comparable(it).let { p -> p != whole && p.length >= 8 && ' ' in p } }
        .sortedByDescending { it.length }.distinct().take(2)
}

/**
 * A mesma música com outro título. Com a letra na mão ([text]), só serve a versão com tempo em que a maior parte dos
 * versos é igual; sem ela, a que tem no título a mesma parte e dura o mesmo.
 */
internal fun pickRetitled(json: String, part: String, title: String, artist: String, durationMs: Long, text: String?): FoundLyrics? {
    if (durationMs <= 0) return null
    val rows = JSONArray(json)
    val version = TitleKey(title).version
    val wantedArtist = comparable(artist)
    val wantedPart = comparable(part)
    val known = text?.lines()?.map(::comparable)?.filter { it.isNotEmpty() }?.toSet()
    fun JSONObject.string(key: String) = if (isNull(key)) "" else optString(key).trim()
    return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.mapNotNull { row ->
        val by = comparable(row.string("artistName"))
        val gap = abs(row.optDouble("duration", 0.0) * 1000 - durationMs)
        val lines = parseLrc(row.string("syncedLyrics"))
        val plain = row.string("plainLyrics").ifEmpty { lines.joinToString("\n") { it.text } }
        val fits = by.isNotEmpty() && (" $by " in " $wantedArtist " || " $wantedArtist " in " $by ") && TitleKey(row.string("trackName")).version == version && plain.isNotBlank() &&
            if (known != null) {
                val verses = lines.map { comparable(it.text) }.filter { it.isNotEmpty() }.toSet()
                gap <= 5_000 && verses.size > 1 && verses.count { it in known } >= maxOf(verses.size, known.size) * 0.6
            } else gap <= 2_000 && " $wantedPart " in " ${comparable(row.string("trackName"))} "
        if (fits) Triple(lines.size > 1, gap, FoundLyrics(plain, row.string("syncedLyrics").takeIf { lines.size > 1 }?.let { withoutCredits(it, title, artist) })) else null
    }.sortedWith(compareBy({ !it.first }, { it.second })).firstOrNull()?.third
}

/** A letra da mesma música, com duração parecida; nada é melhor do que a letra errada. */
internal fun pickLyrics(json: String, title: String, artist: String, durationMs: Long, nearArtist: Boolean = false): FoundLyrics? {
    if (nearArtist && durationMs <= 0) return null
    val rows = JSONArray(json)
    val wanted = TitleKey(title)
    val wantedArtist = comparable(artist)
    fun JSONObject.string(key: String) = if (isNull(key)) "" else optString(key).trim()
    val same = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.mapNotNull { row ->
        val key = TitleKey(row.string("trackName"))
        val by = comparable(row.string("artistName"))
        val gap = if (durationMs > 0) abs(row.optDouble("duration", 0.0) * 1000 - durationMs) else 0.0
        val fits = key.name == wanted.name && key.version == wanted.version && (if (nearArtist) almostSame(by, wantedArtist) else by.isNotEmpty() && (" $by " in " $wantedArtist " || " $wantedArtist " in " $by "))
        if (fits && gap <= if (nearArtist) 3_000 else 8_000) row to gap else null
    }.sortedBy { it.second }
    val timedRows = same.mapNotNull { (row, gap) -> parseLrc(row.string("syncedLyrics")).takeIf { it.size > 1 }?.let { TimedRow(row, gap, it) } }
    val synced = chooseTimed(timedRows)?.row
    val plain = (synced?.takeIf { it.string("plainLyrics").isNotEmpty() } ?: same.firstOrNull { it.first.string("plainLyrics").isNotEmpty() }?.first)?.string("plainLyrics")
    val timed = synced?.string("syncedLyrics")?.let { withoutCredits(it, title, artist) }
    return if (plain == null && timed == null) null else FoundLyrics(plain ?: parseLrc(timed!!).joinToString("\n") { it.text }, timed)
}

/** Uma letra trocada, a mais ou a menos; duas, nos nomes compridos. */
internal fun almostSame(a: String, b: String): Boolean {
    if (minOf(a.length, b.length) < 4) return false
    val allowed = if (minOf(a.length, b.length) >= 10) 2 else 1
    if (abs(a.length - b.length) > allowed) return false
    var row = IntArray(b.length + 1) { it }
    for (i in 1..a.length) {
        val next = IntArray(b.length + 1)
        next[0] = i
        for (j in 1..b.length) next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
        row = next
    }
    return row[b.length] <= allowed
}

private class TimedRow(val row: JSONObject, val gap: Double, val lines: List<LyricLine>) {
    val durationMs = row.optDouble("duration", 0.0) * 1000
    val starts = lines.filter { it.text.isNotEmpty() }.reversed().associate { comparable(it.text) to it.timeMs }

    /** Os mesmos versos caem nos mesmos momentos, descontada a diferença de duração entre as gravações. */
    fun agrees(other: TimedRow): Boolean {
        val shifts = starts.mapNotNull { (verse, at) -> other.starts[verse]?.let { abs(it - at) } }.sorted()
        return shifts.size >= 2 && shifts[shifts.size / 2] <= 1_000 + abs(durationMs - other.durationMs)
    }
}

/**
 * O acervo é aberto e tem letras com o tempo errado, que começam durante a introdução. Entre as
 * versões da música, ficam de fora as que contradizem a maioria; das outras, vale a de duração mais próxima.
 */
private fun chooseTimed(rows: List<TimedRow>): TimedRow? {
    val votes = rows.associateWith { a -> rows.count { it === a || a.agrees(it) } }
    // Durações diferentes costumam ser outra gravação, com os versos em outros momentos.
    val close = rows.filter { it.gap <= 5_000 }
    val most = close.maxOfOrNull(votes::getValue) ?: return null
    return close.filter { votes.getValue(it) * 2 > most }.minByOrNull { it.gap }
}

private val credit = Regex("^(composi[çc][ãa]o|compositor(es)?|letra e m[úu]sica|written by|lyrics by|composed by|music by|produced by)\\b.*", RegexOption.IGNORE_CASE)

/** Tira do começo linhas como "Artista - Música" e "Composição: ...", que apareceriam como se fossem cantadas. */
private fun withoutCredits(lrc: String, title: String, artist: String): String {
    val name = comparable(title)
    val by = comparable(artist)
    fun isCredit(line: String): Boolean {
        val text = parseLrc(line).firstOrNull()?.text ?: return false
        val plain = comparable(text)
        return credit.matches(text) || (name.isNotEmpty() && by.isNotEmpty() && name in plain && by in plain && plain.length <= name.length + by.length + 6)
    }
    val lines = lrc.lines()
    return lines.filterIndexed { i, line -> i > 5 || !isCredit(line) }.joinToString("\n")
}
