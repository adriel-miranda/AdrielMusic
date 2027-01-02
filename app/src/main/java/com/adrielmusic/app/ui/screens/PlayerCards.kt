package com.adrielmusic.app.ui.screens

import com.adrielmusic.app.ui.aboutWhom
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.LyricLine
import com.adrielmusic.app.data.LyricsFinder
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.playback.VerseTiming
import com.adrielmusic.app.data.albumKey
import com.adrielmusic.app.data.languageName
import com.adrielmusic.app.data.mainArtist
import com.adrielmusic.app.data.songsWithArtist
import com.adrielmusic.app.ui.ArtistPage
import com.adrielmusic.app.ui.ArtistPicture
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.Library
import com.adrielmusic.app.ui.LocalPlayerColors
import com.adrielmusic.app.ui.PhotoState
import com.adrielmusic.app.ui.albumKeyOrTitle
import com.adrielmusic.app.ui.rememberOnline
import com.adrielmusic.app.ui.songCount

/** O que os cartões abaixo dos controles mostram e abrem. */
class PlayerLinks(
    val library: Library, val artistPage: suspend (String) -> ArtistPage, val artistPhoto: suspend (String) -> PhotoState, val onArtist: (String) -> Unit, val onAlbum: (String) -> Unit,
    val onGenre: (String) -> Unit, val onLanguage: (String) -> Unit, val onTv: () -> Unit,
    val timing: VerseTiming? = null,
    /** Guarda a letra que a pessoa colou ou corrigiu. */
    val writeLyrics: suspend (Song, String) -> Lyrics? = { _, _ -> null }, val deleteLyrics: suspend (Song) -> Unit = {},
    /** Procura e escreve letras sozinho. */
    val lyricsFinder: LyricsFinder? = null,
)

private val shape = RoundedCornerShape(16.dp)

@Composable
private fun Card(title: String, content: @Composable ColumnScope.() -> Unit) =
    Surface(Modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp)) {
            Text(title, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
            content()
        }
    }

/** Alguns versos em volta do atual, na cor da capa. Leva à letra inteira. */
@Composable
internal fun LyricsCard(result: Result<Lyrics?>?, searching: Boolean, lines: List<LyricLine>, current: Int, verses: Map<String, String>, ai: String? = null, onOpen: () -> Unit) {
    val back = lerp(LocalPlayerColors.current[0], Color.Black, 0.55f)
    val lyrics = result?.getOrNull()
    val plain = remember(lyrics?.text) { lyrics?.text.orEmpty().lines().map(String::trim).filter { it.isNotEmpty() }.take(SHOWN) }
    Surface(onOpen, Modifier.fillMaxWidth(), shape = shape, color = back, contentColor = Color.White) {
        Column(Modifier.padding(18.dp)) {
            Text("Prévia da letra", Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.titleMedium)
            val style = MaterialTheme.typography.titleLarge
            when {
                lines.isNotEmpty() -> {
                    // A caixa tem sempre o mesmo tamanho; os versos, de uma ou mais linhas, sobem por dentro dela.
                    val height = with(LocalDensity.current) { (style.lineHeight * TALL).toDp() }
                    val list = remember(lines) { LazyListState((current - 1).coerceAtLeast(0)) }
                    LaunchedEffect(list, current) { list.animateScrollToItem((current - 1).coerceAtLeast(0)) }
                    Box(Modifier.fillMaxWidth().height(height).testTag("previa")) {
                        LazyColumn(Modifier.fillMaxSize(), list, userScrollEnabled = false) {
                            itemsIndexed(lines) { i, line ->
                                val color by animateColorAsState(Color.White.copy(alpha = if (i == current) 1f else if (i < current) 0.45f else 0.68f), label = "verso")
                                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                    Text(line.text.ifEmpty { "♪" }, style = style, color = color)
                                    verses[line.text]?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = color) }
                                }
                            }
                        }
                        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(36.dp).background(Brush.verticalGradient(listOf(back.copy(alpha = 0f), back))))
                    }
                }
                plain.isNotEmpty() -> plain.forEach { Text(it, Modifier.padding(vertical = 5.dp), style = style, color = Color.White.copy(alpha = 0.8f)) }
                else -> Text(
                    when {
                        result == null -> if (searching) "Procurando a letra…" else "Toque para procurar a letra desta música."
                        result.isFailure -> "Não foi possível buscar a letra. Confira a internet."
                        else -> ai ?: "Não encontrei a letra desta música. Toque para colocar."
                    },
                    style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f),
                )
            }
            Button(onOpen, Modifier.padding(top = 12.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)) { Text("Mostrar letra") }
        }
    }
}

private const val SHOWN = 5
/** Altura da prévia, em linhas de verso. */
private const val TALL = 11

/** Artista, créditos e mais músicas da biblioteca. [visible] fica verdadeiro quando a pessoa rola até aqui: só então a biografia é procurada. */
@Composable
internal fun SongCards(song: Song, links: PlayerLinks, visible: Boolean) {
    val library = links.library
    val artist = remember(song.artist, library) { mainArtist(song.artist) { name -> library.artists.any { it.name.equals(name, ignoreCase = true) } } }
    if (artist.isNotBlank()) AboutArtist(song, artist, remember(artist, library.songs) { songsWithArtist(library.songs, artist).size }, links, visible)

    val album = song.album.takeIf { it.isNotBlank() }
    if (artist.isNotBlank() || album != null) Card("Créditos") {
        if (artist.isNotBlank()) Credit(artist, "Artista principal", "Ver músicas") { links.onArtist(artist) }
        val guests = song.artist.removePrefix(artist).trimStart(' ', ',', ';', '/', '(').trimEnd(')').trim()
        if (guests.isNotEmpty()) Credit(guests, "Participação")
        if (album != null) Credit(album, "Álbum", "Ver álbum") { links.onAlbum(song.albumKey) }
        if (song.albumArtist.isNotBlank() && !song.albumArtist.equals(artist, ignoreCase = true)) Credit(song.albumArtist, "Artista do álbum")
    }

    // Um atalho só aparece se levar a mais alguma música.
    val more = remember(song.id, song.genre, song.language, artist, library) {
        buildList {
            fun add(title: String, songs: List<Song>, open: () -> Unit) { if (songs.any { it.id != song.id }) add(Triple(title, songs.firstOrNull { it.id != song.id && it.artworkPath != null } ?: songs.first { it.id != song.id }, open)) }
            if (artist.isNotBlank()) add("Músicas de $artist", songsWithArtist(library.songs, artist)) { links.onArtist(artist) }
            if (song.genre.isNotEmpty()) add("Mais ${song.genre}", library.genres.firstOrNull { it.name == song.genre }?.songs.orEmpty()) { links.onGenre(song.genre) }
            if (song.language.isNotEmpty()) add("Cantadas em ${languageName(song.language).lowercase()}", library.languages.firstOrNull { it.tag == song.language }?.songs.orEmpty()) { links.onLanguage(song.language) }
        }
    }
    if (more.isNotEmpty()) Card(if (artist.isBlank()) "Conheça mais" else "Conheça $artist") {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            more.forEach { (title, cover, open) ->
                Box(Modifier.width(112.dp).height(164.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = open)) {
                    Artwork(cover.artworkPath, cover.albumKeyOrTitle(), Modifier.fillMaxSize(), iconSize = 36.dp)
                    Shade()
                    Text(title, Modifier.align(Alignment.BottomStart).padding(10.dp), color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun Shade(alpha: Float = 0.8f) = Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = alpha))))

@Composable
private fun Credit(name: String, role: String, action: String? = null, onClick: () -> Unit = {}) = Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
        Text(role, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (action != null) OutlinedButton(onClick, contentPadding = PaddingValues(horizontal = 14.dp)) { Text(action, color = MaterialTheme.colorScheme.onSurface) }
}

@Composable
private fun AboutArtist(song: Song, artist: String, songs: Int, links: PlayerLinks, visible: Boolean) {
    var page by remember(artist) { mutableStateOf<ArtistPage>(ArtistPage.Loading) }
    val online = rememberOnline()
    var photo by remember(artist) { mutableStateOf<PhotoState>(PhotoState.Loading) }
    LaunchedEffect(artist, visible, online) {
        if (!visible) return@LaunchedEffect
        if (page !is ArtistPage.Found) page = links.artistPage(artist)
        if (photo !is PhotoState.Found) photo = links.artistPhoto(artist)
    }
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Surface({ links.onArtist(artist) }, Modifier.fillMaxWidth(), shape = shape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(1.6f)) {
                val found = (photo as? PhotoState.Found)?.photo
                ArtistPicture(artist, photo, online, song.artworkPath, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.7f), 0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = if (found != null) 0.45f else 0f))))
                if (found != null) Text(found.credit, Modifier.align(Alignment.BottomEnd).padding(horizontal = 12.dp, vertical = 6.dp), color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                Text("Sobre o artista", Modifier.padding(16.dp), color = Color.White, style = MaterialTheme.typography.titleMedium)
            }
            Column(Modifier.padding(16.dp)) {
                Text(artist, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                Text("${songCount(songs)} na sua biblioteca", Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, color = soft)
                val bio = when (val p = page) {
                    is ArtistPage.Found -> p.info.text
                    ArtistPage.Loading -> "Procurando a biografia…"
                    ArtistPage.Offline -> "A biografia aparece quando houver internet."
                    ArtistPage.NotFound -> null
                }
                (page as? ArtistPage.Found)?.let { aboutWhom(artist, it.info) }?.let { Text(it, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
                if (bio != null) Text(bio, Modifier.padding(top = 12.dp), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = soft)
                Text(if (page is ArtistPage.Found) "Veja mais" else "Ver músicas", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
