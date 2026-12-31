package com.adrielmusic.app.tv

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adrielmusic.app.R
import com.adrielmusic.app.data.LyricLine
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.ThemeMode
import com.adrielmusic.app.data.parseLrc
import com.adrielmusic.app.online.isOldTranslation
import com.adrielmusic.app.online.unpackVerses
import com.adrielmusic.app.playback.PlayerState
import com.adrielmusic.app.ui.AdrielMusicTheme
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.Equalizer
import com.adrielmusic.app.ui.MusicViewModel
import com.adrielmusic.app.ui.PlayerTheme
import com.adrielmusic.app.ui.Wordmark
import com.adrielmusic.app.ui.albumKeyOrTitle
import com.adrielmusic.app.ui.formatTime
import com.adrielmusic.app.ui.screens.Glow
import com.adrielmusic.app.ui.screens.rememberCurrentLine
import com.adrielmusic.app.ui.screens.rememberPosition

/** A tela da televisão: deitada, para ser lida do sofá. Quem comanda é o celular. */
@Composable
fun TvScreen(vm: MusicViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val library by vm.library.collectAsStateWithLifecycle()
    val state by vm.player.state.collectAsStateWithLifecycle()
    val song = state.songId?.let(library.byId::get)
    AdrielMusicTheme(ThemeMode.DARK, settings.accent) {
        PlayerTheme(song?.artworkPath) {
            BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                // Cada televisão informa uma densidade; medir pela altura deixa tudo do mesmo tamanho em qualquer uma.
                val density = Density(constraints.maxHeight / 540f, 1f)
                CompositionLocalProvider(LocalDensity provides density, LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                    Glow(animated = settings.visualEffects && state.isPlaying)
                    // Muitas televisões cortam as bordas da imagem.
                    Box(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 28.dp)) {
                        if (song == null) Idle() else NowPlaying(vm, song, state, library.byId, settings.translateLyrics, settings.visualEffects)
                    }
                }
            }
        }
    }
}

@Composable
private fun Idle() = Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
    Image(painterResource(R.drawable.logo_mark), null, Modifier.height(190.dp))
    Wordmark(48.sp, Modifier.padding(top = 14.dp), first = Color.White)
    Text("Escolha uma música no celular", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun NowPlaying(vm: MusicViewModel, song: Song, state: PlayerState, songs: Map<Long, Song>, translate: Boolean, effects: Boolean) {
    // Lida do banco: um ajuste de tempo ou uma tradução feitos no celular aparecem aqui na hora.
    val lyrics by remember(song.fileKey) { vm.savedLyrics(song) }.collectAsStateWithLifecycle(null)
    LaunchedEffect(song.id, song.title, song.artist) { vm.lyrics(song) }
    val found = lyrics
    LaunchedEffect(found?.text, translate) { if (translate && found != null && found.translation?.let(::isOldTranslation) != false) vm.translateLyrics(song, found, allowDownload = false) }
    val lines = remember(found?.synced) { parseLrc(found?.synced.orEmpty()) }
    val verses = remember(found?.translation, translate) { if (translate) unpackVerses(found?.translation.orEmpty()) else emptyMap() }
    val current = rememberCurrentLine(vm.player, state, lines, (found?.offsetMs ?: 0) - song.trimStartMs)
    val next = state.queue.drop(state.queuePosition + 1).mapNotNull { songs[it.songId] }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(44.dp)) {
        Column(Modifier.width(310.dp).fillMaxHeight()) {
            Wordmark(24.sp, first = Color.White)
            Spacer(Modifier.weight(1f))
            AnimatedContent(song, transitionSpec = { fadeIn() togetherWith fadeOut() }, contentKey = { it.id }, label = "capa") {
                Artwork(it.artworkPath, it.albumKeyOrTitle(), Modifier.size(264.dp), RoundedCornerShape(18.dp), iconSize = 90.dp)
            }
            Text(song.title, Modifier.padding(top = 14.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall)
            Text(song.displayArtist, Modifier.padding(top = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Progress(vm, song, state)
            Spacer(Modifier.weight(1f))
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            if (lines.isNotEmpty()) {
                TvLyrics(lines, current, verses, Modifier.weight(1f))
                if (next.isNotEmpty()) {
                    Label("A seguir")
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        next.take(3).forEach { NextSong(it, Modifier.weight(1f), 40) }
                        repeat(3 - next.take(3).size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            } else {
                Spacer(Modifier.height(8.dp))
                if (effects) Equalizer(state.isPlaying, Modifier.fillMaxWidth().height(70.dp), bars = 40)
                Spacer(Modifier.height(26.dp))
                Label(if (next.isEmpty()) "Última música da fila" else "A seguir")
                next.take(5).forEach { NextSong(it, Modifier.fillMaxWidth().padding(top = 12.dp), 50) }
            }
        }
    }
}

@Composable
private fun Progress(vm: MusicViewModel, song: Song, state: PlayerState) {
    val position = rememberPosition(vm.player, state)
    val duration = vm.player.durationMs.takeIf { it > 0 } ?: song.playMs
    LinearProgressIndicator(
        { if (duration > 0) (position / duration.toFloat()).coerceIn(0f, 1f) else 0f }, Modifier.fillMaxWidth().padding(top = 14.dp).height(5.dp),
        gapSize = 0.dp, drawStopIndicator = {},
    )
    Row(Modifier.fillMaxWidth().padding(top = 5.dp), Arrangement.SpaceBetween) {
        val style = MaterialTheme.typography.bodyMedium
        Text(formatTime(position), style = style)
        if (!state.isPlaying) Text("Pausada", style = style)
        Text(formatTime(duration), style = style)
    }
}

@Composable
private fun TvLyrics(lines: List<LyricLine>, current: Int, verses: Map<String, String>, modifier: Modifier) = BoxWithConstraints(modifier) {
    val list = rememberLazyListState()
    var placed by remember(lines) { mutableStateOf(false) }
    LaunchedEffect(lines, current) {
        val target = current.coerceAtLeast(0)
        if (placed) list.animateScrollToItem(target) else list.scrollToItem(target)
        placed = true
    }
    LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(top = maxHeight * 0.3f, bottom = maxHeight * 0.6f), userScrollEnabled = false) {
        itemsIndexed(lines) { i, line ->
            val on = i == current
            val color by animateColorAsState(
                if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = if (i < current) 0.3f else 0.6f), label = "cor do verso",
            )
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(line.text.ifEmpty { "♪" }, style = MaterialTheme.typography.headlineMedium.copy(fontSize = 31.sp, lineHeight = 37.sp), color = color)
                verses[line.text]?.let { Text(it, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp, lineHeight = 24.sp), color = color) }
            }
        }
    }
}

@Composable
private fun Label(text: String) = Text(text, Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Start)

@Composable
private fun NextSong(song: Song, modifier: Modifier, size: Int) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
    Artwork(song.artworkPath, song.albumKeyOrTitle(), Modifier.size(size.dp))
    Column(Modifier.padding(start = 10.dp)) {
        Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
        Text(song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
