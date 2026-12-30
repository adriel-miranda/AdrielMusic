package com.adrielmusic.app

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.online.ArtistInfoSearch
import com.adrielmusic.app.online.HttpException
import com.adrielmusic.app.online.WIKIPEDIA
import com.adrielmusic.app.online.onlyFacts
import com.adrielmusic.app.online.people
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.IOException

/** Quem não está na Wikipédia é procurado em outros acervos. */
@RunWith(RobolectricTestRunner::class)
class ArtistElsewhereTest {
    private fun folder() = File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "outros${System.nanoTime()}")

    /** Um mundo com duas "Lia": a do Brasil, que está na Deezer com o número 7, e outra. */
    private inner class World(val bio: String = "", val bioId: String = "certa", val busy: Boolean = false, val folder: File = folder(), val twins: Boolean = false) {
        val asked = mutableListOf<String>()
        fun search() = ArtistInfoSearch(folder, { it.replace("singer", "cantora") }) { address ->
            val url = Uri.decode(address).also { asked += it }
            when {
                "wikipedia.org" in url -> """{"query":{"pages":[]}}"""
                "search/artist" in url && twins -> """{"data":[{"id":7,"name":"Lia","nb_fan":900},{"id":8,"name":"Lia","nb_fan":800}]}"""
                "artist/8/top" in url -> "{}"
                "search/artist" in url -> """{"data":[{"id":7,"name":"Lia","nb_fan":682048,"picture_xl":""}]}"""
                "artist/7/albums" in url -> """{"total":2,"data":[{"id":1,"title":"Farol","release_date":"2020-06-28","fans":9,"record_type":"album"},{"id":2,"title":"Rio","release_date":"2018-01-01","fans":1,"record_type":"single"}]}"""
                "artist/7/top" in url -> """{"data":[{"title":"Rio"},{"title":"Rio (Ao Vivo)"},{"title":"Ponte"}]}"""
                "/album/1" in url -> """{"genres":{"data":[{"name":"MPB"}]}}"""
                "musicbrainz" in url && busy -> throw HttpException(503)
                "artist?fmt" in url -> """{"artists":[{"id":"outra","name":"Lia"},{"id":"certa","name":"LIA"}]}"""
                "artist/outra" in url -> """{"id":"outra","type":"Person","country":"ES","relations":[{"url":{"resource":"https://www.deezer.com/artist/70"}}],"release-groups":[{"title":"Otra"}]}"""
                "artist/certa" in url -> """{"id":"certa","type":"Group","country":"BR","life-span":{"begin":"2013-02"},"relations":[{"url":{"resource":"https://www.deezer.com/artist/7"}}],"tags":[{"name":"nu metal","count":2},{"name":"legal","count":5}]}"""
                "theaudiodb" in url -> if (bio.isEmpty()) """{"artists":null}""" else """{"artists":[{"idArtist":"5","strArtist":"Lia","strMusicBrainzID":"$bioId","strGenre":"MPB","intFormedYear":"2013","strBiographyPT":null,"strBiographyEN":"$bio"}]}"""
                else -> throw AssertionError(url)
            }
        }
    }

    private val long = "Lia is a singer from the north who writes her own songs and plays guitar around the country."

    @Test fun `sem artigo, vale a biografia de outro acervo, da pessoa certa`() = runBlocking {
        val info = World(long).search().of("Lia")!!
        assertEquals("TheAudioDB", info.source)
        assertTrue(info.translated && "cantora" in info.text && info.page.endsWith("/5"))
        assertEquals("MPB · desde 2013", info.summary)
        // A biografia da outra Lia não serve, mesmo com o nome igual.
        assertTrue(World(long, bioId = "outra").search().of("Lia")!!.onlyFacts)
        // Com o MusicBrainz ocupado, basta o texto citar uma música ou um álbum; propaganda não serve.
        assertTrue(World("$long Her album Farol came out in 2020.".replace("Farol", "Segredo Azul"), busy = true).search().of("Lia", titles = listOf("Segredo Azul"))!!.source == "TheAudioDB")
        assertTrue(World(long, busy = true).search().of("Lia")!!.onlyFacts)
        assertTrue(World("$long Download at www.lia.example").search().of("Lia")!!.onlyFacts)
    }

    @Test fun `sem nenhuma biografia, um resumo com o que se sabe`() = runBlocking {
        val world = World()
        val info = world.search().of("Lia", titles = listOf("Segredo"))!!
        assertEquals("Grupo · Brasil · Nu metal", info.summary)
        assertEquals(
            "Origem: Brasil.\nInício: 2013.\nGênero: Nu metal.\nFãs na Deezer: 682 mil.\nLançamentos na Deezer: 2, o mais antigo de 2018.\nMais ouvidas: “Rio”, “Ponte”.\nÁlbuns: “Farol” (2020).",
            info.text,
        )
        assertEquals("https://www.deezer.com/artist/7" to true, info.page to info.onlyFacts)
        assertTrue(world.asked.none { "Segredo" in it })
        // Guardado: da segunda vez, sem internet.
        val times = world.asked.size
        assertEquals(info, world.search().of("lia")); assertEquals(times, world.asked.size)
    }

    @Test fun `um acervo ocupado nao impede o resumo, e a busca se repete no dia seguinte`() = runBlocking {
        val world = World(busy = true)
        val info = world.search().of("Lia")!!
        assertEquals("MPB", info.summary); assertFalse("Origem" in info.text)
        val saved = world.folder.listFiles()!!.single()
        assertEquals(1, org.json.JSONObject(saved.readText()).getInt("days"))
        saved.writeText(org.json.JSONObject(saved.readText()).put("at", System.currentTimeMillis() - 90_000_000L).toString())
        assertEquals("Grupo · Brasil · Nu metal", World(folder = world.folder).search().of("Lia")!!.summary)
        // Sem internet, continua o que já havia.
        saved.writeText(org.json.JSONObject(saved.readText()).put("at", 0).toString())
        assertEquals("Grupo · Brasil · Nu metal", ArtistInfoSearch(world.folder, { null }) { throw IOException() }.of("Lia")!!.summary)
    }

    @Test fun `entre artistas de mesmo nome, so com certeza`() = runBlocking {
        assertNull(World(twins = true).search().of("Lia", titles = listOf("Outra coisa")))
        assertEquals("Grupo · Brasil · Nu metal", World(twins = true).search().of("Lia", titles = listOf("Farol"))!!.summary)
    }

    @Test fun `quem nenhum acervo conhece`() = runBlocking {
        assertNull(ArtistInfoSearch(folder(), { null }) { "{}" }.of("Ninguém"))
        assertEquals(listOf("950", "682 mil", "1 milhão", "1,2 milhão", "2 milhões", "15 milhões"), listOf(950, 682_048, 1_000_000, 1_250_000, 2_000_000, 15_400_000).map(::people))
    }

    /** Com ACERVOS no ambiente, pergunta aos acervos de verdade. A Wikipédia fica de fora para testar os outros. */
    @Test fun real() = runBlocking {
        assumeTrue(System.getenv("ACERVOS") != null)
        val get = Class.forName("com.adrielmusic.app.online.ArtistInfoKt").getDeclaredMethod("download", String::class.java).apply { isAccessible = true }
        val search = ArtistInfoSearch(folder(), { null }) { url ->
            if (WIKIPEDIA.lowercase().take(4) in url) "{}" else try { get(null, url) as String } catch (e: java.lang.reflect.InvocationTargetException) { println("REAL falha ${e.cause} ${url.take(60)}"); throw e.cause!! }
        }
        for ((name, title) in System.getenv("ACERVOS")!!.split(';').map { it.substringBefore('=') to it.substringAfter('=') })
            println("REAL == $name\n" + runCatching { search.of(name, listOf(title.lowercase()), listOf(title)) }.fold({ it?.let { i -> "${i.source} | ${i.name} | ${i.summary} | ${i.page}\n${i.text.take(700)}" } ?: "nada" }, { it.toString() }))
    }
}
