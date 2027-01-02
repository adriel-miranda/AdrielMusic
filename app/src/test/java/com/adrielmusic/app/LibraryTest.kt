package com.adrielmusic.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.adrielmusic.app.data.MIGRATION_13_14
import com.adrielmusic.app.data.MIGRATION_1_2
import com.adrielmusic.app.data.MIGRATION_2_3
import com.adrielmusic.app.data.MIGRATION_3_4
import com.adrielmusic.app.data.MIGRATION_4_5
import com.adrielmusic.app.data.MIGRATION_5_6
import com.adrielmusic.app.data.MusicDatabase
import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.data.isWhatsAppAudio
import com.adrielmusic.app.data.Playlist
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.SongSort
import com.adrielmusic.app.data.guessFromFileName
import com.adrielmusic.app.data.mainArtist
import com.adrielmusic.app.data.songsWithArtist
import com.adrielmusic.app.data.trackOrder
import com.adrielmusic.app.ui.buildLibrary
import com.adrielmusic.app.ui.formatTime
import com.adrielmusic.app.ui.searchable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.json.JSONObject
import java.io.File

@RunWith(RobolectricTestRunner::class)
class LibraryTest {
    private lateinit var db: MusicDatabase
    private val dao get() = db.dao()

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MusicDatabase::class.java).build()
    }

    @After fun close() = db.close()

    private fun song(title: String, artist: String = "", album: String = "", track: Int = 0, id: Long = 0) =
        Song(id = id, uri = "content://$title", fileKey = title, title = title, artist = artist, album = album, trackNumber = track)

    @Test fun `artista junta as musicas dele sozinho e com outros`() {
        val songs = listOf(
            "Linkin Park", "linkin park", "Linkin Park feat. Jay-Z", "Jay-Z, Linkin Park", "Steve Aoki (ft. Linkin Park)", "Linkin Park & Kiiara",
            "Linkin Parkway", "Tyler, The Creator", "Dead by Sunrise", "",
        ).mapIndexed { i, artist -> song("m$i", artist) }
        assertEquals((0..5).toList(), songsWithArtist(songs, "Linkin Park").map { songs.indexOf(it) })
        assertEquals(listOf("m2", "m3"), songsWithArtist(songs, "JAY-Z").map { it.title })
        assertEquals(listOf("m9"), songsWithArtist(songs, "").map { it.title })

        val exists = { name: String -> songs.any { it.artist.equals(name, ignoreCase = true) } }
        assertEquals("Linkin Park", mainArtist("Linkin Park feat. Jay-Z", exists))
        // Sem músicas só dele, ou quando a vírgula faz parte do nome, fica como está.
        for (name in listOf("Jay-Z, Linkin Park", "Tyler, The Creator", "Linkin Park & Kiiara", "Linkin Park", "")) assertEquals(name, mainArtist(name, exists))
    }

    @Test fun `mesmo arquivo nao entra duas vezes`() = runBlocking {
        dao.insertSong(song("a"))
        assertEquals(-1L, dao.insertSong(song("a")))
        assertEquals(1, dao.allSongs().size)
    }

    @Test fun `playlist guarda ordem, ignora repetidas e acompanha remocao`() = runBlocking {
        val (a, b, c) = listOf("a", "b", "c").map { dao.insertSong(song(it)) }
        val p = dao.insertPlaylist(Playlist(name = "Treino", createdAt = 1))
        assertEquals(3, dao.addToPlaylist(p, listOf(a, b, c)))
        assertEquals(0, dao.addToPlaylist(p, listOf(b)))
        dao.reorderPlaylist(p, listOf(a, c, b))
        assertEquals(listOf(a, c, b), dao.playlistSongIds(p))
        // Ordem desatualizada: sem o "b" e com uma música que não está na playlist.
        dao.reorderPlaylist(p, listOf(c, 99, a))
        assertEquals(listOf(c, a, b), dao.playlistSongIds(p))
        dao.deleteSong(c)
        assertEquals(listOf("a", "b"), dao.observePlaylistSongs(p).first().map { it.title })
        assertEquals(2, dao.observePlaylists().first().single().songCount)
        dao.deletePlaylist(p)
        assertEquals(2, dao.allSongs().size)
    }

    @Test fun `ordena com acentos, agrupa e separa albuns homonimos`() {
        val lib = buildLibrary(
            listOf(
                song("Zebra", "Ana", "Hits", 2, 1), song("Água", "Ana", "Hits", 1, 2),
                song("Beija", "Beto", "Hits", 1, 3), song("Sem nome", id = 4),
            ), SongSort.TITLE,
        )
        assertEquals(listOf("Água", "Beija", "Sem nome", "Zebra"), lib.songs.map { it.title })
        assertEquals(listOf("Ana", "Beto", ""), lib.artists.map { it.name })
        assertEquals(3, lib.albums.size)
        assertEquals(listOf("Água", "Zebra"), lib.albums.first { it.artist == "Ana" }.songs.map { it.title })
    }

    @Test fun `nomes de arquivo, faixas, tempo e pesquisa`() {
        assertEquals("Djavan" to "Flor de Lis", guessFromFileName("Djavan - Flor de Lis.mp3"))
        assertEquals("" to "Oceano", guessFromFileName("03 - Oceano.mp3"))
        assertEquals("" to "minha musica", guessFromFileName("minha_musica.m4a"))
        assertEquals(1005, trackOrder("", "5/12"))
        assertEquals(2001, trackOrder("2/2", "1"))
        assertEquals("3:05", formatTime(185_000))
        assertEquals("1:01:01", formatTime(3_661_000))
        assertEquals("coracao", "Coração".searchable())
    }

    /** Cria um banco igual ao da versão 1.x e confere se o app novo o abre com tudo no lugar. */
    @Test fun `atualizar da versao 1 mantem musicas, playlists e favoritos`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.getDatabasePath("antigo.db").apply { parentFile!!.mkdirs() }
        val schema = JSONObject(File("schemas/com.adrielmusic.app.data.MusicDatabase/1.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { old ->
            val tables = schema.getJSONArray("entities")
            for (t in 0 until tables.length()) {
                val table = tables.getJSONObject(t)
                fun sql(o: JSONObject) = o.getString("createSql").replace("\${TABLE_NAME}", table.getString("tableName"))
                old.execSQL(sql(table))
                val indices = table.optJSONArray("indices") ?: continue
                for (i in 0 until indices.length()) old.execSQL(sql(indices.getJSONObject(i)))
            }
            old.execSQL("INSERT INTO songs VALUES (7,'content://a','a|1','Maré','Lia','','',0,1000,NULL,1,0,55)")
            old.execSQL("INSERT INTO playlists VALUES (3,'Treino',1)")
            old.execSQL("INSERT INTO playlist_songs VALUES (3,7,0)")
            old.version = 1
        }
        val new = Room.databaseBuilder(context, MusicDatabase::class.java, "antigo.db").addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, com.adrielmusic.app.data.MIGRATION_6_7, com.adrielmusic.app.data.MIGRATION_7_8, com.adrielmusic.app.data.MIGRATION_8_9, com.adrielmusic.app.data.MIGRATION_9_10, com.adrielmusic.app.data.MIGRATION_10_11, com.adrielmusic.app.data.MIGRATION_11_12, com.adrielmusic.app.data.MIGRATION_12_13, MIGRATION_13_14).build()
        assertEquals(true, new.dao().allSongs().single().isFavorite)
        assertEquals("" to com.adrielmusic.app.data.GenreState.NEW, new.dao().allSongs().single().let { it.genre to it.genreState })
        assertEquals("Treino" to 1, new.dao().observePlaylists().first().single().let { it.name to it.songCount })
        assertEquals(listOf(7L), new.dao().playlistSongIds(3))
        assertEquals(emptyList<String>(), new.dao().ignoredKeys())
        assertEquals(emptyList<Long>(), new.dao().incompleteLists())
        assertEquals(emptyList<com.adrielmusic.app.data.DriveFile>(), new.dao().driveFiles())
        assertEquals(emptyList<com.adrielmusic.app.data.ArtistOrigin>(), new.dao().origins())
        new.close()
    }

    @Test fun `cores principais da capa`() {
        fun cover(vararg parts: Pair<Int, Int>) = parts.flatMap { (color, n) -> List(n) { color } }.toIntArray()
        val red = 0xFFC01820.toInt(); val blue = 0xFF2040B0.toInt(); val yellow = 0xFFE8C020.toInt()
        assertEquals(listOf(red, yellow, blue), com.adrielmusic.app.ui.mainColors(cover(red to 500, yellow to 300, blue to 250, 0xFF000000.toInt() to 900)))
        assertEquals(listOf(blue), com.adrielmusic.app.ui.mainColors(cover(blue to 900, red to 5)))
        com.adrielmusic.app.ui.mainColors(cover(0xFF111111.toInt() to 500, 0xFFEEEEEE.toInt() to 500)).forEach {
            assertEquals(android.graphics.Color.red(it), android.graphics.Color.blue(it))
        }
    }

    @Test fun `copia mantida herda playlists, favorito e audicoes`() = runBlocking {
        val dao = db.dao()
        suspend fun add(key: String, favorite: Long = 0) = dao.insertSong(Song(uri = "file:///$key", fileKey = key, title = "Maré", favoritedAt = favorite))
        val keep = add("a|1"); val copy = add("b|2", favorite = 9); val other = add("c|3")
        val both = dao.insertPlaylist(Playlist(name = "Com as duas", createdAt = 1))
        val one = dao.insertPlaylist(Playlist(name = "Só a cópia", createdAt = 1))
        dao.addToPlaylist(both, listOf(other, keep, copy))
        dao.addToPlaylist(one, listOf(copy, other))
        dao.saveListen(com.adrielmusic.app.data.Listen(1, "b|2", "Maré", "", null, 60_000))
        val songs = dao.allSongs().associateBy { it.id }
        dao.mergeInto(songs.getValue(keep), listOf(songs.getValue(copy)))
        dao.deleteSong(copy)
        assertEquals(listOf(other, keep), dao.playlistSongIds(both))
        assertEquals(listOf(keep, other), dao.playlistSongIds(one))
        assertEquals(true, dao.allSongs().first { it.id == keep }.isFavorite)
        assertEquals("a|1", dao.observeListens().first().single().fileKey)
    }

    @Test fun `gravacoes de voz ficam fora da busca`() {
        fun recording(name: String, folder: String = "Music/", artist: String = "<unknown>") = com.adrielmusic.app.data.isVoiceRecording(name, folder, artist)
        for (folder in listOf("Recordings/", "Recordings/Voice Recorder/", "Voice Recorder/", "MIUI/sound_recorder/", "MIUI/sound_recorder/call_rec/", "Gravações/", "Gravador de voz/", "Music/Recordings/",
            "/storage/emulated/0/Sound Recordings/x.mp3", "Call/")) assertEquals(folder, true, recording("Reunião.mp3", folder, "Eu"))
        for (name in listOf("Voz 003.m4a", "Gravação 12.m4a", "Gravando_1.3gp", "Nova gravação 4.m4a", "New Recording 7.m4a", "Recording_20240304_101010.m4a", "20240304_101010.m4a", "Voice 001.amr", "REC_0001.wav",
            "Standard recording 2.mp3", "2024-03-04 10-10-10.aac", "Chamada_20240304.m4a")) assertEquals(name, true, recording(name))
        for (name in listOf("Lia - Maré.mp3", "01.mp3", "99.mp3", "1979.mp3", "01 - Voz.mp3", "Voz.mp3", "Recording.mp3", "Call Me 911 Now.mp3", "Audioslave 2.mp3", "7 Rings.mp3", "Track 05.mp3")) assertEquals(name, false, recording(name))
        assertEquals(false, recording("Voice 2.mp3", artist = "Lia"))
        for (folder in listOf("Music/", "Download/", "Music/The Recordings of Lia/", "/storage/emulated/0/Music/record.mp3")) assertEquals(folder, false, recording("Maré.mp3", folder))
    }

    @Test fun `audios do WhatsApp saem uma vez, menos os que o usuario usa`() = runBlocking {
        listOf("AUD-20240304-WA0026.m4a", "PTT-20240304-WA0001.opus", "AUD-20231220-WA0027(1).mp3").forEach { assertEquals(it, true, isWhatsAppAudio(it)) }
        listOf("AUDIOSLAVE - Like a Stone.mp3", "Minha AUD-20240304-WA0026.m4a", "WA0001.mp3").forEach { assertEquals(it, false, isWhatsAppAudio(it)) }

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).allowMainThreadQueries().build()
        val dao = db.dao()
        suspend fun add(name: String, uri: String, favorite: Long = 0) = dao.insertSong(Song(uri = uri, fileKey = "$name|1", title = name, favoritedAt = favorite))
        add("AUD-20240304-WA0001.m4a", "content://media/external/audio/media/1")
        val music = add("Lia - Maré.mp3", "content://media/external/audio/media/2")
        val favorite = add("AUD-20240304-WA0003.m4a", "content://media/external/audio/media/3", favorite = 9)
        val listed = add("AUD-20240304-WA0004.m4a", "content://media/external/audio/media/4")
        val picked = add("AUD-20240304-WA0005.m4a", "content://com.android.externalstorage.documents/document/5")
        dao.addToPlaylist(dao.insertPlaylist(Playlist(name = "P", createdAt = 1)), listOf(listed))
        val repository = MusicRepository(context, dao, this)
        assertEquals(1, repository.removeWhatsAppAudios())
        assertEquals(setOf(music, favorite, listed, picked), dao.allSongs().map { it.id }.toSet())
        add("AUD-20240304-WA0001.m4a", "content://media/external/audio/media/1")
        assertEquals(0, repository.removeWhatsAppAudios())
        db.close()
    }
}
