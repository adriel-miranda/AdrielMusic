package com.adrielmusic.app.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.adrielmusic.app.drive.isInDrive

/** Uma música da biblioteca. Textos vazios significam "informação não disponível no arquivo". */
@Entity(tableName = "songs", indices = [Index(value = ["fileKey"], unique = true)])
data class Song(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uri: String,
    /** nome do arquivo + tamanho: evita importar o mesmo arquivo duas vezes. */
    val fileKey: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val trackNumber: Int = 0,
    val durationMs: Long = 0,
    val artworkPath: String? = null,
    val addedAt: Long = 0,
    val lastPlayedAt: Long = 0,
    val favoritedAt: Long = 0,
    /** Quando o usuário mudou as informações ou o corte; 0 = como veio do arquivo. */
    @ColumnInfo(defaultValue = "0") val editedAt: Long = 0,
    /** Trecho que toca no app. O arquivo não muda; fim 0 = até o final. */
    @ColumnInfo(defaultValue = "0") val trimStartMs: Long = 0,
    @ColumnInfo(defaultValue = "0") val trimEndMs: Long = 0,
    @ColumnInfo(defaultValue = "") val genre: String = "",
    /** De onde veio o gênero; ver [GenreState]. */
    @ColumnInfo(defaultValue = "0") val genreState: Int = GenreState.NEW,
    /** Se o gênero ainda pode mudar; ver [GenreHint]. */
    @ColumnInfo(defaultValue = "0") val genreHint: Int = GenreHint.NONE,
    /** Código do idioma em que é cantada; vazio enquanto não se sabe. */
    @ColumnInfo(defaultValue = "") val language: String = "",
    @ColumnInfo(defaultValue = "0") val languageState: Int = LanguageState.NEW,
) {
    val isTrimmed get() = trimStartMs > 0 || trimEndMs > 0
    /** Duração do que realmente toca. */
    val playMs get() = ((if (trimEndMs > 0) trimEndMs else durationMs) - trimStartMs).coerceAtLeast(0)
    val isFavorite get() = favoritedAt > 0
    val displayArtist get() = artist.ifBlank { UNKNOWN_ARTIST }
    /** Baixada por dentro do app: o único arquivo é o que está no app. */
    val isOnlyCopy get() = fileKey.startsWith("download|") && !isInDrive
    val displayAlbum get() = album.ifBlank { UNKNOWN_ALBUM }
}

const val UNKNOWN_ARTIST = "Artista desconhecido"
const val UNKNOWN_ALBUM = "Álbum desconhecido"

@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
    /** Imagem escolhida pelo usuário; sem ela, vale a capa de uma das músicas. */
    val coverPath: String? = null,
)

@Entity(
    tableName = "playlist_songs",
    primaryKeys = ["playlistId", "songId"],
    foreignKeys = [
        ForeignKey(Playlist::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Song::class, ["id"], ["songId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("songId")],
)
data class PlaylistSong(val playlistId: Long, val songId: Long, val position: Int)

/**
 * Arquivos que o usuário tirou da biblioteca. Com [keepOut], nenhuma busca os traz de volta; sem ele, só a automática os ignora
 * (biblioteca esvaziada). O nome, o artista e a duração reconhecem outra cópia da mesma gravação; antes da 2.19 não eram guardados.
 */
@Entity(tableName = "ignored_files")
data class IgnoredFile(
    @PrimaryKey val fileKey: String, val title: String = "", val artist: String = "", val durationMs: Long = 0, val removedAt: Long = 0, val keepOut: Boolean = true,
) {
    val displayTitle get() = title.ifBlank { fileKey.substringBeforeLast('|') }
}

data class PlaylistSummary(
    val id: Long, val name: String, val songCount: Int, val durationMs: Long, val coverPath: String?, val songArtworkPath: String?,
) {
    val artworkPath get() = coverPath ?: songArtworkPath
}

data class Artist(val name: String, val songs: List<Song>) {
    val displayName get() = name.ifBlank { UNKNOWN_ARTIST }
    val artworkPath get() = songs.firstNotNullOfOrNull { it.artworkPath }
}

data class Album(val key: String, val name: String, val artist: String, val songs: List<Song>) {
    val displayName get() = name.ifBlank { UNKNOWN_ALBUM }
    val displayArtist get() = artist.ifBlank { UNKNOWN_ARTIST }
    val artworkPath get() = songs.firstNotNullOfOrNull { it.artworkPath }
}

/** Identifica o álbum pelo nome e artista do álbum, para não misturar discos homônimos. */
val Song.albumKey: String
    get() = if (album.isBlank()) "" else album + "\u001F" + albumArtist.ifBlank { artist }
