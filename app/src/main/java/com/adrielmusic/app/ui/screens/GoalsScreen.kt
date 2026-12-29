package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.adrielmusic.app.data.Achievement
import com.adrielmusic.app.data.Goals
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.ScreenBar
import java.text.NumberFormat
import java.util.Locale

private val numbers get() = NumberFormat.getIntegerInstance(Locale("pt", "BR"))
private fun days(n: Int) = if (n == 1) "1 dia seguido" else "$n dias seguidos"
private fun Goals.monthText(goal: Int) = if (goal > 0) "${numbers.format(monthMinutes)} de ${numbers.format(goal)} min no mês" else "${numbers.format(monthMinutes)} min no mês"

/** No início: o resumo, que abre a tela completa. */
@Composable
fun GoalsCard(goals: Goals, goal: Int, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(Icons.Rounded.EmojiEvents, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
    Column(Modifier.padding(start = 14.dp)) {
        Text("Metas e conquistas", style = MaterialTheme.typography.titleMedium)
        Text(
            (if (goals.streak > 0) days(goals.streak) + " · " else "") + goals.monthText(goal),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun GoalsScreen(goals: Goals, goal: Int, onGoal: (Int) -> Unit, onBack: () -> Unit) = Column(Modifier.fillMaxSize()) {
    ScreenBar("Metas e conquistas", onBack)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocalFireDepartment, null, Modifier.size(44.dp), tint = if (goals.listenedToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(if (goals.streak == 0) "Comece hoje" else days(goals.streak), style = MaterialTheme.typography.headlineSmall)
                        Note(
                            when {
                                goals.streak == 0 -> "Ouça uma música para iniciar a sequência."
                                goals.listenedToday -> "Hoje já conta."
                                else -> "Ouça uma música hoje para não perder a sequência."
                            } + if (goals.bestStreak > goals.streak) " Seu recorde é de ${days(goals.bestStreak)}." else "",
                        )
                    }
                }
            }
        }
        item {
            Panel {
                Text("Meta do mês", style = MaterialTheme.typography.titleMedium)
                Text(goals.monthText(goal), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.headlineSmall)
                if (goal > 0) {
                    LinearProgressIndicator({ (goals.monthMinutes / goal.toFloat()).coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(vertical = 10.dp))
                    Note(if (goals.monthMinutes >= goal) "Meta batida!" else "Faltam ${numbers.format(goal - goals.monthMinutes)} minutos.")
                }
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 300, 600, 1_000, 2_000, 4_000).forEach { FilterChip(it == goal, { onGoal(it) }, { Text(if (it == 0) "Sem meta" else "${numbers.format(it)} min") }) }
                }
            }
        }
        goals.weekArtist?.let { artist ->
            item {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(artist.artworkPath, artist.name, Modifier.size(60.dp), CircleShape, Icons.Rounded.Person)
                        Column(Modifier.padding(start = 14.dp)) {
                            Note("Artista da semana")
                            Text(artist.name, style = MaterialTheme.typography.titleLarge)
                            Note("${plays(artist.plays)} nos últimos 7 dias, de ${numbers.format(goals.weekMinutes)} min no total")
                        }
                    }
                }
            }
        }
        item {
            Text("Conquistas · ${goals.achievements.count { it.unlocked }} de ${goals.achievements.size}", Modifier.padding(top = 18.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge)
        }
        items(goals.achievements) { AchievementRow(it) }
    }
}

@Composable
private fun AchievementRow(a: Achievement) = Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
    val on = a.unlocked
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center,
    ) {
        Icon(if (on) Icons.Rounded.EmojiEvents else Icons.Rounded.Lock, if (on) "Conquistada" else "Ainda não", tint = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Column(Modifier.weight(1f).padding(start = 14.dp)) {
        Text(a.name, style = MaterialTheme.typography.titleMedium)
        Note(a.detail + if (on) "" else " · ${numbers.format(a.value)} de ${numbers.format(a.target)}")
        if (!on && a.value > 0) LinearProgressIndicator({ a.progress }, Modifier.fillMaxWidth().padding(top = 6.dp))
    }
}

@Composable
private fun Panel(content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(18.dp), content = content)

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
