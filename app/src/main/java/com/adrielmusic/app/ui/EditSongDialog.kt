package com.adrielmusic.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import coil.compose.AsyncImage
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.SongEdit

/** Corrige título, artista, álbum e capa. [others] são as outras músicas do mesmo álbum. */
@Composable
fun EditSongDialog(song: Song, others: List<Song>, onDismiss: () -> Unit, onSave: (SongEdit, List<Song>) -> Unit) {
    var title by rememberSaveable { mutableStateOf(song.title) }
    var artist by rememberSaveable { mutableStateOf(song.artist) }
    var album by rememberSaveable { mutableStateOf(song.album) }
    var genre by rememberSaveable { mutableStateOf(song.genre) }
    var picked by rememberSaveable { mutableStateOf<Uri?>(null) }
    var removed by rememberSaveable { mutableStateOf(false) }
    var everywhere by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { if (it != null) { picked = it; removed = false } }
    fun pick() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    AlertDialog(
        onDismiss,
        title = { Text("Editar informações") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
                Box(Modifier.size(112.dp).clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Escolher capa", onClick = ::pick)) {
                    Artwork(if (removed) null else song.artworkPath, song.albumKeyOrTitle(), Modifier.fillMaxSize(), iconSize = 44.dp)
                    picked?.let { AsyncImage(it, "Capa escolhida", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Row {
                    TextButton(::pick) { Text("Escolher capa") }
                    if (picked != null || (song.artworkPath != null && !removed)) TextButton({ picked = null; removed = song.artworkPath != null }) { Text("Tirar capa") }
                }
                Field("Título", title) { title = it }
                Field("Artista", artist) { artist = it }
                Field("Álbum", album) { album = it }
                Field("Gênero", genre) { genre = it }
                if (others.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth().toggleable(everywhere, role = Role.Checkbox, onValueChange = { everywhere = it }).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(everywhere, null)
                        Text(
                            if (others.size == 1) "Usar o mesmo álbum e capa na outra música deste álbum" else "Usar o mesmo álbum e capa nas outras ${others.size} músicas deste álbum",
                            Modifier.padding(start = 12.dp), style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                Text(
                    "Vale dentro do AdrielMusic; o arquivo da música não muda. Com outro título ou artista, a letra é procurada de novo.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton({ onSave(SongEdit(title, artist, album, picked, removed, genre), if (everywhere) others else emptyList()); onDismiss() }, enabled = title.isNotBlank()) { Text("Salvar") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) = OutlinedTextField(
    value, { onChange(it.take(200)) }, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
)
