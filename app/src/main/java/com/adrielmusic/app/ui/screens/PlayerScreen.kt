package com.adrielmusic.app.ui.screens

import androidx.compose.ui.semantics.Role
import com.adrielmusic.app.share.LyricsShare
import androidx.compose.material.icons.rounded.Share
import com.adrielmusic.app.online.LyricsTranslation
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import com.adrielmusic.app.data.Lyrics
import com.adrielmusic.app.data.Song
import com.adrielmusic.app.data.parseLrc
import com.adrielmusic.app.playback.Karaoke
import com.adrielmusic.app.playback.PlayerConnection
import com.adrielmusic.app.playback.PlayerState
import com.adrielmusic.app.playback.TimingState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.VideoLink
import com.adrielmusic.app.ui.Equalizer
import com.adrielmusic.app.ui.Brand
import com.adrielmusic.app.ui.LocalPlayerColors
import com.adrielmusic.app.ui.readableOn
import com.adrielmusic.app.ui.albumKeyOrTitle
import com.adrielmusic.app.ui.formatTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import kotlin.math.roundToInt

/** Posição atual, lida só enquanto a tela está visível. */
@Composable
internal fun rememberPosition(player: PlayerConnection, state: PlayerState): Long {
    var position by remember { mutableLongStateOf(player.positionMs) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(state, owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                position = player.positionMs
                delay(if (state.isPlaying) 250 else 1000)
            }
        }
    }
    return position
}

// ---- Barra acima da navegação -------------------------------------------------------------------

@Composable
fun MiniPlayer(song: Song, state: PlayerState, player: PlayerConnection, onOpen: () -> Unit) {
    val position = rememberPosition(player, state)
    val duration = player.durationMs.takeIf { it > 0 } ?: song.playMs
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest, shape = RoundedCornerShape(14.dp),
    ) {
        Column(
            Modifier.clickable(onClickLabel = "Abrir player", onClick = onOpen).pointerInput(Unit) {
                detectVerticalDragGestures { _, dy -> if (dy < -12) onOpen() }
            },
        ) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(song.artworkPath, song.albumKeyOrTitle(), Modifier.size(44.dp))
                Column(Modifier.weight(1f).swipeToSkip(player).padding(start = 12.dp, end = 4.dp)) {
                    Text(song.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                    Text(
                        song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(player::previous) { Icon(Icons.Rounded.SkipPrevious, "Anterior", Modifier.size(28.dp)) }
                IconButton(player::togglePlay) {
                    Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pausar" else "Tocar", Modifier.size(30.dp))
                }
                IconButton(player::next) { Icon(Icons.Rounded.SkipNext, "Próxima", Modifier.size(28.dp)) }
            }
            LinearProgressIndicator(
                { if (duration > 0) (position / duration.toFloat()).coerceIn(0f, 1f) else 0f },
                Modifier.fillMaxWidth().height(2.dp), trackColor = Color.Transparent, gapSize = 0.dp, drawStopIndicator = {},
            )
        }
    }
}

// ---- Tela de reprodução -------------------------------------------------------------------------

@Composable
fun PlayerScreen(
    song: Song, songsById: Map<Long, Song>, state: PlayerState, player: PlayerConnection, effects: Boolean,
    onClose: () -> Unit, onArtist: (Song) -> Unit, onFavorite: (Song) -> Unit, onAddToPlaylist: (Song) -> Unit, onMenu: (Song) -> Unit,
    findLyrics: suspend (Song) -> Result<Lyrics?>, onLyricsOffset: (Song, Long) -> Unit, liveLyrics: Boolean,
    translate: Boolean, onTranslate: (Boolean) -> Unit, translateLyrics: suspend (Song, Lyrics, Boolean) -> LyricsTranslation, onShare: (Song) -> Unit,
    onShareLyrics: (LyricsShare) -> Unit, karaoke: Karaoke, say: (String) -> Unit, links: PlayerLinks,
) {
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    // Com outro título ou artista, a letra é outra.
    var lyrics by remember(song.id, song.title, song.artist) { mutableStateOf<Result<Lyrics?>?>(null) }
    var translation by remember(song.id, song.title, song.artist) { mutableStateOf<LyricsTranslation?>(null) }
    var lyricsAttempt by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val wantLyrics = liveLyrics || showLyrics
    LaunchedEffect(song.id, song.title, song.artist, wantLyrics, lyricsAttempt) {
        if (wantLyrics && lyrics?.isSuccess != true) { lyrics = null; lyrics = findLyrics(song) }
    }
    // Letra sem tempos: o celular ouve a música e encontra os versos.
    val timing = links.timing?.states?.collectAsStateWithLifecycle()?.value?.get(song.fileKey)
    val waiting = lyrics?.getOrNull()
    LaunchedEffect(song.fileKey, waiting?.text, waiting?.synced) { if (waiting != null) links.timing?.start(song, waiting, allowDownload = false) }
    LaunchedEffect(timing) { if (timing == TimingState.Done && lyrics?.getOrNull()?.synced.isNullOrEmpty()) findLyrics(song).let { if (it.isSuccess) lyrics = it } }
    // Sem letra: o app continua procurando ou escreve uma, e ela aparece sozinha.
    val finder = links.lyricsFinder
    val missing = lyrics?.let { it.isSuccess && it.getOrNull() == null } == true
    val work = finder?.state?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(song.fileKey, missing) { if (missing) finder?.want(song) }
    LaunchedEffect(finder, song.id, song.title, song.artist) { finder?.changed?.collect { if (it == song.fileKey) findLyrics(song).let { new -> if (new.isSuccess) { translation = null; lyrics = new } } } }
    val ai = if (missing && work != null) writerText(song, work) else null
    val synced = lyrics?.getOrNull()?.synced
    val lines = remember(synced) { parseLrc(synced.orEmpty()) }
    // Em uma música cortada, a posição do player começa no corte; os versos contam desde o início do arquivo.
    val shift = (lyrics?.getOrNull()?.offsetMs ?: 0) - song.trimStartMs
    val currentLine = rememberCurrentLine(player, state, lines, shift)
    // Só o toque em "Baixar" permite usar a internet para o tradutor, e só para esta música.
    var download by remember(song.id) { mutableIntStateOf(0) }
    val found = lyrics?.getOrNull()
    LaunchedEffect(found?.fileKey, found?.text, translate, download) {
        if (!translate || found == null || translation is LyricsTranslation.Ready) return@LaunchedEffect
        translation = LyricsTranslation.Working(download > 0)
        translation = translateLyrics(song, found, download > 0)
    }
    val verses = if (translate) (translation as? LyricsTranslation.Ready)?.verses.orEmpty() else emptyMap()
    val strip = liveLyrics && lines.isNotEmpty()
    val close by rememberUpdatedState(onClose)
    val scroll = rememberScrollState()
    // Com a página no começo, puxar para baixo fecha o player.
    val density = LocalDensity.current
    val pull = remember(density) {
        object : NestedScrollConnection {
            private var pulled = 0f
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) {
                    if (consumed.y != 0f || available.y < 0) pulled = 0f else pulled += available.y
                    if (pulled > with(density) { 90.dp.toPx() }) { pulled = Float.NEGATIVE_INFINITY; close() }
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity { pulled = 0f; return Velocity.Zero }
        }
    }
    @Composable fun Cards(visible: Boolean) = Column(Modifier.widthIn(max = 520.dp).padding(horizontal = 16.dp).padding(top = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LyricsCard(lyrics, wantLyrics, lines, currentLine, verses, ai) { showLyrics = true }
        SongCards(song, links, visible)
    }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Glow(animated = effects && state.isPlaying)
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().nestedScroll(pull)) {
            val scrolled by remember { derivedStateOf { scroll.value > 0 } }
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).fillMaxHeight().padding(28.dp), contentAlignment = Alignment.Center) { Cover(song, state, player) }
                    Column(Modifier.weight(1.2f).fillMaxHeight().verticalScroll(scroll).padding(end = 28.dp)) {
                        Header(song, onClose, onMenu)
                        if (strip) LyricsStrip(lines, currentLine, verses) { showLyrics = true }
                        SongTitle(song, onArtist, onFavorite, onAddToPlaylist, say)
                        Controls(song, state, player)
                        Extras(song, links.onTv, onShare) { showQueue = true }
                        Cards(scrolled)
                    }
                }
            } else {
                // Os controles cabem na primeira tela, com a ponta da letra aparecendo embaixo.
                val page = maxHeight - 56.dp
                val artMax = (page - 344.dp - (if (strip) 60.dp else 0.dp) - (if (effects) 38.dp else 0.dp)).coerceIn(140.dp, 420.dp)
                var titleEnd by remember { mutableIntStateOf(Int.MAX_VALUE) }
                Column(Modifier.fillMaxSize().verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.fillMaxWidth().heightIn(min = page), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                        Header(song, onClose, onMenu)
                        Box(Modifier.padding(horizontal = 24.dp).widthIn(max = artMax)) { Cover(song, state, player) }
                        if (effects) Equalizer(state.isPlaying, Modifier.padding(horizontal = 24.dp).widthIn(max = 472.dp).fillMaxWidth().height(30.dp), bars = 32, alpha = 0.85f)
                        if (strip) LyricsStrip(lines, currentLine, verses, Modifier.widthIn(max = 520.dp).padding(horizontal = 24.dp)) { showLyrics = true }
                        Column(Modifier.widthIn(max = 520.dp).padding(horizontal = 24.dp).onPlaced { titleEnd = (it.positionInParent().y + it.size.height / 6f).toInt() }) {
                            SongTitle(song, onArtist, onFavorite, onAddToPlaylist, say)
                            Controls(song, state, player)
                            Extras(song, links.onTv, onShare) { showQueue = true }
                        }
                    }
                    Cards(scrolled)
                }
                val pinned by remember { derivedStateOf { scroll.value > titleEnd } }
                AnimatedVisibility(pinned, enter = fadeIn(), exit = fadeOut()) { PinnedBar(song, state, player, onFavorite) }
            }
        }
    }
    AnimatedVisibility(showQueue, enter = slideInVertically { it / 3 } + fadeIn(), exit = slideOutVertically { it / 3 } + fadeOut()) {
        BackHandler { showQueue = false }
        QueueScreen(songsById, state, player) { showQueue = false }
    }
    AnimatedVisibility(showLyrics, enter = slideInVertically { it / 3 } + fadeIn(), exit = slideOutVertically { it / 3 } + fadeOut()) {
        BackHandler { showLyrics = false }
        LyricsScreen(
            song, lyrics, lines, currentLine, shift, state, player, translate, if (translate) translation else null, onTranslate, { download++ },
            timing, { waiting?.let { links.timing?.start(song, it, allowDownload = true) } }, { links.timing?.cancel(song.fileKey) }, karaoke, say, ai = ai,
            onOffset = { ms -> lyrics = lyrics?.map { it?.copy(offsetMs = ms) }; onLyricsOffset(song, ms) },
            onWrite = { text ->
                scope.launch {
                    val new = links.writeLyrics(song, text)
                    if (new == null) return@launch say("Não encontrei versos nesse texto.")
                    links.timing?.forget(song.fileKey)
                    if (new.translation == null) translation = null
                    lyrics = Result.success(new)
                }
            },
            onDelete = { scope.launch { links.timing?.forget(song.fileKey); links.deleteLyrics(song); translation = null; lyrics = null; lyricsAttempt++ } },
            onRetry = { lyricsAttempt++ }, onShare = onShareLyrics, onClose = { showLyrics = false },
        )
    }
}

@Composable
private fun Header(song: Song, onClose: () -> Unit, onMenu: (Song) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Fechar player", Modifier.size(32.dp)) }
        Column(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (song.album.isBlank()) "Tocando agora" else "Tocando do álbum", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(song.album.ifBlank { "Sua biblioteca" }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelLarge)
        }
        IconButton({ onMenu(song) }) { Icon(Icons.Rounded.MoreVert, "Opções da música") }
    }
}

/** Fica no alto quando a página rola além dos controles. */
@Composable
private fun PinnedBar(song: Song, state: PlayerState, player: PlayerConnection, onFavorite: (Song) -> Unit) {
    val position = rememberPosition(player, state)
    val duration = player.durationMs.takeIf { it > 0 } ?: song.playMs
    // O toque na barra não pode chegar aos cartões que passam por baixo dela.
    Surface(Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures {} }, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
        Column {
            Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(song.title, Modifier.basicMarquee(), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                    Text(song.displayArtist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                FavoriteButton(song, onFavorite, 24.dp)
                IconButton(player::togglePlay) { Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pausar" else "Tocar", Modifier.size(30.dp)) }
            }
            LinearProgressIndicator(
                { if (duration > 0) (position / duration.toFloat()).coerceIn(0f, 1f) else 0f },
                Modifier.fillMaxWidth().height(2.dp), trackColor = Color.Transparent, gapSize = 0.dp, drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun FavoriteButton(song: Song, onFavorite: (Song) -> Unit, size: Dp = 28.dp) = IconButton({ onFavorite(song) }) {
    Icon(
        if (song.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
        if (song.isFavorite) "Tirar dos favoritos" else "Favoritar", Modifier.size(size),
        tint = if (song.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
    )
}

/** Arrastar para os lados troca de música. */
private fun Modifier.swipeToSkip(player: PlayerConnection) = pointerInput(player) {
    var total = 0f
    detectHorizontalDragGestures(
        onDragStart = { total = 0f },
        onDragEnd = { if (total < -60.dp.toPx()) player.next() else if (total > 60.dp.toPx()) player.previousTrack() },
    ) { _, dx -> total += dx }
}

@Composable
private fun Cover(song: Song, state: PlayerState, player: PlayerConnection) {
    val scale by animateFloatAsState(if (state.isPlaying) 1f else 0.93f, tween(350), label = "capa")
    AnimatedContent(song, Modifier.swipeToSkip(player), transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) }, contentKey = { it.id }, label = "troca de capa") {
        Artwork(
            it.artworkPath, it.albumKeyOrTitle(), Modifier.fillMaxWidth().aspectRatio(1f).scale(scale),
            RoundedCornerShape(12.dp), iconSize = 96.dp,
        )
    }
}

/** Em que ponto a música está, com os tempos. Arraste para mudar. Com [controls], há botões discretos entre os tempos. */
@Composable
internal fun SongProgress(song: Song, state: PlayerState, player: PlayerConnection, modifier: Modifier = Modifier, controls: Boolean = false) = Column(modifier) {
    val scheme = MaterialTheme.colorScheme
    val position = rememberPosition(player, state)
    val duration = player.durationMs.takeIf { it > 0 } ?: song.playMs
    var dragging by remember(song.id) { mutableStateOf<Float?>(null) }
    val shown = dragging ?: position.toFloat()
    ThinSlider(
        shown.coerceIn(0f, duration.coerceAtLeast(1).toFloat()), 0f..duration.coerceAtLeast(1).toFloat(), "Posição na música",
        formatTime(shown.toLong()), { dragging = it }, { dragging?.let { player.seekTo(it.toLong()) }; dragging = null },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        val style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
        Text(formatTime(shown.toLong()), style = style, color = scheme.onSurfaceVariant)
        if (controls) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            @Composable fun Small(icon: ImageVector, label: String, onClick: () -> Unit) = IconButton(onClick) { Icon(icon, label, Modifier.size(24.dp), tint = scheme.onSurfaceVariant) }
            Small(Icons.Rounded.SkipPrevious, "Anterior", player::previous)
            if (state.isPlaying) Small(Icons.Rounded.Pause, "Pausar", player::togglePlay) else Small(Icons.Rounded.PlayArrow, "Tocar", player::togglePlay)
            Small(Icons.Rounded.SkipNext, "Próxima", player::next)
        }
        Text(formatTime(duration), style = style, color = scheme.onSurfaceVariant)
    }
}

@Composable
private fun SongTitle(song: Song, onArtist: (Song) -> Unit, onFavorite: (Song) -> Unit, onAddToPlaylist: (Song) -> Unit, say: (String) -> Unit) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(song.title, Modifier.basicMarquee(), maxLines = 1, style = MaterialTheme.typography.headlineSmall)
        Text(
            song.displayArtist, Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Ver a biografia e as músicas do artista", role = Role.Button) { onArtist(song) }.padding(vertical = 2.dp),
            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VideoLink(song, say)
    }
    IconButton({ onAddToPlaylist(song) }) { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Adicionar a uma playlist", Modifier.size(28.dp)) }
    FavoriteButton(song, onFavorite)
}

/** A última linha: televisão, volume, letra, compartilhar e fila. */
@Composable
private fun Extras(song: Song, onTv: () -> Unit, onShare: (Song) -> Unit, onQueue: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    @Composable fun Small(icon: ImageVector, label: String, onClick: () -> Unit) = IconButton(onClick, Modifier.size(44.dp)) { Icon(icon, label, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onSurface) }
    Small(Icons.Rounded.Cast, "Ver na televisão", onTv)
    VolumeBar(Modifier.weight(1f).padding(start = 2.dp))
    Small(Icons.Rounded.Share, "Compartilhar música") { onShare(song) }
    Small(Icons.AutoMirrored.Rounded.QueueMusic, "Fila de reprodução", onQueue)
}

@Composable
private fun Controls(song: Song, state: PlayerState, player: PlayerConnection) {
    val colors = LocalPlayerColors.current
    SongProgress(song, state, player)

    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeButton(Icons.Rounded.Shuffle, state.shuffle, if (state.shuffle) "Aleatório ligado" else "Aleatório desligado", player::toggleShuffle)
        IconButton(player::previous, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipPrevious, "Anterior", Modifier.size(40.dp)) }
        Box(
            Modifier.size(74.dp).clip(CircleShape).background(Brush.linearGradient(colors.take(2))).clickable(onClick = player::togglePlay),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pausar" else "Tocar",
                Modifier.size(42.dp), tint = readableOn(colors.take(2)),
            )
        }
        IconButton(player::next, Modifier.size(56.dp)) { Icon(Icons.Rounded.SkipNext, "Próxima", Modifier.size(40.dp)) }
        ModeButton(
            if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
            state.repeatMode != Player.REPEAT_MODE_OFF,
            when (state.repeatMode) {
                Player.REPEAT_MODE_ONE -> "Repetindo esta música"
                Player.REPEAT_MODE_ALL -> "Repetindo a lista"
                else -> "Repetição desligada"
            },
            player::cycleRepeat,
        )
    }
}

@Composable
private fun ModeButton(icon: ImageVector, on: Boolean, description: String, onClick: () -> Unit) {
    IconButton(onClick) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, description, tint = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Box(Modifier.padding(top = 3.dp).size(4.dp).clip(CircleShape).background(if (on) MaterialTheme.colorScheme.primary else Color.Transparent))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThinSlider(
    value: Float, range: ClosedFloatingPointRange<Float>, label: String, valueText: String,
    onChange: (Float) -> Unit, onFinished: () -> Unit, modifier: Modifier = Modifier, thumb: Dp = 16.dp, line: Dp = 5.dp,
) {
    val colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
    Slider(
        value, onChange,
        modifier.semantics { contentDescription = label; stateDescription = valueText },
        onValueChangeFinished = onFinished, valueRange = range, colors = colors,
        thumb = { Box(Modifier.size(thumb).clip(CircleShape).background(MaterialTheme.colorScheme.primary)) },
        track = {
            SliderDefaults.Track(
                it, Modifier.height(line), colors = colors, thumbTrackGapSize = 0.dp, drawStopIndicator = null, trackInsideCornerSize = 0.dp,
            )
        },
    )
}

/** Controla o volume de mídia do aparelho e acompanha os botões físicos. */
@Composable
private fun VolumeBar(modifier: Modifier) {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var step by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    var drag by remember { mutableFloatStateOf(-1f) }
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { step = audio.getStreamVolume(AudioManager.STREAM_MUSIC) }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter("android.media.VOLUME_CHANGED_ACTION"), ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        ThinSlider(
            if (drag >= 0) drag else step.toFloat(), 0f..max.toFloat(), "Volume", "${step * 100 / max}%",
            onChange = {
                drag = it
                val wanted = it.roundToInt()
                if (wanted != step) {
                    // O modo "Não perturbe" pode recusar a mudança.
                    runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, wanted, 0) }
                    step = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                }
            },
            onFinished = { drag = -1f }, modifier = Modifier.weight(1f).padding(start = 4.dp), thumb = 18.dp, line = 7.dp,
        )
    }
}

/** Luzes com as cores da capa ao fundo, que se movem devagar enquanto a música toca. */
@Composable
internal fun Glow(animated: Boolean) {
    val colors = LocalPlayerColors.current
    val fromCover = colors[0] != Brand.Violet
    val phase = if (animated) {
        rememberInfiniteTransition(label = "luz")
            .animateFloat(0f, 1f, infiniteRepeatable(tween(9000, easing = LinearEasing), RepeatMode.Reverse), label = "fase")
    } else {
        remember { mutableFloatStateOf(0.4f) }
    }
    Box(
        Modifier.fillMaxSize().drawBehind {
            val t = phase.value
            fun light(color: Color, x: Float, y: Float, r: Float) {
                val center = Offset(size.width * x, size.height * y)
                drawRect(Brush.radialGradient(listOf(color, Color.Transparent), center, size.maxDimension * r))
            }
            light(colors[0].copy(alpha = if (fromCover) 0.46f else 0.34f), 0.15f + 0.35f * t, 0.12f + 0.08f * t, 0.5f)
            light(colors[1].copy(alpha = if (fromCover) 0.38f else 0.16f), 0.95f - 0.3f * t, 0.5f - 0.1f * t, 0.42f)
            if (fromCover) light(colors[2].copy(alpha = 0.36f), 0.1f + 0.2f * t, 0.95f, 0.4f)
        },
    )
}

