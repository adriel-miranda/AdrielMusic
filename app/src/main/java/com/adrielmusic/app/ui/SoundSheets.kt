package com.adrielmusic.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adrielmusic.app.data.Settings
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.playback.EQ_BANDS
import com.adrielmusic.app.playback.EQ_MAX_DB
import com.adrielmusic.app.playback.EqPreset
import com.adrielmusic.app.playback.SleepTimer
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
private fun SheetTitle(text: String) = Text(text, Modifier.padding(start = 24.dp, end = 24.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge)

/** "Para em 12 min", ou nulo com o timer desligado. */
@Composable
fun sleepTimerText(timer: SleepTimer): String? {
    val state by timer.state.collectAsStateWithLifecycle()
    val left by produceState(timer.leftMs(), state) {
        while (true) { value = timer.leftMs(); delay(1_000) }
    }
    return when (state) {
        null -> null
        SleepTimer.EndOfSong -> "Para no fim desta música"
        is SleepTimer.At -> left?.takeIf { it > 0 }?.let { if (it < 60_000) "Para em menos de 1 min" else "Para em ${(it + 59_999) / 60_000} min" }
    }
}

@Composable
fun SleepSheet(timer: SleepTimer, say: (String) -> Unit, onDismiss: () -> Unit) = Sheet(onDismiss) {
    SheetTitle("Timer para dormir")
    val active = sleepTimerText(timer)
    Text(
        active ?: "O volume abaixa aos poucos e a música pausa.", Modifier.padding(horizontal = 24.dp).padding(bottom = 8.dp),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    listOf(5, 15, 30, 45, 60, 90).forEach { minutes ->
        SheetAction(Icons.Rounded.Bedtime, "$minutes minutos") { timer.start(minutes); say("A música vai parar em $minutes minutos."); onDismiss() }
    }
    SheetAction(Icons.Rounded.MusicNote, "No fim desta música") { timer.atEndOfSong(); say("A música vai parar no fim desta."); onDismiss() }
    if (active != null) SheetAction(Icons.Rounded.Close, "Desligar timer") { timer.cancel(); say("Timer desligado."); onDismiss() }
}

@Composable
fun EqualizerSheet(settings: Settings, song: Song?, update: ((Settings) -> Settings) -> Unit, onDismiss: () -> Unit) = Sheet(onDismiss) {
    Row(
        Modifier.fillMaxWidth().toggleable(settings.equalizer, role = Role.Switch) { on -> update { it.copy(equalizer = on) } }.padding(horizontal = 24.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Equalizador", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        Switch(settings.equalizer, null)
    }
    // Mexer em qualquer ajuste já liga o equalizador.
    fun choose(gains: List<Int>) = update { it.copy(equalizer = true, eqAuto = false, eqGains = gains) }
    val auto = settings.eqAuto
    val preset = EqPreset.of(song)
    val gains = if (auto) preset.gains else settings.eqGains
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(auto, { update { it.copy(equalizer = true, eqAuto = true) } }, { Text("Automático") })
        EqPreset.entries.forEach { FilterChip(!auto && it.gains == settings.eqGains, { choose(it.gains) }, { Text(it.label) }) }
    }
    if (auto) Text(
        when {
            song == null -> "Muda sozinho com o gênero de cada música."
            song.genre.isBlank() -> "“${song.title}” está sem gênero, então o som fica normal."
            preset == EqPreset.FLAT -> "${song.genre} não tem um estilo próprio aqui, então o som fica normal."
            else -> "${song.genre}: usando o estilo ${preset.label}."
        },
        Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Column(Modifier.padding(horizontal = 24.dp)) {
        EQ_BANDS.forEachIndexed { i, (_, name) ->
            val saved = gains[i]
            var value by remember(saved) { mutableFloatStateOf(saved.toFloat()) }
            val shown = value.roundToInt().let { if (it > 0) "+$it dB" else "$it dB" }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                Text(shown, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Slider(
                value, { value = it }, Modifier.semantics { contentDescription = name; stateDescription = shown },
                onValueChangeFinished = { choose(gains.toMutableList().also { it[i] = value.roundToInt() }) },
                valueRange = -EQ_MAX_DB.toFloat()..EQ_MAX_DB.toFloat(),
            )
        }
    }
}
