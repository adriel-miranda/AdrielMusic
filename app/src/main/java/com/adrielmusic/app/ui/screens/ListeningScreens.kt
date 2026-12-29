package com.adrielmusic.app.ui.screens

import androidx.compose.material.icons.rounded.Share
import com.adrielmusic.app.data.ListeningPeriod
import com.adrielmusic.app.share.CardRow
import com.adrielmusic.app.share.TopShare
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.adrielmusic.app.data.ListeningYear
import com.adrielmusic.app.data.TopSong
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.Brand
import com.adrielmusic.app.ui.EmptyState
import com.adrielmusic.app.ui.ScreenBar
import com.adrielmusic.app.ui.Wordmark
import com.adrielmusic.app.ui.songCount
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

private val brazil = Locale("pt", "BR")
private val monthNames = listOf(
    "janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
)

fun YearMonth.label() = monthNames[monthValue - 1]
fun plays(n: Int) = if (n == 1) "1 vez" else "${number(n.toLong())} vezes"
private fun minutes(n: Long) = if (n == 1L) "1 minuto" else "${number(n)} minutos"
private fun number(n: Long): String = NumberFormat.getIntegerInstance(brazil).format(n)
private fun capital(s: String) = s.replaceFirstChar { it.titlecase(brazil) }

private fun ListeningPeriod.toShare(name: String) = TopShare(
    name, minutes(minutes), songs.take(5).map { CardRow(it.title, "${it.artist.ifBlank { "Artista desconhecido" }} · ${plays(it.plays)}", it.artworkPath) },
    artists.take(5).map { CardRow(it.name, plays(it.plays), it.artworkPath) },
)

// ---- Mais ouvidas -------------------------------------------------------------------------------

/** As mais ouvidas de cada mês e a entrada para a retrospectiva de cada ano. */
@Composable
fun TopSongsScreen(
    years: List<ListeningYear>, onBack: () -> Unit, onPlay: (List<TopSong>, Int) -> Unit, onShare: (TopShare) -> Unit, onYear: (Int) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        ScreenBar("Mais ouvidas", onBack)
        val months = years.flatMap { it.months.entries }
        if (months.isEmpty()) {
            EmptyState(
                Icons.Rounded.BarChart, "Sua história começa agora",
                "Ouça suas músicas: a partir de 30 segundos, cada uma entra na contagem do mês e na retrospectiva do ano.",
            )
            return
        }
        var chosen by rememberSaveable { mutableStateOf<String?>(null) }
        val (month, period) = months.firstOrNull { it.key.toString() == chosen } ?: months.first()
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            months.forEach { (m, _) ->
                val year = if (m.year == LocalDate.now().year) "" else " ${m.year}"
                FilterChip(m == month, { chosen = m.toString() }, { Text(capital(m.label()) + year) })
            }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(minutes(period.minutes), style = MaterialTheme.typography.headlineSmall)
                        Text(
                            "${songCount(period.songs.size)} em ${if (period.days == 1) "1 dia" else "${period.days} dias"}",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton({ onShare(period.toShare("${month.label()} de ${month.year}")) }) { Icon(Icons.Rounded.Share, "Compartilhar as mais ouvidas de ${month.label()}") }
                    FilledIconButton({ onPlay(period.songs, 0) }) { Icon(Icons.Rounded.PlayArrow, "Tocar as mais ouvidas de ${month.label()}") }
                }
            }
            itemsIndexed(period.songs.take(50)) { i, song ->
                RankRow(i + 1, song.title, "${song.artist.ifBlank { "Artista desconhecido" }} · ${plays(song.plays)}", song.artworkPath) { onPlay(period.songs, i) }
            }
            if (period.artists.isNotEmpty()) {
                item { Heading("Artistas mais ouvidos") }
                itemsIndexed(period.artists.take(5)) { i, artist -> RankRow(i + 1, artist.name, plays(artist.plays), artist.artworkPath, isArtist = true) }
            }
            item { Heading("Retrospectiva") }
            itemsIndexed(years) { _, y ->
                RetrospectiveCard(y.year, Modifier.padding(horizontal = 20.dp, vertical = 5.dp)) { onYear(y.year) }
            }
        }
    }
}

@Composable
private fun Heading(text: String) =
    Text(text, Modifier.padding(start = 20.dp, top = 22.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge)

@Composable
private fun RankRow(
    position: Int, title: String, detail: String, art: String?, isArtist: Boolean = false,
    primary: Color = MaterialTheme.colorScheme.onSurface, secondary: Color = MaterialTheme.colorScheme.onSurfaceVariant, onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(horizontal = 20.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("$position", Modifier.width(34.dp), style = MaterialTheme.typography.titleLarge, color = primary)
        if (isArtist) Artwork(art, title, Modifier.size(48.dp), CircleShape, Icons.Rounded.Person) else Artwork(art, title, Modifier.size(48.dp))
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, color = primary)
            Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = secondary)
        }
    }
}

@Composable
fun RetrospectiveCard(year: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(Brand.Indigo, Brand.Violet, Color(0xFFB01FD6))))
            .clickable(onClick = onClick).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("Retrospectiva $year", color = Color.White, style = MaterialTheme.typography.titleLarge)
            val now = LocalDate.now()
            Text(
                if (year == now.year && now.monthValue < 12) "Seu ano em música, até agora" else "Seu ano em música",
                color = Color.White, style = MaterialTheme.typography.bodyMedium,
            )
        }
        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(30.dp), tint = Color.White)
    }
}

// ---- Retrospectiva ------------------------------------------------------------------------------

/** O ano contado em páginas: deslize ou toque nas laterais para avançar e voltar. */
@Composable
fun RetrospectiveScreen(data: ListeningYear, onClose: () -> Unit, onPlay: () -> Unit, onShare: (TopShare) -> Unit, onCreatePlaylist: () -> Unit) {
    val year = data.total
    val share = { onShare(year.toShare("${data.year}")) }
    val pages = buildList<@Composable () -> Unit> {
        add {
            Wordmark(30.sp, first = Color.White, second = SolidColor(Color.White))
            Big("Seu ${data.year}\nem música")
            Body("Deslize para ver o que marcou o seu ano.")
        }
        add {
            Body("Você ouviu")
            Big(minutes(year.minutes))
            Body("Foram ${songCount(year.songs.size)} diferentes, em ${if (year.days == 1) "1 dia" else "${year.days} dias"} com música.")
        }
        year.songs.firstOrNull()?.let { top ->
            add {
                Body("A sua música do ano")
                Artwork(top.artworkPath, top.title, Modifier.padding(vertical = 20.dp).size(220.dp), RoundedCornerShape(18.dp), iconSize = 72.dp)
                Big(top.title)
                Body("${top.artist.ifBlank { "Artista desconhecido" }} · ouvida ${plays(top.plays)}")
            }
        }
        if (year.songs.size > 1) add {
            Title("Suas mais ouvidas")
            year.songs.take(5).forEachIndexed { i, s -> WhiteRank(i + 1, s.title, "${s.artist.ifBlank { "Artista desconhecido" }} · ${plays(s.plays)}", s.artworkPath) }
        }
        year.artists.firstOrNull()?.let { top ->
            add {
                Body("Quem mais tocou para você")
                Artwork(top.artworkPath, top.name, Modifier.padding(vertical = 18.dp).size(150.dp), CircleShape, Icons.Rounded.Person, 60.dp)
                Big(top.name)
                Body("${plays(top.plays)}, ${minutes(top.listenedMs / 60_000)}")
                year.artists.drop(1).take(3).forEachIndexed { i, a -> WhiteRank(i + 2, a.name, plays(a.plays), a.artworkPath, isArtist = true) }
            }
        }
        add {
            Title("Mês a mês")
            data.bestMonth?.let { Body("${capital(it.label())} foi o seu mês mais musical.") }
            MonthBars(data)
            data.months.entries.sortedBy { it.key }.forEach { (m, p) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Text(capital(m.label()), Modifier.width(100.dp), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        p.songs.first().title, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                    )
                }
            }
        }
        add {
            Big("Leve ${data.year} com você")
            Body("Suas músicas mais ouvidas do ano, prontas para tocar de novo.")
            Spacer(Modifier.height(26.dp))
            Button(onPlay, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(Color.White, Color(0xFF2A0A5E))) { Text("Tocar as mais ouvidas") }
            OutlinedButton(
                onCreatePlaylist, Modifier.fillMaxWidth().padding(top = 8.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
            ) { Text("Criar uma playlist com elas") }
            OutlinedButton(
                share, Modifier.fillMaxWidth().padding(top = 8.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.7f)),
            ) { Text("Compartilhar") }
        }
    }
    val pager = rememberPagerState { pages.size }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF3A12B8), Color(0xFF6A14C9), Color(0xFF2A0A5E)))).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                pages.indices.forEach {
                    Box(Modifier.weight(1f).height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = if (it <= pager.currentPage) 1f else 0.3f)))
                }
            }
            IconButton(share) { Icon(Icons.Rounded.Share, "Compartilhar retrospectiva", tint = Color.White) }
            IconButton(onClose) { Icon(Icons.Rounded.Close, "Fechar retrospectiva", tint = Color.White) }
        }
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            // Toque à esquerda volta e no resto avança. Os botões, por dentro, recebem o toque primeiro.
            val taps = Modifier.pointerInput(page, pages.size) {
                detectTapGestures { at ->
                    val to = if (at.x < size.width / 3f) page - 1 else page + 1
                    if (to in pages.indices) scope.launch { pager.animateScrollToPage(to) }
                }
            }
            Box(Modifier.fillMaxSize().then(taps)) {
                Column(
                    Modifier.align(Alignment.Center).widthIn(max = 460.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) { pages[page]() }
            }
        }
    }
}

@Composable
private fun Big(text: String) = Text(
    text, Modifier.padding(vertical = 10.dp), color = Color.White, textAlign = TextAlign.Center, maxLines = 4, overflow = TextOverflow.Ellipsis,
    style = MaterialTheme.typography.headlineLarge.merge(TextStyle(fontSize = 34.sp, lineHeight = 40.sp)),
)

@Composable
private fun Title(text: String) = Text(
    text, Modifier.padding(bottom = 12.dp), color = Color.White, textAlign = TextAlign.Center, style = MaterialTheme.typography.headlineLarge,
)

@Composable
private fun Body(text: String) =
    Text(text, color = Color.White.copy(alpha = 0.9f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)

@Composable
private fun WhiteRank(position: Int, title: String, detail: String, art: String?, isArtist: Boolean = false) =
    RankRow(position, title, detail, art, isArtist, Color.White, Color.White.copy(alpha = 0.8f))

@Composable
private fun MonthBars(data: ListeningYear) {
    val max = data.months.values.maxOf { it.listenedMs }.coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().padding(vertical = 20.dp).height(120.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        (1..12).forEach { m ->
            val month = YearMonth.of(data.year, m)
            val part = (data.months[month]?.listenedMs ?: 0) / max.toFloat()
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.fillMaxWidth().height((part * 88).dp.coerceAtLeast(3.dp)).clip(RoundedCornerShape(4.dp))
                        .background(if (month == data.bestMonth) Color.White else Color.White.copy(alpha = 0.4f)),
                )
                Text(monthNames[m - 1].take(1).uppercase(), Modifier.padding(top = 4.dp), color = Color.White, fontSize = 11.sp)
            }
        }
    }
}
