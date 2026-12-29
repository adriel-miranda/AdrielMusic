package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.adrielmusic.app.data.downloadKey
import com.adrielmusic.app.online.ActiveDownload
import com.adrielmusic.app.online.DownloadRequest
import com.adrielmusic.app.online.OnlineAlbum
import com.adrielmusic.app.online.OnlineTrack
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.EmptyState
import com.adrielmusic.app.ui.Library
import com.adrielmusic.app.ui.MusicViewModel
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.formatTime

@Composable
fun OnlineScreen(
    initialQuery: String, vm: MusicViewModel, library: Library, downloads: Map<String, ActiveDownload>,
    onBack: () -> Unit, onWeb: (String) -> Unit,
) {
    val state by vm.online.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf(initialQuery) }
    val keyboard = LocalSoftwareKeyboardController.current
    fun submit() { keyboard?.hide(); vm.online.search(query) }
    LaunchedEffect(Unit) { if (query.isNotBlank() && state.query != query.trim()) vm.online.search(query) }
    DisposableEffect(Unit) { onDispose { vm.online.stopPreview() } }
    val owned = remember(library.songs) { library.songs.mapTo(HashSet()) { it.fileKey } }

    @Composable
    fun Track(track: OnlineTrack, indented: Boolean = false) = OnlineTrackRow(
        track, state.previewUrl == track.url, downloads[track.url], downloadKey(track.url) in owned, indented,
        { vm.online.togglePreview(track, vm::say) }, { vm.download(track.toRequest()) },
    )

    Column(Modifier.fillMaxSize().imePadding()) {
        ScreenBar("Músicas gratuitas", onBack)
        TextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            placeholder = { Text("Artista, música ou estilo") }, singleLine = true, shape = RoundedCornerShape(14.dp),
            trailingIcon = { IconButton(::submit) { Icon(Icons.Rounded.Search, "Buscar") } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { submit() },
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        )
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(20.dp, 10.dp))
        val empty = state.tracks.isEmpty() && state.albums.isEmpty()
        when {
            state.query.isEmpty() -> EmptyState(
                Icons.Rounded.LibraryMusic, "Baixe sem pagar nada",
                "São músicas que os próprios artistas liberaram, do Jamendo e do Internet Archive. Artistas famosos raramente estão aqui. Experimente buscar por estilo: samba, rock, piano.",
            )
            empty && state.loading -> Unit
            empty -> EmptyState(
                Icons.Rounded.CloudOff, if (state.error == null) "Nada encontrado" else "Não deu para buscar",
                state.error ?: "Nenhuma música gratuita para “${state.query}”. Tente outro nome ou procure na web.",
                actionLabel = if (state.error == null) "Pesquisar na web" else "Tentar de novo",
                onAction = { if (state.error == null) onWeb(state.query) else vm.online.search(state.query) },
            )
            else -> LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = 24.dp)) {
                state.partial?.let { item { Note(it) } }
                if (state.tracks.isNotEmpty()) {
                    item { Heading("Músicas do Jamendo") }
                    items(state.tracks) { Track(it) }
                }
                if (state.albums.isNotEmpty()) {
                    item { Heading("Discos do Internet Archive") }
                    state.albums.forEach { album ->
                        val open = album.id in state.opened
                        val tracks = state.opened[album.id]
                        item(key = album.id) { OnlineAlbumRow(album, open, open && tracks == null) { vm.online.toggleAlbum(album, vm::say) } }
                        if (tracks != null) {
                            if (tracks.isEmpty()) item { Note("Este disco não tem arquivos em MP3.") }
                            items(tracks) { Track(it, indented = true) }
                        }
                    }
                }
                item { Note("CC é a licença Creative Commons, escolhida pelo artista. Para ouvir, está tudo liberado; para publicar em vídeos ou vender, confira as regras da licença.") }
            }
        }
    }
}

private fun OnlineTrack.toRequest() = DownloadRequest(
    url = url, fileName = "$title.mp3", title = title, artist = artist, album = album, artworkUrl = artworkUrl,
)

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge)

@Composable
private fun Note(text: String) = Text(
    text, Modifier.padding(20.dp, 12.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
private fun OnlineTrackRow(
    track: OnlineTrack, previewing: Boolean, download: ActiveDownload?, owned: Boolean, indented: Boolean,
    onPreview: () -> Unit, onDownload: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = "Ouvir prévia", onClick = onPreview)
            .padding(start = if (indented) 40.dp else 20.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
            Artwork(null, track.title, Modifier.fillMaxSize())
            AsyncImage(track.artworkUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)), contentAlignment = Alignment.Center) {
                Icon(if (previewing) Icons.Rounded.Stop else Icons.Rounded.PlayArrow, if (previewing) "Parar" else "Ouvir", tint = Color.White)
            }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                color = if (previewing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            val time = if (track.durationMs > 0) formatTime(track.durationMs) else ""
            Text(
                listOf(track.artist, time, track.license).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            val progress = download?.progress
            when {
                download != null && progress != null -> CircularProgressIndicator({ progress }, Modifier.size(24.dp), strokeWidth = 3.dp)
                download != null -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                owned -> Icon(Icons.Rounded.CheckCircle, "Já está na biblioteca", tint = MaterialTheme.colorScheme.primary)
                else -> IconButton(onDownload) { Icon(Icons.Rounded.Download, "Baixar ${track.title}") }
            }
        }
    }
}

@Composable
private fun OnlineAlbumRow(album: OnlineAlbum, open: Boolean, loading: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(50.dp).clip(RoundedCornerShape(8.dp))) {
            Artwork(null, album.title, Modifier.fillMaxSize(), icon = Icons.Rounded.Album)
            AsyncImage(album.artworkUrl, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(album.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            if (album.artist.isNotEmpty()) {
                Text(
                    album.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 3.dp)
        else Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, if (open) "Fechar disco" else "Ver faixas")
    }
}
