package com.adrielmusic.app.data

import androidx.room.ColumnInfo
import androidx.room.PrimaryKey
import androidx.room.Entity
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface MusicDao {
    @Query("SELECT * FROM songs")
    fun observeSongs(): Flow<List<Song>>

    @Query("SELECT * FROM songs")
    suspend fun allSongs(): List<Song>

    @Query("SELECT * FROM songs WHERE favoritedAt = 0 AND id NOT IN (SELECT songId FROM playlist_songs)")
    suspend fun songsWithoutUse(): List<Song>

    @Query("SELECT * FROM songs WHERE id IN (:ids)")
    suspend fun songsByIds(ids: List<Long>): List<Song>

    @Query("SELECT * FROM songs WHERE id = :id")
    fun watchSong(id: Long): Flow<Song?>

    @Query("SELECT * FROM songs WHERE fileKey = :key LIMIT 1")
    suspend fun songByFileKey(key: String): Song?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSong(song: Song): Long

    /** Quantas músicas ainda esperam o app descobrir o gênero. */
    @Query("SELECT COUNT(*) FROM songs WHERE genreState < 2")
    fun observeWithoutGenreCheck(): Flow<Int>

    /** Não vale para as que receberam um gênero enquanto o app procurava. */
    @Query("UPDATE songs SET genre = :genre, genreState = :state, genreHint = :hint WHERE id IN (:ids) AND genreState < 3 AND (genre = '' OR genreHint IN (1, 3, 4))")
    suspend fun foundGenre(ids: List<Long>, genre: String, state: Int, hint: Int = GenreHint.NONE)

    /** A procura não trouxe nada melhor: o que a música já tem fica. */
    @Query("UPDATE songs SET genreState = :state, genreHint = CASE WHEN :state = 2 AND genreHint IN (3, 4) THEN 0 ELSE genreHint END WHERE id IN (:ids) AND genreState < 3")
    suspend fun genreChecked(ids: List<Long>, state: Int)

    @Query("UPDATE songs SET genre = :genre, genreHint = :hint WHERE id = :id AND genreState < 3 AND genre = ''")
    suspend fun guessGenre(id: Long, genre: String, hint: Int)

    /** Vale mais do que o gênero que o app já tinha achado. */
    @Query("UPDATE songs SET genre = :genre, genreState = 2, genreHint = 0 WHERE id IN (:ids) AND genreState < 3")
    suspend fun setSureGenre(ids: List<Long>, genre: String)

    @Query("UPDATE songs SET genre = :genre, genreState = 3, genreHint = 0 WHERE id IN (:ids)")
    suspend fun chooseGenreOf(ids: List<Long>, genre: String)

    /** Em partes, porque o banco limita quantos itens cabem em um pedido. */
    @Transaction
    suspend fun chooseGenre(ids: List<Long>, genre: String) = ids.chunked(500).forEach { chooseGenreOf(it, genre) }

    @Query("SELECT COUNT(*) FROM songs WHERE languageState = 0")
    fun observeWithoutLanguageCheck(): Flow<Int>

    @Query("SELECT COUNT(*) FROM songs WHERE languageState = 0")
    suspend fun countWithoutLanguageCheck(): Int

    /** O que a pessoa escolheu enquanto o app procurava fica. */
    @Query("UPDATE songs SET language = :tag, languageState = :state WHERE id = :id AND languageState < 4")
    suspend fun foundLanguage(id: Long, tag: String, state: Int)

    @Query("UPDATE songs SET language = :tag, languageState = 4 WHERE id IN (:ids)")
    suspend fun chooseLanguageOf(ids: List<Long>, tag: String)

    @Transaction
    suspend fun chooseLanguage(ids: List<Long>, tag: String) = ids.chunked(500).forEach { chooseLanguageOf(it, tag) }

    @Query("UPDATE songs SET uri = :uri WHERE id = :id")
    suspend fun updateUri(id: Long, uri: String)

    @Query("UPDATE songs SET favoritedAt = :at WHERE id = :id")
    suspend fun setFavoritedAt(id: Long, at: Long)

    @Query("UPDATE songs SET lastPlayedAt = :at WHERE id = :id")
    suspend fun markPlayed(id: Long, at: Long)

    /** A mesma audição é regravada enquanto a música toca, com o tempo já ouvido. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveListen(listen: Listen)

    @Query("SELECT * FROM listens ORDER BY startedAt")
    fun observeListens(): Flow<List<Listen>>

    @Query("DELETE FROM listens")
    suspend fun clearListens()

    @Query("DELETE FROM songs WHERE id = :id")
    suspend fun deleteSong(id: Long)

    @Query("SELECT COUNT(*) FROM songs WHERE artworkPath = :path")
    suspend fun countArtworkUses(path: String): Int

    @Query(
        """SELECT p.id, p.name, COUNT(ps.songId) AS songCount, COALESCE(SUM(s.durationMs), 0) AS durationMs,
                  p.coverPath, MAX(s.artworkPath) AS songArtworkPath
           FROM playlists p
           LEFT JOIN playlist_songs ps ON ps.playlistId = p.id
           LEFT JOIN songs s ON s.id = ps.songId
           GROUP BY p.id ORDER BY p.name COLLATE NOCASE""",
    )
    fun observePlaylists(): Flow<List<PlaylistSummary>>

    @Query(
        """SELECT s.* FROM songs s JOIN playlist_songs ps ON ps.songId = s.id
           WHERE ps.playlistId = :id ORDER BY ps.position""",
    )
    fun observePlaylistSongs(id: Long): Flow<List<Song>>

    @Insert
    suspend fun insertPlaylist(playlist: Playlist): Long

    @Query("UPDATE playlists SET name = :name, coverPath = :coverPath WHERE id = :id")
    suspend fun editPlaylist(id: Long, name: String, coverPath: String?)

    @Query("SELECT coverPath FROM playlists WHERE id = :id")
    suspend fun playlistCover(id: Long): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun ignore(files: List<IgnoredFile>)

    /** Da cópia de segurança: o que o aparelho já sabe continua valendo. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addIgnored(files: List<IgnoredFile>)

    @Query("SELECT * FROM ignored_files")
    suspend fun ignoredFiles(): List<IgnoredFile>

    /** As que não voltam nas buscas, da retirada mais recente à mais antiga. */
    @Query("SELECT * FROM ignored_files WHERE keepOut ORDER BY removedAt DESC, title COLLATE NOCASE, fileKey COLLATE NOCASE")
    fun observeRemoved(): Flow<List<IgnoredFile>>

    @Query("DELETE FROM ignored_files WHERE fileKey = :key")
    suspend fun stopIgnoring(key: String)

    @Query("SELECT * FROM artist_origins")
    suspend fun origins(): List<ArtistOrigin>

    @Query("SELECT * FROM artist_origins")
    fun observeOrigins(): Flow<List<ArtistOrigin>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveOrigins(origins: List<ArtistOrigin>)

    @Query("SELECT * FROM artist_origins WHERE name = :name")
    suspend fun origin(name: String): ArtistOrigin?

    @Query("SELECT * FROM band_members ORDER BY band, position")
    suspend fun bandMembers(): List<BandMember>

    @Query("SELECT * FROM band_members ORDER BY band, position")
    fun observeBandMembers(): Flow<List<BandMember>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveBandMembers(members: List<BandMember>)

    @Query("DELETE FROM band_members WHERE band = :band")
    suspend fun clearBandMembers(band: String)

    /** O que a pessoa escolheu não muda sozinho. */
    @Transaction
    suspend fun foundOrigin(origin: ArtistOrigin, members: List<BandMember> = emptyList()) {
        if (members.isNotEmpty()) { clearBandMembers(origin.name); saveBandMembers(members) }
        if (origin(origin.name)?.kind != ArtistOrigin.CHOSEN) saveOrigins(listOf(origin))
    }

    @Query("SELECT * FROM drive_files")
    suspend fun driveFiles(): List<DriveFile>

    @Query("SELECT * FROM drive_files")
    fun observeDriveFiles(): Flow<List<DriveFile>>

    @Query("SELECT * FROM drive_files WHERE fileKey = :key")
    suspend fun driveFile(key: String): DriveFile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveDriveFiles(files: List<DriveFile>)

    @Query("DELETE FROM drive_files")
    suspend fun forgetDriveFiles()

    @Transaction
    suspend fun replaceDriveFiles(files: List<DriveFile>) { forgetDriveFiles(); saveDriveFiles(files) }

    @Query("SELECT fileKey FROM ignored_files")
    suspend fun ignoredKeys(): List<String>

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: Long)

    /** As playlists que já têm todas as [count] músicas de [songIds]. */
    @Query("SELECT playlistId FROM playlist_songs WHERE songId IN (:songIds) GROUP BY playlistId HAVING COUNT(*) = :count")
    fun observePlaylistsWith(songIds: List<Long>, count: Int = songIds.size): Flow<List<Long>>

    @Query("SELECT songId FROM playlist_songs WHERE playlistId = :id ORDER BY position")
    suspend fun playlistSongIds(id: Long): List<Long>

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_songs WHERE playlistId = :id")
    suspend fun lastPosition(id: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPlaylistSong(entry: PlaylistSong): Long

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun removeFromPlaylist(playlistId: Long, songId: Long)

    @Query("UPDATE playlist_songs SET position = :position WHERE playlistId = :playlistId AND songId = :songId")
    suspend fun setPosition(playlistId: Long, songId: Long, position: Int)

    /** Devolve quantas músicas entraram de fato (as que já estavam são ignoradas). */
    @Transaction
    suspend fun addToPlaylist(playlistId: Long, songIds: List<Long>): Int {
        var next = lastPosition(playlistId) + 1
        return songIds.count { insertPlaylistSong(PlaylistSong(playlistId, it, next++)) != -1L }
    }

    @Query("UPDATE songs SET title = :title, artist = :artist, album = :album, albumArtist = :albumArtist, artworkPath = :artworkPath, editedAt = :at WHERE id = :id")
    suspend fun setInfo(id: Long, title: String, artist: String, album: String, albumArtist: String, artworkPath: String?, at: Long)

    @Query("UPDATE listens SET title = :title, artist = :artist, artworkPath = :artworkPath WHERE fileKey = :fileKey")
    suspend fun setListenInfo(fileKey: String, title: String, artist: String, artworkPath: String?)

    @Query("DELETE FROM lyrics WHERE fileKey = :fileKey")
    suspend fun deleteLyrics(fileKey: String)

    @Query("UPDATE songs SET trimStartMs = :startMs, trimEndMs = :endMs, editedAt = :at WHERE id = :id")
    suspend fun setTrim(id: Long, startMs: Long, endMs: Long, at: Long)

    /** Grava as músicas editadas; o histórico passa a mostrar os nomes novos. */
    @Query("UPDATE songs SET genre = :genre, genreState = :state, genreHint = :hint WHERE id = :id")
    suspend fun setGenre(id: Long, genre: String, state: Int, hint: Int)

    @Transaction
    suspend fun saveEdits(songs: List<Song>, forgetLyrics: List<String>, at: Long) {
        songs.forEach {
            setInfo(it.id, it.title, it.artist, it.album, it.albumArtist, it.artworkPath, at)
            setGenre(it.id, it.genre, it.genreState, it.genreHint)
            foundLanguage(it.id, it.language, it.languageState)
            setListenInfo(it.fileKey, it.title, it.artist, it.artworkPath)
        }
        forgetLyrics.forEach { deleteLyrics(it) }
    }

    @Query("SELECT * FROM playlists ORDER BY id")
    suspend fun allPlaylists(): List<Playlist>

    @Query("SELECT * FROM listens ORDER BY startedAt")
    suspend fun allListens(): List<Listen>

    @Query("SELECT * FROM lyrics")
    suspend fun allLyrics(): List<Lyrics>

    @Query("SELECT * FROM loudness")
    suspend fun allLoudness(): List<SongLoudness>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addListens(listens: List<Listen>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addLyrics(lyrics: List<Lyrics>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addLoudness(values: List<SongLoudness>)

    @Update
    suspend fun updateSong(song: Song)

    /** Junta a cópia de segurança ao que já existe, tudo ou nada. Nada do que está no app é apagado. */
    @Transaction
    suspend fun restore(backup: BackupData) {
        val ids = HashMap<String, Long>()
        backup.songs.forEach { saved ->
            val local = songByFileKey(saved.fileKey)
            if (local == null) {
                ids[saved.fileKey] = insertSong(saved)
            } else {
                ids[saved.fileKey] = local.id
                updateSong(local.mergedWith(saved))
            }
        }
        val existing = allPlaylists().associateBy { it.createdAt }
        backup.playlists.forEach { saved ->
            val known = existing[saved.playlist.createdAt]
            val id = known?.id ?: insertPlaylist(saved.playlist)
            addToPlaylist(id, saved.songKeys.mapNotNull(ids::get))
            if (known == null) insertListEntries(saved.entries.map { (entry, key) -> entry.copy(playlistId = id, songId = key?.let(ids::get)) })
        }
        addIgnored(backup.ignored.filter { songByFileKey(it.fileKey) == null })
        addListens(backup.listens)
        addLyrics(backup.lyrics)
        addLoudness(backup.loudness)
        backup.origins.forEach { if (it.kind == ArtistOrigin.CHOSEN || origin(it.name)?.country.isNullOrEmpty()) foundOrigin(it, backup.members.filter { m -> m.band == it.name }) }
    }

    @Query("SELECT lufs FROM loudness WHERE fileKey = :fileKey")
    suspend fun loudness(fileKey: String): Float?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLoudness(value: SongLoudness)

    @Query("UPDATE OR IGNORE playlist_songs SET songId = :to WHERE songId = :from")
    suspend fun movePlaylists(from: Long, to: Long)

    @Query("UPDATE list_entries SET songId = :to WHERE songId = :from")
    suspend fun moveListEntries(from: Long, to: Long)

    @Query("UPDATE listens SET fileKey = :to WHERE fileKey = :from")
    suspend fun moveListens(from: String, to: String)

    @Query("SELECT * FROM rhythms")
    suspend fun rhythms(): List<SongRhythmInfo>

    @Query("SELECT * FROM rhythms")
    fun observeRhythms(): Flow<List<SongRhythmInfo>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveRhythm(value: SongRhythmInfo)

    @Query("SELECT item FROM kept_offline")
    fun observeKept(): Flow<List<String>>

    @Query("SELECT item FROM kept_offline")
    suspend fun kept(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun keepOffline(item: KeptOffline)

    @Query("DELETE FROM kept_offline WHERE item = :item")
    suspend fun stopKeeping(item: String): Int

    /** Todas as que devem ficar no celular: as marcadas, as das playlists marcadas e, se for o caso, as favoritas. */
    @Query(KEPT_SONGS)
    suspend fun keptSongs(): List<Song>

    @Query(KEPT_SONGS)
    fun observeKeptSongs(): Flow<List<Song>>

    /** A música mantida herda playlists, favorito e audições das cópias que vão sair. */
    @Transaction
    suspend fun mergeInto(keep: Song, copies: List<Song>) {
        copies.forEach {
            movePlaylists(it.id, keep.id)
            moveListEntries(it.id, keep.id)
            moveListens(it.fileKey, keep.fileKey)
            if (stopKeeping(KeptOffline.song(it.fileKey)) > 0) keepOffline(KeptOffline(KeptOffline.song(keep.fileKey)))
        }
        val favorite = copies.maxOfOrNull { it.favoritedAt } ?: 0
        if (keep.favoritedAt == 0L && favorite > 0) setFavoritedAt(keep.id, favorite)
    }

    @Query("SELECT * FROM lyrics WHERE fileKey = :fileKey")
    suspend fun lyrics(fileKey: String): Lyrics?

    @Query("SELECT * FROM lyrics WHERE fileKey = :fileKey")
    fun observeLyrics(fileKey: String): Flow<Lyrics?>

    /** Não entra no lugar de nenhuma outra; devolve se ficou. */
    suspend fun addAiLyrics(lyrics: Lyrics): Boolean = insertLyrics(lyrics) != -1L

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLyrics(lyrics: Lyrics): Long

    @Query("SELECT COUNT(*) FROM songs")
    fun observeSongCount(): Flow<Int>

    @Query("SELECT fileKey, rule FROM lyrics")
    suspend fun lyricsKinds(): List<LyricsKind>

    @Query("SELECT * FROM lyrics_tries WHERE fileKey = :fileKey")
    suspend fun lyricsTry(fileKey: String): LyricsTry?

    @Query("SELECT * FROM lyrics_tries")
    suspend fun lyricsTries(): List<LyricsTry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLyricsTry(value: LyricsTry)

    @Query("DELETE FROM lyrics_tries WHERE fileKey = :fileKey")
    suspend fun deleteLyricsTry(fileKey: String)

    @Query("UPDATE lyrics SET offsetMs = :offsetMs WHERE fileKey = :fileKey")
    suspend fun setLyricsOffset(fileKey: String, offsetMs: Long)

    @Query("UPDATE lyrics SET translation = :translation WHERE fileKey = :fileKey")
    suspend fun saveTranslation(fileKey: String, translation: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveLyrics(lyrics: Lyrics)

    /** Tempos encontrados ouvindo a música; não entram no lugar de tempos do acervo nem de outra letra. */
    @Query("UPDATE lyrics SET synced = :synced WHERE fileKey = :fileKey AND text = :text AND (synced IS NULL OR synced = '')")
    suspend fun saveVerseTimes(fileKey: String, text: String, synced: String)

    @Insert
    suspend fun insertListEntries(entries: List<ListEntry>)

    @Query("SELECT * FROM list_entries WHERE playlistId = :playlistId ORDER BY position")
    suspend fun listEntries(playlistId: Long): List<ListEntry>

    @Query("SELECT * FROM list_entries WHERE songId IS NULL ORDER BY playlistId, position")
    fun observeMissingEntries(): Flow<List<ListEntry>>

    @Query("SELECT DISTINCT playlistId FROM list_entries WHERE songId IS NULL")
    suspend fun incompleteLists(): List<Long>

    @Query("UPDATE list_entries SET songId = :songId WHERE playlistId = :playlistId AND position = :position")
    suspend fun setEntrySong(playlistId: Long, position: Int, songId: Long)

    @Query("DELETE FROM list_entries WHERE playlistId = :playlistId")
    suspend fun forgetList(playlistId: Long)

    /**
     * Põe na playlist as músicas da lista que apareceram na biblioteca, cada uma logo depois da que a
     * antecede na lista. Não mexe na ordem que o usuário já tiver mudado. Devolve quantas entraram.
     */
    @Transaction
    suspend fun fillList(playlistId: Long, find: SongMatcher): Int {
        val entries = listEntries(playlistId).toMutableList()
        val order = playlistSongIds(playlistId).toMutableList()
        val before = order.toSet()
        entries.forEachIndexed { i, entry ->
            if (entry.songId != null) return@forEachIndexed
            val song = find.find(entry.title, entry.artist, entry.durationMs) ?: return@forEachIndexed
            entries[i] = entry.copy(songId = song.id)
            setEntrySong(playlistId, entry.position, song.id)
            if (song.id !in order) {
                val previous = (i - 1 downTo 0).firstOrNull { entries[it].songId in order }
                order.add(if (previous == null) 0 else order.indexOf(entries[previous].songId) + 1, song.id)
            }
        }
        val added = order.filter { it !in before }
        if (added.isNotEmpty()) {
            addToPlaylist(playlistId, added)
            reorderPlaylist(playlistId, order)
        }
        return added.size
    }

    /** Grava a nova ordem. Músicas que entraram ou saíram enquanto isso são respeitadas. */
    @Transaction
    suspend fun reorderPlaylist(playlistId: Long, order: List<Long>) {
        val current = playlistSongIds(playlistId)
        val known = current.toSet()
        val wanted = order.filter { it in known }
        (wanted + (current - wanted.toSet())).forEachIndexed { index, id -> setPosition(playlistId, id, index) }
    }
}

/**
 * Uma música guardada na pasta do app no Google Drive. Os textos bastam para ela voltar à biblioteca sem baixar o arquivo,
 * por exemplo em um celular novo.
 */
@Entity(tableName = "drive_files")
data class DriveFile(@PrimaryKey val fileKey: String, val driveId: String, val size: Long, val extension: String, val title: String, val artist: String, val album: String, val durationMs: Long)

/** O que a pessoa marcou para ficar no celular mesmo quando o espaço das músicas do Drive enche. */
@Entity(tableName = "kept_offline")
data class KeptOffline(@PrimaryKey val item: String) {
    companion object {
        const val FAVORITES = "favoritas"
        fun playlist(id: Long) = "p:$id"
        fun song(fileKey: String) = "m:$fileKey"
    }
}

private const val KEPT_SONGS = "SELECT * FROM songs WHERE (favoritedAt > 0 AND EXISTS (SELECT 1 FROM kept_offline WHERE item = 'favoritas')) OR 'm:' || fileKey IN (SELECT item FROM kept_offline) " +
    "OR id IN (SELECT s.songId FROM playlist_songs s JOIN kept_offline k ON k.item = 'p:' || s.playlistId)"

/** O ritmo da música, medido uma única vez. Ver [Rhythm]. */
@Entity(tableName = "rhythms")
data class SongRhythmInfo(@PrimaryKey val fileKey: String, val bpm: Int, val energy: Float)

/** Volume percebido da música, medido uma única vez. */
@Entity(tableName = "loudness")
data class SongLoudness(@PrimaryKey val fileKey: String, val lufs: Float)

/** Letra já encontrada, para aparecer também sem internet. */
@Entity(tableName = "lyrics")
data class Lyrics(
    @PrimaryKey val fileKey: String, val text: String,
    /** Formato LRC. Nulo: ainda não procurada; vazio: só existe a letra sem tempo. */
    val synced: String? = null,
    /** Ajuste feito pelo usuário; positivo faz a letra aparecer depois. */
    @ColumnInfo(defaultValue = "0") val offsetMs: Long = 0,
    /** Versos em português; nulo enquanto o usuário não pedir. */
    val translation: String? = null,
    /** Regra usada na escolha; quando ela melhora, a letra é conferida de novo. */
    @ColumnInfo(defaultValue = "0") val rule: Int = 0,
) {
    companion object {
        const val RULE = 3
        /** Escrita pelo celular, ouvindo a música, porque nenhum acervo a tem. Dá lugar à de verdade quando ela aparece. */
        const val AI = -1
        /** Colada ou corrigida pela pessoa: nunca é trocada por uma busca. */
        const val OWN = 1_000
        /** Primeira linha dos tempos que o próprio celular encontrou ouvindo a música. */
        const val HEARD = "[re:ouvido]"
        /** O celular ouviu e não conseguiu encontrar os versos: a letra fica sem tempo. */
        const val NOT_HEARD = "[re:nao ouvido]"
    }
}

/** Uma música cuja letra foi procurada e não foi encontrada. */
@Entity(tableName = "lyrics_tries")
data class LyricsTry(
    @PrimaryKey val fileKey: String,
    /** O título e o artista da procura: com outros, vale procurar de novo. */
    val asked: String, val searchedAt: Long,
    /** A IA já ouviu e não entendeu o canto. */
    val heard: Boolean = false,
) {
    fun isOld(now: Long) = now - searchedAt !in 0..7 * 24 * 60 * 60 * 1000L
}

val Song.askedLyrics get() = "$title\n$artist"

/** O que já se sabe da letra de cada música, sem trazer os versos. */
data class LyricsKind(val fileKey: String, val rule: Int)

@Database(entities = [Song::class, Playlist::class, PlaylistSong::class, IgnoredFile::class, Listen::class, ListEntry::class, Lyrics::class, LyricsTry::class, SongLoudness::class, DriveFile::class, ArtistOrigin::class, BandMember::class, KeptOffline::class, SongRhythmInfo::class], version = 14)
abstract class MusicDatabase : RoomDatabase() {
    abstract fun dao(): MusicDao
}

/** 1.x → 2.0: capa das playlists, arquivos ignorados e histórico do que foi ouvido. Músicas, playlists e favoritos são mantidos. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE playlists ADD COLUMN coverPath TEXT")
        db.execSQL("CREATE TABLE IF NOT EXISTS ignored_files (fileKey TEXT NOT NULL, PRIMARY KEY(fileKey))")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS listens (startedAt INTEGER NOT NULL, fileKey TEXT NOT NULL, title TEXT NOT NULL, " +
                "artist TEXT NOT NULL, artworkPath TEXT, listenedMs INTEGER NOT NULL, PRIMARY KEY(startedAt))",
        )
    }
}

/** 2.1 → 2.2: listas importadas. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS list_entries (playlistId INTEGER NOT NULL, position INTEGER NOT NULL, title TEXT NOT NULL, " +
                "artist TEXT NOT NULL, durationMs INTEGER NOT NULL, songId INTEGER, PRIMARY KEY(playlistId, position), " +
                "FOREIGN KEY(playlistId) REFERENCES playlists(id) ON UPDATE NO ACTION ON DELETE CASCADE, " +
                "FOREIGN KEY(songId) REFERENCES songs(id) ON UPDATE NO ACTION ON DELETE SET NULL)",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_list_entries_songId ON list_entries (songId)")
    }
}

/** 2.2 → 2.3: listas do Spotify e letras guardadas. */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE list_entries ADD COLUMN spotifyId TEXT")
        db.execSQL("ALTER TABLE list_entries ADD COLUMN previewUrl TEXT")
        db.execSQL("CREATE TABLE IF NOT EXISTS lyrics (fileKey TEXT NOT NULL, text TEXT NOT NULL, PRIMARY KEY(fileKey))")
    }
}

/** 2.3 → 2.4: letra que acompanha a música. */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE lyrics ADD COLUMN synced TEXT")
        db.execSQL("ALTER TABLE lyrics ADD COLUMN offsetMs INTEGER NOT NULL DEFAULT 0")
    }
}

/** 2.4 → 2.5: volume equilibrado e letra traduzida. */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS loudness (fileKey TEXT NOT NULL, lufs REAL NOT NULL, PRIMARY KEY(fileKey))")
        db.execSQL("ALTER TABLE lyrics ADD COLUMN translation TEXT")
    }
}

/** 2.5 → 2.6: informações editadas, corte das músicas e nova conferência das letras. */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        for (column in listOf("editedAt", "trimStartMs", "trimEndMs")) db.execSQL("ALTER TABLE songs ADD COLUMN $column INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE lyrics ADD COLUMN rule INTEGER NOT NULL DEFAULT 0")
    }
}

/** 2.9: gênero das músicas. */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE songs ADD COLUMN genre TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE songs ADD COLUMN genreState INTEGER NOT NULL DEFAULT 0")
    }
}

/** 2.9.0 → 2.9.1: procura de novo os gêneros que não achou, porque a busca errava com mais de um artista. */
val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) = db.execSQL("UPDATE songs SET genreState = 1 WHERE genreState = 2 AND genre = ''")
}

/** 2.10: palpites da IA e variações do rock. As que ficaram só como rock, metal, punk ou gospel são conferidas de novo. */
val MIGRATION_9_10 = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE songs ADD COLUMN genreHint INTEGER NOT NULL DEFAULT 0")
        db.execSQL("ALTER TABLE songs ADD COLUMN language TEXT NOT NULL DEFAULT ''")
        db.execSQL("ALTER TABLE songs ADD COLUMN languageState INTEGER NOT NULL DEFAULT 0")
        db.execSQL("UPDATE songs SET genreState = 0, genreHint = 3 WHERE genreState IN (1, 2) AND genre IN ('Rock', 'Metal', 'Punk', 'Gospel')")
    }
}

/** 2.11: confere no acervo os gêneros que vieram só do arquivo. Até a resposta, a música fica com o que tem. */
val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) =
        db.execSQL("UPDATE songs SET genreState = 1, genreHint = CASE WHEN genre <> '' AND genreHint = 0 THEN 4 ELSE genreHint END WHERE genreState = 2")
}

/** 2.19: guarda o que foi retirado com nome, artista e duração, para não voltar nas buscas. */
val MIGRATION_11_12 = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        for (column in listOf("title TEXT NOT NULL DEFAULT ''", "artist TEXT NOT NULL DEFAULT ''", "durationMs INTEGER NOT NULL DEFAULT 0", "removedAt INTEGER NOT NULL DEFAULT 0", "keepOut INTEGER NOT NULL DEFAULT 1")) {
            db.execSQL("ALTER TABLE ignored_files ADD COLUMN $column")
        }
        // As que ficaram sem resposta, ou só com o palpite da IA, são procuradas de novo no outro acervo e ouvidas com as regras novas.
        db.execSQL("UPDATE songs SET genreState = 1 WHERE genreState = 2 AND (genre = '' OR genreHint = 1)")
        db.execSQL("UPDATE songs SET languageState = 1 WHERE languageState = -1")
        db.execSQL("CREATE TABLE IF NOT EXISTS lyrics_tries (fileKey TEXT NOT NULL, asked TEXT NOT NULL, searchedAt INTEGER NOT NULL, heard INTEGER NOT NULL, PRIMARY KEY(fileKey))")
    }
}

/** 2.20 → 2.21: músicas guardadas no Google Drive. */
val MIGRATION_12_13 = object : Migration(12, 13) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS drive_files (fileKey TEXT NOT NULL, driveId TEXT NOT NULL, size INTEGER NOT NULL, extension TEXT NOT NULL, title TEXT NOT NULL, artist TEXT NOT NULL, album TEXT NOT NULL, durationMs INTEGER NOT NULL, PRIMARY KEY(fileKey))")
        db.execSQL("CREATE TABLE IF NOT EXISTS artist_origins (name TEXT NOT NULL, country TEXT NOT NULL, place TEXT NOT NULL, kind INTEGER NOT NULL, checkedAt INTEGER NOT NULL, PRIMARY KEY(name))")
        db.execSQL("CREATE TABLE IF NOT EXISTS band_members (band TEXT NOT NULL, name TEXT NOT NULL, country TEXT NOT NULL, place TEXT NOT NULL, kind INTEGER NOT NULL, roles TEXT NOT NULL, isFormer INTEGER NOT NULL, position INTEGER NOT NULL, PRIMARY KEY(band, name))")
    }
}

/** 2.22 → 2.23: o que fica sempre no celular e o ritmo das músicas. */
val MIGRATION_13_14 = object : Migration(13, 14) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS kept_offline (item TEXT NOT NULL, PRIMARY KEY(item))")
        db.execSQL("CREATE TABLE IF NOT EXISTS rhythms (fileKey TEXT NOT NULL, bpm INTEGER NOT NULL, energy REAL NOT NULL, PRIMARY KEY(fileKey))")
    }
}
