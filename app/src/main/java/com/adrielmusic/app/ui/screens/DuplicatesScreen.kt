package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.data.ArtistFound
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.suggestedCopy
import com.adrielmusic.app.data.fileName
import com.adrielmusic.app.data.fileSize
import com.adrielmusic.app.data.findDuplicates
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.ConfirmDialog
import com.adrielmusic.app.ui.EmptyState
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.albumKeyOrTitle
import com.adrielmusic.app.ui.formatTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private val List<Song>.differ get() = distinctBy { it.artist }.size > 1

/** Mostra as músicas repetidas. Nada sai sem o usuário escolher e confirmar. */
@Composable
fun DuplicatesScreen(songs: List<Song>, missing: Set<Long>, onBack: () -> Unit, onPlay: (Song) -> Unit, onKeep: (List<Pair<Song, List<Song>>>) -> Unit, findArtist: suspend (String) -> ArtistFound = { ArtistFound(false, false) }) {
    val groups by produceState<List<List<Song>>?>(null, songs, missing) { value = withContext(Dispatchers.Default) { findDuplicates(songs, missing) } }
    // Com nomes de artista diferentes, só um costuma levar à foto e à biografia certas.
    val artists = remember { mutableStateMapOf<String, ArtistFound>() }
    LaunchedEffect(groups) {
        val names = groups.orEmpty().filter { it.differ }.flatMap { group -> group.map { it.artist } }.distinct().filter { it !in artists }
        val turns = Semaphore(3)
        names.forEach { name -> launch { turns.withPermit { artists[name] = if (name.isBlank()) ArtistFound(false, false) else findArtist(name) } } }
    }
    val chosen = remember { mutableStateMapOf<Long, Long>() }
    var confirming by remember { mutableStateOf<List<Pair<Song, List<Song>>>?>(null) }
    fun chosenIn(group: List<Song>) = group.firstOrNull { it.id == chosen[group.minOf(Song::id)] }
    fun keepOf(group: List<Song>) = chosenIn(group) ?: suggestedCopy(group, missing, artists)
    fun checking(group: List<Song>) = chosenIn(group) == null && group.differ && group.any { it.artist !in artists }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Músicas repetidas", onBack)
        val found = groups
        when {
            found == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            found.isEmpty() -> EmptyState(Icons.Rounded.CheckCircle, "Nenhuma repetida", "Não há duas cópias da mesma música na sua biblioteca.")
            else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                item {
                    Text(
                        "Já vem marcada a cópia que mostra a foto e a biografia do artista. Você pode escolher outra. A que fica herda as playlists, o favorito e a contagem das outras. Versões ao vivo e remixes não são consideradas repetidas.",
                        Modifier.padding(horizontal = 20.dp, vertical = 8.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    val waiting = found.count(::checking)
                    Button({ confirming = found.map { group -> keepOf(group).let { it to group - it } } }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), enabled = waiting == 0) {
                        Text(if (waiting > 0) "Conferindo os artistas: ${found.size - waiting} de ${found.size}" else "Remover todas as repetidas (${found.sumOf { it.size - 1 }})")
                    }
                }
                items(found, key = { it.minOf(Song::id) }) { group ->
                    val key = group.minOf(Song::id)
                    val keep = keepOf(group)
                    val checking = checking(group)
                    Column(Modifier.padding(vertical = 8.dp)) {
                        group.forEach { song ->
                            Copy(song, song == keep, song.id in missing, artists[song.artist], { chosen[key] = song.id }, { onPlay(song) })
                        }
                        OutlinedButton({ confirming = listOf(keep to group - keep) }, Modifier.padding(start = 20.dp, top = 4.dp), enabled = !checking) {
                            Text(if (checking) "Conferindo o artista…" else if (group.size == 2) "Remover a outra" else "Remover as outras ${group.size - 1}")
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }
        }
    }
    confirming?.let { groups ->
        val others = groups.flatMap { it.second }
        val keep = groups.first().first
        val erased = others.count { it.isOnlyCopy }
        ConfirmDialog(
            "Remover ${if (others.size == 1) "a cópia" else "${others.size} cópias"}?",
            (if (groups.size == 1) "Fica “${keep.title}” (${keep.fileName}). As outras saem" else "De cada música fica só a cópia marcada, com as playlists, o favorito e a contagem das outras. As repetidas saem") +
                " do app e não voltam nas próximas buscas, mas os arquivos que já estavam no celular não são apagados." +
                if (erased > 0) "\n\nAtenção: ${if (erased == 1) "uma delas foi baixada" else "$erased delas foram baixadas"} por dentro do app e será apagada de vez.".let { if (erased > 1) it.replace("será apagada", "serão apagadas") else it } else "",
            "Remover", { confirming = null },
        ) { onKeep(groups) }
    }
}

@Composable
private fun Copy(song: Song, selected: Boolean, missing: Boolean, artist: ArtistFound?, onSelect: () -> Unit, onPlay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onSelect).padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, null)
        Artwork(song.artworkPath, song.albumKeyOrTitle(), Modifier.padding(start = 12.dp).size(48.dp))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            val size = if (song.fileSize > 0) " · %.1f MB".format(java.util.Locale("pt", "BR"), song.fileSize / 1_048_576.0) else ""
            val detail = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = detail)
            val about = when (artist) { null -> null; ArtistFound(true, true) -> "Com foto e biografia do artista"; ArtistFound(true, false) -> "Com foto do artista"; ArtistFound(false, true) -> "Com biografia do artista"; else -> null }
            if (about != null) Text(about, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Text("${formatTime(song.durationMs)}$size${if (missing) " · sem arquivo" else ""}", maxLines = 1, style = detail)
            Text(song.fileName, maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = detail)
        }
        if (!missing) IconButton(onPlay) { Icon(Icons.Rounded.PlayArrow, "Ouvir esta cópia") }
    }
}
