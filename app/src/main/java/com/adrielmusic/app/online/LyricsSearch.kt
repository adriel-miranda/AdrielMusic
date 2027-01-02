package com.adrielmusic.app.online

import android.net.Uri
import com.adrielmusic.app.data.LyricLine
import com.adrielmusic.app.data.TitleKey
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.parseLrc
import com.adrielmusic.app.playback.originalsOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/** Letras do LRCLIB, um acervo aberto e sem cadastro. Só o título e o artista são enviados. */
object LyricsSearch {
    /** Nulo quando o acervo não tem a letra. */
    suspend fun find(title: String, artist: String, durationMs: Long): FoundLyrics? = withContext(Dispatchers.IO) {
        val exact = pickLyrics(ask(TitleKey(title).display, artist), title, artist, durationMs)
        if (exact?.synced != null) return@withContext exact
        // A mesma música costuma estar no acervo com o título escrito de outro jeito.
        for (part in titleParts(title, artist)) {
            // Primeiro com o artista do arquivo; depois só pela música, porque o nome dele pode estar em outra escrita.
            for (by in listOf(artist, null)) {
                val other = try { ask(part, by) } catch (e: Exception) { if (exact == null) throw e else return@withContext exact }
                pickRetitled(other, part, title, artist, durationMs, exact?.text)?.let { return@withContext it }
            }
        }
        // O nome do artista pode estar escrito com uma letra diferente no arquivo ou no acervo.
        exact ?: pickLyrics(ask(TitleKey(title).display, null), title, artist, durationMs, nearArtist = true)
    }

    /** O arquivo não diz quem canta: só o título inteiro e a duração, juntos, mostram que é a mesma música. */
    suspend fun findByTitle(title: String, durationMs: Long): FoundLyrics? = withContext(Dispatchers.IO) {
        if (' ' !in TitleKey(title).name) null else pickByTitle(ask(TitleKey(title).display, null), title, durationMs)
    }

    /** A letra pelo nome que a música tem nas lojas; a gravação já foi reconhecida por quem chama. */
    suspend fun findOfficial(title: String, artist: String, durationMs: Long): FoundLyrics? = withContext(Dispatchers.IO) {
        val json = ask(TitleKey(title).display, artist)
        pickLyrics(json, title, artist, durationMs) ?: pickOtherTake(json, title, artist, durationMs)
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

internal fun pickByTitle(json: String, title: String, durationMs: Long): FoundLyrics? {
    val wanted = TitleKey(title)
    if (durationMs <= 0 || ' ' !in wanted.name) return null
    val rows = JSONArray(json)
    fun JSONObject.string(key: String) = if (isNull(key)) "" else optString(key).trim()
    val same = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.filter { row ->
        val name = TitleKey(row.string("trackName"))
        name.name == wanted.name && name.version == wanted.version && abs(row.optDouble("duration", 0.0) * 1000 - durationMs) <= 1_500 && row.string("plainLyrics").isNotEmpty()
    }
    // Dois artistas com o mesmo título e a mesma duração: não dá para saber qual é.
    if (same.map { comparable(it.string("artistName")) }.distinct().let { names -> names.any { a -> names.any { b -> a != b && !sharesName(a, b) } } }) return null
    val best = same.sortedBy { parseLrc(it.string("syncedLyrics")).size <= 1 }.firstOrNull() ?: return null
    return FoundLyrics(best.string("plainLyrics"), best.string("syncedLyrics").takeIf { parseLrc(it).size > 1 }?.let { withoutCredits(it, title, best.string("artistName")) })
}

private val quoted = Regex("[「『“\"]([^「『“\"」』”]+)[」』”\"]")
private val divider = Regex("[|｜:：()（）\\[\\]【】〈〉《》「」『』\"“”]|\\s[-–—/／]\\s")
/** Pedaços de título de vídeo que não dizem nada sobre a música. */
private val label = Regex("(the |full |official |oficial |clipe |lyrics? |music |video |vídeo |mv |m v |pv |hd |hq |4k |audio |áudio |teaser |ver |version |visualizer |legendado |letra |tradu[cç][aã]o |com |e )+", RegexOption.IGNORE_CASE)

private fun pieces(title: String) = title.split(divider).map { it.trim() }.filter { p -> comparable(p).let { it.isNotEmpty() && !label.matches("$it ") } }

private fun sharesName(a: String, b: String) = a.isNotEmpty() && b.isNotEmpty() && (" $a " in " $b " || " $b " in " $a ")

/**
 * "Rap do Fulano: O Título | Canal" tem três partes; valem as que ainda dizem alguma coisa sozinhas. Primeiro o que está
 * entre aspas ou 「」, que costuma ser o nome da música, e depois as maiores.
 */
internal fun titleParts(title: String, artist: String = ""): List<String> {
    val whole = comparable(TitleKey(title).display)
    val by = comparable(artist)
    val all = pieces(title)
    val marked = quoted.findAll(title).map { it.groupValues[1].trim() }.toSet()
    // "Artista - Música": com o nome do artista ao lado, até uma palavra só é um título.
    val beside = all.any { sharesName(comparable(it), by) }
    return all.filter { part ->
        val p = comparable(part)
        p != whole && p != by && when {
            foreignScript(p) != null -> p.length >= 2
            part in marked || beside -> p.length >= 3
            else -> p.length >= 8 && ' ' in p
        }
    }.sortedWith(compareBy({ it !in marked }, { -it.length })).distinct().take(2)
}

/**
 * A mesma música com outro título. Com a letra na mão ([text]), só serve a versão com tempo em que a maior parte dos
 * versos é igual; sem ela, a que tem no título a mesma parte e dura o mesmo.
 */
internal fun pickRetitled(json: String, part: String, title: String, artist: String, durationMs: Long, text: String?): FoundLyrics? {
    if (durationMs <= 0) return null
    val rows = JSONArray(json)
    val version = TitleKey(title).version
    val wantedPart = comparable(part)
    // O título costuma trazer o artista também, às vezes em outra escrita: 美波「カワキヲアメク」MV, de Minami.
    val wantedArtists = listOf(comparable(artist)) + pieces(title).map(::comparable).filter { it != wantedPart && it.length >= 2 }
    val known = text?.lines()?.map(::comparable)?.filter { it.isNotEmpty() }?.toSet()
    fun JSONObject.string(key: String) = if (isNull(key)) "" else optString(key).trim()
    return (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.mapNotNull { row ->
        val by = comparable(row.string("artistName"))
        val gap = abs(row.optDouble("duration", 0.0) * 1000 - durationMs)
        val lines = parseLrc(row.string("syncedLyrics"))
        val plain = row.string("plainLyrics").ifEmpty { lines.joinToString("\n") { it.text } }
        val fits = wantedArtists.any { sharesName(by, it) } && TitleKey(row.string("trackName")).version == version && plain.isNotBlank() &&
            if (known != null) {
                val verses = lines.map { comparable(it.text) }.filter { it.isNotEmpty() }.toSet()
                gap <= 5_000 && verses.size > 1 && verses.count { it in known } >= maxOf(verses.size, known.size) * 0.6
            } else gap <= 2_500 && namesPart(row.string("trackName"), wantedPart)
        if (fits) Triple(lines.size > 1, gap, FoundLyrics(plain, row.string("syncedLyrics").takeIf { lines.size > 1 }?.let { withoutCredits(it, title, artist) })) else null
    }.sortedWith(compareBy({ !it.first }, { it.second })).firstOrNull()?.third
}

/** Uma palavra só precisa ser o título, e não estar perdida no meio de outro. */
private fun namesPart(trackName: String, part: String): Boolean {
    val name = comparable(trackName)
    return if (' ' in part) " $part " in " $name " else name == part || TitleKey(trackName).name == part || pieces(trackName).any { comparable(it) == part }
}

/**
 * Passa os tempos de [lrc] para os versos de uma letra escrita de outro jeito, sem mudar nenhum. Nulo se as duas não
 * parecem ser a mesma letra.
 */
internal fun timesFrom(lrc: String, verses: List<String>): String? {
    val lines = parseLrc(lrc).filter { it.text.any(Char::isLetter) }
    fun key(text: String) = comparable(Normalizer.normalize(text, Normalizer.Form.NFKC)).replace(" ", "")
    val timed = lines.map { key(it.text) }
    val own = verses.map(::key)
    fun same(a: String, b: String) = a.isNotEmpty() && (a == b || almostSame(a, b) || minOf(a.length, b.length) >= 6 && minOf(a.length, b.length) * 2 >= maxOf(a.length, b.length) && (a in b || b in a))
    // A maior sequência de versos iguais, na ordem, para um refrão não receber o tempo do outro.
    val best = Array(own.size + 1) { IntArray(timed.size + 1) }
    for (i in own.indices.reversed()) for (j in timed.indices.reversed()) {
        best[i][j] = maxOf(best[i + 1][j], best[i][j + 1], if (same(own[i], timed[j])) best[i + 1][j + 1] + 1 else 0)
    }
    val at = arrayOfNulls<Long>(own.size)
    var i = 0
    var j = 0
    while (i < own.size && j < timed.size) when {
        same(own[i], timed[j]) && best[i][j] == best[i + 1][j + 1] + 1 -> at[i++] = lines[j++].timeMs
        best[i + 1][j] >= best[i][j + 1] -> i++
        else -> j++
    }
    val originals = originalsOf(verses)
    val sung = verses.indices.filter { originals[it] == null && own[it].isNotEmpty() }
    val matched = at.count { it != null }
    if (matched < 2 || matched < timed.size * 0.6 || sung.count { at[it] != null } < sung.size * 0.6) return null
    for (v in verses.indices) originals[v]?.let { at[v] = at[it] }
    // Um verso dividido de outro jeito fica entre os vizinhos.
    var v = 0
    while (v < at.size) {
        if (at[v] != null) { v++; continue }
        var end = v
        while (end < at.size && at[end] == null) end++
        val from = at.getOrNull(v - 1)
        val to = at.getOrNull(end)
        for (k in v until end) at[k] = when {
            from != null && to != null -> from + (to - from) * (k - v + 1) / (end - v + 1)
            else -> from ?: to
        }
        v = end
    }
    // As pausas do acervo continuam valendo.
    val rests = parseLrc(lrc).filter { it.text.isEmpty() }.map { it.timeMs }
    val all = verses.indices.map { at[it]!! to verses[it] } + rests.filter { rest -> at.none { it == rest } }.map { it to "" }
    return all.sortedBy { it.first }.joinToString("\n") { (ms, text) -> "[%02d:%02d.%03d]%s".format(Locale.ROOT, ms / 60_000, ms / 1000 % 60, ms % 1000, text) }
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

/**
 * A mesma música em outra gravação, ao vivo ou de estúdio: os versos são os mesmos, mas o tempo deles só vale quando a
 * duração também é a mesma.
 */
internal fun pickOtherTake(json: String, title: String, artist: String, durationMs: Long): FoundLyrics? {
    val takes = setOf("live", "acoustic")
    val wanted = TitleKey(title)
    val by = comparable(artist)
    if (!takes.containsAll(wanted.version)) return null
    val rows = JSONArray(json)
    fun JSONObject.string(key: String) = if (isNull(key)) "" else optString(key).trim()
    val (row, gap) = (0 until rows.length()).mapNotNull { rows.optJSONObject(it) }.filter { row ->
        val key = TitleKey(row.string("trackName"))
        key.name == wanted.name && takes.containsAll(key.version) && sharesName(comparable(row.string("artistName")), by) && row.string("plainLyrics").isNotEmpty()
    }.map { it to abs(it.optDouble("duration", 0.0) * 1000 - durationMs) }.minByOrNull { it.second } ?: return null
    val timed = row.string("syncedLyrics").takeIf { gap <= 1_500 && parseLrc(it).size > 1 }
    return FoundLyrics(row.string("plainLyrics"), timed?.let { withoutCredits(it, title, artist) })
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
