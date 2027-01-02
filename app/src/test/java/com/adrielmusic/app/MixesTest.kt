package com.adrielmusic.app

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.AutoBackup
import com.adrielmusic.app.data.BackupFolder
import com.adrielmusic.app.data.Listen
import com.adrielmusic.app.data.LyricLine
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.LyricsIndex
import com.adrielmusic.app.data.SettingsStore
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.TidyNames
import com.adrielmusic.app.data.answerRequest
import com.adrielmusic.app.data.cleanName
import com.adrielmusic.app.data.looksMessy
import com.adrielmusic.app.data.mixes
import com.adrielmusic.app.data.similarTo
import com.adrielmusic.app.floating.CapsuleVerse
import com.adrielmusic.app.floating.verseNow
import com.adrielmusic.app.online.OfficialName
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class MixesTest {
    private val today = LocalDate.of(2026, 5, 20)
    private fun at(days: Long, minute: Long = 0) = today.minusDays(days).atTime(12, 0).plusMinutes(minute).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun song(id: Long, title: String = "Música $id", artist: String = "Artista ${id % 4}", genre: String = "", language: String = "", played: Long = 0, added: Long = at(300)) =
        Song(id = id, uri = "file:///$id", fileKey = "k$id", title = title, artist = artist, genre = genre, language = language, lastPlayedAt = played, addedAt = added)
    private fun listen(song: Song, days: Long, minute: Long = 0) = Listen(startedAt = at(days, minute), fileKey = song.fileKey, title = song.title, artist = song.artist, artworkPath = null, listenedMs = 60_000)

    @Test fun `mixes do dia`() {
        val rock = (1L..8).map { song(it, genre = "Nu metal", language = "en", played = at(3)) }
        val samba = (11L..16).map { song(it, genre = "Samba", language = "pt", played = at(100)) }
        val few = (21L..23).map { song(it, genre = "Jazz", language = "fr", added = at(1)) }
        val listens = rock.flatMapIndexed { i, s -> (0..i).map { listen(s, 3, i * 10L + it) } }
        val all = mixes(rock + samba + few, listens, today, ZoneOffset.UTC)
        val by = all.associateBy { it.id }
        assertEquals(listOf(8L, 7, 6, 5, 4, 3, 2, 1), by.getValue("mes").songs.map { it.id })
        assertEquals("Mix nu metal", by.getValue("genero:Nu metal").name)
        assertEquals(rock.toSet(), by.getValue("genero:Nu metal").songs.toSet())
        assertEquals("só as que não tocam há meses", samba.toSet(), by.getValue("esquecidas").songs.toSet())
        assertEquals("Mix em inglês", by.getValue("idioma:en").name)
        assertFalse("três músicas não fazem um mix", "genero:Jazz" in by)
        assertEquals("o mesmo o dia todo", all, mixes(rock + samba + few, listens + listen(samba[0], 0), today, ZoneOffset.UTC).let { new -> all.map { old -> if (old.id in setOf("mes")) old else new.first { it.id == old.id } } })
        assertEquals(emptyList<Any>(), mixes(emptyList(), emptyList(), today, ZoneOffset.UTC))
    }

    @Test fun `parecidas comecam pela musica e nao levam quem nao combina`() {
        val base = song(1, genre = "Samba", language = "pt")
        val same = (2L..5).map { song(it, genre = "Samba", language = "pt") }
        val stranger = song(9, artist = "Outra pessoa", genre = "Metal", language = "pt")
        val together = song(10, artist = "Mais alguém", genre = "Jazz")
        val list = similarTo(base, same + stranger + together + base, listOf(listen(base, 5), listen(together, 5, 4)))
        assertEquals(base, list[0])
        assertEquals((same + together).toSet(), list.drop(1).toSet())
    }

    @Test fun `pedido falado`() {
        val numb = song(1, "Numb", "Linkin Park", "Nu metal", "en"); val faint = song(2, "Faint", "Linkin Park", "Nu metal", "en")
        val sea = song(3, "Maré Alta", "Lia", "Samba", "pt").copy(favoritedAt = 5)
        val all = listOf(numb, faint, sea)
        fun ask(text: String) = answerRequest(text, all, listOf("Treino" to listOf(faint)))
        assertEquals(numb, ask("Toque Numb do Linkin Park")!!.songs[0])
        assertEquals(setOf(numb, faint), ask("linkin park")!!.songs.toSet())
        assertEquals(listOf(faint), ask("tocar a playlist treino")!!.songs)
        assertEquals(listOf(sea), ask("minhas favoritas".removePrefix("minhas "))!!.songs)
        assertEquals(listOf(sea), ask("toque mare alta no adrielmusic")!!.songs.take(1))
        assertEquals(setOf(numb, faint), ask("toque nu metal")!!.songs.toSet())
        assertNull(ask("coisa que não existe"))
    }

    @Test fun `acha a musica por um pedaco da letra`() {
        val index = LyricsIndex(listOf(
            Lyrics("a", "O barco partiu de manhã\nE a maré levou meu coração\nPra longe daqui", null),
            Lyrics("b", "Chove lá fora\nE eu aqui dentro", "[00:01.00]Chove lá fora\n[00:04.00]E eu aqui dentro"),
        ))
        assertEquals("a" to "E a maré levou meu coração", index.find("mare levou meu coracao").single().let { it.fileKey to it.verse })
        assertEquals("com uma palavra lembrada errado", "a", index.find("a maré levou seu coração").firstOrNull()?.fileKey)
        assertEquals("b", index.find("fora e eu aqui").single().fileKey)
        assertEquals(0, index.find("abacaxi azul voador").size)
        assertEquals(0, index.find("e").size)
    }

    @Test fun `limpa nomes de video sem estragar os certos`() {
        fun clean(title: String, artist: String = "") = cleanName(song(1, title, artist)).let { it.artist to it.title }
        assertEquals("Lia" to "Farol", clean("Lia - Farol (Clipe Oficial)"))
        assertEquals("Lia" to "Farol", clean("Lia - Farol [Official Video]", "Lia - Topic"))
        assertEquals("Lia" to "Farol (Ao Vivo)", clean("Farol (Ao Vivo)", "Lia"))
        assertEquals("Lia" to "I Love Music", clean("I Love Music", "Lia"))
        assertEquals("Lia" to "Dirty Video", clean("Dirty Video", "Lia"))
        assertFalse(song(1, "Farol", "Lia").looksMessy())
        assertTrue(song(1, "Lia - Farol (Letra)", "Canal X").looksMessy())
    }

    @Test fun `sugestao usa o nome e a capa das lojas`() = runBlocking {
        val store = listOf(OfficialName("Farol", "Lia", "Litoral", "https://e-cdns-images.dzcdn.net/a/1000x1000.jpg"))
        val asked = mutableListOf<String>()
        val tidy = TidyNames { title, artist, _ -> asked += "$artist/$title"; if (title == "Farol" && artist == "Lia") store else emptyList() }
        val messy = tidy.suggest(song(1, "Lia - Farol (Clipe Oficial)", "Canal das Letras"))!!
        assertEquals(listOf("Farol", "Lia", "Litoral"), listOf(messy.title, messy.artist, messy.album))
        assertEquals(store[0].coverUrl, messy.coverUrl)
        // O nome já estava certo: só falta a capa.
        tidy.suggest(song(2, "Farol", "Lia"))!!.let { assertFalse(it.renames); assertEquals(store[0].coverUrl, it.coverUrl) }
        assertNull(tidy.suggest(song(3, "Outra", "Alguém")))
        assertEquals("Lia" to "Farol", TidyNames { _, _, _ -> throw IOException() }.offline(song(1, "Lia - Farol (Clipe Oficial)", ""))!!.let { it.artist to it.title })
    }

    @Test fun `verso da capsula`() {
        val lines = listOf(LyricLine(1_000, "Hello"), LyricLine(5_000, "Olá"), LyricLine(9_000, ""), LyricLine(12_000, "Bye"))
        val pt = mapOf("Hello" to "Oi", "Olá" to "Olá")
        assertNull("antes do canto", verseNow(lines, pt, 500))
        assertEquals(CapsuleVerse("Hello", "Oi"), verseNow(lines, pt, 2_000))
        assertEquals("sem repetir o que já é português", CapsuleVerse("Olá", null), verseNow(lines, pt, 6_000))
        assertNull("parte sem canto", verseNow(lines, pt, 10_000))
        assertEquals(CapsuleVerse("Bye", null), verseNow(lines, emptyMap(), 13_000))
        assertNull("música sem canto no fim", verseNow(lines, pt, 60_000))
    }

    @Test fun `copia automatica uma vez por semana, guardando quatro`() = runBlocking {
        val settings = SettingsStore(ApplicationProvider.getApplicationContext())
        val day = 24 * 3600_000L
        var now = 1_800_000_000_000
        val files = linkedMapOf("minha.zip" to Uri.parse("x:minha"))
        var broken = false
        val folder = object : BackupFolder {
            override fun create(name: String) = if (broken) null else Uri.parse("x:$name").also { files[name] = it }
            override fun files() = files.toList()
            override fun delete(file: Uri) { files.values.remove(file) }
        }
        val auto = AutoBackup(settings, {}, { folder }, { now })
        assertNull("sem pasta, nada acontece", auto.runIfDue())
        settings.update { it.copy(autoBackupFolder = "x") }
        repeat(6) { assertEquals(true, auto.runIfDue()); assertNull(auto.runIfDue()); now += 7 * day }
        assertEquals(5, files.size)
        assertTrue("as da pessoa ficam", "minha.zip" in files)
        broken = true
        assertEquals(false, auto.runIfDue())
        assertTrue(settings.settings.value.autoBackupFailed)
        broken = false
        assertEquals("tenta de novo sem esperar outra semana", true, auto.runIfDue())
        assertFalse("a pasta é deste celular: não vai na cópia", settings.export().has("autoBackupFolder"))
        settings.update { it.copy(autoBackupFolder = "") }
    }
}
