package com.adrielmusic.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.data.GENRES
import com.adrielmusic.app.data.GenreHint
import com.adrielmusic.app.data.RAP_STYLES
import com.adrielmusic.app.data.ROCK_STYLES
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.typedGenre

/** Escolhe um gênero da lista ou escreve outro. [existing] são os que a biblioteca já tem. */
@Composable
fun GenreDialog(songs: List<Song>, existing: List<String>, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val now = songs.map { it.genre }.distinct().singleOrNull().orEmpty()
    var chosen by rememberSaveable { mutableStateOf(now) }
    var other by rememberSaveable { mutableStateOf("") }
    val options = remember(existing) { (existing.filter { it.isNotBlank() && it !in ROCK_STYLES && it !in RAP_STYLES } + GENRES).distinct() }
    val guess = songs.any { it.genreHint == GenreHint.GUESS }
    val result = if (other.isBlank()) chosen else typedGenre(other, existing)
    fun save() { onPick(result); onDismiss() }
    AlertDialog(
        onDismiss,
        title = { Text("Gênero") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(
                    if (songs.size == 1 && guess) "A IA ouviu “${songs[0].title}” e acha que é $now. Salve para confirmar ou escolha outro." else if (songs.size == 1) "Qual é o gênero de “${songs[0].title}”?" else "O gênero escolhido vale para ${songCount(songs.size)}.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    other, { other = it.take(40) }, Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), label = { Text("Escrever outro") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions { if (result.isNotEmpty()) save() },
                )
                @Composable fun Chips(names: List<String>) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEach { FilterChip(it == result, { chosen = if (chosen == it && other.isBlank()) "" else it; other = "" }, { Text(it) }) }
                }
                Chips(options)
                Text("Variações do rap", Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.titleSmall)
                Chips(RAP_STYLES)
                Text("Variações do rock", Modifier.padding(top = 10.dp, bottom = 2.dp), style = MaterialTheme.typography.titleSmall)
                Chips(ROCK_STYLES)
            }
        },
        confirmButton = { TextButton(::save, enabled = result != now || songs.size > 1 || guess) { Text("Salvar") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}
