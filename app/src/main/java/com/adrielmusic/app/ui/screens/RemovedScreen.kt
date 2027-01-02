package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import com.adrielmusic.app.data.IgnoredFile
import com.adrielmusic.app.ui.ConfirmDialog
import com.adrielmusic.app.ui.EmptyState
import com.adrielmusic.app.ui.ScreenBar

/** As músicas que o usuário tirou e que nenhuma busca traz de volta, a não ser que ele peça aqui. */
@Composable
fun RemovedScreen(files: List<IgnoredFile>, onBack: () -> Unit, onBringBack: (List<IgnoredFile>) -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Músicas retiradas", onBack)
        if (files.isEmpty()) {
            EmptyState(Icons.Rounded.CheckCircle, "Nenhuma retirada", "As músicas que você tirar da biblioteca aparecem aqui e não voltam quando o app procurar músicas novas.")
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(
                        "Estas músicas não voltam quando o app procura músicas novas. Os arquivos continuam no celular.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (files.size > 1) OutlinedButton({ confirming = true }, Modifier.padding(top = 8.dp)) { Text("Trazer todas de volta") }
                }
            }
            items(files, key = { it.fileKey }) { file ->
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        val detail = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(file.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        if (file.artist.isNotBlank()) Text(file.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = detail)
                        if (file.title.isNotBlank()) Text(file.fileKey.substringBeforeLast('|'), maxLines = 1, overflow = TextOverflow.MiddleEllipsis, style = detail)
                    }
                    TextButton({ onBringBack(listOf(file)) }) { Text("Trazer de volta") }
                }
            }
        }
    }
    if (confirming) ConfirmDialog(
        "Trazer todas de volta?", "${files.size} músicas voltam para a biblioteca, inclusive as cópias repetidas.", "Trazer todas", { confirming = false },
    ) { onBringBack(files) }
}
