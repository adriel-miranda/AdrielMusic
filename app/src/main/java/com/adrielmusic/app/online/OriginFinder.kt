package com.adrielmusic.app.online

import android.net.Uri
import com.adrielmusic.app.data.ArtistOrigin
import com.adrielmusic.app.data.BandMember
import com.adrielmusic.app.data.MusicDao
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.TitleKey
import com.adrielmusic.app.data.artistsToPlace
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.creditedArtists
import com.adrielmusic.app.data.songsWithArtist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    /** Uma cidade, estado ou país: o código do país, se ele o diz, e as regiões de que faz parte. */
    private class Area(val code: String?, val parts: List<String>)
    private val areas = HashMap<String, Area>()
    /** O que a busca já trouxe de cada artista, para não pedir de novo nos detalhes. */
    private val picked = HashMap<String, JSONObject>()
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

    /**
     * Procura todos os que faltam. Falso se a internet falhou no meio; o que já foi achado fica guardado. O acervo aceita um pedido
     * por segundo: primeiro vai o país de todos, muitos por pedido, e só depois a cidade exata e os integrantes dos grupos.
     */
    suspend fun run(): Boolean = withContext(Dispatchers.IO) {
        val later = HashSet<String>()
        try {
            while (true) {
                val songs = dao.allSongs()
                val hard = LinkedHashMap<String, List<JSONObject>>()
                while (true) {
                    val known = dao.origins().associateBy { it.name }
                    val next = artistsToPlace(songs.mapTo(LinkedHashSet()) { it.artist }, known, System.currentTimeMillis()).filter { comparable(it) !in later && it !in hard }.take(TOGETHER)
                    if (next.isEmpty()) break
                    for ((name, same) in searchAll(next)) {
                        val quick = same.firstOrNull()?.takeIf { isSure(same) }?.let { artist -> originOf(artist)?.also { picked[comparable(name)] = artist } }
                        if (quick == null) hard[name] = same else save(name, quick, QUICK)
                    }
                }
                if (hard.isEmpty()) break
                search(hard, songs, later)
            }
            details(dao.allSongs())
            later.isEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            false
        }
    }

    private suspend fun save(name: String, origin: ArtistOrigin, at: Long = System.currentTimeMillis(), members: List<BandMember> = emptyList()) =
        dao.foundOrigin(origin.copy(name = comparable(name), checkedAt = at), members)

    /** Os artistas com cada um dos nomes. Quem não aparece no pedido grande pode ter ficado de fora pelo limite: vai em um menor. */
    private suspend fun searchAll(names: List<String>): Map<String, List<JSONObject>> {
        suspend fun ask(some: List<String>) = batch("artist?fmt=json&limit=100&query=" + Uri.encode(some.joinToString(" OR ", transform = ::quoted))).list("artists")
        val answer = ask(names)
        val found = names.associateWithTo(LinkedHashMap()) { named(answer, it) }
        if (names.size > FEW) for (some in names.filter { found.getValue(it).isEmpty() }.chunked(FEW)) {
            val again = ask(some)
            some.forEach { found[it] = named(again, it) }
        }
        return found
    }

    /** Os que não têm o país no acervo, ou que têm o nome de outro artista. As biografias vêm de outros sites, várias ao mesmo tempo. */
    private suspend fun search(hard: Map<String, List<JSONObject>>, songs: List<Song>, later: HashSet<String>) {
        resolve(hard.values.flatten().flatMap(::areasOf))
        var inARow = 0
        val untold = mutableListOf<String>()
        for ((name, same) in hard) try {
            val artist = pick(same, songsWithArtist(songs, name).mapTo(HashSet()) { TitleKey(it.title).name })
            artist?.let { picked[comparable(name)] = it }
            val origin = artist?.let(::originOf)
            if (origin == null) untold += name else save(name, origin, QUICK)
            inARow = 0
        } catch (e: IOException) {
            // Uma falha isolada não segura os outros artistas; três seguidas são da conexão.
            later += comparable(name)
            if (++inARow >= 3) throw e
        }
        for (some in untold.chunked(AT_ONCE)) {
            val told = coroutineScope { some.map { name -> async { try { Result.success(biography(name)) } catch (e: IOException) { Result.failure(e) } } }.awaitAll() }
            if (some.size > 2 && told.all { it.isFailure }) throw IOException()
            some.zip(told).forEach { (name, info) ->
                if (info.isFailure) later += comparable(name)
                else save(name, info.getOrNull()?.let { countryInText(it.summary + ". " + it.text.take(300)) }?.let { ArtistOrigin("", it, "", ArtistOrigin.LINKED) } ?: ArtistOrigin(""), if (comparable(name) in picked) QUICK else System.currentTimeMillis())
            }
        }
    }

    /** A cidade de cada um e os integrantes dos grupos, para quem só teve a busca rápida. */
    private suspend fun details(songs: List<Song>) {
        val origins = dao.origins()
        val known = origins.associateBy { it.name }
        val written = songs.mapTo(LinkedHashSet()) { it.artist }.flatMap { creditedArtists(it, known) }.associateBy(::comparable)
        val groups = mutableListOf<Pair<ArtistOrigin, JSONObject>>()
        for (some in origins.filter { it.checkedAt == QUICK }.chunked(4 * TOGETHER)) {
            val lost = some.filter { it.name !in picked }
            // O app foi fechado antes dos detalhes: procura de novo, pelo nome como está na biblioteca.
            lost.map { written[it.name] ?: it.name }.chunked(TOGETHER).forEach { names -> searchAll(names).forEach { (name, same) ->
                pick(same, songsWithArtist(songs, name).mapTo(HashSet()) { TitleKey(it.title).name })?.let { picked[comparable(name)] = it }
            } }
            resolve(some.mapNotNull { picked[it.name] }.flatMap(::areasOf))
            for (quick in some) {
                val artist = picked[quick.name]
                val exact = artist?.let(::originOf) ?: quick
                if (artist == null || artist.optString("type") == "Person") save(quick.name, exact) else { save(quick.name, exact, QUICK); groups += exact.copy(name = quick.name) to artist }
            }
        }
        for (some in groups.chunked(AT_ONCE)) {
            val members = membersOf(some.map { it.second to it.first.name })
            some.zip(members).forEach { (group, people) -> save(group.first.name, group.first, members = people) }
        }
        picked.clear()
    }

    /** Cada integrante dos grupos, primeiro os de agora, com o lugar em que nasceu. Um pedido por grupo e mais alguns para todos. */
    private suspend fun membersOf(bands: List<Pair<JSONObject, String>>): List<List<BandMember>> {
        val people = bands.map { (artist, _) ->
            val links = batch("artist/${artist.optString("id")}?fmt=json&inc=artist-rels").list("relations").filter { it.optString("type") == "member of band" && it.optString("direction") == "backward" }
            // Quem tocou dois instrumentos, ou saiu e voltou, aparece várias vezes.
            links.groupBy { it.optJSONObject("artist")?.optString("id").orEmpty() }.filterKeys { it.isNotEmpty() }.entries
                .sortedBy { (_, times) -> times.all { it.optBoolean("ended") } }.take(MOST_MEMBERS)
        }
        val known = people.flatten().map { it.key }.distinct().chunked(50).flatMap { ids -> batch("artist?fmt=json&limit=100&query=" + Uri.encode(ids.joinToString(" OR ") { "arid:$it" })).list("artists") }.associateBy { it.optString("id") }
        resolve(known.values.flatMap(::areasOf))
        val calm = Semaphore(AT_ONCE)
        return coroutineScope {
            bands.zip(people).map { (band, list) ->
                list.mapIndexed { i, (id, times) ->
                    async {
                        val short = times[0].getJSONObject("artist")
                        val name = short.optString("name")
                        val from = originOf(known[id] ?: short) ?: calm.withPermit { fromBiography(name, band.second) }
                        val roles = times.flatMap { link -> link.optJSONArray("attributes")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty() }.mapNotNull(::roleName).distinct()
                        BandMember(comparable(band.second), name, from?.country.orEmpty(), from?.place.orEmpty(), from?.kind ?: ArtistOrigin.UNKNOWN, roles.joinToString(", "), times.all { it.optBoolean("ended") }, i)
                    }
                }.awaitAll().distinctBy { it.name }
            }
        }
    }

    /** Só vale a biografia que cita o grupo: um integrante pouco conhecido pode ter o nome de outra pessoa. */
    private suspend fun fromBiography(name: String, band: String): ArtistOrigin? {
        val info = try { biography(name) } catch (_: IOException) { null } ?: return null
        if (comparable(band) !in comparable(info.summary + " " + info.text)) return null
        return countryInText(info.summary + ". " + info.text.take(300))?.let { ArtistOrigin("", it, "", ArtistOrigin.LINKED) }
    }

    private fun quoted(name: String) = "artist:\"" + name.replace("\\", " ").replace("\"", " ") + "\""

    private fun json(path: String) = try { JSONObject(get("https://musicbrainz.org/ws/2/$path")) } catch (e: JSONException) { throw IOException(e) }

    /** Um pedido que vale por muitos merece outra tentativa quando o acervo está ocupado. */
    private suspend fun batch(path: String): JSONObject {
        repeat(4) { try { return json(path) } catch (_: IOException) { pause(2_000L * (it + 1)) } }
        return json(path)
    }

    private fun named(artists: List<JSONObject>, name: String) =
        artists.filter { a -> (listOf(a) + a.list("aliases")).any { comparable(it.optString("name")) == comparable(name) } }
            // Entre artistas de mesmo nome, o mais marcado é o mais conhecido.
            .sortedByDescending { a -> a.votes() }

    private fun JSONObject.votes() = list("tags").sumOf { it.optInt("count").coerceAtLeast(0) }

    /** Só um com o nome, um bem mais conhecido que os outros, ou todos do mesmo país. */
    private fun isSure(same: List<JSONObject>) = same.size < 2 || (same[0].votes() >= 3 && same[0].votes() > same[1].votes() * 2) ||
        same.all { it.optString("country") == same[0].optString("country") && it.optString("country").length == 2 }

    /** Entre vários possíveis, só serve quem gravou uma música que está na biblioteca. */
    private fun pick(same: List<JSONObject>, titles: Set<String>): JSONObject? = if (isSure(same)) same.firstOrNull() else same.take(3).firstOrNull { one ->
        val whole = json("artist/${one.optString("id")}?fmt=json&inc=recordings+release-groups")
        (whole.list("recordings") + whole.list("release-groups")).any { TitleKey(it.optString("title")).name in titles }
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

    private fun areasOf(artist: JSONObject) = listOfNotNull(artist.optJSONObject("begin-area"), artist.optJSONObject("area"))

    /** O país da cidade, subindo pelo que já foi perguntado em [resolve]. */
    private fun countryOf(area: JSONObject): String? = code(area) ?: climb(area.optString("id")).first

    /** O código do país, ou as regiões que ainda faltam perguntar para chegar a ele. */
    private fun climb(id: String): Pair<String?, List<String>> {
        val seen = hashSetOf(id)
        var level = listOf(id)
        repeat(7) {
            level.firstNotNullOfOrNull { areas[it]?.code }?.let { return it to emptyList() }
            val unasked = level.filter { it !in areas }
            if (unasked.isNotEmpty()) return null to unasked
            level = level.flatMap { areas.getValue(it).parts }.filter(seen::add).take(4)
        }
        return null to emptyList()
    }

    /** Descobre o país de todas as cidades juntas: um pedido para as cidades, outro para os estados delas, e assim por diante. */
    private suspend fun resolve(all: List<JSONObject>) {
        val ids = all.filter { code(it) == null }.map { it.optString("id") }.filter { it.isNotEmpty() }.distinct()
        repeat(7) {
            val unasked = ids.flatMap { climb(it).second }.distinct()
            if (unasked.isEmpty()) return
            for (some in unasked.chunked(50)) {
                for (area in batch("area?fmt=json&limit=100&query=" + Uri.encode(some.joinToString(" OR ") { "aid:$it" })).list("areas")) {
                    val above = area.list("relation-list").flatMap { it.list("relations") }.filter { it.optString("type") == "part of" && it.optString("direction") == "backward" && !it.optBoolean("ended") }.mapNotNull { it.optJSONObject("area") }
                    above.forEach { one -> code(one)?.let { areas[one.optString("id")] = Area(it, emptyList()) } }
                    areas[area.optString("id")] = Area(code(area), above.map { it.optString("id") }.filter { it.isNotEmpty() })
                }
                some.forEach { areas.putIfAbsent(it, Area(null, emptyList())) }
            }
        }
    }

    /** "BR", de um país, ou o começo de "BR-SP", de um estado. */
    private fun code(area: JSONObject): String? = listOf("iso-3166-1-codes", "iso-3166-2-codes").firstNotNullOfOrNull { key -> area.optJSONArray(key)?.optString(0)?.take(2)?.takeIf(::isCountry) }

    private companion object {
        const val TOGETHER = 25
        const val FEW = 5
        /** Biografias ao mesmo tempo, e grupos por vez. */
        const val AT_ONCE = 6
        const val QUICK = ArtistOrigin.QUICK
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
