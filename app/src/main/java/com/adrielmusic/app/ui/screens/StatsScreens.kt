package com.adrielmusic.app.ui.screens

import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import com.adrielmusic.app.data.TopGenre
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adrielmusic.app.data.ListeningHistory
import com.adrielmusic.app.data.ListeningPeriod
import com.adrielmusic.app.data.Span
import com.adrielmusic.app.data.TopSong
import com.adrielmusic.app.share.CardRow
import com.adrielmusic.app.share.TopShare
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.Brand
import com.adrielmusic.app.ui.EmptyState
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.songCount
import java.time.LocalDate

enum class StatsDetail { MINUTES, SONGS, ARTISTS, GENRES }

class StatsActions(
    val play: (List<TopSong>, Int) -> Unit, val openArtist: (String) -> Unit, val openGenre: (String) -> Unit, val share: (TopShare) -> Unit, val openRetrospective: (Int) -> Unit,
    /** Um período, ou um dos detalhes dele. */
    val open: (Span, LocalDate, StatsDetail?) -> Unit,
)

internal fun ListeningPeriod.toShare(name: String) = TopShare(
    name, minutes(minutes), songs.take(5).map { CardRow(it.title, "${artistOrUnknown(it.artist)} · ${plays(it.plays)}", it.artworkPath) },
    artists.take(5).map { CardRow(it.name, plays(it.plays), it.artworkPath) },
)

private val Span.label get() = when (this) { Span.WEEK -> "Semana"; Span.MONTH -> "Mês"; Span.YEAR -> "Ano" }

// ---- Aba e períodos -----------------------------------------------------------------------------

/** A aba Estatísticas: a semana, o mês e o ano atuais, com os anteriores logo abaixo. */
@Composable
fun StatsScreen(history: ListeningHistory?, actions: StatsActions) {
    var span by rememberSaveable { mutableStateOf(Span.WEEK) }
    val today = LocalDate.now()
    val start = span.start(today)
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Estatísticas musicais") { ShareButton(history, span, start, actions) }
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Span.entries.forEach { FilterChip(it == span, { span = it }, { Text(it.label) }) }
        }
        if (history == null) return
        val before = remember(history, span, start) { history.before(span, start) }
        // Cada período começa do alto da página.
        val list = rememberSaveable(span, saver = LazyListState.Saver) { LazyListState() }
        LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            item(span) { PeriodTitle(span, start, today) }
            period(history, span, start, today, actions)
            weeksOfMonth(history, span, start, today, actions)
            if (before.isNotEmpty()) {
                item {
                    val title = when (span) { Span.WEEK -> "Semanas anteriores"; Span.MONTH -> "Meses anteriores"; Span.YEAR -> "Anos anteriores" }
                    Heading(title)
                }
                items(before) { PastPeriod(span, it, today, history[span, it]) { actions.open(span, it, null) } }
            }
        }
    }
}

/** Uma semana, um mês ou um ano que já passou. */
@Composable
fun PeriodScreen(history: ListeningHistory, span: Span, start: LocalDate, actions: StatsActions, onBack: () -> Unit) = Column(Modifier.fillMaxSize()) {
    ScreenBar(span.title(start), onBack) { ShareButton(history, span, start, actions) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
        period(history, span, start, LocalDate.now(), actions)
        weeksOfMonth(history, span, start, LocalDate.now(), actions)
    }
}

/** O mês aberto semana a semana. A primeira e a última podem ter dias do mês vizinho. */
private fun LazyListScope.weeksOfMonth(history: ListeningHistory, span: Span, month: LocalDate, today: LocalDate, actions: StatsActions) {
    if (span != Span.MONTH || history[span, month].plays == 0) return
    val last = minOf(today, span.end(month))
    item { Heading("Semana a semana") }
    items(generateSequence(Span.WEEK.start(month)) { it.plusWeeks(1) }.takeWhile { it <= last }.toList()) {
        PastPeriod(Span.WEEK, it, today, history[Span.WEEK, it]) { actions.open(Span.WEEK, it, null) }
    }
}

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 22.dp, bottom = 6.dp), style = MaterialTheme.typography.headlineSmall)

@Composable
private fun ShareButton(history: ListeningHistory?, span: Span, start: LocalDate, actions: StatsActions) {
    val period = history?.get(span, start)?.takeIf { it.plays > 0 } ?: return
    IconButton({ actions.share(period.toShare(span.shareName(start))) }) { Icon(Icons.Rounded.Share, "Compartilhar") }
}

@Composable
private fun PeriodTitle(span: Span, start: LocalDate, today: LocalDate) = Column(Modifier.padding(top = 6.dp, bottom = 6.dp)) {
    var help by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(span.title(start, today), style = MaterialTheme.typography.headlineSmall)
        IconButton({ help = true }) {
            Icon(Icons.AutoMirrored.Rounded.HelpOutline, "Como a contagem funciona", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Text(span.dates(start, today), style = MaterialTheme.typography.bodyLarge)
    if (help) AlertDialog(
        { help = false }, title = { Text("Como a contagem funciona") }, confirmButton = { TextButton({ help = false }) { Text("Entendi") } },
        text = {
            Text(
                "Cada música conta depois de 30 segundos ouvidos, ou da metade, se ela tiver menos de 1 minuto. A semana vai de segunda a domingo.\n\n" +
                    "O histórico fica só no seu celular. Dá para apagá-lo em Configurações.",
            )
        },
    )
}

private fun LazyListScope.period(history: ListeningHistory, span: Span, start: LocalDate, today: LocalDate, actions: StatsActions) {
    val data = history[span, start]
    val some = data.plays > 0
    if (span == Span.YEAR && some) item { RetrospectiveCard(start.year, Modifier.padding(vertical = 6.dp)) { actions.openRetrospective(start.year) } }
    item {
        StatCard("Minutos ouvidos", if (some) ({ actions.open(span, start, StatsDetail.MINUTES) }) else null) {
            BigNumber(data.minutes)
            if (some) Soft("${plays(data.plays)} · ${songCount(data.songs.size)} · ${days(data.days)}")
            history.comparison(span, start, today)?.let { Soft(it) }
        }
    }
    item {
        StatCard("Artistas mais ouvidos", if (data.artists.isEmpty()) null else ({ actions.open(span, start, StatsDetail.ARTISTS) })) {
            if (data.artists.isEmpty()) Mystery(CircleShape, Brand.Magenta, Color(0xFF8A1AA6))
            else Covers(data.artists.take(4).map { it.name to it.artworkPath }, CircleShape, Icons.Rounded.Person, data.artists.map { it.name })
        }
    }
    item {
        val top = data.songs.firstOrNull()
        StatCard("Música mais ouvida", top?.let { { actions.play(data.songs, 0) } }, Icons.Rounded.PlayArrow, "Tocar", outlined = top == null) {
            Winner(
                top?.title ?: "Ouça suas músicas para saber qual é a sua favorita", top?.let { "${artistOrUnknown(it.artist)} · ${plays(it.plays)}" },
                top?.artworkPath, RoundedCornerShape(12.dp), Icons.Rounded.MusicNote, top != null,
            )
        }
    }
    item {
        StatCard("Músicas mais ouvidas", if (some) ({ actions.open(span, start, StatsDetail.SONGS) }) else null) {
            if (!some) Mystery(RoundedCornerShape(12.dp), Brand.Violet, Brand.Indigo)
            else Covers(data.songs.take(4).map { it.title to it.artworkPath }, RoundedCornerShape(10.dp), Icons.Rounded.MusicNote, data.songs.map { it.title })
        }
    }
    item {
        val top = data.artists.firstOrNull()
        StatCard("Artista mais ouvido", top?.let { { actions.openArtist(it.name) } }, outlined = top == null) {
            Winner(
                top?.name ?: "Ouça suas músicas para saber quem é o seu artista favorito", top?.let { "${plays(it.plays)} · ${minutes(it.listenedMs / 60_000)}" },
                top?.artworkPath, CircleShape, Icons.Rounded.Person, top != null,
            )
        }
    }
    item {
        val top = data.genres.firstOrNull()
        StatCard("Gênero mais ouvido", top?.let { { actions.open(span, start, StatsDetail.GENRES) } }, outlined = top == null) {
            if (top == null) {
                Text(
                    if (some) "As músicas deste período estão sem gênero. Escolha em Biblioteca, Gêneros." else "Ouça suas músicas para saber qual é o seu gênero favorito",
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 25.sp), color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(top.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall)
                Soft("${plays(top.plays)} · ${minutes(top.listenedMs / 60_000)}")
                Spacer(Modifier.height(10.dp))
                GenreShares(data.genres, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** Os gêneros mais ouvidos, com a fatia do tempo que cada um teve. */
@Composable
internal fun GenreShares(genres: List<TopGenre>, bar: Color, track: Color, text: Color) = Column {
    val total = genres.sumOf { it.listenedMs }.coerceAtLeast(1)
    genres.take(4).forEach { ShareRow(it.name, it.listenedMs / total.toFloat(), bar, track, text) }
}

@Composable
private fun StatCard(
    label: String, onClick: (() -> Unit)?, icon: ImageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight, action: String? = null,
    outlined: Boolean = false, content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(shape)
            .then(if (outlined) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape) else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh))
            .then(if (onClick != null) Modifier.clickable(onClickLabel = action, onClick = onClick) else Modifier).padding(16.dp),
    ) {
        Row(Modifier.padding(bottom = 8.dp).height(24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (onClick != null) Icon(icon, action, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

@Composable
private fun BigNumber(n: Long) {
    val text = number(n)
    val size = if (text.length > 5) 52.sp else 76.sp
    Text(text, maxLines = 1, softWrap = false, style = MaterialTheme.typography.headlineLarge.copy(fontSize = size, lineHeight = size * 1.15f, letterSpacing = (-2).sp))
}

@Composable
private fun Soft(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** O lugar das capas enquanto não há nada para mostrar. */
@Composable
private fun Mystery(shape: Shape, center: Color, edge: Color) = Box(
    Modifier.size(84.dp).clip(shape).background(Brush.radialGradient(listOf(center, edge))), contentAlignment = Alignment.Center,
) { Text("?", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.headlineLarge.copy(fontSize = 44.sp)) }

@Composable
private fun Covers(items: List<Pair<String, String?>>, shape: Shape, icon: ImageVector, names: List<String>) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items.forEach { (name, art) -> Artwork(art, name, Modifier.size(64.dp), shape, icon) }
    }
    val more = names.size - 2
    Text(
        names.take(2).joinToString(", ") + if (more > 0) " e mais ${number(more.toLong())}" else "", Modifier.padding(top = 12.dp),
        maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun Winner(name: String, detail: String?, art: String?, shape: Shape, icon: ImageVector, known: Boolean) {
    val soft = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        name, maxLines = 3, overflow = TextOverflow.Ellipsis, color = if (known) MaterialTheme.colorScheme.onSurface else soft,
        style = if (known) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 25.sp),
    )
    if (detail != null) Soft(detail)
    val size = Modifier.padding(top = 14.dp).size(176.dp)
    if (known) Artwork(art, name, size, shape, icon, 60.dp)
    else Box(size.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) { Icon(icon, null, Modifier.size(60.dp), tint = soft) }
}

/** Mostra a música que se destacou ou, se nenhuma se repetiu, o artista. */
@Composable
private fun PastPeriod(span: Span, start: LocalDate, today: LocalDate, data: ListeningPeriod, onClick: () -> Unit) {
    val some = data.plays > 0
    val song = data.songs.firstOrNull()
    val artist = data.artists.firstOrNull()?.takeIf { song?.plays == 1 && it.plays > 1 }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (some) Modifier.clickable(onClick = onClick) else Modifier.alpha(0.55f)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val size = Modifier.size(56.dp)
        when {
            artist != null -> Artwork(artist.artworkPath, artist.name, size, CircleShape, Icons.Rounded.Person)
            song != null -> Artwork(song.artworkPath, song.title, size)
            else -> Box(size.clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest), contentAlignment = Alignment.Center) { Icon(Icons.Rounded.MusicNote, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(span.dates(start, today), style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp))
            if (some) {
                Text(artist?.name ?: song!!.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Soft((if (artist != null) "Artista mais ouvido" else plays(song!!.plays)) + " · ${minutes(data.minutes)}")
            } else {
                Soft("Nenhuma música " + when (span) { Span.WEEK -> "nesta semana"; Span.MONTH -> "neste mês"; Span.YEAR -> "neste ano" })
            }
        }
        if (some) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** O resumo da semana no início, que leva à aba. */
@Composable
fun WeekCard(history: ListeningHistory, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val week = history[Span.WEEK, Span.WEEK.start(LocalDate.now())]
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.BarChart, null, Modifier.size(30.dp), tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text("Sua semana em música", style = MaterialTheme.typography.titleMedium)
            Text(
                week.songs.firstOrNull()?.let { "${minutes(week.minutes)} · ${it.title}" } ?: "Ouça uma música para começar a semana.",
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---- Detalhes -----------------------------------------------------------------------------------

@Composable
fun StatsDetailScreen(history: ListeningHistory, span: Span, start: LocalDate, detail: StatsDetail, actions: StatsActions, onBack: () -> Unit) {
    val data = history[span, start]
    val dates = span.dates(start)
    Column(Modifier.fillMaxSize()) {
        ScreenBar(when (detail) { StatsDetail.MINUTES -> "Minutos ouvidos"; StatsDetail.SONGS -> "Mais ouvidas"; StatsDetail.ARTISTS -> "Artistas mais ouvidos"; StatsDetail.GENRES -> "Gêneros mais ouvidos" }, onBack) {
            ShareButton(history, span, start, actions)
        }
        if (data.plays == 0) {
            EmptyState(
                Icons.Rounded.BarChart, "Sua história começa agora",
                "Ouça suas músicas: a partir de 30 segundos, cada uma entra na contagem da semana, do mês e do ano.",
            )
            return
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            when (detail) {
                StatsDetail.MINUTES -> item { MinutesDetail(history, span, start, data) }
                StatsDetail.SONGS -> {
                    item {
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(dates, style = MaterialTheme.typography.titleLarge)
                                Soft("${minutes(data.minutes)} · ${songCount(data.songs.size)} em ${days(data.days)}")
                            }
                            FilledIconButton({ actions.play(data.songs, 0) }) { Icon(Icons.Rounded.PlayArrow, "Tocar as mais ouvidas") }
                        }
                    }
                    itemsIndexed(data.songs.take(50)) { i, song ->
                        RankRow(i + 1, song.title, "${artistOrUnknown(song.artist)} · ${plays(song.plays)}", song.artworkPath) { actions.play(data.songs, i) }
                    }
                }
                StatsDetail.ARTISTS -> {
                    item { Text(dates, Modifier.padding(start = 20.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge) }
                    itemsIndexed(data.artists.take(50)) { i, artist ->
                        RankRow(i + 1, artist.name, "${plays(artist.plays)} · ${minutes(artist.listenedMs / 60_000)}", artist.artworkPath, isArtist = true) { actions.openArtist(artist.name) }
                    }
                }
                StatsDetail.GENRES -> {
                    item { Text(dates, Modifier.padding(start = 20.dp, bottom = 6.dp), style = MaterialTheme.typography.titleLarge) }
                    itemsIndexed(data.genres) { i, genre ->
                        RankRow(i + 1, genre.name, "${plays(genre.plays)} · ${minutes(genre.listenedMs / 60_000)}", genre.artworkPath) { actions.openGenre(genre.name) }
                    }
                    val others = data.plays - data.genres.sumOf { it.plays }
                    if (others > 0) item { Text("Sem gênero ou fora da biblioteca: ${plays(others)}.", Modifier.padding(20.dp, 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    }
}

@Composable
private fun MinutesDetail(history: ListeningHistory, span: Span, start: LocalDate, data: ListeningPeriod) = Column(Modifier.padding(horizontal = 20.dp)) {
    Text(span.dates(start), style = MaterialTheme.typography.titleLarge)
    BigNumber(data.minutes)
    history.comparison(span, start)?.let { Soft(it) }
    BarChart(bars(span, start, data))
    Fact("Músicas tocadas", plays(data.plays))
    Fact("Músicas diferentes", number(data.songs.size.toLong()))
    Fact("Artistas diferentes", number(data.artists.size.toLong()))
    Fact("Dias com música", days(data.days))
    Fact("Média por dia com música", minutes(data.minutes / data.days))
    data.best(null)?.let { (day, ms) -> Fact("Dia com mais música", "${day.label()} · ${number(ms / 60_000)} min") }
    if (span == Span.YEAR) data.best(Span.WEEK)?.let { (week, ms) -> Fact("Semana com mais música", "${weekRange(week, start)} · ${number(ms / 60_000)} min") }
    if (span == Span.YEAR) data.best(Span.MONTH)?.let { (month, ms) -> Fact("Mês com mais música", "${month.monthName} · ${number(ms / 60_000)} min") }
    Fact("Maior sequência", daysInRow(data.streak))
    Text("Quando você mais ouve", Modifier.padding(top = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)
    DayParts(data, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.surfaceContainerHighest, MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun Fact(name: String, value: String) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    Text(name, Modifier.weight(1f, fill = false).widthIn(max = 210.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, Modifier.weight(1f), textAlign = TextAlign.End, style = MaterialTheme.typography.titleMedium)
}

/** Uma linha para cada parte do dia, com a fatia do tempo que ela teve. */
@Composable
internal fun DayParts(data: ListeningPeriod, bar: Color, track: Color, text: Color) = Column {
    val total = data.byDayPart.sum().coerceAtLeast(1)
    DayPart.entries.forEach { part ->
        ShareRow(part.label, data.byDayPart[part.ordinal] / total.toFloat(), bar, track, text)
    }
}

@Composable
private fun ShareRow(name: String, share: Float, bar: Color, track: Color, text: Color) =
    Row(Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(98.dp).padding(end = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, color = text, style = MaterialTheme.typography.bodyMedium)
        Box(Modifier.weight(1f).height(10.dp).clip(CircleShape).background(track)) {
            if (share > 0) Box(Modifier.fillMaxHeight().fillMaxWidth(share.coerceAtLeast(0.03f)).clip(CircleShape).background(bar))
        }
        Text("${Math.round(share * 100)}%", Modifier.width(52.dp), textAlign = TextAlign.End, color = text, style = MaterialTheme.typography.titleMedium)
    }

private class Bar(val mark: String, val name: String, val ms: Long)

private fun bars(span: Span, start: LocalDate, data: ListeningPeriod): List<Bar> = when (span) {
    Span.YEAR -> {
        val months = data.byDay.entries.groupingBy { it.key.monthValue }.fold(0L) { sum, day -> sum + day.value }
        monthNames.mapIndexed { i, name -> Bar(name.take(1).uppercase(), capital(name), months[i + 1] ?: 0) }
    }
    else -> generateSequence(start) { it.plusDays(1) }.takeWhile { it <= span.end(start) }.map {
        val mark = if (span == Span.WEEK) it.dayName.take(3) else if (it.dayOfMonth % 7 == 1) "${it.dayOfMonth}" else ""
        Bar(mark, capital(it.label()), data.byDay[it] ?: 0)
    }.toList()
}

/** Toque em uma barra para ver o dia ou o mês dela. Começa na maior. */
@Composable
private fun BarChart(bars: List<Bar>) {
    val most = bars.maxOf { it.ms }.coerceAtLeast(1)
    var chosen by rememberSaveable { mutableStateOf(bars.indexOfFirst { it.ms == most }.coerceAtLeast(0)) }
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 20.dp, bottom = 14.dp)) {
        Text("${bars[chosen].name} · ${minutes(bars[chosen].ms / 60_000)}", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp).height(140.dp)) {
            bars.forEachIndexed { i, bar ->
                Box(
                    Modifier.weight(1f).fillMaxHeight().clickable(remember { MutableInteractionSource() }, null) { chosen = i }.semantics {
                        contentDescription = "${bar.name}: ${minutes(bar.ms / 60_000)}"; selected = i == chosen
                    }.padding(horizontal = if (bars.size > 12) 1.dp else 4.dp),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    if (bar.ms > 0) Box(
                        Modifier.fillMaxWidth().fillMaxHeight((bar.ms / most.toFloat()).coerceAtLeast(0.025f)).clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                            .background(if (i == chosen) scheme.primary else scheme.primary.copy(alpha = 0.45f)),
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(scheme.outlineVariant))
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            // No mês, cada número ocupa os sete dias que começam nele.
            val step = if (bars.size > 12) 7 else 1
            bars.indices.step(step).forEach { i ->
                Text(
                    bars[i].mark, Modifier.weight(minOf(step, bars.size - i).toFloat()), maxLines = 1, softWrap = false, color = scheme.onSurfaceVariant,
                    textAlign = if (step == 1) TextAlign.Center else TextAlign.Start, style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
