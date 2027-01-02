package com.adrielmusic.app.playback

import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import com.adrielmusic.app.data.Listen
import com.adrielmusic.app.data.Mix
import com.adrielmusic.app.data.MusicRepository
import com.adrielmusic.app.data.PlaylistSummary
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.SpokenAnswer
import com.adrielmusic.app.data.answerRequest
import com.adrielmusic.app.data.mixes
import com.adrielmusic.app.data.songsWithArtist
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/** O que tocar quando alguém escolhe um item no carro. */
class CarChoice(val songs: List<Song>, val index: Int, val shuffle: Boolean = false)

/** A biblioteca em pastas de poucas opções, para a tela do carro. */
@OptIn(UnstableApi::class)
class CarLibrary(private val repository: MusicRepository) {
    private class Shelf(val songs: List<Song>, val playlists: List<Pair<PlaylistSummary, List<Song>>>, val mixes: List<Mix>, val listens: List<Listen>)

    private suspend fun shelf(): Shelf = withContext(Dispatchers.Default) {
        val dao = repository.dao
        val gone = repository.missing.value
        val order = Collator.getInstance(Locale.forLanguageTag("pt-BR"))
        val songs = dao.allSongs().filter { it.id !in gone }.sortedWith { a, b -> order.compare(a.title, b.title) }
        val byId = songs.associateBy { it.id }
        val listens = dao.allListens()
        Shelf(songs, dao.observePlaylists().first().map { it to dao.playlistSongIds(it.id).mapNotNull(byId::get) }, mixes(songs, listens), listens)
    }

    fun root(): MediaItem = folder(ROOT, "AdrielMusic", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED, Bundle().apply {
        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM)
        putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM)
    })

    /** Nulo para um endereço que não existe. */
    suspend fun children(id: String): List<MediaItem>? {
        if (id == ROOT) return listOf(
            folder(MIXES, "Para você", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS), folder(PLAYLISTS, "Playlists", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
            folder(ARTISTS, "Artistas", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS), folder(ALL, "Músicas", null, null, MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
        )
        val shelf = shelf()
        fun count(songs: List<Song>) = if (songs.size == 1) "1 música" else "${songs.size} músicas"
        return when (id) {
            MIXES -> shelf.mixes.map { folder("$MIX${it.id}", it.name, count(it.songs), it.artworkPath, MediaMetadata.MEDIA_TYPE_PLAYLIST) }
            PLAYLISTS -> buildList {
                val favorites = shelf.list(FAVORITES).orEmpty()
                if (favorites.isNotEmpty()) add(folder(FAVORITES, "Favoritas", count(favorites), favorites.firstNotNullOfOrNull { it.artworkPath }, MediaMetadata.MEDIA_TYPE_PLAYLIST))
                shelf.playlists.filter { it.second.isNotEmpty() }.forEach { (p, songs) -> add(folder("$PLAYLIST${p.id}", p.name, count(songs), p.artworkPath, MediaMetadata.MEDIA_TYPE_PLAYLIST)) }
            }
            ARTISTS -> {
                val order = Collator.getInstance(Locale.forLanguageTag("pt-BR"))
                shelf.songs.filter { it.artist.isNotBlank() }.groupBy { it.artist.lowercase() }.values.sortedWith { a, b -> order.compare(a[0].artist, b[0].artist) }
                    .map { songs -> folder("$ARTIST${songs[0].artist}", songs[0].artist, count(songs), songs.firstNotNullOfOrNull { it.artworkPath }, MediaMetadata.MEDIA_TYPE_ARTIST) }
            }
            else -> shelf.list(id)?.let { songs -> if (songs.isEmpty()) emptyList() else listOf(shuffleItem(id)) + songs.map { it.inList(id) } }
        }
    }

    suspend fun item(id: String): MediaItem? = when {
        id == ROOT -> root()
        id.startsWith(SONG) -> id.removePrefix(SONG).substringBefore('|').toLongOrNull()?.let { repository.songsInOrder(listOf(it)).firstOrNull()?.inList(id.substringAfter('|').substringAfter('|')) }
        else -> id.toLongOrNull()?.let { repository.songsInOrder(listOf(it)).firstOrNull()?.toCarItem(id) }
    }

    /** A última música, que o Android oferece para continuar depois de reiniciar o celular. */
    suspend fun last(songId: Long?): List<MediaItem> = songId?.let { repository.songsInOrder(listOf(it)) }.orEmpty().map { it.toCarItem(it.id.toString()) }

    suspend fun search(text: String): List<MediaItem> = request(text)?.songs.orEmpty().take(50).map { it.toCarItem(it.id.toString()) }

    suspend fun request(text: String): SpokenAnswer? = shelf().let { s -> answerRequest(text, s.songs, s.playlists.map { it.first.name to it.second }, s.mixes, s.listens) }

    /** Uma música escolhida traz a lista inteira em que ela estava. Nulo se o endereço não é do carro. */
    suspend fun choose(id: String): CarChoice? = when {
        id.startsWith(SONG) -> {
            val song = id.removePrefix(SONG).substringBefore('|').toLongOrNull()
            val songs = shelf().list(id.removePrefix(SONG).substringAfter('|')).orEmpty()
            songs.indexOfFirst { it.id == song }.let { if (it >= 0) CarChoice(songs, it) else CarChoice(repository.songsInOrder(listOfNotNull(song)), 0) }
        }
        id.startsWith(SHUFFLE) -> shelf().list(id.removePrefix(SHUFFLE)).orEmpty().let { CarChoice(it, if (it.isEmpty()) 0 else it.indices.random(), shuffle = true) }
        else -> null
    }

    /** Para um pedido sem nome, como "toque música". */
    suspend fun anything(): CarChoice = shelf().let { s -> (s.mixes.firstOrNull()?.songs ?: s.songs).let { CarChoice(it, if (it.isEmpty()) 0 else it.indices.random(), shuffle = true) } }

    private fun Shelf.list(id: String): List<Song>? = when {
        id == ALL -> songs
        id == FAVORITES -> songs.filter { it.isFavorite }.sortedByDescending { it.favoritedAt }
        id.startsWith(MIX) -> mixes.firstOrNull { it.id == id.removePrefix(MIX) }?.songs
        id.startsWith(PLAYLIST) -> playlists.firstOrNull { it.first.id.toString() == id.removePrefix(PLAYLIST) }?.second
        id.startsWith(ARTIST) -> songsWithArtist(songs, id.removePrefix(ARTIST))
        else -> null
    }

    private fun Song.inList(list: String) = toCarItem("$SONG$id|$list")

    private fun Song.toCarItem(mediaId: String): MediaItem = toMediaItem().let { item ->
        // O endereço do arquivo não sai do app.
        MediaItem.Builder().setMediaId(mediaId).setMediaMetadata(item.mediaMetadata.buildUpon().setArtworkUri(CoverProvider.uriOf(artworkPath)).build()).build()
    }

    private fun shuffleItem(list: String) = MediaItem.Builder().setMediaId("$SHUFFLE$list").setMediaMetadata(
        MediaMetadata.Builder().setTitle("Tocar no aleatório").setIsPlayable(true).setIsBrowsable(false).setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST).build(),
    ).build()

    private fun folder(id: String, title: String, detail: String?, cover: String?, type: Int, extras: Bundle? = null) = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setSubtitle(detail).setArtworkUri(CoverProvider.uriOf(cover)).setIsPlayable(false).setIsBrowsable(true).setMediaType(type).setExtras(extras).build(),
    ).build()

    companion object {
        const val ROOT = "raiz"
        const val RECENT = "recente"
        private const val MIXES = "mixes"
        private const val PLAYLISTS = "playlists"
        private const val ARTISTS = "artistas"
        private const val ALL = "todas"
        private const val FAVORITES = "favoritas"
        private const val MIX = "mix:"
        private const val PLAYLIST = "playlist:"
        private const val ARTIST = "artista:"
        private const val SONG = "musica|"
        private const val SHUFFLE = "aleatorio|"

        /** Quem pode ver a lista de músicas, além do próprio app e do Android: o carro, o relógio, o assistente e o Bluetooth. */
        val GUESTS = setOf(
            "com.google.android.projection.gearhead", "com.google.android.carassistant", "com.google.android.googlequicksearchbox", "com.google.android.apps.bard",
            "com.google.android.wearable.app", "com.android.bluetooth", "com.google.android.bluetooth", "com.google.android.mediasimulator",
        )
    }
}
