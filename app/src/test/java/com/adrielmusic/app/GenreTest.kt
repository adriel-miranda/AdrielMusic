package com.adrielmusic.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.GENRES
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
import com.adrielmusic.app.data.knownGenre
import com.adrielmusic.app.data.listeningHistory
import com.adrielmusic.app.data.mergedWith
import com.adrielmusic.app.data.pickGenre
import com.adrielmusic.app.data.searchNames
import com.adrielmusic.app.data.typedGenre
import com.adrielmusic.app.data.withGenre
import com.adrielmusic.app.online.artistGenre
import com.adrielmusic.app.ui.buildLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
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
    private fun song(key: String, artist: String, genre: String = "", state: Int = GenreState.NEW) = Song(uri = "u$key", fileKey = key, title = key, artist = artist, genre = genre, genreState = state)

    @Test fun `gravado no arquivo`() {
        val expected = mapOf(
            "Rock" to "Rock", "(17)" to "Rock", "17" to "Rock", "(17)Hard Rock" to "Rock", "7" to "Rap", "(52)" to "Eletrônica", "(79)" to "Rock", "86" to "Latina", "(114)" to "Samba",
            "Hip-Hop/Rap" to "Rap", "Nu Metal" to "Metal", "Rap Metal" to "Metal", "Funk Rock" to "Rock", "Funk Carioca" to "Funk", "sertanejo universitário" to "Sertanejo", "Música Sertaneja" to "Sertanejo",
            "Forró Eletrônico" to "Forró", "Rock Nacional" to "Rock", "R&B/Soul" to "R&B", "Drum & Bass" to "Eletrônica", "Alternative" to "Rock", "Alternative Metal" to "Metal", "K-Pop" to "K-pop",
            "Pop; Rock" to "Pop", "MPB" to "MPB", "bossa nova" to "Bossa nova", "Soundtrack" to "Trilha sonora", "Vaporwave" to "Vaporwave",
            // Não dizem nada.
            "" to "", "(0)" to "", "0" to "", "12" to "", "(12)" to "", "255" to "", "Other" to "", "Outros" to "", "Music" to "", "www.baixar.com.br" to "", "baixar.com.br" to "", "Desconhecido" to "",
        )
        assertEquals(expected, expected.mapValues { genreFromTag(it.key) })
        GENRES.forEach { assertEquals(it, knownGenre(it)) }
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
        assertEquals("Metal", artistGenre(answer(band), listOf("linkin park")))
        assertEquals("", artistGenre(answer(band), listOf("Lincoln")))
        assertEquals("Sertanejo", artistGenre(answer(artist("NAPA"), artist("Napa", "sertanejo" to 2), artist("Napa", "metal" to 1)), listOf("NAPA")))
        assertEquals("Rock", artistGenre(answer(artist("Legiao Urbana", "brazilian rock" to 1, alias = "Legião Urbana")), listOf("Legião Urbana")))
        assertEquals("", artistGenre("""{"artists":[{"name":"Lia"}]}""", listOf("Lia")))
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
        val finder = GenreFinder(dao, { if (it.title == "arquivo") "Axé" else "" }, { if (!online) throw IOException(); it.map { names -> asked += names.first(); if (names.first() == "Banda") "Rock" else "" } }, { allowed }) { pauses += it }
        suspend fun run(): GenreResult { val r = CoroutineScope(Dispatchers.Unconfined).async(start = CoroutineStart.UNDISPATCHED) { finder.results.first() }; finder.run(); return r.await() }
        suspend fun genres() = dao.allSongs().associate { it.title to it.genre }

        assertEquals(3, run().found)
        assertEquals(mapOf("primeira" to "", "arquivo" to "Axé", "igual" to "Axé", "escolhida" to "Samba", "rui" to "Samba", "banda" to "", "rara" to "", "sem artista" to "", "minha" to ""), genres())
        allowed = false; online = true; finder.run()
        assertEquals(emptyList<String>(), asked)
        allowed = true
        assertEquals(GenreResult(1, 2), run())
        assertEquals(setOf("Fora do acervo", "Banda", "Ninguém"), asked.toSet())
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
        GenreFinder(dao, { "" }, { if (asks++ % 3 != 2) throw IOException("503"); it.map { names -> if (names[0] == "Artista 3" && it.size > 1) "" else "Rock" } }, { true }) {}.run()
        assertEquals(List(6) { "Rock" }, dao.allSongs().map { it.genre })

        // Fora do ar por muito tempo: desiste da rodada, sem dar as músicas por procuradas, e depois continua sozinho.
        dao.insertSong(song("tarde", "Outro", state = GenreState.SEARCH))
        asks = 0
        val finder = GenreFinder(dao, { "" }, { asks++; throw IOException("503") }, { true }) {}
        finder.run()
        assertEquals(6 to 1, asks to dao.observeWithoutGenreCheck().first())
        val scope = CoroutineScope(Dispatchers.Default)
        GenreFinder(dao, { "" }, { it.map { "Jazz" } }, { true }) {}.watch(scope)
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
}
