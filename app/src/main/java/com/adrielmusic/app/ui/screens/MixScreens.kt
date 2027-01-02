package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.adrielmusic.app.data.Mix
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.TidySuggestion
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.EmptyState
import com.adrielmusic.app.ui.Library
import com.adrielmusic.app.ui.MusicViewModel
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.albumKeyOrTitle
import com.adrielmusic.app.ui.songCount

/** Um mix aberto. Guardado como playlist, para de mudar. */
@Composable
fun MixScreen(mix: Mix, library: Library, actions: SongActions, onBack: () -> Unit, onSave: (String, List<Song>) -> Unit) {
    // Com o coração e os nomes de agora; as que saíram da biblioteca somem.
    val songs = remember(mix, library.byId) { mix.songs.mapNotNull { library.byId[it.id] } }
    DetailScreen(
        mix.name, "${mix.detail}\n${songCount(songs.size)}", mix.artworkPath, Icons.Rounded.AutoAwesome, songs, actions, onBack,
        menuItems = listOf("Salvar como playlist" to { onSave(mix.name, songs) }),
    )
}

/** As sugestões de nome e de capa. Nada muda antes do botão. */
@Composable
fun TidyScreen(state: MusicViewModel.Tidying?, onBack: () -> Unit, onApply: (List<TidySuggestion>) -> Unit) {
    var refused by remember { mutableStateOf(emptySet<Long>()) }
    val found = state?.found.orEmpty()
    val chosen = found.filter { it.song.id !in refused }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Arrumar nomes e capas", onBack)
        if (state == null) return LinearProgressIndicator(Modifier.fillMaxWidth())
        if (!state.checking && found.isEmpty()) return EmptyState(
            Icons.Rounded.CheckCircle, if (state.offline) "Sem internet" else "Tudo em ordem",
            if (state.offline) "Conecte o celular à internet para procurar os nomes e as capas." else "Não achei nomes bagunçados nem capas para completar.",
        )
        Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            val grey = MaterialTheme.colorScheme.onSurfaceVariant
            Text("Desmarque o que não quiser mudar. Só o app muda; o arquivo da música continua igual. O título e o artista são enviados à Deezer.", style = MaterialTheme.typography.bodyMedium, color = grey)
            val applied = state.applied
            if (state.checking) {
                LinearProgressIndicator({ state.checked / state.total.toFloat() }, Modifier.fillMaxWidth().padding(top = 12.dp))
                Text("Conferindo ${state.checked} de ${state.total}", Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = grey)
            } else if (state.offline) Text("Sem internet: por enquanto, só tirei os enfeites dos nomes.", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
            Button({ onApply(chosen) }, Modifier.fillMaxWidth().padding(top = 10.dp), enabled = chosen.isNotEmpty() && applied == null && !state.checking) {
                Text(if (applied != null) "Arrumando: $applied de ${chosen.size}" else "Arrumar as marcadas (${chosen.size})")
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            items(found, key = { it.song.id }) { s ->
                val on = s.song.id !in refused
                Row(
                    Modifier.fillMaxWidth().toggleable(on, state.applied == null, Role.Checkbox) { refused = if (on) refused + s.song.id else refused - s.song.id }.padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))) {
                        Artwork(s.song.artworkPath, s.song.albumKeyOrTitle(), Modifier.fillMaxSize())
                        if (on && s.coverUrl != null) AsyncImage(s.coverUrl.replace("1000x1000", "250x250"), "Capa nova", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(s.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(s.artist.ifBlank { "Artista desconhecido" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        val before = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (s.renames) Text(listOf(s.song.artist, s.song.title).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 2, overflow = TextOverflow.Ellipsis, style = before.copy(textDecoration = TextDecoration.LineThrough))
                        else Text("Só a capa", style = before)
                    }
                    Checkbox(on, null)
                }
            }
        }
    }
}
