package com.adrielmusic.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.ListedSong
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.SongMatcher
import com.adrielmusic.app.data.parseSongList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SongListTest {
    @Test fun `le tabela html sem fechamento, csv e texto`() {
        val html = """<!doctype html><title>Pedal - links</title><p>2 m&uacute;sicas<table><tr><th>#<th>M&uacute;sica<th>Artista<th>Dura&ccedil;&atilde;o<th>Link</tr>
            <tr><td>1<td>Mar&eacute; &amp; Sol<td>Lia<td>3:45<td><a href="https://x">https://x</a><td>outro</tr>
            <tr class=c><td>2<td>Noite<td>Rui<td>1:02:03<td></tr></table></html>"""
        val list = parseSongList(html, "a.html")
        assertEquals("Pedal", list.name)
        assertEquals(listOf(ListedSong("Maré & Sol", "Lia", 225_000), ListedSong("Noite", "Rui", 3_723_000)), list.songs)
        assertEquals(
            listOf(ListedSong("Um, dois \"três\"", "Lia"), ListedSong("Noite", "Rui")),
            parseSongList("\uFEFFTitle,Artist\n\"Um, dois \"\"três\"\"\",Lia\nNoite,Rui\n", "treino.csv").songs,
        )
        val text = parseSongList("1. Lia - Maré\n\nRui – Noite - Ao Vivo\nsem formato", "minha_lista.txt")
        assertEquals("minha lista", text.name)
        assertEquals(listOf(ListedSong("Maré", "Lia"), ListedSong("Noite - Ao Vivo", "Rui")), text.songs)
        assertEquals(0, parseSongList("<html><p>nada</html>", "x.html").songs.size)
    }

    private var next = 1L
    private fun song(title: String, artist: String = "", seconds: Long = 200) =
        Song(id = next++, uri = "u$next", fileKey = "k$next", title = title, artist = artist, durationMs = seconds * 1000)

    @Test fun `reconhece a mesma musica e nao confunde versoes`() {
        val m = SongMatcher(
            listOf(
                song("What I’ve Done (Official 4K Video)", "Linkin Park"), song("Skillet - Hero", "", 186), song("Coração", "LIA TORRES"),
                song("Cold Heart (PNAU Remix)", "Dua Lipa & Elton John"), song("Numb", "Outra Banda"), song("Faint (Live)", "Linkin Park"),
                song("Live and Let Die", "Wings"), song("Sem Dono", "", 100), song("Yesterday - Remastered 2009", "The Beatles"), song("Radio", "Queensrÿche"),
            ),
        )
        fun find(title: String, artist: String, s: Long = 200) = m.find(title, artist, s * 1000)?.title
        assertEquals("What I’ve Done (Official 4K Video)", find("What I've Done", "Linkin Park", 205))
        assertEquals("Skillet - Hero", find("Hero", "Skillet", 187))
        assertEquals("Coração", find("coracao", "Lia Torres"))
        assertEquals("Cold Heart (PNAU Remix)", find("Cold Heart - PNAU Remix", "Elton John, Dua Lipa"))
        assertEquals("Live and Let Die", find("Live and Let Die", "Wings"))
        assertEquals("Yesterday - Remastered 2009", find("Yesterday", "Beatles"))
        assertEquals("Sem Dono", find("Sem Dono", "Lia", 102))
        assertNull(find("Sem Dono", "Lia", 150))
        assertNull(find("Numb", "Linkin Park"))
        assertNull(find("Faint", "Linkin Park"))
        assertNull(find("Radio", "Queen"))
        assertNull(find("Coração", "Lia Torres", 400))
    }

    @Test fun `playlist nasce com o que existe e se completa na ordem`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.dao()
        val repository = MusicRepository(context, dao, this)
        suspend fun add(title: String) = dao.insertSong(song(title, "Lia"))
        suspend fun titles(p: Long) = dao.observePlaylistSongs(p).first().map { it.title }
        add("D"); add("B")
        val p = repository.createFromList("Pedalada", listOf("A", "B", "C", "D", "B", "E").map { ListedSong(it, "Lia", 200_000) })
        assertEquals(listOf("B", "D"), titles(p))
        assertEquals(listOf("A", "C", "E"), dao.observeMissingEntries().first().map { it.title })

        val c = add("C"); add("A")
        assertEquals(mapOf(p to 2), repository.completeLists())
        assertEquals(listOf("A", "B", "C", "D"), titles(p))
        // Tirada da playlist pelo usuário: não volta sozinha.
        dao.removeFromPlaylist(p, c)
        assertEquals(emptyMap<Long, Int>(), repository.completeLists())
        assertEquals(listOf("A", "B", "D"), titles(p))
        // Apagada da biblioteca: volta a faltar.
        dao.deleteSong(c)
        assertEquals(listOf("C", "E"), dao.observeMissingEntries().first().map { it.title })
        // Respeita a ordem mudada à mão.
        dao.reorderPlaylist(p, dao.playlistSongIds(p).reversed())
        add("E")
        repository.completeLists()
        assertEquals(listOf("D", "B", "E", "A"), titles(p))
        dao.deletePlaylist(p)
        assertEquals(0, dao.observeMissingEntries().first().size)
        db.close()
    }

    /** Só roda quando o arquivo real é indicado; ele não faz parte do projeto. */
    @Test fun `arquivo real`() {
        val file = System.getenv("LISTA_REAL")?.let { java.io.File(it) } ?: return
        val list = parseSongList(file.readText(), file.name)
        println("LISTA ${list.name} ${list.songs.size} ${list.songs.first()} ${list.songs.last()} semArtista=${list.songs.count { it.artist.isBlank() }} semTempo=${list.songs.count { it.durationMs == 0L }}")
        val lib = list.songs.map { song(it.title, it.artist, it.durationMs / 1000) }
        val start = System.nanoTime()
        val m = SongMatcher(lib)
        println("ACHOU ${list.songs.count { s -> m.find(s.title, s.artist, s.durationMs) != null }} em ${(System.nanoTime() - start) / 1_000_000} ms")
    }
}
