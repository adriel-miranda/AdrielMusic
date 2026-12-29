package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.playback.PlayerConnection
import com.adrielmusic.app.playback.PlayerState
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.Equalizer
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.albumKeyOrTitle
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

/** Música atual e as próximas, na ordem em que vão tocar de verdade. */
@Composable
fun QueueScreen(songsById: Map<Long, Song>, state: PlayerState, player: PlayerConnection, onBack: () -> Unit) {
    val current = state.queue.getOrNull(state.queuePosition)
    val first = state.queuePosition + 1
    // Cópia local para a lista acompanhar o dedo; a fila real muda ao soltar.
    var upcoming by remember(state.queue, state.queuePosition) { mutableStateOf(state.queue.drop(first)) }
    var dragStart by remember { mutableStateOf(-1) }
    val list = rememberLazyListState()
    val reorder = rememberReorderableLazyListState(list) { from, to ->
        upcoming = upcoming.toMutableList().apply {
            val a = indexOfFirst { it.index == from.key }
            val b = indexOfFirst { it.index == to.key }
            if (a >= 0 && b >= 0) add(b, removeAt(a))
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).clickable(false) {}.navigationBarsPadding()) {
        ScreenBar("Fila", onBack) { if (upcoming.isNotEmpty()) TextButton(player::clearQueue) { Text("Limpar fila") } }
        LazyColumn(state = list, contentPadding = PaddingValues(bottom = 24.dp)) {
            item(key = "agora") {
                Label("Tocando agora")
                current?.let { songsById[it.songId] }?.let { song ->
                    QueueRow(song, highlighted = true) { Equalizer(state.isPlaying, Modifier.padding(end = 16.dp).size(22.dp, 24.dp), bars = 3) }
                }
                Label(if (state.shuffle) "A seguir, no aleatório" else "A seguir")
                if (upcoming.isEmpty()) {
                    Text(
                        "Nada na fila. Nas opções de uma música, toque em “Adicionar à fila”.", Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            itemsIndexed(upcoming, key = { _, entry -> entry.index }) { i, entry ->
                val song = songsById[entry.songId] ?: return@itemsIndexed
                ReorderableItem(reorder, key = entry.index) {
                    QueueRow(song, Modifier.background(MaterialTheme.colorScheme.background).clickable(onClickLabel = "Tocar agora") { player.jumpTo(entry.index) }) {
                        IconButton({ player.removeAt(entry.index) }) { Icon(Icons.Rounded.Close, "Tirar ${song.title} da fila", Modifier.size(20.dp)) }
                        Icon(
                            Icons.Rounded.DragHandle, "Arrastar ${song.title}",
                            Modifier.draggableHandle(
                                onDragStarted = { dragStart = i },
                                onDragStopped = {
                                    val end = upcoming.indexOfFirst { it.index == entry.index }
                                    if (dragStart >= 0 && end >= 0 && end != dragStart) player.move(first + dragStart, first + end)
                                    dragStart = -1
                                },
                            ).padding(12.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Label(text: String) =
    Text(text, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge)

@Composable
private fun QueueRow(song: Song, modifier: Modifier = Modifier, highlighted: Boolean = false, end: @Composable () -> Unit) {
    Row(modifier.fillMaxWidth().padding(start = 20.dp, end = 4.dp, top = 5.dp, bottom = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(song.artworkPath, song.albumKeyOrTitle(), Modifier.size(46.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
                color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        end()
    }
}
