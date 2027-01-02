package com.adrielmusic.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.util.Locale

/** De que país é um artista. */
@Entity(tableName = "artist_origins")
data class ArtistOrigin(
    /** O nome sem acentos nem maiúsculas ([comparable]). */
    @PrimaryKey val name: String,
    /** Código de duas letras, como "BR"; vazio se ninguém sabe. */
    val country: String = "",
    /** A cidade ou região, como o acervo a escreve. */
    val place: String = "",
    val kind: Int = UNKNOWN,
    val checkedAt: Long = 0,
) {
    companion object {
        const val UNKNOWN = 0
        /** A pessoa nasceu lá. */
        const val BORN = 1
        /** O grupo se formou lá. */
        const val FORMED = 2
        /** O país da carreira: o do nascimento não está nos acervos. */
        const val LINKED = 3
        /** A pessoa que usa o app escolheu. */
        const val CHOSEN = 4
        /** Em [checkedAt]: já tem o país, mas a cidade e os integrantes ainda vão ser procurados. */
        const val QUICK = 1L
    }
}

/** Quem faz ou já fez parte de um grupo, e de que país é. */
@Entity(tableName = "band_members", primaryKeys = ["band", "name"])
data class BandMember(
    /** O nome do grupo, como em [ArtistOrigin.name]. */
    val band: String,
    val name: String,
    val country: String = "",
    val place: String = "",
    /** Os mesmos valores de [ArtistOrigin.kind]. */
    val kind: Int = ArtistOrigin.UNKNOWN,
    /** "vocal, guitarra". */
    val roles: String = "",
    val isFormer: Boolean = false,
    val position: Int = 0,
) {
    val origin get() = when {
        country.isEmpty() -> "País não encontrado"
        kind == ArtistOrigin.BORN -> if (place.isEmpty()) countryName(country) else "${countryName(country)}, nasceu em $place"
        else -> "${countryName(country)} (país da carreira)"
    }
}

/** Um artista em seu país, com as músicas dele na biblioteca. */
data class PlacedArtist(val name: String, val origin: ArtistOrigin?, val songs: List<Song>) {
    val detail get() = when (origin?.kind) {
        ArtistOrigin.BORN -> if (origin.place.isEmpty()) "Nasceu neste país" else "Nasceu em ${origin.place}"
        ArtistOrigin.FORMED -> if (origin.place.isEmpty()) "Grupo formado neste país" else "Grupo formado em ${origin.place}"
        ArtistOrigin.LINKED -> if (origin.checkedAt == ArtistOrigin.QUICK) "País da carreira; procurando o de nascimento" else "País da carreira; o de nascimento não foi encontrado"
        ArtistOrigin.CHOSEN -> "País escolhido por você"
        else -> ""
    }
}

data class CountryArtists(val code: String, val artists: List<PlacedArtist>) {
    val name get() = countryName(code)
}

/** [waiting] ainda vão ser procurados; [unknown] não foram encontrados. */
data class WorldArtists(val countries: List<CountryArtists> = emptyList(), val unknown: List<PlacedArtist> = emptyList(), val waiting: Int = 0, val loaded: Boolean = false) {
    val total get() = countries.sumOf { it.artists.size }
}

fun countryName(code: String): String = Locale("", code).getDisplayCountry(Locale("pt", "BR"))

/** "BR" vira a bandeira do Brasil nos aparelhos que a desenham. */
fun flagOf(code: String): String = if (code.length == 2 && code.all { it in 'A'..'Z' }) code.map { String(Character.toChars(0x1F1E6 + (it - 'A'))) }.joinToString("") else ""

/** Territórios que o mapa desenha junto com o país a que pertencem. */
private val territories = mapOf("GF" to "FR", "GP" to "FR", "MQ" to "FR", "RE" to "FR", "YT" to "FR", "BQ" to "NL", "SJ" to "NO", "BV" to "NO", "GI" to "GB", "CC" to "AU", "CX" to "AU", "TK" to "NZ", "UM" to "US")
fun onTheMap(code: String) = territories[code] ?: code

private val featured = Regex("""\s*[(\[]?\s*\b(?:feat|ft|featuring|part)\b\.?\s*""", RegexOption.IGNORE_CASE)
private val together = Regex("""\s*[,;/]\s*|\s+[&+×]\s+|\s+(?:x|vs\.?|with|com)\s+""", RegexOption.IGNORE_CASE)

/**
 * Os artistas de um crédito: "Lia, Caetê feat. Rui" são três. "Tyler, The Creator" é um só, e para saber isso o nome inteiro é
 * procurado primeiro. [ask] recebe os nomes que ainda faltam procurar.
 */
fun creditedArtists(credit: String, known: Map<String, ArtistOrigin>, ask: (String) -> Unit = {}): List<String> {
    val parts = credit.split(featured).map { it.trim().trimEnd(')', ']').trim() }.filter { it.isNotEmpty() }
    return parts.flatMap { part ->
        val inside = part.split(together).map(String::trim).filter { comparable(it).isNotEmpty() }
        val whole = known[comparable(part)]
        when {
            comparable(part).isEmpty() -> emptyList()
            whole == null -> { ask(part); listOf(part) }
            whole.country.isNotEmpty() || inside.size < 2 -> listOf(part)
            else -> inside.onEach { if (comparable(it) !in known) ask(it) }
        }
    }.distinctBy(::comparable)
}

/** Quem ainda precisa ser procurado. O que não foi achado é tentado de novo depois de um mês. */
fun artistsToPlace(credits: Collection<String>, known: Map<String, ArtistOrigin>, now: Long): List<String> {
    val fresh = known.filterValues { it.kind != ArtistOrigin.UNKNOWN || now - it.checkedAt < 30 * 86_400_000L }
    return buildList { credits.forEach { creditedArtists(it, fresh, ::add) } }.distinctBy(::comparable)
}

fun worldArtists(songs: List<Song>, origins: List<ArtistOrigin>): WorldArtists {
    val known = origins.associateBy { it.name }
    val waiting = HashSet<String>()
    val names = HashMap<String, String>()
    val byArtist = LinkedHashMap<String, MutableList<Song>>()
    val credited = HashMap<String, List<String>>()
    for (song in songs) for (name in credited.getOrPut(song.artist) { creditedArtists(song.artist, known) { waiting += comparable(it) } }) {
        val key = comparable(name)
        names.putIfAbsent(key, name)
        byArtist.getOrPut(key) { mutableListOf() } += song
    }
    val placed = byArtist.filterKeys { it !in waiting }.map { (key, list) -> PlacedArtist(names.getValue(key), known[key], list) }.sortedWith(compareByDescending<PlacedArtist> { it.songs.size }.thenBy { it.name.lowercase() })
    val (found, unknown) = placed.partition { !it.origin?.country.isNullOrEmpty() }
    val countries = found.groupBy { onTheMap(it.origin!!.country) }.map { CountryArtists(it.key, it.value) }.sortedWith(compareByDescending<CountryArtists> { it.artists.size }.thenBy { it.name })
    return WorldArtists(countries, unknown, waiting.size, loaded = true)
}
