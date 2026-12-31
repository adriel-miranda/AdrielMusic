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

/** O que ainda pode mudar em um gênero que o app encontrou. */
object GenreHint {
    const val NONE = 0
    /** Palpite da IA, que ouviu a música. O gênero do artista, se aparecer, vale mais. */
    const val GUESS = 1
    /** A IA ouviu e não teve certeza. */
    const val UNSURE = 2
    /** Só "Rock" ou "Metal": falta procurar a variação, como nu metal. */
    const val BROAD = 3
    /** Veio só do arquivo, que às vezes erra: falta comparar com o do artista no acervo. */
    const val RECHECK = 4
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

/** As variações do rock, oferecidas à parte na escolha. */
val ROCK_STYLES = listOf(
    "Black metal", "Blues rock", "Britpop", "Death metal", "Deathcore", "Doom metal", "Emo", "Folk metal", "Folk rock", "Funk rock", "Garage rock", "Glam rock", "Grunge", "Hard rock", "Hardcore",
    "Heavy metal", "Indie rock", "J-rock", "Metal alternativo", "Metal gótico", "Metal industrial", "Metal progressivo", "Metal sinfônico", "Metalcore", "Nu metal", "Pop punk", "Pop rock",
    "Post-grunge", "Post-hardcore", "Post-punk", "Post-rock", "Power metal", "Rap metal", "Rap rock", "Rock alternativo", "Rock clássico", "Rock cristão", "Rock gótico", "Rock nacional",
    "Rock progressivo", "Rock psicodélico", "Rock and roll", "Shoegaze", "Thrash metal", "Trap metal",
)
/** As variações do rap. */
val RAP_STYLES = listOf(ANIME_RAP)
private val rockFamily = (ROCK_STYLES + listOf("Rock", "Metal", "Punk")).toHashSet()

/** O estilo mais amplo em que o gênero cabe, dos que têm um som próprio no equalizador; nulo para os outros. */
internal enum class SoundFamily { ROCK, POP, ELECTRONIC, ACOUSTIC }

internal fun soundFamily(genre: String, title: String = ""): SoundFamily? {
    // Uma versão acústica soa como tal, seja qual for o gênero.
    if ("acoustic" in TitleKey(title).version) return SoundFamily.ACOUSTIC
    return when (knownGenre(genre)) {
        in rockFamily -> SoundFamily.ROCK
        "Pop", "K-pop" -> SoundFamily.POP
        "Eletrônica", "Phonk", "Lo-fi" -> SoundFamily.ELECTRONIC
        "Folk", "Bossa nova" -> SoundFamily.ACOUSTIC
        else -> null
    }
}

/** Diz pouco: vale procurar a variação. */
internal fun isBroad(genre: String) = genre == "Rock" || genre == "Metal"

/** Se [found] detalha [genre]: "Nu metal" detalha "Metal", mas "Pop" não. */
internal fun refines(found: String, genre: String): Boolean =
    found != genre && found in rockFamily && !isBroad(found) && (isBroad(genre) || genre == "Punk" || genre == "Gospel" && found == "Rock cristão")

/** Como as variações do rock aparecem nos arquivos e no acervo. A ordem importa. */
private val rockPhrases = listOf(
    "Rock cristão" to "christian rock,christian metal,christian metalcore,christian hardcore,christian punk,rock cristao,metal cristao,rock gospel,gospel rock",
    "Nu metal" to "nu metal,numetal,nu metalcore", "Rap metal" to "rap metal", "Trap metal" to "trap metal", "Rap rock" to "rap rock,rapcore,rock rap", "Metal alternativo" to "alternative metal,alt metal,metal alternativo",
    "Metal progressivo" to "progressive metal,prog metal,metal progressivo", "Metal sinfônico" to "symphonic metal,metal sinfonico", "Metal gótico" to "gothic metal,goth metal,metal gotico",
    "Metal industrial" to "industrial metal,metal industrial", "Black metal" to "black metal", "Death metal" to "death metal", "Thrash metal" to "thrash metal,speed metal", "Power metal" to "power metal",
    "Doom metal" to "doom metal,sludge metal,stoner metal", "Folk metal" to "folk metal,viking metal", "Funk rock" to "funk rock,funk metal", "Glam rock" to "glam rock,glam metal,hair metal", "Heavy metal" to "heavy metal",
    "Post-hardcore" to "post hardcore", "Post-grunge" to "post grunge", "Post-punk" to "post punk", "Post-rock" to "post rock", "Pop punk" to "pop punk,punk pop", "Punk" to "punk rock", "J-rock" to "j rock,jrock,japanese rock,visual kei",
    "Rock alternativo" to "alternative rock,alternativerock,alt rock,rock alternativo", "Indie rock" to "indie rock,rock indie", "Pop rock" to "pop rock,poprock,rock pop,soft rock,piano rock",
    "Hard rock" to "hard rock,hardrock,arena rock", "Rock clássico" to "classic rock,rock classico", "Rock progressivo" to "progressive rock,prog rock,art rock,symphonic rock,rock progressivo",
    "Rock psicodélico" to "psychedelic rock,acid rock,rock psicodelico", "Rock gótico" to "gothic rock,goth rock,rock gotico", "Folk rock" to "folk rock", "Blues rock" to "blues rock", "Garage rock" to "garage rock",
    "Rock and roll" to "rock and roll,rock n roll,rockabilly", "Rock nacional" to "rock nacional,brazilian rock,rock brasil,rock brasileiro", "Hardcore" to "hardcore punk,melodic hardcore",
).flatMap { (name, list) -> list.split(',').map { " $it " to name } }

/** Dizem o gênero em qualquer lugar do texto: "música sertaneja universitária", "samba rock". A ordem importa. */
private val phrases = listOf(
    "rap de anime" to ANIME_RAP, "rap de animes" to ANIME_RAP, "rap anime" to ANIME_RAP, "anime rap" to ANIME_RAP,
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

/** Em inglês, o gênero vem no fim: "noise rock" é rock e "kawaii metal" é metal. */
private val words = mapOf(
    "Rock" to "rock alternative alternativo alternativa", "Metal" to "metal", "Punk" to "punk", "Grunge" to "grunge", "Shoegaze" to "shoegaze", "Britpop" to "britpop",
    "Emo" to "emo emocore screamo", "Metalcore" to "metalcore", "Deathcore" to "deathcore", "Metal progressivo" to "djent", "Thrash metal" to "thrash", "Hardcore" to "hardcore",
    "Pop" to "pop synthpop electropop", "Rap" to "rap hiphop drill", "Trap" to "trap", "Soul" to "soul motown", "Funk" to "funk", "Blues" to "blues",
    "Jazz" to "jazz swing bebop", "Country" to "country americana bluegrass", "Folk" to "folk", "Indie" to "indie", "Reggae" to "reggae ska dub dancehall",
    "Latina" to "latin latino latina salsa bachata cumbia bolero tango flamenco mariachi", "Clássica" to "classical classica erudita orchestral opera baroque symphony",
    "Eletrônica" to "electronic electronica eletronica eletronico edm house techno trance dubstep dance eurodance electro ambient synthwave hardstyle disco rave",
).flatMap { (name, list) -> list.split(' ').map { it to name } }.toMap()

private val known = (GENRES + RAP_STYLES + ROCK_STYLES).associateBy(::comparable)

/** O gênero que as pessoas reconhecem em um texto como "Nu Metal", "Hip-Hop/Rap" ou "sertanejo universitário". */
internal fun knownGenre(text: String): String? {
    val plain = comparable(text)
    known[plain]?.let { return it }
    val padded = " $plain "
    rockPhrases.firstOrNull { it.first in padded }?.let { return it.second }
    return phrases.firstOrNull { " ${it.first} " in padded }?.second ?: plain.split(' ').asReversed().firstNotNullOfOrNull(words::get)
}

/**
 * O gênero de um artista pelas marcas que ele recebeu. As variações do rock somam votos juntas, para a banda não virar pop
 * por ter o rock dividido em muitas; entre elas, fica a mais votada, e "Rock" ou "Metal" só quando não há outra.
 */
internal fun mostVoted(votes: List<Pair<String, Int>>): String {
    fun List<Pair<String, Int>>.sums(key: (String) -> String) = groupingBy { key(it.first) }.fold(0) { sum, vote -> sum + vote.second }
    val family = votes.sums { if (it in rockFamily) "Rock" else it }.maxByOrNull { it.value }?.key ?: return ""
    if (family != "Rock") return family
    val rock = votes.filter { it.first in rockFamily }
    return rock.filterNot { isBroad(it.first) }.ifEmpty { rock }.sums { it }.maxBy { it.value }.key
}

/** Já dizem mais do que o gênero do artista: o arquivo que os informa fica com a razão. */
private val finer = mapOf("Trap" to "Rap", ANIME_RAP to "Rap", "Pagode" to "Samba", "Piseiro" to "Forró", "Phonk" to "Eletrônica", "K-pop" to "Pop", "Reggaeton" to "Latina", "Lo-fi" to "Eletrônica")
private val themes = setOf("Gospel", "Infantil", "Trilha sonora", "Rock cristão", "Rock nacional")
/** O que os arquivos costumam trazer no lugar de um gênero brasileiro, que no acervo tem poucas marcas. */
private val vague = setOf("Pop", "Country", "Latina", "World", "World music", "Brazilian", "Brasil", "Brasileira", "Regional")
private val brazilian = setOf("Sertanejo", "Forró", "Piseiro", "Pagode", "Samba", "MPB", "Axé", "Funk", "Bossa nova")
/** Com menos marcas do que isso, o acervo pode estar falando de outro artista de mesmo nome. */
private const val FEW_VOTES = 5
private const val MANY_VOTES = 10

/**
 * Compara o gênero gravado no arquivo ([current]) com as marcas do artista no acervo e devolve o que fica. O do arquivo só sai
 * quando o acervo é claro: "Alternative" em uma banda de nu metal vira "Nu metal", mas o reggae de quem também canta reggae fica.
 */
internal fun betterGenre(current: String, votes: List<Pair<String, Int>>): String {
    val top = mostVoted(votes)
    if (top.isEmpty() || top == current || current in themes && !refines(top, current) || finer[current] == top) return current
    if (current in vague && top in brazilian) return top
    val rock = current in rockFamily
    if (rock && top in rockFamily) return if (isBroad(top)) current else top
    fun votesOf(genre: String) = votes.filter { it.first == genre || genre in rockFamily && it.first in rockFamily }.sumOf { it.second }
    val mine = votesOf(current)
    val best = votesOf(top)
    return if (if (mine > 0) best >= FEW_VOTES && mine * 2 < best else best >= MANY_VOTES) top else current
}

/** Bandas em que não há dúvida, com ou sem internet. */
private val signatures = listOf("Nu metal" to "linkin park,link park,linking park,slipknot,korn,limp bizkit,papa roach")
    .flatMap { (genre, names) -> names.split(',').map { " $it " to genre } }

/** O gênero que o app sabe pela própria música, sem consultar o arquivo nem a internet; vazio se não sabe. */
internal fun Song.sureGenre(): String {
    if (isAnimeRap()) return ANIME_RAP
    val names = " ${comparable(artist)} , ${comparable(title.substringBefore(" - ", ""))} "
    return signatures.firstOrNull { it.first in names }?.second.orEmpty()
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
    return (existing + GENRES + RAP_STYLES + ROCK_STYLES).firstOrNull { comparable(it) == plain } ?: name.replaceFirstChar(Char::uppercaseChar)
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
    // "Rap" e "hip hop" acham também as variações.
    in RAP_STYLES -> "$genre hip hop hip-hop hiphop"
    // "Rock" acha todas as variações.
    in rockFamily -> if (genre.contains("rock", ignoreCase = true)) genre else "$genre rock"
    else -> genre
}
