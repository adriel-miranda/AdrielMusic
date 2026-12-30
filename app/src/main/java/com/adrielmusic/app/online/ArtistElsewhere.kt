package com.adrielmusic.app.online

import android.net.Uri
import com.adrielmusic.app.data.TitleKey
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.knownGenre
import com.adrielmusic.app.data.leadArtists
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/**
 * Quem é o artista que não está na Wikipédia. Procura uma biografia no TheAudioDB e, se ninguém escreveu uma, junta em
 * poucas frases o que a Deezer e o MusicBrainz sabem. Só o nome do artista é enviado.
 */
internal class ArtistElsewhere(private val translate: suspend (String) -> String?, private val get: (String) -> String) {
    /** O último acervo que não respondeu. O que foi achado sem ele pode melhorar depois. */
    var failure: IOException? = null
        private set

    private class Listed(val json: JSONObject, val genres: List<String>)

    suspend fun of(artist: String, clues: List<String>, titles: List<String>): ArtistInfo? {
        var deezer = attempt { mainDeezerArtist(listOf(listOf(artist)) + leadArtists(artist, titles), titles, ::json) }
        var albums = deezer?.let { attempt { albums(it.id) } }.orEmpty()
        var top = deezer?.let { attempt { deezerData(json("https://api.deezer.com/artist/${it.id}/top?limit=50")).map { song -> song.optString("title") } } }.orEmpty()
        val mine = titles.mapTo(HashSet()) { TitleKey(it).name }
        if (deezer?.sure == false && (top + albums.map { it.optString("title") }).none { TitleKey(it).name in mine }) {
            // Vários com esse nome e nenhum canta o que está na biblioteca: melhor nada do que a pessoa errada.
            deezer = null; albums = emptyList(); top = emptyList()
        }
        val known = (titles + top + albums.map { it.optString("title") }).mapTo(HashSet()) { TitleKey(it).name }.filterTo(HashSet()) { it.length > 3 }
        val names = if (deezer != null) listOf(deezer.name) else (listOf(artist) + leadArtists(artist, titles).flatten()).distinctBy(::comparable).take(3)
        for (name in names) {
            val listed = attempt { inMusicBrainz(name, deezer?.id, known) }
            attempt { written(name, listed?.json?.optString("id"), clues + known.filter { it.length > 5 }) }?.let { return it }
            if (deezer != null || listed != null) return facts(name, deezer, albums, top, listed)
        }
        return null
    }

    private suspend fun <T> attempt(action: suspend () -> T?): T? =
        try { action() } catch (e: IOException) { failure = e; null } catch (e: JSONException) { failure = IOException(e); null }

    private fun json(address: String) = JSONObject(get(address))

    private fun albums(id: Long): List<JSONObject> {
        val all = mutableListOf<JSONObject>()
        for (part in 0 until 4) {
            val answer = json("https://api.deezer.com/artist/$id/albums?limit=300&index=${all.size}")
            val found = deezerData(answer)
            all += found
            if (found.isEmpty() || all.size >= answer.optInt("total")) return all
        }
        return all
    }

    /** Nomes se repetem: só serve quem tem o mesmo endereço na Deezer ou alguma destas músicas e álbuns. */
    private fun inMusicBrainz(name: String, deezer: Long?, known: Set<String>): Listed? {
        val query = Uri.encode("artist:\"" + name.replace("\\", " ").replace("\"", " ") + "\"")
        val same = json("https://musicbrainz.org/ws/2/artist?fmt=json&limit=10&query=$query").optJSONArray("artists").objects()
            .filter { a -> (listOf(a) + a.optJSONArray("aliases").objects()).any { comparable(it.optString("name")) == comparable(name) } }
        for (one in same.take(3)) {
            val whole = json("https://musicbrainz.org/ws/2/artist/${one.optString("id")}?fmt=json&inc=url-rels+release-groups+tags")
            val linked = deezer != null && whole.optJSONArray("relations").objects().any { it.optJSONObject("url")?.optString("resource").orEmpty().trimEnd('/').endsWith("deezer.com/artist/$deezer") }
            if (!linked && whole.optJSONArray("release-groups").objects().none { TitleKey(it.optString("title")).name in known }) continue
            val genres = whole.optJSONArray("tags").objects().filter { it.optInt("count") > 0 }.sortedByDescending { it.optInt("count") }.mapNotNull { knownGenre(it.optString("name")) }
            return Listed(whole, genres.distinct().take(3))
        }
        return null
    }

    private suspend fun written(name: String, id: String?, clues: List<String>): ArtistInfo? {
        val found = json("https://www.theaudiodb.com/api/v1/json/123/search.php?s=" + Uri.encode(name)).optJSONArray("artists").objects().filter { comparable(it.text("strArtist")) == comparable(name) }
        for (one in found) {
            val portuguese = one.text("strBiographyPT")
            val original = portuguese.ifEmpty { one.text("strBiographyEN").ifEmpty { one.text("strBiography") } }
            // Um texto com endereços é propaganda, e não uma biografia.
            if (original.length < 80 || Regex("https?:|www\\.|\\w\\.com\\b").containsMatchIn(original)) continue
            val whole = " ${comparable(original)} "
            // O código do MusicBrainz diz se é a mesma pessoa. Sem ele, o texto precisa citar uma música ou um álbum.
            val other = one.text("strMusicBrainzID")
            if (if (id != null && other.isNotEmpty()) id != other else clues.none { " $it " in whole }) continue
            val text = shorten(original)
            val translated = if (portuguese.isEmpty()) translate(text) else null
            val kind = listOf(one.text("strGenre"), one.text("intFormedYear").takeIf { it.length == 4 }?.let { "desde $it" }.orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ")
            return ArtistInfo(one.text("strArtist"), kind, translated ?: text, "https://www.theaudiodb.com/artist/${one.text("idArtist")}", if (portuguese.isEmpty()) "en" else "pt", translated != null, source = AUDIO_DB)
        }
        return null
    }

    private suspend fun facts(name: String, deezer: DeezerArtist?, albums: List<JSONObject>, top: List<String>, listed: Listed?): ArtistInfo? {
        val about = listed?.json
        val genres = listed?.genres.orEmpty().ifEmpty {
            albums.maxByOrNull { it.optInt("fans") }?.let { best ->
                attempt { json("https://api.deezer.com/album/${best.optLong("id")}").optJSONObject("genres")?.optJSONArray("data").objects().map { it.optString("name") }.filter { it.isNotEmpty() } }
            }.orEmpty().take(3)
        }
        val kind = when (about?.optString("type")) { "Group" -> "Grupo"; "Orchestra" -> "Orquestra"; "Choir" -> "Coral"; "Person" -> "Artista solo"; else -> "" }
        val country = about?.text("country").orEmpty().takeIf { it.length == 2 && it[0] != 'X' }?.let { Locale("", it).getDisplayCountry(Locale("pt", "BR")) }.orEmpty()
        val began = about?.optJSONObject("life-span")?.text("begin").orEmpty().take(4)
        fun year(album: JSONObject) = album.text("release_date").take(4).takeIf { it.length == 4 && it > "1900" }
        val lines = buildList {
            val place = about?.optJSONObject("begin-area")?.text("name").orEmpty().ifEmpty { country }
            if (place.isNotEmpty()) add("Origem: $place.")
            if (began.length == 4) add(if (kind == "Artista solo") "Nascimento: $began." else "Início: $began.")
            if (genres.isNotEmpty()) add((if (genres.size == 1) "Gênero: " else "Gêneros: ") + genres.joinToString(", ") + ".")
            if (deezer != null && deezer.fans >= 100) add("Fãs na Deezer: ${people(deezer.fans)}.")
            if (albums.isNotEmpty()) add("Lançamentos na Deezer: ${albums.size}" + albums.mapNotNull(::year).minOrNull()?.let { ", o mais antigo de $it" }.orEmpty() + ".")
            val songs = top.distinctBy { TitleKey(it).name }.take(5)
            if (songs.isNotEmpty()) add("Mais ouvidas: " + songs.joinToString(", ") { "“$it”" } + ".")
            val records = albums.filter { it.optString("record_type") == "album" }.distinctBy { TitleKey(it.optString("title")).name }.sortedByDescending { it.text("release_date") }.take(5)
            if (records.isNotEmpty()) add("Álbuns: " + records.joinToString(", ") { a -> "“${a.optString("title")}”" + year(a)?.let { " ($it)" }.orEmpty() } + ".")
        }
        if (lines.isEmpty()) return null
        val page = if (deezer != null) "https://www.deezer.com/artist/${deezer.id}" else "https://musicbrainz.org/artist/${about?.optString("id")}"
        return ArtistInfo(name, listOf(kind, country, genres.firstOrNull().orEmpty()).filter { it.isNotEmpty() }.joinToString(" · ").ifEmpty { "Sobre o artista" }, lines.joinToString("\n"), page, "pt", source = if (deezer != null) DEEZER else MUSIC_BRAINZ)
    }

    companion object {
        const val AUDIO_DB = "TheAudioDB"
        const val DEEZER = "Deezer"
        const val MUSIC_BRAINZ = "MusicBrainz"
    }
}

/** Um resumo de dados, e não uma biografia que alguém escreveu. */
val ArtistInfo.onlyFacts get() = source == ArtistElsewhere.DEEZER || source == ArtistElsewhere.MUSIC_BRAINZ

/** 950, "682 mil", "1,2 milhão", "15 milhões". */
internal fun people(count: Int): String {
    if (count < 1_000) return "$count"
    if (count < 1_000_000) return "${count / 1_000} mil"
    val tenths = count / 100_000
    return (if (tenths % 10 == 0 || tenths >= 100) "${tenths / 10}" else "${tenths / 10},${tenths % 10}") + if (tenths < 20) " milhão" else " milhões"
}

private fun JSONArray?.objects() = this?.let { a -> (0 until a.length()).mapNotNull(a::optJSONObject) }.orEmpty()
private fun JSONObject.text(key: String) = if (isNull(key)) "" else optString(key).trim()
