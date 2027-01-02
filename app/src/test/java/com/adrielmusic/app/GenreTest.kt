package com.adrielmusic.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.GENRES
import com.adrielmusic.app.data.ROCK_STYLES
import com.adrielmusic.app.data.mostVoted
import com.adrielmusic.app.data.refines
import com.adrielmusic.app.playback.SongGenre
import com.adrielmusic.app.data.GenreFinder
import com.adrielmusic.app.data.GenreResult
import com.adrielmusic.app.data.GenreState
import com.adrielmusic.app.data.Listen
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.SongSort
import com.adrielmusic.app.data.Span
import com.adrielmusic.app.data.edited
import com.adrielmusic.app.data.genreFromTag
import com.adrielmusic.app.data.genreWords
import com.adrielmusic.app.data.goals
import com.adrielmusic.app.data.betterGenre
import com.adrielmusic.app.data.knownGenre
import com.adrielmusic.app.data.listeningHistory
import com.adrielmusic.app.data.mergedWith
import com.adrielmusic.app.data.pickGenre
import com.adrielmusic.app.data.searchNames
import com.adrielmusic.app.data.typedGenre
import com.adrielmusic.app.data.withGenre
import com.adrielmusic.app.online.artistTags
import com.adrielmusic.app.ui.buildLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class GenreTest {
    private fun artistGenre(json: String, names: List<String>) = mostVoted(artistTags(json, names))
    private fun tags(genre: String) = if (genre.isEmpty()) emptyList() else listOf(genre to 9)

    private fun song(key: String, artist: String, genre: String = "", state: Int = GenreState.NEW) = Song(uri = "u$key", fileKey = key, title = key, artist = artist, genre = genre, genreState = state)

    @Test fun `gravado no arquivo`() {
        val expected = mapOf(
            "Rock" to "Rock", "(17)" to "Rock", "17" to "Rock", "(17)Hard Rock" to "Hard rock", "7" to "Rap", "(52)" to "Eletrônica", "(79)" to "Hard rock", "86" to "Latina", "(114)" to "Samba",
            "Hip-Hop/Rap" to "Rap", "Nu Metal" to "Nu metal", "nu-metal" to "Nu metal", "Rap Metal" to "Rap metal", "Funk Rock" to "Funk rock", "Melodic Metalcore" to "Metalcore", "Christian Rock" to "Rock cristão", "Emo Rap" to "Rap", "Noise Rock" to "Rock", "Kawaii Metal" to "Metal", "Funk Carioca" to "Funk", "sertanejo universitário" to "Sertanejo", "Música Sertaneja" to "Sertanejo",
            "Forró Eletrônico" to "Forró", "Rock Nacional" to "Rock nacional", "R&B/Soul" to "R&B", "Drum & Bass" to "Eletrônica", "Alternative" to "Rock", "Punk Rock" to "Punk", "Alternative Metal" to "Metal alternativo", "K-Pop" to "K-pop",
            "Pop; Rock" to "Pop", "MPB" to "MPB", "bossa nova" to "Bossa nova", "Soundtrack" to "Trilha sonora", "Vaporwave" to "Vaporwave",
            // Não dizem nada.
            "" to "", "(0)" to "", "0" to "", "12" to "", "(12)" to "", "255" to "", "Other" to "", "Outros" to "", "Music" to "", "www.baixar.com.br" to "", "baixar.com.br" to "", "Desconhecido" to "",
        )
        assertEquals(expected, expected.mapValues { genreFromTag(it.key) })
        (GENRES + ROCK_STYLES).forEach { assertEquals(it, knownGenre(it)) }
    }

    @Test fun `digitado pela pessoa`() {
        assertEquals("Rock", typedGenre("  rock ", emptyList()))
        assertEquals("Sertanejo", typedGenre("SERTANEJO", emptyList()))
        assertEquals("Rock nacional", typedGenre("rock nacional", emptyList()))
        assertEquals("Rock Nacional", typedGenre("rock nacional", listOf("Rock Nacional")))
        assertEquals("", typedGenre("  ", emptyList()))
    }

    @Test fun `marcas do acervo`() {
        fun artist(name: String, vararg tags: Pair<String, Int>, alias: String = name) =
            """{"name":"$name","aliases":[{"name":"$alias"}],"tags":[${tags.joinToString(",") { (t, n) -> """{"name":"$t","count":$n}""" }}]}"""
        fun answer(vararg artists: String) = """{"artists":[${artists.joinToString(",")}]}"""
        val band = artist("Linkin Park", "nu metal" to 14, "alternative rock" to 13, "american" to 9, "rap rock" to 6, "alternative metal" to 5, "hip hop" to -1)
        assertEquals("Nu metal", artistGenre(answer(band), listOf("linkin park")))
        assertEquals("", artistGenre(answer(band), listOf("Lincoln")))
        assertEquals("Sertanejo", artistGenre(answer(artist("NAPA"), artist("Napa", "sertanejo" to 2), artist("Napa", "metal" to 1)), listOf("NAPA")))
        assertEquals("Rock nacional", artistGenre(answer(artist("Legiao Urbana", "brazilian rock" to 1, alias = "Legião Urbana")), listOf("Legião Urbana")))
        assertEquals("", artistGenre("""{"artists":[{"name":"Lia"}]}""", listOf("Lia")))
    }

    @Test fun `variacoes do rock`() {
        // As marcas que estas bandas tinham no MusicBrainz em dezembro de 2026.
        val bands = listOf(
            Triple("Linkin Park", "Nu metal", "nu metal:43;rock:23;rap rock:18;metal:14;alternative rock:11;rap metal:8;alternative metal:3;post-grunge:2;pop rock:2;pop:2;electropop:2;rapcore:1;hip hop:1;heavy metal:1;hard rock:1;electronic rock:1;alt rock:1"),
            Triple("Slipknot", "Nu metal", "nu metal:20;alternative metal:11;metal:4;heavy metal:3;alternative rock:2;rock:1;metalcore:1"),
            Triple("Korn", "Nu metal", "nu metal:26;alternative metal:14;metal:9;alternative rock:5;rock:4;heavy metal:1;hard rock:1;american:1"),
            Triple("Limp Bizkit", "Nu metal", "nu metal:20;rapcore:9;rap metal:9;rap rock:7;alternative metal:5;rock:4;metal:3;alternative rock:3;nu-metal:2;seen live:1;pop rock:1;pop and chart:1;hip hop:1;hard alternative:1;crossover:1;american:1;2008 universal fire victim:1"),
            Triple("Papa Roach", "Nu metal", "nu metal:9;hard rock:6;alternative rock:5;alternative metal:4;rap rock:3;pop rock:2;rapcore:1;heavy metal:1"),
            Triple("System Of A Down", "Metal alternativo", "alternative metal:21;alternative rock:7;nu metal:6;heavy metal:3;hard rock:2"),
            Triple("Evanescence", "Metal alternativo", "alternative metal:15;metal:8;alternative rock:5;symphonic rock:4;symphonic metal:4;rock:4;gothic metal:3;piano rock:2;heavy metal:2;post-grunge:1;gothic rock:1;gothic:1"),
            Triple("Deftones", "Metal alternativo", "alternative metal:27;nu metal:19;alternative rock:7;metal:6;shoegaze:2;heavy metal:1"),
            Triple("Skillet", "Rock cristão", "christian rock:7;christian metal:4;nu metal:3;alternative rock:3;rock:2"),
            Triple("Nirvana", "Grunge", "grunge:71;alternative rock:32;rock:26;noise rock:12;american:8;acoustic rock:8;seattle:7;90s:5;sludge metal:3;usa:2;punk:2;united states:1;underground hip hop:1;punk rock:1;psytrance:1;psychedelic pop:1;post-hardcore:1;pop:1;pigfuck:1;new age:1;meditative:1;instrumental hip hop:1;instrumental beats:1;hip hop:1;hard rock:1;grunge rock:1;experimental:1;ethnic:1;ethereal:1;estados unidos:1;electronic:1;diy:1;conscious hip hop:1;ambient:1;alternative/indie rock:1;alternative pop:1;alternative metal:1;alternative:1"),
            Triple("Metallica", "Thrash metal", "thrash metal:67;heavy metal:41;metal:34;hard rock:21;american:7;rockgruppe:1;rock:1"),
            Triple("Bring Me the Horizon", "Metalcore", "metalcore:21;alternative rock:13;deathcore:10;alternative metal:10;post-hardcore:7;pop rock:7;melodic metalcore:4;emo:4;electronic:3;screamo:2;psychedelic rock:2;nu metal:2;rock:1;pop:1;metal:1;house:1;heavy metal:1;hard rock:1;electronic rock:1;drum and bass:1;death metal:1;alternative/indie rock:1"),
            Triple("Green Day", "Punk", "punk rock:37;pop punk:34;alternative rock:18;rock:15;punk:7;queer:4;power pop:3;american:3;pop:2;pop rock:1;bay area punk:1;alternative:1"),
            Triple("My Chemical Romance", "Pop punk", "pop punk:14;emo:11;alternative rock:11;rock:9;alternative:6;post-hardcore:5;rock opera:1;power pop:1;post-punk revival:1;pop screamo:1;indie rock:1;hard rock:1;emo pop:1"),
            Triple("Panic! at the Disco", "Pop punk", "pop punk:10;pop rock:6;power pop:4;group turned solo project:3;rock:1;emo pop:1;emo:1;electropop:1;chamber pop:1;baroque pop:1;alternative rock:1"),
            Triple("Arctic Monkeys", "Indie rock", "indie rock:20;alternative rock:10;post-punk revival:8;garage rock revival:8;british:5;garage rock:3;baroque pop:3;uk:2;sheffield:2;rock:2;psychedelic rock:2;neo-psychedelia:2;psychedelic pop:1;pop:1;house:1;electronica:1;dance:1;art rock:1;alternative/indie rock:1;alternative:1"),
            Triple("Coldplay", "Rock alternativo", "alternative rock:36;pop:17;pop rock:15;british:10;rock:5;post-britpop:3;uk:2;piano rock:2;britpop:2;indie rock:1;dream pop:1;art pop:1"),
            Triple("Imagine Dragons", "Rock alternativo", "alternative rock:15;pop rock:11;indie pop:9;pop:6;alternative pop:3;rock:2;indietronica:2;electropop:2;nuno:1;dance:1"),
            Triple("Paramore", "Pop rock", "pop rock:14;rock:8;pop punk:8;alternative rock:7;emo:4;power pop:3;pop:3;female fronted:3;new wave:2;emo-pop:2;alternative:2;punk:1;nuno:1;left-field pop:1;female vocalists:1;emo pop:1;alternative/indie rock:1;acoustic rock:1"),
            Triple("ONE OK ROCK", "J-rock", "j-rock:5;rock:2;alternative rock:2;post-hardcore:1;cleanup works:1"),
            Triple("Pitty", "Rock", "rock:3;brazilian:1"),
        )
        fun votes(tags: String) = tags.split(';').mapNotNull { tag -> knownGenre(tag.substringBeforeLast(':'))?.let { it to tag.substringAfterLast(':').toInt() } }
        assertEquals(bands.associate { it.first to it.second }, bands.associate { it.first to mostVoted(votes(it.third)) })
        assertEquals("Pop", mostVoted(listOf("Pop" to 5, "Rock alternativo" to 2, "Nu metal" to 2)))
        assertEquals("", mostVoted(emptyList()))
        assertEquals(true, "rock" in genreWords("Nu metal") && "rock" in genreWords("Punk"))
        assertEquals(listOf(true, true, true, false, false, false), listOf(refines("Nu metal", "Metal"), refines("Pop punk", "Punk"), refines("Rock cristão", "Gospel"), refines("Pop", "Rock"), refines("Rock", "Metal"), refines("Grunge", "Grunge")))
    }

    @Test fun `rock e metal ganham a variacao, e a IA ouve o que sobrou`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MusicDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.dao()
        // Como a 2.9.1 deixou.
        for (title in listOf("antiga", "no arquivo", "pop no site", "desconhecida")) dao.insertSong(song(title, title, "Metal", GenreState.AUTO))
        dao.insertSong(song("minha", "minha", "Rock", GenreState.CHOSEN)); dao.insertSong(song("ouvida", "ninguem", state = GenreState.AUTO))
        db.openHelper.writableDatabase.execSQL("UPDATE songs SET genreState = 0, genreHint = 3 WHERE genreState IN (1, 2) AND genre IN ('Rock', 'Metal', 'Punk', 'Gospel')")
        dao.insertSong(song("so rock", "banda nova")); dao.insertSong(song("incerta", "")); dao.insertSong(song("sem arquivo", ""))
        val site = mapOf("antiga" to "Nu metal", "pop no site" to "Pop", "banda nova" to "Grunge")
        val heard = mutableListOf<String>()
        var listen = false; var closed = 0
        val listener = object : com.adrielmusic.app.data.GenreListener {
            override suspend fun genreOf(song: Song): String { heard += song.title; return when (song.title) { "ouvida" -> "Rap"; "sem arquivo" -> throw IOException(); "fora do ar" -> "Punk"; else -> "" } }
            override fun close() { closed++ }
        }
        var online = true
        val finder = GenreFinder(dao, { mapOf("no arquivo" to "Metalcore", "so rock" to "Rock")[it.title].orEmpty() }, { if (!online) throw IOException(); it.map { names -> tags(site[names[0]].orEmpty()) } }, { true }, { listen }, { listener }) {}
        suspend fun genres() = dao.allSongs().associate { it.title to it.genre }
        finder.run(); finder.listen()
        val expected = mapOf("antiga" to "Nu metal", "no arquivo" to "Metalcore", "pop no site" to "Metal", "desconhecida" to "Metal", "minha" to "Rock", "ouvida" to "", "so rock" to "Grunge", "incerta" to "", "sem arquivo" to "")
        assertEquals(expected, genres())
        assertEquals(emptyList<String>() to 0, heard to dao.observeWithoutGenreCheck().first())
        listen = true; finder.listen()
        assertEquals(expected + ("ouvida" to "Rap"), genres())
        assertEquals(setOf("ouvida", "incerta", "sem arquivo") to 1, heard.toSet() to closed)
        // Cada uma é ouvida uma vez só.
        heard.clear(); finder.listen()
        assertEquals(emptyList<String>() to 1, heard to closed)

        // Com o site fora do ar, vale o palpite até ele responder. O palpite não se espalha para as outras do artista.
        online = false
        dao.insertSong(song("fora do ar", "Trio")); dao.insertSong(song("outra", "Trio")); finder.run(); finder.listen()
        assertEquals("Punk" to "", genres().let { it["fora do ar"] to it["outra"] })
        online = true
        val again = GenreFinder(dao, { "" }, { it.map { tags("Hardcore") } }, { true }) {}
        again.run()
        assertEquals("Hardcore" to "Hardcore", genres().let { it["fora do ar"] to it["outra"] })
        assertEquals(setOf(com.adrielmusic.app.data.GenreHint.NONE, com.adrielmusic.app.data.GenreHint.UNSURE, com.adrielmusic.app.data.GenreHint.GUESS), dao.allSongs().map { it.genreHint }.toSet())

        // Se a rede não abre no aparelho, o app segue sem ela.
        dao.insertSong(song("sem rede", "", state = GenreState.AUTO))
        GenreFinder(dao, { "" }, { it.map { tags("") } }, { true }, { true }, { throw UnsatisfiedLinkError() }) {}.listen()
        assertEquals("", genres()["sem rede"])

        // Música adicionada depois é classificada e, se preciso, ouvida, sem ninguém pedir.
        val scope = CoroutineScope(Dispatchers.Default)
        val auto = object : com.adrielmusic.app.data.GenreListener { override suspend fun genreOf(song: Song) = "Jazz"; override fun close() {} }
        // Sem artista não há o que procurar na internet: não espera o site, que aqui nunca responde.
        val stuck = CoroutineScope(Dispatchers.Default)
        dao.insertSong(song("sem artista", "", state = GenreState.SEARCH)); dao.insertSong(song("presa", "Preso", state = GenreState.SEARCH))
        GenreFinder(dao, { "" }, { kotlinx.coroutines.awaitCancellation() }, { true }, { true }, { auto }) {}.watch(stuck)
        kotlinx.coroutines.withTimeout(10_000) { while (genres()["sem artista"] != "Jazz") kotlinx.coroutines.delay(20) }
        stuck.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
        GenreFinder(dao, { "" }, { it.map { tags("") } }, { true }, { true }, { auto }) {}.watch(scope)
        dao.insertSong(song("chegou agora", "Quarteto", state = GenreState.SEARCH))
        // Uma atrás da outra, inclusive no meio de uma procura.
        for (n in 1..40) { dao.insertSong(song("lote $n", "Artista $n", state = GenreState.SEARCH)); kotlinx.coroutines.delay(n % 7L) }
        kotlinx.coroutines.withTimeout(10_000) { while (genres().let { all -> all["chegou agora"] != "Jazz" || (1..40).any { all["lote $it"] != "Jazz" } }) kotlinx.coroutines.delay(20) }
        scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
        db.close()
    }

    @Test fun `o som chega a IA como nos testes dela`() {
        fun wave(rate: Int, size: Int) = FloatArray(size) { (0.3 * kotlin.math.sin(2 * Math.PI * 440 * it / rate) + 0.2 * kotlin.math.sin(2 * Math.PI * 3000 * it / rate)).toFloat() }
        val expected = listOf(Triple(0, 16, 1.189f), Triple(0, 17, 0.375f), Triple(5, 15, 4.046f), Triple(5, 64, 0f), Triple(5, 65, 4.785f), Triple(5, 66, 4.615f), Triple(13, 90, 0f))
        val mel = SongGenre.logMel(wave(16_000, 4_000))
        assertEquals(14, mel.size)
        for ((frame, band, value) in expected) assertEquals(value, mel[frame][band], 0.01f)
        val changed = SongGenre.logMel(SongGenre.resample(wave(44_100, 11_025), 44_100, 16_000))
        for (band in listOf(15, 65, 66)) assertEquals(mel[5][band], changed[5][band], 0.03f)
        // Acima de 8 kHz nada pode vazar.
        val high = SongGenre.resample(FloatArray(44_100) { kotlin.math.sin(2 * Math.PI * 10_000 * it / 44_100).toFloat() }, 44_100, 16_000)
        assertEquals(0f, high.drop(200).dropLast(200).maxOf { kotlin.math.abs(it) }, 0.01f)
        fun scores(vararg s: Pair<String, Float>) = FloatArray(SongGenre.NAMES.size) { i -> s.toMap()[SongGenre.NAMES[i]] ?: -3f }
        assertEquals(listOf("Metal", "", ""), listOf(scores("Metal" to 1f, "Rock" to 0.4f), scores("Metal" to 1f, "Rock" to 0.6f), scores("Rock" to 1f)).map(SongGenre::guess))
    }

    @Test fun `descobre pelo arquivo, pelo artista e pela internet`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MusicDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.dao()
        listOf(
            song("primeira", "Fora do acervo"), song("arquivo", "Lia"), song("igual", "Lia feat. Rui"), song("escolhida", "Rui", "Samba", GenreState.CHOSEN), song("rui", "Rui", state = GenreState.SEARCH),
            song("banda", "Banda", state = GenreState.SEARCH), song("rara", "Ninguém"), song("sem artista", ""), song("minha", "Banda", "", GenreState.CHOSEN),
        ).forEach { dao.insertSong(it) }
        val asked = mutableListOf<String>(); val pauses = mutableListOf<Long>()
        var online = false; var allowed = true
        val finder = GenreFinder(dao, { if (it.title == "arquivo") "Axé" else "" }, { if (!online) throw IOException(); it.map { names -> asked += names.first(); tags(if (names.first() == "Banda") "Rock" else "") } }, { allowed }) { pauses += it }
        suspend fun run(): GenreResult { val r = CoroutineScope(Dispatchers.Unconfined).async(start = CoroutineStart.UNDISPATCHED) { finder.results.first() }; finder.run(); return r.await() }
        suspend fun genres() = dao.allSongs().associate { it.title to it.genre }

        assertEquals(3, run().found)
        assertEquals(mapOf("primeira" to "", "arquivo" to "Axé", "igual" to "Axé", "escolhida" to "Samba", "rui" to "Samba", "banda" to "", "rara" to "", "sem artista" to "", "minha" to ""), genres())
        allowed = false; online = true; finder.run()
        assertEquals(emptyList<String>(), asked)
        allowed = true
        assertEquals(GenreResult(1, 2), run())
        assertEquals(setOf("Lia", "Fora do acervo", "Banda", "Ninguém"), asked.toSet())
        assertEquals("Rock", genres()["banda"])
        // O que já foi procurado não é procurado de novo, e a escolha da pessoa fica.
        asked.clear(); finder.run()
        assertEquals(emptyList<String>(), asked)
        assertEquals("" to 0, dao.allSongs().first { it.title == "minha" }.genre to dao.observeWithoutGenreCheck().first())

        dao.chooseGenre(listOf(dao.allSongs().first { it.title == "banda" }.id), "Punk")
        dao.foundGenre(dao.allSongs().map { it.id }, "Pop", GenreState.AUTO)
        assertEquals("Punk", genres()["banda"])

        // A escolha vale na hora para as do mesmo artista sem gênero, mesmo já procuradas, mas não troca nenhuma outra.
        suspend fun id(title: String) = dao.allSongs().first { it.title == title }.id
        for (title in listOf("a", "b")) dao.insertSong(song(title, "Trio", state = GenreState.AUTO))
        dao.insertSong(song("c", "Trio feat. Lia", "Jazz", GenreState.AUTO))
        dao.insertSong(song("d", "Trio", "", GenreState.CHOSEN))
        val before = genres()
        assertEquals(listOf(id("b")), dao.pickGenre(listOf(id("a")), "Folk"))
        assertEquals(before + mapOf("a" to "Folk", "b" to "Folk"), genres())
        assertEquals(emptyList<Long>(), dao.pickGenre(listOf(id("sem artista")), "Blues"))
        assertEquals(emptyList<Long>(), dao.pickGenre(listOf(id("a")), ""))
        assertEquals("", genres()["a"])

        // Uma música nova com gênero no arquivo ajuda as do mesmo artista que o acervo não conhecia.
        dao.insertSong(song("velha", "Duo", state = GenreState.AUTO)); dao.insertSong(song("nova", "Duo", "Blues", GenreState.AUTO)); finder.run()
        assertEquals("Blues", genres()["velha"])
        db.close()
    }

    @Test fun `acervo ocupado e varios artistas`() = runBlocking {
        assertEquals(listOf("Gotye, Kimbra", "Gotye"), searchNames("Gotye, Kimbra"))
        assertEquals(listOf("Lia & Caetê feat. Rui", "Lia & Caetê", "Lia"), searchNames("Lia & Caetê feat. Rui"))
        assertEquals(listOf("Alex"), searchNames("Alex"))
        val answer = """{"artists":[{"name":"Gotye","tags":[{"name":"indie pop","count":3}]},{"name":"Tyler, The Creator","tags":[{"name":"hip hop","count":3}]},{"name":"Tyler","tags":[{"name":"rock","count":9}]}]}"""
        assertEquals("Pop", artistGenre(answer, searchNames("Gotye, Kimbra")))
        assertEquals("Rap", artistGenre(answer, searchNames("Tyler, The Creator")))

        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MusicDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.dao()
        for (n in 1..6) dao.insertSong(song("m$n", "Artista $n", state = GenreState.SEARCH))
        var asks = 0
        // Duas recusas para cada resposta: nenhuma música pode ficar para trás.
        GenreFinder(dao, { "" }, { if (asks++ % 3 != 2) throw IOException("503"); it.map { names -> tags(if (names[0] == "Artista 3" && it.size > 1) "" else "Rock") } }, { true }) {}.run()
        assertEquals(List(6) { "Rock" }, dao.allSongs().map { it.genre })

        // Fora do ar por muito tempo: desiste da rodada, sem dar as músicas por procuradas, e depois continua sozinho.
        dao.insertSong(song("tarde", "Outro", state = GenreState.SEARCH))
        asks = 0
        val finder = GenreFinder(dao, { "" }, { asks++; throw IOException("503") }, { true }) {}
        finder.run()
        assertEquals(6 to 1, asks to dao.observeWithoutGenreCheck().first())
        val scope = CoroutineScope(Dispatchers.Default)
        GenreFinder(dao, { "" }, { it.map { tags("Jazz") } }, { true }) {}.watch(scope)
        kotlinx.coroutines.withTimeout(10_000) { dao.observeWithoutGenreCheck().first { it == 0 } }
        dao.insertSong(song("nova", "Mais um", state = GenreState.SEARCH))
        kotlinx.coroutines.withTimeout(10_000) { dao.observeWithoutGenreCheck().first { it == 0 } }
        assertEquals(listOf("Jazz", "Jazz"), dao.allSongs().filter { it.title in setOf("tarde", "nova") }.map { it.genre })
        scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()

        // Da 2.9.0 para a 2.9.1: só as que o app não achou voltam a ser procuradas.
        dao.insertSong(song("perdida", "A, B", state = GenreState.AUTO)); dao.insertSong(song("sem", "C", state = GenreState.CHOSEN))
        com.adrielmusic.app.data.MIGRATION_8_9.migrate(db.openHelper.writableDatabase)
        assertEquals(listOf("perdida"), dao.allSongs().filter { it.genreState == GenreState.SEARCH }.map { it.title })
        db.close()
    }

    @Test fun `quem o MusicBrainz nao conhece e procurado na Deezer`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MusicDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.dao()
        for (n in 1..5) dao.insertSong(song("m$n", "Artista $n", state = GenreState.SEARCH))
        dao.insertSong(song("sem dono", "", state = GenreState.SEARCH)); dao.insertSong(song("perdida", "", state = GenreState.SEARCH))
        val elsewhere = java.util.Collections.synchronizedList(mutableListOf<String>())
        var down = true
        val finder = GenreFinder(dao, { "" }, { it.map { names -> if (names[0] == "Artista 1") tags("Jazz") else if (names[0] == "Artista 2" && it.size == 1) listOf("Sertanejo" to 9) else emptyList() } }, { true },
            searchElsewhere = { list -> elsewhere += list[0].title; if (down && list[0].title == "m5") throw IOException(); mapOf("m2" to "Brasileira", "m3" to "Rap", "sem dono" to "Pop", "m5" to "Soul")[list[0].title].orEmpty() }) {}
        finder.run()
        down = false; finder.run()
        // O acervo principal refina a resposta do outro; quem nenhum dos dois conhece fica sem gênero.
        assertEquals(mapOf("m1" to "Jazz", "m2" to "Sertanejo", "m3" to "Rap", "m4" to "", "m5" to "Soul", "sem dono" to "Pop", "perdida" to ""), dao.allSongs().associate { it.title to it.genre })
        assertEquals(0, dao.observeWithoutGenreCheck().first())
        assertEquals(1, elsewhere.count { it == "m3" })
        db.close()
    }

    @Test fun `genero pelo album na Deezer, e pelos parecidos quando ela so diz a regiao`() = runBlocking {
        fun pages(genre: String) = { address: String ->
            when {
                "/search?" in address -> """{"data":[{"title":"Outra","duration":200,"artist":{"id":9,"name":"Lia"},"album":{"id":1}},{"title":"Noite Clara (Ao Vivo)","duration":200,"artist":{"id":7,"name":"Lia & Rui"},"album":{"id":2}}]}"""
                "/album/2" in address -> """{"genres":{"data":[{"name":"$genre"}]}}"""
                "/artist/7/related" in address -> """{"data":[{"name":"A"},{"name":"B"},{"name":"C"}]}"""
                "/search/artist" in address -> """{"data":[]}"""
                else -> error(address)
            }
        }
        val asked = mutableListOf<List<String>>()
        suspend fun genre(name: String, title: String = "Noite Clara", artist: String = "Lia & Rui") = com.adrielmusic.app.online.DeezerGenres({ it.also { asked += it.flatten() }.map { n -> if (n[0] == "C") tags("Pop") else listOf("Sertanejo" to 3) } }, pages(name)).of(listOf(song(title, artist).copy(durationMs = 200_000)))
        assertEquals("Rap", genre("Rap/Hip Hop")); assertEquals("Soul", genre("Soul & Funk")); assertEquals("Trilha sonora", genre("Films/Games"))
        assertEquals(0, asked.size)
        assertEquals("Sertanejo", genre("Brazilian Music")); assertEquals(listOf("A", "B", "C"), asked.single())
        // Outro artista com o mesmo título não serve; sem artista, valem o título e o tempo.
        assertEquals("", genre("Pop", artist = "Zeca")); assertEquals("Pop", genre("Pop", artist = "")); assertEquals("", genre("Pop", title = "Sumida"))
    }

    @Test fun `editar e restaurar respeitam a escolha`() {
        val found = song("a", "Lia", "Pop", GenreState.AUTO)
        assertEquals("Rock" to GenreState.CHOSEN, found.withGenre("Rock", found).let { it.genre to it.genreState })
        assertEquals("" to GenreState.NEW, found.edited("a", "Rui", "", emptyList()).withGenre("Pop", found).let { it.genre to it.genreState })
        assertEquals("Pop" to GenreState.AUTO, found.edited("b", "lia", "", emptyList()).withGenre("Pop", found).let { it.genre to it.genreState })
        val chosen = song("a", "Lia", "Rock", GenreState.CHOSEN)
        assertEquals("Rock", found.mergedWith(chosen).genre)
        assertEquals("Rock", chosen.mergedWith(found).genre)
    }

    @Test fun `biblioteca, pesquisa e estatisticas`() {
        val songs = listOf(song("a", "Lia", "Rap"), song("b", "Rui", "Rap"), song("c", "Rui", "Axé"), song("d", "Rui"), song("e", "Rui"), song("f", "Rui"))
        assertEquals(listOf("Rap" to 2, "Axé" to 1, "" to 3), buildLibrary(songs, SongSort.TITLE).genres.map { it.name to it.songs.size })
        assertEquals(true, "hip hop" in genreWords("Rap") && "eletronica" in genreWords("Eletrônica"))
        val day = LocalDate.of(2026, 3, 10)
        fun at(hour: Int, key: String, minutes: Long = 3) = Listen(day.atTime(hour, 0).toEpochSecond(ZoneOffset.UTC) * 1000, key, key, "x", null, minutes * 60_000)
        val listens = listOf(at(1, "a"), at(2, "b"), at(3, "c", 9), at(4, "saiu da biblioteca"), at(5, "d"))
        val genres = songs.filter { it.genre.isNotEmpty() }.associate { it.fileKey to it.genre }
        val history = listeningHistory(listens, ZoneOffset.UTC, genres)
        for (span in Span.entries) assertEquals(listOf("Rap" to 2, "Axé" to 1), history[span, span.start(day)].genres.map { it.name to it.plays })
        val g = goals(listens, day, ZoneOffset.UTC, genres)
        assertEquals("Rap", g.weekGenre?.name)
        assertEquals(listOf(2L, 2L), listOf("De tudo um pouco", "Meu estilo").map { name -> g.achievements.first { it.name == name }.value })
    }

    @Test fun `rap de anime e so de anime`() {
        fun anime(title: String, artist: String = "", album: String = "", genre: String = "") = com.adrielmusic.app.data.isAnimeRap(title, artist, album, genre)
        val yes = listOf(
            anime("Rap do Itadori/Sukuna (Jujutsu Kaisen) - Você Não Vai Predominar", "AniRap"), anime("Tipo Luffy (One Piece)", "MHRAP"), anime("Vibe Zabuza - O Demônio do Gás Oculto (Animes Style Trap)", "MHRAP"),
            anime("Gear 5 (Luffy)", "Basara"), anime("Rap do Brook", "Basara"), anime("Sharingan (Naruto) - Kakashi", "Mhrap feat. Enygma"), anime("Rap do Zoro", "Fulano"), anime("O Alquimista", "7 Minutoz", "Fullmetal Alchemist"),
            anime("Meu Domínio - Sukuna", "Alguém", genre = "Trap"), anime("Rap do Levi", ""), anime("3 Divindades | Mikey, Senju e South (Tokyo Revengers)", "AniRap"), anime("NARUTO RAP", "Shofu"),
        )
        assertEquals(yes.map { true }, yes)
        val no = listOf(
            anime("Homem-Aranha 2099 (Homem-Aranha: Através do Aranhaverso)", "MHRAP"), anime("Rap do Minecraft", "Tauz"), anime("Rap do Free Fire", "7 Minutoz"), anime("Blue Bird (Naruto)", "Ikimonogakari", "Naruto Shippuden"),
            anime("Pain", "Three Days Grace", genre = "Rock"), anime("Light", "Kid Cudi", genre = "Rap"), anime("Nirvana - Bleach", "Nirvana"), anime("Diário de um Detento", "Racionais MC's", genre = "Rap"), anime("Rap God", "Eminem", genre = "Rap"),
            anime("In the End", "Linkin Park", genre = "Nu metal"), anime("Lose Yourself", "Eminem", genre = "Rap"), anime("Power", "Kanye West", genre = "Rap"), anime("Unravel", "TK", "Tokyo Ghoul"),
        )
        assertEquals(no.map { false }, no)
        assertEquals("Rap de anime", genreFromTag("Anime Rap"))
        assertEquals("Rap de anime", typedGenre("rap de ANIME", emptyList()))
        assertEquals(true, "hip hop" in genreWords("Rap de anime") && genreWords("Rap de anime").startsWith("Rap"))
    }

    @Test fun `o acervo corrige o arquivo so quando e claro`() {
        val linkin = listOf("Nu metal" to 45, "Rock" to 23, "Rap rock" to 19, "Metal" to 14, "Rock alternativo" to 11, "Pop" to 4, "Rap" to 1)
        assertEquals(List(6) { "Nu metal" }, listOf("Rock alternativo", "Rock", "Rap rock", "Pop", "Rap", "Nu metal").map { betterGenre(it, linkin) })
        // Quem canta os dois fica com o do arquivo; o acervo com poucas marcas pode ser de um homônimo.
        assertEquals("Reggae", betterGenre("Reggae", listOf("Pop" to 9, "Reggae" to 5)))
        assertEquals("Sertanejo", betterGenre("Sertanejo", listOf("Metal" to 4)))
        assertEquals("Sertanejo", betterGenre("Pop", listOf("Sertanejo" to 12)))
        assertEquals(listOf("Trap", "Gospel", "Rock nacional", "Trilha sonora", "Rock"), listOf("Trap" to "Rap", "Gospel" to "Pop", "Rock nacional" to "Rock alternativo", "Trilha sonora" to "Pop", "Rock" to "Rock").map { (now, top) -> betterGenre(now, listOf(top to 50)) })
        assertEquals("Sertanejo", betterGenre("Country", listOf("Country" to 2, "Sertanejo" to 3)))
        assertEquals("Pop", betterGenre("Pop", emptyList()))
    }

    @Test fun `atualizar confere todas, sem tocar no que a pessoa escolheu`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext<Context>(), MusicDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.dao()
        val auto = GenreState.AUTO
        listOf(
            song("Numb", "Linkin Park", "Rock alternativo", auto), song("Faint", "Jay-Z, Linkin Park", "Pop", auto), song("Linkin Park - Lost", "", "Rock", auto), song("escolhida LP", "Linkin Park", "Rock", GenreState.CHOSEN),
            song("errada", "Banda", "Pop", auto), song("certa", "Raro", "Forró", auto), song("Rap do Goku", "Raro", "Forró", auto), song("palpite", "Ninguém", "Jazz", auto), song("do lado", "Dono", "Samba", auto), song("dona", "Dono", "Axé", GenreState.CHOSEN),
        ).forEach { dao.insertSong(it) }
        val raw = db.openHelper.writableDatabase
        raw.execSQL("UPDATE songs SET genreHint = 1 WHERE title = 'palpite'")
        com.adrielmusic.app.data.MIGRATION_10_11.migrate(raw)
        var online = false
        val site = mapOf("Banda" to listOf("Metalcore" to 30), "Raro" to listOf("Rock" to 2), "Dono" to listOf("Pop" to 90), "Linkin Park" to listOf("Nu metal" to 45))
        val finder = GenreFinder(dao, { "" }, { if (!online) throw IOException(); it.map { names -> site[names.last()].orEmpty() } }, { true }) {}
        suspend fun genres() = dao.allSongs().associate { it.title to it.genre }
        val before = genres()
        finder.run()
        // Sem internet, nada muda até o acervo responder.
        assertEquals(before, genres())
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { finder.applySureGenres() }
        val sure = before + mapOf("Numb" to "Nu metal", "Faint" to "Nu metal", "Linkin Park - Lost" to "Nu metal", "Rap do Goku" to "Rap de anime")
        kotlinx.coroutines.withTimeout(10_000) { while (genres() != sure) kotlinx.coroutines.delay(20) }
        online = true; finder.run()
        assertEquals(sure + ("errada" to "Metalcore"), genres())
        assertEquals(0 to com.adrielmusic.app.data.GenreHint.GUESS, dao.observeWithoutGenreCheck().first() to dao.allSongs().first { it.title == "palpite" }.genreHint)
        // Uma música nova já entra no lugar certo, e a escolha de uma não leva as outras do artista para o rap de anime.
        dao.insertSong(song("Tipo Zoro", "Alguém", "Rap", auto)); dao.insertSong(song("outra", "Alguém", state = auto))
        kotlinx.coroutines.withTimeout(10_000) { while (genres()["Tipo Zoro"] != "Rap de anime") kotlinx.coroutines.delay(20) }
        dao.pickGenre(listOf(dao.allSongs().first { it.title == "Tipo Zoro" }.id), "Rap de anime")
        assertEquals("Rap", genres()["outra"])
        scope.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
        db.close()
    }
}
