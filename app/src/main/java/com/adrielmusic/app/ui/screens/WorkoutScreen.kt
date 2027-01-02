package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsRun
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.adrielmusic.app.data.Pace
import com.adrielmusic.app.data.Rhythm
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.WORKOUT_MIN
import com.adrielmusic.app.data.readyForWorkout
import com.adrielmusic.app.ui.EmptyState
import com.adrielmusic.app.ui.Library
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.songCount

@Composable
internal fun WorkoutCard(onClick: () -> Unit) = Surface(
    onClick, Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 20.dp), shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.DirectionsRun, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.padding(start = 16.dp)) {
            Text("Modo treino", style = MaterialTheme.typography.titleMedium)
            Text("Músicas escolhidas pelo ritmo, das calmas às agitadas", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** "De 84 a 152 batidas por minuto"; vazio quando nenhuma tem uma batida clara. */
internal fun beats(songs: List<Song>, rhythms: Map<String, Rhythm>): String {
    val all = songs.mapNotNull { rhythms[it.fileKey]?.bpm?.takeIf { bpm -> bpm > 0 } }
    if (all.isEmpty()) return ""
    return if (all.min() == all.max()) "${all.min()} batidas por minuto" else "De ${all.min()} a ${all.max()} batidas por minuto"
}

/** Escolhe o ritmo e o tempo; o app monta a fila com o que há na biblioteca. */
@Composable
fun WorkoutScreen(
    library: Library, rhythms: Map<String, Rhythm>, measures: Boolean, actions: SongActions, choose: suspend (Pace, Int) -> List<Song>, onBack: () -> Unit, onMeasure: (Boolean) -> Unit, onSave: (String, List<Song>) -> Unit,
) {
    var pace by rememberSaveable { mutableStateOf(Pace.RISING) }
    var minutes by rememberSaveable { mutableIntStateOf(30) }
    var round by rememberSaveable { mutableIntStateOf(0) }
    val ready = remember(library.songs, rhythms) { readyForWorkout(library.songs, rhythms) }
    val checked = remember(library.songs, rhythms) { library.songs.count { it.fileKey in rhythms } }
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Modo treino", onBack)
        if (ready < WORKOUT_MIN) {
            if (!measures) EmptyState(Icons.AutoMirrored.Rounded.DirectionsRun, "Falta medir o ritmo", "O celular ouve suas músicas uma vez para saber quais são calmas e quais são agitadas. Nada é enviado.", actionLabel = "Medir agora", onAction = { onMeasure(true) })
            else EmptyState(Icons.AutoMirrored.Rounded.DirectionsRun, "Medindo o ritmo", "Já medi $checked de ${songCount(library.songs.size)}. Com umas $WORKOUT_MIN músicas prontas, o treino já começa a funcionar. Com a economia de bateria ligada, a medição espera.")
            return
        }
        // A lista só muda quando a pessoa muda a escolha, e não a cada música medida.
        val chosen by produceState<List<Song>?>(null, pace, minutes, round) { value = choose(pace, minutes) }
        val songs = remember(chosen, library.byId) { chosen?.mapNotNull { library.byId[it.id] } }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Column(Modifier.padding(vertical = 4.dp)) {
                    val grey = MaterialTheme.colorScheme.onSurfaceVariant
                    Text("Ritmo", Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Pace.entries.forEach { FilterChip(pace == it, { pace = it }, { Text(it.label) }) }
                    }
                    Text(pace.detail, Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.bodyMedium, color = grey)
                    Text("Duração", Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp), style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(15, 30, 45, 60, 90).forEach { FilterChip(minutes == it, { minutes = it }, { Text("$it min") }) }
                    }
                    val list = songs.orEmpty()
                    Row(Modifier.fillMaxWidth().padding(20.dp, 14.dp, 20.dp, 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button({ actions.playAll(list, false) }, Modifier.weight(1f), enabled = list.isNotEmpty()) { Icon(Icons.Rounded.PlayArrow, null); Text("Começar", Modifier.padding(start = 6.dp)) }
                        OutlinedButton({ round++ }, Modifier.weight(1f)) { Icon(Icons.Rounded.Refresh, null); Text("Trocar", Modifier.padding(start = 6.dp)) }
                    }
                    if (songs != null) Text(
                        listOf("${songCount(list.size)}, ${list.sumOf { it.playMs } / 60_000} min", beats(list, rhythms)).filter { it.isNotEmpty() }.joinToString("\n") +
                            if (checked < library.songs.size && measures) "\nAinda medindo: $checked de ${library.songs.size}" else "",
                        Modifier.padding(horizontal = 20.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium, color = grey,
                    )
                    if (list.isNotEmpty()) TextButton({ onSave("Treino ${pace.label.lowercase()}", list) }, Modifier.padding(horizontal = 8.dp)) { Text("Salvar como playlist") }
                }
            }
            itemsIndexed(songs.orEmpty(), key = { _, s -> s.id }) { i, _ -> SongItem(songs.orEmpty(), i, actions) }
        }
    }
}
