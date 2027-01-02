package com.adrielmusic.app.floating

import android.content.res.Configuration
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.Util
import com.adrielmusic.app.R
import com.adrielmusic.app.data.SettingsStore
import com.adrielmusic.app.ui.AdrielMusicTheme
import com.adrielmusic.app.ui.Artwork
import com.adrielmusic.app.ui.Equalizer
import com.adrielmusic.app.ui.LocalPlayerColors
import com.adrielmusic.app.ui.PlayerTheme
import com.adrielmusic.app.ui.formatTime
import com.adrielmusic.app.ui.readableOn
import com.adrielmusic.app.ui.screens.ThinSlider
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
internal fun FloatingContent(window: FloatingWindow, store: SettingsStore, player: Player, followLyrics: suspend () -> Unit, onOpenApp: () -> Unit, onDismiss: () -> Unit) {
    val settings by store.settings.collectAsStateWithLifecycle()
    val configuration = LocalConfiguration.current
    LaunchedEffect(window) { while (true) { window.checkFullScreen(); delay(1_000) } }
    if (!window.clear || configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) {
        LaunchedEffect(Unit) {
            window.open = false
            window.resize(WindowManager.LayoutParams.WRAP_CONTENT)
        }
        // A janela continua existindo, para saber quando a tela cheia terminar.
        return Spacer(Modifier.size(1.dp))
    }
    val song = window.song
    val width = (LocalContext.current.resources.displayMetrics.let { it.widthPixels / it.density }.toInt() - 32).coerceIn(280, 440)
    val widthPx = with(LocalDensity.current) { width.dp.roundToPx() }
    LaunchedEffect(window.open, widthPx) { window.resize(if (window.open) widthPx else WindowManager.LayoutParams.WRAP_CONTENT) }
    LaunchedEffect(window.open) { if (window.open) followLyrics() else window.verse = null }
    AdrielMusicTheme(settings.theme, settings.accent) {
        PlayerTheme(song.artworkPath) {
            if (window.open) FloatingCard(song, player, width, { window.open = false }, window.verse) { window.open = false; onOpenApp() }
            else FloatingCapsule(song, window.spot, settings.visualEffects, { window.open = true }, onDismiss)
        }
    }
}

private fun Modifier.onSwipeUp(action: () -> Unit) = pointerInput(Unit) {
    var total = 0f
    detectVerticalDragGestures(onDragStart = { total = 0f }) { _, dy ->
        total += dy
        if (total < -16.dp.toPx()) { total = Float.POSITIVE_INFINITY; action() }
    }
}

/**
 * O toque na cápsula. Vale qualquer um, mesmo torto, demorado ou com o dedo escorregando; só um arrasto claro para
 * cima a tira da tela. [onPress] diz se há um dedo nela.
 */
private fun Modifier.onCapsuleTouch(onPress: (Boolean) -> Unit, onOpen: () -> Unit, onDismiss: () -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        val start = awaitFirstDown(requireUnconsumed = false)
        onPress(true)
        try {
            while (true) {
                val finger = awaitPointerEvent().changes.firstOrNull { it.id == start.id } ?: return@awaitEachGesture
                if (finger.isConsumed) return@awaitEachGesture
                val up = start.position.y - finger.position.y
                val side = abs(finger.position.x - start.position.x)
                finger.consume()
                if (!finger.pressed) return@awaitEachGesture if (up > 32.dp.toPx() && up > side) onDismiss() else onOpen()
            }
        } finally {
            onPress(false)
        }
    }
}

/**
 * Fechado: a capa e as barrinhas do som, no meio da barra de status. O espaço entre elas é o da câmera. O tracinho
 * logo abaixo marca onde tocar, porque o Android fica com os toques dados em cima da barra.
 */
@Composable
internal fun FloatingCapsule(song: FloatingSong, spot: CapsuleSpot, effects: Boolean, onOpen: () -> Unit, onDismiss: () -> Unit) = with(LocalDensity.current) {
    val height = spot.height.toDp()
    val below = spot.top >= spot.bar
    val open by rememberUpdatedState(onOpen)
    val dismiss by rememberUpdatedState(onDismiss)
    var pressed by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val grown by animateFloatAsState(if (pressed) 1.12f else 1f, tween(90), label = "toque")
    Box(
        Modifier.size(spot.touch.toDp(), ((if (below) spot.height else spot.bar) + spot.reach).toDp())
            .onCapsuleTouch({ pressed = it; if (it) haptic.performHapticFeedback(HapticFeedbackType.LongPress) }, { open() }, { dismiss() })
            .semantics {
                contentDescription = "Tocando ${song.title}. Toque para abrir os controles"
                role = Role.Button
                onClick { open(); true }
            },
        contentAlignment = Alignment.TopCenter,
    ) {
        Surface(
            Modifier.padding(top = (spot.center - spot.height / 2).coerceAtLeast(0).toDp()).size(spot.width.toDp(), height).graphicsLayer { scaleX = grown; scaleY = grown },
            shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(Modifier.padding(start = 5.dp, end = 9.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Artwork(song.artworkPath, song.title, Modifier.size(height - 10.dp), RoundedCornerShape(6.dp), iconSize = 12.dp)
                Equalizer(song.playing && effects, Modifier.width(18.dp).height(height / 2), bars = 4)
            }
        }
        if (!below) Surface(
            Modifier.padding(top = spot.bar.toDp() + 5.dp).size(if (pressed) 48.dp else 36.dp, 5.dp).testTag("tracinho"),
            shape = CircleShape, color = MaterialTheme.colorScheme.primary.copy(alpha = if (pressed) 1f else 0.75f), border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.surface),
        ) {}
    }
}

/** Uma linha do que está sendo cantado e, embaixo, a tradução. Um verso comprido corre para mostrar o resto. */
@Composable
private fun VerseLine(verse: CapsuleVerse?, lines: Int) = Column(Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 24.dp * lines), Arrangement.Center, Alignment.CenterHorizontally) {
    @Composable fun line(text: String, color: Color) = key(text) {
        Text(text, Modifier.basicMarquee(initialDelayMillis = 900, velocity = 45.dp), maxLines = 1, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp), color = color)
    }
    if (verse != null) {
        line(verse.text, MaterialTheme.colorScheme.onSurface)
        verse.translation?.let { line(it, MaterialTheme.colorScheme.primary) }
    }
}

/** Aberto: capa, nome, tempo e controles. Fecha sozinho depois de um tempo sem uso. */
@Composable
internal fun FloatingCard(song: FloatingSong, player: Player, width: Int, onClose: () -> Unit, verse: CapsuleVerse? = null, onOpenApp: () -> Unit) {
    var used by remember { mutableIntStateOf(0) }
    var position by remember { mutableLongStateOf(player.currentPosition) }
    var dragging by remember(song.title, song.artist) { mutableStateOf<Float?>(null) }
    // O lugar da letra fica reservado entre um verso e outro, para o cartão não mudar de tamanho.
    var lines by remember(song.title, song.artist) { mutableIntStateOf(0) }
    LaunchedEffect(verse, song.title, song.artist) { if (verse != null) lines = maxOf(lines, if (verse.translation != null) 2 else 1) }
    val sings by rememberUpdatedState(lines > 0 && song.playing)
    LaunchedEffect(used) {
        // Quem está arrastando a posição ou acompanhando a letra ainda está usando o cartão.
        do delay(8_000) while (dragging != null || sings)
        onClose()
    }
    LaunchedEffect(Unit) { while (true) { position = player.currentPosition; delay(300) } }
    val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(180)) }
    // O cartão abre embaixo do dedo: o segundo de dois toques seguidos na cápsula não pode abrir o app.
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(400); ready = true }
    val scheme = MaterialTheme.colorScheme
    Surface(
        Modifier.width(width.dp).graphicsLayer { alpha = appear.value; scaleX = 0.9f + 0.1f * appear.value; scaleY = scaleX }.onSwipeUp(onClose),
        shape = RoundedCornerShape(26.dp), color = scheme.surfaceContainerHigh, contentColor = scheme.onSurface, border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClickLabel = "Abrir o AdrielMusic") { if (ready) onOpenApp() }, verticalAlignment = Alignment.CenterVertically) {
                Artwork(song.artworkPath, song.title, Modifier.size(56.dp), RoundedCornerShape(10.dp))
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(song.title, Modifier.basicMarquee(), maxLines = 1, style = MaterialTheme.typography.titleMedium)
                    Text(song.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                }
                Image(painterResource(R.drawable.logo_mark), null, Modifier.width(34.dp))
            }
            if (lines > 0 || verse != null) VerseLine(verse, maxOf(lines, if (verse?.translation != null) 2 else 1))
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                val style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")
                val shown = dragging ?: position.toFloat()
                val end = duration.coerceAtLeast(1).toFloat()
                Text(formatTime(shown.toLong()), style = style, color = scheme.onSurfaceVariant)
                ThinSlider(
                    shown.coerceIn(0f, end), 0f..end, "Posição na música", formatTime(shown.toLong()), { dragging = it },
                    { dragging?.let { player.seekTo(it.toLong()); position = it.toLong() }; dragging = null; used++ }, Modifier.weight(1f).padding(horizontal = 10.dp), thumb = 10.dp,
                )
                Text(formatTime(duration), style = style, color = scheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                IconButton({ player.seekToPrevious(); used++ }) { Icon(Icons.Rounded.SkipPrevious, "Anterior", Modifier.size(32.dp)) }
                val colors = LocalPlayerColors.current.take(2)
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(Brush.linearGradient(colors)).clickable(role = Role.Button) { Util.handlePlayPauseButtonAction(player); used++ },
                    contentAlignment = Alignment.Center,
                ) { Icon(if (song.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (song.playing) "Pausar" else "Tocar", Modifier.size(30.dp), tint = readableOn(colors)) }
                IconButton({ player.seekToNext(); used++ }) { Icon(Icons.Rounded.SkipNext, "Próxima", Modifier.size(32.dp)) }
            }
        }
    }
}
