package com.adrielmusic.app.data

/** Como o gênero de uma música foi definido. A escolha da pessoa nunca é trocada pelo app. */
object GenreState {
    /** Falta ler o gênero gravado no arquivo. */
    const val NEW = 0
    /** O arquivo não informa; falta procurar pelo artista. */
    const val SEARCH = 1
    const val AUTO = 2
    const val CHOSEN = 3
}

/** Um gênero da biblioteca; sem nome, reúne as músicas ainda sem gênero. */
data class Genre(val name: String, val songs: List<Song>) {
    val displayName get() = name.ifBlank { NO_GENRE }
    val artworkPath get() = songs.firstNotNullOfOrNull { it.artworkPath }
}

const val NO_GENRE = "Sem gênero"

/** Os mais usados, oferecidos na escolha. */
val GENRES = listOf(
    "Axé", "Blues", "Bossa nova", "Clássica", "Country", "Eletrônica", "Folk", "Forró", "Funk", "Gospel", "Indie", "Infantil", "Jazz", "K-pop", "Latina", "Lo-fi",
    "Metal", "MPB", "Pagode", "Phonk", "Piseiro", "Pop", "Punk", "R&B", "Rap", "Reggae", "Reggaeton", "Rock", "Samba", "Sertanejo", "Soul", "Trap", "Trilha sonora",
)

/** Dizem o gênero em qualquer lugar do texto: "música sertaneja universitária", "samba rock". A ordem importa. */
private val phrases = listOf(
    "soundtrack" to "Trilha sonora", "trilha sonora" to "Trilha sonora", "original score" to "Trilha sonora",
    "gospel" to "Gospel", "worship" to "Gospel", "louvor" to "Gospel", "christian" to "Gospel", "religious" to "Gospel", "religiosa" to "Gospel",
    "children" to "Infantil", "childrens" to "Infantil", "kids" to "Infantil", "infantil" to "Infantil",
    "k pop" to "K-pop", "kpop" to "K-pop", "korean pop" to "K-pop", "lo fi" to "Lo-fi", "lofi" to "Lo-fi", "chillhop" to "Lo-fi",
    "bossa nova" to "Bossa nova", "mpb" to "MPB", "musica popular brasileira" to "MPB", "tropicalia" to "MPB",
    "sertanejo" to "Sertanejo", "sertaneja" to "Sertanejo", "agronejo" to "Sertanejo", "piseiro" to "Piseiro", "pisadinha" to "Piseiro",
    "forro" to "Forró", "axe" to "Axé", "pagode" to "Pagode", "samba" to "Samba", "reggaeton" to "Reggaeton", "phonk" to "Phonk",
    "r and b" to "R&B", "rnb" to "R&B", "r n b" to "R&B", "rhythm and blues" to "R&B",
    "drum and bass" to "Eletrônica", "drum n bass" to "Eletrônica", "hip hop" to "Rap", "big band" to "Jazz",
)

/** Em inglês, o gênero vem no fim: "funk rock" é rock e "rap metal" é metal. */
private val words = mapOf(
    "Rock" to "rock grunge shoegaze emo britpop alternative alternativo alternativa", "Metal" to "metal metalcore deathcore djent thrash", "Punk" to "punk hardcore",
    "Pop" to "pop synthpop electropop", "Rap" to "rap hiphop drill", "Trap" to "trap", "Soul" to "soul motown", "Funk" to "funk", "Blues" to "blues",
    "Jazz" to "jazz swing bebop", "Country" to "country americana bluegrass", "Folk" to "folk", "Indie" to "indie", "Reggae" to "reggae ska dub dancehall",
    "Latina" to "latin latino latina salsa bachata cumbia bolero tango flamenco mariachi", "Clássica" to "classical classica erudita orchestral opera baroque symphony",
    "Eletrônica" to "electronic electronica eletronica eletronico edm house techno trance dubstep dance eurodance electro ambient synthwave hardstyle disco rave",
).flatMap { (name, list) -> list.split(' ').map { it to name } }.toMap()

private val known = GENRES.associateBy(::comparable)

/** O gênero que as pessoas reconhecem em um texto como "Nu Metal", "Hip-Hop/Rap" ou "sertanejo universitário". */
internal fun knownGenre(text: String): String? {
    val plain = comparable(text)
    known[plain]?.let { return it }
    val padded = " $plain "
    return phrases.firstOrNull { " ${it.first} " in padded }?.second ?: plain.split(' ').asReversed().firstNotNullOfOrNull(words::get)
}

/** Os números do ID3, usados por arquivos antigos: "(17)" é rock. */
private val numbered = (
    "blues,classic rock,country,dance,disco,funk,grunge,hip hop,jazz,metal,new age,oldies,other,pop,r&b,rap,reggae,rock,techno,industrial,alternative,ska,death metal,pranks,soundtrack," +
        "euro techno,ambient,trip hop,vocal,jazz funk,fusion,trance,classical,instrumental,acid,house,game,sound clip,gospel,noise,alternative rock,bass,soul,punk,space,meditative," +
        "instrumental pop,instrumental rock,ethnic,gothic,darkwave,techno industrial,electronic,pop folk,eurodance,dream,southern rock,comedy,cult,gangsta rap,top 40,christian rap,pop funk," +
        "jungle,native american,cabaret,new wave,psychedelic,rave,showtunes,trailer,lo fi,tribal,acid punk,acid jazz,polka,retro,musical,rock and roll,hard rock,folk,folk rock,national folk," +
        "swing,fast fusion,bebop,latin,revival,celtic,bluegrass,avantgarde,gothic rock,progressive rock,psychedelic rock,symphonic rock,slow rock,big band,chorus,easy listening,acoustic," +
        "humour,speech,chanson,opera,chamber music,sonata,symphony,booty bass,primus,porn groove,satire,slow jam,club,tango,samba"
    ).split(',')
private val number = Regex("""\((\d{1,3})\)\s*(.*)|(\d{1,3})""")
private val meaningless = Regex("(?:other|outros?|unknown|desconhecido|genre|genero|default|misc|none|nenhum|music|musica|musicas|audio|podcast|mp3|various|varios|geral|general|.*(?:www|http| com ).*)")

/** O gênero gravado no arquivo. Os que o app não conhece ficam como estão; "Other" e propagandas não contam. */
internal fun genreFromTag(tag: String): String {
    val clean = tag.replace('\u0000', ';').trim()
    val coded = number.matchEntire(clean)?.groupValues
    if (coded != null && coded[2].isBlank()) {
        // O zero é "blues", mas programas antigos o gravam quando não sabem o gênero.
        return (coded[1] + coded[3]).toInt().takeIf { it > 0 }?.let(numbered::getOrNull)?.let(::knownGenre).orEmpty()
    }
    val text = coded?.get(2) ?: clean
    val parts = text.split(';', ',', '|').map(String::trim).filter { comparable(it).let { plain -> plain.isNotEmpty() && !meaningless.matches(plain) } }
    return parts.firstNotNullOfOrNull(::knownGenre) ?: parts.firstOrNull()?.takeIf { it.length <= 30 }?.replaceFirstChar(Char::uppercaseChar).orEmpty()
}

/** O gênero digitado pela pessoa fica como ela escreveu, a não ser que já exista um igual. */
fun typedGenre(text: String, existing: Collection<String>): String {
    val name = text.trim().replace(Regex("\\s+"), " ").take(40)
    val plain = comparable(name)
    return (existing + GENRES).firstOrNull { comparable(it) == plain } ?: name.replaceFirstChar(Char::uppercaseChar)
}

/** O que faz uma música aparecer na pesquisa pelo gênero: "hip hop" acha as de rap, e "eletro" as eletrônicas. */
internal fun genreWords(genre: String): String = when (genre) {
    "" -> ""
    "Rap" -> "rap hip hop hip-hop hiphop"
    "R&B" -> "r&b rnb r and b"
    "K-pop" -> "k-pop kpop k pop"
    "Lo-fi" -> "lo-fi lofi lo fi"
    "Eletrônica" -> "eletronica electronic edm"
    "Trilha sonora" -> "trilha sonora soundtrack"
    "MPB" -> "mpb musica popular brasileira"
    "Clássica" -> "classica musica classica"
    else -> genre
}
