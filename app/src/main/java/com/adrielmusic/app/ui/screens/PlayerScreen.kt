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
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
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
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.Equalizer
import com.adrielmusic.app.ui.Brand
import com.adrielmusic.app.ui.LocalPlayerColors
import com.adrielmusic.app.ui.readableOn
import com.adrielmusic.app.ui.albumKeyOrTitle
import com.adrielmusic.app.ui.formatTime
import kotlinx.coroutines.delay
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
    onShareLyrics: (LyricsShare) -> Unit, karaoke: Karaoke, say: (String) -> Unit,
) {
    var showQueue by rememberSaveable { mutableStateOf(false) }
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    // Com outro título ou artista, a letra é outra.
    var lyrics by remember(song.id, song.title, song.artist) { mutableStateOf<Result<Lyrics?>?>(null) }
    var lyricsAttempt by remember { mutableIntStateOf(0) }
    val wantLyrics = liveLyrics || showLyrics
    LaunchedEffect(song.id, song.title, song.artist, wantLyrics, lyricsAttempt) {
        if (wantLyrics && lyrics?.isSuccess != true) { lyrics = null; lyrics = findLyrics(song) }
    }
    val synced = lyrics?.getOrNull()?.synced
    val lines = remember(synced) { parseLrc(synced.orEmpty()) }
    // Em uma música cortada, a posição do player começa no corte; os versos contam desde o início do arquivo.
    val shift = (lyrics?.getOrNull()?.offsetMs ?: 0) - song.trimStartMs
    val currentLine = rememberCurrentLine(player, state, lines, shift)
    var translation by remember(song.id, song.title, song.artist) { mutableStateOf<LyricsTranslation?>(null) }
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
    Box(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .pointerInput(Unit) {
                var total = 0f
                detectVerticalDragGestures(onDragStart = { total = 0f }) { _, dy ->
                    total += dy
                    if (total > 90.dp.toPx()) { total = Float.NEGATIVE_INFINITY; onClose() }
                }
            },
    ) {
        Glow(animated = effects && state.isPlaying)
        BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (maxWidth > maxHeight) {
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).fillMaxHeight().padding(28.dp), contentAlignment = Alignment.Center) { Cover(song, state, player) }
                    Column(Modifier.weight(1.2f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(end = 28.dp)) {
                        Header(song, onClose, onShare, { showLyrics = true }, { showQueue = true }, onMenu)
                        if (strip) LyricsStrip(lines, currentLine, verses) { showLyrics = true }
                        Controls(song, state, player, onArtist, onFavorite, onAddToPlaylist)
                    }
                }
            } else {
                val artMax = (maxHeight - if (strip) 484.dp else 420.dp).coerceIn(140.dp, 380.dp)
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).heightIn(min = maxHeight),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Header(song, onClose, onShare, { showLyrics = true }, { showQueue = true }, onMenu)
                    Box(Modifier.padding(horizontal = 28.dp).widthIn(max = artMax)) { Cover(song, state, player) }
                    if (effects) Equalizer(state.isPlaying, Modifier.padding(horizontal = 28.dp).fillMaxWidth().height(34.dp), bars = 32, alpha = 0.85f)
                    if (strip) LyricsStrip(lines, currentLine, verses, Modifier.padding(horizontal = 24.dp)) { showLyrics = true }
                    Column(Modifier.widthIn(max = 520.dp).padding(start = 24.dp, end = 24.dp, bottom = 12.dp)) { Controls(song, state, player, onArtist, onFavorite, onAddToPlaylist) }
                }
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
            song, lyrics, lines, currentLine, shift, state, player, translate, if (translate) translation else null, onTranslate, { download++ }, karaoke, say,
            onOffset = { ms -> lyrics = lyrics?.map { it?.copy(offsetMs = ms) }; onLyricsOffset(song, ms) },
            onRetry = { lyricsAttempt++ }, onShare = onShareLyrics, onClose = { showLyrics = false },
        )
    }
}

@Composable
private fun Header(song: Song, onClose: () -> Unit, onShare: (Song) -> Unit, onLyrics: () -> Unit, onQueue: () -> Unit, onMenu: (Song) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClose) { Icon(Icons.Rounded.KeyboardArrowDown, "Fechar player", Modifier.size(32.dp)) }
        Text(
            song.displayAlbum, Modifier.weight(1f).padding(horizontal = 6.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        IconButton({ onShare(song) }) { Icon(Icons.Rounded.Share, "Compartilhar música") }
        IconButton(onLyrics) { Icon(Icons.Rounded.Lyrics, "Letra da música") }
        IconButton(onQueue) { Icon(Icons.AutoMirrored.Rounded.QueueMusic, "Fila de reprodução") }
        IconButton({ onMenu(song) }) { Icon(Icons.Rounded.MoreVert, "Opções da música") }
    }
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
            RoundedCornerShape(22.dp), iconSize = 96.dp,
        )
    }
}

/** Em que ponto a música está, com os tempos. Arraste para mudar. */
@Composable
internal fun SongProgress(song: Song, state: PlayerState, player: PlayerConnection, modifier: Modifier = Modifier) = Column(modifier) {
    val scheme = MaterialTheme.colorScheme
    val position = rememberPosition(player, state)
    val duration = player.durationMs.takeIf { it > 0 } ?: song.playMs
    var dragging by remember(song.id) { mutableStateOf<Float?>(null) }
    val shown = dragging ?: position.toFloat()
    ThinSlider(
        shown.coerceIn(0f, duration.coerceAtLeast(1).toFloat()), 0f..duration.coerceAtLeast(1).toFloat(), "Posição na música",
        formatTime(shown.toLong()), { dragging = it }, { dragging?.let { player.seekTo(it.toLong()) }; dragging = null },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
        Text(formatTime(shown.toLong()), style = style, color = scheme.onSurfaceVariant)
        Text(formatTime(duration), style = style, color = scheme.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Controls(song: Song, state: PlayerState, player: PlayerConnection, onArtist: (Song) -> Unit, onFavorite: (Song) -> Unit, onAddToPlaylist: (Song) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val colors = LocalPlayerColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(song.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.headlineSmall)
            Text(
                song.displayArtist, Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClickLabel = "Ver as músicas do artista", role = Role.Button) { onArtist(song) }.padding(vertical = 3.dp),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant,
            )
        }
        IconButton({ onAddToPlaylist(song) }) {
            Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Adicionar a uma playlist", Modifier.size(28.dp))
        }
        IconButton({ onFavorite(song) }) {
            Icon(
                if (song.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                if (song.isFavorite) "Tirar dos favoritos" else "Favoritar", Modifier.size(28.dp),
                tint = if (song.isFavorite) scheme.primary else scheme.onSurface,
            )
        }
    }

    SongProgress(song, state, player)

    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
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
    VolumeBar()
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
private fun ThinSlider(
    value: Float, range: ClosedFloatingPointRange<Float>, label: String, valueText: String,
    onChange: (Float) -> Unit, onFinished: () -> Unit, modifier: Modifier = Modifier, thumb: Dp = 16.dp,
) {
    val colors = SliderDefaults.colors(inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f))
    Slider(
        value, onChange,
        modifier.semantics { contentDescription = label; stateDescription = valueText },
        onValueChangeFinished = onFinished, valueRange = range, colors = colors,
        thumb = { Box(Modifier.size(thumb).clip(CircleShape).background(MaterialTheme.colorScheme.primary)) },
        track = {
            SliderDefaults.Track(
                it, Modifier.height(5.dp), colors = colors, thumbTrackGapSize = 0.dp, drawStopIndicator = null, trackInsideCornerSize = 0.dp,
            )
        },
    )
}

/** Controla o volume de mídia do aparelho e acompanha os botões físicos. */
@Composable
private fun VolumeBar() {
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
    Row(verticalAlignment = Alignment.CenterVertically) {
        val tint = MaterialTheme.colorScheme.onSurfaceVariant
        Icon(Icons.AutoMirrored.Rounded.VolumeDown, null, Modifier.size(20.dp), tint = tint)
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
            onFinished = { drag = -1f }, modifier = Modifier.weight(1f).padding(horizontal = 10.dp), thumb = 12.dp,
        )
        Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, Modifier.size(20.dp), tint = tint)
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

