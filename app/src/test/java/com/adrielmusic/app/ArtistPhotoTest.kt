package com.adrielmusic.app

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.online.ArtistInfo
import com.adrielmusic.app.online.ArtistPhoto
import com.adrielmusic.app.online.ArtistPhotoSearch
import com.adrielmusic.app.online.isPhoto
import com.adrielmusic.app.online.plainText
import com.adrielmusic.app.ui.PhotoState
import com.adrielmusic.app.ui.coverInstead
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ArtistPhotoTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private fun folder() = File(context.cacheDir, "fotos${System.nanoTime()}")
    private fun image(size: Int = 400) = ByteArrayOutputStream().also { Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    private fun info(name: String, work: String = "") = ArtistInfo(name, "", "texto", "https://pt.wikipedia.org/wiki/" + name.replace(' ', '_'), "pt", work = work)
    private fun wiki(file: String, english: String = "") =
        """{"query":{"pages":[{"title":"x"${if (file.isEmpty()) "" else ""","pageimage":"$file","thumbnail":{"source":"https://thumb.wikimedia.org/$file?utm_source=pt.wikipedia.org"}"""}${if (english.isEmpty()) "" else ""","langlinks":[{"lang":"en","title":"$english"}]"""}}]}}"""
    private fun artist(id: Int, name: String, fans: Int, picture: String = "p$id") = """{"id":$id,"name":"$name","nb_fan":$fans,"picture_xl":"https://cdn-images.dzcdn.net/images/artist/$picture/1000x1000.jpg"}"""
    private fun data(vararg items: String) = """{"data":[${items.joinToString(",")}]}"""

    @Test fun `a foto do artigo vem antes, com o autor, e fica guardada`() = runBlocking {
        val asked = mutableListOf<String>()
        val dir = folder()
        val credit = """{"query":{"pages":[{"imageinfo":[{"extmetadata":{"Artist":{"value":"<a href=\"x\">Rui &amp; Cia</a>"},"LicenseShortName":{"value":"CC BY-SA 4.0"}}}]}]}}"""
        val search = ArtistPhotoSearch(dir, { _, _, _ -> info("Lia") }) { url ->
            asked += url
            if ("thumb.wikimedia" in url) image() else (if ("extmetadata" in url) credit else if ("//en." in url) wiki("Lia_ao_vivo.jpg") else wiki("Lia_logo.png", "Lia (singer)")).toByteArray()
        }
        // O artigo em português só tem o logotipo: vale a foto do mesmo artigo em inglês.
        val photo = search.of("Lia")!!
        assertEquals("Foto: Rui & Cia · CC BY-SA 4.0 · Wikimedia Commons", photo.credit)
        assertTrue(photo.file.length() > 0 && asked.none { "deezer" in it })
        assertTrue(asked.any { "Lia%20(singer)" in it })
        asked.clear()
        assertEquals(photo, search.of("Lia"))
        // Sem internet, a guardada continua servindo.
        assertEquals(photo, ArtistPhotoSearch(dir, { _, _, _ -> throw IOException() }) { throw IOException() }.of("Lia"))
        assertEquals(emptyList<String>(), asked)
    }

    @Test fun `sem foto na Wikipedia vale a Deezer, e entre nomes iguais o que canta as musicas`() = runBlocking {
        val asked = mutableListOf<String>()
        fun search(info: ArtistInfo?, answers: Map<String, String>) = ArtistPhotoSearch(folder(), { _, _, _ -> info }) { url ->
            asked += url
            if ("dzcdn" in url) image() else (answers.entries.firstOrNull { it.key in url }?.value ?: data()).toByteArray()
        }
        suspend fun used(s: ArtistPhotoSearch, name: String, titles: List<String> = emptyList()): String { asked.clear(); return s.of(name, emptyList(), titles)?.let { asked.last().substringAfter("artist/").substringBefore('/') }.orEmpty() }
        val smiths = mapOf(
            "q=Aaron%20Smith" to data(artist(1, "Aaron Smith", 900), artist(2, "Aaron Smith", 50), artist(3, "Aaron Smith Trio", 9999), artist(4, "Aaron Smith", 9999, "")),
            "artist/1/" to data("""{"title":"Unspoken"}"""), "artist/2/" to data("""{"title":"Dancin (Krono Remix)"}"""),
        )
        assertEquals("p2", used(search(info("Aaron Smith", "Dancin'"), smiths), "Aaron Smith, Krono", listOf("Dancin' (feat. Luvli) - Krono Remix")))
        assertTrue(asked.none { "ancin" in it.substringAfter("deezer") })
        assertEquals("p1", used(search(null, smiths), "Aaron Smith"))
        // O mesmo da biografia; sem ela, o principal é o mais conhecido.
        val two = mapOf("q=The%20Chainsmokers&" to "", "q=Coldplay" to data(artist(6, "Coldplay", 900)), "q=The%20Chainsmokers%2C" to data(), "q=The%20Chainsmokers" to data(artist(5, "The Chainsmokers", 90)))
        assertEquals("p6", used(search(info("Coldplay"), two + ("pt.wiki" to wiki(""))), "The Chainsmokers, Coldplay"))
        assertEquals("p6", used(search(null, two), "The Chainsmokers, Coldplay"))
        // A silhueta de quem não tem foto não vale.
        assertEquals("", used(search(null, mapOf("q=Lia" to data(artist(1, "Lia", 5, "d41d8cd98f00b204e9800998ecf8427e")))), "Lia"))
    }

    @Test fun `recusa nao vira resposta`() = runBlocking {
        val dir = folder()
        val refused = """{"error":{"code":4,"message":"Quota limit exceeded"}}""".toByteArray()
        assertTrue(runCatching { ArtistPhotoSearch(dir, { _, _, _ -> null }) { refused }.of("Lia") }.exceptionOrNull() is IOException)
        var asks = 0
        val none = ArtistPhotoSearch(dir, { _, _, _ -> null }) { asks++; data().toByteArray() }
        assertEquals(null to null, none.of("Lia") to none.of("Lia"))
        assertEquals(1, asks)
        // Uma imagem quebrada não serve.
        assertEquals(null, ArtistPhotoSearch(folder(), { _, _, _ -> null }) { if ("dzcdn" in it) "erro".toByteArray() else data(artist(1, "Lia", 5)).toByteArray() }.of("Lia"))
    }

    @Test fun `a capa so aparece sem internet`() {
        val found = PhotoState.Found(ArtistPhoto(File("a"), ""))
        assertEquals(listOf(false, false, false), listOf(PhotoState.Loading, PhotoState.NotFound, found).map { coverInstead(it, true) })
        assertEquals(listOf(true, true, true, false), listOf(PhotoState.Offline, PhotoState.Loading, PhotoState.NotFound, found).map { coverInstead(it, false) })
        assertEquals(listOf(true, false, false, false), listOf("Lia_2020.JPG", "Lia_logo.png", "Lia.svg", "Assinatura Lia.png").map(::isPhoto))
        assertEquals("Rui & Cia", plainText("<b>Rui</b>  &amp;\nCia"))
    }

    /** Só com REAL no ambiente: usa a internet de verdade. */
    @Test fun real() = runBlocking {
        val out = File(System.getenv("REAL") ?: return@runBlocking)
        val infos = com.adrielmusic.app.online.ArtistInfoSearch(folder(), { null })
        val search = ArtistPhotoSearch(out, infos::of)
        for ((name, title) in listOf("Fall Out Boy" to "Immortals", "The Chainsmokers, Coldplay" to "Something Just Like This", "Aaron Smith, Krono, Luvli" to "Dancin (feat. Luvli) - Krono Remix", "Linkin Park" to "Numb", "AniRap" to "Rap do Itadori", "Matuê" to "333", "Krono" to "Redlight", "Racionais MC's" to "Vida Loka"))
            println("REAL $name -> " + runCatching { search.of(name, emptyList(), listOf(title)) }.fold({ it?.let { p -> p.file.name + " " + p.credit } }, { it.toString() }))
    }
}
