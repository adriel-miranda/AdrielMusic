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
        val c = URL("https://lrclib.net/api/search?track_name=${Uri.encode(TitleKey(title).display)}&artist_name=${Uri.encode(artist)}").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("User-Agent", "AdrielMusic (Android)")
            if (c.responseCode != 200) throw HttpException(c.responseCode)
            pickLyrics(c.inputStream.bufferedReader().use { it.readText() }, title, artist, durationMs)
        } finally {
            c.disconnect()
        }
    }
}

/** Letra simples e, quando existe, a versão com o tempo de cada verso (formato LRC). */
data class FoundLyrics(val text: String, val synced: String?)

/** A letra da mesma música, com duração parecida; nada é melhor do que a letra errada. */
internal fun pickLyrics(json: String, title: String, artist: String, durationMs: Long): FoundLyrics? {
    val rows = JSONArray(json)
    val wanted = TitleKey(title)
    val wantedArtist = comparable(artist)
    fun JSONObject.string(key: String) = if (isNull(key)) "" else optString(key).trim()
    val same = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.mapNotNull { row ->
        val key = TitleKey(row.string("trackName"))
        val by = comparable(row.string("artistName"))
        val gap = if (durationMs > 0) abs(row.optDouble("duration", 0.0) * 1000 - durationMs) else 0.0
        val fits = key.name == wanted.name && key.version == wanted.version && by.isNotEmpty() && (" $by " in " $wantedArtist " || " $wantedArtist " in " $by ")
        if (fits && gap <= 8_000) row to gap else null
    }.sortedBy { it.second }
    val timedRows = same.mapNotNull { (row, gap) -> parseLrc(row.string("syncedLyrics")).takeIf { it.size > 1 }?.let { TimedRow(row, gap, it) } }
    val synced = chooseTimed(timedRows)?.row
    val plain = (synced?.takeIf { it.string("plainLyrics").isNotEmpty() } ?: same.firstOrNull { it.first.string("plainLyrics").isNotEmpty() }?.first)?.string("plainLyrics")
    val timed = synced?.string("syncedLyrics")?.let { withoutCredits(it, title, artist) }
    return if (plain == null && timed == null) null else FoundLyrics(plain ?: parseLrc(timed!!).joinToString("\n") { it.text }, timed)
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
