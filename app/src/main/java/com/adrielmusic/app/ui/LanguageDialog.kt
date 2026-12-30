package com.adrielmusic.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.data.LANGUAGES
import com.adrielmusic.app.data.LanguageState
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.languageName

/** Escolhe o idioma em que a música é cantada. [existing] são os que a biblioteca já tem. */
@Composable
fun LanguageDialog(songs: List<Song>, existing: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val now = songs.map { it.language }.distinct().singleOrNull().orEmpty()
    val guess = now.isNotEmpty() && songs.any { it.languageState == LanguageState.GUESS }
    var chosen by rememberSaveable { mutableStateOf(now) }
    var query by rememberSaveable { mutableStateOf("") }
    val options = remember(existing) { (existing.filter { it.isNotEmpty() } + LANGUAGES).distinct() }
    val shown = options.filter { query.trim().searchable() in languageName(it).searchable() }
    AlertDialog(
        onDismiss,
        title = { Text("Idioma") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    if (songs.size == 1) "Em que idioma “${songs[0].title}” é cantada?" else "O idioma escolhido vale para ${songCount(songs.size)}.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(query, { query = it.take(40) }, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), label = { Text("Procurar idioma") }, singleLine = true)
                if (shown.isEmpty()) Text("Nenhum idioma com esse nome.", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    shown.forEach { FilterChip(it == chosen, { chosen = if (chosen == it) "" else it }, { Text(languageName(it)) }) }
                }
            }
        },
        confirmButton = { TextButton({ onPick(chosen); onDismiss() }, enabled = chosen != now || songs.size > 1 || guess) { Text("Salvar") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}
