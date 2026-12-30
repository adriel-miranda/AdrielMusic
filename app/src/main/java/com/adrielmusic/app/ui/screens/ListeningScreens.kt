package com.adrielmusic.app.ui.screens

import androidx.compose.material.icons.rounded.Share
import com.adrielmusic.app.data.ListeningPeriod
import com.adrielmusic.app.share.TopShare
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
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
import com.adrielmusic.app.data.ListeningHistory
import com.adrielmusic.app.data.Span
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.Brand
import com.adrielmusic.app.ui.Wordmark
import com.adrielmusic.app.ui.songCount
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
internal fun RankRow(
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
fun RetrospectiveScreen(number: Int, history: ListeningHistory, onClose: () -> Unit, onPlay: () -> Unit, onShare: (TopShare) -> Unit, onCreatePlaylist: () -> Unit) {
    val year = history[Span.YEAR, LocalDate.of(number, 1, 1)]
    val months = (1..12).map { LocalDate.of(number, it, 1) }.associateWith { history[Span.MONTH, it] }
    val share = { onShare(year.toShare("$number")) }
    val pages = buildList<@Composable () -> Unit> {
        add {
            Wordmark(30.sp, first = Color.White, second = SolidColor(Color.White))
            Big("Seu $number\nem música")
            Body("Deslize para ver o que marcou o seu ano.")
        }
        add {
            Body("Você ouviu")
            Big(minutes(year.minutes))
            Body("Foram ${songCount(year.songs.size)} diferentes, em ${days(year.days)} com música.")
        }
        year.songs.firstOrNull()?.let { top ->
            add {
                Body("A sua música do ano")
                Artwork(top.artworkPath, top.title, Modifier.padding(vertical = 20.dp).size(220.dp), RoundedCornerShape(18.dp), iconSize = 72.dp)
                Big(top.title)
                Body("${artistOrUnknown(top.artist)} · ouvida ${plays(top.plays)}")
            }
        }
        if (year.songs.size > 1) add {
            Title("Suas mais ouvidas")
            year.songs.take(5).forEachIndexed { i, s -> WhiteRank(i + 1, s.title, "${artistOrUnknown(s.artist)} · ${plays(s.plays)}", s.artworkPath) }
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
        year.genres.firstOrNull()?.let { top ->
            add {
                Body("O seu gênero do ano")
                Big(top.name)
                Body("${plays(top.plays)}, ${minutes(top.listenedMs / 60_000)}")
                Spacer(Modifier.height(24.dp))
                if (year.genres.size > 1) GenreShares(year.genres, Color.White, Color.White.copy(alpha = 0.22f), Color.White)
            }
        }
        add {
            Title("Mês a mês")
            year.best(Span.MONTH)?.let { (month, ms) -> Body("${capital(month.monthName)} foi o seu mês mais musical, com ${minutes(ms / 60_000)}.") }
            MonthBars(months)
            months.filterValues { it.plays > 0 }.forEach { (m, p) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(capital(m.monthName), Modifier.width(100.dp), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        p.songs.first().title, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                    )
                }
            }
        }
        add {
            Title("Seus recordes")
            year.best(null)?.let { (day, ms) -> Record("O dia mais musical", capital(day.label()), minutes(ms / 60_000)) }
            year.best(Span.WEEK)?.let { (week, ms) -> Record("A semana mais musical", weekRange(week, week), minutes(ms / 60_000)) }
            Record("A maior sequência", daysInRow(year.streak), "sempre com pelo menos uma música")
        }
        add {
            val part = DayPart.entries[year.byDayPart.indices.maxBy { year.byDayPart[it] }]
            Body("O seu horário da música")
            Big(part.label)
            Body("É ${part.hours} que você mais ouve.")
            Spacer(Modifier.height(24.dp))
            DayParts(year, Color.White, Color.White.copy(alpha = 0.22f), Color.White)
        }
        add {
            Big("Leve $number com você")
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
private fun Record(name: String, value: String, detail: String) = Column(
    Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.12f)).padding(18.dp),
) {
    val soft = Color.White.copy(alpha = 0.85f)
    Text(name, color = soft, style = MaterialTheme.typography.bodyMedium)
    Text(value, Modifier.padding(vertical = 2.dp), color = Color.White, style = MaterialTheme.typography.headlineSmall)
    Text(detail, color = soft, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun MonthBars(months: Map<LocalDate, ListeningPeriod>) {
    val max = months.values.maxOf { it.listenedMs }.coerceAtLeast(1)
    Row(Modifier.fillMaxWidth().padding(vertical = 20.dp).height(120.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
        months.forEach { (month, data) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.fillMaxWidth().height((data.listenedMs / max.toFloat() * 88).dp.coerceAtLeast(3.dp)).clip(RoundedCornerShape(4.dp))
                        .background(if (data.listenedMs == max) Color.White else Color.White.copy(alpha = 0.4f)),
                )
                Text(month.monthName.take(1).uppercase(), Modifier.padding(top = 4.dp), color = Color.White, fontSize = 11.sp)
            }
        }
    }
}
