package com.adrielmusic.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.room.Room
import com.adrielmusic.app.data.Accent
import com.adrielmusic.app.data.ArtistOrigin
import com.adrielmusic.app.data.BandMember
import com.adrielmusic.app.data.CountryArtists
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.PlacedArtist
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.ThemeMode
import com.adrielmusic.app.data.WorldArtists
import com.adrielmusic.app.data.artistsToPlace
import com.adrielmusic.app.data.comparable
import com.adrielmusic.app.data.worldArtists
import com.adrielmusic.app.online.ArtistInfo
import com.adrielmusic.app.online.OriginFinder
import com.adrielmusic.app.online.countryInText
import com.adrielmusic.app.ui.AdrielMusicTheme
import com.adrielmusic.app.ui.ArtistPage
import com.adrielmusic.app.ui.PhotoState
import com.adrielmusic.app.ui.WorldMap
import com.adrielmusic.app.ui.screens.CountriesPane
import com.adrielmusic.app.ui.screens.CountryScreen
import com.adrielmusic.app.ui.screens.countriesNamed
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.net.URLDecoder

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w393dp-h851dp-xhdpi")
class WorldTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val map by lazy { WorldMap.of(rule.activity) }
    private fun song(id: Long, artist: String, title: String = "M$id") = Song(id = id, uri = "file:///$id", fileKey = "k$id", title = title, artist = artist)

    @Test fun `o mapa tem os paises e sabe onde cada um fica`() {
        assertTrue(map.countries.size > 230)
        // O centro de cada um cai nele mesmo, até nos que ficam dentro de outro.
        for (code in "BR US GB JP LS ZA VA SM PT FR NO XK TW UA RU AU AR CL IN KR CA MX".split(' ')) map[code]!!.let { assertEquals(code, map.at(it.x, it.y, 200f)?.code) }
        assertNull("no meio do Pacífico não há país", map.at(-27_000f, 6_000f, 300f))
        assertEquals("uma ilha pequena aceita toque ao lado", "BB", map["BB"]!!.let { map.at(it.x + 90, it.y, 200f)?.code })
        assertEquals("todo código de país cabe no mapa", emptyList<String>(), listOf("JM", "CV", "SG", "MT", "HK", "PR", "GL", "FJ").filter { map[it] == null })
    }

    @Test fun `separa os artistas de um credito`() {
        val known = listOf(ArtistOrigin("tyler the creator", "US", "", 1), ArtistOrigin("lia caete", "", "", 0, Long.MAX_VALUE / 2), ArtistOrigin("rui", "PT", "", 1)).associateBy { it.name }
        assertEquals(listOf("Lia", "Caetê", "Nova"), artistsToPlace(listOf("Tyler, The Creator", "Lia, Caetê", "Nova feat. Rui", ""), known, Long.MAX_VALUE / 2))
        val world = worldArtists(listOf(song(1, "Tyler, The Creator"), song(2, "Rui"), song(3, "Nova feat. Rui"), song(4, "Sumido")), known.values + ArtistOrigin("nova", "BR", "Recife", 1) + ArtistOrigin("sumido"))
        assertEquals(mapOf("BR" to listOf("Nova"), "US" to listOf("Tyler, The Creator"), "PT" to listOf("Rui")), world.countries.associate { c -> c.code to c.artists.map { it.name } })
        assertEquals(2, world.countries.first { it.code == "PT" }.artists[0].songs.size)
        assertEquals(listOf("Sumido"), world.unknown.map { it.name })
        assertEquals(0, world.waiting)
        assertEquals("Nasceu em Recife", world.countries.first { it.code == "BR" }.artists[0].detail)
    }

    @Test fun `descobre onde cada um nasceu`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(rule.activity, MusicDatabase::class.java).build()
        val dao = db.dao()
        listOf("Farrokh", "Banda Um", "Repetida" to "Certa", "Só Biografia", "Ninguém", "Escolhida").forEachIndexed { i, a ->
            val (artist, title) = if (a is Pair<*, *>) a.first as String to a.second as String else a as String to "M$i"
            dao.insertSong(song(i + 1L, artist, title))
        }
        dao.saveOrigins(listOf(ArtistOrigin("escolhida", "PT", "", ArtistOrigin.CHOSEN)))
        var fail = true
        val asked = mutableListOf<String>()
        val finder = OriginFinder(dao, flowOf(true), { name -> when (name) {
            "Só Biografia" -> ArtistInfo(name, "cantora barbadense", "É uma cantora.", "", "pt")
            "Zé" -> ArtistInfo(name, "baterista chileno", "Tocou na Banda Um.", "", "pt")
            "Comum" -> ArtistInfo(name, "jogador francês", "Outra pessoa de mesmo nome.", "", "pt")
            else -> null
        } }, { address ->
            val url = URLDecoder.decode(address, "UTF-8")
            asked += url
            when {
                fail -> throw IOException()
                "arid:" in url -> """{"artists":[{"id":"p1","name":"Ana","type":"Person","country":"US","begin-area":{"id":"porto","name":"Porto","type":"City","iso-3166-2-codes":["PT-13"]}},{"id":"p2","name":"Rui","type":"Person","country":"BR"},{"id":"p3","name":"Zé","type":"Person"},{"id":"p4","name":"Comum","type":"Person"}]}"""
                "/artist/a2" in url -> """{"relations":[{"type":"member of band","direction":"backward","ended":true,"attributes":["guitar"],"artist":{"id":"p2","name":"Rui"}},
                    {"type":"member of band","direction":"backward","ended":true,"attributes":["bass"],"artist":{"id":"p1","name":"Ana"}},{"type":"member of band","direction":"backward","ended":false,"attributes":["lead vocals","original"],"artist":{"id":"p1","name":"Ana"}},
                    {"type":"member of band","direction":"backward","ended":true,"artist":{"id":"p3","name":"Zé"}},{"type":"member of band","direction":"backward","ended":true,"artist":{"id":"p4","name":"Comum"}},
                    {"type":"member of band","direction":"forward","artist":{"id":"x","name":"Outro grupo"}},{"type":"collaboration","direction":"backward","artist":{"id":"y","name":"Amigo"}}]}"""
                "/artist?" in url -> """{"artists":[
                    {"id":"a1","name":"Farrokh","type":"Person","country":"GB","begin-area":{"id":"cidade","name":"Stone Town","type":"District"},"tags":[{"count":5,"name":"rock"}]},
                    {"id":"a2","name":"Banda Um","type":"Group","country":"BR"},
                    {"id":"a3","name":"Repetida","type":"Person","country":"SE"},{"id":"a4","name":"Repetida","type":"Person","country":"CL"}]}"""
                "/artist/a3" in url -> """{"recordings":[{"title":"Outra"}]}"""
                "/artist/a4" in url -> """{"recordings":[{"title":"Certa"}]}"""
                "aid:cidade" in url -> """{"areas":[{"id":"cidade","relation-list":[{"relations":[{"type":"part of","direction":"backward","area":{"id":"ilha","name":"Zanzibar"}},{"type":"part of","direction":"forward","area":{"id":"x","iso-3166-1-codes":["FR"]}}]}]}]}"""
                "aid:ilha" in url -> """{"areas":[{"id":"ilha","iso-3166-2-codes":["TZ-15"]}]}"""
                else -> throw AssertionError(url)
            }
        }, {})
        assertEquals("sem internet, tenta depois", false, finder.run())
        assertEquals(1, dao.origins().size)
        fail = false
        assertEquals(true, finder.run())
        val found = dao.origins().associate { it.name to (it.country to it.kind) }
        assertEquals("o país em que nasceu, e não o da carreira", "TZ" to ArtistOrigin.BORN, found["farrokh"])
        assertEquals("BR" to ArtistOrigin.FORMED, found["banda um"])
        assertEquals("quem gravou a música da biblioteca", "CL" to ArtistOrigin.LINKED, found["repetida"])
        assertEquals("BB" to ArtistOrigin.LINKED, found[comparable("Só Biografia")])
        assertEquals("" to ArtistOrigin.UNKNOWN, found[comparable("Ninguém")])
        assertEquals("PT" to ArtistOrigin.CHOSEN, found["escolhida"])
        assertEquals(
            listOf("Ana PT Porto 1 [baixo, vocal] false", "Rui BR  3 [guitarra] true", "Zé CL  3 [] true", "Comum   0 [] true"),
            dao.bandMembers().filter { it.band == "banda um" }.map { "${it.name} ${it.country} ${it.place} ${it.kind} [${it.roles}] ${it.isFormer}" },
        )
        db.close()
    }

    @Test fun `muitos artistas em poucos pedidos, e o pais antes dos detalhes`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(rule.activity, MusicDatabase::class.java).build(); val dao = db.dao()
        repeat(100) { dao.insertSong(song(0, "Artista %03d".format(it)).copy(uri = "u$it", fileKey = "k$it")) }
        var asked = 0; var stop = false
        fun finder() = OriginFinder(dao, flowOf(true), { null }, { address ->
            val url = URLDecoder.decode(address, "UTF-8"); asked++
            when {
                "/area?" in url -> if (stop) throw IOException() else """{"areas":[${Regex("aid:(\\w+)").findAll(url).joinToString { """{"id":"${it.groupValues[1]}","iso-3166-2-codes":["BR-SP"]}""" }}]}"""
                "/artist?" in url -> """{"artists":[${Regex("Artista \\d+").findAll(url).joinToString { """{"id":"${it.value.takeLast(3)}","name":"${it.value}","type":"Person","country":"PT","begin-area":{"id":"c${it.value.takeLast(3)}","name":"Cidade"}}""" }}]}"""
                else -> throw AssertionError(url)
            }
        }, {})
        stop = true
        assertEquals(false, finder().run())
        assertEquals("o país de todos já aparece no mapa", 100, worldArtists(dao.allSongs(), dao.origins()).total)
        stop = false; asked = 0
        assertEquals("outra abertura do app continua dos detalhes", true, finder().run())
        assertEquals(List(100) { "BR" to ArtistOrigin.BORN }, dao.origins().map { it.country to it.kind })
        assertEquals("quatro buscas e duas de cidades", 6, asked)
        asked = 0; finder().run(); assertEquals("feito uma vez só", 0, asked)
        db.close()
    }

    @Test fun `pais na biografia`() {
        mapOf("banda norte-americana de rock" to "US", "cantora sul-coreana" to "KR", "É um rapper brasileiro nascido na Itália" to "BR", "grupo britânico" to "GB", "cantor de pop" to null, "japanese singer" to "JP").forEach { (text, code) -> assertEquals(text, code, countryInText(text)) }
    }

    private fun world() = WorldArtists(
        listOf("US" to 42, "BR" to 31, "GB" to 14, "JP" to 9, "KR" to 5, "FR" to 3, "BB" to 1, "CV" to 1, "AT" to 1).mapIndexed { i, (code, n) ->
            CountryArtists(code, List(n) { PlacedArtist("Artista $code $it", ArtistOrigin("", code, if (it == 0) "Cidade" else "", ArtistOrigin.BORN), listOf(song(i * 100L + it, "x"))) })
        }, listOf(PlacedArtist("Sumido", null, listOf(song(1, "Sumido")))), 4, true,
    )

    @Test fun `toca no pais, aumenta e encontra um pequeno`() {
        var view: View? = null
        val opened = mutableListOf<String>()
        WorldMap.of(rule.activity)
        rule.setContent { view = LocalView.current; AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) { Surface { CountriesPane(world(), true) { opened += it } } } }
        rule.waitUntil(5_000) { runCatching { rule.onNodeWithTag("mapa").fetchSemanticsNode() }.isSuccess }
        fun photo(name: String) {
            val dir = System.getenv("TELA_LETRA") ?: return
            rule.runOnIdle { val b = Bitmap.createBitmap(786, 1702, Bitmap.Config.ARGB_8888); view!!.draw(Canvas(b)); File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        }
        val canvas = rule.onNodeWithTag("mapa")
        val size = canvas.fetchSemanticsNode().size
        val unit = minOf(size.width / (2.04f * WorldMap.HALF_WIDTH), size.height / (2.04f * WorldMap.HALF_HEIGHT))
        fun place(code: String) = map[code]!!.let { Offset(size.width / 2f + it.x * unit, size.height / 2f + it.y * unit) }
        photo("mapa")
        canvas.performTouchInput { click(place("BR")) }
        rule.waitUntil(3_000) { opened == listOf("BR") }
        canvas.performTouchInput { click(place("AU")) }
        rule.waitUntil(3_000) { runCatching { rule.onNodeWithText("Austrália: nenhum artista", substring = true).fetchSemanticsNode() }.isSuccess }

        // Com dois dedos em volta de Barbados, ele fica grande o bastante para tocar.
        val island = place("BB")
        canvas.performTouchInput { pinch(island + Offset(-20f, 0f), island + Offset(-260f, 0f), island + Offset(20f, 0f), island + Offset(260f, 0f)) }
        rule.waitForIdle()
        photo("mapa-perto")
        canvas.performTouchInput { click(island) }
        rule.waitUntil(3_000) { opened.lastOrNull() == "BB" }
        rule.onNodeWithContentDescription("Ver o mundo inteiro").performClick()
        rule.waitForIdle()
        canvas.performTouchInput { click(place("BR")) }
        rule.waitUntil(3_000) { opened.lastOrNull() == "BR" && opened.size == 3 }
        rule.onNodeWithText("Estados Unidos").performClick()
        assertEquals("US", opened.last())
    }

    @Test fun `lista do pais com biografias`() {
        var artist = ""
        rule.setContent {
            AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) { Surface {
                CountryScreen("BB", world(), mapOf("artista bb 0" to listOf(BandMember("artista bb 0", "Rui", "PT", "Porto", ArtistOrigin.BORN, "baixo"), BandMember("artista bb 0", "Ana", "BR", "", ArtistOrigin.LINKED, isFormer = true), BandMember("artista bb 0", "Zé", isFormer = true, position = 2))), {}, { artist = it }, { ArtistPage.Found(ArtistInfo(it, "cantora", "Nasceu em uma ilha e canta desde cedo.", "", "pt")) }, { PhotoState.NotFound }) { _, _ -> }
            } }
        }
        rule.onNodeWithText("Nasceu em Cidade").assertExists()
        rule.waitUntil(3_000) { runCatching { rule.onNodeWithText("Nasceu em uma ilha e canta desde cedo.").fetchSemanticsNode() }.isSuccess }
        System.getenv("TELA_LETRA")?.let { dir -> rule.runOnIdle { val b = Bitmap.createBitmap(786, 1702, Bitmap.Config.ARGB_8888); rule.activity.window.decorView.draw(Canvas(b)); File(dir, "pais.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
        for (text in listOf("Portugal, nasceu em Porto", "Baixo", "Já fizeram parte", "Brasil (país da carreira)", "País não encontrado")) rule.onNodeWithText(text).assertExists()
        rule.onNodeWithText("Artista BB 0").performClick()
        assertEquals("Artista BB 0", artist)
    }

    // No simulador, uma caixa com campo de texto só fica parada em uma tela pequena.
    @Config(qualifiers = "w320dp-h470dp-mdpi")
    @GraphicsMode(GraphicsMode.Mode.LEGACY)
    @Test fun `escolhe o pais de quem esta sem`() {
        var chosen = ""
        rule.setContent { AdrielMusicTheme(ThemeMode.DARK, Accent.entries[0]) { CountryScreen("", world(), emptyMap(), {}, {}, { ArtistPage.Loading }, { PhotoState.NotFound }) { who, where -> chosen = "$who/$where" } } }
        rule.onNodeWithContentDescription("Escolher o país de Sumido").performClick()
        rule.onNodeWithText("Albânia", substring = true).performClick()
        assertEquals("Sumido/AL", chosen)
        assertEquals(listOf("JP"), countriesNamed("japao").map { it.first })
        assertTrue(countriesNamed("").size > 240)
    }
}
