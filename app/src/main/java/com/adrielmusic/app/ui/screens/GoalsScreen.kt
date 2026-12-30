package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.adrielmusic.app.data.AVATAR_STAGES
import com.adrielmusic.app.data.Achievement
import com.adrielmusic.app.data.Goals
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.Avatar
import com.adrielmusic.app.ui.ScreenBar
import java.text.NumberFormat
import java.util.Locale

private val numbers get() = NumberFormat.getIntegerInstance(Locale("pt", "BR"))
private fun streakText(n: Int) = if (n == 1) "1 dia seguido" else "$n dias seguidos"
private fun Goals.monthText(goal: Int) = if (goal > 0) "${numbers.format(monthMinutes)} de ${numbers.format(goal)} min no mês" else "${numbers.format(monthMinutes)} min no mês"

/** No início: o resumo, que abre a tela completa. */
@Composable
fun GoalsCard(goals: Goals, goal: Int, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(
    modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Avatar(goals.level, Modifier.size(60.dp))
    Column(Modifier.padding(start = 14.dp)) {
        Text("Metas e conquistas", style = MaterialTheme.typography.titleMedium)
        Text(AVATAR_STAGES[goals.level].name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        Text(
            (if (goals.streak > 0) streakText(goals.streak) + " · " else "") + goals.monthText(goal),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
fun GoalsScreen(goals: Goals, goal: Int, effects: Boolean, onGoal: (Int) -> Unit, onGenre: (String) -> Unit, onBack: () -> Unit) = Column(Modifier.fillMaxSize()) {
    ScreenBar("Metas e conquistas", onBack)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        item { Character(goals, effects) }
        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.LocalFireDepartment, null, Modifier.size(44.dp), tint = if (goals.listenedToday) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text(if (goals.streak == 0) "Comece hoje" else streakText(goals.streak), style = MaterialTheme.typography.headlineSmall)
                        Note(
                            when {
                                goals.streak == 0 -> "Ouça uma música para iniciar a sequência."
                                goals.listenedToday -> "Hoje já conta."
                                else -> "Ouça uma música hoje para não perder a sequência."
                            } + if (goals.bestStreak > goals.streak) " Seu recorde é de ${streakText(goals.bestStreak)}." else "",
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
        goals.weekGenre?.let { genre ->
            item {
                Panel(Modifier.clickable(onClickLabel = "Ver as músicas do gênero") { onGenre(genre.name) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Artwork(genre.artworkPath, genre.name, Modifier.size(60.dp).clip(RoundedCornerShape(10.dp)), icon = Icons.Rounded.Category)
                        Column(Modifier.padding(start = 14.dp)) {
                            Note("Gênero da semana")
                            Text(genre.name, style = MaterialTheme.typography.titleLarge)
                            Note("${plays(genre.plays)} nos últimos 7 dias")
                        }
                    }
                }
            }
        }
        item {
            Text("Conquistas · ${goals.unlocked} de ${goals.achievements.size}", Modifier.padding(top = 18.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge)
        }
        goals.achievements.groupBy { it.group }.forEach { (name, list) ->
            item(name) {
                Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                    Note("${list.count { it.unlocked }} de ${list.size}")
                }
            }
            items(list) { AchievementRow(it) }
        }
    }
}

/** O personagem que evolui com as conquistas, e os estágios que ainda vêm. */
@Composable
private fun Character(goals: Goals, effects: Boolean) = Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(vertical = 18.dp)) {
    val stage = AVATAR_STAGES[goals.level]
    val next = AVATAR_STAGES.getOrNull(goals.level + 1)
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(goals.level, Modifier.size(190.dp), animated = effects)
        Note("Nível ${goals.level + 1} de ${AVATAR_STAGES.size}")
        Text(stage.name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        if (next == null) Text("Você completou as ${goals.achievements.size} conquistas!", Modifier.padding(top = 6.dp), color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        else {
            LinearProgressIndicator({ (goals.unlocked - stage.at) / (next.at - stage.at).toFloat() }, Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp))
            val left = next.at - goals.unlocked
            Text(
                if (left == 1) "Falta 1 conquista para virar ${next.name}." else "Faltam $left conquistas para virar ${next.name}.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
        }
    }
    LazyRow(
        Modifier.fillMaxWidth().padding(top = 16.dp), rememberLazyListState((goals.level - 1).coerceAtLeast(0)),
        contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(AVATAR_STAGES) { i, it ->
            val reached = i <= goals.level
            Column(
                Modifier.width(104.dp).clip(RoundedCornerShape(12.dp)).then(if (i == goals.level) Modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest) else Modifier).padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Avatar(i, Modifier.size(76.dp), if (reached) null else lerp(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant, 0.32f))
                Text(
                    it.name, Modifier.padding(top = 4.dp), minLines = 2, maxLines = 2, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelLarge,
                    color = if (reached) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(if (it.at == 0) "O começo" else if (it.at == 1) "1 conquista" else "${it.at} conquistas", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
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
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).then(modifier).padding(18.dp), content = content)

@Composable
private fun Note(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
