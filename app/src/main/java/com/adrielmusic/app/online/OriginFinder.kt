package com.adrielmusic.app.online

import android.net.Uri
import com.adrielmusic.app.data.ArtistOrigin
import com.adrielmusic.app.data.BandMember
import com.adrielmusic.app.data.MusicDao
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.TitleKey
import com.adrielmusic.app.data.artistsToPlace
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.songsWithArtist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException

/**
 * Descobre em que país cada artista nasceu, ou em que país o grupo se formou, no MusicBrainz. Quem não está lá é procurado na
 * biografia, que diz "cantora brasileira". Só o nome do artista é enviado.
 */
class OriginFinder(
    private val dao: MusicDao, private val enabled: Flow<Boolean>,
    /** A biografia do artista, ou nada. Lança [IOException] sem internet. */
    private val biography: suspend (String) -> ArtistInfo?,
    private val get: (String) -> String = ::download,
    private val pause: suspend (Long) -> Unit = { delay(it) },
) {
    /** O país de cada cidade já vista. */
    private val areas = HashMap<String, String>()
    private var watching = false

    fun watch(scope: CoroutineScope) {
        if (watching) return
        watching = true
        scope.launch {
            combine(dao.observeSongs().map { songs -> songs.mapTo(HashSet()) { it.artist } }.distinctUntilChanged(), enabled.distinctUntilChanged()) { artists, on -> artists.takeIf { on } }.collectLatest { artists ->
                if (artists.isNullOrEmpty()) return@collectLatest
                // Depois dos gêneros e da capa, que usam os mesmos acervos e fazem mais falta.
                pause(5_000)
                var wait = 30_000L
                while (!run()) { pause(wait); wait = (wait * 2).coerceAtMost(15 * 60_000L) }
            }
        }
    }

    /** Procura todos os que faltam. Falso se a internet falhou no meio; o que já foi achado fica guardado. */
    suspend fun run(): Boolean = withContext(Dispatchers.IO) {
        // Uma falha isolada não segura os outros artistas; três seguidas são da conexão.
        val later = HashSet<String>()
        var inARow = 0
        try {
            while (true) {
                val songs = dao.allSongs()
                val known = dao.origins().associateBy { it.name }
                val next = artistsToPlace(songs.mapTo(LinkedHashSet()) { it.artist }, known, System.currentTimeMillis()).filter { comparable(it) !in later }.take(TOGETHER)
                if (next.isEmpty()) return@withContext later.isEmpty()
                val query = next.joinToString(" OR ", transform = ::quoted)
                val answer = json("artist?fmt=json&limit=${(15 * next.size).coerceAtMost(100)}&query=" + Uri.encode(query)).list("artists")
                for (name in next) try {
                    val (found, members) = search(name, answer, next.size == 1, songs)
                    dao.foundOrigin(found.copy(name = comparable(name), checkedAt = System.currentTimeMillis()), members)
                    inARow = 0
                } catch (e: IOException) {
                    later += comparable(name)
                    if (++inARow >= 3) throw e
                }
            }
            @Suppress("UNREACHABLE_CODE") false
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            false
        }
    }

    private suspend fun search(name: String, answer: List<JSONObject>, alone: Boolean, songs: List<Song>): Pair<ArtistOrigin, List<BandMember>> {
        var same = named(answer, name)
        // Em um pedido com vários nomes pode faltar algum.
        if (same.isEmpty() && !alone) same = named(json("artist?fmt=json&limit=15&query=" + Uri.encode(quoted(name))).list("artists"), name)
        val titles = songsWithArtist(songs, name).mapTo(HashSet()) { TitleKey(it.title).name }
        val artist = pick(same, titles)
        val members = artist?.let { membersOf(it, name) }.orEmpty()
        artist?.let(::originOf)?.let { return it to members }
        val told = biography(name)?.let { countryInText(it.summary + ". " + it.text.take(300)) }
        return (if (told == null) ArtistOrigin("") else ArtistOrigin("", told, "", ArtistOrigin.LINKED)) to members
    }

    /** Cada integrante do grupo, primeiro os de agora, com o lugar em que nasceu. São dois pedidos, qualquer que seja o tamanho do grupo. */
    private suspend fun membersOf(artist: JSONObject, band: String): List<BandMember> {
        if (artist.optString("type") == "Person") return emptyList()
        val links = json("artist/${artist.optString("id")}?fmt=json&inc=artist-rels").list("relations").filter { it.optString("type") == "member of band" && it.optString("direction") == "backward" }
        // Quem tocou dois instrumentos, ou saiu e voltou, aparece várias vezes.
        val people = links.groupBy { it.optJSONObject("artist")?.optString("id").orEmpty() }.filterKeys { it.isNotEmpty() }.entries
            .sortedBy { (_, times) -> times.all { it.optBoolean("ended") } }.take(MOST_MEMBERS)
        if (people.isEmpty()) return emptyList()
        val known = json("artist?fmt=json&limit=100&query=" + Uri.encode(people.joinToString(" OR ") { "arid:" + it.key })).list("artists").associateBy { it.optString("id") }
        return people.mapIndexed { i, (id, times) ->
            val short = times[0].getJSONObject("artist")
            val name = short.optString("name")
            val from = originOf(known[id] ?: short) ?: fromBiography(name, band)
            val roles = times.flatMap { link -> link.optJSONArray("attributes")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty() }.mapNotNull(::roleName).distinct()
            BandMember(comparable(band), name, from?.country.orEmpty(), from?.place.orEmpty(), from?.kind ?: ArtistOrigin.UNKNOWN, roles.joinToString(", "), times.all { it.optBoolean("ended") }, i)
        }.distinctBy { it.name }
    }

    /** Só vale a biografia que cita o grupo: um integrante pouco conhecido pode ter o nome de outra pessoa. */
    private suspend fun fromBiography(name: String, band: String): ArtistOrigin? {
        val info = try { biography(name) } catch (_: IOException) { null } ?: return null
        if (comparable(band) !in comparable(info.summary + " " + info.text)) return null
        return countryInText(info.summary + ". " + info.text.take(300))?.let { ArtistOrigin("", it, "", ArtistOrigin.LINKED) }
    }

    private fun quoted(name: String) = "artist:\"" + name.replace("\\", " ").replace("\"", " ") + "\""

    private fun json(path: String) = try { JSONObject(get("https://musicbrainz.org/ws/2/$path")) } catch (e: JSONException) { throw IOException(e) }

    private fun named(artists: List<JSONObject>, name: String) =
        artists.filter { a -> (listOf(a) + a.list("aliases")).any { comparable(it.optString("name")) == comparable(name) } }
            // Entre artistas de mesmo nome, o mais marcado é o mais conhecido.
            .sortedByDescending { a -> a.votes() }

    private fun JSONObject.votes() = list("tags").sumOf { it.optInt("count").coerceAtLeast(0) }

    /** Com vários de mesmo nome e nenhum bem mais conhecido, só serve quem gravou uma música que está na biblioteca. */
    private fun pick(same: List<JSONObject>, titles: Set<String>): JSONObject? {
        if (same.size < 2) return same.firstOrNull()
        if (same[0].votes() >= 3 && same[0].votes() > same[1].votes() * 2) return same[0]
        if (same.all { it.optString("country") == same[0].optString("country") && it.optString("country").length == 2 }) return same[0]
        return same.take(3).firstOrNull { one ->
            val whole = json("artist/${one.optString("id")}?fmt=json&inc=recordings+release-groups")
            (whole.list("recordings") + whole.list("release-groups")).any { TitleKey(it.optString("title")).name in titles }
        }
    }

    private fun originOf(artist: JSONObject): ArtistOrigin? {
        val person = artist.optString("type") == "Person"
        val start = artist.optJSONObject("begin-area")
        val country = artist.optString("country").takeIf(::isCountry)
        val kind = if (person) ArtistOrigin.BORN else ArtistOrigin.FORMED
        start?.let { countryOf(it) }?.let { code -> return ArtistOrigin("", code, if (start.optString("type") == "Country") "" else start.optString("name"), kind) }
        val linked = country ?: artist.optJSONObject("area")?.let { countryOf(it) } ?: return null
        return ArtistOrigin("", linked, "", if (person || artist.optString("type").isEmpty()) ArtistOrigin.LINKED else ArtistOrigin.FORMED)
    }

    /** Sobe da cidade para o estado e para o país. */
    private fun countryOf(area: JSONObject): String? {
        val id = area.optString("id").ifEmpty { return null }
        areas[id]?.let { return it.ifEmpty { null } }
        code(area)?.let { areas[id] = it; return it }
        val seen = hashSetOf(id)
        var level = listOf(id)
        for (step in 1..6) {
            val above = mutableListOf<JSONObject>()
            for (one in level.take(2)) {
                val whole = json("area/${Uri.encode(one)}?fmt=json&inc=area-rels")
                code(whole)?.let { areas[id] = it; return it }
                above += whole.list("relations").filter { it.optString("type") == "part of" && it.optString("direction") == "backward" && !it.optBoolean("ended") }.mapNotNull { it.optJSONObject("area") }
            }
            above.firstNotNullOfOrNull(::code)?.let { areas[id] = it; return it }
            level = above.map { it.optString("id") }.filter { it.isNotEmpty() && seen.add(it) }
            if (level.isEmpty()) break
        }
        areas[id] = ""
        return null
    }

    /** "BR", de um país, ou o começo de "BR-SP", de um estado. */
    private fun code(area: JSONObject): String? = listOf("iso-3166-1-codes", "iso-3166-2-codes").firstNotNullOfOrNull { key -> area.optJSONArray(key)?.optString(0)?.take(2)?.takeIf(::isCountry) }

    private companion object {
        const val TOGETHER = 8
        /** Uma orquestra tem centenas. */
        const val MOST_MEMBERS = 40
    }
}

private fun roleName(role: String): String? = when (role) {
    "vocals", "lead vocals" -> "vocal"
    "background vocals" -> "vocal de apoio"
    "rap" -> "rap"
    "guitar", "electric guitar", "lead guitar", "rhythm guitar", "guitars" -> "guitarra"
    "acoustic guitar", "classical guitar" -> "violão"
    "bass", "bass guitar", "electric bass guitar" -> "baixo"
    "drums", "drums (drum set)", "drum machine" -> "bateria"
    "percussion" -> "percussão"
    "keyboard", "synthesizer", "electronic organ" -> "teclado"
    "piano" -> "piano"
    "turntable", "dj" -> "DJ"
    "sampler", "programming" -> "efeitos eletrônicos"
    "violin" -> "violino"
    "cello" -> "violoncelo"
    "saxophone", "tenor saxophone", "alto saxophone" -> "saxofone"
    "trumpet" -> "trompete"
    "accordion" -> "sanfona"
    "harmonica" -> "gaita"
    else -> null
}

private fun JSONObject.list(key: String): List<JSONObject> = optJSONArray(key)?.let { a: JSONArray -> (0 until a.length()).mapNotNull(a::optJSONObject) }.orEmpty()

/** Os códigos com X são do acervo ("Europa", "mundo inteiro"), menos o de Kosovo; os outros são de países que acabaram. */
private fun isCountry(code: String) = code.length == 2 && (code[0] != 'X' || code == "XK") && code !in setOf("SU", "YU", "CS", "DD", "AN")

private val peoples: List<Pair<Regex, String>> = listOf(
    "BR" to "brasileir[oa]s?|brazilian|brasil|brazil", "PT" to "portugues(?:a|as|es)?|portuguese|portugal", "US" to "(?:norte |afro )?american[oa]s?|estadunidenses?|american|estados unidos|united states",
    "GB" to "britanic[oa]s?|ingles(?:a|as|es)?|escoces(?:a|as|es)?|gales(?:a|as|es)?|british|english|scottish|welsh|reino unido|inglaterra|united kingdom", "IE" to "irlandes(?:a|as|es)?|irish|irlanda",
    "CA" to "canadenses?|canadian|canada", "AU" to "australian[oa]s?|australian|australia", "NZ" to "neozelandes(?:a|as|es)?|new zealand|nova zelandia", "JP" to "japones(?:a|as|es)?|japanese|japao|japan",
    "KR" to "sul coreano?s?|sul coreanas?|south korean|coreia do sul|south korea", "CN" to "chines(?:a|as|es)?|chinese", "FR" to "frances(?:a|as|es)?|french", "DE" to "alema(?:o|es|s)?|german", "AT" to "austriac[oa]s?|austrian",
    "CH" to "suic[oa]s?|swiss", "NL" to "holandes(?:a|as|es)?|neerlandes(?:a|as|es)?|dutch", "BE" to "belgas?|belgian", "ES" to "espanh(?:ol|ola|ois|olas)|spanish", "IT" to "italian[oa]s?|italian",
    "SE" to "suec[oa]s?|swedish", "NO" to "noruegues(?:a|as|es)?|norwegian", "DK" to "dinamarques(?:a|as|es)?|danish", "FI" to "finlandes(?:a|as|es)?|finnish", "IS" to "islandes(?:a|as|es)?|icelandic",
    "PL" to "polones(?:a|as|es)?|polac[oa]s?|polish", "RU" to "russ[oa]s?|russian", "UA" to "ucranian[oa]s?|ukrainian", "RO" to "romen[oa]s?|romanian", "GR" to "greg[oa]s?|greek", "TR" to "turc[oa]s?|turkish",
    "AR" to "argentin[oa]s?|argentine|argentinian", "MX" to "mexican[oa]s?|mexican", "CO" to "colombian[oa]s?|colombian", "CL" to "chilen[oa]s?|chilean", "UY" to "uruguai[oa]s?|uruguayan", "PY" to "paraguai[oa]s?|paraguayan",
    "PE" to "peruan[oa]s?|peruvian", "VE" to "venezuelan[oa]s?|venezuelan", "CU" to "cuban[oa]s?|cuban", "PR" to "porto riquenh[oa]s?|puerto rican", "DO" to "dominican[oa]s?", "JM" to "jamaican[oa]s?|jamaican", "BB" to "barbadian[oa]s?|barbadenses?|barbadian",
    "ZA" to "sul african[oa]s?|south african", "NG" to "nigerian[oa]s?|nigerian", "AO" to "angolan[oa]s?|angolan", "MZ" to "mocambican[oa]s?|mozambican", "CV" to "cabo verdian[oa]s?|cape verdean", "IN" to "indian[oa]s?|indian", "IL" to "israelenses?|israeli",
    "PH" to "filipin[oa]s?|filipino", "ID" to "indonesi[oa]s?|indonesian", "TH" to "tailandes(?:a|as|es)?|thai",
).map { (code, words) -> Regex("\\b(?:$words)\\b") to code }

/** O primeiro povo citado: "cantora barbadense", "banda britânica de rock". "Sul-coreano" vem antes de outro que esteja dentro dele. */
internal fun countryInText(text: String): String? {
    val plain = comparable(text)
    return peoples.mapNotNull { (word, code) -> word.find(plain)?.let { it.range to code } }.minWithOrNull(compareBy({ it.first.first }, { -it.first.last }))?.second
}
